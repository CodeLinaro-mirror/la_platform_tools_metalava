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

import com.android.tools.metalava.model.AnnotationItem
import com.android.tools.metalava.model.ModelIssues
import com.android.tools.metalava.model.SelectableItem
import com.android.tools.metalava.model.SourceLanguage
import com.android.tools.metalava.model.TypeParameterItem
import com.android.tools.metalava.model.api.flags.ApiFlagAction
import com.android.tools.metalava.model.api.flags.FlagState
import com.android.tools.metalava.model.api.surface.ApiVariant
import com.android.tools.metalava.model.api.surface.ApiVariantSet

/** Base [SelectedApi] class for use on [SelectableItem]s created from sources. */
internal sealed class SourceSelectedApi<S : SelectableItem>(
    internal val selectedApiUpdater: SelectedApiUpdater,
    internal val item: S,
) : SelectedApi() {
    /**
     * The parent [SourceSelectedApi], used for propagating information up to the parent
     * [SourceSelectedApi].
     *
     * e.g. A package belongs in the API surfaces of all its top level child classes. That requires
     * the child classes propagate information about the API surfaces to which they belong up to the
     * parent package.
     *
     * This is the [SelectableItem.selectedApi] for [item]'s [SelectableItem.parent]. If the latter
     * is `null`, i.e. [item] is the root package then this will refer to [item]. That avoids having
     * to check this for `null` every time it is used at the expense of have a cycle at the top.
     *
     * The cycle should not be an issue as while packages are hierarchical when it comes to hiding
     * them they are otherwise flat. That means a [PackageSourceSelectedApi] will never try and
     * propagate information to its parent. So, the root [PackageSourceSelectedApi] will never use
     * its [parent].
     *
     * Initialized in [initialize] which is called after creation but before the object is stored
     * anywhere so it is impossible for this to be accessed before [initialize] has been called so
     * there is no need to check is this has been initialized before using it.
     */
    internal lateinit var parent: SourceSelectedApi<*>

    /**
     * Indicates whether the associated [SelectableItem] is accessible as part of an API.
     *
     * An item is accessible if its enclosing item (parent) is accessible and its visibility level
     * allows API access.
     */
    var accessible: Boolean = false
        internal set

    /**
     * Indicates whether the associated [SelectableItem] is explicitly hidden (e.g. via `@hide` or a
     * hide annotation, or inherited from an enclosing item that was explicitly hidden).
     */
    var explicitlyHidden: Boolean = false
        internal set

    /**
     * Indicates whether the associated [SelectableItem] has a doc only annotation.
     *
     * Initialized by [SelectedApiUpdater.updateSelectedApi] called from [updateFromSelectableItem].
     */
    var docOnly: Boolean = false
        internal set

    /**
     * Indicates whether the associated [SelectableItem] is removed (e.g. via a removed annotation,
     * a `@removed` doc tag, or inherited from an enclosing item that was removed).
     *
     * Note: If the item has both a removed annotation and an unfinalized `@FlaggedApi` annotation,
     * this is reset to `false` so the item remains in the core API until the flag is finalized,
     * whereas [hasRemovedAnnotation] remains `true`.
     *
     * Initialized by [SelectedApiUpdater.updateSelectedApi] called from [updateFromSelectableItem].
     */
    var removed: Boolean = false
        internal set

    /**
     * Indicates whether the associated [SelectableItem] has a removed annotation.
     *
     * Unlike [removed], this is only `true` when the item itself has a removed annotation and is
     * not reset when the item also has an unfinalized `@FlaggedApi` annotation.
     *
     * Initialized by [SelectedApiUpdater.updateSelectedApi] called from [updateFromSelectableItem].
     */
    var hasRemovedAnnotation: Boolean = false
        internal set

    /**
     * Indicates whether the associated [SelectableItem] is marked for future removal via a removed
     * annotation gated by an unfinalized (kept) `@FlaggedApi` annotation (or is enclosed within a
     * parent that is [forRemoval]).
     *
     * Unlike [removed] (which is `true` for immediate removals that move the item to
     * `ApiVariantType.REMOVED`), this is `true` when the removal is deferred (`ApiFlagAction.KEEP`)
     * so the item remains in the core API with `@ForRemoval` until its flag is finalized.
     *
     * Initialized by [SelectedApiUpdater.updateSelectedApi] called from [updateFromSelectableItem].
     */
    internal var forRemoval: Boolean = false

    /**
     * Indicates whether the associated [SelectableItem] is being reverted.
     *
     * Initialized by [SelectedApiUpdater.updateSelectedApi] called from [updateFromSelectableItem].
     */
    override var revert: Boolean = false

    /**
     * The [SelectableItem] from the previously released API that matches this item, if this item is
     * being reverted.
     *
     * Initialized by [SelectedApiUpdater.updateSelectedApi] called from [updateFromSelectableItem].
     */
    override var revertItem: SelectableItem? = null

    /**
     * The maximum valid [ApiFlagAction] (by lifecycle permanence: `REVERT < KEEP < FINALIZE`)
     * allowed for `@FlaggedApi` annotations on items enclosed by [item].
     *
     * Only tracked on classes (packages always retain the default [ApiFlagAction.FINALIZE], and
     * class members cannot have enclosed items). Initialized from `parent.maxValidFlagAction` by
     * [SelectedApiUpdater.updateSelectedApi], lowered by [SelectedApiUpdater.updateSelectedApi]
     * when an unreleased class depends on an enclosing class's [newlyAddedTypeParameters] (even if
     * unannotated), and lowered by [SelectedApiUpdater.checkFlaggedApi] if [item] itself is an
     * unreleased class with a `@FlaggedApi` annotation with a less permanent [ApiFlagAction]. This
     * allows enclosed items with `@FlaggedApi` annotations to immediately detect whether any
     * enclosing `@FlaggedApi` is in a conflicting (less permanent) state (`action >
     * parent.maxValidFlagAction`) without walking the ancestor chain.
     *
     * Unlike [flaggedApiAnnotation], this is never cleared once set, so subsequent enclosed items
     * with conflicting `@FlaggedApi` annotations will still detect the conflict even after the
     * ancestor's annotation has been reported.
     */
    var maxValidFlagAction: ApiFlagAction = ApiFlagAction.FINALIZE
        internal set

    /**
     * Newly added [TypeParameterItem]s declared on [item] (when [item] is a previously released
     * class with a non-finalized `@FlaggedApi` annotation or a reverting previously released class)
     * that did not exist on the corresponding class in the previously released API.
     */
    internal var newlyAddedTypeParameters: Set<TypeParameterItem> = emptySet()

    /**
     * The number of type parameters on the previously released class when
     * [newlyAddedTypeParameters] is non-empty or the class's type-parameter arity changed, or `-1`
     * otherwise.
     */
    internal var previousTypeParameterCount: Int = -1

    /**
     * The effective [ApiFlagAction] guarding [newlyAddedTypeParameters] or a type-parameter arity
     * change on [item] (capped to [ApiFlagAction.REVERT] when [item] itself reverts), or
     * [ApiFlagAction.FINALIZE] if none.
     */
    internal var typeParameterFlagAction: ApiFlagAction = ApiFlagAction.FINALIZE

    /**
     * Enclosing [SourceSelectedApi] ancestors whose [newlyAddedTypeParameters] or type-parameter
     * arity change this unreleased class depends on (directly or via an enclosing unreleased
     * class), so enclosed items also report [ModelIssues.INVALID_FLAG_NESTING] on those outer
     * classes.
     */
    internal var dependentTypeParamApis: Set<SourceSelectedApi<*>> = emptySet()

    /**
     * The non-finalized `@FlaggedApi` [AnnotationItem] guarding [item] (directly on [item], or
     * inherited from an enclosing class when [item] is a previously released class with
     * [newlyAddedTypeParameters] or a type-parameter arity change) if [item] is an unreleased class
     * or a previously released class with tracked type-parameter changes and has not yet had
     * [ModelIssues.INVALID_FLAG_NESTING] reported on it, or `null` otherwise.
     *
     * Set by [SelectedApiUpdater.checkFlaggedApi] or
     * [SelectedApiUpdater.recordNewlyAddedTypeParameters] when a non-finalized `@FlaggedApi`
     * annotation (or a reverting class's annotation) applies to such a class, and cleared to `null`
     * by [SelectedApiUpdater.reportConflictingOuterFlags] once [ModelIssues.INVALID_FLAG_NESTING]
     * has been reported on it. Clearing this ensures that an outer `@FlaggedApi` annotation is
     * reported at most once per class, even if it encloses multiple conflicting `@FlaggedApi`
     * annotations.
     */
    var flaggedApiAnnotation: AnnotationItem? = null
        internal set

    override var ignoreOwnFlaggedApi: Boolean = false

    /**
     * Optional [SourceSelectedApi] whose status this adopted via [adoptStatusFrom] (for example, a
     * Kotlin property adopting its exposed `const val` or `@JvmField` backing field's status).
     *
     * Lazy queries delegate to this when non-null so they resolve against the adopted item (such as
     * matching Format 2.0 `field` entries) regardless of evaluation order.
     */
    private var adoptedSelectedApi: SourceSelectedApi<*>? = null

    /** Backing property for [flagState], or `null` if it has not yet been computed. */
    private var _flagState: FlagState? = null

    override val flagState: FlagState
        get() =
            adoptedSelectedApi?.flagState
                ?: _flagState
                ?: computeFlagState(item).also { _flagState = it }

    override fun flagStateForTraversal(traversal: OverrideFlagStateTraversal): FlagState {
        adoptedSelectedApi?.let {
            return it.flagStateForTraversal(traversal)
        }
        return _flagState
            ?: traversal.runSubtree(
                compute = { computeFlagState(item, traversal) },
                onAcyclicResult = { _flagState = it },
            )
    }

    override fun codeReferenceFlagStateForTraversal(
        traversal: OverrideFlagStateTraversal,
    ): FlagState {
        adoptedSelectedApi?.let {
            return it.codeReferenceFlagStateForTraversal(traversal)
        }
        return _codeReferenceFlagState
            ?: traversal.runSubtree(
                compute = { computeCodeReferenceFlagState(item, traversal) },
                onAcyclicResult = { _codeReferenceFlagState = it },
            )
    }

    /** Backing property for [deprecatedFlagState], or `null` if it has not yet been computed. */
    private var _deprecatedFlagState: FlagState? = null

    override val deprecatedFlagState: FlagState
        get() =
            adoptedSelectedApi?.deprecatedFlagState
                ?: _deprecatedFlagState
                ?: computeDeprecatedFlagState(item).also { _deprecatedFlagState = it }

    /** Backing property for [codeReferenceFlagState], or `null` if it has not yet been computed. */
    private var _codeReferenceFlagState: FlagState? = null

    override val codeReferenceFlagState: FlagState
        get() =
            adoptedSelectedApi?.codeReferenceFlagState
                ?: _codeReferenceFlagState
                ?: computeCodeReferenceFlagState(item).also { _codeReferenceFlagState = it }

    /**
     * Backing property for [itemApiVariants] so internal updates and checks during initialization
     * do not trigger lazy child initialization in [PackageSourceSelectedApi] or
     * [ClassSourceSelectedApi].
     */
    internal var rawItemApiVariants = ApiVariantSet.EMPTY

    /**
     * The [ApiVariantSet] for the [item].
     *
     * This is initialized in [initialize] which must have been called and which must initialize
     * this before it is accessed.
     */
    override val itemApiVariants: ApiVariantSet
        get() = rawItemApiVariants

    /**
     * Backing property for [contentApiVariants] so internal updates during initialization do not
     * trigger lazy child initialization in [ClassSourceSelectedApi].
     */
    internal var rawContentApiVariants = ApiVariantSet.EMPTY

    override val contentApiVariants: ApiVariantSet
        get() = rawContentApiVariants

    /**
     * Backing property for [superClassApiVariants] so internal updates and [toString] do not
     * trigger lazy supertype initialization in [ClassSourceSelectedApi].
     */
    internal var rawSuperClassApiVariants = ApiVariantSet.EMPTY

    /**
     * The [ApiVariantSet] that will be inherited by [SelectableItem]s enclosed within [item].
     *
     * This is initialized in [initialize] which must have been called and which must initialize
     * this before it is accessed.
     *
     * This is tracked separately to [itemApiVariants] for a couple of reasons:
     * * Non-recursive show annotations can include an item in a surface without automatically
     *   including enclosed items.
     * * [itemApiVariants] can be modified by enclosed items, e.g. a package's [itemApiVariants] is
     *   the aggregate of all its classes.
     */
    var inheritableApiVariants = ApiVariantSet.EMPTY

    /** Checks to see if the associated [SelectableItem] contains any removed annotations. */
    override fun hasRemovedAnnotation() = hasRemovedAnnotation

    /** Cached result of [wasPreviouslyReleased], or `null` if it has not yet been computed. */
    private var wasPreviouslyReleased: Boolean? = null

    /** Cached result of [wasPreviouslyDeprecated] (valid once [wasPreviouslyReleased] != null). */
    private var wasPreviouslyDeprecated: Boolean = false

    /** Cached result of [hasRevertItem], or `null` if it has not yet been computed. */
    private var hasRevertItem: Boolean? = null

    override fun wasPreviouslyReleased(): Boolean =
        adoptedSelectedApi?.wasPreviouslyReleased()
            ?: wasPreviouslyReleased
            ?: computePreviousReleaseState()

    override fun wasPreviouslyDeprecated(): Boolean {
        adoptedSelectedApi?.let {
            return it.wasPreviouslyDeprecated()
        }
        if (wasPreviouslyReleased == null) {
            computePreviousReleaseState()
        }
        return wasPreviouslyDeprecated
    }

    override fun hasRevertItem(): Boolean =
        adoptedSelectedApi?.hasRevertItem()
            ?: hasRevertItem
            ?: (revertItem != null || selectedApiUpdater.hasRevertItem(item)).also {
                hasRevertItem = it
            }

    /**
     * Look up [item] once in `previouslyReleasedCodebase` and cache both [wasPreviouslyReleased]
     * and [wasPreviouslyDeprecated].
     */
    private fun computePreviousReleaseState(): Boolean {
        val previousItem = selectedApiUpdater.findPreviouslyReleasedItem(item)
        val released = previousItem != null
        wasPreviouslyReleased = released
        wasPreviouslyDeprecated = previousItem?.effectivelyDeprecated == true
        return released
    }

    override fun isPreviouslyReleasedForRemoval(item: SelectableItem): Boolean =
        (forRemoval || parent.forRemoval) &&
            selectedApiUpdater.isPreviouslyReleasedForRemoval(item, this)

    final override fun initialize() {
        // Initialize the parent first.
        parent =
            item.parent.let { parentItem ->
                if (parentItem == null) {
                    // Initialize inheritableApiVariants for the root package to the default variant
                    // set so that any unannotated items will inherit the correct surfaces. This is
                    // done here as otherwise this will be accessed in [updateFromSelectableItem]
                    // before it is initialized.
                    inheritableApiVariants = selectedApiUpdater.defaultVariantSet
                    accessible = true
                    // Use this as its own parent to avoid having to make parent nullable.
                    this
                } else {
                    parentItem.selectedApi as? SourceSelectedApi<*>
                        // This error should never happen as all items in a codebase use the same
                        // SelectedApi factory.
                        ?: error("Incompatible selectable items for $item and $parentItem")
                }
            }

        // Perform any item specific initialization.
        itemSpecificInitialization()

        // Update deprecated status from Javadoc for items that are part of the API surface and are
        // emitted. Since Javadoc parsing is expensive, defer checking and updating the deprecation
        // status until an item is determined to be part of an API surface, and only for emitted
        // items (avoiding Javadoc parsing for non-emitted items like classpath dependencies or
        // skipped packages).
        if (item.emit && rawItemApiVariants.isNotEmpty()) {
            item.updateDeprecatedFromJavadocIfNeeded()
        }

        // Perform any item-specific post-initialization that depends on finalized item state
        // (including Javadoc-derived deprecation).
        postItemSpecificInitialization()
    }

    /**
     * Updates the deprecated status of this item from Javadoc if needed.
     *
     * In Java, an item can be deprecated using the `@deprecated` Javadoc tag or the `@Deprecated`
     * annotation. This method checks the Javadoc documentation for a `@deprecated` tag and, if
     * found, marks the item as deprecated in its modifiers.
     *
     * This check is deferred from initialization to avoid the overhead of parsing documentation for
     * every item when constructing the codebase model.
     */
    private fun SelectableItem.updateDeprecatedFromJavadocIfNeeded() {
        // Only Java items can get deprecated status from javadoc.
        if (sourceLanguage != SourceLanguage.JAVA) return

        // If the item is already deprecated then no point in checking javadoc, at least not here.
        if (modifiers.isDeprecated) return

        // Check if the documentation marks the item as deprecated (only traditional `/** ... */`
        // Javadoc `@deprecated` tags mark an item as deprecated; JEP 467 `///` Markdown comments
        // require `@Deprecated`, matching `javac` 23+).
        if (documentation?.isDeprecated != true) return

        // The item is deprecated.
        mutateModifiers { setDeprecated(true) }
    }

    /** Update this from information in [item]. */
    fun updateFromSelectableItem() {
        selectedApiUpdater.updateSelectedApi(this, parent)
    }

    /** Adopt the status from [other]. */
    fun adoptStatusFrom(other: SourceSelectedApi<*>) {
        rawItemApiVariants = other.rawItemApiVariants
        inheritableApiVariants = other.inheritableApiVariants
        docOnly = other.docOnly
        removed = other.removed
        hasRemovedAnnotation = other.hasRemovedAnnotation
        ignoreOwnFlaggedApi = other.ignoreOwnFlaggedApi
        forRemoval = other.forRemoval
        revert = other.revert
        revertItem = other.revertItem
        explicitlyHidden = other.explicitlyHidden
        adoptedSelectedApi = other.adoptedSelectedApi ?: other
    }

    override fun addItemApiVariant(value: ApiVariant) {
        error("Cannot update itemApiVariants in $this")
    }

    override fun snapshot(original: SelectedApi) {
        error("Cannot populate $this in a snapshot")
    }

    /**
     * Perform any item specific initialization.
     *
     * This is called after [parent] has been initialized, and it is the responsibility of this to
     * call [updateFromSelectableItem] to update the state before accessing the
     * [SelectableItem.selectedApi] of any enclosed items.
     */
    abstract fun itemSpecificInitialization()

    /**
     * Perform any item specific post-initialization after [itemSpecificInitialization] and
     * Javadoc-derived deprecation updates have completed.
     */
    open fun postItemSpecificInitialization() {}

    /** Propagate the [childVariants] to this parent item. */
    abstract fun propagateFromChild(childVariants: ApiVariantSet)

    /**
     * Returns whether the children of this [SourceSelectedApi] are completely hidden, i.e. in all
     * API surfaces.
     *
     * If it returns `true` then all the children of the [item] will be marked as hidden in all API
     * surfaces.
     */
    abstract fun areChildrenCompletelyHidden(): Boolean

    override fun toString() = buildString {
        append("SourceSelectedApi(")

        append("item=")
        append(item)
        append(", accessible=")
        append(accessible)
        append(", itemApiVariants=")
        append(rawItemApiVariants.formatFor(selectedApiUpdater.apiSurfaces))
        append(", inheritableApiVariants=")
        append(inheritableApiVariants.formatFor(selectedApiUpdater.apiSurfaces))
        append(", contentApiVariants=")
        append(rawContentApiVariants.formatFor(selectedApiUpdater.apiSurfaces))
        if (rawSuperClassApiVariants.isNotEmpty()) {
            append(", superClassApiVariants=")
            append(rawSuperClassApiVariants.formatFor(selectedApiUpdater.apiSurfaces))
        }
        if (elidableApiVariants.isNotEmpty()) {
            append(", elidableApiVariants=")
            append(elidableApiVariants.formatFor(selectedApiUpdater.apiSurfaces))
        }
        append(", revert=")
        append(revert)
        append(", revertItem=")
        append(revertItem)
        append(")")
    }
}
