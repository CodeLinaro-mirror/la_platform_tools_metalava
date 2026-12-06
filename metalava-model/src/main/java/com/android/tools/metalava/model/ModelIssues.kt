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

package com.android.tools.metalava.model

import com.android.tools.metalava.reporter.IssueProvider
import com.android.tools.metalava.reporter.IssueSet
import com.android.tools.metalava.reporter.Issues.Category
import com.android.tools.metalava.reporter.Severity

/** Diagnostic issues owned by `:metalava-model`. */
object ModelIssues : IssueSet() {
    /** Reported when two source classes with the same qualified name are registered. */
    val DUPLICATE_SOURCE_CLASS by issue(Severity.WARNING)

    // Type item parsing

    /** Reported when a type string cannot be parsed. */
    val TYPE_PARSE_ERROR by issue(Severity.ERROR)

    /**
     * Reported when an unqualified type name cannot be resolved.
     *
     * TODO(b/394789173): Hide until AndroidX has disabled it.
     */
    val UNQUALIFIED_TYPE_ERROR by issue(Severity.HIDDEN)

    // Record and sealed modifier issues

    /** Reported when a record component is hidden while the enclosing record is part of the API. */
    val HIDING_RECORD_COMPONENT by issue(Severity.ERROR, Category.API_LINT)

    /** Reported when a `sealed` modifier is added or encountered where unsupported. */
    val ADDED_SEALED by issue(Severity.ERROR, Category.SOURCE_COMPATIBILITY_ONLY)

    // Annotation binding issues

    /** Reported when an annotation cannot be bound to a valid target definition. */
    val INVALID_ANNOTATION_BINDING by issue(Severity.ERROR, Category.API_LINT)

    /** Reported when a required annotation attribute is missing. */
    val MISSING_REQUIRED_ATTRIBUTE by issue(Severity.ERROR, Category.API_LINT)

    // API surface and visibility issues

    /**
     * Reported when an API item annotated with a show annotation (e.g. `@SystemApi`) is also marked
     * `@hide` in its Javadoc.
     */
    val HIDDEN_SHOW_ANNOTATION by issue(Severity.WARNING_ERROR_WHEN_NEW, Category.API_LINT)

    /**
     * Reported when an API item has show annotations for multiple surfaces where a narrower surface
     * redundantly supersedes a wider one.
     */
    val OVERLAPPING_API_SURFACES by issue(Severity.WARNING_ERROR_WHEN_NEW, Category.API_LINT)

    /** Reported when a hidden method overrides a visible API method. */
    val HIDING_API_METHOD_OVERRIDE by issue(Severity.HIDDEN, Category.API_LINT)

    /** Reported when a hidden method overrides a visible API method from the classpath. */
    val HIDING_API_METHOD_OVERRIDE_CLASSPATH by issue(Severity.HIDDEN, Category.API_LINT)

    /** Reported when a member is marked as shown inside a hidden containing class. */
    val SHOWING_MEMBER_IN_HIDDEN_CLASS by issue(Severity.ERROR, Category.API_LINT)

    /** Reported when `@FlaggedApi` annotations are nested inconsistently. */
    val INVALID_FLAG_NESTING by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary = "Nested `@FlaggedApi` annotations have incompatible flag states",
        )

    /** Reported when previously released API files are required but none were provided. */
    val NO_PREVIOUSLY_RELEASED_API by issue(Severity.ERROR, Category.API_LINT)
}

/** [IssueProvider] registered in `META-INF/services/` for automatic discovery of [ModelIssues]. */
internal class ModelIssueProvider : IssueProvider by ModelIssues
