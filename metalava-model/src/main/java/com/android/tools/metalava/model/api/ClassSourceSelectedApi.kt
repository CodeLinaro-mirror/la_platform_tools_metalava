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

import com.android.tools.metalava.model.ClassItem
import com.android.tools.metalava.model.api.surface.ApiSurface
import com.android.tools.metalava.model.api.surface.ApiVariantSet
import com.android.tools.metalava.model.api.surface.ApiVariantType

/** Base [SelectedApi] class for source [ClassItem]s. */
internal class ClassSourceSelectedApi(
    selectedApiUpdater: SelectedApiUpdater,
    item: ClassItem,
) : SourceSelectedApi<ClassItem>(selectedApiUpdater, item) {
    /** Whether [rawSuperClassApiVariants] has been computed from [item]'s supertypes. */
    private var superClassApiVariantsInitialized = false

    /** Whether the members in [item] have had their [SelectedApi] initialized. */
    private var membersInitialized = false

    /** Ensure that all members of [item] have had their [SelectedApi] initialized. */
    private fun ensureMembersInitialized() {
        if (!membersInitialized) {
            membersInitialized = true
            if (!areChildrenCompletelyHidden()) {
                for (member in item.members()) {
                    member.selectedApi
                }
            }
        }
    }

    override val itemApiVariants: ApiVariantSet
        get() {
            if (item.isFileFacade) {
                ensureMembersInitialized()
            }
            return rawItemApiVariants
        }

    override val superClassApiVariants: ApiVariantSet
        get() {
            ensureSuperClassApiVariantsInitialized()
            return rawSuperClassApiVariants
        }

    override val contentApiVariants: ApiVariantSet
        get() {
            ensureSuperClassApiVariantsInitialized()
            ensureMembersInitialized()
            return rawContentApiVariants
        }

    override fun itemSpecificInitialization() {
        updateFromSelectableItem()

        // Propagate variants to the containing package, skipping any intermediate nested classes
        // as they will be flattened when generating signature files.
        propagateToContainingPackage(rawItemApiVariants)
    }

    /**
     * Lazily compute [rawSuperClassApiVariants] from [item]'s supertypes and propagate any
     * wider-surface variants to the containing package.
     *
     * Deferred out of [itemSpecificInitialization] so that if a class implements one of its own
     * nested interfaces (valid in Kotlin), initializing the enclosing class via the nested
     * interface's [parent] chain does not re-entrantly read uninitialized `ApiVariantSet.EMPTY`
     * from that nested interface.
     */
    private fun ensureSuperClassApiVariantsInitialized() {
        if (superClassApiVariantsInitialized) return
        superClassApiVariantsInitialized = true

        // A class must be included in delta signature files for a wider API surface if its closest
        // visible effective superclass or any closest visible effective implemented interface
        // belongs to that wider surface, even if this class belongs to a narrower surface, in order
        // to reveal the class hierarchy.
        val apiSurfaces = selectedApiUpdater.apiSurfaces
        val itemSurface = rawItemApiVariants.widestSurfaceFor(apiSurfaces) ?: return
        val itemHasRemoved = itemSurface.variantFor(ApiVariantType.REMOVED) in rawItemApiVariants
        val itemHasDocOnly = itemSurface.variantFor(ApiVariantType.DOC_ONLY) in rawItemApiVariants

        // Return the narrowest API surface at which [superTypeVariants] is reference-visible for
        // this class's variant type (`CORE` sees `CORE`; `REMOVED` sees `CORE | REMOVED`;
        // `DOC_ONLY` sees `CORE | DOC_ONLY`), or `null` if it is hidden in this class's variant
        // type and should be traversed past like an empty-variant hidden supertype.
        fun referenceVisibleSurface(superTypeVariants: ApiVariantSet): ApiSurface? {
            val superTypeSurface = superTypeVariants.narrowestSurfaceFor(apiSurfaces) ?: return null
            val visible =
                superTypeSurface.variantFor(ApiVariantType.CORE) in superTypeVariants ||
                    (itemHasRemoved &&
                        superTypeSurface.variantFor(ApiVariantType.REMOVED) in superTypeVariants) ||
                    (itemHasDocOnly &&
                        superTypeSurface.variantFor(ApiVariantType.DOC_ONLY) in superTypeVariants)
            return if (visible) superTypeSurface else null
        }

        fun addSuperTypeVariants(superTypeSurface: ApiSurface) {
            // Translate this class's variants from its surface to the reference-visible
            // supertype's surface (e.g. a `public(R)` class extending a `system(C)` superclass
            // needs `system(R)` in `superClassApiVariants` so it appears in `system-removed.txt`).
            rawSuperClassApiVariants +=
                rawItemApiVariants.moveVariantsBetweenSurfaces(itemSurface, superTypeSurface)
        }

        // Collect closest visible effective interfaces reachable from a class for each wider
        // surface, descending through hidden intermediate interfaces and through wider-surface
        // intermediate interfaces that are hidden in narrower surfaces between `itemSurface` and
        // `ceiling` (matching how signature writers flatten hidden interfaces per surface).
        // `visitedInterfaces` maps each visited interface to the widest `ceiling` with which it has
        // already been traversed (`null` is widest, meaning no upper surface bound yet).
        val visitedInterfaces = HashMap<ClassItem, ApiSurface?>()
        fun collectVisibleInterfaces(cls: ClassItem, ceiling: ApiSurface?) {
            for (interfaceType in cls.effectiveInterfaceTypes()) {
                val itf = interfaceType.resolveClass(item.codebase) ?: continue
                if (itf in visitedInterfaces) {
                    val prevCeiling = visitedInterfaces[itf]
                    if (prevCeiling == null || (ceiling != null && ceiling <= prevCeiling)) {
                        continue
                    }
                }
                visitedInterfaces[itf] = ceiling
                val itfVariants = itf.selectedApi.itemApiVariants
                val itfSurface = referenceVisibleSurface(itfVariants)
                if (itfSurface == null) {
                    collectVisibleInterfaces(itf, ceiling)
                } else {
                    if (itfSurface <= itemSurface) continue
                    val nextCeiling =
                        if (ceiling == null || itfSurface < ceiling) {
                            addSuperTypeVariants(itfSurface)
                            itfSurface
                        } else {
                            ceiling
                        }
                    collectVisibleInterfaces(itf, nextCeiling)
                }
            }
        }

        collectVisibleInterfaces(item, ceiling = null)

        // Walk past hidden and wider-surface intermediate effective superclasses until reaching a
        // superclass visible in `itemSurface` (collecting any visible interfaces flattened along
        // the way for surfaces strictly between `itemSurface` and `superCeiling`).
        var superCeiling: ApiSurface? = null
        val visitedSuperClasses = HashSet<ClassItem>()
        visitedSuperClasses.add(item)
        var superClass = item.effectiveSuperClass()
        while (superClass != null && visitedSuperClasses.add(superClass)) {
            if (superClass.isJavaLangObject()) break
            val superVariants = superClass.selectedApi.itemApiVariants
            val superSurface = referenceVisibleSurface(superVariants)
            if (superSurface == null) {
                collectVisibleInterfaces(superClass, superCeiling)
            } else {
                if (superSurface <= itemSurface) break
                if (superCeiling == null || superSurface < superCeiling) {
                    addSuperTypeVariants(superSurface)
                    superCeiling = superSurface
                }
                collectVisibleInterfaces(superClass, superCeiling)
            }
            superClass = superClass.effectiveSuperClass()
        }

        // Propagate wider-surface supertype variants to the containing package so delta visitors
        // traverse packages that otherwise only contain narrower-surface classes.
        if (rawSuperClassApiVariants.isNotEmpty()) {
            propagateToContainingPackage(rawSuperClassApiVariants)
        }
    }

    /** Propagate [childVariants] to the containing package of this. */
    private fun propagateToContainingPackage(childVariants: ApiVariantSet) {
        // Classes that are not emitted (e.g. from the class path) must not propagate their variants
        // to the containing package.
        if (!item.emit) return

        // Find the enclosing package. This purposely skips classes as variants must not be
        // propagated from nested classes to their containing class as that is unnecessary for
        // signature file generation where nested classes are flattened.
        var ancestor: SourceSelectedApi<*> = parent
        while (ancestor !is PackageSourceSelectedApi) {
            ancestor = ancestor.parent
        }

        // Propagate information from this to the enclosing package. This is necessary to ensure
        // that the package and its classes are correctly included in a signature file.
        ancestor.propagateFromChild(childVariants)
    }

    override fun propagateFromChild(childVariants: ApiVariantSet) {
        // Include every variant to which the child belongs except those to which this already
        // belongs.
        val propagateVariants = childVariants - rawItemApiVariants

        // If there are no variants to propagate then return immediately.
        if (propagateVariants.isEmpty()) return

        if (item.isFileFacade) {
            // A file facade class only belongs to the surfaces to which its members belong.
            rawItemApiVariants += propagateVariants
        } else {
            // Add them to the class.
            rawContentApiVariants += propagateVariants
        }

        // Propagate to containing package.
        propagateToContainingPackage(propagateVariants)
    }

    override fun areChildrenCompletelyHidden() =
        if (item.isFileFacade) explicitlyHidden else rawItemApiVariants.isEmpty()
}
