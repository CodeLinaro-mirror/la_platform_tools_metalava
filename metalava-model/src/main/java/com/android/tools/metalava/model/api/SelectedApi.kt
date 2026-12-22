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

package com.android.tools.metalava.model.api

import com.android.tools.metalava.model.ANDROID_FLAGGED_API
import com.android.tools.metalava.model.AnnotationItem
import com.android.tools.metalava.model.ClassContentItem
import com.android.tools.metalava.model.ClassItem
import com.android.tools.metalava.model.ClassOrigin
import com.android.tools.metalava.model.Codebase
import com.android.tools.metalava.model.ConstructorItem
import com.android.tools.metalava.model.MemberItem
import com.android.tools.metalava.model.MethodItem
import com.android.tools.metalava.model.PackageItem
import com.android.tools.metalava.model.PropertyItem
import com.android.tools.metalava.model.SelectableItem
import com.android.tools.metalava.model.api.flags.AdditionFlagState
import com.android.tools.metalava.model.api.flags.FlagState
import com.android.tools.metalava.model.api.flags.RemovalFlagState
import com.android.tools.metalava.model.api.flags.optionalFlagName
import com.android.tools.metalava.model.api.surface.ApiVariant
import com.android.tools.metalava.model.api.surface.ApiVariantSet
import com.android.tools.metalava.model.findAnnotation
import com.android.tools.metalava.model.item.DefaultSelectableItem

/** Provides access to the [ApiVariantSet] to which a specific [SelectableItem] belongs. */
sealed class SelectedApi {
    /** The [ApiVariantSet] for the [SelectableItem]. */
    abstract val itemApiVariants: ApiVariantSet

    /** The [ApiVariantSet] for child items. */
    abstract val contentApiVariants: ApiVariantSet

    /**
     * The [ApiVariantSet] inherited from wider-surface supertypes (superclasses and implemented or
     * extended interfaces) of a [ClassItem], or required on a [MethodItem] in a wider surface delta
     * when it was elided in its own surface.
     *
     * This is always empty by default except for [ClassItem]s and [MethodItem]s.
     *
     * **Why this is needed:**
     * - For [ClassItem]s: when a class belongs to a narrower API surface than a visible superclass
     *   or implemented/extended interface (e.g. a public class extending a `SystemApi` class or
     *   implementing a `SystemApi` interface, possibly through hidden or wider-surface
     *   intermediates), the class must also be included in the wider API surface so that the type
     *   hierarchy in the wider API surface remains complete and consistent. Tracking these variants
     *   separately from [contentApiVariants] (which tracks variants from child items) allows
     *   distinguishing between variants introduced by enclosed members and those introduced by the
     *   class hierarchy.
     * - For [MethodItem]s: when a method belongs to a narrower surface (`CORE` or `REMOVED`) and is
     *   elided there (so omitted from the base signature file), but becomes non-elidable in a wider
     *   surface (e.g. because a wider-surface abstract superclass or interface requires the
     *   override), it must be emitted in the narrowest wider surface's delta signature file so
     *   stubs generated from the combined signature files compile.
     *
     * **How it is set:** Lazily initialized for [ClassItem]s by [ClassSourceSelectedApi] when
     * [superClassApiVariants] or [contentApiVariants] is accessed, and computed for [MethodItem]s
     * by [MethodSourceSelectedApi] alongside [elidableApiVariants]. For classes, traverses
     * superclasses and interfaces past hidden, variant-incompatible (`REMOVED`/`DOC_ONLY`), and
     * wider-surface intermediate supertypes; for each closest reference-visible supertype whose
     * narrowest API surface is wider than this class's widest API surface, this class's variants
     * are translated to the supertype's surface (e.g. a `public(C)` class gains `system(C)`, and a
     * `public(R)` class extending a `system(C)` superclass gains `system(R)`), added to this set,
     * and propagated to the containing package so delta visitors traverse packages containing only
     * narrower-surface classes.
     */
    open val superClassApiVariants: ApiVariantSet
        get() = ApiVariantSet.EMPTY

    /** Indicates whether the associated [SelectableItem] is being reverted. */
    abstract val revert: Boolean

    /**
     * The [ApiVariantSet] for which this method is an elidable override.
     *
     * This is always empty by default except for [MethodItem]s.
     */
    open val elidableApiVariants: ApiVariantSet
        get() = ApiVariantSet.EMPTY

    /**
     * The [SelectableItem] from the previously released API that matches this item, if this item is
     * to be reverted.
     */
    abstract val revertItem: SelectableItem?

    /**
     * The effective `@FlaggedApi` [FlagState] of the associated [SelectableItem], combining the
     * item's own `@FlaggedApi` annotation and removal state with that of any enclosing
     * [ClassItem]s.
     */
    abstract val flagState: FlagState

    /**
     * Additional `@FlaggedApi` [FlagState] guarding `@deprecated` documentation on the associated
     * [SelectableItem].
     *
     * When a previously released, non-deprecated item is newly deprecated under an unfinalized
     * `@FlaggedApi` annotation (directly or inherited from an enclosing class), the item itself has
     * [AdditionFlagState.Finalized] in [flagState] (because the item and its main documentation
     * remain in the API if the flag is reverted), whereas `CodebaseSnapshotTaker` strips its
     * `@deprecated` block tag on revert. This property captures that addition [FlagState] so
     * documentation references inside `@deprecated` to APIs guarded by an unfinalized `@FlaggedApi`
     * are treated as guarded, and returns [FlagState.NONE] in all other cases (including when the
     * item was already deprecated in the previously released API).
     */
    abstract val deprecatedFlagState: FlagState

    /**
     * Effective `@FlaggedApi` [FlagState] of the associated [SelectableItem]'s active code
     * signature for `ReferenceKind.CODE` reference checks.
     *
     * Unlike [flagState] (which treats previously released items as [AdditionFlagState.Finalized]
     * with respect to item existence and documentation), a previously released item whose current
     * code signature has not reverted (`revertItem == null`) may have newly added code references
     * (such as supertypes, type parameter bounds, `throws` types, or narrowed return types) guarded
     * by an addition `@FlaggedApi` annotation; reverting that flag reverts the item's code
     * signature back to [revertItem].
     */
    abstract val codeReferenceFlagState: FlagState

    /**
     * Whether any `@FlaggedApi` annotation directly on the associated [SelectableItem] should be
     * ignored when computing [flagState] (e.g. when a `@RemovedFromApi @FlaggedApi` annotation on a
     * method override was invalidated because the overridden method remains active in the API).
     */
    internal open val ignoreOwnFlaggedApi: Boolean
        get() = false

    /**
     * Computes the effective [FlagState] for [item], combining its own state with that of any
     * visible enclosing [ClassItem].
     *
     * [directAnnotationSource] defaults to [item] and may be set to the original item when
     * recomputing state for a duplicated [PropertyItem] whose exposed `backingField` is not
     * duplicated.
     */
    internal fun computeFlagState(
        item: SelectableItem,
        traversal: OverrideFlagStateTraversal = OverrideFlagStateTraversal(),
        directAnnotationSource: SelectableItem = item,
    ): FlagState {
        val ownState = computeOwnFlagState(item, traversal, directAnnotationSource)
        val containingClass = item.containingClass
        return if (
            containingClass != null && containingClass.selectedApi.itemApiVariants.isNotEmpty()
        ) {
            val combined = ownState combineWith containingClass.selectedApi.flagState
            if (combined.addition !== AdditionFlagState.Finalized) {
                traversal.lastResultWasCycleOnly = false
            }
            combined
        } else {
            ownState
        }
    }

    /**
     * Computes [codeReferenceFlagState] for [item].
     *
     * [directAnnotationSource] defaults to [item] and may be set to the original item when
     * recomputing state for a duplicated [PropertyItem] whose exposed `backingField` is not
     * duplicated.
     */
    internal fun computeCodeReferenceFlagState(
        item: SelectableItem,
        traversal: OverrideFlagStateTraversal? = null,
        directAnnotationSource: SelectableItem = item,
    ): FlagState {
        val effectiveTraversal = traversal ?: OverrideFlagStateTraversal()
        val baseState =
            if (traversal == null) flagState else flagStateForTraversal(effectiveTraversal)
        if (revertItem != null || item.isFromClassPath()) {
            effectiveTraversal.lastResultWasCycleOnly = false
            return baseState
        }

        var state = baseState
        if (wasPreviouslyReleased()) {
            val isRemoved = itemApiVariants.isNotEmpty() && itemApiVariants.isHiddenOrRemoved()
            val directAnnotation =
                if (ignoreOwnFlaggedApi) null else findDirectFlaggedApi(directAnnotationSource)
            state =
                state combineWith
                    computeAdditionFlagState(
                        item,
                        directAnnotation,
                        isRemoved,
                        includeSuperMethods = false,
                        inheritEnclosing = baseState.removal !is RemovalFlagState.FlaggedForRemoval,
                    )
        }

        // Unannotated subclass overrides inherit revert behavior whenever any overridden effective
        // super method reverts (unless this method is removed or is a previously released
        // `FlaggedForRemoval` item that does not inherit revert), so also incorporate overridden
        // super methods' code-reference addition flags (e.g. covariant return-type narrowing on a
        // previously released super method).
        val inheritsSuperMethodRevert =
            state.removal === RemovalFlagState.Retained ||
                (!hasRevertItem() && state.removal !== RemovalFlagState.Removed)
        if (item is MethodItem && inheritsSuperMethodRevert) {
            val superAddition =
                computeSuperMethodsAdditionFlagState(
                    item,
                    forCodeReference = true,
                    traversal = effectiveTraversal,
                )
            if (superAddition == null) {
                effectiveTraversal.lastResultWasCycleOnly =
                    state.addition === AdditionFlagState.Finalized
            } else {
                effectiveTraversal.lastResultWasCycleOnly = false
                if (superAddition !== AdditionFlagState.Finalized) {
                    state = state combineWith FlagState(addition = superAddition)
                }
            }
        } else {
            effectiveTraversal.lastResultWasCycleOnly = false
        }

        return state
    }

    /**
     * Whether [item] is a previously released item scheduled for removal via an unfinalized
     * `@RemovedFromApi @FlaggedApi` (directly or via an enclosing `forRemoval` class), including
     * elided overrides (via [hasRevertItem]) and Format 2.0 Kotlin properties (via exposed backing
     * field or getter).
     */
    internal open fun isPreviouslyReleasedForRemoval(item: SelectableItem): Boolean = false

    /**
     * Returns the [FlagState] of this item during an override traversal in
     * [computeSuperMethodsAdditionFlagState], passing [traversal] to break re-entrant cycles on
     * mixed-flag hierarchy inversions while still memoizing acyclic subtrees.
     */
    internal open fun flagStateForTraversal(traversal: OverrideFlagStateTraversal): FlagState =
        flagState

    /**
     * Returns the [codeReferenceFlagState] of this item during an override traversal in
     * [computeSuperMethodsAdditionFlagState], passing [traversal] to break re-entrant cycles on
     * mixed-flag hierarchy inversions while still memoizing acyclic subtrees.
     */
    internal open fun codeReferenceFlagStateForTraversal(
        traversal: OverrideFlagStateTraversal,
    ): FlagState = codeReferenceFlagState

    /**
     * Computes [deprecatedFlagState] for [item].
     *
     * Only applies when [item] was previously released without deprecation, is not currently being
     * reverted, and is now effectively deprecated (matching the exact condition under which
     * `CodebaseSnapshotTaker` strips `@deprecated` when reverting).
     *
     * [directAnnotationSource] defaults to [item] and may be set to the original item when
     * recomputing state for a duplicated [PropertyItem] whose exposed `backingField` is not
     * duplicated.
     */
    protected fun computeDeprecatedFlagState(
        item: SelectableItem,
        directAnnotationSource: SelectableItem = item,
    ): FlagState {
        if (revertItem != null || !wasPreviouslyReleased() || wasPreviouslyDeprecated()) {
            return FlagState.NONE
        }
        if (!item.effectivelyDeprecated) {
            return FlagState.NONE
        }

        val isRemoved = itemApiVariants.isNotEmpty() && itemApiVariants.isHiddenOrRemoved()
        val directAnnotation =
            if (ignoreOwnFlaggedApi) null else findDirectFlaggedApi(directAnnotationSource)
        return computeAdditionFlagState(
            item,
            directAnnotation,
            isRemoved,
            includeSuperMethods = false,
            inheritEnclosing = flagState.removal !is RemovalFlagState.FlaggedForRemoval,
        )
    }

    /**
     * Computes the [FlagState] contributed by [item] (including any addition `@FlaggedApi`
     * inherited from a previously released enclosing class or overridden
     * [MethodItem.effectiveSuperMethods] when [item] itself is unreleased).
     */
    private fun computeOwnFlagState(
        item: SelectableItem,
        traversal: OverrideFlagStateTraversal,
        directAnnotationSource: SelectableItem = item,
    ): FlagState {
        // An item is in `RemovalFlagState.Removed` when all of its API variants are `REMOVED`
        // (i.e. it is non-empty and `isHiddenOrRemoved()` is true).
        val isRemoved = itemApiVariants.isNotEmpty() && itemApiVariants.isHiddenOrRemoved()
        var state = if (isRemoved) FlagState.REMOVED else FlagState.NONE

        // If the item is reverting to a previously released item, or was loaded from the classpath,
        // its `@FlaggedApi` annotations do not apply.
        if (revertItem != null || item.isFromClassPath()) return state

        val directAnnotation =
            if (ignoreOwnFlaggedApi) null else findDirectFlaggedApi(directAnnotationSource)

        // `@RemovedFromApi` + `@FlaggedApi` schedules removal (checked independently of
        // `wasPreviouslyReleased()` because scheduled removal applies to released APIs).
        if (hasRemovedAnnotation() && directAnnotation != null) {
            val flagName = directAnnotation.optionalFlagName
            if (!flagName.isNullOrEmpty()) {
                state =
                    state combineWith
                        FlagState.removalFlag(flagName, directAnnotation.apiFlag?.action)
            }
        }

        // An addition `@FlaggedApi` only applies if `item` was not previously released. Previously
        // released items scheduled for removal (including elided overrides and Format 2.0 Kotlin
        // properties) do not inherit enclosing-class or super-method reversion, so they must not
        // inherit addition flags from enclosing classes or overridden super methods either.
        if (!wasPreviouslyReleased()) {
            val previouslyReleasedForRemoval = isPreviouslyReleasedForRemoval(item)
            state =
                state combineWith
                    computeAdditionFlagState(
                        item,
                        directAnnotation,
                        isRemoved,
                        includeSuperMethods = !previouslyReleasedForRemoval,
                        inheritEnclosing = !previouslyReleasedForRemoval,
                        traversal = traversal,
                    )
        }

        return state
    }

    /**
     * Computes the addition [FlagState] from [item]'s [directAnnotation] (if non-removal), or else
     * from any compatible enclosing class's `@FlaggedApi` annotation when [inheritEnclosing] is
     * `true`, optionally combined with any addition flags required by overridden
     * [MethodItem.effectiveSuperMethods] when [includeSuperMethods] is `true`.
     *
     * Used for [computeOwnFlagState] on unreleased items (with `includeSuperMethods = true`),
     * [computeCodeReferenceFlagState] on previously released items guarding code-level changes
     * (with `includeSuperMethods = false`, since super-method code-reference flags are combined
     * separately), and [computeDeprecatedFlagState] on previously released items that are newly
     * deprecated under `@FlaggedApi` (with `includeSuperMethods = false`, since an unreleased super
     * method's `@FlaggedApi` does not revert a previously released overriding method's deprecation
     * when its enclosing superinterface or superclass is reverted).
     */
    private fun computeAdditionFlagState(
        item: SelectableItem,
        directAnnotation: AnnotationItem?,
        isRemoved: Boolean,
        includeSuperMethods: Boolean = true,
        inheritEnclosing: Boolean = true,
        traversal: OverrideFlagStateTraversal = OverrideFlagStateTraversal(),
    ): FlagState {
        var state = FlagState.NONE
        val additionAnnotation =
            if (!hasRemovedAnnotation() && directAnnotation != null) {
                directAnnotation
            } else if (inheritEnclosing) {
                findInheritedEnclosingFlaggedApi(item, isRemoved)
            } else {
                null
            }
        if (additionAnnotation != null) {
            val flagName = additionAnnotation.optionalFlagName
            if (!flagName.isNullOrEmpty()) {
                state =
                    state combineWith
                        FlagState.additionFlag(flagName, additionAnnotation.apiFlag?.action)
            }
        }

        // Combine with any addition flags required by overridden super methods so both unflagged
        // overrides of `@FlaggedApi` methods and overrides annotated with an additional
        // `@FlaggedApi` require the overridden super methods' flags as well.
        if (includeSuperMethods && item is MethodItem) {
            val superAddition =
                computeSuperMethodsAdditionFlagState(
                    item,
                    forCodeReference = false,
                    traversal = traversal,
                )
            if (superAddition == null) {
                traversal.lastResultWasCycleOnly = state.addition === AdditionFlagState.Finalized
            } else if (superAddition !== AdditionFlagState.Finalized) {
                state =
                    state combineWith
                        FlagState(
                            addition = superAddition,
                        )
            }
        }

        return state
    }

    /**
     * Find the non-removal `@FlaggedApi` annotation directly guarding [item], ignoring annotations
     * that gate removal ([hasRemovedAnnotation]) or were invalidated ([ignoreOwnFlaggedApi]).
     */
    fun findDirectAdditionFlaggedApi(item: SelectableItem): AnnotationItem? =
        if (!hasRemovedAnnotation() && !ignoreOwnFlaggedApi) {
            findDirectFlaggedApi(item)
        } else {
            null
        }

    /**
     * Find the effective non-removal `@FlaggedApi` annotation guarding [item], either directly via
     * [findDirectAdditionFlaggedApi] or inherited from the nearest compatible visible enclosing
     * class via [findInheritedEnclosingFlaggedApi].
     */
    fun findEffectiveAdditionFlaggedApi(item: SelectableItem): AnnotationItem? {
        findDirectAdditionFlaggedApi(item)?.let {
            return it
        }
        val isRemoved = itemApiVariants.isNotEmpty() && itemApiVariants.isHiddenOrRemoved()
        return findInheritedEnclosingFlaggedApi(item, isRemoved)
    }

    /**
     * Find any `@FlaggedApi` annotation directly on [target] (or on its exposed backing field when
     * [target] is a Kotlin [PropertyItem] annotated with `@field:FlaggedApi`), returning `null` for
     * classpath items.
     */
    private fun findDirectFlaggedApi(target: SelectableItem): AnnotationItem? {
        if (target.isFromClassPath()) return null
        return target.modifiers.findAnnotation(ANDROID_FLAGGED_API)
            ?: (target as? PropertyItem)
                ?.backingField
                ?.takeIf { it.modifiers.hasApiVisibility() }
                ?.modifiers
                ?.findAnnotation(ANDROID_FLAGGED_API)
    }

    /**
     * Walk up [item]'s enclosing classes to find the nearest visible enclosing class with a
     * compatible non-removal `@FlaggedApi` annotation.
     *
     * Even when an enclosing class was previously released (so its own [flagState] is
     * [FlagState.NONE]), [SelectedApiUpdater], `JavaStubWriter`, and `SignatureWriter` propagate
     * its `@FlaggedApi` annotation to newly added unflagged members and nested classes enclosed
     * within it — including those in wider extending API surfaces (e.g. `@SystemApi` inside a
     * `public` class) or `@doconly` variants.
     */
    private fun findInheritedEnclosingFlaggedApi(
        item: SelectableItem,
        isRemoved: Boolean,
    ): AnnotationItem? {
        var cls = item.containingClass
        while (cls != null) {
            val clsSelectedApi = cls.selectedApi
            val clsVariants = clsSelectedApi.itemApiVariants

            // Hidden enclosing classes belong to no API variants and do not propagate flags.
            if (clsVariants.isEmpty()) break

            // Match removed items only against enclosing classes with a `REMOVED` variant (on any
            // surface) so `@removed` members do not inherit addition flags from `CORE`-only
            // classes, and match non-removed items against any active (`CORE` or `DOC_ONLY`)
            // enclosing class across surfaces.
            val compatibleVariants =
                if (isRemoved) {
                    clsVariants.containsAny(ApiVariantSet.ALL_REMOVED)
                } else {
                    !clsVariants.isHiddenOrRemoved()
                }

            // Skip enclosing classes whose `@FlaggedApi` is a removal flag or was invalidated.
            if (
                compatibleVariants &&
                    !clsSelectedApi.hasRemovedAnnotation() &&
                    !clsSelectedApi.ignoreOwnFlaggedApi
            ) {
                val annotation = findDirectFlaggedApi(cls)
                if (annotation != null) return annotation
            }
            cls = cls.containingClass
        }
        return null
    }

    /**
     * Compute the [AdditionFlagState] inherited by [method] from its overridden
     * [MethodItem.effectiveSuperMethods], or `null` if every active super method was skipped solely
     * because of an in-progress cycle back-edge (so callers can continue inspecting sibling super
     * methods rather than treating the cycle back-edge as a genuine [AdditionFlagState.Finalized]
     * base method).
     *
     * When [forCodeReference] is `false` (for [flagState]), if at least one overridden active API
     * super method is genuinely [AdditionFlagState.Finalized], returns
     * [AdditionFlagState.Finalized] because [MethodSourceSelectedApi] keeps the override in the API
     * as long as any overridden API method remains active.
     *
     * When [forCodeReference] is `true` (for [codeReferenceFlagState]), reads each super method's
     * `codeReferenceFlagState.addition`, and skips a [AdditionFlagState.Finalized] super method
     * only when [method] itself has a revert target in the previously released API
     * ([hasRevertItem], so `findRevertItem` will revert [method]'s signature) or its erased JVM
     * descriptor differs from the super method (so [MethodSourceSelectedApi] will not unhide it on
     * revert). Otherwise, combines the addition states of all overridden active API super methods
     * (recursing across hidden or package-private intermediate classes).
     */
    private fun computeSuperMethodsAdditionFlagState(
        method: MethodItem,
        forCodeReference: Boolean = false,
        traversal: OverrideFlagStateTraversal = OverrideFlagStateTraversal(),
    ): AdditionFlagState? {
        if (!traversal.inProgress.add(method)) {
            traversal.cycleEncountered = true
            return null
        }
        try {
            var combinedFlagged: AdditionFlagState? = null
            var skippedCycle = false
            val visitedHidden = HashSet<MethodItem>()
            val hasRevertTarget = forCodeReference && method.selectedApi.hasRevertItem()

            /**
             * Recursively accumulates the [AdditionFlagState] of active API methods overridden by
             * [current], returning `true` to short-circuit as soon as a genuine
             * [AdditionFlagState.Finalized] super method is found that prevents [method] from
             * reverting on flag revert.
             */
            fun visitSuperMethods(current: MethodItem): Boolean {
                if (!visitedHidden.add(current)) return false
                for (superMethod in current.effectiveSuperMethods()) {
                    if (superMethod in traversal.inProgress) {
                        traversal.cycleEncountered = true
                        skippedCycle = true
                        continue
                    }
                    val superSelectedApi = superMethod.selectedApi
                    val superVariants = superSelectedApi.itemApiVariants
                    if (superVariants.isEmpty()) {
                        // Hidden or package-private intermediate class; continue searching up its
                        // super methods, matching MethodSourceSelectedApi.
                        if (visitSuperMethods(superMethod)) return true
                        continue
                    }
                    if (superVariants.isHiddenOrRemoved()) {
                        continue
                    }
                    traversal.lastResultWasCycleOnly = false
                    val superAddition =
                        if (forCodeReference) {
                            superSelectedApi.codeReferenceFlagStateForTraversal(traversal).addition
                        } else {
                            superSelectedApi.flagStateForTraversal(traversal).addition
                        }
                    if (traversal.lastResultWasCycleOnly) {
                        skippedCycle = true
                        continue
                    }
                    if (superAddition === AdditionFlagState.Finalized) {
                        // Under `forCodeReference = true`, skipping a `Finalized` super method is
                        // only sound when either `method` itself has a revert target in the
                        // previously released API (so `findRevertItem` can revert `method`'s
                        // signature) or the erased descriptor differs (matching
                        // `MethodSourceSelectedApi`, where a differing erased signature prevents
                        // unhiding on revert).
                        val skipFinalized =
                            forCodeReference &&
                                (hasRevertTarget ||
                                    method.internalDesc() != superMethod.internalDesc())
                        if (!skipFinalized) {
                            combinedFlagged = AdditionFlagState.Finalized
                            return true
                        }
                        continue
                    }
                    combinedFlagged =
                        if (combinedFlagged == null) {
                            superAddition
                        } else {
                            combinedFlagged!! combineWith superAddition
                        }
                }
                return false
            }

            visitSuperMethods(method)
            return combinedFlagged ?: if (skippedCycle) null else AdditionFlagState.Finalized
        } finally {
            traversal.inProgress.remove(method)
        }
    }

    /**
     * Tracks active methods along the current DFS path while computing inherited override
     * [AdditionFlagState], along with whether any cycle back-edge was encountered so acyclic
     * subtrees memoize their [FlagState] in `O(V)` time while cyclic subtrees avoid caching
     * truncated intermediate results.
     */
    internal class OverrideFlagStateTraversal {
        /** Methods currently being evaluated on the active DFS call stack. */
        val inProgress: MutableSet<MethodItem> = HashSet()

        /**
         * Whether any active DFS ancestor in [inProgress] was encountered during the current
         * subtree evaluation.
         */
        var cycleEncountered: Boolean = false

        /**
         * Whether the most recent `flagStateForTraversal` or `codeReferenceFlagStateForTraversal`
         * result had no own addition flag and all of its active super methods were skipped solely
         * due to cycle back-edges.
         */
        var lastResultWasCycleOnly: Boolean = false

        /**
         * Evaluates [compute] for a node in the traversal, invoking [onAcyclicResult] only if no
         * cycle back-edge was encountered within its subtree, and propagates any encountered cycle
         * up to the enclosing traversal.
         */
        inline fun <T> runSubtree(compute: () -> T, onAcyclicResult: (T) -> Unit): T {
            val outerCycleEncountered = cycleEncountered
            cycleEncountered = false
            return try {
                val result = compute()
                if (!cycleEncountered) {
                    onAcyclicResult(result)
                }
                result
            } finally {
                cycleEncountered = outerCycleEncountered || cycleEncountered
            }
        }
    }

    /**
     * Checks to see if the associated [SelectableItem] contains any removed annotations (or was
     * marked with `@ForRemoval` in a signature file).
     *
     * Unlike membership in a `REMOVED` variant in [itemApiVariants], this only reflects whether the
     * item itself has a removed annotation (it is not inherited by enclosed items) and remains
     * `true` even when the removal is gated by an unfinalized `@FlaggedApi` annotation.
     */
    open fun hasRemovedAnnotation(): Boolean = false

    /**
     * Checks to see whether the associated [SelectableItem] was part of the previously released
     * API.
     */
    open fun wasPreviouslyReleased(): Boolean = false

    /**
     * Checks to see whether the associated [SelectableItem] was effectively deprecated in the
     * previously released API.
     */
    open fun wasPreviouslyDeprecated(): Boolean = false

    /**
     * Checks to see whether the associated [SelectableItem] has a revert target in the previously
     * released API (either declared directly or inherited from a previously released ancestor).
     */
    internal open fun hasRevertItem(): Boolean = wasPreviouslyReleased()

    /**
     * Initialize this instance.
     *
     * This is called after this has been created and assigned to
     * [DefaultSelectableItem.selectedApi].
     */
    internal abstract fun initialize()

    /**
     * Add [value] to [itemApiVariants].
     *
     * This can only be called on items loaded from signature files.
     */
    abstract fun addItemApiVariant(value: ApiVariant)

    /**
     * Mark that the associated [SelectableItem] has a removed annotation.
     *
     * This can only be called on items loaded from signature files.
     */
    open fun markHasRemovedAnnotation() {
        error("Cannot update hasRemovedAnnotation in $this")
    }

    /**
     * Populate this instance with the state from the [original] [SelectedApi] of the item being
     * snapshotted.
     *
     * This can only be called when creating a snapshot of the codebase using a
     * [SelectedApi.SNAPSHOT_FACTORY].
     */
    abstract fun snapshot(original: SelectedApi)

    /**
     * Copy [SelectedApi] state from [original] onto the duplicated [item]'s [SelectedApi] when
     * backed by [MutableSelectedApi] or [SnapshotSelectedApi].
     */
    internal open fun copyForDuplicate(item: SelectableItem, original: SelectableItem) {}

    companion object {
        /**
         * Return a [SelectedApi] factory that will create [SelectedApi] instances suitable for
         * being populated from a signature file.
         */
        val MUTABLE_FACTORY: (SelectableItem) -> SelectedApi = { item ->
            when (item) {
                is PackageItem -> MutablePackageSelectedApi(item)
                is ClassItem -> MutableClassSelectedApi(item)
                is MemberItem -> MutableMemberSelectedApi(item)
                else -> error("unknown selectable item: $item")
            }
        }

        /**
         * Return a [SelectedApi] factory that will create [SelectedApi] instances suitable for a
         * snapshot [Codebase].
         */
        val SNAPSHOT_FACTORY: (SelectableItem) -> SelectedApi = { SnapshotSelectedApi() }

        /**
         * Create a [SelectedApi] factory that will create [SelectedApi] instances suitable for a
         * [Codebase] created from [config].
         */
        fun sourceFactory(config: Codebase.Config): (SelectableItem) -> SelectedApi {
            // Get the ApiSurfaceSelector that is used by the AnnotationManager.
            val annotationManager = config.annotationManager
            val apiSurfaceSelector = annotationManager.apiSurfaceSelector

            // Create an updater that will be captured by the factory below and will be used by all
            // SelectedApi instances in the Codebase that uses tha factory.
            val selectedApiUpdater =
                SelectedApiUpdater(
                    config.reporter,
                    apiSurfaceSelector,
                    config.previouslyReleasedCodebaseProvider,
                )
            return { item -> createFromSource(selectedApiUpdater, item) }
        }

        /** Create a [SelectedApi] for a source [item]. */
        fun createFromSource(
            selectedApiUpdater: SelectedApiUpdater,
            item: SelectableItem,
        ): SelectedApi =
            when (item) {
                is ClassItem -> ClassSourceSelectedApi(selectedApiUpdater, item)
                is MethodItem -> MethodSourceSelectedApi(selectedApiUpdater, item)
                is ConstructorItem -> ConstructorSourceSelectedApi(selectedApiUpdater, item)
                is PropertyItem -> PropertySourceSelectedApi(selectedApiUpdater, item)
                is MemberItem -> MemberSourceSelectedApi(selectedApiUpdater, item)
                is PackageItem -> PackageSourceSelectedApi(selectedApiUpdater, item)
                else -> error("unknown selectable item: $item")
            }
    }
}

/**
 * Whether this [SelectableItem] was loaded from the classpath ([ClassOrigin.CLASS_PATH]).
 *
 * `@FlaggedApi` annotations on classpath items are ignored because Metalava has neither the
 * previously released API nor the flag configuration for external classpath dependencies (and
 * jarjar may rewrite flag names in `.impl` jars).
 */
internal fun SelectableItem.isFromClassPath(): Boolean =
    this is ClassContentItem && origin == ClassOrigin.CLASS_PATH
