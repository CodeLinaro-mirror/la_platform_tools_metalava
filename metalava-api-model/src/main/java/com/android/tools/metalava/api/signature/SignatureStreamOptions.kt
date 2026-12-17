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

package com.android.tools.metalava.api.signature

import com.android.tools.metalava.api.model.ApiTargetLanguage
import java.util.Objects

/**
 * Immutable configuration options controlling how [SignatureReader] streams, filters, and merges
 * signature inputs.
 *
 * Construct instances via [builder] or [toBuilder], or reuse [DEFAULT]. Instances may be reused
 * concurrently across threads provided any predicate configured via [AnnotationMode.filtered] is
 * thread-safe.
 */
class SignatureStreamOptions
private constructor(
    /**
     * Controls which annotations are parsed into
     * [com.android.tools.metalava.api.model.ApiAnnotation] instances vs. skipped without allocating
     * objects.
     */
    val annotationMode: AnnotationMode,

    /**
     * Optional Metalava format specifier string (for example, `"2.0"`) assumed for legacy v1.0
     * signature files that omit a `// Signature format:` header.
     */
    val legacyFormatSpecifier: String?,

    /**
     * When `true`, allows wider surface files to change class-level modifiers on overlapping
     * classes instead of failing with [SignatureParseException].
     */
    @get:JvmName("shouldAllowClassModifierChanges") val shouldAllowClassModifierChanges: Boolean,

    /**
     * When non-null, drops declarations that do not target this [ApiTargetLanguage] before header
     * observation or delivery.
     */
    val requiredTargetLanguage: ApiTargetLanguage?,
) {
    /** Returns a [Builder] pre-populated with this instance's option values. */
    fun toBuilder(): Builder =
        Builder()
            .setAnnotationMode(annotationMode)
            .setLegacyFormatSpecifier(legacyFormatSpecifier)
            .setShouldAllowClassModifierChanges(shouldAllowClassModifierChanges)
            .setRequiredTargetLanguage(requiredTargetLanguage)

    override fun equals(other: Any?): Boolean =
        this === other ||
            (other is SignatureStreamOptions &&
                annotationMode == other.annotationMode &&
                legacyFormatSpecifier == other.legacyFormatSpecifier &&
                shouldAllowClassModifierChanges == other.shouldAllowClassModifierChanges &&
                requiredTargetLanguage == other.requiredTargetLanguage)

    override fun hashCode(): Int =
        Objects.hash(
            annotationMode,
            legacyFormatSpecifier,
            shouldAllowClassModifierChanges,
            requiredTargetLanguage,
        )

    override fun toString(): String =
        "SignatureStreamOptions(" +
            "annotationMode=$annotationMode, " +
            "legacyFormatSpecifier=$legacyFormatSpecifier, " +
            "shouldAllowClassModifierChanges=$shouldAllowClassModifierChanges, " +
            "requiredTargetLanguage=$requiredTargetLanguage)"

    /** Mutable builder for constructing [SignatureStreamOptions] from Java or Kotlin. */
    class Builder internal constructor() {
        private var annotationMode: AnnotationMode = AnnotationMode.ALL
        private var legacyFormatSpecifier: String? = null
        private var shouldAllowClassModifierChanges: Boolean = false
        private var requiredTargetLanguage: ApiTargetLanguage? = null

        /**
         * Sets the [AnnotationMode] controlling annotation parsing (default: [AnnotationMode.ALL]).
         */
        fun setAnnotationMode(annotationMode: AnnotationMode): Builder = apply {
            this.annotationMode = annotationMode
        }

        /**
         * Sets the fallback format specifier string (e.g. `"2.0"`) for headerless legacy v1.0
         * files, or `null` to require a header (default: `null`).
         */
        fun setLegacyFormatSpecifier(legacyFormatSpecifier: String?): Builder = apply {
            this.legacyFormatSpecifier = legacyFormatSpecifier
        }

        /**
         * Controls whether wider surface files may alter class modifiers on overlapping classes
         * (default: `false`).
         */
        fun setShouldAllowClassModifierChanges(
            shouldAllowClassModifierChanges: Boolean,
        ): Builder = apply {
            this.shouldAllowClassModifierChanges = shouldAllowClassModifierChanges
        }

        /**
         * Restricts emitted declarations to those targeting [requiredTargetLanguage], or `null` to
         * include all target languages (default: `null`).
         */
        fun setRequiredTargetLanguage(requiredTargetLanguage: ApiTargetLanguage?): Builder = apply {
            this.requiredTargetLanguage = requiredTargetLanguage
        }

        /** Builds an immutable [SignatureStreamOptions] from the configured values. */
        fun build(): SignatureStreamOptions =
            SignatureStreamOptions(
                annotationMode = annotationMode,
                legacyFormatSpecifier = legacyFormatSpecifier,
                shouldAllowClassModifierChanges = shouldAllowClassModifierChanges,
                requiredTargetLanguage = requiredTargetLanguage,
            )
    }

    companion object {
        /** Default options parsing all annotations and retaining all target languages. */
        @JvmField val DEFAULT: SignatureStreamOptions = Builder().build()

        /** Creates a new [Builder] initialized with default option values. */
        @JvmStatic fun builder(): Builder = Builder()
    }
}
