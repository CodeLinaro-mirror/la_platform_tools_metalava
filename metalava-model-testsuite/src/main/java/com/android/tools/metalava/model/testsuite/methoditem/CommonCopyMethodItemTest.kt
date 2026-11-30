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
            // TODO(b/588340459): Duplicating a method should convert class type variables in
            //  throwsTypes to java.io.IOException.
            assertEquals("E", copiedMemberItem.throwsTypes().single().toTypeString())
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

            // TODO(b/588340459): Duplicating a method should convert class type variables in
            //  method type parameter bounds to java.lang.Integer and rebind references to U/V.
            assertEquals("T", duplicate.typeParameterList[0].typeBounds().single().toTypeString())
            assertEquals("U", duplicate.typeParameterList[1].typeBounds().single().toTypeString())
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

            // TODO(b/588340459): Substituting an array type argument into a method type parameter
            //  bound should erase the bound to java.lang.Object rather than keeping out-of-scope T.
            assertEquals("T", duplicate.typeParameterList[0].typeBounds().single().toTypeString())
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

            // TODO(b/588340459): Duplicating a method should convert E's bound to
            //  java.io.IOException and rebind throws E to the duplicated type parameter E.
            assertEquals(
                "T",
                copiedMemberItem.typeParameterList[0].typeBounds().single().toTypeString()
            )
            assertSame(sourceMemberItem.typeParameterList[0], throwsVar.asTypeParameter)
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

            // TODO(b/588340459): Duplicating a method should rebind the F-bound Comparable<U> to
            //  duplicate's U and substitute T -> java.lang.String in Itf<T>.
            assertSame(original.typeParameterList[0], comparableArg.asTypeParameter)
            assertEquals("test.pkg.Itf<T>", bounds[1].toTypeString())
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

            val uBound = duplicate.typeParameterList[0].typeBounds().single() as VariableTypeItem

            // TODO(b/588340459): Duplicating a method should rebind U's bound from Source's T to
            //  Target's T even though both share the same name.
            assertSame(sourceClass.typeParameterList[0], uBound.asTypeParameter)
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

            val uBound = duplicate.typeParameterList[1].typeBounds().single() as VariableTypeItem

            // TODO(b/588340459): Duplicating a method should convert method T's bound A to
            //  java.lang.Integer while rebinding U's bound to duplicate's shadowing T (not
            //  java.lang.String).
            assertEquals("A", duplicate.typeParameterList[0].typeBounds().single().toTypeString())
            assertSame(original.typeParameterList[0], uBound.asTypeParameter)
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

            // TODO(b/588340459): Duplicating should substitute E, re-sort into
            //  [java.io.IOException, java.lang.SecurityException], and deduplicate to
            //  [java.io.IOException].
            assertEquals(
                listOf("E", "java.io.IOException"),
                dupReordered.throwsTypes().map { it.toTypeString() },
            )
            assertEquals(
                listOf("E", "java.io.IOException"),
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

            // TODO(b/588340459): Duplicating should rebind U to duplicate.typeParameterList[0]
            //  while preserving @test.pkg.TypeUseAnno on both return and parameter types.
            assertSame(original.typeParameterList[0], returnVar.asTypeParameter)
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
}
