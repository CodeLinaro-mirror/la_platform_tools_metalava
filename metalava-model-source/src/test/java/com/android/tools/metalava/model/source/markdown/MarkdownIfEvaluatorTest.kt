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
    fun `multi-line block branch dedents conventional 4-space body indentation`() {
        val raw =
            """
                /// Intro.
                ///
                /// {@if (surface("system")) {
                ///     - Item one
                ///     - Item two
                /// }}
                ///
                /// Outro.
            """
                .trimIndent()
        val norm = NormalizedMarkdownText.normalize(raw)
        val context = createDocContext(raw, includedSurfaces = setOf("system"))

        val expanded =
            MarkdownIfEvaluator.evaluate(
                context = context,
                text = norm.text,
                startInclusive = 0,
                endExclusive = norm.text.length,
                normalizedReporter = norm.wrapReporter(context.reporter),
            )

        assertEquals("Intro.\n\n- Item one\n- Item two\n\nOutro.", expanded.text)
        val itemTwoOffset = expanded.text.indexOf("- Item two")
        assertEquals(
            raw.indexOf("- Item two"),
            norm.toRawOffset(expanded.offsetMap.toNormalizedOffset(itemTwoOffset)),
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
    fun `dedents continuation lines of multi-line code and literal tags with exact offset mapping`() {
        val rawCode =
            """
                /// {@if (flag(Flags.A)) {
                ///     {@code
                ///     int x = 1;
                ///         int y = 2;
                ///     }
                /// }}
            """
                .trimIndent()
        val normCode = NormalizedMarkdownText.normalize(rawCode)
        val codeCtx =
            createDocContext(rawCode, flagActions = mapOf("Flags.A" to ApiFlagAction.KEEP))
        val expCode =
            MarkdownIfEvaluator.evaluate(
                context = codeCtx,
                text = normCode.text,
                startInclusive = 0,
                endExclusive = normCode.text.length,
                normalizedReporter = normCode.wrapReporter(codeCtx.reporter),
            )
        assertEquals("{@code\nint x = 1;\n    int y = 2;\n}", expCode.text)
        assertEquals(
            FlagState.additionFlag("Flags.A", ApiFlagAction.KEEP),
            expCode.flagStateForRange(0, expCode.text.length),
        )
        for (idx in expCode.text.indices) {
            val normOffset = expCode.offsetMap.toNormalizedOffset(idx)
            assertEquals(expCode.text[idx], normCode.text[normOffset], "mismatch at index $idx")
            val rawOffset = normCode.toRawOffset(normOffset)
            assertEquals(expCode.text[idx], rawCode[rawOffset], "raw mismatch at index $idx")
        }
        assertEquals(
            normCode.text.indexOf("int x = 1;"),
            expCode.offsetMap.toNormalizedOffset(expCode.text.indexOf("int x = 1;")),
        )
        assertEquals(
            normCode.text.indexOf("    int y = 2;"),
            expCode.offsetMap.toNormalizedOffset(expCode.text.indexOf("    int y = 2;")),
        )
        assertEquals(
            normCode.text.indexOf("}"),
            expCode.offsetMap.toNormalizedOffset(expCode.text.indexOf("}")),
        )
        assertJavadocParserIssues("")

        val rawLiteral =
            """
                /// {@if (flag(Flags.A)) {
                ///     {@literal
                ///     alpha
                ///     beta
                ///     }
                /// }}
            """
                .trimIndent()
        val normLiteral = NormalizedMarkdownText.normalize(rawLiteral)
        val literalCtx =
            createDocContext(rawLiteral, flagActions = mapOf("Flags.A" to ApiFlagAction.KEEP))
        val expLiteral =
            MarkdownIfEvaluator.evaluate(
                context = literalCtx,
                text = normLiteral.text,
                startInclusive = 0,
                endExclusive = normLiteral.text.length,
                normalizedReporter = normLiteral.wrapReporter(literalCtx.reporter),
            )
        assertEquals("{@literal\nalpha\nbeta\n}", expLiteral.text)
        assertEquals(
            rawLiteral.indexOf("beta"),
            normLiteral.toRawOffset(
                expLiteral.offsetMap.toNormalizedOffset(expLiteral.text.indexOf("beta"))
            ),
        )
        assertJavadocParserIssues("")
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
    fun `blank multi-line branch emits empty text`() {
        val raw =
            """
                /// {@if (flag(Flags.A)) {
                ///     }}
            """
                .trimIndent()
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
        assertEquals("", expanded.text)
        assertJavadocParserIssues("")

        // Explicit inline spaces inside a single-line branch are still preserved.
        val rawSingle = "/// {@if (flag(Flags.A)) {    }}"
        val normSingle = NormalizedMarkdownText.normalize(rawSingle)
        val singleCtx =
            createDocContext(rawSingle, flagActions = mapOf("Flags.A" to ApiFlagAction.KEEP))
        val singleExp =
            MarkdownIfEvaluator.evaluate(
                context = singleCtx,
                text = normSingle.text,
                startInclusive = 0,
                endExclusive = normSingle.text.length,
                normalizedReporter = normSingle.wrapReporter(singleCtx.reporter),
            )
        assertEquals("    ", singleExp.text)
        assertJavadocParserIssues("")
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
    fun `preserves spaces on whitespace-only lines inside fenced code blocks`() {
        val flagA = mapOf("Flags.A" to ApiFlagAction.KEEP)

        // Call evaluate() directly because NormalizedMarkdownText.normalize trims blank `///`
        // lines before Stage 2 runs.
        val topLevelInput = "```text\n  \n```\n{@if (flag(Flags.A)) {x}}"
        val topLevelCtx = createDocContext(topLevelInput, flagActions = flagA)
        val topLevelExp =
            MarkdownIfEvaluator.evaluate(
                context = topLevelCtx,
                text = topLevelInput,
                startInclusive = 0,
                endExclusive = topLevelInput.length,
                normalizedReporter = topLevelCtx.reporter,
            )
        assertEquals("```text\n  \n```\nx", topLevelExp.text)
        assertJavadocParserIssues("")

        val dedentedInput = "{@if (flag(Flags.A)) {\n    ```text\n      \n    ```\n}}"
        val dedentedCtx = createDocContext(dedentedInput, flagActions = flagA)
        val dedentedExp =
            MarkdownIfEvaluator.evaluate(
                context = dedentedCtx,
                text = dedentedInput,
                startInclusive = 0,
                endExclusive = dedentedInput.length,
                normalizedReporter = dedentedCtx.reporter,
            )
        assertEquals("```text\n  \n```", dedentedExp.text)
        assertJavadocParserIssues("")

        // Whitespace-only lines outside fences are also preserved verbatim by slice emission.
        val outsideFenceInput = "  \n>  \n{@if (flag(Flags.A)) {x}}"
        val outsideFenceCtx = createDocContext(outsideFenceInput, flagActions = flagA)
        val outsideFenceExp =
            MarkdownIfEvaluator.evaluate(
                context = outsideFenceCtx,
                text = outsideFenceInput,
                startInclusive = 0,
                endExclusive = outsideFenceInput.length,
                normalizedReporter = outsideFenceCtx.reporter,
            )
        assertEquals("  \n>  \nx", outsideFenceExp.text)
        assertJavadocParserIssues("")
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
    fun `mid-line continuations preserve exact offsetMap and flagStateSpans`() {
        val flagAState = FlagState.additionFlag("Flags.A", ApiFlagAction.KEEP)
        val flagBState = FlagState.additionFlag("Flags.B", ApiFlagAction.KEEP)
        val flagsAB = mapOf("Flags.A" to ApiFlagAction.KEEP, "Flags.B" to ApiFlagAction.KEEP)

        val rawNestedIf =
            """
                /// {@if (flag(Flags.A)) {
                ///     {@if (flag(Flags.B)) {
                ///         X
                ///     }} after
                /// }}
            """
                .trimIndent()
        val (normNestedIf, expNestedIf) = evaluateMarkdown(rawNestedIf, flagActions = flagsAB)
        assertEquals("X after", expNestedIf.text)
        assertEquals(flagAState combineWith flagBState, expNestedIf.flagStateForRange(0, 1))
        assertEquals(flagAState, expNestedIf.flagStateForRange(1, expNestedIf.text.length))
        for (idx in expNestedIf.text.indices) {
            val normOffset = expNestedIf.offsetMap.toNormalizedOffset(idx)
            assertEquals(expNestedIf.text[idx], normNestedIf.text[normOffset], "norm mismatch $idx")
            assertEquals(
                expNestedIf.text[idx],
                rawNestedIf[normNestedIf.toRawOffset(normOffset)],
                "raw mismatch $idx",
            )
        }
        assertEquals(
            rawNestedIf.indexOf("after"),
            normNestedIf.toRawOffset(
                expNestedIf.offsetMap.toNormalizedOffset(expNestedIf.text.indexOf("after")),
            ),
        )

        val rawMultiCode =
            """
                /// {@if (flag(Flags.A)) {
                ///     {@code
                ///     x} after
                /// }}
            """
                .trimIndent()
        val (normMultiCode, expMultiCode) =
            evaluateMarkdown(rawMultiCode, flagActions = mapOf("Flags.A" to ApiFlagAction.KEEP))
        assertEquals("{@code\nx} after", expMultiCode.text)
        assertEquals(flagAState, expMultiCode.flagStateForRange(0, expMultiCode.text.length))
        for (idx in expMultiCode.text.indices) {
            val normOffset = expMultiCode.offsetMap.toNormalizedOffset(idx)
            assertEquals(
                expMultiCode.text[idx],
                normMultiCode.text[normOffset],
                "norm mismatch $idx",
            )
            assertEquals(
                expMultiCode.text[idx],
                rawMultiCode[normMultiCode.toRawOffset(normOffset)],
                "raw mismatch $idx",
            )
        }
        assertEquals(
            rawMultiCode.indexOf("after"),
            normMultiCode.toRawOffset(
                expMultiCode.offsetMap.toNormalizedOffset(expMultiCode.text.indexOf("after")),
            ),
        )

        val rawTopLevel =
            """
                /// before {@if (flag(Flags.A)) {
                ///     X
                /// }} after
            """
                .trimIndent()
        val (normTopLevel, expTopLevel) =
            evaluateMarkdown(rawTopLevel, flagActions = mapOf("Flags.A" to ApiFlagAction.KEEP))
        assertEquals("before X after", expTopLevel.text)
        assertEquals(FlagState.NONE, expTopLevel.flagStateForRange(0, "before ".length))
        assertEquals(
            flagAState,
            expTopLevel.flagStateForRange("before ".length, "before X".length),
        )
        assertEquals(
            FlagState.NONE,
            expTopLevel.flagStateForRange("before X".length, expTopLevel.text.length),
        )
        assertEquals(
            rawTopLevel.indexOf("X"),
            normTopLevel.toRawOffset(
                expTopLevel.offsetMap.toNormalizedOffset(expTopLevel.text.indexOf("X")),
            ),
        )
        assertEquals(
            rawTopLevel.indexOf("after"),
            normTopLevel.toRawOffset(
                expTopLevel.offsetMap.toNormalizedOffset(expTopLevel.text.indexOf("after")),
            ),
        )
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

        // `not(...)` without space, `surface(...)`, contextual `and`/`not` field segments, and
        // multi-line wrapped conditions.
        val multiLineRaw =
            """
                /// {@if (not(flag(pkg.and.Flags.not))
                ///     and (surface("public") and flag(Flags.B))) {
                ///     **shown**
                /// }}
            """
                .trimIndent()
        val (_, multiLine) =
            evaluateMarkdown(
                multiLineRaw,
                flagActions = mapOf("pkg.and.Flags.not" to revert, "Flags.B" to keep),
                includedSurfaces = setOf("public"),
            )
        assertEquals("**shown**", multiLine.text)
        assertEquals(flagB, multiLine.flagStateForRange(0, multiLine.text.length))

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
    fun `balanced braces inside code work and unbalanced closing brace ends branch early`() {
        val flagA = mapOf("Flags.A" to ApiFlagAction.KEEP)

        // Multi-line branch starting with 8-space indented code containing balanced `{}` dedents
        // by the minimum interior indent (4) in a single pass.
        val balancedRaw =
            """
                /// {@if (flag(Flags.A)) {
                ///         void foo() {}
                ///
                ///     Text after indented code block.
                /// }}
            """
                .trimIndent()
        val (balancedNorm, balancedExp) = evaluateMarkdown(balancedRaw, flagActions = flagA)
        assertEquals("    void foo() {}\n\nText after indented code block.", balancedExp.text)
        assertExactCharsAndOffsets(balancedRaw, balancedNorm, balancedExp)

        // Under the balanced-`{}` contract, an unbalanced `}` inside a branch closes it early.
        val unbalancedRaw = "/// {@if (flag(Flags.A)) {use `}` here}}"
        val (_, unbalancedExp) =
            evaluateMarkdown(
                unbalancedRaw,
                flagActions = flagA,
                expectedIssues =
                    """
                        1:33: expected '}' to close '@if' tag, found '`' [InvalidJavadoc]
                    """,
            )
        assertEquals("use `` here}}", unbalancedExp.text)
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

    @Test
    fun `nested indented multi-line inline if and multi-line if wrapping blockquote`() {
        val flagA = mapOf("Flags.A" to ApiFlagAction.KEEP)
        val flagB = mapOf("Flags.B" to ApiFlagAction.KEEP)
        val flagsAB = flagA + flagB

        // Cumulative dedent across nested indented multi-line `{@if}` preserves relative indented
        // code blocks and exact raw diagnostic offsets (`/// h` anchors JEP 467 `stripIndent` at 0
        // so the outer 4-space indent remains active).
        val nestedRaw =
            """
                /// h
                ///     {@if (flag(Flags.A)) {
                ///         {@if (flag(Flags.B)) {
                ///             line 1
                ///             line 2
                ///
                ///                 code();
                ///         }}
                ///     }}
            """
                .trimIndent()
        val (nestedNorm, nestedExp) = evaluateMarkdown(nestedRaw, flagActions = flagsAB)
        assertEquals("h\n    line 1\n    line 2\n\n        code();", nestedExp.text)
        assertExactCharsAndOffsets(nestedRaw, nestedNorm, nestedExp)

        // Multi-line `{@if}` wraps `>` lines from outside so CommonMark merges adjacent lines into
        // one blockquote when active and emits no stray `>` when inactive.
        val quoteRaw =
            """
                /// > Paragraph 1.
                /// {@if (flag(Flags.A)) {
                ///     >
                ///     > Paragraph 2.
                /// }}
            """
                .trimIndent()
        val (quoteNorm, quoteActive) = evaluateMarkdown(quoteRaw, flagActions = flagA)
        assertEquals("> Paragraph 1.\n>\n> Paragraph 2.", quoteActive.text)
        assertExactCharsAndOffsets(quoteRaw, quoteNorm, quoteActive)

        val (_, quoteInactive) =
            evaluateMarkdown(quoteRaw, flagActions = mapOf("Flags.A" to ApiFlagAction.REVERT))
        assertEquals("> Paragraph 1.\n", quoteInactive.text)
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
     * Verifies virtual-space expansion when dedenting by a non-multiple-of-4 column count splits a
     * tab or lands immediately before a tab (matching `NormalizedMarkdownText.normalizeSlice`).
     */
    @Test
    fun `multi-line branch dedent expands virtual spaces to preserve tab-stop alignment`() {
        val keepA = mapOf("Flags.A" to ApiFlagAction.KEEP)
        for (tabLine in listOf("/// \tbar", "///   \tbar")) {
            val raw = "/// {@if (flag(Flags.A)) {\n///   foo\n///\n$tabLine\n/// }}"
            val (norm, expanded) = evaluateMarkdown(raw, flagActions = keepA)
            assertEquals("foo\n\n  bar", expanded.text, "tabLine=$tabLine")
            assertEquals(
                norm.text.indexOf("bar"),
                expanded.offsetMap.toNormalizedOffset(expanded.text.indexOf("bar")),
                "tabLine=$tabLine",
            )
            assertEquals(
                norm.text.indexOf('\t'),
                expanded.offsetMap.toNormalizedOffset(expanded.text.indexOf("  bar")),
                "tabLine=$tabLine",
            )
        }
    }

    @Test
    fun `respects slice bounds, list-marker opening indent, asymmetric else dedent, and clamping`() {
        val keepA = mapOf("Flags.A" to ApiFlagAction.KEEP)
        val revertA = mapOf("Flags.A" to ApiFlagAction.REVERT)

        // Sub-slice starting mid-line must ignore indentation preceding `startInclusive`.
        val prefix = "        "
        val body = "{@if (flag(Flags.A)) {\n    line1\n    line2\n}}"
        val suffix = " trailing"
        val full = prefix + body + suffix
        val testCtx = createDocContext(text = full, flagActions = keepA)
        val slowSlice =
            MarkdownIfEvaluator.evaluate(
                context = testCtx,
                text = full,
                startInclusive = prefix.length,
                endExclusive = prefix.length + body.length,
                normalizedReporter = testCtx.reporter,
            )
        assertEquals("line1\nline2", slowSlice.text)
        assertEquals(full.indexOf("line1"), slowSlice.offsetMap.toNormalizedOffset(0))

        val fastFull = "    plain text tail"
        val fastSlice =
            MarkdownIfEvaluator.evaluate(
                context = testCtx,
                text = fastFull,
                startInclusive = 4,
                endExclusive = 14,
                normalizedReporter = testCtx.reporter,
            )
        assertEquals("plain text", fastSlice.text)
        assertEquals(4, fastSlice.offsetMap.toNormalizedOffset(0))

        // Multi-paragraph `{@if}` opened on a list-marker line preserves required continuation
        // indent.
        val listRaw =
            """
                /// - {@if (flag(Flags.A)) {
                ///   p1
                ///
                ///   p2
                /// }}
            """
                .trimIndent()
        val (_, listExp) = evaluateMarkdown(listRaw, flagActions = keepA)
        assertEquals("- p1\n\n  p2", listExp.text)

        val deepListRaw =
            """
                ///   - {@if (flag(Flags.A)) {
                ///         p1
                ///
                ///         p2
                /// }}
            """
                .trimIndent()
        val (_, deepListExp) = evaluateMarkdown(deepListRaw, flagActions = keepA)
        assertEquals("  - p1\n\n    p2", deepListExp.text)

        // Multi-line `else` branch dedents using its own minimum indentation (asymmetric from
        // `true`).
        val elseRaw =
            """
                /// {@if (flag(Flags.A)) {
                ///   trueLine
                /// } else {
                ///       elseOne
                ///       elseTwo
                /// }}
            """
                .trimIndent()
        val (_, elseExp) = evaluateMarkdown(elseRaw, flagActions = revertA)
        assertEquals("elseOne\nelseTwo", elseExp.text)

        // When branch body is shallower than the opening line, extra dedent clamps to 0.
        val clampRaw =
            """
                ///     {@if (flag(Flags.A)) {
                ///   shallow1
                ///   shallow2
                /// }}
            """
                .trimIndent()
        val (_, clampExp) = evaluateMarkdown(clampRaw, flagActions = keepA)
        assertEquals("    shallow1\n  shallow2", clampExp.text)
    }

    @Test
    fun `expands tabs on whitespace-only lines when dedenting`() {
        val raw =
            listOf(
                    "/// {@if (flag(Flags.A)) {",
                    "///   ```",
                    "///   a",
                    "/// \t",
                    "///   \t",
                    "///   b",
                    "///   ```",
                    "/// }}",
                )
                .joinToString("\n")
        val (_, exp) = evaluateMarkdown(raw, flagActions = mapOf("Flags.A" to ApiFlagAction.KEEP))
        assertEquals("```\na\n  \n  \nb\n```", exp.text)
    }

    @Test
    fun `nested multi-line if on list-item line accounts for outer dedent and enclosing list indent`() {
        val actions = mapOf("Flags.A" to ApiFlagAction.KEEP, "Flags.B" to ApiFlagAction.KEEP)

        // Inner multi-line `{@if}` on a list-item line inside an outer 4-space-indented `{@if}`:
        // `Second para` must keep its 2-space list continuation indent rather than dedenting to 0.
        val outerIndentedListRaw =
            """
                /// {@if (flag(Flags.A)) {
                ///     - {@if (flag(Flags.B)) {
                ///           First para
                ///
                ///           Second para
                ///       }}
                /// }}
            """
                .trimIndent()
        val (outerIndentedNorm, outerIndentedExp) =
            evaluateMarkdown(outerIndentedListRaw, flagActions = actions)
        assertEquals("- First para\n\n  Second para", outerIndentedExp.text)
        assertExactCharsAndOffsets(outerIndentedListRaw, outerIndentedNorm, outerIndentedExp)

        // Inner list item indented 2 columns past `outerDedent = 4` keeps its 4-column continuation
        // indent (`"  - "`).
        val nestedIndentedListRaw =
            """
                /// {@if (flag(Flags.A)) {
                ///     Intro
                ///
                ///       - {@if (flag(Flags.B)) {
                ///             First para
                ///
                ///             Second para
                ///         }}
                /// }}
            """
                .trimIndent()
        val (_, nestedIndentedListExp) =
            evaluateMarkdown(nestedIndentedListRaw, flagActions = actions)
        assertEquals("Intro\n\n  - First para\n\n    Second para", nestedIndentedListExp.text)

        // Counterfactual: 4+ extra columns past `outerDedent = 4` (`"    - "` after dedenting) is
        // an indented code block, not a list item, so `- ` must not add list continuation indent.
        val indentedCodeDashRaw =
            """
                /// {@if (flag(Flags.A)) {
                ///     Intro
                ///
                ///         - {@if (flag(Flags.B)) {
                ///             code1
                ///
                ///             code2
                ///         }}
                /// }}
            """
                .trimIndent()
        val (_, indentedCodeDashExp) = evaluateMarkdown(indentedCodeDashRaw, flagActions = actions)
        assertEquals("Intro\n\n    - code1\n\n    code2", indentedCodeDashExp.text)

        // Nested list item inside an outer >=4-column ordered list item (`10. `) preserves both the
        // enclosing list indent (4) and the nested bullet indent (2) = 6 columns.
        val nestedInOrderedListRaw =
            """
                /// 10. {@if (flag(Flags.A)) {
                ///         - {@if (flag(Flags.B)) {
                ///               First para
                ///
                ///               Second para
                ///           }}
                ///     }}
            """
                .trimIndent()
        val (nestedInOrderedNorm, nestedInOrderedExp) =
            evaluateMarkdown(nestedInOrderedListRaw, flagActions = actions)
        assertEquals("10. - First para\n\n      Second para", nestedInOrderedExp.text)
        assertExactCharsAndOffsets(nestedInOrderedListRaw, nestedInOrderedNorm, nestedInOrderedExp)

        // Nested list item on a later line inside an outer >=4-column ordered list item (`10. `).
        val nestedAfterParaRaw =
            """
                /// 10. {@if (flag(Flags.A)) {
                ///         Intro
                ///
                ///         - {@if (flag(Flags.B)) {
                ///               First para
                ///
                ///               Second para
                ///           }}
                ///     }}
            """
                .trimIndent()
        val (_, nestedAfterParaExp) = evaluateMarkdown(nestedAfterParaRaw, flagActions = actions)
        assertEquals("10. Intro\n\n    - First para\n\n      Second para", nestedAfterParaExp.text)

        // Counterfactual: outer 4-space indented code `{@if}` must NOT treat `- ` on its interior
        // line as a list item.
        val outerIndentedCodeRaw =
            """
                /// Intro
                ///
                ///     {@if (flag(Flags.A)) {
                ///         - {@if (flag(Flags.B)) {
                ///               code1
                ///
                ///               code2
                ///           }}
                ///     }}
            """
                .trimIndent()
        val (_, outerIndentedCodeExp) =
            evaluateMarkdown(outerIndentedCodeRaw, flagActions = actions)
        assertEquals("Intro\n\n    - code1\n\n    code2", outerIndentedCodeExp.text)

        // Counterfactual: a branch shallower than an enclosing >=4-column list item (`1000. `,
        // 6 columns) exits the list item; 4 leading spaces before `- ` is then an indented code
        // block rather than a list item.
        val exitedDeepListRaw =
            """
                /// 1000. {@if (flag(Flags.A)) {
                ///       Intro
                ///
                ///     - {@if (flag(Flags.B)) {
                ///         code1
                ///
                ///         code2
                ///     }}
                /// }}
            """
                .trimIndent()
        val (_, exitedDeepListExp) = evaluateMarkdown(exitedDeepListRaw, flagActions = actions)
        assertEquals("1000. Intro\n\n    - code1\n\n    code2", exitedDeepListExp.text)

        // Tab crossing `outerDedent = 2` before `- {@if` splits cleanly into 2 virtual spaces
        // followed by `- ` (total continuation indent = 4 columns).
        val tabOuterDedentRaw =
            listOf(
                    "/// {@if (flag(Flags.A)) {",
                    "///   Intro",
                    "///",
                    "/// \t- {@if (flag(Flags.B)) {",
                    "/// \t\tFirst para",
                    "///",
                    "/// \t\tSecond para",
                    "///   }}",
                    "/// }}",
                )
                .joinToString("\n")
        val (_, tabOuterDedentExp) = evaluateMarkdown(tabOuterDedentRaw, flagActions = actions)
        assertEquals("Intro\n\n  - First para\n\n\tSecond para", tabOuterDedentExp.text)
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
