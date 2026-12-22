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

import com.android.tools.metalava.api.ApiAnalysisIssues
import com.android.tools.metalava.compatibility.CompatibilityIssues
import com.android.tools.metalava.config.IssueConfig
import com.android.tools.metalava.config.IssueConfig.SeverityConfig
import com.android.tools.metalava.config.IssuesConfig
import com.android.tools.metalava.lint.ApiLintIssues
import com.android.tools.metalava.manifest.ManifestIssues
import com.android.tools.metalava.model.ModelIssues
import com.android.tools.metalava.reporter.IssueConfiguration
import com.android.tools.metalava.reporter.IssueRegistry
import com.android.tools.metalava.reporter.IssueSet
import com.android.tools.metalava.reporter.Issues.Category
import com.android.tools.metalava.reporter.Issues.Issue
import com.android.tools.metalava.reporter.Report
import com.android.tools.metalava.reporter.Severity
import com.github.ajalt.clikt.core.CoreNoOpCliktCommand
import com.github.ajalt.clikt.core.parse
import com.github.ajalt.clikt.parameters.groups.provideDelegate
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test

val ISSUE_REPORTING_OPTIONS_HELP =
    """
Issue Reporting:

  Options that control which issues are reported, the severity of the reports, how, when and where they are reported.

  See `metalava help issues` for more help including a table of the available issues and their category and default
  severity.

  --error <id>                               Report issues of the given id as errors.
  --error-when-new <id>                      Report issues of the given id as warnings in existing code and errors in
                                             new code. The latter behavior relies on infrastructure that handles
                                             checking changes to the code detecting the (ErrorWhenNew) text in the
                                             output and preventing the change from being made.
  --warning <id>                             Report issues of the given id as warnings.
  --hide <id>                                Hide/skip issues of the given id.
  --error-category <name>                    Report all issues in the given category as errors.
  --error-when-new-category <name>           Report all issues in the given category as errors-when-new.
  --warning-category <name>                  Report all issues in the given category as warnings.
  --hide-category <name>                     Hide/skip all issues in the given category.
  --warnings-as-errors                       Promote all warnings to errors. That includes both `warning` and
                                             `warning-error-when-new`.
  --treat-as-error [inherit|hidden|info|warning|warning_error_when_new|error]
                                             Treat all issues of the specified severity as if they were errors.
  --report-even-if-suppressed <file>         Write all issues into the given file, even if suppressed (via annotation or
                                             baseline) but not if hidden (by '--hide' or '--hide-category').
  --repeat-errors-max <n>                    When specified, repeat at most N errors before finishing. (default: 0)
  --issue-doc-url-template <url-template>    Optional URL template containing `{issue}` to append a documentation link
                                             `(see <url>)` to each reported diagnostic (for example,
                                             `https://example.com/issues/{issue}.md`). When omitted, no documentation
                                             link is appended.
    """
        .trimIndent()

class IssueReportingOptionsTest :
    BaseOptionGroupTest<IssueReportingOptions>(
        ISSUE_REPORTING_OPTIONS_HELP,
    ) {

    override fun createOptions() = IssueReportingOptions()

    /** Asset that [issue] has [expectedSeverity] in this [IssueConfiguration]. */
    private fun IssueConfiguration.assertSeverity(issue: Issue, expectedSeverity: Severity) {
        assertEquals(expectedSeverity, getSeverity(issue), message = "${issue.name} severity")
    }

    @Test
    fun `Test issue severity options`() {
        runTest(
            "--hide",
            "StartWithLower",
            "--warning",
            "StartWithUpper",
            "--error",
            "ArrayReturn"
        ) {
            val issueConfiguration = options.compute().issueConfiguration

            issueConfiguration.assertSeverity(
                ApiLintIssues.START_WITH_LOWER,
                expectedSeverity = Severity.HIDDEN,
            )
            issueConfiguration.assertSeverity(
                ApiLintIssues.START_WITH_UPPER,
                expectedSeverity = Severity.WARNING,
            )
            issueConfiguration.assertSeverity(
                ApiLintIssues.ARRAY_RETURN,
                expectedSeverity = Severity.ERROR,
            )
        }
    }

    @Test
    fun `Test multiple issue severity options`() {
        // Purposely includes some whitespace as that is something callers of metalava do.
        runTest("--hide", "StartWithLower ,StartWithUpper, ArrayReturn") {
            val issueConfiguration = options.compute().issueConfiguration
            issueConfiguration.assertSeverity(
                ApiLintIssues.START_WITH_LOWER,
                expectedSeverity = Severity.HIDDEN,
            )
            issueConfiguration.assertSeverity(
                ApiLintIssues.START_WITH_UPPER,
                expectedSeverity = Severity.HIDDEN,
            )
            issueConfiguration.assertSeverity(
                ApiLintIssues.ARRAY_RETURN,
                expectedSeverity = Severity.HIDDEN,
            )
        }
    }

    @Test
    fun `Test issue severity options with inheriting issues`() {
        runTest("--error", "RemovedClass") {
            val issueConfiguration = options.compute().issueConfiguration
            issueConfiguration.assertSeverity(
                CompatibilityIssues.REMOVED_CLASS,
                expectedSeverity = Severity.ERROR,
            )
            issueConfiguration.assertSeverity(
                CompatibilityIssues.REMOVED_DEPRECATED_CLASS,
                expectedSeverity = Severity.ERROR,
            )
        }
    }

    @Test
    fun `Test issue severity options with case insensitive names`() {
        runTest("--hide", "arrayreturn") {
            assertEquals("", stderr)
            val exception = assertThrows(MetalavaCliException::class.java) { options.compute() }
            assertEquals("Unknown issue id: '--hide' 'arrayreturn'", exception.stderr)

            // Make sure that buffered state was reset and ARRAY_RETURN severity was not changed.
            val issueConfiguration = options.compute().issueConfiguration
            issueConfiguration.assertSeverity(
                ApiLintIssues.ARRAY_RETURN,
                expectedSeverity = ApiLintIssues.ARRAY_RETURN.defaultLevel,
            )
        }
    }

    @Test
    fun `Test issue severity options with non-existing issue`() {
        runTest("--hide", "ThisIssueDoesNotExist") {
            assertEquals("", stderr)
            val exception = assertThrows(MetalavaCliException::class.java) { options.compute() }
            assertEquals("Unknown issue id: '--hide' 'ThisIssueDoesNotExist'", exception.stderr)
        }
    }

    @Test
    fun `Test options process in order`() {
        // Interleave and change the order so that if all the hide options are processed before all
        // the error options (or vice versa) they would result in different behavior.
        runTest(
            "--hide",
            "PrivateSuperclass",
            "--error",
            "HiddenSuperclass",
            "--hide",
            "HiddenSuperclass",
            "--error",
            "PrivateSuperclass",
        ) {

            // Make sure the two issues both default to warning.
            val baseConfiguration = IssueConfiguration()
            baseConfiguration.assertSeverity(
                ApiAnalysisIssues.HIDDEN_SUPERCLASS,
                expectedSeverity = Severity.WARNING,
            )
            baseConfiguration.assertSeverity(
                ApiAnalysisIssues.PRIVATE_SUPERCLASS,
                expectedSeverity = Severity.WARNING,
            )

            // Now make sure the issues fine.
            val issueConfiguration = options.compute().issueConfiguration
            issueConfiguration.assertSeverity(
                ApiAnalysisIssues.HIDDEN_SUPERCLASS,
                expectedSeverity = Severity.HIDDEN,
            )
            issueConfiguration.assertSeverity(
                ApiAnalysisIssues.PRIVATE_SUPERCLASS,
                expectedSeverity = Severity.ERROR,
            )
        }
    }

    @Test
    fun `Test issue category`() {
        runTest(ARG_HIDE_CATEGORY, "Compatibility") {
            assertEquals("", stdout)
            assertEquals("", stderr)

            // Make sure the two issues both default to warning.
            val defaults = IssueConfiguration()
            defaults.assertSeverity(
                ModelIssues.ADDED_SEALED,
                expectedSeverity = Severity.ERROR,
            )
            defaults.assertSeverity(
                CompatibilityIssues.CHANGED_CLASS,
                expectedSeverity = Severity.ERROR,
            )

            // Now make sure the issues are hidden.
            val issueConfiguration = options.compute().issueConfiguration
            issueConfiguration.assertSeverity(
                ModelIssues.ADDED_SEALED,
                expectedSeverity = Severity.HIDDEN,
            )
            issueConfiguration.assertSeverity(
                CompatibilityIssues.CHANGED_CLASS,
                expectedSeverity = Severity.HIDDEN,
            )
        }
    }

    @Test
    fun `Test invalid category`() {
        // Category names should start with an upper case letter.
        runTest(ARG_HIDE_CATEGORY, "compatibility") {
            assertEquals("", stdout)
            assertEquals("", stderr)
            val exception = assertThrows(MetalavaCliException::class.java) { options.compute() }
            assertEquals(
                "Option --hide-category is invalid: Unknown category: 'compatibility', expected one of Documentation, ApiLint, Unknown, Compatibility, BinaryCompatibilityOnly, SourceCompatibilityOnly, BinaryAndSourceCompatibility, OtherCompatibility",
                exception.stderr,
            )
        }
    }

    @Test
    fun `Test --warnings-as-errors for issue with warning as default level`() {
        runTest(ARG_WARNINGS_AS_ERRORS) {
            val issueConfiguration = options.compute().issueConfiguration
            // If the default level of this issue is changed and this test fails, the test should
            // just be updated to use a different issue with default level WARNING
            assertEquals(Severity.WARNING, ApiLintIssues.ACRONYM_NAME.defaultLevel)
            issueConfiguration.assertSeverity(
                ApiLintIssues.ACRONYM_NAME,
                expectedSeverity = Severity.ERROR,
            )
        }
    }

    @Test
    fun `Test --warnings-as-errors for issue set to warning level`() {
        runTest(ARG_WARNINGS_AS_ERRORS, ARG_WARNING, "StartWithLower") {
            val issueConfiguration = options.compute().issueConfiguration
            issueConfiguration.assertSeverity(
                ApiLintIssues.START_WITH_LOWER,
                expectedSeverity = Severity.ERROR,
            )
        }
    }

    @Test
    fun `Test --warnings-as-errors for issue with inherited severity`() {
        runTest(ARG_WARNINGS_AS_ERRORS, "--warning", "RemovedClass") {
            val issueConfiguration = options.compute().issueConfiguration
            issueConfiguration.assertSeverity(
                CompatibilityIssues.REMOVED_CLASS,
                expectedSeverity = Severity.ERROR,
            )
            // If the default level of this issue is changed and this test fails, the test should
            // just be updated to use a different issue with default level INHERIT
            assertEquals(
                Severity.INHERIT,
                CompatibilityIssues.REMOVED_DEPRECATED_CLASS.defaultLevel
            )
            issueConfiguration.assertSeverity(
                CompatibilityIssues.REMOVED_DEPRECATED_CLASS,
                expectedSeverity = Severity.ERROR,
            )
        }
    }

    @Test
    fun `Test --warnings-as-errors for issue with warning_error_when_new as default level`() {
        runTest(ARG_WARNINGS_AS_ERRORS) {
            val issueConfiguration = options.compute().issueConfiguration
            // If the default level of this issue is changed and this test fails, the test should
            // just be updated to use a different issue with default level WARNING_ERROR_WHEN_NEW
            assertEquals(
                Severity.WARNING_ERROR_WHEN_NEW,
                ApiLintIssues.GETTER_SETTER_NULLABILITY.defaultLevel
            )
            issueConfiguration.assertSeverity(
                ApiLintIssues.GETTER_SETTER_NULLABILITY,
                expectedSeverity = Severity.ERROR,
            )
        }
    }

    @Test
    fun `Test --treat-as-error for issue set to hidden severity`() {
        runTest(ARG_TREAT_AS_ERROR, "hidden", ARG_HIDE, "ParseError") {
            val issueConfiguration = options.compute().issueConfiguration
            issueConfiguration.assertSeverity(
                ManifestIssues.PARSE_ERROR,
                expectedSeverity = Severity.ERROR,
            )
        }
    }

    @Test
    fun `Test mixture of options and config file`() {
        runTest(
            ARG_HIDE,
            CompatibilityIssues.REMOVED_METHOD.name,
            ARG_HIDE,
            CompatibilityIssues.REMOVED_CLASS.name,
            optionGroup = IssueReportingOptions()
        ) {
            val issueConfiguration =
                options
                    .compute(
                        issuesConfig =
                            IssuesConfig(
                                listOf(
                                    IssueConfig(
                                        CompatibilityIssues.REMOVED_FIELD.name,
                                        SeverityConfig.WARNING
                                    ),
                                    IssueConfig(
                                        CompatibilityIssues.REMOVED_CLASS.name,
                                        SeverityConfig.WARNING
                                    )
                                ),
                            )
                    )
                    .issueConfiguration

            // Conflict between options and config file is resolved in favor of options.
            issueConfiguration.assertSeverity(
                CompatibilityIssues.REMOVED_CLASS,
                expectedSeverity = Severity.HIDDEN,
            )

            // Makes sure that config file setting can override the severity.
            issueConfiguration.assertSeverity(
                CompatibilityIssues.REMOVED_FIELD,
                expectedSeverity = Severity.WARNING,
            )

            // Makes sure that options can override the severity.
            issueConfiguration.assertSeverity(
                CompatibilityIssues.REMOVED_METHOD,
                expectedSeverity = Severity.HIDDEN,
            )
        }
    }

    @Test
    fun `Test resetting issue configuration`() {
        runTest(
            "--hide",
            "StartWithLower",
        ) {
            val issueConfiguration = options.compute().issueConfiguration
            issueConfiguration.assertSeverity(
                ApiLintIssues.START_WITH_LOWER,
                expectedSeverity = Severity.HIDDEN,
            )

            // Recompute the configuration, using a cleared state
            val resetIssueConfiguration = options.compute().issueConfiguration
            resetIssueConfiguration.assertSeverity(
                ApiLintIssues.START_WITH_LOWER,
                expectedSeverity = Severity.ERROR,
            )
        }
    }

    private object CustomOptionsIssues : IssueSet() {
        val CUSTOM_DOC_ISSUE by
            issue(Severity.ERROR, Category.DOCUMENTATION, summary = "Custom doc issue")
        val CUSTOM_LINT_ISSUE by
            issue(Severity.ERROR, Category.API_LINT, summary = "Custom lint issue")
    }

    @Test
    fun `Test resolving custom issue and config against injected IssueRegistry`() {
        val customRegistry = IssueRegistry.of(CustomOptionsIssues)
        runTest(ARG_HIDE, "CustomDocIssue") {
            assertEquals("", stderr)
            val computed =
                options.compute(
                    issuesConfig =
                        IssuesConfig(
                            listOf(
                                IssueConfig("CustomDocIssue", SeverityConfig.WARNING),
                                IssueConfig("CustomLintIssue", SeverityConfig.WARNING),
                            )
                        ),
                    issueRegistry = customRegistry,
                )
            assertSame(customRegistry, computed.issueRegistry)
            // CLI flag takes precedence over XML config.
            computed.issueConfiguration.assertSeverity(
                CustomOptionsIssues.CUSTOM_DOC_ISSUE,
                expectedSeverity = Severity.HIDDEN,
            )
            computed.issueConfiguration.assertSeverity(
                CustomOptionsIssues.CUSTOM_LINT_ISSUE,
                expectedSeverity = Severity.WARNING,
            )

            // Verify CommonBaselineOptions forwards the computed IssueRegistry into
            // Baseline.Config.
            val parsed =
                object : CoreNoOpCliktCommand() {
                        val commonBaseline by CommonBaselineOptions()
                        val source by SourceOptions()
                    }
                    .apply { parse(emptyArray()) }
            val baselineOptions =
                parsed.commonBaseline.compute(
                    sourceOptions = parsed.source,
                    issueReportingOptions = computed,
                    rootFolder = Path.of(""),
                )
            assertSame(customRegistry, baselineOptions.baselineConfig.issueRegistry)
        }

        // Counterfactual: core issue omitted from customRegistry fails fast.
        runTest(ARG_HIDE, "ParseError") {
            val exception =
                assertThrows(MetalavaCliException::class.java) {
                    options.compute(issueRegistry = customRegistry)
                }
            assertEquals("Unknown issue id: '--hide' 'ParseError'", exception.stderr)
        }

        // Counterfactual: custom issue fails fast against the default registry.
        runTest(ARG_HIDE, "CustomDocIssue") {
            val exception = assertThrows(MetalavaCliException::class.java) { options.compute() }
            assertEquals("Unknown issue id: '--hide' 'CustomDocIssue'", exception.stderr)
        }
    }

    @Test
    fun `Test category expansion includes custom registry issues`() {
        val customRegistry = IssueRegistry.of(CustomOptionsIssues)
        runTest(ARG_HIDE_CATEGORY, "Documentation") {
            val issueConfiguration =
                options.compute(issueRegistry = customRegistry).issueConfiguration
            issueConfiguration.assertSeverity(
                CustomOptionsIssues.CUSTOM_DOC_ISSUE,
                expectedSeverity = Severity.HIDDEN,
            )
            issueConfiguration.assertSeverity(
                CustomOptionsIssues.CUSTOM_LINT_ISSUE,
                expectedSeverity = Severity.ERROR,
            )
        }
    }

    @Test
    fun `Test failed compute resets buffered directives and severity map`() {
        runTest(ARG_WARNINGS_AS_ERRORS, ARG_HIDE, "StartWithLower", ARG_HIDE, "DoesNotExist") {
            val exception = assertThrows(MetalavaCliException::class.java) { options.compute() }
            assertEquals("Unknown issue id: '--hide' 'DoesNotExist'", exception.stderr)

            val freshConfiguration = options.compute().issueConfiguration
            freshConfiguration.assertSeverity(
                ApiLintIssues.START_WITH_LOWER,
                expectedSeverity = ApiLintIssues.START_WITH_LOWER.defaultLevel,
            )
            freshConfiguration.assertSeverity(
                ApiLintIssues.ACRONYM_NAME,
                expectedSeverity = Severity.WARNING,
            )
        }
    }

    private fun parseCommonOptions(vararg args: String): CommonOptions =
        CommonOptions(isUnderTest = true).also {
            object : CoreNoOpCliktCommand() {
                    val common by it
                }
                .parse(arrayOf(*args))
        }

    @Test
    fun `Test issue-doc-url-template defaults to null and omits link suffix`() {
        runTest {
            assertEquals(null, options.issueDocUrlTemplate)
            val formatter =
                options
                    .compute(commonOptions = parseCommonOptions(ARG_NO_COLOR))
                    .reporterConfig
                    .outputReportFormatter
            val report =
                Report(
                    severity = Severity.ERROR,
                    relativePath = "src/Foo.java",
                    line = 12,
                    message = "Missing nullability",
                    issue = ApiLintIssues.MISSING_NULLABILITY,
                )
            assertEquals(
                "src/Foo.java:12: error: Missing nullability [MissingNullability]",
                formatter.format(report),
            )
        }
    }

    @Test
    fun `Test issue-doc-url-template appends single-line suffix for plain and color terminals`() {
        runTest(ARG_ISSUE_DOC_URL_TEMPLATE, "http://go/metalava-issue/{issue}") {
            assertEquals("http://go/metalava-issue/{issue}", options.issueDocUrlTemplate)
            val report =
                Report(
                    severity = Severity.ERROR,
                    relativePath = "src/Foo.java",
                    line = 12,
                    message = "Missing nullability",
                    issue = ApiLintIssues.MISSING_NULLABILITY,
                )

            val plainFormatter =
                options
                    .compute(commonOptions = parseCommonOptions(ARG_NO_COLOR))
                    .reporterConfig
                    .outputReportFormatter
            assertEquals(
                "src/Foo.java:12: error: Missing nullability [MissingNullability] " +
                    "(see http://go/metalava-issue/MissingNullability)",
                plainFormatter.format(report),
            )

            val colorFormatter =
                options
                    .compute(commonOptions = parseCommonOptions(ARG_COLOR))
                    .reporterConfig
                    .outputReportFormatter
            val colorFormatted = colorFormatter.format(report)
            assertEquals(true, colorFormatted.contains("\u001B["))
            assertEquals(
                plainFormatter.format(report),
                colorFormatted.replace(Regex("\u001B\\[[0-9;]*m"), ""),
            )
        }
    }

    @Test
    fun `Test invalid issue-doc-url-template fails validation`() {
        runTest(ARG_ISSUE_DOC_URL_TEMPLATE, "https://example.com/issues/") {
            assertEquals(
                "Invalid value for \"--issue-doc-url-template\": " +
                    "Issue documentation URL template must contain '{issue}': " +
                    "'https://example.com/issues/'",
                stderr,
            )
        }

        runTest(ARG_ISSUE_DOC_URL_TEMPLATE, "go/metalava-issue/{issue}") {
            assertEquals(
                "Invalid value for \"--issue-doc-url-template\": " +
                    "Issue documentation URL template must start with 'http://' or 'https://': " +
                    "'go/metalava-issue/{issue}'",
                stderr,
            )
        }
    }

    @Test
    fun `Test issueRegistry is forwarded to outputReportFormatter`() {
        val customProvider =
            object : IssueSet() {
                val CUSTOM_ISSUE by
                    issue(Severity.WARNING, Category.DOCUMENTATION, summary = "Custom plugin issue")

                override fun resolveDocUrl(issue: Issue, defaultTemplate: String?): String? =
                    if (issue == CUSTOM_ISSUE) "https://plugin.example.com/docs/${issue.name}"
                    else null
            }
        val customRegistry = IssueRegistry.default.withAdditionalProviders(listOf(customProvider))

        runTest(ARG_ISSUE_DOC_URL_TEMPLATE, "https://metalava.example.com/{issue}") {
            val formatter =
                options
                    .compute(
                        commonOptions = parseCommonOptions(ARG_NO_COLOR),
                        issueRegistry = customRegistry,
                    )
                    .reporterConfig
                    .outputReportFormatter
            val report =
                Report(
                    severity = Severity.WARNING,
                    relativePath = "src/Foo.java",
                    line = 7,
                    message = "Custom finding",
                    issue = customProvider.CUSTOM_ISSUE,
                )
            assertEquals(
                "src/Foo.java:7: warning: Custom finding [CustomIssue] " +
                    "(see https://plugin.example.com/docs/CustomIssue)",
                formatter.format(report),
            )
        }
    }
}
