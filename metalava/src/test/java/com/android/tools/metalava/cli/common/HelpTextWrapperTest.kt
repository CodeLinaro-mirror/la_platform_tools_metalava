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
        wrapHelpText(
            text = text,
            sb = this,
            width = width,
            initialIndent = initialIndent,
            subsequentIndent = subsequentIndent,
        )
    }

    @Test
    fun `wraps plain paragraphs and normalizes internal whitespace`() {
        val text =
            """
                First   paragraph   with   several
                words that should wrap cleanly across
                lines.

                Second paragraph stays separated by a
                blank line.
            """
                .trimIndent()

        assertEquals(
            """
                |  First paragraph with several words
                |  that should wrap cleanly across lines.
                |
                |  Second paragraph stays separated by a
                |  blank line.
            """
                .trimMargin(),
            wrap(text, width = 40, initialIndent = "  ", subsequentIndent = "  "),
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
    fun `supports HARD_NEWLINE forced line breaks`() {
        val text =
            """
                Set verbosity:$HARD_NEWLINE
                    --quiet - Quiet mode.$HARD_NEWLINE
                    --verbose - Verbose mode.$HARD_NEWLINE (default: normal)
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
    fun `handles trailing whitespace and consecutive HARD_NEWLINE without extra spaces`() {
        // Trailing spaces after a terminal HARD_NEWLINE must not emit an extra empty paragraph.
        assertEquals(
            "  foo\n",
            wrap("foo$HARD_NEWLINE   ", width = 40, initialIndent = "  ", subsequentIndent = "  "),
        )

        // Consecutive HARD_NEWLINEs must not emit trailing indentation on the blank line.
        assertEquals(
            "  first\n\n  second",
            wrap(
                "first$HARD_NEWLINE$HARD_NEWLINE" + "second",
                width = 40,
                initialIndent = "  ",
                subsequentIndent = "  ",
            ),
        )
    }

    @Test
    fun `preserves fenced preformatted code blocks`() {
        val text =
            """
                Example config:
                ```
                <config>
                    <api-surface name="public"/>
                </config>
                ```
                Done.
            """
                .trimIndent()

        assertEquals(
            """
                |  Example config:
                |
                |  <config>
                |      <api-surface name="public"/>
                |  </config>
                |
                |  Done.
            """
                .trimMargin(),
            wrap(text, width = 25, initialIndent = "  ", subsequentIndent = "  "),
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
}
