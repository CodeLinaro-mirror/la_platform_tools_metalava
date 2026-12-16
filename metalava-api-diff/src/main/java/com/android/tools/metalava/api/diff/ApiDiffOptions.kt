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

package com.android.tools.metalava.api.diff

import com.android.tools.metalava.api.model.ApiAnnotation
import com.android.tools.metalava.api.model.ApiTargetLanguage
import com.android.tools.metalava.api.reporter.ApiDiagnostic
import java.util.Objects
import java.util.function.Consumer
import java.util.function.Predicate

/**
 * Immutable configuration options controlling how [ApiDiffer.diff] compares two APIs.
 *
 * Construct instances via [builder] or [toBuilder].
 */
class ApiDiffOptions
private constructor(
    /** Display name for the baseline/old API. */
    val oldApiName: String,

    /** Display name for the current/new API. */
    val newApiName: String,

    /** Predicate selecting annotations included in annotation diffs. */
    val annotationFilter: Predicate<ApiAnnotation>,

    /** Optional predicate over package qualified names; excluded packages omit diffs and counts. */
    val packageFilter: Predicate<String>?,

    /**
     * Optional predicate over class and type alias qualified names; excluded classes and type
     * aliases omit diffs and counts.
     */
    val classFilter: Predicate<String>?,

    /**
     * Optional target language that classes, type aliases, and members must support to be included
     * in diffs (for example, [ApiTargetLanguage.JAVA] excludes Kotlin-only type aliases and
     * properties).
     */
    val requiredTargetLanguage: ApiTargetLanguage?,

    /** When `true`, tracks annotation additions, removals, and attribute changes. */
    @get:JvmName("shouldTrackAnnotations") val shouldTrackAnnotations: Boolean,

    /**
     * When `true`, tracks type nullability changes on return types, parameters, properties
     * (including extension receivers and context parameters), fields, type aliases, type parameter
     * bounds, and supertype/interface type arguments.
     */
    @get:JvmName("shouldTrackNullability") val shouldTrackNullability: Boolean,

    /** When `true`, tracks `native` and `synchronized` modifier changes. */
    @get:JvmName("shouldTrackImplementationModifiers")
    val shouldTrackImplementationModifiers: Boolean,

    /**
     * When `true`, pairs a single removed and single added constructor or same-named method in the
     * same class as a signature change rather than separate removal and addition callbacks.
     */
    @get:JvmName("shouldMergeSingleSignatureChanges")
    val shouldMergeSingleSignatureChanges: Boolean,

    /** When `true` (and [shouldTrackAnnotations] is `true`), tracks package-level annotations. */
    @get:JvmName("shouldTrackPackageAnnotations") val shouldTrackPackageAnnotations: Boolean,

    /** When `true`, compares documentation comments when backing codebases carry them. */
    @get:JvmName("shouldTrackDocChanges") val shouldTrackDocChanges: Boolean,

    /**
     * When `true`, matches locally added or removed methods, properties, and fields against
     * inherited supertype members and reports transitions via `inheritanceChange`.
     */
    @get:JvmName("shouldTrackInheritedMembers") val shouldTrackInheritedMembers: Boolean,

    /**
     * When `true`, tracks public parameter name changes
     * ([com.android.tools.metalava.api.model.ApiParameter.publicName]) on matched constructors,
     * methods, and property context parameters (default: `false`).
     */
    @get:JvmName("shouldTrackParameterNames") val shouldTrackParameterNames: Boolean,

    /**
     * Optional callback receiving structured diagnostics for recoverable errors encountered during
     * diffing (such as malformed lazy annotation attribute, default, or constant field values).
     *
     * When `null` (default), recoverable value evaluation errors are rethrown; when non-null, they
     * are reported here with the owning item's detached location and raw-text comparison is used as
     * a fallback so diffing continues.
     */
    val diagnosticHandler: Consumer<ApiDiagnostic>?,
) {
    /** Returns a [Builder] pre-populated with this instance's option values. */
    fun toBuilder(): Builder =
        Builder(oldApiName, newApiName)
            .setAnnotationFilter(annotationFilter)
            .setPackageFilter(packageFilter)
            .setClassFilter(classFilter)
            .setRequiredTargetLanguage(requiredTargetLanguage)
            .setShouldTrackAnnotations(shouldTrackAnnotations)
            .setShouldTrackNullability(shouldTrackNullability)
            .setShouldTrackImplementationModifiers(shouldTrackImplementationModifiers)
            .setShouldMergeSingleSignatureChanges(shouldMergeSingleSignatureChanges)
            .setShouldTrackPackageAnnotations(shouldTrackPackageAnnotations)
            .setShouldTrackDocChanges(shouldTrackDocChanges)
            .setShouldTrackInheritedMembers(shouldTrackInheritedMembers)
            .setShouldTrackParameterNames(shouldTrackParameterNames)
            .setDiagnosticHandler(diagnosticHandler)

    override fun equals(other: Any?): Boolean =
        this === other ||
            (other is ApiDiffOptions &&
                oldApiName == other.oldApiName &&
                newApiName == other.newApiName &&
                annotationFilter == other.annotationFilter &&
                packageFilter == other.packageFilter &&
                classFilter == other.classFilter &&
                requiredTargetLanguage == other.requiredTargetLanguage &&
                shouldTrackAnnotations == other.shouldTrackAnnotations &&
                shouldTrackNullability == other.shouldTrackNullability &&
                shouldTrackImplementationModifiers == other.shouldTrackImplementationModifiers &&
                shouldMergeSingleSignatureChanges == other.shouldMergeSingleSignatureChanges &&
                shouldTrackPackageAnnotations == other.shouldTrackPackageAnnotations &&
                shouldTrackDocChanges == other.shouldTrackDocChanges &&
                shouldTrackInheritedMembers == other.shouldTrackInheritedMembers &&
                shouldTrackParameterNames == other.shouldTrackParameterNames &&
                diagnosticHandler == other.diagnosticHandler)

    override fun hashCode(): Int =
        Objects.hash(
            oldApiName,
            newApiName,
            annotationFilter,
            packageFilter,
            classFilter,
            requiredTargetLanguage,
            shouldTrackAnnotations,
            shouldTrackNullability,
            shouldTrackImplementationModifiers,
            shouldMergeSingleSignatureChanges,
            shouldTrackPackageAnnotations,
            shouldTrackDocChanges,
            shouldTrackInheritedMembers,
            shouldTrackParameterNames,
            diagnosticHandler,
        )

    override fun toString(): String =
        "ApiDiffOptions(" +
            "oldApiName=$oldApiName, " +
            "newApiName=$newApiName, " +
            "annotationFilter=$annotationFilter, " +
            "packageFilter=$packageFilter, " +
            "classFilter=$classFilter, " +
            "requiredTargetLanguage=$requiredTargetLanguage, " +
            "shouldTrackAnnotations=$shouldTrackAnnotations, " +
            "shouldTrackNullability=$shouldTrackNullability, " +
            "shouldTrackImplementationModifiers=$shouldTrackImplementationModifiers, " +
            "shouldMergeSingleSignatureChanges=$shouldMergeSingleSignatureChanges, " +
            "shouldTrackPackageAnnotations=$shouldTrackPackageAnnotations, " +
            "shouldTrackDocChanges=$shouldTrackDocChanges, " +
            "shouldTrackInheritedMembers=$shouldTrackInheritedMembers, " +
            "shouldTrackParameterNames=$shouldTrackParameterNames, " +
            "diagnosticHandler=$diagnosticHandler)"

    /** Mutable builder for constructing [ApiDiffOptions] from Java or Kotlin. */
    class Builder
    internal constructor(
        private var oldApiName: String,
        private var newApiName: String,
    ) {
        private var annotationFilter: Predicate<ApiAnnotation> = DEFAULT_ANNOTATION_FILTER
        private var packageFilter: Predicate<String>? = null
        private var classFilter: Predicate<String>? = null
        private var requiredTargetLanguage: ApiTargetLanguage? = null
        private var shouldTrackAnnotations: Boolean = true
        private var shouldTrackNullability: Boolean = true
        private var shouldTrackImplementationModifiers: Boolean = false
        private var shouldMergeSingleSignatureChanges: Boolean = true
        private var shouldTrackPackageAnnotations: Boolean = true
        private var shouldTrackDocChanges: Boolean = false
        private var shouldTrackInheritedMembers: Boolean = true
        private var shouldTrackParameterNames: Boolean = false
        private var diagnosticHandler: Consumer<ApiDiagnostic>? = null

        /** Sets the display name of the baseline/old API. */
        fun setOldApiName(oldApiName: String): Builder = apply { this.oldApiName = oldApiName }

        /** Sets the display name of the current/new API. */
        fun setNewApiName(newApiName: String): Builder = apply { this.newApiName = newApiName }

        /**
         * Sets the predicate selecting annotations included in annotation diffs (default:
         * [DEFAULT_ANNOTATION_FILTER]).
         */
        fun setAnnotationFilter(annotationFilter: Predicate<ApiAnnotation>): Builder = apply {
            this.annotationFilter = annotationFilter
        }

        /**
         * Sets an optional predicate over package qualified names, or `null` to include all
         * packages (default: `null`).
         */
        fun setPackageFilter(packageFilter: Predicate<String>?): Builder = apply {
            this.packageFilter = packageFilter
        }

        /**
         * Sets an optional predicate over class and type alias qualified names, or `null` to
         * include all classes and type aliases (default: `null`).
         */
        fun setClassFilter(classFilter: Predicate<String>?): Builder = apply {
            this.classFilter = classFilter
        }

        /**
         * Restricts diffing and counts to classes, type aliases, and members supporting
         * [requiredTargetLanguage] (for example, [ApiTargetLanguage.JAVA] excludes Kotlin-only type
         * aliases and properties), or `null` to include all target languages (default: `null`).
         */
        fun setRequiredTargetLanguage(requiredTargetLanguage: ApiTargetLanguage?): Builder = apply {
            this.requiredTargetLanguage = requiredTargetLanguage
        }

        /** Controls whether annotation changes are tracked (default: `true`). */
        fun setShouldTrackAnnotations(shouldTrackAnnotations: Boolean): Builder = apply {
            this.shouldTrackAnnotations = shouldTrackAnnotations
        }

        /** Controls whether type nullability changes are tracked (default: `true`). */
        fun setShouldTrackNullability(shouldTrackNullability: Boolean): Builder = apply {
            this.shouldTrackNullability = shouldTrackNullability
        }

        /**
         * Controls whether `native` and `synchronized` modifier changes are tracked (default:
         * `false`).
         */
        fun setShouldTrackImplementationModifiers(
            shouldTrackImplementationModifiers: Boolean,
        ): Builder = apply {
            this.shouldTrackImplementationModifiers = shouldTrackImplementationModifiers
        }

        /**
         * Controls whether a single removed and single added constructor or same-named method in
         * the same class are merged into one changed callback (default: `true`).
         */
        fun setShouldMergeSingleSignatureChanges(
            shouldMergeSingleSignatureChanges: Boolean,
        ): Builder = apply {
            this.shouldMergeSingleSignatureChanges = shouldMergeSingleSignatureChanges
        }

        /** Controls whether package-level annotation changes are tracked (default: `true`). */
        fun setShouldTrackPackageAnnotations(shouldTrackPackageAnnotations: Boolean): Builder =
            apply {
                this.shouldTrackPackageAnnotations = shouldTrackPackageAnnotations
            }

        /** Controls whether documentation changes are tracked (default: `false`). */
        fun setShouldTrackDocChanges(shouldTrackDocChanges: Boolean): Builder = apply {
            this.shouldTrackDocChanges = shouldTrackDocChanges
        }

        /**
         * Controls whether locally added or removed methods, properties, and fields are matched
         * against inherited supertype members (default: `true`).
         */
        fun setShouldTrackInheritedMembers(shouldTrackInheritedMembers: Boolean): Builder = apply {
            this.shouldTrackInheritedMembers = shouldTrackInheritedMembers
        }

        /**
         * Controls whether public parameter name changes (`publicName`) are tracked on matched
         * constructors, methods, and property context parameters (default: `false`).
         */
        fun setShouldTrackParameterNames(shouldTrackParameterNames: Boolean): Builder = apply {
            this.shouldTrackParameterNames = shouldTrackParameterNames
        }

        /**
         * Sets an optional callback for recoverable diagnostics encountered during diffing, or
         * `null` to rethrow value evaluation errors (default: `null`).
         */
        fun setDiagnosticHandler(diagnosticHandler: Consumer<ApiDiagnostic>?): Builder = apply {
            this.diagnosticHandler = diagnosticHandler
        }

        /** Builds an immutable [ApiDiffOptions] instance. */
        fun build(): ApiDiffOptions =
            ApiDiffOptions(
                oldApiName = oldApiName,
                newApiName = newApiName,
                annotationFilter = annotationFilter,
                packageFilter = packageFilter,
                classFilter = classFilter,
                requiredTargetLanguage = requiredTargetLanguage,
                shouldTrackAnnotations = shouldTrackAnnotations,
                shouldTrackNullability = shouldTrackNullability,
                shouldTrackImplementationModifiers = shouldTrackImplementationModifiers,
                shouldMergeSingleSignatureChanges = shouldMergeSingleSignatureChanges,
                shouldTrackPackageAnnotations = shouldTrackPackageAnnotations,
                shouldTrackDocChanges = shouldTrackDocChanges,
                shouldTrackInheritedMembers = shouldTrackInheritedMembers,
                shouldTrackParameterNames = shouldTrackParameterNames,
                diagnosticHandler = diagnosticHandler,
            )
    }

    companion object {
        private val DEFAULT_EXCLUDED_NULLABILITY_ANNOTATIONS =
            setOf(
                "androidx.annotation.NonNull",
                "androidx.annotation.Nullable",
                "androidx.annotation.RecentlyNonNull",
                "androidx.annotation.RecentlyNullable",
                "android.annotation.NonNull",
                "android.annotation.Nullable",
                "org.jetbrains.annotations.NotNull",
                "org.jetbrains.annotations.Nullable",
                "org.jspecify.annotations.NonNull",
                "org.jspecify.annotations.Nullable",
                "javax.annotation.Nonnull",
                "javax.annotation.Nullable",
                "libcore.util.NonNull",
                "libcore.util.Nullable",
            )

        /**
         * Default annotation filter accepting all annotations except common nullability markers and
         * bare or `forRemoval`-only `@java.lang.Deprecated` annotations (which are represented by
         * dedicated change fields on [ApiModifierChanges]). Attributed `@java.lang.Deprecated(since
         * = ...)` and `@kotlin.Deprecated` annotations are included.
         */
        @JvmField
        val DEFAULT_ANNOTATION_FILTER: Predicate<ApiAnnotation> = Predicate { annotation ->
            val qualifiedName = annotation.qualifiedName
            when {
                qualifiedName in DEFAULT_EXCLUDED_NULLABILITY_ANNOTATIONS -> false
                qualifiedName == "java.lang.Deprecated" ->
                    annotation.explicitAttributes.keys.any { it != "forRemoval" }
                else -> true
            }
        }

        /** Creates a new [Builder] initialized with [oldApiName] and [newApiName]. */
        @JvmStatic
        fun builder(oldApiName: String, newApiName: String): Builder =
            Builder(oldApiName, newApiName)
    }
}
