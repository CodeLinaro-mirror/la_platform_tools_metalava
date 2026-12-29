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

import com.android.tools.metalava.model.api.surface.ReferenceCheckResult
import com.android.tools.metalava.model.source.doc.BaseDocCommentTest
import com.android.tools.metalava.model.source.doc.DefaultBlockTagSection
import com.android.tools.metalava.model.source.doc.LabeledRefTagData
import com.android.tools.metalava.model.source.doc.TagTypes
import com.android.tools.metalava.model.source.doc.TestDocCommentContext
import com.android.tools.metalava.model.source.doc.toSupplier
import com.android.tools.metalava.model.source.javadoc.JavadocInlineTag
import com.android.tools.metalava.model.source.javadoc.JavadocText
import com.android.tools.metalava.model.source.javadoc.concatJavadocContent
import java.io.PrintWriter
import java.io.StringWriter
import kotlin.test.assertEquals
import org.commonmark.node.Document
import org.commonmark.node.Paragraph
import org.junit.Test

class MarkdownCommentPrinterTest : BaseDocCommentTest() {
    /** Parse [rawMarkdown] and return the resulting [MarkdownContent] and test context. */
    private fun parseMarkdown(
        rawMarkdown: String,
        invalidReferences: Map<String, ReferenceCheckResult.Invalid> = emptyMap(),
        expectedIssues: String = "",
    ): Pair<MarkdownContent, TestDocCommentContext> {
        val raw = rawMarkdown.trimIndent()
        val norm = NormalizedMarkdownText.normalize(raw)
        val baseContext = createDocContext(raw)
        val context =
            TestDocCommentContext(
                reporter = baseContext.reporter,
                invalidReferences = invalidReferences,
            )
        val normReporter = norm.wrapReporter(context.reporter)
        val expanded =
            MarkdownIfEvaluator.evaluate(
                context = context,
                text = norm.text,
                startInclusive = 0,
                endExclusive = norm.text.length,
                normalizedReporter = normReporter,
            )
        val content =
            CommonMarkParser.parseDocument(
                expandedMarkdown = expanded,
                context = context,
                expandedReporter = expanded.offsetMap.wrapReporter(normReporter),
            )
        assertJavadocParserIssues(expectedIssues)
        return content to context
    }

    private fun printMarkdown(
        content: MarkdownContent,
        context: TestDocCommentContext,
    ): String {
        val sw = StringWriter()
        PrintWriter(sw).use { writer ->
            MarkdownCommentPrinter(writer, context).printMarkdown(content)
        }
        return sw.toString().trimEnd('\n')
    }

    @Test
    fun `escapes table pipes in renderInlineTag fallback for unclosed inline tags`() {
        val hiddenMap =
            mapOf("resolved.Secret" to ReferenceCheckResult.Hidden(isPublicOrProtected = true))

        // Unclosed invalid labeled tag inside a GFM table cell falls back to `renderInlineTag`.
        val (invalidDoc, invalidCtx) =
            parseMarkdown(
                """
                    /// | Col |
                    /// | --- |
                    /// | {@link Secret a\|b |
                """,
                invalidReferences = hiddenMap,
                expectedIssues =
                    """
                        3:7: unclosed inline '@link' tag [UnclosedInlineTag]
                    """,
            )
        assertEquals(
            """
                /// | Col |
                /// | --- |
                /// | ERROR\[hidden: Secret a\|b\] |
            """
                .trimIndent(),
            printMarkdown(invalidDoc, invalidCtx),
        )

        // Unclosed valid URI-fragment tag and unclosed valid labeled tag inside a GFM table cell
        // also fall back to `renderInlineTag` and must keep table pipes escaped.
        val (validDoc, validCtx) =
            parseMarkdown(
                """
                    /// | Col1 | Col2 |
                    /// | --- | --- |
                    /// | {@link Foo##a\|b | {@link Foo a\|b |
                """,
                expectedIssues =
                    """
                        3:7: unclosed inline '@link' tag [UnclosedInlineTag]
                        3:14: Malformed reference `Foo##a|b`, URI fragment reference requires a label [MalformedDocReference]
                        3:26: unclosed inline '@link' tag [UnclosedInlineTag]
                    """,
            )
        assertEquals(
            """
                /// | Col1 | Col2 |
                /// | --- | --- |
                /// | {@link resolved.Foo##a\|b} | {@link resolved.Foo a\|b |
            """
                .trimIndent(),
            printMarkdown(validDoc, validCtx),
        )
    }

    @Test
    fun `preserves author formatting and blank lines losslessly`() {
        val (doc, ctx) =
            parseMarkdown(
                """
                    /// # Heading
                    ///
                    /// A *paragraph* with `code` and a table:
                    ///
                    /// | Col A | Col B |
                    /// | :--- | ---: |
                    /// | 1 | 2 |
                    ///
                    /// ```java
                    /// @Override
                    /// void f() {}
                    /// ```
                """
            )
        assertEquals(
            """
                /// # Heading
                ///
                /// A *paragraph* with `code` and a table:
                ///
                /// | Col A | Col B |
                /// | :--- | ---: |
                /// | 1 | 2 |
                ///
                /// ```java
                /// @Override
                /// void f() {}
                /// ```
            """
                .trimIndent(),
            printMarkdown(doc, ctx),
        )
    }

    @Test
    fun `span-patches JEP 467 links, array brackets, inline tags, invalid refs, and source patches`() {
        val (doc, ctx) =
            parseMarkdown(
                """
                    /// Use e.g. [Foo], [Bar][], [pkg.Exact], [a *baz*][Baz], [Secret], [`lbl`][Secret], and {@link Qux}.
                """,
                invalidReferences =
                    mapOf(
                        "resolved.Secret" to ReferenceCheckResult.Hidden(isPublicOrProtected = true)
                    ),
            )
        val egStart = doc.expandedSource.indexOf("e.g. ")
        val patchedDoc =
            MarkdownContent(
                document = doc.document,
                expandedSource = doc.expandedSource,
                sourcePatches = listOf(MarkdownSourcePatch(egStart..(egStart + 4), "e.g.&nbsp;")),
            )

        assertEquals(
            """
                /// Use e.g.&nbsp;[`Foo`][resolved.Foo], [`Bar`][resolved.Bar], [pkg.Exact], [a *baz*][resolved.Baz], ERROR\[hidden: Secret\], ERROR\[hidden: Secret `lbl`\], and {@link resolved.Qux Qux}.
            """
                .trimIndent(),
            printMarkdown(patchedDoc, ctx),
        )

        // Verify array bracket escaping helper only escapes `[` and `]` in target brackets.
        assertEquals(
            "java.lang.String#copyValueOf(char\\[\\])",
            MarkdownCommentPrinter.escapeReferenceBrackets("java.lang.String#copyValueOf(char[])"),
        )
    }

    @Test
    fun `clamps indentation on appended HTML tables and converts BR_SEPARATOR to blank line`() {
        val context = createDocContext("")
        val appendedTable =
            JavadocText(
                "\n <table>\n  <tr>\n    <td>Label</td>\n    <td>\n      Deep line\n    </td>\n  </tr>\n </table>\n See also: end"
            )
        val mixed = concatJavadocContent {
            add(JavadocText("Summary"))
            add(JavadocText("."))
            add(JavadocText("\n <br>\n "))
            add(appendedTable)
        }
        val sw = StringWriter()
        PrintWriter(sw).use { writer ->
            MarkdownCommentPrinter(writer, context)
                .printComment(
                    mainDescription = mixed,
                    blockTagSections = emptyList(),
                    noComment = false,
                )
        }
        assertEquals(
            """
                /// Summary.
                ///
                /// <table>
                ///  <tr>
                ///    <td>Label</td>
                ///    <td>
                ///    Deep line
                ///    </td>
                ///  </tr>
                /// </table>
                /// See also: end
            """
                .trimIndent(),
            sw.toString().trimEnd('\n'),
        )
    }

    @Test
    fun `prints sorted block tag sections and handles empty comments`() {
        val context = createDocContext("")
        val sections =
            listOf(
                DefaultBlockTagSection(
                    context,
                    TagTypes.tagTypeOf("return"),
                    JavadocText("the result").toSupplier(),
                ),
                DefaultBlockTagSection(
                    context,
                    TagTypes.PARAM,
                    JavadocText("x the input").toSupplier(),
                ),
                DefaultBlockTagSection(
                    context,
                    TagTypes.tagTypeOf("throws"),
                    JavadocText("IOException on failure").toSupplier(),
                ),
            )
        val sw = StringWriter()
        PrintWriter(sw).use { writer ->
            MarkdownCommentPrinter(writer, context)
                .printComment(
                    mainDescription = JavadocText("Summary."),
                    blockTagSections = sections,
                    noComment = false,
                )
        }
        assertEquals(
            """
                /// Summary.
                ///
                /// @param x the input
                /// @return the result
                /// @throws resolved.IOException on failure
            """
                .trimIndent(),
            sw.toString().trimEnd('\n'),
        )

        // Empty comment with noComment = true emits nothing; noComment = false emits bare `///`.
        val emptyNoComment = StringWriter()
        PrintWriter(emptyNoComment).use {
            MarkdownCommentPrinter(it, context).printComment(null, emptyList(), noComment = true)
        }
        assertEquals("", emptyNoComment.toString())

        val emptyWithComment = StringWriter()
        PrintWriter(emptyWithComment).use {
            MarkdownCommentPrinter(it, context).printComment(null, emptyList(), noComment = false)
        }
        assertEquals("///\n", emptyWithComment.toString())
    }

    @Test
    fun `preserves non-rich tagData-null tags and labeled ref labels verbatim, forwards rich patches, and skips out-of-bounds patches`() {
        val hiddenMap =
            mapOf("resolved.Secret" to ReferenceCheckResult.Hidden(isPublicOrProtected = true))

        val (verbatimDoc, verbatimCtx) =
            parseMarkdown(
                """
                    /// | Expr |
                    /// | --- |
                    /// | {@code a \| b} |
                    ///
                    /// > {@code
                    /// > int a = 1;
                    /// > }
                    ///
                    /// {@code   x} and {@inheritDoc}
                """
            )
        assertEquals(
            """
                /// | Expr |
                /// | --- |
                /// | {@code a \| b} |
                ///
                /// > {@code
                /// > int a = 1;
                /// > }
                ///
                /// {@code   x} and {@inheritDoc}
            """
                .trimIndent(),
            printMarkdown(verbatimDoc, verbatimCtx),
        )

        val (linkDoc, linkCtx) =
            parseMarkdown(
                """
                    /// | Link |
                    /// | --- |
                    /// | {@link Foo a \| b} |
                    /// | {@link Secret a \| b} |
                    ///
                    /// > {@link Foo line1
                    /// > line2}
                    ///
                    /// {@link Foo} and {@link pkg.Exact}
                """,
                invalidReferences = hiddenMap,
            )
        assertEquals(
            """
                /// | Link |
                /// | --- |
                /// | {@link resolved.Foo a \| b} |
                /// | ERROR\[hidden: Secret a \| b\] |
                ///
                /// > {@link resolved.Foo line1
                /// > line2}
                ///
                /// {@link resolved.Foo Foo} and {@link pkg.Exact}
            """
                .trimIndent(),
            printMarkdown(linkDoc, linkCtx),
        )

        // Direct `renderMarkdown` on a nested rich inline tag skips out-of-bounds outer-document
        // patches instead of clamping them into duplicate text at EOF, and outer rendering forwards
        // `richContent.sourcePatches`.
        val (richDoc, richCtx) =
            parseMarkdown(
                """
                    /// Intro text. {@summary See e.g. [Foo].}
                """,
            )
        val paragraph = richDoc.soleParagraph!!
        val summaryNode = paragraph.firstChild!!.next as JavadocInlineTagNode
        val richContent = summaryNode.inlineTag.content as MarkdownContent
        val printer = MarkdownCommentPrinter(PrintWriter(StringWriter()), richCtx)
        assertEquals("See e.g. [Foo].", printer.renderMarkdown(richContent))

        val egStart = richDoc.expandedSource.indexOf("e.g. ")
        val patchedRichContent =
            MarkdownContent(
                document = richContent.document,
                expandedSource = richContent.expandedSource,
                sourcePatches = listOf(MarkdownSourcePatch(egStart..(egStart + 4), "e.g.&nbsp;")),
                isNestedInlineContent = true,
            )
        val patchedSummaryTag =
            JavadocInlineTag(summaryNode.inlineTag.tagType, null, patchedRichContent)
        val patchedOuter =
            MarkdownContent(
                document =
                    Document().apply {
                        appendChild(
                            Paragraph().apply {
                                appendChild(paragraph.firstChild!!)
                                appendChild(
                                    JavadocInlineTagNode(
                                        inlineTag = patchedSummaryTag,
                                        tagSourceRange = summaryNode.tagSourceRange,
                                        referenceSourceRange = summaryNode.referenceSourceRange,
                                    )
                                )
                            }
                        )
                    },
                expandedSource = richDoc.expandedSource,
            )
        assertEquals(
            "/// Intro text. {@summary See e.g.&nbsp;[`Foo`][resolved.Foo].}",
            printMarkdown(patchedOuter, richCtx),
        )
    }

    @Test
    fun `injects trailing period before trailing link reference definitions`() {
        // Case 1: no patches on the paragraph.
        val (refDefDoc, refDefCtx) =
            parseMarkdown(
                """
                    /// See [Custom]
                    ///
                    /// [Custom]: https://example.com "Title"
                """
            )
        val refDefMixed = concatJavadocContent {
            add(refDefDoc)
            add(JavadocText("."))
            add(JavadocText("\n <br>\n "))
            add(JavadocText("Requires permission."))
        }
        val sw1 = StringWriter()
        PrintWriter(sw1).use { writer ->
            MarkdownCommentPrinter(writer, refDefCtx)
                .printComment(refDefMixed, emptyList(), noComment = false)
        }
        assertEquals(
            """
                /// See [Custom].
                ///
                /// [Custom]: https://example.com "Title"
                ///
                /// Requires permission.
            """
                .trimIndent(),
            sw1.toString().trimEnd('\n'),
        )

        // Case 2: a patch ends exactly at `paragraph.sourceRange.last`.
        val (patchedEndDoc, patchedEndCtx) =
            parseMarkdown(
                """
                    /// See [Foo]
                    ///
                    /// [x]: /u
                """
            )
        val patchedEndMixed = concatJavadocContent {
            add(patchedEndDoc)
            add(JavadocText("."))
            add(JavadocText("\n <br>\n "))
            add(JavadocText("Note."))
        }
        val sw2 = StringWriter()
        PrintWriter(sw2).use { writer ->
            MarkdownCommentPrinter(writer, patchedEndCtx)
                .printComment(patchedEndMixed, emptyList(), noComment = false)
        }
        assertEquals(
            """
                /// See [`Foo`][resolved.Foo].
                ///
                /// [x]: /u
                ///
                /// Note.
            """
                .trimIndent(),
            sw2.toString().trimEnd('\n'),
        )
    }

    @Test
    fun `patches nested inline tags inside invalid FULL code reference link labels`() {
        val (doc, ctx) =
            parseMarkdown(
                """
                    /// See [the {@link Helper} and {@link AlsoHidden} class][Secret].
                """,
                invalidReferences =
                    mapOf(
                        "resolved.Secret" to
                            ReferenceCheckResult.Hidden(isPublicOrProtected = true),
                        "resolved.AlsoHidden" to
                            ReferenceCheckResult.Hidden(isPublicOrProtected = true),
                    ),
            )
        assertEquals(
            "/// See ERROR\\[hidden: Secret the {@link resolved.Helper Helper} and ERROR\\[hidden: AlsoHidden\\] class\\].",
            printMarkdown(doc, ctx),
        )
    }

    @Test
    fun `keeps non-paragraph tag blocks on new line, checks HTML tag boundaries and tabs, carries inPre, and escapes invalid native link tags`() {
        // Non-paragraph Markdown block tag description starts on a new line so fenced code stays
        // valid on round-trip.
        val (fencedDoc, ctx) =
            parseMarkdown(
                """
                    /// ```java
                    /// int x = 1;
                    ///
                    /// @Override
                    /// void f() {}
                    /// ```
                """
            )
        val section =
            DefaultBlockTagSection(ctx, TagTypes.tagTypeOf("return"), fencedDoc.toSupplier())
        val tagSw = StringWriter()
        PrintWriter(tagSw).use { writer ->
            MarkdownCommentPrinter(writer, ctx)
                .printComment(null, listOf(section), noComment = false)
        }
        assertEquals(
            """
                /// @return
                /// ```java
                /// int x = 1;
                ///
                /// @Override
                /// void f() {}
                /// ```
            """
                .trimIndent(),
            tagSw.toString().trimEnd('\n'),
        )

        // Tag-name boundary check: `<picture>` and `<progress>` do not trigger `\n\n`, while `<p>`
        // does.
        val inlineHtmlList = concatJavadocContent {
            add(JavadocText("See "))
            add(JavadocText("<picture><img /></picture>"))
            add(JavadocText(" and "))
            add(JavadocText("<progress>1</progress>"))
            add(JavadocText("<p>next</p>"))
        }
        val inlineHtmlSw = StringWriter()
        PrintWriter(inlineHtmlSw).use { writer ->
            MarkdownCommentPrinter(writer, ctx)
                .printComment(inlineHtmlList, emptyList(), noComment = false)
        }
        assertEquals(
            """
                /// See <picture><img /></picture> and <progress>1</progress>
                ///
                /// <p>next</p>
            """
                .trimIndent(),
            inlineHtmlSw.toString().trimEnd('\n'),
        )

        // `<prefix>` does not enter `<pre>`, same-line `</pre> ... <pre>` keeps `<pre>` open, and
        // leading tabs clamp using 4-column tab stops.
        assertEquals(
            "\n<prefix>\n   <td>x</td>",
            MarkdownCommentPrinter.renderJavadocTextForMarkdown("\n <prefix>\n     <td>x</td>"),
        )
        assertEquals(
            "\n<pre>\n    a\n</pre> mid <pre>\n    b\n</pre>",
            MarkdownCommentPrinter.renderJavadocTextForMarkdown(
                "\n <pre>\n     a\n </pre> mid <pre>\n     b\n </pre>"
            ),
        )
        assertEquals(
            "\n   <table>",
            MarkdownCommentPrinter.renderJavadocTextForMarkdown("\n\t<table>"),
        )
        assertEquals(
            "   <table>",
            MarkdownCommentPrinter.renderJavadocTextForMarkdown("\t<table>"),
        )
        assertEquals(
            "   <table>",
            MarkdownCommentPrinter.renderJavadocTextForMarkdown(" \t<table>"),
        )

        // `<pre>` state carries across `JavadocText` items separated by an inline tag.
        val splitPreList = concatJavadocContent {
            add(JavadocText("<pre>"))
            add(JavadocInlineTag(TagTypes.CODE, null, JavadocText("x")))
            add(JavadocText("\n     indented\n </pre>"))
        }
        val splitPreSw = StringWriter()
        PrintWriter(splitPreSw).use { writer ->
            MarkdownCommentPrinter(writer, ctx)
                .printComment(splitPreList, emptyList(), noComment = false)
        }
        assertEquals(
            """
                /// <pre>{@code x}
                ///     indented
                /// </pre>
            """
                .trimIndent(),
            splitPreSw.toString().trimEnd('\n'),
        )

        // Invalid native `{@link}` escapes outer and reference brackets as `ERROR\[...\]`.
        val (invalidLinkDoc, invalidLinkCtx) =
            parseMarkdown(
                """
                    /// See {@link Secret}(https://example.com)
                """,
                invalidReferences =
                    mapOf(
                        "resolved.Secret" to ReferenceCheckResult.Hidden(isPublicOrProtected = true)
                    ),
            )
        assertEquals(
            "/// See ERROR\\[hidden: Secret\\](https://example.com)",
            printMarkdown(invalidLinkDoc, invalidLinkCtx),
        )
        val secretInline = invalidLinkDoc.soleParagraph!!.firstChild!!.next as JavadocInlineTagNode
        val arrayTagData =
            (secretInline.inlineTag.tagData as LabeledRefTagData).copy(
                sourceReference = "Secret#foo(char[])",
                rawSourceReference = "Secret#foo(char[])",
            )
        val printer = MarkdownCommentPrinter(PrintWriter(StringWriter()), invalidLinkCtx)
        assertEquals(
            "ERROR\\[hidden: Secret#foo(char\\[\\])\\]",
            printer.renderContent(JavadocInlineTag(TagTypes.tagTypeOf("link"), arrayTagData, null)),
        )
    }

    @Test
    fun `preserves empty brackets on collapsed links without a default label`() {
        val (doc, ctx) =
            parseMarkdown(
                """
                    /// See [pkg.Exact][], [pkg.Exact], and [Bar][].
                """
            )
        assertEquals(
            "/// See [pkg.Exact][], [pkg.Exact], and [`Bar`][resolved.Bar].",
            printMarkdown(doc, ctx),
        )
    }

    @Test
    fun `preserves malformed table refs, escapes backslashes before brackets, handles CRLF and CR lines, and checks HTML tag boundaries`() {
        val hiddenMap =
            mapOf("resolved.Secret" to ReferenceCheckResult.Hidden(isPublicOrProtected = true))

        // Unchanged or malformed GFM table references keep `\|` escaped instead of splitting cells.
        val (tableDoc, tableCtx) =
            parseMarkdown(
                """
                    /// | Expr |
                    /// | --- |
                    /// | {@link a\|b} |
                    /// | {@link pkg.Exact##a\|b label} |
                """,
                expectedIssues =
                    """
                        3:14: Malformed reference `a|b` [MalformedDocReference]
                    """,
            )
        assertEquals(
            """
                /// | Expr |
                /// | --- |
                /// | {@link a\|b} |
                /// | {@link pkg.Exact##a\|b label} |
            """
                .trimIndent(),
            printMarkdown(tableDoc, tableCtx),
        )

        // Backslash runs immediately before `[` or `]` are doubled so brackets remain escaped.
        assertEquals(
            "Secret##a\\\\\\[0\\\\\\]",
            MarkdownCommentPrinter.escapeReferenceBrackets("Secret##a\\[0\\]"),
        )
        assertEquals(
            "Secret##a\\\\\\\\\\[0\\\\\\\\\\]",
            MarkdownCommentPrinter.escapeReferenceBrackets("Secret##a\\\\[0\\\\]"),
        )
        assertEquals(
            "Secret##a\\b\\[0\\]",
            MarkdownCommentPrinter.escapeReferenceBrackets("Secret##a\\b[0]"),
        )
        assertEquals(
            "Secret##a\\[0\\]\\",
            MarkdownCommentPrinter.escapeReferenceBrackets("Secret##a[0]\\"),
        )
        assertEquals(
            "Secret##a\\[0\\]\\\\",
            MarkdownCommentPrinter.escapeReferenceBrackets(
                "Secret##a[0]\\",
                escapeTrailingBackslash = true,
            ),
        )
        assertEquals(
            "Secret##foo\\\\",
            MarkdownCommentPrinter.escapeReferenceBrackets(
                "Secret##foo\\",
                escapeTrailingBackslash = true,
            ),
        )
        assertEquals(
            "Secret##foo\\\\\\\\",
            MarkdownCommentPrinter.escapeReferenceBrackets(
                "Secret##foo\\\\",
                escapeTrailingBackslash = true,
            ),
        )
        val (trailingSlashDoc, trailingSlashCtx) =
            parseMarkdown(
                """
                    /// See [Secret##foo\\] and [label][Secret##foo\\] and {@link Secret##foo\} and {@link Secret##foo\ label}
                """,
                invalidReferences = hiddenMap,
                expectedIssues =
                    """
                        1:10: Malformed reference `Secret##foo\`, URI fragment reference requires a label [MalformedDocReference]
                        1:63: Malformed reference `Secret##foo\`, URI fragment reference requires a label [MalformedDocReference]
                    """,
            )
        assertEquals(
            "/// See ERROR\\[hidden: Secret##foo\\\\\\] and ERROR\\[hidden: Secret##foo\\ label\\] and ERROR\\[hidden: Secret##foo\\\\\\] and ERROR\\[hidden: Secret##foo\\ label\\]",
            printMarkdown(trailingSlashDoc, trailingSlashCtx),
        )
        val (validTrailingSlashDoc, validTrailingSlashCtx) =
            parseMarkdown(
                """
                    /// See [label][pkg.Exact##foo\\]
                """
            )
        assertEquals(
            "/// See [label][pkg.Exact##foo\\\\]",
            printMarkdown(validTrailingSlashDoc, validTrailingSlashCtx),
        )
        val (qualTrailingSlashDoc, qualTrailingSlashCtx) =
            parseMarkdown("/// See [label][Foo##foo\\\\]")
        val pass1 = printMarkdown(qualTrailingSlashDoc, qualTrailingSlashCtx)
        assertEquals("/// See [label][resolved.Foo##foo\\\\]", pass1)
        val (pass2Doc, pass2Ctx) = parseMarkdown(pass1)
        assertEquals(pass1, printMarkdown(pass2Doc, pass2Ctx))
        val (escapedInvalidDoc, escapedInvalidCtx) =
            parseMarkdown(
                """
                    /// See {@link Secret##a\[0\] label}
                """,
                invalidReferences = hiddenMap,
            )
        assertEquals(
            "/// See ERROR\\[hidden: Secret##a\\\\\\[0\\\\\\] label\\]",
            printMarkdown(escapedInvalidDoc, escapedInvalidCtx),
        )

        // `writePrefixedLines` and `renderJavadocTextForMarkdown` split on `\r\n`, `\n`, and `\r`.
        val crSw = StringWriter()
        PrintWriter(crSw).use { writer ->
            MarkdownCommentPrinter(writer, tableCtx)
                .writePrefixedLines("first\r\nsecond\rthird\r\n\r\nfourth")
        }
        assertEquals(
            """
                /// first
                /// second
                /// third
                ///
                /// fourth
            """
                .trimIndent(),
            crSw.toString().trimEnd('\n'),
        )
        assertEquals(
            "first\n   <td>x</td>\n   <td>y</td>",
            MarkdownCommentPrinter.renderJavadocTextForMarkdown(
                "first\r\n     <td>x</td>\r     <td>y</td>"
            ),
        )

        // Bare `/` (`<p/foo>`, `<pre/foo>`) and self-closing `<pre/>` are not tag-name boundaries
        // for `<pre>` / block HTML, while self-closing `<hr/>` remains block HTML.
        assertEquals(
            "\n<pre/>\n   <td>x</td>",
            MarkdownCommentPrinter.renderJavadocTextForMarkdown("\n <pre/>\n     <td>x</td>"),
        )
        assertEquals(
            "\n<pre/foo>\n   <td>x</td>",
            MarkdownCommentPrinter.renderJavadocTextForMarkdown("\n <pre/foo>\n     <td>x</td>"),
        )
        val boundaryList = concatJavadocContent {
            add(JavadocText("See "))
            add(JavadocText("<p/foo>"))
            add(JavadocText(" and "))
            add(JavadocText("<pre/>"))
            add(JavadocText("<hr/>"))
        }
        val boundarySw = StringWriter()
        PrintWriter(boundarySw).use { writer ->
            MarkdownCommentPrinter(writer, tableCtx)
                .printComment(boundaryList, emptyList(), noComment = false)
        }
        assertEquals(
            """
                /// See <p/foo> and <pre/>
                ///
                /// <hr/>
            """
                .trimIndent(),
            boundarySw.toString().trimEnd('\n'),
        )

        // Negative `inline.sourceRange.first` with non-negative `referenceSourceRange.first` does
        // not emit a stray closing-brace patch.
        val secretTag =
            (escapedInvalidDoc.soleParagraph!!.firstChild!!.next as JavadocInlineTagNode).inlineTag
        val negStartDoc =
            MarkdownContent(
                document =
                    Document().apply {
                        appendChild(
                            Paragraph().apply {
                                setExpandedSourceRange(0..5)
                                appendChild(
                                    JavadocInlineTagNode(
                                        inlineTag = secretTag,
                                        tagSourceRange = -1..5,
                                        referenceSourceRange = 0..3,
                                    )
                                )
                            }
                        )
                    },
                expandedSource = "hello}",
            )
        assertEquals(
            "hello}",
            MarkdownCommentPrinter(PrintWriter(StringWriter()), escapedInvalidCtx)
                .renderMarkdown(negStartDoc)
        )
    }

    @Test
    fun `escapes invalid trailing backslash label, table pipes on patched links, backtick labels, and preserves NBSP`() {
        val hiddenMap =
            mapOf("resolved.Secret" to ReferenceCheckResult.Hidden(isPublicOrProtected = true))
        val (invalidLabelSlashDoc, invalidLabelSlashCtx) =
            parseMarkdown("/// [{@link Secret label\\}][Foo]", invalidReferences = hiddenMap)
        assertEquals(
            "/// [ERROR\\[hidden: Secret label\\\\\\]][resolved.Foo]",
            printMarkdown(invalidLabelSlashDoc, invalidLabelSlashCtx),
        )

        val tableRaw =
            """
                /// | Ref |
                /// | --- |
                /// | [label][pkg.Exact##a\|b] |
                /// | [label][Foo##a\|b] |
                /// | {@link Foo##a\|b label} |
                /// | [label][Secret##a\|b] |
            """
                .trimIndent()
        val (tableDoc, tableCtx) = parseMarkdown(tableRaw, invalidReferences = hiddenMap)
        assertEquals(
            """
                /// | Ref |
                /// | --- |
                /// | [label][pkg.Exact##a\|b] |
                /// | [label][resolved.Foo##a\|b] |
                /// | {@link resolved.Foo##a\|b label} |
                /// | ERROR\[hidden: Secret##a\|b label\] |
            """
                .trimIndent(),
            printMarkdown(tableDoc, tableCtx),
        )

        val (nbspDoc, nbspCtx) = parseMarkdown("/// a\n/// \u00A0\n/// b")
        assertEquals("/// a\n/// \u00A0\n/// b", printMarkdown(nbspDoc, nbspCtx))
    }

    @Test
    fun `renders @see block tags and tag descriptions starting with whitespace or newline`() {
        val hiddenMap =
            mapOf("resolved.Secret" to ReferenceCheckResult.Hidden(isPublicOrProtected = true))
        val baseContext = createDocContext("")
        val context =
            TestDocCommentContext(
                reporter = baseContext.reporter,
                invalidReferences = hiddenMap,
            )
        val seeType = TagTypes.tagTypeOf("see")
        val returnType = TagTypes.tagTypeOf("return")
        val secretTagData =
            DefaultBlockTagSection(context, seeType, JavadocText("Secret").toSupplier()).tagData
        val sections =
            listOf(
                DefaultBlockTagSection(context, seeType, JavadocText("Foo").toSupplier()),
                DefaultBlockTagSection(context, seeType, JavadocText("Foo details").toSupplier()),
                DefaultBlockTagSection(
                    context,
                    seeType,
                    JavadocText("\nnext line").toSupplier(),
                    java.util.Optional.of(JavadocText("\nnext line")),
                    secretTagData,
                ),
                DefaultBlockTagSection(
                    context,
                    returnType,
                    JavadocText("  indented").toSupplier(),
                    java.util.Optional.of(JavadocText("  indented")),
                ),
                DefaultBlockTagSection(
                    context,
                    returnType,
                    JavadocText("\non next line").toSupplier(),
                    java.util.Optional.of(JavadocText("\non next line")),
                ),
            )
        val sw = StringWriter()
        PrintWriter(sw).use { writer ->
            MarkdownCommentPrinter(writer, context)
                .printComment(JavadocText("Summary."), sections, noComment = false)
        }
        assertEquals(
            """
                /// Summary.
                ///
                /// @return
                ///   indented
                /// @return
                /// on next line
                /// @see resolved.Foo Foo
                /// @see resolved.Foo details
                /// @see "ERROR[hidden: Secret
                /// next line]"
            """
                .trimIndent() + "\n",
            sw.toString(),
        )
    }

    @Test
    fun `handles labeled invalid array refs and invalid FULL link boundary shapes`() {
        val hiddenMap =
            mapOf(
                "resolved.Secret" to ReferenceCheckResult.Hidden(isPublicOrProtected = true),
                "resolved.AlsoHidden" to ReferenceCheckResult.Hidden(isPublicOrProtected = true),
            )

        // Labeled invalid `{@link Secret#foo(char[]) label}` escapes brackets in the reference
        // while keeping the author's label verbatim.
        val (labeledDoc, labeledCtx) =
            parseMarkdown(
                """
                    /// See {@link Secret label}
                """,
                invalidReferences = hiddenMap,
            )
        val labeledPara = labeledDoc.soleParagraph!!
        val labeledTag = labeledPara.firstChild!!.next as JavadocInlineTagNode
        val arrayTagData =
            (labeledTag.inlineTag.tagData as LabeledRefTagData).copy(
                sourceReference = "Secret#foo(char[])",
                rawSourceReference = "Secret#foo(char[])",
            )
        val labeledArrayDoc =
            MarkdownContent(
                document =
                    Document().apply {
                        appendChild(
                            Paragraph().apply {
                                appendChild(labeledPara.firstChild!!)
                                appendChild(
                                    JavadocInlineTagNode(
                                        inlineTag =
                                            JavadocInlineTag(
                                                labeledTag.inlineTag.tagType,
                                                arrayTagData,
                                                labeledTag.inlineTag.content,
                                            ),
                                        tagSourceRange = labeledTag.tagSourceRange,
                                        referenceSourceRange = labeledTag.referenceSourceRange,
                                    )
                                )
                            }
                        )
                    },
                expandedSource = labeledDoc.expandedSource,
            )
        assertEquals(
            "/// See ERROR\\[hidden: Secret#foo(char\\[\\]) label\\]",
            printMarkdown(labeledArrayDoc, labeledCtx),
        )

        // Invalid `FULL` boundary shapes: empty label, 1-char label, nested labeled invalid tag,
        // image inside invalid label, and invalid `FULL` link wrapped inside an image.
        val (shapesDoc, shapesCtx) =
            parseMarkdown(
                """
                    /// [][Secret], [a][Secret], [outer {@link AlsoHidden inner}][Secret], [![alt](/img.png)][Secret], and ![[a][Secret]](/img.png).
                """,
                invalidReferences = hiddenMap,
            )
        assertEquals(
            "/// ERROR\\[hidden: Secret\\], ERROR\\[hidden: Secret a\\], ERROR\\[hidden: Secret outer ERROR\\[hidden: AlsoHidden inner\\]\\], ERROR\\[hidden: Secret ![alt](/img.png)\\], and ![ERROR\\[hidden: Secret a\\]](/img.png).",
            printMarkdown(shapesDoc, shapesCtx),
        )
    }

    @Test
    fun `skips outer-coordinate rich content, trims trailing whitespace before injected periods, and starts non-paragraph content lists on a new line`() {
        // Standalone `renderMarkdown` on a rich inline tag whose outer-coordinate link span fits
        // inside `bodyText.length` returns `bodyText` uncorrupted, while outer printing patches it.
        val (richDoc, richCtx) =
            parseMarkdown(
                """
                    /// {@summary See [Foo] for details.}
                """,
            )
        val summaryNode = richDoc.soleParagraph!!.firstChild as JavadocInlineTagNode
        val richContent = summaryNode.inlineTag.content as MarkdownContent
        val printer = MarkdownCommentPrinter(PrintWriter(StringWriter()), richCtx)
        assertEquals("See [Foo] for details.", printer.renderMarkdown(richContent))
        assertEquals(
            "/// {@summary See [`Foo`][resolved.Foo] for details.}",
            printMarkdown(richDoc, richCtx),
        )

        fun printWithAppendedNote(rawMarkdown: String): String {
            val (doc, ctx) = parseMarkdown(rawMarkdown)
            val mixed = concatJavadocContent {
                add(doc)
                add(JavadocText("."))
                add(JavadocText("\n <br>\n "))
                add(JavadocText("Note."))
            }
            val sw = StringWriter()
            PrintWriter(sw).use { writer ->
                MarkdownCommentPrinter(writer, ctx)
                    .printComment(mixed, emptyList(), noComment = false)
            }
            return sw.toString().trimEnd('\n')
        }

        // Trailing spaces/tabs before trailing link reference definitions are replaced by `.`.
        assertEquals(
            """
                /// See [Custom].
                ///
                /// [Custom]: /u
                ///
                /// Note.
            """
                .trimIndent(),
            printWithAppendedNote("/// See [Custom]  \n///\n/// [Custom]: /u"),
        )
        assertEquals(
            """
                /// See [`Foo`][resolved.Foo].
                ///
                /// [x]: /u
                ///
                /// Note.
            """
                .trimIndent(),
            printWithAppendedNote("/// See [Foo]  \n///\n/// [x]: /u"),
        )
        assertEquals(
            """
                /// See [`Foo`][resolved.Foo].
                ///
                /// [x]: /u
                ///
                /// Note.
            """
                .trimIndent(),
            printWithAppendedNote("/// See [Foo] \t \n///\n/// [x]: /u"),
        )

        // Post-loop period insertion after an earlier non-empty patch (both with and without
        // trailing spaces).
        val expectedPostLoop =
            """
                /// See [`Foo`][resolved.Foo] for details.
                ///
                /// [x]: /u
                ///
                /// Note.
            """
                .trimIndent()
        assertEquals(
            expectedPostLoop,
            printWithAppendedNote("/// See [Foo] for details\n///\n/// [x]: /u"),
        )
        assertEquals(
            expectedPostLoop,
            printWithAppendedNote("/// See [Foo] for details  \n///\n/// [x]: /u"),
        )

        // `JavadocContentList` starting with a non-paragraph `MarkdownContent` starts on a new
        // line.
        val (fencedDoc, fencedCtx) =
            parseMarkdown(
                """
                    /// ```java
                    /// int x = 1;
                    /// ```
                """
            )
        val fencedList = concatJavadocContent {
            add(fencedDoc)
            add(JavadocText("\n <br>\n "))
            add(JavadocText("After."))
        }
        val listSection =
            DefaultBlockTagSection(
                fencedCtx,
                TagTypes.tagTypeOf("return"),
                fencedList!!.toSupplier(),
            )
        val listSw = StringWriter()
        PrintWriter(listSw).use { writer ->
            MarkdownCommentPrinter(writer, fencedCtx)
                .printComment(null, listOf(listSection), noComment = false)
        }
        assertEquals(
            """
                /// @return
                /// ```java
                /// int x = 1;
                /// ```
                ///
                /// After.
            """
                .trimIndent(),
            listSw.toString().trimEnd('\n'),
        )
    }

    @Test
    fun `escapes table pipes inside rich inline tag MarkdownContent`() {
        val hiddenMap =
            mapOf("resolved.Secret" to ReferenceCheckResult.Hidden(isPublicOrProtected = true))
        val tableRaw =
            """
                /// | Ref |
                /// | --- |
                /// | {@summary See [label][pkg.Exact##a\|b]} |
                /// | {@summary See [label][Foo##a\|b]} |
                /// | {@summary See {@link Foo##a\|b label}} |
                /// | {@summary See [label][Secret##a\|b]} |
            """
                .trimIndent()
        val (tableDoc, tableCtx) = parseMarkdown(tableRaw, invalidReferences = hiddenMap)
        assertEquals(
            """
                /// | Ref |
                /// | --- |
                /// | {@summary See [label][pkg.Exact##a\|b]} |
                /// | {@summary See [label][resolved.Foo##a\|b]} |
                /// | {@summary See {@link resolved.Foo##a\|b label}} |
                /// | {@summary See ERROR\[hidden: Secret##a\|b label\]} |
            """
                .trimIndent(),
            printMarkdown(tableDoc, tableCtx),
        )
    }
}
