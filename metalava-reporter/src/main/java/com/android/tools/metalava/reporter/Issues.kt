/*
 * Copyright (C) 2023 The Android Open Source Project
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

import java.util.Collections
import java.util.IdentityHashMap

object Issues : IssueSet() {
    /** A list of all the issues registered in [IssueRegistry.default], sorted by name. */
    val all: List<Issue>
        get() = IssueRegistry.default.all

    /** Reported when an I/O error occurs while reading or writing files. */
    val IO_ERROR by
        issue(
            Severity.ERROR,
            summary = "An I/O error occurred while reading or writing files",
            suppression = SuppressionMode.BASELINE_AND_CLI,
        )

    /** Returns the [Issue] registered under [id] in [IssueRegistry.default], or `null`. */
    fun findIssueById(id: String?): Issue? = IssueRegistry.default.findIssueById(id)

    /** Returns the [Category] matching [id] in [IssueRegistry.default], or throws. */
    fun findCategoryById(id: String?): Category = IssueRegistry.default.findCategoryById(id)

    /** Returns all issues in [category] or its subcategories from [IssueRegistry.default]. */
    fun findIssuesByCategory(category: Category?): List<Issue> =
        IssueRegistry.default.findIssuesByCategory(category)

    /**
     * A diagnostic issue definition with a unique PascalCase [name], [defaultLevel], [category],
     * required one-line [summary], and optional documentation metadata ([guidelineUrl],
     * [suppression]).
     */
    class Issue
    internal constructor(
        /** The PascalCase name of this issue (matching [ISSUE_NAME_REGEX]). */
        val name: String,
        /**
         * The default [Severity] of this issue, or [Severity.INHERIT] when inheriting from
         * [parent].
         */
        val defaultLevel: Severity,
        /**
         * When [defaultLevel] is [Severity.INHERIT], this is the parent from which the issue will
         * inherit its level; otherwise `null`.
         */
        val parent: Issue?,
        /** Applicable category */
        val category: Category,
        /**
         * Single-line sentence (plain text with optional inline code spans) summarizing when this
         * issue is reported.
         */
        val summary: String,
        /** Optional `https://` URL pointing to authoritative API guidelines for this issue. */
        val guidelineUrl: String? = null,
        /** How this issue can be suppressed by callers. */
        val suppression: SuppressionMode = SuppressionMode.STANDARD,
    ) {
        init {
            require(ISSUE_NAME_REGEX.matches(name)) {
                "Invalid issue name '$name': must match ${ISSUE_NAME_REGEX.pattern}"
            }
            require(category != Category.COMPATIBILITY) {
                "Issues should use a sub-category of compatibility"
            }
            require((defaultLevel == Severity.INHERIT) == (parent != null)) {
                if (defaultLevel == Severity.INHERIT) {
                    "Issue '$name' with Severity.INHERIT must specify a parent issue"
                } else {
                    "Issue '$name' with parent '${parent?.name}' must use Severity.INHERIT, " +
                        "was $defaultLevel"
                }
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
                    guidelineUrl.startsWith("https://") &&
                        guidelineUrl.length > "https://".length &&
                        guidelineUrl.none { it.isWhitespace() }
                ) {
                    "Invalid guidelineUrl for issue '$name': '$guidelineUrl' must be a valid " +
                        "https:// URL without whitespace"
                }
            }
        }

        /**
         * Resolves the concrete default [Severity] for this issue, following [parent] links
         * whenever [defaultLevel] is [Severity.INHERIT].
         *
         * @throws IllegalStateException if the parent chain cycles or ends without a concrete
         *   severity.
         */
        fun concreteDefaultLevel(): Severity {
            if (defaultLevel != Severity.INHERIT) {
                return defaultLevel
            }
            val visited = Collections.newSetFromMap(IdentityHashMap<Issue, Boolean>())
            var current: Issue? = this
            while (current != null) {
                if (!visited.add(current)) {
                    error(
                        "Cyclic parent chain while resolving concrete default severity for '$name'"
                    )
                }
                if (current.defaultLevel != Severity.INHERIT) {
                    return current.defaultLevel
                }
                current = current.parent
            }
            error("Issue '$name' has Severity.INHERIT without a concrete ancestor")
        }

        override fun toString(): String {
            return "Issue $name"
        }
    }

    enum class Category(val description: String, val parent: Category? = null) {
        DOCUMENTATION("Documentation"),
        API_LINT("API Lint"),
        UNKNOWN("Default"),

        /**
         * The compatibility issue is a parent for more specific types of compatibility. Each
         * compatibility issue should use a specific subcategory (enforced by the [Issue]
         * constructor).
         */
        COMPATIBILITY("Compatibility"),
        BINARY_COMPATIBILITY_ONLY("Binary Compatibility Breaking", COMPATIBILITY),
        SOURCE_COMPATIBILITY_ONLY("Source Compatibility Breaking", COMPATIBILITY),
        BINARY_AND_SOURCE_COMPATIBILITY("Binary and Source Compatibility Breaking", COMPATIBILITY),
        OTHER_COMPATIBILITY("Other Compatibility", COMPATIBILITY);

        /** Identifier for use in command-line arguments and reporting. */
        val id: String = enumConstantToCamelCase(name)

        /**
         * Returns whether this category matches [otherCategory], or if a sub category of
         * [otherCategory].
         */
        internal fun isSameOrSubCategory(otherCategory: Category): Boolean {
            return this == otherCategory || parent?.isSameOrSubCategory(otherCategory) == true
        }
    }
}
