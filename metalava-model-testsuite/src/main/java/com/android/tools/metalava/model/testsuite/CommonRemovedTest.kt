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

package com.android.tools.metalava.model.testsuite

import com.android.tools.metalava.model.SelectableItem
import com.android.tools.metalava.model.api.ApiSurfaceRules
import com.android.tools.metalava.model.api.SelectedApi
import com.android.tools.metalava.model.api.SurfaceSelectionRule
import com.android.tools.metalava.model.api.flags.ApiFlag
import com.android.tools.metalava.model.api.flags.ApiFlagAction
import com.android.tools.metalava.model.api.flags.ApiFlags
import com.android.tools.metalava.model.api.surface.ApiSurfaces
import com.android.tools.metalava.model.provider.InputFormat
import com.android.tools.metalava.model.testing.SupportedInputFormats
import com.android.tools.metalava.testing.KnownSourceFiles
import com.android.tools.metalava.testing.java
import com.android.tools.metalava.testing.signature
import kotlin.test.assertEquals
import org.junit.Test

/** Common tests for verifying the behavior of configured removed annotations. */
@SupportedInputFormats(InputFormat.JAVA, InputFormat.SIGNATURE)
class CommonRemovedTest : BaseModelTest() {

    private val removedAnnotationSource =
        java(
            """
                package test.pkg;

                import java.lang.annotation.Retention;
                import java.lang.annotation.RetentionPolicy;

                @Retention(RetentionPolicy.SOURCE)
                @interface Removed {}
            """
        )

    private fun createApiSurfaceRules(): ApiSurfaceRules {
        val apiSurfaces = ApiSurfaces.create()
        val rulesByName = mapOf("main" to listOf(SurfaceSelectionRule.unannotated))
        val variantRules =
            listOf(
                SurfaceSelectionRule.createAnnotationRule(
                    "test.pkg.Removed",
                    effect = SurfaceSelectionRule.Effect.REMOVED,
                ),
            )
        return ApiSurfaceRules(apiSurfaces, rulesByName, variantRules)
    }

    /**
     * Assert that [SelectableItem.selectedApi]'s [SelectedApi.hasRemovedAnnotation] equals
     * [expected].
     */
    private fun SelectableItem.assertHasRemovedAnnotation(expected: Boolean) {
        assertEquals(
            expected,
            selectedApi.hasRemovedAnnotation(),
            message = "$this hasRemovedAnnotation()",
        )
    }

    @Test
    fun `Test class annotated with configured removed annotation is marked as removed`() {
        runCodebaseTest(
            inputSet(
                removedAnnotationSource,
                java(
                    """
                        package test.pkg;

                        @Removed
                        public class Foo {
                            public void method() {}
                        }
                    """
                ),
            ),
            inputSet(
                // Split Foo across two signature files to test merging an existing @ForRemoval
                // class.
                signature(
                    "first.txt",
                    """
                        // Signature format: 2.0
                        package test.pkg {
                          @ForRemoval public class Foo {
                            ctor public Foo();
                          }
                        }
                    """,
                ),
                signature(
                    "second.txt",
                    """
                        // Signature format: 2.0
                        package test.pkg {
                          @ForRemoval public class Foo {
                            method public void method();
                          }
                        }
                    """,
                ),
            ),
            testFixture = TestFixture(apiSurfaceRules = createApiSurfaceRules()),
        ) {
            val fooClass = codebase.assertClass("test.pkg.Foo")

            // Ensure that the synthetic @ForRemoval annotation from signature files is not retained
            // in the class's annotations, even when the class is merged across multiple files.
            val expectedAnnotations =
                if (inputFormat == InputFormat.SIGNATURE) emptyList()
                else listOf("test.pkg.Removed")
            assertEquals(expectedAnnotations, fooClass.annotationNames())
            fooClass.assertHasRemovedAnnotation(true)
            fooClass.assertItemApiVariants(
                "ApiVariantSet[main(R)]",
                message = "Foo should be removed",
            )
            val method = fooClass.assertMethod("method", emptyList())
            method.assertHasRemovedAnnotation(false)

            // TODO(b/571827848): checkForExistingClass sets currentClassApiVariant to
            //   currentApiVariant without checking @ForRemoval, so Foo.method() in second.txt is
            //   placed in main(C) instead of main(R).
            val expectedMethodVariants =
                if (inputFormat == InputFormat.SIGNATURE) "ApiVariantSet[main(C)]"
                else "ApiVariantSet[main(R)]"
            method.assertItemApiVariants(
                expectedMethodVariants,
                message = "Foo.method() should be removed",
            )
        }
    }

    @Test
    fun `Test items annotated with configured removed annotation and FlaggedApi`() {
        runCodebaseTest(
            inputSet(
                removedAnnotationSource,
                KnownSourceFiles.flaggedApiSource,
                java(
                    """
                        package test.pkg;

                        import android.annotation.FlaggedApi;

                        @Removed
                        @FlaggedApi("test.pkg.flags.finalized_flag")
                        public class FinalizedRemovedClass {
                            public void method() {}
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;

                        import android.annotation.FlaggedApi;

                        @Removed
                        @FlaggedApi("test.pkg.flags.kept_flag")
                        public class KeptRemovedClass {
                            public void method() {}
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;

                        import android.annotation.FlaggedApi;

                        @Removed
                        @FlaggedApi("test.pkg.flags.reverted_flag")
                        public class RevertedRemovedClass {
                            public void method() {}
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;

                        import android.annotation.FlaggedApi;

                        public class Foo {
                            @Removed
                            @FlaggedApi("test.pkg.flags.finalized_flag")
                            public void finalizedRemovedMethod() {}

                            @Removed
                            @FlaggedApi("test.pkg.flags.kept_flag")
                            public void keptRemovedMethod() {}

                            @Removed
                            @FlaggedApi("test.pkg.flags.reverted_flag")
                            public void revertedRemovedMethod() {}

                            @Removed
                            @FlaggedApi("test.pkg.flags.finalized_flag")
                            public int finalizedRemovedField;

                            @Removed
                            @FlaggedApi("test.pkg.flags.kept_flag")
                            public int keptRemovedField;

                            @Removed
                            @FlaggedApi("test.pkg.flags.reverted_flag")
                            public int revertedRemovedField;
                        }
                    """
                ),
            ),
            inputSet(
                signature(
                    """
                        // Signature format: 2.0
                        package test.pkg {
                          @ForRemoval @FlaggedApi("test.pkg.flags.finalized_flag") public class FinalizedRemovedClass {
                            ctor public FinalizedRemovedClass();
                            method public void method();
                          }
                          @ForRemoval @FlaggedApi("test.pkg.flags.kept_flag") public class KeptRemovedClass {
                            ctor public KeptRemovedClass();
                            method public void method();
                          }
                          @ForRemoval @FlaggedApi("test.pkg.flags.reverted_flag") public class RevertedRemovedClass {
                            ctor public RevertedRemovedClass();
                            method public void method();
                          }
                          public class Foo {
                            ctor public Foo();
                            method @ForRemoval @FlaggedApi("test.pkg.flags.finalized_flag") public void finalizedRemovedMethod();
                            method @ForRemoval @FlaggedApi("test.pkg.flags.kept_flag") public void keptRemovedMethod();
                            method @ForRemoval @FlaggedApi("test.pkg.flags.reverted_flag") public void revertedRemovedMethod();
                            field @ForRemoval @FlaggedApi("test.pkg.flags.finalized_flag") public int finalizedRemovedField;
                            field @ForRemoval @FlaggedApi("test.pkg.flags.kept_flag") public int keptRemovedField;
                            field @ForRemoval @FlaggedApi("test.pkg.flags.reverted_flag") public int revertedRemovedField;
                          }
                        }
                    """
                ),
            ),
            testFixture =
                TestFixture(
                    apiSurfaceRules = createApiSurfaceRules(),
                    apiFlags =
                        ApiFlags(
                            listOf(
                                ApiFlag("test.pkg.flags.finalized_flag", ApiFlagAction.FINALIZE),
                                ApiFlag("test.pkg.flags.kept_flag", ApiFlagAction.KEEP),
                                ApiFlag("test.pkg.flags.reverted_flag", ApiFlagAction.REVERT),
                            )
                        ),
                ),
        ) {
            val finalizedRemovedClass = codebase.assertClass("test.pkg.FinalizedRemovedClass")
            finalizedRemovedClass.assertHasRemovedAnnotation(true)
            finalizedRemovedClass.assertItemApiVariants(
                "ApiVariantSet[main(R)]",
                message = "FinalizedRemovedClass should be removed",
            )
            finalizedRemovedClass.assertMethod("method", emptyList()).let { method ->
                method.assertHasRemovedAnnotation(false)
                method.assertItemApiVariants(
                    "ApiVariantSet[main(R)]",
                    message = "FinalizedRemovedClass.method() should be removed",
                )
            }

            val keptRemovedClass = codebase.assertClass("test.pkg.KeptRemovedClass")
            keptRemovedClass.assertHasRemovedAnnotation(true)
            keptRemovedClass.assertItemApiVariants(
                "ApiVariantSet[main(C)]",
                message = "KeptRemovedClass should be in main(C)",
            )
            keptRemovedClass.assertMethod("method", emptyList()).let { method ->
                method.assertHasRemovedAnnotation(false)
                method.assertItemApiVariants(
                    "ApiVariantSet[main(C)]",
                    message = "KeptRemovedClass.method() should be in main(C)",
                )
            }

            val revertedRemovedClass = codebase.assertClass("test.pkg.RevertedRemovedClass")
            revertedRemovedClass.assertHasRemovedAnnotation(true)
            revertedRemovedClass.assertItemApiVariants(
                "ApiVariantSet[main(C)]",
                message = "RevertedRemovedClass should be in main(C)",
            )
            revertedRemovedClass.assertMethod("method", emptyList()).let { method ->
                method.assertHasRemovedAnnotation(false)
                method.assertItemApiVariants(
                    "ApiVariantSet[main(C)]",
                    message = "RevertedRemovedClass.method() should be in main(C)",
                )
            }

            val fooClass = codebase.assertClass("test.pkg.Foo")
            fooClass.assertHasRemovedAnnotation(false)
            fooClass.assertItemApiVariants(
                "ApiVariantSet[main(C)]",
                message = "Foo should be in main(C)",
            )
            fooClass.assertMethod("finalizedRemovedMethod", emptyList()).let { method ->
                method.assertHasRemovedAnnotation(true)
                method.assertItemApiVariants(
                    "ApiVariantSet[main(R)]",
                    message = "Foo.finalizedRemovedMethod() should be removed",
                )
            }
            fooClass.assertMethod("keptRemovedMethod", emptyList()).let { method ->
                method.assertHasRemovedAnnotation(true)
                method.assertItemApiVariants(
                    "ApiVariantSet[main(C)]",
                    message = "Foo.keptRemovedMethod() should be in main(C)",
                )
            }
            fooClass.assertMethod("revertedRemovedMethod", emptyList()).let { method ->
                method.assertHasRemovedAnnotation(true)
                method.assertItemApiVariants(
                    "ApiVariantSet[main(C)]",
                    message = "Foo.revertedRemovedMethod() should be in main(C)",
                )
            }
            fooClass.assertField("finalizedRemovedField").let { field ->
                field.assertHasRemovedAnnotation(true)
                field.assertItemApiVariants(
                    "ApiVariantSet[main(R)]",
                    message = "Foo.finalizedRemovedField should be removed",
                )
            }
            fooClass.assertField("keptRemovedField").let { field ->
                field.assertHasRemovedAnnotation(true)
                field.assertItemApiVariants(
                    "ApiVariantSet[main(C)]",
                    message = "Foo.keptRemovedField should be in main(C)",
                )
            }
            fooClass.assertField("revertedRemovedField").let { field ->
                field.assertHasRemovedAnnotation(true)
                field.assertItemApiVariants(
                    "ApiVariantSet[main(C)]",
                    message = "Foo.revertedRemovedField should be in main(C)",
                )
            }
        }
    }

    @Test
    fun `Test items annotated with configured removed annotation and FlaggedApi with no ApiFlags`() {
        runCodebaseTest(
            inputSet(
                removedAnnotationSource,
                KnownSourceFiles.flaggedApiSource,
                java(
                    """
                        package test.pkg;

                        import android.annotation.FlaggedApi;

                        @Removed
                        @FlaggedApi("test.pkg.flags.flag")
                        public class Foo {
                            public void method() {}
                        }
                    """
                ),
            ),
            inputSet(
                signature(
                    """
                        // Signature format: 2.0
                        package test.pkg {
                          @ForRemoval @FlaggedApi("test.pkg.flags.flag") public class Foo {
                            ctor public Foo();
                            method public void method();
                          }
                        }
                    """
                ),
            ),
            testFixture = TestFixture(apiSurfaceRules = createApiSurfaceRules()),
        ) {
            val fooClass = codebase.assertClass("test.pkg.Foo")
            fooClass.assertHasRemovedAnnotation(true)
            fooClass.assertItemApiVariants(
                "ApiVariantSet[main(C)]",
                message = "Foo should be in main(C)",
            )
            fooClass.assertMethod("method", emptyList()).let { method ->
                method.assertHasRemovedAnnotation(false)
                method.assertItemApiVariants(
                    "ApiVariantSet[main(C)]",
                    message = "Foo.method() should be in main(C)",
                )
            }
        }
    }

    @Test
    fun `Test re-declared classes annotated with configured removed annotation and FlaggedApi`() {
        runCodebaseTest(
            inputSet(
                removedAnnotationSource,
                KnownSourceFiles.flaggedApiSource,
                java(
                    """
                        package test.pkg;

                        import android.annotation.FlaggedApi;

                        @Removed
                        @FlaggedApi("test.pkg.flags.finalized_flag")
                        public class FinalizedRepeatedClass {
                            public void firstMethod() {}
                            public void secondMethod() {}
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;

                        import android.annotation.FlaggedApi;

                        @Removed
                        @FlaggedApi("test.pkg.flags.finalized_flag")
                        public class FinalizedFirstOnlyClass {
                            public void firstMethod() {}
                            public void secondMethod() {}
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;

                        @Removed
                        public class UnflaggedFirstOnlyClass {
                            public void firstMethod() {}
                            public void secondMethod() {}
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;

                        import android.annotation.FlaggedApi;

                        @Removed
                        @FlaggedApi("test.pkg.flags.kept_flag")
                        public class KeptRepeatedClass {
                            public void firstMethod() {}
                            public void secondMethod() {}
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;

                        import android.annotation.FlaggedApi;

                        @Removed
                        @FlaggedApi("test.pkg.flags.reverted_flag")
                        public class RevertedRepeatedClass {
                            public void firstMethod() {}
                            public void secondMethod() {}
                        }
                    """
                ),
            ),
            inputSet(
                signature(
                    "first.txt",
                    """
                        // Signature format: 2.0
                        package test.pkg {
                          @ForRemoval @FlaggedApi("test.pkg.flags.finalized_flag") public class FinalizedFirstOnlyClass {
                            ctor public FinalizedFirstOnlyClass();
                            method public void firstMethod();
                          }
                          @ForRemoval @FlaggedApi("test.pkg.flags.finalized_flag") public class FinalizedRepeatedClass {
                            ctor public FinalizedRepeatedClass();
                            method public void firstMethod();
                          }
                          @ForRemoval @FlaggedApi("test.pkg.flags.kept_flag") public class KeptRepeatedClass {
                            ctor public KeptRepeatedClass();
                            method public void firstMethod();
                          }
                          @ForRemoval @FlaggedApi("test.pkg.flags.reverted_flag") public class RevertedRepeatedClass {
                            ctor public RevertedRepeatedClass();
                            method public void firstMethod();
                          }
                          @ForRemoval public class UnflaggedFirstOnlyClass {
                            ctor public UnflaggedFirstOnlyClass();
                            method public void firstMethod();
                          }
                        }
                    """,
                ),
                signature(
                    "second.txt",
                    """
                        // Signature format: 2.0
                        package test.pkg {
                          @FlaggedApi("test.pkg.flags.finalized_flag") public class FinalizedFirstOnlyClass {
                            method public void secondMethod();
                          }
                          @ForRemoval @FlaggedApi("test.pkg.flags.finalized_flag") public class FinalizedRepeatedClass {
                            method public void secondMethod();
                          }
                          @ForRemoval @FlaggedApi("test.pkg.flags.kept_flag") public class KeptRepeatedClass {
                            method public void secondMethod();
                          }
                          @ForRemoval @FlaggedApi("test.pkg.flags.reverted_flag") public class RevertedRepeatedClass {
                            method public void secondMethod();
                          }
                          public class UnflaggedFirstOnlyClass {
                            method public void secondMethod();
                          }
                        }
                    """,
                ),
            ),
            testFixture =
                TestFixture(
                    apiSurfaceRules = createApiSurfaceRules(),
                    apiFlags =
                        ApiFlags(
                            listOf(
                                ApiFlag("test.pkg.flags.finalized_flag", ApiFlagAction.FINALIZE),
                                ApiFlag("test.pkg.flags.kept_flag", ApiFlagAction.KEEP),
                                ApiFlag("test.pkg.flags.reverted_flag", ApiFlagAction.REVERT),
                            )
                        ),
                ),
        ) {
            // TODO(b/591740776): checkForExistingClass resets currentClassApiVariant to
            //   currentApiVariant, so secondMethod() on removed classes in second.txt is placed in
            //   main(C) instead of main(R).
            val expectedRemovedSecondMethodVariants =
                if (inputFormat == InputFormat.SIGNATURE) "ApiVariantSet[main(C)]"
                else "ApiVariantSet[main(R)]"

            for (className in
                listOf(
                    "test.pkg.FinalizedRepeatedClass",
                    "test.pkg.FinalizedFirstOnlyClass",
                    "test.pkg.UnflaggedFirstOnlyClass",
                )) {
                val cls = codebase.assertClass(className)
                cls.assertHasRemovedAnnotation(true)
                cls.assertItemApiVariants(
                    "ApiVariantSet[main(R)]",
                    message = "$className should be removed",
                )
                cls.assertMethod("firstMethod", emptyList()).let { method ->
                    method.assertHasRemovedAnnotation(false)
                    method.assertItemApiVariants(
                        "ApiVariantSet[main(R)]",
                        message = "$className.firstMethod() should be removed",
                    )
                }
                cls.assertMethod("secondMethod", emptyList()).let { method ->
                    method.assertHasRemovedAnnotation(false)
                    method.assertItemApiVariants(
                        expectedRemovedSecondMethodVariants,
                        message = "$className.secondMethod() should be removed",
                    )
                }
            }

            for (className in
                listOf(
                    "test.pkg.KeptRepeatedClass",
                    "test.pkg.RevertedRepeatedClass",
                )) {
                val cls = codebase.assertClass(className)
                cls.assertHasRemovedAnnotation(true)
                cls.assertItemApiVariants(
                    "ApiVariantSet[main(C)]",
                    message = "$className should be in main(C)",
                )
                cls.assertMethod("firstMethod", emptyList()).let { method ->
                    method.assertHasRemovedAnnotation(false)
                    method.assertItemApiVariants(
                        "ApiVariantSet[main(C)]",
                        message = "$className.firstMethod() should be in main(C)",
                    )
                }
                cls.assertMethod("secondMethod", emptyList()).let { method ->
                    method.assertHasRemovedAnnotation(false)
                    method.assertItemApiVariants(
                        "ApiVariantSet[main(C)]",
                        message = "$className.secondMethod() should be in main(C)",
                    )
                }
            }
        }
    }

    @Test
    fun `Test nested classes inside class annotated with configured removed annotation and FlaggedApi`() {
        runCodebaseTest(
            inputSet(
                removedAnnotationSource,
                KnownSourceFiles.flaggedApiSource,
                java(
                    """
                        package test.pkg;

                        import android.annotation.FlaggedApi;

                        @Removed
                        @FlaggedApi("test.pkg.flags.finalized_flag")
                        public class FinalizedRemovedOuter {
                            public static class Nested {
                                public void firstMethod() {}
                                public void secondMethod() {}
                            }

                            @FlaggedApi("test.pkg.flags.kept_flag")
                            public static class NestedWithOwnKeptFlag {
                                public void method() {}
                            }

                            public static class Middle {
                                public static class Deep {
                                    public void method() {}
                                }
                            }
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;

                        import android.annotation.FlaggedApi;

                        @Removed
                        @FlaggedApi("test.pkg.flags.kept_flag")
                        public class KeptRemovedOuter {
                            public static class Nested {
                                public void method() {}
                            }
                        }
                    """
                ),
            ),
            inputSet(
                signature(
                    "first.txt",
                    """
                        // Signature format: 2.0
                        package test.pkg {
                          @ForRemoval @FlaggedApi("test.pkg.flags.finalized_flag") public class FinalizedRemovedOuter {
                            ctor public FinalizedRemovedOuter();
                          }
                          public static class FinalizedRemovedOuter.Middle {
                            ctor public FinalizedRemovedOuter.Middle();
                          }
                          public static class FinalizedRemovedOuter.Middle.Deep {
                            ctor public FinalizedRemovedOuter.Middle.Deep();
                            method public void method();
                          }
                          public static class FinalizedRemovedOuter.Nested {
                            ctor public FinalizedRemovedOuter.Nested();
                            method public void firstMethod();
                          }
                          @FlaggedApi("test.pkg.flags.kept_flag") public static class FinalizedRemovedOuter.NestedWithOwnKeptFlag {
                            ctor public FinalizedRemovedOuter.NestedWithOwnKeptFlag();
                            method public void method();
                          }
                          @ForRemoval @FlaggedApi("test.pkg.flags.kept_flag") public class KeptRemovedOuter {
                            ctor public KeptRemovedOuter();
                          }
                          public static class KeptRemovedOuter.Nested {
                            ctor public KeptRemovedOuter.Nested();
                            method public void method();
                          }
                        }
                    """,
                ),
                signature(
                    "second.txt",
                    """
                        // Signature format: 2.0
                        package test.pkg {
                          public static class FinalizedRemovedOuter.Nested {
                            method public void secondMethod();
                          }
                        }
                    """,
                ),
            ),
            testFixture =
                TestFixture(
                    apiSurfaceRules = createApiSurfaceRules(),
                    apiFlags =
                        ApiFlags(
                            listOf(
                                ApiFlag("test.pkg.flags.finalized_flag", ApiFlagAction.FINALIZE),
                                ApiFlag("test.pkg.flags.kept_flag", ApiFlagAction.KEEP),
                            )
                        ),
                ),
        ) {
            // TODO(b/591740776): Nested classes inside a removed outer class do not inherit
            //   REMOVED in SignatureFileCodebaseBuilder, so they and their members are placed in
            //   main(C) instead of main(R).
            val expectedRemovedNestedVariants =
                if (inputFormat == InputFormat.SIGNATURE) "ApiVariantSet[main(C)]"
                else "ApiVariantSet[main(R)]"

            val nested = codebase.assertClass("test.pkg.FinalizedRemovedOuter.Nested")
            nested.assertHasRemovedAnnotation(false)
            nested.assertItemApiVariants(
                expectedRemovedNestedVariants,
                message = "FinalizedRemovedOuter.Nested should be removed",
            )
            nested.assertMethod("firstMethod", emptyList()).let { method ->
                method.assertItemApiVariants(
                    expectedRemovedNestedVariants,
                    message = "FinalizedRemovedOuter.Nested.firstMethod() should be removed",
                )
            }
            nested.assertMethod("secondMethod", emptyList()).let { method ->
                method.assertItemApiVariants(
                    expectedRemovedNestedVariants,
                    message = "FinalizedRemovedOuter.Nested.secondMethod() should be removed",
                )
            }

            val nestedWithOwnFlag =
                codebase.assertClass("test.pkg.FinalizedRemovedOuter.NestedWithOwnKeptFlag")
            nestedWithOwnFlag.assertHasRemovedAnnotation(false)
            nestedWithOwnFlag.assertItemApiVariants(
                expectedRemovedNestedVariants,
                message = "FinalizedRemovedOuter.NestedWithOwnKeptFlag should be removed",
            )
            nestedWithOwnFlag.assertMethod("method", emptyList()).let { method ->
                method.assertItemApiVariants(
                    expectedRemovedNestedVariants,
                    message =
                        "FinalizedRemovedOuter.NestedWithOwnKeptFlag.method() should be removed",
                )
            }

            val middle = codebase.assertClass("test.pkg.FinalizedRemovedOuter.Middle")
            middle.assertHasRemovedAnnotation(false)
            middle.assertItemApiVariants(
                expectedRemovedNestedVariants,
                message = "FinalizedRemovedOuter.Middle should be removed",
            )

            val deep = codebase.assertClass("test.pkg.FinalizedRemovedOuter.Middle.Deep")
            deep.assertHasRemovedAnnotation(false)
            deep.assertItemApiVariants(
                expectedRemovedNestedVariants,
                message = "FinalizedRemovedOuter.Middle.Deep should be removed",
            )
            deep.assertMethod("method", emptyList()).let { method ->
                method.assertItemApiVariants(
                    expectedRemovedNestedVariants,
                    message = "FinalizedRemovedOuter.Middle.Deep.method() should be removed",
                )
            }

            val keptNested = codebase.assertClass("test.pkg.KeptRemovedOuter.Nested")
            keptNested.assertHasRemovedAnnotation(false)
            keptNested.assertItemApiVariants(
                "ApiVariantSet[main(C)]",
                message = "KeptRemovedOuter.Nested should be in main(C)",
            )
            keptNested.assertMethod("method", emptyList()).let { method ->
                method.assertItemApiVariants(
                    "ApiVariantSet[main(C)]",
                    message = "KeptRemovedOuter.Nested.method() should be in main(C)",
                )
            }
        }
    }
}
