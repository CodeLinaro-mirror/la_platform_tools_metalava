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
    val USING_JAVA_LANG_RECORD by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary = "API references `java.lang.Record` directly instead of `java.lang.Object`",
        )

    /** Reported when a Java `record` exposes a mutable array component. */
    val ARRAY_RECORD_COMPONENT by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary = "Java `record` component exposes an array type",
        )

    /** Reported when a `sealed` class is concrete rather than `abstract` or an interface. */
    val CONCRETE_SEALED_CLASS by
        issue(
            Severity.WARNING,
            Category.API_LINT,
            summary = "Java `sealed` class is concrete rather than `abstract`",
        )

    /** Reported when a `sealed` class permits exhaustive matching without an opt-out subclass. */
    val EXHAUSTIVE_SEALED_CLASS by
        issue(
            Severity.WARNING,
            Category.API_LINT,
            summary = "Java `sealed` class permits exhaustive matching without a hidden subclass",
        )

    // Naming and constants

    /** Reported when a method or field name does not start with a lowercase letter. */
    val START_WITH_LOWER by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary =
                "Method or non-static field name does not start with a lowercase ASCII letter",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#style-conventions",
        )

    /** Reported when a class or interface name does not start with an uppercase letter. */
    val START_WITH_UPPER by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary = "Class or interface name does not start with an uppercase ASCII letter",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#style-conventions",
        )

    /** Reported when a constant field name does not use `UPPER_SNAKE_CASE`. */
    val ALL_UPPER by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary =
                "Java constant field name is not `UPPER_SNAKE_CASE`, or an `UPPER_SNAKE_CASE` field is not `static final`",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#constants-naming",
        )

    /** Reported when an identifier uses all-caps acronyms instead of camelCase (e.g. `HttpUrl`). */
    val ACRONYM_NAME by
        issue(
            Severity.WARNING,
            Category.API_LINT,
            summary = "Class or method name capitalizes an acronym instead of using camelCase",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#acronyms-in-method-name",
        )

    /** Reported when an API exposes a Java `enum` instead of `@IntDef`/`@StringDef` constants. */
    val ENUM by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary = "API exposes a Java or Kotlin `enum` class",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#framework-avoid-enum",
        )

    /** Reported when a public API class name ends with `Impl`. */
    val ENDS_WITH_IMPL by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary = "Public class or interface name ends with `Impl`",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#dont-end-with-impl",
        )

    /** Reported when a `MIN_*` or `MAX_*` constant is exposed in the API. */
    val MIN_MAX_CONSTANT by
        issue(
            Severity.WARNING,
            Category.API_LINT,
            summary = "Java non-`String` constant name starts with `MIN_` or `MAX_`",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#constants-min-max",
        )

    /**
     * Reported when a `static final` primitive or `String` field lacks a compile-time constant
     * initializer.
     */
    val COMPILE_TIME_CONSTANT by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary =
                "Java `static final` primitive or `String` field is not a compile-time constant",
        )

    /** Reported when a type parameter name does not follow single-uppercase-letter conventions. */
    val TYPE_PARAMETER_NAME by
        issue(
            Severity.WARNING_ERROR_WHEN_NEW,
            Category.API_LINT,
            summary = "Class or method type parameter name does not follow naming conventions",
            guidelineUrl = "https://developer.android.com/kotlin/style-guide#type_variable_names",
        )

    /**
     * Reported when a `Service`'s `SERVICE_INTERFACE` or `ContentProvider`'s `PROVIDER_INTERFACE`
     * constant value does not match the declaring class's qualified name.
     */
    val INTERFACE_CONSTANT by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary =
                "Service `SERVICE_INTERFACE` or provider `PROVIDER_INTERFACE` constant value does not match the declaring class name",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#services-intents",
        )

    /** Reported when multiple bitmask/flag constants share overlapping bit values. */
    val OVERLAPPING_CONSTANTS by
        issue(
            Severity.WARNING,
            Category.API_LINT,
            summary =
                "Two `int` flag constants in the same prefix scope have overlapping bit values",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#constants-flags",
        )

    /** Reported when an API identifier mentions `Google`. */
    val MENTIONS_GOOGLE by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary = "Class, method, or field name contains `Google`",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#framework-mentions-google",
        )

    // Callbacks and listeners

    /** Reported when a callback type name is plural (e.g. `Callbacks`) instead of singular. */
    val SINGULAR_CALLBACK by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary = "Callback type name uses plural `Callbacks` instead of singular `Callback`",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#callback-class-singular",
        )

    /** Reported when a callback class or interface does not follow `*Callback` naming. */
    val CALLBACK_NAME by
        issue(
            Severity.WARNING,
            Category.API_LINT,
            summary = "Type name ends with `Observer` instead of `Callback`",
        )

    /**
     * Reported when a callback is defined as an interface rather than an abstract class.
     *
     * Obsolete per https://source.android.com/docs/setup/contribute/api-guidelines.
     */
    val CALLBACK_INTERFACE by
        issue(
            Severity.HIDDEN,
            Category.API_LINT,
            summary =
                "Obsolete check reporting `*Callback` types defined as interfaces instead of abstract classes",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#multi-method-callbacks",
        )

    /** Reported when a callback method name does not follow `on*` naming conventions. */
    val CALLBACK_METHOD_NAME by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary =
                "Method in a non-`final` `*Callback` or `*Listener` type does not follow `on<Event>` naming",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#callback-method-naming",
        )

    /** Reported when a listener is defined as an abstract class instead of an interface. */
    val LISTENER_INTERFACE by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary = "Type named `*Listener` is declared as a class instead of an interface",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#multi-method-callbacks",
        )

    /**
     * Reported when a single-method `*Listener` interface's `on*` method name does not match the
     * interface name (`${methodName}Listener`).
     */
    val SINGLE_METHOD_INTERFACE by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary =
                "Single-method `*Listener` interface name does not match its listener method name",
        )

    /**
     * Reported when a listener/callback registration method does not have a matching unregister.
     */
    val PAIRED_REGISTRATION by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary =
                "Callback or listener registration method lacks a matching unregistration method",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#callbacks-symmetry",
        )

    /** Reported when a callback registration method lacks an `Executor` parameter. */
    val EXECUTOR_REGISTRATION by
        issue(
            Severity.WARNING,
            Category.API_LINT,
            summary = "Callback registration method lacks an overload accepting an `Executor`",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#provide-executor",
        )

    /** Reported when a listener/callback parameter is not the last parameter of a method. */
    val LISTENER_LAST by
        issue(
            Severity.WARNING,
            Category.API_LINT,
            summary =
                "Method or constructor does not place a `*Callback` or `*Listener` parameter last",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#distinctive-params-first",
        )

    /** Reported when a lifecycle/event handler method is not prefixed with `on`. */
    val ON_NAME_EXPECTED by
        issue(
            Severity.WARNING,
            Category.API_LINT,
            summary =
                "Non-`final`, non-`static` method on an Android component subclass does not follow `on<Event>` naming",
        )

    /**
     * Reported when a bespoke two-method `*Callback`/`*Listener` with an error method should be
     * replaced by a generic type such as `OutcomeReceiver`, `suspend fun`, or `ListenableFuture`.
     */
    val GENERIC_CALLBACKS by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary =
                "Two-method `*Callback` or `*Listener` with an error method should be replaced by a generic async type",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#outcome-receiver",
        )

    // Intents, Parcelables, and Android platform conventions

    /** Reported when an `Intent` action or extra constant does not follow `ACTION_*`/`EXTRA_*`. */
    val INTENT_NAME by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary =
                "Intent action or extra string constant does not start with `ACTION_` or `EXTRA_`",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#constants-prefixes",
        )

    /** Reported when an `ACTION_*` intent string constant does not match its expected value. */
    val ACTION_VALUE by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary =
                "Intent `ACTION_*` or `EXTRA_*` constant value does not match the expected package-qualified pattern",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#constants-keys",
        )

    /** Reported when a class overrides only one of `equals` or `hashCode`. */
    val EQUALS_AND_HASH_CODE by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary = "Class overrides only one of `equals` or `hashCode`",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#equals-and-hashcode",
        )

    /** Reported when a `Parcelable` implementation is missing its `CREATOR` field. */
    val PARCEL_CREATOR by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary =
                "Type implementing `Parcelable` is missing `CREATOR`, `writeToParcel`, or `describeContents`",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#framework-parcelable-creator",
        )

    /** Reported when a `Parcelable` implementation class is not `final`. */
    val PARCEL_NOT_FINAL by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary = "Type implementing `Parcelable` is not declared `final`",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#framework-parcelable-final",
        )

    /** Reported when a `Parcelable` exposes a public constructor taking a `Parcel`. */
    val PARCEL_CONSTRUCTOR by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary =
                "Type implementing `Parcelable` exposes a public constructor taking a `Parcel`",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#framework-parcelable-creator",
        )

    /** Reported when an API exposes a `protected` member instead of `public` or package-private. */
    val PROTECTED_MEMBER by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary = "API exposes a `protected` method or field",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#avoid-protected",
        )

    /** Reported when a public API method exposes the `synchronized` modifier in its signature. */
    val VISIBLY_SYNCHRONIZED by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary = "Public method exposes the `synchronized` modifier in its signature",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#avoid-synchronized",
        )

    /** Reported when a method returning an `Intent` does not follow `create*Intent` naming. */
    val INTENT_BUILDER_NAME by
        issue(
            Severity.WARNING,
            Category.API_LINT,
            summary = "Method returning `android.content.Intent` is not named `create<Foo>Intent`",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#framework-intent-builder",
        )

    /**
     * Reported when a subclass of `Service`, `ContentProvider`, `BroadcastReceiver`, or `Activity`
     * lacks the expected suffix.
     */
    val CONTEXT_NAME_SUFFIX by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary =
                "Subclass of `Service`, `ContentProvider`, `BroadcastReceiver`, or `Activity` lacks the matching class name suffix",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#classes-subclass-naming",
        )

    /** Reported when an API exposes raw AIDL `IInterface`/`Binder` types directly. */
    val RAW_AIDL by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary = "Class directly extends `Binder` or directly implements `IInterface`",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#classes-wrap-aidl",
        )

    /** Reported when an API exposes classes from `com.android.internal` or similar packages. */
    val INTERNAL_CLASSES by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary = "Public class is in the `com.android.` package namespace",
        )

    /** Reported when a lower-layer package references types from a higher-layer package. */
    val PACKAGE_LAYERING by
        issue(
            Severity.WARNING,
            Category.API_LINT,
            summary =
                "Lower-layer `android.*` package references a type from a higher-layer `android.*` package",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#framework-package-layering",
        )

    /** Reported when a `Manager` class exposes a public constructor instead of system lookup. */
    val MANAGER_CONSTRUCTOR by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary = "Class named `*Manager` exposes a visible constructor",
        )

    /**
     * Reported when a `*Manager` class declares a method that returns itself instead of being
     * obtained via `Context`.
     */
    val MANAGER_LOOKUP by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary =
                "Class named `*Manager` declares a method whose return type references itself",
        )

    /** Reported when a method taking a `Context` does not place it as the first parameter. */
    val CONTEXT_FIRST by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary =
                "Method or constructor places `Context` or `ContentResolver` after the first value parameter",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#distinctive-params-first",
        )

    /** Reported when a `config_*` resource field does not follow naming conventions. */
    val CONFIG_FIELD_NAME by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary =
                "Resource field starting with `config_` in a file-style `android.R.*` class is not `config_fooBarBaz`",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#constants-resource-names",
        )

    /** Reported when a resource ID field does not follow naming conventions. */
    val RESOURCE_FIELD_NAME by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary =
                "Resource field in a snake_case `android.R.*` class does not use `foo_bar_baz` style",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#constants-resource-names",
        )

    /** Reported when a resource value field does not follow naming conventions. */
    val RESOURCE_VALUE_FIELD_NAME by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary =
                "Resource field in a value `android.R.*` class does not use `fooBarBaz` (or `config_`/`layout_`/`state_`) style",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#constants-resource-names",
        )

    /** Reported when a resource style field does not follow naming conventions. */
    val RESOURCE_STYLE_FIELD_NAME by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary = "Resource field in `android.R.style` does not use `FooBar_Baz` style",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#constants-resource-names",
        )

    /**
     * Reported when a `*Manager` method returns an `android.*` `Parcelable[]` array instead of a
     * `List<? extends Parcelable>`.
     */
    val PARCELABLE_LIST by
        issue(
            Severity.WARNING,
            Category.API_LINT,
            summary =
                "Method in a `*Manager` class returns an `android.*` array instead of a `List`",
        )

    /**
     * Reported when a `*Manager` method accepts a `UserHandle` parameter instead of relying on
     * `Context.createPackageContextAsUser()`.
     */
    val USER_HANDLE by
        issue(
            Severity.WARNING,
            Category.API_LINT,
            summary = "Non-callback method on a `*Manager` class accepts a `UserHandle` parameter",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#framework-context-user",
        )

    /** Reported when a method taking a `UserHandle` does not follow `*AsUser` naming. */
    val USER_HANDLE_NAME by
        issue(
            Severity.WARNING,
            Category.API_LINT,
            summary =
                "Non-manager method taking `UserHandle` lacks `AsUser`/`ForUser` suffix, or a parameter-holder class is not named `*Params`",
        )

    /** Reported when a system service constant name does not end with `_SERVICE`. */
    val SERVICE_NAME by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary =
                "Constant `String` field on `android.content.Context` violates `FOO_SERVICE` naming or value conventions",
        )

    /** Reported when an API uses `java.net.URI` or `URL` instead of `android.net.Uri`. */
    val ANDROID_URI by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary =
                "API uses `java.net.URI`, `java.net.URL`, or `android.net.URL` instead of `android.net.Uri`",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#framework-android-uri",
        )

    /** Reported when an API exposes a `Settings` provider key without a corresponding API. */
    val NO_SETTINGS_PROVIDER by
        issue(
            Severity.HIDDEN,
            Category.API_LINT,
            summary =
                "API adds a `static final String` key to `Settings.Global`, `Settings.Secure`, or `Settings.System`",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#framework-avoid-settings",
        )

    // Builders

    /**
     * Reported when a `Builder` class is declared top-level instead of nested in its built type.
     */
    val TOP_LEVEL_BUILDER by
        issue(
            Severity.WARNING,
            Category.API_LINT,
            summary =
                "Class named `*Builder` is declared at top level instead of nested in its built class",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#builders-static-inner",
        )

    /** Reported when a `Builder` class is missing a `build()` method. */
    val MISSING_BUILD_METHOD by
        issue(
            Severity.WARNING,
            Category.API_LINT,
            summary = "Class named `*Builder` does not declare a `build()` method",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#builder-must-declare-build",
        )

    /** Reported when a `Builder` mutator method does not use `set*`/`add*`/`clear*` style. */
    val BUILDER_SET_STYLE by
        issue(
            Severity.WARNING,
            Category.API_LINT,
            summary =
                "Mutator method on a `*Builder` class does not start with `set`, `add`, or `clear`",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#builder-method-naming",
        )

    /** Reported when a `Builder` class declares no setter or configuration methods. */
    val EMPTY_BUILDER by
        issue(
            Severity.WARNING,
            Category.API_LINT,
            summary =
                "Class named `*Builder` declares only `build` with no setter or configuration methods",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#builders",
        )

    /** Reported when a `Builder` setter method does not return the builder type for chaining. */
    val SETTER_RETURNS_THIS by
        issue(
            Severity.WARNING,
            Category.API_LINT,
            summary =
                "Mutator method on a `*Builder` class does not return a non-null builder instance",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#builders-return-builder",
        )

    /** Reported when a nested `Builder` class is not both `static` and `final`. */
    val STATIC_FINAL_BUILDER by
        issue(
            Severity.WARNING,
            Category.API_LINT,
            summary = "Class named `*Builder` is not `final` or, when nested, is not `static`",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#builders-static-inner",
        )

    /** Reported when a `Builder` class exposes getter methods. */
    val GETTER_ON_BUILDER by
        issue(
            Severity.WARNING,
            Category.API_LINT,
            summary = "Class named `*Builder` exposes a `get*` or `is*` getter method",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#getter-on-builder",
        )

    /** Reported when a built class is missing a getter corresponding to a `Builder` setter. */
    val MISSING_GETTER_MATCHING_BUILDER by
        issue(
            Severity.WARNING,
            Category.API_LINT,
            summary =
                "Built class lacks a getter matching a `set*` or `add*` method on its `*Builder`",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#builders-symmetric-setters",
        )

    /** Reported when a `Builder` constructor accepts nullable/optional arguments. */
    val OPTIONAL_BUILDER_CONSTRUCTOR_ARGUMENT by
        issue(
            Severity.WARNING,
            Category.API_LINT,
            summary = "Constructor on a `*Builder` class accepts a `@Nullable` parameter",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#builders-nonnull-constructors",
        )

    // Types, collections, exceptions, and method design

    /** Reported when boolean getters/setters or paired accessors violate naming conventions. */
    val GETTER_SETTER_NAMES by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary =
                "Boolean getters, setters, or Kotlin boolean properties violate naming conventions",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#boolean-methods",
        )

    /** Reported when an API signature exposes a concrete collection (e.g. `ArrayList`). */
    val CONCRETE_COLLECTION by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary =
                "An API signature exposes a concrete collection class instead of a collection interface",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#classes-collections",
        )

    /** Reported when a method declares throwing a generic `Exception` or `Throwable`. */
    val GENERIC_EXCEPTION by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary =
                "A method or constructor declares throwing generic `Exception`, `Throwable`, or `Error`",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#kotlin-conversion-exceptions",
        )

    /**
     * Reported when a method throws `RemoteException` instead of rethrowing via `RuntimeException`.
     */
    val RETHROW_REMOTE_EXCEPTION by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary = "A method or constructor declares throwing `android.os.RemoteException`",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#framework-rethrow-remoteexception",
        )

    /** Reported when an API uses `java.util.BitSet` instead of primitive flags or collections. */
    val HEAVY_BIT_SET by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary =
                "An API signature uses `java.util.BitSet` instead of primitive flags or collections",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#framework-avoid-bitset",
        )

    /** Reported when an API uses boxed primitive types (`Integer`, `Boolean`, etc.). */
    val AUTO_BOXING by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary = "An API signature uses a boxed primitive type or `java.lang.Number`",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#auto-boxing",
        )

    /** Reported when a static-only utility class exposes a public constructor. */
    val STATIC_UTILS by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary =
                "A static-only utility class exposes a default or public no-argument constructor",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#classes-non-instantiable",
        )

    /** Reported when an API uses `File` instead of `InputStream`/`OutputStream` or descriptors. */
    val STREAM_FILES by
        issue(
            Severity.WARNING,
            Category.API_LINT,
            summary =
                "A method or constructor accepts `java.io.File` without a stream or file descriptor overload",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#files-and-streams",
        )

    /** Reported when an `abstract` inner class is not declared `static`. */
    val ABSTRACT_INNER by
        issue(
            Severity.WARNING,
            Category.API_LINT,
            summary = "An `abstract` inner class is not declared `static`",
        )

    /**
     * Reported when a method declares throwing an unchecked exception (`RuntimeException` or
     * `Error` subclass).
     */
    val BANNED_THROW by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary =
                "A method or constructor lists an unchecked `RuntimeException` or `Error` subclass in its `throws` clause",
        )

    /** Reported when a public API exception class extends `java.lang.Error`. */
    val EXTENDS_ERROR by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary = "A class directly extends a superclass whose name ends with `Error`",
        )

    /** Reported when an exception class name does not end with `Exception`. */
    val EXCEPTION_NAME by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary =
                "A class directly extends an `*Exception` superclass without ending in `Exception`",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#classes-subclass-naming",
        )

    /**
     * Reported when a method name uses abbreviated/non-standard unit suffixes (e.g. `Ns`, `Ms`,
     * `Sec`, `Hr`, `Byte`) instead of full forms (`Nanos`, `Millis`, `Seconds`, `Hours`, `Bytes`).
     */
    val METHOD_NAME_UNITS by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary = "A method name uses an abbreviated or non-standard unit suffix",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#time-abbreviations",
        )

    /**
     * Reported when a `*Fraction` method uses an integer type (`int`/`long`/`short`) instead of
     * `float`.
     */
    val FRACTION_FLOAT by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary = "A `*Fraction` method uses an integer type instead of `float`",
        )

    /** Reported when a percentage value does not use `int` (`0..100`) as expected. */
    val PERCENTAGE_INT by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary = "A `*Percentage` method uses a floating-point type instead of `int`",
        )

    /** Reported when a class with a `close()`-like method does not implement `AutoCloseable`. */
    val NOT_CLOSEABLE by
        issue(
            Severity.WARNING,
            Category.API_LINT,
            summary = "A class with a resource-releasing method does not implement `AutoCloseable`",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#classes-autocloseable",
        )

    /** Reported when a method returns an array instead of a `List` or `Collection`. */
    val ARRAY_RETURN by
        issue(
            Severity.WARNING,
            Category.API_LINT,
            summary =
                "An API return type, parameter, or field uses a raw array instead of a `Collection`",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#methods-prefer-collection-over-array",
        )

    /** Reported when a method name uses inconsistent verb tense. */
    val METHOD_NAME_TENSE by
        issue(
            Severity.WARNING,
            Category.API_LINT,
            summary = "A method name ends with `Enable` instead of `Enabled`",
        )

    /** Reported when an API class implements `Cloneable` or overrides `clone()`. */
    val NO_CLONE by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary = "An API declares a zero-argument `clone()` method",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#framework-avoid-clone",
        )

    /** Reported when an API uses legacy `java.text`/`java.util` types instead of `android.icu`. */
    val USE_ICU by
        issue(
            Severity.WARNING,
            Category.API_LINT,
            summary =
                "An API uses a legacy `java.util` or `java.text` type instead of `android.icu`",
        )

    /** Reported when an API uses `java.io.FileDescriptor` instead of `ParcelFileDescriptor`. */
    val USE_PARCEL_FILE_DESCRIPTOR by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary =
                "An API uses `java.io.FileDescriptor` or a raw `int` file descriptor instead of `ParcelFileDescriptor`",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#framework-parcelfiledescriptor",
        )

    /** Reported when an API uses `byte` or `short` parameters or return types. */
    val NO_BYTE_OR_SHORT by
        issue(
            Severity.WARNING,
            Category.API_LINT,
            summary = "An API uses a bare `byte` or `short` type instead of `int`",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#framework-avoid-short-byte",
        )

    /** Reported when a singleton class exposes a public constructor. */
    val SINGLETON_CONSTRUCTOR by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary =
                "A class with a `static get*Instance()` method also exposes a visible constructor",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#classes-singleton",
        )

    /** Reported when an API class extends a forbidden superclass (e.g. `AsyncTask`). */
    val FORBIDDEN_SUPER_CLASS by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary = "An API class extends a forbidden superclass (`AsyncTask` or `Activity`)",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#framework-forbidden-super-class",
        )

    /** Reported when an API exposes a public non-final bare field. */
    val MUTABLE_BARE_FIELD by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary =
                "An API exposes a non-`final` bare field instead of making it `final` or using accessors",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#fields-mutable-bare",
        )

    /** Reported when an API exposes a field prefixed with `m` or `s` (Hungarian notation). */
    val INTERNAL_FIELD by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary = "An API exposes a field using Hungarian-notation `m` or `s` prefix naming",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#fields-internal",
        )

    /** Reported when an `@IntDef`/`@StringDef`/`@LongDef` annotation is part of the public API. */
    val PUBLIC_TYPEDEF by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary =
                "An `@IntDef`, `@LongDef`, or `@StringDef` annotation interface is exposed in the public API",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#framework-hide-typedefs",
        )

    /**
     * Reported when an API returns `CompletableFuture` or `Future` instead of `ListenableFuture`.
     */
    val BAD_FUTURE by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary =
                "An API uses, extends, or implements `java.util.concurrent.Future` or `CompletableFuture`",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#classes-avoid-future",
        )

    /** Reported when a method returning a `Future` does not end with `Async`. */
    val ASYNC_SUFFIX_FUTURE by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary = "A method returning `ListenableFuture` does not end with the `Async` suffix",
        )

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
    val MISSING_INNER_NULLABILITY by
        issue(
            Severity.HIDDEN,
            Category.API_LINT,
            summary =
                "A generic type argument or array component type in a Java API is missing explicit nullability",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#annotations-nullability",
        )

    /** Reported when an overriding method has incompatible nullability with its super method. */
    val INVALID_NULLABILITY_OVERRIDE by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary = "An overriding method has nullability incompatible with its super method",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#annotations-nullability-overrides",
        )

    /** Reported when an API accepts or returns a nullable collection instead of an empty one. */
    val NULLABLE_COLLECTION by
        issue(
            Severity.WARNING,
            Category.API_LINT,
            summary =
                "An API return type, field, or callback parameter exposes a nullable collection or non-primitive array",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#annotations-nullability",
        )

    /** Reported when a collection type in an API contains nullable elements. */
    val NULLABLE_COLLECTION_ELEMENT by
        issue(
            Severity.WARNING,
            Category.API_LINT,
            summary =
                "A collection or non-primitive array in an API return type, field, or callback parameter has a nullable element type",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#annotations-nullability",
        )

    /** Reported when a matching getter and setter disagree on nullability. */
    val GETTER_SETTER_NULLABILITY by
        issue(
            Severity.WARNING_ERROR_WHEN_NEW,
            Category.API_LINT,
            summary = "A matching `get*` and `set*` pair disagree on nullability",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#symmetric-nullability",
        )

    // Flagged API and SDK extension lint

    /** Reported when a new API element is not annotated with `@FlaggedApi`. */
    val UNFLAGGED_API by
        issue(
            Severity.HIDDEN,
            Category.API_LINT,
            summary = "A new API element or API change is not guarded by `@FlaggedApi`",
        )

    /**
     * Reported when `@FlaggedApi` uses a raw string literal instead of a flag constant reference.
     */
    val FLAGGED_API_LITERAL by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary =
                "A `@FlaggedApi` annotation uses a raw string literal instead of an aconfig-generated flag constant",
        )

    /** Reported when `@FlaggedApi` references a non-exported flag. */
    val UNEXPORTED_FLAGGED_API by
        issue(
            Severity.WARNING_ERROR_WHEN_NEW,
            Category.API_LINT,
            summary = "A `@FlaggedApi` annotation references a flag that is not marked exported",
        )

    /** Reported when `@SdkExtensionApi` is misused or violates SDK extension constraints. */
    val INVALID_SDK_EXTENSION_API by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary =
                "An `@SdkExtensionApi` annotation uses a literal, invalid SDK floor, or conflicts with an enclosing class",
        )

    // Kotlin interoperability and language features

    /**
     * Reported when a Java method matches a Kotlin operator name (advising verification of operator
     * semantics) or a Kotlin method matches an operator name without the `operator` modifier.
     */
    val KOTLIN_OPERATOR by
        issue(
            Severity.INFO,
            Category.API_LINT,
            summary =
                "A Java method matches a Kotlin operator signature or a Kotlin method omits the `operator` modifier",
            guidelineUrl = "https://developer.android.com/kotlin/interop#operator-overloading",
        )

    /**
     * Reported when a Java API name collides with a hard Kotlin keyword or a Kotlin API name
     * collides with a Java keyword.
     */
    val KOTLIN_KEYWORD by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary =
                "A Java API name collides with a Kotlin hard keyword or a Kotlin field name collides with a Java keyword",
            guidelineUrl = "https://developer.android.com/kotlin/interop#no-hard",
        )

    /**
     * Reported when a class defines both a binary Kotlin operator (e.g. `plus`) and its
     * compound-assignment counterpart (`plusAssign`).
     */
    val UNIQUE_KOTLIN_OPERATOR by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary =
                "A class defines both a binary Kotlin operator method and its `*Assign` compound-assignment counterpart",
        )

    /** Reported when a Java SAM-convertible parameter is not the last parameter. */
    val SAM_SHOULD_BE_LAST by
        issue(
            Severity.WARNING,
            Category.API_LINT,
            summary = "A Java method places a SAM-convertible parameter before the final parameter",
            guidelineUrl = "https://developer.android.com/kotlin/interop#lambda-parameters",
        )

    /**
     * Reported when a Kotlin `companion object` member is missing `@JvmStatic`/`@JvmField` (or
     * misuses `@JvmStatic`), or a Kotlin function with default parameters lacks `@JvmOverloads`.
     */
    val MISSING_JVMSTATIC by
        issue(
            Severity.WARNING,
            Category.API_LINT,
            summary =
                "A Kotlin companion member lacks `@JvmStatic`/`@JvmField` (or misuses `@JvmStatic`), or a function with defaults lacks `@JvmOverloads`",
            guidelineUrl = "https://developer.android.com/kotlin/interop#companion-functions",
        )

    /** Reported when a Kotlin function places a defaulted parameter before a required parameter. */
    val KOTLIN_DEFAULT_PARAMETER_ORDER by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary =
                "A Kotlin callable places a parameter with a default value before a required non-trailing-lambda parameter",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#optional-params-last",
        )

    /** Reported when an API exposes a Kotlin `value class` (inline class). */
    val VALUE_CLASS_DEFINITION by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary = "A Kotlin `value class` is exposed in the public API",
        )

    /** Reported when an API exposes a Kotlin `data class`. */
    val DATA_CLASS_DEFINITION by
        issue(
            Severity.HIDDEN,
            Category.API_LINT,
            summary = "A Kotlin `data class` is exposed in the public API",
            guidelineUrl =
                "https://source.android.com/docs/setup/contribute/api-guidelines#data-class",
        )

    /**
     * Reported when a Kotlin top-level file facade lacks `@file:JvmName`.
     *
     * TODO(b/165356974): Set to error once AndroidX selectively opts in for projects targeting
     *   Java.
     */
    val FACADE_CLASS_JVM_NAME by
        issue(
            Severity.HIDDEN,
            Category.API_LINT,
            summary =
                "A Kotlin file facade with Java-visible non-`suspend` members lacks `@file:JvmName`",
            guidelineUrl = "https://developer.android.com/kotlin/interop#file-name",
        )

    /** Reported when a Kotlin API uses a `value class` without `@JvmName` for Java callers. */
    val VALUE_CLASS_USAGE_WITHOUT_JVM_NAME by
        issue(
            Severity.HIDDEN,
            Category.API_LINT,
            summary =
                "A Kotlin method or property uses a `value class` type without `@JvmName` for Java callers",
        )

    /** Reported when a Kotlin constructor accepts a `value class` parameter. */
    val VALUE_CLASS_USAGE_FROM_CONSTRUCTOR by
        issue(
            Severity.HIDDEN,
            Category.API_LINT,
            summary =
                "A Kotlin constructor accepts a `value class` parameter, making it unusable from Java",
        )

    /** Reported when an API exposes a public Kotlin `typealias`. */
    val TYPEALIAS_DEFINITION by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary = "A Kotlin `typealias` is exposed in the public API",
            guidelineUrl =
                "https://android.googlesource.com/platform/frameworks/support/+/androidx-main/docs/api_guidelines/kotlin.md#kotlin-type-aliases"
        )

    /** Reported when a function or property uses a Kotlin context parameter. */
    val CONTEXT_PARAMETER_DEFINITION by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary = "Public APIs should not use Kotlin context parameters",
            guidelineUrl =
                "https://android.googlesource.com/platform//frameworks/support/+/refs/heads/androidx-main/docs/api_guidelines/kotlin.md#kotlin-context-parameters",
        )

    // Kotlin Multiplatform (KMP) lint

    /** Reported when expect/actual or multiplatform targets disagree on deprecation. */
    val KMP_DEPRECATION_MISMATCH by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary =
                "A Kotlin Multiplatform API element is deprecated in some source sets and not others",
        )

    /** Reported when multiplatform targets disagree on an API element's visibility. */
    val KMP_VISIBILITY_MISMATCH by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary =
                "A Kotlin Multiplatform API element has different effective visibilities across source sets",
        )

    /** Reported when multiplatform targets disagree on an API element's modifiers. */
    val KMP_MODIFIER_MISMATCH by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary =
                "Kotlin Multiplatform source sets disagree on a class `final` modifier or a method `operator`/`infix` modifier",
        )

    /** Reported when multiplatform targets disagree on hide/show annotations. */
    val KMP_HIDE_SHOW_ANNOTATION_MISMATCH by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary =
                "Kotlin Multiplatform source sets disagree on hide or show annotations for an API element",
        )

    /** Reported when multiplatform targets disagree on experimental opt-in annotations. */
    val KMP_EXPERIMENTAL_MISMATCH by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary =
                "Kotlin Multiplatform source sets disagree on experimental opt-in annotations for an API element",
        )

    /** Reported when multiplatform targets disagree on a type parameter's `reified` modifier. */
    val KMP_REIFIED_MISMATCH by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary =
                "Kotlin Multiplatform source sets disagree on a type parameter's `reified` modifier",
        )

    /**
     * Reported when a non-`expect`/`actual` class is defined with the same signature in multiple
     * unrelated Kotlin Multiplatform source sets.
     */
    val KMP_SIGNATURE_CLASH by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary =
                "A non-`expect`/`actual` class is declared with the same signature in multiple unrelated Kotlin Multiplatform source sets",
        )
}

/**
 * [IssueProvider] registered in `META-INF/services/` for automatic discovery of [ApiLintIssues].
 */
internal class ApiLintIssueProvider : IssueProvider by ApiLintIssues
