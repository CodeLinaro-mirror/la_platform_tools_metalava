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
import com.android.tools.metalava.model.ClassOrigin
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
    fun `Test deprecated outer class defined after nested class`() {
        runSignatureTest(
            signature(
                "first.txt",
                """
                    // Signature format: 2.0
                    package test.pkg {
                        public class Before {
                        }
                        @Deprecated public static interface Outer.Nested {
                            method @Deprecated public void onEvent();
                        }
                        public class Other {
                        }
                    }
                """,
            ),
            signature(
                "second.txt",
                """
                    // Signature format: 2.0
                    package test.pkg {
                        @Deprecated public class Outer {
                            method @Deprecated public void doSomething();
                        }
                    }
                """,
            ),
        ) {
            val outer = codebase.assertClass("test.pkg.Outer", expectedEmit = true)
            assertEquals(ClassOrigin.COMMAND_LINE, outer.origin)
            assertTrue(outer.modifiers.isDeprecated())
            assertEquals("java.lang.Object", outer.superClassType()?.toTypeString())
            assertEquals("second.txt", outer.fileLocation.path?.fileName?.toString())
            assertEquals(3, outer.fileLocation.line)
            assertEquals(listOf("doSomething"), outer.methods().map { it.name() })

            val before = codebase.assertClass("test.pkg.Before", expectedEmit = true)
            val nested = codebase.assertClass("test.pkg.Outer.Nested", expectedEmit = true)
            val other = codebase.assertClass("test.pkg.Other", expectedEmit = true)
            assertSame(outer, nested.containingClass())
            assertEquals(listOf(nested), outer.nestedClasses())
            assertEquals(listOf(before, outer, other), outer.containingPackage().topLevelClasses())
        }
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
    fun `Test generic outer class defined after nested class`() {
        runSignatureTest(
            signature(
                "first.txt",
                """
                    // Signature format: 2.0
                    package test.pkg {
                        public class GenericOuter.Inner {
                            ctor public GenericOuter.Inner();
                        }
                        public static class GenericOuter.Nested {
                            ctor public GenericOuter.Nested();
                        }
                    }
                """,
            ),
            signature(
                "second.txt",
                """
                    // Signature format: 2.0
                    package test.pkg {
                        public class GenericOuter<T> {
                            method public T get();
                        }
                    }
                """,
            ),
        ) {
            val outer = codebase.assertClass("test.pkg.GenericOuter", expectedEmit = true)
            assertEquals(listOf("T"), outer.typeParameterList.map { it.name() })
            outer.assertMethod("get", emptyList()).returnType().assertVariableTypeItem {
                assertSame(outer.typeParameterList.single(), asTypeParameter)
            }

            val inner = codebase.assertClass("test.pkg.GenericOuter.Inner")
            assertSame(outer, inner.containingClass())
            assertEquals("test.pkg.GenericOuter<T>.Inner", inner.type().toTypeString())
            assertEquals(
                "test.pkg.GenericOuter<T>.Inner",
                inner.assertConstructor(emptyList()).returnType().toTypeString(),
            )

            val nested = codebase.assertClass("test.pkg.GenericOuter.Nested")
            assertSame(outer, nested.containingClass())
            assertEquals("test.pkg.GenericOuter", nested.type().outerClassType?.qualifiedName)
            assertEquals(emptyList(), nested.type().outerClassType?.arguments)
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
    fun `Test multi-level nested classes with enclosing classes defined in later files`() {
        val files =
            listOf(
                SignatureFile.fromText(
                    "first.txt",
                    """
                        // Signature format: 2.0
                        package test.pkg {
                            public static class Outer.BeforeNested {
                            }
                            public static class Outer.Middle.Inner {
                                ctor public Outer.Middle.Inner();
                            }
                            public static class Outer.OtherNested {
                            }
                        }
                    """
                        .trimIndent(),
                ),
                SignatureFile.fromText(
                    "outer.txt",
                    """
                        // Signature format: 2.0
                        package test.pkg {
                            @Deprecated public class Outer {
                                method @Deprecated public void outerMethod();
                            }
                        }
                    """
                        .trimIndent(),
                ),
                SignatureFile.fromText(
                    "middle.txt",
                    """
                        // Signature format: 2.0
                        package test.pkg {
                            @Deprecated public static class Outer.Middle {
                                method @Deprecated public void middleMethod();
                            }
                        }
                    """
                        .trimIndent(),
                ),
            )

        fun verifyHierarchy(orderedFiles: List<SignatureFile>) {
            val codebase = ApiFile.parseApi(orderedFiles)
            val pkg = codebase.assertPackage("test.pkg")
            val outer = codebase.assertClass("test.pkg.Outer", expectedEmit = true)
            val middle = codebase.assertClass("test.pkg.Outer.Middle", expectedEmit = true)
            val inner = codebase.assertClass("test.pkg.Outer.Middle.Inner", expectedEmit = true)
            val beforeNested =
                codebase.assertClass("test.pkg.Outer.BeforeNested", expectedEmit = true)
            val otherNested =
                codebase.assertClass("test.pkg.Outer.OtherNested", expectedEmit = true)

            assertTrue(outer.modifiers.isDeprecated())
            assertTrue(middle.modifiers.isDeprecated())
            assertEquals(listOf("outerMethod"), outer.methods().map { it.name() })
            assertEquals(listOf("middleMethod"), middle.methods().map { it.name() })

            assertEquals(listOf(outer), pkg.topLevelClasses())
            assertEquals(listOf(beforeNested, middle, otherNested), outer.nestedClasses())
            assertEquals(listOf(inner), middle.nestedClasses())
            assertSame(outer, beforeNested.containingClass())
            assertSame(outer, middle.containingClass())
            assertSame(outer, otherNested.containingClass())
            assertSame(middle, inner.containingClass())
            assertEquals("Outer", outer.fullName())
            assertEquals("Outer.Middle", middle.fullName())
            assertEquals("Outer.Middle.Inner", inner.fullName())
        }

        verifyHierarchy(files)
        verifyHierarchy(listOf(files[0], files[2], files[1]))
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

    @Test
    fun `Test CLASS_PATH nested class followed by COMMAND_LINE outer class`() {
        val codebase =
            ApiFile.parseApi(
                listOf(
                    SignatureFile.fromText(
                        "classpath.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                                public static class Outer.ClassPathNested {
                                }
                            }
                        """
                            .trimIndent(),
                        classOrigin = ClassOrigin.CLASS_PATH,
                    ),
                    SignatureFile.fromText(
                        "source.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                                @Deprecated public class Outer {
                                }
                            }
                        """
                            .trimIndent(),
                        classOrigin = ClassOrigin.COMMAND_LINE,
                    ),
                )
            )

        val outer = codebase.assertClass("test.pkg.Outer", expectedEmit = true)
        assertEquals(ClassOrigin.COMMAND_LINE, outer.origin)
        assertTrue(outer.modifiers.isDeprecated())
        assertEquals(emptyList(), outer.nestedClasses())
        assertEquals(listOf(outer), outer.containingPackage().allClasses().toList())

        val nested = codebase.assertClass("test.pkg.Outer.ClassPathNested", expectedEmit = false)
        assertEquals(ClassOrigin.CLASS_PATH, nested.origin)
        assertSame(outer, nested.containingClass())
    }

    @Test
    fun `Test 3-level CLASS_PATH nested classes followed by COMMAND_LINE outer and middle classes`() {
        val files =
            listOf(
                SignatureFile.fromText(
                    "classpath.txt",
                    """
                        // Signature format: 2.0
                        package test.pkg {
                            public static class Outer.Middle.ClassPathInner {
                            }
                        }
                    """
                        .trimIndent(),
                    classOrigin = ClassOrigin.CLASS_PATH,
                ),
                SignatureFile.fromText(
                    "outer.txt",
                    """
                        // Signature format: 2.0
                        package test.pkg {
                            @Deprecated public class Outer {
                            }
                        }
                    """
                        .trimIndent(),
                    classOrigin = ClassOrigin.COMMAND_LINE,
                ),
                SignatureFile.fromText(
                    "middle.txt",
                    """
                        // Signature format: 2.0
                        package test.pkg {
                            @Deprecated public static class Outer.Middle {
                            }
                        }
                    """
                        .trimIndent(),
                    classOrigin = ClassOrigin.COMMAND_LINE,
                ),
            )

        fun verifyHierarchy(orderedFiles: List<SignatureFile>) {
            val codebase = ApiFile.parseApi(orderedFiles)
            val outer = codebase.assertClass("test.pkg.Outer", expectedEmit = true)
            val middle = codebase.assertClass("test.pkg.Outer.Middle", expectedEmit = true)
            val inner =
                codebase.assertClass("test.pkg.Outer.Middle.ClassPathInner", expectedEmit = false)

            assertEquals(ClassOrigin.COMMAND_LINE, outer.origin)
            assertEquals(ClassOrigin.COMMAND_LINE, middle.origin)
            assertEquals(ClassOrigin.CLASS_PATH, inner.origin)
            assertTrue(outer.modifiers.isDeprecated())
            assertTrue(middle.modifiers.isDeprecated())
            assertEquals(listOf(middle), outer.nestedClasses())
            assertEquals(emptyList(), middle.nestedClasses())
            assertEquals(listOf(outer, middle), outer.containingPackage().allClasses().toList())
            assertSame(outer, middle.containingClass())
            assertSame(middle, inner.containingClass())
        }

        verifyHierarchy(files)
        verifyHierarchy(listOf(files[0], files[2], files[1]))
    }

    @Test
    fun `Test CLASS_PATH nested class followed by COMMAND_LINE sibling and outer class`() {
        val codebase =
            ApiFile.parseApi(
                listOf(
                    SignatureFile.fromText(
                        "classpath.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                                public static class Outer.ClassPathNested {
                                }
                            }
                        """
                            .trimIndent(),
                        classOrigin = ClassOrigin.CLASS_PATH,
                    ),
                    SignatureFile.fromText(
                        "source.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                                public static class Outer.CmdNested {
                                }
                                @Deprecated public class Outer {
                                }
                            }
                        """
                            .trimIndent(),
                        classOrigin = ClassOrigin.COMMAND_LINE,
                    ),
                )
            )

        val outer = codebase.assertClass("test.pkg.Outer", expectedEmit = true)
        val cmdNested = codebase.assertClass("test.pkg.Outer.CmdNested", expectedEmit = true)
        val classPathNested =
            codebase.assertClass("test.pkg.Outer.ClassPathNested", expectedEmit = false)

        assertEquals(ClassOrigin.COMMAND_LINE, outer.origin)
        assertTrue(outer.modifiers.isDeprecated())
        assertEquals(ClassOrigin.CLASS_PATH, classPathNested.origin)
        assertEquals(listOf(cmdNested), outer.nestedClasses())
        assertEquals(listOf(outer, cmdNested), outer.containingPackage().allClasses().toList())
        assertSame(outer, cmdNested.containingClass())
        assertSame(outer, classPathNested.containingClass())
    }

    @Test
    fun `Test CLASS_PATH nested class when CLASS_PATH outer class is promoted to COMMAND_LINE`() {
        val codebase =
            ApiFile.parseApi(
                listOf(
                    SignatureFile.fromText(
                        "classpath.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                                public class Outer {
                                }
                                public static class Outer.ClassPathNested {
                                }
                            }
                        """
                            .trimIndent(),
                        classOrigin = ClassOrigin.CLASS_PATH,
                    ),
                    SignatureFile.fromText(
                        "source.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                                public class Outer {
                                }
                            }
                        """
                            .trimIndent(),
                        classOrigin = ClassOrigin.COMMAND_LINE,
                    ),
                )
            )

        val outer = codebase.assertClass("test.pkg.Outer", expectedEmit = true)
        val classPathNested =
            codebase.assertClass("test.pkg.Outer.ClassPathNested", expectedEmit = false)

        assertEquals(ClassOrigin.COMMAND_LINE, outer.origin)
        assertEquals(ClassOrigin.CLASS_PATH, classPathNested.origin)
        assertEquals(emptyList(), outer.nestedClasses())
        assertEquals(listOf(outer), outer.containingPackage().allClasses().toList())
        assertSame(outer, classPathNested.containingClass())
    }

    @Test
    fun `Test COMMAND_LINE nested class followed by CLASS_PATH outer class`() {
        val codebase =
            ApiFile.parseApi(
                listOf(
                    SignatureFile.fromText(
                        "source.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                                public class Before {
                                }
                                public static class Outer.Nested {
                                }
                                public class Other {
                                }
                            }
                        """
                            .trimIndent(),
                        classOrigin = ClassOrigin.COMMAND_LINE,
                    ),
                    SignatureFile.fromText(
                        "classpath.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                                @Deprecated public class Outer {
                                }
                            }
                        """
                            .trimIndent(),
                        classOrigin = ClassOrigin.CLASS_PATH,
                    ),
                )
            )

        val outer = codebase.assertClass("test.pkg.Outer", expectedEmit = false)
        assertEquals(ClassOrigin.CLASS_PATH, outer.origin)
        assertTrue(outer.modifiers.isDeprecated())

        val before = codebase.assertClass("test.pkg.Before", expectedEmit = true)
        val nested = codebase.assertClass("test.pkg.Outer.Nested", expectedEmit = true)
        val other = codebase.assertClass("test.pkg.Other", expectedEmit = true)
        assertSame(outer, nested.containingClass())
        assertEquals(listOf(nested), outer.nestedClasses())
        assertEquals(listOf(before, outer, other), outer.containingPackage().topLevelClasses())
        assertEquals(
            listOf(before, outer, nested, other),
            outer.containingPackage().allClasses().toList(),
        )
    }

    @Test
    fun `Test unattached CLASS_PATH nested classes reparented when attached stub is replaced`() {
        val codebase =
            ApiFile.parseApi(
                listOf(
                    SignatureFile.fromText(
                        "source1.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                                public static class Outer.CmdNested {
                                }
                            }
                        """
                            .trimIndent(),
                        classOrigin = ClassOrigin.COMMAND_LINE,
                    ),
                    SignatureFile.fromText(
                        "classpath.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                                public static class Outer.ApiPathNested {
                                }
                                public static class Outer.ApiPathOnlyNested {
                                }
                            }
                        """
                            .trimIndent(),
                        classOrigin = ClassOrigin.CLASS_PATH,
                    ),
                    SignatureFile.fromText(
                        "source2.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                                @Deprecated public class Outer {
                                }
                                public static class Outer.ApiPathNested {
                                }
                            }
                        """
                            .trimIndent(),
                        classOrigin = ClassOrigin.COMMAND_LINE,
                    ),
                )
            )

        val pkg = codebase.assertPackage("test.pkg")
        val outer = codebase.assertClass("test.pkg.Outer", expectedEmit = true)
        val cmdNested = codebase.assertClass("test.pkg.Outer.CmdNested", expectedEmit = true)
        val apiPathNested =
            codebase.assertClass("test.pkg.Outer.ApiPathNested", expectedEmit = true)
        val apiPathOnlyNested =
            codebase.assertClass("test.pkg.Outer.ApiPathOnlyNested", expectedEmit = false)

        assertTrue(outer.modifiers.isDeprecated())
        assertEquals(ClassOrigin.COMMAND_LINE, apiPathNested.origin)
        assertEquals(ClassOrigin.CLASS_PATH, apiPathOnlyNested.origin)
        assertEquals(listOf(outer), pkg.topLevelClasses())
        assertEquals(listOf(cmdNested, apiPathNested), outer.nestedClasses())
        assertEquals(listOf(outer, cmdNested, apiPathNested), pkg.allClasses().toList())
        assertSame(outer, cmdNested.containingClass())
        assertSame(outer, apiPathNested.containingClass())
        assertSame(outer, apiPathOnlyNested.containingClass())
    }

    @Test
    fun `Test nested CLASS_PATH stub replaced under attached top-level class does not leak inner class`() {
        val codebase =
            ApiFile.parseApi(
                listOf(
                    SignatureFile.fromText(
                        "source1.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                                public class Outer {
                                }
                            }
                        """
                            .trimIndent(),
                        classOrigin = ClassOrigin.COMMAND_LINE,
                    ),
                    SignatureFile.fromText(
                        "classpath1.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                                public static class Outer.Middle.Inner {
                                }
                            }
                        """
                            .trimIndent(),
                        classOrigin = ClassOrigin.CLASS_PATH,
                    ),
                    SignatureFile.fromText(
                        "classpath2.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                                @Deprecated public static class Outer.Middle {
                                }
                            }
                        """
                            .trimIndent(),
                        classOrigin = ClassOrigin.CLASS_PATH,
                    ),
                    SignatureFile.fromText(
                        "source2.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                                @Deprecated public static class Outer.Middle {
                                }
                            }
                        """
                            .trimIndent(),
                        classOrigin = ClassOrigin.COMMAND_LINE,
                    ),
                )
            )

        val pkg = codebase.assertPackage("test.pkg")
        val outer = codebase.assertClass("test.pkg.Outer", expectedEmit = true)
        val middle = codebase.assertClass("test.pkg.Outer.Middle", expectedEmit = true)
        val inner = codebase.assertClass("test.pkg.Outer.Middle.Inner", expectedEmit = false)

        assertTrue(middle.modifiers.isDeprecated())
        assertEquals(ClassOrigin.COMMAND_LINE, middle.origin)
        assertEquals(ClassOrigin.CLASS_PATH, inner.origin)
        assertEquals(listOf(middle), outer.nestedClasses())
        assertEquals(emptyList(), middle.nestedClasses())
        assertEquals(listOf(outer, middle), pkg.allClasses().toList())
        assertSame(outer, middle.containingClass())
        assertSame(middle, inner.containingClass())
    }

    @Test
    fun `Test real CLASS_PATH nested class with inner class does not leak after outer stub replacement`() {
        val codebase =
            ApiFile.parseApi(
                listOf(
                    SignatureFile.fromText(
                        "classpath.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                                public static class Outer.Middle {
                                }
                                public static class Outer.Middle.ClassPathInner {
                                }
                            }
                        """
                            .trimIndent(),
                        classOrigin = ClassOrigin.CLASS_PATH,
                    ),
                    SignatureFile.fromText(
                        "source.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                                @Deprecated public class Outer {
                                }
                                public static class Outer.Middle {
                                }
                            }
                        """
                            .trimIndent(),
                        classOrigin = ClassOrigin.COMMAND_LINE,
                    ),
                )
            )

        val pkg = codebase.assertPackage("test.pkg")
        val outer = codebase.assertClass("test.pkg.Outer", expectedEmit = true)
        val middle = codebase.assertClass("test.pkg.Outer.Middle", expectedEmit = true)
        val inner =
            codebase.assertClass("test.pkg.Outer.Middle.ClassPathInner", expectedEmit = false)

        assertTrue(outer.modifiers.isDeprecated())
        assertEquals(ClassOrigin.COMMAND_LINE, middle.origin)
        assertEquals(ClassOrigin.CLASS_PATH, inner.origin)
        assertEquals(listOf(middle), outer.nestedClasses())
        assertEquals(emptyList(), middle.nestedClasses())
        assertEquals(listOf(outer, middle), pkg.allClasses().toList())
        assertSame(outer, middle.containingClass())
        assertSame(middle, inner.containingClass())
    }

    @Test
    fun `Test typealias cannot replace fabricated outer class stub with nested classes`() {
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
                                public typealias Outer = String;
                            }
                        """,
                    ),
                ) {}
            }

        assertContains(
            exception.message.orEmpty(),
            Regex(""".*\Q/second.txt:3: Incompatible class test.pkg.Outer definitions\E"""),
        )
    }
}
