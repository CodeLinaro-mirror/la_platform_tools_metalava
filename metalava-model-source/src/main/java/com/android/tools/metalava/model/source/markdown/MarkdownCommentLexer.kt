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
 * Recognizes line-starting `@tag` block tags while leaving backslash-escaped prefixes such as
 * `\@param` as description text. Construct-specific suppression (code blocks/spans, headings,
 * containers, HTML blocks, and inline tags) is layered on incrementally in subsequent commits.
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

    /** Scans description text until the next line-starting block tag or [endExclusive]. */
    override fun tokenizeDescription(): Token {
        // `tokenizeIfAfterTrueBranch()` sets `atLineStart = true` after crossing a newline and
        // consuming the line margin and horizontal whitespace; rewind to the true raw line start.
        if (atLineStart) {
            while (index > startInclusive && text[index - 1] != '\n' && text[index - 1] != '\r') {
                index--
            }
        }
        val descStart = index

        // If entering description mid-line (immediately after `@tagName `), skip to the next line
        // start so only line-leading block tags are recognized.
        if (!atLineStart && index < endExclusive) {
            advancePastLineEnd(findLineEnd(index))
            atLineStart = true
        }

        while (index < endExclusive) {
            val lineStart = index
            val lineEnd = findLineEnd(lineStart)
            val contentStart = findRawLineContentStart(text, lineStart, lineEnd, stripIndent)
            val cursor = lineCursor
            cursor.reset(contentStart, lineEnd)

            if (cursor.isBlankFromHere()) {
                advancePastLineEnd(lineEnd)
                continue
            }

            val firstNonSpace = cursor.nextNonSpaceOffset()
            if (isBlockTagAt(firstNonSpace)) {
                val trimmedEnd = trimTrailingRawLines(descStart, lineStart)
                index = firstNonSpace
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
