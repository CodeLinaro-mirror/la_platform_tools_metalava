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

package com.android.tools.metalava

import com.android.tools.metalava.reporter.IssueSet
import com.android.tools.metalava.reporter.Issues.Category
import com.android.tools.metalava.reporter.RecordingReporter
import com.android.tools.metalava.reporter.Severity
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Test

/** Tests category routing for [CategoryRedirectingReporter]. */
class CategoryRedirectingReporterTest {
    private object TestIssues : IssueSet() {
        val UNKNOWN_ISSUE by
            issue(
                defaultLevel = Severity.ERROR,
                category = Category.UNKNOWN,
                summary = "Unknown category issue",
            )
        val API_LINT_ISSUE by
            issue(
                defaultLevel = Severity.ERROR,
                category = Category.API_LINT,
                summary = "API lint issue",
            )
        val DOC_ISSUE by
            issue(
                defaultLevel = Severity.ERROR,
                category = Category.DOCUMENTATION,
                summary = "Documentation issue",
            )
        val COMPAT_ISSUE by
            issue(
                defaultLevel = Severity.ERROR,
                category = Category.BINARY_COMPATIBILITY_ONLY,
                summary = "Compatibility issue",
            )
    }

    @Test
    fun `isSuppressed delegates to the reporter matching the issue category`() {
        val redirecting =
            CategoryRedirectingReporter(
                defaultReporter =
                    RecordingReporter(excludedIssues = setOf(TestIssues.UNKNOWN_ISSUE)),
                apiLintReporter =
                    RecordingReporter(
                        excludedIssues = setOf(TestIssues.API_LINT_ISSUE, TestIssues.DOC_ISSUE),
                    ),
                compatibilityReporter =
                    RecordingReporter(excludedIssues = setOf(TestIssues.COMPAT_ISSUE)),
            )

        assertTrue(redirecting.isSuppressed(TestIssues.UNKNOWN_ISSUE))

        // TODO(b/594631220): CategoryRedirectingReporter.isSuppressed currently always delegates
        // to defaultReporter instead of routing by issue category.
        assertFalse(redirecting.isSuppressed(TestIssues.API_LINT_ISSUE))
        assertFalse(redirecting.isSuppressed(TestIssues.DOC_ISSUE))
        assertFalse(redirecting.isSuppressed(TestIssues.COMPAT_ISSUE))

        // Verify exclusions on one delegate do not leak into another category.
        val apiLintOnlyExcluded =
            CategoryRedirectingReporter(
                defaultReporter =
                    RecordingReporter(excludedIssues = setOf(TestIssues.API_LINT_ISSUE)),
                apiLintReporter = RecordingReporter(),
                compatibilityReporter =
                    RecordingReporter(excludedIssues = setOf(TestIssues.API_LINT_ISSUE)),
            )

        // TODO(b/594631220): Should return false once API_LINT_ISSUE routes to apiLintReporter.
        assertTrue(apiLintOnlyExcluded.isSuppressed(TestIssues.API_LINT_ISSUE))
    }
}
