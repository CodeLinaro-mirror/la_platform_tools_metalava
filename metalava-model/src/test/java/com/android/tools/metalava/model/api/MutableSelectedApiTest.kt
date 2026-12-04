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
import com.android.tools.metalava.model.ClassItem
import com.android.tools.metalava.model.ClassKind
import com.android.tools.metalava.model.ClassOrigin
import com.android.tools.metalava.model.Codebase
import com.android.tools.metalava.model.ItemDocumentation
import com.android.tools.metalava.model.PackageItem
import com.android.tools.metalava.model.PrimitiveTypeItem
import com.android.tools.metalava.model.SelectableItem
import com.android.tools.metalava.model.SourceLanguage
import com.android.tools.metalava.model.TypeItem
import com.android.tools.metalava.model.TypeModifiers
import com.android.tools.metalava.model.TypeParameterList
import com.android.tools.metalava.model.VisibilityLevel
import com.android.tools.metalava.model.annotation.DefaultAnnotationManager
import com.android.tools.metalava.model.api.flags.AdditionFlagState
import com.android.tools.metalava.model.api.flags.ApiFlagAction
import com.android.tools.metalava.model.api.flags.ApiFlags
import com.android.tools.metalava.model.api.flags.FlagState
import com.android.tools.metalava.model.api.flags.RemovalFlagState
import com.android.tools.metalava.model.api.surface.ApiSurfaces
import com.android.tools.metalava.model.api.surface.ApiVariantSet
import com.android.tools.metalava.model.api.surface.ApiVariantType
import com.android.tools.metalava.model.createImmutableModifiers
import com.android.tools.metalava.model.createMutableModifiers
import com.android.tools.metalava.model.item.DefaultCodebase
import com.android.tools.metalava.model.item.DefaultCodebaseAssembler
import com.android.tools.metalava.model.item.DefaultItemFactory
import com.android.tools.metalava.model.item.PackageInfo
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue
import org.junit.Test

/**
 * Unit tests for [MutableSelectedApi.flagState] caching and package/removed flag state computation.
 */
class MutableSelectedApiTest {
    @Test
    fun `Test flagState cache invalidation on mutation`() {
        val apiSurfaces = ApiSurfaces.create()
        val main = apiSurfaces.main
        val annotationManager =
            DefaultAnnotationManager(
                DefaultAnnotationManager.Config(
                    apiFlags = ApiFlags(emptyList(), unknownFlagAction = ApiFlagAction.KEEP),
                )
            )
        val assembler =
            object : DefaultCodebaseAssembler() {
                override val codebase: DefaultCodebase =
                    DefaultCodebase(
                        location = File("test"),
                        description = "Test codebase",
                        preFiltered = false,
                        config =
                            Codebase.Config.NOOP.copy(
                                annotationManager = annotationManager,
                                apiSurfaces = apiSurfaces,
                            ),
                        trustedApi = false,
                        supportsDocumentation = false,
                        assembler = this,
                        selectedApiFactory = SelectedApi.MUTABLE_FACTORY,
                    )
                override val itemFactory: DefaultItemFactory =
                    DefaultItemFactory(codebase, SourceLanguage.JAVA)

                override fun createClassFromUnderlyingModel(qualifiedName: String) = null

                override fun getPackageInfoFromUnderlyingModel(packageName: String) =
                    PackageInfo.NO_COMMENT
            }

        val codebase = assembler.codebase
        val factory = assembler.itemFactory
        val pkg = codebase.findOrCreatePackage("test.pkg")

        // A package with only a REMOVED variant must still have FlagState.NONE.
        pkg.selectedApi.addItemApiVariant(main.variantFor(ApiVariantType.REMOVED))
        assertSame(FlagState.NONE, pkg.selectedApi.flagState)

        val flaggedClass =
            factory.createClassItem(
                modifiers =
                    createImmutableModifiers(
                        VisibilityLevel.PUBLIC,
                        listOf(
                            AnnotationItem.createFromSource(
                                codebase,
                                "@$ANDROID_FLAGGED_API(\"test.pkg.f1\")",
                            )!!
                        ),
                    ),
                classKind = ClassKind.CLASS,
                containingClass = null,
                containingPackage = pkg,
                qualifiedName = "test.pkg.FlaggedClass",
                typeParameterList = TypeParameterList.NONE,
                origin = ClassOrigin.COMMAND_LINE,
                superClassType = null,
                interfaceTypes = emptyList(),
            )

        // Read flagState before marking removed annotation, then verify cache invalidates.
        assertEquals(
            FlagState.additionFlag("test.pkg.f1", ApiFlagAction.KEEP),
            flaggedClass.selectedApi.flagState,
        )
        flaggedClass.selectedApi.markHasRemovedAnnotation()
        assertEquals(
            FlagState.removalFlag("test.pkg.f1", ApiFlagAction.KEEP),
            flaggedClass.selectedApi.flagState,
        )

        // Read flagState before adding REMOVED variant to unflagged class, then verify update.
        val unflaggedClass =
            factory.createClassItem(
                modifiers = createImmutableModifiers(VisibilityLevel.PUBLIC),
                classKind = ClassKind.CLASS,
                containingClass = null,
                containingPackage = pkg,
                qualifiedName = "test.pkg.RemovedClass",
                typeParameterList = TypeParameterList.NONE,
                origin = ClassOrigin.COMMAND_LINE,
                superClassType = null,
                interfaceTypes = emptyList(),
            )
        assertSame(FlagState.NONE, unflaggedClass.selectedApi.flagState)
        unflaggedClass.selectedApi.addItemApiVariant(main.variantFor(ApiVariantType.REMOVED))
        assertSame(FlagState.REMOVED, unflaggedClass.selectedApi.flagState)

        // Adding a REMOVED variant to an item with an addition @FlaggedApi (without
        // markHasRemovedAnnotation) preserves both AdditionFlagState.Flagged and
        // RemovalFlagState.Removed.
        val removedFlaggedClass =
            factory.createClassItem(
                modifiers =
                    createImmutableModifiers(
                        VisibilityLevel.PUBLIC,
                        listOf(
                            AnnotationItem.createFromSource(
                                codebase,
                                "@$ANDROID_FLAGGED_API(\"test.pkg.f2\")",
                            )!!
                        ),
                    ),
                classKind = ClassKind.CLASS,
                containingClass = null,
                containingPackage = pkg,
                qualifiedName = "test.pkg.RemovedFlaggedClass",
                typeParameterList = TypeParameterList.NONE,
                origin = ClassOrigin.COMMAND_LINE,
                superClassType = null,
                interfaceTypes = emptyList(),
            )
        removedFlaggedClass.selectedApi.addItemApiVariant(main.variantFor(ApiVariantType.REMOVED))
        assertEquals(
            FlagState(
                addition = AdditionFlagState.Flagged(setOf("test.pkg.f2")),
                removal = RemovalFlagState.Removed,
            ),
            removedFlaggedClass.selectedApi.flagState,
        )
    }

    /** Create a minimal [DefaultCodebaseAssembler] backed by [selectedApiFactory]. */
    private fun createTestAssembler(
        apiSurfaces: ApiSurfaces = ApiSurfaces.create(),
        selectedApiFactory: (SelectableItem) -> SelectedApi = SelectedApi.MUTABLE_FACTORY,
    ): DefaultCodebaseAssembler {
        val annotationManager =
            DefaultAnnotationManager(
                DefaultAnnotationManager.Config(
                    apiFlags = ApiFlags(emptyList(), unknownFlagAction = ApiFlagAction.KEEP),
                )
            )
        return object : DefaultCodebaseAssembler() {
            override val codebase: DefaultCodebase =
                DefaultCodebase(
                    location = File("test"),
                    description = "Test codebase",
                    preFiltered = false,
                    config =
                        Codebase.Config.NOOP.copy(
                            annotationManager = annotationManager,
                            apiSurfaces = apiSurfaces,
                        ),
                    trustedApi = false,
                    supportsDocumentation = false,
                    assembler = this,
                    selectedApiFactory = selectedApiFactory,
                )
            override val itemFactory: DefaultItemFactory =
                DefaultItemFactory(codebase, SourceLanguage.JAVA)

            override fun createClassFromUnderlyingModel(qualifiedName: String) = null

            override fun getPackageInfoFromUnderlyingModel(packageName: String) =
                PackageInfo.NO_COMMENT
        }
    }

    /** Create a minimal [ClassItem] with optional annotations in [pkg]. */
    private fun createClass(
        assembler: DefaultCodebaseAssembler,
        pkg: PackageItem,
        qualifiedName: String,
        annotations: List<AnnotationItem> = emptyList(),
    ): ClassItem =
        assembler.itemFactory.createClassItem(
            modifiers = createImmutableModifiers(VisibilityLevel.PUBLIC, annotations),
            classKind = ClassKind.CLASS,
            containingClass = null,
            containingPackage = pkg,
            qualifiedName = qualifiedName,
            typeParameterList = TypeParameterList.NONE,
            origin = ClassOrigin.COMMAND_LINE,
            superClassType = null,
            interfaceTypes = emptyList(),
        )

    @Test
    fun `Test duplicate preserves SelectedApi state in MutableSelectedApi`() {
        val apiSurfaces = ApiSurfaces.create()
        val mainCore = apiSurfaces.main.variantFor(ApiVariantType.CORE)
        val mainRemoved = apiSurfaces.main.variantFor(ApiVariantType.REMOVED)
        val assembler = createTestAssembler(apiSurfaces, SelectedApi.MUTABLE_FACTORY)
        val codebase = assembler.codebase
        val factory = assembler.itemFactory
        val sourcePkg = codebase.findOrCreatePackage("test.source")
        val targetPkg = codebase.findOrCreatePackage("test.target")
        val intType =
            TypeItem.createPrimitiveType(
                TypeModifiers.emptyNonNullModifiers,
                PrimitiveTypeItem.Primitive.INT,
            )

        val sourceClass =
            createClass(
                assembler,
                sourcePkg,
                "test.source.Source",
                listOf(
                    AnnotationItem.createFromSource(
                        codebase,
                        "@$ANDROID_FLAGGED_API(\"test.pkg.source_flag\")",
                    )!!
                ),
            )
        sourceClass.selectedApi.addItemApiVariant(mainCore)

        val targetClass =
            createClass(
                assembler,
                targetPkg,
                "test.target.Target",
                listOf(
                    AnnotationItem.createFromSource(
                        codebase,
                        "@$ANDROID_FLAGGED_API(\"test.pkg.target_flag\")",
                    )!!
                ),
            )
        targetClass.selectedApi.addItemApiVariant(mainCore)
        val targetPkgVariantsBefore = targetPkg.selectedApi.itemApiVariants
        assertEquals(ApiVariantSet.EMPTY, targetClass.selectedApi.contentApiVariants)
        assertEquals(ApiVariantSet.EMPTY + mainCore, targetPkgVariantsBefore)

        val method =
            factory.createMethodItem(
                modifiers = createImmutableModifiers(VisibilityLevel.PUBLIC),
                documentationFactory = ItemDocumentation.NONE_FACTORY,
                name = "foo",
                containingClass = sourceClass,
                typeParameterList = TypeParameterList.NONE,
                returnType = intType,
                parameterItemsFactory = { emptyList() },
                throwsTypes = emptyList(),
                defaultValueProvider = null,
                isExtensionMethod = false,
            )
        val field =
            factory.createFieldItem(
                modifiers = createImmutableModifiers(VisibilityLevel.PUBLIC),
                documentationFactory = ItemDocumentation.NONE_FACTORY,
                name = "bar",
                containingClass = sourceClass,
                type = intType,
                isEnumConstant = false,
                constantValueProvider = null,
            )
        val property =
            factory.createPropertyItem(
                modifiers = createImmutableModifiers(VisibilityLevel.PUBLIC),
                name = "baz",
                containingClass = sourceClass,
                type = intType,
                receiver = null,
                typeParameterList = TypeParameterList.NONE,
                setterVisibility = null,
                contextParameterFactory = { emptyList() },
            )
        val removedMethod =
            factory.createMethodItem(
                modifiers =
                    createImmutableModifiers(
                        VisibilityLevel.PUBLIC,
                        listOf(
                            AnnotationItem.createFromSource(
                                codebase,
                                "@$ANDROID_FLAGGED_API(\"test.pkg.removed_flag\")",
                            )!!
                        ),
                    ),
                documentationFactory = ItemDocumentation.NONE_FACTORY,
                name = "removedFoo",
                containingClass = sourceClass,
                typeParameterList = TypeParameterList.NONE,
                returnType = intType,
                parameterItemsFactory = { emptyList() },
                throwsTypes = emptyList(),
                defaultValueProvider = null,
                isExtensionMethod = false,
            )

        for (member in listOf(method, field, property)) {
            member.selectedApi.addItemApiVariant(mainCore)

            // Prime cached flagState on the original against sourceClass.
            assertEquals(
                FlagState.additionFlag("test.pkg.source_flag", ApiFlagAction.KEEP),
                member.selectedApi.flagState,
            )
        }
        removedMethod.selectedApi.addItemApiVariant(mainRemoved)
        removedMethod.selectedApi.markHasRemovedAnnotation()

        val dupMethod = method.duplicate(targetClass)
        val dupField = field.duplicate(targetClass)
        val dupProperty = property.duplicate(targetClass)
        val dupRemovedMethod = removedMethod.duplicate(targetClass)

        // Duplicating onto targetClass must not mutate targetClass.contentApiVariants or
        // targetPkg.itemApiVariants.
        assertEquals(ApiVariantSet.EMPTY, targetClass.selectedApi.contentApiVariants)
        assertEquals(targetPkgVariantsBefore, targetPkg.selectedApi.itemApiVariants)

        val targetFlagState = FlagState.additionFlag("test.pkg.target_flag", ApiFlagAction.KEEP)
        for (dup in listOf(dupMethod, dupField, dupProperty)) {
            assertEquals(ApiVariantSet.EMPTY + mainCore, dup.selectedApi.itemApiVariants)
            assertEquals(targetFlagState, dup.selectedApi.flagState)
        }
        assertEquals(
            ApiVariantSet.EMPTY + mainRemoved,
            dupRemovedMethod.selectedApi.itemApiVariants
        )
        assertTrue(dupRemovedMethod.selectedApi.hasRemovedAnnotation())
        assertEquals(
            FlagState.REMOVED combineWith
                FlagState.removalFlag("test.pkg.removed_flag", ApiFlagAction.KEEP) combineWith
                targetFlagState,
            dupRemovedMethod.selectedApi.flagState,
        )
    }

    @Test
    fun `Test duplicate preserves SelectedApi state in SnapshotSelectedApi`() {
        val apiSurfaces = ApiSurfaces.create()
        val mainCore = apiSurfaces.main.variantFor(ApiVariantType.CORE)
        val mainCoreSet = ApiVariantSet.EMPTY + mainCore
        val assembler = createTestAssembler(apiSurfaces, SelectedApi.SNAPSHOT_FACTORY)
        val codebase = assembler.codebase
        val factory = assembler.itemFactory
        val pkg = codebase.findOrCreatePackage("test.pkg")
        val intType =
            TypeItem.createPrimitiveType(
                TypeModifiers.emptyNonNullModifiers,
                PrimitiveTypeItem.Primitive.INT,
            )

        val sourceClass =
            createClass(
                assembler,
                pkg,
                "test.pkg.Source",
                listOf(
                    AnnotationItem.createFromSource(
                        codebase,
                        "@$ANDROID_FLAGGED_API(\"test.pkg.source_flag\")",
                    )!!
                ),
            )
        val targetClass =
            createClass(
                assembler,
                pkg,
                "test.pkg.Target",
                listOf(
                    AnnotationItem.createFromSource(
                        codebase,
                        "@$ANDROID_FLAGGED_API(\"test.pkg.target_flag\")",
                    )!!
                ),
            )

        // Populate SnapshotSelectedApi on sourceClass and targetClass via a helper template.
        fun populateSnapshot(
            target: SelectableItem,
            variants: ApiVariantSet,
            elidable: ApiVariantSet = ApiVariantSet.EMPTY,
            removedAnnotation: Boolean = false,
            previouslyReleased: Boolean = false,
            previouslyDeprecated: Boolean = false,
            ignoreOwnFlaggedApi: Boolean = false,
            flagState: FlagState = FlagState.NONE,
            deprecatedFlagState: FlagState = FlagState.NONE,
        ) {
            val sourceSelectedApi =
                object : MutableSelectedApi<SelectableItem>(target) {
                    override fun wasPreviouslyReleased() = previouslyReleased

                    override fun wasPreviouslyDeprecated() = previouslyDeprecated

                    override val ignoreOwnFlaggedApi: Boolean
                        get() = ignoreOwnFlaggedApi

                    override val flagState: FlagState
                        get() = flagState

                    override val deprecatedFlagState: FlagState
                        get() = deprecatedFlagState
                }
            sourceSelectedApi.itemApiVariants = variants
            sourceSelectedApi.elidableApiVariants = elidable
            if (removedAnnotation) {
                sourceSelectedApi.markHasRemovedAnnotation()
            }
            target.selectedApi.snapshot(sourceSelectedApi)
        }

        populateSnapshot(
            sourceClass,
            variants = mainCoreSet,
            flagState = FlagState.additionFlag("test.pkg.source_flag", ApiFlagAction.KEEP),
        )
        populateSnapshot(
            targetClass,
            variants = mainCoreSet,
            flagState = FlagState.additionFlag("test.pkg.target_flag", ApiFlagAction.KEEP),
        )

        val method =
            factory.createMethodItem(
                modifiers = createImmutableModifiers(VisibilityLevel.PUBLIC),
                documentationFactory = ItemDocumentation.NONE_FACTORY,
                name = "foo",
                containingClass = sourceClass,
                typeParameterList = TypeParameterList.NONE,
                returnType = intType,
                parameterItemsFactory = { emptyList() },
                throwsTypes = emptyList(),
                defaultValueProvider = null,
                isExtensionMethod = false,
            )
        populateSnapshot(
            method,
            variants = mainCoreSet,
            elidable = mainCoreSet,
            flagState = FlagState.additionFlag("test.pkg.source_flag", ApiFlagAction.KEEP),
        )

        val deprecatedMethod =
            factory.createMethodItem(
                modifiers =
                    createMutableModifiers(VisibilityLevel.PUBLIC).apply { setDeprecated(true) },
                documentationFactory = ItemDocumentation.NONE_FACTORY,
                name = "depFoo",
                containingClass = sourceClass,
                typeParameterList = TypeParameterList.NONE,
                returnType = intType,
                parameterItemsFactory = { emptyList() },
                throwsTypes = emptyList(),
                defaultValueProvider = null,
                isExtensionMethod = false,
            )
        populateSnapshot(
            deprecatedMethod,
            variants = mainCoreSet,
            previouslyReleased = true,
            previouslyDeprecated = false,
            flagState = FlagState.additionFlag("test.pkg.source_flag", ApiFlagAction.KEEP),
            deprecatedFlagState =
                FlagState.additionFlag("test.pkg.source_flag", ApiFlagAction.KEEP),
        )

        val previouslyDeprecatedMethod =
            factory.createMethodItem(
                modifiers =
                    createMutableModifiers(VisibilityLevel.PUBLIC).apply { setDeprecated(true) },
                documentationFactory = ItemDocumentation.NONE_FACTORY,
                name = "prevDepFoo",
                containingClass = sourceClass,
                typeParameterList = TypeParameterList.NONE,
                returnType = intType,
                parameterItemsFactory = { emptyList() },
                throwsTypes = emptyList(),
                defaultValueProvider = null,
                isExtensionMethod = false,
            )
        populateSnapshot(
            previouslyDeprecatedMethod,
            variants = mainCoreSet,
            previouslyReleased = true,
            previouslyDeprecated = true,
            flagState = FlagState.additionFlag("test.pkg.source_flag", ApiFlagAction.KEEP),
        )

        val ignoredOwnFlagMethod =
            factory.createMethodItem(
                modifiers =
                    createImmutableModifiers(
                        VisibilityLevel.PUBLIC,
                        listOf(
                            AnnotationItem.createFromSource(
                                codebase,
                                "@$ANDROID_FLAGGED_API(\"test.pkg.ignored_flag\")",
                            )!!
                        ),
                    ),
                documentationFactory = ItemDocumentation.NONE_FACTORY,
                name = "ignoredOwnFlagFoo",
                containingClass = sourceClass,
                typeParameterList = TypeParameterList.NONE,
                returnType = intType,
                parameterItemsFactory = { emptyList() },
                throwsTypes = emptyList(),
                defaultValueProvider = null,
                isExtensionMethod = false,
            )
        populateSnapshot(
            ignoredOwnFlagMethod,
            variants = mainCoreSet,
            ignoreOwnFlaggedApi = true,
            flagState = FlagState.additionFlag("test.pkg.source_flag", ApiFlagAction.KEEP),
        )

        val field =
            factory.createFieldItem(
                modifiers = createImmutableModifiers(VisibilityLevel.PUBLIC),
                documentationFactory = ItemDocumentation.NONE_FACTORY,
                name = "bar",
                containingClass = sourceClass,
                type = intType,
                isEnumConstant = false,
                constantValueProvider = null,
            )
        populateSnapshot(
            field,
            variants = mainCoreSet,
            removedAnnotation = true,
            flagState = FlagState.additionFlag("test.pkg.source_flag", ApiFlagAction.KEEP),
        )

        val property =
            factory.createPropertyItem(
                modifiers = createImmutableModifiers(VisibilityLevel.PUBLIC),
                name = "baz",
                containingClass = sourceClass,
                type = intType,
                receiver = null,
                typeParameterList = TypeParameterList.NONE,
                setterVisibility = null,
                contextParameterFactory = { emptyList() },
            )
        populateSnapshot(
            property,
            variants = mainCoreSet,
            flagState = FlagState.additionFlag("test.pkg.source_flag", ApiFlagAction.KEEP),
        )

        val fieldFlaggedBackingField =
            factory.createFieldItem(
                modifiers =
                    createImmutableModifiers(
                        VisibilityLevel.PUBLIC,
                        listOf(
                            AnnotationItem.createFromSource(
                                codebase,
                                "@$ANDROID_FLAGGED_API(\"test.pkg.field_flag\")",
                            )!!
                        ),
                    ),
                documentationFactory = ItemDocumentation.NONE_FACTORY,
                name = "fieldFlaggedBaz",
                containingClass = sourceClass,
                type = intType,
                isEnumConstant = false,
                constantValueProvider = null,
            )
        val fieldFlaggedProperty =
            factory.createPropertyItem(
                modifiers = createImmutableModifiers(VisibilityLevel.PUBLIC),
                name = "fieldFlaggedBaz",
                containingClass = sourceClass,
                type = intType,
                receiver = null,
                typeParameterList = TypeParameterList.NONE,
                setterVisibility = null,
                contextParameterFactory = { emptyList() },
                backingField = fieldFlaggedBackingField,
            )
        populateSnapshot(
            fieldFlaggedProperty,
            variants = mainCoreSet,
            flagState = FlagState.additionFlag("test.pkg.field_flag", ApiFlagAction.KEEP),
        )

        val deprecatedFieldFlaggedBackingField =
            factory.createFieldItem(
                modifiers =
                    createImmutableModifiers(
                        VisibilityLevel.PUBLIC,
                        listOf(
                            AnnotationItem.createFromSource(
                                codebase,
                                "@$ANDROID_FLAGGED_API(\"test.pkg.dep_field_flag\")",
                            )!!
                        ),
                    ),
                documentationFactory = ItemDocumentation.NONE_FACTORY,
                name = "depFieldFlaggedBaz",
                containingClass = sourceClass,
                type = intType,
                isEnumConstant = false,
                constantValueProvider = null,
            )
        val deprecatedFieldFlaggedProperty =
            factory.createPropertyItem(
                modifiers =
                    createMutableModifiers(VisibilityLevel.PUBLIC).apply { setDeprecated(true) },
                name = "depFieldFlaggedBaz",
                containingClass = sourceClass,
                type = intType,
                receiver = null,
                typeParameterList = TypeParameterList.NONE,
                setterVisibility = null,
                contextParameterFactory = { emptyList() },
                backingField = deprecatedFieldFlaggedBackingField,
            )
        populateSnapshot(
            deprecatedFieldFlaggedProperty,
            variants = mainCoreSet,
            previouslyReleased = true,
            previouslyDeprecated = false,
            flagState = FlagState.NONE,
            deprecatedFlagState =
                FlagState.additionFlag("test.pkg.dep_field_flag", ApiFlagAction.KEEP),
        )

        val dupMethod = method.duplicate(targetClass)
        val dupDeprecatedMethod = deprecatedMethod.duplicate(targetClass)
        val dupPreviouslyDeprecatedMethod = previouslyDeprecatedMethod.duplicate(targetClass)
        val dupIgnoredOwnFlagMethod = ignoredOwnFlagMethod.duplicate(targetClass)
        val dupField = field.duplicate(targetClass)
        val dupProperty = property.duplicate(targetClass)
        val dupFieldFlaggedProperty = fieldFlaggedProperty.duplicate(targetClass)
        val dupDeprecatedFieldFlaggedProperty =
            deprecatedFieldFlaggedProperty.duplicate(targetClass)

        val targetFlagState = FlagState.additionFlag("test.pkg.target_flag", ApiFlagAction.KEEP)
        for (dup in
            listOf(
                dupMethod,
                dupDeprecatedMethod,
                dupPreviouslyDeprecatedMethod,
                dupIgnoredOwnFlagMethod,
                dupField,
                dupProperty,
                dupDeprecatedFieldFlaggedProperty,
            )) {
            assertEquals(mainCoreSet, dup.selectedApi.itemApiVariants)
            assertEquals(ApiVariantSet.EMPTY, dup.selectedApi.elidableApiVariants)
            assertEquals(ApiVariantSet.EMPTY, dup.selectedApi.contentApiVariants)
            assertEquals(ApiVariantSet.EMPTY, dup.selectedApi.superClassApiVariants)
            assertEquals(targetFlagState, dup.selectedApi.flagState)
        }
        assertEquals(mainCoreSet, dupFieldFlaggedProperty.selectedApi.itemApiVariants)
        assertEquals(ApiVariantSet.EMPTY, dupFieldFlaggedProperty.selectedApi.elidableApiVariants)
        assertEquals(ApiVariantSet.EMPTY, dupFieldFlaggedProperty.selectedApi.contentApiVariants)
        assertEquals(ApiVariantSet.EMPTY, dupFieldFlaggedProperty.selectedApi.superClassApiVariants)
        assertEquals(
            FlagState.additionFlag("test.pkg.field_flag", ApiFlagAction.KEEP) combineWith
                targetFlagState,
            dupFieldFlaggedProperty.selectedApi.flagState,
        )
        assertTrue(dupField.selectedApi.hasRemovedAnnotation())
        assertTrue(dupDeprecatedMethod.selectedApi.wasPreviouslyReleased())
        assertFalse(dupDeprecatedMethod.selectedApi.wasPreviouslyDeprecated())
        assertEquals(targetFlagState, dupDeprecatedMethod.selectedApi.deprecatedFlagState)
        assertTrue(dupPreviouslyDeprecatedMethod.selectedApi.wasPreviouslyReleased())
        assertTrue(dupPreviouslyDeprecatedMethod.selectedApi.wasPreviouslyDeprecated())
        assertEquals(FlagState.NONE, dupPreviouslyDeprecatedMethod.selectedApi.deprecatedFlagState)
        assertTrue(dupDeprecatedFieldFlaggedProperty.selectedApi.wasPreviouslyReleased())
        assertFalse(dupDeprecatedFieldFlaggedProperty.selectedApi.wasPreviouslyDeprecated())
        assertEquals(
            FlagState.additionFlag("test.pkg.dep_field_flag", ApiFlagAction.KEEP),
            dupDeprecatedFieldFlaggedProperty.selectedApi.deprecatedFlagState,
        )

        // Verify `copyForDuplicate` recomputes `codeReferenceFlagState` distinctly from `flagState`
        // when duplicating a previously released `@FlaggedApi` method or `@field:FlaggedApi`
        // property onto a previously released target class.
        val releasedTargetClass =
            createClass(
                assembler,
                pkg,
                "test.pkg.ReleasedTarget",
                listOf(
                    AnnotationItem.createFromSource(
                        codebase,
                        "@$ANDROID_FLAGGED_API(\"test.pkg.target_flag\")",
                    )!!
                ),
            )
        populateSnapshot(
            releasedTargetClass,
            variants = mainCoreSet,
            previouslyReleased = true,
            flagState = FlagState.NONE,
        )
        val dupReleasedOnReleasedTarget = deprecatedMethod.duplicate(releasedTargetClass)
        assertEquals(FlagState.NONE, dupReleasedOnReleasedTarget.selectedApi.flagState)
        assertEquals(
            targetFlagState,
            dupReleasedOnReleasedTarget.selectedApi.codeReferenceFlagState,
        )
        val dupReleasedPropOnReleasedTarget =
            deprecatedFieldFlaggedProperty.duplicate(releasedTargetClass)
        assertEquals(FlagState.NONE, dupReleasedPropOnReleasedTarget.selectedApi.flagState)
        assertEquals(
            FlagState.additionFlag("test.pkg.dep_field_flag", ApiFlagAction.KEEP),
            dupReleasedPropOnReleasedTarget.selectedApi.codeReferenceFlagState,
        )
    }

    @Test
    fun `Test duplicate in source codebase preserves lazy SelectedApi initialization`() {
        val apiSurfaces = ApiSurfaces.create()
        val mainCoreSet = ApiVariantSet.EMPTY + apiSurfaces.main.variantFor(ApiVariantType.CORE)
        val annotationManager =
            DefaultAnnotationManager(
                DefaultAnnotationManager.Config(
                    apiFlags = ApiFlags(emptyList(), unknownFlagAction = ApiFlagAction.KEEP),
                )
            )
        val config =
            Codebase.Config.NOOP.copy(
                annotationManager = annotationManager,
                apiSurfaces = apiSurfaces,
            )
        val delegateFactory = SelectedApi.sourceFactory(config)
        val initializedItems = mutableListOf<SelectableItem>()
        val assembler =
            object : DefaultCodebaseAssembler() {
                override val codebase: DefaultCodebase =
                    DefaultCodebase(
                        location = File("test"),
                        description = "Source test codebase",
                        preFiltered = false,
                        config = config,
                        trustedApi = false,
                        supportsDocumentation = false,
                        assembler = this,
                        selectedApiFactory = { item ->
                            initializedItems.add(item)
                            delegateFactory(item)
                        },
                    )
                override val itemFactory: DefaultItemFactory =
                    DefaultItemFactory(codebase, SourceLanguage.JAVA)

                override fun createClassFromUnderlyingModel(qualifiedName: String) = null

                override fun getPackageInfoFromUnderlyingModel(packageName: String) =
                    PackageInfo.NO_COMMENT
            }

        val codebase = assembler.codebase
        val factory = assembler.itemFactory
        val pkg = codebase.findOrCreatePackage("test.pkg")
        val intType =
            TypeItem.createPrimitiveType(
                TypeModifiers.emptyNonNullModifiers,
                PrimitiveTypeItem.Primitive.INT,
            )

        val sourceClass = createClass(assembler, pkg, "test.pkg.Source")
        val hiddenTargetClass =
            factory.createClassItem(
                modifiers = createImmutableModifiers(VisibilityLevel.PACKAGE_PRIVATE),
                classKind = ClassKind.CLASS,
                containingClass = null,
                containingPackage = pkg,
                qualifiedName = "test.pkg.HiddenTarget",
                typeParameterList = TypeParameterList.NONE,
                origin = ClassOrigin.COMMAND_LINE,
                superClassType = null,
                interfaceTypes = emptyList(),
            )
        val publicTargetClass = createClass(assembler, pkg, "test.pkg.PublicTarget")

        val sourceMethod =
            factory.createMethodItem(
                modifiers = createImmutableModifiers(VisibilityLevel.PUBLIC),
                documentationFactory = ItemDocumentation.NONE_FACTORY,
                name = "foo",
                containingClass = sourceClass,
                typeParameterList = TypeParameterList.NONE,
                returnType = intType,
                parameterItemsFactory = { emptyList() },
                throwsTypes = emptyList(),
                defaultValueProvider = null,
                isExtensionMethod = false,
            )

        // Initialize sourceMethod so it has visible variants before duplicating.
        assertEquals(mainCoreSet, sourceMethod.selectedApi.itemApiVariants)
        assertFalse(hiddenTargetClass in initializedItems)
        assertFalse(publicTargetClass in initializedItems)

        // Duplicating in a source-backed codebase must leave target classes and duplicates
        // lazily uninitialized and must not mutate targetClass.contentApiVariants.
        val dupOnHidden = sourceMethod.duplicate(hiddenTargetClass)
        val dupOnPublic = sourceMethod.duplicate(publicTargetClass)
        assertFalse(hiddenTargetClass in initializedItems)
        assertFalse(publicTargetClass in initializedItems)
        assertFalse(dupOnHidden in initializedItems)
        assertFalse(dupOnPublic in initializedItems)

        // Checking targetClass before accessing dupOnPublic confirms targetClass was not mutated.
        assertEquals(ApiVariantSet.EMPTY, publicTargetClass.selectedApi.contentApiVariants)

        // Computing SelectedApi on dupOnHidden derives variants from hiddenTargetClass rather than
        // copying sourceMethod's visible variants.
        assertEquals(ApiVariantSet.EMPTY, dupOnHidden.selectedApi.itemApiVariants)
    }

    @Test
    fun `Test duplicate across codebases with different ApiSurfaces does not copy variants`() {
        val twoSurfaces = ApiSurfaces.create(needsBase = true)
        val singleSurface = ApiSurfaces.create(needsBase = false)
        val sourceAssembler = createTestAssembler(twoSurfaces, SelectedApi.MUTABLE_FACTORY)
        val targetAssembler = createTestAssembler(singleSurface, SelectedApi.MUTABLE_FACTORY)
        val intType =
            TypeItem.createPrimitiveType(
                TypeModifiers.emptyNonNullModifiers,
                PrimitiveTypeItem.Primitive.INT,
            )

        val sourcePkg = sourceAssembler.codebase.findOrCreatePackage("test.pkg")
        val targetPkg = targetAssembler.codebase.findOrCreatePackage("test.pkg")
        val sourceClass = createClass(sourceAssembler, sourcePkg, "test.pkg.Source")
        val targetClass = createClass(targetAssembler, targetPkg, "test.pkg.Target")

        val sourceMethod =
            sourceAssembler.itemFactory.createMethodItem(
                modifiers = createImmutableModifiers(VisibilityLevel.PUBLIC),
                documentationFactory = ItemDocumentation.NONE_FACTORY,
                name = "foo",
                containingClass = sourceClass,
                typeParameterList = TypeParameterList.NONE,
                returnType = intType,
                parameterItemsFactory = { emptyList() },
                throwsTypes = emptyList(),
                defaultValueProvider = null,
                isExtensionMethod = false,
            )
        sourceMethod.selectedApi.addItemApiVariant(twoSurfaces.main.variantFor(ApiVariantType.CORE))

        // Duplicating across codebases with distinct ApiSurfaces must never copy incompatible
        // ApiVariantSet bitmasks.
        val dupMethod = sourceMethod.duplicate(targetClass)
        assertEquals(ApiVariantSet.EMPTY, dupMethod.selectedApi.itemApiVariants)
    }
}
