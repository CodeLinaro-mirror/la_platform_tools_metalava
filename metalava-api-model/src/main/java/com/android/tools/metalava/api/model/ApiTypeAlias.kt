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
 * Read-only view of a Kotlin `typealias` declaration.
 *
 * Modeled separately from [ApiClass] because typealiases do not have supertypes, constructors,
 * methods, or fields; instead they bind a name (and optional type parameters) to [aliasedType].
 */
interface ApiTypeAlias : ApiItem, ApiTypeParameterOwner {
    /** Fully qualified name including package (e.g. `"foo.StringList"`). */
    val qualifiedName: String

    /** Unqualified simple name of this typealias (e.g. `"StringList"`). */
    val simpleName: String

    /** Package-relative name including any enclosing classes (e.g. `"StringList"`). */
    val fullName: String

    /** Underlying type referenced by this typealias. */
    val aliasedType: ApiType

    /** Whether this typealias declares one or more generic type parameters. */
    // Kotlin forbids @get:JvmName on abstract interface properties.
    @get:Suppress("GetterSetterNames") val hasTypeParameters: Boolean

    /**
     * Target languages in which this declaration is visible (typically [ApiTargetLanguage.KOTLIN]
     * only).
     *
     * Named `supportedTargetLanguages` to avoid a JVM getter clash with internal
     * `Item.targetLanguages`.
     */
    val supportedTargetLanguages: Set<ApiTargetLanguage>

    /**
     * Whether this declaration carried Metalava's synthetic `@ForRemoval` marker (distinct from
     * Java's `@Deprecated(forRemoval = true)`).
     */
    val isForRemoval: Boolean

    override val containingPackage: ApiPackage
}
