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
import com.android.tools.metalava.model.source.doc.isHorizontalWhitespace

/** Open Markdown block container tracked during Stage 1 block-tag lexing. */
private sealed interface LexerContainer {
    /** Blockquote container (`>`). */
    data object BlockQuote : LexerContainer

    /**
     * List item container whose continuation content requires [requiredIndent] visual columns
     * relative to the enclosing container's starting column.
     *
     * Tracks [hasContent] and [sawInitialBlankLine] per CommonMark §5.2 so an empty list item
     * starting with a blank line closes on a subsequent blank line.
     */
    data class ListItem(
        /** Visual columns of indentation required relative to the enclosing container. */
        val requiredIndent: Int,

        /** List marker delimiter (`-`, `+`, `*`, `.`, or `)`) identifying the owning list kind. */
        val markerDelimiter: Char,

        /** Whether at least one non-blank line has appeared inside this list item. */
        var hasContent: Boolean = false,

        /** Whether the opening line of this list item was blank after its list marker. */
        var sawInitialBlankLine: Boolean = false,
    ) : LexerContainer
}

/**
 * Zero-copy, code-block-aware Stage 1 coarse lexer operating directly on raw JEP 467 `///` Markdown
 * documentation comments.
 *
 * Emits the exact same [DocCommentTokenType] token stream as
 * [com.android.tools.metalava.model.source.doc.DocCommentLexer] — with exact 0-based raw source
 * offsets — so [com.android.tools.metalava.model.source.doc.DocCommentParser] can partition
 * Markdown comments into main descriptions, block tag sections, and conditional `@if` block tags
 * without allocating a normalized copy or offset tables in Stage 1.
 *
 * Suppresses `@tag`, `:@tag`, `@if`, and closing `}` recognition inside matched blockquotes (`>`)
 * and list items, and also suppresses `{@...}` inside:
 * - Fenced code blocks (` ``` ` / `~~~`), including fences nested inside blockquotes or lists.
 * - Indented code blocks (`>= containerIndent + 4` columns when not continuing a paragraph,
 *   including after ATX headings, Setext heading underlines, thematic breaks, and closed HTML
 *   blocks).
 * - CommonMark §4.6 HTML block Types 1–5 (`<pre>`/`<script>`/`<style>`/`<textarea>`, `<!--`, `<?`,
 *   `<!<ascii-letter>`, `<![CDATA[`), which have explicit closing delimiters. HTML block Types 6–7
 *   and §4.7 link reference definitions are intentionally not suppressed in Stage 1 so block tags
 *   immediately following tags such as `<p>...</p>` without a blank line remain recognized.
 * - Multi-line inline backtick code spans (when a matching closing run exists before a blank line
 *   or paragraph-interrupting block construct).
 * - Backslash-escaped prefixes such as `\@param` (outside `{@...}` inline tags).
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

    override fun onBlockTagStarted(tagStartOffset: Int) {
        // Track the leading indentation of the line containing `:`/`@` inside `@if` branches so
        // subsequent indented `:@tag` lines are not misclassified as indented code blocks, while
        // same-line `@if (...) { :@tag` keeps the enclosing line's indentation.
        sectionBaseIndent = if (ifDepth > 0) leadingIndentOfLineContaining(tagStartOffset) else 0
    }

    override fun onIfTransitionToDescription() {
        sectionBaseIndent = 0
    }

    /**
     * Base visual column of the current description section (0 for top-level descriptions and
     * top-level block tags, or the leading line indentation of the line containing `:`/`@` for a
     * block tag inside `@if { ... }`).
     */
    private var sectionBaseIndent: Int = 0

    /** Reusable line cursor reset on each line scanned by [tokenizeDescription]. */
    private val lineCursor: LineCursor = LineCursor(text)

    /** Reusable line cursor used by [hasMatchingBacktickRun] for lookahead. */
    private val lookaheadCursor: LineCursor = LineCursor(text)

    /** Backtick count of an active multi-line inline code span (`0` when none). */
    private var scanCodeSpanTickCount: Int = 0

    /** Nesting depth of open `{@...}` inline tags during [tokenizeDescription]. */
    private var scanInlineTagBraceDepth: Int = 0

    /**
     * Nesting depth of open `{ ... }` braces inside an `@if` branch during [tokenizeDescription].
     */
    private var scanBranchBraceDepth: Int = 0

    /**
     * Scans forward from [index] until the next top-level line-starting block tag, a mid-line
     * `:@<tag>` (or `:@if`) preceded by horizontal whitespace outside open Markdown containers when
     * [ifDepth] > 0 and braces are balanced, the closing `}` of an enclosing `@if` branch (when
     * [ifDepth] > 0 and braces are balanced), or [endExclusive], respecting Markdown containers,
     * fenced/indented code blocks, and inline code spans.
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
        scanBranchBraceDepth = 0
        scanInlineTagBraceDepth = 0
        scanCodeSpanTickCount = 0
        var inParagraph = false
        var fenceChar = '\u0000'
        var fenceLen = 0
        var htmlBlockType = 0
        val containers = ArrayList<LexerContainer>()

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

            var allowBlockStructure = scanInlineTagBraceDepth == 0

            // Match existing open Markdown containers (blockquotes and list items) from outer to
            // inner.
            val matchedContainers =
                if (isMidLineOpening) {
                    0
                } else {
                    matchExistingContainers(
                        cursor = cursor,
                        containers = containers,
                        rootBaseIndent = sectionBaseIndent,
                        updateListItemContent = true,
                    )
                }

            // Defer popping unmatched inner containers on lazy paragraph continuation lines until
            // a blank line, active fence/HTML closure, block tag, or new block starter closes the
            // paragraph.
            val allContainersMatched = matchedContainers == containers.size
            var unmatchedClosed = allContainersMatched
            if (
                !allContainersMatched &&
                    (!inParagraph || fenceChar != '\u0000' || htmlBlockType != 0)
            ) {
                if (fenceChar != '\u0000') {
                    fenceChar = '\u0000'
                    fenceLen = 0
                }
                if (htmlBlockType != 0) {
                    htmlBlockType = 0
                }
                popContainersTo(containers, matchedContainers)
                unmatchedClosed = true
            }

            // Inside a fenced code block: only a matching closing fence can end it; all `@tag`,
            // `}`, and `{@...}` characters inside are literal code.
            if (fenceChar != '\u0000') {
                val maxCloseIndent = (if (containers.isEmpty()) sectionBaseIndent else 0) + 3
                if (isClosingFenceLine(cursor, fenceChar, fenceLen, maxCloseIndent)) {
                    fenceChar = '\u0000'
                    fenceLen = 0
                    inParagraph = false
                }
                advancePastLineEnd(lineEnd)
                continue
            }

            // Inside a CommonMark §4.6 HTML block (Types 1–5): only its explicit closing delimiter
            // ends it; blank lines do not close it, and `@tag`, `}`, and `{@...}` inside are
            // literal HTML.
            if (htmlBlockType != 0) {
                if (matchesHtmlBlockEndType1To5(htmlBlockType, text, cursor.offset, lineEnd)) {
                    htmlBlockType = 0
                    inParagraph = false
                }
                advancePastLineEnd(lineEnd)
                continue
            }

            // Blank line resets paragraph and multi-line inline code span state (CommonMark code
            // spans cannot cross paragraph boundaries) and closes any deferred unmatched
            // containers.
            if (cursor.isBlankFromHere()) {
                if (!unmatchedClosed) {
                    popContainersTo(containers, matchedContainers)
                }
                inParagraph = false
                scanCodeSpanTickCount = 0
                advancePastLineEnd(lineEnd)
                continue
            }

            // After a blank line, if an open inline tag has no closing `}` before `endExclusive`,
            // recover before checking indented code or block starters so post-blank code blocks
            // and containers are not bypassed (matching Stage 2 `maskInlineTagBlankLines()`).
            if (
                !isMidLineOpening &&
                    !inParagraph &&
                    scanCodeSpanTickCount == 0 &&
                    scanInlineTagBraceDepth > 0 &&
                    !allowBlockStructure &&
                    !hasClosingInlineBrace(
                        cursor.offset,
                        scanInlineTagBraceDepth,
                        scanBranchBraceDepth,
                    )
            ) {
                if (ifDepth > 0) {
                    scanBranchBraceDepth -= scanInlineTagBraceDepth
                }
                scanInlineTagBraceDepth = 0
                popContainersTo(containers, matchedContainers)
                unmatchedClosed = true
                allowBlockStructure = true
            }

            // Determine whether this line starts an indented code block relative to the active
            // container (or section base indent).
            val relativeIndent = cursor.indentToNextNonSpace()
            val effectiveBaseIndent = if (containers.isEmpty()) sectionBaseIndent else 0
            val isIndentedCodeLine =
                !isMidLineOpening &&
                    !inParagraph &&
                    scanCodeSpanTickCount == 0 &&
                    allowBlockStructure &&
                    relativeIndent >= effectiveBaseIndent + 4

            if (isIndentedCodeLine) {
                // Indented code block suppresses block tags, closing `}`, and inline tags.
                advancePastLineEnd(lineEnd)
                continue
            }

            // Check for top-level block tags (`@tag`, `:@tag`, `@if`, `:@if`) and `@if` closing
            // `}` when no open container matched on this line and not inside an inline code span.
            if (!isMidLineOpening && matchedContainers == 0 && scanCodeSpanTickCount == 0) {
                val firstNonSpace = cursor.nextNonSpaceOffset()
                val atOffset = if (isBlockTagAt(firstNonSpace)) firstNonSpace else -1
                val braceOffset =
                    if (ifDepth > 0 && firstNonSpace < lineEnd && text[firstNonSpace] == '}') {
                        firstNonSpace
                    } else {
                        -1
                    }

                if (scanInlineTagBraceDepth > 0) {
                    val atIfClosingBrace =
                        atOffset < 0 &&
                            braceOffset >= 0 &&
                            scanBranchBraceDepth == scanInlineTagBraceDepth
                    if (
                        (atOffset >= 0 || atIfClosingBrace) &&
                            !hasClosingInlineBrace(
                                contentStart,
                                scanInlineTagBraceDepth,
                                scanBranchBraceDepth,
                            )
                    ) {
                        // Unclosed `{@...` before a real block tag or `@if` closing `}`: reset
                        // inline tag state and close any deferred unmatched containers so the
                        // following block tag or `}` is recognized.
                        if (ifDepth > 0) {
                            scanBranchBraceDepth -= scanInlineTagBraceDepth
                        }
                        scanInlineTagBraceDepth = 0
                        popContainersTo(containers, 0)
                        unmatchedClosed = true
                        allowBlockStructure = true
                    } else {
                        if (atOffset >= 0) {
                            popContainersTo(containers, 0)
                            unmatchedClosed = true
                            reportBlockTagInsideInlineTag(atOffset)
                        }
                        // Stay inside inline tag and scan the line. Mark `inParagraph = true`
                        // because this line is non-blank.
                        inParagraph = true
                        index = contentStart
                        val emittedToken =
                            scanInlineLine(
                                descStart,
                                lineEnd,
                                containers,
                                endExclusive,
                            )
                        if (emittedToken != null) {
                            return emittedToken
                        }
                        advancePastLineEnd(lineEnd)
                        continue
                    }
                }

                if (scanInlineTagBraceDepth == 0 && scanBranchBraceDepth == 0) {
                    if (braceOffset >= 0) {
                        val trimmedEnd = trimTrailingRawLines(descStart, lineStart)
                        index = braceOffset
                        mode = BlockTagLexerMode.IF_BRANCH
                        return if (trimmedEnd > descStart) {
                            createToken(
                                DocCommentTokenType.DESCRIPTION,
                                descStart,
                                trimmedEnd,
                            )
                        } else {
                            tokenizeIfBranch()
                        }
                    }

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
            }

            // Open any new nested Markdown containers (`>` blockquotes and list items), fenced code
            // blocks, or HTML blocks (Types 1–5) on this line when not continuing a multi-line code
            // span or inline tag.
            var openedFence = false
            var openedHtmlBlock = false
            var lineBreaksParagraph = false
            if (scanCodeSpanTickCount == 0 && allowBlockStructure) {
                fun closeUnmatchedIfNeeded() {
                    if (!unmatchedClosed) {
                        popContainersTo(containers, matchedContainers)
                        unmatchedClosed = true
                    }
                }

                while (true) {
                    val containerStartCol = cursor.column
                    val activeContainerCount =
                        if (unmatchedClosed) containers.size else matchedContainers
                    val indent = cursor.indentToNextNonSpace()
                    val maxStructuralIndent =
                        (if (activeContainerCount == 0) sectionBaseIndent else 0) + 3
                    if (indent > maxStructuralIndent) break

                    val saved = cursor.save()
                    cursor.advanceToNextNonSpace()
                    if (cursor.isAtEnd) {
                        cursor.restore(saved)
                        break
                    }

                    val ch = cursor.peekChar()
                    if (ch == '>') {
                        closeUnmatchedIfNeeded()
                        cursor.advanceOneChar()
                        cursor.advanceSpacesUpTo(1)
                        containers.add(LexerContainer.BlockQuote)
                        inParagraph = false
                        continue
                    }

                    // Check thematic break BEFORE list item so `- - -` does not open nested lists.
                    if (isThematicBreak(cursor)) {
                        closeUnmatchedIfNeeded()
                        cursor.restore(saved)
                        inParagraph = false
                        lineBreaksParagraph = true
                        break
                    }

                    // Check CommonMark §4.3 Setext heading underline (`=+` / `-+`,
                    // https://spec.commonmark.org/0.30/#setext-headings) only when directly
                    // continuing an open paragraph (not a lazy container continuation). Underlines
                    // of 3+ `-` are already handled identically by `isThematicBreak(cursor)` above;
                    // this catches `=+` and 1-2 `-` underlines.
                    if (inParagraph && allContainersMatched && matchSetextUnderline(cursor) != 0) {
                        cursor.restore(saved)
                        inParagraph = false
                        lineBreaksParagraph = true
                        break
                    }

                    // Check fenced code block opening (` ``` ` or `~~~`).
                    val opened = matchOpeningFenceHeader(cursor)
                    if (opened >= 0L) {
                        closeUnmatchedIfNeeded()
                        fenceChar = (opened ushr 32).toInt().toChar()
                        fenceLen = opened.toInt()
                        inParagraph = false
                        openedFence = true
                        break
                    }

                    // Check CommonMark §4.6 HTML block Types 1–5 (explicit closing delimiter).
                    val matchedHtmlType = matchHtmlBlockStartType1To5(cursor)
                    if (matchedHtmlType != 0) {
                        closeUnmatchedIfNeeded()
                        if (
                            !matchesHtmlBlockEndType1To5(
                                matchedHtmlType,
                                text,
                                cursor.offset,
                                lineEnd
                            )
                        ) {
                            htmlBlockType = matchedHtmlType
                        }
                        inParagraph = false
                        openedHtmlBlock = true
                        break
                    }

                    // Check list item marker (`-`, `*`, `+`, or `1.` / `1)`), allowing sibling
                    // ordered (`2. `) and empty (`-`) items when the first unmatched container has
                    // the same list marker delimiter.
                    val sameListDelimiter =
                        if (unmatchedClosed) {
                            '\u0000'
                        } else {
                            unmatchedListDelimiter(containers, matchedContainers)
                        }
                    val listItem =
                        matchLexerListItem(
                            cursor = cursor,
                            containerStartCol = containerStartCol,
                            interruptingParagraph = inParagraph,
                            sameListDelimiter = sameListDelimiter,
                        )
                    if (listItem != null) {
                        closeUnmatchedIfNeeded()
                        containers.add(listItem)
                        inParagraph = false
                        continue
                    }

                    // ATX heading (`#`..`######` followed by space/tab/EOL) does not leave a
                    // paragraph open for the next line.
                    if (matchAtxHeadingLevel(cursor) != 0) {
                        closeUnmatchedIfNeeded()
                        lineBreaksParagraph = true
                    }

                    cursor.restore(saved)
                    break
                }
            }

            if (openedFence || openedHtmlBlock) {
                advancePastLineEnd(lineEnd)
                continue
            }

            // If the rest of the line is now blank or an indented code block relative to the active
            // container (or section base indent), skip inline scanning.
            val postContainerBaseIndent = if (containers.isEmpty()) sectionBaseIndent else 0
            if (
                scanCodeSpanTickCount == 0 &&
                    allowBlockStructure &&
                    (cursor.isBlankFromHere() ||
                        (!inParagraph &&
                            (!isMidLineOpening || containers.isNotEmpty()) &&
                            cursor.indentToNextNonSpace() >= postContainerBaseIndent + 4))
            ) {
                inParagraph = false
                advancePastLineEnd(lineEnd)
                continue
            }

            inParagraph = !lineBreaksParagraph

            // Scan inline code spans, backslash escapes, `{@...}` tags, and `@if` closing `}` on
            // the line. Bound backtick lookahead to `lineEnd` on single-line leaf blocks (such as
            // ATX headings) so an unmatched backtick cannot cross onto subsequent lines.
            index = cursor.offset
            val codeSpanEndExclusive = if (lineBreaksParagraph) lineEnd else endExclusive
            val emittedToken =
                scanInlineLine(
                    descStart,
                    lineEnd,
                    containers,
                    codeSpanEndExclusive,
                )
            if (emittedToken != null) {
                return emittedToken
            }
            if (lineBreaksParagraph && scanInlineTagBraceDepth > 0) {
                if (ifDepth > 0) {
                    scanBranchBraceDepth -= scanInlineTagBraceDepth
                }
                scanInlineTagBraceDepth = 0
            }
            advancePastLineEnd(lineEnd)
        }

        val trimmedEnd = trimTrailingRawLines(descStart, endExclusive)
        if (ifDepth > 0) {
            mode = BlockTagLexerMode.IF_BRANCH
        }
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
     * Scans characters from [index] up to [lineEnd], updating [scanCodeSpanTickCount],
     * [scanInlineTagBraceDepth], and [scanBranchBraceDepth] in place. Backtick code-span lookahead
     * is bounded by [codeSpanEndExclusive].
     *
     * Returns an emitted [Token] if an unbalanced `}` (outside open [containers]) closes an
     * enclosing `@if` branch mid-line or a mid-line `:@<tag>` / `:@if` (preceded by horizontal
     * whitespace, outside open [containers], when [ifDepth] > 0 and braces are balanced) starts a
     * new block tag, or `null` otherwise.
     */
    private fun scanInlineLine(
        descStart: Int,
        lineEnd: Int,
        containers: List<LexerContainer>,
        codeSpanEndExclusive: Int,
    ): Token? {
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
                    // Backslash escapes ASCII punctuation (e.g. `\{`, `` \` ``, `\@`) outside
                    // `{@...}` inline tags, matching raw balanced-`{}` scanning in Stage 2.
                    if (
                        scanInlineTagBraceDepth == 0 &&
                            index + 1 < lineEnd &&
                            isAsciiPunctuation(text[index + 1])
                    ) {
                        index += 2
                    } else {
                        index++
                    }
                }
                '`' -> {
                    if (scanInlineTagBraceDepth > 0) {
                        index++
                    } else {
                        val runStart = index
                        while (index < lineEnd && text[index] == '`') {
                            index++
                        }
                        val tickCount = index - runStart
                        if (
                            hasMatchingBacktickRun(
                                fromOffset = index,
                                tickCount = tickCount,
                                containers = containers,
                                rootBaseIndent = sectionBaseIndent,
                                limit = codeSpanEndExclusive,
                            )
                        ) {
                            scanCodeSpanTickCount = tickCount
                        }
                    }
                }
                '{' -> {
                    if (ifDepth > 0) scanBranchBraceDepth++
                    if (scanInlineTagBraceDepth > 0) {
                        scanInlineTagBraceDepth++
                        index++
                    } else if (isStrictInlineTagStartAt(text, index, endExclusive)) {
                        scanInlineTagBraceDepth++
                        index += 2
                    } else {
                        index++
                    }
                }
                '}' -> {
                    if (scanInlineTagBraceDepth > 0) {
                        scanInlineTagBraceDepth--
                    }
                    if (ifDepth > 0) {
                        if (scanBranchBraceDepth > 0) {
                            scanBranchBraceDepth--
                            index++
                        } else if (containers.isEmpty()) {
                            val trimmedEnd = trimTrailingRawLines(descStart, index)
                            mode = BlockTagLexerMode.IF_BRANCH
                            return if (trimmedEnd > descStart) {
                                createToken(
                                    DocCommentTokenType.DESCRIPTION,
                                    descStart,
                                    trimmedEnd,
                                )
                            } else {
                                tokenizeIfBranch()
                            }
                        } else {
                            index++
                        }
                    } else {
                        index++
                    }
                }
                ':' -> {
                    if (
                        ifDepth > 0 &&
                            containers.isEmpty() &&
                            scanInlineTagBraceDepth == 0 &&
                            scanBranchBraceDepth == 0 &&
                            index > startInclusive &&
                            isHorizontalWhitespace(text[index - 1]) &&
                            isColonBlockTagAt(index)
                    ) {
                        // Recognize `:@<tag>` (and nested `:@if`) pulled mid-line inside an `@if`
                        // branch outside open Markdown containers (matching `DocCommentLexer` for
                        // `google-java-format` reflow). Requiring the `:` prefix and preceding
                        // horizontal whitespace avoids splitting on bare `@` annotations/emails or
                        // `user:@host` in prose.
                        val trimmedEnd = trimTrailingRawLines(descStart, index)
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
                    index++
                }
                else -> index++
            }
        }

        return null
    }

    /**
     * Returns `true` if a matching run of exactly [tickCount] backticks occurs starting at or after
     * [fromOffset] before the next blank `///` line, paragraph-interrupting block construct (after
     * stripping active [containers] using [rootBaseIndent]), or [limit].
     */
    private fun hasMatchingBacktickRun(
        fromOffset: Int,
        tickCount: Int,
        containers: List<LexerContainer>,
        rootBaseIndent: Int,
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
                val matched =
                    matchExistingContainers(
                        cursor = cursor,
                        containers = containers,
                        rootBaseIndent = rootBaseIndent,
                        updateListItemContent = false,
                    )
                if (cursor.isBlankFromHere()) return false

                // Stop at any paragraph-interrupting block construct because CommonMark parses
                // block structure before inline code spans.
                val maxIndent = (if (matched == 0) rootBaseIndent else 0) + 3
                if (cursor.indentToNextNonSpace() <= maxIndent) {
                    val saved = cursor.save()
                    cursor.advanceToNextNonSpace()
                    val sameListDelimiter = unmatchedListDelimiter(containers, matched)
                    val interruptsParagraph =
                        cursor.peekChar() == '>' ||
                            isThematicBreak(cursor) ||
                            (matched == containers.size && matchSetextUnderline(cursor) != 0) ||
                            matchOpeningFenceHeader(cursor) >= 0L ||
                            matchAtxHeadingLevel(cursor) != 0 ||
                            matchHtmlBlockStartType1To5(cursor) != 0 ||
                            matchListItemMarker(
                                cursor = cursor,
                                interruptingParagraph = true,
                                sameListDelimiter = sameListDelimiter,
                            ) != null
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
     * Matches as many open [containers] as possible from outer to inner on [cursor] (already reset
     * to the current line's normalized content slice), returning the count of matched containers.
     *
     * When [updateListItemContent] is `true`, non-blank lines that match a
     * [LexerContainer.ListItem] mark [LexerContainer.ListItem.hasContent] as `true`.
     */
    private fun matchExistingContainers(
        cursor: LineCursor,
        containers: List<LexerContainer>,
        rootBaseIndent: Int,
        updateListItemContent: Boolean,
    ): Int {
        var matched = 0
        while (matched < containers.size) {
            when (val container = containers[matched]) {
                is LexerContainer.BlockQuote -> {
                    val baseIndent = if (matched == 0) rootBaseIndent else 0
                    val maxQuoteIndent = baseIndent + 3
                    if (cursor.indentToNextNonSpace() <= maxQuoteIndent) {
                        val saved = cursor.save()
                        cursor.advanceToNextNonSpace()
                        if (cursor.peekChar() == '>') {
                            cursor.advanceOneChar()
                            cursor.advanceSpacesUpTo(1)
                            matched++
                            continue
                        }
                        cursor.restore(saved)
                    }
                    break
                }
                is LexerContainer.ListItem -> {
                    if (cursor.isBlankFromHere()) {
                        // CommonMark §5.2: an empty list item starting with a blank line can span
                        // at most that initial blank line.
                        if (!container.hasContent && container.sawInitialBlankLine) {
                            break
                        }
                        matched++
                        continue
                    }
                    val needed = container.requiredIndent
                    if (cursor.indentToNextNonSpace() >= needed) {
                        cursor.advanceSpacesUpTo(needed)
                        if (updateListItemContent) {
                            container.hasContent = true
                        }
                        matched++
                        continue
                    }
                    break
                }
            }
        }
        return matched
    }

    /** Truncates [containers] so its size is at most [targetDepth]. */
    private fun popContainersTo(containers: MutableList<LexerContainer>, targetDepth: Int) {
        while (containers.size > targetDepth) {
            containers.removeAt(containers.lastIndex)
        }
    }

    /**
     * Returns the [LexerContainer.ListItem.markerDelimiter] of the first unmatched container at
     * [matchedContainers], or `'\u0000'` when all containers matched or that container is not a
     * list item.
     */
    private fun unmatchedListDelimiter(
        containers: List<LexerContainer>,
        matchedContainers: Int,
    ): Char =
        (containers.getOrNull(matchedContainers) as? LexerContainer.ListItem)?.markerDelimiter
            ?: '\u0000'

    /**
     * Compute normalized leading visual indentation (with 4-col tabs, after stripping
     * `///` + [stripIndent]) of the raw line containing [offset] in [text].
     */
    private fun leadingIndentOfLineContaining(offset: Int): Int =
        computeRawLineLeadingIndent(text, offset, stripIndent, startInclusive, endExclusive)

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

    /** Return `true` if `[from, to)` contains only ASCII spaces and tabs. */
    private fun isBlankRange(from: Int, to: Int): Boolean = isBlankAsciiRange(text, from, to)

    /**
     * Returns `true` if [offset] starts a colon-prefixed `:@if` tag (`:@if` followed by a
     * non-identifier char or [endExclusive]).
     */
    private fun isColonIfTagStartAt(offset: Int): Boolean =
        offset + 4 <= endExclusive &&
            text[offset] == ':' &&
            text[offset + 1] == '@' &&
            text[offset + 2] == 'i' &&
            text[offset + 3] == 'f' &&
            (offset + 4 == endExclusive || !text[offset + 4].isJavaIdentifierPart())

    /**
     * Returns `true` if open inline tag(s) starting at normalized line content offset [fromIndex]
     * have matching closing `}` brace(s) before [endExclusive] (including closing braces for any
     * enclosing `@if` branches when [ifDepth] > 0).
     *
     * Uses balanced `{}` scanning matching `DocCommentLexer`, skipping double-quoted string
     * literals inside parenthesized `:@if (<expr>)` (only while inside an active block `@if`), and
     * line-starting `@if (<expr>)` conditions.
     */
    private fun hasClosingInlineBrace(
        fromIndex: Int,
        currentInlineDepth: Int,
        currentBranchDepth: Int,
    ): Boolean {
        var depth = if (ifDepth > 0) currentBranchDepth + ifDepth else currentInlineDepth
        var conditionState = 0
        var conditionIsBlockIf = false
        var pendingBlockIfBrace = false
        var afterClosedBlockIf = false
        var blockIfBranchDepths: IntArray? = null
        var blockIfTop = 0
        var lineStart = fromIndex
        var isFirstLine = true
        while (lineStart < endExclusive) {
            val lineEnd = findLineEnd(lineStart)
            val contentStart =
                if (isFirstLine) {
                    isFirstLine = false
                    lineStart
                } else {
                    findRawLineContentStart(text, lineStart, lineEnd, stripIndent)
                }
            var i = contentStart
            if (conditionState != 0) {
                val packed = advanceIfConditionParens(text, i, lineEnd, conditionState)
                i = (packed ushr 32).toInt()
                conditionState = packed.toInt()
                if (conditionState == 0 && conditionIsBlockIf) {
                    pendingBlockIfBrace = true
                    conditionIsBlockIf = false
                }
            }
            while (i < lineEnd) {
                val ch = text[i]
                if (afterClosedBlockIf) {
                    if (ch == ' ' || ch == '\t') {
                        i++
                        continue
                    }
                    afterClosedBlockIf = false
                    if (
                        i + 4 <= lineEnd &&
                            text.regionMatches(i, "else", 0, 4) &&
                            (i + 4 == lineEnd || !text[i + 4].isJavaIdentifierPart())
                    ) {
                        pendingBlockIfBrace = true
                        i += 4
                        continue
                    }
                }
                if (pendingBlockIfBrace) {
                    if (ch == ' ' || ch == '\t') {
                        i++
                        continue
                    }
                    if (ch != '{') {
                        pendingBlockIfBrace = false
                    }
                }
                when (ch) {
                    '{' -> {
                        depth++
                        if (pendingBlockIfBrace) {
                            blockIfBranchDepths =
                                pushBlockIfDepth(blockIfBranchDepths, blockIfTop, depth)
                            blockIfTop++
                            pendingBlockIfBrace = false
                        }
                        i++
                    }
                    '}' -> {
                        if (blockIfTop > 0 && blockIfBranchDepths!![blockIfTop - 1] == depth) {
                            blockIfTop--
                            afterClosedBlockIf = true
                        }
                        depth--
                        if (depth == 0) return true
                        i++
                    }
                    ':' -> {
                        if (
                            (ifDepth > 0 || blockIfTop > 0) &&
                                (i == contentStart || isHorizontalWhitespace(text[i - 1])) &&
                                isColonIfTagStartAt(i)
                        ) {
                            val packed = advanceIfConditionParens(text, i + 4, lineEnd, -1)
                            i = (packed ushr 32).toInt()
                            conditionState = packed.toInt()
                            if (ifDepth == 0) {
                                if (conditionState == 0) {
                                    pendingBlockIfBrace = true
                                } else {
                                    conditionIsBlockIf = true
                                }
                            }
                        } else {
                            i++
                        }
                    }
                    '@' -> {
                        if (
                            isBlankRange(contentStart, i) &&
                                i + 3 <= lineEnd &&
                                text.regionMatches(i, "@if", 0, 3) &&
                                (i + 3 == lineEnd || !text[i + 3].isJavaIdentifierPart())
                        ) {
                            val packed = advanceIfConditionParens(text, i + 3, lineEnd, -1)
                            i = (packed ushr 32).toInt()
                            conditionState = packed.toInt()
                            if (ifDepth == 0) {
                                if (conditionState == 0) {
                                    pendingBlockIfBrace = true
                                } else {
                                    conditionIsBlockIf = true
                                }
                            }
                        } else {
                            i++
                        }
                    }
                    else -> i++
                }
            }
            lineStart = nextLineStartAfter(lineEnd)
        }
        return false
    }

    private fun pushBlockIfDepth(stack: IntArray?, size: Int, value: Int): IntArray {
        val target =
            when {
                stack == null -> IntArray(4)
                size == stack.size -> stack.copyOf(size * 2)
                else -> stack
            }
        target[size] = value
        return target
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

    /**
     * Match a CommonMark list item marker at [cursor] via [matchListItemMarker] and wrap it as a
     * [LexerContainer.ListItem], or return `null`.
     */
    private fun matchLexerListItem(
        cursor: LineCursor,
        containerStartCol: Int,
        interruptingParagraph: Boolean,
        sameListDelimiter: Char,
    ): LexerContainer.ListItem? {
        val matched =
            matchListItemMarker(
                cursor = cursor,
                interruptingParagraph = interruptingParagraph,
                sameListDelimiter = sameListDelimiter,
            ) ?: return null
        return LexerContainer.ListItem(
            requiredIndent = matched.afterMarkerCol + matched.padding - containerStartCol,
            markerDelimiter = matched.markerChar,
            hasContent = !matched.isBlankAfterMarker,
            sawInitialBlankLine = matched.isBlankAfterMarker,
        )
    }
}
