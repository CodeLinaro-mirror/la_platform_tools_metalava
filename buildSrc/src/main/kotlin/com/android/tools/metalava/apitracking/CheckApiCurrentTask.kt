/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.tools.metalava.apitracking

import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault

/**
 * Verifies in-process that a generated API signature file matches its checked-in signature file
 * byte-for-byte, reporting a unified diff and actionable update command on mismatch.
 */
@DisableCachingByDefault(
    because = "Local byte-for-byte comparison is faster than build cache pack/unpack"
)
abstract class CheckApiCurrentTask : DefaultTask() {

    /** Freshly generated API signature file produced by [GenerateApiTask]. */
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val generatedApiFile: RegularFileProperty

    /**
     * Checked-in API signature file collection (evaluated at execution time so combined `updateApi
     * checkApi` invocations work cleanly with Configuration Cache even before the file exists).
     */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val checkedInApiFiles: ConfigurableFileCollection

    /** Project-relative display path of the expected checked-in API file (for diagnostics). */
    @get:Input abstract val expectedCheckedInPath: Property<String>

    /** Exact Gradle command to update the checked-in API file on mismatch. */
    @get:Input abstract val updateCommandHint: Property<String>

    /** Sentinel output file written on success so this task participates in Gradle caching. */
    @get:OutputFile abstract val verificationStampFile: RegularFileProperty

    /** Compares [generatedApiFile] against [checkedInApiFiles] byte-for-byte. */
    @TaskAction
    fun check() {
        val checkedIn = checkedInApiFiles.singleOptionalFile("checkedInApiFiles")
        val displayPath = expectedCheckedInPath.get()
        val hint = updateCommandHint.get()
        if (checkedIn == null) {
            throw GradleException(
                "Checked-in API file '$displayPath' does not exist.\n" +
                    "Run '$hint' to generate it."
            )
        }

        val generated = generatedApiFile.get().asFile
        if (!checkedIn.readBytes().contentEquals(generated.readBytes())) {
            val diff =
                unifiedDiff(
                    oldLabel = displayPath,
                    newLabel = "$displayPath (generated)",
                    oldLines = checkedIn.readLines(Charsets.UTF_8),
                    newLines = generated.readLines(Charsets.UTF_8),
                )
            throw GradleException(
                "Checked-in API file '$displayPath' does not match the current API.\n\n" +
                    "$diff\n\n" +
                    "Run '$hint' to update the checked-in API file."
            )
        }

        val stamp = verificationStampFile.get().asFile
        stamp.parentFile.mkdirs()
        stamp.writeText("OK\n", Charsets.UTF_8)
    }

    /**
     * A single line-level diff operation tagged with 0-based positions in the old and new files.
     */
    private data class DiffOp(val op: Char, val line: String, val oldIdx: Int, val newIdx: Int)

    companion object {
        /** Number of unchanged context lines emitted before and after each diff hunk. */
        private const val CONTEXT_LINES = 3

        /** Maximum differing window size for exact dynamic-programming LCS diffing. */
        internal const val MAX_LCS_WINDOW = 2000

        /** Maximum total lines emitted in a formatted unified diff before truncation. */
        internal const val MAX_DIFF_OUTPUT_LINES = 200

        /**
         * Computes a compact multi-hunk unified diff between [oldLines] and [newLines] after
         * trimming common prefix and suffix lines.
         */
        internal fun unifiedDiff(
            oldLabel: String,
            newLabel: String,
            oldLines: List<String>,
            newLines: List<String>,
        ): String {
            var prefix = 0
            val minLen = minOf(oldLines.size, newLines.size)
            while (prefix < minLen && oldLines[prefix] == newLines[prefix]) {
                prefix++
            }

            var suffix = 0
            while (
                suffix < minLen - prefix &&
                    oldLines[oldLines.size - 1 - suffix] == newLines[newLines.size - 1 - suffix]
            ) {
                suffix++
            }

            val oldMid = oldLines.subList(prefix, oldLines.size - suffix)
            val newMid = newLines.subList(prefix, newLines.size - suffix)

            val output = mutableListOf("--- $oldLabel", "+++ $newLabel")

            // If bytes differed only in trailing newline/line endings, surface that clearly.
            if (oldMid.isEmpty() && newMid.isEmpty()) {
                output.add("(Line contents match, but line endings or trailing newline differ.)")
                return output.joinToString("\n")
            }

            val rawOps =
                if (oldMid.size <= MAX_LCS_WINDOW && newMid.size <= MAX_LCS_WINDOW) {
                    computeLcsDiff(oldMid, newMid)
                } else {
                    buildList {
                        oldMid.forEach { add('-' to it) }
                        newMid.forEach { add('+' to it) }
                    }
                }

            val indexedOps = tagOpIndices(rawOps, startOldIdx = prefix, startNewIdx = prefix)
            val changeIndices = indexedOps.indices.filter { indexedOps[it].op != ' ' }

            // Partition change indices into hunks separated by more than 2 * CONTEXT_LINES
            // unchanged operations.
            val hunkRanges = mutableListOf<IntRange>()
            var hunkStart = changeIndices.first()
            var prevChange = hunkStart
            for (idx in changeIndices.drop(1)) {
                if (idx - prevChange - 1 > 2 * CONTEXT_LINES) {
                    hunkRanges.add(hunkStart..prevChange)
                    hunkStart = idx
                }
                prevChange = idx
            }
            hunkRanges.add(hunkStart..prevChange)

            for (range in hunkRanges) {
                val hunkOps =
                    buildHunkOps(
                        range = range,
                        indexedOps = indexedOps,
                        oldLines = oldLines,
                        newLines = newLines,
                        prefix = prefix,
                        suffix = suffix,
                    )
                val oldCount = hunkOps.count { it.op != '+' }
                val newCount = hunkOps.count { it.op != '-' }
                val firstOldIdx = hunkOps.first().oldIdx
                val firstNewIdx = hunkOps.first().newIdx
                val oldStart = if (oldCount == 0) firstOldIdx else firstOldIdx + 1
                val newStart = if (newCount == 0) firstNewIdx else firstNewIdx + 1
                output.add("@@ -$oldStart,$oldCount +$newStart,$newCount @@")
                for (entry in hunkOps) {
                    output.add("${entry.op}${entry.line}")
                }
            }

            return if (output.size > MAX_DIFF_OUTPUT_LINES) {
                val omitted = output.size - MAX_DIFF_OUTPUT_LINES
                (output.take(MAX_DIFF_OUTPUT_LINES) + "... ($omitted more diff lines omitted)")
                    .joinToString("\n")
            } else {
                output.joinToString("\n")
            }
        }

        /** Tags each raw edit operation with its 0-based position in the old and new line lists. */
        private fun tagOpIndices(
            rawOps: List<Pair<Char, String>>,
            startOldIdx: Int,
            startNewIdx: Int,
        ): List<DiffOp> {
            var oldIdx = startOldIdx
            var newIdx = startNewIdx
            return rawOps.map { (op, line) ->
                val tagged = DiffOp(op = op, line = line, oldIdx = oldIdx, newIdx = newIdx)
                when (op) {
                    ' ' -> {
                        oldIdx++
                        newIdx++
                    }
                    '-' -> oldIdx++
                    '+' -> newIdx++
                }
                tagged
            }
        }

        /** Assembles one unified diff hunk with up to [CONTEXT_LINES] leading/trailing context. */
        private fun buildHunkOps(
            range: IntRange,
            indexedOps: List<DiffOp>,
            oldLines: List<String>,
            newLines: List<String>,
            prefix: Int,
            suffix: Int,
        ): List<DiffOp> = buildList {
            // Pull leading context from the trimmed common prefix if this hunk starts near it.
            val prefixNeeded = maxOf(0, CONTEXT_LINES - range.first)
            val prefixStart = maxOf(0, prefix - prefixNeeded)
            for (i in prefixStart until prefix) {
                add(DiffOp(' ', oldLines[i], oldIdx = i, newIdx = i))
            }

            val midStart = maxOf(0, range.first - CONTEXT_LINES)
            val midEnd = minOf(indexedOps.lastIndex, range.last + CONTEXT_LINES)
            for (i in midStart..midEnd) {
                add(indexedOps[i])
            }

            // Pull trailing context from the trimmed common suffix if this hunk ends near it.
            val suffixNeeded = maxOf(0, range.last + CONTEXT_LINES - indexedOps.lastIndex)
            val suffixCount = minOf(suffix, suffixNeeded)
            val oldSuffixBase = oldLines.size - suffix
            val newSuffixBase = newLines.size - suffix
            for (s in 0 until suffixCount) {
                add(
                    DiffOp(
                        ' ',
                        oldLines[oldSuffixBase + s],
                        oldIdx = oldSuffixBase + s,
                        newIdx = newSuffixBase + s,
                    )
                )
            }
        }

        /**
         * Computes exact line-level edit operations (` `, `-`, `+`) via dynamic-programming LCS.
         */
        private fun computeLcsDiff(
            oldLines: List<String>,
            newLines: List<String>,
        ): List<Pair<Char, String>> {
            val n = oldLines.size
            val m = newLines.size
            val dp = Array(n + 1) { IntArray(m + 1) }
            for (i in n - 1 downTo 0) {
                for (j in m - 1 downTo 0) {
                    dp[i][j] =
                        if (oldLines[i] == newLines[j]) {
                            dp[i + 1][j + 1] + 1
                        } else {
                            maxOf(dp[i + 1][j], dp[i][j + 1])
                        }
                }
            }

            val result = mutableListOf<Pair<Char, String>>()
            var i = 0
            var j = 0
            while (i < n && j < m) {
                when {
                    oldLines[i] == newLines[j] -> {
                        result.add(' ' to oldLines[i])
                        i++
                        j++
                    }
                    dp[i + 1][j] >= dp[i][j + 1] -> {
                        result.add('-' to oldLines[i])
                        i++
                    }
                    else -> {
                        result.add('+' to newLines[j])
                        j++
                    }
                }
            }
            while (i < n) {
                result.add('-' to oldLines[i++])
            }
            while (j < m) {
                result.add('+' to newLines[j++])
            }
            return result
        }
    }
}
