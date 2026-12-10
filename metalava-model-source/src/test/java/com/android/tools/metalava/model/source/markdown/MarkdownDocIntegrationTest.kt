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
import com.android.tools.metalava.model.doc.DocCommentOutputFormat
import com.android.tools.metalava.model.source.doc.BaseDocCommentTest
import com.android.tools.metalava.model.source.doc.DocComment
import com.android.tools.metalava.model.source.doc.DocCommentFormat
import com.android.tools.metalava.model.source.doc.JavaSummaryTruncationWorkaround
import com.android.tools.metalava.model.source.doc.TestDocCommentContext
import com.android.tools.metalava.model.source.javadoc.ContainsInlineTagVisitor
import com.android.tools.metalava.model.source.javadoc.InvalidBlockUseVisitor
import com.android.tools.metalava.model.source.javadoc.TextContainsAnyVisitor
import com.android.tools.metalava.model.source.javadoc.asPlainText
import java.io.PrintWriter
import java.io.StringWriter
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Test

class MarkdownDocIntegrationTest : BaseDocCommentTest() {
    private fun createMarkdownDocComment(
        input: String,
        flagActions: Map<String, ApiFlagAction> = emptyMap(),
        includedSurfaces: Set<String> = emptySet(),
        headingLevelOffset: Int = 1,
        expectedIssues: String = "",
    ): Pair<DocComment, TestDocCommentContext> {
        val text = input.trimIndent()
        val baseContext =
            createDocContext(
                text,
                flagActions = flagActions,
                includedSurfaces = includedSurfaces,
            )
        val context =
            TestDocCommentContext(
                reporter = baseContext.reporter,
                flagActions = flagActions,
                includedSurfaces = includedSurfaces,
                headingLevelOffset = headingLevelOffset,
            )
        val docComment =
            DocComment.createDocComment(
                context = context,
                text = text,
                reporter = context.reporter,
                format = DocCommentFormat.MARKDOWN,
            )
        // Trigger lazy initialization of description and all block tags.
        docComment.description
        docComment.blockTagSections.forEach {
            it.tagData
            it.description
        }
        assertJavadocParserIssues(expectedIssues)
        return docComment to context
    }

    private fun printDoc(
        docComment: DocComment,
        outputFormat: DocCommentOutputFormat,
        applyWorkaround: Boolean = false,
    ): String {
        val sw = StringWriter()
        val rewriter = if (applyWorkaround) JavaSummaryTruncationWorkaround.INSTANCE else null
        PrintWriter(sw).use { writer -> docComment.print(writer, outputFormat, rewriter) }
        return sw.toString().trimEnd('\n')
    }

    @Test
    fun `parses and prints full Markdown comment with pre-extracted block tags in HTML and PRESERVE`() {
        val (doc, _) =
            createMarkdownDocComment(
                """
                    /// # Overview
                    ///
                    /// Uses [Foo] and [a *bar*][Bar].
                    ///
                    /// @param <T> **bold** type param
                    /// @param x
                    ///   - first option
                    ///   - second option
                    /// @throws IOException if `x` < 0
                    /// @see Baz *extra*
                """,
                headingLevelOffset = 3,
            )

        assertEquals(
            """
                /**
                 * <h4 id="overview">Overview</h4>
                 * <p>Uses {@link resolved.Foo Foo} and {@linkplain resolved.Bar a <em>bar</em>}.</p>
                 *
                 * @param <T> <strong>bold</strong> type param
                 * @param x <ul>
                 * <li>first option</li>
                 * <li>second option</li>
                 * </ul>
                 * @throws resolved.IOException if <code>x</code> &lt; 0
                 * @see resolved.Baz <em>extra</em>
                 */
            """
                .trimIndent(),
            printDoc(doc, DocCommentOutputFormat.HTML),
        )

        assertEquals(
            """
                /// # Overview
                ///
                /// Uses [`Foo`][resolved.Foo] and [a *bar*][resolved.Bar].
                ///
                /// @param <T> **bold** type param
                /// @param x
                ///   - first option
                ///   - second option
                /// @throws resolved.IOException if `x` < 0
                /// @see resolved.Baz *extra*
            """
                .trimIndent(),
            printDoc(doc, DocCommentOutputFormat.PRESERVE),
        )
    }

    @Test
    fun `single-line paragraph vs non-paragraph block requiredSpace formatting`() {
        val (singlePara, _) = createMarkdownDocComment("/// Simple doc.")
        assertEquals("/** Simple doc. */", printDoc(singlePara, DocCommentOutputFormat.HTML))
        assertEquals("/// Simple doc.", printDoc(singlePara, DocCommentOutputFormat.PRESERVE))

        val (headingOnly, _) = createMarkdownDocComment("/// # Title")
        assertEquals(
            """
                /**
                 * <h2 id="title">Title</h2>
                 */
            """
                .trimIndent(),
            printDoc(headingOnly, DocCommentOutputFormat.HTML),
        )
    }

    @Test
    fun `JavaSummaryTruncationWorkaround rewrites e_g_ in prose without double escaping`() {
        val (doc, _) = createMarkdownDocComment("/// Handles e.g. [Foo] values.")
        assertEquals(
            "/** Handles e.g.&nbsp;{@link resolved.Foo Foo} values. */",
            printDoc(doc, DocCommentOutputFormat.HTML, applyWorkaround = true),
        )
        assertEquals(
            "/// Handles e.g.&nbsp;[`Foo`][resolved.Foo] values.",
            printDoc(doc, DocCommentOutputFormat.PRESERVE, applyWorkaround = true),
        )

        // Code spans are skipped; first sentence `.` stops scanning before later `e.g. `.
        val (skipped, _) = createMarkdownDocComment("/// See `e.g. a`. Then e.g. later.")
        assertEquals(
            "/** See <code>e.g. a</code>. Then e.g. later. */",
            printDoc(skipped, DocCommentOutputFormat.HTML, applyWorkaround = true),
        )
    }

    @Test
    fun `PlainTextExtractor, TextContainsAnyVisitor, InvalidBlockUseVisitor, and ContainsInlineTagVisitor`() {
        val (doc, _) =
            createMarkdownDocComment(
                """
                    /// Returns *non-empty* value or `null`, see [Foo#bar(int)] and {@inheritDoc}.
                    ///
                    /// ```java
                    /// // @hide inside code block is safe
                    /// // {@inheritDoc} inside code block is literal
                    /// ```
                """
            )
        val desc = assertNotNull(doc.description)

        // PlainTextExtractor ignores code spans, code reference links, inline tags, and code
        // blocks.
        assertEquals("Returns non-empty value or , see  and .", desc.asPlainText())

        // TextContainsAnyVisitor matches code spans (`null`), prose, and CodeReferenceNode target.
        assertTrue(doc.check(TextContainsAnyVisitor { "null" in it }))
        assertTrue(doc.check(TextContainsAnyVisitor { "Foo#bar" in it }))

        // InvalidBlockUseVisitor exempts `@hide` inside code spans and code blocks.
        assertFalse(doc.check(InvalidBlockUseVisitor.INSTANCE))

        // ContainsInlineTagVisitor detects real `{@inheritDoc}` in prose.
        assertTrue(doc.check(ContainsInlineTagVisitor("inheritDoc")))

        // Counterfactual: `@hide` in prose IS flagged by InvalidBlockUseVisitor.
        val (badProse, _) = createMarkdownDocComment("/// Do not write @hide here.")
        assertTrue(badProse.check(InvalidBlockUseVisitor.INSTANCE))

        // Counterfactual: `{@inheritDoc}` ONLY in code span/block is NOT detected.
        val (codeOnlyInherit, _) =
            createMarkdownDocComment(
                """
                    /// Use `{@inheritDoc}` in docs.
                    ///
                    /// ```
                    /// {@inheritDoc}
                    /// ```
                """
            )
        assertFalse(codeOnlyInherit.check(ContainsInlineTagVisitor("inheritDoc")))
    }

    @Test
    fun `DescriptionOwner append punctuation and cross-format composition`() {
        // Single paragraph without `.` gets `.` before `<br>` (HTML) or blank line (PRESERVE).
        val (noDot, _) = createMarkdownDocComment("/// Returns the value")
        val noDotAppended = noDot.append("Requires permission.")
        assertEquals(
            """
                /**
                 * Returns the value.
                 * <br>
                 * Requires permission.
                 */
            """
                .trimIndent(),
            printDoc(noDotAppended, DocCommentOutputFormat.HTML),
        )
        assertEquals(
            """
                /// Returns the value.
                ///
                /// Requires permission.
            """
                .trimIndent(),
            printDoc(noDotAppended, DocCommentOutputFormat.PRESERVE),
        )

        // Multi-paragraph or code block does NOT get a stray `.` appended after closing block tag.
        val (multiPara, _) =
            createMarkdownDocComment(
                """
                    /// First paragraph.
                    ///
                    /// Second paragraph
                """
            )
        val multiAppended = multiPara.append("Appended note.")
        assertEquals(
            """
                /**
                 * <p>First paragraph.</p>
                 * <p>Second paragraph</p>
                 * <br>
                 * Appended note.
                 */
            """
                .trimIndent(),
            printDoc(multiAppended, DocCommentOutputFormat.HTML),
        )

        // Cross-format: appending MarkdownContent to a traditional Javadoc comment renders HTML.
        val (javadoc, _) = createTestDocCommentAndContext("/** Traditional summary */")
        val (markdown, _) = createMarkdownDocComment("/// Inlined *markdown* with [Foo].")
        val composed = javadoc.append(assertNotNull(markdown.description))
        assertEquals(
            """
                /**
                 * Traditional summary.
                 * <br>
                 * Inlined <em>markdown</em> with {@link resolved.Foo Foo}.
                 */
            """
                .trimIndent(),
            printDoc(composed, DocCommentOutputFormat.HTML),
        )
    }

    @Test
    fun `rich inline tags and conditional if tags integrate cleanly in both output formats`() {
        val (doc, ctx) =
            createMarkdownDocComment(
                """
                    /// {@summary See *bold* [Foo]}
                    ///
                    /// {@if (flag(test.Flags.ENABLE)) {
                    /// Guarded [Bar] note.
                    /// }}
                """,
                flagActions = mapOf("test.Flags.ENABLE" to ApiFlagAction.KEEP),
            )
        assertEquals(
            listOf(
                "resolved.Foo" to FlagState.NONE,
                "resolved.Bar" to FlagState.additionFlag("test.Flags.ENABLE", ApiFlagAction.KEEP),
            ),
            ctx.checkedReferences,
        )
        assertEquals(
            """
                /**
                 * <p>{@summary See <em>bold</em> {@link resolved.Foo Foo}}</p>
                 * <p>Guarded {@link resolved.Bar Bar} note.</p>
                 */
            """
                .trimIndent(),
            printDoc(doc, DocCommentOutputFormat.HTML),
        )
        assertEquals(
            """
                /// {@summary See *bold* [`Foo`][resolved.Foo]}
                ///
                /// Guarded [`Bar`][resolved.Bar] note.
            """
                .trimIndent(),
            printDoc(doc, DocCommentOutputFormat.PRESERVE),
        )
    }

    @Test
    fun `single-line fast path and multi-line CRLF slice normalization preserve exact diagnostic offsets`() {
        val raw =
            "    /// Single line with [Bad1##frag].\r\n" +
                "    ///\r\n" +
                "    /// @param x First line\r\n" +
                "    ///   second line with [Bad2##frag]\r\n" +
                "    /// @return single [Bad3##frag]"

        val baseContext = createDocContext(raw)
        val context = TestDocCommentContext(reporter = baseContext.reporter)
        val doc =
            DocComment.createDocComment(
                context = context,
                text = raw,
                reporter = context.reporter,
                format = DocCommentFormat.MARKDOWN,
            )

        // Stage 1 must not resolve links or trigger Stage 2.
        assertJavadocParserIssues("")

        // Force Stage 2 on main description (single-line fast path), `@param` (multi-line CRLF
        // slice), and `@return` (single-line mid-line fast path).
        printDoc(doc, DocCommentOutputFormat.HTML)
        assertJavadocParserIssues(
            """
                1:27: Malformed reference `Bad1##frag`, URI fragment reference requires a label [MalformedDocReference]
                4:29: Malformed reference `Bad2##frag`, URI fragment reference requires a label [MalformedDocReference]
                5:25: Malformed reference `Bad3##frag`, URI fragment reference requires a label [MalformedDocReference]
            """
        )
    }

    @Test
    fun `multi-line @see reference does not re-parse consumed tail while preserving indented @param list`() {
        val (doc, _) =
            createMarkdownDocComment(
                """
                    /// Summary.
                    ///
                    /// @see Foo#bar(
                    ///     int a,
                    ///     int b)
                    /// @see Foo#baz(
                    ///     int a,
                    ///     int b) custom *label*
                    /// @param x
                    ///   - first item
                    ///   - second item
                """
            )

        assertNull(doc.blockTagSections[0].description)
        assertEquals(
            """
                /**
                 * Summary.
                 *
                 * @param x <ul>
                 * <li>first item</li>
                 * <li>second item</li>
                 * </ul>
                 * @see resolved.Foo#bar(int,int) Foo.bar(int,int)
                 * @see resolved.Foo#baz(int,int) custom <em>label</em>
                 */
            """
                .trimIndent(),
            printDoc(doc, DocCommentOutputFormat.HTML),
        )
        assertEquals(
            """
                /// Summary.
                ///
                /// @param x
                ///   - first item
                ///   - second item
                /// @see resolved.Foo#bar(int,int) Foo.bar(int,int)
                /// @see resolved.Foo#baz(int,int) custom *label*
            """
                .trimIndent(),
            printDoc(doc, DocCommentOutputFormat.PRESERVE),
        )
    }

    @Test
    fun `block and inline @if evaluate and, not, and parentheses end to end`() {
        val keep = ApiFlagAction.KEEP
        val revert = ApiFlagAction.REVERT
        val flagA = FlagState.additionFlag("test.Flags.A", keep)
        val flagB = FlagState.additionFlag("test.Flags.B", keep)
        val flagAB = flagA combineWith flagB

        val (doc, ctx) =
            createMarkdownDocComment(
                """
                    /// {@if (flag(test.Flags.A) and flag(test.Flags.B)) {Uses [Both].}}
                    ///
                    /// {@if (not (flag(test.Flags.A) and flag(test.Flags.B))) {
                    ///     Fallback.
                    /// } else {
                    ///     Guarded *else* [ElseRef].
                    /// }}
                    ///
                    /// @if (not flag(test.Flags.OFF) and surface("public")) {
                    ///     :@see PublicSee
                    ///     :@if (flag(test.Flags.A) and (not flag(test.Flags.OFF))) {
                    ///         :@return the [ResultType]
                    ///     }
                    /// } else {
                    ///     :@see HiddenSee
                    /// }
                """,
                flagActions =
                    mapOf(
                        "test.Flags.A" to keep,
                        "test.Flags.B" to keep,
                        "test.Flags.OFF" to revert,
                    ),
                includedSurfaces = setOf("public"),
            )

        assertEquals(
            listOf(
                "resolved.Both" to flagAB,
                "resolved.ElseRef" to flagAB,
                "resolved.PublicSee" to FlagState.NONE,
                "resolved.ResultType" to flagA,
            ),
            ctx.checkedReferences,
        )
        assertEquals(
            """
                /**
                 * <p>Uses {@link resolved.Both Both}.</p>
                 * <p>Guarded <em>else</em> {@link resolved.ElseRef ElseRef}.</p>
                 *
                 * @return the {@link resolved.ResultType ResultType}
                 * @see resolved.PublicSee PublicSee
                 */
            """
                .trimIndent(),
            printDoc(doc, DocCommentOutputFormat.HTML),
        )
        assertEquals(
            """
                /// Uses [`Both`][resolved.Both].
                ///
                /// Guarded *else* [`ElseRef`][resolved.ElseRef].
                ///
                /// @return the [`ResultType`][resolved.ResultType]
                /// @see resolved.PublicSee PublicSee
            """
                .trimIndent(),
            printDoc(doc, DocCommentOutputFormat.PRESERVE),
        )

        // Rejected `&&` and `!` in both inline `{@if}` and block `@if` diagnose and recover.
        val (recovered, _) =
            createMarkdownDocComment(
                """
                    /// {@if (!flag(test.Flags.OFF) && flag(test.Flags.A)) {Active.}}
                    ///
                    /// @if (!flag(test.Flags.OFF) && flag(test.Flags.A)) {
                    ///     :@see RecoveredSee
                    /// }
                """,
                flagActions = mapOf("test.Flags.A" to keep, "test.Flags.OFF" to revert),
                expectedIssues =
                    """
                        1:11: unexpected '!' in expression, use 'not' instead [InvalidJavadoc]
                        1:33: unexpected '&&' in expression, use 'and' instead [InvalidJavadoc]
                        3:10: unexpected '!' in expression, use 'not' instead [InvalidJavadoc]
                        3:32: unexpected '&&' in expression, use 'and' instead [InvalidJavadoc]
                    """,
            )
        assertEquals(
            """
                /**
                 * Active.
                 * @see resolved.RecoveredSee RecoveredSee
                 */
            """
                .trimIndent(),
            printDoc(recovered, DocCommentOutputFormat.HTML),
        )
        assertEquals(
            """
                /// Active.
                /// @see resolved.RecoveredSee RecoveredSee
            """
                .trimIndent(),
            printDoc(recovered, DocCommentOutputFormat.PRESERVE),
        )
    }

    @Test
    fun `indented block @if dedents multi-line tag descriptions in Stage 2 with exact offsets`() {
        val keep = ApiFlagAction.KEEP
        val (doc, _) =
            createMarkdownDocComment(
                """
                    /// Summary.
                    ///
                    /// @if (flag(test.Flags.ON)) {
                    ///     :@param x
                    ///     - first item
                    ///     - second item
                    ///     :@return first paragraph.
                    ///
                    ///     second paragraph with *em* and [Foo].
                    ///
                    ///     ```java
                    ///     int y = 1; // } @see Fake
                    ///     ```
                    ///
                    ///         indentedCode();
                    ///
                    ///     {@if (flag(test.Flags.INNER)) {
                    ///         Inner *detail*.
                    ///     }}
                    ///     :@if (flag(test.Flags.INNER)) {
                    ///         :@throws IOException
                    ///         when broken.
                    ///     }
                    /// }
                """,
                flagActions = mapOf("test.Flags.ON" to keep, "test.Flags.INNER" to keep),
            )

        assertEquals(
            """
                /**
                 * Summary.
                 *
                 * @param x <ul>
                 * <li>first item</li>
                 * <li>second item</li>
                 * </ul>
                 * @return <p>first paragraph.</p>
                 * <p>second paragraph with <em>em</em> and {@link resolved.Foo Foo}.</p>
                 * <pre><code class="language-java">int y = 1; // } @see Fake
                 * </code></pre>
                 * <pre><code>indentedCode();
                 * </code></pre>
                 * <p>Inner <em>detail</em>.</p>
                 * @throws resolved.IOException when broken.
                 */
            """
                .trimIndent(),
            printDoc(doc, DocCommentOutputFormat.HTML),
        )
        assertEquals(
            """
                /// Summary.
                ///
                /// @param x
                /// - first item
                /// - second item
                /// @return first paragraph.
                ///
                /// second paragraph with *em* and [`Foo`][resolved.Foo].
                ///
                /// ```java
                /// int y = 1; // } @see Fake
                /// ```
                ///
                ///     indentedCode();
                ///
                /// Inner *detail*.
                /// @throws resolved.IOException when broken.
            """
                .trimIndent(),
            printDoc(doc, DocCommentOutputFormat.PRESERVE),
        )

        // Nested 2-space block `@if` (total indent 4) dedents cleanly, and diagnostics on dedented
        // continuation lines keep exact raw 1-based line:col offsets.
        createMarkdownDocComment(
            """
                /// Summary.
                ///
                /// @if (flag(test.Flags.ON)) {
                ///   :@if (flag(test.Flags.INNER)) {
                ///     :@return first.
                ///
                ///     see [Bad##frag].
                ///   }
                /// }
            """,
            flagActions = mapOf("test.Flags.ON" to keep, "test.Flags.INNER" to keep),
            expectedIssues =
                "7:14: Malformed reference `Bad##frag`, URI fragment reference requires a label [MalformedDocReference]",
        )

        // Counterfactual: a top-level (non-`@if`) block tag keeps JEP 467 4-space indented code.
        val (topLevel, _) =
            createMarkdownDocComment(
                """
                    /// Summary.
                    ///
                    /// @return
                    ///     code();
                """,
            )
        assertEquals(
            """
                /**
                 * Summary.
                 *
                 * @return <pre><code>code();
                 * </code></pre>
                 */
            """
                .trimIndent(),
            printDoc(topLevel, DocCommentOutputFormat.HTML),
        )

        // Multi-line `{@if}` wrapping a blockquote renders as a single blockquote in both HTML and
        // PRESERVE output.
        val (quoted, _) =
            createMarkdownDocComment(
                """
                    /// {@if (flag(test.Flags.ON)) {
                    ///     > quoted *text* with [Foo]
                    /// }}
                """,
                flagActions = mapOf("test.Flags.ON" to keep),
            )
        assertEquals(
            """
                /**
                 * <blockquote>
                 * <p>quoted <em>text</em> with {@link resolved.Foo Foo}</p>
                 * </blockquote>
                 */
            """
                .trimIndent(),
            printDoc(quoted, DocCommentOutputFormat.HTML),
        )
        assertEquals(
            "/// > quoted *text* with [`Foo`][resolved.Foo]",
            printDoc(quoted, DocCommentOutputFormat.PRESERVE),
        )

        // Non-multiple-of-4 dedent (2-space `:@return`) across leading tabs preserves CommonMark
        // 4-column tab stops (matching Stage 1) and exact raw diagnostic offsets.
        val tabInput =
            "/// Summary.\n" +
                "///\n" +
                "/// @if (flag(test.Flags.ON)) {\n" +
                "///   :@return first.\n" +
                "///\n" +
                "/// \tprose with [Bad1##frag].\n" +
                "///\n" +
                "///   \tsecond with [Bad2##frag].\n" +
                "///\n" +
                "///   \t\tcode();\n" +
                "/// }"
        val (tabDoc, _) =
            createMarkdownDocComment(
                tabInput,
                flagActions = mapOf("test.Flags.ON" to keep),
                expectedIssues =
                    """
                        6:18: Malformed reference `Bad1##frag`, URI fragment reference requires a label [MalformedDocReference]
                        8:21: Malformed reference `Bad2##frag`, URI fragment reference requires a label [MalformedDocReference]
                    """,
            )
        assertEquals(
            """
                /**
                 * Summary.
                 *
                 * @return <p>first.</p>
                 * <p>prose with {@link resolved.Bad1##frag}.</p>
                 * <p>second with {@link resolved.Bad2##frag}.</p>
                 * <pre><code>  code();
                 * </code></pre>
                 */
            """
                .trimIndent(),
            printDoc(tabDoc, DocCommentOutputFormat.HTML),
        )
    }
}
