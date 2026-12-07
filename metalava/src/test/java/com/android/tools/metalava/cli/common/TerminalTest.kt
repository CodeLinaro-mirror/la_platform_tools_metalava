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

import com.android.tools.metalava.reporter.Severity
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

    @Test
    fun `stripAnsiEscapes and visibleLength ignore OSC 8 hyperlinks`() {
        val linkTerminal = createTerminal(color = true, hyperlinks = true)
        val linked = linkTerminal.hyperlink("Android docs", "https://developer.android.com")

        assertEquals("Android docs", linked.stripAnsiEscapes())
        assertEquals(12, linked.visibleLength())
        // Control characters in URLs are rejected rather than written into escape sequences.
        assertEquals(
            "bad",
            linkTerminal.hyperlink("bad", "https://example.com/\u0007injected"),
        )
        assertEquals(
            "plain",
            plainTerminal.hyperlink("plain", "https://developer.android.com"),
        )
    }

    @Test
    fun `TerminalStyleBuilder restores enclosing style and hyperlink scopes`() {
        val linkTerminal = createTerminal(color = true, hyperlinks = true)
        val rendered =
            TerminalStyleBuilder(linkTerminal)
                .withStyle(TerminalStyle(bold = true)) {
                    append("before ")
                    withStyle(TerminalStyle(foreground = TerminalColor.CYAN)) {
                        withHyperlink("https://example.com") { append("code") }
                    }
                    append(" after")
                }
                .build()

        assertEquals("before code after", rendered.stripAnsiEscapes())
        assertEquals(
            "\u001B[1mbefore " +
                "\u001B[36;1m\u001B]8;;https://example.com\u001B\\code\u001B]8;;\u001B\\" +
                "\u001b[0m\u001B[1m after\u001b[0m",
            rendered,
        )
    }

    @Test
    fun `createTerminal clamps width and disables hyperlinks when color is false`() {
        assertEquals(plainTerminal, createTerminal(color = false))
        assertEquals(stylingTerminal, createTerminal(color = true))

        val clampedStyled = createTerminal(color = true, width = 10)
        assertEquals(MIN_TERMINAL_WIDTH, clampedStyled.width)
        assertEquals(true, clampedStyled.supportsStyling)

        val customPlain = createTerminal(color = false, hyperlinks = true, width = 88)
        assertEquals(88, customPlain.width)
        assertEquals(false, customPlain.supportsStyling)
        assertEquals(false, customPlain.hyperlinks)
        assertEquals("label", customPlain.hyperlink("label", "https://example.com"))

        assertEquals(MIN_TERMINAL_WIDTH, createTerminal(color = false, width = 0).width)
    }

    @Test
    fun `dim and style format SGR attributes and leave plain or empty text unchanged`() {
        assertEquals("\u001B[2mfaded\u001b[0m", stylingTerminal.dim("faded"))
        assertEquals("faded", plainTerminal.dim("faded"))
        assertEquals("\u001B[2m", stylingTerminal.attributes(dim = true))

        val dimCyan = TerminalStyle(dim = true, foreground = TerminalColor.CYAN)
        assertEquals("\u001B[36;2mtext\u001b[0m", stylingTerminal.style(dimCyan, "text"))
        assertEquals("", stylingTerminal.style(dimCyan, ""))
        assertEquals("text", stylingTerminal.style(TerminalStyle.PLAIN, "text"))
        assertEquals("text", plainTerminal.style(dimCyan, "text"))
    }

    @Test
    fun `TerminalStyleBuilder restores enclosing non-null hyperlink URL`() {
        val linkTerminal = createTerminal(color = true, hyperlinks = true)
        val outer = "https://example.com/outer"
        val inner = "https://example.com/inner"
        val rendered =
            TerminalStyleBuilder(linkTerminal)
                .withHyperlink(outer) {
                    append("a ")
                    withHyperlink(inner) { append("b") }
                    append(" c")
                }
                .build()

        assertEquals("a b c", rendered.stripAnsiEscapes())
        assertEquals(
            "\u001B]8;;$outer\u001B\\a " +
                "\u001B]8;;$inner\u001B\\b" +
                "\u001B]8;;$outer\u001B\\ c\u001B]8;;\u001B\\",
            rendered,
        )
        assertEquals("safe", linkTerminal.hyperlink("safe", "https://example.com/\u0007bad"))
    }

    @Test
    fun `detectTerminal honors COLORTERM for non-xterm TERM, NO_COLOR, FORCE_COLOR, and COLUMNS`() {
        fun detect(
            vars: Map<String, String>,
            isInteractive: Boolean = true,
            colorOverride: Boolean? = null,
        ) =
            detectTerminal(
                env = vars::get,
                isInteractive = isInteractive,
                colorOverride = colorOverride
            )

        // Previously short-circuited when TERM was set to a non-xterm value.
        val tmuxWithColorTerm =
            detect(mapOf("TERM" to "unknown-term", "COLORTERM" to "truecolor", "COLUMNS" to "96"))
        assertEquals(true, tmuxWithColorTerm.supportsStyling)
        assertEquals(96, tmuxWithColorTerm.width)
        assertEquals(false, tmuxWithColorTerm.hyperlinks)

        // Narrow COLUMNS values are clamped to MIN_TERMINAL_WIDTH.
        assertEquals(MIN_TERMINAL_WIDTH, detect(mapOf("COLUMNS" to "12")).width)

        // Non-interactive output disables color, hyperlinks, and COLUMNS width by default.
        val piped =
            detect(
                mapOf("TERM" to "xterm-kitty", "COLUMNS" to "80", "TERM_PROGRAM" to "vscode"),
                isInteractive = false,
            )
        assertEquals(false, piped.supportsStyling)
        assertEquals(false, piped.hyperlinks)
        assertEquals(DEFAULT_TERMINAL_WIDTH, piped.width)

        // NO_COLOR disables styling unless explicitly overridden via --color.
        val noColor = detect(mapOf("TERM" to "xterm-kitty", "NO_COLOR" to "1"))
        assertEquals(false, noColor.supportsStyling)
        assertEquals(false, noColor.hyperlinks)

        val forcedFlag =
            detect(mapOf("TERM" to "xterm-kitty", "NO_COLOR" to "1"), colorOverride = true)
        assertEquals(true, forcedFlag.supportsStyling)
        assertEquals(true, forcedFlag.hyperlinks)

        // FORCE_COLOR enables styling even when non-interactive, without turning on hyperlinks.
        val forceColor = detect(mapOf("FORCE_COLOR" to "1"), isInteractive = false)
        assertEquals(true, forceColor.supportsStyling)
        assertEquals(false, forceColor.hyperlinks)

        // TERM=dumb disables styling.
        assertEquals(false, detect(mapOf("TERM" to "dumb", "FORCE_COLOR" to "1")).supportsStyling)

        // OSC 8 hyperlinks are enabled for modern interactive terminals and suppressed in CI.
        assertEquals(
            true,
            detect(mapOf("TERM" to "xterm-256color", "VTE_VERSION" to "5200")).hyperlinks,
        )
        assertEquals(
            false,
            detect(mapOf("TERM" to "xterm-256color", "VTE_VERSION" to "4900")).hyperlinks,
        )
        assertEquals(
            true,
            detect(mapOf("TERM_PROGRAM" to "iTerm.app", "TERM_PROGRAM_VERSION" to "3.5.0"))
                .hyperlinks,
        )
        assertEquals(
            false,
            detect(mapOf("TERM" to "xterm-kitty", "CI" to "true")).hyperlinks,
        )

        // Zero or negative COLUMNS values are treated as invalid and fall back to the default.
        assertEquals(DEFAULT_TERMINAL_WIDTH, detect(mapOf("COLUMNS" to "0")).width)
        assertEquals(DEFAULT_TERMINAL_WIDTH, detect(mapOf("COLUMNS" to "-5")).width)

        // Empty or blank FORCE_COLOR is treated as unset; surrounding whitespace is trimmed.
        assertEquals(
            false,
            detect(mapOf("FORCE_COLOR" to ""), isInteractive = false).supportsStyling
        )
        assertEquals(
            false,
            detect(mapOf("FORCE_COLOR" to "   "), isInteractive = false).supportsStyling,
        )
        assertEquals(
            true,
            detect(mapOf("FORCE_COLOR" to " 1 "), isInteractive = false).supportsStyling,
        )

        // COLOR_CI_ENV_VARS enables color for PTY-backed CI runners, while non-interactive CI and
        // unrecognized CI environments stay plain by default.
        assertEquals(
            true,
            detect(mapOf("CI" to "true", "GITHUB_ACTIONS" to "true"), isInteractive = true)
                .supportsStyling,
        )
        assertEquals(
            false,
            detect(mapOf("CI" to "true", "GITHUB_ACTIONS" to "true"), isInteractive = false)
                .supportsStyling,
        )
        assertEquals(false, detect(mapOf("CI" to "true"), isInteractive = true).supportsStyling)
    }

    @Test
    fun `forTest marks ExecutionEnvironment as under test and isolates CommonOptions terminal`() {
        val (executionEnvironment, _, _) = ExecutionEnvironment.forTest()
        assertEquals(true, executionEnvironment.isUnderTest())
        assertEquals(false, ExecutionEnvironment().isUnderTest())
        assertEquals(plainTerminal, CommonOptions(isUnderTest = true).terminal)
    }

    @Test
    fun `isStdoutInteractive prefers wrapper property and falls back to console`() {
        assertEquals(true, isStdoutInteractive(stdoutIsTtyProperty = "true", hasConsole = false))
        assertEquals(false, isStdoutInteractive(stdoutIsTtyProperty = "false", hasConsole = true))
        assertEquals(true, isStdoutInteractive(stdoutIsTtyProperty = null, hasConsole = true))
        assertEquals(false, isStdoutInteractive(stdoutIsTtyProperty = null, hasConsole = false))
        assertEquals(true, isStdoutInteractive(stdoutIsTtyProperty = "invalid", hasConsole = true))
    }

    @Test
    fun `severityColor and formatSeverityLabel match diagnostic palette for every Severity`() {
        val expected =
            mapOf(
                Severity.ERROR to (TerminalColor.RED to "\u001B[31merror\u001b[0m"),
                Severity.WARNING to (TerminalColor.YELLOW to "\u001B[33mwarning\u001b[0m"),
                Severity.WARNING_ERROR_WHEN_NEW to
                    (TerminalColor.YELLOW to "\u001B[33mwarning_error_when_new\u001b[0m"),
                Severity.INFO to (TerminalColor.CYAN to "\u001B[36minfo\u001b[0m"),
                Severity.HIDDEN to (null to "hidden"),
                Severity.INHERIT to (null to "inherit"),
            )
        assertEquals(Severity.entries.toSet(), expected.keys)
        for ((severity, expectations) in expected) {
            val (expectedColor, expectedStyled) = expectations
            assertEquals(expectedColor, severityColor(severity))
            assertEquals(expectedStyled, formatSeverityLabel(severity, stylingTerminal))
            assertEquals(
                expectedStyled.stripAnsiEscapes(),
                formatSeverityLabel(severity, plainTerminal)
            )
        }
    }
}
