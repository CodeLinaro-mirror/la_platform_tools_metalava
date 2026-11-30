/*
 * Copyright (C) 2023 The Android Open Source Project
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
import com.android.tools.metalava.model.BaseTypeTransformer
import com.android.tools.metalava.model.BoundsTypeItem
import com.android.tools.metalava.model.ClassItem
import com.android.tools.metalava.model.ClassOrVariableTypeItem
import com.android.tools.metalava.model.Codebase
import com.android.tools.metalava.model.DefaultTypeParameterList
import com.android.tools.metalava.model.ExceptionTypeItem
import com.android.tools.metalava.model.ItemDocumentationFactory
import com.android.tools.metalava.model.MethodItem
import com.android.tools.metalava.model.PropertyItem
import com.android.tools.metalava.model.SourceLanguage
import com.android.tools.metalava.model.SourcePosition
import com.android.tools.metalava.model.TargetLanguage
import com.android.tools.metalava.model.TypeItem
import com.android.tools.metalava.model.TypeItemConverter
import com.android.tools.metalava.model.TypeParameterList
import com.android.tools.metalava.model.VariableTypeItem
import com.android.tools.metalava.model.duplicatingFactory
import com.android.tools.metalava.model.value.OptionalValueProvider

internal class DefaultMethodItem(
    codebase: Codebase,
    fileLocationSource: FileLocationSource,
    sourcePosition: SourcePosition,
    sourceLanguage: SourceLanguage,
    targetLanguages: Set<TargetLanguage>,
    modifiers: BaseModifierList,
    documentationFactory: ItemDocumentationFactory,
    name: String,
    containingClass: ClassItem,
    typeParameterList: TypeParameterList,
    returnType: TypeItem,
    parameterItemsFactory: ParameterItemsFactory,
    throwsTypes: List<ExceptionTypeItem>,
    private val defaultValueProvider: OptionalValueProvider?,
    private val isExtensionMethod: Boolean,
    override val isKotlinProperty: Boolean = false,
) :
    DefaultCallableItem(
        codebase,
        fileLocationSource,
        sourcePosition,
        sourceLanguage,
        targetLanguages,
        modifiers,
        documentationFactory,
        name,
        containingClass,
        typeParameterList,
        returnType,
        parameterItemsFactory,
        throwsTypes,
    ),
    MethodItem {

    override var inheritedFrom: ClassItem? = null

    override fun isExtensionMethod(): Boolean = isExtensionMethod

    override val defaultValue
        get() = defaultValueProvider?.optionalValue

    override val isRecordComponentGetter: Boolean =
        if (parameters.isEmpty()) name in containingClass.recordComponents else false

    override var property: PropertyItem? = null

    private lateinit var superMethodList: List<MethodItem>

    /**
     * Super methods for a given method M with containing class C are calculated as follows:
     * 1) Superclass Search: Traverse the class hierarchy, starting from C's direct superclass, and
     *    add the first method that matches M's signature to the list.
     * 2) Interface Supermethod Search: For each direct interface implemented by C, check if it
     *    contains a method matching M's signature. If found, return that method. If not,
     *    recursively apply this method to the direct interfaces of the current interface.
     *
     * Note: This method's implementation is based on MethodItem.matches method which only checks
     * that name and parameter list types match. Parameter names, Return types and Throws list types
     * are not matched
     */
    override fun superMethods(): List<MethodItem> {
        return if (containingClass().frozen) {
            if (!::superMethodList.isInitialized) {
                superMethodList = computeSuperMethods()
            }
            superMethodList
        } else {
            computeSuperMethods()
        }
    }

    @Deprecated("This property should not be accessed directly.")
    override var _requiresOverride: Boolean? = null

    override fun duplicate(targetContainingClass: ClassItem): MethodItem {
        val typeVariableMap =
            if (!containingClass().hasTypeVariablesInScope()) {
                emptyMap()
            } else if (targetContainingClass.codebase.containsRevertedItem) {
                targetContainingClass.effectiveMapTypeVariables(containingClass()).ifEmpty {
                    targetContainingClass.mapTypeVariables(containingClass())
                }
            } else {
                targetContainingClass.mapTypeVariables(containingClass())
            }

        val duplicatedTypeParameterList: TypeParameterList
        val methodTypeParamRebinder: BaseTypeTransformer?
        val hasMappedTypeParameterBounds =
            typeVariableMap.isNotEmpty() &&
                typeParameterList.any { oldParam ->
                    oldParam.typeBounds().any { bound ->
                        bound.convertType(typeVariableMap) != bound
                    }
                }
        if (hasMappedTypeParameterBounds) {
            val duplicatedTypeParameters =
                typeParameterList.map { oldParam ->
                    oldParam to
                        DefaultTypeParameterItem(
                            modifiers = oldParam.modifiers,
                            name = oldParam.name(),
                            isReified = oldParam.isReified(),
                        )
                }
            val reboundTypeParameters = duplicatedTypeParameters.toMap()

            // Rebind method type parameters via a TypeTransformer rather than inserting them into
            // `typeVariableMap` so type-use annotations and flexible nullability on variable
            // references are preserved.
            methodTypeParamRebinder =
                object : BaseTypeTransformer() {
                    override fun transform(typeItem: VariableTypeItem): VariableTypeItem {
                        val newParam =
                            reboundTypeParameters[typeItem.asTypeParameter] ?: return typeItem
                        return TypeItem.createVariableType(
                            typeItem.modifiers,
                            newParam,
                            typeItem.isValueClassType,
                        )
                    }
                }
            for ((oldParam, newParam) in duplicatedTypeParameters) {
                newParam.bounds =
                    oldParam.typeBounds().map { bound ->
                        // Fall back to the erased bound (e.g. when a class type parameter is
                        // substituted with an array type, which is not a valid BoundsTypeItem) so
                        // out-of-scope class type variables never leak into the duplicated method.
                        val converted =
                            bound.convertType(typeVariableMap).transform(methodTypeParamRebinder)
                        (converted as? BoundsTypeItem) ?: bound.asErasedType()
                    }
            }
            duplicatedTypeParameterList =
                DefaultTypeParameterList(duplicatedTypeParameters.map { it.second })
        } else {
            duplicatedTypeParameterList = typeParameterList
            methodTypeParamRebinder = null
        }

        val baseTypeConverter = typeVariableMap.toTypeConverter()
        val typeConverter: TypeItemConverter =
            if (methodTypeParamRebinder == null) {
                baseTypeConverter
            } else {
                { type -> baseTypeConverter(type).transform(methodTypeParamRebinder) }
            }

        val duplicatedThrowsTypes =
            if (typeVariableMap.isEmpty() || throwsTypes.isEmpty()) {
                throwsTypes
            } else {
                val mapped =
                    throwsTypes.map { throwsType ->
                        (typeConverter(throwsType) as? ExceptionTypeItem)
                            ?: throwsType.asErasedType()
                    }
                if (mapped.size > 1) {
                    mapped
                        .distinctBy { it.toTypeString() }
                        .sortedWith(ClassOrVariableTypeItem.fullNameComparator)
                } else {
                    mapped
                }
            }

        val duplicate =
            DefaultMethodItem(
                // Create it in the same codebase as targetContainingClass.
                codebase = targetContainingClass.codebase,
                fileLocationSource = duplicateFileLocationSource(),
                sourcePosition = sourcePosition,
                sourceLanguage = sourceLanguage,
                targetLanguages = targetLanguages,
                modifiers = modifiers,
                documentationFactory = documentation.duplicatingFactory(),
                name = name(),
                containingClass = targetContainingClass,
                typeParameterList = duplicatedTypeParameterList,
                returnType = typeConverter(returnType),
                parameterItemsFactory = { containingCallable ->
                    // Duplicate the parameters
                    parameters.map { it.duplicate(containingCallable, typeConverter) }
                },
                throwsTypes = duplicatedThrowsTypes,
                defaultValueProvider = defaultValueProvider,
                isExtensionMethod = isExtensionMethod,
                isKotlinProperty = isKotlinProperty,
            )

        duplicate.inheritedFrom = containingClass()

        if (duplicate.modifiers.isDefault() && !duplicate.containingClass().isInterface()) {
            duplicate.mutateModifiers { setDefault(false) }
        }

        duplicate.copySelectedApiForDuplicateFrom(this)

        return duplicate
    }

    /**
     * Compute the super methods of this method.
     *
     * A super method is a method from a super class or super interface that is directly overridden
     * by this method.
     */
    private fun computeSuperMethods(): List<MethodItem> {
        // Methods that are not overrideable will have no super methods.
        if (!isOverrideable()) {
            return emptyList()
        }

        // TODO(b/321216636): Remove this awful hack.
        // For some reason `psiMethod.findSuperMethods()` would return an empty list for this
        // specific method. That is incorrect as it clearly overrides a method in `DrawScope` in the
        // same package. However, it is unclear what makes this method distinct from any other
        // method including overloaded methods in the same class that also override methods
        // in`DrawScope`. Returning a correct non-empty list for that method results in the method
        // being removed from an API signature file even though the super method is abstract and
        // this is concrete. That is because AndroidX does not yet set
        // `add-additional-overrides=yes`. When it does then this hack can be removed.
        if (
            containingClass().qualifiedName() ==
                "androidx.compose.ui.graphics.drawscope.CanvasDrawScope" &&
                name() == "drawImage" &&
                toString() ==
                    "method androidx.compose.ui.graphics.drawscope.CanvasDrawScope.drawImage(androidx.compose.ui.graphics.ImageBitmap, long, long, long, long, float, androidx.compose.ui.graphics.drawscope.DrawStyle, androidx.compose.ui.graphics.ColorFilter, int)"
        ) {
            return emptyList()
        }

        // Ideally, the search for super methods would start from this method's ClassItem.
        // Unfortunately, due to legacy reasons for methods that were inherited from another
        // ClassItem it is necessary to start the search from the original ClassItem. That is
        // because the psi model's implementation behaved this way and the code that is built of top
        // of superMethods, like the code to determine if overriding methods should be elided from
        // the API signature file relied on that behavior.
        val startingClass = inheritedFrom ?: containingClass()
        val visited = hashSetOf(startingClass)
        return buildSet { appendSuperMethods(this, startingClass, visited) }.toList()
    }

    /**
     * Append the super methods of this method from the [cls] hierarchy to the [methods] set,
     * tracking [visited] classes to guard against supertype cycles (such as mixed-flag hierarchy
     * inversions in reverted snapshots) and avoid redundant diamond traversals.
     *
     * @param methods the mutable, order preserving set of super [MethodItem].
     * @param cls the [ClassItem] whose super class and implemented interfaces will be searched for
     *   matching methods.
     * @param visited the set of already-visited [ClassItem]s in this traversal.
     */
    private fun appendSuperMethods(
        methods: MutableSet<MethodItem>,
        cls: ClassItem,
        visited: MutableSet<ClassItem>,
    ) {
        // Method from SuperClass or its ancestors
        cls.superClass()?.let { superClass ->
            if (visited.add(superClass)) {
                // Search for a matching method in the super class.
                val superMethod = superClass.findMethod(this)
                if (superMethod == null) {
                    // No matching method was found so continue searching in the super class.
                    appendSuperMethods(methods, superClass, visited)
                } else {
                    // Matching does not check modifiers match so make sure that the matched method
                    // is overrideable.
                    if (superMethod.isOverrideable()) {
                        methods.add(superMethod)
                    }
                }
            }
        }

        // Methods implemented from direct interfaces or its ancestors
        appendSuperMethodsFromInterfaces(methods, cls, visited)
    }

    /**
     * Append the super methods of this method from the interface hierarchy of [cls] to the
     * [methods] set.
     *
     * @param methods the mutable, order preserving set of super [MethodItem].
     * @param cls the [ClassItem] whose implemented interfaces will be searched for matching
     *   methods.
     * @param visited the set of already-visited [ClassItem]s in this traversal.
     */
    private fun appendSuperMethodsFromInterfaces(
        methods: MutableSet<MethodItem>,
        cls: ClassItem,
        visited: MutableSet<ClassItem>,
    ) {
        for (itf in cls.interfaceTypes()) {
            val itfClass = itf.resolveClass(codebase) ?: continue
            if (!visited.add(itfClass)) continue

            // Find the method in the interface.
            itfClass.findMethod(this)?.let { superMethod ->
                // A matching method was found so add it to the super methods if it is overrideable.
                if (superMethod.isOverrideable()) {
                    methods.add(superMethod)
                }
            }
                // A method could not be found in this interface so search its interfaces.
                ?: appendSuperMethodsFromInterfaces(methods, itfClass, visited)
        }
    }
}

/**
 * Check to see if the method is overrideable.
 *
 * Private and static methods cannot be overridden.
 */
private fun MethodItem.isOverrideable(): Boolean = !modifiers.isPrivate() && !modifiers.isStatic()
