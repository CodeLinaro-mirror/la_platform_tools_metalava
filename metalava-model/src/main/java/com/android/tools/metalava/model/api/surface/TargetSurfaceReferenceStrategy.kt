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

package com.android.tools.metalava.model.api.surface

import com.android.tools.metalava.model.ClassItem
import com.android.tools.metalava.model.Item
import com.android.tools.metalava.model.SelectableItem
import com.android.tools.metalava.model.api.flags.AdditionFlagState
import com.android.tools.metalava.model.api.flags.FlagState
import com.android.tools.metalava.model.api.flags.RemovalFlagState

/**
 * An [ApiReferenceStrategy] that checks all references against a fixed [targetSurface] and its
 * [ApiSurface.includedSurfaces].
 *
 * @property targetSurface The [ApiSurface] (and its [ApiSurface.includedSurfaces]) against which
 *   references are checked.
 * @property includeDocOnlyInCode If true, [ApiVariantType.DOC_ONLY] targets are treated as valid
 *   even for [ReferenceKind.CODE] references from [ApiVariantType.CORE] items (e.g. when generating
 *   doc stubs).
 */
class TargetSurfaceReferenceStrategy(
    private val targetSurface: ApiSurface,
    private val includeDocOnlyInCode: Boolean = false,
) : ApiReferenceStrategy {

    /** The [ApiSurfaces] instance to which [targetSurface] belongs. */
    private val apiSurfaces = targetSurface.surfaces

    /** The set of [ApiSurface]s included in [targetSurface] (including [targetSurface] itself). */
    private val includedSurfaces = targetSurface.includedSurfaces

    /**
     * The set of [ApiSurface]s in [apiSurfaces] that are wider than [targetSurface] (i.e. not in
     * [includedSurfaces]).
     */
    private val widerSurfaces = apiSurfaces.all - includedSurfaces.toSet()

    /** Bit mask matching [ApiVariantType.CORE] across all [includedSurfaces]. */
    private val coreMask = computeVariantBitMask(includedSurfaces, ApiVariantType.CORE)

    /** Bit mask matching [ApiVariantType.DOC_ONLY] across all [includedSurfaces]. */
    private val docOnlyMask = computeVariantBitMask(includedSurfaces, ApiVariantType.DOC_ONLY)

    /** Bit mask matching [ApiVariantType.REMOVED] across all [includedSurfaces]. */
    private val removedMask = computeVariantBitMask(includedSurfaces, ApiVariantType.REMOVED)

    /**
     * Bit mask matching [ApiVariantType.CORE] or [ApiVariantType.DOC_ONLY] across
     * [includedSurfaces].
     */
    private val coreOrDocOnlyMask = coreMask or docOnlyMask

    /**
     * Bit mask matching [ApiVariantType.CORE] or [ApiVariantType.REMOVED] across
     * [includedSurfaces].
     */
    private val coreOrRemovedMask = coreMask or removedMask

    /** Bit mask matching [ApiVariantType.CORE] across all [widerSurfaces]. */
    private val widerCoreMask = computeVariantBitMask(widerSurfaces, ApiVariantType.CORE)

    /** Bit mask matching [ApiVariantType.DOC_ONLY] across all [widerSurfaces]. */
    private val widerDocOnlyMask = computeVariantBitMask(widerSurfaces, ApiVariantType.DOC_ONLY)

    /**
     * Bit mask matching [ApiVariantType.CORE] or [ApiVariantType.DOC_ONLY] across [widerSurfaces].
     *
     * Note: No wider [ApiVariantType.REMOVED] mask is needed because `@removed` items in wider
     * surfaces are reported as [ReferenceCheckResult.Hidden] rather than
     * [ReferenceCheckResult.WiderSurface].
     */
    private val widerCoreOrDocOnlyMask = widerCoreMask or widerDocOnlyMask

    /** Compute an [Int] bit mask matching all [ApiVariant]s of [variantType] across [surfaces]. */
    private fun computeVariantBitMask(
        surfaces: Collection<ApiSurface>,
        variantType: ApiVariantType,
    ): Int {
        val variants = surfaces.map { it.variantFor(variantType) }
        return apiSurfaces.createVariantSet(variants).bits
    }

    /** Implements [ApiReferenceStrategy.checkReference]. */
    override fun checkReference(
        from: Item?,
        to: SelectableItem,
        kind: ReferenceKind,
        conditionFlagState: FlagState,
    ): ReferenceCheckResult {
        // A reference from an item to one of its containing classes is always valid, even if the
        // containing class is hidden (e.g. reverted by a disabled @FlaggedApi annotation), because
        // an enclosed item cannot exist in the API without its containing classes.
        if (from != null && isContainingClass(from, to)) {
            return ReferenceCheckResult.Valid
        }

        // Resolve the enclosing SelectableItem (e.g. a ParameterItem's parent CallableItem) to
        // inspect its API variants and @FlaggedApi state.
        val fromSelectable = (from as? SelectableItem) ?: from?.parent()
        val fromBits = fromSelectable?.selectedApi?.itemApiVariants?.bits ?: 0

        // Determine which variant bit mask the target item must match in `includedSurfaces` (and
        // the corresponding mask in `widerSurfaces`) to be considered a valid reference in this
        // context.
        val allowedMask: Int
        val widerAllowedMask: Int
        when (kind) {
            // Documentation references may target either CORE or DOC_ONLY items.
            ReferenceKind.DOCUMENTATION -> {
                allowedMask = coreOrDocOnlyMask
                widerAllowedMask = widerCoreOrDocOnlyMask
            }
            ReferenceKind.CODE -> {
                if (includeDocOnlyInCode) {
                    // When `includeDocOnlyInCode` is enabled (such as when generating doc stubs),
                    // code references may target either CORE or DOC_ONLY items regardless of
                    // `from`.
                    allowedMask = coreOrDocOnlyMask
                    widerAllowedMask = widerCoreOrDocOnlyMask
                } else {
                    when {
                        // References from CORE items in code may only target CORE items.
                        (fromBits and coreMask) != 0 -> {
                            allowedMask = coreMask
                            widerAllowedMask = widerCoreMask
                        }

                        // References from DOC_ONLY items in code (such as doc stubs) may target
                        // either CORE or DOC_ONLY items.
                        (fromBits and docOnlyMask) != 0 -> {
                            allowedMask = coreOrDocOnlyMask
                            widerAllowedMask = widerCoreOrDocOnlyMask
                        }

                        // References from REMOVED items in code (such as removed signature files)
                        // may target either CORE or REMOVED items in includedSurfaces; @removed
                        // items in wider surfaces are intentionally reported as Hidden rather than
                        // WiderSurface.
                        (fromBits and removedMask) != 0 -> {
                            allowedMask = coreOrRemovedMask
                            widerAllowedMask = widerCoreMask
                        }

                        // When `from` is null or does not belong to any variant in
                        // `includedSurfaces`, default to requiring a CORE target.
                        else -> {
                            allowedMask = coreMask
                            widerAllowedMask = widerCoreMask
                        }
                    }
                }
            }
        }

        // Check if the referenced item matches any allowed variant in includedSurfaces.
        val toBits = to.selectedApi.itemApiVariants.bits
        if ((toBits and allowedMask) != 0) {
            // When checking a reference from a specific item or conditional context, also verify
            // @FlaggedApi addition and scheduled-removal constraints.
            if (fromSelectable != null || conditionFlagState != FlagState.NONE) {
                val toFlagState = to.selectedApi.flagState
                if (toFlagState != FlagState.NONE) {
                    // Conditional blocks (e.g. `{@if (flag(...))}`) can guard documentation
                    // references, whereas code signatures cannot be conditionally compiled, so
                    // `conditionFlagState` is ignored for `ReferenceKind.CODE` references;
                    // conversely, a non-reverted previously released item's `@FlaggedApi`
                    // annotation guards newly added `ReferenceKind.CODE` references (which revert
                    // to `revertItem`) without relaxing `ReferenceKind.DOCUMENTATION` checks.
                    val fromFlagState =
                        if (kind == ReferenceKind.DOCUMENTATION) {
                            val baseFromState =
                                fromSelectable?.selectedApi?.flagState ?: FlagState.NONE
                            baseFromState combineWith conditionFlagState
                        } else {
                            fromSelectable?.selectedApi?.codeReferenceFlagState ?: FlagState.NONE
                        }

                    // If `from` is more permanent than `to`'s addition state (`Finalized >
                    // Flagged`), reverting `to`'s flag would strip `to` while leaving `from` in
                    // the API with a broken reference.
                    val toAddition = toFlagState.addition
                    if (
                        toAddition is AdditionFlagState.Flagged &&
                            fromFlagState.addition > toAddition
                    ) {
                        return ReferenceCheckResult.UnguardedFlaggedApi(toAddition.flags)
                    }

                    // If `from` is retained (`Retained > FlaggedForRemoval`) while `to` is
                    // scheduled for removal, finalizing `to`'s removal flag would remove `to`
                    // from CORE while leaving `from` with a broken reference.
                    val toRemoval = toFlagState.removal
                    if (
                        toRemoval is RemovalFlagState.FlaggedForRemoval &&
                            fromFlagState.removal > toRemoval
                    ) {
                        return ReferenceCheckResult.FlaggedForRemoval(toRemoval.flags)
                    }
                }
            }

            return ReferenceCheckResult.Valid
        }

        // Classify why the referenced item is not valid in this context.
        return when {
            // The referenced item is @doconly in an included surface (and the referencing context
            // does not allow doconly targets).
            (toBits and docOnlyMask) != 0 -> ReferenceCheckResult.DocOnly

            // The referenced item is @removed in an included surface (and the referencing context
            // does not allow removed targets).
            (toBits and removedMask) != 0 -> ReferenceCheckResult.Removed

            // The referenced item is available in a wider API surface than targetSurface; pick
            // the narrowest such surface (e.g. `system` rather than `module-lib`).
            (toBits and widerAllowedMask) != 0 -> {
                val toSurface =
                    ApiVariantSet(toBits and widerAllowedMask).narrowestSurfaceFor(apiSurfaces)!!
                ReferenceCheckResult.WiderSurface(
                    fromSurface = targetSurface,
                    toSurface = toSurface,
                )
            }

            // Otherwise, the referenced item is not part of any API surface. Distinguish between
            // items that are public/protected (e.g. excluded via @hide) and items that are
            // package-private or private.
            else ->
                ReferenceCheckResult.Hidden(
                    isPublicOrProtected = to.modifiers.isPublic() || to.modifiers.isProtected()
                )
        }
    }

    /** Return `true` if [to] is one of [from]'s containing classes. */
    private fun isContainingClass(from: Item, to: SelectableItem): Boolean {
        if (to !is ClassItem) return false
        var current = from.containingClass()
        while (current != null) {
            if (current == to) return true
            current = current.containingClass()
        }
        return false
    }
}
