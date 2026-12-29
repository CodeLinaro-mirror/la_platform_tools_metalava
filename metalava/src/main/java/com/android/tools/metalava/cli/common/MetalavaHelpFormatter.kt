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

import com.github.ajalt.clikt.core.MultiUsageError
import com.github.ajalt.clikt.core.UsageError
import com.github.ajalt.clikt.output.HelpFormatter
import com.github.ajalt.clikt.output.HelpFormatter.ParameterHelp
import com.github.ajalt.clikt.output.HelpFormatter.ParameterHelp.Argument
import com.github.ajalt.clikt.output.HelpFormatter.ParameterHelp.Group
import com.github.ajalt.clikt.output.HelpFormatter.ParameterHelp.Option
import com.github.ajalt.clikt.output.HelpFormatter.ParameterHelp.Subcommand
import com.github.ajalt.clikt.output.Localization
import com.github.ajalt.clikt.output.ParameterFormatter
import org.commonmark.node.Paragraph

/** Minimum columns left for inline usage text before wrapping it below the command name. */
private const val MIN_USAGE_MARGIN = 20

/**
 * The fixed width of the first column containing option, argument, and sub-command names. Chosen to
 * produce the same indentation for option descriptions as was produced by `Options.usage`.
 */
private const val FIXED_COLUMN_WIDTH = 41

/** Width threshold below which the first definition-list column scales down proportionally. */
private const val RESPONSIVE_WIDTH_THRESHOLD = 100

/** Lower bound in columns for the scaled definition-list label column on narrow terminals. */
private const val MIN_COLUMN_WIDTH = 16

private const val INDENT = "  "
private const val COL_SPACING = 2

/** Metalava specific implementation of [HelpFormatter]. */
internal open class MetalavaHelpFormatter(
    terminalSupplier: () -> Terminal,
    private val localization: Localization,
) : HelpFormatter {

    /**
     * Property for accessing the [Terminal] instance that should be used to style (or not) help
     * text.
     */
    protected val terminal: Terminal by lazy { terminalSupplier() }

    /** Effective line width taken from [terminal]. */
    protected val lineWidth: Int
        get() = terminal.width

    /** First-column width for definition lists, keeping [FIXED_COLUMN_WIDTH] on wide terminals. */
    private val columnWidth: Int
        get() =
            if (lineWidth >= RESPONSIVE_WIDTH_THRESHOLD) {
                FIXED_COLUMN_WIDTH
            } else {
                (lineWidth / 3).coerceIn(MIN_COLUMN_WIDTH, FIXED_COLUMN_WIDTH)
            }

    /** Formats option, argument, and subcommand names in [UsageError] messages. */
    private val parameterFormatter = TerminalParameterFormatter { terminal }

    /**
     * The name of the group to which options will be added if they do not belong to another group.
     * This has to match the name of the default options title minus the trailing `:`.
     */
    private val defaultOptionGroupName = localization.optionsTitle().removeSuffix(":")

    override fun formatHelp(
        error: UsageError?,
        prolog: String,
        epilog: String,
        parameters: List<ParameterHelp>,
        programName: String,
    ): String {
        if (error != null) {
            return buildString {
                addUsage(parameters, programName)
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
            "${localization.usageError()} ${it.formatMessage(localization, parameterFormatter)}"
        }
    }

    /** Formats the full help output without an error header. */
    internal open fun formatHelpOutput(
        prolog: String,
        epilog: String,
        parameters: List<ParameterHelp>,
        programName: String,
    ): String {
        val formattedProgramName = terminal.colorize(programName, TerminalColor.BLUE)

        val transformedParameters =
            parameters
                .asSequence()
                // Force all options to belong to a group. This is needed because options without
                // any group name (such as help and version) would otherwise be ordered after option
                // groups, whereas metalava help expects them first.
                .map {
                    when (it) {
                        is Option ->
                            if (it.groupName == null) it.copy(groupName = defaultOptionGroupName)
                            else it
                        else -> it
                    }
                }
                // Map a composite option to multiple separate options for help formatting only.
                .flatMap { v ->
                    if (v is Option && v.isCompositeOption()) {
                        v.decompose()
                    } else {
                        sequenceOf(v)
                    }
                }
                // Force the options in the default group (like help) to come first.
                .sortedBy { (it as? Option)?.groupName != defaultOptionGroupName }
                .toList()

        return buildString {
            addUsage(transformedParameters, formattedProgramName)
            addProlog(prolog)
            addOptions(transformedParameters)
            addArguments(transformedParameters)
            addCommands(transformedParameters)
            addEpilog(epilog)
        }
    }

    /** Formats and appends the usage line to this builder. */
    protected fun StringBuilder.addUsage(
        parameters: List<ParameterHelp>,
        programName: String,
    ) {
        val prog = "${renderSectionTitle(localization.usageTitle())} $programName"
        val usage = buildString {
            if (parameters.any { it is Option }) {
                append(localization.optionsMetavar())
            }

            parameters.filterIsInstance<Argument>().forEach {
                append(" ")
                if (!it.required) append("[")
                append(it.name)
                if (!it.required) append("]")
                if (it.repeatable) append("...")
            }

            if (parameters.any { it is Subcommand }) {
                append(" ").append(localization.commandMetavar())
            }
        }

        if (usage.isEmpty()) {
            append(prog)
        } else if (
            prog.visibleLength() >= lineWidth - MIN_USAGE_MARGIN &&
                prog.visibleLength() + usage.visibleLength() > lineWidth - 2
        ) {
            append(prog).append("\n")
            val usageIndent = " ".repeat(minOf(lineWidth / 3, 11))
            wrapHelpParagraphLine(
                text = usage,
                sb = this,
                width = lineWidth,
                initialIndent = usageIndent,
                subsequentIndent = usageIndent,
            )
        } else {
            val usageIndent = " ".repeat(prog.visibleLength() + 1)
            wrapHelpParagraphLine(
                text = usage,
                sb = this,
                width = lineWidth,
                initialIndent = "$prog ",
                subsequentIndent = usageIndent,
            )
        }
    }

    /** Renders and appends the CommonMark prolog text, if non-empty. */
    protected fun StringBuilder.addProlog(prolog: String) {
        if (prolog.isNotEmpty()) {
            append("\n\n")
            append(
                renderMarkdownToTerminal(
                    markdown = prolog,
                    terminal = terminal,
                    width = lineWidth,
                    initialIndent = INDENT,
                    subsequentIndent = INDENT,
                )
            )
        }
    }

    /** Formats and appends all option groups in order. */
    private fun StringBuilder.addOptions(parameters: List<ParameterHelp>) {
        val groupsByName = parameters.filterIsInstance<Group>().associateBy { it.name }
        parameters
            .filterIsInstance<Option>()
            .groupBy { it.groupName }
            .toList()
            .sortedBy { it.first == null }
            .forEach { (title, params) ->
                addOptionGroup(
                    title = title?.let { "$it:" } ?: localization.optionsTitle(),
                    help = groupsByName[title]?.help,
                    parameters = params,
                )
            }
    }

    /** Formats a single option group section, rendering any group help text as CommonMark. */
    private fun StringBuilder.addOptionGroup(
        title: String,
        help: String?,
        parameters: List<Option>,
    ) {
        val options =
            parameters.map {
                val names = mutableListOf(joinNamesForOption(it.names))
                if (it.secondaryNames.isNotEmpty()) {
                    names += joinNamesForOption(it.secondaryNames)
                }
                DefinitionRow(
                    col1 = names.joinToString(" / ", postfix = optionMetavar(it)),
                    col2 = renderHelpText(it.help, it.tags),
                )
            }
        if (options.isNotEmpty()) {
            append("\n")
            section(title)
            if (help != null) {
                append("\n")
                append(
                    renderMarkdownToTerminal(
                        markdown = help,
                        terminal = terminal,
                        width = lineWidth,
                        initialIndent = INDENT,
                        subsequentIndent = INDENT,
                    )
                )
                append("\n\n")
            }
            appendDefinitionList(options)
        }
    }

    /** Formats and appends the positional arguments section, if any argument has help text. */
    private fun StringBuilder.addArguments(parameters: List<ParameterHelp>) {
        val arguments =
            parameters.filterIsInstance<Argument>().map {
                DefinitionRow(
                    col1 = renderArgumentName(it.name),
                    col2 = renderHelpText(it.help, it.tags),
                )
            }
        if (arguments.isNotEmpty() && arguments.any { it.col2.isNotEmpty() }) {
            append("\n")
            section(localization.argumentsTitle())
            appendDefinitionList(arguments)
        }
    }

    /** Formats and appends the sub-commands section, if any sub-commands are present. */
    private fun StringBuilder.addCommands(parameters: List<ParameterHelp>) {
        val commands =
            parameters.filterIsInstance<Subcommand>().map {
                DefinitionRow(
                    col1 = renderSubcommandName(it.name),
                    col2 = renderHelpText(it.help, it.tags),
                )
            }
        if (commands.isNotEmpty()) {
            append("\n")
            section(localization.commandsTitle())
            appendDefinitionList(commands)
        }
    }

    /** Renders and appends the CommonMark epilog text, if non-empty. */
    private fun StringBuilder.addEpilog(epilog: String) {
        if (epilog.isNotEmpty()) {
            append("\n\n")
            append(
                renderMarkdownToTerminal(markdown = epilog, terminal = terminal, width = lineWidth)
            )
        }
    }

    /** Formats a two-column definition list using [columnWidth], rendering values as CommonMark. */
    private fun StringBuilder.appendDefinitionList(rows: List<DefinitionRow>) {
        if (rows.isEmpty()) return
        val firstColWidth = columnWidth
        val subsequentIndent = " ".repeat(INDENT.visibleLength() + firstColWidth + COL_SPACING)
        for ((i, row) in rows.withIndex()) {
            val (col1, col2) = row
            if (i > 0) append("\n")

            if (col2.isBlank()) {
                append(INDENT).append(col1)
            } else {
                val col1Width = col1.visibleLength()
                val initialIndent =
                    if (col1Width > firstColWidth) {
                        // Start the description on the following line when the name column
                        // exceeds the configured column width.
                        append(INDENT).append(col1).append("\n")
                        subsequentIndent
                    } else {
                        buildString {
                            append(INDENT).append(col1)
                            repeat(firstColWidth - col1Width + COL_SPACING) { append(" ") }
                        }
                    }

                append(
                    renderMarkdownToTerminal(
                        markdown = col2,
                        terminal = terminal,
                        width = lineWidth,
                        initialIndent = initialIndent,
                        subsequentIndent = subsequentIndent,
                    )
                )
            }
        }
    }

    /** Appends a styled section header. */
    private fun StringBuilder.section(title: String) {
        append("\n").append(renderSectionTitle(title)).append("\n")
    }

    /** Joins option names with short options ordered before long `--` options. */
    private fun joinNamesForOption(names: Set<String>): String =
        names.sortedBy { it.startsWith("--") }.joinToString(", ") { renderOptionName(it) }

    /** Formats the optional metavar suffix for an [Option]. */
    private fun optionMetavar(option: Option): String {
        val metavar = option.metavar ?: return ""

        // Clikt 5's choice() formats metavars as `(a|b)` instead of Clikt 3's `[a|b]`. Preserve
        // `[a|b]` to keep Metalava's CLI help format consistent across the upgrade.
        val formattedMetavar =
            if (metavar.startsWith("(") && metavar.endsWith(")") && "|" in metavar) {
                "[${metavar.substring(1, metavar.length - 1)}]"
            } else {
                metavar
            }
        return if (option.nvalues.last > 1) " $formattedMetavar..." else " $formattedMetavar"
    }

    /**
     * Appends any visible help [tags] to [help], separating them with a blank line when [help] ends
     * in a non-paragraph CommonMark block so tags do not merge into or break that block.
     */
    private fun renderHelpText(help: String, tags: Map<String, String>): String {
        val renderedTags =
            tags.entries
                .sortedBy { it.key }
                .filter { (k, v) -> shouldShowTag(k, v) }
                .joinToString(" ") { (k, v) -> renderTag(k, v) }
        return when {
            renderedTags.isEmpty() -> help
            help.isEmpty() -> renderedTags
            endsWithStructuredBlock(help) -> "$help\n\n$renderedTags"
            else -> "$help $renderedTags"
        }
    }

    /** Returns `true` when [help] ends in a non-paragraph CommonMark block. */
    private fun endsWithStructuredBlock(help: String): Boolean =
        parseCommonMark(help).lastChild.let { it != null && it !is Paragraph }

    /** Returns `true` if a help tag should be shown in the rendered description. */
    private fun shouldShowTag(tag: String, value: String): Boolean =
        when (tag) {
            HelpFormatter.Tags.DEFAULT -> value.isNotBlank()
            HelpFormatter.Tags.REQUIRED -> true
            else -> true
        }

    /** Formats a single help tag as `(tag)` or `(tag: value)`. */
    private fun renderTag(tag: String, value: String): String {
        val localizedTag =
            when (tag) {
                HelpFormatter.Tags.DEFAULT -> localization.helpTagDefault()
                HelpFormatter.Tags.REQUIRED -> localization.helpTagRequired()
                else -> tag
            }
        return if (value.isBlank()) "($localizedTag)" else "($localizedTag: $value)"
    }

    private fun renderArgumentName(name: String): String = terminal.bold(name)

    private fun renderOptionName(name: String): String = terminal.bold(name)

    private fun renderSectionTitle(title: String): String =
        terminal.colorize(title, TerminalColor.YELLOW)

    private fun renderSubcommandName(name: String): String = terminal.bold(name)

    /** A single row in a two-column help definition list. */
    private data class DefinitionRow(val col1: String, val col2: String)
}

/**
 * A [ParameterFormatter] backed by a [Terminal] that styles option, argument, and subcommand names
 * in bold to match [MetalavaHelpFormatter].
 */
internal class TerminalParameterFormatter(
    private val terminalSupplier: () -> Terminal,
) : ParameterFormatter {

    /**
     * Styles [name] in bold unless it is already wrapped in this terminal's bold escape sequence.
     *
     * Guards against Clikt 5's `NoSuchOption.formatMessage` double-wrapping subcommand names via
     * `formatter.formatSubcommand(formatter.formatSubcommand(subcommand))`.
     */
    private fun boldIfUnstyled(name: String): String {
        val terminal = terminalSupplier()
        val boldPrefix = terminal.attributes(bold = true)
        val resetSuffix = terminal.reset()
        return if (
            boldPrefix.isNotEmpty() && name.startsWith(boldPrefix) && name.endsWith(resetSuffix)
        ) {
            name
        } else {
            terminal.bold(name)
        }
    }

    override fun formatOption(name: String): String = boldIfUnstyled(name)

    override fun formatArgument(name: String): String = boldIfUnstyled(name)

    override fun formatSubcommand(name: String): String = boldIfUnstyled(name)
}
