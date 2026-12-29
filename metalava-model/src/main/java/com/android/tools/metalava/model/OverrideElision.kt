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

import com.android.tools.metalava.model.api.surface.ApiSurface
import com.android.tools.metalava.model.api.surface.ApiSurfaces
import com.android.tools.metalava.model.api.surface.ApiVariant
import com.android.tools.metalava.model.api.surface.ApiVariantSet
import com.android.tools.metalava.model.api.surface.ApiVariantType

/**
 * Result of computing override elision for a [MethodItem] across an [ApiSurfaces] hierarchy.
 *
 * @property elidableApiVariants the `CORE` and `REMOVED` variants in which the method is covered by
 *   an equivalent visible super method and can be elided.
 * @property deltaRequiredVariants any wider-surface `CORE` or `REMOVED` variants in which a method
 *   elided from its own surface must be emitted into the wider surface's delta signature file
 *   because a wider-surface supertype requires the override.
 */
internal class MethodOverrideElision(
    val elidableApiVariants: ApiVariantSet,
    val deltaRequiredVariants: ApiVariantSet,
) {
    companion object {
        val EMPTY = MethodOverrideElision(ApiVariantSet.EMPTY, ApiVariantSet.EMPTY)
    }
}

/**
 * Outcome of checking whether a [MethodItem] can be elided against visible super methods in a given
 * API variant's reference mask.
 */
private sealed interface OverrideElisionResult {
    /** The method cannot be elided and must be emitted in the API variant. */
    data object NotElidable : OverrideElisionResult

    /**
     * The method can be elided because it is covered by [coveringSuperMethod] (or by an implicit
     * `java.lang.Object` method when [coveringSuperMethod] is `null` in a signature codebase where
     * `java.lang.Object` has no loaded methods).
     */
    data class Elidable(val coveringSuperMethod: MethodItem?) : OverrideElisionResult
}

/**
 * The nearest visible superclass method and maximally specific visible superinterface methods for a
 * [MethodItem] within a single API variant's reference mask.
 */
private class VisibleSuperMethods(
    val superClassMethod: MethodItem?,
    val superInterfaceMethods: List<MethodItem>,
)

/** Shared immutable `public` modifier list used to match implicit `java.lang.Object` methods. */
private val PUBLIC_OBJECT_METHOD_MODIFIERS = createImmutableModifiers(VisibilityLevel.PUBLIC)

/**
 * Compute which `CORE` and `REMOVED` [ApiVariant]s [item] can be elided in under
 * [additionalOverrides], along with any wider-surface delta variants where the override must be
 * emitted because it was elided in its own surface.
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
    isEquivalentImplicitJavaLangObject: () -> Boolean = { true },
): MethodOverrideElision {
    if (
        additionalOverrides == AdditionalOverrides.YES &&
            item.isRequiredOverridingMethodForTextStub()
    ) {
        return MethodOverrideElision.EMPTY
    }

    val elidableVariants = buildList {
        for (variant in apiSurfaces.variants) {
            if (variant.type != ApiVariantType.CORE && variant.type != ApiVariantType.REMOVED) {
                continue
            }

            val referenceMask = variant.referenceMask()
            val elisionResult =
                findCoveringSuperMethodForMode(
                    item = item,
                    referenceMask = referenceMask,
                    additionalOverrides = additionalOverrides,
                    isEquivalentSuperMethod = { superMethod ->
                        isEquivalentSuperMethod(superMethod, referenceMask)
                    },
                    isEquivalentImplicitJavaLangObject = isEquivalentImplicitJavaLangObject,
                )

            if (elisionResult !is OverrideElisionResult.Elidable) {
                continue
            }

            // For a REMOVED variant, this method is only an elidable override if this method or
            // the covering super method has a removed variant in itemApiVariants (rather than
            // merely hasRemovedAnnotation(), which is also true for unfinalized flagged removals
            // that remain in the core API). If neither has a removed variant, the override is
            // purely in the core API and not part of the removed API.
            if (variant.type == ApiVariantType.REMOVED) {
                val allRemoved = ApiVariantSet.ALL_REMOVED
                val coveringSuperHasRemoved =
                    elisionResult.coveringSuperMethod
                        ?.selectedApi
                        ?.itemApiVariants
                        ?.containsAny(allRemoved) == true
                if (!itemApiVariants.containsAny(allRemoved) && !coveringSuperHasRemoved) {
                    continue
                }
            }

            add(variant)
        }
    }

    if (elidableVariants.isEmpty()) {
        return MethodOverrideElision.EMPTY
    }

    val elidableApiVariants = apiSurfaces.createVariantSet(elidableVariants)
    val deltaRequiredVariants =
        if (additionalOverrides == AdditionalOverrides.MINIMAL) {
            computeDeltaRequiredOverrideVariants(
                apiSurfaces = apiSurfaces,
                itemApiVariants = itemApiVariants,
                elidableApiVariants = elidableApiVariants,
            )
        } else {
            ApiVariantSet.EMPTY
        }
    return MethodOverrideElision(
        elidableApiVariants = elidableApiVariants,
        deltaRequiredVariants = deltaRequiredVariants,
    )
}

/**
 * Return `true` if every `CORE` variant of [item] in [itemApiVariants] (and, under
 * [AdditionalOverrides.MINIMAL], every wider extending surface's `CORE` variant) is covered by an
 * equivalent visible super method under [additionalOverrides].
 */
internal fun isMethodCoveredBySuperMethods(
    item: MethodItem,
    apiSurfaces: ApiSurfaces,
    itemApiVariants: ApiVariantSet,
    additionalOverrides: AdditionalOverrides,
    isEquivalentSuperMethod: (superMethod: MethodItem, referenceMask: Int) -> Boolean,
    isEquivalentImplicitJavaLangObject: () -> Boolean = { true },
): Boolean {
    if (
        additionalOverrides == AdditionalOverrides.YES &&
            item.isRequiredOverridingMethodForTextStub()
    ) {
        return false
    }

    val ownSurface = itemApiVariants.narrowestSurfaceFor(apiSurfaces)
    var checkedAny = false
    for (variant in apiSurfaces.variants) {
        if (variant.type != ApiVariantType.CORE) continue
        val isOwnVariant = variant in itemApiVariants
        val isWiderExtendingSurface =
            additionalOverrides == AdditionalOverrides.MINIMAL &&
                ownSurface != null &&
                ownSurface.variantFor(ApiVariantType.CORE) in itemApiVariants &&
                variant.surface != ownSurface &&
                ownSurface in variant.surface.includedSurfaces
        if (!isOwnVariant && !isWiderExtendingSurface) continue
        checkedAny = true
        val referenceMask = variant.referenceMask()
        val elisionResult =
            findCoveringSuperMethodForMode(
                item = item,
                referenceMask = referenceMask,
                additionalOverrides = additionalOverrides,
                isEquivalentSuperMethod = { superMethod ->
                    isEquivalentSuperMethod(superMethod, referenceMask)
                },
                isEquivalentImplicitJavaLangObject = isEquivalentImplicitJavaLangObject,
            )
        if (elisionResult !is OverrideElisionResult.Elidable) {
            return false
        }
    }
    return checkedAny
}

/**
 * Dispatch override elision for [item] in [referenceMask] to [findCoveringSuperMethod] under
 * [AdditionalOverrides.MINIMAL] or to [findLegacyDuplicateSuperMethod] under legacy modes.
 */
private fun findCoveringSuperMethodForMode(
    item: MethodItem,
    referenceMask: Int,
    additionalOverrides: AdditionalOverrides,
    isEquivalentSuperMethod: (MethodItem) -> Boolean,
    isEquivalentImplicitJavaLangObject: () -> Boolean,
): OverrideElisionResult =
    if (additionalOverrides == AdditionalOverrides.MINIMAL) {
        findCoveringSuperMethod(
            item = item,
            referenceMask = referenceMask,
            isEquivalentSuperMethod = isEquivalentSuperMethod,
            isEquivalentImplicitJavaLangObject = isEquivalentImplicitJavaLangObject,
        )
    } else {
        findLegacyDuplicateSuperMethod(
                item = item,
                current = item,
                referenceMask = referenceMask,
                visited = hashSetOf(item),
                isEquivalentSuperMethod = isEquivalentSuperMethod,
            )
            ?.let { OverrideElisionResult.Elidable(it) } ?: OverrideElisionResult.NotElidable
    }

/**
 * Determine whether [item] can be elided in the API surface represented by [referenceMask].
 *
 * Unlike the legacy [AdditionalOverrides.YES] path (which consults a surface-agnostic
 * `requiresOverride` cache and treats `java.lang.Object` methods and single interface `default`
 * methods on `final` classes as required), this evaluates visibility per variant against the
 * emitted methods in [referenceMask] (skipping super methods that are not emitted in any variant
 * covered by [referenceMask]) using JLS inheritance rules:
 * - For interfaces, an override is required if more than one maximally specific visible
 *   superinterface declares the method and at least one of them is `default` (JLS §9.4.1.3).
 *   Otherwise it is elidable if any visible superinterface method satisfies
 *   [isEquivalentSuperMethod].
 * - For classes, enums, and records:
 *     - Concrete methods with a visible superclass method (including `java.lang.Object`) are
 *       required if that superclass method is `abstract`, and elidable if it is concrete and
 *       satisfies [isEquivalentSuperMethod].
 *     - Concrete methods with no visible superclass method (and not satisfied by implicit
 *       `java.lang.Object` in signature codebases) are required if any maximally specific visible
 *       superinterface method is `abstract`, if more than one visible superinterface provides a
 *       `default` method (JLS §8.4.8.4), or if the containing class is subclassable (not `final`,
 *       `enum`, or `record`). On non-subclassable classes, a single `default` superinterface method
 *       elides the override if it satisfies [isEquivalentSuperMethod].
 *     - Abstract methods are required when re-abstracting a concrete superclass method or when any
 *       visible superinterface provides a `default` method without a visible `abstract` superclass
 *       method overriding it; otherwise they are elidable when covered by a visible `abstract`
 *       super method satisfying [isEquivalentSuperMethod].
 */
private fun findCoveringSuperMethod(
    item: MethodItem,
    referenceMask: Int,
    isEquivalentSuperMethod: (MethodItem) -> Boolean,
    isEquivalentImplicitJavaLangObject: () -> Boolean = { true },
): OverrideElisionResult {
    // Private and static methods cannot be overriding methods.
    if (item.modifiers.isPrivate || item.modifiers.isStatic) {
        return OverrideElisionResult.NotElidable
    }

    val containingClass = item.containingClass
    val visibleSupers = collectVisibleSuperMethods(item, referenceMask)

    if (containingClass.isInterface) {
        val superInterfaces = visibleSupers.superInterfaceMethods
        if (superInterfaces.isEmpty()) {
            return OverrideElisionResult.NotElidable
        }

        // JLS §9.4.1.3: inheriting multiple maximally specific superinterface methods is a
        // compile error whenever at least one of them is `default` (`default`+`default` or
        // `default`+`abstract`), whereas inheriting multiple `abstract` methods is valid.
        if (superInterfaces.size > 1 && superInterfaces.any { it.modifiers.isDefault }) {
            return OverrideElisionResult.NotElidable
        }
        return superInterfaces.firstOrNull(isEquivalentSuperMethod)?.let {
            OverrideElisionResult.Elidable(it)
        } ?: OverrideElisionResult.NotElidable
    }

    if (
        !containingClass.isClass &&
            !containingClass.isEnum &&
            containingClass.classKind != ClassKind.RECORD
    ) {
        return OverrideElisionResult.NotElidable
    }

    val superClassMethod = visibleSupers.superClassMethod
    val superInterfaceMethods = visibleSupers.superInterfaceMethods

    if (item.modifiers.isAbstract) {
        if (superClassMethod != null) {
            // Re-abstracting a concrete superclass method must be retained; otherwise an
            // equivalent visible abstract superclass method covers this declaration (and takes
            // precedence over any interface defaults per JLS §8.4.8.1).
            return if (
                superClassMethod.modifiers.isAbstract && isEquivalentSuperMethod(superClassMethod)
            ) {
                OverrideElisionResult.Elidable(superClassMethod)
            } else {
                OverrideElisionResult.NotElidable
            }
        }

        // Every class implicitly extends `java.lang.Object`. With no visible superclass method
        // already re-abstracting it, an `abstract` override of an overridable `java.lang.Object`
        // method is re-abstracting a concrete superclass method and must not be elided against an
        // interface declaration (even when `java.lang.Object` is absent or only partially populated
        // in a signature codebase).
        if (item.overridesJavaLangObjectMethod()) {
            return OverrideElisionResult.NotElidable
        }

        // Re-abstracting an interface `default` method (or resolving an `abstract`+`default`
        // conflict on an abstract class) must be retained.
        if (superInterfaceMethods.any { it.modifiers.isDefault }) {
            return OverrideElisionResult.NotElidable
        }

        return superInterfaceMethods.firstOrNull(isEquivalentSuperMethod)?.let {
            OverrideElisionResult.Elidable(it)
        } ?: OverrideElisionResult.NotElidable
    }

    // Concrete method on a class, enum, or record.
    if (superClassMethod != null) {
        // A visible abstract superclass method requires a concrete override; a visible concrete
        // superclass method (including `java.lang.Object`) satisfies all interface declarations
        // per JLS §8.4.8 and elides the override when the signatures are equivalent.
        return if (
            !superClassMethod.modifiers.isAbstract && isEquivalentSuperMethod(superClassMethod)
        ) {
            OverrideElisionResult.Elidable(superClassMethod)
        } else {
            OverrideElisionResult.NotElidable
        }
    }

    // TextCodebase parity: when `java.lang.Object` does not declare this method in the codebase
    // (e.g. a signature codebase where `java.lang.Object` is absent or only partially populated
    // with other methods such as `finalize()`), treat public concrete overrides matching
    // `Object.equals`/`hashCode`/`toString` as covered by the implicit `java.lang.Object`
    // superclass method.
    if (
        item.matchesPublicJavaLangObjectMethod() &&
            item.codebase.isMissingJavaLangObjectMethod(item) &&
            isEquivalentImplicitJavaLangObject()
    ) {
        return OverrideElisionResult.Elidable(coveringSuperMethod = null)
    }

    if (superInterfaceMethods.isEmpty()) {
        return OverrideElisionResult.NotElidable
    }

    // Any visible abstract superinterface method requires a concrete override.
    if (superInterfaceMethods.any { it.modifiers.isAbstract }) {
        return OverrideElisionResult.NotElidable
    }

    // All remaining visible superinterface methods are `default`. More than one unrelated default
    // is a JLS §8.4.8.4 conflict even on `final`/`enum`/`record` classes.
    if (superInterfaceMethods.size > 1) {
        return OverrideElisionResult.NotElidable
    }

    // For a single visible interface `default` method, keep the concrete override on subclassable
    // classes so reverse-dependency subclasses continue to inherit a concrete class method (and
    // avoid conflicts when implementing another interface with the same method), while eliding it
    // on non-subclassable (`final`, `enum`, or `record`) classes when the signature matches.
    val isNonSubclassable =
        containingClass.modifiers.isFinal ||
            containingClass.isEnum ||
            containingClass.classKind == ClassKind.RECORD
    val defaultSuperMethod = superInterfaceMethods[0]
    return if (isNonSubclassable && isEquivalentSuperMethod(defaultSuperMethod)) {
        OverrideElisionResult.Elidable(defaultSuperMethod)
    } else {
        OverrideElisionResult.NotElidable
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
 * Walk [item]'s super method hierarchy with cycle protection, stopping at the first emitted (i.e.
 * included and non-elided) super method in [referenceMask] on each path and separating the nearest
 * visible superclass method from maximally specific visible superinterface methods.
 *
 * Super methods that are not emitted in any variant covered by [referenceMask] are absent from the
 * combined signature files and from-text stubs, so traversal continues past them to their super
 * methods. For example, an elided override on an intermediate `@Deprecated` superclass is not
 * emitted and must not block eliding a non-deprecated subclass override against an earlier
 * non-deprecated ancestor. Conversely, a method emitted in a narrower base surface (or via
 * `superClassApiVariants` in an intermediate delta) remains visible in wider extending surfaces.
 */
private fun collectVisibleSuperMethods(
    item: MethodItem,
    referenceMask: Int,
): VisibleSuperMethods {
    val visitedMethods = hashSetOf(item)
    val queue = ArrayDeque<MethodItem>()

    fun enqueue(method: MethodItem) {
        if (visitedMethods.add(method)) {
            queue.add(method)
        }
    }

    // When `item` was duplicated from a hidden ancestor (`inheritedFrom`), `item.superMethods()`
    // starts from `inheritedFrom` and may omit interfaces implemented by `item.containingClass`
    // (or intermediate superclasses between `containingClass` and `inheritedFrom`). Collect
    // matching overrideable methods from those classes first so any closer superclass method,
    // abstract interface requirement, or default conflict on the subclass is included.
    val inheritedFrom = item.inheritedFrom
    if (inheritedFrom != null && inheritedFrom != item.containingClass) {
        val visitedSuperClasses = hashSetOf<ClassItem>()
        val visitedInterfaces = hashSetOf<ClassItem>(item.containingClass, inheritedFrom)
        var cls: ClassItem? = item.containingClass
        while (cls != null && cls != inheritedFrom && visitedSuperClasses.add(cls)) {
            if (cls != item.containingClass) {
                cls.findMethod(item)?.let { superMethod ->
                    if (!superMethod.modifiers.isPrivate && !superMethod.modifiers.isStatic) {
                        enqueue(superMethod)
                    }
                }
            }
            collectInterfaceSuperMethods(item, cls, visitedInterfaces, ::enqueue)
            cls = cls.superClass
        }
    }

    for (superMethod in item.superMethods()) {
        enqueue(superMethod)
    }

    var visibleSuperClassMethod: MethodItem? = null
    val visibleSuperInterfaceMethods = LinkedHashSet<MethodItem>()
    val isRecord = item.containingClass.classKind == ClassKind.RECORD

    while (queue.isNotEmpty()) {
        val current = queue.removeFirst()

        // `java.lang.Record` declares abstract `equals`/`hashCode`/`toString`, which javac
        // automatically synthesizes for every `record` declaration (and stubs emitted with
        // `java-record-classes=no` do not extend `java.lang.Record`). Walk through
        // `java.lang.Record` to `java.lang.Object` so record overrides of `Object` methods are not
        // treated as implementing an abstract superclass method.
        if (isRecord && current.containingClass.qualifiedName == JAVA_LANG_RECORD) {
            for (superMethod in current.superMethods()) {
                enqueue(superMethod)
            }
            continue
        }

        if (isEmittedInReferenceApi(current, referenceMask)) {
            if (current.containingClass.isInterface || current.containingClass.isAnnotationType) {
                visibleSuperInterfaceMethods.add(current)
            } else if (visibleSuperClassMethod == null) {
                visibleSuperClassMethod = current
            }
        } else {
            for (superMethod in current.superMethods()) {
                enqueue(superMethod)
            }
        }
    }

    val uniqueInterfaceMethods =
        if (visibleSuperInterfaceMethods.size > 1) {
            item.getUniqueSuperInterfaceMethods(visibleSuperInterfaceMethods.toList())
        } else {
            visibleSuperInterfaceMethods.toList()
        }

    return VisibleSuperMethods(
        superClassMethod = visibleSuperClassMethod,
        superInterfaceMethods = uniqueInterfaceMethods,
    )
}

/**
 * Return `true` if [current] is emitted in at least one API variant covered by [referenceMask]
 * (mirroring `ApiSurfacePredicate.emitFilter`: present in `itemApiVariants` or
 * `superClassApiVariants` and not elided in that variant).
 */
private fun isEmittedInReferenceApi(
    current: MethodItem,
    referenceMask: Int,
): Boolean {
    val selectedApi = current.selectedApi
    val deltaBits = selectedApi.itemApiVariants.bits or selectedApi.superClassApiVariants.bits
    val emittedBits = deltaBits and selectedApi.elidableApiVariants.bits.inv()
    return (emittedBits and referenceMask) != 0
}

/**
 * Recursively collect the nearest overrideable methods matching [item] from interfaces implemented
 * by [cls], tracking [visitedInterfaces] to avoid revisiting diamond or cyclic interfaces.
 */
private fun collectInterfaceSuperMethods(
    item: MethodItem,
    cls: ClassItem,
    visitedInterfaces: MutableSet<ClassItem>,
    onFound: (MethodItem) -> Unit,
) {
    for (interfaceType in cls.interfaceTypes) {
        val superInterface = interfaceType.resolveClass(item.codebase) ?: continue
        if (!visitedInterfaces.add(superInterface)) continue
        val superMethod = superInterface.findMethod(item)
        if (superMethod != null) {
            if (!superMethod.modifiers.isPrivate && !superMethod.modifiers.isStatic) {
                onFound(superMethod)
            }
        } else {
            collectInterfaceSuperMethods(item, superInterface, visitedInterfaces, onFound)
        }
    }
}

/**
 * Return `true` if `java.lang.Object` does not declare a method matching [item] in this [Codebase],
 * as happens in a signature codebase where `java.lang.Object` is absent or only partially populated
 * (e.g. declaring only `finalize()` or a `@SystemApi` method).
 */
private fun Codebase.isMissingJavaLangObjectMethod(item: MethodItem): Boolean =
    findClass(JAVA_LANG_OBJECT)?.findMethod(item) == null

/**
 * Return `true` if this method has the name and parameter list of an overridable concrete method
 * declared on `java.lang.Object` (`equals(Object)`, `hashCode()`, `toString()`, `clone()`, or
 * `finalize()`).
 */
private fun MethodItem.overridesJavaLangObjectMethod(): Boolean =
    when (name) {
        "equals" ->
            parameters.size == 1 &&
                parameters[0].type.let {
                    it is ClassTypeItem && it.qualifiedName == JAVA_LANG_OBJECT
                }
        "hashCode",
        "toString",
        "clone",
        "finalize" -> parameters.isEmpty()
        else -> false
    }

/**
 * Return `true` if this method has the same API signature as one of `java.lang.Object`'s public
 * overridable methods (`public boolean equals(java.lang.Object)`, `public int hashCode()`, or
 * `public java.lang.String toString()`).
 */
private fun MethodItem.matchesPublicJavaLangObjectMethod(): Boolean {
    if (typeParameterList.isNotEmpty() || throwsTypes.isNotEmpty()) return false
    if (!modifiers.equivalentTo(this, PUBLIC_OBJECT_METHOD_MODIFIERS)) return false
    return when (name) {
        "equals" ->
            returnType.let {
                it is PrimitiveTypeItem && it.kind == PrimitiveTypeItem.Primitive.BOOLEAN
            } &&
                parameters.size == 1 &&
                parameters[0].type.let {
                    it is ClassTypeItem && it.qualifiedName == JAVA_LANG_OBJECT
                }
        "hashCode" ->
            returnType.let {
                it is PrimitiveTypeItem && it.kind == PrimitiveTypeItem.Primitive.INT
            } && parameters.isEmpty()
        "toString" ->
            returnType.let { it is ClassTypeItem && it.qualifiedName == JAVA_LANG_STRING } &&
                parameters.isEmpty()
        else -> false
    }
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

/**
 * Compute any wider-surface `CORE` or `REMOVED` variants in which a method belonging to a narrower
 * surface must be emitted into the wider surface's delta signature file because it was elided in
 * its own surface (and thus omitted from the base signature file) but is not elidable in the wider
 * surface (for example, a `public` class overriding `Object.toString()` when a `@SystemApi`
 * abstract superclass re-abstracts `toString()`).
 *
 * Only the narrowest wider surface(s) requiring the override are included so surfaces that extend
 * them do not duplicate the method in their own delta signature files.
 */
private fun computeDeltaRequiredOverrideVariants(
    apiSurfaces: ApiSurfaces,
    itemApiVariants: ApiVariantSet,
    elidableApiVariants: ApiVariantSet,
): ApiVariantSet {
    if (elidableApiVariants.isEmpty()) return ApiVariantSet.EMPTY

    val ownSurface = itemApiVariants.narrowestSurfaceFor(apiSurfaces) ?: return ApiVariantSet.EMPTY
    var requiredVariants = ApiVariantSet.EMPTY
    for (variantType in listOf(ApiVariantType.CORE, ApiVariantType.REMOVED)) {
        val ownVariant = ownSurface.variantFor(variantType)
        if (ownVariant !in itemApiVariants || ownVariant !in elidableApiVariants) {
            continue
        }

        val emittedDeltaSurfaces = mutableListOf<ApiSurface>()
        for (surface in apiSurfaces.all) {
            if (surface == ownSurface || ownSurface !in surface.includedSurfaces) continue
            val variant = surface.variantFor(variantType)
            if (variant in elidableApiVariants) continue
            if (emittedDeltaSurfaces.any { it in surface.includedSurfaces }) continue
            emittedDeltaSurfaces.add(surface)
            requiredVariants += variant
        }
    }
    return requiredVariants
}
