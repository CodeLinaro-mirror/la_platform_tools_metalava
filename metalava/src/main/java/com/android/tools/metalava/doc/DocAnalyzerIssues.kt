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

package com.android.tools.metalava.doc

import com.android.tools.metalava.reporter.IssueProvider
import com.android.tools.metalava.reporter.IssueSet
import com.android.tools.metalava.reporter.Issues.Category
import com.android.tools.metalava.reporter.Severity

/** Diagnostic issues reported by [DocAnalyzer] in `:metalava`. */
object DocAnalyzerIssues : IssueSet() {
    /** Reported when a `@RequiresFeature` enforcement annotation is invalid. */
    val INVALID_FEATURE_ENFORCEMENT by
        issue(
            Severity.ERROR,
            Category.DOCUMENTATION,
            summary =
                "`@RequiresFeature(enforcement = ...)` does not use `<qualified-class>#<method>` " +
                    "format",
        )

    /**
     * Reported when a permission (`@RequiresPermission`) or feature (`@RequiresFeature`) constant
     * field cannot be resolved in the codebase or is hidden/removed.
     */
    val MISSING_PERMISSION by
        issue(
            Severity.ERROR,
            Category.DOCUMENTATION,
            summary =
                "`@RequiresPermission` or `@RequiresFeature` references an unresolved or hidden " +
                    "constant",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#docs-links",
        )

    /** Reported when an element specifies conflicting threading annotations. */
    val MULTIPLE_THREAD_ANNOTATIONS by
        issue(
            Severity.ERROR,
            Category.DOCUMENTATION,
            summary = "API element declares more than one conflicting thread annotation",
        )

    /** Reported when public documentation contains a forbidden Javadoc tag. */
    val FORBIDDEN_TAG by
        issue(
            Severity.ERROR,
            Category.DOCUMENTATION,
            summary = "Source documentation manually specifies a Metalava-generated API level tag",
        )

    /** Reported when a `@Column` annotation references an unknown or missing column constant. */
    val MISSING_COLUMN by
        issue(
            Severity.WARNING,
            Category.DOCUMENTATION,
            summary = "`@Column` references an unresolved or hidden column constant",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#docs-links",
        )

    /** Reported when `@RestrictedForEnvironment` is missing a required environment value. */
    val MISSING_ENVIRONMENTS_VALUE by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary = "`@RestrictedForEnvironment` specifies an empty `environments` array",
        )
}

/**
 * [IssueProvider] registered in `META-INF/services/` for automatic discovery of
 * [DocAnalyzerIssues].
 */
internal class DocAnalyzerIssueProvider : IssueProvider by DocAnalyzerIssues
