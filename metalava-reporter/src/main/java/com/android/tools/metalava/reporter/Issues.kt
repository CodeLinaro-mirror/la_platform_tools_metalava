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

object Issues : IssueSet() {
    /** A list of all the issues registered in [IssueRegistry.default], sorted by name. */
    val all: List<Issue>
        get() = IssueRegistry.default.all

    val PARSE_ERROR by issue(Severity.ERROR)

    // Issues in javadoc generation
    val HIDDEN_SUPERCLASS by issue(Severity.WARNING, Category.DOCUMENTATION)
    val DEPRECATED by issue(Severity.HIDDEN, Category.DOCUMENTATION)
    val IO_ERROR by issue(Severity.ERROR)
    val PRIVATE_SUPERCLASS by issue(Severity.WARNING, Category.DOCUMENTATION)
    val NULLABLE by issue(Severity.HIDDEN, Category.DOCUMENTATION)
    val INT_DEF by issue(Severity.HIDDEN, Category.DOCUMENTATION)
    val REQUIRES_PERMISSION by issue(Severity.ERROR, Category.DOCUMENTATION)
    val REQUIRES_SYSTEM_PERMISSION by issue(Severity.HIDDEN, Category.DOCUMENTATION)
    val BROADCAST_BEHAVIOR by issue(Severity.ERROR, Category.DOCUMENTATION)
    val SDK_CONSTANT by issue(Severity.ERROR, Category.DOCUMENTATION)
    val TODO by issue(Severity.ERROR, Category.DOCUMENTATION)
    val INVALID_PARAM_OR_RETURN by issue(Severity.HIDDEN, Category.UNKNOWN)
    val DOC_PLUGIN_ERROR by issue(Severity.ERROR, Category.DOCUMENTATION)
    val DOC_PLUGIN_WARNING by issue(Severity.WARNING, Category.DOCUMENTATION)

    // Metalava warnings (not from doclava)

    val INVALID_FEATURE_ENFORCEMENT by issue(Severity.ERROR, Category.DOCUMENTATION)

    val MISSING_PERMISSION by issue(Severity.ERROR, Category.DOCUMENTATION)
    val MULTIPLE_THREAD_ANNOTATIONS by issue(Severity.ERROR, Category.DOCUMENTATION)
    val ANNOTATION_EXTRACTION by issue(Severity.ERROR)
    val SUPERFLUOUS_PREFIX by issue(Severity.WARNING)
    val HIDDEN_TYPEDEF_CONSTANT by issue(Severity.ERROR)
    val INTERNAL_ERROR by issue(Severity.ERROR)

    val MISSING_ANNOTATIONS_XML_ITEM by issue(Severity.HIDDEN, Category.API_LINT)
    val UNMATCHED_MERGE_ANNOTATION by issue(Severity.ERROR, Category.API_LINT)
    val INCONSISTENT_MERGE_ANNOTATION by issue(Severity.WARNING_ERROR_WHEN_NEW, Category.API_LINT)

    // The plan is for this to be set as an error once (1) existing code is marked as @deprecated
    // and (2) the principle is adopted by the API council
    val REFERENCES_DEPRECATED by issue(Severity.HIDDEN, Category.API_LINT)

    val INVALID_NULLABILITY_ANNOTATION by issue(Severity.ERROR)
    val REFERENCES_HIDDEN by issue(Severity.ERROR, Category.API_LINT)
    val INVALID_NULLABILITY_ANNOTATION_WARNING by issue(Severity.WARNING)
    // The plan is for this to be set as an error once (1) existing code is marked as @deprecated
    // and (2) the principle is adopted by the API council
    val EXTENDS_DEPRECATED by issue(Severity.HIDDEN, Category.API_LINT)
    val FORBIDDEN_TAG by issue(Severity.ERROR, Category.DOCUMENTATION)
    val MISSING_COLUMN by issue(Severity.WARNING, Category.DOCUMENTATION)
    val HIDDEN_ABSTRACT_METHOD by issue(Severity.ERROR, Category.API_LINT)
    val HIDDEN_ABSTRACT_METHOD_IN_INTERFACE by issue(Severity.HIDDEN, Category.API_LINT)

    val MULTIPLE_FLAGGING by issue(Severity.ERROR, Category.API_LINT)
    val CONDITIONAL_REQUIRES_PERMISSION_NOT_EXPLAINED by issue(Severity.HIDDEN, Category.API_LINT)
    val MISSING_ENVIRONMENTS_VALUE by issue(Severity.ERROR, Category.API_LINT)
    val INHERIT_CHANGES_SIGNATURE by issue(Severity.WARNING_ERROR_WHEN_NEW)

    /**
     * Reported when an API element was added in an older SDK extension version but is missing from
     * the latest SDK extension version and all platform SDK versions.
     */
    val INCONSISTENT_API_HISTORY by issue(Severity.ERROR)

    /** Returns the [Issue] registered under [id] in [IssueRegistry.default], or `null`. */
    fun findIssueById(id: String?): Issue? = IssueRegistry.default.findIssueById(id)

    /** Returns the [Category] matching [id] in [IssueRegistry.default], or throws. */
    fun findCategoryById(id: String?): Category = IssueRegistry.default.findCategoryById(id)

    /** Returns all issues in [category] or its subcategories from [IssueRegistry.default]. */
    fun findIssuesByCategory(category: Category?): List<Issue> =
        IssueRegistry.default.findIssuesByCategory(category)

    /**
     * A diagnostic issue definition with a unique PascalCase [name], [defaultLevel], and
     * [category].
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
