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
import com.github.ajalt.clikt.core.PrintHelpMessage
import com.github.ajalt.clikt.core.PrintMessage
import com.github.ajalt.clikt.core.UsageError
import com.github.ajalt.clikt.output.HelpFormatter
import com.github.ajalt.clikt.output.Localization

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
        console = MetalavaConsole(executionEnvironment)
    }
    expandArgumentFiles = expandArgFiles
}
