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

import com.android.tools.metalava.model.source.doc.isAsciiLetter
import com.android.tools.metalava.model.source.doc.isHorizontalWhitespace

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
 * Returns `true` if every character in `[start, end)` of [text] is an ASCII space or horizontal
 * tab.
 */
internal fun isBlankAsciiRange(text: String, start: Int, end: Int): Boolean {
    for (i in start until end) {
        if (!isAsciiSpaceOrTab(text[i])) return false
    }
    return true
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

/**
 * Check whether [cursor] (positioned at the first non-space character) starts a CommonMark §4.5
 * opening code fence (`>= 3` backticks with no backtick in the info string, or `>= 3` tildes).
 *
 * Returns `((ch.code.toLong()) shl 32) or count.toLong()` on match, or `-1L` otherwise.
 */
internal fun matchOpeningFenceHeader(cursor: LineCursor): Long {
    val text = cursor.text
    val ch = cursor.peekChar()
    if (ch != '`' && ch != '~') return -1L
    var pos = cursor.offset
    while (pos < cursor.lineEnd && text[pos] == ch) {
        pos++
    }
    val count = pos - cursor.offset
    if (count < 3) return -1L
    if (ch == '`') {
        for (i in pos until cursor.lineEnd) {
            if (text[i] == '`') return -1L
        }
    }
    return (ch.code.toLong() shl 32) or count.toLong()
}

/**
 * Check whether [cursor] (at container start) matches a CommonMark §4.5 closing fence
 * (`0..maxIndent` columns indent, at least [fenceLen] copies of [fenceChar], followed only by ASCII
 * spaces or tabs to end of line). Restores [cursor] before returning.
 */
internal fun isClosingFenceLine(
    cursor: LineCursor,
    fenceChar: Char,
    fenceLen: Int,
    maxIndent: Int = 3,
): Boolean {
    if (cursor.indentToNextNonSpace() > maxIndent) return false
    val saved = cursor.save()
    cursor.advanceToNextNonSpace()
    val text = cursor.text
    var pos = cursor.offset
    while (pos < cursor.lineEnd && text[pos] == fenceChar) {
        pos++
    }
    val count = pos - cursor.offset
    val valid = count >= fenceLen && isBlankAsciiRange(text, pos, cursor.lineEnd)
    cursor.restore(saved)
    return valid
}

/**
 * Return `true` if [cursor] (at the first non-space character) is a CommonMark §4.1 thematic break
 * (`>= 3` matching `*`, `-`, or `_` characters with only ASCII spaces or tabs between them).
 */
internal fun isThematicBreak(cursor: LineCursor): Boolean {
    val text = cursor.text
    val ch = cursor.peekChar()
    if (ch != '*' && ch != '-' && ch != '_') return false
    var count = 0
    for (i in cursor.offset until cursor.lineEnd) {
        val c = text[i]
        when {
            c == ch -> count++
            isAsciiSpaceOrTab(c) -> {}
            else -> return false
        }
    }
    return count >= 3
}

/**
 * Match a [CommonMark §4.3 Setext heading](https://spec.commonmark.org/0.30/#setext-headings)
 * underline (`=+` for level 1 or `-+` for level 2, followed only by ASCII spaces or tabs to end of
 * line) at [cursor], returning `1` for `=`, `2` for `-`, or `0` if not matched.
 *
 * [JEP 467](https://openjdk.org/jeps/467) adopts CommonMark (including both Setext underlined
 * headings and ATX `#`-prefixed headings). Recognizing Setext underlines is also required so a
 * `---` line immediately below a paragraph is treated as a level-2 heading rather than a
 * [thematic break](https://spec.commonmark.org/0.30/#thematic-breaks) (`<hr />`).
 */
internal fun matchSetextUnderline(cursor: LineCursor): Int {
    val text = cursor.text
    val ch = cursor.peekChar()
    if (ch != '=' && ch != '-') return 0
    var pos = cursor.offset
    while (pos < cursor.lineEnd && text[pos] == ch) {
        pos++
    }
    while (pos < cursor.lineEnd && isAsciiSpaceOrTab(text[pos])) {
        pos++
    }
    if (pos < cursor.lineEnd) return 0
    return if (ch == '=') 1 else 2
}

/**
 * Match a [CommonMark §4.2 ATX heading](https://spec.commonmark.org/0.30/#atx-headings) prefix
 * (`#`..`######` followed by space, tab, or end of line) at [cursor], returning the heading level
 * (`1..6`) or `0` if not matched.
 */
internal fun matchAtxHeadingLevel(cursor: LineCursor): Int {
    val text = cursor.text
    if (cursor.peekChar() != '#') return 0
    var pos = cursor.offset
    while (pos < cursor.lineEnd && text[pos] == '#') {
        pos++
    }
    val level = pos - cursor.offset
    return if (level in 1..6 && (pos == cursor.lineEnd || isAsciiSpaceOrTab(text[pos]))) {
        level
    } else {
        0
    }
}

/**
 * Match CommonMark §4.6 HTML block start conditions 1–5 at [cursor] (already positioned at the
 * first non-space character). Returns the HTML block type (`1..5`), or `0` if not matched.
 */
internal fun matchHtmlBlockStartType1To5(cursor: LineCursor): Int {
    val text = cursor.text
    if (cursor.peekChar() != '<') return 0
    val start = cursor.offset
    val end = cursor.lineEnd
    if (start + 1 >= end) return 0

    val second = text[start + 1]

    // Type 2: `<!--`
    if (start + 4 <= end && text.regionMatches(start, "<!--", 0, 4)) return 2

    // Type 3: `<?`
    if (second == '?') return 3

    // Type 5: `<![CDATA[`
    if (start + 9 <= end && text.regionMatches(start, "<![CDATA[", 0, 9)) return 5

    // Type 4: `<!` followed by an ASCII letter (CommonMark 0.31; note that Google3's temporary
    // `02_revert_html_declaration_changes.patch` reverts upstream `commonmark` 0.33.0 Type 4 block
    // matching to uppercase `[A-Z]` only).
    if (second == '!' && start + 2 < end && isAsciiLetter(text[start + 2])) return 4

    // Type 1: `<pre`, `<script`, `<style`, or `<textarea` (case-insensitive) followed by space,
    // tab, `>`, or EOL.
    var nameEnd = start + 1
    while (nameEnd < end && isAsciiLetter(text[nameEnd])) {
        nameEnd++
    }
    if (nameEnd > start + 1) {
        val afterName = if (nameEnd < end) text[nameEnd] else '\n'
        if (
            (afterName == '\n' || isAsciiSpaceOrTab(afterName) || afterName == '>') &&
                (equalsAsciiLower(text, start + 1, nameEnd, "pre") ||
                    equalsAsciiLower(text, start + 1, nameEnd, "script") ||
                    equalsAsciiLower(text, start + 1, nameEnd, "style") ||
                    equalsAsciiLower(text, start + 1, nameEnd, "textarea"))
        ) {
            return 1
        }
    }
    return 0
}

/**
 * Returns `true` if `[start, end)` of [text] satisfies the CommonMark §4.6 closing condition for
 * HTML block [type] (`1..5`).
 */
internal fun matchesHtmlBlockEndType1To5(type: Int, text: String, start: Int, end: Int): Boolean =
    when (type) {
        1 ->
            containsAsciiSubstring(text, start, end, "</pre>", ignoreCase = true) ||
                containsAsciiSubstring(text, start, end, "</script>", ignoreCase = true) ||
                containsAsciiSubstring(text, start, end, "</style>", ignoreCase = true) ||
                containsAsciiSubstring(text, start, end, "</textarea>", ignoreCase = true)
        2 -> containsAsciiSubstring(text, start, end, "-->")
        3 -> containsAsciiSubstring(text, start, end, "?>")
        4 -> containsAsciiSubstring(text, start, end, ">")
        5 -> containsAsciiSubstring(text, start, end, "]]>")
        else -> false
    }

/**
 * Returns `true` if `[start, end)` of [text] contains lowercase ASCII [needle], matching ASCII
 * letters case-insensitively when [ignoreCase] is `true`.
 */
private fun containsAsciiSubstring(
    text: String,
    start: Int,
    end: Int,
    needle: String,
    ignoreCase: Boolean = false,
): Boolean {
    val needleLen = needle.length
    val lastStart = end - needleLen
    if (lastStart < start) return false
    val first = needle[0]
    for (i in start..lastStart) {
        val c = text[i]
        val firstMatches = if (ignoreCase) toAsciiLower(c) == first else c == first
        if (!firstMatches) continue
        var j = 1
        while (j < needleLen) {
            val tc = text[i + j]
            val matches = if (ignoreCase) toAsciiLower(tc) == needle[j] else tc == needle[j]
            if (!matches) break
            j++
        }
        if (j == needleLen) return true
    }
    return false
}

/** Returns `true` if `[start, end)` of [text] equals lowercase ASCII string [lower]. */
private fun equalsAsciiLower(text: String, start: Int, end: Int, lower: String): Boolean {
    val len = lower.length
    if (end - start != len) return false
    for (i in 0 until len) {
        if (toAsciiLower(text[start + i]) != lower[i]) return false
    }
    return true
}

/** Convert an ASCII uppercase letter to lowercase, leaving all other characters unchanged. */
private fun toAsciiLower(c: Char): Char = if (c in 'A'..'Z') (c.code + ('a' - 'A')).toChar() else c

/** Parsed metadata for a matched CommonMark §5.2 bullet or ordered list item marker. */
internal class MatchedListMarker(
    /** Bullet character (`-`, `+`, `*`) or ordered delimiter (`.` or `)`). */
    val markerChar: Char,

    /** Visual column immediately after the marker token, before separator whitespace. */
    val afterMarkerCol: Int,

    /** Separator padding columns consumed after the marker (`1..4`). */
    val padding: Int,

    /** `true` if only ASCII spaces or tabs follow the marker on the opening line. */
    val isBlankAfterMarker: Boolean,
)

/**
 * Match a CommonMark §5.2 bullet or ordered list item marker at [cursor] (already positioned at the
 * first non-space character). On match, advances [cursor] past the marker and its separator
 * space(s) and returns [MatchedListMarker]; otherwise restores [cursor] and returns `null`.
 *
 * When [interruptingParagraph] is `true`, CommonMark §5.2 forbids empty items and ordered items not
 * starting at `1` unless the candidate marker's delimiter matches [sameListDelimiter] (starting a
 * sibling item in the same open list).
 */
internal fun matchListItemMarker(
    cursor: LineCursor,
    interruptingParagraph: Boolean,
    sameListDelimiter: Char = '\u0000',
): MatchedListMarker? {
    val saved = cursor.save()
    val text = cursor.text
    val ch = cursor.peekChar()
    val isOrdered: Boolean
    val markerChar: Char
    val startNumber: Int
    val markerLen: Int
    if (ch == '-' || ch == '+' || ch == '*') {
        isOrdered = false
        markerChar = ch
        startNumber = 1
        markerLen = 1
    } else if (ch in '0'..'9') {
        var value = 0
        var pos = cursor.offset
        while (pos < cursor.lineEnd && text[pos] in '0'..'9' && pos - cursor.offset < 9) {
            value = value * 10 + (text[pos] - '0')
            pos++
        }
        if (pos >= cursor.lineEnd || (text[pos] != '.' && text[pos] != ')')) {
            return null
        }
        isOrdered = true
        markerChar = text[pos]
        startNumber = value
        markerLen = (pos - cursor.offset) + 1
    } else {
        return null
    }

    cursor.advanceChars(markerLen)
    val afterMarkerCol = cursor.column

    // Marker must be followed by space, tab, or EOL.
    if (!cursor.isAtEnd && !isAsciiSpaceOrTab(cursor.peekChar())) {
        cursor.restore(saved)
        return null
    }

    // CommonMark §5.2: an empty list item or an ordered list not starting with 1 cannot interrupt a
    // paragraph, except when starting a sibling item in the same open list.
    val isBlankAfterMarker = cursor.isBlankFromHere()
    val effectiveInterrupting = interruptingParagraph && markerChar != sameListDelimiter
    if (effectiveInterrupting && (isBlankAfterMarker || (isOrdered && startNumber != 1))) {
        cursor.restore(saved)
        return null
    }

    val spacesAfterMarker = cursor.indentToNextNonSpace()
    val padding =
        if (isBlankAfterMarker || spacesAfterMarker >= 5) {
            cursor.advanceSpacesUpTo(1)
            1
        } else {
            cursor.advanceSpacesUpTo(spacesAfterMarker)
            spacesAfterMarker
        }
    return MatchedListMarker(
        markerChar = markerChar,
        afterMarkerCol = afterMarkerCol,
        padding = padding,
        isBlankAfterMarker = isBlankAfterMarker,
    )
}

/**
 * Check if [offset] in [text] starts `{@if` (with no whitespace between `{@` and `if`, matching
 * [com.android.tools.metalava.model.source.javadoc.JavadocLexer], and requiring a non-identifier
 * character after `if`), returning the offset right after `if` or `-1`.
 */
internal fun matchInlineIfTagStart(text: String, offset: Int, limit: Int): Int =
    if (
        offset + 4 <= limit &&
            text[offset] == '{' &&
            text[offset + 1] == '@' &&
            text[offset + 2] == 'i' &&
            text[offset + 3] == 'f' &&
            (offset + 4 == limit || !text[offset + 4].isJavaIdentifierPart())
    ) {
        offset + 4
    } else {
        -1
    }

/**
 * Advance through a parenthesized `@if (<expr>)` condition in `[start, limit)` of [text] starting
 * from [initialState] (`-1` when awaiting the opening `(`, or `> 0` for the active parenthesis
 * nesting depth).
 *
 * Tracks nested `()` and skips double-quoted string literals (with `\"` / `\\` escapes, terminated
 * by `\n` or `\r`). Stops before unquoted `{`, `}`, or [limit], resetting state to `0` on `{` or
 * `}` (or when a non-`(` follows optional horizontal whitespace in state `-1`).
 *
 * Returns the updated `(offset, state)` packed as `(offset.toLong() shl 32) or (state.toLong() and
 * 0xFFFF_FFFFL)`.
 */
internal fun advanceIfConditionParens(
    text: String,
    start: Int,
    limit: Int,
    initialState: Int,
): Long {
    var p = start
    var state = initialState
    if (state == -1) {
        while (p < limit && isHorizontalWhitespace(text[p])) {
            p++
        }
        if (p < limit) {
            if (text[p] != '(') {
                state = 0
            } else {
                p++
                state = 1
            }
        }
    }
    while (p < limit && state > 0) {
        when (text[p]) {
            '(' -> {
                state++
                p++
            }
            ')' -> {
                state--
                p++
            }
            '"' -> {
                p++
                while (p < limit) {
                    val sc = text[p]
                    if (sc == '"') {
                        p++
                        break
                    } else if (sc == '\n' || sc == '\r') {
                        break
                    } else if (sc == '\\') {
                        p++
                        if (p < limit && text[p] != '\n' && text[p] != '\r') {
                            p++
                        }
                    } else {
                        p++
                    }
                }
            }
            '{',
            '}' -> {
                state = 0
                break
            }
            else -> p++
        }
    }
    return (p.toLong() shl 32) or (state.toLong() and 0xFFFF_FFFFL)
}

/** CommonMark 0.30/0.31 §4.6 Type 6 HTML block tag names (including 0.31's `"search"`). */
internal val HTML_TYPE_6_TAGS =
    setOf(
        "address",
        "article",
        "aside",
        "base",
        "basefont",
        "blockquote",
        "body",
        "caption",
        "center",
        "col",
        "colgroup",
        "dd",
        "details",
        "dialog",
        "dir",
        "div",
        "dl",
        "dt",
        "fieldset",
        "figcaption",
        "figure",
        "footer",
        "form",
        "frame",
        "frameset",
        "h1",
        "h2",
        "h3",
        "h4",
        "h5",
        "h6",
        "head",
        "header",
        "hr",
        "html",
        "iframe",
        "legend",
        "li",
        "link",
        "main",
        "menu",
        "menuitem",
        "nav",
        "noframes",
        "ol",
        "optgroup",
        "option",
        "p",
        "param",
        "search",
        "section",
        "summary",
        "table",
        "tbody",
        "td",
        "tfoot",
        "th",
        "thead",
        "title",
        "tr",
        "track",
        "ul",
    )

/** Return `true` if [c] can continue a CommonMark §6.6 HTML tag name (`[A-Za-z0-9-]`). */
internal fun isHtmlTagNameChar(c: Char): Boolean = isAsciiLetter(c) || c in '0'..'9' || c == '-'

/** Return `true` if [c] is CommonMark ASCII whitespace (` `, `\t`, `\n`, `\r`, `\u000C`). */
internal fun isMarkdownWhitespace(c: Char): Boolean =
    c == ' ' || c == '\t' || c == '\n' || c == '\r' || c == '\u000C'

/**
 * Return `true` if [offset] starts a strict inline Javadoc tag `{@<letter>` (with no whitespace
 * between `{@` and the ASCII letter tag name), bounded by [limit].
 */
internal fun isStrictInlineTagStartAt(text: String, offset: Int, limit: Int): Boolean =
    offset + 2 < limit &&
        text[offset] == '{' &&
        text[offset + 1] == '@' &&
        isAsciiLetter(text[offset + 2])
