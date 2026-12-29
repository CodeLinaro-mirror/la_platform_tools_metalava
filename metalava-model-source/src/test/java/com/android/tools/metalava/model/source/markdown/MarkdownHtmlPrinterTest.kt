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
import com.android.tools.metalava.model.source.doc.ParamTagData
import com.android.tools.metalava.model.source.doc.TagData
import com.android.tools.metalava.model.source.doc.TagTypes
import com.android.tools.metalava.model.source.doc.TestDocCommentContext
import com.android.tools.metalava.model.source.doc.UriFragmentReference
import com.android.tools.metalava.model.source.javadoc.JavadocContent
import com.android.tools.metalava.model.source.javadoc.JavadocContentList
import com.android.tools.metalava.model.source.javadoc.JavadocInlineTag
import com.android.tools.metalava.model.source.javadoc.JavadocText
import com.android.tools.metalava.model.source.markdown.GfmTableBlock.TableAlignment
import java.io.PrintWriter
import java.io.StringWriter
import kotlin.test.assertEquals
import org.commonmark.node.BulletList
import org.commonmark.node.Document
import org.commonmark.node.HtmlBlock
import org.commonmark.node.ListItem
import org.commonmark.node.Node
import org.commonmark.node.Paragraph
import org.commonmark.node.Text
import org.commonmark.node.ThematicBreak
import org.junit.Test
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock

class MarkdownHtmlPrinterTest : BaseDocCommentTest() {
    /** Parse [rawMarkdown] and print it via [MarkdownHtmlPrinter.print]. */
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
    fun `enforces comment safety for star-slash, raw HTML comments, inline tags, and leading at-signs`() {
        // 1. `*/` in prose, code spans, fenced code blocks, and raw HTML comments; `@` on line
        // start.
        assertEquals(
            """
                <p>Glob a&#42;/b and <code>/* c &#42;/</code></p>
                 * <pre><code class="language-java">@Override
                 * &#64;SuppressWarnings(&quot;all&quot;)
                 * void f() {
                 *
                 *     /* comment &#42;/
                 *     &#64;Deprecated
                 * }
                 * </code></pre>
                 * <!-- html * / comment -->
            """
                .trimIndent(),
            parseAndPrint(
                """
                    /// Glob a*/b and `/* c */`
                    ///
                    /// ```java
                    /// @Override
                    /// @SuppressWarnings("all")
                    /// void f() {
                    ///
                    ///     /* comment */
                    ///     @Deprecated
                    /// }
                    /// ```
                    ///
                    /// <!-- html */ comment -->
                """
            ),
        )

        // 2. Line-0 escaped `@Override` becomes `&#64;Override`.
        assertEquals(
            "&#64;Override annotation",
            parseAndPrint(
                """
                    /// \@Override annotation
                """
            ),
        )

        // 3. `{@code ...}` and `{@literal ...}` containing `*/` or line-leading `@` downgrade to
        // HTML.
        assertEquals(
            "Safe {@code int x = 1;}, downgraded <code>/* a &#42;/</code>, literal a &lt; b &#42;/, and <code>\n * &#64;Override\n * </code>.",
            parseAndPrint(
                """
                    /// Safe {@code int x = 1;}, downgraded {@code /* a */}, literal {@literal a < b */}, and {@code
                    /// @Override
                    /// }.
                """
            ),
        )
    }

    @Test
    fun `escapes literal inline tag openers in code, prose, entities, downgraded tags, and across nodes`() {
        assertEquals(
            """
                <p>Span <code>&#123;@inheritDoc}</code>, unclosed <code>&#123;@link Unclosed</code>, escaped &#123;@inheritDoc}, entity &#123;@inheritDoc}, downgraded <code>/* &#123;@link Missing} &#42;/</code>, cross-node &#123;@foo &#42;/, real {@inheritDoc} and {@link resolved.Foo Foo}.</p>
                 * <pre><code class="language-java">// &#123;@inheritDoc}
                 * </code></pre>
                 * <pre><code>&#123;@link Indented}
                 * </code></pre>
            """
                .trimIndent(),
            parseAndPrint(
                """
                    /// Span `{@inheritDoc}`, unclosed `{@link Unclosed`, escaped \{@inheritDoc}, entity &#123;@inheritDoc}, downgraded {@code /* {@link Missing} */}, cross-node {{@literal @foo */}, real {@inheritDoc} and [Foo].
                    ///
                    /// ```java
                    /// // {@inheritDoc}
                    /// ```
                    ///
                    ///     {@link Indented}
                """
            ),
        )

        // Cross-node `{` + `@` and inline `{@` are always escaped.
        val sb = StringBuilder("{")
        MarkdownHtmlPrinter.appendHtmlEscaped("@foo {@bar}", sb)
        assertEquals("&#123;@foo &#123;@bar}", sb.toString())
    }

    @Test
    fun `escapes literal braces inside linkplain labels and rich inline tags while preserving nested tags`() {
        assertEquals(
            "See {@linkplain resolved.String a &#125; b}, {@linkplain resolved.String a &#123; b}, {@linkplain resolved.String <code>&#125;</code>}, {@linkplain resolved.String <code>&#123;</code>}, {@linkplain resolved.String a <code>/* &#123; &#125; &#42;/</code> b}, {@linkplain resolved.String a <span title=\"&#125;\">x</span> b}, and {@linkplain resolved.String a {@code x} b}.",
            parseAndPrint(
                """
                    /// See [a } b][String], [a { b][String], [`}`][String], [`{`][String], [a {@code /* { } */} b][String], [a <span title="}">x</span> b][String], and [a {@code x} b][String].
                """
            ),
        )

        assertEquals(
            "{@summary See &#125; and &#123; with {@link resolved.Foo Foo} and {@link resolved.Bar Bar}.}",
            parseAndPrint(
                """
                    /// {@summary See &#125; and &#123; with {@link Foo} and [Bar].}
                """,
            ),
        )

        // Counterfactual: top-level literal braces outside `{@...}` remain unescaped.
        assertEquals(
            "Braces { and } here.",
            parseAndPrint(
                """
                    /// Braces { and } here.
                """
            ),
        )
    }

    @Test
    fun `escapes decoded carriage returns and handles raw CR, CRLF, and form feed in Javadoc margin`() {
        assertEquals(
            "Hello&#13;@param evil and <a href=\"https://example.com\" title=\"a&#13;@param evil\">x</a>",
            parseAndPrint(
                """
                    /// Hello&#13;@param evil and [x](https://example.com "a&#x0D;@param evil")
                """
            ),
        )

        // Raw CR, CRLF, and consecutive CRs inside raw HTML still receive Javadoc margins and `@`
        // escaping.
        val context = createDocContext("")
        val rawCrContent =
            MarkdownContent(
                document =
                    Document().apply {
                        appendChild(
                            HtmlBlock().apply {
                                literal = "<div>a\r@param evil\r\n@return bad\r\rnext</div>"
                            }
                        )
                    },
                expandedSource = "<div>a\r@param evil\r\n@return bad\r\rnext</div>",
            )
        val sw = StringWriter()
        PrintWriter(sw).use { writer -> MarkdownHtmlPrinter(writer, context).print(rawCrContent) }
        assertEquals(
            "<div>a\r * &#64;param evil\r\n * &#64;return bad\r *\r * next</div>",
            sw.toString(),
        )

        // Form feed `\u000C` counts as horizontal whitespace before `@` in margins and `{@code}`.
        assertEquals(
            "line1\n * \u000C&#64;param evil",
            parseAndPrint("/// line1\n/// \u000C@param evil"),
        )
        assertEquals(
            "<code>\n * \u000C&#64;Override\n * </code>",
            parseAndPrint("/// {@code\n/// \u000C@Override\n/// }"),
        )
    }

    @Test
    fun `sanitizes unicode escapes before fragment marker and avoids splitting leading boundary escape`() {
        assertEquals(
            "{@link Foo%5Cu002a/}",
            parseAndPrint(
                "/// {@link Foo\\u002a/}",
                expectedIssues =
                    """
                        1:12: Malformed reference `Foo\u002a/` [MalformedDocReference]
                    """,
            ),
        )
        assertEquals(
            "{@link Foo%5Cu002a/##frag}",
            parseAndPrint(
                "/// {@link Foo\\u002a/##frag}",
                expectedIssues =
                    """
                        1:12: Malformed reference `Foo\u002a/##frag` [MalformedDocReference]
                    """,
            ),
        )
        assertEquals(
            "{@link resolved.Foo##foo\\ u002a/}",
            parseAndPrint("/// {@link Foo##foo\\ u002a/}"),
        )
        val hiddenMap =
            mapOf("resolved.Secret" to ReferenceCheckResult.Hidden(isPublicOrProtected = true))
        assertEquals(
            "ERROR[hidden: Secret##foo\\ u002a/]",
            parseAndPrint("/// {@link Secret##foo\\ u002a/}", invalidReferences = hiddenMap),
        )
        assertEquals(
            "ERROR[hidden: Secret##foo{ @foo]",
            parseAndPrint("/// [@foo][Secret##foo{]", invalidReferences = hiddenMap),
        )
    }

    @Test
    fun `handles unquoted trailing slash in script attr, CRLF tag ws, raw HTML brace escape, and unclosed raw text`() {
        val unquotedSlash = "<script src=https://example.com/>var x = \"*/\";</script>"
        val sb1 = StringBuilder()
        MarkdownHtmlPrinter.appendRawHtmlCommentSafe(unquotedSlash, sb1, escapeBraces = false)
        assertEquals(
            "<script src=https://example.com/>var x = \"* /\";</script>",
            sb1.toString(),
        )

        val unquotedSlashComment =
            "<script src=https://example.com/>var s = \"<!--\";</script> a */ b"
        val sb2 = StringBuilder()
        MarkdownHtmlPrinter.appendRawHtmlCommentSafe(
            unquotedSlashComment,
            sb2,
            escapeBraces = false
        )
        assertEquals(
            "<script src=https://example.com/>var s = \"<!--\";</script> a &#42;/ b",
            sb2.toString(),
        )

        val crlfTagWs = "<script\r\n>var s = \"<!--\";</script> a */ b"
        val sb3 = StringBuilder()
        MarkdownHtmlPrinter.appendRawHtmlCommentSafe(crlfTagWs, sb3, escapeBraces = false)
        assertEquals(
            "<script\r\n>var s = \"<!--\";</script> a &#42;/ b",
            sb3.toString(),
        )

        val sbUnclosedComment = StringBuilder()
        MarkdownHtmlPrinter.appendRawHtmlCommentSafe(
            "<!-- a */ b",
            sbUnclosedComment,
            escapeBraces = false
        )
        assertEquals("<!-- a * / b", sbUnclosedComment.toString())

        val sbUnclosedScript = StringBuilder()
        MarkdownHtmlPrinter.appendRawHtmlCommentSafe(
            "<script>a */ b",
            sbUnclosedScript,
            escapeBraces = false
        )
        assertEquals("<script>a * / b", sbUnclosedScript.toString())

        assertEquals(
            "{@linkplain resolved.Foo <span>&#123;</span>}",
            parseAndPrint("/// [<span>{</span>][Foo]"),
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

        // Counterfactual: multi-line `{@code}` starting a continuation line with `@` still
        // downgrades.
        assertEquals(
            "<code>\n * &#64;Override\n * </code>",
            parseAndPrint(
                """
                    /// {@code
                    /// @Override
                    /// }
                """
            ),
        )
    }

    @Test
    fun `extracts plain text from rich inline tags and unlabeled link tags for heading IDs and alt text`() {
        assertEquals(
            """
                <h2 id="overview">{@index Overview}</h2>
                 * <h2 id="using-foo">Using {@link resolved.Foo Foo}</h2>
                 * <p><img src="img.png" alt="See Foo and Bar" /></p>
            """
                .trimIndent(),
            parseAndPrint(
                """
                    /// # {@index Overview}
                    ///
                    /// # Using {@link Foo}
                    ///
                    /// ![See {@link Foo} and {@index Bar}](img.png)
                """,
            ),
        )

        val listTag =
            JavadocInlineTagNode(
                JavadocInlineTag(
                    TagTypes.tagTypeOf("summary"),
                    null,
                    JavadocContentList(listOf(JavadocText("Alpha "), JavadocText("Beta"))),
                ),
                0..0,
                null,
            )
        assertEquals(
            "Alpha Beta",
            MarkdownHtmlPrinter.extractPlainText(Paragraph().apply { appendChild(listTag) }),
        )
    }

    @Test
    fun `escapes hazardous JLS unicode escapes in comment-safe HTML output`() {
        assertEquals(
            "&#92;u002a/ and &#92;u002f and &#92;uuuu002A and &#92;u0040 and &#92;u000d and &#92;u000a and &#92;u000c and &#92;u007b and &#92;u007d",
            parseAndPrint(
                """
                    /// \\u002a/ and &#92;u002f and \\uuuu002A and \\u0040 and \\u000d and \\u000a and \\u000c and \\u007b and \\u007d
                """
            ),
        )

        // Backslash parity per JLS §3.3: 2 decoded backslashes leave `\u002a` ineligible, while 3
        // leave the third backslash eligible.
        assertEquals(
            "\\\\u002a/ and \\\\&#92;u002a/",
            parseAndPrint(
                """
                    /// \\\\u002a/ and \\\\\\u002a/
                """
            ),
        )

        // Every eligible `\u` is escaped (including non-hazardous `\u0041`); uppercase `\U` is left
        // untouched.
        assertEquals(
            "&#92;u0041 and \\U002a",
            parseAndPrint(
                """
                    /// \\u0041 and \\U002a
                """
            ),
        )

        // Invalid `\u` sequences that would cause `javac` compile errors are also escaped.
        assertEquals(
            "C:&#92;users\\name, &#92;uXXXX, &#92;u12, and &#92;u",
            parseAndPrint(
                """
                    /// C:\\users\\name, \\uXXXX, &#92;u12, and \\u
                """
            ),
        )

        // Whitespace `\u0020`/`\u0009` before `@` and HTML-breaking `\u0022`/`\u003c`/`\u003e` are
        // escaped.
        assertEquals(
            "First\n * &#92;u0020@param evil\n * &#92;u0009@param evil",
            parseAndPrint(
                """
                    /// First
                    /// \\u0020@param evil
                    /// \\u0009@param evil
                """
            ),
        )
        assertEquals(
            "<a href=\"https://example.com\" title=\"a&#92;u0022 onclick=x\">x</a> and &#92;u003cscript&#92;u003e",
            parseAndPrint(
                """
                    /// [x](https://example.com "a\\u0022 onclick=x") and \\u003cscript\\u003e
                """
            ),
        )

        // Cross-node `\` + `u` splits respect JLS §3.3 backslash parity.
        assertEquals(
            "&#92;u002a/ &#42;/",
            parseAndPrint(
                """
                    /// \\{@literal u002a/ */}
                """
            ),
        )
        assertEquals(
            "&#92;u002a/ &#42;/",
            parseAndPrint(
                """
                    /// \\u00{@literal 2a/ */}
                """
            ),
        )
        assertEquals(
            "&#42;/ &#92;u002a/",
            parseAndPrint(
                """
                    /// {@literal */ \}u002a/
                """
            ),
        )
        assertEquals(
            "\\\\&#92;u002a/ &#42;/",
            parseAndPrint(
                """
                    /// \\\\\\{@literal u002a/ */}
                """
            ),
        )
        assertEquals(
            "\\\\u002a/ &#42;/",
            parseAndPrint(
                """
                    /// \\\\{@literal u002a/ */}
                """
            ),
        )

        // Cross-node `\` + `u` is always escaped.
        val sb = StringBuilder("\\")
        MarkdownHtmlPrinter.appendHtmlEscaped("u002a", sb)
        assertEquals("&#92;u002a", sb.toString())
    }

    @Test
    fun `handles abrupt HTML comments, quoted comment openers, rich tag leading newlines, and margin stripping`() {
        fun rawSafe(html: String): String =
            StringBuilder()
                .also { MarkdownHtmlPrinter.appendRawHtmlCommentSafe(html, it) }
                .toString()

        assertEquals("<!--> a &#42;/ b", rawSafe("<!--> a */ b"))
        assertEquals("<!---> a &#42;/ b", rawSafe("<!---> a */ b"))
        assertEquals(
            "<div title=\"<!--\">a &#42;/ b</div>",
            rawSafe("<div title=\"<!--\">a */ b</div>"),
        )
        assertEquals(
            "<p>don't break <!-- a * / b --></p>",
            rawSafe("<p>don't break <!-- a */ b --></p>"),
        )

        // Rich inline tag beginning with a newline omits the trailing space before `\n`.
        assertEquals(
            "{@summary\n * First line.}",
            parseAndPrint(
                """
                    /// {@summary
                    /// First line.}
                """,
            ),
        )

        // Direct `JavadocContentList` rendering preserves intentional leading space after `\n`.
        val context = createDocContext("")
        val fallbackContent =
            paragraphContent(
                JavadocInlineTagNode(
                    JavadocInlineTag(
                        TagTypes.tagTypeOf("summary"),
                        null,
                        JavadocContentList(listOf(JavadocText("first"), JavadocText("\n second"))),
                    ),
                    0..0,
                    null,
                )
            )
        val sw = StringWriter()
        PrintWriter(sw).use { writer ->
            MarkdownHtmlPrinter(writer, context).print(fallbackContent)
        }
        assertEquals("{@summary first\n *  second}", sw.toString())
    }

    @Test
    fun `escapes inline tag openers in raw HTML and invalid ERROR references`() {
        val hiddenMap =
            mapOf("resolved.Secret" to ReferenceCheckResult.Hidden(isPublicOrProtected = true))

        assertEquals(
            "<!-- { @unclosed -->",
            parseAndPrint(
                """
                    /// <!-- {@unclosed -->
                """
            ),
        )
        assertEquals(
            "<span title=\"&#123;@inheritDoc}\">x</span>",
            parseAndPrint(
                """
                    /// <span title="{@inheritDoc}">x</span>
                """
            ),
        )
        assertEquals(
            "<pre>&#123;@link Missing}</pre>",
            parseAndPrint(
                """
                    /// <pre>{@link Missing}</pre>
                """
            ),
        )

        // Cross-node boundary escaping for raw HTML helper.
        val braceBoundary = StringBuilder("{")
        MarkdownHtmlPrinter.appendRawHtmlCommentSafe("@foo", braceBoundary)
        assertEquals("&#123;@foo", braceBoundary.toString())

        val slashBoundary = StringBuilder("\\")
        MarkdownHtmlPrinter.appendRawHtmlCommentSafe("u002a", slashBoundary)
        assertEquals("&#92;u002a", slashBoundary.toString())

        // Invalid `CodeReferenceNode` and native `LabeledRefTagData` escape `{@` and raw HTML in
        // `effectiveSourceReference`, and escape `{@` while preserving inline HTML in `JavadocText`
        // labels.
        assertEquals(
            "ERROR[hidden: Secret##&#123;@inheritDoc} label] and ERROR[hidden: Secret##a&lt;b&gt;c label]",
            parseAndPrint(
                """
                    /// [label][Secret##{@inheritDoc}] and [label][Secret##a<b>c]
                """,
                invalidReferences = hiddenMap,
            ),
        )
        assertEquals(
            "ERROR[hidden: Secret a &#123;@inheritDoc} b] and ERROR[hidden: Secret <b>bold</b> &#123;@inheritDoc}]",
            parseAndPrint(
                """
                    /// {@link Secret a {@inheritDoc} b} and {@link Secret <b>bold</b> {@inheritDoc}}
                """,
                invalidReferences = hiddenMap,
            ),
        )
    }

    @Test
    fun `escapes unicode escapes in code tags, raw HTML, link labels, and URI fragments`() {
        assertEquals(
            "<code>&#92;u002a/</code> and &#92;u002a/ and {@code \\\\u002a/} and <code>\\\\&#92;u002a/</code>",
            parseAndPrint(
                """
                    /// {@code \u002a/} and {@literal \u002a/} and {@code \\u002a/} and {@code \\\u002a/}
                """
            ),
        )
        assertEquals(
            "<div>&#92;u002a/</div>",
            parseAndPrint(
                """
                    /// <div>\u002a/</div>
                """
            ),
        )
        assertEquals(
            "<div>\\\\u002a/</div>",
            parseAndPrint(
                """
                    /// <div>\\u002a/</div>
                """
            ),
        )
        assertEquals(
            "<!-- \\ u002a/ -->",
            parseAndPrint(
                """
                    /// <!-- \u002a/ -->
                """
            ),
        )
        assertEquals(
            "<!-- \\\\u002a/ -->",
            parseAndPrint(
                """
                    /// <!-- \\u002a/ -->
                """
            ),
        )
        assertEquals(
            "{@link resolved.Foo &#92;u002a/}",
            parseAndPrint(
                """
                    /// {@link Foo \u002a/}
                """
            ),
        )
        assertEquals(
            "{@linkplain resolved.Foo##%5Cu002a/ label} and {@linkplain resolved.Foo##\\\\u002a/ label} and {@linkplain resolved.Foo##\\\\%5Cu002a/ label} and {@link resolved.Foo##%5Cu002a/ label}",
            parseAndPrint(
                """
                    /// [label][Foo##\u002a/] and [label][Foo##\\u002a/] and [label][Foo##\\\u002a/] and {@link Foo##\u002a/ label}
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

        // Synthesized default labels escape braces, `{@`, and eligible `\u`.
        val defaultLabelTagData =
            LabeledRefTagData("link", "Foo}a{@bar}\\u002a", ClassReference("resolved.Foo"))
        val shortcutRef =
            paragraphContent(
                CodeReferenceNode(
                    tagData = defaultLabelTagData,
                    form = ReferenceLinkForm.SHORTCUT,
                    labelSourceRange = null,
                )
            )
        assertEquals(
            "{@link resolved.Foo Foo&#125;a&#123;@bar&#125;&#92;u002a}",
            printAst(shortcutRef)
        )

        val inlineRef =
            paragraphContent(
                JavadocInlineTagNode(
                    JavadocInlineTag(
                        TagTypes.tagTypeOf("link"),
                        defaultLabelTagData,
                        null,
                    ),
                    0..0,
                    null,
                )
            )
        assertEquals(
            "{@link resolved.Foo Foo&#125;a&#123;@bar&#125;&#92;u002a}",
            printAst(inlineRef)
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

        // Non-LabeledRefTagData fallback escapes unmatched braces and eligible `\u` inside body.
        val customTagDataContent =
            paragraphContent(
                JavadocInlineTagNode(
                    JavadocInlineTag(
                        TagTypes.PARAM,
                        ParamTagData("x", 0),
                        JavadocText("foo \\u002a/ { bar"),
                    ),
                    0..0,
                    null,
                )
            )
        assertEquals(
            "{@param x foo &#92;u002a/ &#123; bar}",
            printAst(customTagDataContent),
        )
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
        assertEquals(
            """<img src="img.png" alt="alt nested text" />""",
            parseAndPrint("/// ![alt {@summary nested text}](img.png)"),
        )
    }

    @Test
    fun `percent-encodes star-slash in link target references instead of HTML-escaping`() {
        assertEquals(
            "{@linkplain resolved.Foo##a%2A/b label}",
            parseAndPrint("/// [label][Foo##a*/b]"),
        )
        assertEquals(
            "{@link Foo%2A/}",
            parseAndPrint(
                "/// {@link Foo*/}",
                expectedIssues = "1:12: Malformed reference `Foo*/` [MalformedDocReference]",
            ),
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
    fun `tracks HTML comments across CDATA, PIs, declarations, script or style, and malformed open tags`() {
        fun rawSafe(html: String): String =
            StringBuilder()
                .also { MarkdownHtmlPrinter.appendRawHtmlCommentSafe(html, it) }
                .toString()

        assertEquals("<![CDATA[<!--]]> a &#42;/ b", rawSafe("<![CDATA[<!--]]> a */ b"))
        assertEquals(
            "<![CDATA[a * / { @link x} \\ u002a]]>",
            rawSafe("<![CDATA[a */ {@link x} \\u002a]]>"),
        )
        assertEquals("<?xml data=\"<!--\"?> a &#42;/ b", rawSafe("<?xml data=\"<!--\"?> a */ b"))
        assertEquals(
            "<!DOCTYPE foo \"<!--\"> a &#42;/ b",
            rawSafe("<!DOCTYPE foo \"<!--\"> a */ b"),
        )
        assertEquals(
            "<script>var s = \"<!--\";</script> a &#42;/ b",
            rawSafe("<script>var s = \"<!--\";</script> a */ b"),
        )
        assertEquals(
            "<SCRIPT>var s = \"* /\";</SCRIPT> a &#42;/ b",
            rawSafe("<SCRIPT>var s = \"*/\";</SCRIPT> a */ b"),
        )
        assertEquals(
            "<STYLE>.a { content: \"<!--\"; }</STYLE> a &#42;/ b",
            rawSafe("<STYLE>.a { content: \"<!--\"; }</STYLE> a */ b"),
        )
        assertEquals("<script/> a &#42;/ b", rawSafe("<script/> a */ b"))
        assertEquals("<!----> a &#42;/ b", rawSafe("<!----> a */ b"))
        assertEquals(
            "<pre>a <b ' c <!-- * / --></pre>",
            rawSafe("<pre>a <b ' c <!-- */ --></pre>"),
        )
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

    @Test
    fun `handles standalone CR margins, nested ERROR tags, unbalanced code tags, and sparse plain text in nested MarkdownContent`() {
        // Nested `MarkdownContent` inside `JavadocContentList` verifies direct nested
        // `renderBlocks()` rendering under `writeWithJavadocMargin()` across `\r`, `\r\n`, and
        // `\n`.
        val context = createDocContext("")
        val nestedMarkdown =
            MarkdownContent(
                document =
                    Document().apply {
                        appendChild(HtmlBlock().apply { literal = "<div>a\rb\r\nc\r\rd\ne</div>" })
                    },
                expandedSource = "<div>a\rb\r\nc\r\rd\ne</div>",
            )
        val nestedListContent =
            paragraphContent(
                JavadocInlineTagNode(
                    JavadocInlineTag(
                        TagTypes.tagTypeOf("summary"),
                        null,
                        JavadocContentList(listOf(JavadocText("pre "), nestedMarkdown)),
                    ),
                    0..0,
                    null,
                )
            )
        val sw = StringWriter()
        PrintWriter(sw).use { writer ->
            MarkdownHtmlPrinter(writer, context).print(nestedListContent)
        }
        assertEquals("{@summary pre <div>a\r * b\r\n * c\r *\r * d\n * e</div>}", sw.toString())

        // Invalid `ERROR[...]` inside a rich inline tag escapes both `{` and `}` so neutralizing
        // `{@` never leaves a closing brace unmatched.
        val hiddenMap =
            mapOf("resolved.Secret" to ReferenceCheckResult.Hidden(isPublicOrProtected = true))
        assertEquals(
            "{@summary ERROR[hidden: Secret a &#123;@inheritDoc&#125; b] and ERROR[hidden: Secret##a&#123;b&#125;c label]}",
            parseAndPrint(
                """
                    /// {@summary {@link Secret a {@inheritDoc} b} and [label][Secret##a{b}c]}
                """,
                invalidReferences = hiddenMap,
            ),
        )

        // Unbalanced `{@code` inside a rich inline tag downgrades to `<code>`; balanced `{@code`
        // stays preserved.
        assertEquals(
            "{@summary <code>&#123;x</code>}",
            parseAndPrint(
                """
                    /// {@summary {@code {x
                """,
                expectedIssues =
                    """
                        1:5: unclosed inline '@summary' tag [UnclosedInlineTag]
                        1:15: unclosed inline '@code' tag [UnclosedInlineTag]
                    """,
            ),
        )
        assertEquals(
            "{@summary {@code {x}}}",
            parseAndPrint(
                """
                    /// {@summary {@code {x}}}
                """,
            ),
        )

        // `extractPlainText` omits leading, trailing, and double spaces around empty blocks, list
        // items, and table headers/cells.
        val sparseMarkdown =
            MarkdownContent(
                document =
                    Document().apply {
                        appendChild(ThematicBreak())
                        appendChild(Paragraph().apply { appendChild(Text("First")) })
                        appendChild(HtmlBlock().apply { literal = "<!-- ignored -->" })
                        appendChild(
                            BulletList().apply {
                                isTight = true
                                marker = "-"
                                appendChild(ListItem())
                                appendChild(
                                    ListItem().apply {
                                        appendChild(Paragraph().apply { appendChild(Text("Item")) })
                                    }
                                )
                                appendChild(ListItem())
                            }
                        )
                        appendChild(
                            GfmTableBlock(listOf(TableAlignment.NONE, TableAlignment.NONE)).apply {
                                appendChild(
                                    GfmTableRow().apply {
                                        appendChild(GfmTableCell(null))
                                        appendChild(GfmTableCell(null))
                                    }
                                )
                                appendChild(
                                    GfmTableRow().apply {
                                        appendChild(GfmTableCell(null))
                                        appendChild(
                                            GfmTableCell(null).apply { appendChild(Text("Cell")) }
                                        )
                                    }
                                )
                            }
                        )
                        appendChild(ThematicBreak())
                    },
                expandedSource = "",
            )
        val sparseTag =
            JavadocInlineTagNode(
                JavadocInlineTag(TagTypes.tagTypeOf("summary"), null, sparseMarkdown),
                0..0,
                null,
            )
        assertEquals(
            "First Item Cell",
            MarkdownHtmlPrinter.extractPlainText(Paragraph().apply { appendChild(sparseTag) }),
        )
    }
}
