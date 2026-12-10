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

package com.android.tools.metalava.annotation

import com.android.tools.metalava.model.ANDROIDX_ANNOTATION_PREFIX
import com.android.tools.metalava.model.ANDROIDX_FLOAT_RANGE
import com.android.tools.metalava.model.ANDROIDX_INT_RANGE
import com.android.tools.metalava.model.ANDROIDX_NONNULL
import com.android.tools.metalava.model.ANDROIDX_NULLABLE
import com.android.tools.metalava.model.ANDROID_ANNOTATION_PREFIX
import com.android.tools.metalava.model.ANDROID_FLAGGED_API
import com.android.tools.metalava.model.ANDROID_HIDE
import com.android.tools.metalava.model.ANDROID_NONNULL
import com.android.tools.metalava.model.ANDROID_NULLABLE
import com.android.tools.metalava.model.ANDROID_REQUIRES_FLAG
import com.android.tools.metalava.model.ANDROID_SDK_EXTENSION_API
import com.android.tools.metalava.model.ANDROID_SYSTEM_API
import com.android.tools.metalava.model.ANDROID_TEST_API
import com.android.tools.metalava.model.ANNOTATION_EXTERNAL
import com.android.tools.metalava.model.ANNOTATION_EXTERNAL_ONLY
import com.android.tools.metalava.model.ANNOTATION_IN_ALL_STUBS
import com.android.tools.metalava.model.ANNOTATION_SDK_STUBS_ONLY
import com.android.tools.metalava.model.ANNOTATION_SIGNATURE_ONLY
import com.android.tools.metalava.model.ANNOTATION_STUBS_ONLY
import com.android.tools.metalava.model.AnnotationItem
import com.android.tools.metalava.model.AnnotationTarget
import com.android.tools.metalava.model.BaseAnnotationManager
import com.android.tools.metalava.model.FilterPredicate
import com.android.tools.metalava.model.JAVA_LANG_ANNOTATION_TARGET
import com.android.tools.metalava.model.JAVA_LANG_DEPRECATED
import com.android.tools.metalava.model.JAVA_LANG_PREFIX
import com.android.tools.metalava.model.JVM_FIELD
import com.android.tools.metalava.model.JVM_NAME
import com.android.tools.metalava.model.JVM_STATIC
import com.android.tools.metalava.model.KOTLIN_DEPRECATED
import com.android.tools.metalava.model.KOTLIN_METADATA
import com.android.tools.metalava.model.MatchAllPredicate
import com.android.tools.metalava.model.NO_ANNOTATION_TARGETS
import com.android.tools.metalava.model.RECENTLY_NONNULL
import com.android.tools.metalava.model.RECENTLY_NULLABLE
import com.android.tools.metalava.model.TypedefMode
import com.android.tools.metalava.model.api.ApiSurfaceSelector
import com.android.tools.metalava.model.api.flags.ApiFlag
import com.android.tools.metalava.model.api.flags.ApiFlags
import com.android.tools.metalava.model.isNonNullAnnotation
import com.android.tools.metalava.model.isNullableAnnotation

/**
 * [BaseAnnotationManager] specialization applying Metalava's Android/AndroidX annotation
 * normalization and target-selection policies.
 */
class DefaultAnnotationManager(private val config: Config = Config()) :
    BaseAnnotationManager(
        apiSurfaceSelector = config.apiSurfaceSelector,
        apiFlags = config.apiFlags,
        suppressCompatibilityMetaAnnotations = config.suppressCompatibilityMetaAnnotations,
        typedefMode = config.typedefMode,
        annotationClassPredicate = config.annotationClassPredicate,
    ) {

    data class Config(
        val passThroughAnnotations: Set<String> = emptySet(),
        val apiSurfaceSelector: ApiSurfaceSelector = ApiSurfaceSelector(),
        val suppressCompatibilityMetaAnnotations: Set<String> = emptySet(),
        val excludeAnnotations: Set<String> = emptySet(),
        val typedefMode: TypedefMode = TypedefMode.NONE,

        /**
         * Predicate used to determine whether an annotation class is part of the API surface.
         *
         * When computing annotation targets, if the resolved annotation class does not match this
         * predicate, the annotation is excluded (yielding [NO_ANNOTATION_TARGETS]) unless it is a
         * typedef annotation and [typedefMode] is not [TypedefMode.NONE].
         */
        val annotationClassPredicate: FilterPredicate = MatchAllPredicate,

        /**
         * The set of available [ApiFlag]s.
         *
         * If this is `null` then no [ApiFlag]s have been provided, otherwise it contains an
         * [ApiFlag] for every provided flag and will use a default for any others.
         */
        val apiFlags: ApiFlags? = null,

        /** Configured settings for annotation classes and package prefixes. */
        val annotationClassSettings: AnnotationClassSettings = AnnotationClassSettings.EMPTY,
    )

    /** The set of all annotation names that should be preserved during normalization. */
    private val annotationNamesToPreserveDuringNormalization = buildSet {
        // Add all the annotations specifically configured to be passed through.
        addAll(config.passThroughAnnotations)

        // Add all the annotations used for API surface selection.
        addAll(apiSurfaceSelector.annotationNames)
    }

    override fun normalizeInputName(qualifiedName: String): String? {
        if (preserveAnnotationDuringNormalization(qualifiedName)) {
            return qualifiedName
        }

        if (config.excludeAnnotations.contains(qualifiedName)) {
            return null
        }

        when (qualifiedName) {
            // Resource annotations
            "android.annotation.AnimRes" -> return "androidx.annotation.AnimRes"
            "android.annotation.AnimatorRes" -> return "androidx.annotation.AnimatorRes"
            "android.annotation.AnyRes" -> return "androidx.annotation.AnyRes"
            "android.annotation.ArrayRes" -> return "androidx.annotation.ArrayRes"
            "android.annotation.AttrRes" -> return "androidx.annotation.AttrRes"
            "android.annotation.BoolRes" -> return "androidx.annotation.BoolRes"
            "android.annotation.ColorRes" -> return "androidx.annotation.ColorRes"
            "android.annotation.DimenRes" -> return "androidx.annotation.DimenRes"
            "android.annotation.DrawableRes" -> return "androidx.annotation.DrawableRes"
            "android.annotation.FontRes" -> return "androidx.annotation.FontRes"
            "android.annotation.FractionRes" -> return "androidx.annotation.FractionRes"
            "android.annotation.IdRes" -> return "androidx.annotation.IdRes"
            "android.annotation.IntegerRes" -> return "androidx.annotation.IntegerRes"
            "android.annotation.InterpolatorRes" -> return "androidx.annotation.InterpolatorRes"
            "android.annotation.LayoutRes" -> return "androidx.annotation.LayoutRes"
            "android.annotation.MenuRes" -> return "androidx.annotation.MenuRes"
            "android.annotation.PluralsRes" -> return "androidx.annotation.PluralsRes"
            "android.annotation.RawRes" -> return "androidx.annotation.RawRes"
            "android.annotation.StringRes" -> return "androidx.annotation.StringRes"
            "android.annotation.StyleRes" -> return "androidx.annotation.StyleRes"
            "android.annotation.StyleableRes" -> return "androidx.annotation.StyleableRes"
            "android.annotation.TransitionRes" -> return "androidx.annotation.TransitionRes"
            "android.annotation.XmlRes" -> return "androidx.annotation.XmlRes"

            // Threading
            "android.annotation.AnyThread" -> return "androidx.annotation.AnyThread"
            "android.annotation.BinderThread" -> return "androidx.annotation.BinderThread"
            "android.annotation.MainThread" -> return "androidx.annotation.MainThread"
            "android.annotation.UiThread" -> return "androidx.annotation.UiThread"
            "android.annotation.WorkerThread" -> return "androidx.annotation.WorkerThread"

            // Colors
            "android.annotation.ColorInt" -> return "androidx.annotation.ColorInt"
            "android.annotation.ColorLong" -> return "androidx.annotation.ColorLong"
            "android.annotation.HalfFloat" -> return "androidx.annotation.HalfFloat"

            // Ranges and sizes
            "android.annotation.FloatRange" -> return ANDROIDX_FLOAT_RANGE
            "android.annotation.IntRange" -> return ANDROIDX_INT_RANGE
            "android.annotation.Size" -> return "androidx.annotation.Size"
            "android.annotation.Px" -> return "androidx.annotation.Px"
            "android.annotation.Dimension" -> return "androidx.annotation.Dimension"

            // Environments
            "android.annotation.RestrictedForEnvironment" ->
                return "androidx.annotation.RestrictedForEnvironment"

            // Null
            // Preserve recently/newly nullable annotation as they need to be passed through to
            // stubs. They will be treated as nullable/non-null just as if they were mapped to
            // ANDROIDX_NULLABLE or ANDROIDX_NONNULL.
            RECENTLY_NULLABLE -> return qualifiedName
            RECENTLY_NONNULL -> return qualifiedName

            // Normalize the known nullable annotations to ANDROIDX_NULLABLE
            ANDROIDX_NULLABLE,
            ANDROID_NULLABLE,
            "libcore.util.Nullable",
            "org.jetbrains.annotations.Nullable" -> return ANDROIDX_NULLABLE

            // Normalize the known non-null annotations to ANDROIDX_NONNULL
            ANDROIDX_NONNULL,
            ANDROID_NONNULL,
            "libcore.util.NonNull",
            "org.jetbrains.annotations.NotNull" -> return ANDROIDX_NONNULL

            // Typedefs
            "android.annotation.IntDef" -> return "androidx.annotation.IntDef"
            "android.annotation.StringDef" -> return "androidx.annotation.StringDef"
            "android.annotation.LongDef" -> return "androidx.annotation.LongDef"

            // Context Types
            "android.annotation.UiContext" -> return "androidx.annotation.UiContext"
            "android.annotation.DisplayContext" -> return "androidx.annotation.DisplayContext"
            "android.annotation.NonUiContext" -> return "androidx.annotation.NonUiContext"

            // Misc
            "android.annotation.CallSuper" -> return "androidx.annotation.CallSuper"
            "android.annotation.CheckResult" -> return "androidx.annotation.CheckResult"
            "android.annotation.Discouraged" -> return "androidx.annotation.Discouraged"
            "android.annotation.RequiresPermission" ->
                return "androidx.annotation.RequiresPermission"
            "android.annotation.RequiresPermission.Read" ->
                return "androidx.annotation.RequiresPermission.Read"
            "android.annotation.RequiresPermission.Write" ->
                return "androidx.annotation.RequiresPermission.Write"

            // These aren't support annotations, but could/should be:
            "android.annotation.CurrentTimeMillisLong",
            "android.annotation.DurationMicrosLong",
            "android.annotation.DurationMillisLong",
            "android.annotation.ElapsedRealtimeLong",
            "android.annotation.UserIdInt",
            "android.annotation.BytesLong",

            // These aren't support annotations
            "android.annotation.AppIdInt",
            "android.annotation.SuppressAutoDoc",
            ANDROID_SYSTEM_API,
            ANDROID_TEST_API,
            "android.annotation.CallbackExecutor",
            "android.annotation.Condemned",
            ANDROID_HIDE,
            "android.annotation.Widget" -> return qualifiedName

            // Included for analysis, but should not be exported:
            "android.annotation.BroadcastBehavior",
            "android.annotation.SdkConstant",
            "android.annotation.RequiresFeature",
            "android.annotation.SystemService" -> return qualifiedName

            // Should not be mapped to a different package name:
            "android.annotation.TargetApi",
            "android.annotation.SuppressLint" -> return qualifiedName
            ANDROID_FLAGGED_API,
            ANDROID_SDK_EXTENSION_API -> return qualifiedName

            // This implementation only annotation shouldn't be used by metalava at all.
            "dalvik.annotation.codegen.CovariantReturnType" -> return null
            else -> {
                // Some new annotations added to the platform: assume they are support
                // annotations?
                return when {
                    // Other third party nullness annotations?
                    isNullableAnnotation(qualifiedName) -> ANDROIDX_NULLABLE
                    isNonNullAnnotation(qualifiedName) -> ANDROIDX_NONNULL

                    // AndroidX annotations are all included, as is the built-in stuff like
                    // @Retention
                    qualifiedName.startsWith(ANDROIDX_ANNOTATION_PREFIX) -> qualifiedName
                    qualifiedName.startsWith(JAVA_LANG_PREFIX) -> qualifiedName

                    // Unknown Android platform annotations
                    qualifiedName.startsWith(ANDROID_ANNOTATION_PREFIX) -> {
                        qualifiedName
                    }

                    // Ravenwood annotations are meaningless to Metalava.
                    qualifiedName.startsWith("android.ravenwood.") -> null

                    // Keep any other unknown annotations.
                    else -> qualifiedName
                }
            }
        }
    }

    override fun normalizeOutputName(qualifiedName: String, target: AnnotationTarget): String {
        if (preserveAnnotationDuringNormalization(qualifiedName)) {
            return qualifiedName
        }

        when (qualifiedName) {
            ANDROIDX_NULLABLE ->
                return if (target == AnnotationTarget.SDK_STUBS_FILE) ANDROID_NULLABLE
                else qualifiedName
            ANDROIDX_NONNULL ->
                return if (target == AnnotationTarget.SDK_STUBS_FILE) ANDROID_NONNULL
                else qualifiedName
            RECENTLY_NULLABLE ->
                return if (target == AnnotationTarget.SDK_STUBS_FILE) qualifiedName
                else ANDROIDX_NULLABLE
            RECENTLY_NONNULL ->
                return if (target == AnnotationTarget.SDK_STUBS_FILE) qualifiedName
                else ANDROIDX_NONNULL
        }

        return qualifiedName
    }

    /**
     * Returns `true` if [qualifiedName] should be preserved unchanged by [normalizeInputName] and
     * [normalizeOutputName].
     */
    private fun preserveAnnotationDuringNormalization(qualifiedName: String) =
        annotationNamesToPreserveDuringNormalization.contains(qualifiedName)

    /**
     * Targets for type def annotations, i.e. `@IntDef` and `@StringDef` annotated annotations.
     *
     * Depends on the [DefaultAnnotationManager.Config.typedefMode].
     */
    private val typedefAnnotationTargets =
        if (
            config.typedefMode == TypedefMode.INLINE || config.typedefMode == TypedefMode.NONE
        ) // just here for compatibility purposes
         ANNOTATION_EXTERNAL
        else ANNOTATION_EXTERNAL_ONLY

    /** Settings for annotation classes and package prefixes. */
    private val annotationClassSettings: AnnotationClassSettings =
        AnnotationClassSettings.build {
            for ((name, targets) in DEFAULT_ANNOTATION_CLASS_TARGETS) {
                put(name, AnnotationClassProperties(targets = targets))
            }
            // The typedef annotations are special: they should not be in the signature
            // files, but we want to include them in the external annotations file such that
            // tools can enforce them.
            val typedefProperties = AnnotationClassProperties(targets = typedefAnnotationTargets)
            for (name in TYPEDEF_ANNOTATION_NAMES) {
                put(name, typedefProperties)
            }
            putAll(config.annotationClassSettings)
        }

    override fun computeTargets(annotation: AnnotationItem): Set<AnnotationTarget> {
        val qualifiedName = annotation.qualifiedName
        if (config.passThroughAnnotations.contains(qualifiedName)) {
            return ANNOTATION_IN_ALL_STUBS
        }
        if (qualifiedName == ANDROID_REQUIRES_FLAG || qualifiedName == ANDROID_FLAGGED_API) {
            return annotation.apiFlag?.annotationTargets ?: ANNOTATION_IN_ALL_STUBS
        }

        val targets = annotationClassSettings[qualifiedName]?.targets
        if (targets != null) {
            return targets
        }

        if (qualifiedName.startsWith("android.annotation.")) {
            // internal annotations not mapped to androidx: things like @SystemApi. Skip from
            // stubs, external annotations, signature files, etc.
            return NO_ANNOTATION_TARGETS
        }

        if (qualifiedName.startsWith("android.processor.devicepolicy.")) {
            // We don't want to export device policy definition annotations.
            // Skip them from checking into the API signature, external
            // annotations, stubs, etc.
            return NO_ANNOTATION_TARGETS
        }

        // Determine the retention of the annotation: source retention annotations go
        // in the external annotations file, class and runtime annotations go in
        // the stubs files (except for the androidx annotations which are not included
        // in the SDK and therefore cannot be referenced from it due to apt's unfortunate
        // habit of loading all annotation classes it encounters.)

        if (qualifiedName.startsWith("androidx.annotation.")) {
            return ANNOTATION_EXTERNAL
        }

        return super.computeTargets(annotation)
    }

    companion object {
        private val TYPEDEF_ANNOTATION_NAMES =
            setOf(
                "android.annotation.IntDef",
                "androidx.annotation.IntDef",
                "android.annotation.StringDef",
                "androidx.annotation.StringDef",
                "android.annotation.LongDef",
                "androidx.annotation.LongDef",
            )

        private val DEFAULT_ANNOTATION_CLASS_TARGETS =
            buildMap<String, Set<AnnotationTarget>> {
                // Not directly API relevant
                put("android.view.ViewDebug.ExportedProperty", ANNOTATION_STUBS_ONLY)
                put("android.view.ViewDebug.CapturedViewProperty", ANNOTATION_STUBS_ONLY)

                // Retained in the sdk/jar stub source code so that SdkConstant files can be
                // extracted from those. This is useful for modularizing the main SDK stubs without
                // having to add a separate module SDK artifact for sdk constants.
                put("android.annotation.SdkConstant", ANNOTATION_SDK_STUBS_ONLY)

                put(ANDROID_SDK_EXTENSION_API, ANNOTATION_SIGNATURE_ONLY)

                put("android.annotation.RestrictedForEnvironment", ANNOTATION_EXTERNAL)

                // Skip known annotations that we (a) never want in external annotations and (b) we
                // are specially overwriting anyway in the stubs (and which are (c) not API
                // significant)
                val noAnnotationTargets =
                    listOf(
                        "com.android.modules.annotation.MinSdk",
                        "java.lang.annotation.Native",
                        "java.lang.SuppressWarnings",
                        "java.lang.Override",
                        "kotlin.Suppress",
                        "androidx.annotation.experimental.UseExperimental",
                        "androidx.annotation.OptIn",
                        "kotlin.UseExperimental",
                        "kotlin.OptIn",
                        // These optimization-related annotations shouldn't be exported.
                        "dalvik.annotation.optimization.CriticalNative",
                        "dalvik.annotation.optimization.FastNative",
                        "dalvik.annotation.optimization.NeverCompile",
                        "dalvik.annotation.optimization.NeverInline",
                        "dalvik.annotation.optimization.ReachabilitySensitive",
                        // TODO(aurimas): consider using annotation directly instead of modifiers
                        KOTLIN_DEPRECATED,
                        JAVA_LANG_DEPRECATED, // tracked separately as a pseudo-modifier
                        // Metalava already tracks all the methods that get generated due to these
                        // annotations.
                        "kotlin.jvm.JvmOverloads",
                        JVM_FIELD,
                        JVM_STATIC,
                        KOTLIN_METADATA,
                        JVM_NAME,
                    )
                for (name in noAnnotationTargets) {
                    put(name, NO_ANNOTATION_TARGETS)
                }

                // Below this we perform the correct lookup: check API predicate, and
                // check that retention is class or runtime, but we've hardcoded the answers here
                // for some common annotations.
                val inAllStubs =
                    listOf(
                        "android.widget.RemoteViews.RemoteView",
                        "kotlin.annotation.Target",
                        "kotlin.annotation.Retention",
                        "kotlin.annotation.Repeatable",
                        "kotlin.annotation.MustBeDocumented",
                        "kotlin.DslMarker",
                        "kotlin.PublishedApi",
                        "kotlin.ExtensionFunctionType",
                        "java.lang.FunctionalInterface",
                        "java.lang.SafeVarargs",
                        "java.lang.annotation.Documented",
                        "java.lang.annotation.Inherited",
                        "java.lang.annotation.Repeatable",
                        "java.lang.annotation.Retention",
                        JAVA_LANG_ANNOTATION_TARGET,
                        // @android.annotation.Nullable and NonNullable specially recognized
                        // annotations by the Kotlin compiler 1.3 and above: they always go in the
                        // stubs.
                        ANDROID_NULLABLE,
                        ANDROID_NONNULL,
                        ANDROIDX_NULLABLE,
                        ANDROIDX_NONNULL,
                        // @RecentlyNullable and @RecentlyNonNull are specially recognized
                        // annotations by the Kotlin compiler: they always go in the stubs.
                        RECENTLY_NULLABLE,
                        RECENTLY_NONNULL,
                    )
                for (name in inAllStubs) {
                    put(name, ANNOTATION_IN_ALL_STUBS)
                }
            }
    }
}
