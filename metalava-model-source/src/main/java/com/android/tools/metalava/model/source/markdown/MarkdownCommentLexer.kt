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

import com.android.tools.metalava.model.parser.Token
import com.android.tools.metalava.model.source.doc.AbstractBlockTagLexer
import com.android.tools.metalava.model.source.doc.DocCommentTokenType
import com.android.tools.metalava.model.source.doc.DocumentationIssueReporter

/**
 * Zero-copy, code-block-aware Stage 1 coarse lexer operating directly on raw JEP 467 `///` Markdown
 * documentation comments.
 *
 * Emits the exact same [DocCommentTokenType] token stream as
 * [com.android.tools.metalava.model.source.doc.DocCommentLexer] — with exact 0-based raw source
 * offsets — so [com.android.tools.metalava.model.source.doc.DocCommentParser] can partition
 * Markdown comments into main descriptions and block tag sections without allocating a normalized
 * copy or offset tables in Stage 1.
 *
 * Suppresses `@tag` recognition inside:
 * - Fenced code blocks (` ``` ` / `~~~`).
 * - Indented code blocks (`>= 4` columns when not continuing a paragraph, including after ATX
 *   headings, Setext heading underlines, and thematic breaks).
 * - Multi-line inline backtick code spans (when a matching closing run exists before a blank line
 *   or paragraph-interrupting block construct).
 * - Backslash-escaped prefixes such as `\@param`.
 *
 * @param text raw `///` Markdown comment text (supporting `\r\n`, `\n`, and `\r` line endings).
 * @param startInclusive inclusive start offset in [text].
 * @param endExclusive exclusive end offset in [text].
 * @param reporter reporter receiving exact 0-based offsets in [text].
 * @param stripIndent JEP 467 common incidental leading whitespace count computed via
 *   [NormalizedMarkdownText.computeStripIndent].
 */
internal class MarkdownCommentLexer(
    text: String,
    startInclusive: Int = 0,
    endExclusive: Int = text.length,
    reporter: DocumentationIssueReporter = DocumentationIssueReporter.THROWING,

    /**
     * JEP 467 common incidental leading horizontal whitespace count stripped from each non-blank
     * `///` line before computing normalized column indentation.
     */
    private val stripIndent: Int =
        NormalizedMarkdownText.computeStripIndent(text, startInclusive, endExclusive),
) :
    AbstractBlockTagLexer(
        text,
        startInclusive,
        endExclusive,
        reporter,
    ) {
    override fun skipLeadingLineMargin() {
        index = skipRawLinePrefix(text, index, endExclusive)
    }

    /** Reusable line cursor reset on each line scanned by [tokenizeDescription]. */
    private val lineCursor: LineCursor = LineCursor(text)

    /** Reusable line cursor used by [hasMatchingBacktickRun] for lookahead. */
    private val lookaheadCursor: LineCursor = LineCursor(text)

    /** Backtick count of an active multi-line inline code span (`0` when none). */
    private var scanCodeSpanTickCount: Int = 0

    /**
     * Scans description text until the next line-starting block tag (outside code blocks/spans) or
     * [endExclusive], respecting fenced/indented code blocks, headings, thematic breaks, and
     * multi-line inline code spans.
     */
    override fun tokenizeDescription(): Token {
        // `tokenizeIfAfterTrueBranch()` sets `atLineStart = true` after crossing a newline and
        // consuming the line margin and horizontal whitespace; rewind to the true raw line start.
        if (atLineStart) {
            while (index > startInclusive && text[index - 1] != '\n' && text[index - 1] != '\r') {
                index--
            }
        }
        val descStart = index
        scanCodeSpanTickCount = 0
        var inParagraph = false
        var fenceChar = '\u0000'
        var fenceLen = 0

        while (index < endExclusive) {
            val isMidLineOpening = !atLineStart
            atLineStart = true
            val lineStart = index
            val lineEnd = findLineEnd(lineStart)
            val contentStart =
                if (isMidLineOpening) {
                    lineStart
                } else {
                    findRawLineContentStart(text, lineStart, lineEnd, stripIndent)
                }
            val cursor = lineCursor
            cursor.reset(contentStart, lineEnd)

            // Inside a fenced code block: only a matching closing fence can end it; all `@tag`
            // characters inside are literal code.
            if (fenceChar != '\u0000') {
                if (isClosingFenceLine(cursor, fenceChar, fenceLen, maxIndent = 3)) {
                    fenceChar = '\u0000'
                    fenceLen = 0
                    inParagraph = false
                }
                advancePastLineEnd(lineEnd)
                continue
            }

            // Blank line resets paragraph and multi-line inline code span state (CommonMark code
            // spans cannot cross paragraph boundaries).
            if (cursor.isBlankFromHere()) {
                inParagraph = false
                scanCodeSpanTickCount = 0
                advancePastLineEnd(lineEnd)
                continue
            }

            // Determine whether this line starts an indented code block.
            val relativeIndent = cursor.indentToNextNonSpace()
            val isIndentedCodeLine =
                !isMidLineOpening &&
                    !inParagraph &&
                    scanCodeSpanTickCount == 0 &&
                    relativeIndent >= 4

            if (isIndentedCodeLine) {
                // Indented code block suppresses block tags.
                advancePastLineEnd(lineEnd)
                continue
            }

            // Check for top-level `@tag` block tags when not inside an inline code span.
            if (!isMidLineOpening && scanCodeSpanTickCount == 0) {
                val firstNonSpace = cursor.nextNonSpaceOffset()
                val atOffset = if (isBlockTagAt(firstNonSpace)) firstNonSpace else -1

                if (atOffset >= 0) {
                    val trimmedEnd = trimTrailingRawLines(descStart, lineStart)
                    index = atOffset
                    mode = BlockTagLexerMode.BLOCK_TAG_START
                    return if (trimmedEnd > descStart) {
                        createToken(
                            DocCommentTokenType.DESCRIPTION,
                            descStart,
                            trimmedEnd,
                        )
                    } else {
                        tokenizeBlockTagStart()
                    }
                }
            }

            // Check for thematic breaks, Setext heading underlines, fenced code blocks, and ATX
            // headings when not continuing a multi-line code span.
            var openedFence = false
            var lineBreaksParagraph = false
            if (scanCodeSpanTickCount == 0) {
                val indent = cursor.indentToNextNonSpace()
                if (indent <= 3) {
                    val saved = cursor.save()
                    cursor.advanceToNextNonSpace()
                    if (!cursor.isAtEnd) {
                        if (isThematicBreak(cursor)) {
                            inParagraph = false
                            lineBreaksParagraph = true
                        } else if (inParagraph && matchSetextUnderline(cursor) != 0) {
                            inParagraph = false
                            lineBreaksParagraph = true
                        } else {
                            val opened = matchOpeningFenceHeader(cursor)
                            if (opened >= 0L) {
                                fenceChar = (opened ushr 32).toInt().toChar()
                                fenceLen = opened.toInt()
                                inParagraph = false
                                openedFence = true
                            } else if (matchAtxHeadingLevel(cursor) != 0) {
                                lineBreaksParagraph = true
                            }
                        }
                    }
                    cursor.restore(saved)
                }
            }

            if (openedFence) {
                advancePastLineEnd(lineEnd)
                continue
            }

            inParagraph = !lineBreaksParagraph

            // Scan inline code spans and backslash escapes on the line. Bound
            // backtick lookahead to `lineEnd` on single-line leaf blocks (such as ATX headings) so
            // an unmatched backtick cannot cross onto subsequent lines.
            index = cursor.offset
            val codeSpanEndExclusive = if (lineBreaksParagraph) lineEnd else endExclusive
            scanInlineLine(
                lineEnd = lineEnd,
                codeSpanEndExclusive = codeSpanEndExclusive,
            )
            advancePastLineEnd(lineEnd)
        }

        val trimmedEnd = trimTrailingRawLines(descStart, endExclusive)
        return if (trimmedEnd > descStart) {
            createToken(
                DocCommentTokenType.DESCRIPTION,
                descStart,
                trimmedEnd,
            )
        } else {
            Token.NONE
        }
    }

    /**
     * Scans characters from [index] up to [lineEnd], updating [scanCodeSpanTickCount] in place.
     * Backtick code-span lookahead is bounded by [codeSpanEndExclusive].
     */
    private fun scanInlineLine(
        lineEnd: Int,
        codeSpanEndExclusive: Int,
    ) {
        while (index < lineEnd) {
            val c = text[index]
            if (scanCodeSpanTickCount > 0) {
                if (c == '`') {
                    val runStart = index
                    while (index < lineEnd && text[index] == '`') {
                        index++
                    }
                    if (index - runStart == scanCodeSpanTickCount) {
                        scanCodeSpanTickCount = 0
                    }
                } else {
                    index++
                }
                continue
            }

            when (c) {
                '\\' -> {
                    // Backslash escapes ASCII punctuation (e.g. `` \` ``, `\@`).
                    if (index + 1 < lineEnd && isAsciiPunctuation(text[index + 1])) {
                        index += 2
                    } else {
                        index++
                    }
                }
                '`' -> {
                    val runStart = index
                    while (index < lineEnd && text[index] == '`') {
                        index++
                    }
                    val tickCount = index - runStart
                    if (
                        hasMatchingBacktickRun(
                            fromOffset = index,
                            tickCount = tickCount,
                            limit = codeSpanEndExclusive,
                        )
                    ) {
                        scanCodeSpanTickCount = tickCount
                    }
                }
                else -> index++
            }
        }
    }

    /**
     * Returns `true` if a matching run of exactly [tickCount] backticks occurs starting at or after
     * [fromOffset] before the next blank `///` line, paragraph-interrupting block construct, or
     * [limit].
     */
    private fun hasMatchingBacktickRun(
        fromOffset: Int,
        tickCount: Int,
        limit: Int,
    ): Boolean {
        var i = fromOffset
        while (i < limit) {
            val c = text[i]
            if (c == '`') {
                val runStart = i
                while (i < limit && text[i] == '`') {
                    i++
                }
                if (i - runStart == tickCount) return true
            } else if (c == '\n' || c == '\r') {
                val nextLineStart = nextLineStartAfter(i)
                if (nextLineStart >= limit) return false
                val nextLineEnd = minOf(findLineEnd(nextLineStart), limit)
                val nextContentStart =
                    findRawLineContentStart(text, nextLineStart, nextLineEnd, stripIndent)

                // Stop at a blank line because CommonMark code spans cannot span paragraphs.
                if (nextContentStart == nextLineEnd) return false

                val cursor = lookaheadCursor
                cursor.reset(nextContentStart, nextLineEnd)
                if (cursor.isBlankFromHere()) return false

                // Stop at any paragraph-interrupting block construct because CommonMark parses
                // block structure before inline code spans.
                if (cursor.indentToNextNonSpace() <= 3) {
                    val saved = cursor.save()
                    cursor.advanceToNextNonSpace()
                    val interruptsParagraph =
                        isThematicBreak(cursor) ||
                            matchSetextUnderline(cursor) != 0 ||
                            matchOpeningFenceHeader(cursor) >= 0L ||
                            matchAtxHeadingLevel(cursor) != 0
                    cursor.restore(saved)
                    if (interruptsParagraph) return false
                }
                i = cursor.offset
            } else {
                i++
            }
        }
        return false
    }

    /**
     * Find the exclusive end offset of the raw line containing [from] (stopping at `\n` or `\r`).
     */
    private fun findLineEnd(from: Int): Int = findLineEnd(text, from, endExclusive)

    /** Return the offset immediately past [lineEnd] and its `\r\n`, `\n`, or `\r` terminator. */
    private fun nextLineStartAfter(lineEnd: Int): Int =
        when {
            lineEnd >= endExclusive -> endExclusive
            text[lineEnd] == '\r' && lineEnd + 1 < endExclusive && text[lineEnd + 1] == '\n' ->
                lineEnd + 2
            text[lineEnd] == '\n' || text[lineEnd] == '\r' -> lineEnd + 1
            else -> lineEnd
        }

    /** Advance [index] past [lineEnd] and its `\r\n`, `\n`, or `\r` terminator if present. */
    private fun advancePastLineEnd(lineEnd: Int) {
        index = nextLineStartAfter(lineEnd)
    }

    /**
     * Returns the exclusive end index of `[descStart, limit)` after trimming trailing whitespace,
     * line terminators, and trailing blank `///` lines so empty descriptions or trailing blank
     * `///` separator lines before block tags are not included in the `DESCRIPTION` slice.
     */
    private fun trimTrailingRawLines(descStart: Int, limit: Int): Int {
        var end = limit
        while (end > descStart) {
            while (end > descStart && text[end - 1].isWhitespace()) {
                end--
            }
            if (end <= descStart) break

            // Check whether the line ending at `end` is a blank `///` line starting at a raw line
            // boundary >= `descStart`.
            var lineStart = end
            while (
                lineStart > descStart && text[lineStart - 1] != '\n' && text[lineStart - 1] != '\r'
            ) {
                lineStart--
            }
            val atRawLineStart =
                lineStart == startInclusive ||
                    text[lineStart - 1] == '\n' ||
                    text[lineStart - 1] == '\r'
            if (
                atRawLineStart && findRawLineContentStart(text, lineStart, end, stripIndent) == end
            ) {
                end = lineStart
            } else {
                break
            }
        }
        return end
    }
}
