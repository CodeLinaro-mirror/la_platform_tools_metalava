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

import com.android.tools.metalava.model.api.flags.FlagState
import com.android.tools.metalava.model.parser.SharedTokenType
import com.android.tools.metalava.model.parser.Token
import com.android.tools.metalava.model.source.SourceModelIssues
import com.android.tools.metalava.model.source.doc.AbstractDocLexer
import com.android.tools.metalava.model.source.doc.DocCommentContext
import com.android.tools.metalava.model.source.doc.DocumentationIssueReporter
import com.android.tools.metalava.model.source.doc.isHorizontalWhitespace
import com.android.tools.metalava.model.source.javadoc.ExprBuilder
import com.android.tools.metalava.model.source.javadoc.FlagStateSpan
import com.android.tools.metalava.model.source.javadoc.TokenIssueReporter

/**
 * Pre-parse evaluator for conditional `{@if (<expr>) { ... } (else { ... })?}` tags in normalized
 * JEP 467 Markdown text.
 *
 * Enforces the balanced-`{}` contract matching
 * [com.android.tools.metalava.model.source.javadoc.JavadocLexer] (`BALANCED_BRACE`): `{` and `}`
 * must be balanced inside every `{@if}` branch (true or false), skipping string literals inside
 * nested `{@if (<expr>)}` conditions. Multi-line branch bodies opened immediately after `{` +
 * newline are dedented in a single pass by their minimum non-blank leading visual indentation
 * relative to the opening `{@if}` line's indentation so conventional 4-space Java indentation does
 * not create CommonMark indented code blocks.
 *
 * Comments with no `{@if` take a zero-copy fast path via [ExpandedMarkdown.identity]. Multi-line
 * quoted conditionals should wrap the blockquote (`{@if (x) {\n > ...\n}}`) rather than sit inside
 * `> ` prefixes.
 */
internal class MarkdownIfEvaluator
private constructor(
    /** Full normalized Markdown source text being scanned and expanded. */
    private val text: String,

    /** Documentation context used to evaluate flag and API surface conditions in `{@if}`. */
    private val context: DocCommentContext,

    /** Diagnostic reporter accepting 0-based character offsets in [text]. */
    private val normalizedReporter: DocumentationIssueReporter,

    /** Inclusive start offset of the slice of [text] passed to [evaluate]. */
    private val sliceStart: Int,

    /** Exclusive end offset of the slice of [text] passed to [evaluate]. */
    private val sliceEnd: Int,
) {
    /**
     * Map from opening `{` offset to matching closing `}` offset within `[sliceStart, sliceEnd)`.
     */
    private val closeBraceMap: Map<Int, Int> = buildCloseBraceMap()

    /** Cached `rawLineStart` for [openingLineBaseIndent], or `-1` when unset. */
    private var cachedIndentLineStart: Int = -1

    /** Cached `outerDedent` for [openingLineBaseIndent], or `-1` when unset. */
    private var cachedIndentOuterDedent: Int = -1

    /** Cached `enclosingListIndent` for [openingLineBaseIndent], or `-1` when unset. */
    private var cachedIndentEnclosingListIndent: Int = -1

    /** Cached opening-line visual base indentation for [cachedIndentLineStart]. */
    private var cachedIndent: Int = 0

    /**
     * Cached end visual column of active list-item containers on [cachedIndentLineStart] (or
     * [cachedIndentOuterDedent] if none).
     */
    private var cachedListContainerEnd: Int = 0
    /** Accumulator for the expanded Markdown output text. */
    private val output = StringBuilder()

    /** Flat buffer of `[expandedStart, normalizedStart, length]` offset-map triples. */
    private val segments = IntArrayList()

    /** Non-overlapping [FlagStateSpan]s recorded in ascending expanded-offset order. */
    private val spans = ArrayList<FlagStateSpan>()

    /** Adapter translating token-scoped expression diagnostics to [normalizedReporter]. */
    private val tokenIssueReporter = TokenIssueReporter(normalizedReporter)

    /** Reusable parser for parenthesized `{@if (<expr>)}` condition expressions. */
    private val exprBuilder = ExprBuilder(text, context, tokenIssueReporter)

    /**
     * Append slice `[normStart, normEnd)` of [text] to [output], recording offset and flag state.
     */
    private fun emitSlice(normStart: Int, normEnd: Int, flagState: FlagState) {
        if (normEnd <= normStart) return
        val expStart = output.length
        val len = normEnd - normStart
        output.append(text, normStart, normEnd)

        // Merge contiguous segments when possible to keep the segment table compact.
        val segSize = segments.size
        if (
            segSize >= 3 &&
                segments[segSize - 3] + segments[segSize - 1] == expStart &&
                segments[segSize - 2] + segments[segSize - 1] == normStart
        ) {
            segments[segSize - 1] = segments[segSize - 1] + len
        } else {
            segments.add(expStart)
            segments.add(normStart)
            segments.add(len)
        }
        recordFlagStateSpan(expStart, expStart + len, flagState)
    }

    /** Record [flagState] over `[expStart, expEnd)`, merging adjacent spans with equal state. */
    private fun recordFlagStateSpan(expStart: Int, expEnd: Int, flagState: FlagState) {
        if (flagState === FlagState.NONE || expEnd <= expStart) return
        val last = spans.lastOrNull()
        if (last != null && last.endExclusive == expStart && last.flagState == flagState) {
            spans[spans.lastIndex] = last.copy(endExclusive = expEnd)
        } else {
            spans.add(FlagStateSpan(expStart, expEnd, flagState))
        }
    }

    /**
     * Evaluate `[startInclusive, endExclusive)` of [text], emitting slices when [active] is `true`,
     * stripping up to [dedentColumns] leading visual columns on each full line (and an additional
     * [firstLineExtraEmitDedent] columns on the first line when [startsMidLine] is `false`, to
     * account for indentation already emitted before the opening `{@if}`), and tracking
     * [enclosingListIndent] visual columns of active enclosing list-item containers.
     */
    private fun processRange(
        startInclusive: Int,
        endExclusive: Int,
        active: Boolean,
        flagState: FlagState,
        dedentColumns: Int = 0,
        firstLineExtraEmitDedent: Int = 0,
        startsMidLine: Boolean = false,
        initialRawLineStart: Int = startInclusive,
        enclosingListIndent: Int = 0,
    ) {
        var pos = startInclusive
        var atLineStart = !startsMidLine
        var isFirstLine = true
        var currentRawLineStart = if (atLineStart) pos else initialRawLineStart
        while (pos < endExclusive) {
            if (atLineStart) {
                currentRawLineStart = pos
            }
            val lineEnd = findLineEnd(text, pos, endExclusive)
            val lineStartEmit =
                if (atLineStart) {
                    val toStrip =
                        if (isFirstLine) {
                            dedentColumns + firstLineExtraEmitDedent
                        } else {
                            dedentColumns
                        }
                    emitDedentedLineStart(pos, lineEnd, toStrip, active, flagState)
                } else {
                    pos
                }
            var scan = lineStartEmit
            var pendingStart = lineStartEmit
            var crossedLine = false
            while (scan < lineEnd) {
                val afterIf = matchInlineIfTagStart(text, scan, endExclusive)
                if (afterIf >= 0) {
                    if (active) {
                        emitSlice(pendingStart, scan, flagState)
                    }
                    val nextPos =
                        evaluateInlineIfTag(
                            ifStartOffset = scan,
                            afterIfKeyword = afterIf,
                            openingRawLineStart = currentRawLineStart,
                            openingLineEnd = lineEnd,
                            limit = endExclusive,
                            active = active,
                            enclosingFlagState = flagState,
                            outerDedent = dedentColumns,
                            enclosingListIndent = enclosingListIndent,
                        )
                    scan = nextPos
                    pendingStart = nextPos
                    if (nextPos > lineEnd) {
                        pos = nextPos
                        atLineStart = false
                        isFirstLine = false
                        currentRawLineStart = rawLineStartOf(nextPos)
                        crossedLine = true
                        break
                    }
                } else {
                    scan++
                }
            }
            if (!crossedLine) {
                val nextLineStart = if (lineEnd < endExclusive) lineEnd + 1 else endExclusive
                if (active) {
                    emitSlice(pendingStart, nextLineStart, flagState)
                }
                pos = nextLineStart
                atLineStart = true
                isFirstLine = false
            }
        }
    }

    /**
     * Parse and evaluate `{@if (<expr>) { ... } (else { ... })?}` starting at [ifStartOffset]
     * within [limit], returning the exclusive offset immediately after the closing `}` (or recovery
     * stop point). Validates condition syntax even when [active] is `false`, without evaluating
     * flags or surfaces in inactive branches.
     */
    private fun evaluateInlineIfTag(
        ifStartOffset: Int,
        afterIfKeyword: Int,
        openingRawLineStart: Int,
        openingLineEnd: Int,
        limit: Int,
        active: Boolean,
        enclosingFlagState: FlagState,
        outerDedent: Int,
        enclosingListIndent: Int,
    ): Int {
        var pos = skipWhitespace(afterIfKeyword, limit)

        // Expect `(` introducing `<expr>`.
        if (pos >= limit || text[pos] != '(') {
            normalizedReporter.report(
                SourceModelIssues.INVALID_IF_TAG,
                "missing <expr>",
                ifStartOffset,
            )
            val found = if (pos < limit) text[pos].toString() else ""
            normalizedReporter.report(
                SourceModelIssues.INVALID_JAVADOC,
                "expected '(', found '$found'",
                pos.coerceAtMost(limit),
            )

            // Error recovery: skip `{ ... }` and closing `}` if present.
            if (pos < limit && text[pos] == '{') {
                val close = findMatchingCloseBrace(pos + 1, limit)
                pos = if (close >= 0) close + 1 else limit
            }
            pos = skipWhitespace(pos, limit)
            if (pos < limit && text[pos] == '}') {
                pos++
            }
            return pos
        }

        // Tokenize and parse `(<expr>)` using MarkdownIfExprLexer + ExprBuilder.
        val exprLexer =
            MarkdownIfExprLexer(
                text = text,
                startInclusive = pos,
                endExclusive = limit,
                reporter = normalizedReporter,
            )
        val exprTokens = exprLexer.tokenize()
        exprTokens.consume() // consume `(`
        val expr = exprBuilder.parseExpr(exprTokens)
        if (exprTokens.peekType() == SharedTokenType.PAREN_CLOSE) {
            exprTokens.consume()
        } else {
            val tok = exprTokens.peek()
            tokenIssueReporter.report(
                tok,
                SourceModelIssues.INVALID_JAVADOC,
                "expected ')', found '${tok.text(text)}'",
            )

            // Drain remaining tokens inside `(...)` so `endOffsetAfterExpr` advances past the
            // matching `)` (or stops at `{` / `}` / EOF) instead of leaking the tail as prose.
            while (exprTokens.peekType() != SharedTokenType.EOF) {
                exprTokens.consume()
            }
        }
        pos = skipWhitespace(exprLexer.endOffsetAfterExpr, limit)

        val result = if (active) (expr?.evaluate(context) ?: false) else false
        val branchFlagState =
            if (active && expr != null) {
                enclosingFlagState combineWith expr.branchFlagState(context, result)
            } else {
                enclosingFlagState
            }

        // Expect `{` for the true branch.
        if (pos >= limit || text[pos] != '{') {
            val found = if (pos < limit) text[pos].toString() else ""
            normalizedReporter.report(
                SourceModelIssues.INVALID_JAVADOC,
                "expected '{', found '$found'",
                pos.coerceAtMost(limit),
            )
            if (pos < limit && text[pos] == '}') {
                pos++
            }
            return pos
        }

        val trueBodyStart = pos + 1
        val trueClosePos = findMatchingCloseBrace(trueBodyStart, limit)
        if (trueClosePos < 0) {
            emitBranchBody(
                bodyStart = trueBodyStart,
                bodyEnd = limit,
                active = active && result,
                flagState = branchFlagState,
                openingRawLineStart = openingRawLineStart,
                openingLineEnd = openingLineEnd,
                outerDedent = outerDedent,
                enclosingListIndent = enclosingListIndent,
            )
            normalizedReporter.report(
                SourceModelIssues.INVALID_JAVADOC,
                "expected '}' to close true branch",
                limit,
            )
            return limit
        }

        emitBranchBody(
            bodyStart = trueBodyStart,
            bodyEnd = trueClosePos,
            active = active && result,
            flagState = branchFlagState,
            openingRawLineStart = openingRawLineStart,
            openingLineEnd = openingLineEnd,
            outerDedent = outerDedent,
            enclosingListIndent = enclosingListIndent,
        )
        pos = skipWhitespace(trueClosePos + 1, limit)

        // Optional `else { ... }` branch.
        if (isElseKeywordAt(pos, limit)) {
            pos = skipWhitespace(pos + 4, limit)
            if (pos >= limit || text[pos] != '{') {
                val found = if (pos < limit) text[pos].toString() else ""
                normalizedReporter.report(
                    SourceModelIssues.INVALID_JAVADOC,
                    "expected '{' after 'else', found '$found'",
                    pos.coerceAtMost(limit),
                )
                if (pos < limit && text[pos] == '}') {
                    pos++
                }
                return pos
            }
            val elseBodyStart = pos + 1
            val elseClosePos = findMatchingCloseBrace(elseBodyStart, limit)
            if (elseClosePos < 0) {
                emitBranchBody(
                    bodyStart = elseBodyStart,
                    bodyEnd = limit,
                    active = active && !result,
                    flagState = branchFlagState,
                    openingRawLineStart = openingRawLineStart,
                    openingLineEnd = openingLineEnd,
                    outerDedent = outerDedent,
                    enclosingListIndent = enclosingListIndent,
                )
                normalizedReporter.report(
                    SourceModelIssues.INVALID_JAVADOC,
                    "expected '}' to close else branch",
                    limit,
                )
                return limit
            }
            emitBranchBody(
                bodyStart = elseBodyStart,
                bodyEnd = elseClosePos,
                active = active && !result,
                flagState = branchFlagState,
                openingRawLineStart = openingRawLineStart,
                openingLineEnd = openingLineEnd,
                outerDedent = outerDedent,
                enclosingListIndent = enclosingListIndent,
            )
            pos = skipWhitespace(elseClosePos + 1, limit)
        }

        // Expect closing `}` of `{@if ...}`.
        if (pos < limit && text[pos] == '}') {
            pos++
        } else {
            val found = if (pos < limit) text[pos].toString() else ""
            normalizedReporter.report(
                SourceModelIssues.INVALID_JAVADOC,
                "expected '}' to close '@if' tag, found '$found'",
                pos.coerceAtMost(limit),
            )
        }
        return pos
    }

    /**
     * Expand a `{ ... }` branch body `[bodyStart, bodyEnd)`.
     *
     * When the branch opens immediately after optional horizontal whitespace and `\n`, trims that
     * opening newline and any trailing whitespace-only line before `}`, then dedents by the minimum
     * leading visual indentation across non-blank interior lines relative to the opening line's
     * base indentation at [openingRawLineStart] so conventional 4-space Java indentation does not
     * trigger CommonMark indented code blocks.
     */
    private fun emitBranchBody(
        bodyStart: Int,
        bodyEnd: Int,
        active: Boolean,
        flagState: FlagState,
        openingRawLineStart: Int,
        openingLineEnd: Int,
        outerDedent: Int,
        enclosingListIndent: Int,
    ) {
        if (!active) {
            if (bodyEnd > bodyStart) {
                val initialLineStart =
                    if (bodyStart <= openingLineEnd) openingRawLineStart
                    else rawLineStartOf(bodyStart)
                processRange(
                    startInclusive = bodyStart,
                    endExclusive = bodyEnd,
                    active = false,
                    flagState = flagState,
                    startsMidLine = true,
                    initialRawLineStart = initialLineStart,
                )
            }
            return
        }

        var effectiveStart = bodyStart
        var effectiveEnd = bodyEnd
        var dedentColumns = outerDedent
        var firstLineExtraEmitDedent = 0
        var startsMidLine = true
        var branchListIndent = enclosingListIndent

        var p = bodyStart
        while (p < bodyEnd && isAsciiSpaceOrTab(text[p])) p++
        if (p < bodyEnd && text[p] == '\n') {
            effectiveStart = p + 1
            startsMidLine = false

            // Trim trailing whitespace-only line directly before the closing `}`.
            var q = bodyEnd
            while (q > effectiveStart && text[q - 1] != '\n') q--
            if (q > effectiveStart && isBlankAsciiRange(text, q, bodyEnd)) {
                effectiveEnd = q - 1
            }

            val minIndent = computeMinLineIndent(effectiveStart, effectiveEnd)
            if (minIndent == Int.MAX_VALUE) {
                return
            }
            val rawOpeningLineIndent =
                openingLineBaseIndent(openingRawLineStart, outerDedent, enclosingListIndent)
            val extraDedent = (minIndent - rawOpeningLineIndent).coerceAtLeast(0)
            dedentColumns = outerDedent + extraDedent
            firstLineExtraEmitDedent = (rawOpeningLineIndent - outerDedent).coerceAtLeast(0)
            branchListIndent =
                if (minIndent >= cachedListContainerEnd) {
                    (cachedListContainerEnd - outerDedent).coerceAtLeast(0)
                } else {
                    0
                }
        }

        if (effectiveEnd <= effectiveStart) return

        val initialLineStart =
            if (!startsMidLine) effectiveStart
            else if (effectiveStart <= openingLineEnd) openingRawLineStart
            else rawLineStartOf(effectiveStart)
        processRange(
            startInclusive = effectiveStart,
            endExclusive = effectiveEnd,
            active = true,
            flagState = flagState,
            dedentColumns = dedentColumns,
            firstLineExtraEmitDedent = firstLineExtraEmitDedent,
            startsMidLine = startsMidLine,
            initialRawLineStart = initialLineStart,
            enclosingListIndent = branchListIndent,
        )
    }

    /**
     * Precompute matching `{` -> `}` offsets across `[sliceStart, sliceEnd)` in a single linear
     * scan, skipping string literals inside `{@if (<expr>)}` conditions so branch lookup stays O(1)
     * even on deeply nested or unclosed conditionals.
     */
    private fun buildCloseBraceMap(): Map<Int, Int> {
        val matches = HashMap<Int, Int>()
        var stack = IntArray(16)
        var top = 0
        var p = sliceStart
        while (p < sliceEnd) {
            when (text[p]) {
                '{' -> {
                    if (top == stack.size) {
                        stack = stack.copyOf(top * 2)
                    }
                    stack[top++] = p
                    val afterIf = matchInlineIfTagStart(text, p, sliceEnd)
                    if (afterIf >= 0) {
                        val parenPos = skipWhitespace(afterIf, sliceEnd)
                        p = (advanceIfConditionParens(text, parenPos, sliceEnd, -1) ushr 32).toInt()
                    } else {
                        p++
                    }
                }
                '}' -> {
                    if (top > 0) {
                        matches[stack[--top]] = p
                    }
                    p++
                }
                else -> p++
            }
        }
        return matches
    }

    /**
     * Return the closing `}` offset matching the `{` immediately before [startOffset] within
     * [limit], or `-1` if unclosed.
     */
    private fun findMatchingCloseBrace(startOffset: Int, limit: Int): Int {
        val closePos = closeBraceMap[startOffset - 1] ?: return -1
        return if (closePos < limit) closePos else -1
    }

    /**
     * Compute the minimum leading visual column indentation (with 4-column tab stops) across all
     * non-blank lines in `[start, end)` of [text], or [Int.MAX_VALUE] if all lines are blank.
     */
    private fun computeMinLineIndent(start: Int, end: Int): Int {
        var minIndent = Int.MAX_VALUE
        var lineStart = start
        while (lineStart < end) {
            val lineEnd = findLineEnd(text, lineStart, end)
            var col = 0
            var i = lineStart
            while (i < lineEnd && isAsciiSpaceOrTab(text[i])) {
                col += if (text[i] == '\t') LineCursor.tabWidthAt(col) else 1
                i++
            }
            if (i < lineEnd && col < minIndent) {
                minIndent = col
            }
            lineStart = if (lineEnd < end) lineEnd + 1 else end
        }
        return minIndent
    }

    /** Find the start of the line containing [offset], bounded below by [sliceStart]. */
    private fun rawLineStartOf(offset: Int): Int {
        var lineStart = offset
        while (
            lineStart > sliceStart && text[lineStart - 1] != '\n' && text[lineStart - 1] != '\r'
        ) {
            lineStart--
        }
        return lineStart
    }

    /**
     * Compute and cache the base visual indentation (4-column tab stops) at [rawLineStart] within
     * `[sliceStart, sliceEnd)`, first advancing past [outerDedent] columns stripped by enclosing
     * multi-line `{@if}` branches and any active [enclosingListIndent] list-item container
     * continuation columns, then advancing past any leading CommonMark list-item markers so a
     * multi-line `{@if}` opened on a list-marker line preserves required continuation indentation.
     */
    private fun openingLineBaseIndent(
        rawLineStart: Int,
        outerDedent: Int,
        enclosingListIndent: Int,
    ): Int {
        if (
            rawLineStart == cachedIndentLineStart &&
                outerDedent == cachedIndentOuterDedent &&
                enclosingListIndent == cachedIndentEnclosingListIndent
        ) {
            return cachedIndent
        }
        val lineEnd = findLineEnd(text, rawLineStart, sliceEnd)
        val cursor = LineCursor(text, rawLineStart, lineEnd)
        if (outerDedent > 0) {
            cursor.advanceSpacesUpTo(outerDedent)
        }
        var listContainerEnd = outerDedent
        if (enclosingListIndent > 0 && cursor.indentToNextNonSpace() >= enclosingListIndent) {
            cursor.advanceSpacesUpTo(enclosingListIndent)
            listContainerEnd = cursor.column
        }
        while (!cursor.isAtEnd) {
            val indent = cursor.indentToNextNonSpace()
            cursor.advanceSpacesUpTo(indent)
            if (indent >= 4 || cursor.isAtEnd) break
            if (matchListItemMarker(cursor, interruptingParagraph = false) == null) break
            listContainerEnd = cursor.column
        }
        cachedIndentLineStart = rawLineStart
        cachedIndentOuterDedent = outerDedent
        cachedIndentEnclosingListIndent = enclosingListIndent
        cachedIndent = cursor.column
        cachedListContainerEnd = listContainerEnd
        return cachedIndent
    }

    /**
     * Advance from [lineStart] within `[lineStart, lineEnd)` across up to [dedentColumns] visual
     * columns of ASCII spaces and tabs (4-column tab stops). When a tab is split or a leading tab
     * follows a non-multiple-of-4 dedent boundary (matching
     * [NormalizedMarkdownText.normalizeSlice]), emit the remaining indentation as virtual ASCII
     * spaces mapped to the last expanded leading whitespace character so CommonMark does not widen
     * the tab.
     */
    private fun emitDedentedLineStart(
        lineStart: Int,
        lineEnd: Int,
        dedentColumns: Int,
        active: Boolean,
        flagState: FlagState,
    ): Int {
        if (dedentColumns <= 0) return lineStart
        var col = 0
        var i = lineStart
        var splitTab = false
        while (i < lineEnd && col < dedentColumns) {
            when (text[i]) {
                ' ' -> {
                    col++
                    i++
                }
                '\t' -> {
                    val width = LineCursor.tabWidthAt(col)
                    if (col + width > dedentColumns) {
                        splitTab = true
                        break
                    }
                    col += width
                    i++
                }
                else -> break
            }
        }
        if (splitTab || (col == dedentColumns && col % 4 != 0)) {
            var j = i
            var totalCol = col
            var sawTab = splitTab
            while (j < lineEnd && isAsciiSpaceOrTab(text[j])) {
                if (text[j] == '\t') {
                    sawTab = true
                    totalCol += LineCursor.tabWidthAt(totalCol)
                } else {
                    totalCol++
                }
                j++
            }
            if (sawTab) {
                val virtualSpaces = totalCol - dedentColumns
                if (active && virtualSpaces > 0) {
                    val anchor = (j - 1).coerceAtLeast(lineStart)
                    val expStart = output.length
                    repeat(virtualSpaces) { k ->
                        output.append(' ')
                        segments.add(expStart + k)
                        segments.add(anchor)
                        segments.add(1)
                    }
                    recordFlagStateSpan(expStart, expStart + virtualSpaces, flagState)
                }
                return j
            }
        }
        return i
    }

    /**
     * Returns `true` if [offset] in [text] starts the standalone `else` keyword (not followed by a
     * Java identifier character) within [limit].
     */
    private fun isElseKeywordAt(offset: Int, limit: Int): Boolean =
        offset + 4 <= limit &&
            text.regionMatches(offset, "else", 0, 4) &&
            (offset + 4 == limit || !text[offset + 4].isJavaIdentifierPart())

    /** Advance [start] past horizontal whitespace (matching `JavadocLexer`) and `\n`. */
    private fun skipWhitespace(start: Int, limit: Int): Int {
        var p = start
        while (p < limit) {
            val c = text[p]
            if (isHorizontalWhitespace(c) || c == '\n') p++ else break
        }
        return p
    }

    companion object {
        /**
         * Expand conditional `{@if}` tags in `[startInclusive, endExclusive)` of normalized [text].
         *
         * Takes a zero-copy fast path when no `{@if` occurs in the slice.
         */
        fun evaluate(
            context: DocCommentContext,
            text: String,
            startInclusive: Int,
            endExclusive: Int,
            normalizedReporter: DocumentationIssueReporter,
        ): ExpandedMarkdown {
            // Fast path: check if `{@if` appears anywhere in the slice before allocating anything.
            if (!containsInlineIfTagCandidate(text, startInclusive, endExclusive)) {
                return ExpandedMarkdown.identity(
                    sliceText = text.substring(startInclusive, endExclusive),
                    baseNormalizedOffset = startInclusive,
                )
            }

            val evaluator =
                MarkdownIfEvaluator(text, context, normalizedReporter, startInclusive, endExclusive)
            evaluator.processRange(
                startInclusive = startInclusive,
                endExclusive = endExclusive,
                active = true,
                flagState = FlagState.NONE,
            )
            val packedSegments = evaluator.segments.toIntArray()
            return ExpandedMarkdown(
                text = evaluator.output.toString(),
                flagStateSpans = evaluator.spans.toList(),
                offsetMap = ExpandedOffsetMap.piecewise(startInclusive, packedSegments),
            )
        }

        /** Quick scan checking whether `[start, end)` contains `{@if`. */
        private fun containsInlineIfTagCandidate(text: String, start: Int, end: Int): Boolean {
            val found = text.indexOf("{@if", start)
            return found in start..(end - 4)
        }
    }
}

/**
 * Single-expression [AbstractDocLexer] used by [MarkdownIfEvaluator] to tokenize `(<expr>)` for
 * [ExprBuilder] without stripping `*` continuation margins.
 */
private class MarkdownIfExprLexer(
    text: String,
    startInclusive: Int,
    endExclusive: Int,
    reporter: DocumentationIssueReporter,
) :
    AbstractDocLexer(
        text = text,
        startInclusive = startInclusive,
        endExclusive = endExclusive,
        reporter = reporter,
    ) {
    override fun skipLeadingLineMargin() {
        // Operates on already-normalized Markdown text (no `*` or `///` continuation margins).
    }

    /** Whether the opening `(` token has already been emitted by [nextToken]. */
    private var started = false

    /** Whether [exitExpr] has terminated expression tokenization (at `)` or recovery stop). */
    private var finished = false

    /** Offset in [text] immediately after the closing `)` (or recovery stop point). */
    val endOffsetAfterExpr: Int
        get() = index

    override fun exitExpr() {
        finished = true
    }

    override fun nextToken(): Token {
        if (!started) {
            started = true
            val start = index
            index++ // consume opening `(`
            enterExpr()
            return createToken(SharedTokenType.PAREN_OPEN, start, index)
        }
        while (!finished && index < endExclusive) {
            val token = tokenizeExpr()
            if (token != Token.NONE) {
                return token
            }
        }
        return createToken(SharedTokenType.EOF, index, index)
    }
}
