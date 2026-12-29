/*
 * Copyright (C) 2018 The Android Open Source Project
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

import com.android.tools.metalava.api.model.ApiTypeParameter

interface TypeParameterItem : ReferencableItem, ApiTypeParameter {
    /** Return the modifiers of this class */
    override val modifiers: ModifierList

    /** The name of the type parameter. */
    override val name: String

    /** The [VariableTypeItem] representing the type of this type parameter. */
    val type: VariableTypeItem

    /**
     * Get the type bounds for this [TypeParameterItem].
     *
     * The returned list will always contain at least one entry.
     */
    override val typeBounds: List<BoundsTypeItem>

    /**
     * Get the erased type of this, i.e. the type that would be used at runtime to represent
     * something of this type. That is either the first bound (the super class) or
     * `java.lang.Object` if there are no bounds.
     */
    fun asErasedType(): ClassTypeItem

    /** Whether this type parameter is `reified` in Kotlin. */
    override val isReified: Boolean

    fun toSource(
        configuration: TypeStringConfiguration = SOURCE_TYPE_STRING_CONFIGURATION
    ): String {
        return buildString {
            if (isReified) {
                append("reified ")
            }
            append(name)
            // If the only bound is Object, omit it because it is implied.
            if (typeBounds.isNotEmpty() && typeBounds.singleOrNull()?.isJavaLangObject() != true) {
                append(" extends ")
                var first = true
                for (bound in typeBounds) {
                    if (!first) {
                        append(" ")
                        append("&")
                        append(" ")
                    }
                    first = false
                    append(bound.toTypeString(configuration))
                }
            }
        }
    }

    companion object {
        /** [TypeStringConfiguration] for use by [toSource]. */
        internal val SOURCE_TYPE_STRING_CONFIGURATION =
            TypeStringConfiguration(spaceBetweenTypeArguments = true)
    }
}
