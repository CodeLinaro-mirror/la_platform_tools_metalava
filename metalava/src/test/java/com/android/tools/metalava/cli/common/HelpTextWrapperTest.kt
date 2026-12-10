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
import org.junit.Assert.assertThrows
import org.junit.Test

class HelpTextWrapperTest {

    private fun wrap(
        text: String,
        width: Int = 40,
        initialIndent: String = "",
        subsequentIndent: String = "",
    ): String = buildString {
        wrapHelpParagraphLine(
            text = text,
            sb = this,
            width = width,
            initialIndent = initialIndent,
            subsequentIndent = subsequentIndent,
        )
    }

    @Test
    fun `wraps a paragraph and normalizes internal whitespace`() {
        val text =
            "First   paragraph   with   several\nwords that should wrap cleanly across\nlines."

        assertEquals(
            """
                |  First paragraph with several words
                |  that should wrap cleanly across lines.
            """
                .trimMargin(),
            wrap(text, width = 40, initialIndent = "  ", subsequentIndent = "  "),
        )

        // Blank lines and triple backticks inside a single paragraph are treated as normal words.
        assertEquals(
            "  ``` first line second\n  line ```",
            wrap(
                "```\nfirst line\n\nsecond line\n```",
                width = 24,
                initialIndent = "  ",
                subsequentIndent = "  ",
            ),
        )
    }

    @Test
    fun `respects distinct initialIndent and subsequentIndent`() {
        val text = "One two three four five six seven eight"
        assertEquals(
            """
                |  --opt   One two three four
                |          five six seven
                |          eight
            """
                .trimMargin(),
            wrap(text, width = 28, initialIndent = "  --opt   ", subsequentIndent = "          "),
        )
    }

    @Test
    fun `supports HARD_LINE_BREAK forced line breaks`() {
        val text =
            """
                Set verbosity:$HARD_LINE_BREAK
                    --quiet - Quiet mode.$HARD_LINE_BREAK
                    --verbose - Verbose mode.$HARD_LINE_BREAK (default: normal)
            """
                .trimIndent()

        assertEquals(
            """
                Set verbosity:
                  --quiet - Quiet mode.
                  --verbose - Verbose mode.
                  (default: normal)
            """
                .trimIndent(),
            wrap(text, width = 50, initialIndent = "", subsequentIndent = "  "),
        )
    }

    @Test
    fun `handles trailing whitespace and consecutive HARD_LINE_BREAK without extra spaces`() {
        assertEquals(
            "  foo\n",
            wrap(
                "foo$HARD_LINE_BREAK   ",
                width = 40,
                initialIndent = "  ",
                subsequentIndent = "  "
            ),
        )

        // Consecutive HARD_LINE_BREAKs must not emit trailing indentation on the blank line.
        assertEquals(
            "  first\n\n  second",
            wrap(
                "first$HARD_LINE_BREAK$HARD_LINE_BREAK" + "second",
                width = 40,
                initialIndent = "  ",
                subsequentIndent = "  ",
            ),
        )
    }

    @Test
    fun `preserves non-breaking spaces without collapsing or splitting`() {
        val nbsp = "\u00A0"
        val text = "|${nbsp}${nbsp}category${nbsp}${nbsp}|${nbsp}${nbsp}error"

        assertEquals(
            "  $text",
            wrap(text, width = 40, initialIndent = "  ", subsequentIndent = "  ")
        )
    }

    @Test
    fun `measures visible width excluding ANSI escapes`() {
        val boldTerm = stylingTerminal.bold("--flag")
        val boldWord = stylingTerminal.bold("alpha")
        val initialIndent = "  $boldTerm  "
        // Visible width of initialIndent is 10 ("  --flag  "), leaving 10 cols in width=20.
        // "alpha beta" has visible length 10, so it must fit on the first line without wrapping.
        val result =
            wrap(
                text = "$boldWord beta gamma",
                width = 20,
                initialIndent = initialIndent,
                subsequentIndent = "          ",
            )

        assertEquals(
            """
                |  $boldTerm  $boldWord beta
                |          gamma
            """
                .trimMargin(),
            result,
        )
    }

    @Test
    fun `handles empty and blank inputs`() {
        assertEquals("", wrap("", width = 40, initialIndent = "  ", subsequentIndent = "  "))
        assertEquals(
            "",
            wrap("   \n\n  ", width = 40, initialIndent = "  ", subsequentIndent = "  ")
        )
    }

    @Test
    fun `rejects indent wider than or equal to width`() {
        assertThrows(IllegalArgumentException::class.java) {
            wrap("text", width = 4, initialIndent = "    ", subsequentIndent = "  ")
        }
        assertThrows(IllegalArgumentException::class.java) {
            wrap("text", width = 4, initialIndent = "  ", subsequentIndent = "    ")
        }
    }

    @Test
    fun `closes and reopens active ANSI styling and OSC 8 hyperlinks across line breaks`() {
        val linkTerminal = createTerminal(color = true, hyperlinks = true)
        val url = "https://example.com"
        val styledLink =
            TerminalStyleBuilder(linkTerminal)
                .withStyle(TerminalStyle(underline = true, foreground = TerminalColor.BLUE)) {
                    withHyperlink(url) { append("alpha beta gamma delta") }
                }
                .build()

        val wrapped = wrap(styledLink, width = 14, initialIndent = "  ", subsequentIndent = "  ")
        assertEquals("  alpha beta\n  gamma delta", wrapped.stripAnsiEscapes())
        assertEquals(
            "  \u001B[34;4m\u001B]8;;$url\u001B\\alpha beta\u001B]8;;\u001B\\\u001B[0m\n" +
                "  \u001B[34;4m\u001B]8;;$url\u001B\\gamma delta\u001B]8;;\u001B\\\u001b[0m",
            wrapped,
        )
    }

    @Test
    fun `closes and reopens active styling and hyperlinks across HARD_LINE_BREAK`() {
        val linkTerminal = createTerminal(color = true, hyperlinks = true)
        val url = "https://example.com"
        val open = "\u001B[34;4m\u001B]8;;$url\u001B\\"
        val close = "\u001B]8;;\u001B\\\u001B[0m"
        val styled =
            TerminalStyleBuilder(linkTerminal)
                .withStyle(TerminalStyle(underline = true, foreground = TerminalColor.BLUE)) {
                    withHyperlink(url) {
                        append("one${HARD_LINE_BREAK}two${HARD_LINE_BREAK}${HARD_LINE_BREAK}three")
                    }
                }
                .build()

        val withHardBreaks = wrap(styled, width = 40, initialIndent = "  ", subsequentIndent = "  ")
        assertEquals("  one\n  two\n\n  three", withHardBreaks.stripAnsiEscapes())
        assertEquals(
            "  ${open}one$close\n  ${open}two$close\n\n  ${open}three\u001B]8;;\u001B\\\u001b[0m",
            withHardBreaks,
        )
    }
}
