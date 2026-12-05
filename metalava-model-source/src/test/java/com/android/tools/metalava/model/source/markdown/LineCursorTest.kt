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

import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Test

class LineCursorTest {
    @Test
    fun `LineCursor expands 4-column tabs and handles partial tab consumption`() {
        val line = "\tfoo\tbar"
        val cursor = LineCursor(line, 0, line.length)
        assertEquals(4, cursor.indentToNextNonSpace())
        assertFalse(cursor.isBlankFromHere())

        // Consume 2 columns of the 4-column leading tab -> 2 partial spaces remain.
        assertEquals(2, cursor.advanceSpacesUpTo(2))
        assertEquals(2, cursor.column)
        assertEquals(2, cursor.partialTabSpaces)
        assertEquals(' ', cursor.peekChar())
        assertEquals(2, cursor.indentToNextNonSpace())

        // Remaining text expands ONLY the partially consumed tab, leaving the inner `\t` literal.
        assertEquals("  foo\tbar", cursor.remainingText())

        // Consume remaining 2 partial spaces -> now positioned directly at 'f'.
        assertEquals(2, cursor.advanceSpacesUpTo(4))
        assertEquals(4, cursor.column)
        assertEquals(0, cursor.partialTabSpaces)
        assertEquals('f', cursor.peekChar())
        assertEquals("foo\tbar", cursor.remainingText())
    }

    @Test
    fun `LineCursor handles tab after non-zero column and save-restore`() {
        // `>` at col 0, then `\t` spans cols 1..4 (3 columns wide).
        val line = ">\tcode"
        val cursor = LineCursor(line, 0, line.length)
        assertEquals('>', cursor.peekChar())
        cursor.advanceOneChar()
        assertEquals(1, cursor.column)
        assertEquals(3, cursor.indentToNextNonSpace())

        val saved = cursor.save()

        // Blockquote consumes 1 column of space after `>` -> 2 partial spaces remain.
        assertEquals(1, cursor.advanceSpacesUpTo(1))
        assertEquals(2, cursor.column)
        assertEquals("  code", cursor.remainingText())

        cursor.restore(saved)
        assertEquals(1, cursor.column)
        assertEquals(0, cursor.partialTabSpaces)
        assertEquals('\t', cursor.peekChar())
    }

    @Test
    fun `LineCursor blank line detection`() {
        val line = "  \t  "
        val cursor = LineCursor(line, 0, line.length)
        assertTrue(cursor.isBlankFromHere())
        assertEquals(6, cursor.advanceToNextNonSpace())
        assertTrue(cursor.isAtEnd)
    }

    @Test
    fun `LineCursor reset clears partial tab and column state across lines`() {
        val text = "\tfirst\n  second"
        val firstEnd = text.indexOf('\n')
        val cursor = LineCursor(text)

        cursor.reset(0, firstEnd)
        assertEquals(2, cursor.advanceSpacesUpTo(2))
        assertEquals(2, cursor.column)
        assertEquals(2, cursor.partialTabSpaces)
        assertEquals("  first", cursor.remainingText())

        // Resetting to the second line must discard leftover partial-tab and column state.
        cursor.reset(firstEnd + 1, text.length)
        assertEquals(firstEnd + 1, cursor.lineStart)
        assertEquals(text.length, cursor.lineEnd)
        assertEquals(firstEnd + 1, cursor.offset)
        assertEquals(0, cursor.column)
        assertEquals(0, cursor.partialTabSpaces)
        assertEquals(2, cursor.indentToNextNonSpace())
        assertEquals("  second", cursor.remainingText())
    }

    @Test
    fun `LineCursor State packs full Int_MAX_VALUE offset and column with 2-bit partialTabSpaces`() {
        for (partial in 0..3) {
            val state = LineCursor.State.pack(Int.MAX_VALUE, Int.MAX_VALUE, partial)
            assertEquals(Int.MAX_VALUE, state.offset)
            assertEquals(Int.MAX_VALUE, state.column)
            assertEquals(partial, state.partialTabSpaces)
        }

        val cursor = LineCursor("\tfoo", 0, 4)
        cursor.advanceSpacesUpTo(1)
        val savedWithPartial = cursor.save()
        cursor.advanceSpacesUpTo(3)
        cursor.advanceChars(3)
        assertTrue(cursor.isAtEnd)

        cursor.restore(savedWithPartial)
        assertEquals(1, cursor.offset)
        assertEquals(1, cursor.column)
        assertEquals(3, cursor.partialTabSpaces)
        assertEquals("   foo", cursor.remainingText())
    }

    @Test
    fun `LineCursor validates constructor bounds and advanceChars bounds`() {
        assertFailsWith<IllegalArgumentException> { LineCursor("abc", -1, 2) }
        assertFailsWith<IllegalArgumentException> { LineCursor("abc", 3, 2) }
        assertFailsWith<IllegalArgumentException> { LineCursor("abc", 0, 4) }

        val cursor = LineCursor("abcd", 0, 4)
        cursor.advanceChars(2)
        assertEquals(2, cursor.offset)
        assertEquals(2, cursor.column)
        assertFailsWith<IllegalArgumentException> { cursor.advanceChars(-1) }
        assertFailsWith<IllegalArgumentException> { cursor.advanceChars(3) }
        assertFailsWith<IllegalArgumentException> { cursor.advanceChars(Int.MAX_VALUE) }

        val tabCursor = LineCursor("\tx", 0, 2)
        assertFailsWith<IllegalArgumentException> { tabCursor.advanceOneChar() }
        tabCursor.advanceSpacesUpTo(1)
        assertFailsWith<IllegalArgumentException> { tabCursor.advanceOneChar() }
        assertFailsWith<IllegalArgumentException> { tabCursor.advanceChars(1) }
    }

    @Test
    fun `isAsciiPunctuation and isAsciiSpaceOrTab match CommonMark boundaries`() {
        val expectedPunctuation = "!\"#$%&'()*+,-./:;<=>?@[\\]^_`{|}~"
        for (code in 0..127) {
            val ch = code.toChar()
            assertEquals(ch in expectedPunctuation, isAsciiPunctuation(ch), "ASCII $code ('$ch')")
        }
        assertFalse(isAsciiPunctuation('\u00A1'))
        assertFalse(isAsciiPunctuation('\u2014'))

        assertTrue(isAsciiSpaceOrTab(' '))
        assertTrue(isAsciiSpaceOrTab('\t'))
        assertFalse(isAsciiSpaceOrTab('\n'))
        assertFalse(isAsciiSpaceOrTab('\r'))
        assertFalse(isAsciiSpaceOrTab('\u00A0'))
        assertFalse(isAsciiSpaceOrTab('a'))
    }
}
