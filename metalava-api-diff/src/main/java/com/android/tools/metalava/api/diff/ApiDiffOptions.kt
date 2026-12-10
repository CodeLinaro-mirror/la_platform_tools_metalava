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
) {
    /** Returns a [Builder] pre-populated with this instance's option values. */
    fun toBuilder(): Builder = Builder(oldApiName, newApiName)

    override fun equals(other: Any?): Boolean =
        this === other ||
            (other is ApiDiffOptions &&
                oldApiName == other.oldApiName &&
                newApiName == other.newApiName)

    override fun hashCode(): Int = Objects.hash(oldApiName, newApiName)

    override fun toString(): String =
        "ApiDiffOptions(oldApiName=$oldApiName, newApiName=$newApiName)"

    /** Mutable builder for constructing [ApiDiffOptions] from Java or Kotlin. */
    class Builder
    internal constructor(
        private var oldApiName: String,
        private var newApiName: String,
    ) {
        /** Sets the display name of the baseline/old API. */
        fun setOldApiName(oldApiName: String): Builder = apply { this.oldApiName = oldApiName }

        /** Sets the display name of the current/new API. */
        fun setNewApiName(newApiName: String): Builder = apply { this.newApiName = newApiName }

        /** Builds an immutable [ApiDiffOptions] instance. */
        fun build(): ApiDiffOptions =
            ApiDiffOptions(
                oldApiName = oldApiName,
                newApiName = newApiName,
            )
    }

    companion object {
        /** Creates a new [Builder] initialized with [oldApiName] and [newApiName]. */
        @JvmStatic
        fun builder(oldApiName: String, newApiName: String): Builder =
            Builder(oldApiName, newApiName)
    }
}
