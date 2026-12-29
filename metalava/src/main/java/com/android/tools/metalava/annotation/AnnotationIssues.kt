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

package com.android.tools.metalava.annotation

import com.android.tools.metalava.reporter.IssueProvider
import com.android.tools.metalava.reporter.IssueSet
import com.android.tools.metalava.reporter.Issues.Category
import com.android.tools.metalava.reporter.Severity
import com.android.tools.metalava.reporter.SuppressionMode

/**
 * Diagnostic issues reported during annotation extraction, merging, and nullability validation in
 * `:metalava`.
 */
object AnnotationIssues : IssueSet() {
    /** Reported when an unexpected internal failure occurs during annotation processing. */
    val INTERNAL_ERROR by
        issue(
            Severity.ERROR,
            summary = "An unexpected error occurred while extracting or merging annotations",
            suppression = SuppressionMode.BASELINE_AND_CLI,
        )

    /** Reported when extracting external annotations fails. */
    val ANNOTATION_EXTRACTION by
        issue(
            Severity.ERROR,
            summary = "Typedef annotation class lacks `@Retention(RetentionPolicy.SOURCE)`",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#framework-hide-typedefs",
        )

    /** Reported when a typedef annotation declares a `prefix` or `suffix` attribute. */
    val SUPERFLUOUS_PREFIX by
        issue(
            Severity.WARNING,
            summary = "Typedef annotation specifies a superfluous `prefix` or `suffix` attribute",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#annotations-intdef",
        )

    /** Reported when a public typedef references a hidden constant. */
    val HIDDEN_TYPEDEF_CONSTANT by
        issue(
            Severity.ERROR,
            summary = "Typedef annotation references a constant hidden from the API surface",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#annotations-intdef",
        )

    /** Reported when an annotations XML file references an item absent from the codebase. */
    val MISSING_ANNOTATIONS_XML_ITEM by
        issue(
            Severity.HIDDEN,
            Category.API_LINT,
            summary = "External `annotations.xml` references an API item missing from the codebase",
            suppression = SuppressionMode.BASELINE_AND_CLI,
        )

    /** Reported when a merge-annotations input targets an item that cannot be matched. */
    val UNMATCHED_MERGE_ANNOTATION by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary = "Merged qualifier or inclusion annotation targets a missing API item",
            suppression = SuppressionMode.BASELINE_AND_CLI,
        )

    /** Reported when merged annotations conflict with existing source annotations. */
    val INCONSISTENT_MERGE_ANNOTATION by
        issue(
            Severity.WARNING_ERROR_WHEN_NEW,
            Category.API_LINT,
            summary = "Merged nullability annotation conflicts with existing source nullability",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#annotations-nullability",
        )

    /** Reported when nullability validation finds an invalid nullability annotation error. */
    val INVALID_NULLABILITY_ANNOTATION by
        issue(
            Severity.ERROR,
            summary = "Nullability validator detected a fatal nullability annotation error",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#annotations-nullability",
        )

    /** Reported when nullability validation finds a suspicious nullability annotation. */
    val INVALID_NULLABILITY_ANNOTATION_WARNING by
        issue(
            Severity.WARNING,
            summary = "Nullability validator detected a non-fatal nullability annotation issue",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#annotations-nullability",
        )
}

/**
 * [IssueProvider] registered in `META-INF/services/` for automatic discovery of [AnnotationIssues].
 */
internal class AnnotationIssueProvider : IssueProvider by AnnotationIssues
