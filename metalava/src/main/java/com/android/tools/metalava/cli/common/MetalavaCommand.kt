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
import com.android.tools.metalava.trace
import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.core.CoreCliktCommand
import com.github.ajalt.clikt.core.FileNotFound
import com.github.ajalt.clikt.core.MultiUsageError
import com.github.ajalt.clikt.core.NoSuchOption
import com.github.ajalt.clikt.core.PrintHelpMessage
import com.github.ajalt.clikt.core.PrintMessage
import com.github.ajalt.clikt.core.UsageError
import com.github.ajalt.clikt.core.context
import com.github.ajalt.clikt.output.ParameterFormatter
import com.github.ajalt.clikt.parameters.arguments.argument
import com.github.ajalt.clikt.parameters.arguments.multiple
import com.github.ajalt.clikt.parameters.groups.provideDelegate
import com.github.ajalt.clikt.parameters.options.eagerOption
import com.github.ajalt.clikt.parameters.options.flag
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parsers.CommandLineParser
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.PrintWriter
import java.util.IdentityHashMap

const val ARG_VERSION = "--version"

/**
 * Main metalava command.
 *
 * If no subcommand is specified in the arguments that are passed to [parseAndRun] then this will
 * invoke the subcommand called [defaultCommandName] passing in all the arguments not already
 * consumed by Clikt options.
 */
open class MetalavaCommand(
    internal val executionEnvironment: ExecutionEnvironment,

    /**
     * The optional name of the default subcommand to run if no subcommand is provided in the
     * command line arguments.
     */
    private val defaultCommandName: String? = null,
    internal val tracer: Tracer,
) : CoreCliktCommand() {

    // Gather all the options and arguments into a list so that they can be handled by some
    // non-Clikt option processor which it is assumed that the default command, if specified, has.
    override val treatUnknownOptionsAsArgs: Boolean
        get() = defaultCommandName != null

    // Call run on this command even if no sub-command is provided.
    override val invokeWithoutSubcommand: Boolean = true

    override fun help(context: Context): String =
        """
            Extracts metadata from source code to generate artifacts such as the signature files,
            the SDK stub files, external annotations etc.
        """
            .trimIndent()

    private val stdout = executionEnvironment.stdout
    private val stderr = executionEnvironment.stderr

    init {
        context {
            // Do not re-expand @argfiles or re-print already-emitted root deprecation messages
            // during the second-pass default subcommand dispatch.
            configureJvmEnvironment(
                executionEnvironment = executionEnvironment,
                expandArgFiles = !isDispatchingDefaultCommand,
            )
            filterOptionTypoSuggestions()

            localization = MetalavaLocalization()

            printExtraMessages = !isDispatchingDefaultCommand

            /**
             * Disable built in help.
             *
             * See [showHelp] for an explanation.
             */
            helpOptionNames = emptySet()

            // Override the help formatter to use Metalava's special formatter.
            helpFormatter = { context ->
                MetalavaHelpFormatter(
                    { common.terminal },
                    context.localization,
                )
            }
        }

        // Print the version number if requested.
        eagerOption(
            help = "Show the version and exit",
            names = setOf(ARG_VERSION),
            // Abort the processing of options immediately to display the version and exit.
            action = { throw PrintVersionException() }
        )

        // Add the --print-stack-trace option.
        eagerOption(
            "--print-stack-trace",
            help =
                """
                    Print the stack trace of any exceptions that will cause metalava to exit.
                    (default: no stack trace)
                """
                    .trimIndent(),
            action = { printStackTrace = true }
        )
    }

    /** Group of common options. */
    val common by CommonOptions()

    /**
     * True if a stack trace should be output for any exception that is thrown and causes metalava
     * to exit.
     *
     * Uses a real property that is set by an eager option action rather than a normal Clikt option
     * so that it will be readable even if metalava aborts before it has been processed. Otherwise,
     * exceptions that were thrown before the option was processed would cause this field to be
     * accessed to see whether their stack trace should be printed. That access would fail and
     * obscure the original error.
     */
    private var printStackTrace: Boolean = false

    /**
     * A custom, non-eager help option that allows [CommonOptions] like [CommonOptions.terminal] to
     * be used when generating the help output.
     *
     * The built-in help option is eager and throws a [PrintHelpMessage] exception which aborts the
     * processing of other options preventing their use when generating the help output.
     *
     * Currently, this does not support `-?` for help as Clikt considers that to be an invalid flag.
     * However, `-?` is still supported for backwards compatibility using a workaround in
     * [showHelpAndExitIfRequested].
     */
    private val showHelp by option("-h", "--help", help = "Show this message and exit").flag()

    /** Property into which all the arguments (and unknown options) are gathered. */
    private val flags by
        argument(
                name = "flags",
                help = "See below.",
            )
            .multiple()

    /** A list of actions to perform after the command has been executed. */
    private val postCommandActions = mutableListOf<() -> Unit>()

    /**
     * Arguments constructed by [run] when no subcommand was explicitly supplied and
     * [defaultCommandName] is configured, to be dispatched by a second root [parseAndRun] in
     * [processThrowCliException].
     */
    private var pendingDefaultCommandArgs: Array<String>? = null

    /**
     * True while executing the second-pass [parseAndRun] for [defaultCommandName], preventing
     * already expanded or escaped `@` arguments from being expanded again.
     */
    private var isDispatchingDefaultCommand: Boolean = false

    /** Process the command, handling [MetalavaCliException]s. */
    fun process(args: Array<String>): Int {
        var exitCode = 0
        try {
            tracer.trace("processThrowCliException") { processThrowCliException(args) }
        } catch (_: PrintVersionException) {
            // Print the version and exit.
            stdout.println("\n$commandName version: ${Version.VERSION}")
        } catch (e: MetalavaCliException) {
            stdout.flush()
            stderr.flush()

            if (printStackTrace) {
                e.printStackTrace(stderr)
            } else {
                val prefix =
                    if (e.exitCode != 0) {
                        "Aborting: "
                    } else {
                        ""
                    }

                if (e.stderr.isNotBlank()) {
                    stderr.println("\n${prefix}${e.stderr}")
                }
                if (e.stdout.isNotBlank()) {
                    stdout.println("\n${prefix}${e.stdout}")
                }
            }

            exitCode = e.exitCode
        }

        // Perform any subcommand specific actions, e.g. flushing files they have opened, etc.
        tracer.trace("performPostCommandActions") { performPostCommandActions() }
        return exitCode
    }

    /**
     * Register a command to run after the command has been executed and after any thrown
     * [MetalavaCliException]s have been caught.
     */
    fun registerPostCommandAction(action: () -> Unit) {
        postCommandActions.add(action)
    }

    /** Perform actions registered by [registerPostCommandAction]. */
    fun performPostCommandActions() {
        postCommandActions.forEach { it() }
    }

    /** Process the command, throwing [MetalavaCliException]s. */
    fun processThrowCliException(args: Array<String>) {
        try {
            pendingDefaultCommandArgs = null
            isDispatchingDefaultCommand = false
            parseAndRun(args)

            val defaultArgs = pendingDefaultCommandArgs
            if (defaultArgs != null) {
                pendingDefaultCommandArgs = null
                isDispatchingDefaultCommand = true
                try {
                    parseAndRun(defaultArgs)
                } finally {
                    isDispatchingDefaultCommand = false
                }
            }
        } catch (e: PrintHelpMessage) {
            throw MetalavaCliException(
                stdout = (e.context?.command ?: this).getFormattedHelp().orEmpty(),
                exitCode = if (e.error) 1 else 0,
            )
        } catch (e: PrintMessage) {
            throw MetalavaCliException(
                stdout = e.message ?: "",
                exitCode = e.statusCode,
                cause = e,
            )
        } catch (e: NoSuchOption) {
            val message = formatNoSuchOptionError(e)
            throw MetalavaCliException(
                stderr = message,
                exitCode = e.statusCode,
                cause = e,
            )
        } catch (e: UsageError) {
            // Clikt 5's MultiUsageError.buildOrNull leaves MultiUsageError.context null while each
            // underlying error retains the failing subcommand's context.
            val errorContext =
                e.context
                    ?: (e as? MultiUsageError)?.errors?.firstNotNullOfOrNull { it.context }
                    ?: currentContext
            val message = errorContext.command.getFormattedHelp(e).orEmpty()
            throw MetalavaCliException(
                stderr = message,
                exitCode = e.statusCode,
                cause = e,
            )
        }
    }

    /** Parses [argv], emits any extra messages when enabled, and invokes matched commands. */
    private fun parseAndRun(argv: Array<String>) {
        val result = CommandLineParser.parse(this, argv.asList())
        val emittedMessageCounts = IdentityHashMap<CoreCliktCommand, Int>()
        CommandLineParser.run(result.invocation) { command ->
            // Clikt 5's CoreCliktCommand / CommandLineParser.run records extra messages (such as
            // deprecation warnings) in BaseCliktCommand.messages without automatically printing or
            // clearing them between repeated subcommand invocations. Track emitted counts per
            // command instance so each message is printed at most once when printExtraMessages is
            // enabled.
            val messages = command.messages
            val alreadyEmitted = emittedMessageCounts[command] ?: 0
            if (command.currentContext.printExtraMessages) {
                for (i in alreadyEmitted until messages.size) {
                    command.echo(messages[i], err = true)
                }
            }
            emittedMessageCounts[command] = messages.size
            command.run()
        }
    }

    /** Formats a [NoSuchOption] error along with the full help for the failing command. */
    private fun formatNoSuchOptionError(e: NoSuchOption): String = buildString {
        val errorContext = e.context ?: currentContext
        append(errorContext.localization.usageError())
        append(" ")
        append(e.formatMessage(errorContext.localization, ParameterFormatter.Plain))
        append("\n\n")
        append(errorContext.command.getFormattedHelp().orEmpty())
    }

    /**
     * Perform this command's actions.
     *
     * This is called after the command line parameters are parsed. If one of the sub-commands is
     * invoked then this is called before the sub-commands parameters are parsed.
     */
    override fun run() {
        val subcommand = currentContext.invokedSubcommand
        if (subcommand == null) {
            showHelpAndExitIfRequested()

            if (defaultCommandName != null) {
                // Validate that the configured default subcommand exists before dispatching.
                if (registeredSubcommands().none { it.commandName == defaultCommandName }) {
                    cliError(
                        "Invalid default command name '$defaultCommandName', expected one of '${registeredSubcommandNames().joinToString("', '")}'"
                    )
                }

                // Dispatch to the default subcommand by re-parsing on the root command with the
                // default subcommand name inserted after the parsed common options.
                pendingDefaultCommandArgs = buildDefaultCommandArgs(defaultCommandName, flags)
            }
        }
    }

    /**
     * Builds the argument array for dispatching to [defaultCommandName] on a second root
     * [parseAndRun], preserving the non-deprecated [CommonOptions] parsed in the first pass.
     */
    private fun buildDefaultCommandArgs(
        defaultCommandName: String,
        remainingArgs: List<String>,
    ): Array<String> =
        buildList {
                when (common.verbosity) {
                    Verbosity.QUIET -> add(ARG_QUIET)
                    Verbosity.VERBOSE -> add(ARG_VERBOSE)
                    Verbosity.NORMAL -> Unit
                }
                common.traceFile?.let { traceFile ->
                    add(ARG_TRACE_FILE)
                    add(traceFile)
                }
                when (val configuredTerminal = common.unsafeTerminal) {
                    stylingTerminal -> add(ARG_COLOR)
                    plainTerminal -> add(ARG_NO_COLOR)
                    null -> Unit
                    else -> error("Unexpected terminal: $configuredTerminal")
                }

                // Omit ARG_NO_BANNER so its deprecation warning is not emitted a second time.
                add(defaultCommandName)
                addAll(remainingArgs)
            }
            .toTypedArray()

    /**
     * Show help and exit if requested.
     *
     * Help is requested if [showHelp] is true or [flags] contains `-?`.
     */
    private fun showHelpAndExitIfRequested() {
        val remainingArgs = flags.toTypedArray()
        // Output help and exit if requested.
        if (showHelp || remainingArgs.contains("-?")) {
            throw PrintHelpMessage(currentContext)
        }
    }

    /**
     * Exception to use for the --version option to use for aborting the processing of options
     * immediately and allow the exception handling code to treat it specially.
     */
    private class PrintVersionException : RuntimeException()
}

/**
 * Get the containing [MetalavaCommand] by walking the context ancestor chain, or `null` if this
 * context is not attached to a [MetalavaCommand].
 */
private val Context.metalavaCommand: MetalavaCommand?
    get() =
        generateSequence(this) { it.parent }
            .map { it.command }
            .filterIsInstance<MetalavaCommand>()
            .firstOrNull()

/**
 * Get the containing [MetalavaCommand] by walking the context ancestor chain.
 *
 * Resolving via ancestors rather than `Context.obj` avoids colliding with subcommand context
 * objects and works before [MetalavaCommand.run] executes (for example, during eager `--help`).
 */
private val CoreCliktCommand.metalavaCommand: MetalavaCommand
    get() =
        if (this is MetalavaCommand) this
        else
            currentContext.metalavaCommand
                ?: error("Command $commandName is not attached to a MetalavaCommand")

/** The [ExecutionEnvironment] within which the command is being run. */
val CoreCliktCommand.executionEnvironment
    get() = metalavaCommand.executionEnvironment

/** The [PrintWriter] to use for error output from the command. */
val CoreCliktCommand.stderr
    get() = executionEnvironment.stderr

/** The [PrintWriter] to use for non-error output from the command. */
val CoreCliktCommand.stdout
    get() = executionEnvironment.stdout

/** The [InputStream] to use for input to the command. */
val CoreCliktCommand.stdin
    get() = executionEnvironment.stdin

val CoreCliktCommand.commonOptions
    // Retrieve the CommonOptions that is made available by the containing MetalavaCommand.
    get() = metalavaCommand.common

val CoreCliktCommand.terminal
    // Retrieve the terminal from the CommonOptions.
    get() = commonOptions.terminal

/**
 * The [Terminal] from the containing [MetalavaCommand]'s [CommonOptions], or [plainTerminal] if
 * this context is not attached to a [MetalavaCommand].
 */
internal val Context.terminal: Terminal
    get() = metalavaCommand?.common?.terminal ?: plainTerminal

val CoreCliktCommand.tracer
    // Retrieve the Tracer that is made available by the containing MetalavaCommand.
    get() = metalavaCommand.tracer

fun CoreCliktCommand.registerPostCommandAction(action: () -> Unit) {
    metalavaCommand.registerPostCommandAction(action)
}

/**
 * Configures JVM console output, `@argfile` expansion, environment variable lookup, and process
 * exit callbacks on Clikt 5's `CoreCliktCommand` context.
 */
internal fun Context.Builder.configureJvmEnvironment(
    executionEnvironment: ExecutionEnvironment? = null,
    expandArgFiles: Boolean = true,
) {
    echoMessage = { _, message, trailingNewline, err ->
        val text = if (trailingNewline) "${message ?: ""}\n" else "${message ?: ""}"
        if (executionEnvironment != null) {
            val writer = if (err) executionEnvironment.stderr else executionEnvironment.stdout
            writer.print(text)
        } else {
            val stream = if (err) System.err else System.out
            stream.print(text)
        }
    }
    readArgumentFile =
        if (expandArgFiles) {
            { filename ->
                try {
                    File(filename).readText()
                } catch (_: IOException) {
                    throw FileNotFound(filename)
                }
            }
        } else {
            null
        }
    readEnvvar = System::getenv
    exitProcess = { kotlin.system.exitProcess(it) }
}

/**
 * Configures typo correction suggestions so tokens that do not start with `-` ignore
 * option-prefixed candidates.
 *
 * Clikt 5.2+ includes option names in sub-command typo candidates (Clikt #586), whereas Clikt 5.1.0
 * only suggests sub-command names. Filtering option candidates keeps typo suggestions identical
 * across AOSP (Clikt 5.1.0) and Google3 (Clikt 5.2.x).
 */
internal fun Context.Builder.filterOptionTypoSuggestions() {
    val defaultSuggestor = suggestTypoCorrection
    suggestTypoCorrection = { enteredValue, possibleValues ->
        val filteredCandidates =
            if (enteredValue.startsWith("-")) {
                possibleValues
            } else {
                possibleValues.filterNot { it.startsWith("-") }
            }
        defaultSuggestor(enteredValue, filteredCandidates)
    }
}
