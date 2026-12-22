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

package com.android.tools.metalava.cli.help

import androidx.tracing.Tracer
import com.android.tools.metalava.cli.common.ARG_COLOR
import com.android.tools.metalava.cli.common.ARG_NO_COLOR
import com.android.tools.metalava.cli.common.BaseCommandTest
import com.android.tools.metalava.cli.common.ExecutionEnvironment
import com.android.tools.metalava.cli.common.MetalavaCommand
import com.android.tools.metalava.cli.common.TerminalColor
import com.android.tools.metalava.cli.common.stripAnsiEscapes
import com.android.tools.metalava.cli.common.stylingTerminal
import com.android.tools.metalava.reporter.IssueRegistry
import com.android.tools.metalava.reporter.IssueSet
import com.android.tools.metalava.reporter.Issues.Category
import com.android.tools.metalava.reporter.Severity
import com.github.ajalt.clikt.core.subcommands
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class IssuesCommandRegistryTest :
    BaseCommandTest<IssuesCommand>({ IssuesCommand(IssueRegistry.of(CustomHelpIssues)) }) {

    private object CustomHelpIssues : IssueSet() {
        val ZEBRA_CUSTOM by
            issue(Severity.WARNING, Category.DOCUMENTATION, summary = "Zebra custom issue")
        val ALPHA_CUSTOM by issue(Severity.ERROR, Category.API_LINT, summary = "Alpha custom issue")
    }

    @Test
    fun `lists only issues from injected IssueRegistry in sorted order`() {
        commandTest {
            args += listOf("issues")
            expectedStdout =
                """
                    Usage: metalava issues <issue>?

                      Provides help related to issues and issue reporting

                    Available Issues  |  Category       |  Default Severity
                    ------------------+-----------------+------------------
                      AlphaCustom     |  api_lint       |  error
                      ZebraCustom     |  documentation  |  warning
                """
                    .trimIndent()
        }
    }

    @Test
    fun `rejects core issue omitted from injected IssueRegistry`() {
        commandTest {
            args += listOf("issues", "ParseError")
            expectedStderr =
                """
                    Aborting: Usage: metalava issues <issue>?

                    Error: no such issue: "ParseError"
                """
                    .trimIndent()
        }
    }

    @Test
    fun `styles severity cells as whole tokens using unified diagnostic palette`() {
        val severityIssues =
            object : IssueSet() {
                val ERROR_ONE by issue(Severity.ERROR, Category.API_LINT, summary = "Error")
                val WARN_ONE by issue(Severity.WARNING, Category.API_LINT, summary = "Warning")
                val WARN_NEW by
                    issue(
                        Severity.WARNING_ERROR_WHEN_NEW,
                        Category.API_LINT,
                        summary = "Warning when new",
                    )
                val INFO_ONE by issue(Severity.INFO, Category.API_LINT, summary = "Info")
                val HIDDEN_ONE by issue(Severity.HIDDEN, Category.API_LINT, summary = "Hidden")
            }

        fun render(colorFlag: String): String {
            val (env, stdout, stderr) = ExecutionEnvironment.forTest()
            val root = MetalavaCommand(executionEnvironment = env, tracer = Tracer.getStubTracer())
            root.subcommands(IssuesCommand(IssueRegistry.of(severityIssues)))
            assertThat(root.process(arrayOf(colorFlag, "issues"))).isEqualTo(0)
            assertThat(stderr.toString()).isEmpty()
            return stdout.toString()
        }

        val plain = render(ARG_NO_COLOR)
        val styled = render(ARG_COLOR)
        assertThat(styled.stripAnsiEscapes()).isEqualTo(plain)
        assertThat(styled).contains(stylingTerminal.colorize("error", TerminalColor.RED))
        assertThat(styled).contains(stylingTerminal.colorize("warning", TerminalColor.YELLOW))
        assertThat(styled)
            .contains(stylingTerminal.colorize("warning_error_when_new", TerminalColor.YELLOW))
        assertThat(styled).contains(stylingTerminal.colorize("info", TerminalColor.CYAN))
        assertThat(styled).contains("  hidden\n")
    }
}
