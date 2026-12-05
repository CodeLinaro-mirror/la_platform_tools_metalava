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

import com.github.ajalt.clikt.core.CliktCommand
import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.core.NoSuchOption
import com.github.ajalt.clikt.core.ParameterHolder
import com.github.ajalt.clikt.core.PrintHelpMessage
import com.github.ajalt.clikt.core.PrintMessage
import com.github.ajalt.clikt.core.UsageError
import com.github.ajalt.clikt.output.CliktConsole
import com.github.ajalt.clikt.output.HelpFormatter
import com.github.ajalt.clikt.output.Localization
import com.github.ajalt.clikt.parameters.options.Option as CliktOption
import com.github.ajalt.clikt.parameters.options.OptionDelegate
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.options.switch

// Temporary compatibility layer for incremental Clikt 3 -> Clikt 5 migration.
// TODO(b/593758618): Inline and remove once Metalava, Android, and Google3 are all on Clikt 5.

/**
 * Alias for Clikt's concrete command base class (`CliktCommand` in Clikt 3, `CoreCliktCommand` in
 * Clikt 5).
 */
typealias MetalavaCliktCommand = CliktCommand

/**
 * Temporary base class bridging Clikt 3's [CliktCommand] constructor parameters to Clikt 5's
 * `CoreCliktCommand` overridable methods and properties.
 */
abstract class CompatCliktCommand(
    help: String = "",
    epilog: String = "",
    name: String? = null,
    invokeWithoutSubcommand: Boolean = false,
    printHelpOnEmptyArgs: Boolean = false,
    helpTags: Map<String, String> = emptyMap(),
    autoCompleteEnvvar: String? = "",
    allowMultipleSubcommands: Boolean = false,
    treatUnknownOptionsAsArgs: Boolean = false,
    hiddenFromHelp: Boolean = false,
) :
    CliktCommand(
        help = help,
        epilog = epilog,
        name = name,
        invokeWithoutSubcommand = invokeWithoutSubcommand,
        printHelpOnEmptyArgs = printHelpOnEmptyArgs,
        helpTags = helpTags,
        autoCompleteEnvvar = autoCompleteEnvvar,
        allowMultipleSubcommands = allowMultipleSubcommands,
        treatUnknownOptionsAsArgs = treatUnknownOptionsAsArgs,
        hidden = hiddenFromHelp,
    )

/**
 * Parses [argv] and invokes this command.
 *
 * Uses a distinct name from `parse` because `parse` is a member method in Clikt 3 and an extension
 * function in Clikt 5.
 */
internal fun MetalavaCliktCommand.parseClikt(argv: Array<String>) {
    parse(argv)
}

/** Creates a [PrintHelpMessage] for this command. */
internal fun MetalavaCliktCommand.printHelpMessageCompat(error: Boolean = false): PrintHelpMessage =
    PrintHelpMessage(this, error)

/** Returns the formatted help text for this command. */
internal fun MetalavaCliktCommand.formattedHelpCompat(): String = getFormattedHelp()

/** Returns the formatted help text for a caught [PrintHelpMessage]. */
@Suppress("UNUSED_PARAMETER")
internal fun PrintHelpMessage.formattedHelpCompat(fallbackCommand: MetalavaCliktCommand): String =
    command.getFormattedHelp()

/** Exit code associated with a caught [PrintMessage]. */
internal val PrintMessage.exitCodeCompat: Int
    get() = if (error) 1 else 0

/** Formats a [UsageError] with its usage line and error message. */
internal fun MetalavaCliktCommand.formatUsageErrorCompat(e: UsageError): String = e.helpMessage()

/** Formats a [NoSuchOption] error along with the full help for the failing command. */
internal fun MetalavaCliktCommand.formatNoSuchOptionErrorCompat(e: NoSuchOption): String =
    buildString {
        val errorContext = e.context ?: currentContext
        e.message?.let { append(errorContext.localization.usageError(it)).append("\n\n") }
        append(errorContext.command.getFormattedHelp())
    }

/**
 * Temporary base class bridging Clikt 3's [HelpFormatter] (`formatUsage` and 4-arg `formatHelp`) to
 * Clikt 5's 5-arg `formatHelp(error, ...)`.
 */
internal abstract class CompatHelpFormatter(
    protected val localization: Localization,
) : HelpFormatter {

    override fun formatUsage(
        parameters: List<HelpFormatter.ParameterHelp>,
        programName: String,
    ): String = formatUsageOutput(parameters, programName)

    override fun formatHelp(
        prolog: String,
        epilog: String,
        parameters: List<HelpFormatter.ParameterHelp>,
        programName: String,
    ): String = formatHelpOutput(prolog, epilog, parameters, programName)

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
    helpFormatter = factory(localization)
}

/**
 * Configures JVM console output and `@argfile` expansion, bridging Clikt 3's `CliktConsole` /
 * `expandArgumentFiles` to Clikt 5 `CoreCliktCommand`'s explicit `echoMessage`, `readArgumentFile`,
 * `readEnvvar`, and `exitProcess` callbacks.
 */
internal fun Context.Builder.configureJvmEnvironmentCompat(
    executionEnvironment: ExecutionEnvironment? = null,
    expandArgFiles: Boolean = true,
) {
    if (executionEnvironment != null) {
        val stdout = executionEnvironment.stdout
        val stderr = executionEnvironment.stderr
        console =
            object : CliktConsole {
                override val lineSeparator: String
                    get() = "\n"

                override fun print(text: String, error: Boolean) {
                    if (error) {
                        stderr.print(text)
                    } else {
                        stdout.print(text)
                    }
                }

                override fun promptForLine(prompt: String, hideInput: Boolean): String? {
                    TODO("Not required")
                }
            }
    }
    expandArgumentFiles = expandArgFiles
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
): OptionDelegate<T?> = option(name, help = help).switch(*choices)

/**
 * Creates a [SideEffectOption] whose help text may depend on the Clikt [Context] (required in Clikt
 * 5 where `Option.optionHelp(context)` is a method rather than a property).
 */
internal fun ParameterHolder.sideEffectOptionWithLazyHelp(
    names: Array<out String>,
    helpProvider: (Context?) -> String,
    action: SideEffectAction,
): SideEffectOption = sideEffectOption(names = names, help = helpProvider(null), action = action)

/** Returns the help text of this [CliktOption]. */
@Suppress("UNUSED_PARAMETER")
internal fun CliktOption.optionHelpCompat(context: Context?): String = optionHelp

/** Returns `true` if this option accepts multiple values per invocation. */
internal val HelpFormatter.ParameterHelp.Option.isRepeatableCompat: Boolean
    get() = nvalues > 1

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
        nvalues = nvalues,
        tags = tags,
        groupName = groupName,
    )
