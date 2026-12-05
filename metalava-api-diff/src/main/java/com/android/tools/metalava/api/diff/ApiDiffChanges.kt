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

package com.android.tools.metalava.api.diff

import com.android.tools.metalava.api.model.ApiClassType

/** Declaration-level differences recorded for a matched package. */
interface ApiPackageChange {
    /** Returns `true` when the package declaration itself changed (ignoring class diffs). */
    fun hasDeclarationChanges(): Boolean
}

/**
 * Declaration-level differences recorded for a matched class, interface, enum, annotation, or
 * record.
 */
interface ApiClassChange {
    /** Returns `true` when [com.android.tools.metalava.api.model.ApiClass.kind] changed. */
    fun hasKindChanged(): Boolean

    /**
     * Returns `true` when effective superclass changed (treating `null` and `java.lang.Object`
     * equal).
     */
    fun hasSuperClassChanged(): Boolean

    /**
     * Unmodifiable list of direct interfaces removed from the class declaration, sorted in
     * ascending full type-string order.
     */
    val removedInterfaces: List<ApiClassType>

    /**
     * Unmodifiable list of direct interfaces added to the class declaration, sorted in ascending
     * full type-string order.
     */
    val addedInterfaces: List<ApiClassType>

    /** Returns `true` when the class header itself changed (ignoring member diffs). */
    fun hasDeclarationChanges(): Boolean
}
