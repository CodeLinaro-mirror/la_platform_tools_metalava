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

import com.android.tools.metalava.model.api.flags.FlagState
import com.android.tools.metalava.model.source.doc.DocumentationIssueReporter
import com.android.tools.metalava.model.source.javadoc.FlagStateSpan
import com.android.tools.metalava.model.source.javadoc.flagStateForRange
import com.android.tools.metalava.model.source.javadoc.shiftFrom
import com.android.tools.metalava.reporter.Issues.Issue

/**
 * Piecewise linear offset map from expanded Markdown offsets back to normalized Markdown offsets
 * (which in turn map back to raw `///` offsets via [NormalizedMarkdownText.toRawOffset]).
 *
 * When no `{@if}` expansion occurred, [isIdentity] is `true` and [toNormalizedOffset] computes
 * `baseNormalizedOffset + expandedOffset` in `O(1)` with zero array allocation.
 */
internal class ExpandedOffsetMap
private constructor(
    /** `true` when no `{@if}` expansion altered offsets, enabling `O(1)` linear mapping. */
    private val isIdentity: Boolean,

    /** Starting 0-based normalized offset corresponding to expanded offset `0`. */
    private val baseNormalizedOffset: Int,

    /** Packed triples `[expandedStart, normalizedStart, length]` sorted by `expandedStart`. */
    private val segments: IntArray,
) {
    /** Map a 0-based character offset in expanded Markdown text back to its normalized offset. */
    fun toNormalizedOffset(expandedOffset: Int): Int {
        val clamped = expandedOffset.coerceAtLeast(0)
        if (isIdentity) return baseNormalizedOffset + clamped
        if (segments.isNotEmpty() && clamped < segments[0]) return baseNormalizedOffset
        return lookupPackedSegmentOffset(segments, clamped, baseNormalizedOffset)
    }

    /**
     * Return a shifted [ExpandedOffsetMap] for a suffix slice starting at [fromIndex] in the
     * expanded text (used after pre-Markdown block-tag `TagData` extraction consumes a prefix).
     */
    fun slice(fromIndex: Int): ExpandedOffsetMap {
        if (fromIndex <= 0) return this
        if (isIdentity) {
            return ExpandedOffsetMap(
                isIdentity = true,
                baseNormalizedOffset = baseNormalizedOffset + fromIndex,
                segments = EMPTY_INT_ARRAY,
            )
        }
        val out = IntArray(segments.size)
        var outSize = 0
        val count = segments.size / 3
        for (i in 0 until count) {
            val expStart = segments[i * 3]
            val normStart = segments[i * 3 + 1]
            val len = segments[i * 3 + 2]
            val expEnd = expStart + len
            if (expEnd <= fromIndex) continue
            val delta = (fromIndex - expStart).coerceAtLeast(0)
            out[outSize++] = expStart + delta - fromIndex
            out[outSize++] = normStart + delta
            out[outSize++] = len - delta
        }
        return ExpandedOffsetMap(
            isIdentity = false,
            baseNormalizedOffset = toNormalizedOffset(fromIndex),
            segments = out.copyOf(outSize),
        )
    }

    /**
     * Wrap [normalizedReporter] so diagnostics reported at offsets in expanded Markdown text are
     * mapped back to normalized offsets (and through [NormalizedMarkdownText] to exact raw
     * offsets).
     */
    fun wrapReporter(normalizedReporter: DocumentationIssueReporter): DocumentationIssueReporter =
        object : DocumentationIssueReporter {
            override fun report(issue: Issue, message: String, charOffset: Int) {
                normalizedReporter.report(issue, message, toNormalizedOffset(charOffset))
            }
        }

    companion object {
        /** Shared empty segment array reused by identity offset maps to avoid allocation. */
        private val EMPTY_INT_ARRAY = IntArray(0)

        /** Create a zero-allocation identity offset map anchored at [baseNormalizedOffset]. */
        fun identity(baseNormalizedOffset: Int): ExpandedOffsetMap =
            ExpandedOffsetMap(
                isIdentity = true,
                baseNormalizedOffset = baseNormalizedOffset,
                segments = EMPTY_INT_ARRAY,
            )

        /**
         * Create a piecewise offset map from sorted, non-overlapping packed `[expStart, normStart,
         * len]` triples (typically contiguous from expanded offset `0`; offsets preceding the first
         * segment map to [baseNormalizedOffset]).
         */
        fun piecewise(baseNormalizedOffset: Int, segments: IntArray): ExpandedOffsetMap =
            ExpandedOffsetMap(
                isIdentity = false,
                baseNormalizedOffset = baseNormalizedOffset,
                segments = segments,
            )
    }
}

/**
 * Result of expanding conditional `{@if}` tags in a normalized Markdown slice before CommonMark
 * block and inline parsing.
 */
internal class ExpandedMarkdown(
    /**
     * Expanded Markdown text with active `{@if}` branches spliced in and inactive branches omitted.
     */
    val text: String,

    /**
     * Sorted, non-overlapping [FlagStateSpan]s covering ranges emitted by active `{@if}` branches.
     */
    val flagStateSpans: List<FlagStateSpan>,

    /** Piecewise offset mapping from [text] back to the normalized Markdown source text. */
    val offsetMap: ExpandedOffsetMap,
) {
    /**
     * Return the [FlagState] guarding every character in `[startInclusive, endExclusive)`, or
     * [FlagState.NONE] if any character in the range is unguarded.
     */
    fun flagStateForRange(startInclusive: Int, endExclusive: Int): FlagState =
        flagStateSpans.flagStateForRange(startInclusive, endExclusive)

    /**
     * Return a suffix [ExpandedMarkdown] starting at [fromIndex] with shifted [flagStateSpans] and
     * [offsetMap].
     */
    fun slice(fromIndex: Int): ExpandedMarkdown {
        if (fromIndex <= 0) return this
        if (fromIndex >= text.length) {
            return ExpandedMarkdown(
                text = "",
                flagStateSpans = emptyList(),
                offsetMap = offsetMap.slice(text.length),
            )
        }
        val shiftedSpans = flagStateSpans.shiftFrom(fromIndex)
        return ExpandedMarkdown(
            text = text.substring(fromIndex),
            flagStateSpans = shiftedSpans,
            offsetMap = offsetMap.slice(fromIndex),
        )
    }

    companion object {
        /** Zero-copy fast-path result when no `{@if` tag appears in the slice. */
        fun identity(sliceText: String, baseNormalizedOffset: Int): ExpandedMarkdown =
            ExpandedMarkdown(
                text = sliceText,
                flagStateSpans = emptyList(),
                offsetMap = ExpandedOffsetMap.identity(baseNormalizedOffset),
            )
    }
}
