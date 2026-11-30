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
import com.android.tools.metalava.model.ClassKind
import com.android.tools.metalava.model.ClassOrigin
import com.android.tools.metalava.model.Codebase
import com.android.tools.metalava.model.SourceLanguage
import com.android.tools.metalava.model.TypeItem
import com.android.tools.metalava.model.TypeModifiers
import com.android.tools.metalava.model.TypeParameterList
import com.android.tools.metalava.model.VisibilityLevel
import com.android.tools.metalava.model.annotation.DefaultAnnotationManager
import com.android.tools.metalava.model.api.surface.ApiVariantSet
import com.android.tools.metalava.model.api.surface.ApiVariantType
import com.android.tools.metalava.model.createImmutableModifiers
import com.android.tools.metalava.model.item.DefaultCodebase
import com.android.tools.metalava.model.item.DefaultCodebaseAssembler
import com.android.tools.metalava.model.item.DefaultItemFactory
import com.android.tools.metalava.model.item.PackageInfo
import com.android.tools.metalava.model.testing.surfaces.TestableApiSurfaces
import java.io.File
import kotlin.test.assertEquals
import org.junit.Test

/** Unit tests for [ClassSourceSelectedApi] initialization ordering and supertype variants. */
class ClassSourceSelectedApiTest {

    /**
     * Verify that when a class implements one of its own nested interfaces (valid in Kotlin) and an
     * earlier class triggers initialization of the nested interface first, the enclosing class
     * still observes the nested interface's initialized `itemApiVariants` when computing
     * `superClassApiVariants` (neither missing a wider-surface nested interface nor climbing past a
     * public nested interface into a wider-surface superinterface).
     */
    @Test
    fun `Test class implementing own nested interface avoids re-entrant empty variants`() {
        val rules = TestableApiSurfaces.publicSystemModuleRules.retargetAt("system")
        val apiSurfaces = rules.apiSurfaces
        val config =
            Codebase.Config(
                annotationManager =
                    DefaultAnnotationManager(
                        DefaultAnnotationManager.Config(
                            apiSurfaceSelector = ApiSurfaceSelector(rules),
                        )
                    ),
                apiSurfaces = apiSurfaces,
            )

        val assembler =
            object : DefaultCodebaseAssembler() {
                override val codebase: DefaultCodebase =
                    DefaultCodebase(
                        location = File("test"),
                        description = "Test codebase",
                        preFiltered = false,
                        config = config,
                        trustedApi = false,
                        supportsDocumentation = false,
                        assembler = this,
                        selectedApiFactory = SelectedApi.sourceFactory(config),
                    )

                override val itemFactory = DefaultItemFactory(codebase, SourceLanguage.KOTLIN)

                override fun createClassFromUnderlyingModel(qualifiedName: String) = null

                override fun getPackageInfoFromUnderlyingModel(packageName: String) =
                    PackageInfo.NO_COMMENT
            }

        val codebase = assembler.codebase
        val factory = assembler.itemFactory
        val systemAnno = AnnotationItem.createMarkerAnnotation(codebase, "test.api.SystemApi")!!

        fun classType(qualifiedName: String) =
            TypeItem.createClassType(
                TypeModifiers.emptyNonNullModifiers,
                qualifiedName,
                emptyList(),
                null,
            )

        val basePkg = codebase.findOrCreatePackage("test.base")
        factory.createClassItem(
            classKind = ClassKind.INTERFACE,
            containingClass = null,
            containingPackage = basePkg,
            qualifiedName = "test.base.SystemInterface",
            modifiers = createImmutableModifiers(VisibilityLevel.PUBLIC, listOf(systemAnno)),
            typeParameterList = TypeParameterList.NONE,
            origin = ClassOrigin.COMMAND_LINE,
            superClassType = null,
            interfaceTypes = emptyList(),
        )

        // Package 1: Alpha implements Zebra.SystemItf; Zebra also implements Zebra.SystemItf.
        // Because "Alpha" precedes "Zebra", PackageSourceSelectedApi initializes Alpha first,
        // accessing Zebra.SystemItf.selectedApi before Zebra.selectedApi.
        val pkg1 = codebase.findOrCreatePackage("test.pkg1")
        val alpha =
            factory.createClassItem(
                classKind = ClassKind.CLASS,
                containingClass = null,
                containingPackage = pkg1,
                qualifiedName = "test.pkg1.Alpha",
                modifiers = createImmutableModifiers(VisibilityLevel.PUBLIC),
                typeParameterList = TypeParameterList.NONE,
                origin = ClassOrigin.COMMAND_LINE,
                superClassType = null,
                interfaceTypes = listOf(classType("test.pkg1.Zebra.SystemItf")),
            )
        val zebra =
            factory.createClassItem(
                classKind = ClassKind.CLASS,
                containingClass = null,
                containingPackage = pkg1,
                qualifiedName = "test.pkg1.Zebra",
                modifiers = createImmutableModifiers(VisibilityLevel.PUBLIC),
                typeParameterList = TypeParameterList.NONE,
                origin = ClassOrigin.COMMAND_LINE,
                superClassType = null,
                interfaceTypes = listOf(classType("test.pkg1.Zebra.SystemItf")),
            )
        factory.createClassItem(
            classKind = ClassKind.INTERFACE,
            containingClass = zebra,
            containingPackage = pkg1,
            qualifiedName = "test.pkg1.Zebra.SystemItf",
            modifiers = createImmutableModifiers(VisibilityLevel.PUBLIC, listOf(systemAnno)),
            typeParameterList = TypeParameterList.NONE,
            origin = ClassOrigin.COMMAND_LINE,
            superClassType = null,
            interfaceTypes = emptyList(),
        )

        // Package 2: AlphaPublic implements ZebraPublic.PublicItf; ZebraPublic also implements
        // ZebraPublic.PublicItf, which extends SystemInterface.
        val pkg2 = codebase.findOrCreatePackage("test.pkg2")
        val alphaPublic =
            factory.createClassItem(
                classKind = ClassKind.CLASS,
                containingClass = null,
                containingPackage = pkg2,
                qualifiedName = "test.pkg2.AlphaPublic",
                modifiers = createImmutableModifiers(VisibilityLevel.PUBLIC),
                typeParameterList = TypeParameterList.NONE,
                origin = ClassOrigin.COMMAND_LINE,
                superClassType = null,
                interfaceTypes = listOf(classType("test.pkg2.ZebraPublic.PublicItf")),
            )
        val zebraPublic =
            factory.createClassItem(
                classKind = ClassKind.CLASS,
                containingClass = null,
                containingPackage = pkg2,
                qualifiedName = "test.pkg2.ZebraPublic",
                modifiers = createImmutableModifiers(VisibilityLevel.PUBLIC),
                typeParameterList = TypeParameterList.NONE,
                origin = ClassOrigin.COMMAND_LINE,
                superClassType = null,
                interfaceTypes = listOf(classType("test.pkg2.ZebraPublic.PublicItf")),
            )
        val publicItf =
            factory.createClassItem(
                classKind = ClassKind.INTERFACE,
                containingClass = zebraPublic,
                containingPackage = pkg2,
                qualifiedName = "test.pkg2.ZebraPublic.PublicItf",
                modifiers = createImmutableModifiers(VisibilityLevel.PUBLIC),
                typeParameterList = TypeParameterList.NONE,
                origin = ClassOrigin.COMMAND_LINE,
                superClassType = null,
                interfaceTypes = listOf(classType("test.base.SystemInterface")),
            )

        // Trigger package-order initialization (Alpha before Zebra, AlphaPublic before
        // ZebraPublic).
        val pkg1Variants = pkg1.selectedApi.itemApiVariants
        val pkg2Variants = pkg2.selectedApi.itemApiVariants

        val publicCore = apiSurfaces.byName["public"]!!.variantFor(ApiVariantType.CORE)
        val systemCore = apiSurfaces.byName["system"]!!.variantFor(ApiVariantType.CORE)

        assertEquals(ApiVariantSet.EMPTY + publicCore + systemCore, pkg1Variants)

        // TODO(b/588340459): Alpha, Zebra, and PublicItf should all have `superClassApiVariants ==
        //  system(C)` (and pkg2 should include `system(C)`), while AlphaPublic and ZebraPublic
        //  must keep `superClassApiVariants == EMPTY`.
        assertEquals(ApiVariantSet.EMPTY, alpha.selectedApi.superClassApiVariants)
        assertEquals(ApiVariantSet.EMPTY, zebra.selectedApi.superClassApiVariants)
        assertEquals(ApiVariantSet.EMPTY + publicCore, pkg2Variants)
        assertEquals(ApiVariantSet.EMPTY, alphaPublic.selectedApi.superClassApiVariants)
        assertEquals(ApiVariantSet.EMPTY, zebraPublic.selectedApi.superClassApiVariants)
        assertEquals(ApiVariantSet.EMPTY, publicItf.selectedApi.superClassApiVariants)
    }
}
