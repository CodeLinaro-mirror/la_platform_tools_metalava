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

package com.android.tools.metalava.compatibility

import com.android.tools.metalava.reporter.IssueProvider
import com.android.tools.metalava.reporter.IssueSet
import com.android.tools.metalava.reporter.Issues.Category
import com.android.tools.metalava.reporter.Severity
import com.android.tools.metalava.reporter.SuppressionMode

/** Diagnostic issues reported during API compatibility checking in `:metalava`. */
object CompatibilityIssues : IssueSet() {
    /**
     * Reported when an `--api-compat-annotation` usage is added to an existing API element (not
     * adding a new annotation type definition).
     */
    val ADDED_ANNOTATION by
        issue(
            Severity.ERROR,
            Category.OTHER_COMPATIBILITY,
            summary =
                "An `--api-compat-annotation` annotation was added to an existing API element",
        )

    /** Reported when a new package is added to the API. */
    val ADDED_PACKAGE by
        issue(
            Severity.HIDDEN,
            Category.OTHER_COMPATIBILITY,
            summary =
                "A new package was added to the checked API surface compared to the previous release",
            suppression = SuppressionMode.BASELINE_AND_CLI,
        )

    /** Reported when a new class is added to the API. */
    val ADDED_CLASS by
        issue(
            Severity.HIDDEN,
            Category.OTHER_COMPATIBILITY,
            summary = "A new non-interface class was added to the checked API surface",
        )

    /**
     * Reported when a new non-abstract method is added to an existing class or interface.
     *
     * Adding an abstract method is breaking and is reported separately as [ADDED_ABSTRACT_METHOD].
     */
    val ADDED_METHOD by
        issue(
            Severity.HIDDEN,
            Category.OTHER_COMPATIBILITY,
            summary = "A new non-abstract method or constructor was added to an existing API type",
        )

    /**
     * Reported when a new field is added to an existing class or interface.
     *
     * Note that this may be breaking if the class or interface can be implemented externally,
     * though the check does not distinguish those cases.
     */
    val ADDED_FIELD by
        issue(
            Severity.HIDDEN,
            Category.OTHER_COMPATIBILITY,
            summary = "A new field was added to an existing class or interface in the API",
        )

    /** Reported when a new interface is added to the API or implemented by an existing type. */
    val ADDED_INTERFACE by
        issue(
            Severity.HIDDEN,
            Category.OTHER_COMPATIBILITY,
            summary =
                "A new interface was added to the API or newly implemented by an existing type",
        )

    /** Reported when a new non-abstract Kotlin property is added to an existing class. */
    val ADDED_PROPERTY by
        issue(
            Severity.HIDDEN,
            Category.OTHER_COMPATIBILITY,
            summary = "A new non-abstract Kotlin property was added to an existing API type",
        )

    /**
     * Reported when an `--api-compat-annotation` usage is removed from an existing API element (not
     * removing an annotation type definition).
     */
    val REMOVED_ANNOTATION by
        issue(
            Severity.ERROR,
            Category.OTHER_COMPATIBILITY,
            summary =
                "An `--api-compat-annotation` annotation was removed from an existing API element",
        )

    /** Reported when a previously released package is removed from the API. */
    val REMOVED_PACKAGE by
        issue(
            Severity.ERROR,
            Category.BINARY_AND_SOURCE_COMPATIBILITY,
            summary = "A previously released package was removed from the API surface",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#hard-removal",
            suppression = SuppressionMode.BASELINE_AND_CLI,
        )

    /** Reported when a previously released class is removed from the API. */
    val REMOVED_CLASS by
        issue(
            Severity.ERROR,
            Category.BINARY_AND_SOURCE_COMPATIBILITY,
            summary = "A previously released class was removed from the API",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#hard-removal",
            suppression = SuppressionMode.BASELINE_AND_CLI,
        )

    /** Reported when a previously released method or constructor is removed from the API. */
    val REMOVED_METHOD by
        issue(
            Severity.ERROR,
            Category.BINARY_AND_SOURCE_COMPATIBILITY,
            summary = "A previously released method or constructor was removed from the API",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#hard-removal",
            suppression = SuppressionMode.BASELINE_AND_CLI,
        )

    /** Reported when a previously released field is removed from the API. */
    val REMOVED_FIELD by
        issue(
            Severity.ERROR,
            Category.BINARY_AND_SOURCE_COMPATIBILITY,
            summary = "A previously released field was removed from the API surface",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#hard-removal",
            suppression = SuppressionMode.BASELINE_AND_CLI,
        )

    /**
     * Reported when a previously released interface is removed from the API or dropped as a
     * superinterface of an existing type.
     */
    val REMOVED_INTERFACE by
        issue(
            Severity.ERROR,
            Category.BINARY_AND_SOURCE_COMPATIBILITY,
            summary =
                "A previously released interface was removed or dropped from a type's hierarchy",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#binary-compat",
            suppression = SuppressionMode.BASELINE_AND_CLI,
        )

    /** Reported when a previously released Kotlin typealias is removed from the API. */
    val REMOVED_TYPE_ALIAS by
        issue(
            Severity.ERROR,
            Category.SOURCE_COMPATIBILITY_ONLY,
            summary = "A previously released Kotlin `typealias` was removed from the API",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#source-compat",
            suppression = SuppressionMode.BASELINE_AND_CLI,
        )

    /** Reported when a previously released Kotlin property is removed from the API. */
    val REMOVED_PROPERTY by
        issue(
            Severity.ERROR,
            Category.SOURCE_COMPATIBILITY_ONLY,
            summary = "A previously released Kotlin property was removed from the API",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#source-compat",
            suppression = SuppressionMode.BASELINE_AND_CLI,
        )

    /** Reported when the `static` modifier of a class or member changes. */
    val CHANGED_STATIC by
        issue(
            Severity.ERROR,
            Category.BINARY_AND_SOURCE_COMPATIBILITY,
            summary = "The `static` modifier was added to or removed from an existing API element",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#binary-compat",
        )

    /** Reported when `final` is added to an extendable class or overridable method. */
    val ADDED_FINAL by
        issue(
            Severity.ERROR,
            Category.BINARY_AND_SOURCE_COMPATIBILITY,
            summary =
                "The `final` modifier was added to an extensible class, method, property, or field",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#binary-compat",
        )

    /** Reported when the `volatile` modifier of a field changes. */
    val CHANGED_VOLATILE by
        issue(
            Severity.ERROR,
            Category.OTHER_COMPATIBILITY,
            summary = "The `volatile` modifier was added to or removed from an existing field",
        )

    /**
     * Reported when the type of a field, property, parameter, or method return value changes.
     *
     * Some type changes would be source compatible but not binary compatible; all changes are
     * treated as both to be safe.
     */
    val CHANGED_TYPE by
        issue(
            Severity.ERROR,
            Category.BINARY_AND_SOURCE_COMPATIBILITY,
            summary =
                "A return type, field type, `typealias` target, or generic parameter count changed",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#binary-compat",
        )

    /**
     * Reported when a field's compile-time constant value changes, or an annotation method's
     * default value is changed or removed.
     */
    val CHANGED_VALUE by
        issue(
            Severity.ERROR,
            Category.BINARY_COMPATIBILITY_ONLY,
            summary = "A constant field's value or an annotation method's default value changed",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#binary-compat",
        )

    /** Reported when a class's superclass hierarchy changes incompatibly. */
    val CHANGED_SUPERCLASS by
        issue(
            Severity.ERROR,
            Category.BINARY_AND_SOURCE_COMPATIBILITY,
            summary = "An existing class no longer extends its previously released superclass",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#binary-compat",
        )

    /** Reported when the visibility of an API element is narrowed or changed incompatibly. */
    val CHANGED_SCOPE by
        issue(
            Severity.ERROR,
            Category.BINARY_AND_SOURCE_COMPATIBILITY,
            summary = "The visibility of an API element was narrowed or changed incompatibly",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#binary-compat",
        )

    /** Reported when an existing non-abstract class or member becomes `abstract`. */
    val CHANGED_ABSTRACT by
        issue(
            Severity.ERROR,
            Category.BINARY_AND_SOURCE_COMPATIBILITY,
            summary = "A previously concrete class, method, or Kotlin property became `abstract`",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#binary-compat",
        )

    /** Reported when a previously `abstract` class or member becomes concrete. */
    val CHANGED_ABSTRACT_TO_CONCRETE by
        issue(
            Severity.HIDDEN,
            Category.OTHER_COMPATIBILITY,
            summary =
                "A previously `abstract` method or Kotlin property on a class became concrete",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#behavior-forward-compat",
        )

    /** Reported when a `default` interface/annotation method or property loses `default`. */
    val CHANGED_DEFAULT by
        issue(
            Severity.ERROR,
            Category.BINARY_AND_SOURCE_COMPATIBILITY,
            summary = "A `default` interface or annotation method or property became `abstract`",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#binary-compat",
        )

    /** Reported when the checked exceptions declared in a method's `throws` clause change. */
    val CHANGED_THROWS by
        issue(
            Severity.ERROR,
            Category.SOURCE_COMPATIBILITY_ONLY,
            summary = "A callable's declared `throws` exception list changed incompatibly",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#source-compat",
        )

    /** Reported when the `native` modifier of a method changes. */
    val CHANGED_NATIVE by
        issue(
            Severity.HIDDEN,
            Category.OTHER_COMPATIBILITY,
            summary = "The `native` modifier was added to or removed from an existing method",
        )

    /** Reported when a type changes kind (for example, from class to interface or enum). */
    val CHANGED_CLASS by
        issue(
            Severity.ERROR,
            Category.BINARY_AND_SOURCE_COMPATIBILITY,
            summary =
                "An existing type changed kind, such as between class, interface, enum, or annotation",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#binary-compat",
        )

    /** Reported when an API element's deprecation status changes. */
    val CHANGED_DEPRECATED by
        issue(
            Severity.HIDDEN,
            Category.SOURCE_COMPATIBILITY_ONLY,
            summary = "The effective deprecation status of an existing API element changed",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#deprecation",
        )

    /** Reported when an annotation type's `@Retention` policy changes. */
    val CHANGED_ANNOTATION_RETENTION by
        issue(
            Severity.ERROR,
            Category.OTHER_COMPATIBILITY,
            summary = "An annotation type narrowed its explicit `@Retention` policy incompatibly",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#binary-compat",
        )

    /**
     * Reported when an `@SdkExtensionApi` floor changes.
     *
     * Changing the floor does not break binary or source compatibility, but changes the SDK
     * extensions in which the API is reported as available.
     */
    val CHANGED_SDK_EXTENSION_API by
        issue(
            Severity.WARNING,
            Category.OTHER_COMPATIBILITY,
            summary = "An API element's effective `@SdkExtensionApi` floor was removed or changed",
        )

    /** Reported when `final` is added to a class that cannot be subclassed externally. */
    val ADDED_FINAL_UNINSTANTIABLE by
        issue(
            Severity.HIDDEN,
            Category.OTHER_COMPATIBILITY,
            summary = "The `final` modifier was added to a non-extensible class or its method",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#framework-parcelable-final",
        )

    /**
     * Reported when `final` is removed from a `static` field with a compile-time constant value.
     */
    val REMOVED_FINAL by
        issue(
            Severity.ERROR,
            Category.BINARY_COMPATIBILITY_ONLY,
            summary =
                "The `final` modifier was removed from a `static` compile-time constant field",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#binary-compat",
        )

    /**
     * Reported under strict final-removal checks when `final` is removed from a non-static,
     * non-enum method.
     */
    val REMOVED_FINAL_STRICT by
        issue(
            Severity.ERROR,
            Category.OTHER_COMPATIBILITY,
            summary =
                "A non-static method stopped being effectively `final`, risking forward-compat breaks",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#behavior-forward-compat",
        )

    /** Reported when a previously deprecated class is removed from the API. */
    val REMOVED_DEPRECATED_CLASS by
        issue(
            REMOVED_CLASS,
            Category.BINARY_AND_SOURCE_COMPATIBILITY,
            summary = "A previously deprecated class was hard-removed from the API surface",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#hard-removal",
            suppression = SuppressionMode.BASELINE_AND_CLI,
        )

    /** Reported when a previously deprecated method is removed from the API. */
    val REMOVED_DEPRECATED_METHOD by
        issue(
            REMOVED_METHOD,
            Category.BINARY_AND_SOURCE_COMPATIBILITY,
            summary = "A previously deprecated method or constructor was hard-removed from the API",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#hard-removal",
            suppression = SuppressionMode.BASELINE_AND_CLI,
        )

    /** Reported when a previously deprecated field is removed from the API. */
    val REMOVED_DEPRECATED_FIELD by
        issue(
            REMOVED_FIELD,
            Category.BINARY_AND_SOURCE_COMPATIBILITY,
            summary = "A previously deprecated field was hard-removed from the API surface",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#hard-removal",
            suppression = SuppressionMode.BASELINE_AND_CLI,
        )

    /** Reported when an abstract method is added to an extendable class or interface. */
    val ADDED_ABSTRACT_METHOD by
        issue(
            Severity.ERROR,
            Category.BINARY_AND_SOURCE_COMPATIBILITY,
            summary =
                "An `abstract` method was added to an externally extensible class or interface",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#binary-compat",
        )

    /** Reported when an abstract Kotlin property is added to an extendable class or interface. */
    val ADDED_ABSTRACT_PROPERTY by
        issue(
            Severity.ERROR,
            Category.SOURCE_COMPATIBILITY_ONLY,
            summary = "An `abstract` Kotlin property was added to an externally extensible type",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#source-compat",
        )

    /** Reported when a Kotlin type parameter becomes `reified`. */
    val ADDED_REIFIED by
        issue(
            Severity.ERROR,
            Category.BINARY_COMPATIBILITY_ONLY,
            summary = "A type parameter of an existing Kotlin `inline` function became `reified`",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#binary-compat",
        )

    /** Reported when `@JvmDefaultWithCompatibility` is removed from an interface. */
    val REMOVED_JVM_DEFAULT_WITH_COMPATIBILITY by
        issue(
            Severity.ERROR,
            Category.BINARY_COMPATIBILITY_ONLY,
            summary =
                "`@JvmDefaultWithCompatibility` was removed from an existing Kotlin interface",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#binary-compat",
        )

    /** Reported when a previously available API element is no longer emitted to bytecode. */
    val REMOVED_FROM_BYTECODE by
        issue(
            Severity.ERROR,
            Category.BINARY_COMPATIBILITY_ONLY,
            summary =
                "An API element is no longer emitted to JVM bytecode without a compatible overload",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#binary-compat",
            suppression = SuppressionMode.BASELINE_AND_CLI,
        )

    /** Reported when an API element becomes inaccessible from Java callers. */
    val REMOVED_FROM_JAVA by
        issue(
            Severity.ERROR,
            Category.SOURCE_COMPATIBILITY_ONLY,
            summary =
                "An API element is no longer accessible from Java source without a compatible overload",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#source-compat",
            suppression = SuppressionMode.BASELINE_AND_CLI,
        )

    /** Reported when an API element becomes inaccessible from Kotlin callers. */
    val REMOVED_FROM_KOTLIN by
        issue(
            Severity.ERROR,
            Category.SOURCE_COMPATIBILITY_ONLY,
            summary =
                "An API element is no longer accessible from Kotlin source without a compatible overload",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#source-compat",
            suppression = SuppressionMode.BASELINE_AND_CLI,
        )

    // Multiplatform-specific compatibility issues

    /** Reported when a Kotlin Multiplatform source set is removed from an API element. */
    val REMOVED_SOURCE_SET by
        issue(
            Severity.ERROR,
            Category.SOURCE_COMPATIBILITY_ONLY,
            summary =
                "A previously released Kotlin Multiplatform source set was removed from the API",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#source-compat",
            suppression = SuppressionMode.BASELINE_AND_CLI,
        )

    /** Reported when a Kotlin Multiplatform source set is added to an API element. */
    val ADDED_SOURCE_SET by
        issue(
            Severity.INFO,
            Category.SOURCE_COMPATIBILITY_ONLY,
            summary =
                "A new Kotlin Multiplatform source set was added compared to the previous release",
            suppression = SuppressionMode.BASELINE_AND_CLI,
        )

    // Record compatibility issues

    /** Reported when a component is added to a previously released Java `record`. */
    val ADDED_RECORD_COMPONENT by
        issue(
            Severity.ERROR,
            Category.BINARY_AND_SOURCE_COMPATIBILITY,
            summary = "A new component was added to a previously released Java `record` class",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#binary-compat",
        )

    /** Reported when a component is removed from a previously released Java `record`. */
    val REMOVED_RECORD_COMPONENT by
        issue(
            Severity.ERROR,
            Category.BINARY_AND_SOURCE_COMPATIBILITY,
            summary = "A component was removed from a previously released Java `record` class",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#binary-compat",
            suppression = SuppressionMode.BASELINE_AND_CLI,
        )

    /** Reported when a component's order or type changes in a Java `record`. */
    val CHANGED_RECORD_COMPONENT by
        issue(
            Severity.ERROR,
            Category.BINARY_AND_SOURCE_COMPATIBILITY,
            summary = "A Java `record` component changed its positional index or declared type",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#binary-compat",
        )

    // Sealed class compatibility issues

    /** Reported when a direct subclass is added to an existing `sealed` class or interface. */
    val ADDED_SUBCLASS_TO_SEALED_CLASS by
        issue(
            Severity.ERROR,
            Category.SOURCE_COMPATIBILITY_ONLY,
            summary = "A new direct subclass was added to an exhaustively matchable `sealed` type",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#source-compat",
        )

    /** Reported when whether a `sealed` class hierarchy can be checked exhaustively changes. */
    val SEALED_CLASS_EXHAUSTIVITY_CHANGED by
        issue(
            Severity.ERROR,
            Category.SOURCE_COMPATIBILITY_ONLY,
            summary = "An exhaustive `sealed` class or interface became non-exhaustive",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#source-compat",
        )

    // Kotlin and nullability compatibility issues

    /** Reported when a type's nullability changes incompatibly for callers or subclasses. */
    val INVALID_NULL_CONVERSION by
        issue(
            Severity.ERROR,
            Category.SOURCE_COMPATIBILITY_ONLY,
            summary =
                "An API type removed nullability annotations or flipped nullability incompatibly",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#source-compat",
        )

    /** Reported when a Kotlin method parameter name changes, breaking named-argument callers. */
    val PARAMETER_NAME_CHANGE by
        issue(
            Severity.ERROR,
            Category.SOURCE_COMPATIBILITY_ONLY,
            summary = "A Kotlin value parameter was renamed or lost its public name",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#source-compat",
        )

    /** Reported when a Kotlin parameter changes kind (e.g. receiver vs regular parameter). */
    val PARAMETER_KIND_CHANGE by
        issue(
            Severity.ERROR,
            Category.SOURCE_COMPATIBILITY_ONLY,
            summary =
                "A Kotlin parameter changed kind, such as between value, receiver, and context",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#source-compat",
        )

    /** Reported when the Kotlin `operator` modifier is removed from a method. */
    val OPERATOR_REMOVAL by
        issue(
            Severity.ERROR,
            Category.SOURCE_COMPATIBILITY_ONLY,
            summary = "The Kotlin `operator` modifier was removed from an existing callable",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#source-compat",
        )

    /** Reported when the Kotlin `infix` modifier is removed from a method. */
    val INFIX_REMOVAL by
        issue(
            Severity.ERROR,
            Category.SOURCE_COMPATIBILITY_ONLY,
            summary = "The Kotlin `infix` modifier was removed from an existing callable",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#source-compat",
        )

    /** Reported when a `vararg` / `...` parameter is changed to a non-vararg array parameter. */
    val VARARG_REMOVAL by
        issue(
            Severity.ERROR,
            Category.BINARY_AND_SOURCE_COMPATIBILITY,
            summary = "A `vararg` or `...` parameter was changed to a non-vararg array parameter",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#source-compat",
        )

    /** Reported when the Kotlin `fun` modifier is removed from a functional interface. */
    val FUN_REMOVAL by
        issue(
            Severity.ERROR,
            Category.SOURCE_COMPATIBILITY_ONLY,
            summary = "The Kotlin `fun` modifier was removed from a functional (SAM) interface",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#source-compat",
        )

    /**
     * Reported when a Kotlin parameter's default value is removed without a compatible overload.
     */
    val DEFAULT_VALUE_CHANGE by
        issue(
            Severity.ERROR,
            Category.SOURCE_COMPATIBILITY_ONLY,
            summary =
                "A Kotlin parameter's default value was removed without a compatible overload",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#default-value-removal",
        )

    /**
     * Reported when an API is removed from the checked surface (e.g. moving to an unchecked
     * surface).
     *
     * Removing an API from the checked surface is not itself breaking, but allows unguarded binary
     * and source breaking changes in the future.
     */
    val BECAME_UNCHECKED by
        issue(
            Severity.ERROR,
            Category.OTHER_COMPATIBILITY,
            summary = "A compatibility-checked API element moved onto an unchecked opt-in surface",
            suppression = SuppressionMode.BASELINE_AND_CLI,
        )
}

/**
 * [IssueProvider] registered in `META-INF/services/` for automatic discovery of
 * [CompatibilityIssues].
 */
internal class CompatibilityIssueProvider : IssueProvider by CompatibilityIssues
