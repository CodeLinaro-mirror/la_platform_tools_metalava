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

package com.android.tools.metalava.lint

import com.android.tools.metalava.reporter.IssueProvider
import com.android.tools.metalava.reporter.IssueSet
import com.android.tools.metalava.reporter.Issues.Category
import com.android.tools.metalava.reporter.Severity

/** Diagnostic issues reported by API lint and Kotlin interop checks in `:metalava`. */
object ApiLintIssues : IssueSet() {
    // Record and sealed class lint issues

    /** Reported when an API explicitly references the `java.lang.Record` type itself. */
    val USING_JAVA_LANG_RECORD by issue(Severity.ERROR, Category.API_LINT)

    /** Reported when a Java `record` exposes a mutable array component. */
    val ARRAY_RECORD_COMPONENT by issue(Severity.ERROR, Category.API_LINT)

    /** Reported when a `sealed` class is concrete rather than `abstract` or an interface. */
    val CONCRETE_SEALED_CLASS by issue(Severity.WARNING, Category.API_LINT)

    /** Reported when a `sealed` class permits exhaustive matching without an opt-out subclass. */
    val EXHAUSTIVE_SEALED_CLASS by issue(Severity.WARNING, Category.API_LINT)

    // Naming and constants

    /** Reported when a method or field name does not start with a lowercase letter. */
    val START_WITH_LOWER by issue(Severity.ERROR, Category.API_LINT)

    /** Reported when a class or interface name does not start with an uppercase letter. */
    val START_WITH_UPPER by issue(Severity.ERROR, Category.API_LINT)

    /** Reported when a constant field name does not use `UPPER_SNAKE_CASE`. */
    val ALL_UPPER by issue(Severity.ERROR, Category.API_LINT)

    /** Reported when an identifier uses all-caps acronyms instead of camelCase (e.g. `HttpUrl`). */
    val ACRONYM_NAME by issue(Severity.WARNING, Category.API_LINT)

    /** Reported when an API exposes a Java `enum` instead of `@IntDef`/`@StringDef` constants. */
    val ENUM by issue(Severity.ERROR, Category.API_LINT)

    /** Reported when a public API class name ends with `Impl`. */
    val ENDS_WITH_IMPL by issue(Severity.ERROR, Category.API_LINT)

    /** Reported when a `MIN_*` or `MAX_*` constant is exposed in the API. */
    val MIN_MAX_CONSTANT by issue(Severity.WARNING, Category.API_LINT)

    /**
     * Reported when a `static final` primitive or `String` field lacks a compile-time constant
     * initializer.
     */
    val COMPILE_TIME_CONSTANT by issue(Severity.ERROR, Category.API_LINT)

    /** Reported when a type parameter name does not follow single-uppercase-letter conventions. */
    val TYPE_PARAMETER_NAME by issue(Severity.WARNING_ERROR_WHEN_NEW, Category.API_LINT)

    /**
     * Reported when a `Service`'s `SERVICE_INTERFACE` or `ContentProvider`'s `PROVIDER_INTERFACE`
     * constant value does not match the declaring class's qualified name.
     */
    val INTERFACE_CONSTANT by issue(Severity.ERROR, Category.API_LINT)

    /** Reported when multiple bitmask/flag constants share overlapping bit values. */
    val OVERLAPPING_CONSTANTS by issue(Severity.WARNING, Category.API_LINT)

    /** Reported when an API identifier mentions `Google`. */
    val MENTIONS_GOOGLE by issue(Severity.ERROR, Category.API_LINT)

    // Callbacks and listeners

    /** Reported when a callback type name is plural (e.g. `Callbacks`) instead of singular. */
    val SINGULAR_CALLBACK by issue(Severity.ERROR, Category.API_LINT)

    /** Reported when a callback class or interface does not follow `*Callback` naming. */
    val CALLBACK_NAME by issue(Severity.WARNING, Category.API_LINT)

    /**
     * Reported when a callback is defined as an interface rather than an abstract class.
     *
     * Obsolete per https://source.android.com/docs/setup/contribute/api-guidelines.
     */
    val CALLBACK_INTERFACE by issue(Severity.HIDDEN, Category.API_LINT)

    /** Reported when a callback method name does not follow `on*` naming conventions. */
    val CALLBACK_METHOD_NAME by issue(Severity.ERROR, Category.API_LINT)

    /** Reported when a listener is defined as an abstract class instead of an interface. */
    val LISTENER_INTERFACE by issue(Severity.ERROR, Category.API_LINT)

    /**
     * Reported when a single-method `*Listener` interface's `on*` method name does not match the
     * interface name (`${methodName}Listener`).
     */
    val SINGLE_METHOD_INTERFACE by issue(Severity.ERROR, Category.API_LINT)

    /**
     * Reported when a listener/callback registration method does not have a matching unregister.
     */
    val PAIRED_REGISTRATION by issue(Severity.ERROR, Category.API_LINT)

    /** Reported when a callback registration method lacks an `Executor` parameter. */
    val EXECUTOR_REGISTRATION by issue(Severity.WARNING, Category.API_LINT)

    /** Reported when a listener/callback parameter is not the last parameter of a method. */
    val LISTENER_LAST by issue(Severity.WARNING, Category.API_LINT)

    /** Reported when a lifecycle/event handler method is not prefixed with `on`. */
    val ON_NAME_EXPECTED by issue(Severity.WARNING, Category.API_LINT)

    /**
     * Reported when a bespoke two-method `*Callback`/`*Listener` with an error method should be
     * replaced by a generic type such as `OutcomeReceiver`, `suspend fun`, or `ListenableFuture`.
     */
    val GENERIC_CALLBACKS by issue(Severity.ERROR, Category.API_LINT)

    // Intents, Parcelables, and Android platform conventions

    /** Reported when an `Intent` action or extra constant does not follow `ACTION_*`/`EXTRA_*`. */
    val INTENT_NAME by issue(Severity.ERROR, Category.API_LINT)

    /** Reported when an `ACTION_*` intent string constant does not match its expected value. */
    val ACTION_VALUE by issue(Severity.ERROR, Category.API_LINT)

    /** Reported when a class overrides only one of `equals` or `hashCode`. */
    val EQUALS_AND_HASH_CODE by issue(Severity.ERROR, Category.API_LINT)

    /** Reported when a `Parcelable` implementation is missing its `CREATOR` field. */
    val PARCEL_CREATOR by issue(Severity.ERROR, Category.API_LINT)

    /** Reported when a `Parcelable` implementation class is not `final`. */
    val PARCEL_NOT_FINAL by issue(Severity.ERROR, Category.API_LINT)

    /** Reported when a `Parcelable` exposes a public constructor taking a `Parcel`. */
    val PARCEL_CONSTRUCTOR by issue(Severity.ERROR, Category.API_LINT)

    /** Reported when an API exposes a `protected` member instead of `public` or package-private. */
    val PROTECTED_MEMBER by issue(Severity.ERROR, Category.API_LINT)

    /** Reported when a public API method exposes the `synchronized` modifier in its signature. */
    val VISIBLY_SYNCHRONIZED by issue(Severity.ERROR, Category.API_LINT)

    /** Reported when a method returning an `Intent` does not follow `create*Intent` naming. */
    val INTENT_BUILDER_NAME by issue(Severity.WARNING, Category.API_LINT)

    /** Reported when a `Context` subclass name does not end with its expected suffix. */
    val CONTEXT_NAME_SUFFIX by issue(Severity.ERROR, Category.API_LINT)

    /** Reported when an API exposes raw AIDL `IInterface`/`Binder` types directly. */
    val RAW_AIDL by issue(Severity.ERROR, Category.API_LINT)

    /** Reported when an API exposes classes from `com.android.internal` or similar packages. */
    val INTERNAL_CLASSES by issue(Severity.ERROR, Category.API_LINT)

    /** Reported when a lower-layer package references types from a higher-layer package. */
    val PACKAGE_LAYERING by issue(Severity.WARNING, Category.API_LINT)

    /** Reported when a `Manager` class exposes a public constructor instead of system lookup. */
    val MANAGER_CONSTRUCTOR by issue(Severity.ERROR, Category.API_LINT)

    /**
     * Reported when a `*Manager` class declares a method that returns itself instead of being
     * obtained via `Context`.
     */
    val MANAGER_LOOKUP by issue(Severity.ERROR, Category.API_LINT)

    /** Reported when a method taking a `Context` does not place it as the first parameter. */
    val CONTEXT_FIRST by issue(Severity.ERROR, Category.API_LINT)

    /** Reported when a `config_*` resource field does not follow naming conventions. */
    val CONFIG_FIELD_NAME by issue(Severity.ERROR, Category.API_LINT)

    /** Reported when a resource ID field does not follow naming conventions. */
    val RESOURCE_FIELD_NAME by issue(Severity.ERROR, Category.API_LINT)

    /** Reported when a resource value field does not follow naming conventions. */
    val RESOURCE_VALUE_FIELD_NAME by issue(Severity.ERROR, Category.API_LINT)

    /** Reported when a resource style field does not follow naming conventions. */
    val RESOURCE_STYLE_FIELD_NAME by issue(Severity.ERROR, Category.API_LINT)

    /**
     * Reported when a `*Manager` method returns an `android.*` `Parcelable[]` array instead of a
     * `List<? extends Parcelable>`.
     */
    val PARCELABLE_LIST by issue(Severity.WARNING, Category.API_LINT)

    /**
     * Reported when a `*Manager` method accepts a `UserHandle` parameter instead of relying on
     * `Context.createPackageContextAsUser()`.
     */
    val USER_HANDLE by issue(Severity.WARNING, Category.API_LINT)

    /** Reported when a method taking a `UserHandle` does not follow `*AsUser` naming. */
    val USER_HANDLE_NAME by issue(Severity.WARNING, Category.API_LINT)

    /** Reported when a system service constant name does not end with `_SERVICE`. */
    val SERVICE_NAME by issue(Severity.ERROR, Category.API_LINT)

    /** Reported when an API uses `java.net.URI` or `URL` instead of `android.net.Uri`. */
    val ANDROID_URI by issue(Severity.ERROR, Category.API_LINT)

    /** Reported when an API exposes a `Settings` provider key without a corresponding API. */
    val NO_SETTINGS_PROVIDER by issue(Severity.HIDDEN, Category.API_LINT)

    // Builders

    /**
     * Reported when a `Builder` class is declared top-level instead of nested in its built type.
     */
    val TOP_LEVEL_BUILDER by issue(Severity.WARNING, Category.API_LINT)

    /** Reported when a `Builder` class is missing a `build()` method. */
    val MISSING_BUILD_METHOD by issue(Severity.WARNING, Category.API_LINT)

    /** Reported when a `Builder` mutator method does not use `set*`/`add*`/`clear*` style. */
    val BUILDER_SET_STYLE by issue(Severity.WARNING, Category.API_LINT)

    /** Reported when a `Builder` class declares no setter or configuration methods. */
    val EMPTY_BUILDER by issue(Severity.WARNING, Category.API_LINT)

    /** Reported when a `Builder` setter method does not return the builder type for chaining. */
    val SETTER_RETURNS_THIS by issue(Severity.WARNING, Category.API_LINT)

    /** Reported when a nested `Builder` class is not both `static` and `final`. */
    val STATIC_FINAL_BUILDER by issue(Severity.WARNING, Category.API_LINT)

    /** Reported when a `Builder` class exposes getter methods. */
    val GETTER_ON_BUILDER by issue(Severity.WARNING, Category.API_LINT)

    /** Reported when a built class is missing a getter corresponding to a `Builder` setter. */
    val MISSING_GETTER_MATCHING_BUILDER by issue(Severity.WARNING, Category.API_LINT)

    /** Reported when a `Builder` constructor accepts nullable/optional arguments. */
    val OPTIONAL_BUILDER_CONSTRUCTOR_ARGUMENT by issue(Severity.WARNING, Category.API_LINT)

    // Types, collections, exceptions, and method design

    /** Reported when boolean getters/setters or paired accessors violate naming conventions. */
    val GETTER_SETTER_NAMES by issue(Severity.ERROR, Category.API_LINT)

    /** Reported when an API signature exposes a concrete collection (e.g. `ArrayList`). */
    val CONCRETE_COLLECTION by issue(Severity.ERROR, Category.API_LINT)

    /** Reported when a method declares throwing a generic `Exception` or `Throwable`. */
    val GENERIC_EXCEPTION by issue(Severity.ERROR, Category.API_LINT)

    /**
     * Reported when a method throws `RemoteException` instead of rethrowing via `RuntimeException`.
     */
    val RETHROW_REMOTE_EXCEPTION by issue(Severity.ERROR, Category.API_LINT)

    /** Reported when an API uses `java.util.BitSet` instead of primitive flags or collections. */
    val HEAVY_BIT_SET by issue(Severity.ERROR, Category.API_LINT)

    /** Reported when an API uses boxed primitive types (`Integer`, `Boolean`, etc.). */
    val AUTO_BOXING by issue(Severity.ERROR, Category.API_LINT)

    /** Reported when a static-only utility class exposes a public constructor. */
    val STATIC_UTILS by issue(Severity.ERROR, Category.API_LINT)

    /** Reported when an API uses `File` instead of `InputStream`/`OutputStream` or descriptors. */
    val STREAM_FILES by issue(Severity.WARNING, Category.API_LINT)

    /** Reported when an `abstract` inner class is not declared `static`. */
    val ABSTRACT_INNER by issue(Severity.WARNING, Category.API_LINT)

    /**
     * Reported when a method declares throwing an unchecked exception (`RuntimeException` or
     * `Error` subclass).
     */
    val BANNED_THROW by issue(Severity.ERROR, Category.API_LINT)

    /** Reported when a public API exception class extends `java.lang.Error`. */
    val EXTENDS_ERROR by issue(Severity.ERROR, Category.API_LINT)

    /** Reported when an exception class name does not end with `Exception`. */
    val EXCEPTION_NAME by issue(Severity.ERROR, Category.API_LINT)

    /**
     * Reported when a method name uses abbreviated/non-standard unit suffixes (e.g. `Ns`, `Ms`,
     * `Sec`, `Hr`, `Byte`) instead of full forms (`Nanos`, `Millis`, `Seconds`, `Hours`, `Bytes`).
     */
    val METHOD_NAME_UNITS by issue(Severity.ERROR, Category.API_LINT)

    /**
     * Reported when a `*Fraction` method uses an integer type (`int`/`long`/`short`) instead of
     * `float`.
     */
    val FRACTION_FLOAT by issue(Severity.ERROR, Category.API_LINT)

    /** Reported when a percentage value does not use `int` (`0..100`) as expected. */
    val PERCENTAGE_INT by issue(Severity.ERROR, Category.API_LINT)

    /** Reported when a class with a `close()`-like method does not implement `AutoCloseable`. */
    val NOT_CLOSEABLE by issue(Severity.WARNING, Category.API_LINT)

    /** Reported when a method returns an array instead of a `List` or `Collection`. */
    val ARRAY_RETURN by issue(Severity.WARNING, Category.API_LINT)

    /** Reported when a method name uses inconsistent verb tense. */
    val METHOD_NAME_TENSE by issue(Severity.WARNING, Category.API_LINT)

    /** Reported when an API class implements `Cloneable` or overrides `clone()`. */
    val NO_CLONE by issue(Severity.ERROR, Category.API_LINT)

    /** Reported when an API uses legacy `java.text`/`java.util` types instead of `android.icu`. */
    val USE_ICU by issue(Severity.WARNING, Category.API_LINT)

    /** Reported when an API uses `java.io.FileDescriptor` instead of `ParcelFileDescriptor`. */
    val USE_PARCEL_FILE_DESCRIPTOR by issue(Severity.ERROR, Category.API_LINT)

    /** Reported when an API uses `byte` or `short` parameters or return types. */
    val NO_BYTE_OR_SHORT by issue(Severity.WARNING, Category.API_LINT)

    /** Reported when a singleton class exposes a public constructor. */
    val SINGLETON_CONSTRUCTOR by issue(Severity.ERROR, Category.API_LINT)

    /** Reported when an API class extends a forbidden superclass (e.g. `AsyncTask`). */
    val FORBIDDEN_SUPER_CLASS by issue(Severity.ERROR, Category.API_LINT)

    /** Reported when an API exposes a public non-final bare field. */
    val MUTABLE_BARE_FIELD by issue(Severity.ERROR, Category.API_LINT)

    /** Reported when an API exposes a field prefixed with `m` or `s` (Hungarian notation). */
    val INTERNAL_FIELD by issue(Severity.ERROR, Category.API_LINT)

    /** Reported when an `@IntDef`/`@StringDef`/`@LongDef` annotation is part of the public API. */
    val PUBLIC_TYPEDEF by issue(Severity.ERROR, Category.API_LINT)

    /**
     * Reported when an API returns `CompletableFuture` or `Future` instead of `ListenableFuture`.
     */
    val BAD_FUTURE by issue(Severity.ERROR, Category.API_LINT)

    /** Reported when a method returning a `Future` does not end with `Async`. */
    val ASYNC_SUFFIX_FUTURE by issue(Severity.ERROR, Category.API_LINT)

    // Nullability

    /**
     * Reported when a Java API type is missing an explicit `@NonNull` or `@Nullable` annotation.
     */
    val MISSING_NULLABILITY by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary = "A Java API type is missing an explicit `@NonNull` or `@Nullable` annotation",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#annotations-nullability",
        )

    /**
     * Reported when a generic type argument or array element lacks explicit nullability.
     *
     * This issue must be manually enabled.
     */
    val MISSING_INNER_NULLABILITY by issue(Severity.HIDDEN, Category.API_LINT)

    /** Reported when an overriding method has incompatible nullability with its super method. */
    val INVALID_NULLABILITY_OVERRIDE by issue(Severity.ERROR, Category.API_LINT)

    /** Reported when an API accepts or returns a nullable collection instead of an empty one. */
    val NULLABLE_COLLECTION by issue(Severity.WARNING, Category.API_LINT)

    /** Reported when a collection type in an API contains nullable elements. */
    val NULLABLE_COLLECTION_ELEMENT by issue(Severity.WARNING, Category.API_LINT)

    /** Reported when a matching getter and setter disagree on nullability. */
    val GETTER_SETTER_NULLABILITY by issue(Severity.WARNING_ERROR_WHEN_NEW, Category.API_LINT)

    // Flagged API and SDK extension lint

    /** Reported when a new API element is not annotated with `@FlaggedApi`. */
    val UNFLAGGED_API by issue(Severity.HIDDEN, Category.API_LINT)

    /**
     * Reported when `@FlaggedApi` uses a raw string literal instead of a flag constant reference.
     */
    val FLAGGED_API_LITERAL by issue(Severity.ERROR, Category.API_LINT)

    /** Reported when `@FlaggedApi` references a non-exported flag. */
    val UNEXPORTED_FLAGGED_API by issue(Severity.WARNING_ERROR_WHEN_NEW, Category.API_LINT)

    /** Reported when `@SdkExtensionApi` is misused or violates SDK extension constraints. */
    val INVALID_SDK_EXTENSION_API by issue(Severity.ERROR, Category.API_LINT)

    // Kotlin interoperability and language features

    /**
     * Reported when a Java method matches a Kotlin operator name (advising verification of operator
     * semantics) or a Kotlin method matches an operator name without the `operator` modifier.
     */
    val KOTLIN_OPERATOR by issue(Severity.INFO, Category.API_LINT)

    /**
     * Reported when a Java API name collides with a hard Kotlin keyword or a Kotlin API name
     * collides with a Java keyword.
     */
    val KOTLIN_KEYWORD by issue(Severity.ERROR, Category.API_LINT)

    /**
     * Reported when a class defines both a binary Kotlin operator (e.g. `plus`) and its
     * compound-assignment counterpart (`plusAssign`).
     */
    val UNIQUE_KOTLIN_OPERATOR by issue(Severity.ERROR, Category.API_LINT)

    /** Reported when a Java SAM-convertible parameter is not the last parameter. */
    val SAM_SHOULD_BE_LAST by issue(Severity.WARNING, Category.API_LINT)

    /**
     * Reported when a Kotlin `companion object` member is missing `@JvmStatic`/`@JvmField` (or
     * misuses `@JvmStatic`), or a Kotlin function with default parameters lacks `@JvmOverloads`.
     */
    val MISSING_JVMSTATIC by issue(Severity.WARNING, Category.API_LINT)

    /** Reported when a Kotlin function places a defaulted parameter before a required parameter. */
    val KOTLIN_DEFAULT_PARAMETER_ORDER by issue(Severity.ERROR, Category.API_LINT)

    /** Reported when an API exposes a Kotlin `value class` (inline class). */
    val VALUE_CLASS_DEFINITION by issue(Severity.ERROR, Category.API_LINT)

    /** Reported when an API exposes a Kotlin `data class`. */
    val DATA_CLASS_DEFINITION by issue(Severity.HIDDEN, Category.API_LINT)

    /**
     * Reported when a Kotlin top-level file facade lacks `@file:JvmName`.
     *
     * TODO(b/165356974): Set to error once AndroidX selectively opts in for projects targeting
     *   Java.
     */
    val FACADE_CLASS_JVM_NAME by issue(Severity.HIDDEN, Category.API_LINT)

    /** Reported when a Kotlin API uses a `value class` without `@JvmName` for Java callers. */
    val VALUE_CLASS_USAGE_WITHOUT_JVM_NAME by issue(Severity.HIDDEN, Category.API_LINT)

    /** Reported when a Kotlin constructor accepts a `value class` parameter. */
    val VALUE_CLASS_USAGE_FROM_CONSTRUCTOR by issue(Severity.HIDDEN, Category.API_LINT)

    /** Reported when an API exposes a public Kotlin `typealias`. */
    val TYPEALIAS_DEFINITION by issue(Severity.ERROR, Category.API_LINT)

    // Kotlin Multiplatform (KMP) lint

    /** Reported when expect/actual or multiplatform targets disagree on deprecation. */
    val KMP_DEPRECATION_MISMATCH by issue(Severity.ERROR, Category.API_LINT)

    /** Reported when multiplatform targets disagree on an API element's visibility. */
    val KMP_VISIBILITY_MISMATCH by issue(Severity.ERROR, Category.API_LINT)

    /** Reported when multiplatform targets disagree on an API element's modifiers. */
    val KMP_MODIFIER_MISMATCH by issue(Severity.ERROR, Category.API_LINT)

    /** Reported when multiplatform targets disagree on hide/show annotations. */
    val KMP_HIDE_SHOW_ANNOTATION_MISMATCH by issue(Severity.ERROR, Category.API_LINT)

    /** Reported when multiplatform targets disagree on experimental opt-in annotations. */
    val KMP_EXPERIMENTAL_MISMATCH by issue(Severity.ERROR, Category.API_LINT)

    /** Reported when multiplatform targets disagree on a type parameter's `reified` modifier. */
    val KMP_REIFIED_MISMATCH by issue(Severity.ERROR, Category.API_LINT)

    /**
     * Reported when a non-`expect`/`actual` class is defined with the same signature in multiple
     * unrelated Kotlin Multiplatform source sets.
     */
    val KMP_SIGNATURE_CLASH by issue(Severity.ERROR, Category.API_LINT)
}

/**
 * [IssueProvider] registered in `META-INF/services/` for automatic discovery of [ApiLintIssues].
 */
internal class ApiLintIssueProvider : IssueProvider by ApiLintIssues
