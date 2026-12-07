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

import com.android.tools.metalava.model.ClassItem
import com.android.tools.metalava.model.api.surface.ReferenceCheckResult
import com.android.tools.metalava.model.source.doc.BaseDocCommentTest
import com.android.tools.metalava.model.source.doc.ClassReference
import com.android.tools.metalava.model.source.doc.DocCommentContext
import com.android.tools.metalava.model.source.doc.FieldReference
import com.android.tools.metalava.model.source.doc.JavadocContentPrinter
import com.android.tools.metalava.model.source.doc.LabeledRefTagData
import com.android.tools.metalava.model.source.doc.TagData
import com.android.tools.metalava.model.source.doc.TagTypes
import com.android.tools.metalava.model.source.doc.TestDocCommentContext
import com.android.tools.metalava.model.source.doc.UriFragmentReference
import com.android.tools.metalava.model.source.javadoc.JavadocContent
import com.android.tools.metalava.model.source.javadoc.JavadocContentList
import com.android.tools.metalava.model.source.javadoc.JavadocInlineTag
import com.android.tools.metalava.model.source.javadoc.JavadocText
import java.io.PrintWriter
import java.io.StringWriter
import kotlin.test.assertEquals
import org.commonmark.node.Document
import org.commonmark.node.Node
import org.commonmark.node.Paragraph
import org.commonmark.node.Text
import org.junit.Test
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock

class MarkdownHtmlPrinterTest : BaseDocCommentTest() {
    private fun parseAndPrint(
        rawMarkdown: String,
        headingLevelOffset: Int = 1,
        invalidReferences: Map<String, ReferenceCheckResult.Invalid> = emptyMap(),
        expectedIssues: String = "",
    ): String {
        val raw = rawMarkdown.trimIndent()
        val norm = NormalizedMarkdownText.normalize(raw)
        val baseContext = createDocContext(raw)
        val context =
            TestDocCommentContext(
                reporter = baseContext.reporter,
                headingLevelOffset = headingLevelOffset,
                invalidReferences = invalidReferences,
            )
        val normReporter = norm.wrapReporter(context.reporter)
        val expanded = ExpandedMarkdown.identity(norm.text, baseNormalizedOffset = 0)
        val content =
            CommonMarkParser.parseDocument(
                expandedMarkdown = expanded,
                context = context,
                expandedReporter = expanded.offsetMap.wrapReporter(normReporter),
            )
        assertJavadocParserIssues(expectedIssues)
        val sw = StringWriter()
        PrintWriter(sw).use { writer -> MarkdownHtmlPrinter(writer, context).print(content) }
        return sw.toString()
    }

    @Test
    fun `unwraps single paragraph and wraps multi-paragraph documents`() {
        assertEquals(
            "Simple <em>single</em> paragraph.",
            parseAndPrint(
                """
                    /// Simple *single* paragraph.
                """
            ),
        )
        assertEquals(
            "<p>First paragraph.</p>\n * <p>Second paragraph.</p>",
            parseAndPrint(
                """
                    /// First paragraph.
                    ///
                    /// Second paragraph.
                """
            ),
        )
    }

    @Test
    fun `renders headings with JEP 467 level offsets, deduplicated IDs, and raw HTML passthrough`() {
        assertEquals(
            """
                <h2 id="overview">Overview</h2>
                 * <h3 id="details">Details</h3>
                 * <h2 id="overview-1">Overview</h2>
                 * <h6 id="clamped">Clamped</h6>
                 * <h3>???</h3>
                 * <h1>Raw HTML</h1>
            """
                .trimIndent(),
            parseAndPrint(
                """
                    /// # Overview
                    /// ## Details
                    /// # Overview
                    /// ###### Clamped
                    /// ## ???
                    /// <h1>Raw HTML</h1>
                """,
                headingLevelOffset = 1,
            ),
        )

        // Member offset (+3): `#` -> `<h4>`, `###` -> `<h6>`, `####` -> `<h6>` (clamped).
        assertEquals(
            """
                <h4 id="usage">Usage</h4>
                 * <h6 id="notes">Notes</h6>
                 * <h6 id="deep">Deep</h6>
            """
                .trimIndent(),
            parseAndPrint(
                """
                    /// # Usage
                    /// ### Notes
                    /// #### Deep
                """,
                headingLevelOffset = 3,
            ),
        )
    }

    @Test
    fun `renders tight and loose bullet and ordered lists, blockquotes, and thematic breaks`() {
        assertEquals(
            """
                <ul>
                 * <li>one</li>
                 * <li>two
                 * <ol>
                 * <li>nested</li>
                 * </ol>
                 * </li>
                 * </ul>
                 * <hr />
                 * <ol start="3">
                 * <li>third</li>
                 * </ol>
                 * <blockquote>
                 * <p>Quoted text.</p>
                 * </blockquote>
            """
                .trimIndent(),
            parseAndPrint(
                """
                    /// - one
                    /// - two
                    ///   1. nested
                    ///
                    /// ---
                    ///
                    /// 3. third
                    ///
                    /// > Quoted text.
                """
            ),
        )

        // Loose list wraps items in `<p>`.
        assertEquals(
            """
                <ul>
                 * <li>
                 * <p>first</p>
                 * </li>
                 * <li>
                 * <p>second</p>
                 * </li>
                 * </ul>
            """
                .trimIndent(),
            parseAndPrint(
                """
                    /// - first
                    ///
                    /// - second
                """
            ),
        )
    }

    @Test
    fun `renders fenced code blocks, indented code blocks, and hard line breaks`() {
        val raw =
            """
                /// ```kotlin
                /// val x = a < b
                /// ```
                ///
                /// ```
                /// plain
                /// ```
                ///
                ///     indented & raw
                ///
                /// line1\
                /// line2
            """
        assertEquals(
            """
                <pre><code class="language-kotlin">val x = a &lt; b
                 * </code></pre>
                 * <pre><code>plain
                 * </code></pre>
                 * <pre><code>indented &amp; raw
                 * </code></pre>
                 * <p>line1<br />
                 * line2</p>
            """
                .trimIndent(),
            parseAndPrint(raw),
        )
    }

    @Test
    fun `sanitizes braces before fragment marker and renders JavadocContentList directly`() {
        assertEquals(
            "{@link Foo%7Bbar label&#125;}",
            parseAndPrint(
                "/// {@link Foo{bar label}",
                expectedIssues =
                    """
                        1:5: unclosed inline '@link' tag [UnclosedInlineTag]
                        1:12: Malformed reference `Foo{bar` [MalformedDocReference]
                    """,
            ),
        )
        assertEquals(
            "{@link Foo%7Bbar}",
            parseAndPrint(
                "/// {@link Foo{bar",
                expectedIssues =
                    """
                        1:5: unclosed inline '@link' tag [UnclosedInlineTag]
                        1:12: Malformed reference `Foo{bar` [MalformedDocReference]
                    """,
            ),
        )
        assertEquals(
            "{@link Foo%7Bbar##baz label&#125;}",
            parseAndPrint(
                "/// {@link Foo{bar##baz label}",
                expectedIssues =
                    """
                        1:5: unclosed inline '@link' tag [UnclosedInlineTag]
                        1:12: Malformed reference `Foo{bar##baz` [MalformedDocReference]
                    """,
            ),
        )

        val context = createDocContext("")
        fun printSummary(vararg items: JavadocContent): String {
            val content =
                paragraphContent(
                    JavadocInlineTagNode(
                        JavadocInlineTag(
                            TagTypes.tagTypeOf("summary"),
                            null,
                            JavadocContentList(items.toList()),
                        ),
                        0..0,
                        null,
                    )
                )
            val sw = StringWriter()
            PrintWriter(sw).use { writer -> MarkdownHtmlPrinter(writer, context).print(content) }
            return sw.toString()
        }

        // Preserve leading indentation after `\n`, literal `* ` after standalone `\r`, and omit
        // the separating space before leading `\r`.
        assertEquals("{@summary a\n *  b.}", printSummary(JavadocText("a\n b"), JavadocText(".")))
        assertEquals(
            "{@summary a\r *  * keep.}",
            printSummary(JavadocText("a\r * keep"), JavadocText(".")),
        )
        assertEquals(
            "{@summary\r * label.}",
            printSummary(JavadocText("\rlabel"), JavadocText(".")),
        )

        // Nested inline tags in JavadocContentList go through
        // renderInlineTag/sanitizeTargetReference.
        val nestedLink =
            JavadocInlineTag(
                TagTypes.tagTypeOf("link"),
                LabeledRefTagData(
                    "link",
                    "Foo##a}b",
                    UriFragmentReference("resolved.Foo", "a}b"),
                ),
                JavadocText("lbl"),
            )
        assertEquals(
            "{@summary {@link resolved.Foo##a%7Db lbl}.}",
            printSummary(nestedLink, JavadocText(".")),
        )

        // Heading slugs extract plain text from inline tags.
        assertEquals(
            "<h2 id=\"title-foo\">Title {@code foo}</h2>",
            parseAndPrint("/// # Title {@code foo}")
        )
    }

    @Test
    fun `code reference link omits space before newline label, escapes braces, and feeds slugs`() {
        assertEquals(
            "{@linkplain resolved.Foo\n * label}",
            parseAndPrint(
                """
                    /// [
                    /// label][Foo]
                """
            ),
        )
        assertEquals(
            "{@linkplain resolved.Foo\n * label}",
            parseAndPrint("/// [&#10;label][Foo]"),
        )
        assertEquals(
            "{@linkplain resolved.Foo a &#123;b&#125; c}",
            parseAndPrint("/// [a {b} c][Foo]"),
        )
        assertEquals(
            "{@linkplain resolved.Foo <code>&#123;x&#125;</code>}",
            parseAndPrint("/// [`{x}`][Foo]"),
        )
        assertEquals(
            "{@linkplain resolved.Foo <span>&#123;</span>}",
            parseAndPrint("/// [<span>{</span>][Foo]"),
        )
        assertEquals(
            "<h2 id=\"using-foo\">Using {@link resolved.Foo Foo}</h2>",
            parseAndPrint("/// # Using [Foo]"),
        )

        // Nested unbalanced {@code} inside JavadocContentList downgrades via renderInlineTag().
        val context = createDocContext("")
        val nestedCode =
            paragraphContent(
                JavadocInlineTagNode(
                    JavadocInlineTag(
                        TagTypes.tagTypeOf("summary"),
                        null,
                        JavadocContentList(
                            listOf(
                                JavadocInlineTag(TagTypes.CODE, null, JavadocText("<T> {")),
                                JavadocText("."),
                            )
                        ),
                    ),
                    0..0,
                    null,
                )
            )
        val sw = StringWriter()
        PrintWriter(sw).use { writer -> MarkdownHtmlPrinter(writer, context).print(nestedCode) }
        assertEquals("{@summary <code>&lt;T&gt; &#123;</code>.}", sw.toString())
    }

    @Test
    fun `renders GFM pipe tables with alignments and header-only tables`() {
        assertEquals(
            """
                <table>
                 * <thead>
                 * <tr>
                 * <th align="left">Left</th>
                 * <th align="center">Center</th>
                 * <th align="right">Right</th>
                 * <th>Default</th>
                 * </tr>
                 * </thead>
                 * <tbody>
                 * <tr>
                 * <td align="left"><code>a|b</code></td>
                 * <td align="center">c|d</td>
                 * <td align="right"><em>e</em></td>
                 * <td></td>
                 * </tr>
                 * </tbody>
                 * </table>
            """
                .trimIndent(),
            parseAndPrint(
                """
                    /// | Left | Center | Right | Default |
                    /// | :--- | :---: | ---: | --- |
                    /// | `a|b` | c\|d | *e* |
                """
            ),
        )

        // Header-only table omits `<tbody>`.
        assertEquals(
            """
                <table>
                 * <thead>
                 * <tr>
                 * <th>Only Header</th>
                 * </tr>
                 * </thead>
                 * </table>
            """
                .trimIndent(),
            parseAndPrint(
                """
                    /// | Only Header |
                    /// | --- |
                """
            ),
        )
    }

    @Test
    fun `renders links, images, autolinks, escapes, and entities with URL percent encoding`() {
        assertEquals(
            """
                See <a href="https://example.com/a%20b%5B1%5D?x=1&amp;y=2" title="My &quot;title&quot;"><em>here</em></a>, <img src="/img/a%20b.png" alt="alt text" title="pic" />, <a href="mailto:a@b.com">a@b.com</a>, and &mdash; &lt;tag&gt;.
            """
                .trimIndent()
                .replace("&mdash;", "\u2014"),
            parseAndPrint(
                """
                    /// See [*here*](<https://example.com/a b[1]?x=1&y=2> "My \"title\""), ![*alt* `text`](/img/a%20b.png "pic"), <a@b.com>, and &mdash; \<tag\>.
                """
            ),
        )
    }

    @Test
    fun `renders JEP 467 code reference links and invalid references`() {
        assertEquals(
            "See {@link resolved.Foo Foo}, {@link resolved.Bar Bar}, {@linkplain resolved.Baz a <em>baz</em>}, {@link pkg.Exact}, and ERROR[hidden: Secret] and ERROR[hidden: Secret <code>label</code>].",
            parseAndPrint(
                """
                    /// See [Foo], [Bar][], [a *baz*][Baz], [pkg.Exact], and [Secret] and [`label`][Secret].
                """,
                invalidReferences =
                    mapOf(
                        "resolved.Secret" to ReferenceCheckResult.Hidden(isPublicOrProtected = true)
                    ),
            ),
        )
    }

    @Test
    fun `preserves single-line code and literal inline tags starting with at-sign`() {
        assertEquals(
            "Uses {@code @Nullable} and {@literal @Deprecated}.",
            parseAndPrint(
                """
                    /// Uses {@code @Nullable} and {@literal @Deprecated}.
                """
            ),
        )
    }

    @Test
    fun `escapes unmatched braces in inline tag content, URI fragments, and unbalanced code tags`() {
        assertEquals(
            "{@link resolved.Foo a &#123; b}",
            parseAndPrint(
                """
                    /// {@link Foo a { b
                """,
                expectedIssues =
                    """
                        1:5: unclosed inline '@link' tag [UnclosedInlineTag]
                    """,
            ),
        )
        assertEquals(
            "{@linkplain resolved.Foo a {@code x} b}",
            parseAndPrint(
                """
                    /// {@linkplain Foo a {@code x} b}
                """
            ),
        )

        // `JavadocContentList` escapes unmatched `}` while preserving balanced `{@code x}`.
        val context = createDocContext("")
        fun printAst(content: MarkdownContent): String {
            val sw = StringWriter()
            PrintWriter(sw).use { writer -> MarkdownHtmlPrinter(writer, context).print(content) }
            return sw.toString()
        }

        val listContent =
            paragraphContent(
                JavadocInlineTagNode(
                    JavadocInlineTag(
                        TagTypes.tagTypeOf("summary"),
                        null,
                        JavadocContentList(
                            listOf(
                                JavadocText("a } b "),
                                JavadocInlineTag(
                                    TagTypes.CODE,
                                    null,
                                    JavadocText("x"),
                                ),
                            )
                        ),
                    ),
                    0..0,
                    null,
                )
            )
        assertEquals("{@summary a &#125; b {@code x}}", printAst(listContent))

        // URI fragment braces are percent-encoded in target references.
        assertEquals(
            "{@linkplain resolved.Foo##a%7Db label} and {@linkplain resolved.Foo##a%7Bb%7Dc label} and {@link resolved.Foo##a%7Bb%7D label}",
            parseAndPrint(
                """
                    /// [label][Foo##a}b] and [label][Foo##a{b}c] and {@link Foo##a{b} label}
                """
            ),
        )

        // Unbalanced `{@code}` / `{@literal}` inside `{@linkplain}` downgrades so outer braces stay
        // balanced; top-level unbalanced `{@code}` is left untouched.
        val unbalancedInLinkplain =
            paragraphContent(
                CodeReferenceNode(
                        tagData =
                            LabeledRefTagData(
                                "linkplain",
                                "Foo",
                                ClassReference("resolved.Foo"),
                            ),
                        form = ReferenceLinkForm.FULL,
                        labelSourceRange = 0..0,
                    )
                    .apply {
                        appendChild(
                            JavadocInlineTagNode(
                                JavadocInlineTag(TagTypes.CODE, null, JavadocText("}")),
                                0..0,
                                null,
                            )
                        )
                        appendChild(Text(" "))
                        appendChild(
                            JavadocInlineTagNode(
                                JavadocInlineTag(TagTypes.LITERAL, null, JavadocText("{x")),
                                0..0,
                                null,
                            )
                        )
                    }
            )
        assertEquals(
            "{@linkplain resolved.Foo <code>&#125;</code> &#123;x}",
            printAst(unbalancedInLinkplain),
        )

        val topLevelUnbalanced =
            paragraphContent(
                JavadocInlineTagNode(
                    JavadocInlineTag(TagTypes.CODE, null, JavadocText("{x")),
                    0..0,
                    null,
                )
            )
        assertEquals("{@code {x}", printAst(topLevelUnbalanced))
    }

    @Test
    fun `renders invalid refs, default labels, containing-class qualification, and custom tagData`() {
        val baseCtx = createDocContext("")
        fun printAst(content: MarkdownContent, context: DocCommentContext = baseCtx): String {
            val sw = StringWriter()
            PrintWriter(sw).use { writer -> MarkdownHtmlPrinter(writer, context).print(content) }
            return sw.toString()
        }

        // Invalid references render as `ERROR[<reason>: ...]` with and without an explicit label,
        // and HTML-escape `effectiveSourceReference`.
        val hiddenTagData =
            LabeledRefTagData(
                "link",
                "Hidden",
                ClassReference("resolved.Hidden", ReferenceCheckResult.Hidden(true)),
            )
        assertEquals(
            "ERROR[hidden: Hidden]",
            printAst(
                paragraphContent(
                    JavadocInlineTagNode(
                        JavadocInlineTag(TagTypes.tagTypeOf("link"), hiddenTagData, null),
                        0..0,
                        null,
                    )
                )
            ),
        )
        assertEquals(
            "ERROR[hidden: Hidden see more]",
            printAst(
                paragraphContent(
                    JavadocInlineTagNode(
                        JavadocInlineTag(
                            TagTypes.tagTypeOf("link"),
                            hiddenTagData,
                            JavadocText("see more"),
                        ),
                        0..0,
                        null,
                    )
                )
            ),
        )

        val escapedInvalidTag =
            JavadocInlineTag(
                TagTypes.tagTypeOf("link"),
                LabeledRefTagData(
                    "link",
                    """A<B>&"C"""",
                    ClassReference("resolved.Hidden", ReferenceCheckResult.Hidden(true)),
                ),
                null,
            )
        assertEquals(
            "ERROR[hidden: A&lt;B&gt;&amp;&quot;C&quot;]",
            printAst(paragraphContent(JavadocInlineTagNode(escapedInvalidTag, 0..0, null))),
        )

        // Unlabeled resolved `{@link Foo}` synthesizes default label `Foo`; inside
        // `resolved.Owner`,
        // `Owner#bar` relativizes to `#bar` with default label `Owner.bar` using
        // `containingClassName`, while `#bar` omits a redundant default label.
        assertEquals("{@link resolved.Foo Foo}", parseAndPrint("/// {@link Foo}"))
        val ownerClass =
            mock<ClassItem>(stubOnly = true) { on { qualifiedName } doReturn "resolved.Owner" }
        val ownerCtx =
            object : DocCommentContext by baseCtx {
                override val containingClassItem: ClassItem = ownerClass
            }
        val memberRef = FieldReference("resolved.Owner", "bar")
        val qualifiedMemberTag =
            JavadocInlineTag(
                TagTypes.tagTypeOf("link"),
                LabeledRefTagData("link", "Owner#bar", memberRef),
                null,
            )
        assertEquals(
            "{@link resolved.Owner#bar Owner.bar}",
            printAst(paragraphContent(JavadocInlineTagNode(qualifiedMemberTag, 0..0, null))),
        )
        assertEquals(
            "{@link #bar Owner.bar}",
            printAst(
                paragraphContent(JavadocInlineTagNode(qualifiedMemberTag, 0..0, null)),
                ownerCtx,
            ),
        )
        val relativeMemberTag =
            JavadocInlineTag(
                TagTypes.tagTypeOf("link"),
                LabeledRefTagData("link", "#bar", memberRef),
                null,
            )
        assertEquals(
            "{@link #bar}",
            printAst(
                paragraphContent(JavadocInlineTagNode(relativeMemberTag, 0..0, null)),
                ownerCtx,
            ),
        )

        // Custom non-LabeledRefTagData `TagData` delegates through `printTagContents`, strips
        // `JavadocContentPrinter`'s `" *"` margin prefixes before re-applying Markdown margins, and
        // escapes unmatched braces.
        val customTagData =
            object : TagData {
                override fun printTagContents(
                    contentPrinter: JavadocContentPrinter,
                    content: JavadocContent?,
                ) {
                    contentPrinter.print(content, addLeadingSpaceIfNeeded = true)
                }
            }
        val customTag =
            JavadocInlineTag(
                TagTypes.tagTypeOf("custom"),
                customTagData,
                JavadocText("line1\nline2\n\nline3 }"),
            )
        assertEquals(
            "{@custom line1\n * line2\n *\n * line3 &#125;}",
            printAst(paragraphContent(JavadocInlineTagNode(customTag, 0..0, null))),
        )
    }

    @Test
    fun `extracts plain text for unlabeled and labeled inline ref tags in image alt`() {
        assertEquals(
            """<img src="img.png" alt="alt Foo and custom" />""",
            parseAndPrint("/// ![alt {@link Foo} and {@link Foo custom}](img.png)"),
        )
    }

    private fun paragraphContent(vararg inlines: Node): MarkdownContent {
        val doc = Document()
        val p = Paragraph()
        for (inline in inlines) p.appendChild(inline)
        doc.appendChild(p)
        return MarkdownContent(document = doc, expandedSource = "")
    }

    @Test
    fun `omits trailing space before leading carriage return in code and JavadocText tags`() {
        val context = createDocContext("")
        fun printTag(tag: JavadocInlineTag): String {
            val content = paragraphContent(JavadocInlineTagNode(tag, 0..0, null))
            val sw = StringWriter()
            PrintWriter(sw).use { writer -> MarkdownHtmlPrinter(writer, context).print(content) }
            return sw.toString()
        }

        assertEquals(
            "{@code\r * int x = 1;}",
            printTag(JavadocInlineTag(TagTypes.CODE, null, JavadocText("\rint x = 1;"))),
        )
        assertEquals(
            "{@literal\r * text}",
            printTag(JavadocInlineTag(TagTypes.LITERAL, null, JavadocText("\rtext"))),
        )
        assertEquals(
            "{@link resolved.Foo\r * label}",
            printTag(
                JavadocInlineTag(
                    TagTypes.tagTypeOf("link"),
                    LabeledRefTagData("link", "Foo", ClassReference("resolved.Foo")),
                    JavadocText("\rlabel"),
                )
            ),
        )
    }
}
