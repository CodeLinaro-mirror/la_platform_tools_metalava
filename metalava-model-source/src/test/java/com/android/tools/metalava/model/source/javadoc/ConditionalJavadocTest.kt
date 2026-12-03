/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.tools.metalava.model.source.javadoc

import com.android.tools.metalava.model.api.flags.ApiFlagAction
import com.android.tools.metalava.model.api.flags.FlagState
import kotlin.test.assertEquals
import org.junit.Test

class ConditionalJavadocTest : BaseJavadocTest() {
    fun checkConditionalParse(
        text: String,
        flags: Map<String, Boolean> = emptyMap(),
        surfaces: Set<String> = emptySet(),
        expectedJavadocIssues: String = "",
        expectedStructure: String,
    ) {
        checkParse(
            text,
            flagToEnabledStatus = flags,
            includedSurfaces = surfaces,
            expectedJavadocIssues = expectedJavadocIssues,
            expectedStructure = expectedStructure,
        )
    }

    @Test
    fun `Test if - missing expr`() {
        checkConditionalParse(
            """
                /**
                 * Before {@if {missing expr }}after.
                 */
            """,
            expectedJavadocIssues =
                """
                    2:11: missing <expr> [InvalidIfTag]
                    2:16: expected '(', found '{' [InvalidJavadoc]
                """,
            expectedStructure =
                """
                    text: 'Before after.'
                """,
        )
    }

    @Test
    fun `Test if - unbalanced parenthesis`() {
        checkConditionalParse(
            """
                /**
                 * Before {@if (flag(Flags.TEST_FLAG) {unbalanced parenthesis }}after.
                 */
            """,
            expectedJavadocIssues =
                """
                    2:39: expected ')', found '{' [InvalidJavadoc]
                """,
            expectedStructure =
                """
                    text: 'Before after.'
                """,
        )
    }

    @Test
    fun `Test if - unknown function`() {
        checkConditionalParse(
            """
                /**
                 * Before {@if (blah()) {unknown function }}after.
                 */
            """,
            expectedJavadocIssues =
                """
                    2:17: unknown function 'blah', expected 'flag' or 'surface' [InvalidJavadocExpr]
                """,
            expectedStructure =
                """
                    text: 'Before after.'
                """,
        )
    }

    @Test
    fun `Test if - missing true expression`() {
        checkConditionalParse(
            """
                /**
                 * Before {@if (flag(Flags.TEST_FLAG))}after.
                 */
            """,
            expectedJavadocIssues =
                """
                    2:39: expected '{', found '}' [InvalidJavadoc]
                """,
            expectedStructure =
                """
                    text: 'Before after.'
                """,
        )
    }

    @Test
    fun `Test if - qualified flag with underscores and numbers`() {
        checkConditionalParse(
            """
                /**
                 * Before {@if (flag(pkg.Flags.TEST_FLAG1))
                 *   {true }
                 * else
                 *   {false }
                 * }after.
                 */
            """,
            flags =
                mapOf(
                    "pkg.Flags.TEST_FLAG1" to false,
                ),
            expectedStructure =
                """
                    text: 'Before false after.'
                """,
        )
    }

    @Test
    fun `Test if - no else - false`() {
        checkConditionalParse(
            """
                /**
                 * Before {@if (flag(Flags.TEST_FLAG))
                 *   {true }
                 * }after.
                 */
            """,
            flags =
                mapOf(
                    "Flags.TEST_FLAG" to false,
                ),
            expectedStructure =
                """
                    text: 'Before after.'
                """,
        )
    }

    @Test
    fun `Test if - no else - true`() {
        checkConditionalParse(
            """
                /**
                 * Before {@if (flag(Flags.TEST_FLAG))
                 *   {true }
                 * }after.
                 */
            """,
            flags =
                mapOf(
                    "Flags.TEST_FLAG" to true,
                ),
            expectedStructure =
                """
                    text: 'Before true after.'
                """,
        )
    }

    @Test
    fun `Test if - with else - false`() {
        checkConditionalParse(
            """
                /**
                 * Before {@if (flag(Flags.TEST_FLAG))
                 *   {true }
                 * else
                 *   {false }
                 * }after.
                 */
            """,
            flags =
                mapOf(
                    "Flags.TEST_FLAG" to false,
                ),
            expectedStructure =
                """
                    text: 'Before false after.'
                """,
        )
    }

    @Test
    fun `Test if - with else - true`() {
        checkConditionalParse(
            """
                /**
                 * Before {@if (flag(Flags.TEST_FLAG))
                 *   {true }
                 * else
                 *   {false }
                 * }after.
                 */
            """,
            flags =
                mapOf(
                    "Flags.TEST_FLAG" to true,
                ),
            expectedStructure =
                """
                    text: 'Before true after.'
                """,
        )
    }

    @Test
    fun `Test if - inside if tag`() {
        checkConditionalParse(
            """
                /**
                 * Before {@if (flag(Flags.TEST_FLAG))
                 *   {{@if (flag(Flags.NESTED_TEST_FLAG))
                 *       {true }
                 *     else
                 *       {false }
                 *   }}
                 * }after.
                 */
            """,
            flags =
                mapOf(
                    "Flags.TEST_FLAG" to true,
                    "Flags.NESTED_TEST_FLAG" to true,
                ),
            expectedStructure =
                """
                    text: 'Before true after.'
                """,
        )
    }

    @Test
    fun `Test if - inside inline tag`() {
        checkConditionalParse(
            """
                /**
                 * {@literal Before {@if (flag(Flags.TEST_FLAG)) {inline }}after}.
                 */
            """,
            flags =
                mapOf(
                    "Flags.TEST_FLAG" to true,
                ),
            expectedStructure =
                """
                    inlineTag: literal
                      text: 'Before inline after'
                    text: '.'
                """,
        )
    }

    @Test
    fun `Test if - inside link tag - false`() {
        checkConditionalParse(
            """
                /**
                 * Before {@link {@if (flag(Flags.TEST_FLAG)) {ref1} else {ref2}} label} after.
                 */
            """,
            flags =
                mapOf(
                    "Flags.TEST_FLAG" to false,
                ),
            expectedStructure =
                """
                    text: 'Before '
                    inlineTag: link LabeledRefTagData(sourceReference=ref2, resolvedReference=ClassReference(qualifiedName=resolved.ref2))
                      text: 'label'
                    text: ' after.'
                """,
        )
    }

    @Test
    fun `Test if - inside link tag - true`() {
        checkConditionalParse(
            """
                /**
                 * Before {@link {@if (flag(Flags.TEST_FLAG)) {ref1} else {ref2}} label} after.
                 */
            """,
            flags =
                mapOf(
                    "Flags.TEST_FLAG" to true,
                ),
            expectedStructure =
                """
                    text: 'Before '
                    inlineTag: link LabeledRefTagData(sourceReference=ref1, resolvedReference=ClassReference(qualifiedName=resolved.ref1))
                      text: 'label'
                    text: ' after.'
                """,
        )
    }

    @Test
    fun `Test if - containing inline tag`() {
        checkConditionalParse(
            """
                /**
                 * Before {@if (flag(Flags.TEST_FLAG))
                 *   {{@code literal content} }
                 * }after.
                 */
            """,
            flags =
                mapOf(
                    "Flags.TEST_FLAG" to true,
                ),
            expectedStructure =
                """
                    text: 'Before '
                    inlineTag: code
                      text: 'literal content'
                    text: ' after.'
                """,
        )
    }

    @Test
    fun `Test if - containing inline tag - false`() {
        checkConditionalParse(
            """
                /**
                 * Before {@if (flag(Flags.TEST_FLAG))
                 *   {{@code literal content} }
                 * }after.
                 */
            """,
            flags =
                mapOf(
                    "Flags.TEST_FLAG" to false,
                ),
            expectedStructure =
                """
                    text: 'Before after.'
                """,
        )
    }

    @Test
    fun `Test if - containing inline tag followed by text - false`() {
        checkConditionalParse(
            """
                /**
                 * Before {@if (flag(Flags.TEST_FLAG)) { text before {@link SomeClass} text after }} after.
                 */
            """,
            flags =
                mapOf(
                    "Flags.TEST_FLAG" to false,
                ),
            expectedStructure =
                """
                    text: 'Before  after.'
                """,
        )
    }

    @Test
    fun `Test if - containing inline tag at end of branch - false`() {
        checkConditionalParse(
            """
                /**
                 * Before {@if (flag(Flags.TEST_FLAG)) { text before {@link SomeClass}}} after.
                 */
            """,
            flags =
                mapOf(
                    "Flags.TEST_FLAG" to false,
                ),
            expectedStructure =
                """
                    text: 'Before  after.'
                """,
        )
    }

    @Test
    fun `Test if surface - matching surface`() {
        checkConditionalParse(
            """
                /**
                 * Before {@if (surface("module-lib"))
                 *   {true }
                 * else
                 *   {false }
                 * }after.
                 */
            """,
            surfaces = setOf("public", "system", "module-lib"),
            expectedStructure =
                """
                    text: 'Before true after.'
                """,
        )
    }

    @Test
    fun `Test if surface - non-matching surface`() {
        checkConditionalParse(
            """
                /**
                 * Before {@if (surface("test"))
                 *   {true }
                 * else
                 *   {false }
                 * }after.
                 */
            """,
            surfaces = setOf("public", "system", "module-lib"),
            expectedStructure =
                """
                    text: 'Before false after.'
                """,
        )
    }

    @Test
    fun `Test if surface - missing argument`() {
        checkConditionalParse(
            """
                /**
                 * Before {@if (surface()) {true }}after.
                 */
            """,
            expectedJavadocIssues =
                """
                    2:25: expected string literal, found ')' [InvalidJavadoc]
                """,
            expectedStructure =
                """
                    text: 'Before after.'
                """,
        )
    }

    @Test
    fun `Test if surface - non-string argument`() {
        checkConditionalParse(
            """
                /**
                 * Before {@if (surface(public)) {true }}after.
                 */
            """,
            expectedJavadocIssues =
                """
                    2:25: expected string literal, found 'public' [InvalidJavadoc]
                """,
            expectedStructure =
                """
                    text: 'Before after.'
                """,
        )
    }

    @Test
    fun `Test if surface - unclosed string literal`() {
        checkConditionalParse(
            """
                /**
                 * Before {@if (surface("public
                 * )) {true }}after.
                 */
            """,
            expectedJavadocIssues =
                """
                    2:25: unclosed string literal [InvalidJavadoc]
                """,
            expectedStructure =
                """
                    text: 'Before after.'
                """,
        )
    }

    @Test
    fun `Test if surface - unclosed string literal ending with escaped quote`() {
        checkConditionalParse(
            """
                /**
                 * Before {@if (surface("public\"
                 * )) {true }}after.
                 */
            """,
            expectedJavadocIssues =
                """
                    2:25: unclosed string literal [InvalidJavadoc]
                """,
            expectedStructure =
                """
                    text: 'Before after.'
                """,
        )
    }

    @Test
    fun `Test if surface - invalid escape sequence`() {
        checkConditionalParse(
            """
                /**
                 * Before {@if (surface("a\xb")) {true }}after.
                 */
            """,
            expectedJavadocIssues =
                """
                    2:25: invalid escape sequence '\x' in string literal [InvalidJavadoc]
                """,
            expectedStructure =
                """
                    text: 'Before after.'
                """,
        )
    }

    @Test
    fun `Test if surface - unicode escape in surface name`() {
        checkConditionalParse(
            """
                /**
                 * Before {@if (surface("pub${'\\'}u006cic")) {true }}after.
                 */
            """,
            surfaces = setOf("public"),
            expectedStructure =
                """
                    text: 'Before true after.'
                """,
        )
    }

    @Test
    fun `Test if surface - empty surface name`() {
        checkConditionalParse(
            """
                /**
                 * Before {@if (surface("")) {true }}after.
                 */
            """,
            surfaces = setOf(""),
            expectedJavadocIssues =
                """
                    2:25: invalid surface name '', must match '[a-z-]+' [InvalidJavadocExpr]
                """,
            expectedStructure =
                """
                    text: 'Before after.'
                """,
        )
    }

    @Test
    fun `Test if surface - invalid surface name characters`() {
        checkConditionalParse(
            """
                /**
                 * Before {@if (surface("Public_2")) {true }}after.
                 */
            """,
            surfaces = setOf("Public_2"),
            expectedJavadocIssues =
                """
                    2:25: invalid surface name 'Public_2', must match '[a-z-]+' [InvalidJavadocExpr]
                """,
            expectedStructure =
                """
                    text: 'Before after.'
                """,
        )
    }

    @Test
    fun `Test if surface - extra token before closing paren`() {
        checkConditionalParse(
            """
                /**
                 * Before {@if (surface("public" "extra")) {true }}after.
                 */
            """,
            surfaces = setOf("public"),
            expectedJavadocIssues =
                """
                    2:34: expected ')' after surface name [InvalidJavadoc]
                """,
            expectedStructure =
                """
                    text: 'Before true after.'
                """,
        )
    }

    @Test
    fun `Test if flag - conditionFlagState passed to checkReference`() {
        val (_, context) =
            createTestDocCommentAndContext(
                input =
                    """
                        /**
                         * {@if (flag(Flags.KEPT_FLAG)) {{@link KeptTarget}}}
                         * {@if (flag(Flags.REVERTED_FLAG)) {{@link SkippedTarget}} else {{@link ElseTarget}}}
                         * {@if (flag(Flags.FINALIZED_FLAG)) {{@link FinalizedTarget}}}
                         * {@if (flag(Flags.KEPT_FLAG)) {{@if (flag(Flags.OTHER_KEPT_FLAG)) {{@link NestedTarget}}}}}
                         * {@if (surface("public")) {{@link SurfaceTarget}}}
                         * {@link OutsideTarget}
                         */
                    """,
                includedSurfaces = setOf("public"),
                flagActions =
                    mapOf(
                        "Flags.KEPT_FLAG" to ApiFlagAction.KEEP,
                        "Flags.OTHER_KEPT_FLAG" to ApiFlagAction.KEEP,
                        "Flags.REVERTED_FLAG" to ApiFlagAction.REVERT,
                        "Flags.FINALIZED_FLAG" to ApiFlagAction.FINALIZE,
                    ),
            )

        val keptState = FlagState.additionFlag("Flags.KEPT_FLAG", ApiFlagAction.KEEP)
        val otherKeptState = FlagState.additionFlag("Flags.OTHER_KEPT_FLAG", ApiFlagAction.KEEP)
        assertEquals(
            listOf(
                "resolved.KeptTarget" to keptState,
                "resolved.ElseTarget" to FlagState.NONE,
                "resolved.FinalizedTarget" to FlagState.NONE,
                "resolved.NestedTarget" to (keptState combineWith otherKeptState),
                "resolved.SurfaceTarget" to FlagState.NONE,
                "resolved.OutsideTarget" to FlagState.NONE,
            ),
            context.checkedReferences,
        )
    }

    @Test
    fun `Test if flag - inside reference tag target conditionFlagState`() {
        val (_, context) =
            createTestDocCommentAndContext(
                input =
                    """
                        /**
                         * {@link {@if (flag(Flags.KEPT_FLAG)) {InlineIfLinkTarget} else {SkippedLinkTarget}} label}
                         * {@link {@if (flag(Flags.REVERTED_FLAG)) {SkippedElseLinkTarget} else {ElseLinkTarget}} label}
                         * {@link Partial.{@if (flag(Flags.KEPT_FLAG)) {Target} else {Other}} label}
                         * {@link LabelOnlyTarget {@if (flag(Flags.KEPT_FLAG)) {flagged label}}}
                         * {@if (flag(Flags.OTHER_KEPT_FLAG)) {{@link {@if (flag(Flags.KEPT_FLAG)) {CombinedLinkTarget} else {FallbackTarget}}}}}
                         */
                    """,
                flagActions =
                    mapOf(
                        "Flags.KEPT_FLAG" to ApiFlagAction.KEEP,
                        "Flags.OTHER_KEPT_FLAG" to ApiFlagAction.KEEP,
                        "Flags.REVERTED_FLAG" to ApiFlagAction.REVERT,
                    ),
            )

        val keptState = FlagState.additionFlag("Flags.KEPT_FLAG", ApiFlagAction.KEEP)
        val otherKeptState = FlagState.additionFlag("Flags.OTHER_KEPT_FLAG", ApiFlagAction.KEEP)
        assertEquals(
            listOf(
                "resolved.InlineIfLinkTarget" to keptState,
                "resolved.ElseLinkTarget" to FlagState.NONE,
                "Partial.Target" to FlagState.NONE,
                "resolved.LabelOnlyTarget" to FlagState.NONE,
                "resolved.CombinedLinkTarget" to (otherKeptState combineWith keptState),
            ),
            context.checkedReferences,
        )
    }

    @Test
    fun `Test if - GJF-flattened whitespace around prose and punctuation`() {
        val prose =
            """
                /**
                 * foo {@if (flag(Flags.TEST_FLAG)) { bar } else { baz }} qux
                 */
            """
        checkConditionalParse(
            prose,
            flags = mapOf("Flags.TEST_FLAG" to true),
            expectedStructure =
                """
                    text: 'foo  bar  qux'
                """,
        )
        checkConditionalParse(
            prose,
            flags = mapOf("Flags.TEST_FLAG" to false),
            expectedStructure =
                """
                    text: 'foo  baz  qux'
                """,
        )

        val punctuation =
            """
                /**
                 * foo {@if (flag(Flags.TEST_FLAG)) { bar }}. Also {@if (flag(Flags.TEST_FLAG)) { baz }}, end.
                 */
            """
        checkConditionalParse(
            punctuation,
            flags = mapOf("Flags.TEST_FLAG" to true),
            expectedStructure =
                """
                    text: 'foo  bar . Also  baz , end.'
                """,
        )
        checkConditionalParse(
            punctuation,
            flags = mapOf("Flags.TEST_FLAG" to false),
            expectedStructure =
                """
                    text: 'foo . Also , end.'
                """,
        )
    }

    @Test
    fun `Test if - GJF-wrapped condition expressions`() {
        checkConditionalParse(
            """
                /**
                 * Returns info. {@if
                 * (
                 *     flag(
                 *         pkg
                 *             .Flags
                 *             .TEST_FLAG
                 *     )
                 * ) { See {@link
                 * Target} for details. }}
                 */
            """,
            flags = mapOf("pkg.Flags.TEST_FLAG" to true),
            expectedStructure =
                """
                    text: 'Returns info.  See '
                    inlineTag: link LabeledRefTagData(sourceReference=Target, resolvedReference=ClassReference(qualifiedName=resolved.Target))
                    text: ' for details.'
                """,
        )

        checkConditionalParse(
            """
                /**
                 * Before {@if
                 * (surface(
                 *     "system"
                 * )) { system }} after.
                 */
            """,
            surfaces = setOf("public", "system"),
            expectedStructure =
                """
                    text: 'Before  system  after.'
                """,
        )
    }

    @Test
    fun `Test if - nested wrapped if skipped when outer flag is false`() {
        checkConditionalParse(
            """
                /**
                 * Before {@if
                 * (flag(Flags.OUTER_FLAG)) {
                 *     {@if
                 *     (flag(
                 *         pkg.Flags.INNER_FLAG
                 *     )) { inner true } else { inner false }}
                 * } else { outer false }} after.
                 */
            """,
            flags = mapOf("Flags.OUTER_FLAG" to false, "pkg.Flags.INNER_FLAG" to true),
            expectedStructure =
                """
                    text: 'Before  outer false  after.'
                """,
        )
    }

    @Test
    fun `Test if - malformed nested if missing brace skipped without swallowing outer else`() {
        checkConditionalParse(
            """
                /**
                 * Before {@if (flag(Flags.OUTER_FLAG)) { {@if (flag(Flags.INNER_FLAG))} } else { outer false }} after.
                 */
            """,
            flags = mapOf("Flags.OUTER_FLAG" to false),
            expectedStructure =
                """
                    text: 'Before  outer false  after.'
                """,
        )

        checkConditionalParse(
            """
                /**
                 * Before {@if (flag(Flags.OUTER_FLAG)) { {@if (flag(Flags.INNER_FLAG) } } else { outer false }} after.
                 */
            """,
            flags = mapOf("Flags.OUTER_FLAG" to false),
            expectedStructure =
                """
                    text: 'Before  outer false  after.'
                """,
        )
    }

    @Test
    fun `Test if - consecutive tags and wrapped li items`() {
        val listComment =
            """
                /**
                 * <ul>
                 *   {@if (flag(Flags.FIRST)) { <li>{@link
                 *   First}: one. }}
                 *   <li>{@link Second}: two. {@if
                 *       (flag(Flags.FIRST)) { <li>{@link
                 *       Third}: three. }} {@if
                 *       (flag(Flags.SECOND)) { <li>{@link
                 *       Fourth}: four. }}
                 * </ul>
                 */
            """
        checkConditionalParse(
            listComment,
            flags = mapOf("Flags.FIRST" to true, "Flags.SECOND" to true),
            expectedStructure =
                """
                    text: '<ul>\n    <li>'
                    inlineTag: link LabeledRefTagData(sourceReference=First, resolvedReference=ClassReference(qualifiedName=resolved.First))
                    text: ': one.\n   <li>'
                    inlineTag: link LabeledRefTagData(sourceReference=Second, resolvedReference=ClassReference(qualifiedName=resolved.Second))
                    text: ': two.  <li>'
                    inlineTag: link LabeledRefTagData(sourceReference=Third, resolvedReference=ClassReference(qualifiedName=resolved.Third))
                    text: ': three.   <li>'
                    inlineTag: link LabeledRefTagData(sourceReference=Fourth, resolvedReference=ClassReference(qualifiedName=resolved.Fourth))
                    text: ': four.\n </ul>'
                """,
        )
        checkConditionalParse(
            listComment,
            flags = mapOf("Flags.FIRST" to false, "Flags.SECOND" to false),
            expectedStructure =
                """
                    text: '<ul>\n\n   <li>'
                    inlineTag: link LabeledRefTagData(sourceReference=Second, resolvedReference=ClassReference(qualifiedName=resolved.Second))
                    text: ': two.\n </ul>'
                """,
        )
    }

    @Test
    fun `Test if - and operator`() {
        val twoFlags =
            """
                /**
                 * Before {@if (flag(Flags.A) and flag(Flags.B)) {both} else {not both}}after.
                 */
            """
        for ((a, b, expected) in
            listOf(
                Triple(true, true, "Before bothafter."),
                Triple(true, false, "Before not bothafter."),
                Triple(false, true, "Before not bothafter."),
                Triple(false, false, "Before not bothafter."),
            )) {
            checkConditionalParse(
                twoFlags,
                flags = mapOf("Flags.A" to a, "Flags.B" to b),
                expectedStructure =
                    """
                        text: '$expected'
                    """,
            )
        }

        // Chained `and` combining `surface(...)` and `flag(...)`, wrapped across lines.
        checkConditionalParse(
            """
                /**
                 * Before {@if (surface("system")
                 *     and flag(Flags.A)
                 *     and flag(Flags.B)) {all}}after.
                 */
            """,
            flags = mapOf("Flags.A" to true, "Flags.B" to true),
            surfaces = setOf("public", "system"),
            expectedStructure =
                """
                    text: 'Before allafter.'
                """,
        )
    }

    @Test
    fun `Test if - contextual and inside flag reference`() {
        checkConditionalParse(
            """
                /**
                 * {@if (flag(pkg.and.Flags.and)) {ok}}
                 */
            """,
            flags = mapOf("pkg.and.Flags.and" to true),
            expectedStructure =
                """
                    text: 'ok'
                """,
        )
    }

    @Test
    fun `Test if - double ampersand reports helpful error and recovers`() {
        checkConditionalParse(
            """
                /**
                 * Before {@if (flag(Flags.A) && flag(Flags.B)) {both} else {not both}}after.
                 */
            """,
            flags = mapOf("Flags.A" to true, "Flags.B" to false),
            expectedJavadocIssues =
                """
                    2:31: unexpected '&&' in expression, use 'and' instead [InvalidJavadoc]
                """,
            expectedStructure =
                """
                    text: 'Before not bothafter.'
                """,
        )

        // Inside `flag(...)`, `&&` should report a paren error rather than an operator hint.
        checkConditionalParse(
            """
                /**
                 * {@if (flag(Flags.A && Flags.B)) {y}}
                 */
            """,
            flags = mapOf("Flags.A" to true),
            expectedJavadocIssues =
                """
                    2:23: expected ')' after field reference [InvalidJavadoc]
                """,
            expectedStructure =
                """
                    text: 'y'
                """,
        )
    }

    @Test
    fun `Test if - and expression error recovery fails closed`() {
        checkConditionalParse(
            """
                /**
                 * Before {@if (bad() and flag(Flags.TRUE)) {yes} else {no}}after.
                 */
            """,
            flags = mapOf("Flags.TRUE" to true),
            expectedJavadocIssues =
                """
                    2:17: unknown function 'bad', expected 'flag' or 'surface' [InvalidJavadocExpr]
                """,
            expectedStructure =
                """
                    text: 'Before noafter.'
                """,
        )

        checkConditionalParse(
            """
                /**
                 * Before {@if (flag(Flags.FALSE) and bad()) {yes} else {no}}after.
                 */
            """,
            flags = mapOf("Flags.FALSE" to false),
            expectedJavadocIssues =
                """
                    2:39: unknown function 'bad', expected 'flag' or 'surface' [InvalidJavadocExpr]
                """,
            expectedStructure =
                """
                    text: 'Before noafter.'
                """,
        )

        // common_typos_disable
        checkConditionalParse(
            """
                /**
                 * {@if (flag(Flags.TRUE) and) {b}}{@if (flag(Flags.TRUE) and and flag(Flags.TRUE)) {e}}{@if (&& flag(Flags.TRUE)) {a}}{@if (flag(Flags.TRUE) &&) {c}}end
                 */
            """,
            flags = mapOf("Flags.TRUE" to true),
            expectedJavadocIssues =
                """
                    2:30: expected expression, found ')' [InvalidJavadoc]
                    2:63: expected expression, found 'and' [InvalidJavadoc]
                    2:95: expected expression, found '&&' [InvalidJavadoc]
                    2:95: unexpected '&&' in expression, use 'and' instead [InvalidJavadoc]
                    2:143: unexpected '&&' in expression, use 'and' instead [InvalidJavadoc]
                    2:145: expected expression, found ')' [InvalidJavadoc]
                """,
            expectedStructure =
                """
                    text: 'end'
                """,
        )
        // common_typos_enable
    }

    @Test
    fun `Test if - and branchFlagState passed to checkReference`() {
        val (_, context) =
            createTestDocCommentAndContext(
                input =
                    """
                        /**
                         * {@if (flag(Flags.KEPT_A) and flag(Flags.KEPT_B)) {{@link BothKept}}}
                         * {@if (flag(Flags.KEPT_A) and flag(Flags.FINALIZED) and surface("public")) {{@link KeptFinalizedSurface}}}
                         * {@link {@if (flag(Flags.KEPT_A) and flag(Flags.KEPT_B)) {LinkTargetBothKept}} label}
                         */
                    """,
                includedSurfaces = setOf("public"),
                flagActions =
                    mapOf(
                        "Flags.KEPT_A" to ApiFlagAction.KEEP,
                        "Flags.KEPT_B" to ApiFlagAction.KEEP,
                        "Flags.FINALIZED" to ApiFlagAction.FINALIZE,
                    ),
            )

        val keptA = FlagState.additionFlag("Flags.KEPT_A", ApiFlagAction.KEEP)
        val keptB = FlagState.additionFlag("Flags.KEPT_B", ApiFlagAction.KEEP)
        val both = keptA combineWith keptB
        assertEquals(
            listOf(
                "resolved.BothKept" to both,
                "resolved.KeptFinalizedSurface" to keptA,
                "resolved.LinkTargetBothKept" to both,
            ),
            context.checkedReferences,
        )
    }

    @Test
    fun `Test if - parenthesized expressions`() {
        checkConditionalParse(
            """
                /**
                 * {@if ((
                 *     (flag(Flags.A))and(flag(Flags.B))
                 * )) {yes}}
                 * {@if (flag(Flags.C)) { {@if ((flag(Flags.A) and flag(Flags.B))) {skipped}} } else {kept}}
                 */
            """,
            flags = mapOf("Flags.A" to true, "Flags.B" to true, "Flags.C" to false),
            expectedStructure =
                """
                    text: 'yes\n kept'
                """,
        )
    }

    @Test
    fun `Test if - parenthesized expression error recovery`() {
        checkConditionalParse(
            """
                /**
                 * {@if (()) {a}}{@if ((flag(Flags.TRUE) and) and bad()) {d}}{@if ((flag(Flags.TRUE) flag(Flags.TRUE))) {f}}end
                 */
            """,
            flags = mapOf("Flags.TRUE" to true),
            expectedJavadocIssues =
                """
                    2:11: expected expression, found ')' [InvalidJavadoc]
                    2:45: expected expression, found ')' [InvalidJavadoc]
                    2:51: unknown function 'bad', expected 'flag' or 'surface' [InvalidJavadocExpr]
                    2:86: expected ')', found 'flag' [InvalidJavadoc]
                """,
            expectedStructure =
                """
                    text: 'end'
                """,
        )

        // Unclosed outer paren with inner paren, and extra closing paren.
        checkConditionalParse(
            """
                /**
                 * {@if ((flag(Flags.TRUE)) {ok}} {@if (flag(Flags.TRUE))) {extra}}
                 */
            """,
            flags = mapOf("Flags.TRUE" to true),
            expectedJavadocIssues =
                """
                    2:29: expected ')', found '{' [InvalidJavadoc]
                    2:58: unexpected ')' in '@if' tag [InvalidJavadoc]
                """,
            expectedStructure =
                """
                    text: 'ok extra'
                """,
        )
    }

    @Test
    fun `Test if - not operator and precedence`() {
        // TODO(b/593033687): Support prefix `not` (binding tighter than `and`) in conditional
        //  expressions instead of treating `not` as a function name.
        checkConditionalParse(
            """
                /**
                 * Before {@if (not flag(Flags.A)) {disabled} else {enabled}}after.
                 */
            """,
            flags = mapOf("Flags.A" to false),
            expectedJavadocIssues =
                """
                    2:21: expected '(' after function name [InvalidJavadoc]
                    2:21: expected ')', found 'flag' [InvalidJavadoc]
                    2:21: expected '{', found 'flag' [InvalidJavadoc]
                """,
            expectedStructure =
                """
                    text: 'Before flag(Flags.A)){disabled}else{enabled}}after.'
                """,
        )

        checkConditionalParse(
            """
                /**
                 * Before {@if (not (flag(Flags.A) and flag(Flags.B))) {nand} else {both}}after.
                 */
            """,
            flags = mapOf("Flags.A" to true, "Flags.B" to false),
            expectedJavadocIssues =
                """
                    2:17: unknown function 'not', expected 'flag' or 'surface' [InvalidJavadocExpr]
                """,
            expectedStructure =
                """
                    text: 'Before bothafter.'
                """,
        )

        // Identifiers merely starting with `not` remain function names.
        checkConditionalParse(
            """
                /**
                 * Before {@if (notFlag()) {x}}after.
                 */
            """,
            expectedJavadocIssues =
                """
                    2:17: unknown function 'notFlag', expected 'flag' or 'surface' [InvalidJavadocExpr]
                """,
            expectedStructure =
                """
                    text: 'Before after.'
                """,
        )
    }

    @Test
    fun `Test if - contextual not inside flag reference`() {
        checkConditionalParse(
            """
                /**
                 * {@if (flag(pkg.and.Flags.not) and flag(not.and)) {ok}}
                 */
            """,
            flags = mapOf("pkg.and.Flags.not" to true, "not.and" to true),
            expectedStructure =
                """
                    text: 'ok'
                """,
        )
    }

    @Test
    fun `Test if - exclamation reports helpful error and recovers`() {
        // TODO(b/593033687): Report a targeted error suggesting `not` instead of `!` and recover
        //  as negation instead of silently dropping `!` and evaluating the unnegated operand.
        checkConditionalParse(
            """
                /**
                 * {@if (!flag(Flags.A)) {disabled} else {enabled}}
                 */
            """,
            flags = mapOf("Flags.A" to false),
            expectedJavadocIssues =
                """
                    2:10: unexpected '!' in expression [InvalidJavadoc]
                """,
            expectedStructure =
                """
                    text: 'enabled'
                """,
        )

        checkConditionalParse(
            """
                /**
                 * {@if (!(flag(Flags.A) && !flag(Flags.B))) {true} else {false}}
                 */
            """,
            flags = mapOf("Flags.A" to true, "Flags.B" to false),
            expectedJavadocIssues =
                """
                    2:10: unexpected '!' in expression [InvalidJavadoc]
                    2:26: unexpected '&&' in expression, use 'and' instead [InvalidJavadoc]
                    2:29: unexpected '!' in expression [InvalidJavadoc]
                """,
            expectedStructure =
                """
                    text: 'false'
                """,
        )

        // Inside `flag(...)`, `!` should report a field-reference error rather than a `not` hint.
        checkConditionalParse(
            """
                /**
                 * Before {@if (flag(!Flags.A)) {x}}after.
                 */
            """,
            flags = mapOf("Flags.A" to true),
            expectedJavadocIssues =
                """
                    2:22: unexpected '!' in expression [InvalidJavadoc]
                """,
            expectedStructure =
                """
                    text: 'Before xafter.'
                """,
        )
    }

    @Test
    fun `Test if - not error recovery fails closed`() {
        // TODO(b/593033687): Report missing/invalid operand for `not` without cascading errors and
        //  fail closed to `false`.
        checkConditionalParse(
            """
                /**
                 * Before {@if (not bad()) {yes} else {no}}after.
                 */
            """,
            expectedJavadocIssues =
                """
                    2:21: expected '(' after function name [InvalidJavadoc]
                    2:21: expected ')', found 'bad' [InvalidJavadoc]
                    2:21: expected '{', found 'bad' [InvalidJavadoc]
                """,
            expectedStructure =
                """
                    text: 'Before bad()){yes}else{no}}after.'
                """,
        )

        checkConditionalParse(
            """
                /**
                 * {@if (not) {c}}end
                 */
            """,
            expectedJavadocIssues =
                """
                    2:13: expected '(' after function name [InvalidJavadoc]
                """,
            expectedStructure =
                """
                    text: 'end'
                """,
        )
    }

    @Test
    fun `Test if - not branchFlagState passed to checkReference`() {
        // TODO(b/593033687): Propagate inverted `branchFlagState` through `not` so `else` branches
        //  of `not flag(A)` and `not (flag(A) and flag(B))` receive the required kept flags.
        val (_, context) =
            createTestDocCommentAndContext(
                // common_typos_disable
                input =
                    """
                        /**
                         * {@if (not flag(Flags.KEPT_A)) {{@link SkippedNotKept}} else {{@link ElseOfNotKept}}}
                         * {@if (not flag(Flags.REVERTED)) {{@link TrueOfNotReverted}}}
                         * {@if (not not flag(Flags.KEPT_A)) {{@link DoubleNotKept}}}
                         * {@if (not (flag(Flags.KEPT_A) and flag(Flags.KEPT_B))) {{@link SkippedNand}} else {{@link ElseOfNand}}}
                         * {@if (not (flag(Flags.KEPT_A) and flag(Flags.REVERTED))) {{@link TrueOfNandReverted}}}
                         * {@if (flag(Flags.KEPT_A) and not flag(Flags.REVERTED)) {{@link KeptAndNotReverted}}}
                         */
                    """,
                // common_typos_enable
                flagActions =
                    mapOf(
                        "Flags.KEPT_A" to ApiFlagAction.KEEP,
                        "Flags.KEPT_B" to ApiFlagAction.KEEP,
                        "Flags.REVERTED" to ApiFlagAction.REVERT,
                    ),
                expectedIssues =
                    """
                        2:14: expected '(' after function name [InvalidJavadoc]
                        2:14: expected ')', found 'flag' [InvalidJavadoc]
                        2:14: expected '{', found 'flag' [InvalidJavadoc]
                        3:14: expected '(' after function name [InvalidJavadoc]
                        3:14: expected ')', found 'flag' [InvalidJavadoc]
                        3:14: expected '{', found 'flag' [InvalidJavadoc]
                        4:14: expected '(' after function name [InvalidJavadoc]
                        4:14: expected ')', found 'not' [InvalidJavadoc]
                        4:14: expected '{', found 'not' [InvalidJavadoc]
                        5:10: unknown function 'not', expected 'flag' or 'surface' [InvalidJavadocExpr]
                        6:10: unknown function 'not', expected 'flag' or 'surface' [InvalidJavadocExpr]
                        7:37: expected '(' after function name [InvalidJavadoc]
                        7:37: expected ')', found 'flag' [InvalidJavadoc]
                        7:37: expected '{', found 'flag' [InvalidJavadoc]
                    """,
            )

        assertEquals(
            listOf(
                "resolved.SkippedNotKept" to FlagState.NONE,
                "resolved.ElseOfNotKept" to FlagState.NONE,
                "resolved.TrueOfNotReverted" to FlagState.NONE,
                "resolved.DoubleNotKept" to FlagState.NONE,
                "resolved.ElseOfNand" to FlagState.NONE,
                "resolved.KeptAndNotReverted" to FlagState.NONE,
            ),
            context.checkedReferences,
        )
    }
}
