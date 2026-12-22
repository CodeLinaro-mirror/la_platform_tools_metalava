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

package com.android.tools.metalava.model.item

import com.android.tools.metalava.model.BaseModifierList
import com.android.tools.metalava.model.ClassItem
import com.android.tools.metalava.model.Codebase
import com.android.tools.metalava.model.FieldItem
import com.android.tools.metalava.model.ItemDocumentationFactory
import com.android.tools.metalava.model.PropertyItem
import com.android.tools.metalava.model.SourceLanguage
import com.android.tools.metalava.model.SourcePosition
import com.android.tools.metalava.model.TargetLanguage
import com.android.tools.metalava.model.TypeItem
import com.android.tools.metalava.model.duplicatingFactory
import com.android.tools.metalava.model.scope.NameClassification
import com.android.tools.metalava.model.scope.ReferencableNameScope
import com.android.tools.metalava.model.value.ConstantValue
import com.android.tools.metalava.model.value.OptionalValueProvider

internal class DefaultFieldItem(
    codebase: Codebase,
    fileLocationSource: FileLocationSource,
    sourcePosition: SourcePosition,
    sourceLanguage: SourceLanguage,
    targetLanguages: Set<TargetLanguage>,
    modifiers: BaseModifierList,
    documentationFactory: ItemDocumentationFactory,
    name: String,
    containingClass: ClassItem,
    type: TypeItem,
    override val isEnumConstant: Boolean,
    private val constantValueProvider: OptionalValueProvider?,
) :
    DefaultMemberItem(
        codebase = codebase,
        fileLocationSource = fileLocationSource,
        sourcePosition = sourcePosition,
        sourceLanguage = sourceLanguage,
        targetLanguages = targetLanguages,
        modifiers = modifiers,
        documentationFactory = documentationFactory,
        name = name,
        containingClass = containingClass,
    ),
    FieldItem {

    override var type: TypeItem = type
        private set

    override var inheritedFromItem: FieldItem? = null

    override fun setType(type: TypeItem) {
        this.type = type
    }

    override var property: PropertyItem? = null

    override fun duplicate(targetContainingClass: ClassItem) =
        DefaultFieldItem(
                // Create it in the same codebase as targetContainingClass.
                codebase = targetContainingClass.codebase,
                fileLocationSource = duplicateFileLocationSource(),
                sourcePosition = sourcePosition,
                sourceLanguage = sourceLanguage,
                targetLanguages = targetLanguages,
                modifiers = modifiers,
                documentationFactory = documentation.duplicatingFactory(),
                name = name,
                containingClass = targetContainingClass,
                type = type,
                isEnumConstant = isEnumConstant,
                constantValueProvider = constantValueProvider,
            )
            .also { duplicated ->
                duplicated.inheritedFromItem = this
                duplicated.copySelectedApiForDuplicateFrom(this)
            }

    override val constantValue
        get() = constantValueProvider?.optionalValue?.let { it as ConstantValue }

    override val rawConstantValueText: String?
        get() = constantValueProvider?.rawValueText

    override val containingScope: ReferencableNameScope?
        get() =
            // Fallback to the containing class.
            containingClass

    override fun resolveReferencableItemBySimpleName(
        simpleName: String,
        nameClassification: NameClassification,
        isFirstSimpleName: Boolean
    ) =
        // Field does not define a name scope.
        null
}
