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

    /**
     * Optional per-line count of virtual leading ASCII spaces inserted when dedenting a
     * non-multiple-of-4 column count across a leading `'\t'` (so tab-stop alignment matches Stage
     * 1). `null` when no line required virtual space expansion.
     */
    private val virtualLeadingSpaces: IntArray? = null,
) {
    /**
     * Map a 0-based character offset in [text] back to its 0-based offset in the raw `///` source
     * comment text. Content characters map to their exact raw index; synthetic virtual leading
     * spaces emitted during tab-stop expansion map to the last expanded leading whitespace
     * character on that line.
     */
    fun toRawOffset(normOffset: Int): Int {
        if (normLineStarts.isEmpty()) return 0
        val clamped = normOffset.coerceIn(0, text.length)
        var idx = normLineStarts.binarySearch(clamped)
        if (idx < 0) {
            idx = -idx - 2
        }
        val delta = clamped - normLineStarts[idx]
        val virtual = virtualLeadingSpaces?.get(idx) ?: 0
        val rawOffset =
            if (delta < virtual) {
                (rawContentStarts[idx] - 1).coerceAtLeast(0)
            } else {
                rawContentStarts[idx] + (delta - virtual)
            }
        return rawOffset.coerceAtMost(rawTextLength)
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
         * comment-wide [stripIndent] and optional per-section [continuationDedentColumns] (applied
         * to every prefix-stripped line — used for block tag descriptions inside indented `@if`
         * blocks so their continuation lines are not misread as CommonMark indented code blocks),
         * preserving exact normalized-to-raw character offsets into [rawText].
         *
         * When [continuationDedentColumns] is not a multiple of 4, tab-stop expansion across
         * leading tabs is line-local and also replaces leading `'\t'` characters with spaces inside
         * fenced code blocks.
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
            continuationDedentColumns: Int = 0,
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
            var virtualLeadingSpaces: IntArrayList? = null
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
                var lineVirtualSpaces = 0

                if (lineIndex == 0 && !firstLineHasPrefix) {
                    rawContentStarts.add(lineStart)
                    sb.append(rawText, lineStart, lineEnd)
                } else {
                    val afterSlash = skipRawLinePrefix(rawText, lineStart, lineEnd)
                    var firstNonSpace = afterSlash
                    while (firstNonSpace < lineEnd && isAsciiSpaceOrTab(rawText[firstNonSpace])) {
                        firstNonSpace++
                    }
                    // Strip up to `stripIndent` (and any `continuationDedentColumns`) on
                    // whitespace-only lines too, matching OpenJDK's `JavaTokenizer` inside
                    // fenced/indented code blocks.
                    var contentStart = (afterSlash + stripIndent).coerceAtMost(firstNonSpace)
                    if (continuationDedentColumns > 0 && contentStart < firstNonSpace) {
                        var col = 0
                        var splitTab = false
                        while (contentStart < firstNonSpace && col < continuationDedentColumns) {
                            when (rawText[contentStart]) {
                                ' ' -> {
                                    col++
                                    contentStart++
                                }
                                '\t' -> {
                                    val width = LineCursor.tabWidthAt(col)
                                    if (col + width > continuationDedentColumns) {
                                        splitTab = true
                                        break
                                    }
                                    col += width
                                    contentStart++
                                }
                                else -> break
                            }
                        }
                        if (
                            splitTab ||
                                (col == continuationDedentColumns &&
                                    col % 4 != 0 &&
                                    containsTab(rawText, contentStart, firstNonSpace))
                        ) {
                            // Expanding remaining leading whitespace preserves CommonMark
                            // 4-column tab stops after a non-multiple-of-4 dedent (matching
                            // Stage 1) while keeping `toRawOffset` exact on content characters.
                            while (contentStart < firstNonSpace) {
                                col +=
                                    if (rawText[contentStart] == '\t') {
                                        LineCursor.tabWidthAt(col)
                                    } else {
                                        1
                                    }
                                contentStart++
                            }
                            lineVirtualSpaces = col - continuationDedentColumns
                            repeat(lineVirtualSpaces) { sb.append(' ') }
                        }
                    }
                    rawContentStarts.add(contentStart)
                    sb.append(rawText, contentStart, lineEnd)
                }
                if (lineVirtualSpaces > 0) {
                    val list =
                        virtualLeadingSpaces
                            ?: IntArrayList().also { created ->
                                repeat(lineIndex) { created.add(0) }
                                virtualLeadingSpaces = created
                            }
                    list.add(lineVirtualSpaces)
                } else {
                    virtualLeadingSpaces?.add(0)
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
                virtualLeadingSpaces = virtualLeadingSpaces?.toIntArray(),
            )
        }

        /** Returns `true` if `[startInclusive, endExclusive)` of [text] contains `'\t'`. */
        private fun containsTab(text: String, startInclusive: Int, endExclusive: Int): Boolean {
            for (i in startInclusive until endExclusive) {
                if (text[i] == '\t') return true
            }
            return false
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

/**
 * Compute normalized leading visual indentation (with 4-column tab stops, after stripping `///` and
 * [stripIndent]) of the raw line containing [offset] in `[startInclusive, endExclusive)` of
 * [rawText].
 */
internal fun computeRawLineLeadingIndent(
    rawText: String,
    offset: Int,
    stripIndent: Int,
    startInclusive: Int = 0,
    endExclusive: Int = rawText.length,
): Int {
    var lineStart = offset
    while (
        lineStart > startInclusive &&
            rawText[lineStart - 1] != '\n' &&
            rawText[lineStart - 1] != '\r'
    ) {
        lineStart--
    }
    val lineEnd = findLineEnd(rawText, offset, endExclusive)
    val contentStart = findRawLineContentStart(rawText, lineStart, lineEnd, stripIndent)
    var col = 0
    var i = contentStart
    while (i < offset && isAsciiSpaceOrTab(rawText[i])) {
        col += if (rawText[i] == '\t') LineCursor.tabWidthAt(col) else 1
        i++
    }
    return col
}
