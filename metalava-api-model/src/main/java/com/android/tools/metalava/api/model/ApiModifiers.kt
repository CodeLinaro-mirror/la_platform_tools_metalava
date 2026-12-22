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

/** Read-only view of the visibility, declaration modifiers, and annotations on an [ApiItem]. */
interface ApiModifiers {
    /** Visibility of the owning API item. */
    val visibility: ApiVisibility

    /** Non-visibility modifiers applied to the owning API item. */
    val modifiers: Set<ApiModifier>

    /** Annotations applied directly to the owning API item. */
    val annotations: List<ApiAnnotation>

    /** Returns `true` if [modifier] is present in [modifiers]. */
    fun hasModifier(modifier: ApiModifier): Boolean = modifier in modifiers

    /**
     * Finds the first annotation in [annotations] matching [qualifiedName], or returns `null` if
     * none matches.
     */
    fun findAnnotation(qualifiedName: String): ApiAnnotation?
}
