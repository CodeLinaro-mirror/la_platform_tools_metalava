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
import kotlin.test.assertEquals
import kotlin.test.assertIs
import org.commonmark.node.BlockQuote
import org.commonmark.node.HtmlBlock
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
        assertJavadocParserIssues("")
        return content to context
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
