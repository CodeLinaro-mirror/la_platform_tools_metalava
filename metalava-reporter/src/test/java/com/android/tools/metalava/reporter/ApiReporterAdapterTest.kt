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

package com.android.tools.metalava.reporter

import com.android.tools.metalava.api.reporter.ApiIssue
import com.android.tools.metalava.api.reporter.ApiIssueCategory
import com.android.tools.metalava.api.reporter.ApiIssueSet
import com.android.tools.metalava.api.reporter.ApiSeverity
import com.android.tools.metalava.api.reporter.ApiSuppressionMode
import com.google.common.truth.Truth.assertThat
import java.nio.file.Path
import org.junit.Assert.assertThrows
import org.junit.Test

/** Unit tests for `ApiReporterAdapter` conversions, [DefaultApiDiagnostic], and rule parity. */
class ApiReporterAdapterTest {

    private object AdapterTestIssues : IssueSet() {
        val PARENT_ERROR by
            issue(
                Severity.ERROR,
                category = Issues.Category.DOCUMENTATION,
                summary = "Parent diagnostic error",
                guidelineUrl = "https://developer.android.com/guide/docs",
            )

        val CHILD_INHERITED by
            issue(
                parent = PARENT_ERROR,
                category = Issues.Category.DOCUMENTATION,
                summary = "Child diagnostic inheriting parent severity",
            )

        val GRANDCHILD_INHERITED by
            issue(
                parent = CHILD_INHERITED,
                category = Issues.Category.DOCUMENTATION,
                summary = "Grandchild diagnostic inheriting parent severity",
                suppression = SuppressionMode.BASELINE_AND_CLI,
            )
    }

    @Test
    fun `round-trip conversions cover all concrete severities, categories, and suppression modes`() {
        val concreteSeverities = Severity.entries.filter { it != Severity.INHERIT }
        for (severity in concreteSeverities) {
            val apiSeverity = severity.toApiSeverity()
            assertThat(apiSeverity.toInternalSeverity()).isEqualTo(severity)
        }
        assertThrows(IllegalArgumentException::class.java) { Severity.INHERIT.toApiSeverity() }

        val exposedCategories = listOf(Issues.Category.DOCUMENTATION, Issues.Category.UNKNOWN)
        for (category in exposedCategories) {
            val apiCategory = category.toApiIssueCategory()
            assertThat(apiCategory.id).isEqualTo(category.id)
            assertThat(apiCategory.description).isEqualTo(category.description)
            assertThat(apiCategory.toInternalCategory()).isEqualTo(category)
        }
        val unexposedConcreteCategories =
            Issues.Category.entries.filter {
                it != Issues.Category.COMPATIBILITY && it !in exposedCategories
            }
        assertThat(unexposedConcreteCategories).isNotEmpty()
        for (category in unexposedConcreteCategories) {
            assertThat(category.toApiIssueCategory()).isSameInstanceAs(ApiIssueCategory.UNKNOWN)
        }
        assertThrows(IllegalArgumentException::class.java) {
            Issues.Category.COMPATIBILITY.toApiIssueCategory()
        }

        for (mode in SuppressionMode.entries) {
            val apiMode = mode.toApiSuppressionMode()
            assertThat(apiMode.toInternalSuppressionMode()).isEqualTo(mode)
        }
    }

    @Test
    fun `concreteDefaultLevel and toApiIssue resolve multi-level inherited issues`() {
        assertThat(AdapterTestIssues.PARENT_ERROR.concreteDefaultLevel()).isEqualTo(Severity.ERROR)
        assertThat(AdapterTestIssues.CHILD_INHERITED.concreteDefaultLevel())
            .isEqualTo(Severity.ERROR)
        assertThat(AdapterTestIssues.GRANDCHILD_INHERITED.concreteDefaultLevel())
            .isEqualTo(Severity.ERROR)

        val apiParent = AdapterTestIssues.PARENT_ERROR.toApiIssue()
        assertThat(apiParent.name).isEqualTo("ParentError")
        assertThat(apiParent.defaultSeverity).isSameInstanceAs(ApiSeverity.ERROR)
        assertThat(apiParent.category).isSameInstanceAs(ApiIssueCategory.DOCUMENTATION)
        assertThat(apiParent.summary).isEqualTo("Parent diagnostic error")
        assertThat(apiParent.guidelineUrl).isEqualTo("https://developer.android.com/guide/docs")
        assertThat(apiParent.docUrl).isNull()
        assertThat(apiParent.suppression).isSameInstanceAs(ApiSuppressionMode.STANDARD)

        val apiGrandchild =
            AdapterTestIssues.GRANDCHILD_INHERITED.toApiIssue(
                docUrl = "http://go/metalava-issue/GrandchildInherited"
            )
        assertThat(apiGrandchild.name).isEqualTo("GrandchildInherited")
        assertThat(apiGrandchild.defaultSeverity).isSameInstanceAs(ApiSeverity.ERROR)
        assertThat(apiGrandchild.docUrl).isEqualTo("http://go/metalava-issue/GrandchildInherited")
        assertThat(apiGrandchild.suppression).isSameInstanceAs(ApiSuppressionMode.BASELINE_AND_CLI)
    }

    @Test
    fun `all registered default issues convert cleanly to ApiIssue`() {
        val defaultIssues = IssueRegistry.default.all
        assertThat(defaultIssues).isNotEmpty()
        for (issue in defaultIssues) {
            val apiIssue = issue.toApiIssue()
            assertThat(apiIssue.name).isEqualTo(issue.name)
            assertThat(apiIssue.defaultSeverity)
                .isSameInstanceAs(issue.concreteDefaultLevel().toApiSeverity())
            assertThat(apiIssue.category).isSameInstanceAs(issue.category.toApiIssueCategory())
            assertThat(apiIssue.summary).isEqualTo(issue.summary)
            assertThat(apiIssue.guidelineUrl).isEqualTo(issue.guidelineUrl)
            assertThat(apiIssue.suppression)
                .isSameInstanceAs(issue.suppression.toApiSuppressionMode())
        }
    }

    @Test
    fun `DefaultApiDiagnostic detaches live FileLocation subclasses and supports value equality`() {
        val backingPayload = Any()
        val liveLocation =
            object : FileLocation() {
                @Suppress("unused") val retainedRef: Any = backingPayload
                override val path: Path = Path.of("src/Sample.java")
                override val line: Int = 14
                override val characterPosition: Int = 5
            }
        val apiIssue = AdapterTestIssues.PARENT_ERROR.toApiIssue()
        val diag1 =
            DefaultApiDiagnostic(
                issue = apiIssue,
                effectiveSeverity = ApiSeverity.WARNING,
                message = "Problem found",
                fileLocation = liveLocation,
                formattedMessage = "src/Sample.java:14:5: warning: Problem found [ParentError]",
            )

        // Live FileLocation subclass must be replaced with a detached FileLocation snapshot that
        // preserves symmetric equality and hashCode with the original location.
        assertThat(diag1.fileLocation).isNotSameInstanceAs(liveLocation)
        assertThat(diag1.fileLocation).isEqualTo(liveLocation)
        assertThat(liveLocation).isEqualTo(diag1.fileLocation)
        assertThat(diag1.fileLocation.hashCode()).isEqualTo(liveLocation.hashCode())
        assertThat(diag1.fileLocation.filename).isEqualTo("src/Sample.java")
        assertThat(diag1.fileLocation.line).isEqualTo(14)
        assertThat(diag1.fileLocation.characterPosition).isEqualTo(5)
        assertThat(diag1.toString())
            .isEqualTo("src/Sample.java:14:5: warning: Problem found [ParentError]")

        val diag2 =
            DefaultApiDiagnostic(
                issue = apiIssue,
                effectiveSeverity = ApiSeverity.WARNING,
                message = "Problem found",
                fileLocation = FileLocation.createLocation(Path.of("src/Sample.java"), 14, 5),
                formattedMessage = "src/Sample.java:14:5: warning: Problem found [ParentError]",
            )
        assertThat(diag1).isEqualTo(diag2)
        assertThat(diag1.hashCode()).isEqualTo(diag2.hashCode())
    }

    @Test
    fun `Report toApiDiagnostic converts valid reports and rejects null issue or INHERIT severity`() {
        val report =
            Report(
                severity = Severity.WARNING_ERROR_WHEN_NEW,
                relativePath = "api/current.txt",
                line = 27,
                message = "Something changed",
                issue = AdapterTestIssues.CHILD_INHERITED,
            )
        val diag =
            report.toApiDiagnostic(
                formattedMessage =
                    "api/current.txt:27: warning: Something changed (ErrorWhenNew) [ChildInherited]",
                docUrl = "https://example.com/ChildInherited",
            )
        assertThat(diag.issue.name).isEqualTo("ChildInherited")
        assertThat(diag.issue.defaultSeverity).isSameInstanceAs(ApiSeverity.ERROR)
        assertThat(diag.issue.docUrl).isEqualTo("https://example.com/ChildInherited")
        assertThat(diag.effectiveSeverity).isSameInstanceAs(ApiSeverity.WARNING_ERROR_WHEN_NEW)
        assertThat(diag.message).isEqualTo("Something changed")
        assertThat(diag.fileLocation.filename).isEqualTo("api/current.txt")
        assertThat(diag.fileLocation.line).isEqualTo(27)
        assertThat(diag.fileLocation.characterPosition).isEqualTo(0)

        val noPathReport =
            Report(
                severity = Severity.INFO,
                relativePath = null,
                line = 0,
                message = "Global note",
                issue = AdapterTestIssues.PARENT_ERROR,
            )
        val noPathDiag = noPathReport.toApiDiagnostic(formattedMessage = "info: Global note")
        assertThat(noPathDiag.fileLocation).isSameInstanceAs(FileLocation.UNKNOWN)
        assertThat(noPathDiag.fileLocation.filename).isNull()
        assertThat(noPathDiag.fileLocation.line).isEqualTo(0)

        assertThrows(IllegalArgumentException::class.java) {
            Report(
                    severity = Severity.ERROR,
                    relativePath = null,
                    line = 0,
                    message = "No issue attached",
                    issue = null,
                )
                .toApiDiagnostic(formattedMessage = "error: No issue attached")
        }

        assertThrows(IllegalArgumentException::class.java) {
            Report(
                    severity = Severity.INHERIT,
                    relativePath = null,
                    line = 0,
                    message = "Unresolved severity",
                    issue = AdapterTestIssues.CHILD_INHERITED,
                )
                .toApiDiagnostic(formattedMessage = "inherit: Unresolved severity")
        }
    }

    @Test
    fun `Issues Issue and ApiIssue validation rules stay in parity`() {
        val candidateNames =
            listOf(
                "ValidName" to true,
                "ApiV2Check" to true,
                "" to false,
                "lowerStart" to false,
                "Bad_Name" to false,
                "Bad:Name" to false,
            )
        for ((name, valid) in candidateNames) {
            assertThat(ISSUE_NAME_REGEX.matches(name)).isEqualTo(valid)
            val apiOk =
                runCatching { ApiIssue.builder(name, ApiSeverity.ERROR, "Valid").build() }.isSuccess
            val internalOk =
                runCatching {
                        Issues.Issue(
                            name = name,
                            defaultLevel = Severity.ERROR,
                            parent = null,
                            category = Issues.Category.UNKNOWN,
                            summary = "Valid",
                        )
                    }
                    .isSuccess
            assertThat(apiOk).isEqualTo(valid)
            assertThat(internalOk).isEqualTo(valid)
        }

        val candidateSummaries =
            listOf(
                "Valid summary" to true,
                "`Code` starts summary" to true,
                "" to false,
                "Line1\nLine2" to false,
                " Leading" to false,
                "Trailing " to false,
                "lowercase" to false,
                "Ends with period." to false,
            )
        for ((summary, valid) in candidateSummaries) {
            val apiOk =
                runCatching { ApiIssue.builder("ValidName", ApiSeverity.ERROR, summary).build() }
                    .isSuccess
            val internalOk =
                runCatching {
                        Issues.Issue(
                            name = "ValidName",
                            defaultLevel = Severity.ERROR,
                            parent = null,
                            category = Issues.Category.UNKNOWN,
                            summary = summary,
                        )
                    }
                    .isSuccess
            assertThat(apiOk).isEqualTo(valid)
            assertThat(internalOk).isEqualTo(valid)
        }

        // Verify UPPER_SNAKE_CASE delegate name conversion matches IssueSet.
        val apiSet =
            object : ApiIssueSet() {
                val SAMPLE_V2_ISSUE by issue(ApiSeverity.WARNING, summary = "Sample v2 issue")
            }
        val internalSet =
            object : IssueSet() {
                val SAMPLE_V2_ISSUE by issue(Severity.WARNING, summary = "Sample v2 issue")
            }
        assertThat(apiSet.SAMPLE_V2_ISSUE.name).isEqualTo(internalSet.SAMPLE_V2_ISSUE.name)
    }
}
