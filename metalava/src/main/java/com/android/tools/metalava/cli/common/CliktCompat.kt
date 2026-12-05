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

import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.core.CoreCliktCommand
import com.github.ajalt.clikt.core.FileNotFound
import com.github.ajalt.clikt.core.MultiUsageError
import com.github.ajalt.clikt.core.NoSuchOption
import com.github.ajalt.clikt.core.ParameterHolder
import com.github.ajalt.clikt.core.PrintHelpMessage
import com.github.ajalt.clikt.core.PrintMessage
import com.github.ajalt.clikt.core.UsageError
import com.github.ajalt.clikt.output.HelpFormatter
import com.github.ajalt.clikt.output.Localization
import com.github.ajalt.clikt.output.ParameterFormatter
import com.github.ajalt.clikt.parameters.options.Option as CliktOption
import com.github.ajalt.clikt.parameters.options.OptionDelegate
import com.github.ajalt.clikt.parameters.options.help
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.options.switch
import com.github.ajalt.clikt.parameters.options.transformAll
import com.github.ajalt.clikt.parsers.CommandLineParser
import java.io.File
import java.io.IOException
import java.util.IdentityHashMap

// Temporary compatibility layer for incremental Clikt 3 -> Clikt 5 migration.
// TODO(b/593758618): Inline and remove once Metalava, Android, and Google3 are all on Clikt 5.

/**
 * Alias for Clikt's concrete command base class (`CliktCommand` in Clikt 3, `CoreCliktCommand` in
 * Clikt 5).
 */
typealias MetalavaCliktCommand = CoreCliktCommand

/**
 * Temporary base class bridging Clikt 3's `CliktCommand` constructor parameters to Clikt 5's
 * [CoreCliktCommand] overridable methods and properties.
 */
abstract class CompatCliktCommand(
    help: String = "",
    epilog: String = "",
    name: String? = null,
    override val invokeWithoutSubcommand: Boolean = false,
    override val printHelpOnEmptyArgs: Boolean = false,
    override val helpTags: Map<String, String> = emptyMap(),
    override val autoCompleteEnvvar: String? = "",
    override val allowMultipleSubcommands: Boolean = false,
    override val treatUnknownOptionsAsArgs: Boolean = false,
    override val hiddenFromHelp: Boolean = false,
) : CoreCliktCommand(name = name) {
    private val commandHelpText: String = help
    private val commandHelpEpilogText: String = epilog

    override fun help(context: Context): String = commandHelpText

    override fun helpEpilog(context: Context): String = commandHelpEpilogText
}

/**
 * Parses [argv] and invokes this command.
 *
 * Uses a distinct name from `parse` because `parse` is a member method in Clikt 3 and an extension
 * function in Clikt 5.
 */
internal fun MetalavaCliktCommand.parseClikt(argv: Array<String>) {
    val result = CommandLineParser.parse(this, argv.asList())
    val emittedMessageCounts = IdentityHashMap<CoreCliktCommand, Int>()
    CommandLineParser.run(result.invocation) { command ->
        // Clikt 5's CoreCliktCommand / CommandLineParser.run records extra messages (such as
        // deprecation warnings) in BaseCliktCommand.messages without automatically printing or
        // clearing them between repeated subcommand invocations. Track emitted counts per command
        // instance so each message is printed at most once when printExtraMessages is enabled.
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

/** Creates a [PrintHelpMessage] for this command. */
internal fun MetalavaCliktCommand.printHelpMessageCompat(error: Boolean = false): PrintHelpMessage =
    PrintHelpMessage(currentContext, error = error)

/** Returns the formatted help text for this command. */
internal fun MetalavaCliktCommand.formattedHelpCompat(): String = getFormattedHelp().orEmpty()

/** Returns the formatted help text for a caught [PrintHelpMessage]. */
internal fun PrintHelpMessage.formattedHelpCompat(fallbackCommand: MetalavaCliktCommand): String =
    (context?.command ?: fallbackCommand).getFormattedHelp().orEmpty()

/** Exit code associated with a caught [PrintMessage]. */
internal val PrintMessage.exitCodeCompat: Int
    get() = statusCode

/** Formats a [UsageError] with its usage line and error message. */
internal fun MetalavaCliktCommand.formatUsageErrorCompat(e: UsageError): String {
    // Clikt 5's MultiUsageError.buildOrNull leaves MultiUsageError.context null while each
    // underlying error retains the failing subcommand's context.
    val errorContext =
        e.context
            ?: (e as? MultiUsageError)?.errors?.firstNotNullOfOrNull { it.context }
            ?: currentContext
    return errorContext.command.getFormattedHelp(e).orEmpty()
}

/** Formats a [NoSuchOption] error along with the full help for the failing command. */
internal fun MetalavaCliktCommand.formatNoSuchOptionErrorCompat(e: NoSuchOption): String =
    buildString {
        val errorContext = e.context ?: currentContext
        append(errorContext.localization.usageError())
        append(" ")
        append(e.formatMessage(errorContext.localization, ParameterFormatter.Plain))
        append("\n\n")
        append(errorContext.command.getFormattedHelp().orEmpty())
    }

/**
 * Temporary base class bridging Clikt 3's [HelpFormatter] (`formatUsage` and 4-arg `formatHelp`) to
 * Clikt 5's 5-arg `formatHelp(error, ...)`.
 */
internal abstract class CompatHelpFormatter(
    protected val localization: Localization,
) : HelpFormatter {

    override fun formatHelp(
        error: UsageError?,
        prolog: String,
        epilog: String,
        parameters: List<HelpFormatter.ParameterHelp>,
        programName: String,
    ): String {
        if (error != null) {
            return buildString {
                append(formatUsageOutput(parameters, programName))
                append("\n\n")
                append(renderError(error))
            }
        }
        return formatHelpOutput(prolog, epilog, parameters, programName)
    }

    /** Formats one or more [UsageError]s using [localization]. */
    private fun renderError(error: UsageError): String {
        val errors = (error as? MultiUsageError)?.errors ?: listOf(error)
        return errors.joinToString("\n") {
            "${localization.usageError()} ${it.formatMessage(localization, ParameterFormatter.Plain)}"
        }
    }

    /** Formats the usage line for [parameters] and [programName]. */
    protected abstract fun formatUsageOutput(
        parameters: List<HelpFormatter.ParameterHelp>,
        programName: String,
    ): String

    /**
     * Formats the full help output without an error header.
     *
     * Subclasses override this hook instead of [HelpFormatter.formatHelp] so they stay decoupled
     * from Clikt's `formatHelp` signature differences across versions.
     */
    internal abstract fun formatHelpOutput(
        prolog: String,
        epilog: String,
        parameters: List<HelpFormatter.ParameterHelp>,
        programName: String,
    ): String
}

/**
 * Configures the [HelpFormatter] using a factory lambda, bridging Clikt 3's eager
 * `Context.Builder.helpFormatter` property to Clikt 5's lazy `(Context) -> HelpFormatter` lambda.
 */
internal fun Context.Builder.setHelpFormatterCompat(factory: (Localization) -> HelpFormatter) {
    helpFormatter = { context -> factory(context.localization) }
}

/**
 * Configures JVM console output and `@argfile` expansion, bridging Clikt 3's `CliktConsole` /
 * `expandArgumentFiles` to Clikt 5 [CoreCliktCommand]'s explicit `echoMessage`, `readArgumentFile`,
 * `readEnvvar`, and `exitProcess` callbacks.
 */
internal fun Context.Builder.configureJvmEnvironmentCompat(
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
 * Creates a switch option that is finalized eagerly in Clikt 5 so its value is available before
 * subcommand eager options (such as `--help`) run.
 *
 * In Clikt 3, parent commands finalize their options before subcommands are parsed, so a regular
 * [switch] option is already finalized before subcommand `--help` executes.
 */
internal fun <T : Any> ParameterHolder.eagerSwitchOption(
    name: String,
    help: String = "",
    vararg choices: Pair<String, T>,
): OptionDelegate<T?> {
    var cachedValue: Pair<Context, T>? = null
    return option(name, help = help, eager = true).switch(*choices).transformAll { values ->
        // Clikt 5's OptionGroup.finalize re-finalizes eager options with an empty invocation
        // list during finalizeCommand after finalizeEagerOptions already processed them. Cache
        // the eager result keyed by Context identity on this option instance so it is preserved
        // within the same parse, does not leak across nested contexts (which share Context.data),
        // and is cleared on the next parse's fresh Context.
        val resolved = values.lastOrNull()
        if (resolved != null) {
            cachedValue = context to resolved
            resolved
        } else {
            cachedValue?.takeIf { it.first === context }?.second
        }
    }
}

/**
 * Creates a [SideEffectOption] whose help text may depend on the Clikt [Context] (required in Clikt
 * 5 where `Option.optionHelp(context)` is a method rather than a property).
 */
internal fun ParameterHolder.sideEffectOptionWithLazyHelp(
    names: Array<out String>,
    helpProvider: (Context?) -> String,
    action: SideEffectAction,
): SideEffectOption =
    option(names = names)
        .help { helpProvider(context) }
        .copy(
            transformValue = { this.action(it) },
            transformEach = {},
            transformAll = {},
            validator = {},
        )

/** Returns the help text of this [CliktOption]. */
internal fun CliktOption.optionHelpCompat(context: Context?): String =
    optionHelp(requireNotNull(context))

/** Returns `true` if this option accepts multiple values per invocation. */
internal val HelpFormatter.ParameterHelp.Option.isRepeatableCompat: Boolean
    get() = nvalues.last > 1

/** Constructs a [HelpFormatter.ParameterHelp.Option] in tests across Clikt 3 and Clikt 5. */
internal fun createOptionHelpParamCompat(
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
