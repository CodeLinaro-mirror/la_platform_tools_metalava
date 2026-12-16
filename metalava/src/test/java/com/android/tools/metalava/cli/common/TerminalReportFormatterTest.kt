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

import com.android.tools.metalava.api.reporter.ApiIssueSet
import com.android.tools.metalava.api.reporter.ApiSeverity
import com.android.tools.metalava.reporter.ApiIssueProviderAdapter
import com.android.tools.metalava.reporter.IssueRegistry
import com.android.tools.metalava.reporter.Issues
import com.android.tools.metalava.reporter.Report
import com.android.tools.metalava.reporter.Severity
import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** Unit tests for OSC 8 issue documentation hyperlinks in [TerminalReportFormatter]. */
class TerminalReportFormatterTest {
    /** Representative error report shared across hyperlink formatting test cases. */
    private val sampleReport =
        Report(
            severity = Severity.ERROR,
            relativePath = "src/Foo.java",
            line = 12,
            message = "Failure message",
            issue = Issues.IO_ERROR,
        )

    @Test
    fun `emits OSC 8 hyperlinks only when terminal supports hyperlinks`() {
        val template = "https://example.com/issues/{issue}.md"
        val url = "https://example.com/issues/IoError.md"
        val plain =
            TerminalReportFormatter.forTerminal(plainTerminal, template).format(sampleReport)
        val styled =
            TerminalReportFormatter.forTerminal(stylingTerminal, template).format(sampleReport)
        val linked =
            TerminalReportFormatter.forTerminal(
                    createTerminal(color = true, hyperlinks = true),
                    template,
                )
                .format(sampleReport)

        assertThat(styled).doesNotContain("\u001B]8;;")
        assertThat(styled.stripAnsiEscapes()).isEqualTo(plain)
        assertThat(linked).contains("[\u001B]8;;$url\u001B\\IoError\u001B]8;;\u001B\\]")
        assertThat(linked).contains("(see \u001B]8;;$url\u001B\\$url\u001B]8;;\u001B\\)")
        assertThat(linked.stripAnsiEscapes()).isEqualTo(plain)
    }

    @Test
    fun `omits OSC 8 hyperlinks when issueDocUrlTemplate is null`() {
        val linked =
            TerminalReportFormatter.forTerminal(
                    createTerminal(color = true, hyperlinks = true),
                    issueDocUrlTemplate = null,
                )
                .format(sampleReport)

        assertThat(linked).doesNotContain("\u001B]8;;")
        assertThat(linked.stripAnsiEscapes()).endsWith(" [IoError]")
    }

    @Test
    fun `resolves plugin-owned docUrl via IssueRegistry and ignores default template when absent`() {
        val pluginIssues =
            object : ApiIssueSet() {
                val PLUGIN_WITH_DOC by
                    issue(
                        ApiSeverity.ERROR,
                        summary = "Plugin issue with doc URL",
                        docUrl = "https://plugin.example.com/docs/PluginWithDoc",
                    )
                val PLUGIN_NO_DOC by
                    issue(
                        ApiSeverity.WARNING,
                        summary = "Plugin issue without doc URL",
                    )
            }
        val adapter = ApiIssueProviderAdapter("terminal.plugin", pluginIssues)
        val registry = IssueRegistry.of(Issues, adapter)
        val withDocIssue = adapter.apiToInternal.getValue(pluginIssues.PLUGIN_WITH_DOC)
        val noDocIssue = adapter.apiToInternal.getValue(pluginIssues.PLUGIN_NO_DOC)

        val linkedTerminal = createTerminal(color = true, hyperlinks = true)
        val noTemplateFormatter =
            TerminalReportFormatter.forTerminal(
                linkedTerminal,
                issueDocUrlTemplate = null,
                issueRegistry = registry,
            )
        val withDocFormatted = noTemplateFormatter.format(sampleReport.copy(issue = withDocIssue))
        val expectedUrl = "https://plugin.example.com/docs/PluginWithDoc"
        assertThat(withDocFormatted)
            .contains("[\u001B]8;;$expectedUrl\u001B\\PluginWithDoc\u001B]8;;\u001B\\]")
        assertThat(withDocFormatted)
            .contains("(see \u001B]8;;$expectedUrl\u001B\\$expectedUrl\u001B]8;;\u001B\\)")

        val withTemplateFormatter =
            TerminalReportFormatter.forTerminal(
                linkedTerminal,
                issueDocUrlTemplate = "https://example.com/issues/{issue}.md",
                issueRegistry = registry,
            )
        val noDocFormatted =
            withTemplateFormatter.format(
                sampleReport.copy(severity = Severity.WARNING, issue = noDocIssue)
            )
        assertThat(noDocFormatted).doesNotContain("\u001B]8;;")
        assertThat(noDocFormatted.stripAnsiEscapes()).endsWith(" [PluginNoDoc]")
    }
}
