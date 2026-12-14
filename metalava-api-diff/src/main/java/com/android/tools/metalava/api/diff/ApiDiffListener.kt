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

/**
 * Receives strictly bracketed, diff-only callbacks in deterministic sorted order.
 *
 * Ordering guarantees:
 * 1. Packages are visited in strict ascending `qualifiedName` order. Unchanged packages emit no
 *    callbacks, while still contributing to [ApiDiffSummary] counts and percentage difference.
 * 2. Within an added or removed package, [onAddedClass] or [onRemovedClass] is emitted in strict
 *    ascending `fullName` order without descending into members.
 * 3. Within a changed package, [onChangedPackageStart] is emitted lazily only when the package has
 *    at least one declaration or class diff. Classes are visited in strict ascending `fullName`
 *    order (removed, added, and changed interleaved).
 * 4. Within a changed class, [onChangedClassStart] is emitted only when the class has at least one
 *    declaration or member diff. Members are emitted in grouped canonical order: constructors, then
 *    methods, then fields (within each kind: removed, then added, then changed), after any
 *    configured signature-change merging.
 */
interface ApiDiffListener {
    /** Called once before any package callbacks for a single [ApiDiffer.diff] invocation. */
    fun onDiffStart(context: ApiDiffContext) {}

    /** Called when [oldPackage] was removed from the API; precedes its [onRemovedClass] calls. */
    fun onRemovedPackageStart(oldPackage: ApiPackage) {}

    /** Called after all [onRemovedClass] calls for removed [oldPackage]. */
    fun onRemovedPackageEnd(oldPackage: ApiPackage) {}

    /** Called when [newPackage] was added to the API; precedes its [onAddedClass] calls. */
    fun onAddedPackageStart(newPackage: ApiPackage) {}

    /** Called after all [onAddedClass] calls for added [newPackage]. */
    fun onAddedPackageEnd(newPackage: ApiPackage) {}

    /** Called before visiting class diffs inside a changed package. */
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

    /** Called after all class callbacks for the enclosing changed package. */
    fun onChangedPackageEnd(
        oldPackage: ApiPackage,
        newPackage: ApiPackage,
        stats: ApiPackageDiffStats,
    ) {}

    /** Called once after all package callbacks with aggregate counts and percentage difference. */
    fun onDiffEnd(summary: ApiDiffSummary) {}
}
