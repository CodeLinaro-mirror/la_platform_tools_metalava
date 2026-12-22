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

import com.android.tools.metalava.PROGRAM_NAME
import com.android.tools.metalava.config.IssuesConfig
import com.android.tools.metalava.reporter.Baseline
import com.android.tools.metalava.reporter.DefaultReportFormatter
import com.android.tools.metalava.reporter.DefaultReporter
import com.android.tools.metalava.reporter.ERROR_WHEN_NEW_SUFFIX
import com.android.tools.metalava.reporter.IssueConfiguration
import com.android.tools.metalava.reporter.IssueRegistry
import com.android.tools.metalava.reporter.Severity
import com.android.tools.metalava.trace
import com.github.ajalt.clikt.core.CoreCliktCommand
import com.github.ajalt.clikt.parameters.options.default
import com.github.ajalt.clikt.parameters.options.flag
import com.github.ajalt.clikt.parameters.options.multiple
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.options.validate
import com.github.ajalt.clikt.parameters.types.choice
import com.github.ajalt.clikt.parameters.types.int
import com.github.ajalt.clikt.parameters.types.restrictTo
import java.io.File

const val ARG_ERROR = "--error"
const val ARG_ERROR_WHEN_NEW = "--error-when-new"
const val ARG_WARNING = "--warning"
const val ARG_HIDE = "--hide"
const val ARG_ERROR_CATEGORY = "--error-category"
const val ARG_ERROR_WHEN_NEW_CATEGORY = "--error-when-new-category"
const val ARG_WARNING_CATEGORY = "--warning-category"
const val ARG_HIDE_CATEGORY = "--hide-category"

const val ARG_WARNINGS_AS_ERRORS = "--warnings-as-errors"
const val ARG_TREAT_AS_ERROR = "--treat-as-error"

const val ARG_REPORT_EVEN_IF_SUPPRESSED = "--report-even-if-suppressed"
const val ARG_ISSUE_DOC_URL_TEMPLATE = "--issue-doc-url-template"

/** The name of the group, can be used in help text to refer to the options in this group. */
const val REPORTING_OPTIONS_GROUP = "Issue Reporting"

class IssueReportingOptions() :
    MetalavaOptionGroup(
        name = REPORTING_OPTIONS_GROUP,
        help =
            """
            Options that control which issues are reported, the severity of the reports, how, when
            and where they are reported.

            See `metalava help issues` for more help including a table of the available issues and
            their category and default severity.
        """
                .trimIndent()
    ) {

    /**
     * Ordered severity directives buffered during Clikt option parsing and resolved against an
     * [IssueRegistry] when [compute] is called. Reset on every call to [compute].
     */
    private var pendingDirectives = mutableListOf<SeverityDirective>()

    /**
     * Severity remapping recorded by `--warnings-as-errors` or `--treat-as-error` and applied when
     * [compute] is called. Reset on every call to [compute].
     */
    private var pendingSeverityMap = emptyMap<Severity, Severity>()

    init {
        // Create a Clikt option for handling the issue options and buffering them in order. This
        // needs to be a single option for handling all the issue options in one go because the
        // order of processing them matters and Clikt will collate all the values for all the
        // options together before processing them so something like this would never work if they
        // were treated as separate options.
        //     --hide Foo --error Bar --hide Bar --error Foo
        //
        // When processed immediately that is equivalent to:
        //     --hide Bar --error Foo
        //
        // However, when processed after grouping they would be equivalent to one of the following
        // depending on which was processed last:
        //     --hide Foo,Bar
        //     --error Bar,Foo
        //
        // Instead, this creates a single Clikt option to handle all the issue options, but they are
        // still collated before processing.
        //
        // Having a single Clikt option with lots of different option names does make the help hard
        // to read as it produces a single line with all the option names on it. So, this uses a
        // mechanism that will cause `MetalavaHelpFormatter` to split the option into multiple
        // separate options purely for help purposes.
        val issueOption =
            compositeSideEffectOption(
                // Create one side effect option per label.
                ConfigLabel.entries.map { label ->
                    sideEffectOption(label.optionName, help = label.help) { optionValue ->
                        // if `--hide id1,id2` was supplied on the command line then this will split
                        // it into ["id1", "id2"]
                        val values = optionValue.split(",")

                        // Buffer the directive in parse order for resolution in compute().
                        for (value in values) {
                            val trimmed = value.trim()
                            pendingDirectives.add(SeverityDirective(label, trimmed))
                        }
                    }
                }
            )

        // Register the option so that Clikt will process it.
        registerOption(issueOption)
    }

    @Suppress("unused") // Present for the side effect.
    private val warningsAsErrors: Boolean by
        option(
                ARG_WARNINGS_AS_ERRORS,
                help =
                    """
                        Promote all warnings to errors. That includes both `warning` and
                        `warning-error-when-new`.
                    """
                        .trimIndent()
            )
            .flag()
            .validate { value ->
                if (value) {
                    pendingSeverityMap =
                        mapOf(
                            Severity.WARNING to Severity.ERROR,
                            Severity.WARNING_ERROR_WHEN_NEW to Severity.ERROR,
                        )
                }
            }

    @Suppress("unused") // Present for the side effect.
    private val treatAsError by
        option(
                ARG_TREAT_AS_ERROR,
                help =
                    """
                Treat all issues of the specified severity as if they were errors.
            """
                        .trimIndent()
            )
            .choice(Severity.entries.associateBy { it.name.lowercase() })
            .multiple()
            .validate { list ->
                if (list.isNotEmpty()) {
                    val severityToError = list.associateBy({ it }) { Severity.ERROR }
                    pendingSeverityMap = severityToError
                }
            }

    /** Writes a list of all errors, even if they were suppressed in baseline or via annotation. */
    private val reportEvenIfSuppressedFile by
        option(
                ARG_REPORT_EVEN_IF_SUPPRESSED,
                help =
                    """
                        Write all issues into the given file, even if suppressed (via annotation or
                        baseline) but not if hidden (by '$ARG_HIDE' or '$ARG_HIDE_CATEGORY').
                    """
                        .trimIndent(),
            )
            .newOrExistingFile()

    /** When non-0, metalava repeats all the errors at the end of the run, at most this many. */
    val repeatErrorsMax by
        option(
                ARG_REPEAT_ERRORS_MAX,
                metavar = "<n>",
                help = """When specified, repeat at most N errors before finishing."""
            )
            .int()
            .restrictTo(min = 0)
            .default(0)

    /**
     * Optional URL template containing `{issue}` used to append ` (see <url>)` to each reported
     * diagnostic.
     */
    val issueDocUrlTemplate by
        option(
                ARG_ISSUE_DOC_URL_TEMPLATE,
                metavar = "<url-template>",
                help =
                    """
                        Optional URL template containing `${DefaultReportFormatter.ISSUE_PLACEHOLDER}`
                        to append a documentation link `(see <url>)` to each reported diagnostic
                        (for example, `https://example.com/issues/{issue}.md`). When omitted, no
                        documentation link is appended.
                    """
                        .trimIndent(),
            )
            .validate { template ->
                DefaultReportFormatter.validateIssueDocUrlTemplateError(template)?.let(::fail)
            }

    /**
     * Returns a [ComputedIssueReportingOptions] instance by resolving buffered severity directives
     * and [issuesConfig] against [issueRegistry].
     */
    fun compute(
        commonOptions: CommonOptions = CommonOptions(),
        issuesConfig: IssuesConfig? = null,
        issueRegistry: IssueRegistry = IssueRegistry.default,
    ): ComputedIssueReportingOptions {
        // Snapshot and reset buffered state before resolving directives so a failed compute()
        // cannot leak stale options into a subsequent invocation.
        val directives = pendingDirectives
        pendingDirectives = mutableListOf()
        val severityMap = pendingSeverityMap
        pendingSeverityMap = emptyMap()

        val issueConfiguration = IssueConfiguration()
        for (directive in directives) {
            directive.label.setAspectForId(issueConfiguration, issueRegistry, directive.id)
        }
        issueConfiguration.severityMap = severityMap

        return ComputedIssueReportingOptions(
            issuesConfig,
            issueConfiguration,
            issueRegistry,
            { reportEvenIfSuppressedFile },
            commonOptions.terminal,
            issueDocUrlTemplate,
        )
    }
}

/**
 * Configure a [DefaultReporter] from [issueReportingOptions], optional [issuesConfig], optional
 * [baselineOptionsMixin], and [issueRegistry], run [action] with it, write saved reports in a
 * `finally` block, and repeat errors and throw a [MetalavaCliException] with exit code `-1` if any
 * errors were reported.
 */
fun CoreCliktCommand.runWithReporter(
    issueReportingOptions: IssueReportingOptions,
    issuesConfig: IssuesConfig? = null,
    baselineOptionsMixin: BaselineOptionsMixin? = null,
    issueRegistry: IssueRegistry = IssueRegistry.default,
    action: (DefaultReporter) -> Unit,
) {
    // Configure the issue reporter from CLI options and any <issues> elements in config files.
    val computedIssueReportingOptions =
        issueReportingOptions.compute(
            commonOptions = commonOptions,
            issuesConfig = issuesConfig,
            issueRegistry = issueRegistry,
        )
    val issueConfiguration = computedIssueReportingOptions.issueConfiguration
    val baseline =
        baselineOptionsMixin?.computeBaseline(
            executionEnvironment = executionEnvironment,
            baselineConfig =
                Baseline.Config(
                    issueConfiguration = issueConfiguration,
                    deleteEmptyBaselines = false,
                    sourcePath = emptyList(),
                    rootFolder = executionEnvironment.reporterEnvironment.rootFolder,
                    issueRegistry = issueRegistry,
                ),
        )

    // Make sure to flush out the baseline file.
    if (baseline != null) {
        registerPostCommandAction {
            if (commonOptions.verbosity.verbose) {
                baseline.dumpStats(stdout)
            }
            if (baseline.close()) {
                if (!commonOptions.verbosity.quiet) {
                    stdout.println("$PROGRAM_NAME wrote updated baseline to ${baseline.updateFile}")
                }
            }
        }
    }

    val reporter =
        DefaultReporter(
            environment = executionEnvironment.reporterEnvironment,
            issueConfiguration = issueConfiguration,
            baseline = baseline,
            config = computedIssueReportingOptions.reporterConfig,
        )

    // Ensure the suppressed-issues writer is closed when the command finishes.
    registerPostCommandAction {
        computedIssueReportingOptions.reporterConfig.reportEvenIfSuppressedWriter?.close()
    }

    try {
        action(reporter)
    } finally {
        // Write all saved reports. Do this even if the previous code threw an exception.
        tracer.trace("writeSavedReports") { reporter.writeSavedReports() }
    }

    if (reporter.hasErrors()) {
        // Repeat the errors at the end to make it easy to find the actual problems.
        if (issueReportingOptions.repeatErrorsMax > 0) {
            stderr.println("Error: $PROGRAM_NAME detected the following problems:")
            val totalErrors = reporter.errorCount
            val numShown = reporter.printErrors(stderr, issueReportingOptions.repeatErrorsMax)
            if (numShown < totalErrors) {
                stderr.println(
                    "${totalErrors - numShown} more error(s) omitted. Search the log for 'error:' to find all of them."
                )
            }
        }

        // Make sure that the process exits with an error code.
        throw MetalavaCliException(exitCode = -1)
    }
}

/** Options related issue reporting and additional values computed based on those options. */
class ComputedIssueReportingOptions
internal constructor(
    /** The optional [IssuesConfig]. */
    issuesConfig: IssuesConfig?,
    /**
     * The [IssueConfiguration] that was configured by these options and incorporates configuration
     * from [issuesConfig].
     */
    val issueConfiguration: IssueConfiguration,
    /** The [IssueRegistry] used to resolve issue and category identifiers for these options. */
    val issueRegistry: IssueRegistry,
    reportEvenIfSuppressedFile: () -> File?,
    terminal: Terminal,
    private val issueDocUrlTemplate: String? = null,
) {
    init {
        issuesConfig?.let { issuesConfig ->
            for (issueConfig in issuesConfig.issues) {
                val issue =
                    issueRegistry.findIssueById(issueConfig.name)
                        // Ignore unknown issues.
                        ?: continue

                val severity = issueConfig.severity.issueSeverity

                // Only apply the configuration severity if it has not already been overridden
                // on the command line as the command line takes precedence over configuration.
                issueConfiguration.setSeverityIfNotAlreadyOverridden(issue, severity)
            }
        }
    }

    val reporterConfig by
        lazy(LazyThreadSafetyMode.NONE) {
            val reportEvenIfSuppressedWriter = reportEvenIfSuppressedFile()?.printWriter()

            DefaultReporter.Config(
                outputReportFormatter =
                    TerminalReportFormatter.forTerminal(
                        terminal,
                        issueDocUrlTemplate,
                        issueRegistry,
                    ),
                reportEvenIfSuppressedWriter = reportEvenIfSuppressedWriter,
            )
        }
}

/** A single severity option directive buffered during Clikt parsing. */
private data class SeverityDirective(
    val label: ConfigLabel,
    val id: String,
)

/** The different configurable aspects of [IssueConfiguration]. */
private enum class ConfigurableAspect {
    /** A single issue needs configuring. */
    ISSUE {
        override fun setAspectSeverityForId(
            configuration: IssueConfiguration,
            issueRegistry: IssueRegistry,
            optionName: String,
            severity: Severity,
            id: String,
        ) {
            val issue =
                issueRegistry.findIssueById(id) ?: cliError("Unknown issue id: '$optionName' '$id'")

            configuration.setSeverity(issue, severity)
        }
    },
    /** A whole category of issues needs configuring. */
    CATEGORY {
        override fun setAspectSeverityForId(
            configuration: IssueConfiguration,
            issueRegistry: IssueRegistry,
            optionName: String,
            severity: Severity,
            id: String,
        ) {
            try {
                val issues =
                    issueRegistry.findCategoryById(id).let {
                        issueRegistry.findIssuesByCategory(it)
                    }

                issues.forEach { configuration.setSeverity(it, severity) }
            } catch (e: Exception) {
                throw MetalavaCliException("Option $optionName is invalid: ${e.message}", cause = e)
            }
        }
    };

    /** Configure the [IssueConfiguration] appropriately using [issueRegistry]. */
    abstract fun setAspectSeverityForId(
        configuration: IssueConfiguration,
        issueRegistry: IssueRegistry,
        optionName: String,
        severity: Severity,
        id: String,
    )
}

/** The different labels that can be used on the command line. */
private enum class ConfigLabel(
    val optionName: String,
    /** The [Severity] which this label corresponds to. */
    val severity: Severity,
    val aspect: ConfigurableAspect,
    val help: String
) {
    ERROR(
        ARG_ERROR,
        Severity.ERROR,
        ConfigurableAspect.ISSUE,
        "Report issues of the given id as errors.",
    ),
    ERROR_WHEN_NEW(
        ARG_ERROR_WHEN_NEW,
        Severity.WARNING_ERROR_WHEN_NEW,
        ConfigurableAspect.ISSUE,
        """
            Report issues of the given id as warnings in existing code and errors in new code. The
            latter behavior relies on infrastructure that handles checking changes to the code
            detecting the ${ERROR_WHEN_NEW_SUFFIX.trim()} text in the output and preventing the
            change from being made.
        """
            .trimIndent(),
    ),
    WARNING(
        ARG_WARNING,
        Severity.WARNING,
        ConfigurableAspect.ISSUE,
        "Report issues of the given id as warnings.",
    ),
    HIDE(
        ARG_HIDE,
        Severity.HIDDEN,
        ConfigurableAspect.ISSUE,
        "Hide/skip issues of the given id.",
    ),
    ERROR_CATEGORY(
        ARG_ERROR_CATEGORY,
        Severity.ERROR,
        ConfigurableAspect.CATEGORY,
        "Report all issues in the given category as errors.",
    ),
    ERROR_WHEN_NEW_CATEGORY(
        ARG_ERROR_WHEN_NEW_CATEGORY,
        Severity.WARNING_ERROR_WHEN_NEW,
        ConfigurableAspect.CATEGORY,
        "Report all issues in the given category as errors-when-new.",
    ),
    WARNING_CATEGORY(
        ARG_WARNING_CATEGORY,
        Severity.WARNING,
        ConfigurableAspect.CATEGORY,
        "Report all issues in the given category as warnings.",
    ),
    HIDE_CATEGORY(
        ARG_HIDE_CATEGORY,
        Severity.HIDDEN,
        ConfigurableAspect.CATEGORY,
        "Hide/skip all issues in the given category.",
    );

    /** Configure the aspect identified by [id] into [configuration] using [issueRegistry]. */
    fun setAspectForId(
        configuration: IssueConfiguration,
        issueRegistry: IssueRegistry,
        id: String,
    ) {
        aspect.setAspectSeverityForId(configuration, issueRegistry, optionName, severity, id)
    }
}
