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

package com.android.tools.metalava.model.text

import com.android.tools.metalava.model.AnnotationUse
import com.android.tools.metalava.model.ClassKind
import com.android.tools.metalava.model.annotation.AnnotationDefaults
import com.android.tools.metalava.model.value.AnnotationValue
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import org.junit.Test

/** Tests for [StubKind.ANNOTATION_TYPE] stub fabrication in text codebases. */
class StubKindAnnotationTypeTest : BaseTextCodebaseTest() {

    @Test
    fun `unresolved declaration annotation fabricates ANNOTATION_TYPE stub`() {
        runSignatureTest(
            signature(
                """
                    // Signature format: 2.0
                    package test.pkg {
                      @other.pkg.UnresolvedAnno("value") public class Foo {
                      }
                    }
                """
            )
        ) {
            val foo = codebase.assertClass("test.pkg.Foo")
            val anno = assertNotNull(foo.modifiers.findAnnotation("other.pkg.UnresolvedAnno"))

            val resolved = assertNotNull(anno.resolve())
            assertEquals(ClassKind.ANNOTATION_TYPE, resolved.classKind)
            assertEquals(
                listOf("java.lang.annotation.Annotation"),
                resolved.interfaceTypes().map { it.qualifiedName },
            )
            // Resolving java.lang.annotation.Annotation produces an INTERFACE stub.
            val javaAnnotation =
                assertNotNull(
                    codebase.resolveClass(resolved.interfaceTypes().single().qualifiedName)
                )
            assertEquals(ClassKind.INTERFACE, javaAnnotation.classKind)

            // Accessing annotationClass, defaults, and annotationUse does not throw.
            assertEquals(AnnotationDefaults.EMPTY, anno.annotationClass?.defaults)
            assertEquals(AnnotationUse.DECLARATION_ONLY, anno.annotationUse)
        }
    }

    @Test
    fun `unresolved nested annotation fabricates ANNOTATION_TYPE stub`() {
        runSignatureTest(
            signature(
                """
                    // Signature format: 2.0
                    package test.pkg {
                      @other.pkg.Outer(@other.pkg.Inner("x")) public class Foo {
                      }
                    }
                """
            )
        ) {
            val foo = codebase.assertClass("test.pkg.Foo")
            val outer = assertNotNull(foo.modifiers.findAnnotation("other.pkg.Outer"))
            val innerValue = outer.findAttribute("value")?.value as AnnotationValue
            val inner = innerValue.annotationItem

            assertEquals(ClassKind.ANNOTATION_TYPE, assertNotNull(outer.resolve()).classKind)
            assertEquals(ClassKind.ANNOTATION_TYPE, assertNotNull(inner.resolve()).classKind)
        }
    }

    @Test
    fun `unresolved type-use annotation fabricates ANNOTATION_TYPE stub`() {
        runSignatureTest(
            signature(
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Foo {
                        method public @other.pkg.TypeAnno String value();
                      }
                    }
                """
            )
        ) {
            val method =
                codebase.assertClass("test.pkg.Foo").methods().single { it.name() == "value" }
            val typeAnno =
                assertNotNull(
                    method.returnType().modifiers.annotations.firstOrNull {
                        it.qualifiedName == "other.pkg.TypeAnno"
                    }
                )
            assertEquals(ClassKind.ANNOTATION_TYPE, assertNotNull(typeAnno.resolve()).classKind)
        }
    }

    @Test
    fun `annotation type also referenced in implements combines INTERFACE and ANNOTATION_TYPE`() {
        runSignatureTest(
            signature(
                """
                    // Signature format: 2.0
                    package test.pkg {
                      @other.pkg.FirstAnno public class AnnotatedFirst {
                      }
                      public class ProxyFirst implements other.pkg.FirstAnno {
                      }
                      public class ProxySecond implements other.pkg.SecondAnno {
                      }
                      @other.pkg.SecondAnno public class AnnotatedSecond {
                      }
                    }
                """
            )
        ) {
            val first = assertNotNull(codebase.resolveClass("other.pkg.FirstAnno"))
            assertEquals(ClassKind.ANNOTATION_TYPE, first.classKind)

            val second = assertNotNull(codebase.resolveClass("other.pkg.SecondAnno"))
            assertEquals(ClassKind.ANNOTATION_TYPE, second.classKind)
        }
    }

    @Test
    fun `annotation type referenced in throws fails with mismatching stub kinds`() {
        val error =
            assertFailsWith<IllegalStateException> {
                runSignatureTest(
                    signature(
                        """
                            // Signature format: 2.0
                            package test.pkg {
                              @other.pkg.Conflicting public class Foo {
                                method public void bar() throws other.pkg.Conflicting;
                              }
                            }
                        """
                    )
                ) {}
            }
        assertTrue(
            error.message.orEmpty().contains("Mismatching required stub kinds"),
            "Unexpected error message: ${error.message}",
        )
    }

    @Test
    fun `declared annotation class is used instead of stub`() {
        runSignatureTest(
            signature(
                """
                    // Signature format: 2.0
                    package test.pkg {
                      @test.pkg.DeclaredAnno public class Foo {
                      }
                      public @interface DeclaredAnno {
                        method public abstract int count() default 3;
                      }
                    }
                """
            )
        ) {
            val foo = codebase.assertClass("test.pkg.Foo")
            val anno = assertNotNull(foo.modifiers.findAnnotation("test.pkg.DeclaredAnno"))
            val resolved = assertNotNull(anno.resolve())
            assertEquals(ClassKind.ANNOTATION_TYPE, resolved.classKind)
            assertEquals(1, resolved.methods().size)
        }
    }
}
