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

/**
 * Diagnostic issues reported during annotation extraction, merging, and nullability validation in
 * `:metalava`.
 */
object AnnotationIssues : IssueSet() {
    /** Reported when an unexpected internal failure occurs during annotation processing. */
    val INTERNAL_ERROR by issue(Severity.ERROR)

    /** Reported when extracting external annotations fails. */
    val ANNOTATION_EXTRACTION by issue(Severity.ERROR)

    /** Reported when a typedef annotation declares a `prefix` or `suffix` attribute. */
    val SUPERFLUOUS_PREFIX by issue(Severity.WARNING)

    /** Reported when a public typedef references a hidden constant. */
    val HIDDEN_TYPEDEF_CONSTANT by issue(Severity.ERROR)

    /** Reported when an annotations XML file references an item absent from the codebase. */
    val MISSING_ANNOTATIONS_XML_ITEM by issue(Severity.HIDDEN, Category.API_LINT)

    /** Reported when a merge-annotations input targets an item that cannot be matched. */
    val UNMATCHED_MERGE_ANNOTATION by issue(Severity.ERROR, Category.API_LINT)

    /** Reported when merged annotations conflict with existing source annotations. */
    val INCONSISTENT_MERGE_ANNOTATION by issue(Severity.WARNING_ERROR_WHEN_NEW, Category.API_LINT)

    /** Reported when nullability validation finds an invalid nullability annotation error. */
    val INVALID_NULLABILITY_ANNOTATION by issue(Severity.ERROR)

    /** Reported when nullability validation finds a suspicious nullability annotation. */
    val INVALID_NULLABILITY_ANNOTATION_WARNING by issue(Severity.WARNING)
}

/**
 * [IssueProvider] registered in `META-INF/services/` for automatic discovery of [AnnotationIssues].
 */
internal class AnnotationIssueProvider : IssueProvider by AnnotationIssues
