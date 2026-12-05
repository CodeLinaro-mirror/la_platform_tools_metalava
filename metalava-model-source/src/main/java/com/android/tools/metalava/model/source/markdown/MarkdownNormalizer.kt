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

package com.android.tools.metalava.model.source.markdown

import com.android.tools.metalava.model.source.doc.DocumentationIssueReporter
import com.android.tools.metalava.reporter.Issues.Issue

/**
 * Normalized [JEP 467](https://openjdk.org/jeps/467) Markdown documentation comment text paired
 * with an `O(log L)` mapping from normalized character offsets back to exact 0-based character
 * offsets in the raw `///` source comment text.
 *
 * Normalization follows JEP 467:
 * 1. Line terminators (`\r\n`, `\n`, `\r`) are normalized to `\n`.
 * 2. On each line, leading horizontal whitespace (`' '`, `'\t'`) followed by **exactly three**
 *    slashes (`///`) is stripped (leaving a 4th slash intact, e.g. `////` -> `/`).
 * 3. Incidental leading horizontal whitespace common to all non-blank lines is stripped (unlike
 *    Java `String.stripIndent()`, trailing blank lines do not affect the minimum indent and
 *    trailing spaces on non-blank lines are preserved for CommonMark hard line breaks), and
 *    whitespace-only lines strip up to `stripIndent` leading horizontal whitespace characters
 *    (matching OpenJDK's `JavaTokenizer` so spaces on blank lines inside code blocks survive).
 */
internal class NormalizedMarkdownText(
    /** Normalized Markdown content with `\n` line terminators. */
    val text: String,

    /** 0-based start offset of each line in [text]. */
    private val normLineStarts: IntArray,

    /** 0-based start offset in raw source comment text corresponding to each [normLineStarts]. */
    private val rawContentStarts: IntArray,

    /** Length of the original raw source comment text. */
    private val rawTextLength: Int,
) {
    /**
     * Map a 0-based character offset in [text] back to its exact 0-based offset in the raw `///`
     * source comment text.
     */
    fun toRawOffset(normOffset: Int): Int {
        if (normLineStarts.isEmpty()) return 0
        val clamped = normOffset.coerceIn(0, text.length)
        var idx = normLineStarts.binarySearch(clamped)
        if (idx < 0) {
            idx = -idx - 2
        }
        val delta = clamped - normLineStarts[idx]
        return (rawContentStarts[idx] + delta).coerceAtMost(rawTextLength)
    }

    /**
     * Wrap [rawReporter] so that any diagnostic reported with an offset in [text] is translated to
     * its exact offset in the raw `///` source comment text.
     */
    fun wrapReporter(rawReporter: DocumentationIssueReporter): DocumentationIssueReporter =
        object : DocumentationIssueReporter {
            override fun report(issue: Issue, message: String, charOffset: Int) {
                rawReporter.report(issue, message, toRawOffset(charOffset))
            }
        }

    companion object {
        /**
         * Compute the JEP 467 common incidental leading horizontal whitespace count across all
         * non-blank `///` lines in `[startInclusive, endExclusive)` of [rawText].
         *
         * Performs zero heap allocations and short-circuits immediately if any non-blank line has
         * zero leading whitespace after `///`.
         */
        fun computeStripIndent(
            rawText: String,
            startInclusive: Int = 0,
            endExclusive: Int = rawText.length,
        ): Int {
            if (startInclusive >= endExclusive) return 0
            var minIndent = Int.MAX_VALUE
            var pos = startInclusive
            while (true) {
                val lineStart = pos
                val lineEnd = findLineEnd(rawText, pos, endExclusive)
                pos = lineEnd

                val afterSlash = skipRawLinePrefix(rawText, lineStart, lineEnd)
                var firstNonSpace = afterSlash
                while (firstNonSpace < lineEnd && isAsciiSpaceOrTab(rawText[firstNonSpace])) {
                    firstNonSpace++
                }
                if (firstNonSpace < lineEnd) {
                    val indent = firstNonSpace - afterSlash
                    if (indent == 0) return 0
                    if (indent < minIndent) {
                        minIndent = indent
                    }
                }

                if (pos >= endExclusive) break
                if (rawText[pos] == '\r' && pos + 1 < endExclusive && rawText[pos + 1] == '\n') {
                    pos += 2
                } else {
                    pos++
                }
            }
            return if (minIndent == Int.MAX_VALUE) 0 else minIndent
        }

        /**
         * Normalize raw `///` Markdown comment [rawText] into a [NormalizedMarkdownText] preserving
         * exact normalized-to-raw character offsets.
         */
        fun normalize(rawText: String): NormalizedMarkdownText {
            if (rawText.isEmpty()) {
                return NormalizedMarkdownText(
                    text = "",
                    normLineStarts = IntArray(0),
                    rawContentStarts = IntArray(0),
                    rawTextLength = 0,
                )
            }
            val stripIndent = computeStripIndent(rawText, 0, rawText.length)
            return normalizeSlice(
                rawText = rawText,
                startInclusive = 0,
                endExclusive = rawText.length,
                stripIndent = stripIndent,
                firstLineHasPrefix = true,
            )
        }

        /**
         * Normalize a raw slice `[startInclusive, endExclusive)` of [rawText] using a precomputed
         * comment-wide [stripIndent], preserving exact normalized-to-raw character offsets into
         * [rawText].
         *
         * @param firstLineHasPrefix `true` when [startInclusive] is at the start of a raw line (so
         *   line 0 begins with optional leading spaces/tabs, `///`, and [stripIndent]), or `false`
         *   when [startInclusive] begins mid-line (such as after `@param `), in which case only
         *   continuation lines after the first newline have `///` prefixes stripped.
         */
        fun normalizeSlice(
            rawText: String,
            startInclusive: Int,
            endExclusive: Int,
            stripIndent: Int,
            firstLineHasPrefix: Boolean,
        ): NormalizedMarkdownText {
            if (startInclusive >= endExclusive) {
                val clampedStart = startInclusive.coerceIn(0, rawText.length)
                return NormalizedMarkdownText(
                    text = "",
                    normLineStarts = intArrayOf(0),
                    rawContentStarts = intArrayOf(clampedStart),
                    rawTextLength = rawText.length,
                )
            }

            val normLineStarts = IntArrayList()
            val rawContentStarts = IntArrayList()
            val sb = StringBuilder(endExclusive - startInclusive)

            var pos = startInclusive
            var lineIndex = 0
            while (true) {
                val lineStart = pos
                val lineEnd = findLineEnd(rawText, pos, endExclusive)
                pos = lineEnd

                if (lineIndex > 0) {
                    sb.append('\n')
                }
                normLineStarts.add(sb.length)

                if (lineIndex == 0 && !firstLineHasPrefix) {
                    rawContentStarts.add(lineStart)
                    sb.append(rawText, lineStart, lineEnd)
                } else {
                    val afterSlash = skipRawLinePrefix(rawText, lineStart, lineEnd)
                    var firstNonSpace = afterSlash
                    while (firstNonSpace < lineEnd && isAsciiSpaceOrTab(rawText[firstNonSpace])) {
                        firstNonSpace++
                    }
                    // Strip up to `stripIndent` leading whitespace chars on whitespace-only lines
                    // too, matching OpenJDK's `JavaTokenizer` inside fenced/indented code blocks.
                    val contentStart = (afterSlash + stripIndent).coerceAtMost(firstNonSpace)
                    rawContentStarts.add(contentStart)
                    sb.append(rawText, contentStart, lineEnd)
                }
                lineIndex++

                if (pos >= endExclusive) break
                if (rawText[pos] == '\r' && pos + 1 < endExclusive && rawText[pos + 1] == '\n') {
                    pos += 2
                } else {
                    pos++
                }
            }

            return NormalizedMarkdownText(
                text = sb.toString(),
                normLineStarts = normLineStarts.toIntArray(),
                rawContentStarts = rawContentStarts.toIntArray(),
                rawTextLength = rawText.length,
            )
        }
    }
}

/** Lightweight primitive `Int` list to avoid boxing when building offset tables. */
internal class IntArrayList(initialCapacity: Int = 16) {
    init {
        require(initialCapacity >= 0) { "initialCapacity must be non-negative: $initialCapacity" }
    }

    /** Backing primitive array grown by doubling when [size] reaches capacity. */
    private var data = IntArray(initialCapacity)

    /** Number of elements currently stored in the prefix `[0, size)` of [data]. */
    var size: Int = 0
        private set

    /** Return the element at [index] in `[0, size)`. */
    operator fun get(index: Int): Int = data[index]

    /** Replace the element at [index] in `[0, size)` with [value]. */
    operator fun set(index: Int, value: Int) {
        data[index] = value
    }

    /** Append [value], doubling [data]'s capacity first if full. */
    fun add(value: Int) {
        if (size == data.size) {
            data = data.copyOf(maxOf(1, data.size * 2))
        }
        data[size++] = value
    }

    /** Return a trimmed copy containing only the [size] appended elements. */
    fun toIntArray(): IntArray = data.copyOf(size)
}

/**
 * Skip optional leading horizontal whitespace (`' '` / `'\t'`) followed by **exactly three**
 * slashes (`///`) on raw line `[lineStart, lineEnd)`, returning the offset immediately after `///`
 * (or after leading whitespace if no `///` prefix is present). Leaves a 4th slash intact (`////` ->
 * `/`).
 */
internal fun skipRawLinePrefix(rawText: String, lineStart: Int, lineEnd: Int): Int {
    var p = lineStart
    while (p < lineEnd && isAsciiSpaceOrTab(rawText[p])) {
        p++
    }
    return if (
        p + 2 < lineEnd && rawText[p] == '/' && rawText[p + 1] == '/' && rawText[p + 2] == '/'
    ) {
        p + 3
    } else {
        p
    }
}

/**
 * Compute the start offset of normalized content on raw line `[lineStart, lineEnd)` after stripping
 * optional leading spaces/tabs, `///`, and [stripIndent] characters of incidental leading
 * whitespace.
 *
 * Returns [lineEnd] if the line is blank after `///` (representing an empty normalized line).
 */
internal fun findRawLineContentStart(
    rawText: String,
    lineStart: Int,
    lineEnd: Int,
    stripIndent: Int,
): Int {
    val afterSlash = skipRawLinePrefix(rawText, lineStart, lineEnd)
    var firstNonSpace = afterSlash
    while (firstNonSpace < lineEnd && isAsciiSpaceOrTab(rawText[firstNonSpace])) {
        firstNonSpace++
    }
    if (firstNonSpace == lineEnd) {
        return lineEnd
    }
    return (afterSlash + stripIndent).coerceAtMost(firstNonSpace)
}
