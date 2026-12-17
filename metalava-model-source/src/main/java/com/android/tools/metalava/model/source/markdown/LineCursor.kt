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

/** Returns `true` if [c] is an ASCII space (`' '`) or horizontal tab (`'\t'`). */
internal fun isAsciiSpaceOrTab(c: Char): Boolean = c == ' ' || c == '\t'

/**
 * Returns `true` if [c] is an ASCII punctuation character per
 * [CommonMark §2.1](https://spec.commonmark.org/0.30/#characters-and-lines).
 */
internal fun isAsciiPunctuation(c: Char): Boolean =
    c in '!'..'/' || c in ':'..'@' || c in '['..'`' || c in '{'..'~'

/**
 * Tab-stop-aware cursor over a single normalized Markdown line (`[lineStart, lineEnd)` in [text]).
 *
 * Implements [CommonMark §2.2](https://spec.commonmark.org/0.30/#tabs) 4-column tab expansion
 * (`column += 4 - (column % 4)`) including partial tab consumption when structural constructs (such
 * as blockquotes, list markers, or indented code blocks) consume fewer columns than the full tab
 * width, without mutating literal tabs inside prose or code blocks.
 */
internal class LineCursor(
    /** Full normalized Markdown text. */
    val text: String,
    lineStart: Int = 0,
    lineEnd: Int = 0,
) {
    init {
        require(lineStart in 0..lineEnd && lineEnd <= text.length) {
            "Invalid line range [$lineStart, $lineEnd) for text of length ${text.length}"
        }
    }

    /** Inclusive start offset of the current line in [text]. */
    var lineStart: Int = lineStart
        private set

    /** Exclusive end offset of the current line in [text] (excluding `\n`). */
    var lineEnd: Int = lineEnd
        private set

    /**
     * Allocation-free saved snapshot of mutable cursor state for speculative lookahead, packing
     * `(offset, column, partialTabSpaces)` into a single `Long`.
     */
    @JvmInline
    value class State
    private constructor(
        /**
         * Bit-packed snapshot: `offset` in bits 33..63, `column` in bits 2..32, and
         * `partialTabSpaces` in bits 0..1.
         */
        private val packed: Long
    ) {
        /** Saved character offset in [LineCursor.text]. */
        val offset: Int
            get() = (packed ushr OFFSET_SHIFT).toInt()

        /** Saved 0-based visual column. */
        val column: Int
            get() = ((packed ushr COLUMN_SHIFT) and COLUMN_MASK).toInt()

        /** Saved remaining virtual spaces from a partially consumed `\t` (`0..3`). */
        val partialTabSpaces: Int
            get() = (packed and PARTIAL_TAB_MASK).toInt()

        companion object {
            /** 2-bit mask extracting [partialTabSpaces] (`0..3`) from bits 0..1 of [packed]. */
            private const val PARTIAL_TAB_MASK = 0x3L

            /** Bit offset of the 31-bit non-negative [column] field inside [packed]. */
            private const val COLUMN_SHIFT = 2

            /** 31-bit mask extracting [column] (`0..Int.MAX_VALUE`) after [COLUMN_SHIFT]. */
            private const val COLUMN_MASK = 0x7FFF_FFFFL

            /** Bit offset of the 31-bit non-negative [offset] field (bits 33..63) in [packed]. */
            private const val OFFSET_SHIFT = 33

            /** Pack [offset], [column], and [partialTabSpaces] into a [State]. */
            fun pack(offset: Int, column: Int, partialTabSpaces: Int): State =
                State(
                    (offset.toLong() shl OFFSET_SHIFT) or
                        ((column.toLong() and COLUMN_MASK) shl COLUMN_SHIFT) or
                        (partialTabSpaces.toLong() and PARTIAL_TAB_MASK)
                )
        }
    }

    /** Current character offset in [text] (`lineStart..lineEnd`). */
    var offset: Int = lineStart
        private set

    /** Current 0-based visual column (with 4-column tab stops). */
    var column: Int = 0
        private set

    /** Number of virtual spaces remaining from a partially consumed `\t` (`0..3`). */
    var partialTabSpaces: Int = 0
        private set

    /** True when no characters (literal or virtual partial-tab spaces) remain on this line. */
    val isAtEnd: Boolean
        get() = partialTabSpaces == 0 && offset >= lineEnd

    /**
     * Reinitialize this cursor for a new line slice `[newLineStart, newLineEnd)` in [text],
     * clearing [offset], [column], and [partialTabSpaces] so a single cursor instance can be reused
     * across lines without per-line allocation.
     */
    fun reset(newLineStart: Int, newLineEnd: Int) {
        require(newLineStart in 0..newLineEnd && newLineEnd <= text.length) {
            "Invalid line range [$newLineStart, $newLineEnd) for text of length ${text.length}"
        }
        lineStart = newLineStart
        lineEnd = newLineEnd
        offset = newLineStart
        column = 0
        partialTabSpaces = 0
    }

    /** Capture the current cursor position for rollback via [restore]. */
    fun save(): State = State.pack(offset, column, partialTabSpaces)

    /** Restore a previously captured [state]. */
    fun restore(state: State) {
        offset = state.offset
        column = state.column
        partialTabSpaces = state.partialTabSpaces
    }

    /**
     * Peek the next character at the cursor (`' '` if inside a partially consumed tab, or
     * `'\u0000'` if [isAtEnd]).
     */
    fun peekChar(): Char =
        when {
            partialTabSpaces > 0 -> ' '
            offset < lineEnd -> text[offset]
            else -> '\u0000'
        }

    /**
     * Return the number of visual columns of ASCII spaces and tabs before the next non-space
     * character (or [lineEnd]), without advancing the cursor.
     */
    fun indentToNextNonSpace(): Int {
        var col = column + partialTabSpaces
        var i = offset
        while (i < lineEnd) {
            when (text[i]) {
                ' ' -> {
                    col++
                    i++
                }
                '\t' -> {
                    col += tabWidthAt(col)
                    i++
                }
                else -> break
            }
        }
        return col - column
    }

    /**
     * Return the character offset of the next non-space/tab character on this line, or [lineEnd] if
     * the remainder of the line is blank.
     */
    fun nextNonSpaceOffset(): Int {
        var i = offset
        while (i < lineEnd && isAsciiSpaceOrTab(text[i])) {
            i++
        }
        return i
    }

    /** Return `true` if only ASCII spaces and tabs (or nothing) remain on this line. */
    fun isBlankFromHere(): Boolean = nextNonSpaceOffset() == lineEnd

    /**
     * Advance across up to [maxColumns] visual columns of ASCII spaces and tabs, splitting a tab
     * into [partialTabSpaces] if [maxColumns] ends mid-tab.
     *
     * @return the number of visual columns actually consumed.
     */
    fun advanceSpacesUpTo(maxColumns: Int): Int {
        var remaining = maxColumns
        var consumed = 0
        while (remaining > 0) {
            if (partialTabSpaces > 0) {
                val take = minOf(remaining, partialTabSpaces)
                partialTabSpaces -= take
                column += take
                consumed += take
                remaining -= take
            } else if (offset < lineEnd) {
                when (text[offset]) {
                    ' ' -> {
                        offset++
                        column++
                        consumed++
                        remaining--
                    }
                    '\t' -> {
                        val width = tabWidthAt(column)
                        offset++
                        if (width <= remaining) {
                            column += width
                            consumed += width
                            remaining -= width
                        } else {
                            partialTabSpaces = width - remaining
                            column += remaining
                            consumed += remaining
                            remaining = 0
                        }
                    }
                    else -> break
                }
            } else {
                break
            }
        }
        return consumed
    }

    /** Advance across all leading ASCII spaces and tabs, returning visual columns consumed. */
    fun advanceToNextNonSpace(): Int {
        val startCol = column
        if (partialTabSpaces > 0) {
            column += partialTabSpaces
            partialTabSpaces = 0
        }
        while (offset < lineEnd) {
            when (text[offset]) {
                ' ' -> {
                    offset++
                    column++
                }
                '\t' -> {
                    column += tabWidthAt(column)
                    offset++
                }
                else -> break
            }
        }
        return column - startCol
    }

    /**
     * Advance past a single non-tab character at the cursor (must not be inside partial tab
     * spaces).
     */
    fun advanceOneChar() {
        require(partialTabSpaces == 0 && offset < lineEnd && text[offset] != '\t') {
            "Cannot advanceOneChar at offset=$offset, lineEnd=$lineEnd, partialTabSpaces=$partialTabSpaces"
        }
        offset++
        column++
    }

    /** Advance past [count] consecutive non-tab characters at the cursor. */
    fun advanceChars(count: Int) {
        require(partialTabSpaces == 0 && count in 0..(lineEnd - offset)) {
            "Cannot advanceChars($count) at offset=$offset, lineEnd=$lineEnd, partialTabSpaces=$partialTabSpaces"
        }
        offset += count
        column += count
    }

    /**
     * Return the remaining text on this line, prepending any remaining [partialTabSpaces] as
     * literal ASCII spaces while keeping all unconsumed characters (including tabs) intact.
     */
    fun remainingText(): String =
        if (partialTabSpaces > 0) {
            buildString(partialTabSpaces + (lineEnd - offset)) {
                repeat(partialTabSpaces) { append(' ') }
                append(text, offset, lineEnd)
            }
        } else {
            text.substring(offset, lineEnd)
        }

    companion object {
        /** CommonMark §2.2 tab stop width (4 columns). */
        const val TAB_STOP = 4

        /** Number of columns a `\t` occupies starting at visual column [col]. */
        fun tabWidthAt(col: Int): Int = TAB_STOP - (col % TAB_STOP)
    }
}
