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
import com.android.tools.metalava.model.api.surface.ReferenceCheckResult
import com.android.tools.metalava.model.source.doc.BaseDocCommentTest
import com.android.tools.metalava.model.source.doc.TestDocCommentContext
import com.android.tools.metalava.model.source.javadoc.FlagStateSpan
import com.android.tools.metalava.model.source.javadoc.JavadocText
import com.android.tools.metalava.model.source.markdown.GfmTableBlock.TableAlignment
import java.io.PrintWriter
import java.io.StringWriter
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.commonmark.node.BlockQuote
import org.commonmark.node.BulletList
import org.commonmark.node.Code
import org.commonmark.node.Document
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.Heading
import org.commonmark.node.HtmlBlock
import org.commonmark.node.HtmlInline
import org.commonmark.node.Image
import org.commonmark.node.IndentedCodeBlock
import org.commonmark.node.Link
import org.commonmark.node.LinkReferenceDefinition
import org.commonmark.node.OrderedList
import org.commonmark.node.Paragraph
import org.commonmark.node.SoftLineBreak
import org.commonmark.node.Text
import org.commonmark.node.ThematicBreak
import org.commonmark.parser.IncludeSourceSpans
import org.commonmark.parser.Parser
import org.junit.Test

/**
 * Capability, contract, and version-skew regression tests for Metalava's `org.commonmark`
 * integration ([CommonMarkParser] and [GfmTableBlockParser]).
 *
 * Metalava builds against `org.commonmark:commonmark` (`>= 0.31.0`, targeting `0.33.0`) across
 * multiple environments (AndroidX / AOSP prebuilts and Google3 `//third_party/java/commonmark`,
 * which may carry temporary local patches). Every `org.commonmark` API, `SourceSpan` invariant,
 * extension precedence rule, and known version-skew boundary relied upon by Metalava is verified
 * here so any upgrade or version skew surfaces immediately.
 */
class CommonMarkCapabilitiesTest : BaseDocCommentTest() {
    /** Normalize a raw `///` comment, evaluate `{@if}`, and parse via [CommonMarkParser]. */
    private fun parseMarkdown(
        rawComment: String,
        expectedIssues: String = "",
        flagActions: Map<String, ApiFlagAction> = emptyMap(),
        invalidReferences: Map<String, ReferenceCheckResult.Invalid> = emptyMap(),
    ): Pair<MarkdownContent, TestDocCommentContext> {
        val raw = rawComment.trimIndent()
        val baseContext = createDocContext(raw, flagActions = flagActions)
        val context =
            TestDocCommentContext(
                reporter = baseContext.reporter,
                flagActions = flagActions,
                invalidReferences = invalidReferences,
            )
        val normalized = NormalizedMarkdownText.normalize(raw)
        val normReporter = normalized.wrapReporter(context.reporter)
        val expanded =
            MarkdownIfEvaluator.evaluate(
                context = context,
                text = normalized.text,
                startInclusive = 0,
                endExclusive = normalized.text.length,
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

    @Test
    fun `block AST structure, metadata, and exact SourceSpan ranges match CommonMark contract`() {
        val (doc, _) =
            parseMarkdown(
                """
                    /// # ATX Heading
                    ///
                    /// Setext L1
                    /// =========
                    ///
                    /// Setext L2
                    /// ---------
                    ///
                    /// > Quoted line
                    /// lazy continuation
                    ///
                    /// - tight a
                    /// - tight b
                    ///
                    /// 3) loose one
                    ///
                    /// 4) loose two
                    ///
                    /// ```java\&amp; extra
                    /// int x = 1;
                    /// ```
                    ///
                    ///     indented();
                    ///
                    /// <search>
                    /// raw &amp; entity
                    /// </search>
                    ///
                    /// ---
                    ///
                    /// [def]: https://example.com "Title"
                """
            )
        val src = doc.expandedSource

        // LinkReferenceDefinition produces no rendered block (10 visible blocks).
        assertEquals(10, doc.document.childList().size)

        val atx = assertIs<Heading>(doc.document.childList()[0])
        assertEquals(1, atx.level)
        assertEquals("# ATX Heading", src.substring(atx.expandedSourceRange()))

        val setext1 = assertIs<Heading>(doc.document.childList()[1])
        assertEquals(1, setext1.level)
        assertEquals("Setext L1\n=========", src.substring(setext1.expandedSourceRange()))

        val setext2 = assertIs<Heading>(doc.document.childList()[2])
        assertEquals(2, setext2.level)
        assertEquals("Setext L2\n---------", src.substring(setext2.expandedSourceRange()))

        val quote = assertIs<BlockQuote>(doc.document.childList()[3])
        assertEquals("> Quoted line\nlazy continuation", src.substring(quote.expandedSourceRange()))
        val quotePara = assertIs<Paragraph>(quote.childList().single())
        assertEquals(3, quotePara.childList().size)
        assertIs<SoftLineBreak>(quotePara.childList()[1])

        val bullet = assertIs<BulletList>(doc.document.childList()[4])
        assertTrue(bullet.isTight)
        assertEquals("-", bullet.marker)
        assertEquals(2, bullet.childList().size)

        val ordered = assertIs<OrderedList>(doc.document.childList()[5])
        assertFalse(ordered.isTight)
        assertEquals(3, ordered.markerStartNumber)
        assertEquals(")", ordered.markerDelimiter)
        assertEquals(2, ordered.childList().size)

        val fenced = assertIs<FencedCodeBlock>(doc.document.childList()[6])
        assertEquals("java&amp; extra", fenced.info)
        assertEquals("java&amp;", fenced.info.substringBefore(' '))
        assertEquals("int x = 1;\n", fenced.literal)
        assertEquals(
            "```java\\&amp; extra\nint x = 1;\n```",
            src.substring(fenced.expandedSourceRange())
        )

        val indented = assertIs<IndentedCodeBlock>(doc.document.childList()[7])
        assertEquals("indented();\n", indented.literal)
        assertEquals("    indented();", src.substring(indented.expandedSourceRange()))

        // CommonMark 0.31 `<search>` Type 6 HTML block preserves entities verbatim without trailing
        // `\n`.
        val html = assertIs<HtmlBlock>(doc.document.childList()[8])
        assertEquals("<search>\nraw &amp; entity\n</search>", html.literal)
        assertEquals(
            "<search>\nraw &amp; entity\n</search>",
            src.substring(html.expandedSourceRange())
        )

        val hr = assertIs<ThematicBreak>(doc.document.childList()[9])
        assertEquals("---", src.substring(hr.expandedSourceRange()))
    }

    @Test
    fun `unclosed fenced code block and LinkReferenceDefinition AST nodes carry expected spans`() {
        // Verify raw `org.commonmark` capabilities relied on by Metalava:
        // 1. `IncludeSourceSpans.BLOCKS_AND_INLINES` attaches exact `inputIndex` spans.
        // 2. Unclosed `FencedCodeBlock` has `closingFenceLength == null`.
        // 3. `LinkReferenceDefinition` is emitted as a sibling AST node before/after paragraphs.
        val rawParser =
            Parser.builder().includeSourceSpans(IncludeSourceSpans.BLOCKS_AND_INLINES).build()
        val input = "Para.\n\n[k]: https://example.com\n\n```kotlin\nval x = 1"
        val document = rawParser.parse(input) as Document

        val nodes = buildList {
            var cur = document.firstChild
            while (cur != null) {
                add(cur)
                cur = cur.next
            }
        }
        assertEquals(3, nodes.size)
        val def = assertIs<LinkReferenceDefinition>(nodes[1])
        assertEquals("k", def.label)
        assertEquals("https://example.com", def.destination)
        val defSpan = def.sourceSpans.single()
        assertEquals(
            "[k]: https://example.com",
            input.substring(defSpan.inputIndex, defSpan.inputIndex + defSpan.length)
        )

        val fenced = assertIs<FencedCodeBlock>(nodes[2])
        assertNull(fenced.closingFenceLength)
        assertEquals("kotlin", fenced.info)
        assertEquals("val x = 1\n", fenced.literal)
    }

    @Test
    fun `inline tag parser yields to higher-precedence CommonMark literal constructs`() {
        // Every `{@link Missing}` and `{@code unclosed` below is inside a higher-precedence
        // CommonMark construct and must produce ZERO diagnostics and ZERO `InlineTag` nodes.
        val (doc, ctx) =
            parseMarkdown(
                """
                    /// Backticks `{@link Missing}` and `{@code unclosed`.
                    ///
                    /// Backslash \{@link Missing} and \{@code unclosed.
                    ///
                    /// Autolink <https://example.com/{@link}>.
                    ///
                    /// Inline HTML <a title="{@link Missing}">x</a> and <!-- {@code unclosed -->.
                    ///
                    /// Inline link [x](https://example.com/{@link} "{@link Missing}").
                    ///
                    /// Full ref [x][{@link Missing}].
                    ///
                    /// [{@link Missing}]: https://example.com/{@link} "{@code unclosed"
                    ///
                    /// ```
                    /// {@link Missing} {@code unclosed
                    /// ```
                    ///
                    ///     {@link Missing} {@code unclosed
                    ///
                    /// <div>
                    /// {@link Missing} {@code unclosed
                    /// </div>
                """
            )
        assertEquals(emptyList(), ctx.checkedReferences)
        for (block in doc.document.childList()) {
            if (block is Paragraph) {
                assertTrue(
                    block.childList().none { it is JavadocInlineTagNode },
                    "Unexpected InlineTag in ${block.childList()}",
                )
            }
        }
    }

    @Test
    fun `rich inline tags use inline-only mode and honor outer LinkReferenceDefinitions`() {
        val (doc, ctx) =
            parseMarkdown(
                """
                    /// {@summary - not a list, # not a heading, see [OuterDef] and [Foo].}
                    ///
                    /// [outerdef]: https://example.com "Outer"
                """,
            )
        assertEquals(listOf("resolved.Foo" to FlagState.NONE), ctx.checkedReferences)
        val p = assertIs<Paragraph>(doc.document.childList().single())
        val tag = assertIs<JavadocInlineTagNode>(p.childList().single())
        val richBody = assertIs<MarkdownContent>(tag.inlineTag.content)
        val richInlines = richBody.document.firstChild?.childList().orEmpty()

        val mdLink = richInlines.filterIsInstance<Link>().single()
        assertEquals("https://example.com", mdLink.destination)
        assertEquals("Outer", mdLink.title)

        val codeRef = richInlines.filterIsInstance<CodeReferenceNode>().single()
        assertEquals(ReferenceLinkForm.SHORTCUT, codeRef.form)
        assertEquals("Foo", codeRef.tagData.effectiveSourceReference)
    }

    @Test
    fun `adjacent Text nodes coalesce across escapes and HTML5 entities with merged SourceSpans`() {
        val (doc, _) =
            parseMarkdown(
                """
                    /// e&#46;g&#x2e; &period; foo\.bar &amp; &copy; &ThickSpace; &Aopf; &#0;
                """
            )
        val p = assertIs<Paragraph>(doc.document.childList().single())
        val text = assertIs<Text>(p.childList().single())
        assertEquals("e.g. . foo.bar & \u00A9 \u205F\u200A \uD835\uDD38 \uFFFD", text.literal)
        assertEquals(doc.expandedSource, doc.expandedSource.substring(text.expandedSourceRange()))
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
    fun `GfmTableBlockParser honors CommonMark block interruption rules`() {
        val interrupting =
            listOf(
                "> quote" to BlockQuote::class,
                "---" to ThematicBreak::class,
                "```\ncode\n```" to FencedCodeBlock::class,
                "1. item" to OrderedList::class,
                "- item" to BulletList::class,
            )
        for ((trailer, expectedClass) in interrupting) {
            val raw =
                ("/// | A |\n/// | - |\n/// | 1 |\n" +
                    trailer.lines().joinToString("\n") { "/// $it" })
            val (doc, _) = parseMarkdown(raw)
            val children = doc.document.childList()
            assertEquals(2, children.size, trailer)
            assertEquals(1, assertIs<GfmTableBlock>(children[0]).bodyRowCells().size, trailer)
            assertTrue(expectedClass.isInstance(children[1]), trailer)
        }

        for (continuation in listOf("2. item", "-", "    | 2 |")) {
            val (doc, _) = parseMarkdown("/// | A |\n/// | - |\n/// | 1 |\n/// $continuation")
            val table = assertIs<GfmTableBlock>(doc.document.childList().single())
            assertEquals(2, table.bodyRowCells().size, continuation)
        }
    }

    @Test
    fun `GfmTableBlockParser preserves exact offsets after escaped pipes and keeps inline tags intact`() {
        val flagA = FlagState.additionFlag("Flags.A", ApiFlagAction.KEEP)
        val (doc, _) =
            parseMarkdown(
                """
                    /// | Left | Center | Right | None |
                    /// | :--- | :---: | ---: | --- |
                    /// | a \| b [Foo##frag] | {@code x | y} | `p | q` | \\| extra |
                    /// | short |
                    /// # Interrupting Heading
                """,
                expectedIssues =
                    """
                        3:15: Malformed reference `Foo##frag`, URI fragment reference requires a label [MalformedDocReference]
                    """,
            )
        assertEquals(2, doc.document.childList().size)
        val table = assertIs<GfmTableBlock>(doc.document.childList()[0])
        assertEquals(
            listOf(
                TableAlignment.LEFT,
                TableAlignment.CENTER,
                TableAlignment.RIGHT,
                TableAlignment.NONE,
            ),
            table.alignments,
        )
        assertEquals(2, table.bodyRowCells().size)

        // Row 0, Col 0: `[Foo##frag]` after `\|` has exact `sourceRange` and reported at `3:15`.
        val cell00 = table.bodyRowCells()[0][0]
        val text00 = assertIs<Text>(cell00.childList()[0])
        assertEquals("a | b ", text00.literal)
        val ref00 = assertIs<CodeReferenceNode>(cell00.childList()[1])
        assertEquals("[Foo##frag]", doc.expandedSource.substring(ref00.expandedSourceRange()))

        // Row 0, Col 1: `{@code x | y}` was NOT split across columns.
        val tag01 = assertIs<JavadocInlineTagNode>(table.bodyRowCells()[0][1].childList().single())
        assertEquals("code", tag01.inlineTag.tagType.name)
        assertEquals("{@code x | y}", doc.expandedSource.substring(tag01.expandedSourceRange()))

        // Row 0, Col 2: backtick code span `p | q` was NOT split across columns.
        val code02 = assertIs<Code>(table.bodyRowCells()[0][2].childList().single())
        assertEquals("p | q", code02.literal)

        // Row 0, Col 3: even-backslash `\\|` ends the 4th column (so `extra` is a 5th cell dropped
        // per GFM §4.10) and `\\` decodes to a single literal backslash.
        val text03 = assertIs<Text>(table.bodyRowCells()[0][3].childList().single())
        assertEquals("\\", text03.literal)

        // Row 1: short row padded to 4 columns with empty cells.
        assertEquals(4, table.bodyRowCells()[1].size)
        assertEquals(
            "short",
            assertIs<Text>(table.bodyRowCells()[1][0].childList().single()).literal
        )
        assertTrue(table.bodyRowCells()[1][1].childList().isEmpty())
        assertTrue(table.bodyRowCells()[1][2].childList().isEmpty())
        assertTrue(table.bodyRowCells()[1][3].childList().isEmpty())

        // Heading interrupted the table cleanly.
        val heading = assertIs<Heading>(doc.document.childList()[1])
        assertEquals(1, heading.level)

        // Verify `PRESERVE` mode span-patching after `\|` does not shift or corrupt output.
        val hiddenMap =
            mapOf("resolved.Secret" to ReferenceCheckResult.Hidden(isPublicOrProtected = true))
        val (patchDoc, patchCtx) =
            parseMarkdown(
                """
                    /// | Col |
                    /// | --- |
                    /// | a \| b [Secret] and [Foo] |
                """,
                invalidReferences = hiddenMap,
            )
        val sw = StringWriter()
        MarkdownCommentPrinter(PrintWriter(sw), patchCtx).printMarkdown(patchDoc)
        assertEquals(
            """
                /// | Col |
                /// | --- |
                /// | a \| b ERROR\[hidden: Secret\] and [`Foo`][resolved.Foo] |
            """
                .trimIndent(),
            sw.toString().trimEnd('\n'),
        )

        // Verify `FlagStateSpan` projection after `\|` is exact.
        val (flagDoc, flagCtx) =
            parseMarkdown(
                """
                    /// | Col |
                    /// | --- |
                    /// | a \| b {@if (flag(Flags.A)) {[FlaggedFoo]}} |
                """,
                flagActions = mapOf("Flags.A" to ApiFlagAction.KEEP),
            )
        assertEquals(listOf("resolved.FlaggedFoo" to flagA), flagCtx.checkedReferences)
        assertIs<GfmTableBlock>(flagDoc.document.childList().single())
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
    fun `nested brackets, LinkProcessor disallowPreviousLinks, and whitespace-only labels behave consistently`() {
        val (doc, ctx) =
            parseMarkdown(
                """
                    /// [[Foo]][Bar] and [Foo#bar(int[])] and [Foo#bar(int\[\])] and [Baz_qux] and [Qux][   ]
                """
            )
        // `[[Foo]][Bar]`: inner `[Foo]` is matched as a JEP 467 link and disallows outer `[...]`,
        // leaving `[` and `]` literal while `[Bar]` resolves independently as a shortcut link.
        // `[Foo#bar(int[])]`: unescaped `[]` falls back to literal text.
        // `[Foo#bar(int\[\])]`: escaped array brackets resolve cleanly.
        // `[Baz_qux]`: underscores inside shortcut ref are discarded, not parsed as emphasis.
        // `[Qux][   ]`: whitespace-only second bracket falls back to shortcut `[Qux]` + `[   ]`.
        assertEquals(
            listOf(
                "resolved.Foo" to FlagState.NONE,
                "resolved.Bar" to FlagState.NONE,
                "resolved.Foo" to FlagState.NONE,
                "resolved.Baz_qux" to FlagState.NONE,
                "resolved.Qux" to FlagState.NONE,
            ),
            ctx.checkedReferences,
        )
        val p = assertIs<Paragraph>(doc.document.childList().single())
        val refs = p.childList().filterIsInstance<CodeReferenceNode>()
        assertEquals(5, refs.size)
        assertEquals("[Foo]", doc.expandedSource.substring(refs[0].expandedSourceRange()))
        assertEquals("[Bar]", doc.expandedSource.substring(refs[1].expandedSourceRange()))
        assertEquals(
            "[Foo#bar(int\\[\\])]",
            doc.expandedSource.substring(refs[2].expandedSourceRange())
        )
        assertEquals("Foo#bar(int[])", refs[2].tagData.effectiveSourceReference)
        assertEquals("[Baz_qux]", doc.expandedSource.substring(refs[3].expandedSourceRange()))
        assertEquals(ReferenceLinkForm.SHORTCUT, refs[4].form)
        assertEquals("[Qux]", doc.expandedSource.substring(refs[4].expandedSourceRange()))
        val trailing = assertIs<Text>(p.childList().last())
        assertEquals("[   ]", trailing.literal)
    }

    @Test
    fun `handles partially-consumed tabs in blockquotes without throwing and clamps spans safely`() {
        // Guards against upstream `DocumentParser` split-tab `SourceSpan` mismatch (`>\t...`) and
        // Google3's temporary revert patch (`01_revert_partial_tab_in_set_new_index.patch`).
        val (doc, ctx) =
            parseMarkdown(
                """
                    /// >${"\t"}See [Foo] and [Bar##frag]
                """,
                expectedIssues =
                    """
                        1:22: Malformed reference `Bar##frag`, URI fragment reference requires a label [MalformedDocReference]
                    """,
            )
        assertEquals(
            listOf("resolved.Foo" to FlagState.NONE, "resolved.Bar" to FlagState.NONE),
            ctx.checkedReferences,
        )
        val quote = assertIs<BlockQuote>(doc.document.childList().single())
        val para = assertIs<Paragraph>(quote.childList().single())
        for (inline in para.childList()) {
            assertTrue(inline.expandedSourceRange().first >= 0)
            assertTrue(inline.expandedSourceRange().last < doc.expandedSource.length)
        }

        // Multi-line paragraph continuation with `>\t`: `ParagraphParser` advances to
        // `nextNonSpace`,
        // clearing `columnIsInTab` before `addLine()` so `SourceSpan` offsets stay exact.
        val (contDoc, _) =
            parseMarkdown(
                """
                    /// > First line
                    /// >${"\t"}Second [Foo]
                """
            )
        val contQuote = assertIs<BlockQuote>(contDoc.document.childList().single())
        val contPara = assertIs<Paragraph>(contQuote.childList().single())
        val contRef = contPara.childList().filterIsInstance<CodeReferenceNode>().single()
        assertEquals("[Foo]", contDoc.expandedSource.substring(contRef.expandedSourceRange()))
        for (inline in contPara.childList()) {
            assertTrue(inline.expandedSourceRange().first >= 0)
            assertTrue(inline.expandedSourceRange().last < contDoc.expandedSource.length)
        }

        // `>\t<div>` hits `DocumentParser.addLine()` with `columnIsInTab == true` and is the exact
        // input affected by Google3's temporary patch
        // `01_revert_partial_tab_in_set_new_index.patch`
        // (reverting upstream 94a7b203): Google3-patched 0.33.0 preserves `\t` in
        // `htmlBlock.literal`, whereas upstream unpatched 0.33.0 expands the remaining 2 columns to
        // spaces. Assert the version-invariant structure.
        val (htmlTabDoc, _) =
            parseMarkdown(
                """
                    /// >${"\t"}<div>
                    /// >${"\t"}body
                    /// >${"\t"}</div>
                """
            )
        val htmlQuote = assertIs<BlockQuote>(htmlTabDoc.document.childList().single())
        val htmlBlock = assertIs<HtmlBlock>(htmlQuote.childList().single())
        assertTrue(htmlBlock.literal.contains("<div>"))
        assertTrue(htmlBlock.expandedSourceRange().first >= 0)
        assertTrue(htmlBlock.expandedSourceRange().last < htmlTabDoc.expandedSource.length)

        // A GFM table body row with `>\t`: `GfmTableBlockParser.tryContinue` returns
        // `BlockContinue.atIndex(state.nextNonSpaceIndex)`, clearing `columnIsInTab` before
        // `addLine()` so both `sourceRange` and diagnostic columns stay exact across upstream and
        // Google3-patched 0.33.0.
        val (tableTabDoc, _) =
            parseMarkdown(
                """
                    /// > | Col |
                    /// > | --- |
                    /// >${"\t"}| [Foo] and [Bar##frag] |
                """,
                expectedIssues =
                    """
                        3:20: Malformed reference `Bar##frag`, URI fragment reference requires a label [MalformedDocReference]
                    """,
            )
        val tableQuote = assertIs<BlockQuote>(tableTabDoc.document.childList().single())
        val tabTable = assertIs<GfmTableBlock>(tableQuote.childList().single())
        val tabRefs =
            tabTable.bodyRowCells()[0][0].childList().filterIsInstance<CodeReferenceNode>()
        assertEquals(2, tabRefs.size)
        assertEquals(
            "[Foo]",
            tableTabDoc.expandedSource.substring(tabRefs[0].expandedSourceRange())
        )
        assertEquals(
            "[Bar##frag]",
            tableTabDoc.expandedSource.substring(tabRefs[1].expandedSourceRange())
        )
    }

    @Test
    fun `parses HTML declarations consistently across upstream and Google3-patched 0_33`() {
        // CommonMark `0.31.0` (commit 5167db6d) allowed inline HTML declarations without whitespace
        // (e.g. `<!doctype>`) and lowercase Type 4 HTML blocks (`^<![A-Za-z]`). Google3's `0.33.0`
        // currently reverts 5167db6d (`02_revert_html_declaration_changes.patch`), reverting both
        // inline declarations to require whitespace and Type 4 HTML blocks to uppercase `^<![A-Z]`.
        // Verify the portable inline and uppercase block forms work identically across both builds.
        val (doc, _) =
            parseMarkdown(
                """
                    /// <!DOCTYPE html>
                    ///
                    /// Prefix <!DOCTYPE html> <!doctype html> <!-- comment --> <?pi?> <![CDATA[x]]>
                """
            )
        assertEquals(2, doc.document.childList().size)
        val htmlBlock = assertIs<HtmlBlock>(doc.document.childList()[0])
        assertEquals("<!DOCTYPE html>", htmlBlock.literal)
        val p = assertIs<Paragraph>(doc.document.childList()[1])
        val htmlInlines = p.childList().filterIsInstance<HtmlInline>()
        assertEquals(
            listOf(
                "<!DOCTYPE html>",
                "<!doctype html>",
                "<!-- comment -->",
                "<?pi?>",
                "<![CDATA[x]]>",
            ),
            htmlInlines.map { it.literal },
        )
    }

    @Test
    fun `preserves blank lines inside multi-line Javadoc inline tags across paragraphs, quotes, and lists`() {
        // Top-level multi-line `{@code ...}` with blank lines stays in a single paragraph without
        // spurious `UnclosedInlineTag`.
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

        // Blockquote multi-line `{@code ...}` keeps exact offsets and does not leak `>` markers.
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

        // Tight bullet list with blank indented line inside `{@code ...}` stays tight with no
        // leaked indentation.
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

        // Unclosed inline tag interrupted by next list item stays unclosed and marks the list
        // loose.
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

        // Counterfactuals: link-ref-def titles, multi-line code spans, raw braces in inline tags,
        // and literal `\uE000` characters are unaffected.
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

        // Tab-stop nested blockquote with multi-line backtick + `{@code`: synthetic blank sentinel
        // must never leak into the resulting `CodeSpan`.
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
    fun `preserves link-reference-definition-shaped text inside rich inline tag bodies`() {
        val (singleDoc, singleCtx) =
            parseMarkdown(
                """
                    /// {@summary [Foo]: bar}
                """,
            )
        assertEquals(listOf("resolved.Foo" to FlagState.NONE), singleCtx.checkedReferences)
        val singleTag =
            assertIs<JavadocInlineTagNode>(
                assertIs<Paragraph>(singleDoc.document.childList().single()).childList().single()
            )
        val singleRich = assertIs<MarkdownContent>(singleTag.inlineTag.content)
        val singleInlines =
            assertIs<Paragraph>(singleRich.document.childList().single()).childList()
        val singleRef = assertIs<CodeReferenceNode>(singleInlines[0])
        assertEquals("Foo", singleRef.tagData.effectiveSourceReference)
        assertEquals(": bar", assertIs<Text>(singleInlines[1]).literal)

        val (multiDoc, multiCtx) =
            parseMarkdown(
                """
                    /// {@summary
                    /// [Foo]: https://example.com
                    /// See [Foo]}
                """,
            )
        assertEquals(
            listOf("resolved.Foo" to FlagState.NONE, "resolved.Foo" to FlagState.NONE),
            multiCtx.checkedReferences,
        )
        val multiTag =
            assertIs<JavadocInlineTagNode>(
                assertIs<Paragraph>(multiDoc.document.childList().single()).childList().single()
            )
        val multiRich = assertIs<MarkdownContent>(multiTag.inlineTag.content)
        val multiInlines = assertIs<Paragraph>(multiRich.document.childList().single()).childList()
        assertEquals(2, multiInlines.filterIsInstance<CodeReferenceNode>().size)
        assertTrue(multiInlines.none { it is Link })
    }

    @Test
    fun `resolves image reference links and gates outer LinkReferenceDefinitions inside rich inline tags`() {
        val (doc, ctx) =
            parseMarkdown(
                """
                    /// {@summary See ![logo][img] and ![logo][   ] and ![Missing]}
                    ///
                    /// Outer ![logo][   ] and ![Missing].
                    ///
                    /// [img]: https://example.com/logo.png "Logo"
                    /// [logo]: https://example.com/fallback.png "Fallback"
                """,
            )
        // Images never trigger JEP 467 code reference resolution.
        assertEquals(emptyList(), ctx.checkedReferences)
        assertEquals(2, doc.document.childList().size)

        val tag =
            assertIs<JavadocInlineTagNode>(
                assertIs<Paragraph>(doc.document.childList()[0]).childList().single()
            )
        val rich = assertIs<MarkdownContent>(tag.inlineTag.content)
        val richInlines = assertIs<Paragraph>(rich.document.childList().single()).childList()
        val richImages = richInlines.filterIsInstance<Image>()
        assertEquals(2, richImages.size)
        assertEquals("https://example.com/logo.png", richImages[0].destination)
        assertEquals("Logo", richImages[0].title)
        assertEquals("https://example.com/fallback.png", richImages[1].destination)
        assertEquals("Fallback", richImages[1].title)

        val outerInlines = assertIs<Paragraph>(doc.document.childList()[1]).childList()
        val outerImage = outerInlines.filterIsInstance<Image>().single()
        assertEquals("https://example.com/fallback.png", outerImage.destination)
        assertEquals("Fallback", outerImage.title)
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

    @Test
    fun `folds Unicode sharp-s link labels identically to CommonMark inside rich inline tags`() {
        val (doc, ctx) =
            parseMarkdown(
                """
                    /// {@summary See [${"\u1E9E"}] and [${"\u00DF"}]}
                    ///
                    /// [SS]: https://example.com "SharpS"
                """,
            )
        assertEquals(emptyList(), ctx.checkedReferences)
        val tag =
            assertIs<JavadocInlineTagNode>(
                assertIs<Paragraph>(doc.document.childList().single()).childList().single()
            )
        val rich = assertIs<MarkdownContent>(tag.inlineTag.content)
        val links =
            assertIs<Paragraph>(rich.document.childList().single())
                .childList()
                .filterIsInstance<Link>()
        assertEquals(2, links.size)
        assertEquals(
            listOf("https://example.com", "https://example.com"),
            links.map { it.destination }
        )
    }

    @Test
    fun `does not fall back to offset 0 or leak FlagStateSpans on newline-only multi-line inline tags`() {
        val (doc, _) =
            parseMarkdown(
                """
                    /// {@if (flag(Flags.A)) {Prefix}} {@summary
                    /// }
                """,
                flagActions = mapOf("Flags.A" to ApiFlagAction.KEEP),
            )
        val para = assertIs<Paragraph>(doc.document.childList().single())
        val tag = assertIs<JavadocInlineTagNode>(para.childList().last())
        val rich = assertIs<MarkdownContent>(tag.inlineTag.content)
        assertEquals(emptyList(), rich.flagStateSpans)
        val richPara = assertIs<Paragraph>(rich.document.childList().single())
        val richParaRange = richPara.expandedSourceRange()
        val tagRange = tag.expandedSourceRange()
        assertTrue(
            richParaRange.first >= tagRange.first,
            "Expected bodySourceRange $richParaRange within $tagRange",
        )

        // Text-only newline-only inline tag `{@code\n}` also must not leak `FlagStateSpan` from
        // offset 0.
        val (codeDoc, _) =
            parseMarkdown(
                """
                    /// {@if (flag(Flags.A)) {Prefix}} {@code
                    /// }
                """,
                flagActions = mapOf("Flags.A" to ApiFlagAction.KEEP),
            )
        val codePara = assertIs<Paragraph>(codeDoc.document.childList().single())
        val codeTag = assertIs<JavadocInlineTagNode>(codePara.childList().last())
        val codeText = assertIs<JavadocText>(codeTag.inlineTag.content)
        assertEquals("\n", codeText.contents)
        assertEquals(FlagState.NONE, codeText.flagStateForRange(0, 1))
    }

    @Test
    fun `pathological nesting and long delimiter runs complete safely within DoS bounds`() {
        // Exercises `maxOpenBlockParsers`, `maxInlineNesting` (0.33.0+), backtick memoization,
        // 999-char link label bounds, multi-line inline-tag blank-line masking, and GFM table
        // linear-time lookahead without `StackOverflowError` or quadratic slowdowns.
        val deepQuote = "> ".repeat(150) + "leaf"
        val deepEmphasis = "*".repeat(150) + "x" + "*".repeat(150)
        val manyBackticks = "` ".repeat(500)
        val longLabel = "[" + "a".repeat(1000) + "]"
        val input = "$deepQuote\n\n$deepEmphasis\n\n$manyBackticks\n\n$longLabel"

        val context = createDocContext(input)
        val expanded = ExpandedMarkdown.identity(input, 0)
        val doc = CommonMarkParser.parseDocument(expanded, context, context.reporter)
        assertJavadocParserIssues("")
        assertEquals(4, doc.document.childList().size)

        // 2,000 blank lines inside one `{@code ...}` and 1,000 unclosed `{@code` + 500 `}` must
        // stay linear-time.
        val manyBlanks = "{@code\n" + "\n".repeat(2000) + "}"
        val manyBlanksCtx = createDocContext(manyBlanks)
        val manyBlanksDoc =
            CommonMarkParser.parseDocument(
                ExpandedMarkdown.identity(manyBlanks, 0),
                manyBlanksCtx,
                manyBlanksCtx.reporter,
            )
        assertJavadocParserIssues("")
        assertEquals(1, manyBlanksDoc.document.childList().size)

        val unclosedWithTail = "{@code\n\n".repeat(1000) + "}".repeat(500)
        val unclosedCtx = createDocContext(unclosedWithTail)
        CommonMarkParser.parseDocument(
            ExpandedMarkdown.identity(unclosedWithTail, 0),
            unclosedCtx,
            unclosedCtx.reporter,
        )

        val blockedByHeading = "{@code\n\n".repeat(2000) + "# Heading\n\n" + "}".repeat(2000)
        val blockedCtx = createDocContext(blockedByHeading)
        val blockedDoc =
            CommonMarkParser.parseDocument(
                ExpandedMarkdown.identity(blockedByHeading, 0),
                blockedCtx,
                blockedCtx.reporter,
            )
        assertTrue(blockedDoc.document.childList().any { it is Heading })

        // An inner tag closing strictly before the cached interrupting heading is still masked.
        val innerBeforeHeading = "{@code outer\n\n{@code inner\n\nok}\n\n# Heading\n\n}"
        val innerCtx = createDocContext(innerBeforeHeading)
        val innerDoc =
            CommonMarkParser.parseDocument(
                ExpandedMarkdown.identity(innerBeforeHeading, 0),
                innerCtx,
                innerCtx.reporter,
            )
        val innerChildren = innerDoc.document.childList()
        assertTrue(innerChildren.any { it is Heading })
        assertTrue(
            innerChildren.any { block ->
                block is Paragraph && block.childList().any { it is JavadocInlineTagNode }
            }
        )

        // Deeply nested rich inline tags hit `MAX_RICH_INLINE_TAG_DEPTH = 32` without overflow and
        // leave deeper content as unparsed `JavadocText` (so `[Foo]` at depth 40 is not resolved).
        val deepSummary = "{@summary ".repeat(40) + "[Foo]" + "}".repeat(40)
        val deepSummaryCtx = createDocContext(deepSummary)
        val deepSummaryDoc =
            CommonMarkParser.parseDocument(
                ExpandedMarkdown.identity(deepSummary, 0),
                deepSummaryCtx,
                deepSummaryCtx.reporter,
            )
        val deepSummaryPara = assertIs<Paragraph>(deepSummaryDoc.document.childList().single())
        assertIs<JavadocInlineTagNode>(deepSummaryPara.childList().single())
        assertEquals(emptyList(), deepSummaryCtx.checkedReferences)

        // Pathological unclosed `{@a` and unmatched backticks in GFM table rows stay O(N).
        val adversarialTable =
            "| A |\n| - |\n| " + "{@a ".repeat(2000) + "} |\n| " + "` ".repeat(2000) + "|"
        val tableCtx = createDocContext(adversarialTable)
        val tableDoc =
            CommonMarkParser.parseDocument(
                ExpandedMarkdown.identity(adversarialTable, 0),
                tableCtx,
                tableCtx.reporter,
            )
        val table = assertIs<GfmTableBlock>(tableDoc.document.childList().single())
        assertEquals(2, table.bodyRowCells().size)
    }

    @Test
    fun `blank-line masking falls back cleanly when U+E000 appears in source`() {
        val puaInput = "{@code \uE000\n\nline2}"
        val puaCtx = createDocContext(puaInput)
        val puaDoc =
            CommonMarkParser.parseDocument(
                ExpandedMarkdown.identity(puaInput, 0),
                puaCtx,
                puaCtx.reporter,
            )
        assertJavadocParserIssues("")
        val puaPara = assertIs<Paragraph>(puaDoc.document.childList().single())
        val puaTag = assertIs<JavadocInlineTagNode>(puaPara.childList().single())
        assertEquals("\uE000\n\nline2", (puaTag.inlineTag.content as JavadocText).contents)
    }
}
