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
 * Tracking frame for an open inline `{@if (...) { ... }}` tag inside [MarkdownCommentLexer] so
 * block constructs (fenced/indented code blocks, HTML blocks, blockquotes, lists) inside its `{ ...
 * }` branch bodies continue to be recognized.
 */
private class InlineIfFrame(
    /** Value of `scanInlineTagBraceDepth` right after opening `{@if`. */
    val tagDepth: Int,

    /**
     * Normalized base indent at [containerDepth] of the enclosing context before entering this
     * `{@if`.
     */
    var enclosingIndent: Int,

    /**
     * Number of active matched Markdown containers enclosing this `{@if`, clamped downward if an
     * enclosing container closes while the tag remains open.
     */
    var containerDepth: Int,

    /**
     * Container stack depth to unwind to when a branch or tag closes, initialized to the full
     * container stack size (preserving deferred unmatched lazy containers) and clamped downward
     * whenever containers are closed.
     */
    var unwindContainerDepth: Int = containerDepth,

    /** Effective base indent at [containerDepth] inside the active `{ ... }` branch body. */
    var branchBaseIndent: Int = enclosingIndent,

    /** Whether the next non-blank line at [containerDepth] defines [branchBaseIndent]. */
    var expectingBranchBaseIndent: Boolean = false,
)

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
 * - Fenced code blocks (` ``` ` / `~~~`), including fences nested inside blockquotes, lists, or
 *   inline `{@if}` branch bodies.
 * - Indented code blocks (`>= containerIndent + 4` columns when not continuing a paragraph,
 *   including after ATX headings, Setext heading underlines, thematic breaks, and closed HTML
 *   blocks).
 * - CommonMark §4.6 HTML block Types 1–5 (`<pre>`/`<script>`/`<style>`/`<textarea>`, `<!--`, `<?`,
 *   `<!<ascii-letter>`, `<![CDATA[`), which have explicit closing delimiters. HTML block Types 6–7
 *   and §4.7 link reference definitions are intentionally not suppressed in Stage 1 so block tags
 *   immediately following tags such as `<p>...</p>` without a blank line remain recognized.
 * - Multi-line inline backtick code spans (when a matching closing run exists before a blank line
 *   or paragraph-interrupting block construct).
 * - Backslash-escaped prefixes such as `\@param` (outside non-`{@if}` inline tags).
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

    /** Reusable line cursor used by [computeInlineIfBranchBaseIndent] for lookahead. */
    private val branchIndentCursor: LineCursor = LineCursor(text)

    /** Backtick count of an active multi-line inline code span (`0` when none). */
    private var scanCodeSpanTickCount: Int = 0

    /** Nesting depth of open `{@...}` inline tags during [tokenizeDescription]. */
    private var scanInlineTagBraceDepth: Int = 0

    /**
     * Value of [scanInlineTagBraceDepth] at which the outermost non-`{@if}` inline tag was opened
     * (`0` when none).
     */
    private var scanNonIfInlineTagDepth: Int = 0

    /**
     * Condition-skipping state for an inline `{@if (<expr>)}` tag during [tokenizeDescription]: `0`
     * outside a condition, `-1` awaiting the opening `(`, or `> 0` for the active parenthesis
     * nesting depth inside `(<expr>)`.
     */
    private var scanInlineIfConditionState: Int = 0

    /**
     * Whether the most recent [scanInlineLine] call ended immediately after opening a multi-line
     * inline `{@if (...) {` (or `else {`) branch body.
     */
    private var scanOpenedMultiLineInlineIfBranch: Boolean = false

    /** Stack of open inline `{@if}` frames during [tokenizeDescription]. */
    private val inlineIfFrames: ArrayList<InlineIfFrame> = ArrayList()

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
        scanNonIfInlineTagDepth = 0
        scanInlineIfConditionState = 0
        scanCodeSpanTickCount = 0
        scanOpenedMultiLineInlineIfBranch = false
        inlineIfFrames.clear()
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

            val activeInlineIfFrame = currentInlineIfBranchFrame()
            val inInlineIfBranch = activeInlineIfFrame != null
            var allowBlockStructure = scanInlineTagBraceDepth == 0 || inInlineIfBranch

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
                        frames = activeInlineIfFrames(),
                        braceDepth = scanInlineTagBraceDepth,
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
                popContainersAndResetFrames(containers, matchedContainers, inlineIfFrames)
                unmatchedClosed = true
            }

            // Inside a fenced code block: only a matching closing fence can end it; all `@tag`,
            // `}`, and `{@...}` characters inside are literal code.
            if (fenceChar != '\u0000') {
                val maxCloseIndent = currentBaseIndentAt(containers.size) + 3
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
                    popContainersAndResetFrames(containers, matchedContainers, inlineIfFrames)
                }
                inParagraph = false
                scanCodeSpanTickCount = 0
                advancePastLineEnd(lineEnd)
                continue
            }

            // For a top-level or list-item-nested multi-line inline `{@if (...) {` branch (not
            // blockquote-wrapped ones), resolve the branch base indent relative to its enclosing
            // container depth from the minimum interior non-blank line indentation (clamped to at
            // least the enclosing indent) so conventionally 4-space-indented fences, containers,
            // and prose are recognized while branches starting with an indented code block keep
            // that block indented.
            if (
                activeInlineIfFrame != null &&
                    activeInlineIfFrame.expectingBranchBaseIndent &&
                    unmatchedClosed &&
                    containers.size == activeInlineIfFrame.containerDepth &&
                    containers.all { it is LexerContainer.ListItem }
            ) {
                activeInlineIfFrame.branchBaseIndent =
                    computeInlineIfBranchBaseIndent(
                        firstLineStart = lineStart,
                        enclosingIndent = activeInlineIfFrame.enclosingIndent,
                        enclosingContainers = containers,
                    )
                activeInlineIfFrame.expectingBranchBaseIndent = false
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
                scanNonIfInlineTagDepth = 0
                scanInlineIfConditionState = 0
                inlineIfFrames.clear()
                popContainersTo(containers, matchedContainers)
                unmatchedClosed = true
                allowBlockStructure = true
            }

            // Determine whether this line starts an indented code block relative to the active
            // container (or section/inline-`@if` branch base indent).
            val relativeIndent = cursor.indentToNextNonSpace()
            val effectiveBaseIndent = currentBaseIndentAt(containers.size)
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
                        scanNonIfInlineTagDepth = 0
                        scanInlineIfConditionState = 0
                        inlineIfFrames.clear()
                        popContainersTo(containers, 0)
                        unmatchedClosed = true
                        allowBlockStructure = true
                    } else {
                        if (atOffset >= 0) {
                            popContainersAndResetFrames(containers, 0, inlineIfFrames)
                            unmatchedClosed = true
                            reportBlockTagInsideInlineTag(atOffset)
                        }
                        if (atOffset >= 0 || !inInlineIfBranch) {
                            // Stay inside inline tag and scan the line. Mark `inParagraph = true`
                            // because this line is non-blank, unless it ends by opening a
                            // multi-line inline `{@if` branch body.
                            inParagraph = true
                            index = contentStart
                            val emittedToken =
                                scanInlineLine(
                                    descStart,
                                    lineEnd,
                                    containers,
                                    endExclusive,
                                    activeContainerCount = 0,
                                )
                            if (emittedToken != null) {
                                return emittedToken
                            }
                            if (scanOpenedMultiLineInlineIfBranch) {
                                inParagraph = false
                                popDeferredContainersForOpenedBranch(containers, inlineIfFrames)
                            }
                            advancePastLineEnd(lineEnd)
                            continue
                        }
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
            // span or non-`{@if}` inline tag.
            var openedFence = false
            var openedHtmlBlock = false
            var lineBreaksParagraph = false
            if (scanCodeSpanTickCount == 0 && allowBlockStructure) {
                fun closeUnmatchedIfNeeded() {
                    if (!unmatchedClosed) {
                        popContainersAndResetFrames(containers, matchedContainers, inlineIfFrames)
                        unmatchedClosed = true
                    }
                }

                while (true) {
                    val containerStartCol = cursor.column
                    val activeContainerCount =
                        if (unmatchedClosed) containers.size else matchedContainers
                    val indent = cursor.indentToNextNonSpace()
                    val maxStructuralIndent = currentBaseIndentAt(activeContainerCount) + 3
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
            // container (or section/inline-`@if` branch base indent), skip inline scanning.
            val postContainerBaseIndent = currentBaseIndentAt(containers.size)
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
            val activeContainerCount = if (unmatchedClosed) containers.size else matchedContainers
            val emittedToken =
                scanInlineLine(
                    descStart,
                    lineEnd,
                    containers,
                    codeSpanEndExclusive,
                    activeContainerCount,
                )
            if (emittedToken != null) {
                return emittedToken
            }
            if (lineBreaksParagraph && scanNonIfInlineTagDepth > 0) {
                val targetDepth = scanNonIfInlineTagDepth - 1
                val leakedDepth = scanInlineTagBraceDepth - targetDepth
                if (ifDepth > 0) {
                    scanBranchBraceDepth -= leakedDepth
                }
                scanInlineTagBraceDepth = targetDepth
                scanNonIfInlineTagDepth = 0
                scanInlineIfConditionState = 0
            }
            if (scanOpenedMultiLineInlineIfBranch) {
                inParagraph = false
                popDeferredContainersForOpenedBranch(containers, inlineIfFrames)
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
     * [scanInlineTagBraceDepth], [scanNonIfInlineTagDepth], [scanInlineIfConditionState],
     * [inlineIfFrames], [scanOpenedMultiLineInlineIfBranch], [scanBranchBraceDepth], and
     * [containers] (unwinding containers opened inside a closed inline `{@if}` branch) in place.
     * [activeContainerCount] is the number of matched containers active on the current line
     * (smaller than `containers.size` on lazy paragraph continuation lines). Backtick code-span
     * lookahead is bounded by [codeSpanEndExclusive].
     *
     * Returns an emitted [Token] if an unbalanced `}` (outside open [containers]) closes an
     * enclosing `@if` branch mid-line or a mid-line `:@<tag>` / `:@if` (preceded by horizontal
     * whitespace, outside open [containers], when [ifDepth] > 0 and braces are balanced) starts a
     * new block tag, or `null` otherwise.
     */
    private fun scanInlineLine(
        descStart: Int,
        lineEnd: Int,
        containers: MutableList<LexerContainer>,
        codeSpanEndExclusive: Int,
        activeContainerCount: Int,
    ): Token? {
        scanOpenedMultiLineInlineIfBranch = false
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
            if (scanInlineIfConditionState != 0) {
                val packed =
                    advanceIfConditionParens(text, index, lineEnd, scanInlineIfConditionState)
                index = (packed ushr 32).toInt()
                scanInlineIfConditionState = packed.toInt()
                continue
            }

            when (c) {
                '\\' -> {
                    // Backslash escapes ASCII punctuation (e.g. `\{`, `` \` ``, `\@`) outside
                    // non-`{@if}` inline tags, matching raw balanced-`{}` scanning in Stage 2.
                    if (
                        scanNonIfInlineTagDepth == 0 &&
                            index + 1 < lineEnd &&
                            isAsciiPunctuation(text[index + 1])
                    ) {
                        index += 2
                    } else {
                        index++
                    }
                }
                '`' -> {
                    if (scanNonIfInlineTagDepth > 0) {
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
                                frames = activeInlineIfFrames(),
                                braceDepth = scanInlineTagBraceDepth,
                            )
                        ) {
                            scanCodeSpanTickCount = tickCount
                        }
                    }
                }
                '{' -> {
                    if (ifDepth > 0) scanBranchBraceDepth++
                    if (scanNonIfInlineTagDepth > 0) {
                        scanInlineTagBraceDepth++
                        if (isInlineIfTagStartAt(index)) {
                            index += 4
                            scanInlineIfConditionState = -1
                        } else {
                            index++
                        }
                    } else if (isInlineIfTagStartAt(index)) {
                        scanInlineTagBraceDepth++
                        val frameContainerDepth = minOf(activeContainerCount, containers.size)
                        inlineIfFrames.add(
                            InlineIfFrame(
                                tagDepth = scanInlineTagBraceDepth,
                                enclosingIndent =
                                    currentBaseIndentAt(
                                        containerDepth = frameContainerDepth,
                                        braceDepth = scanInlineTagBraceDepth - 1,
                                    ),
                                containerDepth = frameContainerDepth,
                                unwindContainerDepth = containers.size,
                            ),
                        )
                        index += 4
                        scanInlineIfConditionState = -1
                    } else if (isStrictInlineTagStartAt(text, index, endExclusive)) {
                        scanInlineTagBraceDepth++
                        scanNonIfInlineTagDepth = scanInlineTagBraceDepth
                        index += 2
                    } else if (scanInlineTagBraceDepth > 0) {
                        scanInlineTagBraceDepth++
                        index++
                        val frame = inlineIfFrames.lastOrNull()
                        if (
                            frame != null &&
                                scanInlineTagBraceDepth == frame.tagDepth + 1 &&
                                isBlankRange(index, lineEnd)
                        ) {
                            frame.expectingBranchBaseIndent = true
                            scanOpenedMultiLineInlineIfBranch = true
                        }
                    } else {
                        index++
                    }
                }
                '}' -> {
                    if (scanInlineTagBraceDepth > 0) {
                        scanInlineTagBraceDepth--
                        if (scanInlineTagBraceDepth < scanNonIfInlineTagDepth) {
                            scanNonIfInlineTagDepth = 0
                        }
                        val frame = inlineIfFrames.lastOrNull()
                        if (frame != null) {
                            if (scanInlineTagBraceDepth < frame.tagDepth) {
                                popContainersAndResetFrames(
                                    containers,
                                    frame.unwindContainerDepth,
                                    inlineIfFrames,
                                )
                                inlineIfFrames.removeAt(inlineIfFrames.lastIndex)
                            } else if (scanInlineTagBraceDepth == frame.tagDepth) {
                                popContainersAndResetFrames(
                                    containers,
                                    frame.unwindContainerDepth,
                                    inlineIfFrames,
                                )
                                frame.branchBaseIndent = frame.enclosingIndent
                                frame.expectingBranchBaseIndent = false
                            }
                        }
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
     * stripping active [containers] using [rootBaseIndent] and [frames] at [braceDepth]), or
     * [limit].
     */
    private fun hasMatchingBacktickRun(
        fromOffset: Int,
        tickCount: Int,
        containers: List<LexerContainer>,
        rootBaseIndent: Int,
        limit: Int,
        frames: List<InlineIfFrame> = emptyList(),
        braceDepth: Int = 0,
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
                        frames = frames,
                        braceDepth = braceDepth,
                    )
                if (cursor.isBlankFromHere()) return false

                // Stop at any paragraph-interrupting block construct because CommonMark parses
                // block structure before inline code spans.
                val maxIndent =
                    baseIndentAtContainerDepth(
                        containerDepth = matched,
                        rootBaseIndent = rootBaseIndent,
                        frames = frames,
                        braceDepth = braceDepth,
                    ) + 3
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
     * Returns the innermost open [InlineIfFrame] when currently scanning inside its `{ ... }`
     * branch body (and not inside a nested non-`{@if}` inline tag), or `null` otherwise.
     */
    private fun currentInlineIfBranchFrame(): InlineIfFrame? {
        if (scanNonIfInlineTagDepth > 0 || inlineIfFrames.isEmpty()) return null
        val frame = inlineIfFrames.last()
        return if (scanInlineTagBraceDepth >= frame.tagDepth + 1) frame else null
    }

    /**
     * Returns [inlineIfFrames] when not shadowed by an active non-`{@if}` inline tag, or an empty
     * list otherwise.
     */
    private fun activeInlineIfFrames(): List<InlineIfFrame> =
        if (scanNonIfInlineTagDepth > 0) emptyList() else inlineIfFrames

    /**
     * Returns the current normalized base indentation at [containerDepth] in [tokenizeDescription],
     * using the innermost active [InlineIfFrame] at [containerDepth] enclosing [braceDepth] (or
     * [sectionBaseIndent] at depth `0`, and `0` inside nested containers).
     */
    private fun currentBaseIndentAt(
        containerDepth: Int,
        braceDepth: Int = scanInlineTagBraceDepth,
    ): Int =
        baseIndentAtContainerDepth(
            containerDepth = containerDepth,
            rootBaseIndent = sectionBaseIndent,
            frames = activeInlineIfFrames(),
            braceDepth = braceDepth,
        )

    /**
     * Returns the effective base visual indentation at [containerDepth], checking [frames] from
     * innermost to outermost for a frame entered at [containerDepth] whose `{ ... }` branch body
     * encloses [braceDepth], falling back to [rootBaseIndent] at depth `0` and `0` inside nested
     * containers.
     */
    private fun baseIndentAtContainerDepth(
        containerDepth: Int,
        rootBaseIndent: Int,
        frames: List<InlineIfFrame>,
        braceDepth: Int,
    ): Int {
        for (idx in frames.lastIndex downTo 0) {
            val frame = frames[idx]
            if (frame.containerDepth == containerDepth && braceDepth >= frame.tagDepth + 1) {
                return frame.branchBaseIndent
            }
        }
        return if (containerDepth == 0) rootBaseIndent else 0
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
        frames: List<InlineIfFrame> = emptyList(),
        braceDepth: Int = 0,
    ): Int {
        var matched = 0
        while (matched < containers.size) {
            when (val container = containers[matched]) {
                is LexerContainer.BlockQuote -> {
                    val baseIndent =
                        if (frames.isNotEmpty()) {
                            baseIndentAtContainerDepth(
                                containerDepth = matched,
                                rootBaseIndent = rootBaseIndent,
                                frames = frames,
                                braceDepth = braceDepth,
                            )
                        } else if (matched == 0) {
                            rootBaseIndent
                        } else {
                            0
                        }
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
     * Truncates [containers] to [targetDepth], clamps [InlineIfFrame.unwindContainerDepth] downward
     * (no lower than [InlineIfFrame.containerDepth]) as deferred lazy containers close, and clears
     * container-relative indent state (`expectingBranchBaseIndent`, `branchBaseIndent`, and
     * `enclosingIndent`) on any [InlineIfFrame] in [frames] whose enclosing container
     * (`containerDepth > targetDepth`) was just closed so it cannot leak onto a later unrelated
     * container at the same depth.
     */
    private fun popContainersAndResetFrames(
        containers: MutableList<LexerContainer>,
        targetDepth: Int,
        frames: List<InlineIfFrame>,
    ) {
        popContainersTo(containers, targetDepth)
        for (idx in frames.indices) {
            val frame = frames[idx]
            if (frame.unwindContainerDepth > targetDepth) {
                frame.unwindContainerDepth = targetDepth
            }
            if (frame.containerDepth > targetDepth) {
                frame.containerDepth = targetDepth
                val enclosing =
                    baseIndentAtContainerDepth(
                        containerDepth = targetDepth,
                        rootBaseIndent = sectionBaseIndent,
                        frames = frames,
                        braceDepth = frame.tagDepth - 1,
                    )
                frame.expectingBranchBaseIndent = false
                frame.enclosingIndent = enclosing
                frame.branchBaseIndent = enclosing
            }
        }
    }

    /**
     * Truncates deferred unmatched lazy containers in [containers] down to the innermost
     * [InlineIfFrame]'s `containerDepth` in [frames] after a line ends by opening a multi-line
     * `{@if}` (or `else`) branch body.
     *
     * Without popping here, a first branch line that re-matches a deferred container would keep
     * `containers.size > frame.containerDepth`, delaying `expectingBranchBaseIndent` until a later
     * container-closing blank line and allowing an interior indented code block to raise the branch
     * base indent. Requiring `unwindContainerDepth > containerDepth` preserves frames opened inside
     * the active container (such as an outer `>`-owned frame's `else {`).
     */
    private fun popDeferredContainersForOpenedBranch(
        containers: MutableList<LexerContainer>,
        frames: List<InlineIfFrame>,
    ) {
        val openedFrame = frames.lastOrNull()
        if (
            openedFrame != null &&
                openedFrame.unwindContainerDepth > openedFrame.containerDepth &&
                containers.size > openedFrame.containerDepth
        ) {
            popContainersAndResetFrames(containers, openedFrame.containerDepth, frames)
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
     * Computes the normalized base indentation for a multi-line top-level or list-item-nested
     * inline `{@if (...) {` (or `else {`) branch (not blockquote-wrapped ones) starting at raw line
     * offset [firstLineStart], relative to [enclosingContainers] (all [LexerContainer.ListItem])
     * and clamped to at least [enclosingIndent].
     *
     * Relies on the balanced-`{}` contract inside `@if` / `{@if}` branches (skipping string
     * literals inside nested `{@if (<expr>)}` conditions) to find the closing `}` and the minimum
     * leading visual indentation across interior non-blank lines in a single pass. Non-blank
     * interior lines that exit [enclosingContainers] contribute indent `0`, while a line whose
     * first non-space character closes the branch is excluded.
     */
    private fun computeInlineIfBranchBaseIndent(
        firstLineStart: Int,
        enclosingIndent: Int,
        enclosingContainers: List<LexerContainer>,
    ): Int {
        var depth = 1
        var conditionState = 0
        var minIndent = Int.MAX_VALUE
        var lineStart = firstLineStart
        val cursor = branchIndentCursor
        while (lineStart < endExclusive && depth > 0) {
            val lineEnd = findLineEnd(lineStart)
            val contentStart = findRawLineContentStart(text, lineStart, lineEnd, stripIndent)
            cursor.reset(contentStart, lineEnd)
            val matched =
                if (enclosingContainers.isNotEmpty()) {
                    matchExistingContainers(
                        cursor = cursor,
                        containers = enclosingContainers,
                        rootBaseIndent = sectionBaseIndent,
                        updateListItemContent = false,
                    )
                } else {
                    0
                }
            val isBlank = cursor.isBlankFromHere()
            val lineIndent =
                when {
                    isBlank -> Int.MAX_VALUE
                    matched < enclosingContainers.size -> 0
                    else -> cursor.indentToNextNonSpace()
                }
            val firstNonSpace = if (isBlank) lineEnd else cursor.nextNonSpaceOffset()
            var i = cursor.offset
            if (conditionState != 0) {
                val packed = advanceIfConditionParens(text, i, lineEnd, conditionState)
                i = (packed ushr 32).toInt()
                conditionState = packed.toInt()
            }
            var closedAtFirstNonSpace = false
            while (i < lineEnd && depth > 0) {
                when (text[i]) {
                    '{' -> {
                        depth++
                        if (matchInlineIfTagStart(text, i, lineEnd) >= 0) {
                            val packed = advanceIfConditionParens(text, i + 4, lineEnd, -1)
                            i = (packed ushr 32).toInt()
                            conditionState = packed.toInt()
                        } else {
                            i++
                        }
                    }
                    '}' -> {
                        depth--
                        if (depth == 0 && i == firstNonSpace) {
                            closedAtFirstNonSpace = true
                        }
                        i++
                    }
                    else -> i++
                }
            }
            if (!isBlank && !closedAtFirstNonSpace && lineIndent < minIndent) {
                minIndent = lineIndent
            }
            lineStart = nextLineStartAfter(lineEnd)
        }
        return if (minIndent == Int.MAX_VALUE) enclosingIndent
        else maxOf(enclosingIndent, minIndent)
    }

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
     * Returns `true` if [offset] starts an inline `{@if` tag (`{@if` with no intervening
     * whitespace, followed by a non-identifier char or [endExclusive], matching `JavadocLexer`).
     */
    private fun isInlineIfTagStartAt(offset: Int): Boolean =
        matchInlineIfTagStart(text, offset, endExclusive) >= 0

    /**
     * Returns `true` if open inline tag(s) starting at normalized line content offset [fromIndex]
     * have matching closing `}` brace(s) before [endExclusive] (including closing braces for any
     * enclosing `@if` branches when [ifDepth] > 0).
     *
     * Uses balanced `{}` scanning matching `DocCommentLexer`, skipping double-quoted string
     * literals inside parenthesized `{@if (<expr>)}`, `:@if (<expr>)` (only while inside an active
     * block `@if`), and line-starting `@if (<expr>)` conditions.
     */
    private fun hasClosingInlineBrace(
        fromIndex: Int,
        currentInlineDepth: Int,
        currentBranchDepth: Int,
    ): Boolean {
        var depth = if (ifDepth > 0) currentBranchDepth + ifDepth else currentInlineDepth
        var conditionState = scanInlineIfConditionState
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
                            i++
                        } else if (matchInlineIfTagStart(text, i, lineEnd) >= 0) {
                            val packed = advanceIfConditionParens(text, i + 4, lineEnd, -1)
                            i = (packed ushr 32).toInt()
                            conditionState = packed.toInt()
                            conditionIsBlockIf = false
                        } else {
                            i++
                        }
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
