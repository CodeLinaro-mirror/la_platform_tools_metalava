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

import com.android.tools.metalava.api.model.ApiAnnotation
import com.android.tools.metalava.api.model.ApiClassType
import com.android.tools.metalava.api.model.ApiModifier
import com.android.tools.metalava.api.model.ApiParameter
import com.android.tools.metalava.api.model.ApiType
import com.android.tools.metalava.api.model.ApiVisibility

/** Visibility, modifier, and `@Deprecated(forRemoval = ...)` differences for a matched item. */
interface ApiModifierChanges {
    /** Non-visibility modifiers added in the new API. */
    val addedModifiers: Set<ApiModifier>

    /** Non-visibility modifiers removed from the old API. */
    val removedModifiers: Set<ApiModifier>

    /** Returns `true` when [oldVisibility] differs from [newVisibility]. */
    fun hasVisibilityChanged(): Boolean

    /** Visibility in the old API when [hasVisibilityChanged] is `true`, or `null` otherwise. */
    val oldVisibility: ApiVisibility?

    /** Visibility in the new API when [hasVisibilityChanged] is `true`, or `null` otherwise. */
    val newVisibility: ApiVisibility?

    /** Returns `true` when `@Deprecated(forRemoval = true)` status changed. */
    fun hasDeprecatedForRemovalChanged(): Boolean

    /** `true` when the old item was marked `@Deprecated(forRemoval = true)`. */
    val isOldDeprecatedForRemoval: Boolean

    /** `true` when the new item is marked `@Deprecated(forRemoval = true)`. */
    val isNewDeprecatedForRemoval: Boolean

    /** `true` when no modifier, visibility, or `forRemoval` difference is recorded. */
    val isEmpty: Boolean
}

/** A paired annotation usage with the same qualified name whose attributes changed. */
interface ApiAnnotationChange {
    /** Annotation usage on the old item. */
    val oldAnnotation: ApiAnnotation

    /** Annotation usage on the new item. */
    val newAnnotation: ApiAnnotation
}

/** Annotation additions, removals, and attribute changes on a matched item. */
interface ApiAnnotationChanges {
    /**
     * Unmodifiable list of annotations removed from the old item, sorted by qualified name and
     * canonical attribute order.
     */
    val removed: List<ApiAnnotation>

    /**
     * Unmodifiable list of annotations added on the new item, sorted by qualified name and
     * canonical attribute order.
     */
    val added: List<ApiAnnotation>

    /**
     * Unmodifiable list of single removed + single added annotations paired by qualified name whose
     * attributes differ, sorted by qualified name.
     */
    val changed: List<ApiAnnotationChange>

    /** `true` when [removed], [added], and [changed] are all empty. */
    val isEmpty: Boolean
}

/** Differences recorded for a single positional parameter on a matched callable or property. */
interface ApiParameterChange {
    /** Zero-based parameter index. */
    val index: Int

    /** Parameter from the old callable or property. */
    val oldParameter: ApiParameter

    /** Parameter from the new callable or property. */
    val newParameter: ApiParameter

    /**
     * Returns `true` when the parameter type changed (including filtered type-use annotations when
     * [ApiDiffOptions.shouldTrackAnnotations] is enabled).
     */
    fun hasTypeChanged(): Boolean

    /** Returns `true` when the parameter type nullability changed. */
    fun hasNullabilityChanged(): Boolean

    /**
     * Returns `true` when the parameter's public name ([ApiParameter.publicName]) changed and
     * [ApiDiffOptions.shouldTrackParameterNames] is enabled.
     */
    fun hasNameChanged(): Boolean

    /** Returns `true` when default-value presence ([ApiParameter.hasDefaultValue]) changed. */
    fun hasDefaultValueChanged(): Boolean

    /** Returns `true` when the parameter kind ([ApiParameter.parameterKind]) changed. */
    fun hasKindChanged(): Boolean

    /** Returns `true` when varargs status (`[]` <-> `...` / `vararg`) changed. */
    fun hasVarargsChanged(): Boolean

    /** Modifier and deprecation changes on this parameter. */
    val modifierChanges: ApiModifierChanges

    /**
     * Filtered annotation changes on this parameter (empty when annotation tracking is disabled).
     */
    val annotationChanges: ApiAnnotationChanges
}

/** Direction of an inheritance transition for a matched method, property, or field. */
class ApiInheritanceChangeKind
private constructor(
    /** Canonical lowercase identifier for this transition kind. */
    val name: String,
) {
    override fun toString(): String = name

    companion object {
        /** Member was previously declared locally and is now inherited from a supertype. */
        @JvmField val LOCAL_TO_INHERITED = ApiInheritanceChangeKind("local_to_inherited")

        /** Member was previously inherited from a supertype and is now declared locally. */
        @JvmField val INHERITED_TO_LOCAL = ApiInheritanceChangeKind("inherited_to_local")
    }
}

/**
 * Records a matched method, property, or field transitioning between local and inherited
 * declarations.
 */
interface ApiInheritanceChange {
    /** Direction of the inheritance transition. */
    val kind: ApiInheritanceChangeKind

    /**
     * Qualified name of the supertype from which the old member was inherited when [kind] is
     * [ApiInheritanceChangeKind.INHERITED_TO_LOCAL], or `null` otherwise.
     */
    val oldInheritedFrom: String?

    /**
     * Qualified name of the supertype from which the new member is inherited when [kind] is
     * [ApiInheritanceChangeKind.LOCAL_TO_INHERITED], or `null` otherwise.
     */
    val newInheritedFrom: String?
}

/** Documentation difference recorded for a matched item when doc tracking is enabled. */
interface ApiDocChange {
    /** Documentation from the old item, or `null` if absent. */
    val oldDocumentation: ApiDocumentation?

    /** Documentation from the new item, or `null` if absent. */
    val newDocumentation: ApiDocumentation?
}

/** Declaration-level differences recorded for a matched package. */
interface ApiPackageChange {
    /** Deprecation and `forRemoval` modifier changes on the package. */
    val modifierChanges: ApiModifierChanges

    /**
     * Filtered package-level annotation changes (empty when annotation or package-annotation
     * tracking is disabled).
     */
    val annotationChanges: ApiAnnotationChanges

    /** Package documentation change, or `null` if unchanged or doc tracking is disabled. */
    val docChange: ApiDocChange?

    /**
     * Returns `true` when the package header or documentation itself changed (ignoring class and
     * type alias diffs).
     */
    fun hasDeclarationChanges(): Boolean
}

/**
 * Declaration-level differences recorded for a matched class, interface, enum, annotation, or
 * record.
 */
interface ApiClassChange {
    /** Returns `true` when [com.android.tools.metalava.api.model.ApiClass.kind] changed. */
    fun hasKindChanged(): Boolean

    /** Returns `true` when the declared generic type parameters changed. */
    fun hasTypeParametersChanged(): Boolean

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

    /**
     * Unmodifiable list of permitted direct subtypes (from explicit `permits` clauses or implicit
     * same-package sealed subtypes) removed from the sealed class or interface, sorted in ascending
     * qualified-name order.
     */
    val removedPermitTypes: List<ApiClassType>

    /**
     * Unmodifiable list of permitted direct subtypes (from explicit `permits` clauses or implicit
     * same-package sealed subtypes) added to the sealed class or interface, sorted in ascending
     * qualified-name order.
     */
    val addedPermitTypes: List<ApiClassType>

    /** Visibility, modifier, and `forRemoval` changes on the class. */
    val modifierChanges: ApiModifierChanges

    /** Filtered annotation changes on the class (empty when annotation tracking is disabled). */
    val annotationChanges: ApiAnnotationChanges

    /** Class documentation change, or `null` if unchanged or doc tracking is disabled. */
    val docChange: ApiDocChange?

    /** `true` when `!old.modifiers.isDeprecated && new.modifiers.isDeprecated`. */
    val isNewlyDeprecated: Boolean

    /**
     * Returns `true` when Metalava's synthetic `@ForRemoval` marker status changed (distinct from
     * `@Deprecated(forRemoval = true)`).
     */
    fun hasForRemovalChanged(): Boolean

    /** `true` when the old class carried Metalava's synthetic `@ForRemoval` marker. */
    val isOldForRemoval: Boolean

    /** `true` when the new class carries Metalava's synthetic `@ForRemoval` marker. */
    val isNewForRemoval: Boolean

    /**
     * Returns `true` when the class header or documentation itself changed (ignoring member diffs).
     */
    fun hasDeclarationChanges(): Boolean
}

/** Declaration-level differences recorded for a matched Kotlin `typealias`. */
interface ApiTypeAliasChange {
    /**
     * Returns `true` when the aliased target type changed (including filtered type-use annotations
     * when [ApiDiffOptions.shouldTrackAnnotations] is enabled).
     */
    fun hasAliasedTypeChanged(): Boolean

    /** Returns `true` when the aliased target type's nullability changed. */
    fun hasAliasedTypeNullabilityChanged(): Boolean

    /** Returns `true` when the declared generic type parameters changed. */
    fun hasTypeParametersChanged(): Boolean

    /** Visibility, modifier, and `forRemoval` changes on the type alias. */
    val modifierChanges: ApiModifierChanges

    /** Filtered annotation changes on the type alias (empty when annotation tracking is off). */
    val annotationChanges: ApiAnnotationChanges

    /** Type alias documentation change, or `null` if unchanged or doc tracking is disabled. */
    val docChange: ApiDocChange?

    /** `true` when `!old.modifiers.isDeprecated && new.modifiers.isDeprecated`. */
    val isNewlyDeprecated: Boolean

    /**
     * Returns `true` when Metalava's synthetic `@ForRemoval` marker status changed (distinct from
     * `@Deprecated(forRemoval = true)`).
     */
    fun hasForRemovalChanged(): Boolean

    /** `true` when the old type alias carried Metalava's synthetic `@ForRemoval` marker. */
    val isOldForRemoval: Boolean

    /** `true` when the new type alias carries Metalava's synthetic `@ForRemoval` marker. */
    val isNewForRemoval: Boolean
}

/** Differences recorded for a matched constructor. */
interface ApiConstructorChange {
    /** Returns `true` when the declared generic type parameters changed. */
    fun hasTypeParametersChanged(): Boolean

    /**
     * Returns `true` when the parameter list count or types changed (e.g. merged signature change
     * or filtered type-use annotations when [ApiDiffOptions.shouldTrackAnnotations] is enabled).
     */
    fun hasParameterTypesChanged(): Boolean

    /**
     * Unmodifiable list of per-position changes containing only changed parameters in ascending
     * [ApiParameterChange.index] order. Empty when parameter counts differ, even when
     * [hasParameterTypesChanged] is `true`.
     */
    val parameterChanges: List<ApiParameterChange>

    /** Exception types removed from the `throws` clause. */
    val removedThrowsTypes: List<ApiType>

    /** Exception types added to the `throws` clause. */
    val addedThrowsTypes: List<ApiType>

    /** Visibility, modifier, and `forRemoval` changes on the constructor. */
    val modifierChanges: ApiModifierChanges

    /**
     * Filtered annotation changes on the constructor (empty when annotation tracking is disabled).
     */
    val annotationChanges: ApiAnnotationChanges

    /** Constructor documentation change, or `null` if unchanged or doc tracking is disabled. */
    val docChange: ApiDocChange?

    /**
     * Returns `true` when Metalava's synthetic `@ForRemoval` marker status changed (distinct from
     * `@Deprecated(forRemoval = true)`).
     */
    fun hasForRemovalChanged(): Boolean

    /** `true` when the old constructor carried Metalava's synthetic `@ForRemoval` marker. */
    val isOldForRemoval: Boolean

    /** `true` when the new constructor carries Metalava's synthetic `@ForRemoval` marker. */
    val isNewForRemoval: Boolean
}

/** Differences recorded for a matched method. */
interface ApiMethodChange {
    /** Returns `true` when the declared generic type parameters changed. */
    fun hasTypeParametersChanged(): Boolean

    /**
     * Returns `true` when the return type changed (including filtered type-use annotations when
     * [ApiDiffOptions.shouldTrackAnnotations] is enabled).
     */
    fun hasReturnTypeChanged(): Boolean

    /** Returns `true` when the return type nullability changed. */
    fun hasReturnNullabilityChanged(): Boolean

    /**
     * Returns `true` when the parameter list count or types changed (e.g. merged signature change
     * or filtered type-use annotations when [ApiDiffOptions.shouldTrackAnnotations] is enabled).
     */
    fun hasParameterTypesChanged(): Boolean

    /**
     * Unmodifiable list of per-position changes containing only changed parameters in ascending
     * [ApiParameterChange.index] order. Empty when parameter counts differ, even when
     * [hasParameterTypesChanged] is `true`.
     */
    val parameterChanges: List<ApiParameterChange>

    /** Exception types removed from the `throws` clause. */
    val removedThrowsTypes: List<ApiType>

    /** Exception types added to the `throws` clause. */
    val addedThrowsTypes: List<ApiType>

    /**
     * Returns `true` when an annotation element's default value changed (including `null` <->
     * non-null).
     */
    fun hasDefaultValueChanged(): Boolean

    /** Visibility, modifier, and `forRemoval` changes on the method. */
    val modifierChanges: ApiModifierChanges

    /** Filtered annotation changes on the method (empty when annotation tracking is disabled). */
    val annotationChanges: ApiAnnotationChanges

    /** Method documentation change, or `null` if unchanged or doc tracking is disabled. */
    val docChange: ApiDocChange?

    /** Inheritance transition when a local method matched an inherited supertype method. */
    val inheritanceChange: ApiInheritanceChange?

    /**
     * Returns `true` when Metalava's synthetic `@ForRemoval` marker status changed (distinct from
     * `@Deprecated(forRemoval = true)`).
     */
    fun hasForRemovalChanged(): Boolean

    /** `true` when the old method carried Metalava's synthetic `@ForRemoval` marker. */
    val isOldForRemoval: Boolean

    /** `true` when the new method carries Metalava's synthetic `@ForRemoval` marker. */
    val isNewForRemoval: Boolean
}

/** Differences recorded for a matched Kotlin property. */
interface ApiPropertyChange {
    /**
     * Returns `true` when the property type changed (including filtered type-use annotations when
     * [ApiDiffOptions.shouldTrackAnnotations] is enabled).
     */
    fun hasTypeChanged(): Boolean

    /** Returns `true` when the property type nullability changed. */
    fun hasNullabilityChanged(): Boolean

    /**
     * Returns `true` when the extension receiver type changed (including filtered type-use
     * annotations when [ApiDiffOptions.shouldTrackAnnotations] is enabled).
     */
    fun hasReceiverTypeChanged(): Boolean

    /** Returns `true` when the extension receiver type nullability changed. */
    fun hasReceiverNullabilityChanged(): Boolean

    /**
     * Unmodifiable list of per-position changes containing only changed context parameters in
     * ascending [ApiParameterChange.index] order. Matched properties always have equal context
     * parameter counts, so every changed context parameter is represented here.
     */
    val contextParameterChanges: List<ApiParameterChange>

    /** Returns `true` when the declared generic type parameters changed. */
    fun hasTypeParametersChanged(): Boolean

    /** Returns `true` when mutability changed (`val` <-> `var`, i.e. setter presence changed). */
    fun hasMutabilityChanged(): Boolean

    /** Returns `true` when setter visibility changed between two known setter visibilities. */
    fun hasSetterVisibilityChanged(): Boolean

    /** Old setter visibility when [hasSetterVisibilityChanged] is `true`, or `null` otherwise. */
    val oldSetterVisibility: ApiVisibility?

    /** New setter visibility when [hasSetterVisibilityChanged] is `true`, or `null` otherwise. */
    val newSetterVisibility: ApiVisibility?

    /**
     * Getter differences when both old and new properties have a getter and the getter changed, or
     * `null` otherwise. Callers needing presence transitions should compare `oldProperty.getter`
     * and `newProperty.getter` directly.
     */
    val getterChanges: ApiMethodChange?

    /**
     * Setter differences when both old and new properties have a setter and the setter changed, or
     * `null` otherwise (presence transitions are reported via [hasMutabilityChanged]).
     */
    val setterChanges: ApiMethodChange?

    /**
     * Backing field differences when both old and new properties have an exposed backing field and
     * it changed, or `null` otherwise. Callers needing presence transitions should compare
     * `oldProperty.backingField` and `newProperty.backingField` directly.
     */
    val backingFieldChanges: ApiFieldChange?

    /** Visibility, modifier, and `forRemoval` changes on the property. */
    val modifierChanges: ApiModifierChanges

    /** Filtered annotation changes on the property (empty when annotation tracking is disabled). */
    val annotationChanges: ApiAnnotationChanges

    /** Property documentation change, or `null` if unchanged or doc tracking is disabled. */
    val docChange: ApiDocChange?

    /** Inheritance transition when a local property matched an inherited supertype property. */
    val inheritanceChange: ApiInheritanceChange?

    /**
     * Returns `true` when Metalava's synthetic `@ForRemoval` marker status changed (distinct from
     * `@Deprecated(forRemoval = true)`).
     */
    fun hasForRemovalChanged(): Boolean

    /** `true` when the old property carried Metalava's synthetic `@ForRemoval` marker. */
    val isOldForRemoval: Boolean

    /** `true` when the new property carries Metalava's synthetic `@ForRemoval` marker. */
    val isNewForRemoval: Boolean
}

/** Differences recorded for a matched field or enum constant. */
interface ApiFieldChange {
    /**
     * Returns `true` when the field type changed (including filtered type-use annotations when
     * [ApiDiffOptions.shouldTrackAnnotations] is enabled).
     */
    fun hasTypeChanged(): Boolean

    /** Returns `true` when the field type nullability changed. */
    fun hasNullabilityChanged(): Boolean

    /**
     * Returns `true` when the compile-time constant value changed (including `null` <-> non-null).
     */
    fun hasConstantValueChanged(): Boolean

    /** Returns `true` when the field changed between an enum constant and a regular field. */
    fun hasEnumConstantChanged(): Boolean

    /** Visibility, modifier, and `forRemoval` changes on the field. */
    val modifierChanges: ApiModifierChanges

    /** Filtered annotation changes on the field (empty when annotation tracking is disabled). */
    val annotationChanges: ApiAnnotationChanges

    /** Field documentation change, or `null` if unchanged or doc tracking is disabled. */
    val docChange: ApiDocChange?

    /** Inheritance transition when a local field matched an inherited supertype field. */
    val inheritanceChange: ApiInheritanceChange?

    /**
     * Returns `true` when Metalava's synthetic `@ForRemoval` marker status changed (distinct from
     * `@Deprecated(forRemoval = true)`).
     */
    fun hasForRemovalChanged(): Boolean

    /** `true` when the old field carried Metalava's synthetic `@ForRemoval` marker. */
    val isOldForRemoval: Boolean

    /** `true` when the new field carries Metalava's synthetic `@ForRemoval` marker. */
    val isNewForRemoval: Boolean
}
