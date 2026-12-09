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
import com.android.tools.metalava.model.source.doc.LabeledRefTagType
import com.android.tools.metalava.model.source.doc.TestDocCommentContext
import com.android.tools.metalava.model.source.javadoc.FlagStateSpan
import com.android.tools.metalava.model.source.javadoc.JavadocText
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.commonmark.node.BlockQuote
import org.commonmark.node.BulletList
import org.commonmark.node.Code
import org.commonmark.node.Document
import org.commonmark.node.Emphasis
import org.commonmark.node.HardLineBreak
import org.commonmark.node.Heading
import org.commonmark.node.HtmlInline
import org.commonmark.node.Image
import org.commonmark.node.Link
import org.commonmark.node.LinkReferenceDefinition
import org.commonmark.node.ListItem
import org.commonmark.node.Node
import org.commonmark.node.OrderedList
import org.commonmark.node.Paragraph
import org.commonmark.node.SoftLineBreak
import org.commonmark.node.StrongEmphasis
import org.commonmark.node.Text
import org.junit.Test

class MarkdownInlineParserTest : BaseDocCommentTest() {
    private fun parseMarkdown(
        rawMarkdown: String,
        flagActions: Map<String, ApiFlagAction> = emptyMap(),
        flagStateSpans: List<FlagStateSpan> = emptyList(),
        expectedIssues: String = "",
    ): Pair<MarkdownContent, TestDocCommentContext> {
        val raw = rawMarkdown.trimIndent()
        val norm = NormalizedMarkdownText.normalize(raw)
        val context = createDocContext(raw, flagActions = flagActions)
        val normReporter = norm.wrapReporter(context.reporter)
        val expanded =
            ExpandedMarkdown(
                text = norm.text,
                offsetMap = ExpandedOffsetMap.identity(0),
                flagStateSpans = flagStateSpans,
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
    fun `parses emphasis, strong emphasis, code spans, entities, escapes, and breaks`() {
        val (doc, _) =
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
    fun `parses JEP 467 shortcut, collapsed, and full code reference links with array escapes`() {
        val (doc, ctx) =
            parseMarkdown(
                """
                    /// See [Foo], [Bar][], [a *baz*][Baz], and [String#copyValueOf(char\[\])].
                """
            )
        val p = assertIs<Paragraph>(doc.document.childList().single())
        val refs = p.childList().filterIsInstance<CodeReferenceNode>()
        assertEquals(4, refs.size)

        assertEquals(ReferenceLinkForm.SHORTCUT, refs[0].form)
        assertEquals("resolved.Foo", refs[0].tagData.formatTargetReference(null))
        assertNull(refs[0].firstChild)

        assertEquals(ReferenceLinkForm.COLLAPSED, refs[1].form)
        assertEquals("resolved.Bar", refs[1].tagData.formatTargetReference(null))
        assertNull(refs[1].firstChild)

        assertEquals(ReferenceLinkForm.FULL, refs[2].form)
        assertEquals("resolved.Baz", refs[2].tagData.formatTargetReference(null))
        assertEquals(2, refs[2].childList().size)
        assertIs<Emphasis>(refs[2].childList()[1])

        assertEquals(ReferenceLinkForm.SHORTCUT, refs[3].form)
        assertEquals("String#copyValueOf(char[])", refs[3].tagData.effectiveSourceReference)

        assertEquals(
            listOf(
                "resolved.Foo" to FlagState.NONE,
                "resolved.Bar" to FlagState.NONE,
                "resolved.Baz" to FlagState.NONE,
            ),
            ctx.checkedReferences.take(3),
        )
    }

    @Test
    fun `explicit CommonMark link definitions win over Java references and images are excluded`() {
        val (doc, ctx) =
            parseMarkdown(
                """
                    /// [Foo] and ![alt][Bar] and [Baz](https://example.com) and [0, 1].
                    ///
                    /// [Foo]: https://custom.example "Custom"
                    /// [Bar]: https://img.example/a.png
                """
            )
        val p = assertIs<Paragraph>(doc.document.childList().single())
        val linkFoo = assertIs<Link>(p.childList()[0])
        assertEquals("https://custom.example", linkFoo.destination)
        assertEquals("Custom", linkFoo.title)

        val imgBar = assertIs<Image>(p.childList()[2])
        assertEquals("https://img.example/a.png", imgBar.destination)

        val linkBaz = assertIs<Link>(p.childList()[4])
        assertEquals("https://example.com", linkBaz.destination)

        // `[0, 1]` falls back silently to literal text without diagnostics.
        assertEquals(" and [0, 1].", assertIs<Text>(p.childList()[5]).literal)
        assertEquals(emptyList(), ctx.checkedReferences)
    }

    @Test
    fun `propagates FlagStateSpans to JEP 467 links and native {@link} tags`() {
        val expectedFlagState = FlagState.additionFlag("Flags.NEW", ApiFlagAction.KEEP)
        val body = "See [NewClass] and {@link OtherClass}."
        val (doc, ctx) =
            parseMarkdown(
                "/// $body",
                flagActions = mapOf("Flags.NEW" to ApiFlagAction.KEEP),
                flagStateSpans = listOf(FlagStateSpan(0, body.length, expectedFlagState)),
            )
        assertEquals(
            listOf(
                "resolved.NewClass" to expectedFlagState,
                "resolved.OtherClass" to expectedFlagState,
            ),
            ctx.checkedReferences,
        )
        val p = assertIs<Paragraph>(doc.document.childList().single())
        assertEquals(1, p.childList().filterIsInstance<CodeReferenceNode>().size)
        assertEquals(1, p.childList().filterIsInstance<JavadocInlineTagNode>().size)
    }

    @Test
    fun `reports unclosed inline tags and missing URI fragment label at exact raw line and column`() {
        parseMarkdown(
            """
                /// See [Foo##section] and {@code unclosed
            """,
            expectedIssues =
                """
                    1:10: Malformed reference `Foo##section`, URI fragment reference requires a label [MalformedDocReference]
                    1:28: unclosed inline '@code' tag [UnclosedInlineTag]
                """,
        )
    }

    @Test
    fun `parses autolinks and inline HTML`() {
        val (doc, _) =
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

    // -------------------------------------------------------------------------
    // Regression tests for CommonMark and {@tag} inline parsing
    // -------------------------------------------------------------------------

    @Test
    fun `projects FlagStateSpans across non-contiguous blockquote buffers for inline tags`() {
        val flagB = FlagState.additionFlag("Flags.B", ApiFlagAction.KEEP)
        val normQuote = "> {@link\n> NewClass}"
        val refStart = normQuote.indexOf("NewClass")
        val (doc, ctx) =
            parseMarkdown(
                """
                    /// > {@link
                    /// > NewClass}
                """,
                flagActions = mapOf("Flags.B" to ApiFlagAction.KEEP),
                flagStateSpans =
                    listOf(FlagStateSpan(refStart, refStart + "NewClass".length, flagB)),
            )
        assertEquals(listOf("resolved.NewClass" to flagB), ctx.checkedReferences)
        val quote = assertIs<BlockQuote>(doc.document.childList().single())
        val para = assertIs<Paragraph>(quote.childList().single())
        val tag = assertIs<JavadocInlineTagNode>(para.childList().single())
        assertEquals(
            "NewClass",
            doc.expandedSource.substring(assertNotNull(tag.referenceSourceRange))
        )

        // Adjacent equal flag states separated by a stripped `> ` prefix coalesce into one span.
        val multiText = "> {@link Foo#bar(\n> int)}"
        val multiCtx =
            createDocContext(multiText, flagActions = mapOf("Flags.B" to ApiFlagAction.KEEP))
        val multiDoc =
            CommonMarkParser.parseDocument(
                expandedMarkdown =
                    ExpandedMarkdown(
                        text = multiText,
                        flagStateSpans =
                            listOf(FlagStateSpan(2, 18, flagB), FlagStateSpan(20, 25, flagB)),
                        offsetMap = ExpandedOffsetMap.identity(0),
                    ),
                context = multiCtx,
                expandedReporter = multiCtx.reporter,
            )
        assertJavadocParserIssues("")
        assertEquals(listOf("resolved.Foo" to flagB), multiCtx.checkedReferences)
        val multiQuote = assertIs<BlockQuote>(multiDoc.document.childList().single())
        val multiPara = assertIs<Paragraph>(multiQuote.childList().single())
        val multiTag = assertIs<JavadocInlineTagNode>(multiPara.childList().single())
        assertEquals(
            "Foo#bar(\n> int)",
            multiText.substring(assertNotNull(multiTag.referenceSourceRange)),
        )

        // Rich inline tag bodySpans are also projected into 0-based `bodyText` coordinates.
        val richText = "> {@summary\n> hi}"
        val richCtx =
            createDocContext(richText, flagActions = mapOf("Flags.B" to ApiFlagAction.KEEP))
        val richDoc =
            CommonMarkParser.parseDocument(
                expandedMarkdown =
                    ExpandedMarkdown(
                        text = richText,
                        flagStateSpans = listOf(FlagStateSpan(14, 16, flagB)),
                        offsetMap = ExpandedOffsetMap.identity(0),
                    ),
                context = richCtx,
                expandedReporter = richCtx.reporter,
            )
        assertJavadocParserIssues("")
        val richQuote = assertIs<BlockQuote>(richDoc.document.childList().single())
        val richPara = assertIs<Paragraph>(richQuote.childList().single())
        val richTag = assertIs<JavadocInlineTagNode>(richPara.childList().single())
        val richBody = assertIs<MarkdownContent>(richTag.inlineTag.content)
        assertEquals("\nhi", richBody.expandedSource)
        assertEquals(listOf(FlagStateSpan(1, 3, flagB)), richBody.flagStateSpans)

        // Escaped `\|` in a GFM table cell splits into two source runs without shifting flag spans.
        val tableText = "| Col |\n| --- |\n| {@link Foo a \\| b} |"
        val tableCtx =
            createDocContext(tableText, flagActions = mapOf("Flags.B" to ApiFlagAction.KEEP))
        val bIndex = tableText.indexOf("b}")
        val tableDoc =
            CommonMarkParser.parseDocument(
                expandedMarkdown =
                    ExpandedMarkdown(
                        text = tableText,
                        flagStateSpans = listOf(FlagStateSpan(bIndex, bIndex + 1, flagB)),
                        offsetMap = ExpandedOffsetMap.identity(0),
                    ),
                context = tableCtx,
                expandedReporter = tableCtx.reporter,
            )
        assertJavadocParserIssues("")
        assertEquals(listOf("resolved.Foo" to FlagState.NONE), tableCtx.checkedReferences)
        val table = assertIs<GfmTableBlock>(tableDoc.document.childList().single())
        val tableTag =
            assertIs<JavadocInlineTagNode>(table.bodyRowCells()[0][0].childList().single())
        val labelText = assertIs<JavadocText>(tableTag.inlineTag.content)
        assertEquals("a | b", labelText.contents)
        assertEquals(FlagState.NONE, labelText.flagStateForRange(0, 4))
        assertEquals(FlagState.NONE, labelText.flagStateForRange(3, 5))
        assertEquals(flagB, labelText.flagStateForRange(4, 5))
    }

    @Test
    fun `records referenceSourceRange only for LabeledRefTagData inline tags`() {
        val (doc, _) =
            parseMarkdown(
                """
                    /// | Col |
                    /// | --- |
                    /// | {@link Foo a \| b} and {@code x} |
                """
            )
        val table = assertIs<GfmTableBlock>(doc.document.childList().single())
        val tags = table.bodyRowCells()[0][0].childList().filterIsInstance<JavadocInlineTagNode>()
        assertEquals(2, tags.size)
        assertEquals(
            "Foo",
            doc.expandedSource.substring(assertNotNull(tags[0].referenceSourceRange)),
        )
        assertNull(tags[1].referenceSourceRange)
    }

    @Test
    fun `reports only InvalidTagForm for inline surface tags and rejects whitespace after inline tag prefix`() {
        val (doc, ctx) =
            parseMarkdown(
                """
                    /// {@hide} and {@removed} and {@ link Foo}
                """,
                expectedIssues =
                    """
                        1:7: Cannot use 'hide' as an inline tag [InvalidTagForm]
                        1:19: Cannot use 'removed' as an inline tag [InvalidTagForm]
                    """,
            )
        val p = assertIs<Paragraph>(doc.document.childList().single())
        assertEquals(2, p.childList().filterIsInstance<JavadocInlineTagNode>().size)
        assertEquals(
            " and {@ link Foo}",
            assertIs<Text>(p.childList().last()).literal,
        )
        assertEquals(emptyList(), ctx.checkedReferences)
    }

    @Test
    fun `parses lowercase HTML declarations and CommonMark 0_30 HTML5 comments`() {
        val (doc, _) =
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

        val (abruptDoc, _) = parseMarkdown("/// x <!--> trailing -->")
        val abruptP = assertIs<Paragraph>(abruptDoc.document.childList().single())
        assertEquals("x ", assertIs<Text>(abruptP.childList()[0]).literal)
        assertEquals("<!-->", assertIs<HtmlInline>(abruptP.childList()[1]).literal)
        assertEquals(" trailing -->", assertIs<Text>(abruptP.childList()[2]).literal)

        val (unclosedDoc, _) = parseMarkdown("/// x <!-- - -> y")
        val unclosedP = assertIs<Paragraph>(unclosedDoc.document.childList().single())
        assertEquals(
            "x <!-- - -> y",
            assertIs<Text>(unclosedP.childList().single()).literal,
        )
    }

    @Test
    fun `expandedSourceRange reflects coalesced text siblings and empty spans`() {
        val (doc, _) = parseMarkdown("/// &mdash; \\*lit\\* tail")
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
        val (doc, _) =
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
        val (doc, _) = parseMarkdown("/// _x *a**b**c* d**e")
        val p = assertIs<Paragraph>(doc.document.childList().single())
        assertEquals("_x ", assertIs<Text>(p.childList()[0]).literal)
        val em = assertIs<Emphasis>(p.childList()[1])
        assertEquals("a", assertIs<Text>(em.childList()[0]).literal)
        val strong = assertIs<StrongEmphasis>(em.childList()[1])
        assertEquals("b", assertIs<Text>(strong.childList().single()).literal)
        assertEquals("c", assertIs<Text>(em.childList()[2]).literal)
        assertEquals(" d**e", assertIs<Text>(p.childList()[2]).literal)
    }

    @Test
    fun `maps leading newline after inline tag name in blockquote to line 1`() {
        parseMarkdown(
            """
                /// > {@link
                /// > Foo##sec}
            """,
            expectedIssues =
                "1:13: Malformed reference `Foo##sec`, URI fragment reference requires a label [MalformedDocReference]",
        )

        val flagB = FlagState.additionFlag("Flags.B", ApiFlagAction.KEEP)
        for (richText in listOf("> {@summary\n> hi}", "> {@summary  \n> hi}")) {
            val nlIndex = richText.indexOf('\n')
            val hiIndex = richText.indexOf("hi")
            val richCtx =
                createDocContext(richText, flagActions = mapOf("Flags.B" to ApiFlagAction.KEEP))
            val doc =
                CommonMarkParser.parseDocument(
                    expandedMarkdown =
                        ExpandedMarkdown(
                            text = richText,
                            flagStateSpans =
                                listOf(
                                    FlagStateSpan(2, nlIndex + 1, flagB),
                                    FlagStateSpan(hiIndex, richText.length, flagB),
                                ),
                            offsetMap = ExpandedOffsetMap.identity(0),
                        ),
                    context = richCtx,
                    expandedReporter = richCtx.reporter,
                )
            assertJavadocParserIssues("")
            val quote = assertIs<BlockQuote>(doc.document.childList().single())
            val para = assertIs<Paragraph>(quote.childList().single())
            val tag = assertIs<JavadocInlineTagNode>(para.childList().single())
            val spans = assertIs<MarkdownContent>(tag.inlineTag.content).flagStateSpans
            assertEquals(listOf(FlagStateSpan(0, 3, flagB)), spans, richText)
        }
    }

    private fun parseRichTagDocs(
        expandedText: String,
        flagActions: Map<String, ApiFlagAction> = emptyMap(),
        flagStateSpans: List<FlagStateSpan> = emptyList(),
    ): Triple<MarkdownContent, List<Document>, TestDocCommentContext> {
        val ctx = createDocContext(expandedText, flagActions = flagActions)
        val content =
            CommonMarkParser.parseDocument(
                expandedMarkdown =
                    ExpandedMarkdown(
                        text = expandedText,
                        flagStateSpans = flagStateSpans,
                        offsetMap = ExpandedOffsetMap.identity(0),
                    ),
                context = ctx,
                expandedReporter = ctx.reporter,
            )
        assertJavadocParserIssues("")
        val captured = mutableListOf<Document>()
        fun collect(node: Node) {
            node.forEachChild { child ->
                if (child is JavadocInlineTagNode) {
                    val nested = child.inlineTag.content as? MarkdownContent
                    if (nested != null) {
                        collect(nested.document)
                        captured.add(nested.document)
                    }
                } else {
                    collect(child)
                }
            }
        }
        collect(content.document)
        return Triple(content, captured, ctx)
    }

    @Test
    fun `parses rich inline tag body nodes with enclosing source ranges`() {
        val text = "> {@summary\n> *hi*}"
        val (_, docs, _) = parseRichTagDocs(text)
        val bodyPara = assertIs<Paragraph>(docs.single().childList().single())
        val children = bodyPara.childList()
        assertIs<SoftLineBreak>(children[0])
        val em = assertIs<Emphasis>(children[1])
        assertEquals("hi", assertIs<Text>(em.childList().single()).literal)
        assertEquals(text.indexOf('\n'), bodyPara.expandedSourceRange()?.first)
        assertEquals("*hi*", text.substring(assertNotNull(em.expandedSourceRange())))
    }

    @Test
    fun `parses nested inline and rich tags with enclosing source ranges`() {
        val text = "{@summary a {@code x} and {@index *b*}}"
        val (_, docs, _) = parseRichTagDocs(text)
        assertEquals(2, docs.size)
        val innerPara = assertIs<Paragraph>(docs[0].childList().single())
        val innerEm = assertIs<Emphasis>(innerPara.childList().single())
        assertEquals("*b*", text.substring(assertNotNull(innerEm.expandedSourceRange())))

        val outerPara = assertIs<Paragraph>(docs[1].childList().single())
        val nestedTags = outerPara.childList().filterIsInstance<JavadocInlineTagNode>()
        assertEquals(listOf("code", "index"), nestedTags.map { it.inlineTag.tagType.name })
        assertEquals("{@code x}", text.substring(nestedTags[0].tagSourceRange))
        assertEquals("{@index *b*}", text.substring(nestedTags[1].tagSourceRange))
    }

    @Test
    fun `keeps link reference definitions literal inside rich inline tags`() {
        val text = "{@summary\n[not a def]: https://example.com\n}"
        val (_, docs, _) = parseRichTagDocs(text)
        val bodyPara = assertIs<Paragraph>(docs.single().childList().single())
        val literalText =
            bodyPara.childList().filterIsInstance<Text>().joinToString("") { it.literal }
        assertEquals("[not a def]: https://example.com", literalText)
    }

    @Test
    fun `handles blank multi-line rich inline tag body`() {
        val (_, docs, _) = parseRichTagDocs("{@summary\n  }")
        val bodyPara = assertIs<Paragraph>(docs.single().childList().single())
        assertIs<SoftLineBreak>(bodyPara.childList().single())
    }

    @Test
    fun `caps recursive rich inline tag parsing at maximum nesting depth`() {
        val depth = 35
        val text = "{@summary ".repeat(depth) + "leaf" + "}".repeat(depth)
        val (_, docs, _) = parseRichTagDocs(text)
        assertEquals(32, docs.size)
    }

    @Test
    fun `parses newline-only link and code inline tags without throwing`() {
        val (doc, ctx) = parseMarkdown("/// {@link\n/// } and {@code \n/// }")
        val p = assertIs<Paragraph>(doc.document.childList().single())
        val tags = p.childList().filterIsInstance<JavadocInlineTagNode>()
        assertEquals(2, tags.size)

        assertEquals("link", tags[0].inlineTag.tagType.name)
        assertNull(tags[0].inlineTag.tagData)
        assertNull(tags[0].referenceSourceRange)
        assertEquals("\n", assertIs<JavadocText>(tags[0].inlineTag.content).contents)

        assertEquals("code", tags[1].inlineTag.tagType.name)
        assertNull(tags[1].inlineTag.tagData)
        assertNull(tags[1].referenceSourceRange)
        assertEquals("\n", assertIs<JavadocText>(tags[1].inlineTag.content).contents)
        assertEquals(emptyList(), ctx.checkedReferences)
    }

    @Test
    fun `falls back to shortcut link definition when second brackets contain only whitespace`() {
        val (defDoc, _) =
            parseMarkdown(
                """
                    /// [Custom][   ]
                    ///
                    /// [Custom]: https://example.com
                """
            )
        val defP = assertIs<Paragraph>(defDoc.document.childList().single())
        assertEquals(
            "https://example.com",
            assertIs<Link>(defP.childList()[0]).destination,
        )
        assertEquals("[   ]", assertIs<Text>(defP.childList()[1]).literal)

        // Counterfactual: a non-blank second label still suppresses shortcut fallback.
        val (counterDoc, _) =
            parseMarkdown(
                """
                    /// [Custom][0, 1]
                    ///
                    /// [Custom]: https://example.com
                """
            )
        val counterP = assertIs<Paragraph>(counterDoc.document.childList().single())
        assertEquals(
            "[Custom][0, 1]",
            assertIs<Text>(counterP.childList().single()).literal,
        )
    }

    // -------------------------------------------------------------------------
    // Regression tests for JEP 467 code reference links
    // -------------------------------------------------------------------------

    @Test
    fun `pre-validates JEP 467 reference parameter lists without throwing or emitting diagnostics`() {
        val (proseDoc, proseCtx) =
            parseMarkdown(
                """
                    /// See [foo(@bar)] [foo(@bar((a)] [foo(List<int>)] [foo(? extends int)]
                    /// [foo(List<? extends int>)] [foo(?)] [foo(bar? baz)] [foo(int! baz)]
                    /// [O(1)] [foo("x")] [foo('x')] [foo(a\[)] [foo(void)] [foo(true)]
                    /// [foo(false)] [foo(null)] [foo(for example)] [foo(if true)] [foo(default)]
                    /// [foo(this)] [foo(class)] [foo(int) extra] [foo(a(b))].
                """
            )
        val proseP = assertIs<Paragraph>(proseDoc.document.childList().single())
        assertEquals(
            emptyList(),
            proseP.childList().filterIsInstance<CodeReferenceNode>(),
        )
        assertEquals(emptyList(), proseCtx.checkedReferences)

        // Valid primitive, array, varargs, empty, and URI-fragment-with-paren links still resolve.
        val (validDoc, _) =
            parseMarkdown(
                """
                    /// [Foo#bar()] [Foo#bar(boolean, byte, short, int, long, char, float, double)]
                    /// [Foo#bar(int\[\]... args)] [label][Foo##section(1)]
                """
            )
        val validP = assertIs<Paragraph>(validDoc.document.childList().single())
        val refs = validP.childList().filterIsInstance<CodeReferenceNode>()
        assertEquals(4, refs.size)
        assertEquals(ReferenceLinkForm.FULL, refs[3].form)
        assertEquals("resolved.Foo##section(1)", refs[3].tagData.formatTargetReference(null))

        val validRefs =
            listOf(
                "Foo#bar()",
                "Foo#bar( )",
                "Foo#bar(List<int[]>)",
                "Foo#bar(List<? extends int[]>)",
                "Foo#bar(List<?>)",
                "Foo#bar(List<? super String>)",
                "Foo#bar(Outer<A>.Inner<B>[] arg)",
                "Foo#bar(java.util.Map<String, ? extends List<int[][]>> map)",
                "Foo#bar(int[]...)",
                "Foo#bar(int[]... args)",
                "Foo##section(1)",
            )
        val parseCtx = createDocContext("")
        for (ref in validRefs) {
            assertTrue(CommonMarkParser.hasValidReferenceParameterList(ref), "expected valid: $ref")
            assertNotNull(
                LabeledRefTagType.parseReference(ref, parseCtx.docTypeParser),
                "expected parseReference to succeed: $ref",
            )
        }
        assertJavadocParserIssues("")
        assertTrue(
            CommonMarkParser.hasValidReferenceParameterList(
                "Foo#bar(${"A<".repeat(32)}T${">".repeat(32)})"
            )
        )

        val invalidRefs =
            listOf(
                "foo(@bar)",
                "foo(@bar((a)",
                "foo(List<int>)",
                "foo(? extends int)",
                "foo(List<? extends int>)",
                "foo(?)",
                "foo(bar? baz)",
                "foo(int! baz)",
                "O(1)",
                "foo(\"x\")",
                "foo('x')",
                "foo(a[)",
                "foo(void)",
                "foo(void[])",
                "foo(true)",
                "foo(false)",
                "foo(null)",
                "foo(for example)",
                "foo(if x)",
                "foo(default)",
                "foo(this)",
                "foo(class)",
                "foo(int for)",
                "foo(int... a, int b)",
                "foo(int...[])",
                "foo(List<int...>)",
                "foo(List<>)",
                "foo(List<String)",
                "foo(int) trailing",
                "foo(a(b))",
                "(int)",
                "Foo#bar(${"A<".repeat(33)}T${">".repeat(33)})",
            )
        for (ref in invalidRefs) {
            assertFalse(
                CommonMarkParser.hasValidReferenceParameterList(ref),
                "expected invalid: $ref",
            )
        }
    }

    @Test
    fun `intersects FlagStateSpans across non-contiguous blockquote buffers for JEP 467 links`() {
        val flagA = FlagState.additionFlag("Flags.A", ApiFlagAction.KEEP)
        val flagB = FlagState.additionFlag("Flags.B", ApiFlagAction.KEEP)
        val flagC = FlagState.additionFlag("Flags.C", ApiFlagAction.KEEP)
        val expandedText = "> [Foo#bar(\n> int)]"

        fun resolveWithSpans(first: FlagState, second: FlagState): List<Pair<String, FlagState>> {
            val ctx = createDocContext(expandedText)
            CommonMarkParser.parseDocument(
                expandedMarkdown =
                    ExpandedMarkdown(
                        text = expandedText,
                        flagStateSpans =
                            buildList {
                                if (first !== FlagState.NONE) add(FlagStateSpan(2, 12, first))
                                if (second !== FlagState.NONE) add(FlagStateSpan(14, 19, second))
                            },
                        offsetMap = ExpandedOffsetMap.identity(0),
                    ),
                context = ctx,
                expandedReporter = ctx.reporter,
            )
            assertJavadocParserIssues("")
            return ctx.checkedReferences
        }

        assertEquals(listOf("resolved.Foo" to flagA), resolveWithSpans(flagA, flagA))
        assertEquals(
            listOf("resolved.Foo" to flagB),
            resolveWithSpans(flagA combineWith flagB, flagB combineWith flagC),
        )
        assertEquals(listOf("resolved.Foo" to FlagState.NONE), resolveWithSpans(flagA, flagB))
        assertEquals(
            listOf("resolved.Foo" to FlagState.NONE),
            resolveWithSpans(flagA, FlagState.NONE),
        )
    }

    @Test
    fun `trims whitespace in JEP 467 reference targets for flag state and diagnostics`() {
        val flagA = FlagState.additionFlag("Flags.A", ApiFlagAction.KEEP)
        val refText = "[ NewClass ]"
        val refStart = refText.indexOf("NewClass")
        val (_, flagCtx) =
            parseMarkdown(
                "/// $refText",
                flagActions = mapOf("Flags.A" to ApiFlagAction.KEEP),
                flagStateSpans =
                    listOf(FlagStateSpan(refStart, refStart + "NewClass".length, flagA)),
            )
        assertEquals(listOf("resolved.NewClass" to flagA), flagCtx.checkedReferences)

        parseMarkdown(
            """
                /// See [  Foo##section  ]
            """,
            expectedIssues =
                """
                    1:12: Malformed reference `Foo##section`, URI fragment reference requires a label [MalformedDocReference]
                """,
        )
    }

    @Test
    fun `falls back to shortcut reference when second brackets contain only whitespace`() {
        val (codeDoc, _) = parseMarkdown("/// See [Foo][   ].")
        val codeP = assertIs<Paragraph>(codeDoc.document.childList().single())
        assertEquals("See ", assertIs<Text>(codeP.childList()[0]).literal)
        val codeRef = assertIs<CodeReferenceNode>(codeP.childList()[1])
        assertEquals(ReferenceLinkForm.SHORTCUT, codeRef.form)
        assertEquals("resolved.Foo", codeRef.tagData.formatTargetReference(null))
        assertEquals("[   ].", assertIs<Text>(codeP.childList()[2]).literal)
    }

    @Test
    fun `rejects unescaped brackets on whitespace-only second bracket fallback`() {
        val (unescapedDoc, unescapedCtx) = parseMarkdown("/// See [Foo#bar(char[])][   ].")
        val unescapedP = assertIs<Paragraph>(unescapedDoc.document.childList().single())
        assertEquals(emptyList(), unescapedP.childList().filterIsInstance<CodeReferenceNode>())
        assertEquals(emptyList(), unescapedCtx.checkedReferences)

        val (doubleSlashDoc, doubleSlashCtx) = parseMarkdown("/// See [Foo#bar(char\\\\[])][   ].")
        val doubleSlashP = assertIs<Paragraph>(doubleSlashDoc.document.childList().single())
        assertEquals(emptyList(), doubleSlashP.childList().filterIsInstance<CodeReferenceNode>())
        assertEquals(emptyList(), doubleSlashCtx.checkedReferences)

        val (escapedDoc, _) = parseMarkdown("/// See [Foo#bar(char\\[\\])][   ].")
        val escapedP = assertIs<Paragraph>(escapedDoc.document.childList().single())
        val codeRef = assertIs<CodeReferenceNode>(escapedP.childList()[1])
        assertEquals(ReferenceLinkForm.SHORTCUT, codeRef.form)
        assertEquals("[   ].", assertIs<Text>(escapedP.childList()[2]).literal)
    }

    @Test
    fun `treats Unicode space second bracket as a valid CommonMark label`() {
        val (emDoc, _) =
            parseMarkdown(
                "/// See [Foo][\u2003].\n///\n/// [\u2003]: https://emspace.example\n/// [Foo]: https://foo.example"
            )
        val emP = assertIs<Paragraph>(emDoc.document.childList().single())
        val emLink = assertIs<Link>(emP.childList()[1])
        assertEquals("https://emspace.example", emLink.destination)
        assertEquals(".", assertIs<Text>(emP.childList()[2]).literal)

        val (vtDoc, _) =
            parseMarkdown("/// See [Foo][\u000B].\n///\n/// [Foo]: https://foo.example")
        val vtP = assertIs<Paragraph>(vtDoc.document.childList().single())
        val vtLink = assertIs<Link>(vtP.childList()[1])
        assertEquals("https://foo.example", vtLink.destination)
        assertEquals("[\u000B].", assertIs<Text>(vtP.childList()[2]).literal)
    }

    @Test
    fun `resolves outer document link reference definitions inside rich inline tags`() {
        val text =
            """
            {@summary [link][bar] ![alt][Img] [ws][multi   line] [fold][ß] [dup]}.

            [bar]: https://bar.example
            [img]: https://img.example
            [multi line]: https://ws.example
            [ẞ]: https://fold.example
            [dup]: https://first.example
            [dup]: https://second.example
            """
                .trimIndent()
        val (_, docs, _) = parseRichTagDocs(text)
        val children = assertIs<Paragraph>(docs.single().childList().single()).childList()
        val links = children.filterIsInstance<Link>().map { it.destination }
        assertEquals(
            listOf(
                "https://bar.example",
                "https://ws.example",
                "https://fold.example",
                "https://first.example",
            ),
            links,
        )
        val image = children.filterIsInstance<Image>().single()
        assertEquals("https://img.example", image.destination)
    }

    @Test
    fun `tracks labelSourceRange and flagState for full reference across blockquote lines`() {
        val flagA = FlagState.additionFlag("Flags.A", ApiFlagAction.KEEP)
        val text = "> [my\n> label][Foo]"
        val refStart = text.indexOf("Foo")
        val ctx = createDocContext(text, flagActions = mapOf("Flags.A" to ApiFlagAction.KEEP))
        val doc =
            CommonMarkParser.parseDocument(
                expandedMarkdown =
                    ExpandedMarkdown(
                        text = text,
                        flagStateSpans = listOf(FlagStateSpan(refStart, refStart + 3, flagA)),
                        offsetMap = ExpandedOffsetMap.identity(0),
                    ),
                context = ctx,
                expandedReporter = ctx.reporter,
            )
        assertJavadocParserIssues("")
        val quote = assertIs<BlockQuote>(doc.document.childList().single())
        val para = assertIs<Paragraph>(quote.childList().single())
        val ref = assertIs<CodeReferenceNode>(para.childList().single())
        assertEquals(ReferenceLinkForm.FULL, ref.form)
        assertEquals("[my\n> label]", text.substring(assertNotNull(ref.labelSourceRange)))
        assertEquals(listOf("resolved.Foo" to flagA), ctx.checkedReferences)
    }

    @Test
    fun `validates URI fragment labels for blank full JEP 467 links`() {
        val (doc, _) =
            parseMarkdown(
                """
                    /// See [][Foo##a] and [   ][Foo##b] and [` `][Foo##c]
                """,
                expectedIssues =
                    """
                        1:12: Malformed reference `Foo##a`, URI fragment reference requires a label [MalformedDocReference]
                        1:30: Malformed reference `Foo##b`, URI fragment reference requires a label [MalformedDocReference]
                    """,
            )
        val p = assertIs<Paragraph>(doc.document.childList().single())
        val refs = p.childList().filterIsInstance<CodeReferenceNode>()
        assertEquals(3, refs.size)
        assertTrue(refs.all { it.form == ReferenceLinkForm.FULL })
    }
}

/** Return the direct children of this [Node] in sibling order. */
internal fun Node.childList(): List<Node> = buildList { forEachChild { add(it) } }

/** Return the body rows' [GfmTableCell] lists (excluding the leading header row). */
internal fun GfmTableBlock.bodyRowCells(): List<List<GfmTableCell>> =
    childList().filterIsInstance<GfmTableRow>().drop(1).map {
        it.childList().filterIsInstance<GfmTableCell>()
    }
