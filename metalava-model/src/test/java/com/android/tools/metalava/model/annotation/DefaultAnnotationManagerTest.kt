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

package com.android.tools.metalava.model.annotation

import com.android.tools.metalava.model.ANNOTATION_EXTERNAL
import com.android.tools.metalava.model.ANNOTATION_IN_ALL_STUBS
import com.android.tools.metalava.model.ANNOTATION_SIGNATURE_ONLY
import com.android.tools.metalava.model.ANNOTATION_STUBS_ONLY
import com.android.tools.metalava.model.AnnotationContext
import com.android.tools.metalava.model.AnnotationItem
import com.android.tools.metalava.model.ClassResolver
import com.android.tools.metalava.model.NO_ANNOTATION_TARGETS
import kotlin.test.assertEquals
import org.junit.Test

class DefaultAnnotationManagerTest {

    private fun createAnnotation(
        manager: DefaultAnnotationManager,
        source: String,
    ): AnnotationItem {
        val context =
            object : AnnotationContext, ClassResolver by ClassResolver.RETURN_NULL {
                override val annotationManager = manager
            }
        return AnnotationItem.createFromSource(context, source)
            ?: error("Could not create annotation from: '$source'")
    }

    @Test
    fun `Test hardcoded annotation targets`() {
        val manager = DefaultAnnotationManager()

        val suppressWarnings = createAnnotation(manager, "@java.lang.SuppressWarnings")
        assertEquals(NO_ANNOTATION_TARGETS, manager.computeTargets(suppressWarnings))

        val exportedProperty = createAnnotation(manager, "@android.view.ViewDebug.ExportedProperty")
        assertEquals(ANNOTATION_STUBS_ONLY, manager.computeTargets(exportedProperty))

        val target = createAnnotation(manager, "@kotlin.annotation.Target")
        assertEquals(ANNOTATION_IN_ALL_STUBS, manager.computeTargets(target))

        val sdkExtensionApi = createAnnotation(manager, "@android.annotation.SdkExtensionApi(34)")
        assertEquals(ANNOTATION_SIGNATURE_ONLY, manager.computeTargets(sdkExtensionApi))
    }

    @Test
    fun `Test configured annotation targets`() {
        val manager =
            DefaultAnnotationManager(
                DefaultAnnotationManager.Config(
                    annotationClassSettings =
                        AnnotationClassSettings.of(
                            mapOf(
                                "test.pkg.CustomExclude" to
                                    AnnotationClassProperties(targets = NO_ANNOTATION_TARGETS),
                                "test.pkg.CustomStubs" to
                                    AnnotationClassProperties(targets = ANNOTATION_STUBS_ONLY),
                            ),
                        ),
                )
            )

        val customExclude = createAnnotation(manager, "@test.pkg.CustomExclude")
        assertEquals(NO_ANNOTATION_TARGETS, manager.computeTargets(customExclude))

        val customStubs = createAnnotation(manager, "@test.pkg.CustomStubs")
        assertEquals(ANNOTATION_STUBS_ONLY, manager.computeTargets(customStubs))
    }

    @Test
    fun `Test configured annotation package targets`() {
        val manager =
            DefaultAnnotationManager(
                DefaultAnnotationManager.Config(
                    passThroughAnnotations = setOf("test.pkg.PassThrough"),
                    annotationClassSettings =
                        AnnotationClassSettings.build {
                            put(
                                "test.pkg.ExactSignature",
                                AnnotationClassProperties(targets = ANNOTATION_SIGNATURE_ONLY),
                            )
                            putPackagePrefix(
                                "test.pkg",
                                AnnotationClassProperties(targets = ANNOTATION_STUBS_ONLY),
                            )
                            putPackagePrefix(
                                "test.pkg.sub",
                                AnnotationClassProperties(targets = NO_ANNOTATION_TARGETS),
                            )
                            putPackagePrefix(
                                "androidx.annotation.keep",
                                AnnotationClassProperties(targets = NO_ANNOTATION_TARGETS),
                            )
                            putPackagePrefix(
                                "android.annotation",
                                AnnotationClassProperties(targets = ANNOTATION_STUBS_ONLY),
                            )
                        },
                ),
            )

        // Direct package and nested annotations match the configured prefix.
        assertEquals(
            ANNOTATION_STUBS_ONLY,
            manager.computeTargets(createAnnotation(manager, "@test.pkg.MyAnno")),
        )
        assertEquals(
            ANNOTATION_STUBS_ONLY,
            manager.computeTargets(createAnnotation(manager, "@test.pkg.Outer.Inner")),
        )

        // Longer prefix wins over shorter prefix regardless of insertion order.
        assertEquals(
            NO_ANNOTATION_TARGETS,
            manager.computeTargets(createAnnotation(manager, "@test.pkg.sub.SubAnno")),
        )

        // Prefix matching respects '.' segment boundaries and does not match an identical name.
        assertEquals(
            NO_ANNOTATION_TARGETS,
            manager.computeTargets(createAnnotation(manager, "@test.pkg2.OtherAnno")),
        )
        assertEquals(
            NO_ANNOTATION_TARGETS,
            manager.computeTargets(createAnnotation(manager, "@test.pkg")),
        )

        // Package prefix takes precedence over hardcoded androidx.annotation.* default.
        assertEquals(
            NO_ANNOTATION_TARGETS,
            manager.computeTargets(
                createAnnotation(manager, "@androidx.annotation.keep.UnconditionallyKeep")
            ),
        )
        assertEquals(
            ANNOTATION_EXTERNAL,
            manager.computeTargets(createAnnotation(manager, "@androidx.annotation.keep2.Other")),
        )

        // Pass-through, exact configured class, and built-in default entries override package.
        assertEquals(
            ANNOTATION_IN_ALL_STUBS,
            manager.computeTargets(createAnnotation(manager, "@test.pkg.PassThrough")),
        )
        assertEquals(
            ANNOTATION_SIGNATURE_ONLY,
            manager.computeTargets(createAnnotation(manager, "@test.pkg.ExactSignature")),
        )
        assertEquals(
            ANNOTATION_SIGNATURE_ONLY,
            manager.computeTargets(
                createAnnotation(manager, "@android.annotation.SdkExtensionApi")
            ),
        )
    }
}
