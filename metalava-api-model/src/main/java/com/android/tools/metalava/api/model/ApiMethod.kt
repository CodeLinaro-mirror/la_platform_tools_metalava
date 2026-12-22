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

/** Read-only view of an API method declaration. */
interface ApiMethod : ApiCallable {
    /** Whether this method declares one or more generic type parameters. */
    // Kotlin forbids @get:JvmName on abstract interface properties.
    @get:Suppress("GetterSetterNames") val hasTypeParameters: Boolean

    /** Default value declared on this annotation element method, or `null` if none is declared. */
    val defaultValue: ApiValue?

    /**
     * Kotlin property for which this method is a getter or setter, or `null` if unrelated.
     *
     * Named `owningProperty` to avoid a JVM getter clash with internal
     * `PossiblyPropertyRelated.property` on `MethodItem`.
     */
    val owningProperty: ApiProperty?
}
