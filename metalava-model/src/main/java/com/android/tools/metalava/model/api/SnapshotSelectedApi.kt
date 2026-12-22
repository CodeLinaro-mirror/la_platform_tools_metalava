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

import com.android.tools.metalava.model.SelectableItem
import com.android.tools.metalava.model.api.flags.FlagState
import com.android.tools.metalava.model.api.surface.ApiVariant
import com.android.tools.metalava.model.api.surface.ApiVariantSet

/**
 * A [SelectedApi] that stores [itemApiVariants], [contentApiVariants], and [superClassApiVariants]
 * without requiring a [SelectedApiUpdater] or parent hierarchy.
 *
 * Used for snapshot codebases where variants are copied from the original codebase.
 */
internal class SnapshotSelectedApi : SelectedApi() {
    override var itemApiVariants = ApiVariantSet.EMPTY

    override var contentApiVariants = ApiVariantSet.EMPTY

    override var superClassApiVariants = ApiVariantSet.EMPTY

    override var elidableApiVariants = ApiVariantSet.EMPTY

    override val revert: Boolean
        get() = false

    override val revertItem: SelectableItem?
        get() = null

    /** Effective `@FlaggedApi` [FlagState] copied from the snapshotted item. */
    override var flagState: FlagState = FlagState.NONE
        private set

    /** Additional `@deprecated` [FlagState] copied from the snapshotted item. */
    override var deprecatedFlagState: FlagState = FlagState.NONE
        private set

    /** Effective code-signature [FlagState] copied from the snapshotted item. */
    override var codeReferenceFlagState: FlagState = FlagState.NONE
        private set

    /** Whether the snapshotted item has a removed annotation. */
    private var hasRemovedAnnotation: Boolean = false

    override fun hasRemovedAnnotation(): Boolean = hasRemovedAnnotation

    /** Whether the snapshotted item was part of the previously released API. */
    private var wasPreviouslyReleased: Boolean = false

    override fun wasPreviouslyReleased(): Boolean = wasPreviouslyReleased

    /** Whether the snapshotted item was deprecated in the previously released API. */
    private var wasPreviouslyDeprecated: Boolean = false

    override fun wasPreviouslyDeprecated(): Boolean = wasPreviouslyDeprecated

    /**
     * Whether any `@FlaggedApi` annotation directly on the snapshotted item should be ignored when
     * recomputing flag states on duplicates.
     */
    override var ignoreOwnFlaggedApi: Boolean = false
        private set

    /**
     * Mark this snapshotted item as having been part of the previously released API, recording
     * whether it was deprecated in that release.
     */
    fun markWasPreviouslyReleased(wasPreviouslyDeprecated: Boolean = false) {
        wasPreviouslyReleased = true
        this.wasPreviouslyDeprecated = wasPreviouslyDeprecated
    }

    override fun initialize() {}

    override fun addItemApiVariant(value: ApiVariant) {
        error("Cannot update itemApiVariants in $this")
    }

    override fun snapshot(original: SelectedApi) {
        itemApiVariants = original.itemApiVariants
        contentApiVariants = original.contentApiVariants
        superClassApiVariants = original.superClassApiVariants
        elidableApiVariants = original.elidableApiVariants
        flagState = original.flagState
        deprecatedFlagState = original.deprecatedFlagState
        codeReferenceFlagState = original.codeReferenceFlagState
        hasRemovedAnnotation = original.hasRemovedAnnotation()
        wasPreviouslyReleased = original.wasPreviouslyReleased()
        wasPreviouslyDeprecated = original.wasPreviouslyDeprecated()
        ignoreOwnFlaggedApi = original.ignoreOwnFlaggedApi
    }

    override fun copyForDuplicate(item: SelectableItem, original: SelectableItem) {
        val originalSelectedApi = original.selectedApi
        itemApiVariants = originalSelectedApi.itemApiVariants
        hasRemovedAnnotation = originalSelectedApi.hasRemovedAnnotation()
        wasPreviouslyReleased = originalSelectedApi.wasPreviouslyReleased()
        wasPreviouslyDeprecated = originalSelectedApi.wasPreviouslyDeprecated()
        ignoreOwnFlaggedApi = originalSelectedApi.ignoreOwnFlaggedApi
        flagState = computeFlagState(item, directAnnotationSource = original)
        deprecatedFlagState = computeDeprecatedFlagState(item, directAnnotationSource = original)
        codeReferenceFlagState =
            computeCodeReferenceFlagState(item, directAnnotationSource = original)
    }

    /**
     * Preserve previously released status ([wasPreviouslyReleased] and [wasPreviouslyDeprecated])
     * from [original] when snapshotting a reverted source item via its signature-loaded
     * [revertedItem].
     *
     * Because [revertedItem] always comes from the previously released API (including duplicated
     * elided ancestor overrides whose [original] was not emitted directly in the previous signature
     * file), [wasPreviouslyReleased] is unconditionally `true`.
     */
    internal fun preserveRevertedSourceItemState(
        original: SelectedApi,
        revertedItem: SelectableItem,
    ) {
        wasPreviouslyReleased = true
        wasPreviouslyDeprecated =
            original.wasPreviouslyDeprecated() || revertedItem.effectivelyDeprecated
    }

    /**
     * Preserve post-reversion class metadata ([contentApiVariants], [wasPreviouslyReleased], and
     * [wasPreviouslyDeprecated]) from [original] when snapshotting a reverted source class via its
     * signature-loaded [revertedItem].
     */
    internal fun preserveRevertedSourceClassState(
        original: SelectedApi,
        revertedItem: SelectableItem,
    ) {
        contentApiVariants = original.contentApiVariants
        preserveRevertedSourceItemState(original, revertedItem)
    }
}
