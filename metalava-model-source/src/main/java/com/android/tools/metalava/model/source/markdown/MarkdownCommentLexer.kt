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
 * Markdown comments into main descriptions and block tag sections without allocating a normalized
 * copy or offset tables in Stage 1.
 *
 * Suppresses `@tag` recognition inside matched blockquotes (`>`) and list items, and suppresses
 * both `@tag` and `{@...}` recognition inside:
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

    /** Reusable line cursor reset on each line scanned by [tokenizeDescription]. */
    private val lineCursor: LineCursor = LineCursor(text)

    /** Reusable line cursor used by [hasMatchingBacktickRun] for lookahead. */
    private val lookaheadCursor: LineCursor = LineCursor(text)

    /** Backtick count of an active multi-line inline code span (`0` when none). */
    private var scanCodeSpanTickCount: Int = 0

    /** Nesting depth of open `{@...}` inline tags during [tokenizeDescription]. */
    private var scanInlineTagBraceDepth: Int = 0

    /**
     * Scans description text until the next line-starting block tag (outside code blocks/spans) or
     * [endExclusive], respecting Markdown containers, fenced/indented code blocks, HTML blocks
     * (Types 1–5), multi-line inline code spans, and `{@...}` inline tags.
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

            // Inside a fenced code block: only a matching closing fence can end it; all `@tag`
            // and `{@...}` characters inside are literal code.
            if (fenceChar != '\u0000') {
                if (isClosingFenceLine(cursor, fenceChar, fenceLen, maxIndent = 3)) {
                    fenceChar = '\u0000'
                    fenceLen = 0
                    inParagraph = false
                }
                advancePastLineEnd(lineEnd)
                continue
            }

            // Inside a CommonMark §4.6 HTML block (Types 1–5): only its explicit closing delimiter
            // ends it; blank lines do not close it, and `@tag` and `{@...}` inside are literal
            // HTML.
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
                    !hasClosingInlineBrace(cursor.offset, scanInlineTagBraceDepth)
            ) {
                scanInlineTagBraceDepth = 0
                popContainersTo(containers, matchedContainers)
                unmatchedClosed = true
                allowBlockStructure = true
            }

            // Determine whether this line starts an indented code block relative to the active
            // container.
            val relativeIndent = cursor.indentToNextNonSpace()
            val isIndentedCodeLine =
                !isMidLineOpening &&
                    !inParagraph &&
                    scanCodeSpanTickCount == 0 &&
                    allowBlockStructure &&
                    relativeIndent >= 4

            if (isIndentedCodeLine) {
                // Indented code block suppresses block tags and inline tags.
                advancePastLineEnd(lineEnd)
                continue
            }

            // Check for top-level `@tag` block tags when no open container matched on this line and
            // not inside an inline code span.
            if (!isMidLineOpening && matchedContainers == 0 && scanCodeSpanTickCount == 0) {
                val firstNonSpace = cursor.nextNonSpaceOffset()
                val atOffset = if (isBlockTagAt(firstNonSpace)) firstNonSpace else -1

                if (scanInlineTagBraceDepth > 0) {
                    if (
                        atOffset >= 0 &&
                            !hasClosingInlineBrace(
                                contentStart,
                                scanInlineTagBraceDepth,
                            )
                    ) {
                        // Unclosed `{@...` before a real block tag: reset inline tag state and
                        // close any deferred unmatched containers so the following block tag is
                        // recognized.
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
                        scanInlineLine(
                            lineEnd = lineEnd,
                            containers = containers,
                            codeSpanEndExclusive = endExclusive,
                        )
                        advancePastLineEnd(lineEnd)
                        continue
                    }
                }

                if (scanInlineTagBraceDepth == 0 && atOffset >= 0) {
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
                    val indent = cursor.indentToNextNonSpace()
                    if (indent > 3) break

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
            // container, skip inline scanning.
            if (
                scanCodeSpanTickCount == 0 &&
                    allowBlockStructure &&
                    (cursor.isBlankFromHere() ||
                        (!inParagraph &&
                            (!isMidLineOpening || containers.isNotEmpty()) &&
                            cursor.indentToNextNonSpace() >= 4))
            ) {
                inParagraph = false
                advancePastLineEnd(lineEnd)
                continue
            }

            inParagraph = !lineBreaksParagraph

            // Scan inline code spans, backslash escapes, and `{@...}` tags on the line. Bound
            // backtick lookahead to `lineEnd` on single-line leaf blocks (such as ATX headings) so
            // an unmatched backtick cannot cross onto subsequent lines.
            index = cursor.offset
            val codeSpanEndExclusive = if (lineBreaksParagraph) lineEnd else endExclusive
            scanInlineLine(
                lineEnd = lineEnd,
                containers = containers,
                codeSpanEndExclusive = codeSpanEndExclusive,
            )
            if (lineBreaksParagraph) {
                scanInlineTagBraceDepth = 0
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
     * Scans characters from [index] up to [lineEnd], updating [scanCodeSpanTickCount], and
     * [scanInlineTagBraceDepth] in place. Backtick code-span lookahead is bounded by
     * [codeSpanEndExclusive].
     */
    private fun scanInlineLine(
        lineEnd: Int,
        containers: List<LexerContainer>,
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
                                limit = codeSpanEndExclusive,
                            )
                        ) {
                            scanCodeSpanTickCount = tickCount
                        }
                    }
                }
                '{' -> {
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
                    index++
                }
                else -> index++
            }
        }
    }

    /**
     * Returns `true` if a matching run of exactly [tickCount] backticks occurs starting at or after
     * [fromOffset] before the next blank `///` line, paragraph-interrupting block construct (after
     * stripping active [containers]), or [limit].
     */
    private fun hasMatchingBacktickRun(
        fromOffset: Int,
        tickCount: Int,
        containers: List<LexerContainer>,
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
                        updateListItemContent = false,
                    )
                if (cursor.isBlankFromHere()) return false

                // Stop at any paragraph-interrupting block construct because CommonMark parses
                // block structure before inline code spans.
                if (cursor.indentToNextNonSpace() <= 3) {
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
        updateListItemContent: Boolean,
    ): Int {
        var matched = 0
        while (matched < containers.size) {
            when (val container = containers[matched]) {
                is LexerContainer.BlockQuote -> {
                    if (cursor.indentToNextNonSpace() <= 3) {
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
     * Returns `true` if open inline tag(s) starting at normalized line content offset [fromIndex]
     * have matching closing `}` brace(s) before [endExclusive], using balanced `{}` scanning
     * matching `DocCommentLexer`.
     */
    private fun hasClosingInlineBrace(
        fromIndex: Int,
        currentInlineDepth: Int,
    ): Boolean {
        var depth = currentInlineDepth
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
            while (i < lineEnd) {
                when (text[i]) {
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) return true
                    }
                }
                i++
            }
            lineStart = nextLineStartAfter(lineEnd)
        }
        return false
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
