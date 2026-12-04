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
 * Extensible constant class describing the declaration kind of an [ApiClass].
 *
 * Modeled as a closed-constructor constant class rather than an `enum class` so additional class
 * kinds can be introduced without breaking exhaustive `when` or `switch` statements in callers.
 */
class ApiClassKind
private constructor(
    /** Signature keyword identifying this class kind (for example, `"class"` or `"@interface"`). */
    val name: String,
) {
    override fun toString(): String = name

    companion object {
        /** A regular class declaration. */
        @JvmField val CLASS = ApiClassKind("class")

        /** An interface declaration. */
        @JvmField val INTERFACE = ApiClassKind("interface")

        /** An enum class declaration. */
        @JvmField val ENUM = ApiClassKind("enum")

        /** An annotation type (`@interface` / `annotation class`) declaration. */
        @JvmField val ANNOTATION_TYPE = ApiClassKind("@interface")

        /** A Java record class declaration. */
        @JvmField val RECORD = ApiClassKind("record")

        /** A Kotlin `typealias` declaration. */
        @JvmField val TYPEALIAS = ApiClassKind("typealias")
    }
}
