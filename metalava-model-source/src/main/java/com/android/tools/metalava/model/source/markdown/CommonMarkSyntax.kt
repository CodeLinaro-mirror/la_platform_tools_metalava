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

/**
 * Map [offset] using binary search over packed `[dstStart, srcStart, length]` triples in [segments]
 * sorted by `dstStart`.
 *
 * Returns [fallback] when [segments] has no triples, clamps offsets in a gap or past the end to the
 * nearest preceding segment's exclusive source end, and clamps offsets before the first segment to
 * the first segment's source start.
 */
internal fun lookupPackedSegmentOffset(segments: IntArray, offset: Int, fallback: Int): Int {
    val count = segments.size / 3
    if (count == 0) return fallback
    var lo = 0
    var hi = count - 1
    while (lo <= hi) {
        val mid = (lo + hi) ushr 1
        val segDstStart = segments[mid * 3]
        val segLen = segments[mid * 3 + 2]
        when {
            offset < segDstStart -> hi = mid - 1
            offset >= segDstStart + segLen -> lo = mid + 1
            else -> return segments[mid * 3 + 1] + (offset - segDstStart)
        }
    }

    // Between segments or past the end: clamp to the nearest preceding segment's end.
    return if (hi >= 0) {
        segments[hi * 3 + 1] + segments[hi * 3 + 2]
    } else {
        segments[1]
    }
}

/**
 * Find the exclusive end offset of the line containing [from] in [text] (stopping at `\n`, `\r`, or
 * [limit]).
 */
internal fun findLineEnd(text: String, from: Int, limit: Int = text.length): Int {
    var i = from
    while (i < limit && text[i] != '\n' && text[i] != '\r') {
        i++
    }
    return i
}

/** Return `true` if [c] is CommonMark ASCII whitespace (` `, `\t`, `\n`, `\r`, `\u000C`). */
internal fun isMarkdownWhitespace(c: Char): Boolean =
    c == ' ' || c == '\t' || c == '\n' || c == '\r' || c == '\u000C'
