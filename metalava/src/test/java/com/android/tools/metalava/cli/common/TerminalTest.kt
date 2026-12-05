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

package com.android.tools.metalava.cli.common

import org.junit.Assert.assertEquals
import org.junit.Test

class TerminalTest {

    @Test
    fun `stripAnsiEscapes returns plain text unchanged`() {
        assertEquals("", "".stripAnsiEscapes())
        assertEquals("--help", "--help".stripAnsiEscapes())
    }

    @Test
    fun `stripAnsiEscapes removes single and multi-parameter SGR sequences`() {
        val bold = stylingTerminal.bold("--help")
        val colored = stylingTerminal.colorize("metalava", TerminalColor.BLUE)
        val combined =
            "${stylingTerminal.attributes(bold = true, underline = true, foreground = TerminalColor.YELLOW)}Options:${stylingTerminal.reset()}"

        assertEquals("--help", bold.stripAnsiEscapes())
        assertEquals("metalava", colored.stripAnsiEscapes())
        assertEquals("Options:", combined.stripAnsiEscapes())
    }

    @Test
    fun `visibleLength counts visible characters ignoring ANSI styling`() {
        assertEquals(0, "".visibleLength())
        assertEquals(6, "--help".visibleLength())
        assertEquals(6, plainTerminal.bold("--help").visibleLength())
        assertEquals(6, stylingTerminal.bold("--help").visibleLength())
        assertEquals(8, stylingTerminal.colorize("metalava", TerminalColor.BLUE).visibleLength())
        assertEquals(
            12,
            "  ${stylingTerminal.bold("-h")}, ${stylingTerminal.bold("--help")}".visibleLength(),
        )
    }

    @Test
    fun `visibleLength counts grapheme clusters`() {
        // Combining acute accent ("e\u0301") is a single user-perceived character.
        assertEquals(4, "cafe\u0301".visibleLength())
        assertEquals(4, stylingTerminal.bold("cafe\u0301").visibleLength())
    }
}
