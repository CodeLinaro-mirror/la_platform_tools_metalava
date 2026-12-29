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

import com.android.tools.metalava.api.model.ApiMember
import com.android.tools.metalava.api.model.ApiTargetLanguage

interface MemberItem : ClassContentItem, SelectableItem, ApiMember {
    /**
     * The name of this method/field. Constructors have the same name as their containing class'
     * simple name
     */
    override val name: String

    override val supportedTargetLanguages: Set<ApiTargetLanguage>
        get() = targetLanguages.toApiTargetLanguages()

    override val isForRemoval: Boolean
        get() = selectedApi.hasRemovedAnnotation()

    /** Returns the internal name of the method, as seen in bytecode */
    fun internalName(): String = name

    /** The containing class */
    override val containingClass: ClassItem

    override val containingPackage: PackageItem
        get() = containingClass.containingPackage

    override val parent: ClassItem?
        get() = containingClass

    override val effectivelyDeprecated: Boolean
        get() = originallyDeprecated || containingClass.effectivelyDeprecated

    /**
     * Returns true if this member is effectively final based on modifiers: it's either final
     * itself, or implied to be final because its containing class is final or sealed.
     */
    fun isEffectivelyFinal(): Boolean {
        return modifiers.isFinal ||
            containingClass.modifiers.isFinal ||
            containingClass.modifiers.isSealed
    }

    /**
     * Returns whether the item can be overridden outside the API surface, which is true is it is
     * not final and its containing class can be extended.
     */
    fun canBeExternallyOverridden(): Boolean {
        return !modifiers.isFinal && containingClass.isExtensible()
    }
}
