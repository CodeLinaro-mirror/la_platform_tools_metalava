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
    val HIDDEN_SUPERCLASS by issue(Severity.WARNING, Category.DOCUMENTATION)

    /** Reported when a public API class extends a non-public (private/package-private) class. */
    val PRIVATE_SUPERCLASS by issue(Severity.WARNING, Category.DOCUMENTATION)

    /** Reported when an API signature references a hidden type or member. */
    val REFERENCES_HIDDEN by issue(Severity.ERROR, Category.API_LINT)

    /**
     * Reported when a non-deprecated API references a deprecated API element.
     *
     * Planned to become an error once existing code is marked `@deprecated` and adopted by API
     * council.
     */
    val REFERENCES_DEPRECATED by issue(Severity.HIDDEN, Category.API_LINT)

    /**
     * Reported when a non-deprecated class extends or implements a deprecated type.
     *
     * Planned to become an error once existing code is marked `@deprecated` and adopted by API
     * council.
     */
    val EXTENDS_DEPRECATED by issue(Severity.HIDDEN, Category.API_LINT)

    /** Reported when an exposed class contains an unimplemented hidden abstract method. */
    val HIDDEN_ABSTRACT_METHOD by issue(Severity.ERROR, Category.API_LINT)

    /** Reported when an exposed interface declares a hidden abstract method. */
    val HIDDEN_ABSTRACT_METHOD_IN_INTERFACE by issue(Severity.HIDDEN, Category.API_LINT)

    /** Reported when a `@deprecated` element is emitted into the API. */
    val DEPRECATED by issue(Severity.HIDDEN, Category.DOCUMENTATION)

    /**
     * Reported when a method on a `@SystemService` class (or `PackageManager`) in the `system`
     * surface lacks a valid system `@RequiresPermission` annotation.
     */
    val REQUIRES_SYSTEM_PERMISSION by issue(Severity.HIDDEN, Category.DOCUMENTATION)

    /** Reported when inheriting hidden aspects alters an API method's effective signature. */
    val INHERIT_CHANGES_SIGNATURE by issue(Severity.WARNING_ERROR_WHEN_NEW)
}

/**
 * [IssueProvider] registered in `META-INF/services/` for automatic discovery of
 * [ApiAnalysisIssues].
 */
internal class ApiAnalysisIssueProvider : IssueProvider by ApiAnalysisIssues
