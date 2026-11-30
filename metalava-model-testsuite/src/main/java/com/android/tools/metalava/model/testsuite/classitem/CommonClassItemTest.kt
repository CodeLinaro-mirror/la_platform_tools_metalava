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

package com.android.tools.metalava.model.testsuite.classitem

import com.android.tools.metalava.model.ClassItem
import com.android.tools.metalava.model.ClassOrigin
import com.android.tools.metalava.model.ClassTypeItem
import com.android.tools.metalava.model.PackageFilter
import com.android.tools.metalava.model.TypeNullability
import com.android.tools.metalava.model.TypeParameterItem
import com.android.tools.metalava.model.VariableTypeItem
import com.android.tools.metalava.model.item.ClassMemberMask
import com.android.tools.metalava.model.provider.Capability
import com.android.tools.metalava.model.provider.InputFormat
import com.android.tools.metalava.model.snapshot.CodebaseSnapshotTaker
import com.android.tools.metalava.model.snapshot.NonFilteringDelegatingVisitor
import com.android.tools.metalava.model.testing.RequiresCapabilities
import com.android.tools.metalava.model.testing.SupportedInputFormats
import com.android.tools.metalava.model.testing.testTypeString
import com.android.tools.metalava.model.testsuite.BaseModelTest
import com.android.tools.metalava.testing.KnownSourceFiles.notTypeUseNonNullSource
import com.android.tools.metalava.testing.KnownSourceFiles.notTypeUseNullableSource
import com.android.tools.metalava.testing.KnownSourceFiles.typeUseOnlyNonNullSource
import com.android.tools.metalava.testing.KnownSourceFiles.typeUseOnlyNullableSource
import com.android.tools.metalava.testing.java
import com.android.tools.metalava.testing.kotlin
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import org.junit.Test

/** Common tests for implementations of [ClassItem]. */
class CommonClassItemTest : BaseModelTest() {

    @SupportedInputFormats(InputFormat.SIGNATURE, InputFormat.JAVA)
    @Test
    fun `empty class`() {
        runCodebaseTest(
            signature(
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class Test {
                        ctor public Test();
                      }
                    }
                """
            ),
            java(
                """
                    package test.pkg;

                    public class Test {
                        public Test() {}
                    }
                """
            ),
        ) {
            val testClass = codebase.assertClass("test.pkg.Test")
            assertEquals("Test", testClass.fullName())
            assertEquals("test/pkg/Test", testClass.internalName())
            assertEquals("test.pkg.Test", testClass.qualifiedName())
            assertEquals(1, testClass.constructors().size)
            assertEquals(emptyList(), testClass.methods())
            assertEquals(emptyList(), testClass.fields())
            assertEquals(emptyList(), testClass.properties())
        }
    }

    @SupportedInputFormats(InputFormat.SIGNATURE, InputFormat.JAVA)
    @Test
    fun `Find method with type parameterized by two types`() {
        runCodebaseTest(
            signature(
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class Foo {
                        method public void foo(java.util.Map<String, Integer>);
                      }
                    }
                """
            ),
            java(
                """
                    package test.pkg;

                    public class Foo {
                        public void foo(java.util.Map<String, Integer> map) {}
                    }
                """
            ),
        ) {
            val fooClass = codebase.assertClass("test.pkg.Foo")
            val fooMethod = fooClass.methods().single()

            // This should not find the method as `findMethod` splits parameters by `,` so it looks
            // for one parameter of type `java.util.Map<String` and one of type `Integer>`.
            val foundMethod = fooClass.findBytecodeMethod("foo", "java.util.Map<String, Integer>")
            assertNull(
                foundMethod,
                message = "unexpectedly found method with multiple type parameters"
            )

            // This should find the method.
            assertSame(fooMethod, fooClass.findBytecodeMethod("foo", "java.util.Map"))
        }
    }

    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Find method by multiple erased types`() {
        runCodebaseTest(
            java(
                """
                package test.pkg;
                import java.util.List;
                import java.util.Map;
                public class Foo {
                    public void multipleSimpleParams(int i, float f, String s) {}
                    public <T1, T2 extends Integer> void multipleVariableParams(T1 t1, T2 t2, List<T1> t1s, Map<T2, T1> map) {}
                }
                """
            )
        ) {
            val fooClass = codebase.assertClass("test.pkg.Foo")
            assertNotNull(
                fooClass.findBytecodeMethod("multipleSimpleParams", "int,float,java.lang.String")
            )
            assertNotNull(
                fooClass.findBytecodeMethod(
                    "multipleVariableParams",
                    "java.lang.Object,java.lang.Integer,java.util.List,java.util.Map"
                )
            )
        }
    }

    @Test
    fun `Test access type parameter of outer class in type parameters`() {
        runCodebaseTest(
            signature(
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class Outer<O> {
                      }
                      public class Outer.Middle {
                      }
                      public class Outer.Middle.Inner<T extends O> {
                      }
                    }
                """
            ),
            java(
                """
                    package test.pkg;

                    public class Outer<O> {
                        private Outer() {}
                        public class Middle {
                            private Middle() {}
                            public class Inner<T extends O> {
                                private Inner() {}
                            }
                        }
                    }
                """
            ),
            kotlin(
                """
                    package test.pkg

                    class Outer<O> private constructor() {
                        inner class Middle private constructor() {
                            inner class Inner<T: O> private constructor()
                        }
                    }
                """
            ),
        ) {
            val oTypeParameter = codebase.assertClass("test.pkg.Outer").typeParameterList.single()
            val extendsType =
                codebase
                    .assertClass("test.pkg.Outer.Middle.Inner")
                    .typeParameterList
                    .first()
                    .typeBounds()
                    .first()

            extendsType.assertReferencesTypeParameter(oTypeParameter)
        }
    }

    @Test
    fun `Test access type parameter of outer class in extends type`() {
        runCodebaseTest(
            signature(
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class Outer<O> {
                      }
                      public class Outer.Middle {
                      }
                      public abstract class Outer.Middle.Inner extends test.pkg.Outer.GenericClass<O> {
                      }
                      public abstract static class Outer.GenericClass<T> {
                        method public abstract T method();
                      }
                    }
                """
            ),
            java(
                """
                    package test.pkg;

                    public class Outer<O> {
                        private Outer() {}
                        public static abstract class GenericClass<T> {
                            private GenericClass() {}
                            public abstract T method();
                        }
                        public class Middle {
                            private Middle() {}
                            public abstract class Inner extends GenericClass<O> {
                                private Inner() {}
                            }
                        }
                    }
                """
            ),
            kotlin(
                """
                    package test.pkg

                    class Outer<O> private constructor() {
                        abstract class GenericClass<T> private constructor() {
                            abstract fun method(): T
                        }
                        inner class Middle private constructor() {
                            abstract inner class Inner(o: O): GenericClass<O>()
                        }
                    }
                """
            ),
        ) {
            val oTypeParameter = codebase.assertClass("test.pkg.Outer").typeParameterList.single()
            val extendsType = codebase.assertClass("test.pkg.Outer.Middle.Inner").superClassType()!!
            val typeArgument = extendsType.arguments.single()

            typeArgument.assertReferencesTypeParameter(oTypeParameter)
        }
    }

    @Test
    fun `Test access type parameter of outer class in interface type`() {
        runCodebaseTest(
            signature(
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class Outer<O> {
                      }
                      public class Outer.Middle {
                      }
                      public abstract class Outer.Middle.Inner implements test.pkg.Outer.GenericInterface<O> {
                      }
                      public interface Outer.GenericInterface<T> {
                        method public abstract T method();
                      }
                    }
                """
            ),
            java(
                """
                    package test.pkg;

                    public class Outer<O> {
                        private Outer() {}
                        public interface GenericInterface<T> {
                            T method();
                        }
                        public class Middle {
                            private Middle() {}
                            public abstract class Inner implements GenericInterface<O> {
                                private Inner() {}
                            }
                        }
                    }
                """
            ),
            kotlin(
                """
                    package test.pkg

                    class Outer<O> private constructor() {
                        interface GenericInterface<T> {
                            fun method(): T
                        }
                        inner class Middle private constructor() {
                            abstract inner class Inner(o: O): GenericInterface<O>
                        }
                    }
                """
            ),
        ) {
            val oTypeParameter = codebase.assertClass("test.pkg.Outer").typeParameterList.single()
            val implementsType =
                codebase.assertClass("test.pkg.Outer.Middle.Inner").interfaceTypes().single()
            val typeArgument = implementsType.arguments.single()

            typeArgument.assertReferencesTypeParameter(oTypeParameter)
        }
    }

    @Test
    fun `Test interface no extends list`() {
        runCodebaseTest(
            signature(
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public interface Foo {
                      }
                    }
                """
            ),
            java(
                """
                    package test.pkg;

                    public interface Foo {}
                """
            ),
            kotlin(
                """
                    package test.pkg

                    interface Foo
                """
            ),
        ) {
            val fooInterface = codebase.assertClass("test.pkg.Foo")

            assertNull(fooInterface.superClassType())
            assertNull(fooInterface.superClass())

            val interfaceList = fooInterface.interfaceTypes().map { it.resolveClass(codebase) }
            assertEquals(emptyList(), interfaceList)

            val allInterfaces = fooInterface.allInterfaces().toList()
            assertEquals(listOf(fooInterface), allInterfaces)
        }
    }

    @Test
    fun `Test interface extends list`() {
        runCodebaseTest(
            signature(
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public interface A {
                      }
                      public interface B {
                      }
                      public interface C {
                      }
                      public interface Foo extends test.pkg.A test.pkg.B test.pkg.C {
                      }
                    }
                """
            ),
            java(
                """
                    package test.pkg;

                    public interface A {}
                    public interface B {}
                    public interface C {}
                    public interface Foo extends A, B, C {}
                """
            ),
            kotlin(
                """
                    package test.pkg

                    interface A
                    interface B
                    interface C
                    interface Foo: A, B, C
                """
            ),
        ) {
            val interfaceA = codebase.assertClass("test.pkg.A")
            val interfaceB = codebase.assertClass("test.pkg.B")
            val interfaceC = codebase.assertClass("test.pkg.C")
            val fooInterface = codebase.assertClass("test.pkg.Foo")

            assertNull(fooInterface.superClassType()?.resolveClass(codebase))
            assertNull(fooInterface.superClass())

            val interfaceList = fooInterface.interfaceTypes().map { it.resolveClass(codebase) }
            assertEquals(listOf(interfaceA, interfaceB, interfaceC), interfaceList)

            val allInterfaces = fooInterface.allInterfaces().toList()
            assertEquals(listOf(fooInterface, interfaceA, interfaceB, interfaceC), allInterfaces)
        }
    }

    @Test
    fun `Test class no super class or implements lists`() {
        runCodebaseTest(
            signature(
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class Foo {
                      }
                    }
                """
            ),
            java(
                """
                    package test.pkg;

                    public class Foo {}
                """
            ),
            kotlin(
                """
                    package test.pkg

                    class Foo
                """
            ),
        ) {
            val fooClass = codebase.assertClass("test.pkg.Foo")

            // Get the super class to force it to be loaded.
            val fooSuperClass = fooClass.superClass()

            // Now get the object class.
            val objectClass = codebase.assertClass("java.lang.Object", expectedEmit = false)

            assertSame(objectClass, fooSuperClass)

            val interfaceList = fooClass.interfaceTypes().map { it.resolveClass(codebase) }
            assertEquals(emptyList(), interfaceList)

            val allInterfaces = fooClass.allInterfaces().toList()
            assertEquals(emptyList(), allInterfaces)
        }
    }

    @Test
    fun `Test class super class no implements lists`() {
        runCodebaseTest(
            signature(
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class Bar {
                      }
                      public class Foo extends test.pkg.Bar {
                      }
                    }
                """
            ),
            java(
                """
                    package test.pkg;

                    public class Bar {}
                    public class Foo extends Bar {}
                """
            ),
            kotlin(
                """
                    package test.pkg

                    open class Bar
                    class Foo: Bar()
                """
            ),
        ) {
            val barClass = codebase.assertClass("test.pkg.Bar")
            val fooClass = codebase.assertClass("test.pkg.Foo")

            assertSame(barClass, fooClass.superClassType()?.resolveClass(codebase))
            assertSame(barClass, fooClass.superClass())

            val interfaceList = fooClass.interfaceTypes().map { it.resolveClass(codebase) }
            assertEquals(emptyList(), interfaceList)

            val allInterfaces = fooClass.allInterfaces().toList()
            assertEquals(emptyList(), allInterfaces)
        }
    }

    @Test
    fun `Test class no super class but implements lists`() {
        runCodebaseTest(
            signature(
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public interface A {
                      }
                      public interface B {
                      }
                      public interface C {
                      }
                      public class Foo implements test.pkg.A test.pkg.B test.pkg.C {
                      }
                    }
                """
            ),
            java(
                """
                    package test.pkg;

                    public interface A {}
                    public interface B {}
                    public interface C {}
                    public class Foo implements A, B, C {}
                """
            ),
            kotlin(
                """
                    package test.pkg

                    interface A
                    interface B
                    interface C
                    class Foo: A, B, C
                """
            ),
        ) {
            val interfaceA = codebase.assertClass("test.pkg.A")
            val interfaceB = codebase.assertClass("test.pkg.B")
            val interfaceC = codebase.assertClass("test.pkg.C")
            val fooClass = codebase.assertClass("test.pkg.Foo")

            // Get the super class to force it to be loaded.
            val fooSuperClass = fooClass.superClass()

            // Now get the object class.
            val objectClass = codebase.assertClass("java.lang.Object", expectedEmit = false)

            assertSame(objectClass, fooSuperClass)

            val interfaceList = fooClass.interfaceTypes().map { it.resolveClass(codebase) }
            assertEquals(listOf(interfaceA, interfaceB, interfaceC), interfaceList)

            val allInterfaces = fooClass.allInterfaces().toList()
            assertEquals(listOf(interfaceA, interfaceB, interfaceC), allInterfaces)
        }
    }

    @Test
    fun `Test class super class and implements lists`() {
        runCodebaseTest(
            signature(
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class Bar {
                      }
                      public interface A {
                      }
                      public interface B {
                      }
                      public interface C {
                      }
                      public class Foo extends test.pkg.Bar implements test.pkg.A test.pkg.B test.pkg.C {
                      }
                    }
                """
            ),
            java(
                """
                    package test.pkg;

                    public class Bar {}
                    public interface A {}
                    public interface B {}
                    public interface C {}
                    public class Foo extends Bar implements A, B, C {}
                """
            ),
            kotlin(
                """
                    package test.pkg

                    open class Bar
                    interface A
                    interface B
                    interface C
                    class Foo: Bar(), A, B, C
                """
            ),
        ) {
            val barClass = codebase.assertClass("test.pkg.Bar")
            val interfaceA = codebase.assertClass("test.pkg.A")
            val interfaceB = codebase.assertClass("test.pkg.B")
            val interfaceC = codebase.assertClass("test.pkg.C")
            val fooClass = codebase.assertClass("test.pkg.Foo")

            assertSame(barClass, fooClass.superClassType()?.resolveClass(codebase))
            assertSame(barClass, fooClass.superClass())

            val interfaceList = fooClass.interfaceTypes().map { it.resolveClass(codebase) }
            assertEquals(listOf(interfaceA, interfaceB, interfaceC), interfaceList)

            val allInterfaces = fooClass.allInterfaces().toList()
            assertEquals(listOf(interfaceA, interfaceB, interfaceC), allInterfaces)
        }
    }

    @Test
    fun `Test class super class generic type`() {
        runCodebaseTest(
            inputSet(
                signature(
                    """
                        // Signature format: 4.0
                        package test.pkg {
                          public class Generic<T, U> {
                          }
                          public class Foo extends test.pkg.Generic<String?, Integer> {
                          }
                        }
                    """
                ),
            ),
            inputSet(
                typeUseOnlyNonNullSource,
                typeUseOnlyNullableSource,
                java(
                    """
                        package test.pkg;
                        import type.use.only.*;
                        public class Generic<T, U> {
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        import type.use.only.*;
                        public class Foo extends Generic<@Nullable String, @NonNull Integer> {
                        }
                    """
                ),
            ),
            inputSet(
                kotlin(
                    """
                        package test.pkg

                        open class Generic<T, U>
                    """
                ),
                kotlin(
                    """
                        package test.pkg

                        class Foo: Generic<String?, Integer>()
                    """
                ),
            ),
        ) {
            val fooClass = codebase.assertClass("test.pkg.Foo")

            val superClassType = fooClass.superClassType()!!
            assertEquals(
                "test.pkg.Generic<java.lang.String?,java.lang.Integer>",
                superClassType.testTypeString(kotlinStyleNulls = true)
            )
        }
    }

    @Test
    fun `Test class super interface generic type`() {
        runCodebaseTest(
            inputSet(
                signature(
                    """
                        // Signature format: 4.0
                        package test.pkg {
                          public interface Generic<T, U> {
                          }
                          public class Foo implements test.pkg.Generic<String?, Integer> {
                          }
                        }
                    """
                ),
            ),
            inputSet(
                typeUseOnlyNonNullSource,
                typeUseOnlyNullableSource,
                java(
                    """
                        package test.pkg;
                        import type.use.only.*;
                        public interface Generic<T, U> {
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        import type.use.only.*;
                        public class Foo implements Generic<@Nullable String, @NonNull Integer> {
                        }
                    """
                ),
            ),
            inputSet(
                kotlin(
                    """
                        package test.pkg

                        interface Generic<T, U>
                    """
                ),
                kotlin(
                    """
                        package test.pkg

                        class Foo: Generic<String?, Integer>
                    """
                ),
            ),
        ) {
            val fooClass = codebase.assertClass("test.pkg.Foo")

            val superClassType = fooClass.interfaceTypes().single()
            assertEquals(
                "test.pkg.Generic<java.lang.String?,java.lang.Integer>",
                superClassType.testTypeString(kotlinStyleNulls = true)
            )
        }
    }

    @SupportedInputFormats(InputFormat.SIGNATURE, InputFormat.JAVA)
    @Test
    fun `Test class Object has no super class type`() {
        runCodebaseTest(
            signature(
                """
                    // Signature format: 2.0
                    package java.lang {
                      public class Object {
                      }
                    }
                """
            ),
            java(
                """
                    package java.lang;

                    public class Object {}
                """
            ),
        ) {
            val objectClass = codebase.assertClass("java.lang.Object")

            // Must have no super class type, otherwise it could lead to stack overflows when
            // recursing up the hierarchy.
            assertNull(objectClass.superClassType())
        }
    }

    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test deprecated class by javadoc tag`() {
        runCodebaseTest(
            java(
                """
                    package test.pkg;

                    /**
                     * @noinspection DeprecatedIsStillUsed
                     * @deprecated
                     */
                    public class Bar {}
                """
            ),
        ) {
            val barClass = codebase.assertClass("test.pkg.Bar")
            // Getting `selectedApi` lazily initializes `SourceSelectedApi`, which checks
            // if the item is emitted and belongs to an API variant, and if so, updates
            // its deprecated status from Javadoc. For snapshot codebases, the deprecated
            // status was already copied from the source codebase.
            barClass.selectedApi
            barClass.assertExplicitlyDeprecated()
        }
    }

    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test class is not treated as deprecated by @deprecatedSince`() {
        runCodebaseTest(
            java(
                """
                    package test.pkg;

                    /**
                     * @deprecatedSince this should not be treated as deprecated.
                     * @noinspection JavadocDeclaration, DeprecatedIsStillUsed
                     */
                    public class Bar {}
                """
            ),
        ) {
            val barClass = codebase.assertClass("test.pkg.Bar")
            // Getting `selectedApi` triggers the deprecation update from Javadoc to verify
            // that `@deprecatedSince` does not mark it as deprecated.
            barClass.selectedApi
            barClass.assertNotDeprecated()
        }
    }

    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test class is treated as deprecated if @deprecated comes after @deprecatedSince`() {
        runCodebaseTest(
            java(
                """
                    package test.pkg;

                    /**
                     * @deprecatedSince this should not be treated as deprecated.
                     * @noinspection JavadocDeclaration, DeprecatedIsStillUsed
                     * @deprecated Really deprecated
                     */
                    public class Bar {}
                """
            ),
        ) {
            val barClass = codebase.assertClass("test.pkg.Bar")
            // Getting `selectedApi` triggers the deprecation update from Javadoc.
            barClass.selectedApi
            barClass.assertExplicitlyDeprecated()
        }
    }

    @Test
    fun `Test deprecated class by annotation`() {
        runCodebaseTest(
            signature(
                """
                    // Signature format: 2.0
                    package test.pkg {
                      @Deprecated public class Bar {
                      }
                    }
                """
            ),
            java(
                """
                    package test.pkg;

                    /** @noinspection DeprecatedIsStillUsed */
                    @Deprecated
                    public class Bar {}
                """
            ),
            kotlin(
                """
                    package test.pkg

                    @Deprecated
                    class Bar {}
                """
            ),
        ) {
            val barClass = codebase.assertClass("test.pkg.Bar")
            barClass.assertExplicitlyDeprecated()
        }
    }

    @Test
    fun `Test not deprecated class`() {
        runCodebaseTest(
            signature(
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class Bar {
                      }
                    }
                """
            ),
            java(
                """
                    package test.pkg;

                    public class Bar {}
                """
            ),
            kotlin(
                """
                    package test.pkg

                    class Bar {}
                """
            ),
        ) {
            val barClass = codebase.assertClass("test.pkg.Bar")
            barClass.assertNotDeprecated()
        }
    }

    @SupportedInputFormats(InputFormat.JAVA, InputFormat.KOTLIN)
    @Test
    fun `Test duplicate without type substitutions`() {
        runSourceCodebaseTest(
            inputSet(
                java(
                    """
                        package test.pkg;
                        class HiddenClass {
                            public void foo() {}
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class PublicClass extends HiddenClass {}
                    """
                ),
            ),
            inputSet(
                kotlin(
                    """
                        package test.pkg
                        internal open class HiddenClass {
                            fun foo() {}
                        }
                    """
                ),
                kotlin(
                    """
                        package test.pkg
                        class PublicClass: HiddenClass()
                    """
                ),
            ),
        ) {
            val hiddenClass = codebase.assertClass("test.pkg.HiddenClass")
            val hiddenClassMethod = hiddenClass.methods().single()
            val publicClass = codebase.assertClass("test.pkg.PublicClass")

            val inheritedMethod = hiddenClassMethod.duplicate(publicClass)
            assertSame(hiddenClass, inheritedMethod.inheritedFrom)
            assertTrue(inheritedMethod.inheritedFromAncestor)

            assertEquals("fun foo(): void", inheritedMethod.kotlinLikeDescription())
        }
    }

    @SupportedInputFormats(InputFormat.JAVA, InputFormat.KOTLIN)
    @Test
    fun `Test duplicate with type substitutions`() {
        runSourceCodebaseTest(
            inputSet(
                typeUseOnlyNonNullSource,
                typeUseOnlyNullableSource,
                java(
                    """
                        package test.pkg;
                        import java.util.List;
                        import type.use.only.*;
                        class HiddenClass<T extends @Nullable Object> {
                            public void t(T t) {}
                            public void optionalT(@Nullable T optionalT) {}
                            public void requiredT(@NonNull T requiredT) {}

                            public void listOfT(@NonNull List<? extends T> listOfT) {}
                            public void listOfOptionalT(@NonNull List<? extends @Nullable T>listOfOptionalT) {}
                            public void listOfRequiredT(@NonNull List<? extends @NonNull T>listOfRequiredT) {}
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        import type.use.only.*;
                        public class NonNullStringClass extends HiddenClass<@NonNull String> {}
                    """
                ),
                java(
                    """
                        package test.pkg;
                        import type.use.only.*;
                        public class NullableIntegerClass extends HiddenClass<@Nullable Integer> {}
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class UndefinedTypeVariableClass<U> extends HiddenClass<U> {}
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class PlatformNumberClass extends HiddenClass<Number> {}
                    """
                ),
            ),
            inputSet(
                kotlin(
                    """
                        package test.pkg
                        internal class HiddenClass<T> {
                            fun t(t: T) {}
                            fun optionalT(optionalT: T?) {}
                            fun requiredT(requiredT: T & Any) {}

                            fun listOfT(listOfT: List<T>) {}
                            fun listOfOptionalT(listOfOptionalT: List<T?>) {}
                            fun listOfRequiredT(listOfRequiredT: List<T & Any>) {}
                        }
                    """
                ),
                kotlin(
                    """
                        package test.pkg
                        class NonNullStringClass: HiddenClass<String>()
                    """
                ),
                kotlin(
                    """
                        package test.pkg
                        class NullableIntegerClass: HiddenClass<Integer?>()
                    """
                ),
                kotlin(
                    """
                        package test.pkg
                        class UndefinedTypeVariableClass<U>: HiddenClass<U>()
                    """
                ),
                // Need to use Java here as there is no way in Kotlin to specify a type with
                // platform nullability.
                java(
                    """
                        package test.pkg;
                        public class PlatformNumberClass extends HiddenClass<Number> {}
                    """
                ),
            ),
        ) {
            val hiddenClass = codebase.assertClass("test.pkg.HiddenClass")

            /**
             * Append the result of duplicating `hiddenClass` into [destinationClassName] to this
             * [StringBuilder].
             */
            fun StringBuilder.appendResultOfDuplicatingInto(destinationClassName: String) {
                val destinationClass = codebase.assertClass(destinationClassName)
                append("Duplicating into $destinationClass\n")
                for (method in hiddenClass.methods().sortedBy { it.name() }.reversed()) {
                    val name = method.name()
                    val inheritedMethod = method.duplicate(destinationClass)
                    assertSame(hiddenClass, inheritedMethod.inheritedFrom)
                    assertTrue(inheritedMethod.inheritedFromAncestor)

                    val parameterType = inheritedMethod.parameters().single().type()
                    append("  ")
                    append(name)
                    append(" -> ")
                    append(parameterType.testTypeString(kotlinStyleNulls = true))
                    append("\n")
                }
                append("\n")
            }

            // Concatenate result of duplicating HiddenClass into different classes with different
            // substitution types.
            val result = buildString {
                appendResultOfDuplicatingInto("test.pkg.NonNullStringClass")
                appendResultOfDuplicatingInto("test.pkg.NullableIntegerClass")
                appendResultOfDuplicatingInto("test.pkg.UndefinedTypeVariableClass")
                appendResultOfDuplicatingInto("test.pkg.PlatformNumberClass")
            }

            // Check the result.
            // TODO(b/483318672): Non-null type variables are not marked as non-null (i.e. by
            //   appending ` & Any` to make it a non-null intersection type).
            assertEquals(
                """
                    Duplicating into class test.pkg.NonNullStringClass
                      t -> java.lang.String
                      requiredT -> java.lang.String
                      optionalT -> java.lang.String?
                      listOfT -> java.util.List<? extends java.lang.String>
                      listOfRequiredT -> java.util.List<? extends java.lang.String>
                      listOfOptionalT -> java.util.List<? extends java.lang.String?>

                    Duplicating into class test.pkg.NullableIntegerClass
                      t -> java.lang.Integer?
                      requiredT -> java.lang.Integer
                      optionalT -> java.lang.Integer?
                      listOfT -> java.util.List<? extends java.lang.Integer?>
                      listOfRequiredT -> java.util.List<? extends java.lang.Integer>
                      listOfOptionalT -> java.util.List<? extends java.lang.Integer?>

                    Duplicating into class test.pkg.UndefinedTypeVariableClass
                      t -> U
                      requiredT -> U
                      optionalT -> U?
                      listOfT -> java.util.List<? extends U>
                      listOfRequiredT -> java.util.List<? extends U>
                      listOfOptionalT -> java.util.List<? extends U?>

                    Duplicating into class test.pkg.PlatformNumberClass
                      t -> java.lang.Number!
                      requiredT -> java.lang.Number
                      optionalT -> java.lang.Number?
                      listOfT -> java.util.List<? extends java.lang.Number!>
                      listOfRequiredT -> java.util.List<? extends java.lang.Number>
                      listOfOptionalT -> java.util.List<? extends java.lang.Number?>
                  """
                    .trimIndent(),
                result.trim()
            )
        }
    }

    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test duplicate with type substitutions and not type use nullability annotations`() {
        // Test for behavior of MethodItem.duplicate(ClassItem) in Java when the type parameter is
        // used in the return type and is either unannotated, or annotated with a non-type use
        // nullability annotation.
        runSourceCodebaseTest(
            inputSet(
                notTypeUseNonNullSource,
                notTypeUseNullableSource,
                java(
                    """
                        package test.pkg;
                        import java.util.List;
                        import not.type.use.*;
                        abstract class HiddenClass<T> {
                            public T t();
                            @NonNull public T nonNullT();
                            @Nullable public T nullableT();
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public abstract class PublicClass extends HiddenClass<String> {}
                    """
                ),
            ),
        ) {
            val hiddenClass = codebase.assertClass("test.pkg.HiddenClass")
            val publicClass = codebase.assertClass("test.pkg.PublicClass")

            val expectedTypesAndNullability =
                mapOf(
                    "t" to Pair("java.lang.String!", TypeNullability.PLATFORM),
                    "nonNullT" to Pair("java.lang.String", TypeNullability.NONNULL),
                    "nullableT" to Pair("java.lang.String?", TypeNullability.NULLABLE),
                )

            for (method in hiddenClass.methods().sortedBy { it.name() }) {
                val name = method.name()
                val inheritedMethod = method.duplicate(publicClass)
                assertSame(hiddenClass, inheritedMethod.inheritedFrom)
                assertTrue(inheritedMethod.inheritedFromAncestor)

                val returnType = inheritedMethod.returnType()
                val (expectedType, expectedNullability) = expectedTypesAndNullability[name]!!
                assertWithMessage("testing type of $name")
                    .that(returnType.testTypeString(kotlinStyleNulls = true))
                    .isEqualTo(expectedType)

                assertWithMessage("testing type nullability of $name")
                    .that(returnType.modifiers.nullability)
                    .isEqualTo(expectedNullability)
            }
        }
    }

    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test duplicated documentation is fully qualified in originating context`() {
        runSourceCodebaseTest(
            inputSet(
                java(
                    """
                        package test.pkg;
                        import java.util.List;
                        class HiddenClass {
                            // The following reference to List should be fully qualified here
                            // because its destination knows nothing about `List`.
                            /** {@link List} */
                            public void method() {}
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class PublicClass extends HiddenClass {}
                    """
                ),
            ),
        ) {
            val hiddenClass = codebase.assertClass("test.pkg.HiddenClass")
            val publicClass = codebase.assertClass("test.pkg.PublicClass")

            val hiddenMethod = hiddenClass.methods().single()
            val inheritedMethod = hiddenMethod.duplicate(publicClass)

            inheritedMethod.assertPrintedDocumentation(
                expectedOutput =
                    """
                        /** {@link java.util.List List} */
                    """
            )
        }
    }

    @Test
    fun `Test type for inner class with an outer class with type parameter`() {
        runCodebaseTest(
            java(
                """
                    package test.pkg;
                    public class Outer<T> {
                        public class Inner {}
                    }
                """
            ),
            kotlin(
                """
                    package test.pkg
                    class Outer<T> {
                        inner class Inner {}
                    }
                """
            ),
            signature(
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Outer<T> {
                      }
                      public class Outer.Inner {
                      }
                    }
                """
            )
        ) {
            val innerClass = codebase.assertClass("test.pkg.Outer.Inner")
            val outerClass = codebase.assertClass("test.pkg.Outer")
            val outerClassParameter = outerClass.typeParameterList.single()

            val innerType = innerClass.type()
            assertThat(innerType).isInstanceOf(ClassTypeItem::class.java)
            assertThat(innerType.qualifiedName).isEqualTo("test.pkg.Outer.Inner")

            val outerType = innerType.outerClassType
            assertThat(outerType).isNotNull()
            assertThat(outerType!!.qualifiedName).isEqualTo("test.pkg.Outer")

            val outerClassVariable = outerType.arguments.single()
            outerClassVariable.assertReferencesTypeParameter(outerClassParameter)
            assertThat((outerClassVariable as VariableTypeItem).name).isEqualTo("T")
        }
    }

    @Test
    fun `Test type for a nested but not inner class with an outer class with type parameter`() {
        runCodebaseTest(
            java(
                """
                    package test.pkg;
                    public class Outer<T> {
                        public static class Inner {}
                    }
                """
            ),
            kotlin(
                """
                    package test.pkg
                    class Outer<T> {
                        class Inner {}
                    }
                """
            ),
            signature(
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Outer<T> {
                      }
                      public static class Outer.Inner {
                      }
                    }
                """
            )
        ) {
            val innerClass = codebase.assertClass("test.pkg.Outer.Inner")
            val outerClass = codebase.assertClass("test.pkg.Outer")

            val innerType = innerClass.type()
            assertThat(innerType).isInstanceOf(ClassTypeItem::class.java)
            assertThat(innerType.qualifiedName).isEqualTo("test.pkg.Outer.Inner")

            val outerType = innerType.outerClassType
            assertThat(outerType).isNotNull()
            assertThat(outerType!!.qualifiedName).isEqualTo("test.pkg.Outer")

            assertThat(outerType.arguments).isEmpty()
        }
    }

    @Test
    fun `Test substituting outer class in type for inner class with an outer class with type parameter`() {
        runCodebaseTest(
            java(
                """
                    package test.pkg;
                    public class Outer<T> {
                        public class Inner {}
                    }
                """
            ),
            kotlin(
                """
                    package test.pkg
                    class Outer<T> {
                        inner class Inner {}
                    }
                """
            ),
            signature(
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Outer<T> {
                      }
                      public class Outer.Inner {
                      }
                    }
                """
            )
        ) {
            val innerClass = codebase.assertClass("test.pkg.Outer.Inner")

            val innerType = innerClass.type()
            assertThat(innerType.toTypeString()).isEqualTo("test.pkg.Outer<T>.Inner")

            val outerClassType = innerType.outerClassType
            assertNotNull(outerClassType)
            assertThat(outerClassType.toTypeString()).isEqualTo("test.pkg.Outer<T>")

            val noArgsOuterClassType = outerClassType.substitute(arguments = emptyList())
            assertThat(noArgsOuterClassType.toTypeString()).isEqualTo("test.pkg.Outer")

            // Replace the outer type with one without any arguments.
            val innerWithNewOuterClassType =
                innerType.substitute(outerClassType = noArgsOuterClassType)

            // Make sure that the replacement actually changed the outer class type.
            assertThat(innerWithNewOuterClassType.toTypeString()).isEqualTo("test.pkg.Outer.Inner")
            assertThat(innerWithNewOuterClassType.outerClassType)
                .isSameInstanceAs(noArgsOuterClassType)
        }
    }

    @Test
    fun `Check TypeParameterItem is not a ClassItem`() {
        runCodebaseTest(
            signature(
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Generic<T> {
                      }
                    }
                """
            ),
            java(
                """
                    package test.pkg;
                    public class Generic<T> {
                    }
                """
            ),
            kotlin(
                """
                    package test.pkg
                    class Generic<T>
                """
            )
        ) {
            val genericClass = codebase.assertClass("test.pkg.Generic")
            val typeParameter = genericClass.typeParameterList.single()

            assertThat(genericClass).isInstanceOf(ClassItem::class.java)
            assertThat(genericClass).isNotInstanceOf(TypeParameterItem::class.java)

            assertThat(typeParameter).isInstanceOf(TypeParameterItem::class.java)
            assertThat(typeParameter).isNotInstanceOf(ClassItem::class.java)
        }
    }

    @SupportedInputFormats(InputFormat.SIGNATURE, InputFormat.KOTLIN)
    @Test
    fun `Check pathological type parameter conflicting with primitive type`() {
        runCodebaseTest(
            signature(
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public abstract class Generic<int> {
                        method public abstract int method();
                      }
                    }
                """
            ),
            // Java does not support using a primitive type name as a type parameter name.
            kotlin(
                """
                    package test.pkg
                    abstract class Generic<Int> {
                        abstract fun method(): Int
                    }
                """
            )
        ) {
            val genericClass = codebase.assertClass("test.pkg.Generic")
            val typeParameter = genericClass.typeParameterList.single()

            val methodReturnType = genericClass.methods().single().returnType()
            methodReturnType.assertReferencesTypeParameter(typeParameter)
        }
    }

    @Test
    fun `Test implicit nullability and annotations of ClassItem type()`() {
        val typeUseAnnotation =
            java(
                """
                    package test.pkg;
                    import java.lang.annotation.ElementType;
                    import java.lang.annotation.Target;

                    @Target(ElementType.TYPE_USE)
                    @interface TypeUse {}
                """
            )
        runCodebaseTest(
            inputSet(
                signature(
                    """
                        // Signature format: 2.0
                        package test.pkg {
                          @test.pkg.TypeUse public class Foo {
                          }
                        }
                    """
                ),
            ),
            inputSet(
                typeUseAnnotation,
                java(
                    """
                        package test.pkg;

                        @TypeUse
                        public class Foo {}
                    """
                ),
            ),
            inputSet(
                typeUseAnnotation,
                kotlin(
                    """
                        package test.pkg
                        class Foo
                    """
                ),
            ),
        ) {
            val classType = codebase.assertClass("test.pkg.Foo").type()
            val modifiers = classType.modifiers

            // Class types are always non-null without needing an annotation
            assertThat(modifiers.nullability).isEqualTo(TypeNullability.NONNULL)

            // Class types do not have any annotations.
            assertThat(modifiers.annotations).isEmpty()
        }
    }

    private fun CodebaseContext.checkClassOrigin(
        name: String,
        expectedOrigin: ClassOrigin,
    ) {
        // Make sure to resolve any class requested just in case it is on the class path.
        val testClass =
            codebase.assertResolvedClass(
                name,
                expectedEmit = expectedOrigin == ClassOrigin.COMMAND_LINE,
            )
        assertEquals(expectedOrigin, testClass.origin, message = "$name origin")
    }

    @SupportedInputFormats(InputFormat.SIGNATURE, InputFormat.JAVA)
    @Test
    fun `Test origin`() {
        runCodebaseTest(
            signature(
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class Test {
                      }
                    }
                """
            ),
            java(
                """
                    package test.pkg;

                    public class Test {
                        private Test() {}
                    }
                """
            ),
        ) {
            checkClassOrigin(
                "test.pkg.Test",
                expectedOrigin = ClassOrigin.COMMAND_LINE,
            )
            checkClassOrigin(
                "java.lang.String",
                expectedOrigin = ClassOrigin.CLASS_PATH,
            )

            // Some models may not return an unknown class but those that do should treat it as
            // coming from the class path.
            codebase.resolveClass("Unknown")?.let { testClass ->
                assertEquals(ClassOrigin.CLASS_PATH, testClass.origin, message = "Unknown")
            }
        }
    }

    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test origin source path`() {
        runCodebaseTest(
            inputSet(
                java(
                    """
                        package test.pkg;

                        public class Test {
                            private Test() {}
                        }
                    """
                ),
                sourcePathFiles =
                    listOf(
                        java(
                            """
                                package test.pkg;

                                public class SourcePathClass {}
                            """
                        )
                    ),
            )
        ) {
            checkClassOrigin(
                "test.pkg.SourcePathClass",
                expectedOrigin = ClassOrigin.SOURCE_PATH,
            )
        }
    }

    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test class on source path`() {
        runCodebaseTest(
            inputSet(
                java(
                    """
                        package test.pkg;

                        public class Test {
                            private Test() {}
                        }
                    """
                ),
                sourcePathFiles =
                    listOf(
                        java(
                            """
                                package test.pkg;

                                public class SourcePathClass {}
                            """
                        )
                    ),
            )
        ) {
            // Make sure that a class defined on the source class path can be resolved but is not
            // emitted.
            codebase.assertResolvedClass("test.pkg.SourcePathClass")
        }
    }

    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test class excluded by package filter`() {
        runCodebaseTest(
            inputSet(
                java(
                    """
                        package test.pkg;

                        public class Test {
                            private Test() {}
                        }
                    """
                ),
                java(
                    """
                        package test.excluded.pkg;

                        import unresolved.Import;

                        public class Excluded {
                            private Excluded() {}
                        }
                    """
                ),
            ),
            testFixture =
                TestFixture(
                    apiPackages = PackageFilter.parse("test.pkg"),
                ),
        ) {
            // Make sure that a class defined excluded by a package filter can be resolved but is
            // not emitted.
            codebase.assertResolvedClass("test.excluded.pkg.Excluded")
        }
    }

    @SupportedInputFormats(InputFormat.KOTLIN)
    @Test
    fun `Test multifile class excluded by package filter`() {
        runCodebaseTest(
            inputSet(
                kotlin(
                    """
                        package test.pkg

                        class Test private constructor()
                    """
                ),
                kotlin(
                    "test/excluded/pkg/Part1.kt",
                    """
                        @file:JvmMultifileClass
                        @file:JvmName("ExcludedMulti")
                        package test.excluded.pkg

                        fun part1() {}
                    """
                ),
                kotlin(
                    "test/excluded/pkg/Part2.kt",
                    """
                        @file:JvmMultifileClass
                        @file:JvmName("ExcludedMulti")
                        package test.excluded.pkg

                        fun part2() {}
                    """
                ),
            ),
            testFixture =
                TestFixture(
                    apiPackages = PackageFilter.parse("test.pkg"),
                ),
        ) {
            // Make sure that a multifile class excluded by a package filter does not fail during
            // initialization and can be resolved without being emitted.
            codebase.assertResolvedClass("test.excluded.pkg.ExcludedMulti")
        }
    }

    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test class location - java`() {
        runCodebaseTest(
            java(
                """
                    package test.pkg;

                    public class Test {
                        private Test() {}
                    }
                """
            ),
        ) {
            val testClass = codebase.assertClass("test.pkg.Test")
            assertEquals(
                "MAIN_SRC/src/test/pkg/Test.java:3",
                removeTestSpecificDirectories(testClass.fileLocation.toString())
            )
        }
    }

    @SupportedInputFormats(InputFormat.KOTLIN)
    @Test
    fun `Test class location - kotlin`() {
        runCodebaseTest(
            kotlin(
                """
                    package test.pkg

                    class Test private constructor() {
                    }
                """
            ),
        ) {
            val testClass = codebase.assertClass("test.pkg.Test")
            assertEquals(
                "MAIN_SRC/src/test/pkg/Test.kt:3",
                removeTestSpecificDirectories(testClass.fileLocation.toString())
            )
        }
    }

    @SupportedInputFormats(InputFormat.SIGNATURE)
    @Test
    fun `Test class location - signature`() {
        runCodebaseTest(
            signature(
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class Test {
                      }
                    }
                """
            ),
        ) {
            val testClass = codebase.assertClass("test.pkg.Test")
            assertEquals(
                "MAIN_SRC/api.txt:3",
                removeTestSpecificDirectories(testClass.fileLocation.toString())
            )
        }
    }

    // Requires Capability.HIDDEN_ITEMS because this test inspects inaccessible (hidden) classes
    // and verifies that their members are initialized lazily on demand; snapshot testing (which
    // excludes HIDDEN_ITEMS) visits every class and member when constructing the snapshot codebase
    // and populates all snapshot ClassItem members eagerly.
    @RequiresCapabilities(Capability.HIDDEN_ITEMS)
    @SupportedInputFormats(InputFormat.JAVA, InputFormat.KOTLIN)
    @Test
    fun `Test deferred member initialization for inaccessible command line classes`() {
        runCodebaseTest(
            inputSet(
                java(
                    """
                        package test.pkg;

                        public class PublicClass {
                            public int field = 1;
                            public PublicClass() {}
                            public void method() {}

                            public static class PublicNested {
                                public int field = 1;
                                public PublicNested() {}
                                public void method() {}
                            }

                            private static class PrivateNested {
                                public int field = 1;
                                public PrivateNested() {}
                                public void method() {}
                            }
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;

                        class InaccessibleOuter {
                            public int field = 1;
                            public InaccessibleOuter() {}
                            public void method() {}

                            public static class PublicInInaccessible {
                                public int field = 1;
                                public PublicInInaccessible() {}
                                public void method() {}
                            }
                        }
                    """
                ),
            ),
            inputSet(
                kotlin(
                    """
                        package test.pkg

                        class PublicClass {
                            val field: Int = 1
                            fun method() {}

                            class PublicNested {
                                val field: Int = 1
                                fun method() {}
                            }

                            private class PrivateNested {
                                val field: Int = 1
                                fun method() {}
                            }
                        }

                        internal class InaccessibleOuter {
                            val field: Int = 1
                            fun method() {}

                            class PublicInInaccessible {
                                val field: Int = 1
                                fun method() {}
                            }
                        }
                    """
                ),
            ),
        ) {
            // Accessible command-line classes have their members initialized eagerly.
            val publicClass = codebase.assertClass("test.pkg.PublicClass")
            assertTrue(publicClass.hasApiVisibility())
            assertEquals(ClassMemberMask.NONE, publicClass.uninitializedMembers)

            val publicNested = codebase.assertClass("test.pkg.PublicClass.PublicNested")
            assertTrue(publicNested.hasApiVisibility())
            assertEquals(ClassMemberMask.NONE, publicNested.uninitializedMembers)

            // Inaccessible command-line classes (including public classes nested inside an
            // inaccessible outer class) do not have API visibility.
            val privateNested = codebase.assertClass("test.pkg.PublicClass.PrivateNested")
            assertFalse(privateNested.hasApiVisibility())

            val inaccessibleOuter = codebase.assertClass("test.pkg.InaccessibleOuter")
            assertFalse(inaccessibleOuter.hasApiVisibility())

            val publicInInaccessible =
                codebase.assertClass("test.pkg.InaccessibleOuter.PublicInInaccessible")
            assertFalse(publicInInaccessible.hasApiVisibility())

            val javaMembers =
                ClassMemberMask.CONSTRUCTORS or ClassMemberMask.METHODS or ClassMemberMask.FIELDS
            for (inaccessibleClass in
                listOf(privateNested, inaccessibleOuter, publicInInaccessible)) {
                assertEquals(javaMembers, inaccessibleClass.uninitializedMembers and javaMembers)

                assertEquals(listOf("field"), inaccessibleClass.fields().map { it.name() })
                assertEquals(
                    ClassMemberMask.CONSTRUCTORS or ClassMemberMask.METHODS,
                    inaccessibleClass.uninitializedMembers and javaMembers,
                )

                assertTrue(inaccessibleClass.methods().any { it.name() == "method" })
                assertEquals(
                    ClassMemberMask.CONSTRUCTORS,
                    inaccessibleClass.uninitializedMembers and javaMembers,
                )

                assertEquals(1, inaccessibleClass.constructors().size)
                assertEquals(
                    ClassMemberMask.NONE,
                    inaccessibleClass.uninitializedMembers and javaMembers,
                )

                inaccessibleClass.properties()
                assertEquals(ClassMemberMask.NONE, inaccessibleClass.uninitializedMembers)
            }
        }
    }

    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test class names containing dollar signs`() {
        runCodebaseTest(
            inputSet(
                java(
                    """
                        package test.pkg;
                        public @interface Anno${'$'}1 {
                            int value();
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class Outer${'$'}1 {
                            public static final int CONST${'$'}1 = 1;
                            public static class Inner${'$'}2 {
                                public Foo${'$'}Bar foo() { return null; }
                            }
                            public Inner${'$'}2 inner() { return null; }
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        @Anno${'$'}1(Outer${'$'}1.CONST${'$'}1)
                        public class Foo${'$'}Bar {
                            public Outer${'$'}1.Inner${'$'}2 inner() { return null; }
                        }
                    """
                ),
            ),
        ) {
            val fooBar = codebase.assertClass("test.pkg.Foo\$Bar")
            assertEquals("Foo\$Bar", fooBar.simpleName())
            assertEquals("Foo\$Bar", fooBar.fullName())
            assertEquals("test.pkg.Foo\$Bar", fooBar.qualifiedName())
            assertEquals("test/pkg/Foo\$Bar", fooBar.internalName())
            assertNull(fooBar.containingClass())

            val annotation = fooBar.modifiers.annotations().single()
            assertEquals("test.pkg.Anno\$1", annotation.qualifiedName)
            assertEquals(
                "test.pkg.Outer\$1.CONST\$1",
                annotation.attributes.single().value.toValueString(),
            )

            val outer = codebase.assertClass("test.pkg.Outer\$1")
            assertEquals("Outer\$1", outer.simpleName())
            assertEquals("Outer\$1", outer.fullName())
            assertEquals("test.pkg.Outer\$1", outer.qualifiedName())
            assertEquals("test/pkg/Outer\$1", outer.internalName())
            assertNull(outer.containingClass())

            val inner = codebase.assertClass("test.pkg.Outer\$1.Inner\$2")
            assertEquals("Inner\$2", inner.simpleName())
            assertEquals("Outer\$1.Inner\$2", inner.fullName())
            assertEquals("test.pkg.Outer\$1.Inner\$2", inner.qualifiedName())
            assertEquals("test/pkg/Outer\$1\$Inner\$2", inner.internalName())
            assertSame(outer, inner.containingClass())

            // Unqualified reference to nested class Inner$2 inside Outer$1.
            val unqualifiedInnerType =
                outer.assertMethod("inner", emptyList()).returnType() as ClassTypeItem
            assertEquals("test.pkg.Outer\$1.Inner\$2", unqualifiedInnerType.qualifiedName)
            assertEquals("test.pkg.Outer\$1", unqualifiedInnerType.outerClassType?.qualifiedName)
            assertNull(unqualifiedInnerType.outerClassType?.outerClassType)
            assertEquals("Ltest/pkg/Outer\$1\$Inner\$2;", unqualifiedInnerType.internalName())

            // Qualified reference to nested class Outer$1.Inner$2 from Foo$Bar.
            val qualifiedInnerType =
                fooBar.assertMethod("inner", emptyList()).returnType() as ClassTypeItem
            assertEquals("test.pkg.Outer\$1.Inner\$2", qualifiedInnerType.qualifiedName)
            assertEquals("test.pkg.Outer\$1", qualifiedInnerType.outerClassType?.qualifiedName)
            assertNull(qualifiedInnerType.outerClassType?.outerClassType)
            assertEquals("Ltest/pkg/Outer\$1\$Inner\$2;", qualifiedInnerType.internalName())

            // Reference to top-level class Foo$Bar containing a literal '$'.
            val fooBarType = inner.assertMethod("foo", emptyList()).returnType() as ClassTypeItem
            assertEquals("test.pkg.Foo\$Bar", fooBarType.qualifiedName)
            assertNull(fooBarType.outerClassType)
            assertEquals("Ltest/pkg/Foo\$Bar;", fooBarType.internalName())
        }
    }

    @SupportedInputFormats(InputFormat.SIGNATURE, InputFormat.JAVA)
    @Test
    fun `Test mapTypeVariables on raw supertypes`() {
        runCodebaseTest(
            inputSet(
                java(
                    """
                        package test.pkg;
                        public class GenericSuper<T, N extends Number> {}
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class Mid<X extends Number> extends GenericSuper<X, X> {}
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class RawDirectSub extends GenericSuper {}
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class RawMidSub extends Mid {}
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class MidConcrete<X> extends GenericSuper<String, Integer> {}
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class RawMidConcreteSub extends MidConcrete {}
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class NonGenericMid extends GenericSuper<String, Integer> {}
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class GenericChild<X> extends NonGenericMid {}
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class RawGrandChild extends GenericChild {}
                    """
                ),
            ),
            inputSet(
                signature(
                    """
                        // Signature format: 2.0
                        package test.pkg {
                          public class GenericSuper<T, N extends java.lang.Number> {
                          }
                          public class Mid<X extends java.lang.Number> extends test.pkg.GenericSuper<X, X> {
                          }
                          public class RawDirectSub extends test.pkg.GenericSuper {
                          }
                          public class RawMidSub extends test.pkg.Mid {
                          }
                          public class MidConcrete<X> extends test.pkg.GenericSuper<java.lang.String, java.lang.Integer> {
                          }
                          public class RawMidConcreteSub extends test.pkg.MidConcrete {
                          }
                          public class NonGenericMid extends test.pkg.GenericSuper<java.lang.String, java.lang.Integer> {
                          }
                          public class GenericChild<X> extends test.pkg.NonGenericMid {
                          }
                          public class RawGrandChild extends test.pkg.GenericChild {
                          }
                        }
                    """
                ),
            ),
        ) {
            val genericSuper = codebase.assertClass("test.pkg.GenericSuper")
            val mid = codebase.assertClass("test.pkg.Mid")
            val rawDirectSub = codebase.assertClass("test.pkg.RawDirectSub")
            val rawMidSub = codebase.assertClass("test.pkg.RawMidSub")
            val rawMidConcreteSub = codebase.assertClass("test.pkg.RawMidConcreteSub")
            val rawGrandChild = codebase.assertClass("test.pkg.RawGrandChild")

            val tParam = genericSuper.typeParameterList[0]
            val nParam = genericSuper.typeParameterList[1]
            val xParam = mid.typeParameterList[0]

            // TODO(b/588340459): Raw supertype should erase T -> java.lang.Object and
            //  N -> java.lang.Number instead of returning an empty map.
            assertEquals(emptyMap(), rawDirectSub.mapTypeVariables(genericSuper))

            // TODO(b/588340459): Per JLS 4.8, raw intermediate supertype should erase
            //  T -> java.lang.Object and N -> java.lang.Number instead of leaving out-of-scope
            //  Mid.X.
            val rawMidBindings = rawMidSub.mapTypeVariables(genericSuper)
            assertEquals(
                mapOf(tParam to xParam.name(), nParam to xParam.name()),
                rawMidBindings.mapValues { it.value.toTypeString() },
            )

            // TODO(b/588340459): Per JLS 4.8, raw intermediate supertype should erase concrete
            //  ancestor arguments to T -> java.lang.Object and N -> java.lang.Number.
            assertEquals(
                mapOf(tParam to "java.lang.String", nParam to "java.lang.Integer"),
                rawMidConcreteSub.mapTypeVariables(genericSuper).mapValues {
                    it.value.toTypeString()
                },
            )
            assertEquals(
                mapOf(tParam to "java.lang.String", nParam to "java.lang.Integer"),
                rawGrandChild.mapTypeVariables(genericSuper).mapValues { it.value.toTypeString() },
            )
        }
    }

    @SupportedInputFormats(InputFormat.SIGNATURE, InputFormat.JAVA)
    @Test
    fun `Test mapTypeVariables on non-static inner and static nested supertypes`() {
        runCodebaseTest(
            inputSet(
                java(
                    """
                        package test.pkg;
                        public class GenericBase<B> {}
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class Outer<T> {
                            public class Inner<U extends Number> {}
                            public class InnerNoParams {}
                            public class InnerMid extends GenericBase<T> {}
                            public class InnerMidConcrete extends GenericBase<String> {}
                            public static class StaticInner<S> {}
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class SubInner extends Outer<String>.Inner<Integer> {
                            public SubInner(Outer<String> outer) { outer.super(); }
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class SubInnerNoParams extends Outer<String>.InnerNoParams {
                            public SubInnerNoParams(Outer<String> outer) { outer.super(); }
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class SubInnerMid extends Outer<String>.InnerMid {
                            public SubInnerMid(Outer<String> outer) { outer.super(); }
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class RawInnerSub extends Outer.Inner {
                            public RawInnerSub(Outer outer) { outer.super(); }
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class RawInnerMidSub extends Outer.InnerMidConcrete {
                            public RawInnerMidSub(Outer outer) { outer.super(); }
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class SubStaticInner extends Outer.StaticInner<Integer> {}
                    """
                ),
            ),
            inputSet(
                signature(
                    """
                        // Signature format: 2.0
                        package test.pkg {
                          public class GenericBase<B> {
                          }
                          public class Outer<T> {
                          }
                          public class Outer.Inner<U extends java.lang.Number> {
                          }
                          public class Outer.InnerMid extends test.pkg.GenericBase<T> {
                          }
                          public class Outer.InnerMidConcrete extends test.pkg.GenericBase<java.lang.String> {
                          }
                          public class Outer.InnerNoParams {
                          }
                          public static class Outer.StaticInner<S> {
                          }
                          public class RawInnerMidSub extends test.pkg.Outer.InnerMidConcrete {
                          }
                          public class RawInnerSub extends test.pkg.Outer.Inner {
                          }
                          public class SubInner extends test.pkg.Outer<java.lang.String>.Inner<java.lang.Integer> {
                          }
                          public class SubInnerMid extends test.pkg.Outer<java.lang.String>.InnerMid {
                          }
                          public class SubInnerNoParams extends test.pkg.Outer<java.lang.String>.InnerNoParams {
                          }
                          public class SubStaticInner extends test.pkg.Outer.StaticInner<java.lang.Integer> {
                          }
                        }
                    """
                ),
            ),
        ) {
            val genericBase = codebase.assertClass("test.pkg.GenericBase")
            val outer = codebase.assertClass("test.pkg.Outer")
            val inner = codebase.assertClass("test.pkg.Outer.Inner")
            val innerNoParams = codebase.assertClass("test.pkg.Outer.InnerNoParams")
            val staticInner = codebase.assertClass("test.pkg.Outer.StaticInner")

            val bParam = genericBase.typeParameterList[0]
            val tParam = outer.typeParameterList[0]
            val uParam = inner.typeParameterList[0]
            val sParam = staticInner.typeParameterList[0]

            val subInner = codebase.assertClass("test.pkg.SubInner")
            val subInnerNoParams = codebase.assertClass("test.pkg.SubInnerNoParams")
            val subInnerMid = codebase.assertClass("test.pkg.SubInnerMid")
            val rawInnerSub = codebase.assertClass("test.pkg.RawInnerSub")
            val rawInnerMidSub = codebase.assertClass("test.pkg.RawInnerMidSub")
            val subStaticInner = codebase.assertClass("test.pkg.SubStaticInner")

            // TODO(b/588340459): Non-static inner supertype should also map outer T -> String.
            assertEquals(
                mapOf(uParam to "java.lang.Integer"),
                subInner.mapTypeVariables(inner).mapValues { it.value.toTypeString() },
            )

            // TODO(b/588340459): Non-static inner supertype should map outer T -> String.
            assertEquals(emptyMap(), subInnerNoParams.mapTypeVariables(innerNoParams))

            // TODO(b/588340459): Multi-level mapping through Outer<String>.InnerMid should map
            //  B -> java.lang.String rather than leaving out-of-scope Outer.T.
            assertEquals(
                mapOf(bParam to tParam.name()),
                subInnerMid.mapTypeVariables(genericBase).mapValues { it.value.toTypeString() },
            )

            // TODO(b/588340459): Raw non-static inner supertype should erase U -> java.lang.Number
            //  and T -> java.lang.Object.
            assertEquals(emptyMap(), rawInnerSub.mapTypeVariables(inner))

            // TODO(b/588340459): Per JLS 4.8, raw non-static inner intermediate supertype should
            //  erase GenericBase.B -> java.lang.Object.
            assertEquals(
                mapOf(bParam to "java.lang.String"),
                rawInnerMidSub.mapTypeVariables(genericBase).mapValues { it.value.toTypeString() },
            )

            // Static nested classes do not capture enclosing class type parameters.
            assertEquals(
                mapOf(sParam to "java.lang.Integer"),
                subStaticInner.mapTypeVariables(staticInner).mapValues { it.value.toTypeString() },
            )
        }
    }

    @SupportedInputFormats(InputFormat.SIGNATURE, InputFormat.JAVA)
    @Test
    fun `Test mapTypeVariables on unqualified inner supertypes`() {
        runCodebaseTest(
            inputSet(
                java(
                    """
                        package test.pkg;
                        public class Outer<T extends Number> {
                            public class Base<U> {}
                            public class Derived extends Base<String> {}
                            public class DerivedRaw extends Base {}
                            public static class StaticSub extends Outer.Base {
                                public StaticSub(Outer outer) { outer.super(); }
                            }
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class Leaf extends Outer<Integer>.Derived {
                            public Leaf(Outer<Integer> outer) { outer.super(); }
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class SubOuter<S extends Number> extends Outer<S> {
                            public class SubDerived extends Base<String> {}
                        }
                    """
                ),
            ),
            inputSet(
                signature(
                    """
                        // Signature format: 2.0
                        package test.pkg {
                          public class Leaf extends test.pkg.Outer<java.lang.Integer>.Derived {
                          }
                          public class Outer<T extends java.lang.Number> {
                          }
                          public class Outer.Base<U> {
                          }
                          public class Outer.Derived extends test.pkg.Outer.Base<java.lang.String> {
                          }
                          public class Outer.DerivedRaw extends test.pkg.Outer.Base {
                          }
                          public static class Outer.StaticSub extends test.pkg.Outer.Base {
                          }
                          public class SubOuter<S extends java.lang.Number> extends test.pkg.Outer<S> {
                          }
                          public class SubOuter.SubDerived extends test.pkg.Outer.Base<java.lang.String> {
                          }
                        }
                    """
                ),
            ),
        ) {
            val outer = codebase.assertClass("test.pkg.Outer")
            val base = codebase.assertClass("test.pkg.Outer.Base")
            val derived = codebase.assertClass("test.pkg.Outer.Derived")
            val derivedRaw = codebase.assertClass("test.pkg.Outer.DerivedRaw")
            val staticSub = codebase.assertClass("test.pkg.Outer.StaticSub")
            val leaf = codebase.assertClass("test.pkg.Leaf")
            val subDerived = codebase.assertClass("test.pkg.SubOuter.SubDerived")

            val uParam = base.typeParameterList[0]

            // TODO(b/588340459): Unqualified inner supertype should preserve captured Outer.T
            //  (binding T -> T on Derived, T -> Integer on Leaf, and T -> S on SubDerived) while
            //  raw DerivedRaw and StaticSub erase U -> Object and T -> Number.
            assertEquals(
                mapOf(uParam to "java.lang.String"),
                derived.mapTypeVariables(base).mapValues { it.value.toTypeString() },
            )
            assertEquals(
                mapOf(uParam to "java.lang.String"),
                leaf.mapTypeVariables(base).mapValues { it.value.toTypeString() },
            )
            assertEquals(emptyMap(), derivedRaw.mapTypeVariables(base))
            assertEquals(emptyMap(), staticSub.mapTypeVariables(base))
            assertEquals(
                mapOf(uParam to "java.lang.String"),
                subDerived.mapTypeVariables(base).mapValues { it.value.toTypeString() },
            )

            // Keep `outer` referenced for post-fix assertions.
            assertEquals(1, outer.typeParameterList.size)
        }
    }

    @SupportedInputFormats(InputFormat.SIGNATURE, InputFormat.JAVA)
    @Test
    fun `Test mapTypeVariables on 3-level nested and static intermediate supertypes`() {
        runCodebaseTest(
            inputSet(
                java(
                    """
                        package test.pkg;
                        public class GrandOuter<A> {
                            public class Outer<B> {
                                public class Inner<C> {}
                            }
                            public static class StaticOuter<B> {
                                public class Inner<C> {}
                            }
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class SubDeep extends GrandOuter<String>.Outer<Integer>.Inner<Long> {
                            public SubDeep(GrandOuter<String>.Outer<Integer> outer) { outer.super(); }
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class SubStaticIntermediate extends GrandOuter.StaticOuter<Integer>.Inner<Long> {
                            public SubStaticIntermediate(GrandOuter.StaticOuter<Integer> outer) { outer.super(); }
                        }
                    """
                ),
            ),
            inputSet(
                signature(
                    """
                        // Signature format: 2.0
                        package test.pkg {
                          public class GrandOuter<A> {
                          }
                          public class GrandOuter.Outer<B> {
                          }
                          public class GrandOuter.Outer.Inner<C> {
                          }
                          public static class GrandOuter.StaticOuter<B> {
                          }
                          public class GrandOuter.StaticOuter.Inner<C> {
                          }
                          public class SubDeep extends test.pkg.GrandOuter<java.lang.String>.Outer<java.lang.Integer>.Inner<java.lang.Long> {
                          }
                          public class SubStaticIntermediate extends test.pkg.GrandOuter.StaticOuter<java.lang.Integer>.Inner<java.lang.Long> {
                          }
                        }
                    """
                ),
            ),
        ) {
            val inner = codebase.assertClass("test.pkg.GrandOuter.Outer.Inner")
            val staticInner = codebase.assertClass("test.pkg.GrandOuter.StaticOuter.Inner")
            val subDeep = codebase.assertClass("test.pkg.SubDeep")
            val subStaticIntermediate = codebase.assertClass("test.pkg.SubStaticIntermediate")

            val cParam = inner.typeParameterList[0]
            val staticCParam = staticInner.typeParameterList[0]

            // TODO(b/588340459): 3-level non-static nesting should map A -> String, B -> Integer,
            //  and C -> Long; static intermediate should map B -> Integer and C -> Long without A.
            assertEquals(
                mapOf(cParam to "java.lang.Long"),
                subDeep.mapTypeVariables(inner).mapValues { it.value.toTypeString() },
            )
            assertEquals(
                mapOf(staticCParam to "java.lang.Long"),
                subStaticIntermediate.mapTypeVariables(staticInner).mapValues {
                    it.value.toTypeString()
                },
            )
        }
    }

    @SupportedInputFormats(InputFormat.SIGNATURE, InputFormat.JAVA)
    @Test
    fun `Test mapTypeVariables on multi-level array and nested outer type arguments`() {
        runCodebaseTest(
            inputSet(
                java(
                    """
                        package test.pkg;
                        public class GenericBase<T> {}
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class Box<A> {
                            public class Entry {}
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class MidArray<X> extends GenericBase<X[]> {}
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class SubArray extends MidArray<String> {}
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class MidNested<X> extends GenericBase<Box<X>.Entry> {}
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class SubNested extends MidNested<String> {}
                    """
                ),
            ),
            inputSet(
                signature(
                    """
                        // Signature format: 2.0
                        package test.pkg {
                          public class Box<A> {
                          }
                          public class Box.Entry {
                          }
                          public class GenericBase<T> {
                          }
                          public class MidArray<X> extends test.pkg.GenericBase<X[]> {
                          }
                          public class MidNested<X> extends test.pkg.GenericBase<test.pkg.Box<X>.Entry> {
                          }
                          public class SubArray extends test.pkg.MidArray<java.lang.String> {
                          }
                          public class SubNested extends test.pkg.MidNested<java.lang.String> {
                          }
                        }
                    """
                ),
            ),
        ) {
            val genericBase = codebase.assertClass("test.pkg.GenericBase")
            val subArray = codebase.assertClass("test.pkg.SubArray")
            val subNested = codebase.assertClass("test.pkg.SubNested")
            val tParam = genericBase.typeParameterList[0]

            // TODO(b/588340459): Multi-level linking should substitute X -> java.lang.String
            //  inside array types (X[]) and outer class types (Box<X>.Entry).
            assertEquals(
                mapOf(tParam to "X[]"),
                subArray.mapTypeVariables(genericBase).mapValues { it.value.toTypeString() },
            )
            assertEquals(
                mapOf(tParam to "test.pkg.Box<X>.Entry"),
                subNested.mapTypeVariables(genericBase).mapValues { it.value.toTypeString() },
            )
        }
    }

    /**
     * Verify that `mapTypeVariables` propagates rawness across multi-hop enclosing raw supertypes
     * and erases already-recorded inner bindings when an outer enclosing level is raw per JLS 4.8.
     */
    @SupportedInputFormats(InputFormat.SIGNATURE, InputFormat.JAVA)
    @Test
    fun `Test mapTypeVariables on multi-hop raw enclosing supertype`() {
        runCodebaseTest(
            inputSet(
                java(
                    """
                        package test.pkg;
                        public class GenericSuper<X extends Number> {}
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class Outer<T extends Number> {
                            public class BaseNoParam extends GenericSuper<Integer> {}
                            public class Base<U extends CharSequence> extends GenericSuper<Integer> {}
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class MidOuter extends Outer {}
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class SubOuter extends MidOuter {
                            public class SubDerivedNoParam extends BaseNoParam {}
                            public class SubDerived extends Base<String> {}
                        }
                    """
                ),
            ),
            inputSet(
                signature(
                    """
                        // Signature format: 2.0
                        package test.pkg {
                          public class GenericSuper<X extends java.lang.Number> {
                          }
                          public class MidOuter extends test.pkg.Outer {
                          }
                          public class Outer<T extends java.lang.Number> {
                          }
                          public class Outer.Base<U extends java.lang.CharSequence> extends test.pkg.GenericSuper<java.lang.Integer> {
                          }
                          public class Outer.BaseNoParam extends test.pkg.GenericSuper<java.lang.Integer> {
                          }
                          public class SubOuter extends test.pkg.MidOuter {
                          }
                          public class SubOuter.SubDerived extends test.pkg.Outer.Base<java.lang.String> {
                          }
                          public class SubOuter.SubDerivedNoParam extends test.pkg.Outer.BaseNoParam {
                          }
                        }
                    """
                ),
            ),
        ) {
            val genericSuper = codebase.assertClass("test.pkg.GenericSuper")
            val outer = codebase.assertClass("test.pkg.Outer")
            val base = codebase.assertClass("test.pkg.Outer.Base")
            val subDerivedNoParam = codebase.assertClass("test.pkg.SubOuter.SubDerivedNoParam")
            val subDerived = codebase.assertClass("test.pkg.SubOuter.SubDerived")

            val xParam = genericSuper.typeParameterList[0]
            val tParam = outer.typeParameterList[0]
            val uParam = base.typeParameterList[0]

            // TODO(b/588340459): Multi-hop raw enclosing supertype (SubOuter -> MidOuter -> raw
            //  Outer) should propagate rawness and erase X -> Number, U -> CharSequence, and
            //  T -> Number.
            assertEquals(
                mapOf(xParam to "java.lang.Integer"),
                subDerivedNoParam.mapTypeVariables(genericSuper).mapValues {
                    it.value.toTypeString()
                },
            )
            assertNull(subDerived.mapTypeVariables(base)[tParam])
            assertEquals(
                mapOf(xParam to "java.lang.Integer"),
                subDerived.mapTypeVariables(genericSuper).mapValues { it.value.toTypeString() },
            )

            // Keep `uParam` referenced for post-fix assertions.
            assertEquals("U", uParam.name())
        }
    }

    /**
     * Verify that cross-codebase `mapTypeVariables` on an unqualified inner supertype maps the
     * target outer class's type parameters to the receiver's enclosing class type parameters rather
     * than leaking the target codebase's `TypeParameterItem`.
     */
    @SupportedInputFormats(InputFormat.SIGNATURE, InputFormat.JAVA)
    @Test
    fun `Test mapTypeVariables on cross-codebase unqualified inner supertype`() {
        runCodebaseTest(
            inputSet(
                java(
                    """
                        package test.pkg;
                        public class Outer<T extends Number> {
                            public class Base<U> {}
                            public class Derived extends Base<String> {}
                        }
                    """
                ),
            ),
            inputSet(
                signature(
                    """
                        // Signature format: 2.0
                        package test.pkg {
                          public class Outer<T extends java.lang.Number> {
                          }
                          public class Outer.Base<U> {
                          }
                          public class Outer.Derived extends test.pkg.Outer.Base<java.lang.String> {
                          }
                        }
                    """
                ),
            ),
        ) {
            val snapshotCodebase =
                CodebaseSnapshotTaker.takeSnapshot(
                    codebase,
                    definitionVisitorFactory = ::NonFilteringDelegatingVisitor,
                    referenceVisitorFactory = ::NonFilteringDelegatingVisitor,
                    includeDocumentation = false,
                )

            val originalOuter = codebase.assertClass("test.pkg.Outer")
            val originalBase = codebase.assertClass("test.pkg.Outer.Base")
            val snapshotOuter = snapshotCodebase.assertClass("test.pkg.Outer")
            val snapshotDerived = snapshotCodebase.assertClass("test.pkg.Outer.Derived")

            val originalU = originalBase.typeParameterList[0]
            val bindings = snapshotDerived.mapTypeVariables(originalBase)

            // TODO(b/588340459): Cross-codebase unqualified inner supertype should bind
            //  originalOuter.T -> snapshotOuter.T instead of omitting or leaking originalOuter.T.
            assertEquals(
                mapOf(originalU to "java.lang.String"),
                bindings.mapValues { it.value.toTypeString() },
            )

            // Keep `originalOuter` and `snapshotOuter` referenced for post-fix assertions.
            assertEquals(1, originalOuter.typeParameterList.size)
            assertEquals(1, snapshotOuter.typeParameterList.size)
        }
    }
}
