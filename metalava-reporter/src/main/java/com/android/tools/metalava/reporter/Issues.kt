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

import java.util.Locale
import kotlin.properties.ReadOnlyProperty
import kotlin.reflect.KProperty

object Issues {
    private val allIssues: MutableList<Issue> = ArrayList(300)

    /** A list of all the issues. */
    val all: List<Issue> by this::allIssues

    private val nameToIssue: MutableMap<String, Issue> = HashMap(300)

    val PARSE_ERROR by issue(Severity.ERROR)
    val DUPLICATE_SOURCE_CLASS by issue(Severity.WARNING)

    // Signature file parsing
    val SIGNATURE_FILE_ERROR by issue(Severity.ERROR)

    // Type item parsing
    val TYPE_PARSE_ERROR by issue(Severity.ERROR)
    // TODO(b/394789173): Hide until AndroidX has disabled it.
    val UNQUALIFIED_TYPE_ERROR by issue(Severity.HIDDEN)

    // Compatibility issues
    // This refers to adding usage of an `--api-compat-annotation` (not adding a definition)
    val ADDED_ANNOTATION by issue(Severity.ERROR, Category.OTHER_COMPATIBILITY)
    val ADDED_PACKAGE by issue(Severity.HIDDEN, Category.OTHER_COMPATIBILITY)
    val ADDED_CLASS by issue(Severity.HIDDEN, Category.OTHER_COMPATIBILITY)
    // Adding an abstract method is breaking, but that is a separate issue.
    val ADDED_METHOD by issue(Severity.HIDDEN, Category.OTHER_COMPATIBILITY)
    // Note that this may be breaking if the class/interface can be implemented, but the reporter
    // doesn't distinguish those cases.
    val ADDED_FIELD by issue(Severity.HIDDEN, Category.OTHER_COMPATIBILITY)
    val ADDED_INTERFACE by issue(Severity.HIDDEN, Category.OTHER_COMPATIBILITY)
    val ADDED_PROPERTY by issue(Severity.HIDDEN, Category.OTHER_COMPATIBILITY)
    // This refers to removing usage of an `--api-compat-annotation` (not removing a definition)
    val REMOVED_ANNOTATION by issue(Severity.ERROR, Category.OTHER_COMPATIBILITY)
    val REMOVED_PACKAGE by issue(Severity.ERROR, Category.BINARY_AND_SOURCE_COMPATIBILITY)
    val REMOVED_CLASS by issue(Severity.ERROR, Category.BINARY_AND_SOURCE_COMPATIBILITY)
    val REMOVED_METHOD by issue(Severity.ERROR, Category.BINARY_AND_SOURCE_COMPATIBILITY)
    val REMOVED_FIELD by issue(Severity.ERROR, Category.BINARY_AND_SOURCE_COMPATIBILITY)
    val REMOVED_INTERFACE by issue(Severity.ERROR, Category.BINARY_AND_SOURCE_COMPATIBILITY)
    val REMOVED_TYPE_ALIAS by issue(Severity.ERROR, Category.SOURCE_COMPATIBILITY_ONLY)
    val REMOVED_PROPERTY by issue(Severity.ERROR, Category.SOURCE_COMPATIBILITY_ONLY)
    val CHANGED_STATIC by issue(Severity.ERROR, Category.BINARY_AND_SOURCE_COMPATIBILITY)
    val ADDED_FINAL by issue(Severity.ERROR, Category.BINARY_AND_SOURCE_COMPATIBILITY)
    val CHANGED_VOLATILE by issue(Severity.ERROR, Category.OTHER_COMPATIBILITY)
    // There are some type changes that would be source compatible but not binary compatible, but
    // treat all changes as both to be safe.
    val CHANGED_TYPE by issue(Severity.ERROR, Category.BINARY_AND_SOURCE_COMPATIBILITY)
    val CHANGED_VALUE by issue(Severity.ERROR, Category.BINARY_COMPATIBILITY_ONLY)
    val CHANGED_SUPERCLASS by issue(Severity.ERROR, Category.BINARY_AND_SOURCE_COMPATIBILITY)
    val CHANGED_SCOPE by issue(Severity.ERROR, Category.BINARY_AND_SOURCE_COMPATIBILITY)
    val CHANGED_ABSTRACT by issue(Severity.ERROR, Category.BINARY_AND_SOURCE_COMPATIBILITY)
    val CHANGED_ABSTRACT_TO_CONCRETE by issue(Severity.HIDDEN, Category.OTHER_COMPATIBILITY)
    val CHANGED_DEFAULT by issue(Severity.ERROR, Category.BINARY_AND_SOURCE_COMPATIBILITY)
    val CHANGED_THROWS by issue(Severity.ERROR, Category.SOURCE_COMPATIBILITY_ONLY)
    val CHANGED_NATIVE by issue(Severity.HIDDEN, Category.OTHER_COMPATIBILITY)
    val CHANGED_CLASS by issue(Severity.ERROR, Category.BINARY_AND_SOURCE_COMPATIBILITY)
    val CHANGED_DEPRECATED by issue(Severity.HIDDEN, Category.SOURCE_COMPATIBILITY_ONLY)
    val CHANGED_ANNOTATION_RETENTION by issue(Severity.ERROR, Category.OTHER_COMPATIBILITY)
    // Changing the `@SdkExtensionApi` floor does not break binary or source compatibility but does
    // change the SDK extensions in which the API is reported as being available.
    val CHANGED_SDK_EXTENSION_API by issue(Severity.WARNING, Category.OTHER_COMPATIBILITY)
    val ADDED_FINAL_UNINSTANTIABLE by issue(Severity.HIDDEN, Category.OTHER_COMPATIBILITY)
    val REMOVED_FINAL by issue(Severity.ERROR, Category.BINARY_COMPATIBILITY_ONLY)
    val REMOVED_FINAL_STRICT by issue(Severity.ERROR, Category.OTHER_COMPATIBILITY)
    val REMOVED_DEPRECATED_CLASS by issue(REMOVED_CLASS, Category.BINARY_AND_SOURCE_COMPATIBILITY)
    val REMOVED_DEPRECATED_METHOD by issue(REMOVED_METHOD, Category.BINARY_AND_SOURCE_COMPATIBILITY)
    val REMOVED_DEPRECATED_FIELD by issue(REMOVED_FIELD, Category.BINARY_AND_SOURCE_COMPATIBILITY)
    val ADDED_ABSTRACT_METHOD by issue(Severity.ERROR, Category.BINARY_AND_SOURCE_COMPATIBILITY)
    val ADDED_ABSTRACT_PROPERTY by issue(Severity.ERROR, Category.SOURCE_COMPATIBILITY_ONLY)
    val ADDED_REIFIED by issue(Severity.ERROR, Category.BINARY_COMPATIBILITY_ONLY)
    val REMOVED_JVM_DEFAULT_WITH_COMPATIBILITY by
        issue(Severity.ERROR, Category.BINARY_COMPATIBILITY_ONLY)
    val REMOVED_FROM_BYTECODE by issue(Severity.ERROR, Category.BINARY_COMPATIBILITY_ONLY)
    val REMOVED_FROM_JAVA by issue(Severity.ERROR, Category.SOURCE_COMPATIBILITY_ONLY)
    val REMOVED_FROM_KOTLIN by issue(Severity.ERROR, Category.SOURCE_COMPATIBILITY_ONLY)

    // Multiplatform-specific compatibility issues
    val REMOVED_SOURCE_SET by issue(Severity.ERROR, Category.SOURCE_COMPATIBILITY_ONLY)
    val ADDED_SOURCE_SET by issue(Severity.INFO, Category.SOURCE_COMPATIBILITY_ONLY)

    // Issues in javadoc generation
    val INVALID_JAVADOC by issue(Severity.WARNING_ERROR_WHEN_NEW, Category.DOCUMENTATION)
    val INVALID_IF_TAG by issue(Severity.ERROR, Category.DOCUMENTATION)
    val INVALID_JAVADOC_EXPR by issue(Severity.ERROR, Category.DOCUMENTATION)
    val MALFORMED_DOC_REFERENCE by issue(Severity.WARNING_ERROR_WHEN_NEW, Category.DOCUMENTATION)
    val INVALID_BLOCK_TAG_USE by issue(Severity.ERROR, Category.DOCUMENTATION)
    val INVALID_TAG_FORM by issue(Severity.WARNING_ERROR_WHEN_NEW, Category.DOCUMENTATION)
    val UNCLOSED_INLINE_TAG by issue(Severity.ERROR, Category.DOCUMENTATION)
    val UNRESOLVED_LINK by issue(Severity.WARNING_ERROR_WHEN_NEW, Category.DOCUMENTATION)

    // Reported when documentation on a documented API item references a hidden, removed, or
    // otherwise inaccessible item.
    val HIDDEN_DOC_REFERENCE by issue(Severity.WARNING_ERROR_WHEN_NEW, Category.DOCUMENTATION)

    val INVALID_DOC_THROWS_TYPE by issue(Severity.ERROR, Category.DOCUMENTATION)
    val HIDDEN_SUPERCLASS by issue(Severity.WARNING, Category.DOCUMENTATION)
    val DEPRECATED by issue(Severity.HIDDEN, Category.DOCUMENTATION)
    val DEPRECATION_MISMATCH by issue(Severity.ERROR, Category.DOCUMENTATION)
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
    val HIDING_RECORD_COMPONENT by issue(Severity.ERROR, Category.API_LINT)
    val ARRAY_RECORD_COMPONENT by issue(Severity.ERROR, Category.API_LINT)
    val ADDED_RECORD_COMPONENT by issue(Severity.ERROR, Category.BINARY_AND_SOURCE_COMPATIBILITY)
    val REMOVED_RECORD_COMPONENT by issue(Severity.ERROR, Category.BINARY_AND_SOURCE_COMPATIBILITY)
    val CHANGED_RECORD_COMPONENT by issue(Severity.ERROR, Category.BINARY_AND_SOURCE_COMPATIBILITY)

    // Sealed related issues (in alphabetical order).
    val ADDED_SEALED by issue(Severity.ERROR, Category.SOURCE_COMPATIBILITY_ONLY)
    val ADDED_SUBCLASS_TO_SEALED_CLASS by issue(Severity.ERROR, Category.SOURCE_COMPATIBILITY_ONLY)
    val CONCRETE_SEALED_CLASS by issue(Severity.WARNING, Category.API_LINT)
    val EXHAUSTIVE_SEALED_CLASS by issue(Severity.WARNING, Category.API_LINT)
    val SEALED_CLASS_EXHAUSTIVITY_CHANGED by
        issue(Severity.ERROR, Category.SOURCE_COMPATIBILITY_ONLY)

    // Metalava warnings (not from doclava)
    val INVALID_ANNOTATION_BINDING by issue(Severity.ERROR, Category.API_LINT)
    val MISSING_REQUIRED_ATTRIBUTE by issue(Severity.ERROR, Category.API_LINT)

    val INVALID_FEATURE_ENFORCEMENT by issue(Severity.ERROR, Category.DOCUMENTATION)

    val MISSING_PERMISSION by issue(Severity.ERROR, Category.DOCUMENTATION)
    val MULTIPLE_THREAD_ANNOTATIONS by issue(Severity.ERROR, Category.DOCUMENTATION)
    val INVALID_NULL_CONVERSION by issue(Severity.ERROR, Category.SOURCE_COMPATIBILITY_ONLY)
    val PARAMETER_NAME_CHANGE by issue(Severity.ERROR, Category.SOURCE_COMPATIBILITY_ONLY)
    val PARAMETER_KIND_CHANGE by issue(Severity.ERROR, Category.SOURCE_COMPATIBILITY_ONLY)
    val OPERATOR_REMOVAL by issue(Severity.ERROR, Category.SOURCE_COMPATIBILITY_ONLY)
    val INFIX_REMOVAL by issue(Severity.ERROR, Category.SOURCE_COMPATIBILITY_ONLY)
    val VARARG_REMOVAL by issue(Severity.ERROR, Category.BINARY_AND_SOURCE_COMPATIBILITY)
    val FUN_REMOVAL by issue(Severity.ERROR, Category.SOURCE_COMPATIBILITY_ONLY)
    // Removing an API from the checked surface isn't itself breaking, but it could allow both
    // binary and source breaking changes to be made to the API in the future.
    val BECAME_UNCHECKED by issue(Severity.ERROR, Category.OTHER_COMPATIBILITY)
    val ANNOTATION_EXTRACTION by issue(Severity.ERROR)
    val SUPERFLUOUS_PREFIX by issue(Severity.WARNING)
    val HIDDEN_TYPEDEF_CONSTANT by issue(Severity.ERROR)
    val INTERNAL_ERROR by issue(Severity.ERROR)
    val BOTH_PACKAGE_INFO_AND_HTML by issue(Severity.WARNING, Category.DOCUMENTATION)
    val INVALID_SOURCES by issue(Severity.ERROR, Category.UNKNOWN)

    val MISSING_ANNOTATIONS_XML_ITEM by issue(Severity.HIDDEN, Category.API_LINT)
    val UNMATCHED_MERGE_ANNOTATION by issue(Severity.ERROR, Category.API_LINT)
    val INCONSISTENT_MERGE_ANNOTATION by issue(Severity.WARNING_ERROR_WHEN_NEW, Category.API_LINT)

    // The plan is for this to be set as an error once (1) existing code is marked as @deprecated
    // and (2) the principle is adopted by the API council
    val REFERENCES_DEPRECATED by issue(Severity.HIDDEN, Category.API_LINT)

    val UNHIDDEN_SYSTEM_API by issue(Severity.ERROR, Category.API_LINT)
    val HIDDEN_SHOW_ANNOTATION by issue(Severity.WARNING_ERROR_WHEN_NEW, Category.API_LINT)
    val OVERLAPPING_API_SURFACES by issue(Severity.WARNING_ERROR_WHEN_NEW, Category.API_LINT)
    val HIDING_API_METHOD_OVERRIDE by issue(Severity.HIDDEN, Category.API_LINT)
    val HIDING_API_METHOD_OVERRIDE_CLASSPATH by issue(Severity.HIDDEN, Category.API_LINT)

    // Reported when using @hide doc tag. It is UNKNOWN because it does not fit into any other
    // category. There is an argument that it should be DOCUMENTATION but that causes issues
    // downstream as it treats all documentation issues as errors and just because it is the
    // Javadoc does not mean it is an issue with the documentation.
    val DEPRECATED_SURFACE_DOC_TAG by issue(Severity.HIDDEN, Category.UNKNOWN)

    // Reported when using unsupported doc tags like @doconly.
    val UNSUPPORTED_DOC_TAG by issue(Severity.ERROR, Category.DOCUMENTATION)

    val SHOWING_MEMBER_IN_HIDDEN_CLASS by issue(Severity.ERROR, Category.API_LINT)
    val INVALID_NULLABILITY_ANNOTATION by issue(Severity.ERROR)
    val REFERENCES_HIDDEN by issue(Severity.ERROR, Category.API_LINT)
    val IGNORING_SYMLINK by issue(Severity.INFO)
    val INVALID_NULLABILITY_ANNOTATION_WARNING by issue(Severity.WARNING)
    // The plan is for this to be set as an error once (1) existing code is marked as @deprecated
    // and (2) the principle is adopted by the API council
    val EXTENDS_DEPRECATED by issue(Severity.HIDDEN, Category.API_LINT)
    val FORBIDDEN_TAG by issue(Severity.ERROR, Category.DOCUMENTATION)
    val MISSING_COLUMN by issue(Severity.WARNING, Category.DOCUMENTATION)
    val INVALID_SYNTAX by issue(Severity.ERROR)
    val INVALID_PACKAGE by issue(Severity.ERROR)
    val UNRESOLVED_IMPORT by issue(Severity.INFO)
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
    val DEFAULT_VALUE_CHANGE by issue(Severity.ERROR, Category.SOURCE_COMPATIBILITY_ONLY)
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
    val INVALID_FLAG_NESTING by issue(Severity.ERROR, Category.API_LINT)
    val INVALID_SDK_EXTENSION_API by issue(Severity.ERROR, Category.API_LINT)

    val NO_PREVIOUSLY_RELEASED_API by issue(Severity.ERROR, Category.API_LINT)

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

    fun findIssueById(id: String?): Issue? {
        return nameToIssue[id]
    }

    fun findCategoryById(id: String?): Category =
        Category.entries.find { it.id == id }
            ?: error(
                "Unknown category: '$id', expected one of ${Category.entries.joinToString { it.id }}"
            )

    fun findIssuesByCategory(category: Category?): List<Issue> =
        if (category == null) {
            emptyList()
        } else {
            allIssues.filter { it.category.isSameOrSubCategory(category) }
        }

    /**
     * Declares an [Issue] with an explicit [defaultLevel] and [category] (must not be
     * [Category.COMPATIBILITY]).
     */
    private fun issue(
        defaultLevel: Severity,
        category: Category = Category.UNKNOWN,
    ) = Issue(defaultLevel, category)

    /**
     * Declares an [Issue] in [category] whose default severity is [Severity.INHERIT], inheriting
     * its effective default severity from [parent].
     */
    private fun issue(
        parent: Issue,
        category: Category,
    ) = Issue(parent, category)

    class Issue
    private constructor(
        val defaultLevel: Severity,
        /**
         * When `level` is set to [Severity.INHERIT], this is the parent from which the issue will
         * inherit its level.
         */
        val parent: Issue?,
        /** Applicable category */
        val category: Category,
    ) : ReadOnlyProperty<Issues, Issue> {
        init {
            if (category == Category.COMPATIBILITY) {
                error("Issues should use a sub-category of compatibility")
            }
        }

        /** The name of this issue */
        lateinit var name: String
            internal set

        internal constructor(
            defaultLevel: Severity,
            category: Category = Category.UNKNOWN
        ) : this(defaultLevel, null, category)

        internal constructor(
            parent: Issue,
            category: Category
        ) : this(Severity.INHERIT, parent, category)

        /**
         * Called to get the value of the delegating property; as this is the value just return it.
         */
        override fun getValue(thisRef: Issues, property: KProperty<*>): Issue {
            return this
        }

        /**
         * Called once on creation to retrieve the property delegate.
         *
         * Initializes the name and adds a mapping from the name to this and then just returns this
         * as the delegate.
         */
        operator fun provideDelegate(thisRef: Issues, property: KProperty<*>): Issue {
            // Initialize issue names based on the property names.
            name = enumConstantToCamelCase(property.name)
            nameToIssue[name] = this
            return this
        }

        override fun toString(): String {
            return "Issue $name"
        }

        init {
            allIssues.add(this)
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

    init {
        // Make sure that every Issue was created as a property delegate using `by` and not just
        // assigned to the field using `=`.
        for (issue in allIssues) {
            check(issue.name != "")
        }
    }
}

/**
 * Convert enum constant name to camel case starting with an upper case letter.
 *
 * e.g. `ALPHA_BETA` becomes `AlphaBeta`.
 */
private fun enumConstantToCamelCase(name: String): String {
    return name
        .splitToSequence("_")
        .map { "${it[0]}${it.substring(1).lowercase(Locale.US)}" }
        .joinToString("")
}
