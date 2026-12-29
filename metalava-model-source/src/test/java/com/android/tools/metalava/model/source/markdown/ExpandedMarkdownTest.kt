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
import com.android.tools.metalava.model.source.SourceModelIssues
import com.android.tools.metalava.model.source.doc.BaseDocCommentTest
import com.android.tools.metalava.model.source.javadoc.FlagStateSpan
import kotlin.test.assertEquals
import org.junit.Test

class ExpandedMarkdownTest : BaseDocCommentTest() {
    @Test
    fun `identity offset map translates linear offsets and slices without allocating`() {
        val map = ExpandedOffsetMap.identity(baseNormalizedOffset = 10)
        assertEquals(10, map.toNormalizedOffset(-5))
        assertEquals(10, map.toNormalizedOffset(0))
        assertEquals(17, map.toNormalizedOffset(7))

        val sliced = map.slice(4)
        assertEquals(14, sliced.toNormalizedOffset(0))
        assertEquals(19, sliced.toNormalizedOffset(5))
    }

    @Test
    fun `piecewise offset map translates, slices, and wraps reporter offsets`() {
        // Expanded `[0, 4) -> norm [2, 6)` and `[4, 9) -> norm [20, 25)`.
        val map = ExpandedOffsetMap.piecewise(2, intArrayOf(0, 2, 4, 4, 20, 5))
        assertEquals(2, map.toNormalizedOffset(0))
        assertEquals(5, map.toNormalizedOffset(3))
        assertEquals(20, map.toNormalizedOffset(4))
        assertEquals(24, map.toNormalizedOffset(8))

        val sliced = map.slice(3)
        assertEquals(5, sliced.toNormalizedOffset(0))
        assertEquals(20, sliced.toNormalizedOffset(1))
        assertEquals(23, sliced.toNormalizedOffset(4))

        val raw = "/// 01234567890123456789012345"
        val norm = NormalizedMarkdownText.normalize(raw)
        val ctx = createDocContext(raw)
        val wrapped = sliced.wrapReporter(norm.wrapReporter(ctx.reporter))
        wrapped.report(SourceModelIssues.INVALID_JAVADOC, "mapped", 1)
        // Normalized offset 20 in `/// 0123...` is 1-based column 25.
        assertJavadocParserIssues(
            """
                1:25: mapped [InvalidJavadoc]
            """
        )
    }

    @Test
    fun `flagStateForRange intersects contiguous spans and returns NONE on gaps`() {
        val flagA = FlagState.additionFlag("Flags.A", ApiFlagAction.KEEP)
        val flagAB = flagA combineWith FlagState.additionFlag("Flags.B", ApiFlagAction.KEEP)
        val expanded =
            ExpandedMarkdown(
                text = "aaabbbccc",
                flagStateSpans =
                    listOf(
                        FlagStateSpan(0, 3, flagA),
                        FlagStateSpan(3, 6, flagAB),
                    ),
                offsetMap = ExpandedOffsetMap.identity(0),
            )

        assertEquals(flagA, expanded.flagStateForRange(0, 3))
        assertEquals(flagAB, expanded.flagStateForRange(3, 6))
        // Contiguous spans `[0, 3)` (`{A}`) and `[3, 6)` (`{A, B}`) intersect to `{A}`.
        assertEquals(flagA, expanded.flagStateForRange(1, 5))
        // Uncovered suffix `[6, 9)` yields NONE.
        assertEquals(FlagState.NONE, expanded.flagStateForRange(4, 7))
        assertEquals(FlagState.NONE, expanded.flagStateForRange(6, 9))

        val sliced = expanded.slice(2)
        assertEquals("abbbccc", sliced.text)
        assertEquals(flagA, sliced.flagStateForRange(0, 1))
        assertEquals(flagAB, sliced.flagStateForRange(1, 4))
        assertEquals(flagA, sliced.flagStateForRange(0, 4))
        assertEquals(FlagState.NONE, sliced.flagStateForRange(0, 5))

        // Slicing at or past the end returns empty text, no spans, and an end-anchored offset map.
        val endSliced = expanded.slice(expanded.text.length + 3)
        assertEquals("", endSliced.text)
        assertEquals(emptyList(), endSliced.flagStateSpans)
        assertEquals(expanded.text.length, endSliced.offsetMap.toNormalizedOffset(0))

        // Disjoint contiguous spans (`{A}` then `{B}`) and spans separated by an unguarded gap.
        val flagB = FlagState.additionFlag("Flags.B", ApiFlagAction.KEEP)
        val disjointAndGapped =
            ExpandedMarkdown(
                text = "aabb__aa",
                flagStateSpans =
                    listOf(
                        FlagStateSpan(0, 2, flagA),
                        FlagStateSpan(2, 4, flagB),
                        FlagStateSpan(6, 8, flagA),
                    ),
                offsetMap = ExpandedOffsetMap.identity(0),
            )
        assertEquals(FlagState.NONE, disjointAndGapped.flagStateForRange(0, 4))
        assertEquals(FlagState.NONE, disjointAndGapped.flagStateForRange(0, 8))
        assertEquals(flagA, disjointAndGapped.flagStateForRange(6, 8))
    }

    @Test
    fun `lookupPackedSegmentOffset and sliced gapped map clamp boundary offsets`() {
        assertEquals(99, lookupPackedSegmentOffset(intArrayOf(), offset = 5, fallback = 99))

        val gapped = intArrayOf(4, 10, 3, 10, 30, 2)
        // Before the first segment clamps to the first segment's source start.
        assertEquals(10, lookupPackedSegmentOffset(gapped, offset = 1, fallback = 99))
        // Inside the gap `[7, 10)` clamps to the preceding segment's exclusive source end (`13`).
        assertEquals(13, lookupPackedSegmentOffset(gapped, offset = 8, fallback = 99))
        // Past the last segment clamps to the last segment's exclusive source end (`32`).
        assertEquals(32, lookupPackedSegmentOffset(gapped, offset = 20, fallback = 99))

        // Slicing into a gap preserves `toNormalizedOffset(fromIndex)` for offsets before the next
        // remaining segment.
        val map = ExpandedOffsetMap.piecewise(2, gapped)
        assertEquals(2, map.toNormalizedOffset(0))
        val sliced = map.slice(8)
        assertEquals(13, sliced.toNormalizedOffset(0))
        assertEquals(13, sliced.toNormalizedOffset(1))
        assertEquals(30, sliced.toNormalizedOffset(2))
    }
}
