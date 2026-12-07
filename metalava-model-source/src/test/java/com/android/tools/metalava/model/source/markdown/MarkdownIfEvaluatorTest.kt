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

import com.android.tools.metalava.model.api.flags.ApiFlagAction
import com.android.tools.metalava.model.api.flags.FlagState
import com.android.tools.metalava.model.source.SourceModelIssues
import com.android.tools.metalava.model.source.doc.BaseDocCommentTest
import com.android.tools.metalava.model.source.doc.DocCommentContext
import kotlin.test.assertEquals
import org.junit.Test

class MarkdownIfEvaluatorTest : BaseDocCommentTest() {
    @Test
    fun `fast path without inline if preserves text and exact identity offsets`() {
        val raw = "/// Hello **world** with [Foo]"
        val norm = NormalizedMarkdownText.normalize(raw)
        val context = createDocContext(raw)

        val expanded =
            MarkdownIfEvaluator.evaluate(
                context = context,
                text = norm.text,
                startInclusive = 0,
                endExclusive = norm.text.length,
                normalizedReporter = norm.wrapReporter(context.reporter),
            )

        assertEquals("Hello **world** with [Foo]", expanded.text)
        assertEquals(emptyList(), expanded.flagStateSpans)
        assertEquals(
            raw.indexOf("[Foo]"),
            norm.toRawOffset(expanded.offsetMap.toNormalizedOffset(expanded.text.indexOf("[Foo]")))
        )
        assertJavadocParserIssues("")
    }

    @Test
    fun `inline if evaluates true and false branches with FlagStateSpan and exact raw offsets`() {
        val raw = "/// Before {@if (flag(Flags.A)) {[NewApi]} else {[OldApi]}} after."
        val norm = NormalizedMarkdownText.normalize(raw)

        val enabledCtx =
            createDocContext(
                raw,
                flagActions = mapOf("Flags.A" to ApiFlagAction.KEEP),
            )
        val enabledResult =
            MarkdownIfEvaluator.evaluate(
                context = enabledCtx,
                text = norm.text,
                startInclusive = 0,
                endExclusive = norm.text.length,
                normalizedReporter = norm.wrapReporter(enabledCtx.reporter),
            )
        assertEquals("Before [NewApi] after.", enabledResult.text)
        val newApiStart = enabledResult.text.indexOf("[NewApi]")
        val newApiEnd = newApiStart + "[NewApi]".length
        assertEquals(
            FlagState.additionFlag("Flags.A", ApiFlagAction.KEEP),
            enabledResult.flagStateForRange(newApiStart, newApiEnd),
        )
        assertEquals(FlagState.NONE, enabledResult.flagStateForRange(0, 6))
        assertEquals(
            raw.indexOf("[NewApi]"),
            norm.toRawOffset(enabledResult.offsetMap.toNormalizedOffset(newApiStart)),
        )
        assertJavadocParserIssues("")

        val disabledCtx =
            createDocContext(
                raw,
                flagActions = mapOf("Flags.A" to ApiFlagAction.REVERT),
            )
        val disabledResult =
            MarkdownIfEvaluator.evaluate(
                context = disabledCtx,
                text = norm.text,
                startInclusive = 0,
                endExclusive = norm.text.length,
                normalizedReporter = norm.wrapReporter(disabledCtx.reporter),
            )
        assertEquals("Before [OldApi] after.", disabledResult.text)
        val oldApiStart = disabledResult.text.indexOf("[OldApi]")
        assertEquals(FlagState.NONE, disabledResult.flagStateForRange(oldApiStart, oldApiStart + 8))
        assertEquals(
            raw.indexOf("[OldApi]"),
            norm.toRawOffset(disabledResult.offsetMap.toNormalizedOffset(oldApiStart)),
        )
        assertJavadocParserIssues("")
    }

    @Test
    fun `validates invalid expressions even inside inactive branches and reports exact raw line and column`() {
        val raw =
            "/// {@if (flag(Flags.OFF)) {\n" + "    ///     {@if (unknown()) {x}}\n" + "    /// }}"
        val norm = NormalizedMarkdownText.normalize(raw)
        val context = createDocContext(raw, flagToEnabledStatus = mapOf("Flags.OFF" to false))

        val expanded =
            MarkdownIfEvaluator.evaluate(
                context = context,
                text = norm.text,
                startInclusive = 0,
                endExclusive = norm.text.length,
                normalizedReporter = norm.wrapReporter(context.reporter),
            )

        assertEquals("", expanded.text)

        // Line 2 is "    ///     {@if (unknown()) {x}}": `unknown` starts at 1-based column 19.
        assertJavadocParserIssues(
            """
                2:19: unknown function 'unknown', expected 'flag' or 'surface' [InvalidJavadocExpr]
            """
        )
    }

    @Test
    fun `slice shifts flagStateSpans and offsetMap accurately`() {
        val raw = "/// IOException {@if (flag(Flags.A)) {if invalid}}"
        val norm = NormalizedMarkdownText.normalize(raw)
        val context = createDocContext(raw, flagActions = mapOf("Flags.A" to ApiFlagAction.KEEP))

        val expanded =
            MarkdownIfEvaluator.evaluate(
                context = context,
                text = norm.text,
                startInclusive = 0,
                endExclusive = norm.text.length,
                normalizedReporter = norm.wrapReporter(context.reporter),
            )
        assertEquals("IOException if invalid", expanded.text)

        val sliced = expanded.slice("IOException ".length)
        assertEquals("if invalid", sliced.text)
        assertEquals(
            FlagState.additionFlag("Flags.A", ApiFlagAction.KEEP),
            sliced.flagStateForRange(0, sliced.text.length),
        )

        // Verify wrapped reporter on sliced text maps offset 3 ("invalid") to exact raw offset.
        val wrapped = sliced.offsetMap.wrapReporter(norm.wrapReporter(context.reporter))
        wrapped.report(SourceModelIssues.INVALID_JAVADOC, "test", 3)

        // In `/// IOException {@if (flag(Flags.A)) {if invalid}}`, `invalid` is at 1-based col 42.
        assertJavadocParserIssues(
            """
                1:42: test [InvalidJavadoc]
            """
        )
    }

    @Test
    fun `drains extra tokens inside condition expression without leaking branch text`() {
        val raw = "/// {@if (flag(Flags.A) extra) {body}} after"
        val norm = NormalizedMarkdownText.normalize(raw)

        val enabledCtx = createDocContext(raw, flagActions = mapOf("Flags.A" to ApiFlagAction.KEEP))
        val enabledExp =
            MarkdownIfEvaluator.evaluate(
                context = enabledCtx,
                text = norm.text,
                startInclusive = 0,
                endExclusive = norm.text.length,
                normalizedReporter = norm.wrapReporter(enabledCtx.reporter),
            )
        assertEquals("body after", enabledExp.text)
        assertJavadocParserIssues(
            """
                1:25: expected ')', found 'extra' [InvalidJavadoc]
            """
        )

        val disabledCtx =
            createDocContext(raw, flagActions = mapOf("Flags.A" to ApiFlagAction.REVERT))
        val disabledExp =
            MarkdownIfEvaluator.evaluate(
                context = disabledCtx,
                text = norm.text,
                startInclusive = 0,
                endExclusive = norm.text.length,
                normalizedReporter = norm.wrapReporter(disabledCtx.reporter),
            )
        assertEquals(" after", disabledExp.text)
        assertJavadocParserIssues(
            """
                1:25: expected ')', found 'extra' [InvalidJavadoc]
            """
        )
    }

    @Test
    fun `does not treat whitespace after open brace at as inline if`() {
        val raw = "/// {@ if (flag(Flags.A)) {x}}"
        val norm = NormalizedMarkdownText.normalize(raw)
        val context = createDocContext(raw, flagActions = mapOf("Flags.A" to ApiFlagAction.KEEP))
        val expanded =
            MarkdownIfEvaluator.evaluate(
                context = context,
                text = norm.text,
                startInclusive = 0,
                endExclusive = norm.text.length,
                normalizedReporter = norm.wrapReporter(context.reporter),
            )
        assertEquals("{@ if (flag(Flags.A)) {x}}", expanded.text)
        assertEquals(emptyList(), expanded.flagStateSpans)
        assertJavadocParserIssues("")
    }

    @Test
    fun `findMatchingCloseBrace skips string literals inside nested if conditions`() {
        val raw = "/// {@if (flag(Flags.A)) {{@if (surface(\"}\")) {inner}} after}}"
        val norm = NormalizedMarkdownText.normalize(raw)
        val context = createDocContext(raw, flagActions = mapOf("Flags.A" to ApiFlagAction.KEEP))
        val expanded =
            MarkdownIfEvaluator.evaluate(
                context = context,
                text = norm.text,
                startInclusive = 0,
                endExclusive = norm.text.length,
                normalizedReporter = norm.wrapReporter(context.reporter),
            )
        assertEquals(" after", expanded.text)
        assertJavadocParserIssues(
            """
                1:41: invalid surface name '}', must match '[a-z-]+' [InvalidJavadocExpr]
            """
        )
    }

    @Test
    fun `does not evaluate nested condition expression inside inactive branch`() {
        val raw = "/// {@if (flag(Flags.OUTER)) {{@if (flag(Flags.INNER)) {x}}}}"
        val norm = NormalizedMarkdownText.normalize(raw)
        val evaluatedFlags = mutableListOf<String>()
        val baseContext =
            createDocContext(
                raw,
                flagToEnabledStatus = mapOf("Flags.OUTER" to false, "Flags.INNER" to true),
            )
        val trackingContext =
            object : DocCommentContext by baseContext {
                override fun isFlagEnabled(flagName: String): Boolean {
                    evaluatedFlags.add(flagName)
                    return baseContext.isFlagEnabled(flagName)
                }
            }
        val expanded =
            MarkdownIfEvaluator.evaluate(
                context = trackingContext,
                text = norm.text,
                startInclusive = 0,
                endExclusive = norm.text.length,
                normalizedReporter = norm.wrapReporter(baseContext.reporter),
            )
        assertEquals("", expanded.text)
        assertEquals(listOf("Flags.OUTER"), evaluatedFlags)
        assertJavadocParserIssues("")
    }

    /**
     * Normalize [raw], evaluate `{@if}` tags with the given flag/surface configuration, assert
     * [expectedIssues], and return both the [NormalizedMarkdownText] and [ExpandedMarkdown].
     */
    private fun evaluateMarkdown(
        raw: String,
        flagActions: Map<String, ApiFlagAction> = emptyMap(),
        flagToEnabledStatus: Map<String, Boolean> = emptyMap(),
        includedSurfaces: Set<String> = emptySet(),
        expectedIssues: String = "",
    ): Pair<NormalizedMarkdownText, ExpandedMarkdown> {
        val norm = NormalizedMarkdownText.normalize(raw)
        val context =
            createDocContext(
                text = raw,
                flagToEnabledStatus = flagToEnabledStatus,
                includedSurfaces = includedSurfaces,
                flagActions = flagActions,
            )
        val expanded =
            MarkdownIfEvaluator.evaluate(
                context = context,
                text = norm.text,
                startInclusive = 0,
                endExclusive = norm.text.length,
                normalizedReporter = norm.wrapReporter(context.reporter),
            )
        assertJavadocParserIssues(expectedIssues)
        return norm to expanded
    }

    @Test
    fun `wrapped inline if branches allow four-space and tab continuation lines`() {
        val flagA = mapOf("Flags.A" to ApiFlagAction.KEEP)
        val flagARevert = mapOf("Flags.A" to ApiFlagAction.REVERT)

        val rawTrue =
            """
                /// {@if (flag(Flags.A)) {first line
                ///     second line}}
            """
                .trimIndent()
        val (_, expTrue) = evaluateMarkdown(rawTrue, flagActions = flagA)
        assertEquals("first line\n    second line", expTrue.text)

        val rawElse =
            """
                /// {@if (flag(Flags.A)) {a} else {first line
                ///     second line}}
            """
                .trimIndent()
        val (_, expElse) = evaluateMarkdown(rawElse, flagActions = flagARevert)
        assertEquals("first line\n    second line", expElse.text)

        val rawTab = "/// {@if (flag(Flags.A)) {first line\n/// \tsecond line}}"
        val (_, expTab) = evaluateMarkdown(rawTab, flagActions = flagA)
        assertEquals("first line\n\tsecond line", expTab.text)
    }

    @Test
    fun `advanceIfConditionParens handles escaped quotes, escaped backslashes, and prose quotes`() {
        val flagA = mapOf("Flags.A" to ApiFlagAction.KEEP)

        val rawEscapedQuote = "/// {@if (flag(Flags.A)) {{@if (surface(\"\\\"}\")) {inner}} after}}"
        val (_, expEscapedQuote) =
            evaluateMarkdown(
                rawEscapedQuote,
                flagActions = flagA,
                expectedIssues =
                    """
                        1:41: invalid surface name '"}', must match '[a-z-]+' [InvalidJavadocExpr]
                    """,
            )
        assertEquals(" after", expEscapedQuote.text)

        val rawEscapedBackslash =
            "/// {@if (flag(Flags.A)) {{@if (surface(\"\\\\\")) {inner}} after}}"
        val (_, expEscapedBackslash) =
            evaluateMarkdown(
                rawEscapedBackslash,
                flagActions = flagA,
                expectedIssues =
                    """
                        1:41: invalid surface name '\', must match '[a-z-]+' [InvalidJavadocExpr]
                    """,
            )
        assertEquals(" after", expEscapedBackslash.text)

        val rawProseQuote = "/// {@if (flag(Flags.A)) {foo \"bar}}"
        val (_, expProseQuote) = evaluateMarkdown(rawProseQuote, flagActions = flagA)
        assertEquals("foo \"bar", expProseQuote.text)
    }

    @Test
    fun `inline if evaluates and, not, parenthesized grouping, precedence, and FlagState`() {
        val keep = ApiFlagAction.KEEP
        val revert = ApiFlagAction.REVERT
        val flagA = FlagState.additionFlag("Flags.A", keep)
        val flagB = FlagState.additionFlag("Flags.B", keep)
        val flagAB = flagA combineWith flagB

        // Truth table for `and` plus combined `FlagState` on the true branch only.
        val andRaw = "/// {@if (flag(Flags.A) and flag(Flags.B)) {both} else {other}}"
        val (_, andTT) =
            evaluateMarkdown(andRaw, flagActions = mapOf("Flags.A" to keep, "Flags.B" to keep))
        assertEquals("both", andTT.text)
        assertEquals(flagAB, andTT.flagStateForRange(0, andTT.text.length))

        for (actions in
            listOf(
                mapOf("Flags.A" to keep, "Flags.B" to revert),
                mapOf("Flags.A" to revert, "Flags.B" to keep),
                mapOf("Flags.A" to revert, "Flags.B" to revert),
            )) {
            val (_, res) = evaluateMarkdown(andRaw, flagActions = actions)
            assertEquals("other", res.text)
            assertEquals(FlagState.NONE, res.flagStateForRange(0, res.text.length))
        }

        // `not` truth table, double negation, and `else`-branch `FlagState` propagation.
        val notRaw = "/// {@if (not flag(Flags.A)) {off} else {on}}"
        val (_, notTrue) = evaluateMarkdown(notRaw, flagActions = mapOf("Flags.A" to revert))
        assertEquals("off", notTrue.text)
        assertEquals(FlagState.NONE, notTrue.flagStateForRange(0, notTrue.text.length))

        val (_, notFalse) = evaluateMarkdown(notRaw, flagActions = mapOf("Flags.A" to keep))
        assertEquals("on", notFalse.text)
        assertEquals(flagA, notFalse.flagStateForRange(0, notFalse.text.length))

        val (_, doubleNot) =
            evaluateMarkdown(
                "/// {@if (not not flag(Flags.A)) {on} else {off}}", // NOTYPO
                flagActions = mapOf("Flags.A" to keep),
            )
        assertEquals("on", doubleNot.text)
        assertEquals(flagA, doubleNot.flagStateForRange(0, doubleNot.text.length))

        // Precedence: `not` binds tighter than `and`; parentheses override it.
        val ungroupedRaw = "/// {@if (not flag(Flags.A) and flag(Flags.B)) {yes} else {no}}"
        val groupedRaw = "/// {@if (not (flag(Flags.A) and flag(Flags.B))) {yes} else {no}}"
        val (_, ungroupedFF) =
            evaluateMarkdown(
                ungroupedRaw,
                flagActions = mapOf("Flags.A" to revert, "Flags.B" to revert),
            )
        assertEquals("no", ungroupedFF.text)

        val (_, ungroupedFT) =
            evaluateMarkdown(
                ungroupedRaw,
                flagActions = mapOf("Flags.A" to revert, "Flags.B" to keep),
            )
        assertEquals("yes", ungroupedFT.text)
        assertEquals(flagB, ungroupedFT.flagStateForRange(0, ungroupedFT.text.length))

        val (_, groupedFF) =
            evaluateMarkdown(
                groupedRaw,
                flagActions = mapOf("Flags.A" to revert, "Flags.B" to revert),
            )
        assertEquals("yes", groupedFF.text)
        assertEquals(FlagState.NONE, groupedFF.flagStateForRange(0, groupedFF.text.length))

        val (_, groupedTT) =
            evaluateMarkdown(
                groupedRaw,
                flagActions = mapOf("Flags.A" to keep, "Flags.B" to keep),
            )
        assertEquals("no", groupedTT.text)
        assertEquals(flagAB, groupedTT.flagStateForRange(0, groupedTT.text.length))

        // Skipping valid nested parenthesized expressions inside an inactive outer branch.
        val skippedRaw =
            "/// {@if (flag(Flags.A)) {{@if (not (flag(Flags.B) and (surface(\"public\")))) {inner}}} else {kept}}"
        val (_, skipped) = evaluateMarkdown(skippedRaw, flagActions = mapOf("Flags.A" to revert))
        assertEquals("kept", skipped.text)
    }

    @Test
    fun `inline if diagnoses rejected && and ! operators and malformed compound expressions`() {
        val keep = ApiFlagAction.KEEP
        val revert = ApiFlagAction.REVERT

        // `&&` and `!` report targeted diagnostics with exact raw 1-based line:col offsets and
        // recover as `and` / `not`.
        val rejectedRaw = "/// {@if (!flag(Flags.A) && flag(Flags.B)) {yes} else {no}}"
        val (_, rejected) =
            evaluateMarkdown(
                rejectedRaw,
                flagActions = mapOf("Flags.A" to revert, "Flags.B" to keep),
                expectedIssues =
                    """
                        1:11: unexpected '!' in expression, use 'not' instead [InvalidJavadoc]
                        1:26: unexpected '&&' in expression, use 'and' instead [InvalidJavadoc]
                    """,
            )
        assertEquals("yes", rejected.text)

        // Malformed `and` operand fails closed.
        val (_, trailingAnd) =
            evaluateMarkdown(
                "/// {@if (flag(Flags.A) and) {yes} else {no}}",
                flagActions = mapOf("Flags.A" to keep),
                expectedIssues = "1:28: expected expression, found ')' [InvalidJavadoc]",
            )
        assertEquals("no", trailingAnd.text)

        // Missing outer `)` around a parenthesized primary reports `expected ')'` at `{` and
        // recovers cleanly (both active and nested inside an inactive outer branch).
        val (_, unclosedParen) =
            evaluateMarkdown(
                "/// {@if ((flag(Flags.A)) {yes} else {no}}",
                flagActions = mapOf("Flags.A" to keep),
                expectedIssues = "1:27: expected ')', found '' [InvalidJavadoc]",
            )
        assertEquals("yes", unclosedParen.text)

        val (_, unclosedNested) =
            evaluateMarkdown(
                "/// {@if (flag(Flags.A)) {{@if ((flag(Flags.B)) {broken}}} else {kept}}",
                flagActions = mapOf("Flags.A" to revert),
                expectedIssues = "1:49: expected ')', found '' [InvalidJavadoc]",
            )
        assertEquals("kept", unclosedNested.text)
    }

    @Test
    fun `evaluates inline if inside backticks and fenced code blocks`() {
        val flagA = mapOf("Flags.A" to ApiFlagAction.KEEP)
        val raw =
            """
                /// Inline `{@if (flag(Flags.A)) {yes}}`.
                ///
                /// ```text
                /// {@if (flag(Flags.A)) {expanded}}
                /// ```
            """
                .trimIndent()
        val (norm, exp) = evaluateMarkdown(raw, flagActions = flagA)
        assertEquals("Inline `yes`.\n\n```text\nexpanded\n```", exp.text)
        assertExactCharsAndOffsets(raw, norm, exp)
    }

    /** Verifies diagnostics and recovery across structural error paths in `evaluateInlineIfTag`. */
    @Test
    fun `inline if reports diagnostics and recovers on malformed tag syntax`() {
        val keepA = mapOf("Flags.A" to ApiFlagAction.KEEP)
        val revertA = mapOf("Flags.A" to ApiFlagAction.REVERT)

        // Missing `(` before condition expression skips `{ ... }` and the closing `}`.
        val (_, missingParen) =
            evaluateMarkdown(
                "/// before {@if {body}} after",
                flagActions = keepA,
                expectedIssues =
                    """
                        1:12: missing <expr> [InvalidIfTag]
                        1:17: expected '(', found '{' [InvalidJavadoc]
                    """,
            )
        assertEquals("before  after", missingParen.text)
        assertEquals(emptyList(), missingParen.flagStateSpans)

        // Missing `{` for the true branch leaves non-`}` text intact and consumes a closing `}`.
        val (_, missingTrueBrace) =
            evaluateMarkdown(
                "/// {@if (flag(Flags.A)) x} after",
                flagActions = keepA,
                expectedIssues = "1:26: expected '{', found 'x' [InvalidJavadoc]",
            )
        assertEquals("x} after", missingTrueBrace.text)

        val (_, missingTrueBraceAtClose) =
            evaluateMarkdown(
                "/// {@if (flag(Flags.A))} after",
                flagActions = keepA,
                expectedIssues = "1:25: expected '{', found '}' [InvalidJavadoc]",
            )
        assertEquals(" after", missingTrueBraceAtClose.text)

        // Unclosed true branch still emits the active body up to EOF and reports the missing `}`.
        val (_, unclosedTrue) =
            evaluateMarkdown(
                "/// {@if (flag(Flags.A)) {body",
                flagActions = keepA,
                expectedIssues = "1:31: expected '}' to close true branch [InvalidJavadoc]",
            )
        assertEquals("body", unclosedTrue.text)

        // Missing `{` after `else` preserves the emitted true branch and recovers before the tail.
        val (_, missingElseBrace) =
            evaluateMarkdown(
                "/// {@if (flag(Flags.A)) {yes} else no} after",
                flagActions = keepA,
                expectedIssues = "1:37: expected '{' after 'else', found 'n' [InvalidJavadoc]",
            )
        assertEquals("yesno} after", missingElseBrace.text)

        val (_, missingElseBraceAtClose) =
            evaluateMarkdown(
                "/// {@if (flag(Flags.A)) {yes} else} after",
                flagActions = keepA,
                expectedIssues = "1:36: expected '{' after 'else', found '}' [InvalidJavadoc]",
            )
        assertEquals("yes after", missingElseBraceAtClose.text)

        // Unclosed `else` branch still emits the active body up to EOF and reports the missing `}`.
        val (_, unclosedElse) =
            evaluateMarkdown(
                "/// {@if (flag(Flags.A)) {yes} else {fallback",
                flagActions = revertA,
                expectedIssues = "1:46: expected '}' to close else branch [InvalidJavadoc]",
            )
        assertEquals("fallback", unclosedElse.text)
    }

    @Test
    fun `handles flag span merging, prefix identifiers, else boundary, inner negated else, unicode space, and nested braces`() {
        val actions = mapOf("Flags.A" to ApiFlagAction.KEEP, "Flags.B" to ApiFlagAction.KEEP)

        // Adjacent tags with equal FlagState merge into one span; distinct states stay separate.
        val adjRaw =
            "/// {@if (flag(Flags.A)) {one}}{@if (flag(Flags.A)) {two}}{@if (flag(Flags.B)) {three}}"
        val (adjNorm, adjExp) = evaluateMarkdown(adjRaw, flagActions = actions)
        assertEquals("onetwothree", adjExp.text)
        assertEquals(2, adjExp.flagStateSpans.size)
        assertEquals(0, adjExp.flagStateSpans[0].startInclusive)
        assertEquals(6, adjExp.flagStateSpans[0].endExclusive)
        assertEquals(6, adjExp.flagStateSpans[1].startInclusive)
        assertEquals(11, adjExp.flagStateSpans[1].endExclusive)
        assertExactCharsAndOffsets(adjRaw, adjNorm, adjExp)

        // Non-`{@if` identifier sharing prefix and identifier starting with `else` stay verbatim.
        val boundaryRaw = "/// {@ifdef foo} {@if (flag(Flags.A)) {yes} elsewhere}"
        val (_, boundaryExp) =
            evaluateMarkdown(
                boundaryRaw,
                flagActions = actions,
                expectedIssues =
                    "1:45: expected '}' to close '@if' tag, found 'e' [InvalidJavadoc]",
            )
        assertEquals("{@ifdef foo} yeselsewhere}", boundaryExp.text)

        // Active outer flag combined with an inner negated-flag `else` branch.
        val nestedRaw =
            "/// {@if (flag(Flags.A)) {outer {@if (not flag(Flags.B)) {no} else {inner}}}}"
        val (nestedNorm, nestedExp) = evaluateMarkdown(nestedRaw, flagActions = actions)
        assertEquals("outer inner", nestedExp.text)
        assertEquals(2, nestedExp.flagStateSpans.size)
        assertExactCharsAndOffsets(nestedRaw, nestedNorm, nestedExp)

        // Missing closing `}` of the outer `{@if ...}` tag after a valid branch.
        val missingOuterClose = "/// {@if (flag(Flags.A)) {ok}"
        val (_, missingExp) =
            evaluateMarkdown(
                missingOuterClose,
                flagActions = actions,
                expectedIssues = "1:30: expected '}' to close '@if' tag, found '' [InvalidJavadoc]",
            )
        assertEquals("ok", missingExp.text)

        // Unicode horizontal whitespace (NBSP) between `{@if` and `(` matches
        // `advanceIfConditionParens`.
        val nbspRaw = "/// {@if (flag(Flags.A)) {{@if\u00A0(surface(\"}\")) {x}}}}"
        val (_, nbspExp) =
            evaluateMarkdown(
                nbspRaw,
                flagActions = actions,
                expectedIssues =
                    "1:41: invalid surface name '}', must match '[a-z-]+' [InvalidJavadocExpr]",
            )
        assertEquals("", nbspExp.text)

        // Deeply nested balanced braces stay linear via the precomputed closing-brace map.
        val deepBraces = "{".repeat(2000) + "}".repeat(2000)
        val deepRaw = "/// {@if (flag(Flags.A)) {$deepBraces}}"
        val (_, deepExp) = evaluateMarkdown(deepRaw, flagActions = actions)
        assertEquals(deepBraces, deepExp.text)
    }

    /**
     * Assert that every character in [expanded] matches both [norm] and [raw] at its mapped offset.
     */
    private fun assertExactCharsAndOffsets(
        raw: String,
        norm: NormalizedMarkdownText,
        expanded: ExpandedMarkdown,
    ) {
        for (idx in expanded.text.indices) {
            val normOffset = expanded.offsetMap.toNormalizedOffset(idx)
            assertEquals(
                expanded.text[idx],
                norm.text[normOffset],
                "norm mismatch at index $idx in '${expanded.text}'",
            )
            assertEquals(
                expanded.text[idx],
                raw[norm.toRawOffset(normOffset)],
                "raw mismatch at index $idx in '${expanded.text}'",
            )
        }
    }
}
