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
 * Extensible constant class describing the semantic role of an [ApiParameter].
 *
 * Modeled as a closed-constructor constant class rather than an `enum class` so additional
 * parameter kinds can be introduced without breaking exhaustive `when` or `switch` statements in
 * callers.
 */
class ApiParameterKind
private constructor(
    /** Canonical lowercase identifier for this parameter kind (for example, `"receiver"`). */
    val name: String,
) {
    override fun toString(): String = name

    companion object {
        /** A regular formal value parameter. */
        @JvmField val VALUE = ApiParameterKind("value")

        /** Synthetic receiver parameter generated for a Kotlin extension function. */
        @JvmField val RECEIVER = ApiParameterKind("receiver")

        /** A Kotlin context parameter. */
        @JvmField val CONTEXT = ApiParameterKind("context")

        /** Synthetic continuation parameter generated for a Kotlin `suspend` function. */
        @JvmField val CONTINUATION = ApiParameterKind("continuation")
    }
}
