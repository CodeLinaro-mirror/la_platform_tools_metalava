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

import com.android.tools.metalava.model.source.doc.BaseDocCommentTest
import com.android.tools.metalava.model.source.doc.TestDocCommentContext
import java.io.PrintWriter
import java.io.StringWriter
import kotlin.test.assertEquals
import org.junit.Test

class MarkdownHtmlPrinterTest : BaseDocCommentTest() {
    private fun parseAndPrint(
        rawMarkdown: String,
        headingLevelOffset: Int = 1,
        expectedIssues: String = "",
    ): String {
        val raw = rawMarkdown.trimIndent()
        val norm = NormalizedMarkdownText.normalize(raw)
        val baseContext = createDocContext(raw)
        val context =
            TestDocCommentContext(
                reporter = baseContext.reporter,
                headingLevelOffset = headingLevelOffset,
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
}
