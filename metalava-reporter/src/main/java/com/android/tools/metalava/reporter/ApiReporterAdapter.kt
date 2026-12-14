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

import com.android.tools.metalava.api.reporter.ApiDiagnostic
import com.android.tools.metalava.api.reporter.ApiFileLocation
import com.android.tools.metalava.api.reporter.ApiIssue
import com.android.tools.metalava.api.reporter.ApiIssueCategory
import com.android.tools.metalava.api.reporter.ApiSeverity
import com.android.tools.metalava.api.reporter.ApiSuppressionMode
import java.nio.file.Path
import java.util.Objects

/** Converts this public [ApiSeverity] constant to Metalava's internal [Severity]. */
fun ApiSeverity.toInternalSeverity(): Severity =
    when (this) {
        ApiSeverity.HIDDEN -> Severity.HIDDEN
        ApiSeverity.INFO -> Severity.INFO
        ApiSeverity.WARNING -> Severity.WARNING
        ApiSeverity.WARNING_ERROR_WHEN_NEW -> Severity.WARNING_ERROR_WHEN_NEW
        ApiSeverity.ERROR -> Severity.ERROR
        else -> throw IllegalArgumentException("Unsupported ApiSeverity: $this")
    }

/**
 * Converts this concrete internal [Severity] to the corresponding public [ApiSeverity].
 *
 * @throws IllegalArgumentException if called on [Severity.INHERIT].
 */
fun Severity.toApiSeverity(): ApiSeverity =
    when (this) {
        Severity.HIDDEN -> ApiSeverity.HIDDEN
        Severity.INFO -> ApiSeverity.INFO
        Severity.WARNING -> ApiSeverity.WARNING
        Severity.WARNING_ERROR_WHEN_NEW -> ApiSeverity.WARNING_ERROR_WHEN_NEW
        Severity.ERROR -> ApiSeverity.ERROR
        Severity.INHERIT ->
            throw IllegalArgumentException(
                "Severity.INHERIT cannot be converted directly to ApiSeverity; " +
                    "resolve concrete severity first"
            )
    }

/** Converts this public [ApiIssueCategory] constant to Metalava's internal [Issues.Category]. */
fun ApiIssueCategory.toInternalCategory(): Issues.Category =
    when (this) {
        ApiIssueCategory.DOCUMENTATION -> Issues.Category.DOCUMENTATION
        ApiIssueCategory.UNKNOWN -> Issues.Category.UNKNOWN
        else -> throw IllegalArgumentException("Unsupported ApiIssueCategory: $this")
    }

/**
 * Converts this concrete internal [Issues.Category] to the corresponding public [ApiIssueCategory].
 *
 * Concrete internal categories that are not exposed as public [ApiIssueCategory] constants fall
 * back to [ApiIssueCategory.UNKNOWN]. Callers must not rely on an issue's category remaining
 * [ApiIssueCategory.UNKNOWN] across Metalava versions.
 *
 * @throws IllegalArgumentException if called on the abstract [Issues.Category.COMPATIBILITY].
 */
fun Issues.Category.toApiIssueCategory(): ApiIssueCategory =
    when (this) {
        Issues.Category.DOCUMENTATION -> ApiIssueCategory.DOCUMENTATION
        Issues.Category.UNKNOWN -> ApiIssueCategory.UNKNOWN
        Issues.Category.API_LINT,
        Issues.Category.BINARY_COMPATIBILITY_ONLY,
        Issues.Category.SOURCE_COMPATIBILITY_ONLY,
        Issues.Category.BINARY_AND_SOURCE_COMPATIBILITY,
        Issues.Category.OTHER_COMPATIBILITY -> ApiIssueCategory.UNKNOWN
        Issues.Category.COMPATIBILITY ->
            throw IllegalArgumentException(
                "Abstract category Issues.Category.COMPATIBILITY cannot be converted to " +
                    "ApiIssueCategory"
            )
    }

/** Converts this public [ApiSuppressionMode] constant to Metalava's internal [SuppressionMode]. */
fun ApiSuppressionMode.toInternalSuppressionMode(): SuppressionMode =
    when (this) {
        ApiSuppressionMode.STANDARD -> SuppressionMode.STANDARD
        ApiSuppressionMode.BASELINE_AND_CLI -> SuppressionMode.BASELINE_AND_CLI
        else -> throw IllegalArgumentException("Unsupported ApiSuppressionMode: $this")
    }

/** Converts this internal [SuppressionMode] to the corresponding public [ApiSuppressionMode]. */
fun SuppressionMode.toApiSuppressionMode(): ApiSuppressionMode =
    when (this) {
        SuppressionMode.STANDARD -> ApiSuppressionMode.STANDARD
        SuppressionMode.BASELINE_AND_CLI -> ApiSuppressionMode.BASELINE_AND_CLI
    }

/**
 * Converts this internal [Issues.Issue] into a public immutable [ApiIssue], resolving any
 * [Severity.INHERIT] parent chain into a concrete [ApiSeverity] and attaching optional [docUrl].
 */
fun Issues.Issue.toApiIssue(docUrl: String? = null): ApiIssue =
    ApiIssue.builder(name, concreteDefaultLevel().toApiSeverity(), summary)
        .setCategory(category.toApiIssueCategory())
        .setGuidelineUrl(guidelineUrl)
        .setDocUrl(docUrl)
        .setSuppression(suppression.toApiSuppressionMode())
        .build()

/**
 * Immutable [ApiDiagnostic] snapshot safe to retain or pass across threads after reporting
 * completes.
 *
 * Any [FileLocation] passed as [fileLocation] is eagerly [detached][FileLocation.detached] so
 * retained diagnostics never pin backing source text, line maps, or AST elements.
 */
class DefaultApiDiagnostic(
    override val issue: ApiIssue,
    override val effectiveSeverity: ApiSeverity,
    override val message: String,
    fileLocation: ApiFileLocation,
    override val formattedMessage: String,
) : ApiDiagnostic {
    override val fileLocation: ApiFileLocation =
        if (fileLocation is FileLocation) fileLocation.detached() else fileLocation

    override fun equals(other: Any?): Boolean =
        this === other ||
            (other is DefaultApiDiagnostic &&
                issue == other.issue &&
                effectiveSeverity == other.effectiveSeverity &&
                message == other.message &&
                fileLocation == other.fileLocation &&
                formattedMessage == other.formattedMessage)

    override fun hashCode(): Int =
        Objects.hash(issue, effectiveSeverity, message, fileLocation, formattedMessage)

    override fun toString(): String = formattedMessage
}

/**
 * Converts this internal [Report] into a detached [ApiDiagnostic] using [formattedMessage] and
 * optional [docUrl].
 *
 * @throws IllegalArgumentException if [Report.issue] is `null` or [Report.severity] is
 *   [Severity.INHERIT].
 */
fun Report.toApiDiagnostic(
    formattedMessage: String,
    docUrl: String? = null,
): ApiDiagnostic {
    val reportIssue =
        requireNotNull(issue) {
            "Cannot convert Report without an associated Issues.Issue to ApiDiagnostic: $message"
        }
    val location =
        if (relativePath != null) {
            FileLocation.createLocation(Path.of(relativePath), line)
        } else {
            FileLocation.UNKNOWN
        }
    return DefaultApiDiagnostic(
        issue = reportIssue.toApiIssue(docUrl = docUrl),
        effectiveSeverity = severity.toApiSeverity(),
        message = message,
        fileLocation = location,
        formattedMessage = formattedMessage,
    )
}
