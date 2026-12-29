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

import com.android.tools.metalava.cli.common.BaseCommandTest
import com.android.tools.metalava.cli.common.createTerminal
import com.android.tools.metalava.cli.common.plainTerminal
import com.android.tools.metalava.cli.common.stripAnsiEscapes
import com.android.tools.metalava.cli.common.stylingTerminal
import com.android.tools.metalava.reporter.IssueProvider
import com.android.tools.metalava.reporter.IssueRegistry
import com.android.tools.metalava.reporter.IssueSet
import com.android.tools.metalava.reporter.Issues
import com.android.tools.metalava.reporter.Issues.Category
import com.android.tools.metalava.reporter.Severity
import com.android.tools.metalava.reporter.SuppressionMode
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class IssueCommandTest :
    BaseCommandTest<IssuesCommand>({ IssuesCommand(IssueRegistry.of(SampleDocProvider())) }) {

    private object SampleIssues : IssueSet() {
        val DOCUMENTED_LINT_ISSUE by
            issue(
                Severity.ERROR,
                Category.API_LINT,
                summary = "Missing explicit nullability annotation on public API",
                guidelineUrl =
                    "https://source.android.com/docs/setup/contribute/api-guidelines#annotations-nullability",
                suppression = SuppressionMode.STANDARD,
            )

        val COMPAT_PARENT_ISSUE by
            issue(
                Severity.ERROR,
                Category.BINARY_AND_SOURCE_COMPATIBILITY,
                summary = "Class was removed from the released API surface",
                suppression = SuppressionMode.BASELINE_AND_CLI,
            )

        val COMPAT_CHILD_ISSUE by
            issue(
                COMPAT_PARENT_ISSUE,
                Category.BINARY_AND_SOURCE_COMPATIBILITY,
                summary = "Deprecated class was removed from the released API surface",
                suppression = SuppressionMode.BASELINE_AND_CLI,
            )
    }

    private class SampleDocProvider : IssueProvider by SampleIssues {
        override fun loadDocumentation(issue: Issues.Issue): String? =
            when (issue) {
                SampleIssues.DOCUMENTED_LINT_ISSUE ->
                    """
                        ## Why This Matters

                        Unannotated Java types become platform types in Kotlin.
                    """
                        .trimIndent()
                else -> null
            }
    }

    @Test
    fun `formatIssueHelp renders metadata, summary, companion doc, guideline, and standard suppression`() {
        val doc = SampleDocProvider().loadDocumentation(SampleIssues.DOCUMENTED_LINT_ISSUE)
        val plain = formatIssueHelp(SampleIssues.DOCUMENTED_LINT_ISSUE, doc, plainTerminal)

        assertThat(plain)
            .isEqualTo(
                """
                    DocumentedLintIssue
                      Category:         API Lint (ApiLint)
                      Default Severity: error
                      API Guideline:    https://source.android.com/docs/setup/contribute/api-guidelines#annotations-nullability

                    Missing explicit nullability annotation on public API

                    Why This Matters

                    Unannotated Java types become platform types in Kotlin.

                    Suppression & Configuration
                      - Annotation: @SuppressLint("DocumentedLintIssue") (Android), @SuppressWarnings("DocumentedLintIssue") (Java), or
                                    @Suppress("DocumentedLintIssue") (Kotlin)
                      - Baseline:   --baseline:api-lint / --update-baseline:api-lint (or --baseline / --update-baseline)
                      - CLI flags:  --hide DocumentedLintIssue | --warning DocumentedLintIssue | --error-when-new DocumentedLintIssue |
                                    --error DocumentedLintIssue
                      - XML config: <issue name="DocumentedLintIssue" severity="hidden"/>
                """
                    .trimIndent()
            )

        val styled = formatIssueHelp(SampleIssues.DOCUMENTED_LINT_ISSUE, doc, stylingTerminal)
        assertThat(styled).contains("\u001B[33;1mWhy This Matters\u001b[0m")
        assertThat(styled.stripAnsiEscapes()).isEqualTo(plain)

        val linkTerminal = createTerminal(color = true, hyperlinks = true)
        val linked = formatIssueHelp(SampleIssues.DOCUMENTED_LINT_ISSUE, doc, linkTerminal)
        val guidelineUrl = SampleIssues.DOCUMENTED_LINT_ISSUE.guidelineUrl!!
        assertThat(linked)
            .contains("\u001B]8;;$guidelineUrl\u001B\\$guidelineUrl\u001B]8;;\u001B\\")
        assertThat(linked.stripAnsiEscapes()).isEqualTo(plain)
    }

    @Test
    fun `formatIssueHelp renders inheriting baseline-and-cli issue without annotation advice`() {
        val plain = formatIssueHelp(SampleIssues.COMPAT_CHILD_ISSUE, null, plainTerminal)

        assertThat(plain)
            .isEqualTo(
                """
                    CompatChildIssue
                      Category:         Binary and Source Compatibility Breaking (BinaryAndSourceCompatibility)
                      Default Severity: inherit
                      Inherits From:    CompatParentIssue

                    Deprecated class was removed from the released API surface

                    Suppression & Configuration
                      - Annotation: Not supported for this issue (use baselines, CLI flags, or XML config)
                      - Baseline:   --baseline:compatibility:released / --update-baseline:compatibility:released (or --baseline /
                                    --update-baseline)
                      - CLI flags:  --hide CompatChildIssue | --warning CompatChildIssue | --error-when-new CompatChildIssue | --error
                                    CompatChildIssue
                      - XML config: <issue name="CompatChildIssue" severity="hidden"/>
                """
                    .trimIndent()
            )
    }

    @Test
    fun `IssuesCommand forwards custom IssueRegistry documentation to IssueCommand`() {
        commandTest {
            args += listOf("issues", "DocumentedLintIssue")
            expectedStdout =
                """
                    DocumentedLintIssue
                      Category:         API Lint (ApiLint)
                      Default Severity: error
                      API Guideline:    https://source.android.com/docs/setup/contribute/api-guidelines#annotations-nullability

                    Missing explicit nullability annotation on public API

                    Why This Matters

                    Unannotated Java types become platform types in Kotlin.

                    Suppression & Configuration
                      - Annotation: @SuppressLint("DocumentedLintIssue") (Android), @SuppressWarnings("DocumentedLintIssue") (Java), or
                                    @Suppress("DocumentedLintIssue") (Kotlin)
                      - Baseline:   --baseline:api-lint / --update-baseline:api-lint (or --baseline / --update-baseline)
                      - CLI flags:  --hide DocumentedLintIssue | --warning DocumentedLintIssue | --error-when-new DocumentedLintIssue |
                                    --error DocumentedLintIssue
                      - XML config: <issue name="DocumentedLintIssue" severity="hidden"/>
                """
                    .trimIndent()
        }
    }
}
