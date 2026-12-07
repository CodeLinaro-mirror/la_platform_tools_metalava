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
import com.android.tools.metalava.model.source.doc.BaseDocCommentTest
import com.android.tools.metalava.model.source.doc.TestDocCommentContext
import com.android.tools.metalava.model.source.javadoc.FlagStateSpan
import com.android.tools.metalava.model.source.javadoc.JavadocText
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.commonmark.node.BlockQuote
import org.commonmark.node.BulletList
import org.commonmark.node.Code
import org.commonmark.node.Heading
import org.commonmark.node.HtmlBlock
import org.commonmark.node.HtmlInline
import org.commonmark.node.Image
import org.commonmark.node.Link
import org.commonmark.node.OrderedList
import org.commonmark.node.Paragraph
import org.commonmark.node.Text
import org.junit.Test

/**
 * Capability, contract, and version-skew regression tests for Metalava's `org.commonmark`
 * integration ([CommonMarkParser] and [GfmTableBlockParser]).
 */
class CommonMarkCapabilitiesTest : BaseDocCommentTest() {
    /** Normalize a raw `///` comment and parse via [CommonMarkParser]. */
    private fun parseMarkdown(
        rawComment: String,
        expectedIssues: String = "",
    ): Pair<MarkdownContent, TestDocCommentContext> {
        val raw = rawComment.trimIndent()
        val context = createDocContext(raw)
        val normalized = NormalizedMarkdownText.normalize(raw)
        val normReporter = normalized.wrapReporter(context.reporter)
        val expanded =
            ExpandedMarkdown(
                text = normalized.text,
                offsetMap = ExpandedOffsetMap.identity(0),
                flagStateSpans = emptyList(),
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

    @Test
    fun `does not mask blank lines across intervening GFM pipe tables`() {
        val (directDoc, _) =
            parseMarkdown(
                """
                    /// {@code
                    /// | A |
                    /// | - |
                    /// | x |
                    ///
                    /// after}
                """,
                expectedIssues = "1:5: unclosed inline '@code' tag [UnclosedInlineTag]",
            )
        val directChildren = directDoc.document.childList()
        assertEquals(3, directChildren.size)
        assertIs<Paragraph>(directChildren[0])
        val directTable = assertIs<GfmTableBlock>(directChildren[1])
        assertEquals(1, directTable.bodyRowCells().size)
        assertEquals(
            "after}",
            assertIs<Text>(assertIs<Paragraph>(directChildren[2]).childList().single()).literal,
        )

        val (afterBlankDoc, _) =
            parseMarkdown(
                """
                    /// {@code
                    /// foo
                    ///
                    /// | A |
                    /// | - |
                    /// | x |
                    ///
                    /// after}
                """,
                expectedIssues = "1:5: unclosed inline '@code' tag [UnclosedInlineTag]",
            )
        val afterBlankChildren = afterBlankDoc.document.childList()
        assertEquals(3, afterBlankChildren.size)
        assertEquals(1, assertIs<GfmTableBlock>(afterBlankChildren[1]).bodyRowCells().size)
        assertEquals(
            "after}",
            assertIs<Text>(assertIs<Paragraph>(afterBlankChildren[2]).childList().single()).literal,
        )
    }

    @Test
    fun `does not mask blank lines across intervening Setext heading underlines`() {
        val (doc, _) =
            parseMarkdown(
                """
                    /// {@code
                    /// foo
                    ///
                    /// bar
                    /// =
                    ///
                    /// baz}
                """,
                expectedIssues = "1:5: unclosed inline '@code' tag [UnclosedInlineTag]",
            )
        val children = doc.document.childList()
        assertEquals(3, children.size)
        assertIs<Paragraph>(children[0])
        assertIs<Heading>(children[1])
        assertEquals(
            "baz}",
            assertIs<Text>(assertIs<Paragraph>(children[2]).childList().single()).literal,
        )

        val (immediateDoc, _) =
            parseMarkdown(
                """
                    /// {@code
                    ///
                    /// =
                    ///
                    /// baz}
                """,
                expectedIssues = "1:5: unclosed inline '@code' tag [UnclosedInlineTag]",
            )
        val immediateChildren = immediateDoc.document.childList()
        assertEquals(3, immediateChildren.size)
        assertEquals(
            "baz}",
            assertIs<Text>(assertIs<Paragraph>(immediateChildren[2]).childList().single()).literal,
        )
    }

    @Test
    fun `masks back-to-back multi-line inline tags sharing a line`() {
        val (doc, _) =
            parseMarkdown(
                """
                    /// {@code
                    ///
                    /// a} {@code
                    ///
                    /// b}
                """
            )
        val p = assertIs<Paragraph>(doc.document.childList().single())
        val tags = p.childList().filterIsInstance<JavadocInlineTagNode>()
        assertEquals(2, tags.size)
        assertEquals("\n\na", assertIs<JavadocText>(tags[0].inlineTag.content).contents)
        assertEquals("\n\nb", assertIs<JavadocText>(tags[1].inlineTag.content).contents)
    }

    @Test
    fun `masks blank lines inside same-line nested list items`() {
        for (input in
            listOf(
                """
                    /// 1. - > {@code
                    ///      >
                    ///      > foo}
                """,
                """
                    /// - 1000. > {@code
                    ///         >
                    ///         > foo}
                """,
            )) {
            val (doc, _) = parseMarkdown(input)
            val outerList = doc.document.childList().single()
            val outerItem = outerList.childList().single()
            val innerList = outerItem.childList().single()
            val innerItem = innerList.childList().single()
            val quote = assertIs<BlockQuote>(innerItem.childList().single())
            val para = assertIs<Paragraph>(quote.childList().single())
            val tag = assertIs<JavadocInlineTagNode>(para.childList().single())
            assertEquals("\n\nfoo", assertIs<JavadocText>(tag.inlineTag.content).contents)
        }
    }

    @Test
    fun `does not tighten loose list when exiting container to non-interrupting marker`() {
        val (orderedDoc, _) =
            parseMarkdown(
                """
                    /// 1. {@code
                    ///
                    /// 2. bar}
                """,
                expectedIssues = "1:8: unclosed inline '@code' tag [UnclosedInlineTag]",
            )
        val orderedList = assertIs<OrderedList>(orderedDoc.document.childList().single())
        assertFalse(orderedList.isTight)
        val firstTag =
            assertIs<JavadocInlineTagNode>(
                assertIs<Paragraph>(orderedList.childList()[0].childList().single())
                    .childList()
                    .single()
            )
        assertNull(firstTag.inlineTag.content)

        val (bulletDoc, _) =
            parseMarkdown(
                """
                    /// - {@code
                    ///
                    /// -
                    ///   bar}
                """,
                expectedIssues = "1:7: unclosed inline '@code' tag [UnclosedInlineTag]",
            )
        assertFalse(assertIs<BulletList>(bulletDoc.document.childList().single()).isTight)
    }

    @Test
    fun `preserves table escaped-pipe diagnostics and flag spans with masked blank lines`() {
        val (doc, _) =
            parseMarkdown(
                """
                    /// {@code
                    ///
                    /// x}
                    ///
                    /// | Col |
                    /// | --- |
                    /// | a \| b [Foo##frag] |
                """,
                expectedIssues =
                    "7:15: Malformed reference `Foo##frag`, URI fragment reference requires a label [MalformedDocReference]",
            )
        assertEquals(2, doc.document.childList().size)

        val flagA = FlagState.additionFlag("Flags.A", ApiFlagAction.KEEP)
        val text = "{@code\na\n\nb}"
        val ctx = createDocContext(text, flagActions = mapOf("Flags.A" to ApiFlagAction.KEEP))
        val flagDoc =
            CommonMarkParser.parseDocument(
                expandedMarkdown =
                    ExpandedMarkdown(
                        text = text,
                        flagStateSpans = listOf(FlagStateSpan(0, text.length, flagA)),
                        offsetMap = ExpandedOffsetMap.identity(0),
                    ),
                context = ctx,
                expandedReporter = ctx.reporter,
            )
        assertJavadocParserIssues("")
        val tag =
            assertIs<JavadocInlineTagNode>(
                assertIs<Paragraph>(flagDoc.document.childList().single()).childList().single()
            )
        val content = assertIs<JavadocText>(tag.inlineTag.content)
        assertEquals("\na\n\nb", content.contents)
        assertEquals(flagA, content.flagStateForRange(0, content.contents.length))
    }

    @Test
    fun `GfmTableBlockParser rejects column mismatch and stops on blockquote boundary`() {
        val (mismatchDoc, _) =
            parseMarkdown(
                """
                    /// | A | B |
                    /// | --- |
                """
            )
        assertIs<Paragraph>(mismatchDoc.document.childList().single())

        val (quoteTableDoc, _) =
            parseMarkdown(
                """
                    /// > | A |
                    /// > | --- |
                    /// > | 1 |
                    /// outside
                """
            )
        assertEquals(2, quoteTableDoc.document.childList().size)
        val quote = assertIs<BlockQuote>(quoteTableDoc.document.childList()[0])
        val table = assertIs<GfmTableBlock>(quote.childList().single())
        assertEquals(1, table.bodyRowCells().size)
        val outside = assertIs<Paragraph>(quoteTableDoc.document.childList()[1])
        assertEquals("outside", assertIs<Text>(outside.childList().single()).literal)
    }

    @Test
    fun `preserves blank lines inside multi-line Javadoc inline tags across paragraphs, quotes, and lists`() {
        val (topDoc, _) =
            parseMarkdown(
                """
                    /// Example {@code
                    /// int a = 1;
                    ///
                    ///     @Override
                    ///     void foo() {}
                    /// } end.
                    ///
                    /// Second paragraph.
                """
            )
        assertEquals(2, topDoc.document.childList().size)
        val p1 = assertIs<Paragraph>(topDoc.document.childList()[0])
        assertEquals(3, p1.childList().size)
        val codeTag = assertIs<JavadocInlineTagNode>(p1.childList()[1])
        assertEquals("code", codeTag.inlineTag.tagType.name)
        assertEquals(
            "\nint a = 1;\n\n@Override\nvoid foo() {}\n",
            assertIs<JavadocText>(codeTag.inlineTag.content).contents,
        )
        assertEquals(
            "{@code\nint a = 1;\n\n    @Override\n    void foo() {}\n}",
            topDoc.expandedSource.substring(codeTag.expandedSourceRange()),
        )
        val p2 = assertIs<Paragraph>(topDoc.document.childList()[1])
        assertEquals(
            "Second paragraph.",
            assertIs<Text>(p2.childList().single()).literal,
        )

        val (quoteDoc, _) =
            parseMarkdown(
                """
                    /// > {@code
                    /// >
                    /// > foo}
                """
            )
        val quote = assertIs<BlockQuote>(quoteDoc.document.childList().single())
        val quotePara = assertIs<Paragraph>(quote.childList().single())
        val quoteTag = assertIs<JavadocInlineTagNode>(quotePara.childList().single())
        assertEquals("\n\nfoo", assertIs<JavadocText>(quoteTag.inlineTag.content).contents)
        assertEquals(
            "{@code\n>\n> foo}",
            quoteDoc.expandedSource.substring(quoteTag.expandedSourceRange())
        )

        val (listDoc, _) =
            parseMarkdown(
                """
                    /// - {@code
                    ///${"     "}
                    ///   foo}
                    /// - bar
                """
            )
        val list = assertIs<BulletList>(listDoc.document.childList().single())
        assertTrue(list.isTight)
        assertEquals(2, list.childList().size)
        val listPara = assertIs<Paragraph>(list.childList()[0].childList().single())
        val listTag = assertIs<JavadocInlineTagNode>(listPara.childList().single())
        assertEquals("\n\nfoo", assertIs<JavadocText>(listTag.inlineTag.content).contents)

        val (unclosedListDoc, _) =
            parseMarkdown(
                """
                    /// - {@code
                    ///
                    /// - bar }
                """,
                expectedIssues =
                    """
                        1:7: unclosed inline '@code' tag [UnclosedInlineTag]
                    """,
            )
        val unclosedList = assertIs<BulletList>(unclosedListDoc.document.childList().single())
        assertFalse(unclosedList.isTight)
        assertEquals(2, unclosedList.childList().size)

        val (peeledDefDoc, _) =
            parseMarkdown(
                """
                    /// [a]: /url "{@code"
                    ///
                    /// # Heading }
                """
            )
        val heading = assertIs<Heading>(peeledDefDoc.document.childList().single())
        assertEquals(1, heading.level)
        assertEquals("Heading }", assertIs<Text>(heading.childList().single()).literal)

        val (codeSpanDoc, _) =
            parseMarkdown(
                """
                    /// `see {@code
                    /// example`
                    ///
                    /// Second }
                """
            )
        assertEquals(2, codeSpanDoc.document.childList().size)
        val cp1 = assertIs<Paragraph>(codeSpanDoc.document.childList()[0])
        assertEquals(
            "see {@code example",
            assertIs<Code>(cp1.childList().single()).literal,
        )

        val (rawBraceDoc, _) =
            parseMarkdown(
                """
                    /// {@code \}
                    ///
                    /// Second }
                """
            )
        assertEquals(2, rawBraceDoc.document.childList().size)

        val (puaDoc, _) =
            parseMarkdown(
                """
                    /// Literal ${"\uE000"} and {@code
                    /// a
                    ///
                    /// ${"\uE000"} b}
                """
            )
        val puaPara = assertIs<Paragraph>(puaDoc.document.childList().single())
        assertEquals(
            "Literal \uE000 and ",
            assertIs<Text>(puaPara.childList()[0]).literal,
        )
        val puaTag = assertIs<JavadocInlineTagNode>(puaPara.childList()[1])
        assertEquals("\na\n\n\uE000 b", assertIs<JavadocText>(puaTag.inlineTag.content).contents)

        val (tabQuoteDoc, _) =
            parseMarkdown(
                """
                    /// > > `see
                    /// > > {@code
                    /// >  ${"\t"}>
                    /// > > `}
                """
            )
        val outerBq = assertIs<BlockQuote>(tabQuoteDoc.document.childList().single())
        val innerBq = assertIs<BlockQuote>(outerBq.childList().single())
        val innerPara = assertIs<Paragraph>(innerBq.childList().single())
        val innerCode = assertIs<Code>(innerPara.childList()[0])
        assertFalse('\uE000' in innerCode.literal)
        assertEquals("see {@code  ", innerCode.literal)

        // Synthetic blank-line sentinels are also stripped from inline HTML comments/attributes
        // and from inline, image, and reference-definition link titles.
        val (commentDoc, _) = parseMarkdown("/// x <!-- {@code\n///\n/// bar} -->")
        val htmlComment =
            assertIs<HtmlInline>(
                assertIs<Paragraph>(commentDoc.document.childList().single()).childList()[1]
            )
        assertEquals("<!-- {@code\n\nbar} -->", htmlComment.literal)

        val (attrDoc, _) = parseMarkdown("/// x <span title=\"{@code\n///\n/// bar}\">hi</span>")
        val htmlOpen =
            assertIs<HtmlInline>(
                assertIs<Paragraph>(attrDoc.document.childList().single()).childList()[1]
            )
        assertEquals("<span title=\"{@code\n\nbar}\">", htmlOpen.literal)

        val (linkDoc, _) = parseMarkdown("/// x [a](https://example.com \"{@code\n///\n/// bar}\")")
        val link =
            assertIs<Link>(
                assertIs<Paragraph>(linkDoc.document.childList().single()).childList()[1]
            )
        assertEquals("{@code\n\nbar}", link.title)

        val (imageDoc, _) =
            parseMarkdown("/// x ![a](https://example.com \"{@code\n///\n/// bar}\")")
        val image =
            assertIs<Image>(
                assertIs<Paragraph>(imageDoc.document.childList().single()).childList()[1]
            )
        assertEquals("{@code\n\nbar}", image.title)

        val (refLinkDoc, _) =
            parseMarkdown(
                """
                    /// [a][ref]
                    ///
                    /// [ref]: https://example.com "{@code
                    ///
                    /// bar}"
                """
            )
        val refLink =
            assertIs<Link>(
                assertIs<Paragraph>(refLinkDoc.document.childList().single()).childList().single()
            )
        assertEquals("{@code\n\nbar}", refLink.title)

        // Counterfactual: an explicit HTML numeric character reference `&#xE000;` on an unrelated
        // link stays intact even when another blank line in the same comment is masked.
        val (entityTitleDoc, _) =
            parseMarkdown(
                """
                    /// [a](https://example.com "&#xE000;") and {@code
                    /// x
                    ///
                    /// y}
                """
            )
        val entityLink =
            assertIs<Link>(
                assertIs<Paragraph>(entityTitleDoc.document.childList().single())
                    .childList()
                    .first()
            )
        assertEquals("\uE000", entityLink.title)

        // List items indented by 1-3 leading spaces preserve their full relative content indent
        // when matching nested blockquote continuation lines across a blank line inside `{@code}`.
        for (input in
            listOf(
                "/// a\n///\n///   10. > {@code\n///       >\n///       > bar}",
                "/// a\n///\n///    -  > {@code\n///       >\n///       > bar}",
            )) {
            val (indentedDoc, _) = parseMarkdown(input)
            val listBlocks = indentedDoc.document.childList()
            assertEquals(2, listBlocks.size, "input=$input")
            val item = listBlocks[1].childList().single()
            val quote = assertIs<BlockQuote>(item.childList().single())
            val para = assertIs<Paragraph>(quote.childList().single())
            val tag = assertIs<JavadocInlineTagNode>(para.childList().single())
            assertEquals("\n\nbar", assertIs<JavadocText>(tag.inlineTag.content).contents)
        }
        val (nestedIndentedDoc, _) =
            parseMarkdown("/// > a\n/// >\n/// >   10. > {@code\n/// >       >\n/// >       > bar}")
        val outerQuote = assertIs<BlockQuote>(nestedIndentedDoc.document.childList().single())
        val nestedItem = outerQuote.childList()[1].childList().single()
        val innerQuote = assertIs<BlockQuote>(nestedItem.childList().single())
        val nestedTag =
            assertIs<JavadocInlineTagNode>(
                assertIs<Paragraph>(innerQuote.childList().single()).childList().single()
            )
        assertEquals("\n\nbar", assertIs<JavadocText>(nestedTag.inlineTag.content).contents)
    }

    @Test
    fun `handles backslash-escaped inline tag starts and Type 6 EOL HTML blocks in GfmTableBlockParser`() {
        val (escapedDoc, _) =
            parseMarkdown(
                """
                    /// | Col1 | Col2 |
                    /// | --- | --- |
                    /// | \{@code x | y} |
                """
            )
        val escapedTable = assertIs<GfmTableBlock>(escapedDoc.document.childList().single())
        assertEquals(1, escapedTable.bodyRowCells().size)
        assertEquals(
            "{@code x",
            assertIs<Text>(escapedTable.bodyRowCells()[0][0].childList().single()).literal,
        )
        assertEquals(
            "y}",
            assertIs<Text>(escapedTable.bodyRowCells()[0][1].childList().single()).literal,
        )

        val (eolHtmlDoc, _) =
            parseMarkdown(
                """
                    /// | A |
                    /// | - |
                    /// | 1 |
                    /// <p
                """
            )
        assertEquals(2, eolHtmlDoc.document.childList().size)
        val interruptedTable = assertIs<GfmTableBlock>(eolHtmlDoc.document.childList()[0])
        assertEquals(1, interruptedTable.bodyRowCells().size)
        val htmlBlock = assertIs<HtmlBlock>(eolHtmlDoc.document.childList()[1])
        assertEquals("<p", htmlBlock.literal)
    }
}
