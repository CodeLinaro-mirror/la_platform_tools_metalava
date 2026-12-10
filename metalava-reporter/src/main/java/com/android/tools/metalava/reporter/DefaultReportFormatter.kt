/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.tools.metalava.reporter

/**
 * Formats a [Report] for output.
 *
 * When [issueDocUrlTemplate] is non-null, appends a single-line ` (see <url>)` suffix to reports
 * with an associated [Issues.Issue], substituting [ISSUE_PLACEHOLDER] with [Issues.Issue.name].
 */
open class DefaultReportFormatter
protected constructor(
    private val issueDocUrlTemplate: String? = null,
) : ReportFormatter {

    init {
        if (issueDocUrlTemplate != null) {
            validateIssueDocUrlTemplateError(issueDocUrlTemplate)?.let { error ->
                throw IllegalArgumentException(error)
            }
        }
    }

    protected open fun beginImportantSection(builder: StringBuilder) {}

    protected open fun beginSeverity(builder: StringBuilder, severity: Severity) {}

    protected open fun endSeverity(builder: StringBuilder) {}

    protected open fun endImportantSection(builder: StringBuilder) {}

    /**
     * Appends the trailing `[IssueName]` tag and optional documentation URL [docUrl] to [builder].
     * Subclasses may override this hook to add terminal styling or hyperlinks.
     */
    protected open fun appendIssueReference(
        builder: StringBuilder,
        issue: Issues.Issue,
        docUrl: String?,
    ) {
        builder.append(" [").append(issue.name).append("]")
        if (docUrl != null) {
            builder.append(" (see ").append(docUrl).append(")")
        }
    }

    override fun format(report: Report) = buildString {
        val (severity, relativePath, line, message, id) = report
        beginImportantSection(this)
        relativePath?.let {
            append(it)
            if (line > 0) append(":").append(line)
            append(": ")
        }

        beginSeverity(this, severity)
        when (severity) {
            Severity.INFO -> {
                append("info: ")
            }
            Severity.WARNING,
            Severity.WARNING_ERROR_WHEN_NEW -> {
                append("warning: ")
            }
            Severity.ERROR -> {
                append("error: ")
            }
            Severity.INHERIT,
            Severity.HIDDEN -> {}
        }
        endSeverity(this)
        endImportantSection(this)

        append(message)
        append(severity.messageSuffix)
        id?.let<Issues.Issue, Unit> { issue ->
            val docUrl = issueDocUrlTemplate?.replace(ISSUE_PLACEHOLDER, issue.name)
            appendIssueReference(this, issue, docUrl)
        }
    }

    companion object {
        /** Placeholder replaced with [Issues.Issue.name] in an issue documentation URL template. */
        const val ISSUE_PLACEHOLDER = "{issue}"

        val DEFAULT = DefaultReportFormatter()

        /**
         * Returns a [DefaultReportFormatter] using [issueDocUrlTemplate], or [DEFAULT] when `null`.
         */
        fun forIssueDocUrlTemplate(issueDocUrlTemplate: String?): ReportFormatter =
            if (issueDocUrlTemplate == null) {
                DEFAULT
            } else {
                DefaultReportFormatter(issueDocUrlTemplate)
            }

        /**
         * Validates [template] for use as an issue documentation URL template, returning a
         * human-readable error message or `null` if valid.
         */
        fun validateIssueDocUrlTemplateError(template: String): String? {
            if (template.isBlank()) {
                return "Issue documentation URL template must not be blank"
            }
            if (template.any { it.isWhitespace() }) {
                return "Issue documentation URL template must not contain whitespace: '$template'"
            }
            if (!template.startsWith("http://") && !template.startsWith("https://")) {
                return "Issue documentation URL template must start with 'http://' or 'https://': " +
                    "'$template'"
            }
            if (ISSUE_PLACEHOLDER !in template) {
                return "Issue documentation URL template must contain '$ISSUE_PLACEHOLDER': " +
                    "'$template'"
            }
            return null
        }
    }
}
