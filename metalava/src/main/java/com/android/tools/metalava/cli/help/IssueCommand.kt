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

import com.android.tools.metalava.cli.common.Terminal
import com.android.tools.metalava.cli.common.TerminalColor
import com.android.tools.metalava.cli.common.TerminalStyle
import com.android.tools.metalava.cli.common.formatKeyValueGrid
import com.android.tools.metalava.cli.common.formatSeverityLabel
import com.android.tools.metalava.cli.common.renderMarkdownToTerminal
import com.android.tools.metalava.cli.common.stdout
import com.android.tools.metalava.cli.common.terminal
import com.android.tools.metalava.cli.common.wrapHelpParagraphLine
import com.android.tools.metalava.reporter.IssueRegistry
import com.android.tools.metalava.reporter.Issues.Category
import com.android.tools.metalava.reporter.Issues.Issue
import com.android.tools.metalava.reporter.SuppressionMode
import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.core.CoreCliktCommand
import com.github.ajalt.clikt.core.context

/** Subcommand displaying structured metadata, documentation, and suppression help for [issue]. */
class IssueCommand(
    val issue: Issue,
    private val issueRegistry: IssueRegistry = IssueRegistry.default,
) : CoreCliktCommand(name = issue.name) {

    override fun help(context: Context): String = issue.summary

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
 * Formats terminal help for [issue], combining structured metadata, optional companion CommonMark
 * [documentation] rendered via [renderMarkdownToTerminal], clickable guideline link (when OSC 8
 * hyperlinks are enabled), and tailored suppression/configuration guidance wrapped to
 * [Terminal.width].
 */
internal fun formatIssueHelp(
    issue: Issue,
    documentation: String?,
    terminal: Terminal,
): String {
    val sections = mutableListOf<String>()

    val headingStyle = TerminalStyle(bold = true, foreground = TerminalColor.YELLOW)
    val urlStyle = TerminalStyle(underline = true, foreground = TerminalColor.BLUE)

    // 1. Header & metadata block.
    val metadataRows = buildList {
        add(terminal.bold("Category:") to "${issue.category.description} (${issue.category.id})")
        add(terminal.bold("Default Severity:") to formatSeverityLabel(issue.defaultLevel, terminal))
        issue.parent?.let { parent -> add(terminal.bold("Inherits From:") to parent.name) }
        issue.guidelineUrl?.let { url ->
            add(
                terminal.bold("API Guideline:") to
                    terminal.style(urlStyle, terminal.hyperlink(url, url))
            )
        }
    }
    val header = "${terminal.style(headingStyle, issue.name)}\n${formatKeyValueGrid(metadataRows)}"
    sections.add(header)

    // 2. Summary sentence.
    val summary = buildString {
        wrapHelpParagraphLine(
            text = terminal.bold(issue.summary),
            sb = this,
            width = terminal.width,
        )
    }
    sections.add(summary)

    // 3. Companion Markdown details rendered via CommonMarkTerminalRenderer.
    val normalizedDoc =
        documentation?.replace("\r\n", "\n")?.replace("\r", "\n")?.trim()?.ifEmpty { null }
    if (normalizedDoc != null) {
        val renderedDoc = renderMarkdownToTerminal(normalizedDoc, terminal)
        if (renderedDoc.isNotEmpty()) {
            sections.add(renderedDoc)
        }
    }

    // 4. Tailored suppression and configuration guidance.
    val name = issue.name
    val suppressionRows = buildList {
        val annotationText =
            when (issue.suppression) {
                SuppressionMode.STANDARD ->
                    "${terminal.colorize("@SuppressLint(\"$name\")", TerminalColor.CYAN)} " +
                        "(Android), " +
                        "${terminal.colorize("@SuppressWarnings(\"$name\")", TerminalColor.CYAN)} " +
                        "(Java), or " +
                        "${terminal.colorize("@Suppress(\"$name\")", TerminalColor.CYAN)} (Kotlin)"
                SuppressionMode.BASELINE_AND_CLI ->
                    "Not supported for this issue (use baselines, CLI flags, or XML config)"
            }
        add("Annotation:" to annotationText)

        val categoryBaselines = categoryBaselineFlags(issue.category)
        val baselineText =
            if (categoryBaselines != null) {
                "${terminal.colorize(categoryBaselines.first, TerminalColor.CYAN)} / " +
                    "${terminal.colorize(categoryBaselines.second, TerminalColor.CYAN)} (or " +
                    "${terminal.colorize("--baseline", TerminalColor.CYAN)} / " +
                    "${terminal.colorize("--update-baseline", TerminalColor.CYAN)})"
            } else {
                "${terminal.colorize("--baseline", TerminalColor.CYAN)} / " +
                    terminal.colorize("--update-baseline", TerminalColor.CYAN)
            }
        add("Baseline:" to baselineText)

        val cliFlagsText =
            listOf(
                    "--hide $name",
                    "--warning $name",
                    "--error-when-new $name",
                    "--error $name",
                )
                .joinToString(" | ") { terminal.colorize(it, TerminalColor.CYAN) }
        add("CLI flags:" to cliFlagsText)
        add(
            "XML config:" to
                terminal.colorize("<issue name=\"$name\" severity=\"hidden\"/>", TerminalColor.CYAN)
        )
    }
    val maxLabelWidth = suppressionRows.maxOf { it.first.length }

    // 4 accounts for the leading "  - " prefix; 1 is the minimum gap after the widest label.
    val continuationIndent = " ".repeat(4 + maxLabelWidth + 1)
    val suppression = buildString {
        append(terminal.style(headingStyle, "Suppression & Configuration"))
        for ((label, body) in suppressionRows) {
            append('\n')
            val padding = " ".repeat(maxLabelWidth - label.length + 1)
            wrapHelpParagraphLine(
                text = body,
                sb = this,

                // Keep at least 20 content columns so narrow terminals satisfy the wrapper's
                // indent-width precondition.
                width = maxOf(terminal.width, continuationIndent.length + 20),
                initialIndent = "  - ${terminal.bold(label)}$padding",
                subsequentIndent = continuationIndent,
            )
        }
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
