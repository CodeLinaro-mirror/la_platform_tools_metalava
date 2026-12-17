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

import com.android.tools.metalava.model.AdditionalOverrides
import com.android.tools.metalava.model.ClassItem
import com.android.tools.metalava.model.ClassTypeItem
import com.android.tools.metalava.model.Codebase
import com.android.tools.metalava.model.FieldItem
import com.android.tools.metalava.model.FilterPredicate
import com.android.tools.metalava.model.MemberItem
import com.android.tools.metalava.model.MethodItem
import com.android.tools.metalava.model.PropertyItem
import com.android.tools.metalava.model.SelectableItem
import com.android.tools.metalava.model.SkeletonClassItem
import com.android.tools.metalava.model.TypeArgumentTypeItem
import com.android.tools.metalava.model.TypeComparator
import com.android.tools.metalava.model.TypeItem
import com.android.tools.metalava.model.TypeNullability
import com.android.tools.metalava.model.TypeParameterItem
import com.android.tools.metalava.model.api.SnapshotSelectedApi
import com.android.tools.metalava.model.api.surface.ApiVariantSet
import com.android.tools.metalava.model.api.surface.ApiVariantType
import com.android.tools.metalava.model.computeMethodOverrideElision
import com.android.tools.metalava.model.isMethodCoveredBySuperMethods
import com.android.tools.metalava.model.item.DefaultCodebase
import java.util.IdentityHashMap

/**
 * Post-processes a reverted snapshot [Codebase] constructed by [CodebaseSnapshotTaker]:
 * 1. Restores previously released `CORE` constructors, methods, fields, and properties that
 *    disappeared from subclasses because a supertype, `abstract` modifier, or pulled-up ancestor
 *    member was reverted.
 * 2. Recomputes [SnapshotSelectedApi.elidableApiVariants] (and any wider-surface delta
 *    [SnapshotSelectedApi.superClassApiVariants]) for reversion-affected methods on non-prefiltered
 *    (source) codebases against the post-revert hierarchy.
 * 3. Applies [postSnapshotEmitFilter] (if any) to update [SelectableItem.emit].
 */
internal class SnapshotRevertPostProcessor(
    private val snapshotTaker: CodebaseSnapshotTaker,
    private val originalCodebase: Codebase,
    private val snapshotCodebase: DefaultCodebase,
    private val revertItemGetter: (SelectableItem) -> SelectableItem?,
    private val isRevertedPredicate: (SelectableItem) -> Boolean,
    private val previouslyReleasedCodebase: Codebase?,
    private val memberReferenceFilter: FilterPredicate?,
    private val postSnapshotEmitFilter: FilterPredicate?,
    private val addAdditionalOverrides: AdditionalOverrides,
) {
    /** Memoized results of [hasRevertedSupertypeChange]. */
    private val directSupertypeChangeCache = IdentityHashMap<ClassItem, Boolean>()

    /** Memoized results of [hasRevertedSupertypeChangeOnSelfOrAncestor]. */
    private val revertedSupertypeChangeCache = IdentityHashMap<ClassItem, Boolean>()

    /** Memoized results of [hasRevertedClassModifierChangeOnSelfOrAncestor]. */
    private val revertedClassModifierChangeCache = IdentityHashMap<ClassItem, Boolean>()

    /** Snapshot methods that were reverted to a previously released [MethodItem]. */
    private val revertedSnapshotMethods = IdentityHashMap<MethodItem, Unit>()

    /** Snapshot methods that were restored by [restoreMissingPreviouslyReleasedMembers]. */
    private val restoredSnapshotMethods = IdentityHashMap<MethodItem, Unit>()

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
                    newMethod.containingClass.effectivelyDeprecated
            ) {
                revertedSignatureSynthesizedDeprecatedMethods[newMethod] = Unit
            }
        }
    }

    /**
     * Referenced classes (`emit == false`) created during the initial definition pass or during
     * [restoreMissingPreviouslyReleasedMembers] whose member restoration was deferred so resolving
     * their supertypes does not prematurely register later emitted classes as non-emitted or
     * restore members before supertypes have been prepared in post-order DFS.
     */
    private val pendingReferencedClasses = LinkedHashMap<SkeletonClassItem, ClassItem>()

    /**
     * Whether on-demand reference-only classes created by [CodebaseSnapshotTaker] should be
     * deferred into [pendingReferencedClasses] rather than restored immediately.
     *
     * Stays `true` through both the initial definition pass and
     * [restoreMissingPreviouslyReleasedMembers], and is cleared once restoration finishes.
     */
    private var deferReferencedClassRestorations = true

    /**
     * Whether [postProcessSnapshot] detected reverted items requiring post-revert member
     * restoration or override elision recomputation (used to gate late on-demand referenced class
     * processing after [postProcessSnapshot] finishes).
     */
    private var hasRevertedItemsForPostProcessing = false

    /**
     * Snapshot methods whose `elidableApiVariants` or `superClassApiVariants` changed during
     * post-revert elision recomputation, shared across restoration, bulk recomputation, and late
     * on-demand referenced class processing.
     */
    private val changedElisionMethods = IdentityHashMap<MethodItem, Unit>()

    /** Snapshot classes whose override elision has already been recomputed (unless forced). */
    private val recomputedClasses = IdentityHashMap<ClassItem, Unit>()

    /**
     * Handle a reference-only [snapshotClass] (`emit == false`) created on demand from
     * [originalClass].
     *
     * While [deferReferencedClassRestorations] is `true`, queues [snapshotClass] in
     * [pendingReferencedClasses] so [restoreMissingPreviouslyReleasedMembers] prepares its
     * supertypes in post-order DFS before restoring members. Once restoration has completed,
     * resolves direct supertypes, restores any missing previously released members, and recomputes
     * override elision on source codebases.
     */
    fun onReferencedClassCreated(
        originalClass: ClassItem,
        snapshotClass: SkeletonClassItem,
    ) {
        if (deferReferencedClassRestorations) {
            if (previouslyReleasedCodebase != null) {
                pendingReferencedClasses[snapshotClass] = originalClass
            }
            return
        }
        if (!hasRevertedItemsForPostProcessing) return

        // Resolve direct supertypes first so any newly created referenced ancestors restore their
        // members and recompute elision before checking coverage or recomputing elision on
        // `snapshotClass`.
        snapshotClass.superClass
        for (interfaceType in snapshotClass.interfaceTypes) {
            interfaceType.resolveClass(snapshotCodebase)
        }
        recomputeSupertypeElision(snapshotClass)
        if (previouslyReleasedCodebase != null) {
            restoreMissingMembersForReferencedClass(
                originalClass = originalClass,
                snapshotClass = snapshotClass,
            )
        }
        recomputeElidableApiVariantsForClass(snapshotClass, force = true)
    }

    /**
     * Restore missing previously released `CORE` members onto a reference-only [snapshotClass]
     * (`emit == false`) resolved on demand from [originalClass].
     */
    private fun restoreMissingMembersForReferencedClass(
        originalClass: ClassItem,
        snapshotClass: SkeletonClassItem,
    ) {
        val releasedCodebase = previouslyReleasedCodebase ?: return
        val oldClass = releasedCodebase.findClass(originalClass.qualifiedName) ?: return
        if (oldClass.selectedApi.itemApiVariants.isHiddenOrRemoved()) return
        restoreMissingMembersOnClass(
            oldClass = oldClass,
            originalClass = originalClass,
            snapshotClass = snapshotClass,
            forReferenceOnly = true,
        )
    }

    /**
     * Post-process [snapshotCodebase] after the initial snapshot pass:
     * 1. Restore previously released `CORE` constructors, methods, fields, and properties that
     *    disappeared from subclasses because a supertype, `abstract` modifier, or pulled-up super
     *    member was reverted (including any referenced classes deferred during the definition pass
     *    or resolved on demand during restoration).
     * 2. Recompute [SnapshotSelectedApi.elidableApiVariants] (and any wider-surface delta
     *    [SnapshotSelectedApi.superClassApiVariants]) for reversion-affected methods on
     *    non-prefiltered (source) codebases against the post-revert hierarchy.
     * 3. Apply [postSnapshotEmitFilter] (if any) to update [SelectableItem.emit].
     */
    fun postProcessSnapshot() {
        val needsPostProcessing =
            (previouslyReleasedCodebase != null || !originalCodebase.preFiltered) &&
                hasAnyRevertedItems()
        if (needsPostProcessing) {
            hasRevertedItemsForPostProcessing = true
            try {
                if (previouslyReleasedCodebase != null) {
                    restoreMissingPreviouslyReleasedMembers(previouslyReleasedCodebase)
                }
            } finally {
                deferReferencedClassRestorations = false
            }

            // Only recompute override elision on non-prefiltered (source) codebases: parsed
            // signature codebases (e.g. `filter-signature`) have already undergone source-level
            // elision and lack the source-only deprecation and intermediate interface declarations
            // needed to recompute elision accurately.
            if (!originalCodebase.preFiltered) {
                recomputeElidableApiVariants()
            }
        } else {
            pendingReferencedClasses.clear()
            deferReferencedClassRestorations = false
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
                    val superType = cls.superClassType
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
                    var superType = cls.superClassType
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
                                    superCls != cls.superClass &&
                                    superType.hasTypeArguments()
                            ) {
                                superType = superType.convertType(cls, prev) as ClassTypeItem
                            }
                            break
                        }
                        prev = superCls
                        superType = superCls.superClassType
                    }
                    superType
                }
            val normalizedOrigSuper = origSuperType?.takeUnless { it.isJavaLangObject() }
            val normalizedRevSuper = revCls.superClassType?.takeUnless { it.isJavaLangObject() }
            if (
                !TypeComparator.IGNORE_NULLABILITY.compare(normalizedOrigSuper, normalizedRevSuper)
            ) {
                return true
            }
        }

        if (!cls.isAnnotationType) {
            val origInterfaces = LinkedHashSet<ClassTypeItem>()
            if (originalCodebase.preFiltered) {
                for (type in cls.interfaceTypes) {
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
            if (!equivalentInterfaceTypes(origInterfaces, revCls.interfaceTypes)) {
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
            current.superClass?.let { superCls ->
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

        for (type in current.interfaceTypes) {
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
        cls.superClass?.let(predicate) == true ||
            cls.interfaceTypes.any { type ->
                type.resolveClass(originalCodebase)?.let(predicate) == true
            } ||
            revCls?.let { reverted ->
                reverted.superClassType?.resolveClass(originalCodebase)?.let(predicate) == true ||
                    reverted.interfaceTypes.any { type ->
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
                (cls.modifiers.isAbstract != revCls.modifiers.isAbstract ||
                    cls.modifiers.isFinal != revCls.modifiers.isFinal ||
                    cls.effectivelyDeprecated != revCls.effectivelyDeprecated)) ||
                generateSequence(cls.containingClass) { it.containingClass }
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
     * Return `true` if [originalClass] was made `abstract` under a reverted flag and reverts back
     * to a concrete [oldClass].
     */
    private fun hasRevertedAbstractToConcrete(
        originalClass: ClassItem,
        oldClass: ClassItem,
    ): Boolean =
        isRevertedPredicate(originalClass) &&
            originalClass.modifiers.isAbstract &&
            !oldClass.modifiers.isAbstract

    /**
     * Return `true` if [originalClass] declares a newly added constructor that was dropped by
     * revert (which could have suppressed an implicit no-arg constructor).
     */
    private fun hasRevertedConstructor(originalClass: ClassItem): Boolean =
        originalClass.constructors.any { isRevertedPredicate(it) && revertItemGetter(it) == null }

    /**
     * Return a cycle-safe sequence of all distinct proper superclasses and superinterfaces of
     * [cls].
     */
    private fun ancestorsOf(cls: ClassItem): Sequence<ClassItem> = sequence {
        val visited = HashSet<ClassItem>()
        visited.add(cls)
        val queue = ArrayDeque<ClassItem>()
        queue.add(cls)
        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            current.superClass?.let { superCls ->
                if (visited.add(superCls)) {
                    yield(superCls)
                    queue.add(superCls)
                }
            }
            for (itfType in current.interfaceTypes) {
                val itf = itfType.resolveClass(current.codebase) ?: continue
                if (visited.add(itf)) {
                    yield(itf)
                    queue.add(itf)
                }
            }
        }
    }

    /**
     * Return `true` if any ancestor of [cls] in [originalCodebase] declares a method matching
     * [target] (directly or after substituting [cls]'s type arguments for generic ancestors) that
     * was reverted.
     */
    private fun hasRevertedAncestorMethod(cls: ClassItem, target: MethodItem): Boolean {
        val targetName = target.name
        val targetParams = target.parameters
        for (ancestor in ancestorsOf(cls)) {
            val direct = ancestor.findMethod(target)
            if (
                direct != null && (isRevertedPredicate(direct) || revertItemGetter(direct) != null)
            ) {
                return true
            }
            if (!ancestor.hasTypeVariablesInScope()) continue
            val mapping = cls.mapTypeVariables(ancestor)
            if (mapping.isEmpty()) continue
            for (candidate in ancestor.methods) {
                if (candidate.name != targetName) continue
                val candidateParams = candidate.parameters
                if (candidateParams.size != targetParams.size) continue
                if (!isRevertedPredicate(candidate) && revertItemGetter(candidate) == null) {
                    continue
                }
                val paramsMatch =
                    candidateParams.indices.all { i ->
                        TypeComparator.IGNORE_NULLABILITY.compare(
                            candidateParams[i].type.convertType(mapping),
                            targetParams[i].type,
                        )
                    }
                if (paramsMatch) return true
            }
        }
        return false
    }

    /**
     * Return `true` if any ancestor of [cls] in [originalCodebase] declares a field named
     * [fieldName] that was reverted.
     */
    private fun hasRevertedAncestorField(cls: ClassItem, fieldName: String): Boolean =
        ancestorsOf(cls).any { ancestor ->
            val f = ancestor.findField(fieldName)
            f != null && (isRevertedPredicate(f) || revertItemGetter(f) != null)
        }

    /**
     * Return `true` if [candidate] matches [target]'s name, receiver, and context parameters after
     * substituting ancestor type variables through [mapping], preserving Kotlin receiver and
     * context-parameter nullability semantics.
     */
    private fun matchesSubstitutedProperty(
        candidate: PropertyItem,
        target: PropertyItem,
        mapping: Map<TypeParameterItem, TypeArgumentTypeItem>,
    ): Boolean {
        if (candidate.name != target.name) return false
        val substitutedReceiver = candidate.receiver?.convertType(mapping)
        if (!PropertyItem.equalReceivers(substitutedReceiver, target.receiver)) {
            return false
        }
        val substitutedContextTypes =
            candidate.contextParameters.map { it.type.convertType(mapping) }
        val targetContextTypes = target.contextParameters.map { it.type }
        return PropertyItem.equalContextParameterTypes(substitutedContextTypes, targetContextTypes)
    }

    /**
     * Return `true` if any ancestor of [cls] in [originalCodebase] declares a property matching
     * [target] (directly or after substituting [cls]'s type arguments for generic ancestors) that
     * was reverted.
     */
    private fun hasRevertedAncestorProperty(cls: ClassItem, target: PropertyItem): Boolean {
        for (ancestor in ancestorsOf(cls)) {
            val direct = ancestor.findProperty(target)
            if (
                direct != null && (isRevertedPredicate(direct) || revertItemGetter(direct) != null)
            ) {
                return true
            }
            if (!ancestor.hasTypeVariablesInScope()) continue
            val mapping = cls.mapTypeVariables(ancestor)
            if (mapping.isEmpty()) continue
            for (candidate in ancestor.properties) {
                if (!isRevertedPredicate(candidate) && revertItemGetter(candidate) == null) {
                    continue
                }
                if (matchesSubstitutedProperty(candidate, target, mapping)) return true
            }
        }
        return false
    }

    /**
     * Return `true` if an overriding ancestor branch of [snapshotClass] in [snapshotCodebase]
     * provides an equivalent inherited property covering [candidateProperty], substituting ancestor
     * type variables in scope when matching generic receiver and context-parameter types.
     *
     * Stops walking a branch once an ancestor declares a matching property (even if not equivalent,
     * such as an `abstract` or `@Deprecated` re-declaration), so a closer incompatible superclass
     * or superinterface override is not bypassed in favor of a grandparent declaration.
     */
    private fun hasEquivalentInheritedProperty(
        snapshotClass: ClassItem,
        candidateProperty: PropertyItem,
    ): Boolean {
        val visited = HashSet<ClassItem>()
        visited.add(snapshotClass)

        fun findMatchingDirectProperty(ancestor: ClassItem): PropertyItem? {
            ancestor.findProperty(candidateProperty)?.let {
                return it
            }
            if (!ancestor.hasTypeVariablesInScope()) return null
            val mapping = snapshotClass.mapTypeVariables(ancestor)
            if (mapping.isEmpty()) return null
            return ancestor.properties.firstOrNull { inherited ->
                matchesSubstitutedProperty(inherited, candidateProperty, mapping)
            }
        }

        // Walk the superclass chain first: if any superclass declares a matching property, that
        // declaration governs inheritance on `snapshotClass` (do not climb past it or fall
        // through to interfaces regardless of hop count).
        val superClasses = mutableListOf(snapshotClass)
        var currentSuper = snapshotClass.superClass
        while (
            currentSuper != null && !currentSuper.isJavaLangObject() && visited.add(currentSuper)
        ) {
            val declared = findMatchingDirectProperty(currentSuper)
            if (declared != null) {
                return isEquivalentInheritedProperty(candidateProperty, declared)
            }
            superClasses.add(currentSuper)
            currentSuper = currentSuper.superClass
        }

        fun searchInterfaces(cls: ClassItem): Boolean {
            for (itfType in cls.interfaceTypes) {
                val itf = itfType.resolveClass(snapshotCodebase) ?: continue
                if (!visited.add(itf)) continue
                val declared = findMatchingDirectProperty(itf)
                if (declared != null) {
                    if (isEquivalentInheritedProperty(candidateProperty, declared)) {
                        return true
                    }
                } else if (searchInterfaces(itf)) {
                    return true
                }
            }
            return false
        }

        return superClasses.any { searchInterfaces(it) }
    }

    /**
     * Return `true` if any ancestor class or interface of [snapshotClass] declares a method
     * matching [target] present in [methods], using a cycle-safe ancestor walk (so closer
     * intermediate supertypes are checked even when `target.inheritedFrom !=
     * target.containingClass`).
     */
    private fun hasSnapshotAncestorMethodIn(
        snapshotClass: ClassItem,
        target: MethodItem,
        methods: IdentityHashMap<MethodItem, Unit>,
    ): Boolean {
        if (methods.isEmpty()) return false
        return ancestorsOf(snapshotClass).any { ancestor ->
            val m = ancestor.findMethod(target)
            m != null && methods.containsKey(m)
        }
    }

    /**
     * Restore missing previously released `CORE` constructors, methods, fields, and properties onto
     * classes in [snapshotCodebase] from [releasedCodebase], visiting supertypes before subtypes so
     * inherited restored members and updated override elision are visible to subclasses
     * immediately.
     */
    private fun restoreMissingPreviouslyReleasedMembers(
        releasedCodebase: Codebase,
    ) {
        val visited = HashSet<ClassItem>()
        val preparedSnapshotClasses = IdentityHashMap<ClassItem, Unit>()
        lateinit var prepareSnapshotClass: (ClassItem) -> Unit

        // Prepare every direct supertype of `cls` in post-order DFS so both `releasedCodebase`
        // restorations and deferred `pendingReferencedClasses` drains finish on deeper ancestors
        // before any closer intermediate or subclass recomputes override elision.
        fun prepareDirectSupertypes(cls: ClassItem) {
            cls.superClass?.let(prepareSnapshotClass)
            for (interfaceType in cls.interfaceTypes) {
                interfaceType.resolveClass(snapshotCodebase)?.let(prepareSnapshotClass)
            }
        }

        fun drainPendingReferencedClass(snapshotClass: SkeletonClassItem) {
            val originalClass = pendingReferencedClasses.remove(snapshotClass) ?: return
            preparedSnapshotClasses[snapshotClass] = Unit
            prepareDirectSupertypes(snapshotClass)
            restoreMissingMembersForReferencedClass(
                originalClass = originalClass,
                snapshotClass = snapshotClass,
            )
            recomputeElidableApiVariantsForClass(snapshotClass, force = true)
        }

        fun visitInHierarchyOrder(oldClass: ClassItem) {
            if (!visited.add(oldClass)) return
            oldClass.superClass?.let { superCls ->
                if (superCls.codebase === releasedCodebase) {
                    visitInHierarchyOrder(superCls)
                }
            }
            for (itfType in oldClass.interfaceTypes) {
                itfType.resolveClass(releasedCodebase)?.let { itfCls ->
                    if (itfCls.codebase === releasedCodebase) {
                        visitInHierarchyOrder(itfCls)
                    }
                }
            }

            if (oldClass.selectedApi.itemApiVariants.isHiddenOrRemoved()) return
            val originalClass = originalCodebase.findClass(oldClass.qualifiedName) ?: return
            if (!originalClass.emit) return
            if (memberReferenceFilter != null && !memberReferenceFilter.test(originalClass)) {
                return
            }
            val snapshotClass =
                snapshotCodebase.findClass(originalClass.qualifiedName) as? SkeletonClassItem
                    ?: return
            val forReferenceOnly = !snapshotClass.emit
            if (forReferenceOnly && pendingReferencedClasses.remove(snapshotClass) == null) {
                return
            }

            // Prepare any snapshot supertypes (including newly kept superclasses sorting after
            // `oldClass` and deferred reference-only intermediates) in post-order DFS so their
            // restored members and updated override elision are visible before checking coverage.
            preparedSnapshotClasses[snapshotClass] = Unit
            prepareDirectSupertypes(snapshotClass)

            restoreMissingMembersOnClass(
                oldClass = oldClass,
                originalClass = originalClass,
                snapshotClass = snapshotClass,
                forReferenceOnly = forReferenceOnly,
            )
            recomputeElidableApiVariantsForClass(snapshotClass, force = true)
        }

        prepareSnapshotClass = { cls ->
            if (
                cls.codebase === snapshotCodebase && preparedSnapshotClasses.put(cls, Unit) == null
            ) {
                prepareDirectSupertypes(cls)
                releasedCodebase.findClass(cls.qualifiedName)?.let(::visitInHierarchyOrder)
                (cls as? SkeletonClassItem)?.let(::drainPendingReferencedClass)
                recomputeElidableApiVariantsForClass(cls)
            }
        }

        for (oldClass in releasedCodebase.getPackages().allClasses()) {
            visitInHierarchyOrder(oldClass)
        }

        // Drain any remaining deferred reference-only classes (e.g. classes skipped above because
        // `originalClass.emit == false` or `memberReferenceFilter` excluded them).
        while (pendingReferencedClasses.isNotEmpty()) {
            val nextClass = pendingReferencedClasses.keys.first()
            drainPendingReferencedClass(nextClass)
        }
    }

    /**
     * Restore missing previously released `CORE` constructors, methods, fields, and properties from
     * [oldClass] onto [snapshotClass] when they were lost due to reversion on [originalClass] or
     * its ancestors.
     */
    private fun restoreMissingMembersOnClass(
        oldClass: ClassItem,
        originalClass: ClassItem,
        snapshotClass: SkeletonClassItem,
        forReferenceOnly: Boolean,
    ) {
        val supertypeReverted = hasRevertedSupertypeChangeOnSelfOrAncestor(originalClass)
        val revertedAbstract = hasRevertedAbstractToConcrete(originalClass, oldClass)
        val hasRevertedCtor = hasRevertedConstructor(originalClass)
        val classTypeVariableMap = renamedClassTypeParameterMapping(oldClass, snapshotClass)

        if (revertedAbstract || hasRevertedCtor) {
            for (oldCtor in oldClass.constructors) {
                if (!revertedAbstract && oldCtor.parameters.isNotEmpty()) continue
                if (oldCtor.selectedApi.itemApiVariants.isHiddenOrRemoved()) continue
                if (memberReferenceFilter != null && !memberReferenceFilter.test(oldCtor)) continue
                val remappedCtor =
                    if (classTypeVariableMap.isEmpty()) {
                        null
                    } else {
                        snapshotTaker.snapshotRestoredConstructor(
                            oldCtor,
                            donorCtor = null,
                            snapshotClass,
                            classTypeVariableMap,
                        )
                    }
                val lookupCtor = remappedCtor ?: oldCtor
                if (snapshotClass.findConstructor(lookupCtor) != null) continue
                val origCtor = originalClass.findConstructor(lookupCtor)
                if (
                    origCtor != null &&
                        origCtor.selectedApi.itemApiVariants.containsAny(ApiVariantSet.ALL_REMOVED)
                ) {
                    continue
                }
                val newCtor =
                    if (remappedCtor != null && origCtor == null) {
                        remappedCtor
                    } else {
                        snapshotTaker.snapshotRestoredConstructor(
                            oldCtor,
                            origCtor,
                            snapshotClass,
                            classTypeVariableMap,
                        )
                    }
                with(snapshotTaker) { newCtor.copySelectedApiVariants(oldCtor) }
                registerRestoredMember(newCtor, oldCtor, snapshotClass, forReferenceOnly)
                snapshotClass.addConstructor(newCtor)
            }
        }

        for (oldMethod in oldClass.methods) {
            if (oldMethod.selectedApi.itemApiVariants.isHiddenOrRemoved()) continue
            if (memberReferenceFilter != null && !memberReferenceFilter.test(oldMethod)) continue
            val remappedMethod =
                if (classTypeVariableMap.isEmpty()) {
                    null
                } else {
                    snapshotTaker.snapshotRestoredMethod(
                        oldMethod,
                        donorMethod = null,
                        snapshotClass,
                        classTypeVariableMap,
                    )
                }
            val lookupMethod = remappedMethod ?: oldMethod
            if (
                !supertypeReverted &&
                    !revertedAbstract &&
                    !hasRevertedAncestorMethod(originalClass, lookupMethod)
            ) {
                continue
            }
            if (snapshotClass.findMethod(lookupMethod) != null) continue
            val origMethod = originalClass.findMethod(lookupMethod)
            if (
                origMethod != null &&
                    origMethod.selectedApi.itemApiVariants.containsAny(ApiVariantSet.ALL_REMOVED)
            ) {
                continue
            }
            val donorMethod =
                origMethod
                    ?: originalClass.findMethod(
                        lookupMethod,
                        includeSuperClasses = true,
                        includeInterfaces = true,
                    )
            val newMethod =
                if (remappedMethod != null && donorMethod == null) {
                    remappedMethod
                } else {
                    snapshotTaker.snapshotRestoredMethod(
                        oldMethod,
                        donorMethod,
                        snapshotClass,
                        classTypeVariableMap,
                    )
                }
            with(snapshotTaker) { newMethod.copySelectedApiVariants(oldMethod) }
            if (isCoveredBySnapshotSuperMethod(newMethod)) continue
            registerRestoredMember(newMethod, oldMethod, snapshotClass, forReferenceOnly)
            snapshotClass.addMethod(newMethod)
        }

        for (oldField in oldClass.fields) {
            if (oldField.isEnumConstant) continue
            if (oldField.selectedApi.itemApiVariants.isHiddenOrRemoved()) continue
            if (memberReferenceFilter != null && !memberReferenceFilter.test(oldField)) continue
            if (!supertypeReverted && !hasRevertedAncestorField(originalClass, oldField.name)) {
                continue
            }
            if (snapshotClass.findField(oldField.name) != null) continue
            val origField = originalClass.findField(oldField.name)
            if (
                origField != null &&
                    origField.selectedApi.itemApiVariants.containsAny(ApiVariantSet.ALL_REMOVED)
            ) {
                continue
            }
            val donorField =
                origField
                    ?: originalClass.findField(
                        fieldName = oldField.name,
                        includeSuperClasses = true,
                        includeInterfaces = true,
                    )
            val newField =
                snapshotTaker.snapshotRestoredField(
                    oldField,
                    donorField,
                    snapshotClass,
                    classTypeVariableMap,
                )
            with(snapshotTaker) { newField.copySelectedApiVariants(oldField) }
            val inheritedField =
                snapshotClass.findField(
                    fieldName = oldField.name,
                    includeSuperClasses = true,
                    includeInterfaces = true,
                )
            if (inheritedField != null && isEquivalentInheritedField(newField, inheritedField)) {
                continue
            }
            registerRestoredMember(newField, oldField, snapshotClass, forReferenceOnly)
            snapshotClass.addField(newField)
        }

        for (oldProperty in oldClass.properties) {
            if (oldProperty.selectedApi.itemApiVariants.isHiddenOrRemoved()) continue
            if (memberReferenceFilter != null && !memberReferenceFilter.test(oldProperty)) continue
            val remappedProperty =
                if (classTypeVariableMap.isEmpty()) {
                    null
                } else {
                    snapshotTaker.snapshotRestoredProperty(
                        oldProperty,
                        donorProperty = null,
                        snapshotClass,
                        classTypeVariableMap,
                    )
                }
            val lookupProperty = remappedProperty ?: oldProperty
            if (
                !supertypeReverted &&
                    !revertedAbstract &&
                    !hasRevertedAncestorProperty(originalClass, lookupProperty)
            ) {
                continue
            }
            if (snapshotClass.findProperty(lookupProperty) != null) continue
            val origProperty = originalClass.findProperty(lookupProperty)
            if (
                origProperty != null &&
                    origProperty.selectedApi.itemApiVariants.containsAny(ApiVariantSet.ALL_REMOVED)
            ) {
                continue
            }
            val donorProperty =
                origProperty
                    ?: originalClass.findProperty(
                        lookupProperty,
                        includeSuperClasses = true,
                        includeInterfaces = true,
                    )
            val newProperty =
                if (remappedProperty != null && donorProperty == null) {
                    remappedProperty
                } else {
                    snapshotTaker.snapshotRestoredProperty(
                        oldProperty,
                        donorProperty,
                        snapshotClass,
                        classTypeVariableMap,
                    )
                }
            with(snapshotTaker) { newProperty.copySelectedApiVariants(oldProperty) }
            if (hasEquivalentInheritedProperty(snapshotClass, newProperty)) {
                continue
            }
            registerRestoredMember(newProperty, oldProperty, snapshotClass, forReferenceOnly)
            snapshotClass.addProperty(newProperty)
        }
    }

    /**
     * Build a [Map] remapping renamed class [TypeParameterItem]s from [oldClass] (and its enclosing
     * classes) to the corresponding [TypeParameterItem]s on [containingClass] (and its enclosing
     * classes) when their names differ.
     */
    private fun renamedClassTypeParameterMapping(
        oldClass: ClassItem,
        containingClass: ClassItem,
    ): Map<TypeParameterItem, TypeArgumentTypeItem> {
        val mapping = mutableMapOf<TypeParameterItem, TypeArgumentTypeItem>()
        var oldCls: ClassItem? = oldClass
        var newCls: ClassItem? = containingClass
        while (oldCls != null && newCls != null) {
            val oldParams = oldCls.typeParameterList
            val newParams = newCls.typeParameterList
            if (oldParams.size <= newParams.size) {
                for (i in oldParams.indices) {
                    val oldParam = oldParams[i]
                    val newParam = newParams[i]
                    if (oldParam.name != newParam.name) {
                        mapping[oldParam] = newParam.type
                    }
                }
            }
            oldCls = oldCls.containingClass
            newCls = newCls.containingClass
        }
        return mapping
    }

    /**
     * Finalize [SelectableItem.selectedApi] state and [SelectableItem.emit] on a restored
     * [newMember] (whose variants have already been copied from [oldMember]), propagating its
     * [ApiVariantSet] to [snapshotClass] (`contentApiVariants` excluding `itemApiVariants`,
     * matching `ClassSourceSelectedApi.propagateFromChild`) and its package (`itemApiVariants`
     * only) when emitted.
     */
    private fun registerRestoredMember(
        newMember: MemberItem,
        oldMember: MemberItem,
        snapshotClass: SkeletonClassItem,
        forReferenceOnly: Boolean,
    ) {
        (newMember.selectedApi as? SnapshotSelectedApi)?.markWasPreviouslyReleased(
            wasPreviouslyDeprecated = oldMember.effectivelyDeprecated,
        )
        newMember.emit = !forReferenceOnly
        if (newMember is MethodItem) {
            restoredSnapshotMethods[newMember] = Unit
        }

        if (!forReferenceOnly) {
            val addedVariants = newMember.selectedApi.itemApiVariants
            (snapshotClass.selectedApi as? SnapshotSelectedApi)?.let { clsApi ->
                clsApi.contentApiVariants += addedVariants - clsApi.itemApiVariants
            }
            (snapshotClass.containingPackage.selectedApi as? SnapshotSelectedApi)?.let { pkgApi ->
                pkgApi.itemApiVariants += addedVariants
            }
        }
    }

    /**
     * Return `true` if every `CORE` variant of [candidateMethod] (and, under
     * [AdditionalOverrides.MINIMAL], every wider extending surface's `CORE` variant) is already
     * satisfied by a matching inherited super method in [snapshotCodebase].
     */
    private fun isCoveredBySnapshotSuperMethod(candidateMethod: MethodItem): Boolean =
        isMethodCoveredBySuperMethods(
            item = candidateMethod,
            apiSurfaces = snapshotCodebase.apiSurfaces,
            itemApiVariants = candidateMethod.selectedApi.itemApiVariants,
            additionalOverrides = addAdditionalOverrides,
            isEquivalentSuperMethod = { superMethod, referenceMask ->
                isEquivalentSnapshotSuperMethod(
                    item = candidateMethod,
                    superMethod = superMethod,
                    referenceMask = referenceMask,
                    substituteSuperTypeVariables = true,
                )
            },
            isEquivalentImplicitJavaLangObject = {
                hasDefaultJavaLangObjectNullability(candidateMethod)
            },
        )

    /**
     * Return `true` if [inherited] covers every `CORE` variant of [candidate] and is not more
     * deprecated than [candidate] (an inherited `@Deprecated` member cannot replace an undeprecated
     * subclass declaration).
     */
    private fun hasEquivalentInheritedVariantsAndDeprecation(
        candidate: MemberItem,
        inherited: MemberItem,
    ): Boolean {
        if (inherited.effectivelyDeprecated && !candidate.effectivelyDeprecated) {
            return false
        }
        val itemVariants = candidate.selectedApi.itemApiVariants
        val inheritedVariants = inherited.selectedApi.itemApiVariants
        var checkedAny = false
        for (variant in snapshotCodebase.apiSurfaces.variants) {
            if (variant.type != ApiVariantType.CORE || variant !in itemVariants) continue
            checkedAny = true
            if (inheritedVariants.bits and variant.referenceMask() == 0) {
                return false
            }
        }
        return checkedAny
    }

    /**
     * Substitute any type variables in scope on [inherited]'s containing class into [inheritedType]
     * using [candidate]'s containing class mapping.
     */
    private fun substituteInheritedType(
        candidate: MemberItem,
        inherited: MemberItem,
        inheritedType: TypeItem,
    ): TypeItem {
        val inheritedClass = inherited.containingClass
        if (!inheritedClass.hasTypeVariablesInScope()) return inheritedType
        val mapping = candidate.containingClass.mapTypeVariables(inheritedClass)
        return if (mapping.isNotEmpty()) inheritedType.convertType(mapping) else inheritedType
    }

    /**
     * Return `true` if [inheritedField] in [snapshotCodebase] already provides an equivalent
     * accessible field for every `CORE` variant of [candidateField].
     */
    private fun isEquivalentInheritedField(
        candidateField: FieldItem,
        inheritedField: FieldItem,
    ): Boolean {
        if (!hasEquivalentInheritedVariantsAndDeprecation(candidateField, inheritedField)) {
            return false
        }
        val candidateModifiers = candidateField.modifiers
        val inheritedModifiers = inheritedField.modifiers
        val inheritedType =
            substituteInheritedType(candidateField, inheritedField, inheritedField.type)
        return inheritedModifiers.visibilityLevel >= candidateModifiers.visibilityLevel &&
            inheritedModifiers.isStatic == candidateModifiers.isStatic &&
            inheritedModifiers.isFinal == candidateModifiers.isFinal &&
            inheritedField.constantValue == candidateField.constantValue &&
            TypeComparator.IGNORE_NULLABILITY.compare(inheritedType, candidateField.type)
    }

    /**
     * Return `true` if [inheritedProperty] in [snapshotCodebase] already provides an equivalent
     * accessible property for every `CORE` variant of [candidateProperty].
     */
    private fun isEquivalentInheritedProperty(
        candidateProperty: PropertyItem,
        inheritedProperty: PropertyItem,
    ): Boolean {
        if (!hasEquivalentInheritedVariantsAndDeprecation(candidateProperty, inheritedProperty)) {
            return false
        }
        val candidateModifiers = candidateProperty.modifiers
        val inheritedModifiers = inheritedProperty.modifiers
        val finalCompatible =
            inheritedModifiers.isFinal == candidateModifiers.isFinal ||
                (candidateModifiers.isFinal &&
                    !inheritedModifiers.isFinal &&
                    candidateProperty.containingClass.modifiers.isFinal)

        // Signature-loaded `PropertyItem`s leave `setterVisibility == null`, so treat `null` on the
        // candidate as unspecified rather than mismatched with a source `var` property's setter.
        val setterVisibilityCompatible =
            candidateProperty.setterVisibility == null ||
                inheritedProperty.setterVisibility == candidateProperty.setterVisibility
        val inheritedType =
            substituteInheritedType(candidateProperty, inheritedProperty, inheritedProperty.type)
        return inheritedModifiers.visibilityLevel >= candidateModifiers.visibilityLevel &&
            inheritedModifiers.isStatic == candidateModifiers.isStatic &&
            finalCompatible &&
            inheritedModifiers.isAbstract == candidateModifiers.isAbstract &&
            setterVisibilityCompatible &&
            TypeComparator.NULLABILITY_AWARE.compare(inheritedType, candidateProperty.type)
    }

    /**
     * Recompute [SnapshotSelectedApi.elidableApiVariants] (and any wider-surface delta
     * [SnapshotSelectedApi.superClassApiVariants]) for [MethodItem]s in [snapshotCodebase] whose
     * override elidability may have been affected by reversion and were not already recomputed
     * during [restoreMissingPreviouslyReleasedMembers].
     *
     * Classes are processed in supertype-before-subtype order so that, under
     * [AdditionalOverrides.MINIMAL], each super method's updated `elidableApiVariants` and
     * `superClassApiVariants` are already available when evaluating overrides in subclasses and
     * subinterfaces.
     */
    private fun recomputeElidableApiVariants() {
        for (cls in classesInSupertypeOrder()) {
            recomputeElidableApiVariantsForClass(cls)
        }
    }

    /** Ensure every direct supertype of [cls] in [snapshotCodebase] has up-to-date elision. */
    private fun recomputeSupertypeElision(cls: ClassItem) {
        if (originalCodebase.preFiltered) return
        cls.superClass
            ?.takeIf { it.codebase === snapshotCodebase }
            ?.let(::recomputeElidableApiVariantsForClass)
        for (interfaceType in cls.interfaceTypes) {
            interfaceType
                .resolveClass(snapshotCodebase)
                ?.takeIf { it.codebase === snapshotCodebase }
                ?.let(::recomputeElidableApiVariantsForClass)
        }
    }

    /**
     * Recompute [SnapshotSelectedApi.elidableApiVariants] (and, under
     * [AdditionalOverrides.MINIMAL], wider-surface delta
     * [SnapshotSelectedApi.superClassApiVariants]) for reversion-affected methods on [cls] (after
     * ensuring all direct supertypes in [snapshotCodebase] have been recomputed).
     */
    private fun recomputeElidableApiVariantsForClass(
        cls: ClassItem,
        force: Boolean = false,
    ) {
        if (originalCodebase.preFiltered) return
        if (recomputedClasses.put(cls, Unit) != null && !force) return
        recomputeSupertypeElision(cls)

        val apiSurfaces = snapshotCodebase.apiSurfaces
        val originalClass = originalCodebase.findClass(cls.qualifiedName)
        val classHierarchyReverted =
            originalClass == null ||
                hasRevertedSupertypeChangeOnSelfOrAncestor(originalClass) ||
                hasRevertedClassModifierChangeOnSelfOrAncestor(originalClass)
        for (method in cls.methods) {
            val snapshotSelectedApi = method.selectedApi as? SnapshotSelectedApi ?: continue
            val itemVariants = snapshotSelectedApi.itemApiVariants
            if (itemVariants.isEmpty()) continue
            val needsRecompute =
                classHierarchyReverted ||
                    revertedSnapshotMethods.containsKey(method) ||
                    restoredSnapshotMethods.containsKey(method) ||
                    hasRevertedAncestorMethod(originalClass, method) ||
                    hasSnapshotAncestorMethodIn(cls, method, restoredSnapshotMethods) ||
                    hasSnapshotAncestorMethodIn(cls, method, changedElisionMethods)
            if (!needsRecompute) continue
            val previousElidableVariants = snapshotSelectedApi.elidableApiVariants
            val previousSuperClassVariants = snapshotSelectedApi.superClassApiVariants
            val elision =
                computeMethodOverrideElision(
                    item = method,
                    apiSurfaces = apiSurfaces,
                    itemApiVariants = itemVariants,
                    additionalOverrides = addAdditionalOverrides,
                    isEquivalentSuperMethod = { superMethod, referenceMask ->
                        isEquivalentSnapshotSuperMethod(
                            item = method,
                            superMethod = superMethod,
                            referenceMask = referenceMask,
                            substituteSuperTypeVariables = false,
                        )
                    },
                    isEquivalentImplicitJavaLangObject = {
                        !restoredSnapshotMethods.containsKey(method) ||
                            hasDefaultJavaLangObjectNullability(method)
                    },
                )
            snapshotSelectedApi.elidableApiVariants = elision.elidableApiVariants
            snapshotSelectedApi.superClassApiVariants = elision.deltaRequiredVariants
            if (
                elision.elidableApiVariants != previousElidableVariants ||
                    elision.deltaRequiredVariants != previousSuperClassVariants
            ) {
                changedElisionMethods[method] = Unit
            }
            if (elision.deltaRequiredVariants.isNotEmpty() && method.emit) {
                (cls.selectedApi as? SnapshotSelectedApi)?.let { clsApi ->
                    clsApi.contentApiVariants +=
                        elision.deltaRequiredVariants - clsApi.itemApiVariants
                }
                (cls.containingPackage.selectedApi as? SnapshotSelectedApi)?.let { pkgApi ->
                    pkgApi.itemApiVariants += elision.deltaRequiredVariants
                }
            }
        }
    }

    /**
     * Return all classes in [snapshotCodebase] ordered so every superclass and superinterface in
     * the codebase appears before its subclasses and subinterfaces (cycle-safe post-order DFS).
     */
    private fun classesInSupertypeOrder(): List<ClassItem> {
        val allClasses = snapshotCodebase.getPackages().allClasses().toList()
        val ordered = ArrayList<ClassItem>(allClasses.size)
        val visited = IdentityHashMap<ClassItem, Unit>(allClasses.size)
        fun visit(cls: ClassItem) {
            if (visited.put(cls, Unit) != null) return
            cls.superClass?.let(::visit)
            for (interfaceType in cls.interfaceTypes) {
                interfaceType.resolveClass(snapshotCodebase)?.let(::visit)
            }
            if (cls.codebase === snapshotCodebase) {
                ordered.add(cls)
            }
        }
        for (cls in allClasses) {
            visit(cls)
        }
        return ordered
    }

    /**
     * Return `true` if a public `java.lang.Object` override ([item]) does not specify an explicit
     * nullability contract incompatible with `Object`'s default (`String?` on `toString()` or
     * non-null `Object` on `equals(Object)`).
     */
    private fun hasDefaultJavaLangObjectNullability(item: MethodItem): Boolean =
        when (item.name) {
            "toString" -> item.returnType.modifiers.nullability != TypeNullability.NULLABLE
            "equals" ->
                item.parameters.singleOrNull()?.type?.modifiers?.nullability !=
                    TypeNullability.NONNULL
            else -> true
        }

    /**
     * Return `true` if [superMethod] in [snapshotCodebase] has an equivalent API signature to
     * [item] for snapshot override elision in [referenceMask].
     */
    private fun isEquivalentSnapshotSuperMethod(
        item: MethodItem,
        superMethod: MethodItem,
        referenceMask: Int,
        substituteSuperTypeVariables: Boolean,
    ): Boolean {
        // Check class- and property-level deprecation against the original `superMethod` before
        // `duplicate(item.containingClass)` reparents it onto `item`'s class (which would otherwise
        // lose `superMethod.effectivelyDeprecated`).
        if (superMethod.effectivelyDeprecated && !item.effectivelyDeprecated) {
            return false
        }

        val effectiveSuperMethod =
            if (
                (substituteSuperTypeVariables ||
                    synthesizedInheritedRevertMethods.containsKey(item) ||
                    restoredSnapshotMethods.containsKey(item)) &&
                    superMethod.containingClass.hasTypeVariablesInScope()
            ) {
                superMethod.duplicate(item.containingClass)
            } else {
                superMethod
            }

        // If `superMethod` reverted to a signature-loaded declaration whose `@Deprecated` flag was
        // synthesized solely from its `@Deprecated` enclosing class (not repeated on the source
        // method), clear that synthesized flag so `effectiveSuperModifiers` matches `superMethod`'s
        // true source deprecation modifier (keeping `@Deprecated` subclass overrides elided while
        // preventing explicitly `@Deprecated` overrides on non-deprecated subclasses from being
        // falsely elided).
        val effectiveSuperModifiers =
            if (revertedSignatureSynthesizedDeprecatedMethods.containsKey(superMethod)) {
                effectiveSuperMethod.modifiers.toMutable().apply { setDeprecated(false) }
            } else {
                effectiveSuperMethod.modifiers
            }

        val checkNullability =
            substituteSuperTypeVariables || restoredSnapshotMethods.containsKey(item)
        if (
            !MethodItem.sameSignature(
                item,
                effectiveSuperMethod,
                compareErasedTypes = addAdditionalOverrides.compareErasedTypes,
                superModifiers = effectiveSuperModifiers,
            ) || (checkNullability && !hasMatchingNullabilityTypes(item, effectiveSuperMethod))
        ) {
            return false
        }

        val oldMethod = nonSynthesizedRevertedMethods[item]
        return oldMethod == null ||
            !hasMatchingSuperMethodInPreviousRelease(
                oldMethod = oldMethod,
                ancestorQualifiedName = superMethod.containingClass.qualifiedName,
                referenceMask = referenceMask,
            )
    }

    /**
     * Return `true` if [method] and [superMethod] have matching return and parameter types under
     * [TypeComparator.NULLABILITY_AWARE].
     */
    private fun hasMatchingNullabilityTypes(
        method: MethodItem,
        superMethod: MethodItem,
    ): Boolean {
        if (!TypeComparator.NULLABILITY_AWARE.compare(method.returnType, superMethod.returnType)) {
            return false
        }
        val params1 = method.parameters
        val params2 = superMethod.parameters
        if (params1.size != params2.size) return false
        for (i in params1.indices) {
            if (!TypeComparator.NULLABILITY_AWARE.compare(params1[i].type, params2[i].type)) {
                return false
            }
        }
        return true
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
                    oldSuper.containingClass.qualifiedName == ancestorQualifiedName &&
                        (!checkVariants ||
                            oldSuper.selectedApi.itemApiVariants.bits and referenceMask != 0) &&
                        MethodItem.sameSignature(
                            oldMethod,
                            oldSuper,
                            compareErasedTypes = addAdditionalOverrides.compareErasedTypes,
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
