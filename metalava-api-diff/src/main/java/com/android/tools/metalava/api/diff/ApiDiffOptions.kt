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

import java.util.Objects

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

    /** When `true`, tracks `native` and `synchronized` modifier changes. */
    @get:JvmName("shouldTrackImplementationModifiers")
    val shouldTrackImplementationModifiers: Boolean,

    /**
     * When `true`, pairs a single removed and single added constructor or same-named method in the
     * same class as a signature change rather than separate removal and addition callbacks.
     */
    @get:JvmName("shouldMergeSingleSignatureChanges")
    val shouldMergeSingleSignatureChanges: Boolean,
) {
    /** Returns a [Builder] pre-populated with this instance's option values. */
    fun toBuilder(): Builder =
        Builder(oldApiName, newApiName)
            .setShouldTrackImplementationModifiers(shouldTrackImplementationModifiers)
            .setShouldMergeSingleSignatureChanges(shouldMergeSingleSignatureChanges)

    override fun equals(other: Any?): Boolean =
        this === other ||
            (other is ApiDiffOptions &&
                oldApiName == other.oldApiName &&
                newApiName == other.newApiName &&
                shouldTrackImplementationModifiers == other.shouldTrackImplementationModifiers &&
                shouldMergeSingleSignatureChanges == other.shouldMergeSingleSignatureChanges)

    override fun hashCode(): Int =
        Objects.hash(
            oldApiName,
            newApiName,
            shouldTrackImplementationModifiers,
            shouldMergeSingleSignatureChanges,
        )

    override fun toString(): String =
        "ApiDiffOptions(" +
            "oldApiName=$oldApiName, " +
            "newApiName=$newApiName, " +
            "shouldTrackImplementationModifiers=$shouldTrackImplementationModifiers, " +
            "shouldMergeSingleSignatureChanges=$shouldMergeSingleSignatureChanges)"

    /** Mutable builder for constructing [ApiDiffOptions] from Java or Kotlin. */
    class Builder
    internal constructor(
        private var oldApiName: String,
        private var newApiName: String,
    ) {
        private var shouldTrackImplementationModifiers: Boolean = false
        private var shouldMergeSingleSignatureChanges: Boolean = true

        /** Sets the display name of the baseline/old API. */
        fun setOldApiName(oldApiName: String): Builder = apply { this.oldApiName = oldApiName }

        /** Sets the display name of the current/new API. */
        fun setNewApiName(newApiName: String): Builder = apply { this.newApiName = newApiName }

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

        /** Builds an immutable [ApiDiffOptions] instance. */
        fun build(): ApiDiffOptions =
            ApiDiffOptions(
                oldApiName = oldApiName,
                newApiName = newApiName,
                shouldTrackImplementationModifiers = shouldTrackImplementationModifiers,
                shouldMergeSingleSignatureChanges = shouldMergeSingleSignatureChanges,
            )
    }

    companion object {
        /** Creates a new [Builder] initialized with [oldApiName] and [newApiName]. */
        @JvmStatic
        fun builder(oldApiName: String, newApiName: String): Builder =
            Builder(oldApiName, newApiName)
    }
}
