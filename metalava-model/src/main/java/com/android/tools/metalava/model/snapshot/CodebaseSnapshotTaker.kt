/*
 * Copyright (C) 2024 The Android Open Source Project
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
import com.android.tools.metalava.model.BoundsTypeItem
import com.android.tools.metalava.model.ClassItem
import com.android.tools.metalava.model.ClassKind
import com.android.tools.metalava.model.Codebase
import com.android.tools.metalava.model.ConstructorItem
import com.android.tools.metalava.model.DelegatedVisitor
import com.android.tools.metalava.model.ExceptionTypeItem
import com.android.tools.metalava.model.FieldItem
import com.android.tools.metalava.model.FilterPredicate
import com.android.tools.metalava.model.Item
import com.android.tools.metalava.model.ItemDocumentation
import com.android.tools.metalava.model.ItemDocumentationFactory
import com.android.tools.metalava.model.ItemVisitor
import com.android.tools.metalava.model.MemberItem
import com.android.tools.metalava.model.MethodItem
import com.android.tools.metalava.model.ModifierList
import com.android.tools.metalava.model.PackageItem
import com.android.tools.metalava.model.ParameterItem
import com.android.tools.metalava.model.PropertyItem
import com.android.tools.metalava.model.RecordComponentItem
import com.android.tools.metalava.model.RecordComponents
import com.android.tools.metalava.model.SelectableItem
import com.android.tools.metalava.model.SkeletonClassItem
import com.android.tools.metalava.model.SourceFile
import com.android.tools.metalava.model.SourceLanguage
import com.android.tools.metalava.model.TypeArgumentTypeItem
import com.android.tools.metalava.model.TypeItem
import com.android.tools.metalava.model.TypeParameterItem
import com.android.tools.metalava.model.TypeParameterList
import com.android.tools.metalava.model.api.SelectedApi
import com.android.tools.metalava.model.api.SnapshotSelectedApi
import com.android.tools.metalava.model.api.SourceSelectedApi
import com.android.tools.metalava.model.item.AbstractSourceFile
import com.android.tools.metalava.model.item.DefaultCodebase
import com.android.tools.metalava.model.item.DefaultCodebaseAssembler
import com.android.tools.metalava.model.item.DefaultItemFactory
import com.android.tools.metalava.model.item.DefaultPropertyItem
import com.android.tools.metalava.model.item.PackageInfo
import com.android.tools.metalava.model.snapshottingFactory
import com.android.tools.metalava.model.type.TypeParameterListAndFactory
import com.android.tools.metalava.model.value.provider
import com.android.tools.metalava.model.visitors.unwrapDelegatingItem
import com.android.tools.metalava.reporter.FileLocation
import java.util.IdentityHashMap

/** Constructs a [Codebase] by taking a snapshot of another [Codebase] that is being visited. */
class CodebaseSnapshotTaker
private constructor(
    referenceVisitorFactory: (DelegatedVisitor) -> ItemVisitor,
    private val includeDocumentation: Boolean,
    private val revertItemGetter: (SelectableItem) -> SelectableItem?,
    private val isRevertedPredicate: (SelectableItem) -> Boolean,
    private val previouslyReleasedCodebase: Codebase?,
    private val memberReferenceFilter: FilterPredicate?,
    private val postSnapshotEmitFilter: FilterPredicate?,
    private val preFiltered: Boolean,
    private val addAdditionalOverrides: AdditionalOverrides,
) : DefaultCodebaseAssembler(), DelegatedVisitor {

    /**
     * The [Codebase] that is under construction.
     *
     * Initialized in [visitCodebase].
     */
    private lateinit var snapshotCodebase: DefaultCodebase

    override val codebase: DefaultCodebase
        get() = snapshotCodebase

    /**
     * The [ItemVisitor] to use in [createClassFromUnderlyingModel] to create a [ClassItem] that is
     * not emitted as part of the snapshot but is included because it is referenced from a
     * [ClassItem] that is emitted from the snapshot.
     */
    private val referenceVisitor = referenceVisitorFactory(this)

    override val itemFactory: DefaultItemFactory by
        lazy(LazyThreadSafetyMode.NONE) {
            DefaultItemFactory(
                snapshotCodebase,
                // Snapshots currently only support java.
                defaultSourceLanguage = SourceLanguage.JAVA,
            )
        }

    /**
     * The original [Codebase] that is being snapshotted construction.
     *
     * Initialized in [visitCodebase].
     */
    private lateinit var originalCodebase: Codebase

    private val globalTypeItemFactory by
        lazy(LazyThreadSafetyMode.NONE) {
            SnapshotTypeItemFactory(snapshotCodebase, originalCodebase)
        }

    /** Take a snapshot of this [ModifierList] for [snapshotCodebase]. */
    private fun ModifierList.snapshot() = snapshot(snapshotCodebase)

    /**
     * Take a snapshot of the modifiers for [itemToSnapshot].
     *
     * If [itemToSnapshot] is not [originalItem] then [originalItem] is being reverted to
     * [itemToSnapshot], so pass [originalItem]'s modifiers to [ModifierList.snapshot] to preserve
     * any annotations that are not included in signature files.
     */
    private fun snapshotModifiers(
        itemToSnapshot: Item,
        originalItem: Item,
    ): ModifierList {
        val revertFromModifiers =
            if (itemToSnapshot === originalItem) null else originalItem.modifiers
        return itemToSnapshot.modifiers.snapshot(snapshotCodebase, revertFromModifiers)
    }

    /**
     * Snapshots need to preserve class nesting when visiting otherwise [ClassItem.containingClass]
     * will not be initialized correctly.
     */
    override val requiresClassNesting: Boolean
        get() = false

    private lateinit var sourceFileCache: SnapshotSourceFileCache

    /**
     * Post-processor for post-revert member restoration, override elision recomputation, and emit
     * filtering.
     */
    private lateinit var revertPostProcessor: SnapshotRevertPostProcessor

    /**
     * Whether the initial `codebase.accept(definitionVisitor)` pass has completed.
     *
     * While `false`, property accessors for on-demand referenced classes created by
     * [createClassFromUnderlyingModel] are wired together at the end of the definition pass; once
     * `true`, they are wired as soon as the outermost reference visit completes.
     */
    private var definitionPassComplete = false

    /**
     * Maps original [Item]s visited during the active snapshot pass to their snapshotted
     * counterparts so [wirePropertyAccessors] can remap property accessors onto snapshotted items
     * and wire inverse [com.android.tools.metalava.model.PossiblyPropertyRelated.property]
     * pointers.
     */
    private val snapshotItems = IdentityHashMap<Item, Item>()

    /**
     * Snapshotted properties paired with their original [PropertyItem] awaiting accessor wiring.
     */
    private val pendingPropertyLinks = mutableListOf<Pair<DefaultPropertyItem, PropertyItem>>()

    /** Re-entrancy depth for on-demand [createClassFromUnderlyingModel] reference visits. */
    private var referenceVisitDepth = 0

    override fun visitCodebase(codebase: Codebase) {
        this.originalCodebase = codebase
        val newCodebase =
            DefaultCodebase(
                location = codebase.location,
                description = "snapshot of ${codebase.description}",
                preFiltered = preFiltered,
                config = codebase.config,
                trustedApi = true,
                // Supports documentation if the copied codebase does.
                supportsDocumentation = codebase.supportsDocumentation,
                assembler = this,
                // Create a [SnapshotSelectedApi] instance that will be populated from information
                // retrieved from the original [SelectedApi].
                selectedApiFactory = SelectedApi.SNAPSHOT_FACTORY,
            )

        this.snapshotCodebase = newCodebase
        this.sourceFileCache = SnapshotSourceFileCache(newCodebase)
        this.revertPostProcessor =
            SnapshotRevertPostProcessor(
                snapshotTaker = this,
                originalCodebase = codebase,
                snapshotCodebase = newCodebase,
                revertItemGetter = revertItemGetter,
                isRevertedPredicate = isRevertedPredicate,
                previouslyReleasedCodebase = previouslyReleasedCodebase,
                memberReferenceFilter = memberReferenceFilter,
                postSnapshotEmitFilter = postSnapshotEmitFilter,
                addAdditionalOverrides = addAdditionalOverrides,
            )
    }

    override fun getPackageInfoFromUnderlyingModel(packageName: String): PackageInfo {
        val originalPackage =
            originalCodebase.resolvePackage(packageName)
                ?: error(
                    "Snapshot requires all packages are present in the original codebase but it cannot find '$packageName'"
                )

        var originalAnnotations = originalPackage.modifiers.annotations
        val annotations = originalAnnotations.map { it.snapshot(snapshotCodebase) }
        return PackageInfo(
            fileLocationSource = originalPackage.fileLocationSource,
            sourcePosition = originalPackage.sourcePosition,
            sourceFile = originalPackage.sourceFile,
            annotations = annotations,
            commentFactory = originalPackage.documentation.snapshottingFactory(),
            overview = originalPackage.overviewDocumentation,
        )
    }

    /** Get the [PackageItem] corresponding to this [PackageItem] in the snapshot codebase. */
    private fun PackageItem.getSnapshotPackage(): PackageItem {
        // Check to see if the package already exists to avoid unnecessarily creating PackageDocs.
        val packageName = qualifiedName
        snapshotCodebase.findPackage(packageName)?.let {
            return it
        }

        val newPackageItem = snapshotCodebase.findOrCreatePackage(packageName)
        newPackageItem.copySelectedApiVariants(this)
        return newPackageItem
    }

    /**
     * Take a snapshot of the documentation.
     *
     * If necessary revert the documentation change that accompanied a deprecation change.
     *
     * Deprecating an API requires adding an `@Deprecated` annotation and an `@deprecated` Javadoc
     * tag with text that explains why it is being deprecated and what will replace it. When the
     * deprecation change is being reverted then this will remove the `@deprecated` tag and its
     * associated text to avoid warnings when compiling and misleading information being written
     * into the Javadoc.
     */
    private fun snapshotDocumentation(
        itemToSnapshot: SelectableItem,
        documentedItem: SelectableItem,
    ): ItemDocumentationFactory {
        // Only snapshot documentation when required.
        if (!includeDocumentation) return ItemDocumentation.NONE_FACTORY

        val documentation = documentedItem.documentation ?: return ItemDocumentation.NONE_FACTORY

        // The documentation does not need to be reverted if...
        if (
            // the item is not being reverted
            itemToSnapshot === documentedItem
            // or if the deprecation status has not changed
            ||
                itemToSnapshot.effectivelyDeprecated == documentedItem.effectivelyDeprecated
                // or if the item was previously deprecated
                ||
                itemToSnapshot.effectivelyDeprecated
        )
            return documentation.snapshottingFactory()

        return ItemDocumentationFactory { item ->
            documentation.snapshot(item).apply { removeDeprecatedSection() }
        }
    }

    /** Get the [ClassItem] corresponding to this [ClassItem] in the [snapshotCodebase]. */
    private fun ClassItem.getSnapshotClass(): SkeletonClassItem =
        snapshotCodebase.resolveClass(qualifiedName) as SkeletonClassItem

    /**
     * Copy [SelectedApi] from [itemToSnapshot] to this, preserving `wasPreviouslyReleased()` and
     * `wasPreviouslyDeprecated()` from [originalItem] when snapshotting a reverted source item via
     * its signature-loaded `revertItem`.
     */
    internal fun <T : SelectableItem> T.copySelectedApiVariants(
        itemToSnapshot: T,
        originalItem: T = itemToSnapshot,
    ) {
        selectedApi.snapshot(itemToSnapshot.selectedApi)
        if (itemToSnapshot !== originalItem && originalItem.selectedApi is SourceSelectedApi<*>) {
            (selectedApi as? SnapshotSelectedApi)?.preserveRevertedSourceItemState(
                originalItem.selectedApi,
                itemToSnapshot,
            )
        }
    }

    /**
     * Take a snapshot of this [RecordComponentItem].
     *
     * @param containingClass the containing [ClassItem] for the snapshot.
     * @param classTypeItemFactory the factory used to create the type, in case it references type
     *   parameters in the new record class.
     */
    private fun RecordComponentItem.snapshot(
        containingClass: ClassItem,
        classTypeItemFactory: SnapshotTypeItemFactory
    ): RecordComponentItem =
        itemFactory.createRecordComponentItem(
            fileLocationSource = fileLocationSource,
            sourcePosition = sourcePosition,
            modifiers = modifiers.snapshot(snapshotCodebase),
            name = name,
            containingClass = containingClass,
            type = classTypeItemFactory.getGeneralType(type),
            recordComponentIndex = recordComponentIndex,
        )

    /**
     * Get the actual item to snapshot, this takes into account whether the item has been reverted.
     *
     * The [SelectedApi.revertItem] is only set to a non-null value if changes to this
     * [SelectableItem] have been reverted AND this [SelectableItem] existed in the previously
     * released API.
     *
     * This casts the [SelectedApi.revertItem] to the same type as this is called upon. That is safe
     * as, if set to a non-null value the [SelectedApi.revertItem] will always point to a
     * [SelectableItem] of the same type.
     */
    private val <reified T : SelectableItem> T.actualItemToSnapshot: T
        inline get() = (revertItemGetter(this) ?: this) as T

    /**
     * Take a snapshot of the [RecordComponentItem]s in this [RecordComponents].
     *
     * @param containingClass the containing [ClassItem] for the snapshots.
     * @param classTypeItemFactory the factory used to create types, in case they reference type
     *   parameters in the new record class.
     */
    private fun RecordComponents.snapshot(
        containingClass: ClassItem,
        classTypeItemFactory: SnapshotTypeItemFactory
    ) = map { it.snapshot(containingClass, classTypeItemFactory) }

    override fun visitClass(cls: ClassItem) {
        val classToSnapshot = cls.actualItemToSnapshot

        // Get the snapshot of the containing package.
        val containingPackage = cls.containingPackage.getSnapshotPackage()

        // Get the snapshot of the containing class, if any.
        val containingClass = cls.containingClass?.getSnapshotClass()

        // Create a TypeParameterList and SnapshotTypeItemFactory for the class.
        val (typeParameterList, classTypeItemFactory) =
            globalTypeItemFactory
                .from(
                    containingClass,
                    isStaticContext =
                        !classToSnapshot.isClass || classToSnapshot.modifiers.isStatic,
                    sourceCodebase = classToSnapshot.codebase,
                )
                .inScope {
                    classToSnapshot.typeParameterList.snapshot(
                        "class ${classToSnapshot.qualifiedName}"
                    )
                }

        // Snapshot the super class type, if any.
        val snapshotSuperClassType =
            classToSnapshot.superClassType?.let { superClassType ->
                classTypeItemFactory.getSuperClassType(superClassType)
            }
        val snapshotInterfaceTypes =
            classToSnapshot.interfaceTypes.map { classTypeItemFactory.getInterfaceType(it) }

        val snapshotPermitTypes =
            classToSnapshot.permitTypes
                .filter { type ->
                    if (postSnapshotEmitFilter == null) true
                    else {
                        val resolved = type.resolveClass(originalCodebase)
                        resolved != null && postSnapshotEmitFilter.test(resolved)
                    }
                }
                .map { classTypeItemFactory.getHierarchicalClassType(it) }

        val classKind = classToSnapshot.classKind
        val optionalAliasedType =
            if (classKind == ClassKind.TYPEALIAS) {
                classTypeItemFactory.getGeneralType(classToSnapshot.aliasedType)
            } else {
                null
            }

        // Create the class and register it in the codebase.
        val newClass =
            itemFactory.createClassItem(
                fileLocationSource = classToSnapshot.fileLocationSource,
                sourcePosition = classToSnapshot.sourcePosition,
                sourceLanguage = classToSnapshot.sourceLanguage,
                targetLanguages = classToSnapshot.targetLanguages,
                modifiers = snapshotModifiers(classToSnapshot, cls),
                documentationFactory = snapshotDocumentation(classToSnapshot, cls),
                source = sourceFileCache.snapshotSourceFile(cls.sourceFile),
                classKind = classKind,
                containingClass = containingClass,
                containingPackage = containingPackage,
                qualifiedName = classToSnapshot.qualifiedName,
                typeParameterList = typeParameterList,
                origin = classToSnapshot.origin,
                superClassType = snapshotSuperClassType,
                interfaceTypes = snapshotInterfaceTypes,
                permitTypes = snapshotPermitTypes,
                optionalAliasedType = optionalAliasedType,
                recordComponentItemsFactory =
                    if (classKind == ClassKind.RECORD)
                        { classItem ->
                            classToSnapshot.recordComponents.snapshot(
                                classItem,
                                classTypeItemFactory
                            )
                        }
                    else {
                        null
                    },
            )
        newClass.copySelectedApiVariants(classToSnapshot)
        if (classToSnapshot !== cls) {
            val snapshotSelectedApi = newClass.selectedApi as? SnapshotSelectedApi
            if (snapshotSelectedApi != null) {
                // `MutableClassSelectedApi` on signature-loaded `revertItem`s does not populate
                // `superClassApiVariants`, whereas `cls.selectedApi.superClassApiVariants` was
                // computed from `cls.effectiveSuperClass()` and `cls.effectiveInterfaceTypes()`
                // (accounting for reversion).
                snapshotSelectedApi.superClassApiVariants = cls.selectedApi.superClassApiVariants

                // On source codebases, `cls.selectedApi` already reflects post-reversion member
                // `contentApiVariants`, `wasPreviouslyReleased()`, and `wasPreviouslyDeprecated()`,
                // whereas signature-loaded `revertItem`s do not.
                if (cls.selectedApi is SourceSelectedApi<*>) {
                    snapshotSelectedApi.preserveRevertedSourceClassState(
                        cls.selectedApi,
                        classToSnapshot,
                    )
                }
            }
        }
    }

    /** Execute [body] within [SnapshotTypeItemFactoryContext]. */
    private inline fun <T> SnapshotTypeItemFactory.inScope(
        body: SnapshotTypeItemFactoryContext.() -> T
    ) = SnapshotTypeItemFactoryContext(this).body()

    override fun visitConstructor(constructor: ConstructorItem) {
        val constructorToSnapshot = constructor.actualItemToSnapshot

        val containingClass = constructor.containingClass.getSnapshotClass()

        // Create a TypeParameterList and SnapshotTypeItemFactory for the constructor.
        val (typeParameterList, constructorTypeItemFactory) =
            globalTypeItemFactory
                .from(containingClass, sourceCodebase = constructorToSnapshot.codebase)
                .inScope {
                    constructorToSnapshot.typeParameterList.snapshot(
                        constructorToSnapshot.describe()
                    )
                }

        val newConstructor =
            // Resolve any type parameters used in the constructor's parameter and throws types
            // within the scope of the constructor's SnapshotTypeItemFactory.
            constructorTypeItemFactory.inScope {
                itemFactory.createConstructorItem(
                    fileLocationSource = constructorToSnapshot.fileLocationSource,
                    sourcePosition = constructorToSnapshot.sourcePosition,
                    sourceLanguage = constructorToSnapshot.sourceLanguage,
                    targetLanguages = constructorToSnapshot.targetLanguages,
                    modifiers = snapshotModifiers(constructorToSnapshot, constructor),
                    documentationFactory =
                        snapshotDocumentation(constructorToSnapshot, constructor),
                    name = constructorToSnapshot.name,
                    containingClass = containingClass,
                    typeParameterList = typeParameterList,

                    // Always derive the return type from the snapshotted containing class rather
                    // than snapshotting `constructorToSnapshot.returnType()`: when the containing
                    // class or an outer class reverts newly added type parameters (or when a
                    // constructor reverts inside a kept generic class), the source or reverted
                    // return type can carry stale or out-of-scope type arguments.
                    returnType = containingClass.type,
                    parameterItemsFactory = { containingCallable ->
                        constructorToSnapshot.parameters.snapshot(
                            containingCallable,
                            constructor.parameters
                        )
                    },
                    throwsTypes =
                        constructorToSnapshot.throwsTypes.map {
                            typeItemFactory.getExceptionType(it)
                        },
                    implicitConstructor = constructorToSnapshot.isImplicitConstructor,
                    isPrimary = constructorToSnapshot.isPrimary,
                )
            }
        newConstructor.copySelectedApiVariants(constructorToSnapshot, constructor)

        containingClass.addConstructor(newConstructor)
    }

    override fun visitMethod(method: MethodItem) {
        val methodToSnapshot = method.actualItemToSnapshot

        val containingClass = method.containingClass.getSnapshotClass()

        // Create a TypeParameterList and SnapshotTypeItemFactory for the method.
        val (typeParameterList, methodTypeItemFactory) =
            globalTypeItemFactory
                .from(
                    containingClass,
                    isStaticContext = methodToSnapshot.modifiers.isStatic,
                    sourceCodebase = methodToSnapshot.codebase,
                )
                .inScope {
                    methodToSnapshot.typeParameterList.snapshot(methodToSnapshot.describe())
                }

        val defaultValueSnapshot = methodToSnapshot.defaultValue?.snapshot(snapshotCodebase)

        val newMethod =
            // Resolve any type parameters used in the method's return type and parameter items
            // within the scope of the method's SnapshotTypeItemFactory.
            methodTypeItemFactory.inScope {
                itemFactory.createMethodItem(
                    fileLocationSource = methodToSnapshot.fileLocationSource,
                    sourcePosition = methodToSnapshot.sourcePosition,
                    sourceLanguage = methodToSnapshot.sourceLanguage,
                    targetLanguages = methodToSnapshot.targetLanguages,
                    modifiers = snapshotModifiers(methodToSnapshot, method),
                    documentationFactory = snapshotDocumentation(methodToSnapshot, method),
                    name = methodToSnapshot.name,
                    containingClass = containingClass,
                    typeParameterList = typeParameterList,
                    returnType = methodToSnapshot.returnType.snapshot(),
                    parameterItemsFactory = { containingCallable ->
                        methodToSnapshot.parameters.snapshot(containingCallable, method.parameters)
                    },
                    throwsTypes =
                        methodToSnapshot.throwsTypes.map { typeItemFactory.getExceptionType(it) },
                    defaultValueProvider = defaultValueSnapshot.provider(),
                    isExtensionMethod = methodToSnapshot.isExtensionMethod,
                )
            }
        newMethod.copySelectedApiVariants(methodToSnapshot, method)
        if (methodToSnapshot !== method) {
            revertPostProcessor.recordRevertedMethod(
                newMethod = newMethod,
                methodToSnapshot = methodToSnapshot,
                originalMethod = method,
            )
        }

        containingClass.addMethod(newMethod)
        snapshotItems[method.unwrapDelegatingItem()] = newMethod
    }

    override fun visitField(field: FieldItem) {
        val fieldToSnapshot = field.actualItemToSnapshot
        val constantValueSnapshot = fieldToSnapshot.constantValue?.snapshot(snapshotCodebase)

        val containingClass = field.containingClass.getSnapshotClass()
        val newField =
            // Resolve any type parameters used in the field's type within the scope of the
            // containing class's SnapshotTypeItemFactory.
            globalTypeItemFactory
                .from(
                    containingClass,
                    isStaticContext = fieldToSnapshot.modifiers.isStatic,
                    sourceCodebase = fieldToSnapshot.codebase,
                )
                .inScope {
                    itemFactory.createFieldItem(
                        fileLocationSource = fieldToSnapshot.fileLocationSource,
                        sourcePosition = fieldToSnapshot.sourcePosition,
                        sourceLanguage = fieldToSnapshot.sourceLanguage,
                        targetLanguages = fieldToSnapshot.targetLanguages,
                        modifiers = snapshotModifiers(fieldToSnapshot, field),
                        documentationFactory = snapshotDocumentation(fieldToSnapshot, field),
                        name = fieldToSnapshot.name,
                        containingClass = containingClass,
                        type = fieldToSnapshot.type.snapshot(),
                        isEnumConstant = fieldToSnapshot.isEnumConstant,
                        constantValueProvider = constantValueSnapshot.provider(),
                    )
                }
        newField.copySelectedApiVariants(fieldToSnapshot, field)

        containingClass.addField(newField)
        snapshotItems[field.unwrapDelegatingItem()] = newField
    }

    override fun visitProperty(property: PropertyItem) {
        val propertyToSnapshot = property.actualItemToSnapshot
        val containingClass = property.containingClass.getSnapshotClass()

        // Create a TypeParameterList and SnapshotTypeItemFactory for the property.
        val (typeParameterList, propertyTypeItemFactory) =
            globalTypeItemFactory
                .from(
                    containingClass,
                    isStaticContext = propertyToSnapshot.modifiers.isStatic,
                    sourceCodebase = propertyToSnapshot.codebase,
                )
                .inScope {
                    propertyToSnapshot.typeParameterList.snapshot(propertyToSnapshot.describe())
                }

        val newProperty =
            // Resolve any type parameters used in the property's type within the scope of the
            // containing class's SnapshotTypeItemFactory.
            propertyTypeItemFactory.inScope {
                itemFactory.createPropertyItem(
                    fileLocationSource = propertyToSnapshot.fileLocationSource,
                    sourcePosition = propertyToSnapshot.sourcePosition,
                    sourceLanguage = propertyToSnapshot.sourceLanguage,
                    modifiers = snapshotModifiers(propertyToSnapshot, property),
                    documentationFactory = snapshotDocumentation(propertyToSnapshot, property),
                    name = propertyToSnapshot.name,
                    containingClass = containingClass,
                    type = propertyToSnapshot.type.snapshot(),
                    receiver = property.receiver?.snapshot(),
                    typeParameterList = typeParameterList,
                    setterVisibility = property.setterVisibility,
                    contextParameterFactory = { containingProperty ->
                        propertyToSnapshot.contextParameters.snapshot(
                            containingProperty,
                            property.contextParameters
                        )
                    },
                )
            }
        newProperty.copySelectedApiVariants(propertyToSnapshot, property)

        containingClass.addProperty(newProperty)
        if (newProperty is DefaultPropertyItem) {
            pendingPropertyLinks.add(newProperty to property.unwrapDelegatingItem())
        }
    }

    /**
     * Remaps pending snapshotted properties onto their snapshotted accessors (or `null` when an
     * accessor is not present in [snapshotCodebase]), sets inverse
     * [com.android.tools.metalava.model.PossiblyPropertyRelated.property] pointers, and clears
     * transient snapshot maps immediately afterward.
     *
     * For [com.android.tools.metalava.model.PropertyItem.backingField], falls back to
     * [FieldItem.findCorrespondingItemIn] on a [snapshotItems] miss so companion properties
     * snapshotted on demand in a later pass still link to a backing field on an already-snapshotted
     * enclosing class.
     */
    private fun wirePropertyAccessors() {
        try {
            for ((snapshotProperty, originalProperty) in pendingPropertyLinks) {
                snapshotProperty.linkAccessors(
                    getter =
                        originalProperty.getter?.let {
                            snapshotItems[it.unwrapDelegatingItem()] as? MethodItem
                        },
                    setter =
                        originalProperty.setter?.let {
                            snapshotItems[it.unwrapDelegatingItem()] as? MethodItem
                        },
                    constructorParameter =
                        originalProperty.constructorParameter?.let {
                            snapshotItems[it.unwrapDelegatingItem()] as? ParameterItem
                        },
                    backingField =
                        originalProperty.backingField?.let { originalField ->
                            val unwrappedField = originalField.unwrapDelegatingItem()
                            (snapshotItems[unwrappedField] as? FieldItem)
                                ?: unwrappedField.findCorrespondingItemIn(snapshotCodebase)
                        },
                )
            }
        } finally {
            pendingPropertyLinks.clear()
            snapshotItems.clear()
        }
    }

    override fun createPackageFromUnderlyingModel(qualifiedName: String): PackageItem? {
        val originalPackage = originalCodebase.resolvePackage(qualifiedName) ?: return null
        return originalPackage.getSnapshotPackage()
    }

    /** Take a snapshot of [qualifiedName]. */
    override fun createClassFromUnderlyingModel(qualifiedName: String): ClassItem? {
        // Resolve the class in the original codebase, if possible.
        val originalClass = originalCodebase.resolveClass(qualifiedName) ?: return null

        // Take a snapshot of a class that is referenced from, but not defined within, the snapshot.
        if (definitionPassComplete) {
            referenceVisitDepth++
            try {
                originalClass.accept(referenceVisitor)
            } finally {
                referenceVisitDepth--
                if (referenceVisitDepth == 0) {
                    wirePropertyAccessors()
                }
            }
        } else {
            originalClass.accept(referenceVisitor)
        }

        // Find the newly added class, if no class was added then it is not part of this snapshot
        // so return `null`.
        val classItem = snapshotCodebase.findClass(originalClass.qualifiedName) ?: return null

        // Any class that is created only when resolving references is by definition not part of the
        // codebase and so will not be emitted.
        classItem.emit = false

        if (
            (previouslyReleasedCodebase != null || !originalCodebase.preFiltered) &&
                classItem is SkeletonClassItem
        ) {
            revertPostProcessor.onReferencedClassCreated(
                originalClass = originalClass,
                snapshotClass = classItem,
            )
        }

        return classItem
    }

    /** Snapshot a restored [ConstructorItem] from [oldCtor] onto [containingClass]. */
    internal fun snapshotRestoredConstructor(
        oldCtor: ConstructorItem,
        donorCtor: ConstructorItem?,
        containingClass: SkeletonClassItem,
        typeVariableMap: Map<TypeParameterItem, TypeArgumentTypeItem>,
    ): ConstructorItem {
        val (typeParameterList, ctorTypeItemFactory) =
            globalTypeItemFactory.from(containingClass, sourceCodebase = oldCtor.codebase).inScope {
                oldCtor.typeParameterList.snapshot(
                    oldCtor.describe(),
                    typeVariableMap = typeVariableMap,
                )
            }
        val documentedItem = donorCtor ?: oldCtor
        val donorParams = donorCtor?.parameters
        return ctorTypeItemFactory.inScope {
            itemFactory.createConstructorItem(
                fileLocationSource = oldCtor.fileLocationSource,
                sourcePosition = oldCtor.sourcePosition,
                sourceLanguage = oldCtor.sourceLanguage,
                targetLanguages = oldCtor.targetLanguages,
                modifiers = oldCtor.modifiers.snapshot(snapshotCodebase),
                documentationFactory = snapshotDocumentation(oldCtor, documentedItem),
                name = oldCtor.name,
                containingClass = containingClass,
                typeParameterList = typeParameterList,
                returnType = containingClass.type,
                parameterItemsFactory = { containingCallable ->
                    oldCtor.parameters.snapshotRestoredParameters(
                        containingCallable,
                        donorParams,
                        typeVariableMap = typeVariableMap,
                    )
                },
                throwsTypes = oldCtor.throwsTypes.snapshot(typeVariableMap),
                implicitConstructor = oldCtor.isImplicitConstructor,
                isPrimary = oldCtor.isPrimary,
            )
        }
    }

    /** Snapshot a restored [MethodItem] from [oldMethod] onto [containingClass]. */
    internal fun snapshotRestoredMethod(
        oldMethod: MethodItem,
        donorMethod: MethodItem?,
        containingClass: SkeletonClassItem,
        typeVariableMap: Map<TypeParameterItem, TypeArgumentTypeItem>,
    ): MethodItem {
        val (typeParameterList, methodTypeItemFactory) =
            globalTypeItemFactory
                .from(
                    containingClass,
                    isStaticContext = oldMethod.modifiers.isStatic,
                    sourceCodebase = oldMethod.codebase,
                )
                .inScope {
                    oldMethod.typeParameterList.snapshot(
                        oldMethod.describe(),
                        typeVariableMap = typeVariableMap,
                    )
                }
        val defaultValueSnapshot = oldMethod.defaultValue?.snapshot(snapshotCodebase)
        val documentedItem = donorMethod ?: oldMethod
        val donorParams = donorMethod?.parameters
        return methodTypeItemFactory.inScope {
            itemFactory.createMethodItem(
                fileLocationSource = oldMethod.fileLocationSource,
                sourcePosition = oldMethod.sourcePosition,
                sourceLanguage = oldMethod.sourceLanguage,
                targetLanguages = oldMethod.targetLanguages,
                modifiers = oldMethod.modifiers.snapshot(snapshotCodebase),
                documentationFactory = snapshotDocumentation(oldMethod, documentedItem),
                name = oldMethod.name,
                containingClass = containingClass,
                typeParameterList = typeParameterList,
                returnType = oldMethod.returnType.snapshot(typeVariableMap),
                parameterItemsFactory = { containingCallable ->
                    oldMethod.parameters.snapshotRestoredParameters(
                        containingCallable,
                        donorParams,
                        typeVariableMap = typeVariableMap,
                    )
                },
                throwsTypes = oldMethod.throwsTypes.snapshot(typeVariableMap),
                defaultValueProvider = defaultValueSnapshot.provider(),
                isExtensionMethod = oldMethod.isExtensionMethod,
            )
        }
    }

    /** Snapshot a restored [FieldItem] from [oldField] onto [containingClass]. */
    internal fun snapshotRestoredField(
        oldField: FieldItem,
        donorField: FieldItem?,
        containingClass: SkeletonClassItem,
        typeVariableMap: Map<TypeParameterItem, TypeArgumentTypeItem>,
    ): FieldItem {
        val constantValueSnapshot = oldField.constantValue?.snapshot(snapshotCodebase)
        val documentedItem = donorField ?: oldField
        return globalTypeItemFactory
            .from(
                containingClass,
                isStaticContext = oldField.modifiers.isStatic,
                sourceCodebase = oldField.codebase,
            )
            .inScope {
                itemFactory.createFieldItem(
                    fileLocationSource = oldField.fileLocationSource,
                    sourcePosition = oldField.sourcePosition,
                    sourceLanguage = oldField.sourceLanguage,
                    targetLanguages = oldField.targetLanguages,
                    modifiers = oldField.modifiers.snapshot(snapshotCodebase),
                    documentationFactory = snapshotDocumentation(oldField, documentedItem),
                    name = oldField.name,
                    containingClass = containingClass,
                    type = oldField.type.snapshot(typeVariableMap),
                    isEnumConstant = oldField.isEnumConstant,
                    constantValueProvider = constantValueSnapshot.provider(),
                )
            }
    }

    /** Snapshot a restored [PropertyItem] from [oldProperty] onto [containingClass]. */
    internal fun snapshotRestoredProperty(
        oldProperty: PropertyItem,
        donorProperty: PropertyItem?,
        containingClass: SkeletonClassItem,
        typeVariableMap: Map<TypeParameterItem, TypeArgumentTypeItem>,
    ): PropertyItem {
        val (typeParameterList, propertyTypeItemFactory) =
            globalTypeItemFactory
                .from(
                    containingClass,
                    isStaticContext = oldProperty.modifiers.isStatic,
                    sourceCodebase = oldProperty.codebase,
                )
                .inScope {
                    oldProperty.typeParameterList.snapshot(
                        oldProperty.describe(),
                        typeVariableMap = typeVariableMap,
                    )
                }
        val documentedItem = donorProperty ?: oldProperty
        val donorContextParams = donorProperty?.contextParameters
        return propertyTypeItemFactory.inScope {
            itemFactory.createPropertyItem(
                fileLocationSource = oldProperty.fileLocationSource,
                sourcePosition = oldProperty.sourcePosition,
                sourceLanguage = oldProperty.sourceLanguage,
                modifiers = oldProperty.modifiers.snapshot(snapshotCodebase),
                documentationFactory = snapshotDocumentation(oldProperty, documentedItem),
                name = oldProperty.name,
                containingClass = containingClass,
                type = oldProperty.type.snapshot(typeVariableMap),
                receiver = oldProperty.receiver?.snapshot(typeVariableMap),
                typeParameterList = typeParameterList,
                setterVisibility = oldProperty.setterVisibility,
                contextParameterFactory = { containingProperty ->
                    oldProperty.contextParameters.snapshotRestoredParameters(
                        containingProperty,
                        donorContextParams,
                        typeVariableMap = typeVariableMap,
                    )
                },
            )
        }
    }

    companion object {
        /**
         * Take a snapshot of [codebase].
         *
         * @param codebase the [Codebase] to snapshot.
         * @param definitionVisitorFactory a factory for creating an [ItemVisitor] that delegates to
         *   a [DelegatedVisitor]. The [ItemVisitor] is used to determine which parts of [codebase]
         *   will be defined within and emitted from the snapshot.
         * @param referenceVisitorFactory a factory for creating an [ItemVisitor] that delegates to
         *   a [DelegatedVisitor]. The [ItemVisitor] is used to determine which parts of [codebase]
         *   will be referenced from within but not emitted from the snapshot.
         * @param includeDocumentation whether item documentation should be copied into the
         *   snapshot.
         * @param revertItemGetter returns the previously released [SelectableItem] to revert to, or
         *   `null` if the item does not revert to a previously released declaration.
         * @param isRevertedPredicate returns `true` if a [SelectableItem] is reverted.
         * @param previouslyReleasedCodebase optional previously released [Codebase] used to restore
         *   previously released `CORE` members lost due to reversion of supertypes or pulled-up
         *   ancestor members.
         * @param memberReferenceFilter optional filter describing which classes and members are
         *   visible in the snapshot's reference surface, used when flattening supertypes during
         *   post-revert analysis.
         * @param postSnapshotEmitFilter optional filter applied after post-revert elision
         *   recomputation to update [SelectableItem.emit] to the desired API delta.
         * @param preFiltered value for [Codebase.preFiltered] on the constructed snapshot codebase.
         * @param addAdditionalOverrides controls which additional overrides are retained during
         *   post-revert override elision recomputation.
         */
        fun takeSnapshot(
            codebase: Codebase,
            definitionVisitorFactory: (DelegatedVisitor) -> ItemVisitor,
            referenceVisitorFactory: (DelegatedVisitor) -> ItemVisitor,
            includeDocumentation: Boolean,
            revertItemGetter: (SelectableItem) -> SelectableItem? = { it.selectedApi.revertItem },
            isRevertedPredicate: (SelectableItem) -> Boolean = { it.selectedApi.revert },
            previouslyReleasedCodebase: Codebase? = null,
            memberReferenceFilter: FilterPredicate? = null,
            postSnapshotEmitFilter: FilterPredicate? = null,
            preFiltered: Boolean = true,
            addAdditionalOverrides: AdditionalOverrides = AdditionalOverrides.MINIMAL,
        ): Codebase {
            // Create a snapshot taker that will construct the snapshot. Pass in the
            // referenceVisitorFactory so it can create the reference visitor for use in creating
            // Items that are referenced from the snapshot.
            val taker =
                CodebaseSnapshotTaker(
                    referenceVisitorFactory = referenceVisitorFactory,
                    includeDocumentation = includeDocumentation,
                    revertItemGetter = revertItemGetter,
                    isRevertedPredicate = isRevertedPredicate,
                    previouslyReleasedCodebase = previouslyReleasedCodebase,
                    memberReferenceFilter = memberReferenceFilter,
                    postSnapshotEmitFilter = postSnapshotEmitFilter,
                    preFiltered = preFiltered,
                    addAdditionalOverrides = addAdditionalOverrides,
                )

            // Wrap it in a visitor that will determine which Items are defined in the snapshot and
            // then apply that visitor to the input codebase.
            val definitionVisitor = definitionVisitorFactory(taker)
            codebase.accept(definitionVisitor)
            taker.wirePropertyAccessors()
            taker.definitionPassComplete = true

            taker.revertPostProcessor.postProcessSnapshot()

            // Return the constructed snapshot.
            return taker.snapshotCodebase
        }
    }

    /** Encapsulates state and methods needed to take a snapshot of [TypeItem]s. */
    internal inner class SnapshotTypeItemFactoryContext(
        val typeItemFactory: SnapshotTypeItemFactory
    ) {
        /**
         * Create a snapshot of this [TypeParameterList] and an associated
         * [SnapshotTypeItemFactory].
         *
         * @param description the description to use when failing to resolve a type parameter by
         *   name.
         * @param typeVariableMap optional remapping for renamed enclosing class type parameters.
         */
        internal fun TypeParameterList.snapshot(
            description: String,
            typeVariableMap: Map<TypeParameterItem, TypeArgumentTypeItem> = emptyMap(),
        ) =
            if (this == TypeParameterList.NONE) TypeParameterListAndFactory(this, typeItemFactory)
            else
                typeItemFactory.createTypeParameterItemsAndFactory(
                    description,
                    this,
                    { typeParameterItem ->
                        itemFactory.createTypeParameterItem(
                            modifiers = typeParameterItem.modifiers.snapshot(),
                            name = typeParameterItem.name,
                            isReified = typeParameterItem.isReified,
                        )
                    },
                    // Create, set and return the [BoundsTypeItem] list.
                    { typeItemFactory, typeParameterItem ->
                        typeParameterItem.typeBounds.map { bound ->
                            val mappedBound =
                                if (typeVariableMap.isEmpty()) bound
                                else
                                    (bound.convertType(typeVariableMap) as? BoundsTypeItem)
                                        ?: bound.asErasedType()
                            typeItemFactory.getBoundsType(mappedBound)
                        }
                    },
                )

        /** General [TypeItem] specific snapshot. */
        internal fun TypeItem.snapshot() = typeItemFactory.getGeneralType(this)

        /**
         * General [TypeItem] specific snapshot, first remapping renamed class type parameters
         * through [typeVariableMap] when non-empty.
         */
        internal fun TypeItem.snapshot(
            typeVariableMap: Map<TypeParameterItem, TypeArgumentTypeItem>
        ) = if (typeVariableMap.isEmpty()) snapshot() else convertType(typeVariableMap).snapshot()

        /**
         * Create a snapshot of this list of [ExceptionTypeItem]s, first remapping renamed class
         * type parameters through [typeVariableMap] when non-empty.
         */
        internal fun List<ExceptionTypeItem>.snapshot(
            typeVariableMap: Map<TypeParameterItem, TypeArgumentTypeItem>,
        ): List<ExceptionTypeItem> = map { exceptionType ->
            val mapped =
                if (typeVariableMap.isEmpty()) exceptionType
                else
                    (exceptionType.convertType(typeVariableMap) as? ExceptionTypeItem)
                        ?: exceptionType.asErasedType()
            typeItemFactory.getExceptionType(mapped)
        }

        /** Create a snapshot of this list of [ParameterItem]s. */
        internal fun List<ParameterItem>.snapshot(
            containingItem: MemberItem,
            currentParameters: List<ParameterItem>,
        ): List<ParameterItem> {
            return map { parameterItem ->
                // Retrieve the public name immediately to remove any dependencies on this in the
                // lambda passed to publicNameProvider.
                val publicName = parameterItem.publicName

                // The parameter being snapshot may be from a previously released API, which may not
                // track parameter names and so may have to auto-generate them. This code tries to
                // avoid using the auto-generated names if possible. If the `publicName()` of the
                // parameter being snapshot is not `null` then get its `name()` as that will either
                // be set to the public name or another developer supplied name. Either way it will
                // not be auto-generated. However, if its `publicName()` is `null` then its `name()`
                // will be auto-generated so try and avoid that is possible. Instead, use the name
                // of the corresponding parameter from `currentCallable` as that is more likely to
                // have a developer supplied name, although it will be the same as `parameterItem`
                // if `currentCallable` is not being reverted.
                val currentParameter = currentParameters[parameterItem.parameterIndex]
                val name =
                    if (publicName != null) parameterItem.name
                    else {
                        currentParameter.name
                    }

                val newParameter =
                    itemFactory.createParameterItem(
                        fileLocationSource = parameterItem.fileLocationSource,
                        sourcePosition = parameterItem.sourcePosition,
                        sourceLanguage = parameterItem.sourceLanguage,
                        modifiers = snapshotModifiers(parameterItem, currentParameter),
                        name = name,
                        publicName = publicName,
                        containingItem = containingItem,
                        parameterIndex = parameterItem.parameterIndex,
                        type = parameterItem.type.snapshot(),
                        hasDefaultValue = parameterItem.hasDefaultValue,
                        kind = parameterItem.kind,
                    )
                if (containingItem is ConstructorItem) {
                    snapshotItems[currentParameter.unwrapDelegatingItem()] = newParameter
                }
                newParameter
            }
        }

        /**
         * Create a snapshot of [ParameterItem]s for a restored member, salvaging developer-supplied
         * parameter names from [donorParameters] when [ParameterItem.publicName] is not recorded in
         * the signature file without inheriting modifiers/annotations from [donorParameters].
         */
        internal fun List<ParameterItem>.snapshotRestoredParameters(
            containingItem: MemberItem,
            donorParameters: List<ParameterItem>?,
            typeVariableMap: Map<TypeParameterItem, TypeArgumentTypeItem> = emptyMap(),
        ): List<ParameterItem> {
            return map { parameterItem ->
                val publicName = parameterItem.publicName
                val donorParameter =
                    donorParameters
                        ?.takeIf { it.size == size }
                        ?.getOrNull(parameterItem.parameterIndex)
                val name =
                    if (publicName != null || donorParameter == null) {
                        parameterItem.name
                    } else {
                        donorParameter.name
                    }

                itemFactory.createParameterItem(
                    fileLocationSource = parameterItem.fileLocationSource,
                    sourcePosition = parameterItem.sourcePosition,
                    sourceLanguage = parameterItem.sourceLanguage,
                    modifiers = parameterItem.modifiers.snapshot(snapshotCodebase),
                    name = name,
                    publicName = publicName,
                    containingItem = containingItem,
                    parameterIndex = parameterItem.parameterIndex,
                    type = parameterItem.type.snapshot(typeVariableMap),
                    hasDefaultValue = parameterItem.hasDefaultValue,
                    kind = parameterItem.kind,
                )
            }
        }
    }
}

/**
 * Creates [SourceFile] snapshots on demand for a [SourceFile] and caches the result for reuse.
 *
 * @param targetCodebase the [DefaultCodebase] of which any created [SourceFile]s are part.
 */
internal class SnapshotSourceFileCache(
    private val targetCodebase: DefaultCodebase,
) {
    /** Map from original [SourceFile] to the snapshot [SourceFile]. */
    private val snapshotSourceFiles = IdentityHashMap<SourceFile, SourceFile>()

    /** Get the snapshot [SourceFile] for a [SourceFile]. */
    internal fun snapshotSourceFile(sourceFile: SourceFile?): SourceFile? {
        sourceFile ?: return null
        return snapshotSourceFiles.computeIfAbsent(sourceFile) { originalSourceFile ->
            SourceFileSnapshot(
                targetCodebase,
                originalSourceFile,
            )
        }
    }
}

/**
 * A snapshot of a [SourceFile].
 *
 * This delegates a number of methods to the [originalSourceFile].
 */
internal class SourceFileSnapshot(
    override val codebase: Codebase,
    private val originalSourceFile: SourceFile
) : AbstractSourceFile() {

    override val fileLocation: FileLocation
        get() = originalSourceFile.fileLocation

    override fun computeLineMap() = originalSourceFile.lineMap

    override fun computeContainingPackageName() = originalSourceFile.containingPackage.qualifiedName

    override fun classes() =
        originalSourceFile.classes().mapNotNull { codebase.resolveClass(it.qualifiedName) }

    /** Delegate to [originalSourceFile] as they are not changed by snapshotting. */
    override fun getHeaderComments(): String? = originalSourceFile.getHeaderComments()

    /**
     * Delegate to [originalSourceFile] as while they could contain references to classes which are
     * not part of the snapshot they will be ignored as they will not appear in [codebase].
     */
    override fun allJavaImports() = originalSourceFile.allJavaImports()
}
