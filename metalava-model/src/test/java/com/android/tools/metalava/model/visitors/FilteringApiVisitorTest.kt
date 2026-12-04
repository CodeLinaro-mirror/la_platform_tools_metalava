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

package com.android.tools.metalava.model.visitors

import com.android.tools.metalava.model.AnnotationItem
import com.android.tools.metalava.model.ClassItem
import com.android.tools.metalava.model.ClassKind
import com.android.tools.metalava.model.ClassOrigin
import com.android.tools.metalava.model.Codebase
import com.android.tools.metalava.model.ConstructorItem
import com.android.tools.metalava.model.DelegatedVisitor
import com.android.tools.metalava.model.FilterPredicate
import com.android.tools.metalava.model.Item
import com.android.tools.metalava.model.ItemDocumentation
import com.android.tools.metalava.model.SelectableItem
import com.android.tools.metalava.model.SourceLanguage
import com.android.tools.metalava.model.TypeParameterList
import com.android.tools.metalava.model.VisibilityLevel
import com.android.tools.metalava.model.api.SelectedApi
import com.android.tools.metalava.model.createImmutableModifiers
import com.android.tools.metalava.model.item.DefaultCodebase
import com.android.tools.metalava.model.item.DefaultCodebaseAssembler
import com.android.tools.metalava.model.item.DefaultItemFactory
import com.android.tools.metalava.model.item.PackageInfo
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import org.junit.Test

/** Unit tests for [FilteringApiVisitor]. */
class FilteringApiVisitorTest {

    @Test
    fun `FilteringConstructorItem type delegates to filtered returnType`() {
        val assembler =
            object : DefaultCodebaseAssembler() {
                override val codebase: DefaultCodebase =
                    DefaultCodebase(
                        location = File("test"),
                        description = "Test codebase",
                        preFiltered = false,
                        config = Codebase.Config.NOOP,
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
        val itemFactory = assembler.itemFactory
        val pkg = codebase.findOrCreatePackage("test.pkg")

        fun createClass(qualifiedName: String, classKind: ClassKind) =
            itemFactory.createClassItem(
                modifiers = createImmutableModifiers(VisibilityLevel.PUBLIC),
                classKind = classKind,
                containingClass = null,
                containingPackage = pkg,
                qualifiedName = qualifiedName,
                typeParameterList = TypeParameterList.NONE,
                origin = ClassOrigin.COMMAND_LINE,
                superClassType = null,
                interfaceTypes = emptyList(),
            )

        createClass("test.pkg.VisibleTypeAnno", ClassKind.ANNOTATION_TYPE)
        createClass("test.pkg.HiddenTypeAnno", ClassKind.ANNOTATION_TYPE)
        val fooClass = createClass("test.pkg.Foo", ClassKind.CLASS)

        val visibleAnno =
            AnnotationItem.createMarkerAnnotation(codebase, "test.pkg.VisibleTypeAnno")!!
        val hiddenAnno =
            AnnotationItem.createMarkerAnnotation(codebase, "test.pkg.HiddenTypeAnno")!!
        val annotatedReturnType =
            fooClass.type.substitute(
                fooClass.type.modifiers.substitute(annotations = listOf(visibleAnno, hiddenAnno))
            )

        val constructor =
            itemFactory.createConstructorItem(
                modifiers = createImmutableModifiers(VisibilityLevel.PUBLIC),
                documentationFactory = ItemDocumentation.NONE_FACTORY,
                name = "Foo",
                containingClass = fooClass,
                typeParameterList = TypeParameterList.NONE,
                returnType = annotatedReturnType,
                parameterItemsFactory = { emptyList() },
                throwsTypes = emptyList(),
                implicitConstructor = false,
            )
        fooClass.addConstructor(constructor)

        assertEquals(
            listOf("test.pkg.VisibleTypeAnno", "test.pkg.HiddenTypeAnno"),
            constructor.type.modifiers.annotations.map { it.qualifiedName },
        )

        var visitedConstructor: ConstructorItem? = null
        var visitedClassConstructor: ConstructorItem? = null
        val visitor =
            FilteringApiVisitor(
                delegate =
                    object : DelegatedVisitor {
                        override fun visitClass(cls: ClassItem) {
                            if (cls.qualifiedName == "test.pkg.Foo") {
                                visitedClassConstructor = cls.constructors.single()
                            }
                        }

                        override fun visitConstructor(constructor: ConstructorItem) {
                            visitedConstructor = constructor
                        }
                    },
                apiFilters =
                    ApiFilters(
                        reference =
                            object : FilterPredicate() {
                                override fun test(item: SelectableItem): Boolean =
                                    item !is ClassItem ||
                                        item.qualifiedName != "test.pkg.HiddenTypeAnno"
                            },
                        emit =
                            object : FilterPredicate() {
                                override fun test(item: SelectableItem): Boolean = true
                            },
                    ),
            )

        visitor.visitClass(fooClass)
        visitor.visitConstructor(constructor)
        visitor.afterVisitClass(fooClass)

        val expectedAnnotations = listOf("test.pkg.VisibleTypeAnno")
        for (filtered in listOf(visitedConstructor, visitedClassConstructor)) {
            val ctor = assertNotNull(filtered)
            assertEquals(
                expectedAnnotations,
                ctor.returnType.modifiers.annotations.map { it.qualifiedName },
            )
            assertEquals(
                expectedAnnotations,
                ctor.type.modifiers.annotations.map { it.qualifiedName },
            )
            assertEquals(
                expectedAnnotations,
                (ctor as Item).type!!.modifiers.annotations.map { it.qualifiedName },
            )
        }
    }
}
