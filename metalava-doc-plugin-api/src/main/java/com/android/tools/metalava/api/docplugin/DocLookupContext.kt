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

package com.android.tools.metalava.api.docplugin

import com.android.tools.metalava.api.model.ApiAnnotation
import com.android.tools.metalava.api.model.ApiClass
import com.android.tools.metalava.api.model.ApiField
import com.android.tools.metalava.api.model.ApiItem
import com.android.tools.metalava.api.model.ApiType
import com.android.tools.metalava.api.reporter.ApiIssue

/**
 * Per-invocation lookup, linking, flag-query, and diagnostic context provided to
 * [AnnotationDocSession.process].
 *
 * Implemented exclusively by Metalava. All [ApiAnnotation], [ApiItem], and [ApiField] instances
 * passed back to methods on this interface must originate from the active Metalava invocation.
 */
interface DocLookupContext {
    /**
     * Looks up a class declared in the API sources being processed by its fully qualified name
     * (e.g., `"android.app.admin.DevicePolicyManager"`), or returns `null` if not present in the
     * source codebase.
     */
    fun findClass(qualifiedName: String): ApiClass?

    /**
     * Resolves a class by its erased fully qualified name, searching both the API sources and the
     * compile classpath (for example, `"android.Manifest.permission"` or
     * `"android.content.ContentProvider"`), or returns `null` if it cannot be resolved.
     */
    fun resolveClass(erasedName: String): ApiClass?

    /**
     * Resolves the declaration of [type] (when [type] represents a class or interface type) across
     * both the API sources and the compile classpath, or returns `null` if [type] is not a class
     * type or cannot be resolved.
     */
    fun resolveClass(type: ApiType): ApiClass?

    /**
     * Binds [annotation]'s attributes (including declared annotation defaults and nested
     * annotations) onto an instance of [clazz] using Metalava's cached annotation binder.
     *
     * Proxy classes with multiple constructors must mark the binding constructor with
     * [com.android.tools.metalava.api.model.binding.ApiBindingConstructor]. Constructor parameters
     * of type [ApiItem] (or a non-[ApiClass] subinterface) bind to [target]; parameters of type
     * [ApiClass] resolve via [resolveClass]. Missing required attributes, target mismatches, and
     * type mismatches are reported via [reportError] anchored at [target]; returns `null` if the
     * proxy cannot be instantiated.
     */
    fun <T : Any> bind(
        annotation: ApiAnnotation,
        target: ApiItem,
        clazz: Class<T>,
    ): T?

    /**
     * Returns a `{@link ...}` tag pointing to [field] if [field] is a valid documentation reference
     * from [from] in the active API surface, or invokes [onHidden] to produce fallback text (and
     * optionally report a diagnostic) otherwise.
     */
    fun linkToField(
        from: ApiItem,
        field: ApiField,
        onHidden: () -> String,
    ): String = linkToField(from, field, null, onHidden)

    /**
     * Returns a `{@link ...}` tag pointing to [field] with an optional display [label] if [field]
     * is a valid documentation reference from [from] in the active API surface, or invokes
     * [onHidden] to produce fallback text (and optionally report a diagnostic) otherwise.
     */
    fun linkToField(
        from: ApiItem,
        field: ApiField,
        label: String?,
        onHidden: () -> String,
    ): String

    /**
     * Returns a `{@link ...}` tag pointing to the class named [qualifiedClassName] if it resolves
     * and is a valid documentation reference from [from] in the active API surface, or invokes
     * [onHidden] to produce fallback text otherwise.
     */
    fun linkToClass(
        from: ApiItem,
        qualifiedClassName: String,
        onHidden: () -> String,
    ): String = linkToClass(from, qualifiedClassName, null, onHidden)

    /**
     * Returns a `{@link ...}` tag pointing to the class named [qualifiedClassName] with an optional
     * display [label] if it resolves and is a valid documentation reference from [from] in the
     * active API surface, or invokes [onHidden] to produce fallback text otherwise.
     */
    fun linkToClass(
        from: ApiItem,
        qualifiedClassName: String,
        label: String?,
        onHidden: () -> String,
    ): String

    /**
     * Returns a `{@link ...}` tag pointing to method [methodName] with [erasedParameterTypes]
     * (e.g., `listOf("int", "java.lang.String")`) on [qualifiedClassName] if it resolves and is a
     * valid documentation reference from [from] in the active API surface, or invokes [onHidden] to
     * produce fallback text otherwise.
     */
    fun linkToMethod(
        from: ApiItem,
        qualifiedClassName: String,
        methodName: String,
        erasedParameterTypes: List<String>,
        onHidden: () -> String,
    ): String =
        linkToMethod(from, qualifiedClassName, methodName, erasedParameterTypes, null, onHidden)

    /**
     * Returns a `{@link ...}` tag pointing to method [methodName] with [erasedParameterTypes] and
     * an optional display [label] on [qualifiedClassName] if it resolves and is a valid
     * documentation reference from [from] in the active API surface, or invokes [onHidden] to
     * produce fallback text otherwise.
     */
    fun linkToMethod(
        from: ApiItem,
        qualifiedClassName: String,
        methodName: String,
        erasedParameterTypes: List<String>,
        label: String?,
        onHidden: () -> String,
    ): String

    /**
     * Returns `true` if feature flag [flagName] (e.g., `"android.app.admin.flags.flag_name"`) is
     * reverted (disabled) in the active `<api-flags>` configuration, or `false` if the flag is
     * enabled/finalized or if no `<api-flags>` configuration was supplied (matching [ifFlag] and
     * [ifFlagBlock]). When `<api-flags>` is supplied, unknown flags follow the configured
     * unknown-flag action.
     */
    fun isFlagReverted(flagName: String): Boolean

    /**
     * Returns the `android:protectionLevel` declared for [permissionName] (for example, `"normal"`,
     * `"dangerous"`, or `"signature|privileged"`) in the `AndroidManifest.xml` file(s) supplied via
     * `--manifest`, or `null` if no manifest was configured or [permissionName] is not declared.
     *
     * Returns `""` if `<permission>` declares [permissionName] without an explicit
     * `android:protectionLevel` attribute.
     */
    fun permissionProtectionLevel(permissionName: String): String?

    /**
     * Returns the display label configured for [apiVersion] via `--api-version-label` (for example,
     * `"36.0"` to `"Baklava"`), or the normalized version string if no custom label is configured.
     *
     * If [apiVersion] is not a valid API version string, reports a plugin error anchored to the
     * item currently being processed and returns [apiVersion] unchanged.
     */
    fun apiVersionLabel(apiVersion: String): String

    /**
     * Returns the display label for unfinalized APIs (for example, active flagged changes targeting
     * the next release), as configured via `--api-version-label` for Metalava's unfinalized API
     * version placeholder (defaulting to `"10000"`).
     */
    fun unfinalizedApiVersionLabel(): String

    /**
     * Formats an inline conditional Javadoc directive (`{@if (flag(...)) { ... }}`) that emits
     * [thenDoc] only when [flagFieldRef] — a fully qualified Java flag constant reference (e.g.,
     * `"android.app.admin.flags.Flags.FLAG_NAME"`, unlike [isFlagReverted]'s `"pkg.flag_name"`) —
     * is enabled in the target surface.
     */
    fun ifFlag(flagFieldRef: String, thenDoc: String): String = ifFlag(flagFieldRef, thenDoc, null)

    /**
     * Formats an inline conditional Javadoc directive that emits [thenDoc] when [flagFieldRef]
     * (e.g., `"android.app.admin.flags.Flags.FLAG_NAME"`) is enabled and optional [elseDoc] when
     * reverted.
     */
    fun ifFlag(flagFieldRef: String, thenDoc: String, elseDoc: String?): String

    /**
     * Formats an inline conditional Javadoc directive (`{@if (surface("...")) { ... }}`) that emits
     * [thenDoc] only when generating documentation for [surfaceName].
     */
    fun ifSurface(surfaceName: String, thenDoc: String): String =
        ifSurface(surfaceName, thenDoc, null)

    /**
     * Formats an inline conditional Javadoc directive that emits [thenDoc] when generating
     * documentation for [surfaceName] and optional [elseDoc] for other surfaces.
     */
    fun ifSurface(surfaceName: String, thenDoc: String, elseDoc: String?): String

    /**
     * Formats a block-level conditional Javadoc directive (`@if (flag(...)) { ... }`) wrapping one
     * or more block tags in [thenTags] when [flagFieldRef] (e.g.,
     * `"android.app.admin.flags.Flags.FLAG_NAME"`) is enabled.
     */
    fun ifFlagBlock(flagFieldRef: String, thenTags: String): String =
        ifFlagBlock(flagFieldRef, thenTags, null)

    /**
     * Formats a block-level conditional Javadoc directive wrapping [thenTags] when [flagFieldRef]
     * (e.g., `"android.app.admin.flags.Flags.FLAG_NAME"`) is enabled and optional [elseTags] when
     * reverted.
     */
    fun ifFlagBlock(flagFieldRef: String, thenTags: String, elseTags: String?): String

    /**
     * Reports a custom diagnostic [issue] registered by this plugin's
     * [AnnotationDocPlugin.issueProvider], anchored to [target]'s source location.
     *
     * Unlike [reportError] and [reportWarning], [message] is reported as-is without a `[pluginId]`
     * prefix because [issue] already identifies the plugin-owned diagnostic. Effective severity,
     * `--error`/`--warning`/`--hide` overrides, XML `<issues>` configuration, baselines, and
     * `@SuppressWarnings`/`@SuppressLint` annotations are applied by Metalava's reporting pipeline.
     *
     * If [issue] was not declared by this plugin's [AnnotationDocPlugin.issueProvider], Metalava
     * reports a `DocPluginError` diagnostic instead.
     */
    fun report(issue: ApiIssue, target: ApiItem, message: String)

    /**
     * Reports a plugin error diagnostic anchored to [target]'s source location and prefixed with
     * this plugin's [AnnotationDocPlugin.id]. Fails the Metalava invocation unless downgraded via
     * severity configuration.
     */
    fun reportError(target: ApiItem, message: String)

    /**
     * Reports a non-fatal plugin warning diagnostic anchored to [target]'s source location and
     * prefixed with this plugin's [AnnotationDocPlugin.id].
     */
    fun reportWarning(target: ApiItem, message: String)
}

/**
 * Reified Kotlin convenience delegating to [DocLookupContext.bind].
 *
 * Compiles to a direct call to the non-inline [DocLookupContext.bind] method with `T::class.java`,
 * avoiding inline ABI fragility across Kotlin versions.
 */
inline fun <reified T : Any> DocLookupContext.bind(
    annotation: ApiAnnotation,
    target: ApiItem,
): T? = bind(annotation, target, T::class.java)
