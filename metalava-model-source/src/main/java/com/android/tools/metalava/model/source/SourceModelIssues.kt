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
import com.android.tools.metalava.reporter.SuppressionMode

/**
 * Diagnostic issues owned by `:metalava-model-source` and shared across source model providers
 * (including PSI and Turbine).
 */
object SourceModelIssues : IssueSet() {
    // Source file and parser issues

    /** Reported when a source file contains invalid Java or Kotlin syntax. */
    val INVALID_SYNTAX by
        issue(
            Severity.ERROR,
            summary = "A Java or Kotlin source file contains a syntax error",
            suppression = SuppressionMode.BASELINE_AND_CLI,
        )

    /** Reported when a source file's package declaration is invalid or inconsistent. */
    val INVALID_PACKAGE by
        issue(
            Severity.ERROR,
            summary = "A source class's declared package could not be resolved",
            suppression = SuppressionMode.BASELINE_AND_CLI,
        )

    /** Reported when an import statement in source code cannot be resolved. */
    val UNRESOLVED_IMPORT by
        issue(
            Severity.INFO,
            summary = "A Java `import` statement could not be resolved",
            suppression = SuppressionMode.BASELINE_AND_CLI,
        )

    /** Reported when both `package-info.java` and `package.html` exist for the same package. */
    val BOTH_PACKAGE_INFO_AND_HTML by
        issue(
            Severity.WARNING,
            Category.DOCUMENTATION,
            summary = "A package provides both `package-info.java` and `package.html`",
            suppression = SuppressionMode.BASELINE_AND_CLI,
        )

    /** Reported when invalid source inputs are supplied to the source codebase assembler. */
    val INVALID_SOURCES by
        issue(
            Severity.ERROR,
            Category.UNKNOWN,
            summary =
                "A package or overview documentation file lies outside configured source roots",
            suppression = SuppressionMode.BASELINE_AND_CLI,
        )

    /** Reported when a symbolic link is encountered and ignored while scanning source roots. */
    val IGNORING_SYMLINK by
        issue(
            Severity.INFO,
            summary = "A symlinked directory was skipped during source file discovery",
            suppression = SuppressionMode.BASELINE_AND_CLI,
        )

    // Javadoc and documentation issues

    /** Reported when a Javadoc or KDoc comment contains syntax errors. */
    val INVALID_JAVADOC by
        issue(
            Severity.WARNING_ERROR_WHEN_NEW,
            Category.DOCUMENTATION,
            summary = "A Javadoc comment or conditional `@if` tag contains invalid syntax",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#docs-update-api",
            suppression = SuppressionMode.BASELINE_AND_CLI,
        )

    /** Reported when an `{@if ...}` conditional documentation tag is malformed or misused. */
    val INVALID_IF_TAG by
        issue(
            Severity.ERROR,
            Category.DOCUMENTATION,
            summary = "A conditional `@if` or `{@if}` documentation tag is missing its condition",
            suppression = SuppressionMode.BASELINE_AND_CLI,
        )

    /** Reported when a conditional documentation expression cannot be parsed or evaluated. */
    val INVALID_JAVADOC_EXPR by
        issue(
            Severity.ERROR,
            Category.DOCUMENTATION,
            summary =
                "A conditional `@if` expression uses an unknown function, invalid flag, or invalid surface name",
            suppression = SuppressionMode.BASELINE_AND_CLI,
        )

    /** Reported when a documentation reference (e.g. in `{@link}` or `@see`) is malformed. */
    val MALFORMED_DOC_REFERENCE by
        issue(
            Severity.WARNING_ERROR_WHEN_NEW,
            Category.DOCUMENTATION,
            summary = "A `{@link}`, `{@linkplain}`, or `@see` reference is syntactically malformed",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#docs-links",
            suppression = SuppressionMode.BASELINE_AND_CLI,
        )

    /** Reported when a Javadoc block tag is used in an invalid context. */
    val INVALID_BLOCK_TAG_USE by
        issue(
            Severity.ERROR,
            Category.DOCUMENTATION,
            summary = "A surface block tag (`@hide`, `@removed`, or `@doconly`) is used inline",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#docs-update-api",
        )

    /** Reported when a Javadoc tag uses an invalid inline/block form. */
    val INVALID_TAG_FORM by
        issue(
            Severity.WARNING_ERROR_WHEN_NEW,
            Category.DOCUMENTATION,
            summary =
                "A Javadoc tag uses block form for an inline tag or inline form for a block tag",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#docs-update-api",
            suppression = SuppressionMode.BASELINE_AND_CLI,
        )

    /** Reported when an inline Javadoc tag is missing its closing brace. */
    val UNCLOSED_INLINE_TAG by
        issue(
            Severity.ERROR,
            Category.DOCUMENTATION,
            summary = "An inline Javadoc tag `{@...` is missing its closing brace `}`",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#docs-update-api",
            suppression = SuppressionMode.BASELINE_AND_CLI,
        )

    /** Reported when a documentation link target cannot be resolved. */
    val UNRESOLVED_LINK by
        issue(
            Severity.WARNING_ERROR_WHEN_NEW,
            Category.DOCUMENTATION,
            summary = "A `{@link}`, `{@linkplain}`, `@see`, or `@throws` target cannot be resolved",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#docs-links",
            suppression = SuppressionMode.BASELINE_AND_CLI,
        )

    /**
     * Reported when documentation on a documented API item references a hidden, removed, or
     * otherwise inaccessible item.
     */
    val HIDDEN_DOC_REFERENCE by
        issue(
            Severity.WARNING_ERROR_WHEN_NEW,
            Category.DOCUMENTATION,
            summary = "Documentation on a public API item references a hidden or inaccessible item",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#docs-links",
            suppression = SuppressionMode.BASELINE_AND_CLI,
        )

    /**
     * Reported when documentation on a documented API item directly references a hidden, removed,
     * or otherwise inaccessible typedef annotation (`@IntDef`, `@LongDef`, or `@StringDef`).
     */
    val HIDDEN_TYPEDEF_DOC_REFERENCE by
        issue(
            Severity.WARNING_ERROR_WHEN_NEW,
            Category.DOCUMENTATION,
            summary =
                "Documentation directly references a hidden or inaccessible typedef annotation",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#docs-links",
            suppression = SuppressionMode.BASELINE_AND_CLI,
        )

    /** Reported when a `@throws` or `@exception` tag references a non-throwable type. */
    val INVALID_DOC_THROWS_TYPE by
        issue(
            Severity.ERROR,
            Category.DOCUMENTATION,
            summary =
                "A `@throws` or `@exception` tag references a type that does not extend `Throwable`",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#docs-throws",
            suppression = SuppressionMode.BASELINE_AND_CLI,
        )

    /** Reported when an item's `@Deprecated` annotation and `@deprecated` Javadoc tag disagree. */
    val DEPRECATION_MISMATCH by
        issue(
            Severity.ERROR,
            Category.DOCUMENTATION,
            summary = "An item's `@Deprecated` annotation and `@deprecated` Javadoc tag disagree",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#deprecation",
        )

    /**
     * Reported when using a deprecated surface doc tag such as `@hide`.
     *
     * Uses [Category.UNKNOWN] because downstream clients treat all [Category.DOCUMENTATION] issues
     * as errors, and a doc-tag-based surface marker is not a documentation defect.
     */
    val DEPRECATED_SURFACE_DOC_TAG by
        issue(
            Severity.HIDDEN,
            Category.UNKNOWN,
            summary =
                "Javadoc uses a deprecated `@hide` or `@removed` doc tag instead of an annotation",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#soft-removal",
            suppression = SuppressionMode.BASELINE_AND_CLI,
        )

    /**
     * Reported when using unsupported doc tags such as `@doconly`, or `@hide` / `@removed` in
     * Markdown documentation comments.
     */
    val UNSUPPORTED_DOC_TAG by
        issue(
            Severity.ERROR,
            Category.DOCUMENTATION,
            summary =
                "Doc comment uses the removed `@doconly` tag, or `@hide` / `@removed` in Markdown",
            suppression = SuppressionMode.BASELINE_AND_CLI,
        )
}

/**
 * [IssueProvider] registered in `META-INF/services/` for automatic discovery of
 * [SourceModelIssues].
 */
internal class SourceModelIssueProvider : IssueProvider by SourceModelIssues
