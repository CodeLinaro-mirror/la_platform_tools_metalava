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

package com.android.tools.metalava.api

import com.android.tools.metalava.reporter.IssueProvider
import com.android.tools.metalava.reporter.IssueSet
import com.android.tools.metalava.reporter.Issues.Category
import com.android.tools.metalava.reporter.Severity

/** Diagnostic issues reported during API visibility and deprecation analysis in `:metalava`. */
object ApiAnalysisIssues : IssueSet() {
    /** Reported when a public API class extends a hidden superclass. */
    val HIDDEN_SUPERCLASS by
        issue(
            Severity.WARNING,
            Category.DOCUMENTATION,
            summary = "An API class directly extends or implements a hidden supertype",
        )

    /** Reported when a public API class extends a private source superclass or interface. */
    val PRIVATE_SUPERCLASS by
        issue(
            Severity.WARNING,
            Category.DOCUMENTATION,
            summary = "An API class extends a private source superclass or interface",
        )

    /** Reported when an API signature references a hidden type or member. */
    val REFERENCES_HIDDEN by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary = "An API signature references a hidden, removed, or unavailable class",
        )

    /**
     * Reported when a non-deprecated API references a deprecated API element.
     *
     * Planned to become an error once existing code is marked `@deprecated` and adopted by API
     * council.
     */
    val REFERENCES_DEPRECATED by
        issue(
            Severity.HIDDEN,
            Category.API_LINT,
            summary = "A non-deprecated API method references a deprecated class",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#deprecation",
        )

    /**
     * Reported when a non-deprecated class extends or implements a deprecated type.
     *
     * Planned to become an error once existing code is marked `@deprecated` and adopted by API
     * council.
     */
    val EXTENDS_DEPRECATED by
        issue(
            Severity.HIDDEN,
            Category.API_LINT,
            summary = "A non-deprecated API class extends or implements a deprecated type",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#deprecation",
        )

    /** Reported when an exposed class contains an unimplemented hidden abstract method. */
    val HIDDEN_ABSTRACT_METHOD by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary =
                "An externally subclassable class declares a hidden or removed abstract method",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#soft-removal-abstract-methods",
        )

    /** Reported when an exposed interface declares a hidden abstract method. */
    val HIDDEN_ABSTRACT_METHOD_IN_INTERFACE by
        issue(
            Severity.HIDDEN,
            Category.API_LINT,
            summary = "A non-sealed API interface declares a hidden or removed abstract method",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#soft-removal-abstract-methods",
        )

    /** Reported when a `@deprecated` element is emitted into the API. */
    val DEPRECATED by
        issue(
            Severity.HIDDEN,
            Category.DOCUMENTATION,
            summary = "An explicitly `@Deprecated` element is emitted into the API surface",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#deprecation",
        )

    /**
     * Reported when a method on a `@SystemService` class (or `PackageManager`) in the `system`
     * surface lacks a valid system `@RequiresPermission` annotation.
     */
    val REQUIRES_SYSTEM_PERMISSION by
        issue(
            Severity.HIDDEN,
            Category.DOCUMENTATION,
            summary = "A `@SystemService` method on the `system` surface lacks a system permission",
        )

    /** Reported when inheriting hidden aspects alters an API method's effective signature. */
    val INHERIT_CHANGES_SIGNATURE by
        issue(
            Severity.WARNING_ERROR_WHEN_NEW,
            summary = "Inlining a method from a hidden superclass changes its JVM erased signature",
        )
}

/**
 * [IssueProvider] registered in `META-INF/services/` for automatic discovery of
 * [ApiAnalysisIssues].
 */
internal class ApiAnalysisIssueProvider : IssueProvider by ApiAnalysisIssues
