/*
 * Copyright (C) 2023 The Android Open Source Project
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

import androidx.tracing.Tracer
import com.android.tools.metalava.Driver
import com.android.tools.metalava.cli.help.HelpCommand
import com.android.tools.metalava.cli.help.IssuesCommand
import com.github.ajalt.clikt.core.CoreCliktCommand
import com.github.ajalt.clikt.core.findOrSetObject
import com.github.ajalt.clikt.core.subcommands
import com.github.ajalt.clikt.parameters.arguments.argument
import com.github.ajalt.clikt.parameters.arguments.multiple
import com.github.ajalt.clikt.parameters.groups.provideDelegate
import com.github.ajalt.clikt.parameters.options.deprecated
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.types.int
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class MetalavaCommandTest :
    BaseCommandTest<MetalavaCommand>({ executionEnvironment ->
        MetalavaCommand(
            executionEnvironment = executionEnvironment,
            tracer = Tracer.getStubTracer(),
        )
    }) {

    /**
     * Ensure that the [CommonOptions.terminal] can be accessed before the options has been
     * initialized.
     *
     * This uses the fact that argument files are expanded before options are initialized. So, a
     * missing argument file will report an error before any options have been processed.
     */
    @Test
    fun `Test error handling when invalid command line`() {
        val args = listOf(ARG_NO_COLOR, "@invalid.file")

        val (executionEnvironment, stdout, stderr) = ExecutionEnvironment.forTest()
        val command =
            MetalavaCommand(
                executionEnvironment = executionEnvironment,
                tracer = Tracer.getStubTracer(),
            )
        try {
            command.processThrowCliException(args.toTypedArray())
        } catch (e: MetalavaCliException) {
            assertEquals(
                """
            Usage: metalava [options] [flags]...

            Error: invalid.file not found
        """
                    .trimIndent(),
                e.message
            )
        }

        assertEquals("", stderr.toString())
        assertEquals("", stdout.toString())

        // Make sure that the unsafeTerminal property has not been initialized as otherwise this
        // is
        // not testing what how the error handling works in that case.
        val thrown =
            assertThrows(IllegalStateException::class.java) { command.common.unsafeTerminal }
        assertEquals("Cannot read from option delegate before parsing command line", thrown.message)
    }

    /**
     * Ensure that the [CommonOptions.terminal] can be accessed before the options has been
     * initialized.
     */
    @Test
    fun `Test error handling when invalid option in an argument file`() {
        val file = temporaryFolder.newFile("invalid-argument")
        file.writeText("--invalid-argument")

        val args = listOf(ARG_NO_COLOR, "@${file.path}")

        val (executionEnvironment, stdout, stderr) = ExecutionEnvironment.forTest()

        val subCommand =
            object : CoreCliktCommand(name = "sub") {
                override fun run() {
                    TODO("Not yet implemented")
                }
            }
        val command =
            MetalavaCommand(
                executionEnvironment = executionEnvironment,
                defaultCommandName = subCommand.commandName,
                tracer = Tracer.getStubTracer(),
            )
        command.subcommands(subCommand)

        try {
            command.processThrowCliException(args.toTypedArray())
        } catch (e: MetalavaCliException) {
            assertEquals(
                """
            Usage: metalava sub

            Error: Got unexpected extra argument (--invalid-argument)
        """
                    .trimIndent(),
                e.message
            )
        }

        assertEquals("", stderr.toString())
        assertEquals("", stdout.toString())
    }

    /** Sub-command with two required arguments for testing `MultiUsageError` formatting. */
    private class TwoArgCommand :
        MetalavaSubCommand(help = "Sub-command.", printHelpOnEmptyArgs = false) {
        val count by argument("<count>").int()
        val target by argument("<target>")

        override fun run() {
            stdout.println("$count $target")
        }
    }

    @Test
    fun `Test sub-command MultiUsageError formats sub-command usage`() {
        val (executionEnvironment, stdout, stderr) = ExecutionEnvironment.forTest()
        val command =
            MetalavaCommand(
                executionEnvironment = executionEnvironment,
                tracer = Tracer.getStubTracer(),
            )
        command.subcommands(TwoArgCommand())

        val exception =
            assertThrows(MetalavaCliException::class.java) {
                command.processThrowCliException(arrayOf(ARG_NO_COLOR, "two-arg", "not-an-int"))
            }

        assertEquals(
            """
                Usage: metalava two-arg [options] <count> <target>

                Error: Invalid value for "<count>": not-an-int is not a valid integer
                Error: Missing argument "<target>"
            """
                .trimIndent(),
            exception.stderr,
        )
        assertEquals("", stdout.toString())
        assertEquals("", stderr.toString())
    }

    @Test
    fun `Test print stack trace`() {
        val args = listOf(ARG_NO_COLOR, "--print-stack-trace", "fail")

        val (executionEnvironment, _, stderr) = ExecutionEnvironment.forTest()

        val command =
            MetalavaCommand(
                executionEnvironment = executionEnvironment,
                tracer = Tracer.getStubTracer(),
            )
        command.subcommands(FailCommand())
        command.process(args.toTypedArray())

        val pattern =
            """\Qcom.android.tools.metalava.cli.common.MetalavaCliException: fail
            |	at com.android.tools.metalava.cli.common.MetalavaCliExceptionKt.cliError\E\([^)]+\)\Q
            |	at com.android.tools.metalava.cli.common.MetalavaCommandTest${"$"}FailCommand.run\E\([^)]+\)
            |	at .*
            |	at .*
            |	at .*
        """
                .trimMargin()
        val output = stderr.toString()
        if (!pattern.toRegex().matchesAt(output, 0)) {
            val separator = "=".repeat(80)
            fail(
                """
Expected output to match this pattern:
$separator
$pattern
$separator

but the following output does not match:
$separator
$output
$separator
                """
            )
        }
    }

    private class FailCommand : CoreCliktCommand() {
        override fun run() {
            cliError("fail")
        }
    }

    @Test
    fun `Test version`() {
        commandTest {
            args += listOf(ARG_NO_COLOR, "--version")

            expectedStderr = ""
            expectedStdout = "metalava version: 1.0.0-alpha16"
        }
    }

    @Test
    fun `Test help with no sub-command`() {
        val (executionEnvironment, stdout, stderr) = ExecutionEnvironment.forTest()
        val exitCode = Driver.run(executionEnvironment, arrayOf(ARG_NO_COLOR, "--help"))
        assertEquals(0, exitCode)
        assertEquals("", stderr.toString())
        assertEquals(
            """
Usage: metalava [options] [flags]... <sub-command>? ...

  Extracts metadata from source code to generate artifacts such as the signature files, the SDK stub files, external
  annotations etc.

Options:
  --version                                  Show the version and exit
  --print-stack-trace                        Print the stack trace of any exceptions that will cause metalava to exit.
                                             (default: no stack trace)
  --quiet, --verbose                         Set the verbosity of the output.

                                             * --quiet - Only include vital output.
                                             * --verbose - Include extra diagnostic output.

                                             (default: Neither --quiet or --verbose)
  --trace-file TEXT                          Set the location where the trace should be written to.
  --color, --no-color                        Determine whether to use terminal capabilities to colorize and otherwise
                                             style the output. (default: auto-detected for interactive terminals; honors
                                             ${'$'}NO_COLOR and ${'$'}FORCE_COLOR)
  --no-banner                                A banner is never output so this has no effect (deprecated: please remove)
  -h, --help                                 Show this message and exit

Arguments:
  flags                                      See below.

Sub-commands:
  main                                       The default sub-command that is run if no sub-command is specified.
  api-history                                Generate an API versions XML or JSON file from API signature files.
  check-compatibility                        Check compatibility between two APIs.
  filter-signature                           Filter signature files using configured API flags.
  flag-report                                Generates a flag report
  help                                       Provides help for general metalava concepts.
  list-flags                                 List flags referenced in signature files.
  merge-signatures                           Merge multiple signature files together into a single file.
  signature-cat                              Cats signature files.
  signature-migrate                          Migrates signature files to a new format.
  signature-reformat                         Reformats signature files.
  signature-to-dex                           Convert API signature files into a file containing a list of DEX
                                             signatures.
  signature-to-jdiff                         Convert an API signature file into a file in the JDiff XML format.
  signature-to-stubs                         Generate stub source files from API signature files.
  version                                    Show the version
  multi-surface                              Command that sets up state to run operations for multiple API surfaces.
            """
                .trimIndent(),
            stdout.toString().trim(),
        )
    }

    /** Test subcommand used to verify default-subcommand dispatch and context propagation. */
    private class RecordingDefaultCommand(
        override val printHelpOnEmptyArgs: Boolean = false,
    ) : CoreCliktCommand(name = "sub") {
        val value by option("--value")
        val positionalArgs by argument().multiple()

        var observedVerbosity: Verbosity? = null
        var observedTraceFile: String? = null
        var observedTerminal: Terminal? = null
        var postCommandActionRan = false

        private val subcommandState by findOrSetObject { "subcommand-local-state" }

        override fun run() {
            observedVerbosity = commonOptions.verbosity
            observedTraceFile = commonOptions.traceFile
            observedTerminal = terminal
            stdout.println("state=$subcommandState value=$value args=$positionalArgs")
            registerPostCommandAction { postCommandActionRan = true }
        }
    }

    @Test
    fun `Test default sub-command preserves common options and context`() {
        val (executionEnvironment, stdout, stderr) = ExecutionEnvironment.forTest()
        val subCommand = RecordingDefaultCommand()
        val command =
            MetalavaCommand(
                executionEnvironment = executionEnvironment,
                defaultCommandName = subCommand.commandName,
                tracer = Tracer.getStubTracer(),
            )
        command.subcommands(subCommand)

        val exitCode =
            command.process(
                arrayOf(
                    ARG_NO_COLOR,
                    ARG_QUIET,
                    ARG_TRACE_FILE,
                    "trace.out",
                    "--value",
                    "hello",
                    "arg1",
                ),
            )

        assertEquals(0, exitCode)
        assertEquals("", stderr.toString())
        assertEquals("state=subcommand-local-state value=hello args=[arg1]\n", stdout.toString())
        assertEquals(Verbosity.QUIET, subCommand.observedVerbosity)
        assertEquals("trace.out", subCommand.observedTraceFile)
        assertEquals(plainTerminal, subCommand.observedTerminal)
        assertTrue(subCommand.postCommandActionRan)
    }

    @Test
    fun `Test default sub-command handles interspersed root options`() {
        val (executionEnvironment, stdout, stderr) = ExecutionEnvironment.forTest()
        val subCommand = RecordingDefaultCommand()
        val command =
            MetalavaCommand(
                executionEnvironment = executionEnvironment,
                defaultCommandName = subCommand.commandName,
                tracer = Tracer.getStubTracer(),
            )
        command.subcommands(subCommand)

        val exitCode =
            command.process(
                arrayOf("--value", "hello", ARG_VERBOSE, ARG_COLOR, "arg1"),
            )

        assertEquals(0, exitCode)
        assertEquals("", stderr.toString())
        assertEquals("state=subcommand-local-state value=hello args=[arg1]\n", stdout.toString())
        assertEquals(Verbosity.VERBOSE, subCommand.observedVerbosity)
        assertEquals(stylingTerminal, subCommand.observedTerminal)
    }

    @Test
    fun `Test default sub-command emits deprecated --no-banner warning once`() {
        val (executionEnvironment, stdout, stderr) = ExecutionEnvironment.forTest()
        val subCommand = RecordingDefaultCommand()
        val command =
            MetalavaCommand(
                executionEnvironment = executionEnvironment,
                defaultCommandName = subCommand.commandName,
                tracer = Tracer.getStubTracer(),
            )
        command.subcommands(subCommand)

        val exitCode = command.process(arrayOf(ARG_NO_COLOR, ARG_NO_BANNER, "--value", "ok"))

        assertEquals(0, exitCode)
        assertEquals(
            "WARNING: option `--no-banner` is deprecated; it has no effect please remove",
            stderr.toString().trim(),
        )
        assertEquals("state=subcommand-local-state value=ok args=[]", stdout.toString().trim())
    }

    @Test
    fun `Test default sub-command with empty arguments triggers printHelpOnEmptyArgs`() {
        val (executionEnvironment, stdout, stderr) = ExecutionEnvironment.forTest()
        val subCommand = RecordingDefaultCommand(printHelpOnEmptyArgs = true)
        val command =
            MetalavaCommand(
                executionEnvironment = executionEnvironment,
                defaultCommandName = subCommand.commandName,
                tracer = Tracer.getStubTracer(),
            )
        command.subcommands(subCommand)

        val exitCode = command.process(arrayOf(ARG_NO_COLOR))

        assertEquals(1, exitCode)
        assertEquals("", stderr.toString())
        assertTrue(
            "Expected subcommand usage in stdout, got:\n$stdout",
            stdout.toString().contains("Usage: metalava sub [options]"),
        )
    }

    @Test
    fun `Test root question-mark flag prints root help instead of invoking default sub-command`() {
        val (executionEnvironment, stdout, stderr) = ExecutionEnvironment.forTest()
        val subCommand = RecordingDefaultCommand()
        val command =
            MetalavaCommand(
                executionEnvironment = executionEnvironment,
                defaultCommandName = subCommand.commandName,
                tracer = Tracer.getStubTracer(),
            )
        command.subcommands(subCommand)

        val exitCode = command.process(arrayOf(ARG_NO_COLOR, "-?"))

        assertEquals(0, exitCode)
        assertEquals("", stderr.toString())
        assertTrue(
            "Expected root usage in stdout, got:\n$stdout",
            stdout.toString().contains("Usage: metalava [options] [flags]... <sub-command>? ..."),
        )
    }

    @Test
    fun `Test invalid defaultCommandName reports clear error`() {
        val (executionEnvironment, _, _) = ExecutionEnvironment.forTest()
        val subCommand = RecordingDefaultCommand()
        val command =
            MetalavaCommand(
                executionEnvironment = executionEnvironment,
                defaultCommandName = "missing",
                tracer = Tracer.getStubTracer(),
            )
        command.subcommands(subCommand)

        val exception =
            assertThrows(MetalavaCliException::class.java) {
                command.processThrowCliException(arrayOf(ARG_NO_COLOR))
            }
        assertEquals(
            "Invalid default command name 'missing', expected one of 'sub'",
            exception.stderr
        )
    }

    @Test
    fun `Test escaped at-sign argument passed to default sub-command`() {
        val (executionEnvironment, stdout, stderr) = ExecutionEnvironment.forTest()
        val subCommand = RecordingDefaultCommand()
        val command =
            MetalavaCommand(
                executionEnvironment = executionEnvironment,
                defaultCommandName = subCommand.commandName,
                tracer = Tracer.getStubTracer(),
            )
        command.subcommands(subCommand)

        val exitCode = command.process(arrayOf(ARG_NO_COLOR, "@@literal"))

        assertEquals(0, exitCode)
        assertEquals("", stderr.toString())
        assertEquals(
            "state=subcommand-local-state value=null args=[@literal]",
            stdout.toString().trim(),
        )
    }

    @Test
    fun `Test default sub-command invokes root command run only once`() {
        val (executionEnvironment, stdout, stderr) = ExecutionEnvironment.forTest()
        val subCommand = RecordingDefaultCommand()
        var rootRunCount = 0
        val command =
            object :
                MetalavaCommand(
                    executionEnvironment = executionEnvironment,
                    defaultCommandName = subCommand.commandName,
                    tracer = Tracer.getStubTracer(),
                ) {
                override fun run() {
                    rootRunCount++
                    super.run()
                }
            }
        command.subcommands(subCommand)

        val exitCode =
            command.process(
                arrayOf(ARG_NO_COLOR, ARG_QUIET, "--value", "once"),
            )

        assertEquals(0, exitCode)
        assertEquals("", stderr.toString())
        assertEquals(1, rootRunCount)
        assertEquals("state=subcommand-local-state value=once args=[]", stdout.toString().trim())
    }

    @Test
    fun `Test default sub-command preserves --print-stack-trace`() {
        val (executionEnvironment, _, stderr) = ExecutionEnvironment.forTest()
        val failCommand = FailCommand()
        val command =
            MetalavaCommand(
                executionEnvironment = executionEnvironment,
                defaultCommandName = failCommand.commandName,
                tracer = Tracer.getStubTracer(),
            )
        command.subcommands(failCommand)

        val exitCode = command.process(arrayOf(ARG_NO_COLOR, "--print-stack-trace"))

        assertEquals(-1, exitCode)
        val output = stderr.toString()
        assertTrue(
            "Expected stack trace in stderr, got:\n$output",
            output.contains("com.android.tools.metalava.cli.common.MetalavaCliException: fail") &&
                output.contains("FailCommand.run"),
        )
    }

    @Test
    fun `Test default sub-command does not swallow missing root option value`() {
        val (executionEnvironment, _, _) = ExecutionEnvironment.forTest()
        val subCommand = RecordingDefaultCommand()
        val command =
            MetalavaCommand(
                executionEnvironment = executionEnvironment,
                defaultCommandName = subCommand.commandName,
                tracer = Tracer.getStubTracer(),
            )
        command.subcommands(subCommand)

        val exception =
            assertThrows(MetalavaCliException::class.java) {
                command.processThrowCliException(arrayOf(ARG_NO_COLOR, ARG_TRACE_FILE))
            }
        assertEquals(
            """
                Usage: metalava [options] [flags]... <sub-command>? ...

                Error: option $ARG_TRACE_FILE requires a value
            """
                .trimIndent(),
            exception.stderr,
        )
    }

    @Test
    fun `Test color and no-color apply to sub-command help`() {
        fun renderSubCommandHelp(colorArg: String): String {
            val (executionEnvironment, stdout, stderr) = ExecutionEnvironment.forTest()
            val subCommand =
                object : MetalavaSubCommand(help = "A test sub-command.") {
                    override fun run() {}
                }
            val command =
                MetalavaCommand(
                    executionEnvironment = executionEnvironment,
                    tracer = Tracer.getStubTracer(),
                )
            command.subcommands(subCommand)
            val exitCode = command.process(arrayOf(colorArg, subCommand.commandName, "--help"))
            assertEquals(0, exitCode)
            assertEquals("", stderr.toString())
            return stdout.toString()
        }

        val styledHelp = renderSubCommandHelp(ARG_COLOR)
        val plainHelp = renderSubCommandHelp(ARG_NO_COLOR)

        assertTrue(
            "Expected ANSI styling in --color sub-command help, got:\n$styledHelp",
            styledHelp.contains("\u001B["),
        )
        assertEquals(plainHelp, styledHelp.stripAnsiEscapes())
    }

    /** Sample enum used to verify context-aware lazy styling in [enumOption] help text. */
    private enum class SampleChoice(val help: String) {
        FIRST("First option."),
        SECOND("Second option."),
    }

    @Test
    fun `Test enumOption styles choice labels lazily based on terminal`() {
        fun renderEnumHelp(colorArg: String): String {
            val (executionEnvironment, stdout, stderr) = ExecutionEnvironment.forTest()
            val subCommand =
                object : MetalavaSubCommand(help = "Enum help test.") {
                    @Suppress("unused")
                    val choice by
                        enumOption(
                            "--choice",
                            help = "Pick a choice.",
                            enumValueHelpGetter = { it.help },
                            default = SampleChoice.FIRST,
                        )

                    override fun run() {}
                }
            val command =
                MetalavaCommand(
                    executionEnvironment = executionEnvironment,
                    tracer = Tracer.getStubTracer(),
                )
            command.subcommands(subCommand)
            val exitCode = command.process(arrayOf(colorArg, subCommand.commandName, "--help"))
            assertEquals(0, exitCode)
            assertEquals("", stderr.toString())
            return stdout.toString()
        }

        val styledHelp = renderEnumHelp(ARG_COLOR)
        val plainHelp = renderEnumHelp(ARG_NO_COLOR)

        assertTrue(
            "Expected bold default enum label in --color help, got:\n$styledHelp",
            styledHelp.contains("${stylingTerminal.bold("first")} (default) - First option."),
        )
        assertTrue(
            "Expected bold non-default enum label in --color help, got:\n$styledHelp",
            styledHelp.contains("${stylingTerminal.bold("second")} - Second option."),
        )
        assertFalse(
            "Expected no redundant (default: first) tag in help, got:\n$plainHelp",
            plainHelp.contains("(default: first)"),
        )
        assertEquals(plainHelp, styledHelp.stripAnsiEscapes())
    }

    @Test
    fun `Test no such option with sub-command hint uses Metalava localization`() {
        val (executionEnvironment, _, _) = ExecutionEnvironment.forTest()
        val command =
            MetalavaCommand(
                executionEnvironment = executionEnvironment,
                tracer = Tracer.getStubTracer(),
            )
        command.subcommands(RecordingDefaultCommand())

        val exception =
            assertThrows(MetalavaCliException::class.java) {
                command.processThrowCliException(arrayOf(ARG_NO_COLOR, "--value", "hello"))
            }
        assertEquals(
            "Error: no such option: \"--value\". hint: \"sub\" has an option \"--value\"",
            exception.stderr.lineSequence().first(),
        )
    }

    @Test
    fun `Test no such option with sub-command hint styles names when --color is passed`() {
        fun renderError(colorArg: String): String {
            val (executionEnvironment, _, _) = ExecutionEnvironment.forTest()
            val command =
                MetalavaCommand(
                    executionEnvironment = executionEnvironment,
                    tracer = Tracer.getStubTracer(),
                )
            command.subcommands(RecordingDefaultCommand())
            val exception =
                assertThrows(MetalavaCliException::class.java) {
                    command.processThrowCliException(arrayOf(colorArg, "--value", "hello"))
                }
            return exception.stderr
        }

        val styled = renderError(ARG_COLOR)
        val plain = renderError(ARG_NO_COLOR)
        val styledFirstLine = styled.lineSequence().first()

        assertEquals(
            "Error: no such option: \"${stylingTerminal.bold("--value")}\". " +
                "hint: \"${stylingTerminal.bold("sub")}\" has an option " +
                "\"${stylingTerminal.bold("--value")}\"",
            styledFirstLine,
        )
        assertEquals(plain, styled.stripAnsiEscapes())
    }

    /** Sub-command registering its own [CommonOptions] to verify per-instance option isolation. */
    private class NestedCommonCommand :
        MetalavaSubCommand(help = "Nested common options.", printHelpOnEmptyArgs = false) {
        val nestedCommon by CommonOptions()
        var observedParentTerminal: Terminal? = null
        var observedNestedTerminal: Terminal? = null

        override fun run() {
            observedParentTerminal = commonOptions.unsafeTerminal
            observedNestedTerminal = nestedCommon.unsafeTerminal
        }
    }

    @Test
    fun `Test nested CommonOptions does not inherit parent eager terminal`() {
        run {
            val (executionEnvironment, _, stderr) = ExecutionEnvironment.forTest()
            val subCommand = NestedCommonCommand()
            val command =
                MetalavaCommand(
                    executionEnvironment = executionEnvironment,
                    tracer = Tracer.getStubTracer(),
                )
            command.subcommands(subCommand)

            val exitCode = command.process(arrayOf(ARG_COLOR, subCommand.commandName))

            assertEquals(0, exitCode)
            assertEquals("", stderr.toString())
            assertEquals(stylingTerminal, subCommand.observedParentTerminal)
            assertNull(subCommand.observedNestedTerminal)
        }

        run {
            val (executionEnvironment, _, stderr) = ExecutionEnvironment.forTest()
            val subCommand = NestedCommonCommand()
            val command =
                MetalavaCommand(
                    executionEnvironment = executionEnvironment,
                    tracer = Tracer.getStubTracer(),
                )
            command.subcommands(subCommand)

            val exitCode = command.process(arrayOf(ARG_COLOR, subCommand.commandName, ARG_NO_COLOR))

            assertEquals(0, exitCode)
            assertEquals("", stderr.toString())
            assertEquals(stylingTerminal, subCommand.observedParentTerminal)
            assertEquals(plainTerminal, subCommand.observedNestedTerminal)
        }
    }

    /** Parent sub-command allowing multiple invocations of [RepeatableItemCommand]. */
    private class RepeatableParentCommand :
        MetalavaSubCommand(
            help = "Repeatable parent.",
            printHelpOnEmptyArgs = true,
            allowMultipleSubcommands = true,
        ) {
        override fun run() {}
    }

    /** Repeatable child sub-command with a deprecated option. */
    private class RepeatableItemCommand :
        MetalavaSubCommand(help = "Repeatable item.", printHelpOnEmptyArgs = false) {
        val legacy by option("--legacy").deprecated("use --label instead")
        val label by option("--label")

        override fun run() {
            stdout.println("legacy=$legacy label=$label")
        }
    }

    @Test
    fun `Test repeated sub-command invocations do not duplicate deprecation warnings`() {
        val (executionEnvironment, stdout, stderr) = ExecutionEnvironment.forTest()
        val itemCommand = RepeatableItemCommand()
        val parentCommand = RepeatableParentCommand()
        parentCommand.subcommands(itemCommand)

        val command =
            MetalavaCommand(
                executionEnvironment = executionEnvironment,
                tracer = Tracer.getStubTracer(),
            )
        command.subcommands(parentCommand)

        val exitCode =
            command.process(
                arrayOf(
                    ARG_NO_COLOR,
                    parentCommand.commandName,
                    itemCommand.commandName,
                    "--legacy",
                    "a",
                    itemCommand.commandName,
                    "--label",
                    "b",
                    itemCommand.commandName,
                    "--legacy",
                    "c",
                ),
            )

        assertEquals(0, exitCode)
        assertEquals(
            """
                legacy=a label=null
                legacy=null label=b
                legacy=c label=null
            """
                .trimIndent(),
            stdout.toString().trim(),
        )
        assertEquals(
            """
                use --label instead
                use --label instead
            """
                .trimIndent(),
            stderr.toString().trim(),
        )
    }

    @Test
    fun `Test typo correction filters option names for non-option tokens`() {
        val (executionEnvironment, _, _) = ExecutionEnvironment.forTest()
        val subCommand =
            object : MetalavaSubCommand(help = "A test sub-command.") {
                override fun run() {}
            }
        val helpCommand = HelpCommand()
        val issuesCommand =
            helpCommand.registeredSubcommands().filterIsInstance<IssuesCommand>().single()
        val command =
            MetalavaCommand(
                executionEnvironment = executionEnvironment,
                tracer = Tracer.getStubTracer(),
            )
        command.subcommands(subCommand, helpCommand)
        command.resetContext()

        val candidates = listOf("main", "help", "--version", "--help")
        for (target in listOf(command, subCommand, helpCommand, issuesCommand)) {
            val suggestor = target.currentContext.suggestTypoCorrection
            assertEquals(emptyList<String>(), suggestor("version", candidates))
            assertEquals(listOf("main"), suggestor("mian", candidates))
            assertEquals(listOf("--version"), suggestor("--versin", candidates))
        }
    }
}
