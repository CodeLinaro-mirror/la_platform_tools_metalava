/*
 * Copyright (C) 2018 The Android Open Source Project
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

package com.android.tools.metalava.lint

import com.android.tools.metalava.lint.ApiLintIssues.FLAGGED_API_LITERAL
import com.android.tools.metalava.lint.ApiLintIssues.UNEXPORTED_FLAGGED_API
import com.android.tools.metalava.lint.ApiLintIssues.UNFLAGGED_API
import com.android.tools.metalava.model.ANDROID_FLAGGED_API
import com.android.tools.metalava.model.AnnotationFormatter
import com.android.tools.metalava.model.AnnotationTarget
import com.android.tools.metalava.model.BaseTypeVisitor
import com.android.tools.metalava.model.BoundsTypeItem
import com.android.tools.metalava.model.ClassItem
import com.android.tools.metalava.model.ClassKind
import com.android.tools.metalava.model.ClassTypeItem
import com.android.tools.metalava.model.Codebase
import com.android.tools.metalava.model.CodebaseFragment
import com.android.tools.metalava.model.ConstructorItem
import com.android.tools.metalava.model.DelegatedVisitor
import com.android.tools.metalava.model.FieldItem
import com.android.tools.metalava.model.FilterPredicate
import com.android.tools.metalava.model.Item
import com.android.tools.metalava.model.JAVA_LANG_DEPRECATED
import com.android.tools.metalava.model.JAVA_LANG_OBJECT
import com.android.tools.metalava.model.MethodItem
import com.android.tools.metalava.model.ModifierListWriter
import com.android.tools.metalava.model.SelectableItem
import com.android.tools.metalava.model.TypeComparator
import com.android.tools.metalava.model.TypeItem
import com.android.tools.metalava.model.TypeParameterItem
import com.android.tools.metalava.model.TypeParameterList
import com.android.tools.metalava.model.api.flags.optionalFlagName
import com.android.tools.metalava.model.api.surface.ApiSurface
import com.android.tools.metalava.model.api.surface.ApiSurfaces
import com.android.tools.metalava.model.api.surface.ApiVariant
import com.android.tools.metalava.model.api.surface.ApiVariantSet
import com.android.tools.metalava.model.api.surface.ApiVariantType
import com.android.tools.metalava.model.equalTo
import com.android.tools.metalava.model.findAnnotation
import com.android.tools.metalava.model.hasAnnotation
import com.android.tools.metalava.model.text.SignatureWriter
import com.android.tools.metalava.model.value.ValueKind
import com.android.tools.metalava.model.visitors.ApiFilters
import com.android.tools.metalava.reporter.FileLocation
import com.android.tools.metalava.reporter.Issues.Issue
import com.android.tools.metalava.reporter.Reporter
import java.io.StringWriter

/**
 * The [FlaggedApiLint] analyzer checks the API against a known set of preferred `@FlaggedApi`
 * practices established by the Android API council.
 */
object FlaggedApiLint {
    /**
     * Run `@FlaggedApi` lint checks against [coreCodebaseFragment] and, when available,
     * [removedCodebaseFragment].
     *
     * @param apiSurface the [ApiSurface] currently being checked.
     * @param sourceCodebase the original un-snapshotted [Codebase] from which
     *   [coreCodebaseFragment] was created. Used for resolving `Flags` constants in
     *   `FlaggedApiLiteral` checks and for looking up unvisited classes on extending API surfaces
     *   even when [coreCodebaseFragment] is a pre-filtered reverted delta snapshot.
     * @param previouslyReleasedCodebase the previously released core API codebase against which
     *   newly added, modified, and removed APIs are compared, or `null` if no previous API was
     *   provided.
     * @param reporter the [Reporter] to which lint issues are reported.
     * @param coreCodebaseFragment the core (`ApiType.CORE`) API fragment to check via
     *   [CoreFlaggedApiLint].
     * @param coreApiFilters the [ApiFilters] selecting emitted and referenced items in the core
     *   API.
     * @param removedCodebaseFragment the removed (`ApiType.REMOVED`) API fragment to check via
     *   [RemovedFlaggedApiLint] when [previouslyReleasedCodebase] is non-null, or `null` if removed
     *   API checks are not applicable.
     * @param removedApiFilters the [ApiFilters] selecting emitted and referenced items in the
     *   removed API, or `null` if not applicable.
     */
    fun check(
        apiSurface: ApiSurface,
        sourceCodebase: Codebase,
        previouslyReleasedCodebase: Codebase?,
        reporter: Reporter,
        coreCodebaseFragment: CodebaseFragment,
        coreApiFilters: ApiFilters,
        removedCodebaseFragment: CodebaseFragment? = null,
        removedApiFilters: ApiFilters? = null,
    ) {
        val coreLint =
            CoreFlaggedApiLint(
                apiSurface,
                sourceCodebase,
                previouslyReleasedCodebase,
                reporter,
                coreApiFilters,
            )
        coreCodebaseFragment.accept(coreLint)

        // When checking an extending (delta) API surface, a previously released class from a
        // narrower surface that drops its wider-surface superclass or interface without any
        // remaining delta members will not be visited by `coreCodebaseFragment`. Check those
        // unvisited classes in `sourceCodebase` (not the potentially delta-snapshotted fragment)
        // against `previouslyReleasedCodebase` for unflagged header changes.
        if (apiSurface.extends != null && previouslyReleasedCodebase != null) {
            coreLint.checkUnvisitedPreviouslyReleasedClasses()
        }

        // Check newly removed APIs only when a previously released codebase and removed fragment
        // are available. Without `previouslyReleasedCodebase`, newly removed APIs cannot be
        // distinguished from never-released items or APIs already removed in earlier releases.
        if (
            previouslyReleasedCodebase != null &&
                removedCodebaseFragment != null &&
                removedApiFilters != null
        ) {
            removedCodebaseFragment.accept(
                RemovedFlaggedApiLint(
                    sourceCodebase,
                    previouslyReleasedCodebase,
                    reporter,
                    removedApiFilters,
                    apiSurface.variantFor(ApiVariantType.REMOVED),
                )
            )
        }
    }
}

/**
 * Base [DelegatedVisitor] shared by `@FlaggedApi` checks on core and removed API fragments.
 *
 * Provides common issue reporting via [Reporter] as well as validation of `@FlaggedApi` annotations
 * that remain present in the codebase ([checkFlaggedApiLiteral] and [checkFlaggedApiIsExported]),
 * while delegating `@FlaggedApi` presence requirements ([checkHasFlaggedApi]) to subclasses.
 */
private abstract class BaseFlaggedApiLint(
    protected val sourceCodebase: Codebase,
    private val reporter: Reporter,
    apiFilters: ApiFilters,
) : DelegatedVisitor {
    /** Predicate that checks if the item appears in the signature file. */
    protected val filterEmit = apiFilters.emit

    /** Report [id] on [item] through [reporter]. */
    protected fun report(
        id: Issue,
        item: Item,
        message: String,
        location: FileLocation = FileLocation.UNKNOWN,
    ) {
        reporter.report(id, item, message, location)
    }

    override fun visitClass(cls: ClassItem) {
        visitSelectableItem(cls)
    }

    override fun visitMethod(method: MethodItem) {
        visitSelectableItem(method)
    }

    override fun visitConstructor(constructor: ConstructorItem) {
        visitSelectableItem(constructor)
    }

    override fun visitField(field: FieldItem) {
        visitSelectableItem(field)
    }

    /**
     * Skip any [item] that is not itself emitted in the signature file (such as enclosing container
     * classes visited only so their emitted members or nested classes can be reached) before
     * delegating to [checkSelectableItem].
     */
    private fun visitSelectableItem(item: SelectableItem) {
        if (!filterEmit.test(item)) return
        checkSelectableItem(item)
    }

    /**
     * Perform `@FlaggedApi` lint checks on [item], verifying that:
     * 1. `@FlaggedApi` is present when required ([checkHasFlaggedApi]).
     * 2. Any `@FlaggedApi` annotation references an `aconfig` constant field rather than a raw
     *    string literal ([checkFlaggedApiLiteral]).
     * 3. Any `@FlaggedApi` annotation references an exported flag ([checkFlaggedApiIsExported]).
     */
    protected open fun checkSelectableItem(item: SelectableItem) {
        checkHasFlaggedApi(item)
        checkFlaggedApiLiteral(item)
        checkFlaggedApiIsExported(item)
    }

    /**
     * Check whether [item] requires a `@FlaggedApi` annotation and report [UNFLAGGED_API] if it is
     * missing.
     */
    protected abstract fun checkHasFlaggedApi(item: SelectableItem)

    /**
     * Verify that if [item] is annotated with `@FlaggedApi`, the referenced flag is marked as
     * exported in the flag configuration; otherwise report [UNEXPORTED_FLAGGED_API].
     */
    private fun checkFlaggedApiIsExported(item: Item) {
        val annotation =
            item.modifiers.findAnnotation { it.qualifiedName == ANDROID_FLAGGED_API } ?: return
        annotation.apiFlag?.let { apiFlag ->
            if (!apiFlag.isExported) {
                report(
                    UNEXPORTED_FLAGGED_API,
                    item,
                    "@FlaggedApi flag ${annotation.optionalFlagName} is not exported",
                    location = annotation.fileLocation,
                )
            }
        }
    }

    /**
     * Verify that if [item] is annotated with `@FlaggedApi` (in a non-pre-filtered source
     * codebase), its argument is a reference to an `aconfig`-generated `Flags.FLAG_*` constant
     * field rather than a raw string literal; otherwise report [FLAGGED_API_LITERAL].
     */
    private fun checkFlaggedApiLiteral(item: Item) {
        if (sourceCodebase.preFiltered) {
            // Flag constants aren't ever API, so prefiltered codebases would always only contain
            // literals.
            return
        }

        val annotation =
            item.modifiers.findAnnotation { it.qualifiedName == ANDROID_FLAGGED_API } ?: return
        val attr = annotation.attributes.find { attr -> attr.name == "value" } ?: return

        // Get the flag value, should be a reference to a constant field.
        val flagValue = attr.value
        if (flagValue.kind != ValueKind.FIELD) {
            // It is not a reference to a field so get the string value and try and see if the field
            // could be found.
            val value = flagValue.asString()

            // Reverse engineer the string value to a field reference and resolve it to a FieldItem
            // in `sourceCodebase` (even when `item` belongs to a reverted snapshot codebase).
            val field = value?.let { aconfigFlagLiteralToFieldOrNull(sourceCodebase, it) }

            // Generate some helpful text so the developer knows what to do to fix it.
            val replacement =
                if (field != null) {
                    val (fieldSource, fieldItem) = field
                    if (fieldItem != null) {
                        fieldSource
                    } else {
                        "$fieldSource, however this flag doesn't seem to exist"
                    }
                } else {
                    "furthermore, the current flag literal seems to be malformed"
                }

            report(
                FLAGGED_API_LITERAL,
                item,
                "@FlaggedApi contains a string literal, but should reference the field generated by aconfig ($replacement).",
                location = annotation.fileLocation,
            )
        }
    }
}

/**
 * Checks `@FlaggedApi` usage on items in the core (`ApiType.CORE`) API fragment, requiring
 * `@FlaggedApi` (on the item itself or an enclosing class) for newly added APIs and for
 * deprecation, modifier, type parameter, or supertype changes on previously released APIs.
 */
private class CoreFlaggedApiLint(
    apiSurface: ApiSurface,
    sourceCodebase: Codebase,
    private val oldCodebase: Codebase?,
    reporter: Reporter,
    apiFilters: ApiFilters,
) : BaseFlaggedApiLint(sourceCodebase, reporter, apiFilters) {
    /** The core [ApiVariant] of the [ApiSurface] currently being checked. */
    private val coreVariant = apiSurface.variantFor(ApiVariantType.CORE)

    /** The [ApiSurfaces] containing [apiSurface], used to classify resolved supertype surfaces. */
    private val apiSurfaces = apiSurface.surfaces

    /**
     * When linting an extending (delta) API surface on a non-pre-filtered source codebase, the set
     * of surfaces included in the base surface (`apiSurface.extends`). Used to avoid spuriously
     * reporting base-surface-only class header changes during extending-surface lint passes
     * (including references to base-surface classes marked `@RemovedFromApi` or `@DocOnly`).
     */
    private val baseIncludedSurfaces =
        if (sourceCodebase.preFiltered) {
            null
        } else {
            apiSurface.extends?.includedSurfaces
        }

    /** The filter to use to determine if we should emit a reference to an item. */
    private val filterReference = apiFilters.reference

    /** Qualified names of classes visited during the `coreCodebaseFragment` traversal. */
    private val visitedClassNames = HashSet<String>()

    /**
     * Return `true` if linting an extending surface and [cls] belongs to a narrower base surface
     * rather than directly to the current surface's core variant.
     */
    private fun isBaseSurfaceClass(cls: ClassItem): Boolean =
        baseIncludedSurfaces != null && coreVariant !in cls.selectedApi.itemApiVariants

    /**
     * Return `true` if [type] (or any enclosing outer class or type argument within it) references
     * a class outside the base API surface (`apiSurface.extends`) when resolved in
     * [sourceCodebase].
     */
    private fun referencesClassOutsideBaseSurface(type: TypeItem): Boolean {
        val baseSurfaces = baseIncludedSurfaces ?: return true
        var outside = false
        type.accept(
            object : BaseTypeVisitor() {
                override fun visitClassType(classType: ClassTypeItem) {
                    if (outside) return
                    val resolved = sourceCodebase.resolveClass(classType.qualifiedName)
                    val resolvedSurface =
                        resolved?.selectedApi?.itemApiVariants?.narrowestSurfaceFor(apiSurfaces)
                    if (resolvedSurface == null || resolvedSurface !in baseSurfaces) {
                        outside = true
                    }
                }
            }
        )
        return outside
    }

    override fun visitClass(cls: ClassItem) {
        visitedClassNames.add(cls.qualifiedName)
        if (filterEmit.test(cls)) {
            checkSelectableItem(cls)
        } else if (oldCodebase != null && !itemOrAnyContainingClasses(cls, FlaggedApiPredicate)) {
            // Visited as a container for delta members (e.g. a previously released public class
            // whose header is emitted into a delta surface signature file); check its header for
            // unflagged changes against the previously released API.
            val previousClass = Codebase.findPreviouslyReleased(oldCodebase, cls) as? ClassItem
            if (previousClass != null) {
                checkClassHeaderChanges(previousClass, cls)
            }
        }
    }

    /**
     * Check previously released classes that were not visited by the delta fragment (such as a
     * narrower-surface class that dropped its wider-surface superclass or interface and has no
     * remaining delta members) for unflagged header changes against [oldCodebase].
     */
    fun checkUnvisitedPreviouslyReleasedClasses() {
        val old = oldCodebase ?: return
        for (oldClass in old.getPackages().allClasses()) {
            if (oldClass.qualifiedName in visitedClassNames) continue
            val currentClass = sourceCodebase.findClass(oldClass.qualifiedName) ?: continue
            if (!currentClass.emit || !filterReference.test(currentClass)) continue
            if (itemOrAnyContainingClasses(currentClass, FlaggedApiPredicate)) continue
            checkClassHeaderChanges(oldClass, currentClass, useFilteredSupertypes = true)
        }
    }

    /** Return `true` if [item] or any of its enclosing classes satisfies [predicate]. */
    private fun itemOrAnyContainingClasses(
        item: SelectableItem,
        predicate: FilterPredicate,
    ): Boolean {
        var it: SelectableItem? = item
        while (it != null) {
            if (predicate.test(it)) {
                return true
            }
            it = it.containingClass
        }
        return false
    }

    override fun checkSelectableItem(item: SelectableItem) {
        // Base-surface methods emitted into a wider surface delta solely via
        // `superClassApiVariants` (because they were elided in their own surface but are required
        // overrides for a wider-surface supertype) are linted in their own base-surface pass;
        // wider-surface supertype additions are checked on the containing class header.
        if (
            item is MethodItem &&
                baseIncludedSurfaces != null &&
                coreVariant !in item.selectedApi.itemApiVariants
        ) {
            return
        }
        super.checkSelectableItem(item)
    }

    override fun checkHasFlaggedApi(item: SelectableItem) {
        // Cannot flag an implicit constructor.
        if (item is ConstructorItem && item.isImplicitConstructor) return

        if (!itemOrAnyContainingClasses(item, FlaggedApiPredicate)) {
            val previouslyReleasedItem = Codebase.findPreviouslyReleased(oldCodebase, item)
            if (previouslyReleasedItem == null) {
                checkFlaggedApiOnNewApi(item)
            } else {
                checkFlaggedApiOnPreviouslyReleasedApi(previouslyReleasedItem, item)
            }
        }
    }

    /**
     * Check whether an `@FlaggedApi` annotation is required on a new [Item], i.e. one that has not
     * previously been released.
     */
    private fun checkFlaggedApiOnNewApi(item: SelectableItem) {
        if (item is FieldItem) {
            val inheritedFrom = item.inheritedFrom
            // The field gets elided if we're able to reference the original class, but not emit
            // it; this happens e.g. when inheriting from a public API interface into an
            // @SystemApi class.
            if (inheritedFrom != null && filterReference.test(inheritedFrom)) {
                // This API wouldn't appear in the signature file, so we don't know here if the API
                // is pre-existing. Since the base API is either new and subject to flagging rules,
                // or preexisting and therefore stable (and any new supertype relationship on an
                // existing class is checked by checkClassHeaderChanges), the elided API is not
                // required to be flagged directly.
                return
            }
        }
        report(UNFLAGGED_API, item, "New API must be flagged with @FlaggedApi: ${item.describe()}")
    }

    /**
     * Check to see whether a `FlaggedApi` annotation is required due to changes on an existing API.
     */
    private fun checkFlaggedApiOnPreviouslyReleasedApi(previousItem: Item, currentItem: Item) {
        // For classes belonging to a narrower base surface (e.g. a `public` class emitted into a
        // `system` delta via `superClassApiVariants`), deprecation, class kind, modifiers, and
        // other surface-invariant header changes belong to the base-surface lint pass. Only check
        // wider-surface supertype changes here.
        if (
            previousItem is ClassItem && currentItem is ClassItem && isBaseSurfaceClass(currentItem)
        ) {
            checkClassHeaderChanges(previousItem, currentItem)
            return
        }

        // Check the deprecated status, if it has changed
        val previousDeprecated = previousItem.effectivelyDeprecated
        val currentDeprecated = currentItem.effectivelyDeprecated
        if (
            currentDeprecated != previousDeprecated &&
                currentItem.originallyDeprecated != previousItem.originallyDeprecated
        ) {
            val location =
                if (currentItem.originallyDeprecated)
                    currentItem.modifiers.findAnnotation(JAVA_LANG_DEPRECATED)?.fileLocation
                else null
            fun deprecatedStatus(b: Boolean): String {
                return if (b) "deprecated" else "not deprecated"
            }
            val current = deprecatedStatus(currentDeprecated)
            val previous = deprecatedStatus(previousDeprecated)
            report(
                UNFLAGGED_API,
                currentItem,
                "Changes from $previous to $current must be flagged with @FlaggedApi: ${currentItem.describe()}",
                location = location ?: FileLocation.UNKNOWN,
            )
            // Reporting the same issue on the same Item is pointless as the first report will
            // update the baseline and so suppress the second report so return immediately.
            return
        }

        // Check class kind changes before modifiers so transitions like `abstract class` to
        // `interface` or `final class` to `enum` report a class kind change rather than a
        // modifier change.
        if (
            previousItem is ClassItem &&
                currentItem is ClassItem &&
                checkClassKindChange(previousItem, currentItem)
        ) {
            return
        }

        // Generate the modifiers from the previous API.
        val previousModifiers = normalizeModifiers(previousItem)

        // Generate the modifiers from the current API.
        val currentModifiers = normalizeModifiers(currentItem)

        if (currentModifiers != previousModifiers) {
            report(
                UNFLAGGED_API,
                currentItem,
                "Changes to modifiers, from '$previousModifiers' to '$currentModifiers' must be flagged with @FlaggedApi: ${currentItem.describe()}",
            )
            // Reporting the same issue on the same Item is pointless as the first report will
            // update the baseline and so suppress the second report so return immediately.
            return
        }

        if (previousItem is ClassItem && currentItem is ClassItem) {
            checkClassHeaderChanges(previousItem, currentItem)
        }
    }

    /**
     * Check whether [currentClass] has an unflagged [ClassKind] change relative to [previousClass]
     * and return `true` if [UNFLAGGED_API] was reported.
     *
     * Changing a `final class` with no explicit superclass (`java.lang.Object`) to a `record` is
     * exempted as a compatible transition.
     */
    private fun checkClassKindChange(
        previousClass: ClassItem,
        currentClass: ClassItem,
    ): Boolean {
        val previousClassKind = previousClass.classKind
        val currentClassKind = currentClass.classKind
        if (
            previousClassKind != currentClassKind &&
                !(previousClassKind == ClassKind.CLASS &&
                    currentClassKind == ClassKind.RECORD &&
                    previousClass.modifiers.isFinal &&
                    previousClass.normalizedSuperClassType() == null)
        ) {
            report(
                UNFLAGGED_API,
                currentClass,
                "Changes to class kind, from '${previousClassKind.description}' to '${currentClassKind.description}' must be flagged with @FlaggedApi: ${currentClass.describe()}",
            )
            return true
        }
        return false
    }

    /**
     * Check whether [currentClass] has unflagged changes to its aliased type, type parameter list,
     * superclass, or implemented interfaces relative to [previousClass].
     *
     * For classes belonging to a narrower base surface ([isBaseSurfaceClass]), surface-invariant
     * header properties (`aliasedType`, `typeParameterList`) belong to the base surface lint pass
     * and are skipped here, and superclass or interface differences are reported only when at least
     * one differing supertype references a class outside the base surface.
     *
     * When [useFilteredSupertypes] is `false` (the default for classes visited through
     * `FilteringApiVisitor`), [ClassItem.superClassType] and [ClassItem.interfaceTypes] already
     * reflect the filtered supertypes visible in the current API surface. When `true` (for raw
     * classes looked up directly in the codebase), supertypes are filtered explicitly via
     * [filterReference].
     */
    private fun checkClassHeaderChanges(
        previousClass: ClassItem,
        currentClass: ClassItem,
        useFilteredSupertypes: Boolean = false,
    ) {
        val baseSurfaceClass = isBaseSurfaceClass(currentClass)
        if (!baseSurfaceClass) {
            if (
                !equivalentTypeParameters(
                    previousClass.typeParameterList,
                    currentClass.typeParameterList,
                )
            ) {
                report(
                    UNFLAGGED_API,
                    currentClass,
                    "Changes to type parameters, from '${previousClass.typeParameterList}' to '${currentClass.typeParameterList}' must be flagged with @FlaggedApi: ${currentClass.describe()}",
                )
                return
            }

            if (
                previousClass.classKind == ClassKind.TYPEALIAS &&
                    currentClass.classKind == ClassKind.TYPEALIAS &&
                    !previousClass.aliasedType.equalTo(
                        currentClass.aliasedType,
                        TypeComparator.IGNORE_NULLABILITY,
                    )
            ) {
                report(
                    UNFLAGGED_API,
                    currentClass,
                    "Changes to aliased type, from '${previousClass.aliasedType.toTypeString()}' to '${currentClass.aliasedType.toTypeString()}' must be flagged with @FlaggedApi: ${currentClass.describe()}",
                )
                return
            }
        }

        if (
            previousClass.classKind.allowsExplicitSuperClass ||
                currentClass.classKind.allowsExplicitSuperClass
        ) {
            val previousSuperClass =
                if (previousClass.classKind.allowsExplicitSuperClass) {
                    previousClass.normalizedSuperClassType()
                } else {
                    null
                }
            val currentSuperClass =
                if (!currentClass.classKind.allowsExplicitSuperClass) {
                    null
                } else if (useFilteredSupertypes) {
                    currentClass.filteredSuperClassType(filterReference)?.takeUnless {
                        it.isJavaLangObject()
                    }
                } else {
                    currentClass.normalizedSuperClassType()
                }
            val superClassChanged =
                !previousSuperClass.equalTo(currentSuperClass, TypeComparator.IGNORE_NULLABILITY)
            if (
                superClassChanged &&
                    (!baseSurfaceClass ||
                        previousSuperClass?.let(::referencesClassOutsideBaseSurface) == true ||
                        currentSuperClass?.let(::referencesClassOutsideBaseSurface) == true)
            ) {
                val previousSuperString = previousSuperClass?.toTypeString() ?: JAVA_LANG_OBJECT
                val currentSuperString = currentSuperClass?.toTypeString() ?: JAVA_LANG_OBJECT
                report(
                    UNFLAGGED_API,
                    currentClass,
                    "Changes to superclass, from '$previousSuperString' to '$currentSuperString' must be flagged with @FlaggedApi: ${currentClass.describe()}",
                )
                return
            }
        }

        if (!previousClass.isAnnotationType || !currentClass.isAnnotationType) {
            val previousInterfaces =
                if (previousClass.isAnnotationType) {
                    emptyList()
                } else {
                    previousClass.interfaceTypes
                }
            val currentInterfaces =
                if (currentClass.isAnnotationType) {
                    emptyList()
                } else if (useFilteredSupertypes) {
                    currentClass.filteredInterfaceTypes(filterReference).toList()
                } else {
                    currentClass.interfaceTypes
                }
            val addedInterfaces =
                currentInterfaces.filter { curr ->
                    previousInterfaces.none { prev ->
                        curr.equalTo(prev, TypeComparator.IGNORE_NULLABILITY)
                    }
                }
            val removedInterfaces =
                previousInterfaces.filter { prev ->
                    currentInterfaces.none { curr ->
                        prev.equalTo(curr, TypeComparator.IGNORE_NULLABILITY)
                    }
                }
            if (
                (addedInterfaces.isNotEmpty() || removedInterfaces.isNotEmpty()) &&
                    (!baseSurfaceClass ||
                        addedInterfaces.any(::referencesClassOutsideBaseSurface) ||
                        removedInterfaces.any(::referencesClassOutsideBaseSurface))
            ) {
                val previousInterfacesString = formatInterfaceTypes(previousInterfaces)
                val currentInterfacesString = formatInterfaceTypes(currentInterfaces)
                report(
                    UNFLAGGED_API,
                    currentClass,
                    "Changes to interfaces, from '$previousInterfacesString' to '$currentInterfacesString' must be flagged with @FlaggedApi: ${currentClass.describe()}",
                )
                return
            }
        }
    }

    /**
     * Return this [ClassItem]'s explicit superclass type, normalizing `java.lang.Object` to `null`
     * to match [SignatureWriter].
     */
    private fun ClassItem.normalizedSuperClassType(): ClassTypeItem? =
        superClassType?.takeUnless { it.isJavaLangObject() }

    /**
     * Compare [previous] and [current] type parameter lists for structural equivalence in signature
     * files, normalizing implicit `java.lang.Object` bounds and ignoring nullability and type-use
     * annotations on bounds.
     */
    private fun equivalentTypeParameters(
        previous: TypeParameterList,
        current: TypeParameterList,
    ): Boolean {
        if (previous.size != current.size) return false
        return previous.zip(current).all { (prevParam, currParam) ->
            prevParam.name == currParam.name &&
                prevParam.isReified == currParam.isReified &&
                equivalentBounds(prevParam.normalizedBounds(), currParam.normalizedBounds())
        }
    }

    /** Return this [TypeParameterItem]'s bounds, omitting an implicit single `java.lang.Object`. */
    private fun TypeParameterItem.normalizedBounds(): List<BoundsTypeItem> =
        typeBounds.let { bounds ->
            if (bounds.singleOrNull()?.isJavaLangObject() == true) emptyList() else bounds
        }

    /** Compare two normalized type-bound lists ignoring nullability and type-use annotations. */
    private fun equivalentBounds(
        previousBounds: List<BoundsTypeItem>,
        currentBounds: List<BoundsTypeItem>,
    ): Boolean {
        if (previousBounds.size != currentBounds.size) return false
        return previousBounds.zip(currentBounds).all { (prevBound, currBound) ->
            prevBound.equalTo(currBound, TypeComparator.IGNORE_NULLABILITY)
        }
    }

    /** Format [interfaces] in deterministic sorted order for diagnostic messages. */
    private fun formatInterfaceTypes(interfaces: List<ClassTypeItem>): String =
        interfaces.map { it.toTypeString() }.sorted().joinToString(", ")

    /**
     * Normalize the modifiers for the [Item].
     *
     * This uses the [ModifierListWriter] for signature files as that already has a lot of logic for
     * handling signature files and ultimately it is changes to the signature files that need to be
     * flagged.
     */
    private fun normalizeModifiers(item: Item): String {
        return StringWriter().use { writer ->
            val modifierListWriter =
                ModifierListWriter(
                    writer = writer,
                    config = NORMALIZING_MODIFIER_LIST_WRITER_CONFIG,
                )
            var annotations = item.modifiers.annotations
            SignatureWriter.sdkExtensionApiAnnotationToInherit(item, annotations)?.let {
                inheritedAnnotation ->
                annotations = annotations + inheritedAnnotation
            }
            modifierListWriter.write(item, annotations)
            val normalizedModifiers = writer.toString().trim()
            normalizedModifiers
        }
    }

    companion object {
        /** [ModifierListWriter.Config] suitable for use when normalizing modifiers. */
        private val NORMALIZING_MODIFIER_LIST_WRITER_CONFIG =
            ModifierListWriter.Config(
                target = AnnotationTarget.SIGNATURE_FILE,
                annotationFormatter = AnnotationFormatter.normalizingFormatter(),
                runtimeAnnotationsOnly = false,
                skipNullnessAnnotations = true,
            )
    }
}

/**
 * Checks `@FlaggedApi` usage on newly removed items in the removed (`ApiType.REMOVED`) fragment.
 *
 * When an API is marked for removal via `@RemovedFromApi` alongside an unfinalized (`KEEP` or
 * `REVERT`) `@FlaggedApi` annotation, `SelectedApiUpdater` keeps the item in the core
 * (`ApiType.CORE`) API, where [CoreFlaggedApiLint] checks it. An item enters the removed fragment
 * only when:
 * 1. It is marked with a configured removed annotation (e.g. `@RemovedFromApi`) **without**
 *    `@FlaggedApi`,
 * 2. It is marked with a configured removed annotation alongside a **finalized**
 *    (`ApiFlagAction.FINALIZE`) `@FlaggedApi` annotation, or
 * 3. It is marked with a legacy `@removed` Javadoc tag (which is never gated by `@FlaggedApi`).
 *
 * For items that were present in [oldCodebase] (the previously released core API) and now belong to
 * [removedVariant], this visitor reports [UNFLAGGED_API] on unflagged removals (cases 1 and 3) and
 * validates `@FlaggedApi` literal and exported-flag rules on finalized removals (case 2).
 */
private class RemovedFlaggedApiLint(
    sourceCodebase: Codebase,
    private val oldCodebase: Codebase,
    reporter: Reporter,
    apiFilters: ApiFilters,
    private val removedVariant: ApiVariant,
) : BaseFlaggedApiLint(sourceCodebase, reporter, apiFilters) {
    override fun checkSelectableItem(item: SelectableItem) {
        // ApiSurfacePredicate.forDelta (used by filterEmit) also matches classes and methods via
        // superClassApiVariants when a superclass or required override belongs to the delta.
        // Require `removedVariant` directly in `itemApiVariants` so only items actually removed in
        // this specific API surface delta are checked (excluding base-surface removals when
        // checking an extended surface such as `@SystemApi`).
        if (removedVariant !in item.selectedApi.itemApiVariants) return

        // Only check items that existed in `oldCodebase` (the previously released core API, i.e.
        // `current.txt` rather than `removed.txt`) and are therefore being newly removed in this
        // release:
        // - Brand-new items marked `@RemovedFromApi` or `@removed` that were never released return
        //   `null` and do not require `@FlaggedApi`.
        // - Items that were already removed in an earlier release are absent from `oldCodebase` and
        //   return `null`, avoiding duplicate reports across releases.
        // - `inherit = true` (the default) is preserved so that if both a superclass method and an
        //   overriding subclass method are removed while the subclass itself remains in the API,
        //   the subclass override still matches the inherited superclass method in `oldCodebase`
        //   even when it was elided from the previous signature file.
        Codebase.findPreviouslyReleased(oldCodebase, item) ?: return

        super.checkSelectableItem(item)
    }

    override fun checkHasFlaggedApi(item: SelectableItem) {
        // Cannot flag an implicit constructor directly; its enclosing removed class is checked
        // instead.
        if (item is ConstructorItem && item.isImplicitConstructor) return

        // When a class is removed, `SelectedApiUpdater` propagates removed status to all of its
        // constructors, methods, fields, and nested classes (across all nesting depths). Only
        // report `UnflaggedApi` on the outermost removed class itself rather than flooding every
        // enclosed member and nested class. Checking `ApiVariantSet.ALL_REMOVED` also handles a
        // `@SystemApi` member inside a `@RemovedFromApi @FlaggedApi` public class: because the
        // enclosing public class is already in `public(R)`, the enclosed `@SystemApi` member does
        // not require a separate `@FlaggedApi` annotation.
        if (
            item.containingClass
                ?.selectedApi
                ?.itemApiVariants
                ?.containsAny(ApiVariantSet.ALL_REMOVED) == true
        ) {
            return
        }

        // `SelectedApiUpdater` only gates removal on `@FlaggedApi` when BOTH:
        // 1. The item has a configured removed annotation (`hasRemovedAnnotation() == true`, e.g.
        //    `@RemovedFromApi`), NOT a legacy `@removed` Javadoc tag (`@removed` removes the item
        //    unconditionally regardless of any `@FlaggedApi` annotation), AND
        // 2. `@FlaggedApi` is present directly on `item` itself (`FlaggedApiPredicate.test(item)`),
        //    NOT merely on an enclosing non-removed CORE class (an enclosing class's `@FlaggedApi`
        //    does not gate `@RemovedFromApi` on individual members).
        if (item.selectedApi.hasRemovedAnnotation() && FlaggedApiPredicate.test(item)) {
            return
        }

        report(
            UNFLAGGED_API,
            item,
            "Removed API must be flagged with @FlaggedApi: ${item.describe()}",
        )
    }
}

/**
 * Heuristically converts the given string [literal] into a reference to the equivalent
 * `aconfig`-generated `Flags.java` field.
 *
 * @return a pair of the field reference as Java / Kotlin source, and the referenced field item (if
 *   found in [codebase]); or `null` if the literal cannot be converted.
 */
private fun aconfigFlagLiteralToFieldOrNull(
    codebase: Codebase,
    literal: String,
): Pair<String, FieldItem?>? {
    if (literal.contains('/')) {
        return null
    }
    val parts = literal.split('.')

    val flag = parts.lastOrNull() ?: return null
    val flagField = "FLAG_" + flag.uppercase()
    val pkg = parts.dropLast(1).joinToString(separator = ".")
    val className = "$pkg.Flags"
    val fieldSource = "$className.$flagField"

    val clazzOrNull = codebase.findClass(className)
    val fieldOrNull =
        clazzOrNull?.findField(flagField, includeSuperClasses = true, includeInterfaces = true)
    return fieldSource to fieldOrNull
}

/** [FilterPredicate] that matches items annotated with `@FlaggedApi`. */
private object FlaggedApiPredicate : FilterPredicate() {
    override fun test(t: SelectableItem): Boolean =
        t.modifiers.hasAnnotation { it.qualifiedName == ANDROID_FLAGGED_API }
}
