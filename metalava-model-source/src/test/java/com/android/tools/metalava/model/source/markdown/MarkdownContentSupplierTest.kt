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
import com.android.tools.metalava.model.source.doc.BaseDocCommentTest
import com.android.tools.metalava.model.source.doc.LabeledRefTagData
import com.android.tools.metalava.model.source.doc.ParamTagData
import com.android.tools.metalava.model.source.doc.TagTypes
import com.android.tools.metalava.model.source.doc.TestDocCommentContext
import com.android.tools.metalava.model.source.doc.ThrowsTagData
import java.io.PrintWriter
import java.io.StringWriter
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import org.junit.Test

/** Direct unit tests for [MarkdownContentSupplier]. */
class MarkdownContentSupplierTest : BaseDocCommentTest() {
    private fun renderHtml(content: MarkdownContent, context: TestDocCommentContext): String {
        val sw = StringWriter()
        PrintWriter(sw).use { writer -> MarkdownHtmlPrinter(writer, context).print(content) }
        return sw.toString()
    }

    @Test
    fun `defers Stage 2 parsing until content is accessed and preserves single-line and CRLF offsets`() {
        val raw =
            "    /// Single [Bad1##frag]\r\n" + "    /// Second\r\n" + "    ///   line [Bad2##frag]"
        val stripIndent = NormalizedMarkdownText.computeStripIndent(raw)
        val context = createDocContext(raw)

        val singleLineEnd = raw.indexOf("\r\n")
        val singleSupplier =
            MarkdownContentSupplier(
                context = context,
                rawReporter = context.reporter,
                rawText = raw,
                startInclusive = 0,
                endExclusive = singleLineEnd,
                stripIndent = stripIndent,
            )
        val multiStart = singleLineEnd + 2
        val multiSupplier =
            MarkdownContentSupplier(
                context = context,
                rawReporter = context.reporter,
                rawText = raw,
                startInclusive = multiStart,
                endExclusive = raw.length,
                stripIndent = stripIndent,
            )

        // Lazy: constructing suppliers emits no diagnostics.
        assertJavadocParserIssues("")
        assertEquals("<<    /// Single [Bad1##frag]>>", singleSupplier.toString())

        val first = assertIs<MarkdownContent>(singleSupplier.content)
        assertSame(first, singleSupplier.content)
        assertNotNull(multiSupplier.content)

        assertJavadocParserIssues(
            """
                1:17: Malformed reference `Bad1##frag`, URI fragment reference requires a label [MalformedDocReference]
                3:17: Malformed reference `Bad2##frag`, URI fragment reference requires a label [MalformedDocReference]
            """
        )
    }

    @Test
    fun `extracts structured TagData before CommonMark parsing for param, throws, and multi-line see`() {
        val raw =
            """
                /// @param <T> **bold** type param
                /// @param x
                ///   - first
                ///   - second
                /// @throws IOException if `x` < 0
                /// @see Foo#bar(
                ///     int a,
                ///     int b)
            """
                .trimIndent()
        val stripIndent = NormalizedMarkdownText.computeStripIndent(raw)
        val context = createDocContext(raw)

        fun supplierFor(startMarker: String, endMarker: String? = null): MarkdownContentSupplier {
            val start = raw.indexOf(startMarker)
            val end = if (endMarker != null) raw.indexOf(endMarker) else raw.length
            return MarkdownContentSupplier(
                context = context,
                rawReporter = context.reporter,
                rawText = raw,
                startInclusive = start,
                endExclusive = end,
                stripIndent = stripIndent,
            )
        }

        val typeParamResult =
            assertNotNull(supplierFor("<T>", "/// @param x").supplyExtractedContent(TagTypes.PARAM))
        assertEquals(ParamTagData("<T>", 0), typeParamResult.tagData)
        assertEquals(
            "<strong>bold</strong> type param",
            renderHtml(assertIs<MarkdownContent>(typeParamResult.remainder), context),
        )

        val listParamResult =
            assertNotNull(supplierFor("x\n", "/// @throws").supplyExtractedContent(TagTypes.PARAM))
        assertEquals(ParamTagData("x", 0), listParamResult.tagData)
        assertEquals(
            "<ul>\n * <li>first</li>\n * <li>second</li>\n * </ul>",
            renderHtml(assertIs<MarkdownContent>(listParamResult.remainder), context),
        )

        val throwsResult =
            assertNotNull(
                supplierFor("IOException", "/// @see")
                    .supplyExtractedContent(TagTypes.tagTypeOf("throws"))
            )
        assertIs<ThrowsTagData>(throwsResult.tagData)
        assertEquals(
            "if <code>x</code> &lt; 0",
            renderHtml(assertIs<MarkdownContent>(throwsResult.remainder), context),
        )

        val seeResult =
            assertNotNull(supplierFor("Foo#bar(").supplyExtractedContent(TagTypes.tagTypeOf("see")))
        assertIs<LabeledRefTagData>(seeResult.tagData)
        assertNull(seeResult.remainder)

        // Blank slice returns null.
        val blankSupplier =
            MarkdownContentSupplier(
                context = context,
                rawReporter = context.reporter,
                rawText = "///   ",
                startInclusive = 0,
                endExclusive = 6,
                stripIndent = 0,
            )
        assertNull(blankSupplier.content)
        assertNull(blankSupplier.supplyExtractedContent(TagTypes.PARAM))
    }

    @Test
    fun `applies continuationDedentColumns and evaluates inline @if during Stage 2`() {
        val raw =
            """
                /// @if (flag(test.Flags.ON)) {
                ///     :@return first.
                ///
                ///     {@if (flag(test.Flags.ON)) {second *em*.}}
                /// }
            """
                .trimIndent()
        val stripIndent = NormalizedMarkdownText.computeStripIndent(raw)
        val context =
            createDocContext(raw, flagActions = mapOf("test.Flags.ON" to ApiFlagAction.KEEP))
        val supplier =
            MarkdownContentSupplier(
                context = context,
                rawReporter = context.reporter,
                rawText = raw,
                startInclusive = raw.indexOf("first."),
                endExclusive = raw.indexOf("/// }"),
                stripIndent = stripIndent,
                continuationDedentColumns = 4,
            )
        val parsed = assertIs<MarkdownContent>(supplier.content)
        assertEquals("<p>first.</p>\n * <p>second <em>em</em>.</p>", renderHtml(parsed, context))
    }

    @Test
    fun `single-line slice at line start honors continuationDedentColumns`() {
        val raw = "///     value"
        val context = createDocContext(raw)
        val supplier =
            MarkdownContentSupplier(
                context = context,
                rawReporter = context.reporter,
                rawText = raw,
                startInclusive = 0,
                endExclusive = raw.length,
                stripIndent = 1,
                continuationDedentColumns = 4,
            )
        val parsed = assertIs<MarkdownContent>(supplier.content)
        assertEquals("value", renderHtml(parsed, context))
    }
}
