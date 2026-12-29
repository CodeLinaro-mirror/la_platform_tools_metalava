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

import com.android.tools.metalava.model.source.SourceModelIssues
import com.android.tools.metalava.model.source.doc.DocumentationIssueReporter
import com.android.tools.metalava.reporter.Issues
import kotlin.test.assertEquals
import org.junit.Test

class MarkdownNormalizerTest {
    @Test
    fun `empty input normalizes to empty text`() {
        val norm = NormalizedMarkdownText.normalize("")
        assertEquals("", norm.text)
        assertEquals(0, norm.toRawOffset(0))
    }

    @Test
    fun `single and multi-line slash stripping and stripIndent`() {
        // Matches PSI/Turbine raw text for an indented member comment: line 1 starts at `///`,
        // subsequent lines have leading indentation before `///`.
        val raw =
            "///   First line\n" +
                "    ///     Indented line\n" +
                "    ///\n" +
                "    ///   Trailing spaces  \n" +
                "    ///   Last line"

        val norm = NormalizedMarkdownText.normalize(raw)
        assertEquals(
            "First line\n  Indented line\n\nTrailing spaces  \nLast line",
            norm.text,
        )

        // Verify exact character-by-character raw offset mapping for every non-newline char.
        for (normIdx in norm.text.indices) {
            val ch = norm.text[normIdx]
            val rawIdx = norm.toRawOffset(normIdx)
            if (ch == '\n') {
                assertEquals('\n', raw[rawIdx], "Newline mismatch at normIdx=$normIdx")
            } else {
                assertEquals(ch, raw[rawIdx], "Char mismatch at normIdx=$normIdx -> rawIdx=$rawIdx")
            }
        }
    }

    @Test
    fun `four slashes preserve the fourth slash`() {
        val raw = "////heading\n/// normal"
        val norm = NormalizedMarkdownText.normalize(raw)

        // Line 0 has 0 spaces after `///` (`/heading`), so minIndent is 0.
        assertEquals("/heading\n normal", norm.text)
        assertEquals('/', raw[norm.toRawOffset(0)])
        assertEquals('h', raw[norm.toRawOffset(1)])
        assertEquals('n', raw[norm.toRawOffset(norm.text.indexOf('n'))])
    }

    @Test
    fun `CRLF and CR line endings map offsets accurately`() {
        val raw = "/// Line 1\r\n    ///   Line 2\r    ///\r\n    /// Line 3"
        val norm = NormalizedMarkdownText.normalize(raw)
        assertEquals("Line 1\n  Line 2\n\nLine 3", norm.text)

        assertEquals(raw.indexOf("Line 1"), norm.toRawOffset(norm.text.indexOf("Line 1")))
        assertEquals(raw.indexOf("Line 2"), norm.toRawOffset(norm.text.indexOf("Line 2")))
        assertEquals(raw.indexOf("Line 3"), norm.toRawOffset(norm.text.indexOf("Line 3")))

        // Blank line offset points right after `///` on the blank line.
        val blankLineNormOffset = norm.text.indexOf("\n\n") + 1
        val blankLineRawSlashEnd = raw.indexOf("///\r\n") + 3
        assertEquals(blankLineRawSlashEnd, norm.toRawOffset(blankLineNormOffset))
    }

    @Test
    fun `all blank lines preserve whitespace when stripIndent is zero`() {
        val raw = "///\n    ///   \n    ///"
        val norm = NormalizedMarkdownText.normalize(raw)
        assertEquals("\n   \n", norm.text)
    }

    @Test
    fun `whitespace-only lines strip up to stripIndent matching JavaTokenizer`() {
        val raw = "///   ```\n///     \n///  \n///   x\n///   ```"
        val norm = NormalizedMarkdownText.normalize(raw)
        assertEquals("```\n  \n\nx\n```", norm.text)
    }

    @Test
    fun `IntArrayList with zero initial capacity grows on add`() {
        val list = IntArrayList(initialCapacity = 0)
        list.add(7)
        list.add(11)
        assertEquals(2, list.size)
        assertEquals(listOf(7, 11), list.toIntArray().toList())
    }

    @Test
    fun `wrapReporter translates normalized offsets to raw offsets`() {
        val raw = "///   Hello\n    ///   @bad"
        val norm = NormalizedMarkdownText.normalize(raw)
        val reportedOffsets = mutableListOf<Int>()
        val rawReporter =
            object : DocumentationIssueReporter {
                override fun report(issue: Issues.Issue, message: String, charOffset: Int) {
                    reportedOffsets.add(charOffset)
                }
            }
        val wrapped = norm.wrapReporter(rawReporter)

        val normAtOffset = norm.text.indexOf("@bad")
        wrapped.report(SourceModelIssues.INVALID_JAVADOC, "bad", normAtOffset)

        assertEquals(listOf(raw.indexOf("@bad")), reportedOffsets)
    }

    @Test
    fun `computeStripIndent and normalizeSlice handle mid-line start and CRLF offsets`() {
        val raw =
            "    /// Main summary.\r\n" +
                "    ///\r\n" +
                "    /// @param x First line\r\n" +
                "    ///   continued [Bad]\r\n" +
                "    /// Last line"

        val stripIndent = NormalizedMarkdownText.computeStripIndent(raw)
        assertEquals(1, stripIndent)

        // Mid-line slice starting at `x First line` (`firstLineHasPrefix = false`).
        val paramStart = raw.indexOf("x First")
        val paramEnd = raw.indexOf("\r\n    /// Last")
        val slice =
            NormalizedMarkdownText.normalizeSlice(
                rawText = raw,
                startInclusive = paramStart,
                endExclusive = paramEnd,
                stripIndent = stripIndent,
                firstLineHasPrefix = false,
            )
        assertEquals("x First line\n  continued [Bad]", slice.text)
        assertEquals(raw.indexOf("x First"), slice.toRawOffset(0))
        assertEquals(raw.indexOf("[Bad]"), slice.toRawOffset(slice.text.indexOf("[Bad]")))

        // Short-circuit to 0 when a line has 0 spaces after `///` (e.g. `////`).
        assertEquals(0, NormalizedMarkdownText.computeStripIndent("///   indented\n//// four"))
    }

    @Test
    fun `normalizeSlice preserves raw offset for empty slices and clamps stripIndent to first non-space`() {
        val raw = "a".repeat(60)
        val emptySlice =
            NormalizedMarkdownText.normalizeSlice(
                rawText = raw,
                startInclusive = 50,
                endExclusive = 50,
                stripIndent = 0,
                firstLineHasPrefix = false,
            )
        assertEquals("", emptySlice.text)
        assertEquals(50, emptySlice.toRawOffset(0))
        assertEquals(50, emptySlice.toRawOffset(5))

        // Over-large `stripIndent` must stop at the first non-space character rather than
        // truncating content.
        val line = "///  hello"
        val overStripped =
            NormalizedMarkdownText.normalizeSlice(
                rawText = line,
                startInclusive = 0,
                endExclusive = line.length,
                stripIndent = 8,
                firstLineHasPrefix = true,
            )
        assertEquals("hello", overStripped.text)
        assertEquals(line.indexOf("hello"), overStripped.toRawOffset(0))
        assertEquals(
            line.indexOf("hello"),
            findRawLineContentStart(line, 0, line.length, stripIndent = 8),
        )
    }

    @Test
    fun `normalizeSlice continuationDedentColumns dedents indented @if continuation lines and expands split tabs`() {
        val raw =
            "/// Summary.\n" +
                "/// @if (flag(a)) {\n" +
                "///     :@return first.\n" +
                "///\n" +
                "///     second paragraph\n" +
                "///         indentedCode();\n" +
                "/// }"
        val stripIndent = NormalizedMarkdownText.computeStripIndent(raw)
        val descStart = raw.indexOf("first.")
        val descEnd = raw.indexOf("/// }")
        val dedent = computeRawLineLeadingIndent(raw, raw.indexOf(":@return"), stripIndent)
        assertEquals(4, dedent)

        val slice =
            NormalizedMarkdownText.normalizeSlice(
                rawText = raw,
                startInclusive = descStart,
                endExclusive = descEnd,
                stripIndent = stripIndent,
                firstLineHasPrefix = false,
                continuationDedentColumns = dedent,
            )
        assertEquals("first.\n\nsecond paragraph\n    indentedCode();\n", slice.text)
        assertEquals(raw.indexOf("second"), slice.toRawOffset(slice.text.indexOf("second")))
        assertEquals(
            raw.indexOf("indentedCode"),
            slice.toRawOffset(slice.text.indexOf("indentedCode")),
        )

        // Non-multiple-of-4 dedent (2 columns) across a leading tab expands virtual spaces while
        // preserving exact `toRawOffset` on content characters.
        val tabRaw =
            "/// Summary.\n///   :@return first.\n/// \tprose\n///  \t\tcode();\n///   \taligned"
        val tabStrip = NormalizedMarkdownText.computeStripIndent(tabRaw)
        assertEquals(1, tabStrip)
        val tabDedent = computeRawLineLeadingIndent(tabRaw, tabRaw.indexOf(":@return"), tabStrip)
        assertEquals(2, tabDedent)
        val tabSlice =
            NormalizedMarkdownText.normalizeSlice(
                rawText = tabRaw,
                startInclusive = tabRaw.indexOf("first."),
                endExclusive = tabRaw.length,
                stripIndent = tabStrip,
                firstLineHasPrefix = false,
                continuationDedentColumns = tabDedent,
            )
        // Leading `" 		"` is at column 8; dedenting 2 columns places `code();` at column 6
        // (6 virtual spaces rather than `"  	"`, which CommonMark would collapse to column 4).
        assertEquals("first.\n  prose\n      code();\n  aligned", tabSlice.text)
        assertEquals(tabRaw.indexOf("prose"), tabSlice.toRawOffset(tabSlice.text.indexOf("prose")))
        assertEquals(tabRaw.indexOf("code"), tabSlice.toRawOffset(tabSlice.text.indexOf("code")))
        assertEquals(
            tabRaw.indexOf("aligned"),
            tabSlice.toRawOffset(tabSlice.text.indexOf("aligned")),
        )
        // Virtual leading spaces map back to the last expanded leading whitespace character.
        assertEquals(tabRaw.indexOf('\t'), tabSlice.toRawOffset(tabSlice.text.indexOf("  prose")))
    }
}
