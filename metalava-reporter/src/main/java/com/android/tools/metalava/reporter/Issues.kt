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

    // Record related issues
    val USING_JAVA_LANG_RECORD by issue(Severity.ERROR, Category.API_LINT)
    val ARRAY_RECORD_COMPONENT by issue(Severity.ERROR, Category.API_LINT)

    // Sealed related issues (in alphabetical order).
    val CONCRETE_SEALED_CLASS by issue(Severity.WARNING, Category.API_LINT)
    val EXHAUSTIVE_SEALED_CLASS by issue(Severity.WARNING, Category.API_LINT)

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

    // API lint
    val START_WITH_LOWER by issue(Severity.ERROR, Category.API_LINT)
    val START_WITH_UPPER by issue(Severity.ERROR, Category.API_LINT)
    val ALL_UPPER by issue(Severity.ERROR, Category.API_LINT)
    val ACRONYM_NAME by issue(Severity.WARNING, Category.API_LINT)
    val ENUM by issue(Severity.ERROR, Category.API_LINT)
    val ENDS_WITH_IMPL by issue(Severity.ERROR, Category.API_LINT)
    val MIN_MAX_CONSTANT by issue(Severity.WARNING, Category.API_LINT)
    val COMPILE_TIME_CONSTANT by issue(Severity.ERROR, Category.API_LINT)
    val SINGULAR_CALLBACK by issue(Severity.ERROR, Category.API_LINT)
    val CALLBACK_NAME by issue(Severity.WARNING, Category.API_LINT)
    val TYPE_PARAMETER_NAME by issue(Severity.WARNING_ERROR_WHEN_NEW, Category.API_LINT)
    // Obsolete per https://s.android.com/api-guidelines.
    val CALLBACK_INTERFACE by issue(Severity.HIDDEN, Category.API_LINT)
    val CALLBACK_METHOD_NAME by issue(Severity.ERROR, Category.API_LINT)
    val LISTENER_INTERFACE by issue(Severity.ERROR, Category.API_LINT)
    val SINGLE_METHOD_INTERFACE by issue(Severity.ERROR, Category.API_LINT)
    val INTENT_NAME by issue(Severity.ERROR, Category.API_LINT)
    val ACTION_VALUE by issue(Severity.ERROR, Category.API_LINT)
    val EQUALS_AND_HASH_CODE by issue(Severity.ERROR, Category.API_LINT)
    val PARCEL_CREATOR by issue(Severity.ERROR, Category.API_LINT)
    val PARCEL_NOT_FINAL by issue(Severity.ERROR, Category.API_LINT)
    val PARCEL_CONSTRUCTOR by issue(Severity.ERROR, Category.API_LINT)
    val PROTECTED_MEMBER by issue(Severity.ERROR, Category.API_LINT)
    val PAIRED_REGISTRATION by issue(Severity.ERROR, Category.API_LINT)
    val VISIBLY_SYNCHRONIZED by issue(Severity.ERROR, Category.API_LINT)
    val INTENT_BUILDER_NAME by issue(Severity.WARNING, Category.API_LINT)
    val CONTEXT_NAME_SUFFIX by issue(Severity.ERROR, Category.API_LINT)
    val INTERFACE_CONSTANT by issue(Severity.ERROR, Category.API_LINT)
    val ON_NAME_EXPECTED by issue(Severity.WARNING, Category.API_LINT)
    val TOP_LEVEL_BUILDER by issue(Severity.WARNING, Category.API_LINT)
    val MISSING_BUILD_METHOD by issue(Severity.WARNING, Category.API_LINT)
    val BUILDER_SET_STYLE by issue(Severity.WARNING, Category.API_LINT)
    val EMPTY_BUILDER by issue(Severity.WARNING, Category.API_LINT)
    val SETTER_RETURNS_THIS by issue(Severity.WARNING, Category.API_LINT)
    val RAW_AIDL by issue(Severity.ERROR, Category.API_LINT)
    val INTERNAL_CLASSES by issue(Severity.ERROR, Category.API_LINT)
    val PACKAGE_LAYERING by issue(Severity.WARNING, Category.API_LINT)
    val GETTER_SETTER_NAMES by issue(Severity.ERROR, Category.API_LINT)
    val CONCRETE_COLLECTION by issue(Severity.ERROR, Category.API_LINT)
    val OVERLAPPING_CONSTANTS by issue(Severity.WARNING, Category.API_LINT)
    val GENERIC_EXCEPTION by issue(Severity.ERROR, Category.API_LINT)
    val RETHROW_REMOTE_EXCEPTION by issue(Severity.ERROR, Category.API_LINT)
    val MENTIONS_GOOGLE by issue(Severity.ERROR, Category.API_LINT)
    val HEAVY_BIT_SET by issue(Severity.ERROR, Category.API_LINT)
    val MANAGER_CONSTRUCTOR by issue(Severity.ERROR, Category.API_LINT)
    val MANAGER_LOOKUP by issue(Severity.ERROR, Category.API_LINT)
    val AUTO_BOXING by issue(Severity.ERROR, Category.API_LINT)
    val STATIC_UTILS by issue(Severity.ERROR, Category.API_LINT)
    val CONTEXT_FIRST by issue(Severity.ERROR, Category.API_LINT)
    val LISTENER_LAST by issue(Severity.WARNING, Category.API_LINT)
    val EXECUTOR_REGISTRATION by issue(Severity.WARNING, Category.API_LINT)
    val CONFIG_FIELD_NAME by issue(Severity.ERROR, Category.API_LINT)
    val RESOURCE_FIELD_NAME by issue(Severity.ERROR, Category.API_LINT)
    val RESOURCE_VALUE_FIELD_NAME by issue(Severity.ERROR, Category.API_LINT)
    val RESOURCE_STYLE_FIELD_NAME by issue(Severity.ERROR, Category.API_LINT)
    val STREAM_FILES by issue(Severity.WARNING, Category.API_LINT)
    val PARCELABLE_LIST by issue(Severity.WARNING, Category.API_LINT)
    val ABSTRACT_INNER by issue(Severity.WARNING, Category.API_LINT)
    val BANNED_THROW by issue(Severity.ERROR, Category.API_LINT)
    val EXTENDS_ERROR by issue(Severity.ERROR, Category.API_LINT)
    val EXCEPTION_NAME by issue(Severity.ERROR, Category.API_LINT)
    val METHOD_NAME_UNITS by issue(Severity.ERROR, Category.API_LINT)
    val FRACTION_FLOAT by issue(Severity.ERROR, Category.API_LINT)
    val PERCENTAGE_INT by issue(Severity.ERROR, Category.API_LINT)
    val NOT_CLOSEABLE by issue(Severity.WARNING, Category.API_LINT)
    val KOTLIN_OPERATOR by issue(Severity.INFO, Category.API_LINT)
    val ARRAY_RETURN by issue(Severity.WARNING, Category.API_LINT)
    val USER_HANDLE by issue(Severity.WARNING, Category.API_LINT)
    val USER_HANDLE_NAME by issue(Severity.WARNING, Category.API_LINT)
    val SERVICE_NAME by issue(Severity.ERROR, Category.API_LINT)
    val METHOD_NAME_TENSE by issue(Severity.WARNING, Category.API_LINT)
    val NO_CLONE by issue(Severity.ERROR, Category.API_LINT)
    val USE_ICU by issue(Severity.WARNING, Category.API_LINT)
    val USE_PARCEL_FILE_DESCRIPTOR by issue(Severity.ERROR, Category.API_LINT)
    val NO_BYTE_OR_SHORT by issue(Severity.WARNING, Category.API_LINT)
    val SINGLETON_CONSTRUCTOR by issue(Severity.ERROR, Category.API_LINT)
    val KOTLIN_KEYWORD by issue(Severity.ERROR, Category.API_LINT)
    val UNIQUE_KOTLIN_OPERATOR by issue(Severity.ERROR, Category.API_LINT)
    val SAM_SHOULD_BE_LAST by issue(Severity.WARNING, Category.API_LINT)
    val MISSING_JVMSTATIC by issue(Severity.WARNING, Category.API_LINT)
    val FORBIDDEN_SUPER_CLASS by issue(Severity.ERROR, Category.API_LINT)
    val MISSING_NULLABILITY by issue(Severity.ERROR, Category.API_LINT)
    // This issue must be manually enabled
    val MISSING_INNER_NULLABILITY by issue(Severity.HIDDEN, Category.API_LINT)
    val INVALID_NULLABILITY_OVERRIDE by issue(Severity.ERROR, Category.API_LINT)
    val MUTABLE_BARE_FIELD by issue(Severity.ERROR, Category.API_LINT)
    val INTERNAL_FIELD by issue(Severity.ERROR, Category.API_LINT)
    val PUBLIC_TYPEDEF by issue(Severity.ERROR, Category.API_LINT)
    val ANDROID_URI by issue(Severity.ERROR, Category.API_LINT)
    val BAD_FUTURE by issue(Severity.ERROR, Category.API_LINT)
    val STATIC_FINAL_BUILDER by issue(Severity.WARNING, Category.API_LINT)
    val GETTER_ON_BUILDER by issue(Severity.WARNING, Category.API_LINT)
    val MISSING_GETTER_MATCHING_BUILDER by issue(Severity.WARNING, Category.API_LINT)
    val OPTIONAL_BUILDER_CONSTRUCTOR_ARGUMENT by issue(Severity.WARNING, Category.API_LINT)
    val NO_SETTINGS_PROVIDER by issue(Severity.HIDDEN, Category.API_LINT)
    val NULLABLE_COLLECTION by issue(Severity.WARNING, Category.API_LINT)
    val NULLABLE_COLLECTION_ELEMENT by issue(Severity.WARNING, Category.API_LINT)
    val ASYNC_SUFFIX_FUTURE by issue(Severity.ERROR, Category.API_LINT)
    val GENERIC_CALLBACKS by issue(Severity.ERROR, Category.API_LINT)
    val KOTLIN_DEFAULT_PARAMETER_ORDER by issue(Severity.ERROR, Category.API_LINT)

    val UNFLAGGED_API by issue(Severity.HIDDEN, Category.API_LINT)
    val FLAGGED_API_LITERAL by issue(Severity.ERROR, Category.API_LINT)
    val UNEXPORTED_FLAGGED_API by issue(Severity.WARNING_ERROR_WHEN_NEW, Category.API_LINT)
    val MULTIPLE_FLAGGING by issue(Severity.ERROR, Category.API_LINT)
    val INVALID_SDK_EXTENSION_API by issue(Severity.ERROR, Category.API_LINT)

    val GETTER_SETTER_NULLABILITY by issue(Severity.WARNING_ERROR_WHEN_NEW, Category.API_LINT)
    val CONDITIONAL_REQUIRES_PERMISSION_NOT_EXPLAINED by issue(Severity.HIDDEN, Category.API_LINT)
    val VALUE_CLASS_DEFINITION by issue(Severity.ERROR, Category.API_LINT)
    val MISSING_ENVIRONMENTS_VALUE by issue(Severity.ERROR, Category.API_LINT)
    val INHERIT_CHANGES_SIGNATURE by issue(Severity.WARNING_ERROR_WHEN_NEW)

    /**
     * Reported when an API element was added in an older SDK extension version but is missing from
     * the latest SDK extension version and all platform SDK versions.
     */
    val INCONSISTENT_API_HISTORY by issue(Severity.ERROR)

    val DATA_CLASS_DEFINITION by issue(Severity.HIDDEN, Category.API_LINT)
    // TODO(b/165356974): set this to error once AndroidX selectively opts-in for projects that
    // target Java
    val FACADE_CLASS_JVM_NAME by issue(Severity.HIDDEN, Category.API_LINT)
    val VALUE_CLASS_USAGE_WITHOUT_JVM_NAME by issue(Severity.HIDDEN, Category.API_LINT)
    val VALUE_CLASS_USAGE_FROM_CONSTRUCTOR by issue(Severity.HIDDEN, Category.API_LINT)
    val TYPEALIAS_DEFINITION by issue(Severity.ERROR, Category.API_LINT)

    val KMP_DEPRECATION_MISMATCH by issue(Severity.ERROR, Category.API_LINT)
    val KMP_VISIBILITY_MISMATCH by issue(Severity.ERROR, Category.API_LINT)
    val KMP_MODIFIER_MISMATCH by issue(Severity.ERROR, Category.API_LINT)
    val KMP_HIDE_SHOW_ANNOTATION_MISMATCH by issue(Severity.ERROR, Category.API_LINT)
    val KMP_EXPERIMENTAL_MISMATCH by issue(Severity.ERROR, Category.API_LINT)
    val KMP_REIFIED_MISMATCH by issue(Severity.ERROR, Category.API_LINT)
    val KMP_SIGNATURE_CLASH by issue(Severity.ERROR, Category.API_LINT)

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
