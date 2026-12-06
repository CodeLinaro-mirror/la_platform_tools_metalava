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

import com.android.tools.metalava.cli.common.CompatCliktCommand
import com.android.tools.metalava.cli.common.Terminal
import com.android.tools.metalava.cli.common.TerminalColor
import com.android.tools.metalava.cli.common.stdout
import com.android.tools.metalava.cli.common.terminal
import com.android.tools.metalava.reporter.IssueRegistry
import com.android.tools.metalava.reporter.Issues.Category
import com.android.tools.metalava.reporter.Issues.Issue
import com.android.tools.metalava.reporter.Severity
import com.android.tools.metalava.reporter.SuppressionMode
import com.github.ajalt.clikt.core.context
import java.util.Locale

/** Subcommand displaying structured metadata, documentation, and suppression help for [issue]. */
class IssueCommand(
    val issue: Issue,
    private val issueRegistry: IssueRegistry = IssueRegistry.default,
) :
    CompatCliktCommand(
        name = issue.name,
        help =
            formatDataColumns(
                issue.category.name.lowercase(Locale.US),
                issue.defaultLevel.name.lowercase(Locale.US),
                useNonBreakingSpace = true,
            ),
    ) {
    init {
        context {
            // Help options make no sense on a help command.
            helpOptionNames = emptySet()
        }
    }

    override fun run() {
        val documentation = issueRegistry.loadDocumentation(issue)
        stdout.println(formatIssueHelp(issue, documentation, terminal))
    }
}

/**
 * Formats terminal help for [issue], combining structured metadata, optional companion Markdown
 * [documentation] (emitted verbatim; richer terminal Markdown rendering is deferred until Clikt 5
 * and Mordant), guideline link, and tailored suppression/configuration guidance.
 */
internal fun formatIssueHelp(
    issue: Issue,
    documentation: String?,
    terminal: Terminal,
): String {
    val sections = mutableListOf<String>()

    val headingStyle = terminal.attributes(bold = true, foreground = TerminalColor.YELLOW)
    val urlStyle = terminal.attributes(underline = true, foreground = TerminalColor.BLUE)
    val reset = terminal.reset()

    // 1. Header & metadata block.
    val header = buildString {
        append(headingStyle).append(issue.name).append(reset).append("\n")
        append("  ").append(terminal.bold("Category:")).append("         ")
        append("${issue.category.description} (${issue.category.id})\n")
        append("  ").append(terminal.bold("Default Severity:")).append(" ")
        append(formatSeverity(issue.defaultLevel, terminal))
        issue.parent?.let { parent ->
            append("\n  ").append(terminal.bold("Inherits From:")).append("    ")
            append(parent.name)
        }
        issue.guidelineUrl?.let { url ->
            append("\n  ").append(terminal.bold("API Guideline:")).append("    ")
            append(urlStyle).append(url).append(reset)
        }
    }
    sections.add(header)

    // 2. Summary sentence (when populated).
    if (issue.summary.isNotEmpty()) {
        sections.add(terminal.bold(issue.summary))
    }

    // 3. Companion Markdown details (emitted verbatim when bundled).
    val normalizedDoc =
        documentation?.replace("\r\n", "\n")?.replace("\r", "\n")?.trim()?.ifEmpty { null }
    if (normalizedDoc != null) {
        sections.add(normalizedDoc)
    }

    // 4. Tailored suppression and configuration guidance.
    val name = issue.name
    val suppression = buildString {
        append(headingStyle).append("Suppression & Configuration").append(reset).append("\n")
        when (issue.suppression) {
            SuppressionMode.STANDARD -> {
                append("  - ").append(terminal.bold("Annotation:")).append(" ")
                append(terminal.colorize("@SuppressLint(\"$name\")", TerminalColor.CYAN))
                append(" (Android), ")
                append(terminal.colorize("@SuppressWarnings(\"$name\")", TerminalColor.CYAN))
                append(" (Java), or ")
                append(terminal.colorize("@Suppress(\"$name\")", TerminalColor.CYAN))
                append(" (Kotlin)\n")
            }
            SuppressionMode.BASELINE_AND_CLI -> {
                append("  - ").append(terminal.bold("Annotation:")).append(" ")
                append("Not supported for this issue (use baselines, CLI flags, or XML config)\n")
            }
        }
        append("  - ").append(terminal.bold("Baseline:")).append("   ")
        val categoryBaselines = categoryBaselineFlags(issue.category)
        if (categoryBaselines != null) {
            append(terminal.colorize(categoryBaselines.first, TerminalColor.CYAN))
            append(" / ")
            append(terminal.colorize(categoryBaselines.second, TerminalColor.CYAN))
            append(" (or ")
            append(terminal.colorize("--baseline", TerminalColor.CYAN))
            append(" / ")
            append(terminal.colorize("--update-baseline", TerminalColor.CYAN))
            append(")\n")
        } else {
            append(terminal.colorize("--baseline", TerminalColor.CYAN))
            append(" / ")
            append(terminal.colorize("--update-baseline", TerminalColor.CYAN))
            append("\n")
        }
        append("  - ").append(terminal.bold("CLI flags:")).append("  ")
        append(terminal.colorize("--hide $name", TerminalColor.CYAN))
        append(" | ")
        append(terminal.colorize("--warning $name", TerminalColor.CYAN))
        append(" | ")
        append(terminal.colorize("--error-when-new $name", TerminalColor.CYAN))
        append(" | ")
        append(terminal.colorize("--error $name", TerminalColor.CYAN))
        append("\n")
        append("  - ").append(terminal.bold("XML config:")).append(" ")
        append(terminal.colorize("<issue name=\"$name\" severity=\"hidden\"/>", TerminalColor.CYAN))
    }
    sections.add(suppression)

    return sections.joinToString("\n\n")
}

/**
 * Returns the category-specific baseline and update-baseline CLI flags for [category], or `null`
 * when [category] uses only the general `--baseline` / `--update-baseline` flags.
 */
internal fun categoryBaselineFlags(category: Category): Pair<String, String>? =
    when (category) {
        Category.API_LINT,
        Category.DOCUMENTATION -> "--baseline:api-lint" to "--update-baseline:api-lint"
        Category.COMPATIBILITY,
        Category.BINARY_COMPATIBILITY_ONLY,
        Category.SOURCE_COMPATIBILITY_ONLY,
        Category.BINARY_AND_SOURCE_COMPATIBILITY,
        Category.OTHER_COMPATIBILITY ->
            "--baseline:compatibility:released" to "--update-baseline:compatibility:released"
        Category.UNKNOWN -> null
    }

/** Formats [severity] as a lowercase label styled for [terminal]. */
private fun formatSeverity(severity: Severity, terminal: Terminal): String {
    val label = severity.name.lowercase(Locale.US)
    val color =
        when (severity) {
            Severity.ERROR -> TerminalColor.RED
            Severity.WARNING,
            Severity.WARNING_ERROR_WHEN_NEW -> TerminalColor.MAGENTA
            Severity.INFO -> TerminalColor.GREEN
            Severity.HIDDEN,
            Severity.INHERIT -> null
        }
    return if (color != null) terminal.colorize(label, color) else label
}
