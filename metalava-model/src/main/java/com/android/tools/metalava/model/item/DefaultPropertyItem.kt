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

package com.android.tools.metalava.model.item

import com.android.tools.metalava.model.BaseModifierList
import com.android.tools.metalava.model.ClassItem
import com.android.tools.metalava.model.Codebase
import com.android.tools.metalava.model.FieldItem
import com.android.tools.metalava.model.ItemDocumentationFactory
import com.android.tools.metalava.model.MethodItem
import com.android.tools.metalava.model.ParameterItem
import com.android.tools.metalava.model.PropertyItem
import com.android.tools.metalava.model.SourceLanguage
import com.android.tools.metalava.model.SourcePosition
import com.android.tools.metalava.model.TargetLanguageSet
import com.android.tools.metalava.model.TypeItem
import com.android.tools.metalava.model.TypeParameterList
import com.android.tools.metalava.model.VisibilityLevel
import com.android.tools.metalava.model.duplicatingFactory
import com.android.tools.metalava.model.scope.NameClassification
import com.android.tools.metalava.model.scope.ReferencableNameScope

internal class DefaultPropertyItem(
    codebase: Codebase,
    fileLocationSource: FileLocationSource,
    sourcePosition: SourcePosition,
    sourceLanguage: SourceLanguage,
    documentationFactory: ItemDocumentationFactory,
    modifiers: BaseModifierList,
    name: String,
    containingClass: ClassItem,
    type: TypeItem,
    getter: MethodItem?,
    setter: MethodItem?,
    constructorParameter: ParameterItem?,
    backingField: FieldItem?,
    override val receiver: TypeItem?,
    override val typeParameterList: TypeParameterList,
    override val setterVisibility: VisibilityLevel?,
    contextParameterFactory: (PropertyItem) -> List<ParameterItem>,
) :
    DefaultMemberItem(
        codebase,
        fileLocationSource,
        sourcePosition,
        sourceLanguage,
        // Properties can only be used directly from Kotlin. They are used from Java through their
        // accessors and/or backing field.
        targetLanguages = TargetLanguageSet.KOTLIN_ONLY,
        modifiers,
        documentationFactory,
        name,
        containingClass,
    ),
    PropertyItem {

    override var getter: MethodItem? = getter
        private set

    override var setter: MethodItem? = setter
        private set

    override var constructorParameter: ParameterItem? = constructorParameter
        private set

    override var backingField: FieldItem? = backingField
        private set

    /**
     * Remaps this property's accessors onto their counterparts in the same [codebase] and sets
     * their inverse [com.android.tools.metalava.model.PossiblyPropertyRelated.property] pointers.
     */
    internal fun linkAccessors(
        getter: MethodItem?,
        setter: MethodItem?,
        constructorParameter: ParameterItem?,
        backingField: FieldItem?,
    ) {
        this.getter = getter
        this.setter = setter
        this.constructorParameter = constructorParameter
        this.backingField = backingField
        getter?.property = this
        setter?.property = this
        constructorParameter?.property = this
        backingField?.property = this
    }

    override var type: TypeItem = type
        private set

    override val contextParameters: List<ParameterItem> = contextParameterFactory(this)

    override fun setType(type: TypeItem) {
        this.type = type
    }

    override val containingScope: ReferencableNameScope?
        get() =
            // Fallback to the containing class.
            containingClass

    override fun resolveReferencableItemBySimpleName(
        simpleName: String,
        nameClassification: NameClassification,
        isFirstSimpleName: Boolean
    ) =
        // Property does not define a name scope.
        null

    override var inheritedFromItem: PropertyItem? = null

    override fun duplicate(targetContainingClass: ClassItem): PropertyItem {
        return DefaultPropertyItem(
                // Create it in the same codebase as targetContainingClass.
                codebase = targetContainingClass.codebase,
                fileLocationSource = duplicateFileLocationSource(),
                sourcePosition = sourcePosition,
                sourceLanguage = sourceLanguage,
                documentationFactory = documentation.duplicatingFactory(),
                modifiers = modifiers,
                name = name,
                containingClass = targetContainingClass,
                type = type,
                getter = null,
                setter = null,
                constructorParameter = null,
                backingField = null,
                receiver = receiver,
                typeParameterList = typeParameterList,
                setterVisibility = setterVisibility,
                contextParameterFactory = { containingProperty ->
                    contextParameters.map {
                        it.duplicate(containingProperty, typeConverter = { type -> type })
                    }
                },
            )
            .also { duplicated ->
                duplicated.inheritedFromItem = this
                duplicated.copySelectedApiForDuplicateFrom(this)
            }
    }
}
