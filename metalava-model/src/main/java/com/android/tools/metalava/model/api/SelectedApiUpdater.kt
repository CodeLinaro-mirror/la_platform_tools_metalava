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
import com.android.tools.metalava.model.ClassItem
import com.android.tools.metalava.model.ClassOrigin
import com.android.tools.metalava.model.ClassTypeItem
import com.android.tools.metalava.model.Codebase
import com.android.tools.metalava.model.MethodItem
import com.android.tools.metalava.model.PropertyItem
import com.android.tools.metalava.model.SelectableItem
import com.android.tools.metalava.model.api.SurfaceSelectionRule.Effect
import com.android.tools.metalava.model.api.flags.ApiFlag
import com.android.tools.metalava.model.api.flags.ApiFlagAction
import com.android.tools.metalava.model.api.surface.ApiSurfaces
import com.android.tools.metalava.model.api.surface.ApiVariant
import com.android.tools.metalava.model.api.surface.ApiVariantSet
import com.android.tools.metalava.model.api.surface.ApiVariantType
import com.android.tools.metalava.model.findAnnotation
import com.android.tools.metalava.reporter.Issues
import com.android.tools.metalava.reporter.Reporter

/** Provides support for updating [SourceSelectedApi] instances. */
class SelectedApiUpdater(
    private val reporter: Reporter,
    apiSurfaceSelector: ApiSurfaceSelector,
    previouslyReleasedCodebaseProvider: () -> Codebase?,
) {
    /** The [ApiSurfaces] with which this will associate [SelectableItem]s */
    internal val apiSurfaces = apiSurfaceSelector.apiSurfaces

    /** Whether to include additional overrides when matching method signatures. */
    internal val addAdditionalOverrides = apiSurfaceSelector.addAdditionalOverrides

    /**
     * The default set of variants that are used on unannotated items.
     *
     * If unannotated items are not included in any surface then it is empty, otherwise it is the
     * default variants for the unannotated surface.
     */
    internal val defaultVariantSet =
        apiSurfaceSelector.unannotatedApiSurface?.defaultVariantSet ?: ApiVariantSet.EMPTY

    /**
     * The default set of variants that are used on unannotated classpath items.
     *
     * Compiled `.class` files on the classpath (such as `java.lang.String`) typically do not carry
     * show annotations because show annotations often have `@Retention(RetentionPolicy.SOURCE)` or
     * come from the JDK or prebuilt SDK stub jars. Even when [defaultVariantSet] is empty (e.g.
     * when `--show-single-annotation` is used and `unannotatedApiSurface` is `null`), unannotated
     * classpath items belong to the base API surface (`apiSurfaces.all.first()`).
     */
    internal val classPathDefaultVariantSet =
        apiSurfaceSelector.unannotatedApiSurface?.defaultVariantSet
            ?: apiSurfaces.all.first().defaultVariantSet

    /** Only check for hidden show annotations if it is not suppressed. */
    private val checkHiddenShowAnnotations = !reporter.isSuppressed(Issues.HIDDEN_SHOW_ANNOTATION)

    /** Check whether this [SelectableItem] has an `@hide` doc tag. */
    private val SelectableItem.hasHideDocTag: Boolean
        get() = documentation?.isHidden == true

    /** Check whether this [SelectableItem] has an `@removed` doc tag. */
    private val SelectableItem.hasRemovedDocTag: Boolean
        get() = documentation?.isRemoved == true

    private val previouslyReleasedCodebase by
        lazy(LazyThreadSafetyMode.NONE) { previouslyReleasedCodebaseProvider() }

    /**
     * Find the item to which [item] will be reverted.
     *
     * Searches the previously released API (if available).
     */
    private fun findRevertItem(item: SelectableItem) =
        findRevertItem(reporter, previouslyReleasedCodebase, item)

    /** Mark [selectedApi] as being hidden. */
    internal fun markAsHidden(selectedApi: SourceSelectedApi<*>, revert: Boolean) {
        selectedApi.revert = revert
        selectedApi.revertItem = null

        // Clear any `@removed` flag recorded earlier in `updateSelectedApi` before hiding.
        selectedApi.removed = false

        // A hidden item does not belong to any API surfaces.
        selectedApi.rawItemApiVariants = ApiVariantSet.EMPTY
        selectedApi.inheritableApiVariants = ApiVariantSet.EMPTY
    }

    /** Mark this [SourceSelectedApi] as being hidden. */
    private fun SourceSelectedApi<*>.markAsHidden(revert: Boolean) =
        this@SelectedApiUpdater.markAsHidden(this, revert)

    /**
     * Update [selectedApi] with information about [ApiVariant]s to which the
     * [SourceSelectedApi.item] belongs.
     *
     * [SourceSelectedApi.initialize] always initializes [parent] before calling [updateSelectedApi]
     * on a child, so properties set on [parent] here (such as [SourceSelectedApi.accessible],
     * [SourceSelectedApi.explicitlyHidden], [SourceSelectedApi.removed],
     * [SourceSelectedApi.forRemoval], and [SourceSelectedApi.docOnly]) are guaranteed to be up to
     * date when updating enclosed items.
     */
    internal fun updateSelectedApi(
        selectedApi: SourceSelectedApi<*>,
        parent: SourceSelectedApi<*>,
    ) {
        // Get the item that owns selectedApi.
        val item = selectedApi.item

        // An item inside an inaccessible enclosing item (or an item without API visibility)
        // is inaccessible and cannot be selected as part of an API surface. An internal item is
        // only accessible if it is annotated with @PublishedApi and that is a show annotation.
        val accessible = parent.accessible && item.modifiers.hasApiVisibility()
        if (!accessible) {
            selectedApi.markAsHidden(revert = false)
            return
        }

        if (item.isAidlClassThatShouldBeHidden()) {
            selectedApi.markAsHidden(revert = false)
            return
        }

        // Mark selectedApi as accessible so that enclosed items can inherit accessibility from it.
        selectedApi.accessible = true

        // Only track maxValidFlagAction on classes as only classes can enclose other items with
        // @FlaggedApi annotations.
        if (item is ClassItem) {
            selectedApi.maxValidFlagAction = parent.maxValidFlagAction
        }

        val enclosingApiVariants = parent.inheritableApiVariants

        // Keep track of the ApiVariants to which the context item belong. Is `null` to avoid
        // creating a MutableApiVariantSet when most items are unannotated.
        var itemApiVariants = ApiVariantSet.EMPTY

        // Keep track of the ApiVariants which the context item's enclosed items will inherit.
        var inheritableApiVariants = ApiVariantSet.EMPTY

        // Indicates whether a hide annotation has been seen. Hide annotations are superseded by
        // show annotations so any processing of a hide annotation is deferred until after all
        // annotations have been checked. Hide annotations are always recursive so this just tracks
        // whether one has been seen.
        var hide = false

        // Indicates whether a removed annotation has been seen.
        var removed = false

        // Indicates whether a removed annotation gated by a kept (unfinalized) @FlaggedApi
        // annotation has been seen.
        var forRemoval = false

        var revert = false

        // Any @FlaggedApi annotation found on the item. Checking is deferred until after
        // determining whether the item is explicitly hidden.
        var flaggedApiAnnotation: AnnotationItem? = null

        // Iterate over the annotations, checking to see if any match the surface rules.
        val annotations = item.modifiers.annotations()
        for (annotationItem in annotations) {
            // Ignore any annotation that does not match.
            annotationItem.surfaceData?.let { surfaceData ->
                when (surfaceData.effect) {
                    Effect.SHOW -> {
                        val resultSurface = surfaceData.surface ?: return@let

                        // It is a show annotation so add the context surfaces variants.
                        val resultVariants = resultSurface.defaultVariantSet

                        // Add the surface variants to the variants for the context item.
                        itemApiVariants += resultVariants

                        // If the rule is recursive then add the surface variants to those that are
                        // inherited by enclosed items.
                        if (surfaceData.recursive) {
                            inheritableApiVariants += resultVariants
                        }
                    }
                    Effect.HIDE -> {
                        // A hide annotation was seen.
                        hide = true
                    }
                    Effect.DOC_ONLY -> {
                        // Only track doc only on classes.
                        if (item is ClassItem) {
                            selectedApi.docOnly = true
                        }
                    }
                    Effect.REMOVED -> {
                        // Record that the item itself has a removed annotation on selectedApi in
                        // addition to setting `removed = true`, as `removed` may be reset to
                        // `false` below if the removal is gated by an unfinalized @FlaggedApi
                        // annotation.
                        selectedApi.hasRemovedAnnotation = true
                        removed = true
                    }
                }
            }
                ?: annotationItem.apiFlag?.let { apiFlag ->
                    // Save the @FlaggedApi annotation to check after verifying that the item is not
                    // explicitly hidden.
                    flaggedApiAnnotation = annotationItem
                    if (apiFlag.revert) {
                        revert = true
                    }
                }
        }

        // An item is explicitly hidden if no show rules matched and it has a hide annotation, a
        // @hide doc tag, or its parent was explicitly hidden. Save this on selectedApi before
        // returning early in parent.areChildrenCompletelyHidden() so nested classes propagate
        // their explicitlyHidden state to their own children.
        val explicitlyHidden =
            itemApiVariants.isEmpty() && (hide || item.hasHideDocTag || parent.explicitlyHidden)
        selectedApi.explicitlyHidden = explicitlyHidden

        // If the parent needs to hide its children then mark this child as hidden and return
        // immediately.
        if (parent.areChildrenCompletelyHidden()) {
            // Check if this item has a show annotation while the parent was explicitly hidden,
            // reporting SHOWING_MEMBER_IN_HIDDEN_CLASS if so.
            if (itemApiVariants.isNotEmpty()) {
                checkParentIsVisible(item, parent)
            }

            // If this item is not explicitly hidden (i.e. its parent was hidden because it was
            // reverted and not in the previously released API), still check its @FlaggedApi
            // annotation for invalid flag nesting against the reverted parent. Because the
            // enclosing class is completely hidden from the API, this item cannot be in the
            // previously released API either.
            if (!explicitlyHidden && flaggedApiAnnotation != null) {
                checkFlaggedApi(
                    selectedApi,
                    parent,
                    flaggedApiAnnotation,
                    mayBeInPreviouslyReleasedApi = false,
                )
            }

            selectedApi.markAsHidden(revert = false)
            return
        }

        // If any annotations matched then check for an overlap.
        if (itemApiVariants.isNotEmpty()) {
            val narrowestSurface = itemApiVariants.narrowestSurfaceFor(apiSurfaces)
            if (
                narrowestSurface != null &&
                    narrowestSurface !== itemApiVariants.widestSurfaceFor(apiSurfaces)
            ) {
                reportOverlappingSurfaces(item)

                // If an item is in multiple surfaces then restrict it to the narrowest surface as
                // that will also make it available in any extending surfaces.
                itemApiVariants = itemApiVariants.intersectionWith(narrowestSurface.variantSet)
                if (inheritableApiVariants.isNotEmpty()) {
                    inheritableApiVariants =
                        inheritableApiVariants.intersectionWith(narrowestSurface.variantSet)
                }
            }

            // Ensure that an item with show annotations is not explicitly marked with @hide.
            if (checkHiddenShowAnnotations) {
                checkEnsureShowAnnotationsAreNotExplicitlyHidden(item)
            }
        }

        // Check to see if any show rules matched; if they had then they would have set
        // itemApiVariants to non-null.
        if (itemApiVariants.isEmpty()) {
            // No show rules matched. If the context item was explicitly hidden then mark it as
            // hidden and return immediately.
            if (explicitlyHidden) {
                selectedApi.markAsHidden(revert = false)

                // Return immediately to avoid falling through.
                return
            }

            // The context item did not specify the API surfaces to which it belongs so use the
            // enclosing item's API variants for the context item and its enclosed items. If the
            // enclosing item has no inheritable API variants (because unannotated items are not
            // included in any surface by default) and the item is an unannotated top-level class
            // from the classpath, fall back to classPathDefaultVariantSet so that it and its
            // unannotated members are included in the base API surface.
            val fallbackVariants =
                if (enclosingApiVariants.isNotEmpty()) {
                    enclosingApiVariants
                } else if (
                    item is ClassItem &&
                        item.containingClass() == null &&
                        item.origin == ClassOrigin.CLASS_PATH
                ) {
                    classPathDefaultVariantSet
                } else {
                    ApiVariantSet.EMPTY
                }
            itemApiVariants = fallbackVariants
            inheritableApiVariants = fallbackVariants
        }

        // If the item has a removed annotation (e.g. @RemovedFromApi) and a @FlaggedApi
        // annotation, only remove the item if the flag has been finalized. Otherwise (when no
        // api flags are provided, or the flag is kept or reverted), keep the item in the API.
        if (removed && flaggedApiAnnotation != null) {
            val action = flaggedApiAnnotation.apiFlag!!.action
            if (action != ApiFlagAction.FINALIZE) {
                removed = false
                revert = false
                if (action == ApiFlagAction.KEEP) {
                    forRemoval = true
                }
            }
            flaggedApiAnnotation = null
        }

        // Whether this item is effectively removed (via a finalized `@RemovedFromApi` annotation,
        // an enclosing removed parent, or a Javadoc `@removed` tag).
        val effectivelyRemoved = removed || parent.removed || item.hasRemovedDocTag

        // Whether this item is a previously released API scheduled for removal via an unfinalized
        // `KEEP` `@RemovedFromApi @FlaggedApi` (directly or via its parent). Such items must not
        // inherit enclosing-class or super-method reversion, which would revert them to their
        // previously released item and silently drop `@ForRemoval @FlaggedApi`. Unreleased
        // `forRemoval` items still inherit reversion so they remain hidden when their enclosing
        // class reverts.
        val previouslyReleasedForRemoval =
            (forRemoval || parent.forRemoval) && isPreviouslyReleasedForRemoval(item, selectedApi)

        // Check whether the item is marked for revert only after verifying that it is not
        // explicitly hidden from the target API surface, not effectively removed, and not a
        // previously released item scheduled for removal (while unfinalized `@RemovedFromApi` items
        // that were never previously released continue to inherit enclosing-class reversion).
        if (!revert && !effectivelyRemoved && !previouslyReleasedForRemoval) {
            if (
                flaggedApiAnnotation == null && item.containingClass()?.isMarkedForRevert() == true
            ) {
                revert = true
            } else if (item is MethodItem) {
                // If any of a method's effective super methods are part of an unstable API that
                // needs to be reverted then treat the method as if it is too.
                revert =
                    item.effectiveSuperMethods().any { methodItem ->
                        methodItem.isMarkedForRevert()
                    }
            }
        }

        var revertedItem: SelectableItem? = null
        if (revert) {
            if (previouslyReleasedCodebase != null) {
                // Even when `revertedItem == null` (e.g. a pulled-up method or field hidden by
                // revert on a supertype), mark `containsRevertedItem` so snapshots restore any
                // previously released members that subclasses had inherited from it.
                item.codebase.markContainsRevertedItem()
            }
            revertedItem = findRevertItem(item)
            if (revertedItem == null) {
                // The item is being completely hidden by revert rather than reverting to a
                // previously released item, so check its @FlaggedApi annotation and record its
                // reverted state for enclosed items. findRevertItem(item) has already checked
                // previouslyReleasedCodebase and returned null.
                if (flaggedApiAnnotation != null) {
                    checkFlaggedApi(
                        selectedApi,
                        parent,
                        flaggedApiAnnotation,
                        mayBeInPreviouslyReleasedApi = false,
                    )
                }

                // If the item was hidden then neither the context item nor its enclosed items
                // belong to any api variants.
                selectedApi.markAsHidden(revert = true)
                return
            }
        } else if (flaggedApiAnnotation != null) {
            // The item is neither explicitly hidden nor being reverted, so check its @FlaggedApi
            // annotation. Unlike the reverted path above, previouslyReleasedCodebase has not yet
            // been queried for this item.
            checkFlaggedApi(
                selectedApi,
                parent,
                flaggedApiAnnotation,
                mayBeInPreviouslyReleasedApi = true,
            )
        }

        // A file facade class does not belong to any API surfaces directly. Instead, it is only
        // included in surfaces to which its members belong.
        if (item is ClassItem && item.isFileFacade) {
            itemApiVariants = ApiVariantSet.EMPTY
        }

        // Get the API surface to which the item belongs.
        val surface = itemApiVariants.narrowestSurfaceFor(apiSurfaces)
        if (surface != null) {
            // Verify that the item is in only a single surface. That should be guaranteed by the
            // code above that handles overlapping surfaces. However, it is possible that some
            // problems with the enclosing API variants may break that guarantee so verify it here
            require(surface === itemApiVariants.widestSurfaceFor(apiSurfaces)) {
                "$item must not contain multiple surfaces - ${itemApiVariants.formatFor(apiSurfaces)}"
            }

            // If this item has a removed annotation, is enclosed within a removed parent, or has a
            // doc tag of @removed (and is not reverting to a previously released item) then make
            // it removed; otherwise if it has a kept @FlaggedApi removal or is enclosed within a
            // forRemoval parent (and is not reverting to a previously released item) then mark it
            // as forRemoval.
            if (revertedItem == null && effectivelyRemoved) {
                selectedApi.removed = true
            } else if (revertedItem == null && (forRemoval || parent.forRemoval)) {
                selectedApi.forRemoval = true
            }

            // If this item is not already doc-only but is enclosed within a doc-only parent then
            // make it doc-only.
            if (!selectedApi.docOnly && parent.docOnly) {
                selectedApi.docOnly = true
            }

            // If the item is removed or doc-only then update its api variants. The removed state is
            // checked first because removed takes priority over doc-only, i.e. a removed item in a
            // doc-only class will not be documented because it has been removed.
            if (selectedApi.removed) {
                // The item is marked as removed, or a member of a removed class so set the API
                // variants to only contain the removed variant in the target surface.
                val variant = surface.variantFor(ApiVariantType.REMOVED)
                itemApiVariants = apiSurfaces.createVariantSet(variant)
            } else if (selectedApi.docOnly) {
                // The item is marked as doc-only, or a member of a doc-only class so set the API
                // variants to only contain the doc-only variant in the target surface.
                val variant = surface.variantFor(ApiVariantType.DOC_ONLY)
                itemApiVariants = apiSurfaces.createVariantSet(variant)
            }
        }

        // Store the revert state in selectedApi.
        selectedApi.revert = revert
        selectedApi.revertItem = revertedItem

        // If the item was reverted to a previously released item, adopt the API variants from the
        // previously released item rather than the variants computed from this item's annotations.
        val revertedApiVariants = revertedItem?.selectedApi?.itemApiVariants
        val actualItemApiVariants = revertedApiVariants ?: itemApiVariants
        val actualInheritableApiVariants = revertedApiVariants ?: inheritableApiVariants

        // Store the variant sets in selectedApi.
        selectedApi.rawItemApiVariants = actualItemApiVariants
        selectedApi.inheritableApiVariants = actualInheritableApiVariants
    }

    /**
     * Called when [item] is annotated with multiple show annotations for at least two separate API
     * surfaces.
     *
     * Analyzes the annotations and reports issues instructing which of the annotations should be
     * removed.
     */
    private fun reportOverlappingSurfaces(item: SelectableItem) {
        val annotations = item.modifiers.annotations()

        // Map from matched surface to matched annotations.
        val surfaceToAnnotations =
            annotations
                .mapNotNull { annotationItem ->
                    annotationItem.surfaceData?.showSurface?.let { surface ->
                        surface to annotationItem
                    }
                }
                .groupBy({ it.first }) { it.second }

        // Consistency check to ensure that the caller has detected overlaps correctly.
        if (surfaceToAnnotations.size < 2) {
            error("expected $item to have at least two surfaces")
        }

        // Find the narrowest surface in all the annotations.
        val narrowestSurface = surfaceToAnnotations.keys.min()

        // Get the associated annotation. There must be at least one otherwise there would be no
        // entry in surfaceToAnnotations.
        val narrowestAnnotation = surfaceToAnnotations[narrowestSurface]!!.first()

        // Iterate over all the surface/annotations reporting issues on all but the narrowest
        // surface.
        for ((surface, annotations) in surfaceToAnnotations) {
            // Ignore the narrowest surface.
            if (surface === narrowestSurface) continue

            // Iterate over all the annotations that are for wider surfaces, instructing to remove
            // the annotation.
            for (annotationItem in annotations) {
                reporter.report(
                    Issues.OVERLAPPING_API_SURFACES,
                    item,
                    "Remove $annotationItem from ${item.describe()} as it is superseded by $narrowestAnnotation",
                    annotationItem.fileLocation,
                )
            }
        }
    }

    /**
     * Check to make sure that [item] does not have show annotations without being explicitly
     * hidden.
     */
    private fun checkEnsureShowAnnotationsAreNotExplicitlyHidden(item: SelectableItem) {
        if (
            // Only check for @hide doc tag. Testing for annotations would complicate this
            // because it would be necessary to differentiate between an annotation that hides
            // items from all API surfaces and one that is hiding items that are part of a
            // different API surface.
            //
            // We check the block tag physically (using `hasBlockTagOfType("hide")`) instead of
            // calling `isHidden` because when API surfaces are configured in a config file,
            // `isHidden` returns false for `@hide` Javadoc tags. However, we still want to
            // flag this warning if the developer explicitly included a `@hide` tag.
            item.documentation?.hasBlockTagOfType("hide") == true
        ) {
            item.modifiers
                .annotations()
                // Find the first show annotation.
                .firstOrNull(AnnotationItem::isShowAnnotation)
                ?.let { annotation ->
                    val annotationName = annotation.qualifiedName
                    reporter.report(
                        Issues.HIDDEN_SHOW_ANNOTATION,
                        item,
                        "@$annotationName APIs must not be marked @hide: ${item.describe()}"
                    )
                }
        }
    }

    /**
     * Checks that the parents of a visible [SelectableItem], i.e. one whose parent is a class, are
     * themselves visible and not explicitly hidden.
     */
    private fun checkParentIsVisible(item: SelectableItem, parent: SourceSelectedApi<*>) {
        // Temporarily ignore PropertyItems to match previous behavior.
        if (item is PropertyItem) return

        val parentClass = item.containingClass() ?: return

        // If the parent is not explicitly hidden then everything is fine.
        if (!parent.explicitlyHidden) {
            return
        }

        // Otherwise, find a show annotation to blame it on and report the issue.
        item.modifiers
            .findAnnotation { annotationItem ->
                val showSurface =
                    annotationItem.surfaceData?.showSurface ?: return@findAnnotation false
                showSurface in apiSurfaces.all
            }
            ?.let { violatingAnnotation ->
                reporter.report(
                    Issues.SHOWING_MEMBER_IN_HIDDEN_CLASS,
                    item,
                    "Attempting to unhide ${item.describe()}, but surrounding ${parentClass.describe()} is " +
                        "hidden and should also be annotated with $violatingAnnotation"
                )
            }
    }

    /**
     * Checks whether [item] corresponds to a previously released API item for scheduled-removal
     * (`forRemoval`) revert suppression.
     *
     * Uses [SelectedApi.hasRevertItem] so elided previously released overrides (whose revert item
     * is synthesized from an ancestor method) are recognized alongside directly emitted items, and
     * falls back to the exposed `backingField` or `getter` for Kotlin [PropertyItem]s against
     * Format 2.0 previously released signature files that do not emit `property` declarations.
     */
    internal fun isPreviouslyReleasedForRemoval(
        item: SelectableItem,
        selectedApi: SourceSelectedApi<*>,
    ): Boolean {
        if (selectedApi.hasRevertItem()) return true
        if (item is PropertyItem) {
            val backingField = item.backingField
            if (
                backingField != null &&
                    backingField.modifiers.hasApiVisibility() &&
                    backingField.selectedApi.wasPreviouslyReleased()
            ) {
                return true
            }
            val getter = item.getter
            if (getter != null && getter.selectedApi.hasRevertItem()) {
                return true
            }
        }
        return false
    }

    /**
     * Check `@FlaggedApi` [annotation] on [selectedApi]'s item for invalid flag nesting.
     *
     * If [selectedApi]'s item is a [ClassItem], [annotation]'s flag has an [ApiFlagAction] other
     * than [ApiFlagAction.FINALIZE], and the class was not in the previously released API, lowers
     * [SourceSelectedApi.maxValidFlagAction] on [selectedApi] if necessary and saves [annotation]
     * in [SourceSelectedApi.flaggedApiAnnotation] so it can be reported if an enclosed item has a
     * conflicting (more permanent) `@FlaggedApi`.
     *
     * If [annotation]'s [ApiFlagAction] is more permanent than `parent.maxValidFlagAction`, reports
     * [Issues.INVALID_FLAG_NESTING] on any unreported enclosing conflicting `@FlaggedApi`
     * annotations as well as on [annotation].
     *
     * @param mayBeInPreviouslyReleasedApi `true` if the item has not yet been checked against
     *   [previouslyReleasedCodebase] and might exist in the previously released API, or `false` if
     *   the caller has already determined that the item is not in the previously released API (e.g.
     *   because [findRevertItem] returned `null` or its enclosing class is completely hidden).
     */
    private fun checkFlaggedApi(
        selectedApi: SourceSelectedApi<*>,
        parent: SourceSelectedApi<*>,
        annotation: AnnotationItem,
        mayBeInPreviouslyReleasedApi: Boolean,
    ) {
        // Ignore PropertyItems as their annotations are duplicated from their accessors/backing
        // fields.
        val item = selectedApi.item
        if (item is PropertyItem) return

        val apiFlag = annotation.apiFlag!!
        if (apiFlag === ApiFlag.KEEP_ALL) return
        val action = apiFlag.action
        // Only record a non-finalized @FlaggedApi on a class as restricting enclosed items if the
        // class does not already exist in the previously released API. Only ClassItems can enclose
        // other items with @FlaggedApi annotations, and if the class was already released, it will
        // remain in the API even if the flag is later reverted, so enclosed items can safely be
        // finalized. Avoid querying previouslyReleasedCodebase if the caller already knows the item
        // is not in the previously released API.
        if (
            item is ClassItem &&
                action != ApiFlagAction.FINALIZE &&
                (!mayBeInPreviouslyReleasedApi || !selectedApi.wasPreviouslyReleased())
        ) {
            if (action < selectedApi.maxValidFlagAction) {
                selectedApi.maxValidFlagAction = action
            }
            selectedApi.flaggedApiAnnotation = annotation
        }

        // If this flag's action does not exceed the maximum valid action allowed by enclosing items
        // then the nesting is valid.
        if (action <= parent.maxValidFlagAction) return

        // Ensure all enclosing @FlaggedApi annotations in a conflicting state have been reported.
        parent.reportConflictingOuterFlags(action)

        reporter.report(
            Issues.INVALID_FLAG_NESTING,
            item,
            "@FlaggedApi flag ${apiFlag.qualifiedName} is ${action.stateDescription} but is contained by a flag in a conflicting state",
            annotation.fileLocation,
        )
    }

    /**
     * Report [Issues.INVALID_FLAG_NESTING] on this [SourceSelectedApi] and any enclosing ancestors
     * whose `@FlaggedApi` annotation has a less permanent action than [nestedAction], if not
     * already reported.
     */
    private fun SourceSelectedApi<*>.reportConflictingOuterFlags(nestedAction: ApiFlagAction) {
        // Report outer conflicting ancestors first so errors are reported in outer-to-inner order.
        if (parent.maxValidFlagAction < nestedAction) {
            parent.reportConflictingOuterFlags(nestedAction)
        }

        val annotation = flaggedApiAnnotation ?: return
        val apiFlag = annotation.apiFlag!!
        if (apiFlag.action < nestedAction) {
            flaggedApiAnnotation = null
            reporter.report(
                Issues.INVALID_FLAG_NESTING,
                item,
                "@FlaggedApi flag ${apiFlag.qualifiedName} is ${apiFlag.action.stateDescription} but contains flags in a conflicting state",
                annotation.fileLocation,
            )
        }
    }

    /** Check if this [SelectableItem] is marked to be reverted. */
    private fun SelectableItem.isMarkedForRevert(): Boolean {
        val sourceSelectedApi = selectedApi as SourceSelectedApi<*>
        return sourceSelectedApi.revert
    }

    /** Find the corresponding [SelectableItem] in [previouslyReleasedCodebase], if any. */
    internal fun findPreviouslyReleasedItem(item: SelectableItem): SelectableItem? {
        return previouslyReleasedCodebase?.let { item.findCorrespondingItemIn(it) }
    }

    /**
     * Check whether [item] has a revert target in [previouslyReleasedCodebase] (either declared
     * directly or inherited from a previously released ancestor), without reporting
     * [Issues.NO_PREVIOUSLY_RELEASED_API] when no previously released API was provided.
     */
    internal fun hasRevertItem(item: SelectableItem): Boolean =
        previouslyReleasedCodebase?.let { findRevertItemInCodebase(it, item) != null } == true

    companion object {
        /**
         * Find the item to which [item] will be reverted.
         *
         * Searches the previously released API (if available).
         */
        fun findRevertItem(
            reporter: Reporter,
            previouslyReleasedCodebase: Codebase?,
            item: SelectableItem,
        ): SelectableItem? =
            previouslyReleasedCodebase.let { codebase ->
                if (codebase == null) {
                    reporter.report(
                        Issues.NO_PREVIOUSLY_RELEASED_API,
                        item,
                        "Cannot revert $item (or any other API item) as no previously released API has been provided"
                    )
                    null
                } else {
                    findRevertItemInCodebase(codebase, item)
                }
            }

        /**
         * Find or synthesize the item in [codebase] (`previouslyReleasedCodebase`) to which [item]
         * should revert.
         */
        private fun findRevertItemInCodebase(
            codebase: Codebase,
            item: SelectableItem,
        ): SelectableItem? {
            if (item !is MethodItem) {
                return item.findCorrespondingItemIn(codebase)
            }

            val correspondingClass =
                item.containingClass().findCorrespondingItemIn(codebase) ?: return null

            // Prefer a method declared directly on the corresponding class in the previously
            // released API.
            correspondingClass.findMethod(item)?.let {
                return it
            }

            // Static and private methods do not override ancestor methods, so if no direct match
            // exists on the corresponding class there is no ancestor method to revert to.
            if (item.modifiers.isStatic() || item.modifiers.isPrivate()) {
                return null
            }

            // A method that overrides an existing method in the API should not be hidden when
            // reverted if an overridden ancestor method has the same erased JVM signature;
            // otherwise hiding a specialized generic override (which requires a bridge method in
            // bytecode) leaves the inherited generic method intact without introducing a new
            // specialized signature.
            val duplicated =
                findDuplicatedOverriddenAncestorMethod(correspondingClass, item) ?: return null

            // Ensure a duplicated method from a narrower API surface (e.g. a public interface)
            // does not leak that narrower surface onto a wider-surface subclass (e.g. @SystemApi),
            // which would otherwise hide non-elidable overrides from the wider surface delta.
            val apiSurfaces = codebase.apiSurfaces
            val duplicatedSelectedApi = duplicated.selectedApi
            val candidateSurface =
                duplicatedSelectedApi.itemApiVariants.narrowestSurfaceFor(apiSurfaces)
            val classSurface =
                correspondingClass.selectedApi.itemApiVariants.widestSurfaceFor(apiSurfaces)
            if (
                duplicatedSelectedApi is MutableSelectedApi<*> &&
                    candidateSurface != null &&
                    classSurface != null &&
                    candidateSurface < classSurface
            ) {
                duplicatedSelectedApi.itemApiVariants =
                    duplicatedSelectedApi.itemApiVariants.moveVariantsBetweenSurfaces(
                        candidateSurface,
                        classSurface,
                    )
            }

            if (
                duplicated.modifiers.isAbstract() &&
                    !correspondingClass.modifiers.isAbstract() &&
                    !correspondingClass.isInterface()
            ) {
                duplicated.mutateModifiers { setAbstract(false) }
            }

            return duplicated
        }

        /**
         * Find an overrideable, API-visible (non-`static`, non-`private`, non-`final`, with API
         * visibility and non-empty `itemApiVariants`) ancestor method matching [template] on a
         * superclass or superinterface of [startingClass] whose erased JVM descriptor is unchanged
         * after duplicating onto [startingClass], continuing past inaccessible or generic ancestors
         * whose erasure differs after type substitution.
         *
         * Prefers an ancestor whose duplicated erased JVM descriptor exactly matches [template]
         * (for example, preferring a covariant interface override over a broader superclass
         * method), falling back to the most specific matching-erasure ancestor otherwise.
         */
        private fun findDuplicatedOverriddenAncestorMethod(
            startingClass: ClassItem,
            template: MethodItem,
        ): MethodItem? {
            // Per JLS 8.4.3.3, if any superclass declares an API-visible `final` method matching
            // `template`, `startingClass` cannot override it even if a higher ancestor or interface
            // also declares a non-final matching method.
            var superClass = startingClass.superClass()
            val visitedSuperClasses = HashSet<ClassItem>()
            while (superClass != null && visitedSuperClasses.add(superClass)) {
                if (
                    superClass.methods().any {
                        !it.modifiers.isStatic() &&
                            !it.modifiers.isPrivate() &&
                            it.modifiers.isFinal() &&
                            it.selectedApi.itemApiVariants.isNotEmpty() &&
                            it.matches(template)
                    }
                ) {
                    return null
                }
                superClass = superClass.superClass()
            }

            val templateDesc = template.internalDesc()
            val visited = HashSet<ClassItem>()
            var fallback: MethodItem? = null

            fun search(cls: ClassItem): MethodItem? {
                if (!visited.add(cls)) return null
                if (cls !== startingClass) {
                    for (candidate in cls.methods()) {
                        if (
                            !candidate.modifiers.isStatic() &&
                                !candidate.modifiers.isPrivate() &&
                                !candidate.modifiers.isFinal() &&
                                candidate.modifiers.hasApiVisibility() &&
                                candidate.selectedApi.itemApiVariants.isNotEmpty() &&
                                candidate.matches(template)
                        ) {
                            val duplicated = candidate.duplicate(startingClass)
                            val duplicatedDesc = duplicated.internalDesc()
                            if (duplicatedDesc == candidate.internalDesc()) {
                                if (duplicatedDesc == templateDesc) {
                                    return duplicated
                                }
                                if (
                                    fallback == null ||
                                        isMoreSpecificReturnType(
                                            startingClass.codebase,
                                            duplicated,
                                            fallback!!,
                                        )
                                ) {
                                    fallback = duplicated
                                }
                            }
                        }
                    }
                }
                cls.superClass()?.let { superCls ->
                    search(superCls)?.let {
                        return it
                    }
                }
                for (itf in cls.interfaceTypes()) {
                    val itfClass = itf.resolveClass(cls.codebase) ?: continue
                    search(itfClass)?.let {
                        return it
                    }
                }
                return null
            }

            return search(startingClass) ?: fallback
        }

        /**
         * Return `true` if [candidate]'s return type is strictly more specific than [current]'s
         * return type, so fallback selection prefers the narrowest covariant ancestor signature.
         */
        private fun isMoreSpecificReturnType(
            codebase: Codebase,
            candidate: MethodItem,
            current: MethodItem,
        ): Boolean {
            val candidateReturn = candidate.returnType()
            val currentReturn = current.returnType()
            if (currentReturn.isJavaLangObject() && !candidateReturn.isJavaLangObject()) {
                return true
            }
            val candidateClass =
                (candidateReturn.asErasedType() as? ClassTypeItem)?.resolveClass(codebase)
                    ?: return false
            val currentClass =
                (currentReturn.asErasedType() as? ClassTypeItem)?.resolveClass(codebase)
                    ?: return false
            return candidateClass.qualifiedName() != currentClass.qualifiedName() &&
                candidateClass.extendsOrImplements(currentClass.qualifiedName())
        }
    }
}

/** Description of this [ApiFlagAction] for use in [Issues.INVALID_FLAG_NESTING] messages. */
private val ApiFlagAction.stateDescription: String
    get() =
        when (this) {
            ApiFlagAction.REVERT -> "reverted"
            ApiFlagAction.KEEP -> "not-finalized"
            ApiFlagAction.FINALIZE -> "finalized"
        }

/**
 * Workaround: we're pulling in .aidl files from .jar files. These are marked @hide, but since we
 * only see the .class files we don't know that.
 */
private fun SelectableItem.isAidlClassThatShouldBeHidden(): Boolean =
    this is ClassItem &&
        simpleName().startsWith("I") &&
        origin == ClassOrigin.CLASS_PATH &&
        interfaceTypes().any { it.qualifiedName == "android.os.IInterface" }
