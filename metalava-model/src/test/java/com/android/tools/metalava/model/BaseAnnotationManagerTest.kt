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

package com.android.tools.metalava.model

import com.android.tools.metalava.model.api.ApiSurfaceRules
import com.android.tools.metalava.model.api.ApiSurfaceSelector
import com.android.tools.metalava.model.api.SelectedApi
import com.android.tools.metalava.model.api.SurfaceSelectionRule
import com.android.tools.metalava.model.api.flags.ApiFlag
import com.android.tools.metalava.model.api.flags.ApiFlagAction
import com.android.tools.metalava.model.api.flags.ApiFlags
import com.android.tools.metalava.model.api.surface.ApiSurfaces
import com.android.tools.metalava.model.item.DefaultCodebase
import com.android.tools.metalava.model.item.DefaultCodebaseAssembler
import com.android.tools.metalava.model.item.DefaultItemFactory
import com.android.tools.metalava.model.item.PackageInfo
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNotSame
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import org.junit.Test

/** Unit tests for [BaseAnnotationManager]. */
class BaseAnnotationManagerTest {

    private fun createCodebase(
        annotationManager: AnnotationManager,
        apiFlags: ApiFlags? = null,
    ): Pair<DefaultCodebase, DefaultItemFactory> {
        val config =
            Codebase.Config(
                annotationManager = annotationManager,
                apiFlags = apiFlags,
                apiSurfaces = annotationManager.apiSurfaceSelector.apiSurfaces,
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

                override val itemFactory = DefaultItemFactory(codebase, SourceLanguage.JAVA)

                override fun createClassFromUnderlyingModel(qualifiedName: String) = null

                override fun getPackageInfoFromUnderlyingModel(packageName: String) =
                    PackageInfo.NO_COMMENT
            }
        return assembler.codebase to assembler.itemFactory
    }

    private fun createAnnotationClass(
        codebase: DefaultCodebase,
        factory: DefaultItemFactory,
        qualifiedName: String,
        annotations: List<AnnotationItem> = emptyList(),
    ): ClassItem {
        val packageName = qualifiedName.substringBeforeLast('.')
        val pkg = codebase.findOrCreatePackage(packageName)
        return factory.createClassItem(
            classKind = ClassKind.ANNOTATION_TYPE,
            containingClass = null,
            containingPackage = pkg,
            qualifiedName = qualifiedName,
            modifiers = createImmutableModifiers(VisibilityLevel.PUBLIC, annotations),
            typeParameterList = TypeParameterList.NONE,
            origin = ClassOrigin.COMMAND_LINE,
            superClassType = null,
            interfaceTypes = emptyList(),
        )
    }

    private fun createAnnotation(context: AnnotationContext, source: String): AnnotationItem =
        AnnotationItem.createFromSource(context, source)
            ?: error("Could not create annotation from: '$source'")

    @Test
    fun `Test normalization is identity and nullability is detected`() {
        val manager = BaseAnnotationManager()

        assertEquals(
            "android.annotation.Nullable",
            manager.normalizeInputName("android.annotation.Nullable"),
        )
        assertEquals(
            "libcore.util.NonNull",
            manager.normalizeInputName("libcore.util.NonNull"),
        )
        assertEquals(
            "android.ravenwood.annotation.RavenwoodKeep",
            manager.normalizeInputName("android.ravenwood.annotation.RavenwoodKeep"),
        )
        assertEquals(
            "androidx.annotation.Nullable",
            manager.normalizeOutputName(
                "androidx.annotation.Nullable",
                AnnotationTarget.SDK_STUBS_FILE,
            ),
        )

        val (codebase, _) = createCodebase(manager)
        val nullable = createAnnotation(codebase, "@android.annotation.Nullable")
        val nonNull = createAnnotation(codebase, "@libcore.util.NonNull")
        val other = createAnnotation(codebase, "@test.pkg.Other")

        assertEquals(TypeNullability.NULLABLE, nullable.typeNullability)
        assertEquals(TypeNullability.NONNULL, nonNull.typeNullability)
        assertNull(other.typeNullability)
    }

    @Test
    fun `Test apiFlags resolution and attribute-sensitive cache keying`() {
        val apiFlags =
            ApiFlags(
                listOf(
                    ApiFlag("test.pkg.keep_flag", ApiFlagAction.KEEP),
                    ApiFlag("test.pkg.revert_flag", ApiFlagAction.REVERT),
                    ApiFlag("test.pkg.finalize_flag", ApiFlagAction.FINALIZE),
                ),
            )
        val manager = BaseAnnotationManager(apiFlags = apiFlags)
        val (codebase, _) = createCodebase(manager, apiFlags = apiFlags)

        val keepAnno =
            createAnnotation(codebase, """@android.annotation.FlaggedApi("test.pkg.keep_flag")""")
        val keepAnno2 =
            createAnnotation(codebase, """@android.annotation.FlaggedApi("test.pkg.keep_flag")""")
        val revertAnno =
            createAnnotation(codebase, """@android.annotation.FlaggedApi("test.pkg.revert_flag")""")
        val finalizeAnno =
            createAnnotation(
                codebase,
                """@android.annotation.FlaggedApi("test.pkg.finalize_flag")""",
            )

        assertSame(manager.getAnnotationInfo(keepAnno), manager.getAnnotationInfo(keepAnno2))
        assertNotSame(manager.getAnnotationInfo(keepAnno), manager.getAnnotationInfo(revertAnno))

        assertEquals(ApiFlagAction.KEEP, keepAnno.apiFlag?.action)
        assertEquals(ANNOTATION_IN_ALL_STUBS, keepAnno.targets)

        assertEquals(ApiFlagAction.REVERT, revertAnno.apiFlag?.action)
        assertEquals(NO_ANNOTATION_TARGETS, revertAnno.targets)

        assertEquals(ApiFlagAction.FINALIZE, finalizeAnno.apiFlag?.action)
        assertEquals(NO_ANNOTATION_TARGETS, finalizeAnno.targets)

        // Without apiFlags, @FlaggedApi defaults to KEEP_ALL and ANNOTATION_IN_ALL_STUBS.
        val defaultManager = BaseAnnotationManager()
        val (defaultCodebase, _) = createCodebase(defaultManager)
        val unconfiguredFlag =
            createAnnotation(
                defaultCodebase,
                """@android.annotation.FlaggedApi("test.pkg.any_flag")""",
            )
        assertEquals(ApiFlag.KEEP_ALL, unconfiguredFlag.apiFlag)
        assertEquals(ANNOTATION_IN_ALL_STUBS, unconfiguredFlag.targets)
    }

    @Test
    fun `Test apiSurfaceSelector attribute-sensitive cache keying`() {
        val apiSurfaces = ApiSurfaces.create(needsBase = true)
        val rules =
            ApiSurfaceRules(
                apiSurfaces = apiSurfaces,
                byName =
                    mapOf(
                        "main" to
                            listOf(
                                SurfaceSelectionRule.createAnnotationRule(
                                    """test.pkg.Surface(level="main")""",
                                ),
                            ),
                        "base" to listOf(SurfaceSelectionRule.unannotated),
                    ),
            )
        val manager = BaseAnnotationManager(apiSurfaceSelector = ApiSurfaceSelector(rules))
        val (codebase, _) = createCodebase(manager)

        val matching = createAnnotation(codebase, """@test.pkg.Surface(level="main")""")
        val nonMatching = createAnnotation(codebase, """@test.pkg.Surface(level="other")""")

        assertNotSame(manager.getAnnotationInfo(matching), manager.getAnnotationInfo(nonMatching))
        assertNotNull(matching.surfaceData)
        assertNull(nonMatching.surfaceData)
    }

    @Test
    fun `Test retention, predicate, and typedef target computation`() {
        val excluded = setOf("test.pkg.HiddenAnno", "test.pkg.HiddenTypeDef")
        val manager =
            BaseAnnotationManager(
                typedefMode = TypedefMode.INLINE,
                annotationClassPredicate =
                    object : FilterPredicate() {
                        override fun test(t: SelectableItem) =
                            t is ClassItem && t.qualifiedName !in excluded
                    },
            )
        val (codebase, factory) = createCodebase(manager)

        val runtimeRetention =
            createAnnotation(
                codebase,
                "@java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.RUNTIME)",
            )
        val sourceRetention =
            createAnnotation(
                codebase,
                "@java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.SOURCE)",
            )
        val intDef = createAnnotation(codebase, "@androidx.annotation.IntDef")

        createAnnotationClass(codebase, factory, "test.pkg.RuntimeAnno", listOf(runtimeRetention))
        createAnnotationClass(codebase, factory, "test.pkg.DefaultClassAnno")
        createAnnotationClass(codebase, factory, "test.pkg.SourceAnno", listOf(sourceRetention))
        createAnnotationClass(codebase, factory, "test.pkg.HiddenAnno", listOf(runtimeRetention))
        createAnnotationClass(codebase, factory, "test.pkg.HiddenTypeDef", listOf(intDef))

        assertEquals(
            NO_ANNOTATION_TARGETS,
            createAnnotation(codebase, "@test.pkg.UnresolvedAnno").targets,
        )
        assertEquals(
            ANNOTATION_IN_ALL_STUBS,
            createAnnotation(codebase, "@test.pkg.RuntimeAnno").targets,
        )
        assertEquals(
            ANNOTATION_IN_ALL_STUBS,
            createAnnotation(codebase, "@test.pkg.DefaultClassAnno").targets,
        )
        assertEquals(
            ANNOTATION_EXTERNAL,
            createAnnotation(codebase, "@test.pkg.SourceAnno").targets,
        )
        assertEquals(
            NO_ANNOTATION_TARGETS,
            createAnnotation(codebase, "@test.pkg.HiddenAnno").targets,
        )
        assertEquals(
            ANNOTATION_SIGNATURE_ONLY,
            createAnnotation(codebase, "@test.pkg.HiddenTypeDef").targets,
        )

        // When typedefMode is NONE, a filtered-out typedef annotation is also excluded.
        val noTypedefManager =
            BaseAnnotationManager(
                typedefMode = TypedefMode.NONE,
                annotationClassPredicate = MatchNonePredicate,
            )
        val (noTypedefCodebase, noTypedefFactory) = createCodebase(noTypedefManager)
        createAnnotationClass(
            noTypedefCodebase,
            noTypedefFactory,
            "test.pkg.HiddenTypeDef",
            listOf(createAnnotation(noTypedefCodebase, "@androidx.annotation.IntDef")),
        )
        assertEquals(
            NO_ANNOTATION_TARGETS,
            createAnnotation(noTypedefCodebase, "@test.pkg.HiddenTypeDef").targets,
        )
    }

    @Test
    fun `Test suppressCompatibility single-level resolution and cycle safety`() {
        val manager =
            BaseAnnotationManager(
                suppressCompatibilityMetaAnnotations = setOf("kotlin.RequiresOptIn"),
            )
        val (codebase, factory) = createCodebase(manager)

        val requiresOptIn = createAnnotation(codebase, "@kotlin.RequiresOptIn")
        createAnnotationClass(codebase, factory, "test.pkg.Level1", listOf(requiresOptIn))

        val level1 = createAnnotation(codebase, "@test.pkg.Level1")
        createAnnotationClass(codebase, factory, "test.pkg.Level2", listOf(level1))

        val cyclic = createAnnotation(codebase, "@test.pkg.Cyclic")
        createAnnotationClass(codebase, factory, "test.pkg.Cyclic", listOf(cyclic))

        assertTrue(requiresOptIn.isSuppressCompatibilityAnnotation())
        assertTrue(level1.isSuppressCompatibilityAnnotation())
        assertFalse(
            createAnnotation(codebase, "@test.pkg.Level2").isSuppressCompatibilityAnnotation()
        )
        assertFalse(cyclic.isSuppressCompatibilityAnnotation())

        val modifiersWithLevel1 = createImmutableModifiers(VisibilityLevel.PUBLIC, listOf(level1))
        val modifiersWithCyclic = createImmutableModifiers(VisibilityLevel.PUBLIC, listOf(cyclic))
        assertTrue(manager.hasSuppressCompatibilityMetaAnnotations(modifiersWithLevel1))
        assertFalse(manager.hasSuppressCompatibilityMetaAnnotations(modifiersWithCyclic))
    }
}
