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
 * nested `{@if (<expr>)}` conditions.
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

    /** Evaluate `[startInclusive, endExclusive)` of [text], emitting slices when [active]. */
    private fun processRange(
        startInclusive: Int,
        endExclusive: Int,
        active: Boolean,
        flagState: FlagState,
    ) {
        var scan = startInclusive
        var pendingStart = startInclusive
        while (scan < endExclusive) {
            val afterIf = matchInlineIfTagStart(text, scan, endExclusive)
            if (afterIf >= 0) {
                if (active) {
                    emitSlice(pendingStart, scan, flagState)
                }
                val nextPos =
                    evaluateInlineIfTag(
                        ifStartOffset = scan,
                        afterIfKeyword = afterIf,
                        limit = endExclusive,
                        active = active,
                        enclosingFlagState = flagState,
                    )
                scan = nextPos
                pendingStart = nextPos
            } else {
                scan++
            }
        }
        if (active) {
            emitSlice(pendingStart, endExclusive, flagState)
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
        limit: Int,
        active: Boolean,
        enclosingFlagState: FlagState,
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
            processRange(
                startInclusive = trueBodyStart,
                endExclusive = limit,
                active = active && result,
                flagState = branchFlagState,
            )
            normalizedReporter.report(
                SourceModelIssues.INVALID_JAVADOC,
                "expected '}' to close true branch",
                limit,
            )
            return limit
        }

        processRange(
            startInclusive = trueBodyStart,
            endExclusive = trueClosePos,
            active = active && result,
            flagState = branchFlagState,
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
                processRange(
                    startInclusive = elseBodyStart,
                    endExclusive = limit,
                    active = active && !result,
                    flagState = branchFlagState,
                )
                normalizedReporter.report(
                    SourceModelIssues.INVALID_JAVADOC,
                    "expected '}' to close else branch",
                    limit,
                )
                return limit
            }
            processRange(
                startInclusive = elseBodyStart,
                endExclusive = elseClosePos,
                active = active && !result,
                flagState = branchFlagState,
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
