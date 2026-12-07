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

import com.android.tools.metalava.model.source.doc.isAsciiLetter
import com.android.tools.metalava.model.source.markdown.GfmTableBlock.TableAlignment
import java.util.Locale
import org.commonmark.node.Block
import org.commonmark.node.CustomBlock
import org.commonmark.node.CustomNode
import org.commonmark.node.SourceSpan
import org.commonmark.parser.InlineParser
import org.commonmark.parser.SourceLine
import org.commonmark.parser.SourceLines
import org.commonmark.parser.block.AbstractBlockParser
import org.commonmark.parser.block.AbstractBlockParserFactory
import org.commonmark.parser.block.BlockContinue
import org.commonmark.parser.block.BlockStart
import org.commonmark.parser.block.MatchedBlockParser
import org.commonmark.parser.block.ParserState

/**
 * Custom CommonMark [CustomBlock] representing a GFM §4.10 pipe table with exact per-cell offset
 * mapping. Its direct children are [GfmTableRow] nodes (the first row is the header row), each
 * containing [GfmTableCell] children.
 *
 * Used instead of `org.commonmark:commonmark-ext-gfm-tables`'s internal `TableBlockParser` to:
 * 1. Preserve exact `SourceSpan` offsets after escaped pipes (`\|`) in cells (upstream
 *    `TableBlockParser.split()` collapses `\|` -> `|` into a single contiguous `SourceSpan`,
 *    shifting all subsequent inline `inputIndex` values left by 1 per `\|`),
 * 2. Keep unescaped `|` inside native Javadoc `{@code a|b}` / `{@link Foo a|b}` inline tags and
 *    backtick code spans intact without splitting cells, and
 * 3. Eliminate the second external `commonmark-ext-gfm-tables` artifact.
 */
internal class GfmTableBlock(
    /** Per-column alignments parsed from the table's delimiter row. */
    val alignments: List<TableAlignment>,
) : CustomBlock() {
    /** Column alignment declared in a GFM table delimiter row. */
    enum class TableAlignment {
        /** No explicit column alignment (`---`). */
        NONE,

        /** Left-aligned column (`:---`). */
        LEFT,

        /** Center-aligned column (`:---:`). */
        CENTER,

        /** Right-aligned column (`---:`). */
        RIGHT,
    }
}

/** Custom CommonMark [CustomNode] holding the [GfmTableCell] children of a single table row. */
internal class GfmTableRow : CustomNode()

/**
 * Custom CommonMark [CustomNode] holding the parsed inline children of a single GFM table cell
 * together with an optional piecewise offset map when escaped pipes (`\|`) were unescaped.
 */
internal class GfmTableCell(
    /**
     * Packed `[cellOffset, parseInputOffset, length]` triples mapping unescaped cell offsets back
     * to the enclosing document's input offsets, or `null` when the cell had no `\|` escapes and
     * its children already carry exact document offsets.
     */
    val cellOffsetMap: IntArray?,
) : CustomNode()

/**
 * GFM §4.10 pipe table [AbstractBlockParser] registered via [Factory] on `org.commonmark`'s
 * [org.commonmark.parser.Parser].
 */
internal class GfmTableBlockParser
private constructor(
    /** Per-column alignments from the delimiter row. */
    private val alignments: List<TableAlignment>,

    /** Header cell slices split from the replaced paragraph line. */
    private val headerSlices: List<CellSlice>,

    /** Source span of the replaced header row line, or `null` when unavailable. */
    headerSourceSpan: SourceSpan?,

    /** Provider returning the active [CommonMarkParseState] for the current thread. */
    private val parseStateProvider: () -> CommonMarkParseState?,
) : AbstractBlockParser() {
    /** Custom AST block node populated during [parseInlines]. */
    private val tableBlock =
        GfmTableBlock(alignments).apply { headerSourceSpan?.let { addSourceSpan(it) } }

    /** Raw body row lines accumulated after the delimiter row. */
    private val bodyRowLines = ArrayList<SourceLine>()

    /** `true` once [addLine] has consumed the delimiter line that opened this table. */
    private var seenSeparatorLine = false

    override fun getBlock(): Block = tableBlock

    override fun canHaveLazyContinuationLines(): Boolean = false

    override fun tryContinue(state: ParserState): BlockContinue? {
        if (state.isBlank) return BlockContinue.none()
        if (state.indent < 4) {
            val content = state.line.content.toString()
            if (startsInterruptingBlock(content, state.nextNonSpaceIndex)) {
                return BlockContinue.none()
            }
        }
        // Advance to `nextNonSpaceIndex` rather than `state.index` so partially-consumed tabs
        // (e.g. `>\t| ... |`) always clear `columnIsInTab` identically across `commonmark` 0.31.0+
        // and Google3-patched 0.33.0 (where `atIndex(state.index)` behavior diverges on commit
        // 94a7b203).
        return BlockContinue.atIndex(state.nextNonSpaceIndex)
    }

    override fun addLine(line: SourceLine) {
        if (!seenSeparatorLine) {
            seenSeparatorLine = true
            return
        }
        bodyRowLines.add(line)
    }

    override fun parseInlines(inlineParser: InlineParser) {
        val columnCount = alignments.size
        val headerRow = GfmTableRow()
        for (slice in headerSlices) {
            headerRow.appendChild(parseCell(slice, inlineParser))
        }
        tableBlock.appendChild(headerRow)

        for (rowLine in bodyRowLines) {
            val rawCells = splitRow(rowLine)
            val bodyRow = GfmTableRow()
            for (col in 0 until columnCount) {
                if (col < rawCells.size) {
                    bodyRow.appendChild(parseCell(rawCells[col], inlineParser))
                } else {
                    bodyRow.appendChild(GfmTableCell(cellOffsetMap = null))
                }
            }
            tableBlock.appendChild(bodyRow)
        }
    }

    /** Parse inline content for a single [slice], installing [CellSlice.offsetMap] if needed. */
    private fun parseCell(slice: CellSlice, inlineParser: InlineParser): GfmTableCell {
        val cellNode = GfmTableCell(slice.offsetMap)
        if (slice.text.isEmpty()) return cellNode

        val state = parseStateProvider()
        val offsetMap = slice.offsetMap
        if (offsetMap == null) {
            val span = SourceSpan.of(0, 0, slice.sourceStart, slice.text.length)
            inlineParser.parse(SourceLines.of(SourceLine.of(slice.text, span)), cellNode)
        } else {
            val span = SourceSpan.of(0, 0, 0, slice.text.length)
            if (state != null) {
                state.withOffsetMap(offsetMap) {
                    inlineParser.parse(SourceLines.of(SourceLine.of(slice.text, span)), cellNode)
                }
            } else {
                inlineParser.parse(SourceLines.of(SourceLine.of(slice.text, span)), cellNode)
            }
        }
        return cellNode
    }

    /** Trimmed cell text and exact offset mapping extracted from a GFM table row. */
    private class CellSlice(
        /** Trimmed cell text with `\|` unescaped to `|`. */
        val text: String,

        /**
         * Document `inputIndex` of the first character of [text] (used when [offsetMap] is null).
         */
        val sourceStart: Int,

        /** Packed `[dstStart, srcStart, len]` segments when `\|` was unescaped, or `null`. */
        val offsetMap: IntArray?,
    )

    /** [AbstractBlockParserFactory] matching GFM §4.10 pipe tables. */
    class Factory(
        /** Provider returning the active [CommonMarkParseState] for the current thread. */
        private val parseStateProvider: () -> CommonMarkParseState?,
    ) : AbstractBlockParserFactory() {
        override fun tryStart(
            state: ParserState,
            matchedBlockParser: MatchedBlockParser,
        ): BlockStart? {
            if (state.isBlank || state.indent >= 4) return BlockStart.none()
            val paragraphLines = matchedBlockParser.paragraphLines.lines
            if (paragraphLines.isEmpty()) return BlockStart.none()

            val headerLine = paragraphLines[paragraphLines.lastIndex]

            val lineContent = state.line.content.toString()
            val alignments =
                parseDelimiterRow(lineContent, state.nextNonSpaceIndex, lineContent.length)
                    ?: return BlockStart.none()

            val headerCells = splitRow(headerLine)
            if (headerCells.size != alignments.size) return BlockStart.none()

            val parser =
                GfmTableBlockParser(
                    alignments,
                    headerCells,
                    headerLine.sourceSpan,
                    parseStateProvider,
                )
            return BlockStart.of(parser).atIndex(state.nextNonSpaceIndex).replaceParagraphLines(1)
        }
    }

    companion object {
        /**
         * Parse a GFM §4.10 table delimiter row (`[start, end)` in [text]), returning per-column
         * [TableAlignment]s or `null` if invalid.
         */
        private fun parseDelimiterRow(text: String, start: Int, end: Int): List<TableAlignment>? {
            var p = start
            var q = end
            while (p < q && isAsciiSpaceOrTab(text[p])) p++
            while (q > p && isAsciiSpaceOrTab(text[q - 1])) q--
            if (p >= q) return null

            var hasPipe = false
            for (i in p until q) {
                val c = text[i]
                if (c == '|') {
                    hasPipe = true
                } else if (c != '-' && c != ':' && !isAsciiSpaceOrTab(c)) {
                    return null
                }
            }
            if (!hasPipe) return null

            // Strip optional single outer leading and trailing pipe.
            if (text[p] == '|') p++
            if (q > p && text[q - 1] == '|') q--
            if (p >= q) return null

            val alignments = ArrayList<TableAlignment>()
            var cellStart = p
            while (true) {
                var cellEnd = cellStart
                while (cellEnd < q && text[cellEnd] != '|') cellEnd++

                var cStart = cellStart
                var cEnd = cellEnd
                while (cStart < cEnd && isAsciiSpaceOrTab(text[cStart])) cStart++
                while (cEnd > cStart && isAsciiSpaceOrTab(text[cEnd - 1])) cEnd--
                if (cStart >= cEnd) return null

                val leftColon = text[cStart] == ':'
                val rightColon = text[cEnd - 1] == ':'
                val dashStart = if (leftColon) cStart + 1 else cStart
                val dashEnd = if (rightColon) cEnd - 1 else cEnd
                if (dashStart >= dashEnd) return null
                for (i in dashStart until dashEnd) {
                    if (text[i] != '-') return null
                }

                alignments.add(
                    when {
                        leftColon && rightColon -> TableAlignment.CENTER
                        leftColon -> TableAlignment.LEFT
                        rightColon -> TableAlignment.RIGHT
                        else -> TableAlignment.NONE
                    }
                )

                if (cellEnd == q) break
                cellStart = cellEnd + 1
            }
            return alignments.ifEmpty { null }
        }

        /**
         * Split a GFM table row [line] into trimmed [CellSlice]s, respecting escaped `\|`, backtick
         * code spans, and balanced native Javadoc `{@tag ...}` inline tags.
         */
        private fun splitRow(line: SourceLine): List<CellSlice> {
            val text = line.content.toString()
            val span = line.sourceSpan
            val spanInputIndex = span?.inputIndex ?: 0
            // Defensive compensation in case `DocumentParser.addLine()` ever passes a line with a
            // partially-consumed tab (`text.length == span.length + extraSpaces`): since leading
            // ASCII whitespace is trimmed before any cell, subtracting `tabExtraSpaces` aligns all
            // post-tab offsets back to exact input indices.
            val tabExtraSpaces =
                if (span != null && text.length > span.length) text.length - span.length else 0
            val baseInputIndex = spanInputIndex - tabExtraSpaces
            var p = 0
            var q = text.length
            while (p < q && isAsciiSpaceOrTab(text[p])) p++
            while (q > p && isAsciiSpaceOrTab(text[q - 1])) q--

            if (p < q && text[p] == '|') p++
            if (q > p && text[q - 1] == '|' && !isEscapedPipe(text, q - 1, p)) q--

            val cells = ArrayList<CellSlice>()
            var cellStart = p
            var i = p
            var codeSpanTicks = 0
            var inlineTagDepth = 0
            var lastTickRunPos: Map<Int, Int>? = null
            var braceMatchTable: IntArray? = null
            var braceMatchBase = 0
            while (i <= q) {
                if (inlineTagDepth > 0) {
                    if (i < q) {
                        when (text[i]) {
                            '{' -> inlineTagDepth++
                            '}' -> inlineTagDepth--
                        }
                        i++
                        continue
                    }
                } else if (codeSpanTicks > 0) {
                    if (i < q) {
                        if (text[i] == '`') {
                            val runStart = i
                            while (i < q && text[i] == '`') i++
                            if (i - runStart == codeSpanTicks) {
                                codeSpanTicks = 0
                            }
                        } else {
                            i++
                        }
                        continue
                    }
                } else if (i < q) {
                    val c = text[i]
                    if (
                        c == '\\' &&
                            i + 1 < q &&
                            (text[i + 1] == '\\' ||
                                text[i + 1] == '|' ||
                                text[i + 1] == '`' ||
                                text[i + 1] == '{')
                    ) {
                        i += 2
                        continue
                    }
                    if (c == '`') {
                        val runStart = i
                        while (i < q && text[i] == '`') i++
                        val ticks = i - runStart
                        val tickPosMap =
                            lastTickRunPos
                                ?: buildLastTickRunPositions(text, i, q).also {
                                    lastTickRunPos = it
                                }
                        if ((tickPosMap[ticks] ?: -1) >= i) {
                            codeSpanTicks = ticks
                        }
                        continue
                    }
                    if (c == '{' && isStrictInlineTagStartAt(text, i, q)) {
                        val table =
                            braceMatchTable
                                ?: run {
                                    braceMatchBase = i
                                    buildMatchingCloseBraces(text, i, q).also {
                                        braceMatchTable = it
                                    }
                                }
                        if (table[i - braceMatchBase] >= 0) {
                            inlineTagDepth = 1
                            i += 2
                            continue
                        }
                    }
                }

                if (i == q || text[i] == '|') {
                    cells.add(buildCellSlice(text, baseInputIndex, spanInputIndex, cellStart, i))
                    cellStart = i + 1
                }
                i++
            }
            return cells
        }

        /**
         * Build a [CellSlice] for `[rawStart, rawEnd)` of [text], trimming outer spaces/tabs and
         * unescaping odd-backslash `\|` -> `|` with exact piecewise offset mapping.
         */
        private fun buildCellSlice(
            text: String,
            baseInputIndex: Int,
            minInputIndex: Int,
            rawStart: Int,
            rawEnd: Int,
        ): CellSlice {
            var start = rawStart
            var end = rawEnd
            while (start < end && isAsciiSpaceOrTab(text[start])) start++
            while (end > start && isAsciiSpaceOrTab(text[end - 1])) end--
            if (start >= end) {
                return CellSlice(
                    text = "",
                    sourceStart = maxOf(minInputIndex, baseInputIndex + start),
                    offsetMap = null,
                )
            }

            // Fast path: check whether any odd-backslash `\|` appears in `[start, end)`.
            var hasEscapedPipe = false
            var scan = start
            while (scan < end) {
                if (text[scan] == '\\' && scan + 1 < end) {
                    when (text[scan + 1]) {
                        '\\' -> scan += 2
                        '|' -> {
                            hasEscapedPipe = true
                            break
                        }
                        else -> scan++
                    }
                } else {
                    scan++
                }
            }
            if (!hasEscapedPipe) {
                return CellSlice(
                    text = text.substring(start, end),
                    sourceStart = baseInputIndex + start,
                    offsetMap = null,
                )
            }

            val sb = StringBuilder(end - start)
            val segs = IntArray((end - start) * 3)
            var segSize = 0
            var chunkStart = start
            var i = start
            while (i < end) {
                if (text[i] == '\\' && i + 1 < end) {
                    when (text[i + 1]) {
                        '\\' -> i += 2
                        '|' -> {
                            if (i > chunkStart) {
                                segs[segSize++] = sb.length
                                segs[segSize++] = baseInputIndex + chunkStart
                                segs[segSize++] = i - chunkStart
                                sb.append(text, chunkStart, i)
                            }
                            segs[segSize++] = sb.length
                            segs[segSize++] = baseInputIndex + i + 1
                            segs[segSize++] = 1
                            sb.append('|')
                            i += 2
                            chunkStart = i
                        }
                        else -> i++
                    }
                } else {
                    i++
                }
            }
            if (chunkStart < end) {
                segs[segSize++] = sb.length
                segs[segSize++] = baseInputIndex + chunkStart
                segs[segSize++] = end - chunkStart
                sb.append(text, chunkStart, end)
            }
            return CellSlice(
                text = sb.toString(),
                sourceStart = baseInputIndex + start,
                offsetMap = segs.copyOf(segSize),
            )
        }

        /** Return `true` if `|` at [pipePos] is preceded by an odd number of backslashes. */
        private fun isEscapedPipe(s: String, pipePos: Int, minPos: Int): Boolean {
            var backslashes = 0
            var i = pipePos - 1
            while (i >= minPos && s[i] == '\\') {
                backslashes++
                i--
            }
            return (backslashes and 1) == 1
        }

        /**
         * Build a map from backtick run length to the start offset of the last run of that exact
         * length within `[from, end)` in a single `O(N)` pass so backtick lookahead is `O(1)`.
         */
        private fun buildLastTickRunPositions(
            text: String,
            from: Int,
            end: Int,
        ): Map<Int, Int> {
            val result = HashMap<Int, Int>()
            var i = from
            while (i < end) {
                if (text[i] == '`') {
                    val runStart = i
                    while (i < end && text[i] == '`') i++
                    result[i - runStart] = runStart
                } else {
                    i++
                }
            }
            return result
        }

        /**
         * Return `true` if [offset] starts a strict inline Javadoc tag `{@<letter>` (with no
         * whitespace between `@` and the tag name).
         */
        private fun isStrictInlineTagStartAt(text: String, offset: Int, limit: Int): Boolean =
            offset + 2 < limit &&
                text[offset] == '{' &&
                text[offset + 1] == '@' &&
                isAsciiLetter(text[offset + 2])

        /**
         * Compute the matching closing `}` offset for every `{` in `[from, limit)` in a single
         * `O(N)` stack pass, returning an array indexed by `offset - from` (`-1` when unmatched).
         */
        private fun buildMatchingCloseBraces(text: String, from: Int, limit: Int): IntArray {
            val len = limit - from
            val matches = IntArray(len) { -1 }
            var stack = IntArray(16)
            var top = 0
            for (i in from until limit) {
                when (text[i]) {
                    '{' -> {
                        if (top == stack.size) stack = stack.copyOf(stack.size * 2)
                        stack[top++] = i
                    }
                    '}' -> {
                        if (top > 0) {
                            val openIdx = stack[--top]
                            matches[openIdx - from] = i
                        }
                    }
                }
            }
            return matches
        }

        /**
         * Return `true` if [headerLine] paired with [delimiterLine]`[delimStart, delimEnd)` starts
         * a valid GFM §4.10 pipe table with matching column counts.
         */
        internal fun matchesTableStart(
            headerLine: String,
            delimiterLine: String,
            delimStart: Int,
            delimEnd: Int,
        ): Boolean {
            if (LineCursor(headerLine, 0, headerLine.length).isBlankFromHere()) return false
            val alignments = parseDelimiterRow(delimiterLine, delimStart, delimEnd) ?: return false
            return splitRow(SourceLine.of(headerLine, null)).size == alignments.size
        }

        /**
         * Return `true` if [line] starting at [nonSpace] (bounded by [lineEnd]) begins a CommonMark
         * block construct that interrupts a paragraph (when [interruptingParagraph] is `true`) or a
         * container/GFM §4.10 table.
         */
        internal fun startsInterruptingBlock(
            line: String,
            nonSpace: Int,
            lineEnd: Int = line.length,
            interruptingParagraph: Boolean = true,
        ): Boolean {
            if (nonSpace >= lineEnd) return true
            val cursor = LineCursor(line, nonSpace, lineEnd)
            val ch = cursor.peekChar()
            if (ch == '>') return true
            if (matchAtxHeadingLevel(cursor) > 0) return true
            if (isThematicBreak(cursor)) return true
            if (matchOpeningFenceHeader(cursor) != -1L) return true
            if (ch == '<') {
                if (matchHtmlBlockStartType1To5(cursor) > 0) return true
                if (matchesHtmlBlockType6(line, nonSpace, lineEnd)) return true
            }
            if (matchListItemMarker(cursor, interruptingParagraph = interruptingParagraph) != null)
                return true
            return false
        }

        /**
         * Return `true` if [line] at [start] (bounded by [len]) begins a CommonMark §4.6 Type 6
         * HTML block.
         */
        private fun matchesHtmlBlockType6(
            line: String,
            start: Int,
            len: Int = line.length,
        ): Boolean {
            if (start + 1 >= len || line[start] != '<') return false
            var p = start + 1
            if (line[p] == '/') p++
            val nameStart = p
            while (p < len && isHtmlTagNameChar(line[p])) p++
            if (p == nameStart) return false
            val tagName = line.substring(nameStart, p).lowercase(Locale.ROOT)
            if (tagName !in HTML_TYPE_6_TAGS) return false
            if (p == len) return true
            val next = line[p]
            return next == '>' ||
                isAsciiSpaceOrTab(next) ||
                (next == '/' && p + 1 < len && line[p + 1] == '>')
        }
    }
}
