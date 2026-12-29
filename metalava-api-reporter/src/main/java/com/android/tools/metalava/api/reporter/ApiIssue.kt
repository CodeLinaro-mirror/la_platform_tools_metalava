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

package com.android.tools.metalava.api.reporter

import java.util.Objects

/**
 * Immutable definition of a Metalava diagnostic issue.
 *
 * Construct instances via [builder], [toBuilder], or [ApiIssueSet]. Enforces Metalava's issue
 * naming, summary, and URL validation invariants fail-fast when built.
 */
class ApiIssue
private constructor(
    /** Unique PascalCase issue identifier (matching `([A-Z][a-z0-9]*)+`). */
    val name: String,

    /** Concrete default [ApiSeverity] used unless overridden by CLI flags or XML configuration. */
    val defaultSeverity: ApiSeverity,

    /**
     * Routing [ApiIssueCategory] classifying this diagnostic.
     *
     * Issues whose internal Metalava category is not exposed as a public constant are reported with
     * [ApiIssueCategory.UNKNOWN]. Callers must not rely on an issue's category being or remaining
     * [ApiIssueCategory.UNKNOWN] across Metalava versions.
     */
    val category: ApiIssueCategory,

    /**
     * Single-line sentence (plain text with optional inline code spans) summarizing when this issue
     * is reported.
     */
    val summary: String,

    /** Optional `https://` URL pointing to authoritative API guidelines for this issue. */
    val guidelineUrl: String?,

    /** Optional `http://` or `https://` URL pointing to issue-specific documentation. */
    val docUrl: String?,

    /** How callers can suppress occurrences of this issue. */
    val suppression: ApiSuppressionMode,
) {
    init {
        require(ISSUE_NAME_REGEX.matches(name)) {
            "Invalid issue name '$name': must match ${ISSUE_NAME_REGEX.pattern}"
        }
        require(summary.isNotEmpty()) { "Invalid summary for issue '$name': must not be empty" }
        require(summary.none { it == '\n' || it == '\r' }) {
            "Invalid summary for issue '$name': must be a single line"
        }
        require(summary == summary.trim()) {
            "Invalid summary for issue '$name': must not have leading or trailing whitespace"
        }
        require(summary[0] in 'A'..'Z' || summary[0] == '`') {
            "Invalid summary for issue '$name': must start with an uppercase letter or '`'"
        }
        require(!summary.endsWith('.')) {
            "Invalid summary for issue '$name': must not end with a period"
        }
        if (guidelineUrl != null) {
            require(
                guidelineUrl.startsWith(HTTPS_PREFIX) &&
                    guidelineUrl.length > HTTPS_PREFIX.length &&
                    guidelineUrl.none { it.isWhitespace() }
            ) {
                "Invalid guidelineUrl for issue '$name': '$guidelineUrl' must be a valid " +
                    "https:// URL without whitespace"
            }
        }
        if (docUrl != null) {
            val validHttp = docUrl.startsWith(HTTP_PREFIX) && docUrl.length > HTTP_PREFIX.length
            val validHttps = docUrl.startsWith(HTTPS_PREFIX) && docUrl.length > HTTPS_PREFIX.length
            require((validHttp || validHttps) && docUrl.none { it.isWhitespace() }) {
                "Invalid docUrl for issue '$name': '$docUrl' must be a valid " +
                    "http:// or https:// URL without whitespace"
            }
        }
    }

    /** Returns a [Builder] pre-populated with this issue's properties. */
    fun toBuilder(): Builder =
        Builder(name, defaultSeverity, summary)
            .setCategory(category)
            .setGuidelineUrl(guidelineUrl)
            .setDocUrl(docUrl)
            .setSuppression(suppression)

    override fun equals(other: Any?): Boolean =
        this === other ||
            (other is ApiIssue &&
                name == other.name &&
                defaultSeverity == other.defaultSeverity &&
                category == other.category &&
                summary == other.summary &&
                guidelineUrl == other.guidelineUrl &&
                docUrl == other.docUrl &&
                suppression == other.suppression)

    override fun hashCode(): Int =
        Objects.hash(name, defaultSeverity, category, summary, guidelineUrl, docUrl, suppression)

    override fun toString(): String =
        "ApiIssue(name=$name, defaultSeverity=$defaultSeverity, category=$category, " +
            "summary=$summary, guidelineUrl=$guidelineUrl, docUrl=$docUrl, " +
            "suppression=$suppression)"

    /** Mutable builder for constructing [ApiIssue] instances from Java or Kotlin. */
    class Builder
    internal constructor(
        private val name: String,
        private var defaultSeverity: ApiSeverity,
        private var summary: String,
    ) {
        private var category: ApiIssueCategory = ApiIssueCategory.UNKNOWN
        private var guidelineUrl: String? = null
        private var docUrl: String? = null
        private var suppression: ApiSuppressionMode = ApiSuppressionMode.STANDARD

        /** Sets the concrete default [ApiSeverity] for this issue. */
        fun setDefaultSeverity(defaultSeverity: ApiSeverity): Builder = apply {
            this.defaultSeverity = defaultSeverity
        }

        /** Sets the routing [ApiIssueCategory] (default: [ApiIssueCategory.UNKNOWN]). */
        fun setCategory(category: ApiIssueCategory): Builder = apply { this.category = category }

        /**
         * Sets the required single-line summary sentence (must start with an uppercase letter or
         * ``'`'`` and must not end with a period).
         */
        fun setSummary(summary: String): Builder = apply { this.summary = summary }

        /** Sets the optional `https://` API guideline URL for this issue (default: `null`). */
        fun setGuidelineUrl(guidelineUrl: String?): Builder = apply {
            this.guidelineUrl = guidelineUrl
        }

        /**
         * Sets the optional `http://` or `https://` issue documentation URL for this issue
         * (default: `null`).
         */
        fun setDocUrl(docUrl: String?): Builder = apply { this.docUrl = docUrl }

        /**
         * Sets how callers can suppress occurrences of this issue (default:
         * [ApiSuppressionMode.STANDARD]).
         */
        fun setSuppression(suppression: ApiSuppressionMode): Builder = apply {
            this.suppression = suppression
        }

        /**
         * Validates all configured properties and builds an immutable [ApiIssue].
         *
         * @throws IllegalArgumentException if any invariant (name format, summary format, or URL
         *   syntax) is violated.
         */
        fun build(): ApiIssue =
            ApiIssue(
                name = name,
                defaultSeverity = defaultSeverity,
                category = category,
                summary = summary,
                guidelineUrl = guidelineUrl,
                docUrl = docUrl,
                suppression = suppression,
            )
    }

    companion object {
        private const val HTTP_PREFIX = "http://"
        private const val HTTPS_PREFIX = "https://"

        /**
         * Pattern that every [ApiIssue.name] must match, kept aligned with Metalava's internal
         * `ISSUE_NAME_REGEX` and XML `IssueNameType`.
         */
        private val ISSUE_NAME_REGEX = Regex("([A-Z][a-z0-9]*)+")

        /**
         * Creates a new [Builder] for an [ApiIssue] with the given PascalCase [name], concrete
         * [defaultSeverity], and required single-line [summary].
         */
        @JvmStatic
        fun builder(name: String, defaultSeverity: ApiSeverity, summary: String): Builder =
            Builder(name, defaultSeverity, summary)
    }
}
