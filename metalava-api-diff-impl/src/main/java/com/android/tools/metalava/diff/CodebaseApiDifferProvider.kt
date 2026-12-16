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

package com.android.tools.metalava.diff

import com.android.tools.metalava.api.diff.ApiAnnotationChange
import com.android.tools.metalava.api.diff.ApiAnnotationChanges
import com.android.tools.metalava.api.diff.ApiClassChange
import com.android.tools.metalava.api.diff.ApiClassDiffStats
import com.android.tools.metalava.api.diff.ApiConstructorChange
import com.android.tools.metalava.api.diff.ApiDiffContext
import com.android.tools.metalava.api.diff.ApiDiffListener
import com.android.tools.metalava.api.diff.ApiDiffOptions
import com.android.tools.metalava.api.diff.ApiDiffSummary
import com.android.tools.metalava.api.diff.ApiDifferProvider
import com.android.tools.metalava.api.diff.ApiDocChange
import com.android.tools.metalava.api.diff.ApiDocumentation
import com.android.tools.metalava.api.diff.ApiFieldChange
import com.android.tools.metalava.api.diff.ApiInheritanceChange
import com.android.tools.metalava.api.diff.ApiInheritanceChangeKind
import com.android.tools.metalava.api.diff.ApiMethodChange
import com.android.tools.metalava.api.diff.ApiModifierChanges
import com.android.tools.metalava.api.diff.ApiPackageChange
import com.android.tools.metalava.api.diff.ApiPackageDiffStats
import com.android.tools.metalava.api.diff.ApiParameterChange
import com.android.tools.metalava.api.diff.ApiPropertyChange
import com.android.tools.metalava.api.diff.ApiTypeAliasChange
import com.android.tools.metalava.api.model.ApiAnnotation
import com.android.tools.metalava.api.model.ApiCallable
import com.android.tools.metalava.api.model.ApiClassType
import com.android.tools.metalava.api.model.ApiCodebase
import com.android.tools.metalava.api.model.ApiConstructor
import com.android.tools.metalava.api.model.ApiField
import com.android.tools.metalava.api.model.ApiItem
import com.android.tools.metalava.api.model.ApiMethod
import com.android.tools.metalava.api.model.ApiModifier
import com.android.tools.metalava.api.model.ApiModifiers
import com.android.tools.metalava.api.model.ApiNullability
import com.android.tools.metalava.api.model.ApiParameter
import com.android.tools.metalava.api.model.ApiProperty
import com.android.tools.metalava.api.model.ApiTargetLanguage
import com.android.tools.metalava.api.model.ApiType
import com.android.tools.metalava.api.model.ApiTypeAlias
import com.android.tools.metalava.api.model.ApiVisibility
import com.android.tools.metalava.api.reporter.ApiDiagnostic
import com.android.tools.metalava.api.reporter.ApiIssue
import com.android.tools.metalava.model.AnnotationItem
import com.android.tools.metalava.model.ArrayTypeItem
import com.android.tools.metalava.model.CallableItem
import com.android.tools.metalava.model.ClassItem
import com.android.tools.metalava.model.ClassKind
import com.android.tools.metalava.model.ClassTypeItem
import com.android.tools.metalava.model.Codebase
import com.android.tools.metalava.model.ConstructorItem
import com.android.tools.metalava.model.FieldItem
import com.android.tools.metalava.model.InheritableItem
import com.android.tools.metalava.model.Item
import com.android.tools.metalava.model.JAVA_LANG_DEPRECATED
import com.android.tools.metalava.model.JAVA_LANG_OBJECT
import com.android.tools.metalava.model.LambdaTypeItem
import com.android.tools.metalava.model.MethodItem
import com.android.tools.metalava.model.ModelIssues
import com.android.tools.metalava.model.PackageItem
import com.android.tools.metalava.model.ParameterItem
import com.android.tools.metalava.model.PrimitiveTypeItem
import com.android.tools.metalava.model.PropertyItem
import com.android.tools.metalava.model.SelectableItem
import com.android.tools.metalava.model.TypeItem
import com.android.tools.metalava.model.TypeParameterItem
import com.android.tools.metalava.model.VariableTypeItem
import com.android.tools.metalava.model.WildcardTypeItem
import com.android.tools.metalava.model.asApiTypeAlias
import com.android.tools.metalava.model.comparison.CodebaseComparator
import com.android.tools.metalava.model.comparison.ComparisonVisitor
import com.android.tools.metalava.model.parser.ParseException
import com.android.tools.metalava.model.toTargetLanguage
import com.android.tools.metalava.model.unwrapClassItem
import com.android.tools.metalava.model.value.ConstantValue
import com.android.tools.metalava.model.value.ValueProviderException
import com.android.tools.metalava.reporter.DefaultApiDiagnostic
import com.android.tools.metalava.reporter.DefaultReportFormatter
import com.android.tools.metalava.reporter.FileLocation
import com.android.tools.metalava.reporter.Report
import com.android.tools.metalava.reporter.toApiIssue
import com.android.tools.metalava.reporter.toApiSeverity
import java.io.PrintWriter
import java.io.StringWriter
import java.util.Collections
import java.util.IdentityHashMap
import java.util.function.Consumer
import java.util.function.Predicate

/**
 * [ApiDifferProvider] implementation backed by [CodebaseComparator].
 *
 * Registered via `META-INF/services/com.android.tools.metalava.api.diff.ApiDifferProvider`.
 */
class CodebaseApiDifferProvider : ApiDifferProvider {
    override fun diff(
        oldCodebase: ApiCodebase,
        newCodebase: ApiCodebase,
        options: ApiDiffOptions,
        listener: ApiDiffListener,
    ) {
        val old =
            oldCodebase as? Codebase
                ?: throw IllegalArgumentException(
                    "Unsupported oldCodebase implementation: ${oldCodebase.javaClass.name}"
                )
        val new =
            newCodebase as? Codebase
                ?: throw IllegalArgumentException(
                    "Unsupported newCodebase implementation: ${newCodebase.javaClass.name}"
                )

        val context = CodebaseApiDiffContext(old, new, options.oldApiName, options.newApiName)
        listener.onDiffStart(context)

        val engine = DiffEngine(options, context, listener)
        CodebaseComparator.compare(
            visitor = engine,
            old = old,
            new = new,
            requiredTargetLanguage = options.requiredTargetLanguage?.toTargetLanguage(),
            resolveInheritedMembers = options.shouldTrackInheritedMembers,
            separateTypeAliases = true,
        )

        listener.onDiffEnd(engine.buildSummary())
    }
}

/** Sentinel cached in [CodebaseApiDiffContext] when an item has no rendered documentation. */
private val NO_DOCUMENTATION = Any()

/** Concrete [ApiDocumentation] wrapper backed by rendered documentation text. */
private class SimpleApiDocumentation(override val text: String) : ApiDocumentation

/**
 * [ApiDiffContext] backed by the two Metalava [Codebase] instances being diffed.
 *
 * Duplicates `ItemDocumentation` before printing so live source-backed documentation objects are
 * never mutated in place, and caches rendered results per [SelectableItem] for the duration of the
 * diff run.
 */
private class CodebaseApiDiffContext(
    private val oldCodebase: Codebase,
    private val newCodebase: Codebase,
    override val oldApiName: String,
    override val newApiName: String,
) : ApiDiffContext {
    private val documentationCache = IdentityHashMap<SelectableItem, Any>()

    override fun documentationFor(item: ApiItem): ApiDocumentation? {
        val resolved = (item as? ApiTypeAlias)?.unwrapClassItem() ?: item
        if (
            resolved !is Item ||
                (resolved.codebase !== oldCodebase && resolved.codebase !== newCodebase)
        ) {
            throw IllegalArgumentException(
                "Item does not belong to either codebase being diffed: ${item.itemDescription}"
            )
        }
        val selectable = resolved as? SelectableItem ?: return null
        val cached = documentationCache[selectable]
        if (cached != null) {
            return cached as? ApiDocumentation
        }
        val rendered = renderDocumentation(selectable)
        documentationCache[selectable] = rendered ?: NO_DOCUMENTATION
        return rendered
    }

    /** Duplicates and renders [selectable]'s documentation without mutating the live model. */
    private fun renderDocumentation(selectable: SelectableItem): ApiDocumentation? {
        val doc = selectable.documentation ?: return null
        val writer = StringWriter()
        PrintWriter(writer).use { doc.duplicate(selectable).print(it) }
        val text = writer.toString()
        return if (isEmptyDocComment(text)) null else SimpleApiDocumentation(text)
    }
}

/**
 * Returns `true` when [text] is blank or an empty Javadoc shell (such as `"/** */\n"` emitted by
 * `AbstractItemDocumentation.print()` after stripping `@hide`/`@doconly`/`@removed` tags).
 */
private fun isEmptyDocComment(text: String): Boolean {
    val trimmed = text.trim()
    if (trimmed.isEmpty() || trimmed == "/**/") return true
    if (trimmed.length < 5 || !trimmed.startsWith("/**") || !trimmed.endsWith("*/")) {
        return false
    }
    for (i in 3 until trimmed.length - 2) {
        val ch = trimmed[i]
        if (!ch.isWhitespace() && ch != '*') return false
    }
    return true
}

/** Buffered class-level event within a matched package, emitted flat in `fullName` order. */
private sealed class ClassEvent(val fullName: String) {
    class Removed(val oldClass: ClassItem) : ClassEvent(oldClass.fullName)

    class Added(val newClass: ClassItem) : ClassEvent(newClass.fullName)

    class Changed(
        val oldClass: ClassItem,
        val newClass: ClassItem,
        val change: ApiClassChange,
        val stats: ApiClassDiffStats,
        val removedConstructors: List<ApiConstructor>,
        val addedConstructors: List<ApiConstructor>,
        val changedConstructors: List<ChangedMember<ApiConstructor, ApiConstructorChange>>,
        val removedMethods: List<ApiMethod>,
        val addedMethods: List<ApiMethod>,
        val changedMethods: List<ChangedMember<ApiMethod, ApiMethodChange>>,
        val removedProperties: List<ApiProperty>,
        val addedProperties: List<ApiProperty>,
        val changedProperties: List<ChangedMember<ApiProperty, ApiPropertyChange>>,
        val removedFields: List<ApiField>,
        val addedFields: List<ApiField>,
        val changedFields: List<ChangedMember<ApiField, ApiFieldChange>>,
    ) : ClassEvent(newClass.fullName)
}

/** Buffered typealias-level event within a matched package, emitted in `fullName` order. */
private sealed class TypeAliasEvent(val fullName: String) {
    class Removed(val oldTypeAlias: ApiTypeAlias) : TypeAliasEvent(oldTypeAlias.fullName)

    class Added(val newTypeAlias: ApiTypeAlias) : TypeAliasEvent(newTypeAlias.fullName)

    class Changed(
        val oldTypeAlias: ApiTypeAlias,
        val newTypeAlias: ApiTypeAlias,
        val change: ApiTypeAliasChange,
    ) : TypeAliasEvent(newTypeAlias.fullName)
}

/** Buffered pair of matched members and their computed change object. */
private data class ChangedMember<M, C>(val oldMember: M, val newMember: M, val change: C)

/** Buffered state for the currently visited matched package. */
private class PackageFrame(
    val oldPackage: PackageItem,
    val newPackage: PackageItem,
    val change: ApiPackageChange,
) {
    var oldClassCount = 0
    var newClassCount = 0
    var oldTypeAliasCount = 0
    var newTypeAliasCount = 0
    val classEvents = mutableListOf<ClassEvent>()
    val typeAliasEvents = mutableListOf<TypeAliasEvent>()
}

/** Buffered state for a currently visited matched class. */
private class ClassFrame(
    val oldClass: ClassItem,
    val newClass: ClassItem,
    val change: ApiClassChange,
) {
    var oldLocalMemberCount = 0
    var newLocalMemberCount = 0
    val removedConstructors = mutableListOf<ConstructorItem>()
    val addedConstructors = mutableListOf<ConstructorItem>()
    val changedConstructors = mutableListOf<ChangedMember<ApiConstructor, ApiConstructorChange>>()
    val removedMethods = mutableListOf<MethodItem>()
    val addedMethods = mutableListOf<MethodItem>()
    val changedMethods = mutableListOf<ChangedMember<ApiMethod, ApiMethodChange>>()
    val removedProperties = mutableListOf<PropertyItem>()
    val addedProperties = mutableListOf<PropertyItem>()
    val changedProperties = mutableListOf<ChangedMember<ApiProperty, ApiPropertyChange>>()
    val removedFields = mutableListOf<FieldItem>()
    val addedFields = mutableListOf<FieldItem>()
    val changedFields = mutableListOf<ChangedMember<ApiField, ApiFieldChange>>()
}

/** [ComparisonVisitor] translating Metalava comparison events into [ApiDiffListener] callbacks. */
private class DiffEngine(
    private val options: ApiDiffOptions,
    private val context: ApiDiffContext,
    private val listener: ApiDiffListener,
) : ComparisonVisitor() {
    private val valueEvaluator = DiffValueEvaluator(options)
    private var activePackage: PackageFrame? = null
    private val classStack = ArrayDeque<ClassFrame?>()

    private var oldPackageCount = 0
    private var newPackageCount = 0
    private var packagesRemoved = 0
    private var packagesAdded = 0
    private var packagesChanged = 0
    private var changedPackagePdiffSum = 0.0

    private var classesRemoved = 0
    private var classesAdded = 0
    private var classesChanged = 0

    private var typeAliasesRemoved = 0
    private var typeAliasesAdded = 0
    private var typeAliasesChanged = 0

    private var constructorsRemoved = 0
    private var constructorsAdded = 0
    private var constructorsChanged = 0

    private var methodsRemoved = 0
    private var methodsAdded = 0
    private var methodsChanged = 0

    private var propertiesRemoved = 0
    private var propertiesAdded = 0
    private var propertiesChanged = 0

    private var fieldsRemoved = 0
    private var fieldsAdded = 0
    private var fieldsChanged = 0

    override fun removedPackageItem(old: PackageItem, from: PackageItem?) {
        if (!matchesPackage(old)) return
        val classes = collectPackageClasses(old)
        val typeAliases = collectPackageTypeAliases(old)
        if (classes.isEmpty() && typeAliases.isEmpty()) return
        oldPackageCount++
        packagesRemoved++
        listener.onRemovedPackageStart(old)
        for (cls in classes) {
            listener.onRemovedClass(cls)
        }
        for (alias in typeAliases) {
            listener.onRemovedTypeAlias(alias)
        }
        listener.onRemovedPackageEnd(old)
    }

    override fun addedPackageItem(new: PackageItem) {
        if (!matchesPackage(new)) return
        val classes = collectPackageClasses(new)
        val typeAliases = collectPackageTypeAliases(new)
        if (classes.isEmpty() && typeAliases.isEmpty()) return
        newPackageCount++
        packagesAdded++
        listener.onAddedPackageStart(new)
        for (cls in classes) {
            listener.onAddedClass(cls)
        }
        for (alias in typeAliases) {
            listener.onAddedTypeAlias(alias)
        }
        listener.onAddedPackageEnd(new)
    }

    override fun comparePackageItems(old: PackageItem, new: PackageItem) {
        if (!matchesPackage(old)) {
            activePackage = null
            return
        }
        val oldIncluded = hasIncludedClassesOrTypeAliases(old)
        val newIncluded = hasIncludedClassesOrTypeAliases(new)
        when {
            !oldIncluded && !newIncluded -> activePackage = null
            oldIncluded && !newIncluded -> {
                activePackage = null
                removedPackageItem(old, null)
            }
            !oldIncluded && newIncluded -> {
                activePackage = null
                addedPackageItem(new)
            }
            else -> activePackage = PackageFrame(old, new, diffPackage(old, new))
        }
    }

    override fun afterComparePackageItems(old: PackageItem, new: PackageItem) {
        val frame = activePackage ?: return
        activePackage = null
        val hasDeclarationChanges = frame.change.hasDeclarationChanges()
        oldPackageCount++
        newPackageCount++
        if (
            !hasDeclarationChanges && frame.classEvents.isEmpty() && frame.typeAliasEvents.isEmpty()
        ) {
            return
        }

        frame.classEvents.sortBy { it.fullName }
        frame.typeAliasEvents.sortBy { it.fullName }

        var pkgClassesRemoved = 0
        var pkgClassesAdded = 0
        var pkgClassesChanged = 0
        var changedClassPdiffSum = 0.0

        var pkgTypeAliasesRemoved = 0
        var pkgTypeAliasesAdded = 0
        var pkgTypeAliasesChanged = 0

        listener.onChangedPackageStart(frame.oldPackage, frame.newPackage, frame.change)
        for (event in frame.classEvents) {
            when (event) {
                is ClassEvent.Removed -> {
                    pkgClassesRemoved++
                    listener.onRemovedClass(event.oldClass)
                }
                is ClassEvent.Added -> {
                    pkgClassesAdded++
                    listener.onAddedClass(event.newClass)
                }
                is ClassEvent.Changed -> {
                    pkgClassesChanged++
                    changedClassPdiffSum += event.stats.percentDifference / 100.0
                    emitChangedClass(event)
                }
            }
        }
        for (event in frame.typeAliasEvents) {
            when (event) {
                is TypeAliasEvent.Removed -> {
                    pkgTypeAliasesRemoved++
                    listener.onRemovedTypeAlias(event.oldTypeAlias)
                }
                is TypeAliasEvent.Added -> {
                    pkgTypeAliasesAdded++
                    listener.onAddedTypeAlias(event.newTypeAlias)
                }
                is TypeAliasEvent.Changed -> {
                    pkgTypeAliasesChanged++
                    listener.onChangedTypeAlias(
                        event.oldTypeAlias,
                        event.newTypeAlias,
                        event.change,
                    )
                }
            }
        }

        val stats =
            SimpleApiPackageDiffStats(
                percentDifference =
                    computePercentDifference(
                        oldCount = frame.oldClassCount + frame.oldTypeAliasCount,
                        newCount = frame.newClassCount + frame.newTypeAliasCount,
                        weightedChanges =
                            pkgClassesRemoved +
                                pkgClassesAdded +
                                2.0 * changedClassPdiffSum +
                                pkgTypeAliasesRemoved +
                                pkgTypeAliasesAdded +
                                2.0 * pkgTypeAliasesChanged,
                        hasDeclarationChanges = hasDeclarationChanges,
                    ),
                oldClassCount = frame.oldClassCount,
                newClassCount = frame.newClassCount,
                oldTypeAliasCount = frame.oldTypeAliasCount,
                newTypeAliasCount = frame.newTypeAliasCount,
                classesRemoved = pkgClassesRemoved,
                classesAdded = pkgClassesAdded,
                classesChanged = pkgClassesChanged,
                typeAliasesRemoved = pkgTypeAliasesRemoved,
                typeAliasesAdded = pkgTypeAliasesAdded,
                typeAliasesChanged = pkgTypeAliasesChanged,
            )
        listener.onChangedPackageEnd(frame.oldPackage, frame.newPackage, stats)

        packagesChanged++
        changedPackagePdiffSum += stats.percentDifference / 100.0
        classesRemoved += pkgClassesRemoved
        classesAdded += pkgClassesAdded
        classesChanged += pkgClassesChanged
        typeAliasesRemoved += pkgTypeAliasesRemoved
        typeAliasesAdded += pkgTypeAliasesAdded
        typeAliasesChanged += pkgTypeAliasesChanged
    }

    override fun removedClassItem(old: ClassItem, from: SelectableItem) {
        val pkgFrame = activePackage ?: return
        for (cls in old.allClasses()) {
            when {
                isIncludedClass(cls) -> {
                    pkgFrame.oldClassCount++
                    pkgFrame.classEvents.add(ClassEvent.Removed(cls))
                }
                isIncludedTypeAlias(cls) -> {
                    pkgFrame.oldTypeAliasCount++
                    pkgFrame.typeAliasEvents.add(TypeAliasEvent.Removed(cls.asApiTypeAlias()))
                }
            }
        }
    }

    override fun addedClassItem(new: ClassItem) {
        val pkgFrame = activePackage ?: return
        for (cls in new.allClasses()) {
            when {
                isIncludedClass(cls) -> {
                    pkgFrame.newClassCount++
                    pkgFrame.classEvents.add(ClassEvent.Added(cls))
                }
                isIncludedTypeAlias(cls) -> {
                    pkgFrame.newTypeAliasCount++
                    pkgFrame.typeAliasEvents.add(TypeAliasEvent.Added(cls.asApiTypeAlias()))
                }
            }
        }
    }

    override fun compareClassItems(old: ClassItem, new: ClassItem) {
        val pkgFrame = activePackage
        if (pkgFrame == null) {
            classStack.addLast(null)
            return
        }
        if (old.classKind == ClassKind.TYPEALIAS) {
            classStack.addLast(null)
            val oldIncluded = isIncludedTypeAlias(old)
            val newIncluded = isIncludedTypeAlias(new)
            when {
                !oldIncluded && !newIncluded -> Unit
                oldIncluded && !newIncluded -> {
                    pkgFrame.oldTypeAliasCount++
                    pkgFrame.typeAliasEvents.add(TypeAliasEvent.Removed(old.asApiTypeAlias()))
                }
                !oldIncluded && newIncluded -> {
                    pkgFrame.newTypeAliasCount++
                    pkgFrame.typeAliasEvents.add(TypeAliasEvent.Added(new.asApiTypeAlias()))
                }
                else -> {
                    pkgFrame.oldTypeAliasCount++
                    pkgFrame.newTypeAliasCount++
                    val change = diffTypeAlias(old, new)
                    if (change != null) {
                        pkgFrame.typeAliasEvents.add(
                            TypeAliasEvent.Changed(
                                old.asApiTypeAlias(),
                                new.asApiTypeAlias(),
                                change,
                            )
                        )
                    }
                }
            }
            return
        }
        // Emit only the outer class itself when transitioning across excluded entries (emit state,
        // or target language) so CodebaseComparator's recursion still diffs nested classes once.
        val oldIncluded = isIncludedClass(old)
        val newIncluded = isIncludedClass(new)
        when {
            !oldIncluded && !newIncluded -> classStack.addLast(null)
            oldIncluded && !newIncluded -> {
                pkgFrame.oldClassCount++
                pkgFrame.classEvents.add(ClassEvent.Removed(old))
                classStack.addLast(null)
            }
            !oldIncluded && newIncluded -> {
                pkgFrame.newClassCount++
                pkgFrame.classEvents.add(ClassEvent.Added(new))
                classStack.addLast(null)
            }
            else -> {
                pkgFrame.oldClassCount++
                pkgFrame.newClassCount++
                classStack.addLast(ClassFrame(old, new, diffClass(old, new)))
            }
        }
    }

    override fun afterCompareClassItems(old: ClassItem, new: ClassItem) {
        val frame = classStack.removeLastOrNull() ?: return
        val pkgFrame = activePackage ?: return

        if (options.shouldMergeSingleSignatureChanges) {
            mergeSingleSignatureChanges(frame)
        }

        val hasMemberChanges =
            frame.removedConstructors.isNotEmpty() ||
                frame.addedConstructors.isNotEmpty() ||
                frame.changedConstructors.isNotEmpty() ||
                frame.removedMethods.isNotEmpty() ||
                frame.addedMethods.isNotEmpty() ||
                frame.changedMethods.isNotEmpty() ||
                frame.removedProperties.isNotEmpty() ||
                frame.addedProperties.isNotEmpty() ||
                frame.changedProperties.isNotEmpty() ||
                frame.removedFields.isNotEmpty() ||
                frame.addedFields.isNotEmpty() ||
                frame.changedFields.isNotEmpty()
        if (!frame.change.hasDeclarationChanges() && !hasMemberChanges) {
            return
        }

        val removedCtors = frame.removedConstructors.sortedWith(CALLABLE_SIGNATURE_COMPARATOR)
        val addedCtors = frame.addedConstructors.sortedWith(CALLABLE_SIGNATURE_COMPARATOR)
        val changedCtors =
            frame.changedConstructors.sortedWith(
                compareBy(CALLABLE_SIGNATURE_COMPARATOR) { it.newMember }
            )

        val removedMeths = frame.removedMethods.sortedWith(METHOD_COMPARATOR)
        val addedMeths = frame.addedMethods.sortedWith(METHOD_COMPARATOR)
        val changedMeths =
            frame.changedMethods.sortedWith(compareBy(METHOD_COMPARATOR) { it.newMember })

        val removedProps = frame.removedProperties.sortedWith(PROPERTY_COMPARATOR)
        val addedProps = frame.addedProperties.sortedWith(PROPERTY_COMPARATOR)
        val changedProps =
            frame.changedProperties.sortedWith(compareBy(PROPERTY_COMPARATOR) { it.newMember })

        val removedFlds = frame.removedFields.sortedBy { it.name }
        val addedFlds = frame.addedFields.sortedBy { it.name }
        val changedFlds = frame.changedFields.sortedBy { it.newMember.name }

        val weightedChanges =
            (removedCtors.size +
                    addedCtors.size +
                    2 * changedCtors.size +
                    removedMeths.size +
                    addedMeths.size +
                    2 * changedMeths.size +
                    removedProps.size +
                    addedProps.size +
                    2 * changedProps.size +
                    removedFlds.size +
                    addedFlds.size +
                    2 * changedFlds.size)
                .toDouble()
        val stats =
            SimpleApiClassDiffStats(
                percentDifference =
                    computePercentDifference(
                        oldCount = frame.oldLocalMemberCount,
                        newCount = frame.newLocalMemberCount,
                        weightedChanges = weightedChanges,
                        hasDeclarationChanges = frame.change.hasDeclarationChanges(),
                    ),
                oldLocalMemberCount = frame.oldLocalMemberCount,
                newLocalMemberCount = frame.newLocalMemberCount,
                constructorsRemoved = removedCtors.size,
                constructorsAdded = addedCtors.size,
                constructorsChanged = changedCtors.size,
                methodsRemoved = removedMeths.size,
                methodsAdded = addedMeths.size,
                methodsChanged = changedMeths.size,
                propertiesRemoved = removedProps.size,
                propertiesAdded = addedProps.size,
                propertiesChanged = changedProps.size,
                fieldsRemoved = removedFlds.size,
                fieldsAdded = addedFlds.size,
                fieldsChanged = changedFlds.size,
            )

        pkgFrame.classEvents.add(
            ClassEvent.Changed(
                oldClass = frame.oldClass,
                newClass = frame.newClass,
                change = frame.change,
                stats = stats,
                removedConstructors = removedCtors,
                addedConstructors = addedCtors,
                changedConstructors = changedCtors,
                removedMethods = removedMeths,
                addedMethods = addedMeths,
                changedMethods = changedMeths,
                removedProperties = removedProps,
                addedProperties = addedProps,
                changedProperties = changedProps,
                removedFields = removedFlds,
                addedFields = addedFlds,
                changedFields = changedFlds,
            )
        )
    }

    override fun removedConstructorItem(old: ConstructorItem, from: ClassItem) {
        val frame = classStack.lastOrNull() ?: return
        frame.oldLocalMemberCount++
        frame.removedConstructors.add(old)
    }

    override fun addedConstructorItem(new: ConstructorItem) {
        val frame = classStack.lastOrNull() ?: return
        frame.newLocalMemberCount++
        frame.addedConstructors.add(new)
    }

    override fun compareConstructorItems(old: ConstructorItem, new: ConstructorItem) {
        val frame = classStack.lastOrNull() ?: return
        frame.oldLocalMemberCount++
        frame.newLocalMemberCount++
        val change = diffConstructor(old, new)
        if (change != null) {
            frame.changedConstructors.add(ChangedMember(old, new, change))
        }
    }

    override fun removedMethodItem(old: MethodItem, from: ClassItem) {
        val frame = classStack.lastOrNull() ?: return
        if (old.inheritedFrom == null) frame.oldLocalMemberCount++
        frame.removedMethods.add(old)
    }

    override fun addedMethodItem(new: MethodItem) {
        val frame = classStack.lastOrNull() ?: return
        if (new.inheritedFrom == null) frame.newLocalMemberCount++
        frame.addedMethods.add(new)
    }

    override fun compareMethodItems(old: MethodItem, new: MethodItem) {
        val frame = classStack.lastOrNull() ?: return
        if (old.inheritedFrom == null) frame.oldLocalMemberCount++
        if (new.inheritedFrom == null) frame.newLocalMemberCount++
        val change = diffMethod(old, new)
        if (change != null) {
            frame.changedMethods.add(ChangedMember(old, new, change))
        }
    }

    override fun removedPropertyItem(old: PropertyItem, from: ClassItem) {
        val frame = classStack.lastOrNull() ?: return
        if (old.inheritedFrom == null) frame.oldLocalMemberCount++
        frame.removedProperties.add(old)
    }

    override fun addedPropertyItem(new: PropertyItem) {
        val frame = classStack.lastOrNull() ?: return
        if (new.inheritedFrom == null) frame.newLocalMemberCount++
        frame.addedProperties.add(new)
    }

    override fun comparePropertyItems(old: PropertyItem, new: PropertyItem) {
        val frame = classStack.lastOrNull() ?: return
        if (old.inheritedFrom == null) frame.oldLocalMemberCount++
        if (new.inheritedFrom == null) frame.newLocalMemberCount++
        val change = diffProperty(old, new)
        if (change != null) {
            frame.changedProperties.add(ChangedMember(old, new, change))
        }
    }

    override fun removedFieldItem(old: FieldItem, from: ClassItem) {
        val frame = classStack.lastOrNull() ?: return
        if (old.inheritedFrom == null) frame.oldLocalMemberCount++
        frame.removedFields.add(old)
    }

    override fun addedFieldItem(new: FieldItem) {
        val frame = classStack.lastOrNull() ?: return
        if (new.inheritedFrom == null) frame.newLocalMemberCount++
        frame.addedFields.add(new)
    }

    override fun compareFieldItems(old: FieldItem, new: FieldItem) {
        val frame = classStack.lastOrNull() ?: return
        if (old.inheritedFrom == null) frame.oldLocalMemberCount++
        if (new.inheritedFrom == null) frame.newLocalMemberCount++
        val change = diffField(old, new)
        if (change != null) {
            frame.changedFields.add(ChangedMember(old, new, change))
        }
    }

    /** Builds the aggregate [ApiDiffSummary] after traversal completes. */
    fun buildSummary(): ApiDiffSummary =
        SimpleApiDiffSummary(
            oldApiName = options.oldApiName,
            newApiName = options.newApiName,
            percentDifference =
                computePercentDifference(
                    oldCount = oldPackageCount,
                    newCount = newPackageCount,
                    weightedChanges =
                        packagesRemoved + packagesAdded + 2.0 * changedPackagePdiffSum,
                    hasDeclarationChanges = false,
                ),
            oldPackageCount = oldPackageCount,
            newPackageCount = newPackageCount,
            packagesRemoved = packagesRemoved,
            packagesAdded = packagesAdded,
            packagesChanged = packagesChanged,
            classesRemoved = classesRemoved,
            classesAdded = classesAdded,
            classesChanged = classesChanged,
            typeAliasesRemoved = typeAliasesRemoved,
            typeAliasesAdded = typeAliasesAdded,
            typeAliasesChanged = typeAliasesChanged,
            constructorsRemoved = constructorsRemoved,
            constructorsAdded = constructorsAdded,
            constructorsChanged = constructorsChanged,
            methodsRemoved = methodsRemoved,
            methodsAdded = methodsAdded,
            methodsChanged = methodsChanged,
            propertiesRemoved = propertiesRemoved,
            propertiesAdded = propertiesAdded,
            propertiesChanged = propertiesChanged,
            fieldsRemoved = fieldsRemoved,
            fieldsAdded = fieldsAdded,
            fieldsChanged = fieldsChanged,
        )

    /** Delivers buffered callbacks for a single changed class in canonical member order. */
    private fun emitChangedClass(event: ClassEvent.Changed) {
        listener.onChangedClassStart(event.oldClass, event.newClass, event.change)
        for (ctor in event.removedConstructors) {
            listener.onRemovedConstructor(ctor)
        }
        for (ctor in event.addedConstructors) {
            listener.onAddedConstructor(ctor)
        }
        for (entry in event.changedConstructors) {
            listener.onChangedConstructor(entry.oldMember, entry.newMember, entry.change)
        }
        for (method in event.removedMethods) {
            listener.onRemovedMethod(method)
        }
        for (method in event.addedMethods) {
            listener.onAddedMethod(method)
        }
        for (entry in event.changedMethods) {
            listener.onChangedMethod(entry.oldMember, entry.newMember, entry.change)
        }
        for (property in event.removedProperties) {
            listener.onRemovedProperty(property)
        }
        for (property in event.addedProperties) {
            listener.onAddedProperty(property)
        }
        for (entry in event.changedProperties) {
            listener.onChangedProperty(entry.oldMember, entry.newMember, entry.change)
        }
        for (field in event.removedFields) {
            listener.onRemovedField(field)
        }
        for (field in event.addedFields) {
            listener.onAddedField(field)
        }
        for (entry in event.changedFields) {
            listener.onChangedField(entry.oldMember, entry.newMember, entry.change)
        }
        listener.onChangedClassEnd(event.oldClass, event.newClass, event.stats)

        constructorsRemoved += event.stats.constructorsRemoved
        constructorsAdded += event.stats.constructorsAdded
        constructorsChanged += event.stats.constructorsChanged
        methodsRemoved += event.stats.methodsRemoved
        methodsAdded += event.stats.methodsAdded
        methodsChanged += event.stats.methodsChanged
        propertiesRemoved += event.stats.propertiesRemoved
        propertiesAdded += event.stats.propertiesAdded
        propertiesChanged += event.stats.propertiesChanged
        fieldsRemoved += event.stats.fieldsRemoved
        fieldsAdded += event.stats.fieldsAdded
        fieldsChanged += event.stats.fieldsChanged
    }

    /**
     * Merges a single removed and single added constructor or same-named method in [frame] into a
     * single changed callable entry when their target languages intersect and they actually differ.
     */
    private fun mergeSingleSignatureChanges(frame: ClassFrame) {
        if (frame.removedConstructors.size == 1 && frame.addedConstructors.size == 1) {
            val oldCtor = frame.removedConstructors[0]
            val newCtor = frame.addedConstructors[0]
            if (oldCtor.targetLanguages.intersect(newCtor.targetLanguages).isNotEmpty()) {
                val change = diffConstructor(oldCtor, newCtor)
                if (change != null) {
                    frame.removedConstructors.removeAt(0)
                    frame.addedConstructors.removeAt(0)
                    frame.changedConstructors.add(ChangedMember(oldCtor, newCtor, change))
                }
            }
        }

        val removedByName = frame.removedMethods.groupBy { it.name }
        val addedByName = frame.addedMethods.groupBy { it.name }
        val mergedRemoved = mutableSetOf<MethodItem>()
        val mergedAdded = mutableSetOf<MethodItem>()
        for ((name, removedList) in removedByName) {
            val addedList = addedByName[name] ?: continue
            if (removedList.size == 1 && addedList.size == 1) {
                val oldMethod = removedList[0]
                val newMethod = addedList[0]
                if (oldMethod.targetLanguages.intersect(newMethod.targetLanguages).isEmpty()) {
                    continue
                }
                val change = diffMethod(oldMethod, newMethod)
                if (change != null) {
                    mergedRemoved.add(oldMethod)
                    mergedAdded.add(newMethod)
                    frame.changedMethods.add(ChangedMember(oldMethod, newMethod, change))
                }
            }
        }
        if (mergedRemoved.isNotEmpty()) {
            frame.removedMethods.removeAll(mergedRemoved)
            frame.addedMethods.removeAll(mergedAdded)
        }
    }

    /** Returns `true` when [pkg] passes [ApiDiffOptions.packageFilter]. */
    private fun matchesPackage(pkg: PackageItem): Boolean =
        options.packageFilter?.test(pkg.qualifiedName) ?: true

    /** Returns `true` when [cls] passes [ApiDiffOptions.classFilter]. */
    private fun matchesClassName(cls: ClassItem): Boolean =
        options.classFilter?.test(cls.qualifiedName) ?: true

    /** Returns `true` when [languages] includes [ApiDiffOptions.requiredTargetLanguage], if set. */
    private fun matchesTargetLanguage(languages: Set<ApiTargetLanguage>): Boolean {
        val required = options.requiredTargetLanguage ?: return true
        return required in languages
    }

    /** Returns `true` when [cls] is an emitted non-typealias class included in diff output. */
    private fun isIncludedClass(cls: ClassItem): Boolean =
        cls.emit &&
            cls.classKind != ClassKind.TYPEALIAS &&
            matchesClassName(cls) &&
            matchesTargetLanguage(cls.supportedTargetLanguages)

    /** Returns `true` when [cls] is an emitted typealias included in diff output. */
    private fun isIncludedTypeAlias(cls: ClassItem): Boolean =
        cls.emit &&
            cls.classKind == ClassKind.TYPEALIAS &&
            matchesClassName(cls) &&
            matchesTargetLanguage(cls.supportedTargetLanguages)

    /** Returns `true` when [pkg] contains at least one included class or typealias. */
    private fun hasIncludedClassesOrTypeAliases(pkg: PackageItem): Boolean =
        pkg.allClasses().any { isIncludedClass(it) || isIncludedTypeAlias(it) }

    /** Returns emitted non-typealias classes in [pkg] sorted flat in ascending `fullName` order. */
    private fun collectPackageClasses(pkg: PackageItem): List<ClassItem> =
        pkg.allClasses().filter { isIncludedClass(it) }.sortedBy { it.fullName }.toList()

    /** Returns emitted typealiases in [pkg] sorted in ascending `fullName` order. */
    private fun collectPackageTypeAliases(pkg: PackageItem): List<ApiTypeAlias> =
        pkg.allClasses()
            .filter { isIncludedTypeAlias(it) }
            .sortedBy { it.fullName }
            .map { it.asApiTypeAlias() }
            .toList()

    /** Computes declaration-level differences between matched packages [old] and [new]. */
    private fun diffPackage(old: PackageItem, new: PackageItem): ApiPackageChange {
        val modifierChanges = diffModifiers(old.modifiers, new.modifiers, old, new)
        val annotationChanges =
            if (options.shouldTrackAnnotations && options.shouldTrackPackageAnnotations) {
                diffAnnotations(old.modifiers, new.modifiers, old, new)
            } else {
                EMPTY_ANNOTATION_CHANGES
            }
        val docChange = diffDocumentation(old, new)
        return SimpleApiPackageChange(modifierChanges, annotationChanges, docChange)
    }

    /** Computes declaration-level differences between matched classes [old] and [new]. */
    private fun diffClass(old: ClassItem, new: ClassItem): ApiClassChange {
        val typeAnnotationFilter =
            if (options.shouldTrackAnnotations) options.annotationFilter else null
        val kindChanged = old.kind != new.kind
        val typeParametersChanged =
            typeParametersDiffer(
                old.typeParameterList,
                new.typeParameterList,
                old,
                new,
                options.shouldTrackNullability,
                typeAnnotationFilter,
                valueEvaluator,
            )
        val superClassChanged =
            effectiveSuperClassType(
                old,
                options.oldApiName,
                options.shouldTrackNullability,
                typeAnnotationFilter,
                valueEvaluator,
            ) !=
                effectiveSuperClassType(
                    new,
                    options.newApiName,
                    options.shouldTrackNullability,
                    typeAnnotationFilter,
                    valueEvaluator,
                )
        val (removedInterfaces, addedInterfaces) =
            diffTypeLists(
                old.interfaceTypes,
                new.interfaceTypes,
                oldKeySelector = {
                    classTypeComparisonKey(
                        it,
                        old,
                        options.oldApiName,
                        options.shouldTrackNullability,
                        typeAnnotationFilter,
                        valueEvaluator,
                    )
                },
                newKeySelector = {
                    classTypeComparisonKey(
                        it,
                        new,
                        options.newApiName,
                        options.shouldTrackNullability,
                        typeAnnotationFilter,
                        valueEvaluator,
                    )
                },
            )
        val (removedPermitTypes, addedPermitTypes) =
            diffTypeLists(old.permitTypes, new.permitTypes) { it.qualifiedName }
        val modifierChanges = diffModifiers(old.modifiers, new.modifiers, old, new)
        val annotationChanges =
            if (options.shouldTrackAnnotations) {
                diffAnnotations(old.modifiers, new.modifiers, old, new)
            } else {
                EMPTY_ANNOTATION_CHANGES
            }
        val docChange = diffDocumentation(old, new)
        val isNewlyDeprecated = !old.modifiers.isDeprecated && new.modifiers.isDeprecated
        return SimpleApiClassChange(
            kindChanged = kindChanged,
            typeParametersChanged = typeParametersChanged,
            superClassChanged = superClassChanged,
            removedInterfaces = removedInterfaces,
            addedInterfaces = addedInterfaces,
            removedPermitTypes = removedPermitTypes,
            addedPermitTypes = addedPermitTypes,
            modifierChanges = modifierChanges,
            annotationChanges = annotationChanges,
            docChange = docChange,
            isNewlyDeprecated = isNewlyDeprecated,
            isOldForRemoval = old.isForRemoval,
            isNewForRemoval = new.isForRemoval,
        )
    }

    /** Computes declaration-level differences between matched typealiases [old] and [new]. */
    private fun diffTypeAlias(old: ClassItem, new: ClassItem): ApiTypeAliasChange? {
        val (aliasedTypeChanged, aliasedTypeNullabilityChanged) =
            diffTypes(old.aliasedType, new.aliasedType, old, new)
        val typeParametersChanged =
            typeParametersDiffer(
                old.typeParameterList,
                new.typeParameterList,
                old,
                new,
                options.shouldTrackNullability,
                if (options.shouldTrackAnnotations) options.annotationFilter else null,
                valueEvaluator,
            )
        val modifierChanges = diffModifiers(old.modifiers, new.modifiers, old, new)
        val annotationChanges =
            if (options.shouldTrackAnnotations) {
                diffAnnotations(old.modifiers, new.modifiers, old, new)
            } else {
                EMPTY_ANNOTATION_CHANGES
            }
        val docChange = diffDocumentation(old, new)
        val isNewlyDeprecated = !old.modifiers.isDeprecated && new.modifiers.isDeprecated
        val forRemovalChanged = old.isForRemoval != new.isForRemoval
        val changed =
            aliasedTypeChanged ||
                aliasedTypeNullabilityChanged ||
                typeParametersChanged ||
                !modifierChanges.isEmpty ||
                !annotationChanges.isEmpty ||
                docChange != null ||
                forRemovalChanged
        if (!changed) return null
        return SimpleApiTypeAliasChange(
            aliasedTypeChanged = aliasedTypeChanged,
            aliasedTypeNullabilityChanged = aliasedTypeNullabilityChanged,
            typeParametersChanged = typeParametersChanged,
            modifierChanges = modifierChanges,
            annotationChanges = annotationChanges,
            docChange = docChange,
            isNewlyDeprecated = isNewlyDeprecated,
            isOldForRemoval = old.isForRemoval,
            isNewForRemoval = new.isForRemoval,
        )
    }

    /** Computes declaration differences between matched constructors [old] and [new]. */
    private fun diffConstructor(old: ConstructorItem, new: ConstructorItem): ApiConstructorChange? {
        val typeParametersChanged =
            typeParametersDiffer(
                old.typeParameterList,
                new.typeParameterList,
                old,
                new,
                options.shouldTrackNullability,
                if (options.shouldTrackAnnotations) options.annotationFilter else null,
                valueEvaluator,
            )
        val (parameterTypesChanged, parameterChanges) = diffParameters(old, new)
        val (removedThrows, addedThrows) = diffTypeLists(old.throwsTypes, new.throwsTypes)
        val modifierChanges = diffModifiers(old.modifiers, new.modifiers, old, new)
        val annotationChanges =
            if (options.shouldTrackAnnotations) {
                diffAnnotations(old.modifiers, new.modifiers, old, new)
            } else {
                EMPTY_ANNOTATION_CHANGES
            }
        val docChange = diffDocumentation(old, new)
        val forRemovalChanged = old.isForRemoval != new.isForRemoval
        val changed =
            typeParametersChanged ||
                parameterTypesChanged ||
                parameterChanges.isNotEmpty() ||
                removedThrows.isNotEmpty() ||
                addedThrows.isNotEmpty() ||
                !modifierChanges.isEmpty ||
                !annotationChanges.isEmpty ||
                docChange != null ||
                forRemovalChanged
        if (!changed) return null
        return SimpleApiConstructorChange(
            typeParametersChanged = typeParametersChanged,
            parameterTypesChanged = parameterTypesChanged,
            parameterChanges = parameterChanges,
            removedThrowsTypes = removedThrows,
            addedThrowsTypes = addedThrows,
            modifierChanges = modifierChanges,
            annotationChanges = annotationChanges,
            docChange = docChange,
            isOldForRemoval = old.isForRemoval,
            isNewForRemoval = new.isForRemoval,
        )
    }

    /** Computes declaration differences between matched methods [old] and [new]. */
    private fun diffMethod(
        old: MethodItem,
        new: MethodItem,
        trackInheritance: Boolean = true,
    ): ApiMethodChange? {
        val typeParametersChanged =
            typeParametersDiffer(
                old.typeParameterList,
                new.typeParameterList,
                old,
                new,
                options.shouldTrackNullability,
                if (options.shouldTrackAnnotations) options.annotationFilter else null,
                valueEvaluator,
            )
        val (returnTypeChanged, returnNullabilityChanged) =
            diffTypes(old.returnType, new.returnType, old, new)
        val (parameterTypesChanged, parameterChanges) = diffParameters(old, new)
        val (removedThrows, addedThrows) = diffTypeLists(old.throwsTypes, new.throwsTypes)
        val defaultValueChanged =
            valueEvaluator.defaultValueKey(old, options.oldApiName) !=
                valueEvaluator.defaultValueKey(new, options.newApiName)
        val modifierChanges = diffModifiers(old.modifiers, new.modifiers, old, new)
        val annotationChanges =
            if (options.shouldTrackAnnotations) {
                diffAnnotations(old.modifiers, new.modifiers, old, new)
            } else {
                EMPTY_ANNOTATION_CHANGES
            }
        val docChange = diffDocumentation(old, new)
        val inheritanceChange =
            if (trackInheritance && options.shouldTrackInheritedMembers) {
                computeInheritanceChange(old, new)
            } else {
                null
            }
        val forRemovalChanged = old.isForRemoval != new.isForRemoval
        val changed =
            typeParametersChanged ||
                returnTypeChanged ||
                returnNullabilityChanged ||
                parameterTypesChanged ||
                parameterChanges.isNotEmpty() ||
                removedThrows.isNotEmpty() ||
                addedThrows.isNotEmpty() ||
                defaultValueChanged ||
                !modifierChanges.isEmpty ||
                !annotationChanges.isEmpty ||
                docChange != null ||
                inheritanceChange != null ||
                forRemovalChanged
        if (!changed) return null
        return SimpleApiMethodChange(
            typeParametersChanged = typeParametersChanged,
            returnTypeChanged = returnTypeChanged,
            returnNullabilityChanged = returnNullabilityChanged,
            parameterTypesChanged = parameterTypesChanged,
            parameterChanges = parameterChanges,
            removedThrowsTypes = removedThrows,
            addedThrowsTypes = addedThrows,
            defaultValueChanged = defaultValueChanged,
            modifierChanges = modifierChanges,
            annotationChanges = annotationChanges,
            docChange = docChange,
            inheritanceChange = inheritanceChange,
            isOldForRemoval = old.isForRemoval,
            isNewForRemoval = new.isForRemoval,
        )
    }

    /** Computes declaration and accessor differences between matched properties [old] and [new]. */
    private fun diffProperty(old: PropertyItem, new: PropertyItem): ApiPropertyChange? {
        val (typeChanged, nullabilityChanged) = diffTypes(old.type, new.type, old, new)
        val oldReceiver = old.receiver
        val newReceiver = new.receiver
        val (receiverTypeChanged, receiverNullabilityChanged) =
            when {
                oldReceiver != null && newReceiver != null ->
                    diffTypes(oldReceiver, newReceiver, old, new)
                oldReceiver != null || newReceiver != null -> Pair(true, false)
                else -> Pair(false, false)
            }
        val (contextParamTypesChanged, contextParameterChanges) =
            diffParameterLists(old.contextParameters, new.contextParameters)
        val typeParametersChanged =
            typeParametersDiffer(
                old.typeParameterList,
                new.typeParameterList,
                old,
                new,
                options.shouldTrackNullability,
                if (options.shouldTrackAnnotations) options.annotationFilter else null,
                valueEvaluator,
            )
        // DefaultPropertyItem.duplicate() nulls accessor references on duplicated inherited
        // properties while retaining inheritedFromItem, so walk back to the declaring property.
        val oldDeclaring = old.rootDeclaringItem() as PropertyItem
        val newDeclaring = new.rootDeclaringItem() as PropertyItem
        val oldGetter = old.getter ?: oldDeclaring.getter
        val newGetter = new.getter ?: newDeclaring.getter
        val oldSetter = old.setter ?: oldDeclaring.setter
        val newSetter = new.setter ?: newDeclaring.setter
        val oldBackingField = old.backingField ?: oldDeclaring.backingField
        val newBackingField = new.backingField ?: newDeclaring.backingField

        val mutabilityChanged = (oldSetter != null) != (newSetter != null)
        val oldSetterVis = old.propertySetterVisibility ?: oldDeclaring.propertySetterVisibility
        val newSetterVis = new.propertySetterVisibility ?: newDeclaring.propertySetterVisibility
        val setterVisibilityChanged =
            oldSetterVis != null && newSetterVis != null && oldSetterVis != newSetterVis

        val getterChanges =
            if (oldGetter != null && newGetter != null) {
                diffMethod(oldGetter, newGetter, trackInheritance = false)
            } else {
                null
            }
        val setterChanges =
            if (oldSetter != null && newSetter != null) {
                diffMethod(oldSetter, newSetter, trackInheritance = false)
            } else {
                null
            }
        val backingFieldChanges =
            if (oldBackingField != null && newBackingField != null) {
                diffField(oldBackingField, newBackingField, trackInheritance = false)
            } else {
                null
            }
        val modifierChanges = diffModifiers(old.modifiers, new.modifiers, old, new)
        val annotationChanges =
            if (options.shouldTrackAnnotations) {
                diffAnnotations(old.modifiers, new.modifiers, old, new)
            } else {
                EMPTY_ANNOTATION_CHANGES
            }
        val docChange = diffDocumentation(old, new)
        val inheritanceChange =
            if (options.shouldTrackInheritedMembers) computeInheritanceChange(old, new) else null
        val forRemovalChanged = old.isForRemoval != new.isForRemoval
        val changed =
            typeChanged ||
                nullabilityChanged ||
                receiverTypeChanged ||
                receiverNullabilityChanged ||
                contextParamTypesChanged ||
                contextParameterChanges.isNotEmpty() ||
                typeParametersChanged ||
                mutabilityChanged ||
                setterVisibilityChanged ||
                getterChanges != null ||
                setterChanges != null ||
                backingFieldChanges != null ||
                !modifierChanges.isEmpty ||
                !annotationChanges.isEmpty ||
                docChange != null ||
                inheritanceChange != null ||
                forRemovalChanged
        if (!changed) return null
        return SimpleApiPropertyChange(
            typeChanged = typeChanged,
            nullabilityChanged = nullabilityChanged,
            receiverTypeChanged = receiverTypeChanged,
            receiverNullabilityChanged = receiverNullabilityChanged,
            contextParameterChanges = contextParameterChanges,
            typeParametersChanged = typeParametersChanged,
            mutabilityChanged = mutabilityChanged,
            oldSetterVisibility = if (setterVisibilityChanged) oldSetterVis else null,
            newSetterVisibility = if (setterVisibilityChanged) newSetterVis else null,
            getterChanges = getterChanges,
            setterChanges = setterChanges,
            backingFieldChanges = backingFieldChanges,
            modifierChanges = modifierChanges,
            annotationChanges = annotationChanges,
            docChange = docChange,
            inheritanceChange = inheritanceChange,
            isOldForRemoval = old.isForRemoval,
            isNewForRemoval = new.isForRemoval,
        )
    }

    /** Computes declaration differences between matched fields [old] and [new]. */
    private fun diffField(
        old: FieldItem,
        new: FieldItem,
        trackInheritance: Boolean = true,
    ): ApiFieldChange? {
        val (typeChanged, nullabilityChanged) = diffTypes(old.type, new.type, old, new)
        val constantValueChanged =
            valueEvaluator.constantValueKey(old, options.oldApiName) !=
                valueEvaluator.constantValueKey(new, options.newApiName)
        val enumConstantChanged = old.isEnumConstant != new.isEnumConstant
        val modifierChanges = diffModifiers(old.modifiers, new.modifiers, old, new)
        val annotationChanges =
            if (options.shouldTrackAnnotations) {
                diffAnnotations(old.modifiers, new.modifiers, old, new)
            } else {
                EMPTY_ANNOTATION_CHANGES
            }
        val docChange = diffDocumentation(old, new)
        val inheritanceChange =
            if (trackInheritance && options.shouldTrackInheritedMembers) {
                computeInheritanceChange(old, new)
            } else {
                null
            }
        val forRemovalChanged = old.isForRemoval != new.isForRemoval
        val changed =
            typeChanged ||
                nullabilityChanged ||
                constantValueChanged ||
                enumConstantChanged ||
                !modifierChanges.isEmpty ||
                !annotationChanges.isEmpty ||
                docChange != null ||
                inheritanceChange != null ||
                forRemovalChanged
        if (!changed) return null
        return SimpleApiFieldChange(
            typeChanged = typeChanged,
            nullabilityChanged = nullabilityChanged,
            constantValueChanged = constantValueChanged,
            enumConstantChanged = enumConstantChanged,
            modifierChanges = modifierChanges,
            annotationChanges = annotationChanges,
            docChange = docChange,
            inheritanceChange = inheritanceChange,
            isOldForRemoval = old.isForRemoval,
            isNewForRemoval = new.isForRemoval,
        )
    }

    /** Computes parameter type changes and per-position diffs between [old] and [new]. */
    private fun diffParameters(
        old: CallableItem,
        new: CallableItem,
    ): Pair<Boolean, List<ApiParameterChange>> = diffParameterLists(old.parameters, new.parameters)

    /**
     * Computes parameter type changes and per-position diffs between [oldParams] and [newParams].
     */
    private fun diffParameterLists(
        oldParams: List<ParameterItem>,
        newParams: List<ParameterItem>,
    ): Pair<Boolean, List<ApiParameterChange>> {
        if (oldParams.size != newParams.size) {
            return Pair(true, emptyList())
        }
        var anyTypeChanged = false
        val changes = mutableListOf<ApiParameterChange>()
        for (index in oldParams.indices) {
            val oldParam = oldParams[index]
            val newParam = newParams[index]
            val (typeChanged, nullabilityChanged) =
                diffTypes(oldParam.type, newParam.type, oldParam, newParam)
            val nameChanged =
                options.shouldTrackParameterNames && oldParam.publicName != newParam.publicName
            val defaultValueChanged = oldParam.hasDefaultValue != newParam.hasDefaultValue
            val kindChanged = oldParam.parameterKind != newParam.parameterKind
            val varargsChanged = oldParam.isVarArgs != newParam.isVarArgs
            if (typeChanged) {
                anyTypeChanged = true
            }
            val modifierChanges =
                diffModifiers(oldParam.modifiers, newParam.modifiers, oldParam, newParam)
            val annotationChanges =
                if (options.shouldTrackAnnotations) {
                    diffAnnotations(oldParam.modifiers, newParam.modifiers, oldParam, newParam)
                } else {
                    EMPTY_ANNOTATION_CHANGES
                }
            if (
                typeChanged ||
                    nullabilityChanged ||
                    nameChanged ||
                    defaultValueChanged ||
                    kindChanged ||
                    varargsChanged ||
                    !modifierChanges.isEmpty ||
                    !annotationChanges.isEmpty
            ) {
                changes.add(
                    SimpleApiParameterChange(
                        index = index,
                        oldParameter = oldParam,
                        newParameter = newParam,
                        typeChanged = typeChanged,
                        nullabilityChanged = nullabilityChanged,
                        nameChanged = nameChanged,
                        defaultValueChanged = defaultValueChanged,
                        kindChanged = kindChanged,
                        varargsChanged = varargsChanged,
                        modifierChanges = modifierChanges,
                        annotationChanges = annotationChanges,
                    )
                )
            }
        }
        return Pair(anyTypeChanged, changes.unmodifiable())
    }

    /** Computes visibility, modifier, and `@Deprecated(forRemoval = ...)` differences. */
    private fun diffModifiers(
        old: ApiModifiers,
        new: ApiModifiers,
        oldOwner: Item,
        newOwner: Item,
    ): ApiModifierChanges {
        val oldMods = effectiveModifiers(old)
        val newMods = effectiveModifiers(new)
        val added = (newMods - oldMods).sortedBy { it.name }.toSet().unmodifiable()
        val removed = (oldMods - newMods).sortedBy { it.name }.toSet().unmodifiable()
        val visibilityChanged = old.visibility != new.visibility
        val oldForRemoval = valueEvaluator.isDeprecatedForRemoval(old, oldOwner, options.oldApiName)
        val newForRemoval = valueEvaluator.isDeprecatedForRemoval(new, newOwner, options.newApiName)
        if (
            added.isEmpty() &&
                removed.isEmpty() &&
                !visibilityChanged &&
                !oldForRemoval &&
                !newForRemoval
        ) {
            return EMPTY_MODIFIER_CHANGES
        }
        return SimpleApiModifierChanges(
            addedModifiers = added,
            removedModifiers = removed,
            oldVisibility = if (visibilityChanged) old.visibility else null,
            newVisibility = if (visibilityChanged) new.visibility else null,
            isOldDeprecatedForRemoval = oldForRemoval,
            isNewDeprecatedForRemoval = newForRemoval,
        )
    }

    /**
     * Filters out implementation-only modifiers when disabled by [options], and synthesizes
     * [ApiModifier.DEPRECATED] when `@java.lang.Deprecated` is present in [modifiers] (for example,
     * on packages whose `ModifierList` does not set the `deprecated` flag).
     */
    private fun effectiveModifiers(modifiers: ApiModifiers): Set<ApiModifier> {
        val filtered =
            if (options.shouldTrackImplementationModifiers) {
                modifiers.modifiers
            } else {
                modifiers.modifiers.filterNotTo(mutableSetOf()) { it in IMPLEMENTATION_MODIFIERS }
            }
        return if (
            ApiModifier.DEPRECATED !in filtered &&
                modifiers.findAnnotation(JAVA_LANG_DEPRECATED) != null
        ) {
            filtered + ApiModifier.DEPRECATED
        } else {
            filtered
        }
    }

    /**
     * Compares [old] and [new] types, returning `(typeChanged, nullabilityChanged)` while comparing
     * filtered type-use annotations when [ApiDiffOptions.shouldTrackAnnotations] is set.
     */
    private fun diffTypes(
        old: TypeItem,
        new: TypeItem,
        oldOwner: Item,
        newOwner: Item,
    ): Pair<Boolean, Boolean> {
        val baseTypeChanged = old.toTypeString() != new.toTypeString()
        val typeChanged =
            baseTypeChanged ||
                (options.shouldTrackAnnotations &&
                    typeAnnotationsDiffer(
                        old,
                        new,
                        oldOwner,
                        newOwner,
                        options.annotationFilter,
                        valueEvaluator,
                    ))
        val nullabilityChanged =
            options.shouldTrackNullability && typeNullabilityDiffers(old, new, baseTypeChanged)
        return Pair(typeChanged, nullabilityChanged)
    }

    /** Computes filtered annotation additions, removals, and single-annotation attribute edits. */
    private fun diffAnnotations(
        old: ApiModifiers,
        new: ApiModifiers,
        oldOwner: Item,
        newOwner: Item,
    ): ApiAnnotationChanges =
        diffAnnotationLists(
            old.annotations,
            new.annotations,
            oldOwner,
            newOwner,
            options.annotationFilter,
            valueEvaluator,
        )

    /** Computes rendered documentation differences between [old] and [new] when enabled. */
    private fun diffDocumentation(old: ApiItem, new: ApiItem): ApiDocChange? {
        if (!options.shouldTrackDocChanges) return null
        val oldDoc = context.documentationFor(old)
        val newDoc = context.documentationFor(new)
        return if (oldDoc?.text == newDoc?.text) null else SimpleApiDocChange(oldDoc, newDoc)
    }
}

/**
 * Implementation-only modifiers excluded unless `shouldTrackImplementationModifiers` is enabled.
 */
private val IMPLEMENTATION_MODIFIERS = setOf(ApiModifier.NATIVE, ApiModifier.SYNCHRONIZED)

/** Compares two string lists lexicographically element by element, then by size. */
private fun compareStringLists(a: List<String>, b: List<String>): Int {
    val minSize = minOf(a.size, b.size)
    for (i in 0 until minSize) {
        val cmp = a[i].compareTo(b[i])
        if (cmp != 0) return cmp
    }
    return a.size.compareTo(b.size)
}

/**
 * Canonical signature ordering for constructors and overloaded methods: compares erased parameter
 * type lists first, breaking ties by full (generic) parameter type lists.
 */
private val CALLABLE_SIGNATURE_COMPARATOR: Comparator<ApiCallable> = Comparator { a, b ->
    val erasedCmp =
        compareStringLists(
            a.parameters.map { it.type.toErasedTypeString() },
            b.parameters.map { it.type.toErasedTypeString() },
        )
    if (erasedCmp != 0) {
        erasedCmp
    } else {
        compareStringLists(
            a.parameters.map { it.type.toTypeString() },
            b.parameters.map { it.type.toTypeString() },
        )
    }
}

/** Canonical method ordering: ascending name, then [CALLABLE_SIGNATURE_COMPARATOR]. */
private val METHOD_COMPARATOR: Comparator<ApiMethod> =
    compareBy<ApiMethod> { it.name }.then(CALLABLE_SIGNATURE_COMPARATOR)

/**
 * Canonical Kotlin property ordering: ascending name, non-extension properties before extension
 * properties (ordered by erased receiver type, full receiver type, and receiver nullability), then
 * context parameter erased types, full types, and nullability.
 */
private val PROPERTY_COMPARATOR: Comparator<ApiProperty> = Comparator { a, b ->
    val nameCmp = a.name.compareTo(b.name)
    if (nameCmp != 0) return@Comparator nameCmp

    val aRec = a.receiver
    val bRec = b.receiver
    val receiverCmp =
        when {
            aRec == null && bRec == null -> 0
            aRec == null -> -1
            bRec == null -> 1
            else -> {
                val erasedCmp = aRec.toErasedTypeString().compareTo(bRec.toErasedTypeString())
                if (erasedCmp != 0) {
                    erasedCmp
                } else {
                    val fullCmp = aRec.toTypeString().compareTo(bRec.toTypeString())
                    if (fullCmp != 0) fullCmp
                    else aRec.nullability.name.compareTo(bRec.nullability.name)
                }
            }
        }
    if (receiverCmp != 0) return@Comparator receiverCmp

    val ctxErasedCmp =
        compareStringLists(
            a.contextParameters.map { it.type.toErasedTypeString() },
            b.contextParameters.map { it.type.toErasedTypeString() },
        )
    if (ctxErasedCmp != 0) return@Comparator ctxErasedCmp

    val ctxFullCmp =
        compareStringLists(
            a.contextParameters.map { it.type.toTypeString() },
            b.contextParameters.map { it.type.toTypeString() },
        )
    if (ctxFullCmp != 0) return@Comparator ctxFullCmp

    compareStringLists(
        a.contextParameters.map { it.type.nullability.name },
        b.contextParameters.map { it.type.nullability.name },
    )
}

/**
 * Returns `true` when [old] and [new] differ in top-level [TypeItem.nullability], or when their
 * base types match and any nested/component nullability differs (such as `List<String>` vs.
 * `List<String?>`, `List<T>` vs. `List<@NonNull T>`, `String[]` vs. `String?[]`, or wildcard
 * bounds).
 */
private fun typeNullabilityDiffers(
    old: TypeItem,
    new: TypeItem,
    baseTypeChanged: Boolean,
): Boolean =
    old.nullability != new.nullability || (!baseTypeChanged && nestedNullabilityDiffers(old, new))

/**
 * Recursively compares nested [TypeItem.nullability] across structurally matching types so all four
 * [ApiNullability] states (including [ApiNullability.UNDEFINED] vs. [ApiNullability.NONNULL]) are
 * distinguished at every nesting level.
 */
private fun nestedNullabilityDiffers(old: TypeItem, new: TypeItem): Boolean {
    if (old is LambdaTypeItem && new is LambdaTypeItem) {
        val oldInputs = listOfNotNull(old.receiverType) + old.parameterTypes
        val newInputs = listOfNotNull(new.receiverType) + new.parameterTypes
        return (oldInputs.size == newInputs.size &&
            oldInputs.indices.any { i ->
                typeNullabilityDiffers(oldInputs[i], newInputs[i], baseTypeChanged = false)
            }) || typeNullabilityDiffers(old.returnType, new.returnType, baseTypeChanged = false)
    }
    val oldNorm = if (old is LambdaTypeItem) old.asJvmClassType() else old
    val newNorm = if (new is LambdaTypeItem) new.asJvmClassType() else new
    return when {
        oldNorm is ClassTypeItem && newNorm is ClassTypeItem -> {
            optionalTypeNullabilityDiffers(oldNorm.outerClassType, newNorm.outerClassType) ||
                (oldNorm.arguments.size == newNorm.arguments.size &&
                    oldNorm.arguments.indices.any { i ->
                        typeNullabilityDiffers(
                            oldNorm.arguments[i],
                            newNorm.arguments[i],
                            baseTypeChanged = false,
                        )
                    })
        }
        oldNorm is ArrayTypeItem && newNorm is ArrayTypeItem ->
            typeNullabilityDiffers(
                oldNorm.componentType,
                newNorm.componentType,
                baseTypeChanged = false,
            )
        oldNorm is WildcardTypeItem && newNorm is WildcardTypeItem ->
            if (oldNorm.superBound != null || newNorm.superBound != null) {
                optionalTypeNullabilityDiffers(oldNorm.superBound, newNorm.superBound)
            } else {
                optionalTypeNullabilityDiffers(oldNorm.extendsBound, newNorm.extendsBound)
            }
        else -> false
    }
}

private fun optionalTypeNullabilityDiffers(old: TypeItem?, new: TypeItem?): Boolean =
    old != null && new != null && typeNullabilityDiffers(old, new, baseTypeChanged = false)

/** Computes filtered annotation additions, removals, and single-annotation attribute edits. */
private fun diffAnnotationLists(
    oldAnnotations: List<ApiAnnotation>,
    newAnnotations: List<ApiAnnotation>,
    oldOwner: Item,
    newOwner: Item,
    annotationFilter: Predicate<ApiAnnotation>,
    valueEvaluator: DiffValueEvaluator,
): ApiAnnotationChanges {
    val oldFiltered =
        oldAnnotations.filter {
            valueEvaluator.matchesAnnotationFilter(it, annotationFilter, oldOwner, isOld = true)
        }
    val newFiltered =
        newAnnotations.filter {
            valueEvaluator.matchesAnnotationFilter(it, annotationFilter, newOwner, isOld = false)
        }
    if (oldFiltered.isEmpty() && newFiltered.isEmpty()) {
        return EMPTY_ANNOTATION_CHANGES
    }

    val oldByName = oldFiltered.groupBy { it.qualifiedName }
    val newByName = newFiltered.groupBy { it.qualifiedName }
    val allNames = (oldByName.keys + newByName.keys).sorted()

    val removed = mutableListOf<ApiAnnotation>()
    val added = mutableListOf<ApiAnnotation>()
    val changed = mutableListOf<ApiAnnotationChange>()

    for (name in allNames) {
        val oldList = oldByName[name].orEmpty()
        val newList = newByName[name].orEmpty()
        val remainingNew =
            newList.mapTo(mutableListOf()) {
                it to valueEvaluator.canonicalAttributeKey(it, newOwner, isOld = false)
            }
        val unmatchedOld = mutableListOf<Pair<ApiAnnotation, List<Pair<String, ComparableValue>>>>()
        for (oldAnn in oldList) {
            val key = valueEvaluator.canonicalAttributeKey(oldAnn, oldOwner, isOld = true)
            val matchIndex = remainingNew.indexOfFirst { it.second == key }
            if (matchIndex >= 0) {
                remainingNew.removeAt(matchIndex)
            } else {
                unmatchedOld.add(oldAnn to key)
            }
        }
        if (unmatchedOld.size == 1 && remainingNew.size == 1) {
            changed.add(SimpleApiAnnotationChange(unmatchedOld[0].first, remainingNew[0].first))
        } else {
            removed.addAll(unmatchedOld.sortedWith(ANNOTATION_ENTRY_COMPARATOR).map { it.first })
            added.addAll(remainingNew.sortedWith(ANNOTATION_ENTRY_COMPARATOR).map { it.first })
        }
    }

    if (removed.isEmpty() && added.isEmpty() && changed.isEmpty()) {
        return EMPTY_ANNOTATION_CHANGES
    }
    return SimpleApiAnnotationChanges(
        removed = removed.unmodifiable(),
        added = added.unmodifiable(),
        changed = changed.unmodifiable(),
    )
}

/**
 * Recursively compares filtered type-use annotations on [old] and [new] (which already share a
 * matching base type string) across top-level types, generic arguments, array dimensions, lambda
 * components, outer classes, and wildcard bounds.
 */
private fun typeAnnotationsDiffer(
    old: TypeItem,
    new: TypeItem,
    oldOwner: Item,
    newOwner: Item,
    annotationFilter: Predicate<ApiAnnotation>,
    valueEvaluator: DiffValueEvaluator,
): Boolean {
    if (
        !diffAnnotationLists(
                old.annotations,
                new.annotations,
                oldOwner,
                newOwner,
                annotationFilter,
                valueEvaluator,
            )
            .isEmpty
    ) {
        return true
    }
    if (old is LambdaTypeItem && new is LambdaTypeItem) {
        val oldInputs = listOfNotNull(old.receiverType) + old.parameterTypes
        val newInputs = listOfNotNull(new.receiverType) + new.parameterTypes
        return (oldInputs.size == newInputs.size &&
            oldInputs.indices.any { i ->
                typeAnnotationsDiffer(
                    oldInputs[i],
                    newInputs[i],
                    oldOwner,
                    newOwner,
                    annotationFilter,
                    valueEvaluator,
                )
            }) ||
            typeAnnotationsDiffer(
                old.returnType,
                new.returnType,
                oldOwner,
                newOwner,
                annotationFilter,
                valueEvaluator,
            )
    }
    val oldNorm = if (old is LambdaTypeItem) old.asJvmClassType() else old
    val newNorm = if (new is LambdaTypeItem) new.asJvmClassType() else new
    return when {
        oldNorm is ClassTypeItem && newNorm is ClassTypeItem ->
            optionalTypeAnnotationsDiffer(
                oldNorm.outerClassType,
                newNorm.outerClassType,
                oldOwner,
                newOwner,
                annotationFilter,
                valueEvaluator,
            ) ||
                (oldNorm.arguments.size == newNorm.arguments.size &&
                    oldNorm.arguments.indices.any { i ->
                        typeAnnotationsDiffer(
                            oldNorm.arguments[i],
                            newNorm.arguments[i],
                            oldOwner,
                            newOwner,
                            annotationFilter,
                            valueEvaluator,
                        )
                    })
        oldNorm is ArrayTypeItem && newNorm is ArrayTypeItem ->
            typeAnnotationsDiffer(
                oldNorm.componentType,
                newNorm.componentType,
                oldOwner,
                newOwner,
                annotationFilter,
                valueEvaluator,
            )
        oldNorm is WildcardTypeItem && newNorm is WildcardTypeItem ->
            if (oldNorm.superBound != null || newNorm.superBound != null) {
                optionalTypeAnnotationsDiffer(
                    oldNorm.superBound,
                    newNorm.superBound,
                    oldOwner,
                    newOwner,
                    annotationFilter,
                    valueEvaluator,
                )
            } else {
                optionalTypeAnnotationsDiffer(
                    oldNorm.extendsBound,
                    newNorm.extendsBound,
                    oldOwner,
                    newOwner,
                    annotationFilter,
                    valueEvaluator,
                )
            }
        else -> false
    }
}

private fun optionalTypeAnnotationsDiffer(
    old: TypeItem?,
    new: TypeItem?,
    oldOwner: Item,
    newOwner: Item,
    annotationFilter: Predicate<ApiAnnotation>,
    valueEvaluator: DiffValueEvaluator,
): Boolean =
    when {
        old != null && new != null ->
            typeAnnotationsDiffer(old, new, oldOwner, newOwner, annotationFilter, valueEvaluator)
        old != null ->
            hasFilteredTypeAnnotations(
                old,
                oldOwner,
                isOld = true,
                annotationFilter,
                valueEvaluator
            )
        new != null ->
            hasFilteredTypeAnnotations(
                new,
                newOwner,
                isOld = false,
                annotationFilter,
                valueEvaluator,
            )
        else -> false
    }

/** Returns `true` when [type] or any nested type node carries a filtered type-use annotation. */
private fun hasFilteredTypeAnnotations(
    type: TypeItem,
    owner: Item,
    isOld: Boolean,
    annotationFilter: Predicate<ApiAnnotation>,
    valueEvaluator: DiffValueEvaluator,
): Boolean {
    val norm = if (type is LambdaTypeItem) type.asJvmClassType() else type
    if (
        norm.modifiers.annotations.any {
            valueEvaluator.matchesAnnotationFilter(it, annotationFilter, owner, isOld = isOld)
        }
    ) {
        return true
    }
    return when (norm) {
        is ClassTypeItem ->
            norm.outerClassType?.let {
                hasFilteredTypeAnnotations(it, owner, isOld, annotationFilter, valueEvaluator)
            } == true ||
                norm.arguments.any {
                    hasFilteredTypeAnnotations(it, owner, isOld, annotationFilter, valueEvaluator)
                }
        is ArrayTypeItem ->
            hasFilteredTypeAnnotations(
                norm.componentType,
                owner,
                isOld,
                annotationFilter,
                valueEvaluator,
            )
        is WildcardTypeItem ->
            norm.superBound?.let {
                hasFilteredTypeAnnotations(it, owner, isOld, annotationFilter, valueEvaluator)
            } == true ||
                norm.extendsBound?.let {
                    hasFilteredTypeAnnotations(it, owner, isOld, annotationFilter, valueEvaluator)
                } == true
        else -> false
    }
}

/**
 * Returns `true` when [oldParams] and [newParams] differ in count, names, `reified` modifiers,
 * declaration annotations, or upper bounds (including nullability when [trackNullability] is `true`
 * and type-use annotations when [typeAnnotationFilter] is non-null).
 */
private fun typeParametersDiffer(
    oldParams: List<TypeParameterItem>,
    newParams: List<TypeParameterItem>,
    oldOwner: Item,
    newOwner: Item,
    trackNullability: Boolean,
    typeAnnotationFilter: Predicate<ApiAnnotation>?,
    valueEvaluator: DiffValueEvaluator,
): Boolean {
    if (oldParams.size != newParams.size) return true
    for (index in oldParams.indices) {
        val oldParam = oldParams[index]
        val newParam = newParams[index]
        if (oldParam.name != newParam.name || oldParam.isReified != newParam.isReified) {
            return true
        }
        if (
            typeAnnotationFilter != null &&
                !diffAnnotationLists(
                        oldParam.modifiers.annotations,
                        newParam.modifiers.annotations,
                        oldOwner,
                        newOwner,
                        typeAnnotationFilter,
                        valueEvaluator,
                    )
                    .isEmpty
        ) {
            return true
        }
        val oldBounds = oldParam.typeBounds
        val newBounds = newParam.typeBounds
        if (oldBounds.size != newBounds.size) return true
        for (boundIndex in oldBounds.indices) {
            val oldBound = oldBounds[boundIndex]
            val newBound = newBounds[boundIndex]
            val baseTypeChanged = oldBound.toTypeString() != newBound.toTypeString()
            if (
                baseTypeChanged ||
                    (trackNullability &&
                        typeNullabilityDiffers(oldBound, newBound, baseTypeChanged = false)) ||
                    (typeAnnotationFilter != null &&
                        typeAnnotationsDiffer(
                            oldBound,
                            newBound,
                            oldOwner,
                            newOwner,
                            typeAnnotationFilter,
                            valueEvaluator,
                        ))
            ) {
                return true
            }
        }
    }
    return false
}

/**
 * Returns a comparison key for [type], encoding all four [ApiNullability] states when
 * [trackNullability] is `true` and filtered type-use annotations when [typeAnnotationFilter] is
 * non-null.
 */
private fun classTypeComparisonKey(
    type: ClassTypeItem,
    owner: Item,
    apiName: String,
    trackNullability: Boolean,
    typeAnnotationFilter: Predicate<ApiAnnotation>?,
    valueEvaluator: DiffValueEvaluator,
): String =
    if (trackNullability || typeAnnotationFilter != null) {
        buildString {
            appendTypeKey(
                type,
                owner,
                apiName,
                trackNullability,
                typeAnnotationFilter,
                valueEvaluator
            )
        }
    } else {
        type.toTypeString()
    }

/**
 * Appends a canonical key for [type] encoding every node's [ApiNullability] (when
 * [trackNullability] is `true`) and filtered type-use annotations (when [typeAnnotationFilter] is
 * non-null).
 */
private fun StringBuilder.appendTypeKey(
    type: TypeItem,
    owner: Item,
    apiName: String,
    trackNullability: Boolean,
    typeAnnotationFilter: Predicate<ApiAnnotation>?,
    valueEvaluator: DiffValueEvaluator,
) {
    when (type) {
        is LambdaTypeItem ->
            appendTypeKey(
                type.asJvmClassType(),
                owner,
                apiName,
                trackNullability,
                typeAnnotationFilter,
                valueEvaluator,
            )
        is ClassTypeItem -> {
            val outer = type.outerClassType
            if (outer != null) {
                appendTypeKey(
                    outer,
                    owner,
                    apiName,
                    trackNullability,
                    typeAnnotationFilter,
                    valueEvaluator,
                )
                append('.')
                append(type.className)
            } else {
                append(type.qualifiedName)
            }
            if (type.arguments.isNotEmpty()) {
                append('<')
                type.arguments.forEachIndexed { index, arg ->
                    if (index > 0) append(',')
                    appendTypeKey(
                        arg,
                        owner,
                        apiName,
                        trackNullability,
                        typeAnnotationFilter,
                        valueEvaluator,
                    )
                }
                append('>')
            }
            appendTypeMetadataTags(
                type,
                owner,
                apiName,
                trackNullability,
                typeAnnotationFilter,
                valueEvaluator,
            )
        }
        is ArrayTypeItem -> {
            appendTypeKey(
                type.componentType,
                owner,
                apiName,
                trackNullability,
                typeAnnotationFilter,
                valueEvaluator,
            )
            append(if (type.isVarargs) "..." else "[]")
            appendTypeMetadataTags(
                type,
                owner,
                apiName,
                trackNullability,
                typeAnnotationFilter,
                valueEvaluator,
            )
        }
        is WildcardTypeItem -> {
            append('?')
            val superBound = type.superBound
            if (superBound != null) {
                append(" super ")
                appendTypeKey(
                    superBound,
                    owner,
                    apiName,
                    trackNullability,
                    typeAnnotationFilter,
                    valueEvaluator,
                )
            } else {
                val extendsBound = type.extendsBound
                if (extendsBound != null) {
                    append(" extends ")
                    appendTypeKey(
                        extendsBound,
                        owner,
                        apiName,
                        trackNullability,
                        typeAnnotationFilter,
                        valueEvaluator,
                    )
                }
            }
            appendTypeMetadataTags(
                type,
                owner,
                apiName,
                trackNullability,
                typeAnnotationFilter,
                valueEvaluator,
            )
        }
        is VariableTypeItem -> {
            append(type.name)
            appendTypeMetadataTags(
                type,
                owner,
                apiName,
                trackNullability,
                typeAnnotationFilter,
                valueEvaluator,
            )
        }
        is PrimitiveTypeItem -> {
            append(type.kind.primitiveName)
            appendTypeMetadataTags(
                type,
                owner,
                apiName,
                trackNullability,
                typeAnnotationFilter,
                valueEvaluator,
            )
        }
        else -> {
            append(type.toTypeString())
            appendTypeMetadataTags(
                type,
                owner,
                apiName,
                trackNullability,
                typeAnnotationFilter,
                valueEvaluator,
            )
        }
    }
}

private fun StringBuilder.appendTypeMetadataTags(
    type: TypeItem,
    owner: Item,
    apiName: String,
    trackNullability: Boolean,
    typeAnnotationFilter: Predicate<ApiAnnotation>?,
    valueEvaluator: DiffValueEvaluator,
) {
    if (trackNullability) {
        append('#')
        append(type.nullability.name)
    }
    if (typeAnnotationFilter != null) {
        val filtered =
            type.annotations.filter {
                valueEvaluator.matchesAnnotationFilter(it, typeAnnotationFilter, owner, apiName)
            }
        if (filtered.isNotEmpty()) {
            val sortedKeys =
                filtered
                    .map { ann ->
                        val attrs =
                            valueEvaluator.canonicalAttributeKey(ann, owner, apiName).joinToString(
                                ","
                            ) { (k, v) ->
                                "$k=${v.toCanonicalTag()}"
                            }
                        "${ann.qualifiedName}($attrs)"
                    }
                    .sorted()
            for (key in sortedKeys) {
                append('@')
                append(key)
            }
        }
    }
}

/**
 * Returns [cls]'s superclass type comparison key, treating `java.lang.Object` as `null` and
 * including generic type-argument nullability/annotations when enabled.
 */
private fun effectiveSuperClassType(
    cls: ClassItem,
    apiName: String,
    trackNullability: Boolean,
    typeAnnotationFilter: Predicate<ApiAnnotation>?,
    valueEvaluator: DiffValueEvaluator,
): String? {
    val superType = cls.superClassType ?: return null
    return if (superType.qualifiedName == JAVA_LANG_OBJECT) {
        null
    } else {
        classTypeComparisonKey(
            superType,
            cls,
            apiName,
            trackNullability,
            typeAnnotationFilter,
            valueEvaluator,
        )
    }
}

/**
 * Computes removed and added [ApiType] entries between [oldTypes] and [newTypes], keyed by
 * [keySelector] (defaulting to [ApiType.toTypeString]) and sorted ascending.
 */
private fun <T : ApiType> diffTypeLists(
    oldTypes: List<T>,
    newTypes: List<T>,
    keySelector: (T) -> String = { it.toTypeString() },
): Pair<List<T>, List<T>> = diffTypeLists(oldTypes, newTypes, keySelector, keySelector)

/**
 * Computes removed and added [ApiType] entries between [oldTypes] and [newTypes], keyed
 * independently by [oldKeySelector] and [newKeySelector] and sorted ascending.
 */
private fun <T : ApiType> diffTypeLists(
    oldTypes: List<T>,
    newTypes: List<T>,
    oldKeySelector: (T) -> String,
    newKeySelector: (T) -> String,
): Pair<List<T>, List<T>> {
    val oldKeyed = oldTypes.map { it to oldKeySelector(it) }
    val newKeyed = newTypes.map { it to newKeySelector(it) }
    val oldKeys = oldKeyed.mapTo(mutableSetOf()) { it.second }
    val newKeys = newKeyed.mapTo(mutableSetOf()) { it.second }
    val removed =
        oldKeyed
            .filter { it.second !in newKeys }
            .sortedBy { it.second }
            .map { it.first }
            .unmodifiable()
    val added =
        newKeyed
            .filter { it.second !in oldKeys }
            .sortedBy { it.second }
            .map { it.first }
            .unmodifiable()
    return Pair(removed, added)
}

/** Computes an [ApiInheritanceChange] when [old] or [new] is inherited from a supertype. */
private fun computeInheritanceChange(
    old: InheritableItem,
    new: InheritableItem,
): ApiInheritanceChange? {
    val oldFrom = old.inheritedFrom?.qualifiedName
    val newFrom = new.inheritedFrom?.qualifiedName
    return when {
        oldFrom != null && newFrom == null ->
            SimpleApiInheritanceChange(
                kind = ApiInheritanceChangeKind.INHERITED_TO_LOCAL,
                oldInheritedFrom = oldFrom,
                newInheritedFrom = null,
            )
        oldFrom == null && newFrom != null ->
            SimpleApiInheritanceChange(
                kind = ApiInheritanceChangeKind.LOCAL_TO_INHERITED,
                oldInheritedFrom = null,
                newInheritedFrom = newFrom,
            )
        else -> null
    }
}

/** Follows any [InheritableItem.inheritedFromItem] chain to the original declaring item. */
private fun InheritableItem.rootDeclaringItem(): InheritableItem {
    var current = this
    while (true) {
        val next = current.inheritedFromItem ?: return current
        if (next === current) return current
        current = next
    }
}

/** Immutable public [ApiIssue] descriptor for [ModelIssues.INVALID_SIGNATURE_VALUE]. */
private val INVALID_SIGNATURE_VALUE_API_ISSUE: ApiIssue =
    ModelIssues.INVALID_SIGNATURE_VALUE.toApiIssue()

/** Synthetic attribute name used when an annotation's attribute list itself cannot be parsed. */
private const val UNPARSED_ATTRIBUTES_KEY = "<unparsed>"

/**
 * Comparable wrapper distinguishing validly parsed value strings from raw unparsed fallback text so
 * a fallback can never collide with a valid string literal.
 */
private sealed interface ComparableValue : Comparable<ComparableValue> {
    /** Encodes this value into an unambiguous length-prefixed tag for type-comparison keys. */
    fun toCanonicalTag(): String

    data class Parsed(val valueString: String) : ComparableValue {
        override fun toCanonicalTag(): String = "P:${valueString.length}:$valueString"

        override fun compareTo(other: ComparableValue): Int =
            when (other) {
                is Parsed -> valueString.compareTo(other.valueString)
                is RawFallback -> -1
            }
    }

    data class RawFallback(val rawText: String?) : ComparableValue {
        override fun toCanonicalTag(): String =
            if (rawText == null) "R:-1:" else "R:${rawText.length}:$rawText"

        override fun compareTo(other: ComparableValue): Int =
            when (other) {
                is Parsed -> 1
                is RawFallback ->
                    when {
                        rawText == null && other.rawText == null -> 0
                        rawText == null -> -1
                        other.rawText == null -> 1
                        else -> rawText.compareTo(other.rawText)
                    }
            }
    }
}

/**
 * Wrapper preserving [ConstantValue.equals] semantics while staying distinct from
 * [ComparableValue.RawFallback].
 */
private data class ParsedConstantValue(val value: ConstantValue)

/**
 * Returns the best available [FileLocation] for [owner], falling back from parameters to their
 * owning callable or property.
 */
private fun itemLocation(owner: Item): FileLocation =
    owner.fileLocation.takeIf { it != FileLocation.UNKNOWN }
        ?: owner.parent?.fileLocation
        ?: FileLocation.UNKNOWN

/** Returns the best available [FileLocation] for [annotation], falling back to [owner]. */
private fun annotationLocation(annotation: ApiAnnotation, owner: Item): FileLocation =
    (annotation as? AnnotationItem)?.fileLocation?.takeIf { it != FileLocation.UNKNOWN }
        ?: itemLocation(owner)

/** Identity-based `(owner, target)` key so cached [TypeItem]s deduplicate per owning [Item]. */
private class IdentityKey(private val owner: Any, private val target: Any) {
    override fun equals(other: Any?): Boolean =
        other is IdentityKey && owner === other.owner && target === other.target

    override fun hashCode(): Int =
        31 * System.identityHashCode(owner) + System.identityHashCode(target)
}

/**
 * Resolves duplicated inherited members (and their duplicated parameters) back to their declaring
 * item for diagnostic deduplication.
 */
private fun effectiveDiagnosticOwner(owner: Item): Item =
    when (owner) {
        is InheritableItem -> owner.rootDeclaringItem()
        is ParameterItem -> {
            val declaringParent = (owner.parent as? InheritableItem)?.rootDeclaringItem()
            when (declaringParent) {
                is MethodItem -> declaringParent.parameters.getOrNull(owner.parameterIndex) ?: owner
                is PropertyItem ->
                    declaringParent.contextParameters.getOrNull(owner.parameterIndex) ?: owner
                else -> owner
            }
        }
        else -> owner
    }

/**
 * Evaluates lazy signature values during diffing, either propagating failures (when
 * [ApiDiffOptions.diagnosticHandler] is `null`) or reporting deduplicated
 * [ModelIssues.INVALID_SIGNATURE_VALUE] diagnostics and falling back to raw-text comparison.
 */
private class DiffValueEvaluator(private val options: ApiDiffOptions) {
    private val diagnosticHandler = options.diagnosticHandler
    private val reportedTargets = mutableSetOf<IdentityKey>()
    private val annotationsWithReportedAttribute = mutableSetOf<IdentityKey>()

    fun matchesAnnotationFilter(
        annotation: ApiAnnotation,
        annotationFilter: Predicate<ApiAnnotation>,
        owner: Item,
        isOld: Boolean,
    ): Boolean =
        matchesAnnotationFilter(
            annotation,
            annotationFilter,
            owner,
            if (isOld) options.oldApiName else options.newApiName,
        )

    fun matchesAnnotationFilter(
        annotation: ApiAnnotation,
        annotationFilter: Predicate<ApiAnnotation>,
        owner: Item,
        apiName: String,
    ): Boolean {
        if (diagnosticHandler == null) {
            return annotationFilter.test(annotation)
        }
        val effectiveOwner = effectiveDiagnosticOwner(owner)
        // Fast-path DEFAULT_ANNOTATION_FILTER for @java.lang.Deprecated without forcing eager
        // evaluation of attribute values (which canonicalAttributeKey evaluates per attribute).
        if (
            annotationFilter === ApiDiffOptions.DEFAULT_ANNOTATION_FILTER &&
                annotation is AnnotationItem &&
                annotation.qualifiedName == JAVA_LANG_DEPRECATED
        ) {
            return evaluateOrFallback(
                ownerKey = effectiveOwner,
                target = annotation,
                suppressIfInAnnotationSet = true,
                location = annotationLocation(annotation, owner),
                apiName = apiName,
                description =
                    "attributes of annotation @${annotation.qualifiedName} on ${owner.describe()}",
                evaluate = { annotation.attributes.any { it.name != "forRemoval" } },
                fallback = { true },
            )
        }
        return evaluateOrFallback(
            ownerKey = effectiveOwner,
            target = annotation,
            suppressIfInAnnotationSet = true,
            location = annotationLocation(annotation, owner),
            apiName = apiName,
            description = "annotation @${annotation.qualifiedName} on ${owner.describe()}",
            evaluate = { annotationFilter.test(annotation) },
            fallback = { true },
        )
    }

    /** Returns `true` when [modifiers] carries `@Deprecated(forRemoval = true)`. */
    fun isDeprecatedForRemoval(modifiers: ApiModifiers, owner: Item, apiName: String): Boolean {
        val deprecated = modifiers.findAnnotation(JAVA_LANG_DEPRECATED) ?: return false
        if (diagnosticHandler == null) {
            return deprecated.attributeValue("forRemoval")?.asBoolean() == true
        }
        val effectiveOwner = effectiveDiagnosticOwner(owner)
        if (deprecated is AnnotationItem) {
            val attr =
                evaluateOrFallback(
                    ownerKey = effectiveOwner,
                    target = deprecated,
                    location = annotationLocation(deprecated, owner),
                    apiName = apiName,
                    description =
                        "attributes of annotation @${deprecated.qualifiedName} on " +
                            owner.describe(),
                    evaluate = { deprecated.findAttribute("forRemoval") },
                    fallback = {
                        return false
                    },
                )
            if (attr != null) {
                return evaluateOrFallback(
                    ownerKey = effectiveOwner,
                    target = attr,
                    secondaryTarget = deprecated,
                    annotationOwner = deprecated,
                    location = annotationLocation(deprecated, owner),
                    apiName = apiName,
                    description =
                        "attribute 'forRemoval' of @${deprecated.qualifiedName} on " +
                            owner.describe(),
                    evaluate = { attr.value.asBoolean() == true },
                    fallback = { attr.rawValueText?.trim() == "true" },
                )
            }
        }
        return evaluateOrFallback(
            ownerKey = effectiveOwner,
            target = deprecated,
            location = annotationLocation(deprecated, owner),
            apiName = apiName,
            description =
                "attribute 'forRemoval' of @${deprecated.qualifiedName} on ${owner.describe()}",
            evaluate = { deprecated.attributeValue("forRemoval")?.asBoolean() == true },
            fallback = { false },
        )
    }

    fun canonicalAttributeKey(
        annotation: ApiAnnotation,
        owner: Item,
        isOld: Boolean,
    ): List<Pair<String, ComparableValue>> =
        canonicalAttributeKey(
            annotation,
            owner,
            if (isOld) options.oldApiName else options.newApiName,
        )

    /** Returns sorted explicit attribute `(name, value)` pairs for annotation matching. */
    fun canonicalAttributeKey(
        annotation: ApiAnnotation,
        owner: Item,
        apiName: String,
    ): List<Pair<String, ComparableValue>> {
        if (diagnosticHandler == null) {
            return annotation.explicitAttributes.entries
                .sortedBy { it.key }
                .map { (key, value) -> key to ComparableValue.Parsed(value.toValueString()) }
        }
        val effectiveOwner = effectiveDiagnosticOwner(owner)
        if (annotation is AnnotationItem) {
            val attributes =
                evaluateOrFallback(
                    ownerKey = effectiveOwner,
                    target = annotation,
                    location = annotationLocation(annotation, owner),
                    apiName = apiName,
                    description =
                        "attributes of annotation @${annotation.qualifiedName} on " +
                            owner.describe(),
                    evaluate = { annotation.attributes },
                    fallback = {
                        return listOf(UNPARSED_ATTRIBUTES_KEY to ComparableValue.RawFallback(null))
                    },
                )
            return attributes
                .sortedBy { it.name }
                .map { attr ->
                    val value =
                        evaluateOrFallback(
                            ownerKey = effectiveOwner,
                            target = attr,
                            secondaryTarget = annotation,
                            annotationOwner = annotation,
                            location = annotationLocation(annotation, owner),
                            apiName = apiName,
                            description =
                                "attribute '${attr.name}' of @${annotation.qualifiedName} on " +
                                    owner.describe(),
                            evaluate = { ComparableValue.Parsed(attr.value.toValueString()) },
                            fallback = { ComparableValue.RawFallback(attr.rawValueText?.trim()) },
                        )
                    attr.name to value
                }
        }
        return evaluateOrFallback(
            ownerKey = effectiveOwner,
            target = annotation,
            location = annotationLocation(annotation, owner),
            apiName = apiName,
            description = "annotation @${annotation.qualifiedName} on ${owner.describe()}",
            evaluate = {
                annotation.explicitAttributes.entries
                    .sortedBy { it.key }
                    .map { (key, value) -> key to ComparableValue.Parsed(value.toValueString()) }
            },
            fallback = { listOf(UNPARSED_ATTRIBUTES_KEY to ComparableValue.RawFallback(null)) },
        )
    }

    /** Returns a comparison key for [method]'s annotation default value, or `null` when absent. */
    fun defaultValueKey(method: MethodItem, apiName: String): ComparableValue? {
        if (diagnosticHandler == null) {
            return method.defaultValue?.let { ComparableValue.Parsed(it.toValueString()) }
        }
        val effectiveOwner = effectiveDiagnosticOwner(method)
        return evaluateOrFallback(
            ownerKey = effectiveOwner,
            target = effectiveOwner,
            location = itemLocation(method),
            apiName = apiName,
            description = "default value of ${method.describe()}",
            evaluate = { method.defaultValue?.let { ComparableValue.Parsed(it.toValueString()) } },
            fallback = { ComparableValue.RawFallback(method.rawDefaultValueText?.trim()) },
        )
    }

    /** Returns a comparison key for [field]'s constant value, or `null` when absent. */
    fun constantValueKey(field: FieldItem, apiName: String): Any? {
        if (diagnosticHandler == null) {
            return field.constantValue
        }
        val effectiveOwner = effectiveDiagnosticOwner(field)
        return evaluateOrFallback(
            ownerKey = effectiveOwner,
            target = effectiveOwner,
            location = itemLocation(field),
            apiName = apiName,
            description = "constant value of ${field.describe()}",
            evaluate = { field.constantValue?.let { ParsedConstantValue(it) } },
            fallback = { ComparableValue.RawFallback(field.rawConstantValueText?.trim()) },
        )
    }

    private inline fun <T> evaluateOrFallback(
        ownerKey: Any,
        target: Any,
        secondaryTarget: Any? = null,
        suppressIfInAnnotationSet: Boolean = false,
        annotationOwner: ApiAnnotation? = null,
        location: FileLocation,
        apiName: String,
        description: String,
        evaluate: () -> T,
        fallback: () -> T,
    ): T {
        val handler = diagnosticHandler ?: return evaluate()
        return try {
            evaluate()
        } catch (e: ValueProviderException) {
            reportOnce(
                handler,
                ownerKey,
                target,
                secondaryTarget,
                suppressIfInAnnotationSet,
                annotationOwner,
                location,
                apiName,
                description,
                e,
            )
            fallback()
        } catch (e: ParseException) {
            reportOnce(
                handler,
                ownerKey,
                target,
                secondaryTarget,
                suppressIfInAnnotationSet,
                annotationOwner,
                location,
                apiName,
                description,
                e,
            )
            fallback()
        } catch (e: IllegalArgumentException) {
            reportOnce(
                handler,
                ownerKey,
                target,
                secondaryTarget,
                suppressIfInAnnotationSet,
                annotationOwner,
                location,
                apiName,
                description,
                e,
            )
            fallback()
        } catch (e: IllegalStateException) {
            reportOnce(
                handler,
                ownerKey,
                target,
                secondaryTarget,
                suppressIfInAnnotationSet,
                annotationOwner,
                location,
                apiName,
                description,
                e,
            )
            fallback()
        }
    }

    private fun reportOnce(
        handler: Consumer<ApiDiagnostic>,
        ownerKey: Any,
        target: Any,
        secondaryTarget: Any?,
        suppressIfInAnnotationSet: Boolean,
        annotationOwner: ApiAnnotation?,
        location: FileLocation,
        apiName: String,
        description: String,
        error: Throwable,
    ) {
        val targetKey = IdentityKey(ownerKey, target)
        if (suppressIfInAnnotationSet && targetKey in annotationsWithReportedAttribute) {
            return
        }
        if (secondaryTarget != null && IdentityKey(ownerKey, secondaryTarget) in reportedTargets) {
            return
        }
        if (!reportedTargets.add(targetKey)) {
            return
        }
        if (annotationOwner != null) {
            annotationsWithReportedAttribute.add(IdentityKey(ownerKey, annotationOwner))
        }
        val detail = error.message?.takeIf { it.isNotBlank() } ?: error.javaClass.simpleName
        val message = "Failed to evaluate $description in $apiName: $detail"
        val detachedLocation = location.detached()
        val report =
            Report(
                severity = ModelIssues.INVALID_SIGNATURE_VALUE.defaultLevel,
                relativePath = detachedLocation.filename,
                line = detachedLocation.line,
                message = message,
                issue = ModelIssues.INVALID_SIGNATURE_VALUE,
            )
        val formattedMessage = DefaultReportFormatter.DEFAULT.format(report)
        handler.accept(
            DefaultApiDiagnostic(
                issue = INVALID_SIGNATURE_VALUE_API_ISSUE,
                effectiveSeverity =
                    ModelIssues.INVALID_SIGNATURE_VALUE.defaultLevel.toApiSeverity(),
                message = message,
                fileLocation = detachedLocation,
                formattedMessage = formattedMessage,
            )
        )
    }
}

/**
 * Deterministic comparator for unmatched repeatable annotations with the same qualified name,
 * ordering lexicographically by sorted explicit `(attributeName, attributeValue)` pairs.
 */
private val ANNOTATION_ENTRY_COMPARATOR:
    Comparator<Pair<ApiAnnotation, List<Pair<String, ComparableValue>>>> =
    Comparator { a, b ->
        val aKey = a.second
        val bKey = b.second
        val minSize = minOf(aKey.size, bKey.size)
        for (i in 0 until minSize) {
            val nameCmp = aKey[i].first.compareTo(bKey[i].first)
            if (nameCmp != 0) return@Comparator nameCmp
            val valueCmp = aKey[i].second.compareTo(bKey[i].second)
            if (valueCmp != 0) return@Comparator valueCmp
        }
        aKey.size.compareTo(bKey.size)
    }

/**
 * Computes JDiff-style percentage difference, returning 100.0% when an empty container (0 old and 0
 * new local children) has declaration changes or non-zero weighted changes (for example, changes on
 * members inherited from hidden superclasses).
 */
private fun computePercentDifference(
    oldCount: Int,
    newCount: Int,
    weightedChanges: Double,
    hasDeclarationChanges: Boolean,
): Double {
    val denom = oldCount + newCount
    if (denom == 0) {
        return if (hasDeclarationChanges || weightedChanges > 0.0) 100.0 else 0.0
    }
    return 100.0 * minOf(1.0, weightedChanges / denom.toDouble())
}

/** Returns an unmodifiable view of this list (or [emptyList] when empty). */
private fun <T> List<T>.unmodifiable(): List<T> =
    if (isEmpty()) emptyList() else Collections.unmodifiableList(this)

/** Returns an unmodifiable view of this set (or [emptySet] when empty). */
private fun <T> Set<T>.unmodifiable(): Set<T> =
    if (isEmpty()) emptySet() else Collections.unmodifiableSet(this)

/** Shared empty [ApiModifierChanges] sentinel when no modifier or visibility change occurred. */
private val EMPTY_MODIFIER_CHANGES: ApiModifierChanges =
    SimpleApiModifierChanges(
        addedModifiers = emptySet(),
        removedModifiers = emptySet(),
        oldVisibility = null,
        newVisibility = null,
        isOldDeprecatedForRemoval = false,
        isNewDeprecatedForRemoval = false,
    )

/** Shared empty [ApiAnnotationChanges] sentinel when no tracked annotation changed. */
private val EMPTY_ANNOTATION_CHANGES: ApiAnnotationChanges =
    SimpleApiAnnotationChanges(
        removed = emptyList(),
        added = emptyList(),
        changed = emptyList(),
    )

/** Concrete [ApiModifierChanges] implementation produced by [CodebaseApiDifferProvider]. */
private class SimpleApiModifierChanges(
    override val addedModifiers: Set<ApiModifier>,
    override val removedModifiers: Set<ApiModifier>,
    override val oldVisibility: ApiVisibility?,
    override val newVisibility: ApiVisibility?,
    override val isOldDeprecatedForRemoval: Boolean,
    override val isNewDeprecatedForRemoval: Boolean,
) : ApiModifierChanges {
    override fun hasVisibilityChanged(): Boolean = oldVisibility != null || newVisibility != null

    override fun hasDeprecatedForRemovalChanged(): Boolean =
        isOldDeprecatedForRemoval != isNewDeprecatedForRemoval

    override val isEmpty: Boolean
        get() =
            addedModifiers.isEmpty() &&
                removedModifiers.isEmpty() &&
                !hasVisibilityChanged() &&
                !hasDeprecatedForRemovalChanged()
}

/** Concrete [ApiAnnotationChange] implementation produced by [CodebaseApiDifferProvider]. */
private class SimpleApiAnnotationChange(
    override val oldAnnotation: ApiAnnotation,
    override val newAnnotation: ApiAnnotation,
) : ApiAnnotationChange

/** Concrete [ApiAnnotationChanges] implementation produced by [CodebaseApiDifferProvider]. */
private class SimpleApiAnnotationChanges(
    override val removed: List<ApiAnnotation>,
    override val added: List<ApiAnnotation>,
    override val changed: List<ApiAnnotationChange>,
) : ApiAnnotationChanges {
    override val isEmpty: Boolean
        get() = removed.isEmpty() && added.isEmpty() && changed.isEmpty()
}

/** Concrete [ApiParameterChange] implementation produced by [CodebaseApiDifferProvider]. */
private class SimpleApiParameterChange(
    override val index: Int,
    override val oldParameter: ApiParameter,
    override val newParameter: ApiParameter,
    private val typeChanged: Boolean,
    private val nullabilityChanged: Boolean,
    private val nameChanged: Boolean,
    private val defaultValueChanged: Boolean,
    private val kindChanged: Boolean,
    private val varargsChanged: Boolean,
    override val modifierChanges: ApiModifierChanges,
    override val annotationChanges: ApiAnnotationChanges,
) : ApiParameterChange {
    override fun hasTypeChanged(): Boolean = typeChanged

    override fun hasNullabilityChanged(): Boolean = nullabilityChanged

    override fun hasNameChanged(): Boolean = nameChanged

    override fun hasDefaultValueChanged(): Boolean = defaultValueChanged

    override fun hasKindChanged(): Boolean = kindChanged

    override fun hasVarargsChanged(): Boolean = varargsChanged
}

/** Concrete [ApiInheritanceChange] implementation produced by [CodebaseApiDifferProvider]. */
private class SimpleApiInheritanceChange(
    override val kind: ApiInheritanceChangeKind,
    override val oldInheritedFrom: String?,
    override val newInheritedFrom: String?,
) : ApiInheritanceChange

/** Concrete [ApiDocChange] implementation produced by [CodebaseApiDifferProvider]. */
private class SimpleApiDocChange(
    override val oldDocumentation: ApiDocumentation?,
    override val newDocumentation: ApiDocumentation?,
) : ApiDocChange

/** Concrete [ApiPackageChange] implementation produced by [CodebaseApiDifferProvider]. */
private class SimpleApiPackageChange(
    override val modifierChanges: ApiModifierChanges,
    override val annotationChanges: ApiAnnotationChanges,
    override val docChange: ApiDocChange?,
) : ApiPackageChange {
    override fun hasDeclarationChanges(): Boolean =
        !modifierChanges.isEmpty || !annotationChanges.isEmpty || docChange != null
}

/** Concrete [ApiClassChange] implementation produced by [CodebaseApiDifferProvider]. */
private class SimpleApiClassChange(
    private val kindChanged: Boolean,
    private val typeParametersChanged: Boolean,
    private val superClassChanged: Boolean,
    override val removedInterfaces: List<ApiClassType>,
    override val addedInterfaces: List<ApiClassType>,
    override val removedPermitTypes: List<ApiClassType>,
    override val addedPermitTypes: List<ApiClassType>,
    override val modifierChanges: ApiModifierChanges,
    override val annotationChanges: ApiAnnotationChanges,
    override val docChange: ApiDocChange?,
    override val isNewlyDeprecated: Boolean,
    override val isOldForRemoval: Boolean,
    override val isNewForRemoval: Boolean,
) : ApiClassChange {
    override fun hasKindChanged(): Boolean = kindChanged

    override fun hasTypeParametersChanged(): Boolean = typeParametersChanged

    override fun hasSuperClassChanged(): Boolean = superClassChanged

    override fun hasForRemovalChanged(): Boolean = isOldForRemoval != isNewForRemoval

    override fun hasDeclarationChanges(): Boolean =
        kindChanged ||
            typeParametersChanged ||
            superClassChanged ||
            removedInterfaces.isNotEmpty() ||
            addedInterfaces.isNotEmpty() ||
            removedPermitTypes.isNotEmpty() ||
            addedPermitTypes.isNotEmpty() ||
            !modifierChanges.isEmpty ||
            !annotationChanges.isEmpty ||
            docChange != null ||
            hasForRemovalChanged()
}

/** Concrete [ApiTypeAliasChange] implementation produced by [CodebaseApiDifferProvider]. */
private class SimpleApiTypeAliasChange(
    private val aliasedTypeChanged: Boolean,
    private val aliasedTypeNullabilityChanged: Boolean,
    private val typeParametersChanged: Boolean,
    override val modifierChanges: ApiModifierChanges,
    override val annotationChanges: ApiAnnotationChanges,
    override val docChange: ApiDocChange?,
    override val isNewlyDeprecated: Boolean,
    override val isOldForRemoval: Boolean,
    override val isNewForRemoval: Boolean,
) : ApiTypeAliasChange {
    override fun hasAliasedTypeChanged(): Boolean = aliasedTypeChanged

    override fun hasAliasedTypeNullabilityChanged(): Boolean = aliasedTypeNullabilityChanged

    override fun hasTypeParametersChanged(): Boolean = typeParametersChanged

    override fun hasForRemovalChanged(): Boolean = isOldForRemoval != isNewForRemoval
}

/** Concrete [ApiConstructorChange] implementation produced by [CodebaseApiDifferProvider]. */
private class SimpleApiConstructorChange(
    private val typeParametersChanged: Boolean,
    private val parameterTypesChanged: Boolean,
    override val parameterChanges: List<ApiParameterChange>,
    override val removedThrowsTypes: List<ApiType>,
    override val addedThrowsTypes: List<ApiType>,
    override val modifierChanges: ApiModifierChanges,
    override val annotationChanges: ApiAnnotationChanges,
    override val docChange: ApiDocChange?,
    override val isOldForRemoval: Boolean,
    override val isNewForRemoval: Boolean,
) : ApiConstructorChange {
    override fun hasTypeParametersChanged(): Boolean = typeParametersChanged

    override fun hasParameterTypesChanged(): Boolean = parameterTypesChanged

    override fun hasForRemovalChanged(): Boolean = isOldForRemoval != isNewForRemoval
}

/** Concrete [ApiMethodChange] implementation produced by [CodebaseApiDifferProvider]. */
private class SimpleApiMethodChange(
    private val typeParametersChanged: Boolean,
    private val returnTypeChanged: Boolean,
    private val returnNullabilityChanged: Boolean,
    private val parameterTypesChanged: Boolean,
    override val parameterChanges: List<ApiParameterChange>,
    override val removedThrowsTypes: List<ApiType>,
    override val addedThrowsTypes: List<ApiType>,
    private val defaultValueChanged: Boolean,
    override val modifierChanges: ApiModifierChanges,
    override val annotationChanges: ApiAnnotationChanges,
    override val docChange: ApiDocChange?,
    override val inheritanceChange: ApiInheritanceChange?,
    override val isOldForRemoval: Boolean,
    override val isNewForRemoval: Boolean,
) : ApiMethodChange {
    override fun hasTypeParametersChanged(): Boolean = typeParametersChanged

    override fun hasReturnTypeChanged(): Boolean = returnTypeChanged

    override fun hasReturnNullabilityChanged(): Boolean = returnNullabilityChanged

    override fun hasParameterTypesChanged(): Boolean = parameterTypesChanged

    override fun hasDefaultValueChanged(): Boolean = defaultValueChanged

    override fun hasForRemovalChanged(): Boolean = isOldForRemoval != isNewForRemoval
}

/** Concrete [ApiPropertyChange] implementation produced by [CodebaseApiDifferProvider]. */
private class SimpleApiPropertyChange(
    private val typeChanged: Boolean,
    private val nullabilityChanged: Boolean,
    private val receiverTypeChanged: Boolean,
    private val receiverNullabilityChanged: Boolean,
    override val contextParameterChanges: List<ApiParameterChange>,
    private val typeParametersChanged: Boolean,
    private val mutabilityChanged: Boolean,
    override val oldSetterVisibility: ApiVisibility?,
    override val newSetterVisibility: ApiVisibility?,
    override val getterChanges: ApiMethodChange?,
    override val setterChanges: ApiMethodChange?,
    override val backingFieldChanges: ApiFieldChange?,
    override val modifierChanges: ApiModifierChanges,
    override val annotationChanges: ApiAnnotationChanges,
    override val docChange: ApiDocChange?,
    override val inheritanceChange: ApiInheritanceChange?,
    override val isOldForRemoval: Boolean,
    override val isNewForRemoval: Boolean,
) : ApiPropertyChange {
    override fun hasTypeChanged(): Boolean = typeChanged

    override fun hasNullabilityChanged(): Boolean = nullabilityChanged

    override fun hasReceiverTypeChanged(): Boolean = receiverTypeChanged

    override fun hasReceiverNullabilityChanged(): Boolean = receiverNullabilityChanged

    override fun hasTypeParametersChanged(): Boolean = typeParametersChanged

    override fun hasMutabilityChanged(): Boolean = mutabilityChanged

    override fun hasSetterVisibilityChanged(): Boolean =
        oldSetterVisibility != null || newSetterVisibility != null

    override fun hasForRemovalChanged(): Boolean = isOldForRemoval != isNewForRemoval
}

/** Concrete [ApiFieldChange] implementation produced by [CodebaseApiDifferProvider]. */
private class SimpleApiFieldChange(
    private val typeChanged: Boolean,
    private val nullabilityChanged: Boolean,
    private val constantValueChanged: Boolean,
    private val enumConstantChanged: Boolean,
    override val modifierChanges: ApiModifierChanges,
    override val annotationChanges: ApiAnnotationChanges,
    override val docChange: ApiDocChange?,
    override val inheritanceChange: ApiInheritanceChange?,
    override val isOldForRemoval: Boolean,
    override val isNewForRemoval: Boolean,
) : ApiFieldChange {
    override fun hasTypeChanged(): Boolean = typeChanged

    override fun hasNullabilityChanged(): Boolean = nullabilityChanged

    override fun hasConstantValueChanged(): Boolean = constantValueChanged

    override fun hasEnumConstantChanged(): Boolean = enumConstantChanged

    override fun hasForRemovalChanged(): Boolean = isOldForRemoval != isNewForRemoval
}

/** Concrete [ApiClassDiffStats] implementation produced by [CodebaseApiDifferProvider]. */
private class SimpleApiClassDiffStats(
    override val percentDifference: Double,
    override val oldLocalMemberCount: Int,
    override val newLocalMemberCount: Int,
    override val constructorsRemoved: Int,
    override val constructorsAdded: Int,
    override val constructorsChanged: Int,
    override val methodsRemoved: Int,
    override val methodsAdded: Int,
    override val methodsChanged: Int,
    override val propertiesRemoved: Int,
    override val propertiesAdded: Int,
    override val propertiesChanged: Int,
    override val fieldsRemoved: Int,
    override val fieldsAdded: Int,
    override val fieldsChanged: Int,
) : ApiClassDiffStats

/** Concrete [ApiPackageDiffStats] implementation produced by [CodebaseApiDifferProvider]. */
private class SimpleApiPackageDiffStats(
    override val percentDifference: Double,
    override val oldClassCount: Int,
    override val newClassCount: Int,
    override val oldTypeAliasCount: Int,
    override val newTypeAliasCount: Int,
    override val classesRemoved: Int,
    override val classesAdded: Int,
    override val classesChanged: Int,
    override val typeAliasesRemoved: Int,
    override val typeAliasesAdded: Int,
    override val typeAliasesChanged: Int,
) : ApiPackageDiffStats

/** Concrete [ApiDiffSummary] implementation produced by [CodebaseApiDifferProvider]. */
private class SimpleApiDiffSummary(
    override val oldApiName: String,
    override val newApiName: String,
    override val percentDifference: Double,
    override val oldPackageCount: Int,
    override val newPackageCount: Int,
    override val packagesRemoved: Int,
    override val packagesAdded: Int,
    override val packagesChanged: Int,
    override val classesRemoved: Int,
    override val classesAdded: Int,
    override val classesChanged: Int,
    override val typeAliasesRemoved: Int,
    override val typeAliasesAdded: Int,
    override val typeAliasesChanged: Int,
    override val constructorsRemoved: Int,
    override val constructorsAdded: Int,
    override val constructorsChanged: Int,
    override val methodsRemoved: Int,
    override val methodsAdded: Int,
    override val methodsChanged: Int,
    override val propertiesRemoved: Int,
    override val propertiesAdded: Int,
    override val propertiesChanged: Int,
    override val fieldsRemoved: Int,
    override val fieldsAdded: Int,
    override val fieldsChanged: Int,
) : ApiDiffSummary
