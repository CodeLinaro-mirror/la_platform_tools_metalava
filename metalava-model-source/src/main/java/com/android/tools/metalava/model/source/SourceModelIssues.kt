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

package com.android.tools.metalava.model.source

import com.android.tools.metalava.reporter.IssueProvider
import com.android.tools.metalava.reporter.IssueSet
import com.android.tools.metalava.reporter.Issues.Category
import com.android.tools.metalava.reporter.Severity

/**
 * Diagnostic issues owned by `:metalava-model-source` and shared across source model providers
 * (including PSI and Turbine).
 */
object SourceModelIssues : IssueSet() {
    // Source file and parser issues

    /** Reported when a source file contains invalid Java or Kotlin syntax. */
    val INVALID_SYNTAX by issue(Severity.ERROR)

    /** Reported when a source file's package declaration is invalid or inconsistent. */
    val INVALID_PACKAGE by issue(Severity.ERROR)

    /** Reported when an import statement in source code cannot be resolved. */
    val UNRESOLVED_IMPORT by issue(Severity.INFO)

    /** Reported when both `package-info.java` and `package.html` exist for the same package. */
    val BOTH_PACKAGE_INFO_AND_HTML by issue(Severity.WARNING, Category.DOCUMENTATION)

    /** Reported when invalid source inputs are supplied to the source codebase assembler. */
    val INVALID_SOURCES by issue(Severity.ERROR, Category.UNKNOWN)

    /** Reported when a symbolic link is encountered and ignored while scanning source roots. */
    val IGNORING_SYMLINK by issue(Severity.INFO)

    // Javadoc and documentation issues

    /** Reported when a Javadoc or KDoc comment contains syntax errors. */
    val INVALID_JAVADOC by issue(Severity.WARNING_ERROR_WHEN_NEW, Category.DOCUMENTATION)

    /** Reported when an `{@if ...}` conditional documentation tag is malformed or misused. */
    val INVALID_IF_TAG by issue(Severity.ERROR, Category.DOCUMENTATION)

    /** Reported when a conditional documentation expression cannot be parsed or evaluated. */
    val INVALID_JAVADOC_EXPR by issue(Severity.ERROR, Category.DOCUMENTATION)

    /** Reported when a documentation reference (e.g. in `{@link}` or `@see`) is malformed. */
    val MALFORMED_DOC_REFERENCE by issue(Severity.WARNING_ERROR_WHEN_NEW, Category.DOCUMENTATION)

    /** Reported when a Javadoc block tag is used in an invalid context. */
    val INVALID_BLOCK_TAG_USE by issue(Severity.ERROR, Category.DOCUMENTATION)

    /** Reported when a Javadoc tag uses an invalid inline/block form. */
    val INVALID_TAG_FORM by issue(Severity.WARNING_ERROR_WHEN_NEW, Category.DOCUMENTATION)

    /** Reported when an inline Javadoc tag is missing its closing brace. */
    val UNCLOSED_INLINE_TAG by issue(Severity.ERROR, Category.DOCUMENTATION)

    /** Reported when a documentation link target cannot be resolved. */
    val UNRESOLVED_LINK by issue(Severity.WARNING_ERROR_WHEN_NEW, Category.DOCUMENTATION)

    /**
     * Reported when documentation on a documented API item references a hidden, removed, or
     * otherwise inaccessible item.
     */
    val HIDDEN_DOC_REFERENCE by
        issue(
            Severity.WARNING_ERROR_WHEN_NEW,
            Category.DOCUMENTATION,
            summary = "Documentation on a public API item references a hidden or inaccessible item",
        )

    /** Reported when a `@throws` or `@exception` tag references a non-throwable type. */
    val INVALID_DOC_THROWS_TYPE by issue(Severity.ERROR, Category.DOCUMENTATION)

    /** Reported when an item's `@Deprecated` annotation and `@deprecated` Javadoc tag disagree. */
    val DEPRECATION_MISMATCH by issue(Severity.ERROR, Category.DOCUMENTATION)

    /**
     * Reported when using a deprecated surface doc tag such as `@hide`.
     *
     * Uses [Category.UNKNOWN] because downstream clients treat all [Category.DOCUMENTATION] issues
     * as errors, and a doc-tag-based surface marker is not a documentation defect.
     */
    val DEPRECATED_SURFACE_DOC_TAG by issue(Severity.HIDDEN, Category.UNKNOWN)

    /** Reported when using unsupported doc tags such as `@doconly`. */
    val UNSUPPORTED_DOC_TAG by issue(Severity.ERROR, Category.DOCUMENTATION)
}

/**
 * [IssueProvider] registered in `META-INF/services/` for automatic discovery of
 * [SourceModelIssues].
 */
internal class SourceModelIssueProvider : IssueProvider by SourceModelIssues
