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
import com.android.tools.metalava.model.source.doc.JavadocContentPrinter
import com.android.tools.metalava.model.source.doc.MULTI_LINE_CHECKER
import com.android.tools.metalava.model.source.doc.TagTypes
import com.android.tools.metalava.model.source.doc.TestDocCommentContext
import com.android.tools.metalava.model.source.javadoc.ContainsInlineTagVisitor
import com.android.tools.metalava.model.source.javadoc.InvalidBlockUseVisitor
import com.android.tools.metalava.model.source.javadoc.JavadocContentVisitor
import com.android.tools.metalava.model.source.javadoc.TextContainsAnyVisitor
import com.android.tools.metalava.model.source.javadoc.TextEndsWithVisitor
import com.android.tools.metalava.model.source.javadoc.TextStartsWithVisitor
import com.android.tools.metalava.model.source.javadoc.asPlainText
import com.android.tools.metalava.model.source.javadoc.extractTagDataForTagType
import java.io.PrintWriter
import java.io.StringWriter
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import org.junit.Test

/** Unit tests for [JavadocContentVisitor] implementations on [MarkdownContent]. */
class MarkdownVisitorsTest : BaseDocCommentTest() {
    private fun parseMarkdown(
        rawMarkdown: String,
        headingLevelOffset: Int = 1,
    ): Pair<MarkdownContent, TestDocCommentContext> {
        val raw = rawMarkdown.trimIndent()
        val norm = NormalizedMarkdownText.normalize(raw)
        val baseContext = createDocContext(raw)
        val context =
            TestDocCommentContext(
                reporter = baseContext.reporter,
                headingLevelOffset = headingLevelOffset,
            )
        val normReporter = norm.wrapReporter(context.reporter)
        val content =
            CommonMarkParser.parseDocument(
                expandedMarkdown = ExpandedMarkdown.identity(norm.text, baseNormalizedOffset = 0),
                context = context,
                expandedReporter = normReporter,
            )
        return content to context
    }

    @Test
    fun `PlainTextExtractor extracts prose while ignoring code, links, and inline tags`() {
        val (doc, _) =
            parseMarkdown(
                """
                    /// Returns *non-empty* value or `null`, see [Foo#bar(int)] and {@inheritDoc}.
                    ///
                    /// ```java
                    /// // ignored code block
                    /// ```
                """
            )
        assertEquals("Returns non-empty value or , see  and .", doc.asPlainText())

        // Headings, lists, and tables contribute readable text without code literals.
        val (structured, _) =
            parseMarkdown(
                """
                    /// # Title
                    ///
                    /// - first `code`
                    /// - second
                """
            )
        assertEquals("Title\nfirst \nsecond", structured.asPlainText())

        val (sparseTable, _) =
            parseMarkdown(
                """
                    /// | A | | B |
                    /// | --- | --- | --- |
                """
            )
        assertEquals("A B", sparseTable.asPlainText())
    }

    @Test
    fun `TextContainsAnyVisitor and MULTI_LINE_CHECKER inspect prose, code, refs, and titles`() {
        val (doc, _) =
            parseMarkdown(
                """
                    /// Returns *value* or `null`, see [Foo#bar(int)].
                """
            )
        assertTrue(doc.accept(TextContainsAnyVisitor { "value" in it }))
        assertTrue(doc.accept(TextContainsAnyVisitor { "null" in it }))
        assertTrue(doc.accept(TextContainsAnyVisitor { "Foo#bar" in it }))
        assertFalse(doc.accept(TextContainsAnyVisitor { "missing" in it }))

        // MULTI_LINE_CHECKER detects multi-line link and image titles.
        val (singleLineTitle, _) = parseMarkdown("""/// [x](https://example.com "single line")""")
        assertFalse(singleLineTitle.accept(MULTI_LINE_CHECKER))

        val (multiLineTitle, _) =
            parseMarkdown(
                """
                    /// [x](https://example.com "line1
                    /// line2")
                """
            )
        assertTrue(multiLineTitle.accept(MULTI_LINE_CHECKER))

        val (multiLineImageTitle, _) =
            parseMarkdown(
                """
                    /// ![alt](https://example.com/a.png "line1
                    /// line2")
                """
            )
        assertTrue(multiLineImageTitle.accept(MULTI_LINE_CHECKER))

        val (twoParagraphs, _) = parseMarkdown("/// First.\n///\n/// Second.")
        assertTrue(twoParagraphs.accept(MULTI_LINE_CHECKER))
        val (bulletList, _) = parseMarkdown("/// - item")
        assertTrue(bulletList.accept(MULTI_LINE_CHECKER))
        val (blockQuote, _) = parseMarkdown("/// > quote")
        assertTrue(blockQuote.accept(MULTI_LINE_CHECKER))
        val (table, _) = parseMarkdown("/// | A |\n/// | --- |")
        assertTrue(table.accept(MULTI_LINE_CHECKER))
    }

    @Test
    fun `TextStartsWithVisitor and TextEndsWithVisitor handle paragraphs, refs, and multi-block docs`() {
        val (para, _) = parseMarkdown("/// Returns the value.")
        assertTrue(para.accept(TextStartsWithVisitor { it.startsWith("Returns") }))
        assertFalse(para.accept(TextStartsWithVisitor { it.startsWith("Other") }))
        assertTrue(para.accept(TextEndsWithVisitor { it.endsWith(".") }))

        // Labeled code reference link ending in `.` satisfies TextEndsWithVisitor.
        val (labeledDot, _) = parseMarkdown("/// See [the *docs.*][Foo]")
        assertTrue(labeledDot.accept(TextEndsWithVisitor { it.endsWith(".") }))

        val (unlabeledRef, _) = parseMarkdown("/// See [Foo]")
        assertFalse(unlabeledRef.accept(TextEndsWithVisitor { it.endsWith(".") }))

        // Multi-block documents do not report a single-paragraph trailing match.
        val (multiBlock, _) =
            parseMarkdown(
                """
                    /// First.
                    ///
                    /// Second.
                """
            )
        assertFalse(multiBlock.accept(TextEndsWithVisitor { it.endsWith(".") }))
    }

    @Test
    fun `ContainsInlineTagVisitor and InvalidBlockUseVisitor exempt code spans and code blocks`() {
        val (safeDoc, _) =
            parseMarkdown(
                """
                    /// Mentions `@hide` in code and {@inheritDoc} in prose.
                    ///
                    /// ```java
                    /// // @hide inside code block
                    /// // {@inheritDoc} inside code block
                    /// ```
                """
            )
        assertTrue(safeDoc.accept(ContainsInlineTagVisitor("inheritDoc")))
        val (nestedTagDoc, _) = parseMarkdown("/// {@summary {@inheritDoc}}")
        assertTrue(nestedTagDoc.accept(ContainsInlineTagVisitor("inheritDoc")))
        assertFalse(safeDoc.accept(ContainsInlineTagVisitor("code")))
        assertFalse(safeDoc.accept(InvalidBlockUseVisitor.INSTANCE))

        // Counterfactual: `@hide` in prose is flagged.
        val (badProse, _) = parseMarkdown("/// Do not write @hide here.")
        assertTrue(badProse.accept(InvalidBlockUseVisitor.INSTANCE))

        // Counterfactual: `{@inheritDoc}` only inside code is not detected.
        val (codeOnly, _) =
            parseMarkdown(
                """
                    /// Use `{@inheritDoc}` here.
                    ///
                    /// ```
                    /// {@inheritDoc}
                    /// ```
                """
            )
        assertFalse(codeOnly.accept(ContainsInlineTagVisitor("inheritDoc")))
    }

    @Test
    fun `TagDataExtractor passes MarkdownContent through unchanged`() {
        val (doc, ctx) = parseMarkdown("/// Parameter description.")
        val result = doc.extractTagDataForTagType(ctx, TagTypes.PARAM, ctx.reporter)
        assertNull(result.tagData)
        assertSame(doc, result.remainder)
    }

    @Test
    fun `JavadocContentPrinter delegates MarkdownContent to MarkdownHtmlPrinter`() {
        val (doc, ctx) =
            parseMarkdown(
                """
                    /// # Overview
                    ///
                    /// Uses *markdown* and [Foo].
                """,
                headingLevelOffset = 3,
            )
        val sw = StringWriter()
        PrintWriter(sw).use { writer -> JavadocContentPrinter(writer, ctx).print(doc) }
        assertEquals(
            """
                <h4 id="overview">Overview</h4>
                 * <p>Uses <em>markdown</em> and {@link resolved.Foo Foo}.</p>
            """
                .trimIndent(),
            sw.toString(),
        )
    }
}
