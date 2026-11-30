/*
 * Copyright (C) 2017 The Android Open Source Project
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

package com.android.tools.metalava.api

import com.android.tools.metalava.manifest.Manifest
import com.android.tools.metalava.manifest.emptyManifest
import com.android.tools.metalava.model.ANDROIDX_REQUIRES_PERMISSION
import com.android.tools.metalava.model.AnnotationItem
import com.android.tools.metalava.model.BaseItemVisitor
import com.android.tools.metalava.model.BaseTypeVisitor
import com.android.tools.metalava.model.ClassItem
import com.android.tools.metalava.model.ClassKind
import com.android.tools.metalava.model.ClassTypeItem
import com.android.tools.metalava.model.Codebase
import com.android.tools.metalava.model.FilterPredicate
import com.android.tools.metalava.model.Item
import com.android.tools.metalava.model.ItemDocumentation
import com.android.tools.metalava.model.MethodItem
import com.android.tools.metalava.model.PackageItem
import com.android.tools.metalava.model.PackageList
import com.android.tools.metalava.model.ParameterItem
import com.android.tools.metalava.model.RecordComponentItem
import com.android.tools.metalava.model.SUPPRESS_COMPATIBILITY_ANNOTATION_QUALIFIED
import com.android.tools.metalava.model.SelectableItem
import com.android.tools.metalava.model.TargetLanguageSet
import com.android.tools.metalava.model.TypeItem
import com.android.tools.metalava.model.api.surface.ApiSurface
import com.android.tools.metalava.model.api.surface.ApiSurfacePredicate
import com.android.tools.metalava.model.api.surface.ApiSurfaces
import com.android.tools.metalava.model.api.surface.ReferenceKind
import com.android.tools.metalava.model.doc.DocContentPredicate
import com.android.tools.metalava.model.hasAnnotation
import com.android.tools.metalava.model.source.SourceParser
import com.android.tools.metalava.model.source.doc.DocContentPredicates
import com.android.tools.metalava.model.value.asString
import com.android.tools.metalava.model.visitors.ApiFilters
import com.android.tools.metalava.model.visitors.ApiFiltersVisitor
import com.android.tools.metalava.permission.getRequiresPermissionProxy
import com.android.tools.metalava.reporter.Issues
import com.android.tools.metalava.reporter.Reporter
import java.io.File
import java.util.Locale

/**
 * The [ApiAnalyzer] is responsible for walking over the various classes and members and compute
 * visibility etc. of the APIs
 */
class ApiAnalyzer(
    private val sourceParser: SourceParser,
    /** The code to analyze */
    private val codebase: Codebase,
    private val reporter: Reporter,
    private val config: Config,
) {

    data class Config(
        val manifest: Manifest = emptyManifest,

        /** Packages to exclude/hide */
        val hidePackages: List<String> = emptyList(),

        /**
         * Packages that we should skip generating even if not hidden; typically only used by tests
         */
        val skipEmitPackages: List<String> = emptyList(),

        /**
         * External annotation files that contain non-inclusion annotations which will appear in the
         * generated API.
         *
         * These will be merged into the codebase.
         */
        val mergeQualifierAnnotations: List<File> = emptyList(),

        /**
         * External annotation files that contain annotations which affect inclusion of items in the
         * API.
         *
         * These will be merged into the codebase.
         */
        val mergeInclusionAnnotations: List<File> = emptyList(),

        /** The API surface name. */
        val apiSurfaceName: String? = null,

        /** The API surface. */
        val apiSurface: ApiSurface = ApiSurfaces.DEFAULT.main,

        /** Configuration for [AnnotationsMerger] instances this needs to create. */
        val annotationsMergerConfig: AnnotationsMerger.Config = AnnotationsMerger.Config(),
    )

    /** All packages in the API */
    private val packages: PackageList = codebase.getPackages()

    fun computeApi() {
        if (codebase.trustedApi()) {
            // The codebase is already an API; no consistency checks to be performed
            return
        }

        skipEmitPackages()

        // Propagate visibility down into individual elements -- if a class is hidden,
        // then the methods and fields are hidden etc
        propagateHiddenRemovedAndDocOnly()
    }

    fun handleFileFacadeClassesAndExperimentalPackages(filterEmit: FilterPredicate) {
        // For classes auto-generated by the Kotlin compiler from a group of top-level functions,
        // if all the top-level functions are marked as experimental then the generated class
        // should also be marked as experimental. For more information, see b/408977387
        addExperimentalAnnotationsToGeneratedClassesIfAllTopLevelItemsExperimental(filterEmit)

        // Mark package as compatibility suppressed if all member classes and child packages
        // are experimental. This is a fix for b/404795417
        suppressPackageIfAllChildrenAreExperimental(filterEmit)
    }

    private fun suppressPackageIfAllChildrenAreExperimental(filterEmit: FilterPredicate) {
        // Sorting the packages in descending order by name length ensures that child
        // packages are processed first, which allows processing packages from bottom-up
        // and prevents the need for recursion and more complicated logic
        packages.packages
            .sortedByDescending { it.qualifiedName().length }
            .forEach { pkg ->
                if (packageContainsOnlyExperimentalItems(pkg, filterEmit)) {
                    val newSuppressCompatibilityAnnotation =
                        AnnotationItem.createMarkerAnnotation(
                            codebase,
                            SUPPRESS_COMPATIBILITY_ANNOTATION_QUALIFIED,
                        )
                    pkg.mutateModifiers { this.addAnnotation(newSuppressCompatibilityAnnotation) }
                }
            }
    }

    /**
     * Mark a package as compatibility suppressed if all contained classes and packages are also
     * compatibility suppressed.
     */
    private fun packageContainsOnlyExperimentalItems(
        pkg: PackageItem,
        filterEmit: FilterPredicate,
    ): Boolean {
        val classesToExamine = pkg.topLevelClasses().filter { filterEmit.test(it) }
        val areAllClassesExperimental =
            classesToExamine.all { topLevelClass -> topLevelClass.isCompatibilitySuppressed() }

        val packagesToExamine = pkg.childPackages().filter { filterEmit.test(it) }
        val areAllSubPackagesExperimental =
            packagesToExamine.all { childPackage -> childPackage.isCompatibilitySuppressed() }

        return (areAllClassesExperimental && areAllSubPackagesExperimental) &&
            !(classesToExamine.isEmpty() && packagesToExamine.isEmpty())
    }

    private fun addExperimentalAnnotationsToGeneratedClassesIfAllTopLevelItemsExperimental(
        filterEmit: FilterPredicate
    ) {
        // make sure that all the methods, properties, and fields in a class are marked with a
        // suppress compatibility annotation, and that the class itself doesn't have any suppress
        // compatibility annotations
        codebase.getTopLevelClassesFromSource().forEach { cls ->
            if (
                cls.isFileFacade &&
                    cls.modifiers.annotations().none { it.isSuppressCompatibilityAnnotation() } &&
                    cls.emit &&
                    allEmittableItemsHaveExperimentalAnnotations(cls.methods(), filterEmit) &&
                    allEmittableItemsHaveExperimentalAnnotations(cls.fields(), filterEmit) &&
                    allEmittableItemsHaveExperimentalAnnotations(cls.properties(), filterEmit)
            ) {
                // add a suppress compatibility annotation to the class

                val newSuppressCompatibilityAnnotation =
                    AnnotationItem.createMarkerAnnotation(
                        codebase,
                        SUPPRESS_COMPATIBILITY_ANNOTATION_QUALIFIED,
                    )
                cls.mutateModifiers { this.addAnnotation(newSuppressCompatibilityAnnotation) }
            }
        }
    }

    private fun allEmittableItemsHaveExperimentalAnnotations(
        items: List<SelectableItem>,
        filterEmit: FilterPredicate
    ): Boolean {
        return items
            .filter { filterEmit.test(it) }
            .all { item ->
                item.modifiers.annotations().any { it.isSuppressCompatibilityAnnotation() }
            }
    }

    /**
     * Inherit hidden aspects of the API.
     *
     * @param filterEmit determines which [SelectableItem] are part of the target API surface.
     * @param filterReference determines which [SelectableItem]s are part of the target API surface
     *   or any API surface it extends.
     */
    fun inheritHiddenAspects(
        filterEmit: FilterPredicate,
        filterReference: FilterPredicate,
    ) {
        val hiddenAspectsInheritor =
            HiddenAspectsInheritor(
                codebase,
                filterEmit,
                filterReference,
            )
        hiddenAspectsInheritor.inheritHiddenAspects()
    }

    /** Apply package filters listed in [Config.skipEmitPackages] */
    private fun skipEmitPackages() {
        for (pkgName in config.skipEmitPackages) {
            val pkg = codebase.findPackage(pkgName) ?: continue
            pkg.emit = false
        }
    }

    /**
     * Merge in external qualifier annotations (i.e. ones intended to be included in the API written
     * from all configured sources).
     */
    fun mergeExternalQualifierAnnotations() {
        val mergeQualifierAnnotations = config.mergeQualifierAnnotations
        if (mergeQualifierAnnotations.isNotEmpty()) {
            AnnotationsMerger(sourceParser, codebase, reporter, config.annotationsMergerConfig)
                .mergeQualifierAnnotationsFromFiles(mergeQualifierAnnotations)
        }
    }

    /** Merge in external show/hide annotations from all configured sources */
    fun mergeExternalInclusionAnnotations() {
        val mergeInclusionAnnotations = config.mergeInclusionAnnotations
        if (mergeInclusionAnnotations.isNotEmpty()) {
            AnnotationsMerger(sourceParser, codebase, reporter, config.annotationsMergerConfig)
                .mergeInclusionAnnotationsFromFiles(mergeInclusionAnnotations)
        }
    }

    /**
     * Propagate the hidden flag down into individual elements -- if a class is hidden, then the
     * methods and fields are hidden etc
     */
    private fun propagateHiddenRemovedAndDocOnly() {
        // Create a visitor to propagate hidden and docOnly from the containing package onto the top
        // level classes and then propagate them, and removed status, down onto the nested classes
        // and members.
        val visitor =
            object :
                BaseItemVisitor(
                    preserveClassNesting = true,
                    // Only SelectableItems can have variantSelectors.
                    visitParameterItems = false,
                    // RecordComponentItems need to be checked to see if they are hidden.
                    visitRecordComponentItems = true,
                ) {
                // BaseItemVisitor skips packages with emit = false, but visits all classes in an
                // emitted package regardless of ClassItem.emit. If a non-emitted class (e.g. from
                // the source path or classpath) in an emitted package has already been resolved, or
                // if an item does not have API visibility (e.g. private, package-private, or
                // non-@PublishedApi internal), skip it so that its nested classes, members, and
                // record components are not traversed, selectedApi is not unnecessarily initialized
                // on them, and issues are not reported on non-emitted classes.
                override fun skip(item: SelectableItem) =
                    !item.emit || !item.modifiers.hasApiVisibility()

                override fun visitSelectableItem(item: SelectableItem) {
                    // Make sure that the SelectedApi has been initialized for all items.
                    item.selectedApi
                }

                override fun visitRecordComponentItem(component: RecordComponentItem) {
                    val codebase = component.codebase

                    // Check to see whether this has any hide annotations. This is necessary as
                    // RecordComponentItem is not a SelectableItem.
                    val hasHideAnnotations =
                        component.modifiers.hasAnnotation(AnnotationItem::isHideAnnotation)
                    if (hasHideAnnotations) {
                        codebase.reporter.report(
                            Issues.HIDING_RECORD_COMPONENT,
                            component,
                            "Cannot hide ${component.describe()} as record components are an indivisible part of a record class"
                        )
                    }
                }
            }

        codebase.accept(visitor)
    }

    private fun checkSystemPermissions(method: MethodItem) {
        val annotation = method.modifiers.findAnnotation(ANDROIDX_REQUIRES_PERMISSION)
        var hasAnnotation = false

        val requiresPermissionProxy = annotation?.getRequiresPermissionProxy(method)
        if (requiresPermissionProxy != null) {
            hasAnnotation = true
            val values = requiresPermissionProxy.permissionValues
            val any = requiresPermissionProxy.any

            val system = ArrayList<String>()
            val nonSystem = ArrayList<String>()
            val missing = ArrayList<String>()
            for (value in values) {
                val permission = value.asString() ?: continue
                val level = config.manifest.getPermissionLevel(permission)
                if (level == null) {
                    if (any) {
                        missing.add(permission)
                        continue
                    }

                    reporter.report(
                        Issues.REQUIRES_SYSTEM_PERMISSION,
                        method,
                        "Permission '$permission' is not defined by manifest ${config.manifest}."
                    )
                    continue
                }
                if (
                    level.contains("normal") ||
                        level.contains("dangerous") ||
                        level.contains("ephemeral")
                ) {
                    nonSystem.add(permission)
                } else {
                    system.add(permission)
                }
            }
            if (any && missing.size == values.size) {
                reporter.report(
                    Issues.REQUIRES_SYSTEM_PERMISSION,
                    method,
                    "None of the permissions ${missing.joinToString()} are defined by manifest " +
                        "${config.manifest}."
                )
            }

            if (system.isEmpty() && nonSystem.isEmpty()) {
                hasAnnotation = false
            } else if (any && nonSystem.isNotEmpty() || !any && system.isEmpty()) {
                reporter.report(
                    Issues.REQUIRES_SYSTEM_PERMISSION,
                    method,
                    "Method '" +
                        method.name() +
                        "' must be protected with a system permission; it currently" +
                        " allows non-system callers holding " +
                        nonSystem.toString()
                )
            }
        }

        if (!hasAnnotation) {
            reporter.report(
                Issues.REQUIRES_SYSTEM_PERMISSION,
                method,
                "Method '" + method.name() + "' must be protected with a system permission."
            )
        }
    }

    fun performChecks() {
        if (codebase.trustedApi()) {
            // The codebase is already an API; no consistency checks to be performed
            return
        }

        val checkSystemPermissions =
            !reporter.isSuppressed(Issues.REQUIRES_SYSTEM_PERMISSION) &&
                config.apiSurfaceName == "system" &&
                !config.manifest.isEmpty()

        val apiFilters =
            ApiFilters(
                    reference = ApiSurfacePredicate.wholeCoreApi(codebase.apiSurfaces.main),
                )
                // Don't run checks on elements that only exist in bytecode.
                .forTargetLanguages(TargetLanguageSet.SOURCE)

        codebase.accept(
            object :
                ApiFiltersVisitor(
                    apiFilters = apiFilters,
                    visitParameterItems = false,
                ) {
                /**
                 * Visit all [SelectableItem]s, i.e. all [Item]s apart from [ParameterItem]s.
                 *
                 * None of the checks in this apply to [ParameterItem]. The deprecation checks do
                 * not apply as there is no way to provide an `@deprecation` tag in Javadoc for
                 * parameters. The unhidden showability annotation check ('UnhiddemSystemApi`) does
                 * not apply as you cannot annotate a [ParameterItem] with a showability annotation.
                 */
                override fun visitSelectableItem(item: SelectableItem) {
                    if (
                        // If comments aren't read, don't try checking documentation
                        codebase.config.allowReadingComments &&

                            // Only check items that are directly marked as deprecated (by a
                            // @Deprecated annotation or @deprecated doc tag).
                            item.originallyDeprecated &&

                            // If the containing class is already deprecated then its members and
                            // nested classes are effectively deprecated too and the reason is
                            // documented on the containing class, so do not require a redundant
                            // @deprecated doc tag on each of them.
                            item.containingClass()?.effectivelyDeprecated != true &&

                            // Check whether the item's documentation (or inherited documentation
                            // for an overriding method) contains a @deprecated doc tag.
                            !item.documentationContainsDeprecated() &&

                            // Don't warn about this in Kotlin; the Kotlin deprecation annotation
                            // includes deprecation messages (unlike java.lang.Deprecated which has
                            // no attributes). Instead, these are added to the documentation by the
                            // [DocAnalyzer].
                            !item.isKotlin()
                    ) {
                        reporter.report(
                            Issues.DEPRECATION_MISMATCH,
                            item,
                            "${item.toString().capitalize()}: @Deprecated annotation (present) and @deprecated doc tag (not present) do not match"
                        )
                        // TODO: Check opposite (doc tag but no annotation)
                    }
                }

                override fun visitClass(cls: ClassItem) {
                    if (checkSystemPermissions) {
                        // Look for Android @SystemApi exposed outside the normal SDK; we require
                        // that they're protected with a system permission.
                        // Also flag @SystemApi apis not annotated with @hide.

                        // This class is a system service if it's annotated with @SystemService,
                        // or if it's android.content.pm.PackageManager
                        if (
                            cls.modifiers.isAnnotatedWith("android.annotation.SystemService") ||
                                cls.qualifiedName() == "android.content.pm.PackageManager"
                        ) {
                            // Check permissions on system services
                            for (method in cls.filteredMethods(filterEmit)) {
                                checkSystemPermissions(method)
                            }
                        }
                    }
                }
            }
        )
    }

    fun handleStripping() {
        if (codebase.trustedApi()) {
            // The codebase is already an API; no consistency checks to be performed
            return
        }

        val notStrippable = ApiContents.computeContents(codebase)
        // Cache the reference strategy to check whether each class in `notStrippable` is a valid
        // code reference in the target API surface.
        val referenceStrategy = codebase.apiSurfaces.referenceStrategy

        // Check all classes that are valid code references in the API surface for hidden or
        // otherwise unavailable abstract methods that would prevent third-party subclasses or
        // implementations from compiling.
        for (cl in notStrippable) {
            val effectiveCl = cl.effectiveClassForStripping()
            if (referenceStrategy.isValidReference(null, cl, ReferenceKind.CODE)) {
                val publiclyConstructable =
                    !effectiveCl.modifiers.isSealed() &&
                        cl.constructors().any { it.isApiCandidate() }
                for (m in
                // Don't run checks on elements that only exist in bytecode.
                cl.methods().filter { it.targetLanguages != TargetLanguageSet.BYTECODE_ONLY }) {
                    val effectiveM = (m.selectedApi.revertItem as? MethodItem) ?: m
                    if (!m.isApiCandidate()) {
                        if (publiclyConstructable && effectiveM.modifiers.isAbstract()) {
                            reporter.report(
                                Issues.HIDDEN_ABSTRACT_METHOD,
                                m,
                                "${m.name()} cannot be hidden and abstract when " +
                                    "${cl.simpleName()} has a visible constructor, in case a " +
                                    "third-party attempts to subclass it."
                            )
                        } else if (
                            effectiveCl.classKind == ClassKind.INTERFACE &&
                                !effectiveCl.modifiers.isSealed() &&
                                effectiveM.modifiers.isAbstract()
                        ) {
                            reporter.report(
                                Issues.HIDDEN_ABSTRACT_METHOD_IN_INTERFACE,
                                m,
                                "${m.name()} cannot be hidden and abstract when " +
                                    "${cl.simpleName()} is a non-sealed interface, in case a " +
                                    "third-party attempts to subclass it."
                            )
                        }
                        continue
                    }
                    if (effectiveM.originallyDeprecated) {
                        // don't bother reporting deprecated methods unless they are public and
                        // explicitly marked as deprecated.
                        reporter.report(
                            Issues.DEPRECATED,
                            m,
                            "Method " + cl.qualifiedName() + "." + m.name() + " is deprecated"
                        )
                    }

                    checkTypeReferencesDeprecated(effectiveM.returnType(), m, cl, "Return type")
                    for (p in effectiveM.parameters()) {
                        checkTypeReferencesDeprecated(p.type(), m, cl, "Parameter")
                    }
                }

                if (!cl.isEffectivelyDeprecatedForStripping()) {
                    val s = cl.effectiveSuperClass()
                    if (s?.isEffectivelyDeprecatedForStripping() == true) {
                        reporter.report(
                            Issues.EXTENDS_DEPRECATED,
                            cl,
                            "Extending deprecated super class $s from ${cl.qualifiedName()}: this class should also be deprecated"
                        )
                    }

                    for (t in cl.effectiveInterfaceTypes()) {
                        if (
                            t.resolveClass(codebase)?.isEffectivelyDeprecatedForStripping() == true
                        ) {
                            reporter.report(
                                Issues.EXTENDS_DEPRECATED,
                                cl,
                                "Implementing interface of deprecated type $t in ${cl.qualifiedName()}: this class should also be deprecated"
                            )
                        }
                    }
                }
            } else if (effectiveCl.originallyDeprecated) {
                // not hidden, but deprecated
                reporter.report(Issues.DEPRECATED, cl, "Class ${cl.qualifiedName()} is deprecated")
            }
        }
    }

    /** Resolve the effective post-revert [ClassItem] for stripping checks on this class. */
    private fun ClassItem.effectiveClassForStripping(): ClassItem =
        (selectedApi.revertItem as? ClassItem) ?: this

    /**
     * Compute whether this item is effectively deprecated after accounting for any `@FlaggedApi`
     * reversion on itself or its enclosing classes/properties.
     */
    private fun SelectableItem.isEffectivelyDeprecatedForStripping(): Boolean =
        when (this) {
            is ClassItem -> {
                val effective = effectiveClassForStripping()
                effective.originallyDeprecated ||
                    containingClass()?.isEffectivelyDeprecatedForStripping() == true
            }
            is MethodItem -> {
                val effective = (selectedApi.revertItem as? MethodItem) ?: this
                effective.originallyDeprecated ||
                    containingClass().isEffectivelyDeprecatedForStripping() ||
                    property
                        ?.takeIf { !it.selectedApi.revert || it.selectedApi.revertItem != null }
                        ?.isEffectivelyDeprecatedForStripping() == true
            }
            else -> {
                val effective = selectedApi.revertItem ?: this
                effective.originallyDeprecated ||
                    containingClass()?.isEffectivelyDeprecatedForStripping() == true
            }
        }

    /** Checks if the type (method parameter or return type) references a deprecated class. */
    private fun checkTypeReferencesDeprecated(
        type: TypeItem,
        containingMethod: MethodItem,
        containingClass: ClassItem,
        usage: String
    ) {
        if (!containingMethod.isEffectivelyDeprecatedForStripping()) {
            type.accept(
                object : BaseTypeVisitor() {
                    override fun visitClassType(classType: ClassTypeItem) {
                        if (
                            classType
                                .resolveClass(codebase)
                                ?.isEffectivelyDeprecatedForStripping() == true
                        ) {
                            reporter.report(
                                Issues.REFERENCES_DEPRECATED,
                                containingMethod,
                                "$usage references deprecated type $classType in ${containingClass.qualifiedName()}.${containingMethod.name()}(): this method should also be deprecated"
                            )
                        }
                    }
                }
            )
        }
    }
}

private fun String.capitalize(): String {
    return this.replaceFirstChar {
        if (it.isLowerCase()) {
            it.titlecase(Locale.getDefault())
        } else {
            it.toString()
        }
    }
}

/**
 * Whether documentation for the [Item] has the `@deprecated` tag -- for inherited methods, this
 * also looks at any inherited documentation.
 */
private fun SelectableItem.documentationContainsDeprecated(): Boolean {
    val documentation = this.documentation ?: return false
    if (documentation.hasBlockTagOfType("deprecated")) return true
    if (this !is MethodItem) return false
    if (!documentation.requiresSourceComment() || documentation.containsInheritDocTag()) {
        return superMethods().any { it.documentationContainsDeprecated() }
    }
    return false
}

/** Check for an `inheritDoc`. */
private fun ItemDocumentation.containsInheritDocTag(): Boolean =
    check(CONTAINS_INHERIT_DOC_TAG_PREDICATE)

/**
 * A [DocContentPredicate] that will check for the presence of `{@inheritDoc}` in the documentation.
 */
private val CONTAINS_INHERIT_DOC_TAG_PREDICATE =
    DocContentPredicates.containsInlineTag("inheritDoc")
