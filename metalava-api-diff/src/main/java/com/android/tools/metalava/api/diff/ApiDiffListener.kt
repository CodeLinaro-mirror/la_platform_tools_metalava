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

import com.android.tools.metalava.api.model.ApiClass
import com.android.tools.metalava.api.model.ApiConstructor
import com.android.tools.metalava.api.model.ApiField
import com.android.tools.metalava.api.model.ApiMethod
import com.android.tools.metalava.api.model.ApiPackage
import com.android.tools.metalava.api.model.ApiProperty
import com.android.tools.metalava.api.model.ApiTypeAlias

/**
 * Receives strictly bracketed, diff-only callbacks in deterministic sorted order.
 *
 * Ordering guarantees:
 * 1. Packages are visited in strict ascending `qualifiedName` order. Unchanged packages emit no
 *    callbacks, while still contributing to [ApiDiffSummary] counts and percentage difference.
 * 2. Within an added or removed package, [onAddedClass] / [onAddedTypeAlias] or [onRemovedClass] /
 *    [onRemovedTypeAlias] is emitted in strict ascending `fullName` order (classes before type
 *    aliases) without descending into members.
 * 3. Within a changed package, [onChangedPackageStart] is emitted lazily only when the package has
 *    at least one declaration, class, or type alias diff. Classes are visited in strict ascending
 *    `fullName` order (removed, added, and changed interleaved), followed by type aliases in strict
 *    ascending `fullName` order (removed, added, and changed interleaved).
 * 4. Within a changed class, [onChangedClassStart] is emitted only when the class has at least one
 *    declaration or member diff. Members are emitted in grouped canonical order: constructors, then
 *    methods, then properties, then fields (within each kind: removed, then added, then changed),
 *    after any configured signature-change merging.
 */
interface ApiDiffListener {
    /** Called once before any package callbacks for a single [ApiDiffer.diff] invocation. */
    fun onDiffStart(context: ApiDiffContext) {}

    /**
     * Called when [oldPackage] was removed from the API; precedes its [onRemovedClass] and
     * [onRemovedTypeAlias] calls.
     */
    fun onRemovedPackageStart(oldPackage: ApiPackage) {}

    /**
     * Called after all [onRemovedClass] and [onRemovedTypeAlias] calls for removed [oldPackage].
     */
    fun onRemovedPackageEnd(oldPackage: ApiPackage) {}

    /**
     * Called when [newPackage] was added to the API; precedes its [onAddedClass] and
     * [onAddedTypeAlias] calls.
     */
    fun onAddedPackageStart(newPackage: ApiPackage) {}

    /** Called after all [onAddedClass] and [onAddedTypeAlias] calls for added [newPackage]. */
    fun onAddedPackageEnd(newPackage: ApiPackage) {}

    /** Called before visiting class and type alias diffs inside a changed package. */
    fun onChangedPackageStart(
        oldPackage: ApiPackage,
        newPackage: ApiPackage,
        changes: ApiPackageChange,
    ) {}

    /** Called for a removed class inside either a removed package or a changed package. */
    fun onRemovedClass(oldClass: ApiClass) {}

    /** Called for an added class inside either an added package or a changed package. */
    fun onAddedClass(newClass: ApiClass) {}

    /** Called before visiting member diffs inside a changed class. */
    fun onChangedClassStart(
        oldClass: ApiClass,
        newClass: ApiClass,
        changes: ApiClassChange,
    ) {}

    /** Called for a constructor removed from the enclosing changed class. */
    fun onRemovedConstructor(oldConstructor: ApiConstructor) {}

    /** Called for a constructor added to the enclosing changed class. */
    fun onAddedConstructor(newConstructor: ApiConstructor) {}

    /** Called for a matched constructor with declaration or signature changes. */
    fun onChangedConstructor(
        oldConstructor: ApiConstructor,
        newConstructor: ApiConstructor,
        changes: ApiConstructorChange,
    ) {}

    /** Called for a method removed from the enclosing changed class. */
    fun onRemovedMethod(oldMethod: ApiMethod) {}

    /** Called for a method added to the enclosing changed class. */
    fun onAddedMethod(newMethod: ApiMethod) {}

    /** Called for a matched method with declaration or signature changes. */
    fun onChangedMethod(
        oldMethod: ApiMethod,
        newMethod: ApiMethod,
        changes: ApiMethodChange,
    ) {}

    /** Called for a Kotlin property removed from the enclosing changed class. */
    fun onRemovedProperty(oldProperty: ApiProperty) {}

    /** Called for a Kotlin property added to the enclosing changed class. */
    fun onAddedProperty(newProperty: ApiProperty) {}

    /** Called for a matched Kotlin property with declaration or accessor changes. */
    fun onChangedProperty(
        oldProperty: ApiProperty,
        newProperty: ApiProperty,
        changes: ApiPropertyChange,
    ) {}

    /** Called for a field or enum constant removed from the enclosing changed class. */
    fun onRemovedField(oldField: ApiField) {}

    /** Called for a field or enum constant added to the enclosing changed class. */
    fun onAddedField(newField: ApiField) {}

    /** Called for a matched field or enum constant with declaration changes. */
    fun onChangedField(
        oldField: ApiField,
        newField: ApiField,
        changes: ApiFieldChange,
    ) {}

    /** Called after all member callbacks for the enclosing changed class. */
    fun onChangedClassEnd(
        oldClass: ApiClass,
        newClass: ApiClass,
        stats: ApiClassDiffStats,
    ) {}

    /** Called for a removed type alias inside either a removed package or a changed package. */
    fun onRemovedTypeAlias(oldTypeAlias: ApiTypeAlias) {}

    /** Called for an added type alias inside either an added package or a changed package. */
    fun onAddedTypeAlias(newTypeAlias: ApiTypeAlias) {}

    /** Called for a matched type alias with declaration changes inside a changed package. */
    fun onChangedTypeAlias(
        oldTypeAlias: ApiTypeAlias,
        newTypeAlias: ApiTypeAlias,
        changes: ApiTypeAliasChange,
    ) {}

    /** Called after all class and type alias callbacks for the enclosing changed package. */
    fun onChangedPackageEnd(
        oldPackage: ApiPackage,
        newPackage: ApiPackage,
        stats: ApiPackageDiffStats,
    ) {}

    /** Called once after all package callbacks with aggregate counts and percentage difference. */
    fun onDiffEnd(summary: ApiDiffSummary) {}
}
