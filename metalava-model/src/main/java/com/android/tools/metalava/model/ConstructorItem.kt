/*
 * Copyright (C) 2017 The Android Open Source Project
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

import com.android.tools.metalava.api.model.ApiConstructor

interface ConstructorItem : CallableItem, ApiConstructor {

    /** Override to specialize return type. */
    override fun returnType(): ClassTypeItem

    override val returnType: ClassTypeItem
        get() = returnType()

    /** Override to specialize return type. */
    override fun type() = returnType()

    override fun accept(visitor: ItemVisitor) {
        visitor.visit(this)
    }

    @Deprecated(
        message =
            "There is no point in accessing this property on ConstructorItem as it always returns true",
        ReplaceWith("")
    )
    override val isConstructor: Boolean
        get() = true

    /** Returns the internal name of the class, as seen in bytecode */
    override fun internalName(): String = "<init>"

    override fun findCorrespondingItemIn(
        codebase: Codebase,
        superMethods: Boolean,
        duplicate: Boolean,
    ) = containingClass().findCorrespondingItemIn(codebase)?.findConstructor(this)

    /**
     * True if this is the primary constructor in Kotlin, or the canonical constructor of a Java
     * record class.
     */
    val isPrimary: Boolean

    /** True if this is the canonical constructor of a Java record class. */
    val isCanonicalRecordComponentConstructor: Boolean
        get() = isPrimary && containingClass().classKind == ClassKind.RECORD

    override val isRecordComponentRelated: Boolean
        get() = isCanonicalRecordComponentConstructor

    override val recordComponentRelationship: String?
        get() = if (isRecordComponentRelated) "canonical" else null

    /**
     * True if this is a [ConstructorItem] that was created implicitly by the compiler and so does
     * not have any corresponding source code.
     */
    val isImplicitConstructor: Boolean
        get() = false
}
