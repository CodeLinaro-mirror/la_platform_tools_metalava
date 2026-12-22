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

/** Read-only view of an API field or enum constant declaration. */
interface ApiField : ApiMember {
    /** Declared type of this field. */
    val type: ApiType

    /** Compile-time constant value of this field (JLS 15.28), or `null` if not a constant. */
    val constantValue: ApiValue?

    /** `true` if this field represents an enum constant rather than a regular field. */
    val isEnumConstant: Boolean

    /**
     * Kotlin property backed by this field, or `null` if unrelated.
     *
     * Named `owningProperty` to avoid a JVM getter clash with internal
     * `PossiblyPropertyRelated.property` on `FieldItem`.
     */
    val owningProperty: ApiProperty?
}
