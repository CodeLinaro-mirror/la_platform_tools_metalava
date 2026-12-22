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

package com.android.tools.metalava.model.testsuite.annotationitem.binding

import com.android.tools.metalava.api.model.ApiAnnotation
import com.android.tools.metalava.api.model.ApiClass
import com.android.tools.metalava.api.model.ApiClassType
import com.android.tools.metalava.api.model.ApiField
import com.android.tools.metalava.api.model.ApiFieldReferenceValue
import com.android.tools.metalava.api.model.ApiItem
import com.android.tools.metalava.api.model.ApiType
import com.android.tools.metalava.api.model.ApiTypeAlias
import com.android.tools.metalava.api.model.binding.ApiBindingConstructor
import com.android.tools.metalava.model.AnnotationItem
import com.android.tools.metalava.model.Item
import com.android.tools.metalava.model.annotation.binding.bindTo
import com.android.tools.metalava.model.provider.InputFormat
import com.android.tools.metalava.model.testing.SupportedInputFormats
import com.android.tools.metalava.model.testsuite.BaseModelTest
import com.android.tools.metalava.testing.java
import com.android.tools.metalava.testing.kotlin
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import org.junit.Test

class CommonAnnotationBindingTest : BaseModelTest() {
    data class CheckBindContext(
        val annotation: AnnotationItem,
        val item: Item,
    )

    @Suppress("SameParameterValue")
    private fun checkBind(annotation: String, checker: CheckBindContext.() -> Unit) {
        runCodebaseTest(
            java(
                """
                    package test.pkg;
                    $annotation
                    public class Test {}
                """
            ),
        ) {
            val testClass = codebase.assertClass("test.pkg.Test")
            val annotation = testClass.modifiers.annotations.single()
            CheckBindContext(
                    annotation = annotation,
                    item = testClass,
                )
                .checker()
        }
    }

    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test empty bind`() {
        class Empty
        checkBind("@Anno") { annotation.bindTo<Empty>(item) }
    }

    class ApiProxy(
        val target: ApiItem,
        val cls: ApiClass?,
        val type: ApiType?,
        val classType: ApiClassType?,
        val nested: ApiAnnotation?,
        val ref: ApiFieldReferenceValue?,
        val refs: List<ApiFieldReferenceValue>,
        val viaApiCtor: Boolean,
    ) {
        @ApiBindingConstructor
        constructor(
            target: ApiItem,
            cls: ApiClass?,
            type: ApiType?,
            classType: ApiClassType?,
            nested: ApiAnnotation?,
            ref: ApiFieldReferenceValue?,
            refs: List<ApiFieldReferenceValue>,
        ) : this(target, cls, type, classType, nested, ref, refs, viaApiCtor = true)
    }

    data class FieldTargetProxy(val target: ApiField)

    data class NullableTargetProxy(val item: ApiItem?, val field: ApiField?)

    data class NestedRequiredProxy(val count: Int)

    data class OuterRequiredProxy(val nested: NestedRequiredProxy)

    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test binding public Api interfaces and ApiBindingConstructor`() {
        runCodebaseTest(
            inputSet(
                java(
                    """
                        package test.pkg;
                        public @interface Inner {
                            String label();
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public @interface Outer {
                            Class<?> cls();
                            Class<?> type();
                            Class<?> classType();
                            Inner nested();
                            int ref();
                            int[] refs();
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        @Outer(
                            cls = String.class,
                            type = int.class,
                            classType = String.class,
                            nested = @Inner(label = "ok"),
                            ref = Test.CONST,
                            refs = {Test.CONST}
                        )
                        public class Test {
                            public static final int CONST = 1;
                        }
                    """
                ),
            ),
        ) {
            val testClass = codebase.assertClass("test.pkg.Test")
            val annotation = testClass.modifiers.annotations.single()
            val bound = assertNotNull(annotation.bindTo<ApiProxy>(testClass))
            assertSame(testClass, bound.target)
            assertEquals("java.lang.String", bound.cls?.qualifiedName)
            assertNotNull(bound.type)
            assertEquals("java.lang.String", bound.classType?.qualifiedName)
            assertEquals("test.pkg.Inner", bound.nested?.qualifiedName)
            assertEquals("CONST", bound.ref?.fieldName)
            assertEquals(listOf("CONST"), bound.refs.map { it.fieldName })
            assertEquals(true, bound.viaApiCtor)
        }
    }

    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test errorReporter captures target mismatch and nested missing attribute`() {
        runCodebaseTest(
            inputSet(
                java(
                    """
                        package test.pkg;
                        public @interface Inner {}
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public @interface Outer {
                            Inner nested();
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        @Outer(nested = @Inner)
                        public class Test {}
                    """
                ),
            ),
        ) {
            val testClass = codebase.assertClass("test.pkg.Test")
            val annotation = testClass.modifiers.annotations.single()

            val targetErrors = mutableListOf<String>()
            val mismatched = annotation.bindTo<FieldTargetProxy>(testClass) { targetErrors.add(it) }
            assertNull(mismatched)
            assertEquals(
                listOf(
                    "Target class test.pkg.Test cannot be bound to " +
                        "com.android.tools.metalava.api.model.ApiField for parameter 'target'"
                ),
                targetErrors,
            )

            val nestedErrors = mutableListOf<String>()
            annotation.bindTo<OuterRequiredProxy>(testClass) { nestedErrors.add(it) }
            assertEquals(
                listOf("Required attribute 'count' is missing on @test.pkg.Inner"),
                nestedErrors,
            )
        }
    }

    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test nullable target-item parameters bind when matching and null when narrower`() {
        runCodebaseTest(
            inputSet(
                java(
                    """
                        package test.pkg;
                        public @interface Tag {}
                    """
                ),
                java(
                    """
                        package test.pkg;
                        @Tag
                        public class Test {
                            @Tag
                            public static final int VALUE = 1;
                        }
                    """
                ),
            ),
        ) {
            val testClass = codebase.assertClass("test.pkg.Test")
            val classAnno = testClass.modifiers.annotations.single()
            val classErrors = mutableListOf<String>()
            val onClass =
                assertNotNull(
                    classAnno.bindTo<NullableTargetProxy>(testClass) { classErrors.add(it) }
                )
            assertSame(testClass, onClass.item)
            assertNull(onClass.field)
            assertEquals(emptyList(), classErrors)

            val field = testClass.assertField("VALUE")
            val fieldAnno = field.modifiers.annotations.single()
            val fieldErrors = mutableListOf<String>()
            val onField =
                assertNotNull(fieldAnno.bindTo<NullableTargetProxy>(field) { fieldErrors.add(it) })
            assertSame(field, onField.item)
            assertSame(field, onField.field)
            assertEquals(emptyList(), fieldErrors)
        }
    }

    data class ListOfApiItemProxy(val items: List<ApiItem>)

    data class ListOfApiFieldProxy(val fields: List<ApiField>)

    data class ListOfItemProxy(val items: List<Item>)

    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test List of target-item type is rejected`() {
        runCodebaseTest(
            inputSet(
                java(
                    """
                        package test.pkg;
                        public @interface Tag {
                            String[] items() default {};
                            String[] fields() default {};
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        @Tag
                        public class Test {}
                    """
                ),
            ),
        ) {
            val testClass = codebase.assertClass("test.pkg.Test")
            val annotation = testClass.modifiers.annotations.single()

            for (proxyClass in
                listOf(
                    ListOfApiItemProxy::class,
                    ListOfApiFieldProxy::class,
                    ListOfItemProxy::class,
                )) {
                val error =
                    assertFailsWith<IllegalStateException> {
                        annotation.bindTo(proxyClass, testClass)
                    }
                assertTrue(
                    error.message.orEmpty().contains("unsupported element type"),
                    "Expected unsupported element type for ${proxyClass.simpleName}, got: ${error.message}",
                )
            }
        }
    }

    data class TypeAliasTargetProxy(
        val alias: ApiTypeAlias,
        val item: ApiItem,
        val field: ApiField?,
        val rawItem: Item,
    )

    data class ApiClassAttrProxy(val cls: ApiClass?)

    @SupportedInputFormats(InputFormat.SIGNATURE, InputFormat.KOTLIN)
    @Test
    fun `Test binding typealias target adapts public ApiTypeAlias and ApiItem without leaking ApiClass`() {
        runCodebaseTest(
            signature(
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Foo {
                      }
                      @test.pkg.Trigger(cls = test.pkg.MyAlias.class) public typealias MyAlias = String;
                    }
                """
            ),
            kotlin(
                """
                    package test.pkg

                    annotation class Trigger
                    class Foo

                    @Trigger
                    typealias MyAlias = String
                """
            ),
        ) {
            val aliasItem = codebase.assertClass("test.pkg.MyAlias")
            val annotation = aliasItem.modifiers.annotations.single()
            val errors = mutableListOf<String>()

            val bound =
                assertNotNull(annotation.bindTo<TypeAliasTargetProxy>(aliasItem) { errors.add(it) })
            assertEquals(emptyList(), errors)
            assertEquals("test.pkg.MyAlias", bound.alias.qualifiedName)
            assertTrue(bound.item is ApiTypeAlias)
            assertTrue(bound.item !is ApiClass)
            assertNull(bound.field)
            assertSame(aliasItem, bound.rawItem)

            if (inputFormat == InputFormat.SIGNATURE) {
                val attrErrors = mutableListOf<String>()
                val attrBound =
                    annotation.bindTo<ApiClassAttrProxy>(aliasItem) { attrErrors.add(it) }
                assertNull(attrBound)
                assertTrue(
                    attrErrors.single().contains("Attribute 'cls' is invalid"),
                    "Unexpected errors: $attrErrors",
                )
            }
        }
    }
}
