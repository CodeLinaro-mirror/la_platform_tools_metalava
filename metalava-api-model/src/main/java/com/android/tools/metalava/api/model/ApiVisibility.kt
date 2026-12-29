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
 * Extensible constant class describing the visibility level of an [ApiItem].
 *
 * Modeled as a closed-constructor constant class rather than an `enum class` so additional
 * visibility levels can be introduced without breaking exhaustive `when` or `switch` statements in
 * callers.
 */
class ApiVisibility
private constructor(
    /** Human-readable name identifying this visibility (for example, `"public"`). */
    val name: String,
) {
    override fun toString(): String = name

    companion object {
        /** Accessible from any caller. */
        @JvmField val PUBLIC = ApiVisibility("public")

        /** Accessible from subclasses and same-package callers. */
        @JvmField val PROTECTED = ApiVisibility("protected")

        /** Accessible within the declaring Kotlin module (e.g. `@PublishedApi internal`). */
        @JvmField val INTERNAL = ApiVisibility("internal")

        /**
         * Accessible within the declaring package (also used as the default for formal parameters,
         * which carry no explicit visibility modifier).
         */
        @JvmField val PACKAGE_PRIVATE = ApiVisibility("package-private")

        /** Accessible only within the declaring class or file. */
        @JvmField val PRIVATE = ApiVisibility("private")
    }
}
