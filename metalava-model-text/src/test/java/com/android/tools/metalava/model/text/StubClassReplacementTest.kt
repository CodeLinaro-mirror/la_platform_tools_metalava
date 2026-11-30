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

import com.android.tools.metalava.model.ClassKind
import com.android.tools.metalava.model.Codebase
import com.android.tools.metalava.model.TypeNullability
import com.android.tools.metalava.model.annotation.DefaultAnnotationManager
import com.android.tools.metalava.model.api.flags.ApiFlag
import com.android.tools.metalava.model.api.flags.ApiFlagAction
import com.android.tools.metalava.model.api.flags.ApiFlags
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import org.junit.Test

/**
 * Tests for replacing placeholder stub classes fabricated by [StubClassBuilder] when real class or
 * typealias definitions are parsed later.
 */
class StubClassReplacementTest : BaseTextCodebaseTest() {

    /**
     * Parses [files] with `test.pkg.flags.finalized_flag` configured as [ApiFlagAction.FINALIZE].
     */
    private fun parseWithFinalizedFlag(vararg files: SignatureFile): Codebase {
        val apiFlags =
            ApiFlags(
                listOf(
                    ApiFlag(
                        "test.pkg.flags.finalized_flag",
                        ApiFlagAction.FINALIZE,
                    ),
                )
            )
        return ApiFile.parseApi(
            files.toList(),
            codebaseConfig =
                Codebase.Config(
                    annotationManager =
                        DefaultAnnotationManager(
                            DefaultAnnotationManager.Config(apiFlags = apiFlags)
                        ),
                    apiFlags = apiFlags,
                ),
        )
    }

    @Test
    fun `Test final and sealed outer classes defined after nested classes`() {
        runSignatureTest(
            signature(
                "first.txt",
                """
                    // Signature format: 5.0
                    package test.pkg {
                        public static class FinalOuter.Nested {
                        }
                        public static class SealedOuter.Nested {
                        }
                    }
                """,
            ),
            signature(
                "second.txt",
                """
                    // Signature format: 5.0
                    package test.pkg {
                        public final class FinalOuter {
                        }
                        public sealed class SealedOuter permits test.pkg.Sub {
                        }
                        public final class Sub extends test.pkg.SealedOuter {
                        }
                    }
                """,
            ),
        ) {
            val finalOuter = codebase.assertClass("test.pkg.FinalOuter", expectedEmit = true)
            assertTrue(finalOuter.modifiers.isFinal())
            val finalNested = codebase.assertClass("test.pkg.FinalOuter.Nested")
            assertSame(finalOuter, finalNested.containingClass())
            assertEquals(listOf(finalNested), finalOuter.nestedClasses())

            val sealedOuter = codebase.assertClass("test.pkg.SealedOuter", expectedEmit = true)
            assertTrue(sealedOuter.modifiers.isSealed())
            assertEquals(listOf("test.pkg.Sub"), sealedOuter.permitTypes.map { it.toTypeString() })
            val sealedNested = codebase.assertClass("test.pkg.SealedOuter.Nested")
            assertSame(sealedOuter, sealedNested.containingClass())
            assertEquals(listOf(sealedNested), sealedOuter.nestedClasses())
        }
    }

    @Test
    fun `Test interface and annotation outer classes defined after nested classes`() {
        runSignatureTest(
            signature(
                "first.txt",
                """
                    // Signature format: 2.0
                    package test.pkg {
                        public static class InterfaceOuter.Nested {
                        }
                        public static class AnnoOuter.Nested {
                        }
                    }
                """,
            ),
            signature(
                "second.txt",
                """
                    // Signature format: 2.0
                    package test.pkg {
                        public interface InterfaceOuter {
                            method public void foo();
                        }
                        public @interface AnnoOuter {
                            method public String value();
                        }
                    }
                """,
            ),
        ) {
            val interfaceOuter =
                codebase.assertClass("test.pkg.InterfaceOuter", expectedEmit = true)
            assertEquals(ClassKind.INTERFACE, interfaceOuter.classKind)
            assertNull(interfaceOuter.superClassType())
            assertTrue(interfaceOuter.assertMethod("foo", emptyList()).modifiers.isAbstract())

            val annoOuter = codebase.assertClass("test.pkg.AnnoOuter", expectedEmit = true)
            assertEquals(ClassKind.ANNOTATION_TYPE, annoOuter.classKind)
            assertEquals(
                TypeNullability.NONNULL,
                annoOuter.assertMethod("value", emptyList()).returnType().modifiers.nullability,
            )
        }
    }

    @Test
    fun `Test enum outer class defined after nested class`() {
        runSignatureTest(
            signature(
                "first.txt",
                """
                    // Signature format: 2.0
                    package test.pkg {
                        public static class EnumOuter.Nested {
                        }
                    }
                """,
            ),
            signature(
                "second.txt",
                """
                    // Signature format: 2.0
                    package test.pkg {
                        public enum EnumOuter {
                            method public static test.pkg.EnumOuter valueOf(String);
                            method public static final test.pkg.EnumOuter[] values();
                            enum_constant public static final test.pkg.EnumOuter A;
                        }
                    }
                """,
            ),
        ) {
            val enumOuter = codebase.assertClass("test.pkg.EnumOuter", expectedEmit = true)
            assertEquals(ClassKind.ENUM, enumOuter.classKind)
            assertEquals(
                "java.lang.Enum<test.pkg.EnumOuter>",
                enumOuter.superClassType()?.toTypeString(),
            )
            assertEquals(emptyList(), enumOuter.methods())
            assertEquals(listOf("A"), enumOuter.fields().map { it.name() })
        }
    }

    @Test
    fun `Test record outer class defined after nested class`() {
        runSignatureTest(
            signature(
                "first.txt",
                """
                    // Signature format: 6.0
                    // - style=java
                    package test.pkg {
                        public static class RecordOuter.Nested {
                        }
                    }
                """,
            ),
            signature(
                "second.txt",
                """
                    // Signature format: 6.0
                    // - style=java
                    package test.pkg {
                        public record RecordOuter {
                            record_component #0 x: int;
                            ctor public RecordOuter(int);
                            method public int x();
                        }
                    }
                """,
            ),
        ) {
            val recordOuter = codebase.assertClass("test.pkg.RecordOuter", expectedEmit = true)
            assertEquals(ClassKind.RECORD, recordOuter.classKind)
            assertEquals(
                listOf("x: int"),
                recordOuter.recordComponents.map { "${it.name}: ${it.type().toTypeString()}" },
            )
        }
    }

    @Test
    fun `Test ForRemoval outer class defined after nested class`() {
        val codebase =
            parseWithFinalizedFlag(
                SignatureFile.fromText(
                    "first.txt",
                    """
                        // Signature format: 2.0
                        package test.pkg {
                            @ForRemoval @FlaggedApi("test.pkg.flags.finalized_flag") public static class Outer.Nested {
                                ctor public Outer.Nested();
                            }
                        }
                    """
                        .trimIndent(),
                ),
                SignatureFile.fromText(
                    "second.txt",
                    """
                        // Signature format: 2.0
                        package test.pkg {
                            @ForRemoval @FlaggedApi("test.pkg.flags.finalized_flag") public class Outer {
                                ctor public Outer();
                            }
                        }
                    """
                        .trimIndent(),
                ),
            )

        val outer = codebase.assertClass("test.pkg.Outer", expectedEmit = true)
        outer.assertItemApiVariants("ApiVariantSet[main(R)]")
        outer.assertConstructor(emptyList()).assertItemApiVariants("ApiVariantSet[main(R)]")
        assertEquals("java.lang.Object", outer.superClassType()?.toTypeString())
        assertEquals("second.txt", outer.fileLocation.path?.fileName?.toString())
        assertEquals(3, outer.fileLocation.line)
        assertTrue(outer.selectedApi.hasRemovedAnnotation())

        val nested = codebase.assertClass("test.pkg.Outer.Nested", expectedEmit = true)
        nested.assertItemApiVariants("ApiVariantSet[main(R)]")
        assertSame(outer, nested.containingClass())
    }

    @Test
    fun `Test incompatible re-declaration after stub replacement still throws exception`() {
        val exception =
            assertFailsWith<ApiParseException> {
                runSignatureTest(
                    signature(
                        "first.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                                public static class Outer.Nested {
                                }
                            }
                        """,
                    ),
                    signature(
                        "second.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                                public final class Outer {
                                }
                            }
                        """,
                    ),
                    signature(
                        "third.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                                public abstract class Outer {
                                }
                            }
                        """,
                    ),
                ) {}
            }

        assertContains(
            exception.message.orEmpty(),
            Regex(""".*\Q/third.txt:3: Incompatible class test.pkg.Outer definitions\E"""),
        )
    }

    @Test
    fun `Test eager annotation resolution before annotation class definition in same file`() {
        val codebase =
            parseWithFinalizedFlag(
                SignatureFile.fromText(
                    "api.txt",
                    """
                        // Signature format: 2.0
                        package a.pkg {
                            @ForRemoval @FlaggedApi("test.pkg.flags.finalized_flag") public class Foo {
                                ctor public Foo();
                            }
                        }
                        package android.annotation {
                            public @interface FlaggedApi {
                                method public abstract String value();
                            }
                        }
                    """
                        .trimIndent(),
                ),
            )

        val foo = codebase.assertClass("a.pkg.Foo", expectedEmit = true)
        foo.assertItemApiVariants("ApiVariantSet[main(R)]")

        val flaggedApi = codebase.assertClass("android.annotation.FlaggedApi", expectedEmit = true)
        assertEquals(ClassKind.ANNOTATION_TYPE, flaggedApi.classKind)
        flaggedApi.assertItemApiVariants("ApiVariantSet[main(C)]")
        assertSame(
            flaggedApi,
            foo.modifiers.findAnnotation("android.annotation.FlaggedApi")?.resolve(),
        )
    }
}
