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

package com.android.tools.metalava.model.testsuite

import com.android.tools.metalava.model.AnnotationItem
import com.android.tools.metalava.model.Codebase
import com.android.tools.metalava.model.JAVA_LANG_DEPRECATED
import com.android.tools.metalava.model.ModifierList
import com.android.tools.metalava.model.MutableModifierList
import com.android.tools.metalava.model.VisibilityLevel
import com.android.tools.metalava.model.createImmutableModifiers
import com.android.tools.metalava.model.createMutableModifiers
import com.android.tools.metalava.model.provider.InputFormat
import com.android.tools.metalava.model.testing.SupportedInputFormats
import com.android.tools.metalava.reporter.FileLocation
import com.android.tools.metalava.testing.java
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Test

/** Tests [ModifierList] and [MutableModifierList] functionality. */
@SupportedInputFormats(InputFormat.SIGNATURE, InputFormat.JAVA)
class CommonModifierListTest : BaseModelTest() {

    /** Just creates a basic [Codebase] for the test to use. */
    private fun runWithCodebase(body: CodebaseContext.() -> Unit) {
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
                    public class Foo {
                        private Foo() {}
                    }
                """
            ),
            test = body,
        )
    }

    @Test
    fun `test equals() of empty modifiers`() {
        runWithCodebase {
            val annotation = AnnotationItem.createMarkerAnnotation(codebase, JAVA_LANG_DEPRECATED)!!

            // Create an empty set of modifiers
            val modifiers = createMutableModifiers(VisibilityLevel.PUBLIC)

            // Create another empty set of modifiers.
            val anotherModifiers = createMutableModifiers(VisibilityLevel.PUBLIC)

            // They compare equal both directly and in their string representation.
            assertEquals(modifiers, anotherModifiers, message = "modifiers before")
            assertEquals(
                modifiers.toString(),
                anotherModifiers.toString(),
                message = "modifiers string representation before"
            )

            // Now add and remove an annotation, after which it should still be empty.
            anotherModifiers.apply {
                // Add and remove the annotations in separate mutations as otherwise it is just
                // testing the standard List behavior.
                mutateAnnotations { add(annotation) }
                mutateAnnotations { remove(annotation) }
            }

            // They should still compare equal both directly and in their string representation but
            // they do not.
            // TODO(b/356548977): Fix this.
            assertEquals(modifiers, anotherModifiers, message = "modifiers")
            assertEquals(
                modifiers.toString(),
                anotherModifiers.toString(),
                message = "modifiers string representation"
            )
        }
    }

    @Test
    fun `test toString()`() {
        runWithCodebase {
            val annotation =
                AnnotationItem.createAttributesLazily(
                    codebase,
                    FileLocation.UNKNOWN,
                    JAVA_LANG_DEPRECATED
                ) {
                    emptyList()
                }!!
            val modifiers =
                createImmutableModifiers(
                    visibility = VisibilityLevel.PUBLIC,
                    annotations = listOf(annotation),
                )
            assertEquals(
                "ModifierList(flags = [public], annotations = [@java.lang.Deprecated])",
                modifiers.toString()
            )
        }
    }

    @Test
    fun `test equivalentTo()`() {
        assertTrue {
            createImmutableModifiers(VisibilityLevel.PUBLIC)
                .equivalentTo(null, createImmutableModifiers(VisibilityLevel.PUBLIC))
        }
        assertFalse {
            createImmutableModifiers(VisibilityLevel.PRIVATE)
                .equivalentTo(null, createImmutableModifiers(VisibilityLevel.PUBLIC))
        }
    }

    @Test
    fun `test equivalentTo() with implied final and deprecated on method`() {
        runCodebaseTest(
            inputSet(
                signature(
                    """
                        // Signature format: 2.0
                        package test.pkg {
                          public class Base {
                            method public void foo();
                          }
                          @Deprecated public final class DeprecatedFinalSub extends test.pkg.Base {
                            method @Deprecated public final void foo();
                          }
                          @Deprecated public class DeprecatedOuter {
                          }
                          public final class DeprecatedOuter.ImplicitlyDeprecatedFinalSub extends test.pkg.Base {
                            method @Deprecated public final void foo();
                          }
                          @Deprecated public class DeprecatedSub extends test.pkg.Base {
                            method @Deprecated public void foo();
                          }
                          public final class FinalSub extends test.pkg.Base {
                            method public final void foo();
                          }
                        }
                    """
                ),
            ),
            inputSet(
                java(
                    """
                        package test.pkg;
                        public class Base {
                            public void foo() {}
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public final class FinalSub extends Base {
                            @Override
                            public final void foo() {}
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        @Deprecated
                        public class DeprecatedSub extends Base {
                            @Deprecated
                            @Override
                            public void foo() {}
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        @Deprecated
                        public final class DeprecatedFinalSub extends Base {
                            @Deprecated
                            @Override
                            public final void foo() {}
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        @Deprecated
                        public class DeprecatedOuter {
                            public final class ImplicitlyDeprecatedFinalSub extends Base {
                                @Deprecated
                                @Override
                                public final void foo() {}
                            }
                        }
                    """
                ),
            ),
        ) {
            val baseFoo = codebase.assertClass("test.pkg.Base").assertMethod("foo", emptyList())
            val finalSubFoo =
                codebase.assertClass("test.pkg.FinalSub").assertMethod("foo", emptyList())
            val deprecatedSubFoo =
                codebase.assertClass("test.pkg.DeprecatedSub").assertMethod("foo", emptyList())
            val deprecatedFinalSub = codebase.assertClass("test.pkg.DeprecatedFinalSub")
            val deprecatedFinalSubFoo = deprecatedFinalSub.assertMethod("foo", emptyList())
            val implicitlyDeprecatedFinalSubFoo =
                codebase
                    .assertClass("test.pkg.DeprecatedOuter.ImplicitlyDeprecatedFinalSub")
                    .assertMethod("foo", emptyList())

            val plainPublic = createImmutableModifiers(VisibilityLevel.PUBLIC)
            val finalPublic =
                createMutableModifiers(VisibilityLevel.PUBLIC)
                    .apply { setFinal(true) }
                    .toImmutable()
            val deprecatedPublic =
                createMutableModifiers(VisibilityLevel.PUBLIC)
                    .apply { setDeprecated(true) }
                    .toImmutable()
            val deprecatedFinalPublic =
                createMutableModifiers(VisibilityLevel.PUBLIC)
                    .apply {
                        setFinal(true)
                        setDeprecated(true)
                    }
                    .toImmutable()
            val deprecatedFinalSyncPublic =
                createMutableModifiers(VisibilityLevel.PUBLIC)
                    .apply {
                        setFinal(true)
                        setDeprecated(true)
                        setSynchronized(true)
                    }
                    .toImmutable()
            val deprecatedFinalProtected =
                createMutableModifiers(VisibilityLevel.PROTECTED)
                    .apply {
                        setFinal(true)
                        setDeprecated(true)
                    }
                    .toImmutable()

            // Single implied flags are equivalent to plainPublic only when implied by the class.
            assertTrue(finalPublic.equivalentTo(finalSubFoo, plainPublic))
            assertFalse(deprecatedPublic.equivalentTo(finalSubFoo, plainPublic))
            assertFalse(deprecatedFinalPublic.equivalentTo(finalSubFoo, plainPublic))

            assertTrue(deprecatedPublic.equivalentTo(deprecatedSubFoo, plainPublic))
            assertFalse(finalPublic.equivalentTo(deprecatedSubFoo, plainPublic))
            assertFalse(deprecatedFinalPublic.equivalentTo(deprecatedSubFoo, plainPublic))

            // Neither implied on a plain class or with null / non-method owner.
            assertFalse(finalPublic.equivalentTo(baseFoo, plainPublic))
            assertFalse(deprecatedPublic.equivalentTo(baseFoo, plainPublic))
            assertFalse(deprecatedFinalPublic.equivalentTo(baseFoo, plainPublic))
            assertFalse(deprecatedFinalPublic.equivalentTo(owner = null, plainPublic))
            assertFalse(deprecatedFinalPublic.equivalentTo(deprecatedFinalSub, plainPublic))

            // Asymmetry: implied flags only match when set on `this`, not on `other`.
            assertFalse(plainPublic.equivalentTo(deprecatedFinalSubFoo, finalPublic))
            assertFalse(plainPublic.equivalentTo(deprecatedFinalSubFoo, deprecatedPublic))
            assertFalse(plainPublic.equivalentTo(deprecatedFinalSubFoo, deprecatedFinalPublic))
            assertFalse(finalPublic.equivalentTo(deprecatedFinalSubFoo, deprecatedPublic))
            assertFalse(deprecatedPublic.equivalentTo(deprecatedFinalSubFoo, finalPublic))

            // An additional significant difference (visibility) prevents equivalence.
            assertFalse(deprecatedFinalProtected.equivalentTo(deprecatedFinalSubFoo, plainPublic))

            // Single implied flags on a @Deprecated final class.
            assertTrue(finalPublic.equivalentTo(deprecatedFinalSubFoo, plainPublic))
            assertTrue(deprecatedPublic.equivalentTo(deprecatedFinalSubFoo, plainPublic))

            // Combined final + @Deprecated implied by containing class (direct and via enclosing
            // deprecated class), with and without insignificant modifiers.
            // TODO(b/319838410): These should all be true because both final and deprecated are
            // implied by the containing class.
            assertFalse(deprecatedFinalPublic.equivalentTo(deprecatedFinalSubFoo, plainPublic))
            assertFalse(
                deprecatedFinalPublic.equivalentTo(implicitlyDeprecatedFinalSubFoo, plainPublic)
            )
            assertFalse(deprecatedFinalSyncPublic.equivalentTo(deprecatedFinalSubFoo, plainPublic))

            if (inputFormat == InputFormat.SIGNATURE) {
                // Verify parsed signature models retain both modifiers on the method itself.
                assertTrue(deprecatedFinalSubFoo.modifiers.isFinal)
                assertTrue(deprecatedFinalSubFoo.modifiers.isDeprecated)

                // TODO(b/319838410): Should be true because both final and deprecated are implied
                // by DeprecatedFinalSub.
                assertFalse(
                    deprecatedFinalSubFoo.modifiers.equivalentTo(
                        deprecatedFinalSubFoo,
                        baseFoo.modifiers,
                    )
                )
            }
        }
    }

    @Test
    fun `test makeEquivalentTo for significant modifier`() {
        fun runTest(base: Boolean, other: Boolean) {
            val baseModifiers = createMutableModifiers(VisibilityLevel.PUBLIC)
            baseModifiers.setFinal(base)
            val otherModifiers = createMutableModifiers(VisibilityLevel.PUBLIC)
            otherModifiers.setFinal(other)

            baseModifiers.makeEquivalentTo(otherModifiers.toImmutable())
            assertTrue(baseModifiers.equivalentTo(owner = null, otherModifiers))
            // Final is significant to equivalence, so after makeEquivalentTo the value should be
            // switched to the value from other.
            assertEquals(baseModifiers.isFinal, other)
        }

        runTest(base = true, other = true)
        runTest(base = true, other = false)
        runTest(base = false, other = true)
        runTest(base = false, other = false)
    }

    @Test
    fun `test makeEquivalentTo for insignificant modifier`() {
        fun runTest(base: Boolean, other: Boolean) {
            val baseModifiers = createMutableModifiers(VisibilityLevel.PUBLIC)
            baseModifiers.setActual(base)
            val otherModifiers = createMutableModifiers(VisibilityLevel.PUBLIC)
            otherModifiers.setActual(other)

            // Actual is not significant to equivalence, so after makeEquivalentTo the value should
            // be unchanged from the original base.
            baseModifiers.makeEquivalentTo(otherModifiers.toImmutable())
            assertTrue(baseModifiers.equivalentTo(owner = null, otherModifiers))
            assertEquals(baseModifiers.isActual, base)
        }

        runTest(base = true, other = true)
        runTest(base = true, other = false)
        runTest(base = false, other = true)
        runTest(base = false, other = false)
    }

    @Test
    fun `test makeEquivalentTo for visibility`() {
        val baseModifiers = createMutableModifiers(VisibilityLevel.PUBLIC)
        val otherModifiers = createMutableModifiers(VisibilityLevel.PROTECTED)

        baseModifiers.makeEquivalentTo(otherModifiers.toImmutable())
        assertTrue(baseModifiers.equivalentTo(owner = null, otherModifiers))
        // Visibility is significant to equivalence, so after makeEquivalentTo the value should be
        // changed to the visibility from other.
        assertEquals(baseModifiers.visibilityLevel, VisibilityLevel.PROTECTED)
    }
}
