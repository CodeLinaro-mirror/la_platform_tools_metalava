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

package com.android.tools.metalava.model.snapshot

import com.android.tools.metalava.model.ClassItem
import com.android.tools.metalava.model.ClassTypeItem
import com.android.tools.metalava.model.Codebase
import com.android.tools.metalava.model.FilterPredicate
import com.android.tools.metalava.model.MethodItem
import com.android.tools.metalava.model.SelectableItem
import com.android.tools.metalava.model.TypeComparator
import com.android.tools.metalava.model.api.SnapshotSelectedApi
import com.android.tools.metalava.model.api.surface.ApiVariantSet
import com.android.tools.metalava.model.api.surface.ApiVariantType
import com.android.tools.metalava.model.item.DefaultCodebase
import java.util.IdentityHashMap

/**
 * Post-processes a reverted snapshot [Codebase] constructed by [CodebaseSnapshotTaker]:
 * 1. Recomputes [SnapshotSelectedApi.elidableApiVariants] for reversion-affected methods on
 *    non-prefiltered (source) codebases against the post-revert hierarchy.
 * 2. Applies [postSnapshotEmitFilter] (if any) to update [SelectableItem.emit].
 */
internal class SnapshotRevertPostProcessor(
    private val originalCodebase: Codebase,
    private val snapshotCodebase: DefaultCodebase,
    private val revertItemGetter: (SelectableItem) -> SelectableItem?,
    private val isRevertedPredicate: (SelectableItem) -> Boolean,
    private val memberReferenceFilter: FilterPredicate?,
    private val postSnapshotEmitFilter: FilterPredicate?,
    private val addAdditionalOverrides: Boolean,
) {
    /** Memoized results of [hasRevertedSupertypeChange]. */
    private val directSupertypeChangeCache = IdentityHashMap<ClassItem, Boolean>()

    /** Memoized results of [hasRevertedSupertypeChangeOnSelfOrAncestor]. */
    private val revertedSupertypeChangeCache = IdentityHashMap<ClassItem, Boolean>()

    /** Memoized results of [hasRevertedClassModifierChangeOnSelfOrAncestor]. */
    private val revertedClassModifierChangeCache = IdentityHashMap<ClassItem, Boolean>()

    /** Snapshot methods that were reverted to a previously released [MethodItem]. */
    private val revertedSnapshotMethods = IdentityHashMap<MethodItem, Unit>()

    /**
     * Snapshot methods whose `revertItem` was synthesized by duplicating an inherited ancestor
     * method rather than declared directly on the class in the previously released API.
     */
    private val synthesizedInheritedRevertMethods = IdentityHashMap<MethodItem, Unit>()

    /**
     * Snapshot methods that were reverted directly to a previously released declaration
     * (`inheritedFrom == null`), mapped to their original [MethodItem] in the previously released
     * codebase.
     */
    private val nonSynthesizedRevertedMethods = IdentityHashMap<MethodItem, MethodItem>()

    /**
     * Non-synthesized reverted snapshot methods whose signature-loaded `revertItem` carried a
     * `@Deprecated` modifier solely because its enclosing class is `@Deprecated`, while the
     * corresponding source method did not explicitly repeat `@Deprecated`.
     */
    private val revertedSignatureSynthesizedDeprecatedMethods = IdentityHashMap<MethodItem, Unit>()

    /**
     * Record a snapshot [newMethod] that was created by reverting [originalMethod] to
     * [methodToSnapshot].
     */
    fun recordRevertedMethod(
        newMethod: MethodItem,
        methodToSnapshot: MethodItem,
        originalMethod: MethodItem,
    ) {
        revertedSnapshotMethods[newMethod] = Unit
        if (methodToSnapshot.inheritedFrom != null) {
            synthesizedInheritedRevertMethods[newMethod] = Unit
        } else {
            nonSynthesizedRevertedMethods[newMethod] = methodToSnapshot
            if (
                !originalMethod.originallyDeprecated &&
                    methodToSnapshot.originallyDeprecated &&
                    newMethod.containingClass().effectivelyDeprecated
            ) {
                revertedSignatureSynthesizedDeprecatedMethods[newMethod] = Unit
            }
        }
    }

    /**
     * Post-process [snapshotCodebase] after the initial snapshot pass:
     * 1. Recompute [SnapshotSelectedApi.elidableApiVariants] for reversion-affected methods on
     *    non-prefiltered (source) codebases against the post-revert hierarchy.
     * 2. Apply [postSnapshotEmitFilter] (if any) to update [SelectableItem.emit].
     */
    fun postProcessSnapshot() {
        // Only recompute override elision on non-prefiltered (source) codebases: parsed signature
        // codebases (e.g. `filter-signature`) have already undergone source-level elision and lack
        // the source-only deprecation and intermediate interface declarations needed to recompute
        // elision accurately.
        if (!originalCodebase.preFiltered && hasAnyRevertedItems()) {
            recomputeElidableApiVariants()
        }
        if (postSnapshotEmitFilter != null) {
            applyPostSnapshotEmitFilter(postSnapshotEmitFilter)
        }
    }

    /** Return `true` if [originalCodebase] contains any reverted class or member. */
    private fun hasAnyRevertedItems(): Boolean =
        originalCodebase.containsRevertedItem ||
            originalCodebase.getPackages().allClasses().any { cls ->
                isRevertedPredicate(cls) ||
                    revertItemGetter(cls) != null ||
                    cls.members().any { isRevertedPredicate(it) || revertItemGetter(it) != null }
            }

    /**
     * Return `true` if [cls] was dropped by revert, or if reverting [cls] to its previously
     * released declaration changes its class kind, visible superclass, or visible implemented
     * interfaces.
     */
    private fun hasRevertedSupertypeChange(cls: ClassItem): Boolean {
        directSupertypeChangeCache[cls]?.let {
            return it
        }
        val result = computeHasRevertedSupertypeChange(cls)
        directSupertypeChangeCache[cls] = result
        return result
    }

    /** Compute [hasRevertedSupertypeChange] for [cls]. */
    private fun computeHasRevertedSupertypeChange(cls: ClassItem): Boolean {
        if (isRevertedPredicate(cls) && revertItemGetter(cls) == null) {
            return true
        }
        val revCls = revertItemGetter(cls) as? ClassItem ?: return false
        if (cls.classKind != revCls.classKind) {
            return true
        }

        if (cls.classKind.allowsExplicitSuperClass) {
            val origSuperType =
                if (originalCodebase.preFiltered) {
                    val superType = cls.superClassType()
                    val superCls = superType?.resolveClass(originalCodebase)
                    if (
                        superCls != null &&
                            isRevertedPredicate(superCls) &&
                            revertItemGetter(superCls) == null
                    ) {
                        return true
                    }
                    superType
                } else {
                    // Walk past genuine hidden superclasses to compare the visible superclass
                    // against the previously released signature, returning immediately if a
                    // superclass along the chain was dropped by revert.
                    var superType = cls.superClassType()
                    var prev: ClassItem? = null
                    while (superType != null) {
                        val superCls = superType.resolveClass(originalCodebase) ?: break
                        if (isRevertedPredicate(superCls) && revertItemGetter(superCls) == null) {
                            return true
                        }
                        if (
                            memberReferenceFilter == null ||
                                memberReferenceFilter.test(superCls) ||
                                superCls.isJavaLangObject()
                        ) {
                            if (
                                prev != null &&
                                    superCls != cls.superClass() &&
                                    superType.hasTypeArguments()
                            ) {
                                superType = superType.convertType(cls, prev) as ClassTypeItem
                            }
                            break
                        }
                        prev = superCls
                        superType = superCls.superClassType()
                    }
                    superType
                }
            val normalizedOrigSuper = origSuperType?.takeUnless { it.isJavaLangObject() }
            val normalizedRevSuper = revCls.superClassType()?.takeUnless { it.isJavaLangObject() }
            if (
                !TypeComparator.IGNORE_NULLABILITY.compare(normalizedOrigSuper, normalizedRevSuper)
            ) {
                return true
            }
        }

        if (!cls.isAnnotationType()) {
            val origInterfaces = LinkedHashSet<ClassTypeItem>()
            if (originalCodebase.preFiltered) {
                for (type in cls.interfaceTypes()) {
                    val itfCls = type.resolveClass(originalCodebase)
                    if (
                        itfCls != null &&
                            isRevertedPredicate(itfCls) &&
                            revertItemGetter(itfCls) == null
                    ) {
                        return true
                    }
                    origInterfaces.add(type)
                }
            } else if (
                collectUnrevertedVisibleInterfaces(
                    current = cls,
                    target = cls,
                    types = origInterfaces,
                    visited = HashSet(),
                )
            ) {
                return true
            }
            if (!equivalentInterfaceTypes(origInterfaces, revCls.interfaceTypes())) {
                return true
            }
        }

        return false
    }

    /**
     * Collect the visible direct interface types of [current] (walking past non-reverted hidden
     * supertypes and mapping type arguments to [target]) into [types].
     *
     * Returns `true` immediately if any encountered supertype was completely dropped by revert.
     */
    private fun collectUnrevertedVisibleInterfaces(
        current: ClassItem,
        target: ClassItem,
        types: LinkedHashSet<ClassTypeItem>,
        visited: MutableSet<ClassItem>,
    ): Boolean {
        if (!visited.add(current)) return false

        if (memberReferenceFilter != null) {
            current.superClass()?.let { superCls ->
                if (isRevertedPredicate(superCls) && revertItemGetter(superCls) == null) {
                    return true
                }
                if (!memberReferenceFilter.test(superCls) && !superCls.isJavaLangObject()) {
                    if (collectUnrevertedVisibleInterfaces(superCls, target, types, visited)) {
                        return true
                    }
                }
            }
        }

        for (type in current.interfaceTypes()) {
            val itfCls = type.resolveClass(originalCodebase) ?: continue
            if (isRevertedPredicate(itfCls) && revertItemGetter(itfCls) == null) {
                return true
            }
            if (memberReferenceFilter == null || memberReferenceFilter.test(itfCls)) {
                val mappedType =
                    if (current.hasTypeVariablesInScope() && type.hasTypeArguments()) {
                        val mapping = target.mapTypeVariables(current)
                        if (mapping.isNotEmpty()) type.convertType(mapping) else type
                    } else {
                        type
                    }
                types.add(mappedType)
            } else if (collectUnrevertedVisibleInterfaces(itfCls, target, types, visited)) {
                return true
            }
        }

        return false
    }

    /**
     * Return `true` if [first] and [second] contain the same set of interface types, ignoring
     * declaration order and nullability.
     */
    private fun equivalentInterfaceTypes(
        first: Collection<ClassTypeItem>,
        second: Collection<ClassTypeItem>,
    ): Boolean =
        first.all { a -> second.any { b -> TypeComparator.IGNORE_NULLABILITY.compare(a, b) } } &&
            second.all { b -> first.any { a -> TypeComparator.IGNORE_NULLABILITY.compare(a, b) } }

    /**
     * Return `true` if any direct supertype (unreverted or reverted) of [cls] in [originalCodebase]
     * satisfies [predicate].
     */
    private fun anyDirectSupertypeMatches(
        cls: ClassItem,
        revCls: ClassItem?,
        predicate: (ClassItem) -> Boolean,
    ): Boolean =
        cls.superClass()?.let(predicate) == true ||
            cls.interfaceTypes().any { type ->
                type.resolveClass(originalCodebase)?.let(predicate) == true
            } ||
            revCls?.let { reverted ->
                reverted.superClassType()?.resolveClass(originalCodebase)?.let(predicate) == true ||
                    reverted.interfaceTypes().any { type ->
                        type.resolveClass(originalCodebase)?.let(predicate) == true
                    }
            } == true

    /**
     * Return `true` if [cls] or any of its supertypes (either unreverted or reverted) in
     * [originalCodebase] had a supertype clause change or was dropped by revert.
     */
    private fun hasRevertedSupertypeChangeOnSelfOrAncestor(cls: ClassItem): Boolean {
        revertedSupertypeChangeCache[cls]?.let {
            return it
        }
        revertedSupertypeChangeCache[cls] = false

        val revCls = revertItemGetter(cls) as? ClassItem
        val result =
            hasRevertedSupertypeChange(cls) ||
                anyDirectSupertypeMatches(cls, revCls, ::hasRevertedSupertypeChangeOnSelfOrAncestor)

        revertedSupertypeChangeCache[cls] = result
        return result
    }

    /**
     * Return `true` if [cls] or any of its supertypes reverted a class modifier (`abstract`,
     * `final`, or deprecation) — or any enclosing class reverted its deprecation status — that can
     * affect method override elision.
     */
    private fun hasRevertedClassModifierChangeOnSelfOrAncestor(cls: ClassItem): Boolean {
        revertedClassModifierChangeCache[cls]?.let {
            return it
        }
        revertedClassModifierChangeCache[cls] = false

        val revCls = revertItemGetter(cls) as? ClassItem
        val directChange =
            (revCls != null &&
                (cls.modifiers.isAbstract() != revCls.modifiers.isAbstract() ||
                    cls.modifiers.isFinal() != revCls.modifiers.isFinal() ||
                    cls.effectivelyDeprecated != revCls.effectivelyDeprecated)) ||
                generateSequence(cls.containingClass()) { it.containingClass() }
                    .any { enc ->
                        (revertItemGetter(enc) as? ClassItem)?.let { revEnc ->
                            enc.effectivelyDeprecated != revEnc.effectivelyDeprecated
                        } == true
                    }

        val result =
            directChange ||
                anyDirectSupertypeMatches(
                    cls,
                    revCls,
                    ::hasRevertedClassModifierChangeOnSelfOrAncestor,
                )

        revertedClassModifierChangeCache[cls] = result
        return result
    }

    /**
     * Return `true` if any ancestor of [cls] in [originalCodebase] declares a method matching
     * [target] that was reverted.
     */
    private fun hasRevertedAncestorMethod(cls: ClassItem, target: MethodItem): Boolean =
        ancestorsOf(cls).any { ancestor ->
            val m = ancestor.findMethod(target)
            m != null && (isRevertedPredicate(m) || revertItemGetter(m) != null)
        }

    /** Return a sequence of all distinct proper superclasses and interfaces of [cls]. */
    private fun ancestorsOf(cls: ClassItem): Sequence<ClassItem> = sequence {
        val visited = HashSet<ClassItem>()
        visited.add(cls)
        for (superCls in cls.allSuperClasses()) {
            if (visited.add(superCls)) yield(superCls)
        }
        for (itf in cls.allInterfaces()) {
            if (visited.add(itf)) yield(itf)
        }
    }

    /**
     * Recompute [SnapshotSelectedApi.elidableApiVariants] for [MethodItem]s in [snapshotCodebase]
     * whose override elidability may have been affected by reversion.
     */
    private fun recomputeElidableApiVariants() {
        val apiSurfaces = snapshotCodebase.apiSurfaces
        for (cls in snapshotCodebase.getPackages().allClasses()) {
            val originalClass = originalCodebase.findClass(cls.qualifiedName())
            val classHierarchyReverted =
                originalClass == null ||
                    hasRevertedSupertypeChangeOnSelfOrAncestor(originalClass) ||
                    hasRevertedClassModifierChangeOnSelfOrAncestor(originalClass)
            for (method in cls.methods()) {
                val snapshotSelectedApi = method.selectedApi as? SnapshotSelectedApi ?: continue
                val itemVariants = snapshotSelectedApi.itemApiVariants
                if (itemVariants.isEmpty()) continue
                val needsRecompute =
                    classHierarchyReverted ||
                        revertedSnapshotMethods.containsKey(method) ||
                        hasRevertedAncestorMethod(originalClass, method)
                if (!needsRecompute) continue
                if (addAdditionalOverrides && method.isRequiredOverridingMethodForTextStub()) {
                    snapshotSelectedApi.elidableApiVariants = ApiVariantSet.EMPTY
                    continue
                }
                val elidableVariants = buildList {
                    for (variant in apiSurfaces.variants) {
                        if (
                            variant.type != ApiVariantType.CORE &&
                                variant.type != ApiVariantType.REMOVED
                        ) {
                            continue
                        }
                        val referenceMask = variant.referenceMask()
                        val duplicateSuper =
                            findDuplicateSuperMethod(
                                item = method,
                                current = method,
                                referenceMask = referenceMask,

                                // Seed `visited` with `method` itself so a mixed-flag hierarchy
                                // inversion cycle cannot wrap around and elide `method` against
                                // itself.
                                visited = hashSetOf(method),
                            ) ?: continue
                        if (variant.type == ApiVariantType.REMOVED) {
                            val allRemoved = ApiVariantSet.ALL_REMOVED
                            if (
                                !itemVariants.containsAny(allRemoved) &&
                                    !duplicateSuper.selectedApi.itemApiVariants.containsAny(
                                        allRemoved
                                    )
                            ) {
                                continue
                            }
                        }
                        add(variant)
                    }
                }
                snapshotSelectedApi.elidableApiVariants =
                    if (elidableVariants.isEmpty()) {
                        ApiVariantSet.EMPTY
                    } else {
                        apiSurfaces.createVariantSet(elidableVariants)
                    }
            }
        }
    }

    /**
     * Recursively search [current]'s super methods in [snapshotCodebase] for a method matching
     * [referenceMask] and [MethodItem.sameSignature], tracking [visited] super methods to guard
     * against mixed-flag hierarchy inversion cycles and avoid redundant diamond walks.
     */
    private fun findDuplicateSuperMethod(
        item: MethodItem,
        current: MethodItem,
        referenceMask: Int,
        visited: MutableSet<MethodItem>,
    ): MethodItem? {
        for (superMethod in current.superMethods()) {
            if (!visited.add(superMethod)) continue
            if (superMethod.selectedApi.itemApiVariants.bits and referenceMask != 0) {
                // Check class- and property-level deprecation against the original `superMethod`
                // before `duplicate(item.containingClass())` reparents it onto `item`'s class
                // (which would otherwise lose `superMethod.effectivelyDeprecated`).
                if (!(superMethod.effectivelyDeprecated && !item.effectivelyDeprecated)) {
                    val effectiveSuperMethod =
                        if (synthesizedInheritedRevertMethods.containsKey(item)) {
                            superMethod.duplicate(item.containingClass())
                        } else {
                            superMethod
                        }

                    // If `superMethod` reverted to a signature-loaded declaration whose
                    // `@Deprecated` flag was synthesized solely from its `@Deprecated` enclosing
                    // class (not repeated on the source method), clear that synthesized flag so
                    // `effectiveSuperModifiers` matches `superMethod`'s true source deprecation
                    // modifier (keeping `@Deprecated` subclass overrides elided while preventing
                    // explicitly `@Deprecated` overrides on non-deprecated subclasses from being
                    // falsely elided).
                    val effectiveSuperModifiers =
                        if (
                            revertedSignatureSynthesizedDeprecatedMethods.containsKey(superMethod)
                        ) {
                            effectiveSuperMethod.modifiers.toMutable().apply {
                                setDeprecated(false)
                            }
                        } else {
                            effectiveSuperMethod.modifiers
                        }

                    if (
                        MethodItem.sameSignature(
                            item,
                            effectiveSuperMethod,
                            addAdditionalOverrides = addAdditionalOverrides,
                            superModifiers = effectiveSuperModifiers,
                        )
                    ) {
                        val oldMethod = nonSynthesizedRevertedMethods[item]
                        if (
                            oldMethod == null ||
                                !hasMatchingSuperMethodInPreviousRelease(
                                    oldMethod = oldMethod,
                                    ancestorQualifiedName =
                                        superMethod.containingClass().qualifiedName(),
                                    referenceMask = referenceMask,
                                )
                        ) {
                            return superMethod
                        }
                    }
                }
                if (item.modifiers.isAbstract() && !superMethod.modifiers.isAbstract()) {
                    continue
                }
            }
            val found =
                findDuplicateSuperMethod(
                    item = item,
                    current = superMethod,
                    referenceMask = referenceMask,
                    visited = visited,
                )
            if (found != null) {
                return found
            }
        }
        return null
    }

    /**
     * Return `true` if [oldMethod] already had a [MethodItem.sameSignature] super method on the
     * ancestor named [ancestorQualifiedName] in [oldMethod]'s codebase matching [referenceMask].
     *
     * Non-synthesized reverted methods that were explicitly present in the previously released
     * signature file despite an existing matching ancestor method (for example, due to
     * source-vs-signature deprecation differences on `@Deprecated` classes) should not be newly
     * elided against that same ancestor.
     */
    private fun hasMatchingSuperMethodInPreviousRelease(
        oldMethod: MethodItem,
        ancestorQualifiedName: String,
        referenceMask: Int,
    ): Boolean {
        val checkVariants = oldMethod.codebase.apiSurfaces === snapshotCodebase.apiSurfaces
        val visited = HashSet<MethodItem>()
        val queue = ArrayDeque<MethodItem>()
        queue.add(oldMethod)
        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            for (oldSuper in current.superMethods()) {
                if (!visited.add(oldSuper)) continue
                if (
                    oldSuper.containingClass().qualifiedName() == ancestorQualifiedName &&
                        (!checkVariants ||
                            oldSuper.selectedApi.itemApiVariants.bits and referenceMask != 0) &&
                        MethodItem.sameSignature(
                            oldMethod,
                            oldSuper,
                            addAdditionalOverrides = addAdditionalOverrides,
                        )
                ) {
                    return true
                }
                queue.add(oldSuper)
            }
        }
        return false
    }

    /**
     * Update [SelectableItem.emit] across [snapshotCodebase] using [filter] so that only delta
     * items (and container classes/packages with emitted members/classes) are emitted by
     * [EmittableDelegatingVisitor].
     */
    private fun applyPostSnapshotEmitFilter(filter: FilterPredicate) {
        for (pkg in snapshotCodebase.getPackages().packages) {
            var hasEmittedClass = false
            for (cls in pkg.allClasses()) {
                var hasEmittedMember = false
                for (member in cls.members()) {
                    val shouldEmit = member.emit && filter.test(member)
                    member.emit = shouldEmit
                    if (shouldEmit) {
                        hasEmittedMember = true
                    }
                }
                val shouldEmitClass = cls.emit && (filter.test(cls) || hasEmittedMember)
                cls.emit = shouldEmitClass
                if (shouldEmitClass) {
                    hasEmittedClass = true
                }
            }
            pkg.emit = pkg.emit && hasEmittedClass
        }
    }
}
