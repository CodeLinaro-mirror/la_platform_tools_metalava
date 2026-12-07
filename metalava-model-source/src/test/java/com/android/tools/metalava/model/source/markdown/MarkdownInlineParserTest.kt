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

import kotlin.test.assertEquals
import kotlin.test.assertIs
import org.commonmark.node.BlockQuote
import org.commonmark.node.BulletList
import org.commonmark.node.Code
import org.commonmark.node.Emphasis
import org.commonmark.node.HardLineBreak
import org.commonmark.node.Heading
import org.commonmark.node.HtmlInline
import org.commonmark.node.Link
import org.commonmark.node.LinkReferenceDefinition
import org.commonmark.node.ListItem
import org.commonmark.node.Node
import org.commonmark.node.OrderedList
import org.commonmark.node.Paragraph
import org.commonmark.node.StrongEmphasis
import org.commonmark.node.Text
import org.junit.Test

class MarkdownInlineParserTest {
    private fun parseMarkdown(rawMarkdown: String): MarkdownContent {
        val raw = rawMarkdown.trimIndent()
        val norm = NormalizedMarkdownText.normalize(raw)
        val expanded =
            ExpandedMarkdown(
                text = norm.text,
                offsetMap = ExpandedOffsetMap.identity(0),
                flagStateSpans = emptyList(),
            )
        return CommonMarkParser.parseDocument(expandedMarkdown = expanded)
    }

    @Test
    fun `parses emphasis, strong emphasis, code spans, entities, escapes, and breaks`() {
        val doc =
            parseMarkdown(
                """
                    /// *em* **strong** foo_bar_baz `a *b*` &mdash; \*lit\*${"  "}
                    /// next\
                    /// hard
                """
            )
        val p = assertIs<Paragraph>(doc.document.childList().single())
        assertIs<Emphasis>(p.childList()[0])
        assertIs<StrongEmphasis>(p.childList()[2])

        // Intraword underscores do NOT create emphasis (CommonMark §6.2).
        val midText = assertIs<Text>(p.childList()[3])
        assertEquals(" foo_bar_baz ", midText.literal)
        val codeSpan = assertIs<Code>(p.childList()[4])
        assertEquals("a *b*", codeSpan.literal)
        val afterCode = assertIs<Text>(p.childList()[5])
        assertEquals(" \u2014 *lit*", afterCode.literal)
        assertIs<HardLineBreak>(p.childList()[6])
        assertEquals("next", assertIs<Text>(p.childList()[7]).literal)
        assertIs<HardLineBreak>(p.childList()[8])
        assertEquals("hard", assertIs<Text>(p.childList()[9]).literal)
    }

    @Test
    fun `parses autolinks and inline HTML`() {
        val doc =
            parseMarkdown(
                """
                    /// Visit <https://example.com> or <user@example.com> with <span class="x">hi</span>.
                """
            )
        val p = assertIs<Paragraph>(doc.document.childList().single())
        val links = p.childList().filterIsInstance<Link>()
        assertEquals(2, links.size)
        assertEquals("https://example.com", links[0].destination)
        assertEquals("mailto:user@example.com", links[1].destination)
        val htmls = p.childList().filterIsInstance<HtmlInline>()
        assertEquals(listOf("<span class=\"x\">", "</span>"), htmls.map { it.literal })
    }

    @Test
    fun `parses lowercase HTML declarations and CommonMark 0_30 HTML5 comments`() {
        val doc =
            parseMarkdown(
                """
                    /// A <!doctype html> B <!DOCTYPE html> C <!--> D <!---> E <!---->
                    /// F <!-- x -- y --> G <!-- z ---> H.
                """
            )
        val p = assertIs<Paragraph>(doc.document.childList().single())
        val htmls = p.childList().filterIsInstance<HtmlInline>()
        assertEquals(
            listOf(
                "<!doctype html>",
                "<!DOCTYPE html>",
                "<!-->",
                "<!--->",
                "<!---->",
                "<!-- x -- y -->",
                "<!-- z --->",
            ),
            htmls.map { it.literal },
        )

        val abruptDoc = parseMarkdown("/// x <!--> trailing -->")
        val abruptP = assertIs<Paragraph>(abruptDoc.document.childList().single())
        assertEquals("x ", assertIs<Text>(abruptP.childList()[0]).literal)
        assertEquals("<!-->", assertIs<HtmlInline>(abruptP.childList()[1]).literal)
        assertEquals(" trailing -->", assertIs<Text>(abruptP.childList()[2]).literal)

        val unclosedDoc = parseMarkdown("/// x <!-- - -> y")
        val unclosedP = assertIs<Paragraph>(unclosedDoc.document.childList().single())
        assertEquals(
            "x <!-- - -> y",
            assertIs<Text>(unclosedP.childList().single()).literal,
        )
    }

    @Test
    fun `expandedSourceRange reflects coalesced text siblings and empty spans`() {
        val doc = parseMarkdown("/// &mdash; \\*lit\\* tail")
        val p = assertIs<Paragraph>(doc.document.childList().single())
        val text = assertIs<Text>(p.childList().single())
        assertEquals("\u2014 *lit* tail", text.literal)
        val range = text.expandedSourceRange()
        assertEquals("&mdash; \\*lit\\* tail", doc.expandedSource.substring(range))

        val detached = Text("x")
        assertEquals(IntRange.EMPTY, detached.expandedSourceRange())
        detached.setExpandedSourceRange(2..5)
        assertEquals(2..5, detached.expandedSourceRange())
        detached.setExpandedSourceRange(IntRange.EMPTY)
        assertEquals(IntRange.EMPTY, detached.expandedSourceRange())
        detached.setExpandedSourceRange(-1..3)
        assertEquals(IntRange.EMPTY, detached.expandedSourceRange())
    }

    @Test
    fun `normalizeBlocks unlinks link reference definitions and translates block ranges`() {
        val doc =
            parseMarkdown(
                """
                    /// [top]: https://example.com/top
                    ///
                    /// # Title
                    ///
                    /// See [top].
                    ///
                    /// > [quoted]: https://example.com/q
                    /// >
                    /// > Use [quoted].
                    ///
                    /// - [item]: https://example.com/i
                    ///
                    ///   Read [item].
                    ///
                    /// 1. Ordered
                """
            )
        val blocks = doc.document.childList()
        assertEquals(5, blocks.size)
        val heading = assertIs<Heading>(blocks[0])
        assertEquals("# Title", doc.expandedSource.substring(heading.expandedSourceRange()))

        val topPara = assertIs<Paragraph>(blocks[1])
        assertEquals("See [top].", doc.expandedSource.substring(topPara.expandedSourceRange()))
        assertEquals(
            "https://example.com/top",
            topPara.childList().filterIsInstance<Link>().single().destination,
        )

        val quote = assertIs<BlockQuote>(blocks[2])
        assertEquals(
            emptyList(),
            quote.childList().filterIsInstance<LinkReferenceDefinition>(),
        )
        val quotePara = assertIs<Paragraph>(quote.childList().single())
        assertEquals(
            "https://example.com/q",
            quotePara.childList().filterIsInstance<Link>().single().destination,
        )
        assertEquals(
            "Use [quoted].",
            doc.expandedSource.substring(quotePara.expandedSourceRange()),
        )

        val bulletList = assertIs<BulletList>(blocks[3])
        val bulletItem = assertIs<ListItem>(bulletList.childList().single())
        assertEquals(
            emptyList(),
            bulletItem.childList().filterIsInstance<LinkReferenceDefinition>(),
        )
        val itemPara = assertIs<Paragraph>(bulletItem.childList().single())
        assertEquals(
            "https://example.com/i",
            itemPara.childList().filterIsInstance<Link>().single().destination,
        )
        assertEquals(
            "Read [item].",
            doc.expandedSource.substring(itemPara.expandedSourceRange()),
        )

        val orderedList = assertIs<OrderedList>(blocks[4])
        val orderedItem = assertIs<ListItem>(orderedList.childList().single())
        assertEquals(
            "1. Ordered",
            doc.expandedSource.substring(orderedItem.expandedSourceRange()),
        )
    }

    @Test
    fun `updates openersBottom when removing matched emphasis delimiters`() {
        val doc = parseMarkdown("/// _x *a**b**c* d**e")
        val p = assertIs<Paragraph>(doc.document.childList().single())
        assertEquals("_x ", assertIs<Text>(p.childList()[0]).literal)
        val em = assertIs<Emphasis>(p.childList()[1])
        assertEquals("a", assertIs<Text>(em.childList()[0]).literal)
        val strong = assertIs<StrongEmphasis>(em.childList()[1])
        assertEquals("b", assertIs<Text>(strong.childList().single()).literal)
        assertEquals("c", assertIs<Text>(em.childList()[2]).literal)
        assertEquals(" d**e", assertIs<Text>(p.childList()[2]).literal)
    }
}

/** Return the direct children of this [Node] in sibling order. */
internal fun Node.childList(): List<Node> = buildList { forEachChild { add(it) } }
