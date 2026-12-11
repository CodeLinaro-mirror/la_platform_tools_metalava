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

package com.android.tools.metalava.model

import com.android.tools.metalava.model.api.surface.ApiSurfaces
import com.android.tools.metalava.model.api.surface.ApiVariant
import com.android.tools.metalava.model.api.surface.ApiVariantSet
import com.android.tools.metalava.model.api.surface.ApiVariantType

/**
 * Compute which `CORE` and `REMOVED` [ApiVariant]s [item] can be elided in under
 * [additionalOverrides].
 *
 * A method is an elidable override in an [ApiVariant] if an ancestor method with an equivalent
 * signature is already present in the reference API of that variant, meaning this override does not
 * introduce new API surface and does not need to be emitted in signature files.
 */
internal fun computeMethodOverrideElision(
    item: MethodItem,
    apiSurfaces: ApiSurfaces,
    itemApiVariants: ApiVariantSet,
    additionalOverrides: AdditionalOverrides,
    isEquivalentSuperMethod: (superMethod: MethodItem, referenceMask: Int) -> Boolean =
        { superMethod, _ ->
            MethodItem.sameSignature(
                item,
                superMethod,
                compareErasedTypes = additionalOverrides.compareErasedTypes,
            )
        },
): ApiVariantSet {
    if (
        additionalOverrides == AdditionalOverrides.YES &&
            item.isRequiredOverridingMethodForTextStub()
    ) {
        return ApiVariantSet.EMPTY
    }

    val elidableVariants = buildList {
        for (variant in apiSurfaces.variants) {
            if (variant.type != ApiVariantType.CORE && variant.type != ApiVariantType.REMOVED) {
                continue
            }

            val referenceMask = variant.referenceMask()
            val duplicateSuper =
                findLegacyDuplicateSuperMethod(
                    item = item,
                    current = item,
                    referenceMask = referenceMask,
                    visited = hashSetOf(item),
                    isEquivalentSuperMethod = { superMethod ->
                        isEquivalentSuperMethod(superMethod, referenceMask)
                    },
                ) ?: continue

            // For a REMOVED variant, this method is only an elidable override if this method or
            // the duplicate super method has a removed variant in itemApiVariants (rather than
            // merely hasRemovedAnnotation(), which is also true for unfinalized flagged removals
            // that remain in the core API). If neither has a removed variant, the override is
            // purely in the core API and not part of the removed API.
            if (variant.type == ApiVariantType.REMOVED) {
                val allRemoved = ApiVariantSet.ALL_REMOVED
                if (
                    !itemApiVariants.containsAny(allRemoved) &&
                        !duplicateSuper.selectedApi.itemApiVariants.containsAny(allRemoved)
                ) {
                    continue
                }
            }

            add(variant)
        }
    }

    return if (elidableVariants.isEmpty()) {
        ApiVariantSet.EMPTY
    } else {
        apiSurfaces.createVariantSet(elidableVariants)
    }
}

/**
 * Recursively search [current]'s super methods for an ancestor method in the reference API
 * (matching [referenceMask]) that satisfies [isEquivalentSuperMethod], tracking [visited] super
 * methods for cycle safety and avoiding redundant diamond walks.
 *
 * If [item] is abstract and an included super method is concrete, [item] is explicitly
 * re-abstracting a concrete method so traversal stops along that branch rather than eliding against
 * an earlier abstract ancestor.
 */
private fun findLegacyDuplicateSuperMethod(
    item: MethodItem,
    current: MethodItem,
    referenceMask: Int,
    visited: MutableSet<MethodItem>,
    isEquivalentSuperMethod: (MethodItem) -> Boolean,
): MethodItem? {
    for (superMethod in current.superMethods()) {
        if (!visited.add(superMethod)) continue
        if (superMethod.selectedApi.itemApiVariants.bits and referenceMask != 0) {
            if (isEquivalentSuperMethod(superMethod)) {
                return superMethod
            }
            if (item.modifiers.isAbstract && !superMethod.modifiers.isAbstract) {
                continue
            }
        }
        val found =
            findLegacyDuplicateSuperMethod(
                item = item,
                current = superMethod,
                referenceMask = referenceMask,
                visited = visited,
                isEquivalentSuperMethod = isEquivalentSuperMethod,
            )
        if (found != null) {
            return found
        }
    }
    return null
}

/**
 * Filter [superInterfaceMethods] to the leaf interface method of each unique superinterface
 * hierarchy, falling back to [superInterfaceMethods] if every candidate participates in a mutual
 * superinterface cycle.
 */
internal fun MethodItem.getUniqueSuperInterfaceMethods(
    superInterfaceMethods: List<MethodItem>,
): List<MethodItem> {
    if (superInterfaceMethods.size <= 1) return superInterfaceMethods

    val visitCountMap = mutableMapOf<ClassItem, Int>()

    // Perform cycle-safe BFS on all super interfaces of each super interface method's containing
    // interface to determine the leaf interface of each unique hierarchy.
    superInterfaceMethods.forEach {
        val superInterface = it.containingClass
        val visited = hashSetOf(superInterface)
        val queue = ArrayDeque<ClassItem>()
        queue.add(superInterface)
        while (queue.isNotEmpty()) {
            val s = queue.removeFirst()
            visitCountMap[s] = visitCountMap.getOrDefault(s, 0) + 1
            for (interfaceType in s.interfaceTypes) {
                val cls = interfaceType.resolveClass(codebase) ?: continue
                if (visited.add(cls)) {
                    queue.add(cls)
                }
            }
        }
    }

    // If visit count is greater than 1, it means the interface is within the hierarchy of another
    // method, thus filter out. Fall back to `superInterfaceMethods` if a mutual cycle gives every
    // candidate a visit count > 1.
    return superInterfaceMethods
        .filter { visitCountMap[it.containingClass]!! == 1 }
        .ifEmpty { superInterfaceMethods }
}
