/*
 * Copyright (C) 2023 The Android Open Source Project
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

package com.android.tools.metalava.model.testsuite.methoditem

import com.android.tools.metalava.model.ClassItem
import com.android.tools.metalava.model.ClassTypeItem
import com.android.tools.metalava.model.MethodItem
import com.android.tools.metalava.model.VariableTypeItem
import com.android.tools.metalava.model.VisibilityLevel
import com.android.tools.metalava.model.provider.InputFormat
import com.android.tools.metalava.model.testing.SupportedInputFormats
import com.android.tools.metalava.model.testsuite.memberitem.CommonCopyInheritableItemTest
import com.android.tools.metalava.testing.java
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue
import org.junit.Test

/** Common tests for [MethodItem.duplicate]. */
@SupportedInputFormats(InputFormat.SIGNATURE, InputFormat.JAVA)
class CommonCopyMethodItemTest : CommonCopyInheritableItemTest<MethodItem>() {

    override fun getMember(sourceClassItem: ClassItem) =
        sourceClassItem.assertMethod("method", emptyList())

    override fun copyMember(sourceMemberItem: MethodItem, targetClassItem: ClassItem) =
        sourceMemberItem.duplicate(targetClassItem)

    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `test duplicate creates item in same codebase as target class`() {
        checkDuplicateUsesTargetCodebase(
            sourceFile =
                java(
                    """
                        package test.pkg;
                        public class Source {
                            public void method() {}
                        }
                    """
                ),
            targetFile =
                java(
                    """
                        package test.pkg;
                        public class Target {
                        }
                    """
                ),
        )
    }

    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `test duplicate maps type variables from target codebase`() {
        val sourceFile =
            java(
                """
                    package test.pkg;
                    public class Source<T> {
                        public T method(T t) { return t; }
                    }
                """
            )
        val targetFile =
            java(
                """
                    package test.pkg;
                    public class Target extends Source<String> {
                    }
                """
            )
        runCodebaseTest(
            sourceFile,
        ) {
            val sourceClassItem = codebase.assertClass("test.pkg.Source")
            val original = sourceClassItem.assertMethod("method", listOf("T"))

            runCodebaseTest(
                inputSet(
                    sourceFile,
                    targetFile,
                ),
            ) {
                val targetClassItem = codebase.assertClass("test.pkg.Target")
                val duplicate = original.duplicate(targetClassItem)

                assertEquals("java.lang.String", duplicate.returnType().toTypeString())
                assertEquals(
                    "java.lang.String",
                    duplicate.parameters().single().type().toTypeString(),
                )
            }
        }
    }

    @Test
    fun `test copy method from interface to class uses public visibility`() {
        runCopyTest(
            inputSet(
                signature(
                    """
                        // Signature format: 2.0
                        package test.pkg {
                          public interface Source {
                            method public void method();
                          }
                          public class Target implements test.pkg.Source {
                          }
                        }
                    """
                ),
            ),
            inputSet(
                java(
                    """
                        package test.pkg;

                        import java.io.IOException;

                        public interface Source {
                            void method();
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;

                        public class Target implements Source {}
                    """
                ),
            ),
        ) {
            // Make sure that the visibility level is public.
            assertEquals(VisibilityLevel.PUBLIC, sourceMemberItem.modifiers.getVisibilityLevel())
            assertEquals(VisibilityLevel.PUBLIC, copiedMemberItem.modifiers.getVisibilityLevel())
        }
    }

    @Test
    fun `test copy method from interface to class does not copy default modifier`() {
        runCopyTest(
            inputSet(
                signature(
                    """
                        // Signature format: 2.0
                        package test.pkg {
                          public interface Source {
                            method public default void method();
                          }
                          public class Target implements test.pkg.Source {
                          }
                        }
                    """
                ),
            ),
            inputSet(
                java(
                    """
                        package test.pkg;

                        import java.io.IOException;

                        public interface Source {
                            default void method() {}
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;

                        public class Target implements Source {}
                    """
                ),
            ),
        ) {
            // Make sure that the default modifier is not copied from an interface method to a
            // class.
            assertTrue(sourceMemberItem.modifiers.isDefault())
            assertFalse(copiedMemberItem.modifiers.isDefault())
        }
    }

    @Test
    fun `test copy method from interface to class does copy static modifier`() {
        runCopyTest(
            inputSet(
                signature(
                    """
                        // Signature format: 2.0
                        package test.pkg {
                          public interface Source {
                            method public static void method();
                          }
                          public class Target implements test.pkg.Source {
                          }
                        }
                    """
                ),
            ),
            inputSet(
                java(
                    """
                        package test.pkg;

                        import java.io.IOException;

                        public interface Source {
                            static void method() {}
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;

                        public class Target implements Source {}
                    """
                ),
            ),
        ) {
            // Make sure that the static modifier is copied from an interface method to a class.
            assertTrue(sourceMemberItem.modifiers.isStatic())
            assertTrue(copiedMemberItem.modifiers.isStatic())
        }
    }

    @Test
    fun `test copy non-final method from non-final class to final class does not change final`() {
        runCopyTest(
            inputSet(
                signature(
                    """
                        // Signature format: 2.0
                        package test.pkg {
                          public class Source {
                            method public void method();
                          }
                          public final class Target extends test.pkg.Source {
                          }
                        }
                    """
                ),
            ),
            inputSet(
                java(
                    """
                        package test.pkg;

                        import java.io.IOException;

                        public class Source  {
                            public void method() {}
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;

                        public final class Target extends Source {}
                    """
                ),
            ),
        ) {
            // Make sure that the final modifier is not added to a non-final method copied from a
            // non-final class to a final class.
            assertFalse(sourceClassItem.modifiers.isFinal())
            assertFalse(sourceMemberItem.modifiers.isFinal())
            assertTrue(targetClassItem.modifiers.isFinal())
            assertFalse(copiedMemberItem.modifiers.isFinal())
        }
    }

    @Test
    fun `test copy non deprecated method from non deprecated class to deprecated class treats method as deprecated`() {
        runCopyTest(
            inputSet(
                signature(
                    """
                        // Signature format: 2.0
                        package test.pkg {
                          public class Source {
                            method public void method();
                          }
                          @Deprecated public class Target extends test.pkg.Source {
                          }
                        }
                    """
                ),
            ),
            inputSet(
                java(
                    """
                        package test.pkg;

                        import java.io.IOException;

                        public class Source  {
                            public void method() {}
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;

                        /** @deprecated */
                        @Deprecated
                        public final class Target extends Source {}
                    """
                ),
            ),
        ) {
            // Make sure that the source class and member are not deprecated but the target
            // class is explicitly deprecated.
            sourceClassItem.assertNotDeprecated()
            sourceMemberItem.assertNotDeprecated()
            targetClassItem.assertExplicitlyDeprecated()

            // Make sure that the copied member is implicitly deprecated because it inherits it from
            // the deprecated target class.
            copiedMemberItem.assertImplicitlyDeprecated()
        }
    }

    @Test
    fun `test copy non deprecated method from deprecated class to non deprecated class treats method as deprecated`() {
        runCopyTest(
            inputSet(
                signature(
                    """
                        // Signature format: 2.0
                        package test.pkg {
                          @Deprecated public class Source {
                            method public void method();
                          }
                          public class Target extends test.pkg.Source {
                          }
                        }
                    """
                ),
            ),
            inputSet(
                java(
                    """
                        package test.pkg;

                        import java.io.IOException;

                        /** @deprecated */
                        @Deprecated
                        public class Source  {
                            public void method() {}
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;

                        public final class Target extends Source {}
                    """
                ),
            ),
        ) {
            // Make sure that the source member is implicitly deprecated due to being inside an
            // explicitly deprecated class but the target class is not deprecated at all.
            sourceClassItem.assertExplicitlyDeprecated()
            sourceMemberItem.assertImplicitlyDeprecated()
            targetClassItem.assertNotDeprecated()

            // Make sure that the copied member is not implicitly deprecated because implicit
            // deprecation is ignored when copying.
            copiedMemberItem.assertNotDeprecated()
        }
    }

    @Test
    fun `test copy deprecated method from one class to another keeps method as deprecated`() {
        runCopyTest(
            inputSet(
                signature(
                    """
                        // Signature format: 2.0
                        package test.pkg {
                          public class Source {
                            method @Deprecated public void method();
                          }
                          public class Target extends test.pkg.Source {
                          }
                        }
                    """
                ),
            ),
            inputSet(
                java(
                    """
                        package test.pkg;

                        import java.io.IOException;

                        public class Source  {
                            /** @deprecated */
                            @Deprecated public void method() {}
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;

                        public final class Target extends Source {}
                    """
                ),
            ),
        ) {
            // Make sure that the source class and target class are not deprecated by the source
            // field is explicitly deprecated.
            sourceClassItem.assertNotDeprecated()
            sourceMemberItem.assertExplicitlyDeprecated()
            targetClassItem.assertNotDeprecated()

            // Make sure that the copied member is deprecated as its explicitly deprecated status is
            // copied.
            copiedMemberItem.assertExplicitlyDeprecated()
        }
    }

    @SupportedInputFormats(InputFormat.SIGNATURE)
    @Test
    fun `test duplicate preserves selected api variants`() {
        runCopyTest(
            inputSet(
                signature(
                    """
                        // Signature format: 2.0
                        package test.pkg {
                          public class Source {
                            method public void method();
                          }
                          public class Target extends test.pkg.Source {
                          }
                        }
                    """
                ),
            ),
        ) {
            sourceMemberItem.assertItemApiVariants("ApiVariantSet[main(C)]")
            copiedMemberItem.assertItemApiVariants("ApiVariantSet[main(C)]")
        }
    }

    @Test
    fun `test duplicate maps type variables in throws types`() {
        runCopyTest(
            inputSet(
                signature(
                    """
                        // Signature format: 2.0
                        package test.pkg {
                          public class Source<E extends java.lang.Throwable> {
                            method public void method() throws E;
                          }
                          public class Target extends test.pkg.Source<java.io.IOException> {
                          }
                        }
                    """
                ),
            ),
            inputSet(
                java(
                    """
                        package test.pkg;

                        public class Source<E extends Throwable> {
                            public void method() throws E {}
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;

                        import java.io.IOException;

                        public class Target extends Source<IOException> {}
                    """
                ),
            ),
        ) {
            assertEquals(
                "java.io.IOException",
                copiedMemberItem.throwsTypes().single().toTypeString()
            )
        }
    }

    @Test
    fun `test duplicate maps type variables in method type parameter bounds`() {
        runCodebaseTest(
            inputSet(
                signature(
                    """
                        // Signature format: 2.0
                        package test.pkg {
                          public class Source<T extends java.lang.Number> {
                            method public <U extends T, V extends U> V method(U, V);
                          }
                          public class Target extends test.pkg.Source<java.lang.Integer> {
                          }
                        }
                    """
                ),
            ),
            inputSet(
                java(
                    """
                        package test.pkg;

                        public class Source<T extends Number> {
                            public <U extends T, V extends U> V method(U first, V second) {
                                return second;
                            }
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;

                        public class Target extends Source<Integer> {}
                    """
                ),
            ),
        ) {
            val sourceClass = codebase.assertClass("test.pkg.Source")
            val targetClass = codebase.assertClass("test.pkg.Target")
            val original = sourceClass.assertMethod("method", listOf("U", "V"))
            val duplicate = original.duplicate(targetClass)

            val uParam = duplicate.typeParameterList[0]
            val vParam = duplicate.typeParameterList[1]
            assertEquals("java.lang.Integer", uParam.typeBounds().single().toTypeString())
            val vBound = vParam.typeBounds().single() as VariableTypeItem
            assertSame(uParam, vBound.asTypeParameter)
            assertSame(vParam, (duplicate.returnType() as VariableTypeItem).asTypeParameter)
            assertSame(
                uParam,
                (duplicate.parameters()[0].type() as VariableTypeItem).asTypeParameter,
            )
            assertSame(
                vParam,
                (duplicate.parameters()[1].type() as VariableTypeItem).asTypeParameter,
            )
        }
    }

    @Test
    fun `test duplicate erases array-substituted method type parameter bound`() {
        runCodebaseTest(
            inputSet(
                signature(
                    """
                        // Signature format: 2.0
                        package test.pkg {
                          public class Source<T> {
                            method public <U extends T> void method(U);
                          }
                          public class Target extends test.pkg.Source<java.lang.String[]> {
                          }
                        }
                    """
                ),
            ),
            inputSet(
                java(
                    """
                        package test.pkg;

                        public class Source<T> {
                            public <U extends T> void method(U input) {}
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;

                        public class Target extends Source<String[]> {}
                    """
                ),
            ),
        ) {
            val sourceClass = codebase.assertClass("test.pkg.Source")
            val targetClass = codebase.assertClass("test.pkg.Target")
            val original = sourceClass.assertMethod("method", listOf("U"))
            val duplicate = original.duplicate(targetClass)

            assertEquals(
                "java.lang.Object",
                duplicate.typeParameterList[0].typeBounds().single().toTypeString(),
            )
        }
    }

    @Test
    fun `test duplicate rebinds method type parameter in throws types`() {
        runCopyTest(
            inputSet(
                signature(
                    """
                        // Signature format: 2.0
                        package test.pkg {
                          public class Source<T extends java.lang.Throwable> {
                            method public <E extends T> void method() throws E;
                          }
                          public class Target extends test.pkg.Source<java.io.IOException> {
                          }
                        }
                    """
                ),
            ),
            inputSet(
                java(
                    """
                        package test.pkg;

                        public class Source<T extends Throwable> {
                            public <E extends T> void method() throws E {}
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;

                        import java.io.IOException;

                        public class Target extends Source<IOException> {}
                    """
                ),
            ),
        ) {
            val throwsVar = copiedMemberItem.throwsTypes().single() as VariableTypeItem

            assertEquals(
                "java.io.IOException",
                copiedMemberItem.typeParameterList[0].typeBounds().single().toTypeString(),
            )
            assertSame(copiedMemberItem.typeParameterList[0], throwsVar.asTypeParameter)
        }
    }

    @Test
    fun `test duplicate rebinds f-bounded method type parameter`() {
        runCodebaseTest(
            inputSet(
                signature(
                    """
                        // Signature format: 2.0
                        package test.pkg {
                          public interface Itf<X> {
                          }
                          public class Source<T> {
                            method public <U extends java.lang.Comparable<U> & test.pkg.Itf<T>> void method(U);
                          }
                          public class Target extends test.pkg.Source<java.lang.String> {
                          }
                        }
                    """
                ),
            ),
            inputSet(
                java(
                    """
                        package test.pkg;

                        public interface Itf<X> {}
                    """
                ),
                java(
                    """
                        package test.pkg;

                        public class Source<T> {
                            public <U extends Comparable<U> & Itf<T>> void method(U input) {}
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;

                        public class Target extends Source<String> {}
                    """
                ),
            ),
        ) {
            val sourceClass = codebase.assertClass("test.pkg.Source")
            val targetClass = codebase.assertClass("test.pkg.Target")
            val original = sourceClass.assertMethod("method", listOf("U"))
            val duplicate = original.duplicate(targetClass)

            val bounds = duplicate.typeParameterList[0].typeBounds()
            val comparableBound = bounds[0] as ClassTypeItem
            val comparableArg = comparableBound.arguments.single() as VariableTypeItem

            assertSame(duplicate.typeParameterList[0], comparableArg.asTypeParameter)
            assertEquals("test.pkg.Itf<java.lang.String>", bounds[1].toTypeString())
        }
    }

    @Test
    fun `test duplicate rebinds same-named class type parameter in method type parameter bounds`() {
        runCodebaseTest(
            inputSet(
                signature(
                    """
                        // Signature format: 2.0
                        package test.pkg {
                          public class Source<T extends java.lang.Number> {
                            method public <U extends T> U method(U);
                          }
                          public class Target<T extends java.lang.Number> extends test.pkg.Source<T> {
                          }
                        }
                    """
                ),
            ),
            inputSet(
                java(
                    """
                        package test.pkg;

                        public class Source<T extends Number> {
                            public <U extends T> U method(U input) {
                                return input;
                            }
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;

                        public class Target<T extends Number> extends Source<T> {}
                    """
                ),
            ),
        ) {
            val sourceClass = codebase.assertClass("test.pkg.Source")
            val targetClass = codebase.assertClass("test.pkg.Target")
            val original = sourceClass.assertMethod("method", listOf("U"))
            val duplicate = original.duplicate(targetClass)

            val dupU = duplicate.typeParameterList[0]
            val uBound = dupU.typeBounds().single() as VariableTypeItem

            assertSame(targetClass.typeParameterList[0], uBound.asTypeParameter)
            assertSame(dupU, (duplicate.returnType() as VariableTypeItem).asTypeParameter)
            assertSame(
                dupU,
                (duplicate.parameters().single().type() as VariableTypeItem).asTypeParameter,
            )
        }
    }

    @Test
    fun `test duplicate preserves method type parameter shadowing class type parameter`() {
        runCodebaseTest(
            inputSet(
                signature(
                    """
                        // Signature format: 2.0
                        package test.pkg {
                          public class Source<A extends java.lang.Number, T> {
                            method public <T extends A, U extends T> U method(T, U);
                          }
                          public class Target extends test.pkg.Source<java.lang.Integer, java.lang.String> {
                          }
                        }
                    """
                ),
            ),
            inputSet(
                java(
                    """
                        package test.pkg;

                        public class Source<A extends Number, T> {
                            public <T extends A, U extends T> U method(T first, U second) {
                                return second;
                            }
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;

                        public class Target extends Source<Integer, String> {}
                    """
                ),
            ),
        ) {
            val sourceClass = codebase.assertClass("test.pkg.Source")
            val targetClass = codebase.assertClass("test.pkg.Target")
            val original = sourceClass.assertMethod("method", listOf("T", "U"))
            val duplicate = original.duplicate(targetClass)

            val dupT = duplicate.typeParameterList[0]
            val dupU = duplicate.typeParameterList[1]
            val uBound = dupU.typeBounds().single() as VariableTypeItem

            assertEquals("java.lang.Integer", dupT.typeBounds().single().toTypeString())
            assertSame(dupT, uBound.asTypeParameter)
            assertSame(dupT, (duplicate.parameters()[0].type() as VariableTypeItem).asTypeParameter)
            assertSame(dupU, (duplicate.parameters()[1].type() as VariableTypeItem).asTypeParameter)
            assertSame(dupU, (duplicate.returnType() as VariableTypeItem).asTypeParameter)
        }
    }

    /**
     * Verify that duplicating a method with generic `throws` types re-sorts substituted exceptions
     * into canonical `fullNameComparator` order and deduplicates identical exceptions.
     */
    @Test
    fun `test duplicate sorts and deduplicates substituted throws types`() {
        runCodebaseTest(
            inputSet(
                signature(
                    """
                        // Signature format: 2.0
                        package test.pkg {
                          public class CheckedSuper<E extends java.lang.Throwable> {
                            method public void execute() throws E, java.io.IOException;
                          }
                          public class SubDeduplicated extends test.pkg.CheckedSuper<java.io.IOException> {
                          }
                          public class SubReordered extends test.pkg.CheckedSuper<java.lang.SecurityException> {
                          }
                        }
                    """
                ),
            ),
            inputSet(
                java(
                    """
                        package test.pkg;

                        import java.io.IOException;

                        public class CheckedSuper<E extends Throwable> {
                            public void execute() throws E, IOException {}
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;

                        import java.io.IOException;

                        public class SubDeduplicated extends CheckedSuper<IOException> {}
                    """
                ),
                java(
                    """
                        package test.pkg;

                        public class SubReordered extends CheckedSuper<SecurityException> {}
                    """
                ),
            ),
        ) {
            val superClass = codebase.assertClass("test.pkg.CheckedSuper")
            val reorderedClass = codebase.assertClass("test.pkg.SubReordered")
            val deduplicatedClass = codebase.assertClass("test.pkg.SubDeduplicated")
            val original = superClass.assertMethod("execute", emptyList())

            val dupReordered = original.duplicate(reorderedClass)
            val dupDeduplicated = original.duplicate(deduplicatedClass)

            assertEquals(
                listOf("java.io.IOException", "java.lang.SecurityException"),
                dupReordered.throwsTypes().map { it.toTypeString() },
            )
            assertEquals(
                listOf("java.io.IOException"),
                dupDeduplicated.throwsTypes().map { it.toTypeString() },
            )
        }
    }

    /**
     * Verify that rebinding a duplicated method's own type parameters preserves type-use
     * annotations on references to those rebound type parameters.
     */
    @Test
    fun `test duplicate preserves type-use annotations on rebound method type parameter`() {
        runCodebaseTest(
            inputSet(
                signature(
                    """
                        // Signature format: 5.0
                        package test.pkg {
                          public class Source<T extends java.lang.Number> {
                            method public <U extends T> java.util.List<@test.pkg.TypeUseAnno U> echo(java.util.List<@test.pkg.TypeUseAnno U>);
                          }
                          public class Target extends test.pkg.Source<java.lang.Integer> {
                          }
                          @java.lang.annotation.Target(java.lang.annotation.ElementType.TYPE_USE) public @interface TypeUseAnno {
                          }
                        }
                    """
                ),
            ),
            inputSet(
                java(
                    """
                        package test.pkg;

                        import java.lang.annotation.ElementType;
                        import java.lang.annotation.Target;

                        @Target(ElementType.TYPE_USE)
                        public @interface TypeUseAnno {}
                    """
                ),
                java(
                    """
                        package test.pkg;

                        import java.util.List;

                        public class Source<T extends Number> {
                            public <U extends T> List<@TypeUseAnno U> echo(List<@TypeUseAnno U> input) {
                                return input;
                            }
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;

                        public class Target extends Source<Integer> {}
                    """
                ),
            ),
        ) {
            val sourceClass = codebase.assertClass("test.pkg.Source")
            val targetClass = codebase.assertClass("test.pkg.Target")
            val original = sourceClass.assertMethod("echo", listOf("java.util.List<U>"))
            val duplicate = original.duplicate(targetClass)

            val returnVar =
                (duplicate.returnType() as ClassTypeItem).arguments.single() as VariableTypeItem
            val paramVar =
                (duplicate.parameters().single().type() as ClassTypeItem).arguments.single()
                    as VariableTypeItem

            assertSame(duplicate.typeParameterList[0], returnVar.asTypeParameter)
            assertSame(duplicate.typeParameterList[0], paramVar.asTypeParameter)
            assertEquals(
                listOf("test.pkg.TypeUseAnno"),
                returnVar.modifiers.annotations.map { it.qualifiedName },
            )
            assertEquals(
                listOf("test.pkg.TypeUseAnno"),
                paramVar.modifiers.annotations.map { it.qualifiedName },
            )
        }
    }

    @Test
    fun `test duplicate erases class type variables for raw supertype`() {
        runCodebaseTest(
            inputSet(
                signature(
                    """
                        // Signature format: 2.0
                        package test.pkg {
                          public class Source<T extends java.lang.Number> {
                            method public T method(T);
                          }
                          public class Target extends test.pkg.Source {
                          }
                        }
                    """
                ),
            ),
            inputSet(
                java(
                    """
                        package test.pkg;

                        public class Source<T extends Number> {
                            public T method(T input) { return input; }
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;

                        public class Target extends Source {}
                    """
                ),
            ),
        ) {
            val sourceClass = codebase.assertClass("test.pkg.Source")
            val targetClass = codebase.assertClass("test.pkg.Target")
            val original = sourceClass.assertMethod("method", listOf("T"))
            val duplicate = original.duplicate(targetClass)

            // TODO(b/588340459): Duplicating onto a raw subclass should erase T to
            //  java.lang.Number instead of leaving out-of-scope T.
            assertEquals("T", duplicate.returnType().toTypeString())
            assertEquals("T", duplicate.parameters().single().type().toTypeString())
        }
    }

    @Test
    fun `test duplicate maps outer class type variables for non-static inner supertype`() {
        runCodebaseTest(
            inputSet(
                signature(
                    """
                        // Signature format: 2.0
                        package test.pkg {
                          public class Outer<T> {
                          }
                          public class Outer.Inner {
                            method public T method(T);
                          }
                          public class Target extends test.pkg.Outer<java.lang.String>.Inner {
                          }
                        }
                    """
                ),
            ),
            inputSet(
                java(
                    """
                        package test.pkg;

                        public class Outer<T> {
                            public class Inner {
                                public T method(T input) { return input; }
                            }
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;

                        public class Target extends Outer<String>.Inner {
                            public Target(Outer<String> outer) { outer.super(); }
                        }
                    """
                ),
            ),
        ) {
            val sourceClass = codebase.assertClass("test.pkg.Outer.Inner")
            val targetClass = codebase.assertClass("test.pkg.Target")
            val original = sourceClass.assertMethod("method", listOf("T"))
            val duplicate = original.duplicate(targetClass)

            // TODO(b/588340459): Duplicating from a non-static inner superclass should map outer
            //  type parameter T to java.lang.String instead of leaving out-of-scope T.
            assertEquals("T", duplicate.returnType().toTypeString())
            assertEquals("T", duplicate.parameters().single().type().toTypeString())
        }
    }

    @Test
    fun `test duplicate preserves outer type variable on unqualified inner supertype`() {
        runCodebaseTest(
            inputSet(
                signature(
                    """
                        // Signature format: 5.0
                        package test.pkg {
                          public class Outer<T extends java.lang.Number> {
                          }
                          public class Outer.Base<U> {
                            method public java.util.List<@test.pkg.TypeUseAnno T> getList();
                            method public T getT();
                            method public U getU();
                          }
                          public class Outer.Derived extends test.pkg.Outer.Base<java.lang.String> {
                          }
                          public class Outer.DerivedRaw extends test.pkg.Outer.Base {
                          }
                          @java.lang.annotation.Target(java.lang.annotation.ElementType.TYPE_USE) public @interface TypeUseAnno {
                          }
                        }
                    """
                ),
            ),
            inputSet(
                java(
                    """
                        package test.pkg;

                        import java.lang.annotation.ElementType;
                        import java.lang.annotation.Target;

                        @Target(ElementType.TYPE_USE)
                        public @interface TypeUseAnno {}
                    """
                ),
                java(
                    """
                        package test.pkg;

                        import java.util.List;

                        public class Outer<T extends Number> {
                            public class Base<U> {
                                public List<@TypeUseAnno T> getList() { return null; }
                                public T getT() { return null; }
                                public U getU() { return null; }
                            }
                            public class Derived extends Base<String> {}
                            public class DerivedRaw extends Base {}
                        }
                    """
                ),
            ),
        ) {
            val outer = codebase.assertClass("test.pkg.Outer")
            val base = codebase.assertClass("test.pkg.Outer.Base")
            val derived = codebase.assertClass("test.pkg.Outer.Derived")
            val derivedRaw = codebase.assertClass("test.pkg.Outer.DerivedRaw")

            val getList = base.assertMethod("getList", emptyList())
            val getT = base.assertMethod("getT", emptyList())
            val getU = base.assertMethod("getU", emptyList())

            val dupDerivedGetList = getList.duplicate(derived)
            val dupDerivedListArg =
                (dupDerivedGetList.returnType() as ClassTypeItem).arguments.single()
                    as VariableTypeItem
            val dupDerivedGetT = getT.duplicate(derived)
            val dupDerivedGetU = getU.duplicate(derived)
            assertSame(outer.typeParameterList[0], dupDerivedListArg.asTypeParameter)
            assertEquals(
                listOf("test.pkg.TypeUseAnno"),
                dupDerivedListArg.modifiers.annotations.map { it.qualifiedName },
            )
            assertSame(
                outer.typeParameterList[0],
                (dupDerivedGetT.returnType() as VariableTypeItem).asTypeParameter,
            )
            assertEquals(
                getT.returnType().modifiers.nullability,
                dupDerivedGetT.returnType().modifiers.nullability,
            )
            assertEquals("java.lang.String", dupDerivedGetU.returnType().toTypeString())

            val dupRawGetT = getT.duplicate(derivedRaw)
            val dupRawGetU = getU.duplicate(derivedRaw)

            // TODO(b/588340459): Raw inner supertype should erase T -> java.lang.Number and
            //  U -> java.lang.Object while parameterized unqualified Derived preserves Outer.T.
            assertEquals("T", dupRawGetT.returnType().toTypeString())
            assertEquals("U", dupRawGetU.returnType().toTypeString())
        }
    }
}
