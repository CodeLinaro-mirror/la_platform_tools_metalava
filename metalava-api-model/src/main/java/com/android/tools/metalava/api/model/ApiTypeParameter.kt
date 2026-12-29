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

/** Read-only view of a generic type parameter declaration (e.g. `T extends Comparable<T>`). */
interface ApiTypeParameter {
    /** Simple name of this type parameter (e.g. `"T"`). */
    val name: String

    /** Modifiers and annotations applied to this type parameter. */
    val modifiers: ApiModifiers

    /**
     * Upper type bounds declared on this type parameter in declaration order (contains the implicit
     * `java.lang.Object` bound when no explicit bound is written).
     */
    val typeBounds: List<ApiType>

    /** `true` if this Kotlin type parameter is declared `reified`. */
    val isReified: Boolean
}

/** Common read-only interface for API declarations that can declare generic type parameters. */
interface ApiTypeParameterOwner {
    /** Generic type parameters declared directly on this item, in declaration order. */
    val typeParameters: List<ApiTypeParameter>
}
