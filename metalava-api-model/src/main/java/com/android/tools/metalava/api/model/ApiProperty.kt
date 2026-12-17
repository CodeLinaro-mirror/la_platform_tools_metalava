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

/** Read-only view of a Kotlin property (`val` or `var`) declaration on an [ApiClass]. */
interface ApiProperty : ApiMember, ApiTypeParameterOwner {
    /** Declared type of this property. */
    val type: ApiType

    /** Getter method for this property, or `null` if absent. */
    val getter: ApiMethod?

    /** Setter method for this property, or `null` if absent (for example, a `val` property). */
    val setter: ApiMethod?

    /** Backing field for this property, or `null` if absent. */
    val backingField: ApiField?

    /** Primary constructor parameter backing this property, or `null` if absent. */
    val constructorParameter: ApiParameter?

    /** Extension receiver type of this property, or `null` if not an extension property. */
    val receiver: ApiType?

    /** Context parameters declared on this property, in declaration order. */
    val contextParameters: List<ApiParameter>

    /**
     * Visibility of this property's setter, or `null` if the property has no setter or its
     * visibility is unknown.
     *
     * Named `propertySetterVisibility` to avoid a JVM getter clash with internal
     * `PropertyItem.setterVisibility`.
     */
    val propertySetterVisibility: ApiVisibility?
}
