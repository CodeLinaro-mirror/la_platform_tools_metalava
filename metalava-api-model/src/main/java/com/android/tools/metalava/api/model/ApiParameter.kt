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

/** Read-only view of a formal parameter on an [ApiCallable] or [ApiProperty]. */
interface ApiParameter : ApiItem {
    /** Parameter name (or synthetic name when unavailable in signature input). */
    val name: String

    /**
     * Public parameter name visible to callers using named arguments (for example, in Kotlin), or
     * `null` when the parameter has no public name (such as Java parameters or unnamed signature
     * entries).
     */
    val publicName: String?

    /** Declared type of this parameter. */
    val type: ApiType

    /** Whether this parameter declares a default value (`optional` in signature files). */
    // Kotlin forbids @get:JvmName on abstract interface properties.
    @get:Suppress("GetterSetterNames") val hasDefaultValue: Boolean

    /**
     * Semantic role of this parameter (value, extension receiver, context, or suspend
     * continuation).
     *
     * Named `parameterKind` to avoid a JVM getter clash with internal `ParameterItem.kind`.
     */
    val parameterKind: ApiParameterKind

    /**
     * Kotlin property initialized by this primary constructor parameter, or `null` if unrelated.
     *
     * Named `owningProperty` to avoid a JVM getter clash with internal
     * `PossiblyPropertyRelated.property` on `ParameterItem`.
     */
    val owningProperty: ApiProperty?
}
