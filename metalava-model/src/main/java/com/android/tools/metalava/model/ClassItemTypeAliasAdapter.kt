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

package com.android.tools.metalava.model

import com.android.tools.metalava.api.model.ApiClass
import com.android.tools.metalava.api.model.ApiItem
import com.android.tools.metalava.api.model.ApiModifiers
import com.android.tools.metalava.api.model.ApiPackage
import com.android.tools.metalava.api.model.ApiTargetLanguage
import com.android.tools.metalava.api.model.ApiType
import com.android.tools.metalava.api.model.ApiTypeAlias
import com.android.tools.metalava.api.model.ApiTypeParameter
import com.android.tools.metalava.api.reporter.ApiFileLocation

/**
 * Adapts an internal [ClassItem] with [ClassKind.TYPEALIAS] to the public [ApiTypeAlias] interface.
 *
 * Equality and hashing delegate to [delegate] so repeated lookups via [PackageItem.allTypeAliases]
 * and [Codebase.findApiTypeAlias] compare equal for the same underlying declaration.
 */
internal class ClassItemTypeAliasAdapter(
    private val delegate: ClassItem,
) : ApiTypeAlias {
    init {
        require(delegate.classKind == ClassKind.TYPEALIAS) {
            "Expected ClassKind.TYPEALIAS but was ${delegate.classKind} for $delegate"
        }
    }

    override val modifiers: ApiModifiers
        get() = delegate.modifiers

    override val fileLocation: ApiFileLocation
        get() = delegate.fileLocation

    override val parent: ApiItem?
        get() = delegate.parent

    override val containingClass: ApiClass?
        get() = delegate.containingClass

    override val containingPackage: ApiPackage
        get() = delegate.containingPackage

    override val itemDescription: String
        get() = delegate.itemDescription

    override val qualifiedName: String
        get() = delegate.qualifiedName

    override val simpleName: String
        get() = delegate.simpleName

    override val fullName: String
        get() = delegate.fullName

    override val aliasedType: ApiType
        get() = delegate.aliasedType

    override val hasTypeParameters: Boolean
        get() = delegate.hasTypeParameters

    override val typeParameters: List<ApiTypeParameter>
        get() = delegate.typeParameters

    override val supportedTargetLanguages: Set<ApiTargetLanguage>
        get() = delegate.supportedTargetLanguages

    override val isForRemoval: Boolean
        get() = delegate.isForRemoval

    /** Returns the wrapped [ClassItem] for internal Metalava consumers. */
    fun unwrap(): ClassItem = delegate

    override fun equals(other: Any?): Boolean =
        other is ClassItemTypeAliasAdapter && delegate == other.delegate

    override fun hashCode(): Int = delegate.hashCode()

    override fun toString(): String = delegate.toString()
}

/** Wraps this [ClassKind.TYPEALIAS] [ClassItem] as a public [ApiTypeAlias]. */
fun ClassItem.asApiTypeAlias(): ApiTypeAlias = ClassItemTypeAliasAdapter(this)

/** Returns the underlying [ClassItem] if this [ApiTypeAlias] was created by Metalava, or `null`. */
fun ApiTypeAlias.unwrapClassItem(): ClassItem? = (this as? ClassItemTypeAliasAdapter)?.unwrap()
