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

/** Summary counts and percentage difference for a changed class. */
interface ApiClassDiffStats {
    /** JDiff-style percentage difference in `[0.0, 100.0]`. */
    val percentDifference: Double

    /** Total local members on the old class (including unchanged members). */
    val oldLocalMemberCount: Int

    /** Total local members on the new class (including unchanged members). */
    val newLocalMemberCount: Int

    /** Number of removed constructors. */
    val constructorsRemoved: Int

    /** Number of added constructors. */
    val constructorsAdded: Int

    /** Number of changed constructors. */
    val constructorsChanged: Int

    /** Number of removed methods. */
    val methodsRemoved: Int

    /** Number of added methods. */
    val methodsAdded: Int

    /** Number of changed methods. */
    val methodsChanged: Int

    /** Number of removed Kotlin properties. */
    val propertiesRemoved: Int

    /** Number of added Kotlin properties. */
    val propertiesAdded: Int

    /** Number of changed Kotlin properties. */
    val propertiesChanged: Int

    /** Number of removed fields and enum constants. */
    val fieldsRemoved: Int

    /** Number of added fields and enum constants. */
    val fieldsAdded: Int

    /** Number of changed fields and enum constants. */
    val fieldsChanged: Int

    /** Sum of all removed, added, and changed member counts on this class. */
    val totalMemberChanges: Int
        get() =
            constructorsRemoved +
                constructorsAdded +
                constructorsChanged +
                methodsRemoved +
                methodsAdded +
                methodsChanged +
                propertiesRemoved +
                propertiesAdded +
                propertiesChanged +
                fieldsRemoved +
                fieldsAdded +
                fieldsChanged
}

/** Summary counts and percentage difference for a changed package. */
interface ApiPackageDiffStats {
    /** Recursive JDiff-style percentage difference in `[0.0, 100.0]`. */
    val percentDifference: Double

    /** Total classes in the old package (including unchanged classes). */
    val oldClassCount: Int

    /** Total classes in the new package (including unchanged classes). */
    val newClassCount: Int

    /** Total type aliases in the old package (including unchanged type aliases). */
    val oldTypeAliasCount: Int

    /** Total type aliases in the new package (including unchanged type aliases). */
    val newTypeAliasCount: Int

    /** Number of removed classes in this package. */
    val classesRemoved: Int

    /** Number of added classes in this package. */
    val classesAdded: Int

    /** Number of changed classes in this package. */
    val classesChanged: Int

    /** Number of removed type aliases in this package. */
    val typeAliasesRemoved: Int

    /** Number of added type aliases in this package. */
    val typeAliasesAdded: Int

    /** Number of changed type aliases in this package. */
    val typeAliasesChanged: Int
}

/**
 * Aggregate counts and percentage difference delivered to [ApiDiffListener.onDiffEnd].
 *
 * Class and member counts are highest-level counts matching JDiff statistics: classes inside added
 * or removed packages and members inside added or removed classes are excluded.
 */
interface ApiDiffSummary {
    /** Display name of the baseline/old API. */
    val oldApiName: String

    /** Display name of the current/new API. */
    val newApiName: String

    /** Recursive JDiff-style overall percentage difference in `[0.0, 100.0]`. */
    val percentDifference: Double

    /** Total packages in the old API (including unchanged packages). */
    val oldPackageCount: Int

    /** Total packages in the new API (including unchanged packages). */
    val newPackageCount: Int

    /** Number of removed packages. */
    val packagesRemoved: Int

    /** Number of added packages. */
    val packagesAdded: Int

    /** Number of changed packages. */
    val packagesChanged: Int

    /** Number of removed classes inside changed packages. */
    val classesRemoved: Int

    /** Number of added classes inside changed packages. */
    val classesAdded: Int

    /** Number of changed classes inside changed packages. */
    val classesChanged: Int

    /** Number of removed type aliases inside changed packages. */
    val typeAliasesRemoved: Int

    /** Number of added type aliases inside changed packages. */
    val typeAliasesAdded: Int

    /** Number of changed type aliases inside changed packages. */
    val typeAliasesChanged: Int

    /** Number of removed constructors inside changed classes. */
    val constructorsRemoved: Int

    /** Number of added constructors inside changed classes. */
    val constructorsAdded: Int

    /** Number of changed constructors inside changed classes. */
    val constructorsChanged: Int

    /** Number of removed methods inside changed classes. */
    val methodsRemoved: Int

    /** Number of added methods inside changed classes. */
    val methodsAdded: Int

    /** Number of changed methods inside changed classes. */
    val methodsChanged: Int

    /** Number of removed Kotlin properties inside changed classes. */
    val propertiesRemoved: Int

    /** Number of added Kotlin properties inside changed classes. */
    val propertiesAdded: Int

    /** Number of changed Kotlin properties inside changed classes. */
    val propertiesChanged: Int

    /** Number of removed fields inside changed classes. */
    val fieldsRemoved: Int

    /** Number of added fields inside changed classes. */
    val fieldsAdded: Int

    /** Number of changed fields inside changed classes. */
    val fieldsChanged: Int
}
