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

import com.github.ajalt.clikt.core.BadParameterValue
import com.github.ajalt.clikt.core.CoreNoOpCliktCommand
import com.github.ajalt.clikt.core.MissingArgument
import com.github.ajalt.clikt.core.MultiUsageError
import com.github.ajalt.clikt.core.NoSuchOption
import com.github.ajalt.clikt.core.NoSuchSubcommand
import com.github.ajalt.clikt.output.HelpFormatter
import com.github.ajalt.clikt.parameters.arguments.argument
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MetalavaHelpFormatterTest {

    /** Creates a [HelpFormatter.ParameterHelp.Option] with sensible defaults for layout tests. */
    private fun createOptionHelpParam(
        names: Set<String>,
        secondaryNames: Set<String> = emptySet(),
        metavar: String? = null,
        help: String = "",
        nvalues: Int = 0,
        tags: Map<String, String> = emptyMap(),
        groupName: String? = null,
    ): HelpFormatter.ParameterHelp.Option =
        HelpFormatter.ParameterHelp.Option(
            names = names,
            secondaryNames = secondaryNames,
            metavar = metavar,
            help = help,
            nvalues = nvalues..nvalues,
            tags = tags,
            acceptsNumberValueWithoutName = false,
            acceptsUnattachedValue = true,
            groupName = groupName,
        )

    @Test
    fun `aligns descriptions at fixed 41-column boundary`() {
        val formatter = MetalavaHelpFormatter({ plainTerminal }, MetalavaLocalization())
        // 41 visible chars fits on the same line with 2 spaces separating name and description.
        val exactFitName = "--" + "a".repeat(39)
        // 42 visible chars overflows the fixed column and places description on the next line.
        val overflowName = "--" + "b".repeat(40)

        val parameters =
            listOf(
                createOptionHelpParam(
                    names = setOf(exactFitName),
                    help = "Fits on same line.",
                ),
                createOptionHelpParam(
                    names = setOf(overflowName),
                    help = "Starts on next line.",
                ),
            )

        assertEquals(
            """
                Usage: metalava [options]

                Options:
                  $exactFitName  Fits on same line.
                  $overflowName
                                                             Starts on next line.
            """
                .trimIndent(),
            formatter.formatHelpOutput(
                prolog = "",
                epilog = "",
                parameters = parameters,
                programName = "metalava",
            ),
        )
    }

    @Test
    fun `preserves column alignment with ANSI styling enabled`() {
        val formatter = MetalavaHelpFormatter({ stylingTerminal }, MetalavaLocalization())
        val parameters =
            listOf(
                createOptionHelpParam(
                    names = setOf("-h", "--help"),
                    help = "Show this message and exit",
                ),
            )

        val rendered =
            formatter.formatHelpOutput(
                prolog = "",
                epilog = "",
                parameters = parameters,
                programName = "metalava",
            )

        val expectedPlain =
            """
                Usage: metalava [options]

                Options:
                  -h, --help                                 Show this message and exit
            """
                .trimIndent()
        assertEquals(expectedPlain, rendered.stripAnsiEscapes())
        assertEquals(
            "${stylingTerminal.colorize("Usage:", TerminalColor.YELLOW)} " +
                "${stylingTerminal.colorize("metalava", TerminalColor.BLUE)} [options]",
            rendered.lines().first(),
        )
    }

    @Test
    fun `formats choice metavars with square brackets`() {
        val formatter = MetalavaHelpFormatter({ plainTerminal }, MetalavaLocalization())
        val parameters =
            listOf(
                createOptionHelpParam(
                    names = setOf("--mode"),
                    metavar = "(alpha|beta)",
                    help = "Selects the mode.",
                ),
            )

        assertEquals(
            """
                Usage: metalava [options]

                Options:
                  --mode [alpha|beta]                        Selects the mode.
            """
                .trimIndent(),
            formatter.formatHelpOutput(
                prolog = "",
                epilog = "",
                parameters = parameters,
                programName = "metalava",
            ),
        )
    }

    @Test
    fun `formats MultiUsageError with one Error line per usage error`() {
        val formatter = MetalavaHelpFormatter({ plainTerminal }, MetalavaLocalization())
        val error =
            MultiUsageError(
                listOf(
                    NoSuchOption("--unknown"),
                    BadParameterValue("bad value"),
                ),
            )

        assertEquals(
            """
                Usage: metalava

                Error: no such option: "--unknown"
                Error: Invalid value: bad value
            """
                .trimIndent(),
            formatter.formatHelp(
                error = error,
                prolog = "",
                epilog = "",
                parameters = emptyList(),
                programName = "metalava",
            ),
        )
    }

    @Test
    fun `styles UsageError parameter names with ANSI bold without double-wrapping`() {
        val styledFormatter = MetalavaHelpFormatter({ stylingTerminal }, MetalavaLocalization())
        val plainFormatter = MetalavaHelpFormatter({ plainTerminal }, MetalavaLocalization())
        val argCommand =
            object : CoreNoOpCliktCommand() {
                @Suppress("unused") val file by argument(name = "<file>")
            }
        val fileArgument = argCommand.registeredArguments().single()
        val error =
            MultiUsageError(
                listOf(
                    NoSuchOption("--unknown"),
                    NoSuchOption("--value", subcommand = "sub"),
                    NoSuchSubcommand("bad-cmd", listOf("good-cmd")),
                    MissingArgument(fileArgument),
                ),
            )

        val styled =
            styledFormatter.formatHelp(
                error = error,
                prolog = "",
                epilog = "",
                parameters = emptyList(),
                programName = "metalava",
            )
        val plain =
            plainFormatter.formatHelp(
                error = error,
                prolog = "",
                epilog = "",
                parameters = emptyList(),
                programName = "metalava",
            )

        assertEquals(plain, styled.stripAnsiEscapes())
        assertFalse(
            "Expected no double ANSI bold escapes in styled error:\n$styled",
            styled.contains("\u001B[1m\u001B[1m"),
        )
        assertEquals(
            listOf(
                "${stylingTerminal.colorize("Usage:", TerminalColor.YELLOW)} metalava",
                "",
                "Error: no such option: \"${stylingTerminal.bold("--unknown")}\"",
                "Error: no such option: \"${stylingTerminal.bold("--value")}\". " +
                    "hint: \"${stylingTerminal.bold("sub")}\" has an option " +
                    "\"${stylingTerminal.bold("--value")}\"",
                "Error: no such subcommand: \"${stylingTerminal.bold("bad-cmd")}\". " +
                    "Did you mean \"${stylingTerminal.bold("good-cmd")}\"?",
                "Error: Missing argument \"${stylingTerminal.bold("<file>")}\"",
            ),
            styled.lines(),
        )
    }

    @Test
    fun `scales wrap width and option column width on narrow terminals`() {
        val narrowTerminal = createTerminal(color = false, width = 72)
        val formatter = MetalavaHelpFormatter({ narrowTerminal }, MetalavaLocalization())
        val parameters =
            listOf(
                createOptionHelpParam(
                    names = setOf("--example"),
                    help =
                        "A description long enough that it should wrap cleanly within seventy-two visible columns.",
                ),
            )

        val output =
            formatter.formatHelpOutput(
                prolog =
                    "Prolog paragraph that also needs to respect the narrower terminal width cleanly.",
                epilog = "",
                parameters = parameters,
                programName = "metalava",
            )
        // First column width for 72-column terminal is 72 / 3 = 24 (+ 2 indent + 2 spacing = 28).
        assertEquals(
            """
                Usage: metalava [options]

                  Prolog paragraph that also needs to respect the narrower terminal
                  width cleanly.

                Options:
                  --example                 A description long enough that it should
                                            wrap cleanly within seventy-two visible
                                            columns.
            """
                .trimIndent(),
            output,
        )
    }

    @Test
    fun `renders CommonMark markup in help sections and preserves plain round-trip`() {
        val localization = MetalavaLocalization()
        val styledFormatter = MetalavaHelpFormatter({ stylingTerminal }, localization)
        val plainFormatter = MetalavaHelpFormatter({ plainTerminal }, localization)
        val parameters =
            listOf(
                HelpFormatter.ParameterHelp.Group(name = "Custom", help = "Group with `code`."),
                createOptionHelpParam(
                    names = setOf("--flag"),
                    help = "Uses **bold** and `inline`.",
                    groupName = "Custom",
                ),
            )
        val styled =
            styledFormatter.formatHelpOutput(
                prolog = "Intro with `prolog`.",
                epilog = "Footer with *emphasis*.",
                parameters = parameters,
                programName = "metalava",
            )
        val plain =
            plainFormatter.formatHelpOutput(
                prolog = "Intro with `prolog`.",
                epilog = "Footer with *emphasis*.",
                parameters = parameters,
                programName = "metalava",
            )

        assertEquals(plain, styled.stripAnsiEscapes())
        assertTrue(styled.contains(stylingTerminal.colorize("`prolog`", TerminalColor.CYAN)))
        assertTrue(styled.contains(stylingTerminal.colorize("`code`", TerminalColor.CYAN)))
        assertTrue(styled.contains(stylingTerminal.bold("bold")))
        assertTrue(styled.contains(stylingTerminal.colorize("`inline`", TerminalColor.CYAN)))
        assertTrue(styled.contains(stylingTerminal.italic("emphasis")))
    }

    @Test
    fun `separates help tags from trailing non-paragraph blocks`() {
        val formatter = MetalavaHelpFormatter({ plainTerminal }, MetalavaLocalization())
        val parameters =
            listOf(
                createOptionHelpParam(
                    names = setOf("--mode"),
                    help = "Choices:\n\n1. First\n2. Second",
                    tags = mapOf(HelpFormatter.Tags.REQUIRED to ""),
                ),
                createOptionHelpParam(
                    names = setOf("--example"),
                    help = "Syntax:\n\n```\nfoo=bar\n```",
                    tags = mapOf(HelpFormatter.Tags.REQUIRED to ""),
                ),
                createOptionHelpParam(
                    names = setOf("--rule"),
                    help = "Notes:\n\n---",
                    tags = mapOf(HelpFormatter.Tags.REQUIRED to ""),
                ),
            )
        val output =
            formatter.formatHelpOutput(
                prolog = "",
                epilog = "",
                parameters = parameters,
                programName = "metalava",
            )
        val indent = " ".repeat(45)
        assertTrue(
            "Expected blank line after list before (required) tag, got:\n$output",
            output.contains("2. Second\n\n$indent(required)"),
        )
        assertTrue(
            "Expected blank line after fenced code block before (required) tag, got:\n$output",
            output.contains("  foo=bar\n\n$indent(required)"),
        )
        assertTrue(
            "Expected blank line after thematic break before (required) tag, got:\n$output",
            output.contains("---\n\n$indent(required)"),
        )
    }
}
