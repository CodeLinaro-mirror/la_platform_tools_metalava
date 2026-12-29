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

package com.android.tools.metalava.cli.help

import com.android.tools.metalava.cli.common.MetalavaHelpFormatter
import com.android.tools.metalava.cli.common.MetalavaLocalization
import com.android.tools.metalava.cli.common.Terminal
import com.android.tools.metalava.cli.common.TerminalColor
import com.android.tools.metalava.cli.common.TerminalStyle
import com.android.tools.metalava.cli.common.filterOptionTypoSuggestions
import com.android.tools.metalava.cli.common.formatSeverityLabel
import com.android.tools.metalava.cli.common.formatTable
import com.android.tools.metalava.cli.common.stdout
import com.android.tools.metalava.cli.common.terminal
import com.android.tools.metalava.reporter.IssueRegistry
import com.android.tools.metalava.reporter.Issues.Issue
import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.core.CoreCliktCommand
import com.github.ajalt.clikt.core.context
import com.github.ajalt.clikt.core.subcommands
import com.github.ajalt.clikt.output.HelpFormatter
import com.github.ajalt.clikt.output.Localization
import java.util.Locale

/**
 * Command providing help for all issues registered in [issueRegistry].
 *
 * @param issueRegistry the [IssueRegistry] whose issues are exposed as help subcommands.
 */
class IssuesCommand(
    private val issueRegistry: IssueRegistry = IssueRegistry.default,
) : CoreCliktCommand() {

    override val invokeWithoutSubcommand: Boolean = true

    override fun help(context: Context): String =
        "Provides help related to issues and issue reporting"

    init {
        context {
            filterOptionTypoSuggestions()

            localization =
                object : MetalavaLocalization() {
                    override fun commandMetavar(): String {
                        return "<issue>?"
                    }

                    override fun noSuchSubcommand(
                        name: String,
                        possibilities: List<String>
                    ): String {
                        return "no such issue: \"$name\"" +
                            when (possibilities.size) {
                                0 -> ""
                                1 -> ". Did you mean \"${possibilities[0]}\"?"
                                else ->
                                    possibilities.joinToString(
                                        prefix = ". (Possible issues: ",
                                        postfix = ")"
                                    )
                            }
                    }
                }

            helpFormatter = { context ->
                IssueTableFormatter(
                    issues = issueRegistry.all,
                    terminalSupplier = this@IssuesCommand::terminal,
                    localization = context.localization,
                )
            }

            // Help options make no sense on a help command.
            helpOptionNames = emptySet()
        }
        subcommands(issueRegistry.all.map { IssueCommand(it, issueRegistry) })
    }

    override fun run() {
        if (currentContext.invokedSubcommand == null) {
            stdout.println(getFormattedHelp().orEmpty())
        }
    }
}

private class IssueTableFormatter(
    private val issues: List<Issue>,
    terminalSupplier: () -> Terminal,
    localization: Localization,
) : MetalavaHelpFormatter(terminalSupplier = terminalSupplier, localization = localization) {

    override fun formatHelpOutput(
        prolog: String,
        epilog: String,
        parameters: List<HelpFormatter.ParameterHelp>,
        programName: String,
    ): String {
        val formattedProgramName = terminal.colorize(programName, TerminalColor.BLUE)
        val accentStyle = TerminalStyle(foreground = TerminalColor.YELLOW)
        val rows =
            issues.map { issue ->
                listOf(
                    "  ${terminal.bold(issue.name)}",
                    issue.category.name.lowercase(Locale.US),
                    formatSeverityLabel(issue.defaultLevel, terminal),
                )
            }
        return buildString {
            addUsage(parameters, formattedProgramName)
            addProlog(prolog)
            if (rows.isNotEmpty()) {
                append("\n\n")
                append(
                    formatTable(
                        headers = listOf("Available Issues", "Category", "Default Severity"),
                        rows = rows,
                        terminal = terminal,
                        headerStyle = accentStyle,
                        borderStyle = accentStyle,
                    )
                )
            }
        }
    }
}
