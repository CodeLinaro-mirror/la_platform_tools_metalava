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

package com.android.tools.metalava.api.model

/**
 * Extensible constant class representing the nullability of an [ApiType].
 *
 * Modeled as a closed-constructor constant class rather than an `enum class` so additional
 * nullability states can be introduced without breaking exhaustive `when` or `switch` statements in
 * callers.
 */
class ApiNullability
private constructor(
    /** Canonical lowercase identifier for this nullability state (for example, `"nullable"`). */
    val name: String,
) {
    override fun toString(): String = name

    companion object {
        /** A type known to be non-null (annotated non-null, primitive, or Kotlin non-null). */
        @JvmField val NONNULL = ApiNullability("nonnull")

        /** A type known to be nullable (annotated nullable or Kotlin `?`). */
        @JvmField val NULLABLE = ApiNullability("nullable")

        /** A Java type with unspecified (platform) nullability (Kotlin `!`). */
        @JvmField val PLATFORM = ApiNullability("platform")

        /**
         * A type without defined nullability (for example, a wildcard type, an unannotated Kotlin
         * type variable with inherited nullability, or an unannotated streaming signature type).
         */
        @JvmField val UNDEFINED = ApiNullability("undefined")
    }
}
