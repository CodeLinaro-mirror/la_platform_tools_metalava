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
import com.android.tools.metalava.model.source.javadoc.JavadocText
import com.android.tools.metalava.model.source.markdown.GfmTableBlock.TableAlignment
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import org.commonmark.node.BlockQuote
import org.commonmark.node.Code
import org.commonmark.node.Heading
import org.commonmark.node.Node
import org.commonmark.node.Paragraph
import org.commonmark.node.Text
import org.junit.Test

class GfmTableBlockParserTest : BaseDocCommentTest() {
    private fun parseDoc(
        rawMarkdown: String,
        expectedIssues: String = "",
    ): Pair<NormalizedMarkdownText, MarkdownContent> {
        val raw = rawMarkdown.trimIndent()
        val norm = NormalizedMarkdownText.normalize(raw)
        val context = createDocContext(raw)
        val expanded = ExpandedMarkdown.identity(norm.text, baseNormalizedOffset = 0)
        val content =
            CommonMarkParser.parseDocument(
                expandedMarkdown = expanded,
                context = context,
                expandedReporter =
                    expanded.offsetMap.wrapReporter(norm.wrapReporter(context.reporter)),
            )
        assertJavadocParserIssues(expectedIssues)
        return norm to content
    }

    private fun GfmTableBlock.rows(): List<GfmTableRow> = buildList {
        var child = firstChild
        while (child != null) {
            add(assertIs<GfmTableRow>(child))
            child = child.next
        }
    }

    private fun GfmTableRow.cells(): List<GfmTableCell> = buildList {
        var child = firstChild
        while (child != null) {
            add(assertIs<GfmTableCell>(child))
            child = child.next
        }
    }

    private fun Node.collectText(): String = buildString {
        var child = firstChild
        while (child != null) {
            when (child) {
                is Text -> append(child.literal)
                is Code -> append("`${child.literal}`")
                is JavadocInlineTagNode -> {
                    val body = (child.inlineTag.content as? JavadocText)?.contents ?: ""
                    append("{@${child.inlineTag.tagType.name}:$body}")
                }
                else -> append(child.collectText())
            }
            child = child.next
        }
    }

    @Test
    fun `parses delimiter alignments, rejects invalid delimiters, and normalizes row widths`() {
        val (norm, content) =
            parseDoc(
                """
                    /// | None | Left | Center | Right |
                    /// | --- | :--- | :---: | ---: |
                    /// | a | b |
                    /// | 1 | 2 | 3 | 4 | extra |
                """
            )
        val table = assertIs<GfmTableBlock>(content.document.firstChild)
        assertNull(table.next)
        assertEquals(
            listOf(
                TableAlignment.NONE,
                TableAlignment.LEFT,
                TableAlignment.CENTER,
                TableAlignment.RIGHT,
            ),
            table.alignments,
        )
        // Table source span must begin on the header row, not the delimiter row.
        assertEquals(norm.text.indexOf("| None |"), table.expandedSourceRange().first)

        val rows = table.rows()
        assertEquals(3, rows.size)
        assertEquals(
            listOf("None", "Left", "Center", "Right"),
            rows[0].cells().map { it.collectText() }
        )
        assertEquals(listOf("a", "b", "", ""), rows[1].cells().map { it.collectText() })
        assertEquals(listOf("1", "2", "3", "4"), rows[2].cells().map { it.collectText() })

        val invalidTables =
            listOf(
                "/// a b\n/// --- ---",
                "/// | a | b | c |\n/// | --- || --- |",
                "/// | a |\n/// | : |",
                "/// | a | b |\n/// | --- |",
            )
        for (invalid in invalidTables) {
            val (_, invalidDoc) = parseDoc(invalid)
            assertIs<Paragraph>(invalidDoc.document.firstChild, "Expected paragraph for:\n$invalid")
        }
    }

    @Test
    fun `keeps pipes inside code spans and balanced inline tags and splits on unclosed or escaped delimiters`() {
        val (_, content) =
            parseDoc(
                """
                    /// | First | Second |
                    /// | --- | --- |
                    /// | `a | b` | ``c | d`` |
                    /// | {@code x | y} | ok |
                    /// | `unclosed | split |
                    /// | {@code unclosed | split |
                    /// | \`escaped | split |
                    /// | \{@code x | split |
                """,
                expectedIssues = "6:7: unclosed inline '@code' tag [UnclosedInlineTag]",
            )
        val table = assertIs<GfmTableBlock>(content.document.firstChild)
        val rows = table.rows().drop(1).map { row -> row.cells().map { it.collectText() } }
        assertEquals(listOf("`a | b`", "`c | d`"), rows[0])
        assertEquals(listOf("{@code:x | y}", "ok"), rows[1])
        assertEquals(listOf("`unclosed", "split"), rows[2])
        assertEquals(listOf("{@code:unclosed}", "split"), rows[3])
        assertEquals(listOf("`escaped", "split"), rows[4])
        assertEquals(listOf("{@code x", "split"), rows[5])
    }

    @Test
    fun `handles backslash parity before pipes, blockquotes, and preceding paragraph lines`() {
        val (_, parityDoc) =
            parseDoc(
                """
                    /// | A | B |
                    /// | --- | --- |
                    /// | x\|y | p |
                    /// | x\\|y | dropped |
                    /// | x\\\|y | q |
                """
            )
        val parityRows =
            assertIs<GfmTableBlock>(parityDoc.document.firstChild).rows().drop(1).map { row ->
                row.cells().map { it.collectText() }
            }
        assertEquals(listOf("x|y", "p"), parityRows[0])
        assertEquals(listOf("x\\", "y"), parityRows[1])
        assertEquals(listOf("x\\|y", "q"), parityRows[2])

        val (paraNorm, paraDoc) =
            parseDoc(
                """
                    /// Lead paragraph line.
                    /// | H |
                    /// | --- |
                    /// | v |
                """
            )
        val lead = assertIs<Paragraph>(paraDoc.document.firstChild)
        assertEquals("Lead paragraph line.", lead.collectText())
        val afterParaTable = assertIs<GfmTableBlock>(lead.next)
        assertEquals(paraNorm.text.indexOf("| H |"), afterParaTable.expandedSourceRange().first)

        val (_, quoteDoc) =
            parseDoc(
                """
                    /// > | H |
                    /// > | --- |
                    /// > | v |
                """
            )
        val quote = assertIs<BlockQuote>(quoteDoc.document.firstChild)
        assertNotNull(assertIs<GfmTableBlock>(quote.firstChild))

        // GFM §4.10 allows a 1-column table header without outer pipes when the delimiter has `|`.
        val (_, singleColNoPipe) = parseDoc("/// Header\n/// | --- |\n/// val")
        val singleColTable = assertIs<GfmTableBlock>(singleColNoPipe.document.firstChild)
        assertEquals(listOf(TableAlignment.NONE), singleColTable.alignments)
        assertEquals(
            listOf(listOf("Header"), listOf("val")),
            singleColTable.rows().map { row -> row.cells().map { it.collectText() } },
        )
        // Without a pipe in the delimiter row, `---` remains a Setext heading underline.
        val (_, setextDoc) = parseDoc("/// Header\n/// ---")
        assertIs<Heading>(setextDoc.document.firstChild)

        // Blockquote prefix followed by a tab partially consumed at column 2 preserves exact cell
        // source offsets (covering `tabExtraSpaces` / `state.nextNonSpaceIndex`).
        val (tabQuoteNorm, tabQuoteDoc) = parseDoc("/// >\t| H |\n/// >\t| --- |\n/// >\t| val |")
        val tabQuote = assertIs<BlockQuote>(tabQuoteDoc.document.firstChild)
        val tabTable = assertIs<GfmTableBlock>(tabQuote.firstChild)
        val valCell = tabTable.rows()[1].cells()[0]
        val valText = assertIs<Text>(valCell.firstChild)
        assertEquals("val", valText.literal)
        assertEquals(tabQuoteNorm.text.indexOf("val"), valText.expandedSourceRange().first)
    }

    @Test
    fun `stops table on interrupting blocks and continues on non-interrupting lines`() {
        val interruptingLines =
            listOf(
                "> quote",
                "# Heading",
                "---",
                "***",
                "___",
                "```",
                "~~~",
                "<pre>",
                "<!-- comment -->",
                "<?xml version=\"1.0\"?>",
                "<!DOCTYPE html>",
                "<![CDATA[x]]>",
                "<div>",
                "</div>",
                "<p/>",
                "- item",
                "1. item",
            )
        for (line in interruptingLines) {
            val (_, doc) = parseDoc("/// | H |\n/// | --- |\n/// | v |\n/// $line")
            val table = assertIs<GfmTableBlock>(doc.document.firstChild, "line=$line")
            assertEquals(2, table.rows().size, "Expected interruption on: $line")
            assertNotNull(table.next, "Expected sibling block after interruption on: $line")
        }

        val continuingLines =
            listOf(
                "    indented",
                "2. item",
                "-",
                "<span>inline</span>",
                "```info`tick",
            )
        for (line in continuingLines) {
            val (_, doc) = parseDoc("/// | H |\n/// | --- |\n/// | v |\n/// $line")
            val table = assertIs<GfmTableBlock>(doc.document.firstChild, "line=$line")
            assertEquals(3, table.rows().size, "Expected continuation on: $line")
            assertNull(table.next, "Expected no sibling block on: $line")
        }
    }

    @Test
    fun `matchListItemMarker enforces sameListDelimiter, padding clamp, and 9-digit limit`() {
        val ordered2 = "2. item"
        assertNull(
            matchListItemMarker(
                LineCursor(ordered2, 0, ordered2.length),
                interruptingParagraph = true
            )
        )
        val sameDelim =
            matchListItemMarker(
                LineCursor(ordered2, 0, ordered2.length),
                interruptingParagraph = true,
                sameListDelimiter = '.',
            )
        assertNotNull(sameDelim)
        assertEquals('.', sameDelim.markerChar)

        val widePadding = "-     indentedCode"
        val wideMarker =
            matchListItemMarker(
                LineCursor(widePadding, 0, widePadding.length),
                interruptingParagraph = false
            )
        assertNotNull(wideMarker)
        assertEquals(1, wideMarker.padding)

        val nineDigits = "123456789. ok"
        assertNotNull(
            matchListItemMarker(
                LineCursor(nineDigits, 0, nineDigits.length),
                interruptingParagraph = false
            )
        )
        val tenDigits = "1234567890. tooLong"
        assertNull(
            matchListItemMarker(
                LineCursor(tenDigits, 0, tenDigits.length),
                interruptingParagraph = false
            )
        )
    }
}
