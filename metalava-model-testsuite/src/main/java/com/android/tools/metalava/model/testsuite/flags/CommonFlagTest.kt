/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.tools.metalava.model.testsuite.flags

import com.android.tools.metalava.model.ANDROID_FLAGGED_API
import com.android.tools.metalava.model.ANNOTATION_IN_ALL_STUBS
import com.android.tools.metalava.model.ArrayTypeItem
import com.android.tools.metalava.model.ClassItem
import com.android.tools.metalava.model.FilterPredicate
import com.android.tools.metalava.model.MethodItem
import com.android.tools.metalava.model.NO_ANNOTATION_TARGETS
import com.android.tools.metalava.model.PackageItem
import com.android.tools.metalava.model.SelectableItem
import com.android.tools.metalava.model.VariableTypeItem
import com.android.tools.metalava.model.api.ApiSurfaceRules
import com.android.tools.metalava.model.api.SurfaceSelectionRule
import com.android.tools.metalava.model.api.flags.AdditionFlagState
import com.android.tools.metalava.model.api.flags.ApiFlag
import com.android.tools.metalava.model.api.flags.ApiFlagAction.*
import com.android.tools.metalava.model.api.flags.ApiFlags
import com.android.tools.metalava.model.api.flags.FlagState
import com.android.tools.metalava.model.api.flags.RemovalFlagState
import com.android.tools.metalava.model.api.surface.ApiSurfaces
import com.android.tools.metalava.model.api.surface.ApiVariantSet
import com.android.tools.metalava.model.api.surface.ApiVariantType
import com.android.tools.metalava.model.api.surface.ReferenceCheckResult
import com.android.tools.metalava.model.api.surface.ReferenceKind
import com.android.tools.metalava.model.provider.Capability
import com.android.tools.metalava.model.provider.InputFormat
import com.android.tools.metalava.model.snapshot.CodebaseSnapshotTaker
import com.android.tools.metalava.model.snapshot.NonFilteringDelegatingVisitor
import com.android.tools.metalava.model.testing.RequiresCapabilities
import com.android.tools.metalava.model.testing.SupportedInputFormats
import com.android.tools.metalava.model.testing.surfaces.TestableApiSurfaces
import com.android.tools.metalava.model.testing.surfaces.TestableApiSurfaces.HIDE
import com.android.tools.metalava.model.testing.surfaces.TestableApiSurfaces.SYSTEM_API
import com.android.tools.metalava.model.testing.surfaces.TestableApiSurfaces.publicSystemModuleRules
import com.android.tools.metalava.model.testsuite.BaseModelTest
import com.android.tools.metalava.testing.KnownJarFiles
import com.android.tools.metalava.testing.TestFileCache
import com.android.tools.metalava.testing.TestFileCacheRule
import com.android.tools.metalava.testing.cacheIn
import com.android.tools.metalava.testing.jarFromSources
import com.android.tools.metalava.testing.java
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import org.junit.ClassRule
import org.junit.Test

@SupportedInputFormats(InputFormat.SIGNATURE, InputFormat.JAVA)
class CommonFlagTest : BaseModelTest() {
    companion object {
        /** Create a [TestFileCache] whose lifespan encompasses all the tests in this class. */
        @ClassRule @JvmField val testFileCacheRule = TestFileCacheRule()

        /**
         * Compiled classpath jar containing `@FlaggedApi`-annotated classes and methods, including
         * a nested class inheriting an outer `@FlaggedApi` and a member with a different flag
         * permanence than its enclosing class.
         */
        private val flaggedClassPathJar by lazy {
            jarFromSources(
                    "flagged-classpath-flags.jar",
                    java(
                        """
                            package other.pkg;
                            import android.annotation.FlaggedApi;
                            @FlaggedApi("other.pkg.flags.reverted_outer")
                            public class FlaggedBase {
                                public static final class Nested {}

                                @FlaggedApi("other.pkg.flags.kept_inner")
                                public void mismatchedInner() {}
                            }
                        """
                    ),
                    java(
                        """
                            package other.pkg;
                            import android.annotation.FlaggedApi;
                            public class PlainBase {
                                @FlaggedApi("other.pkg.flags.method_flag")
                                public void flaggedMethod() {}
                            }
                        """
                    ),
                    classPath = listOf(KnownJarFiles.stubAnnotationsTestFile),
                )
                .cacheIn(testFileCacheRule)
        }
    }

    private fun runFlagsTest(
        apiFlags: ApiFlags?,
        test: CodebaseContext.() -> Unit,
    ) {
        runCodebaseTest(
            java(
                """
                    package test.pkg;
                    import android.annotation.FlaggedApi;
                    @FlaggedApi("test.pkg.flags.flag_name")
                    public class Foo {
                        private Foo() {}
                    }
                """
            ),
            signature(
                """
                    // Signature format: 2.0
                    package test.pkg {
                      @FlaggedApi("test.pkg.flags.flag_name") public class Foo {
                      }
                    }
                """
            ),
            testFixture =
                TestFixture(
                    additionalClassPath = listOf(KnownJarFiles.stubAnnotationsJar),
                    apiFlags = apiFlags,
                ),
            test = test,
        )
    }

    @Test
    fun `Test no flags`() {
        runFlagsTest(
            apiFlags = null,
        ) {
            val fooClass = codebase.assertClass("test.pkg.Foo")
            val annotation = fooClass.assertAnnotation(ANDROID_FLAGGED_API)

            val apiFlag = annotation.apiFlag
            assertEquals(ApiFlag.KEEP_ALL, apiFlag, "apiFlag")
            assertEquals(ANNOTATION_IN_ALL_STUBS, annotation.targets, "targets")

            // An unconfigured @FlaggedApi has no effect on showability (showability is NO_EFFECT).
            assertFalse(annotation.isShowabilityAnnotation(), "isShowabilityAnnotation")
        }
    }

    @RequiresCapabilities(Capability.REVERTED_ITEMS)
    @Test
    fun `Test empty flags`() {
        runFlagsTest(
            apiFlags = ApiFlags(emptyList()),
        ) {
            val fooClass = codebase.assertClass("test.pkg.Foo")
            val annotation = fooClass.assertAnnotation(ANDROID_FLAGGED_API)

            val apiFlag = annotation.apiFlag
            val expectedApiFlag = ApiFlag("test.pkg.flags.flag_name", REVERT, isKnown = false)
            assertEquals(expectedApiFlag, apiFlag, "apiFlag")
            assertEquals(NO_ANNOTATION_TARGETS, annotation.targets, "targets")

            // A reverted flag has no effect on showability (a flagged API is neither a show nor
            // a hide annotation).
            assertFalse(annotation.isShowabilityAnnotation(), "isShowabilityAnnotation")

            assertTrue(fooClass.selectedApi.revert, message = "class showability revert")

            fooClass.assertItemApiVariants("ApiVariantSet[]")

            assertAndRemoveReportedIssues(
                """
                    MAIN_SRC/src/test/pkg/Foo.java:4: error: Cannot revert class test.pkg.Foo (or any other API item) as no previously released API has been provided [NoPreviouslyReleasedApi]
                """,
                message = "reporter issues"
            )
        }
    }

    @Test
    fun `Test with flags finalized`() {
        runFlagsTest(
            apiFlags = ApiFlags(listOf(ApiFlag("test.pkg.flags.flag_name", FINALIZE))),
        ) {
            val fooClass = codebase.assertClass("test.pkg.Foo")
            val annotation = fooClass.assertAnnotation(ANDROID_FLAGGED_API)

            val apiFlag = annotation.apiFlag
            assertEquals(ApiFlag("test.pkg.flags.flag_name", FINALIZE), apiFlag, "apiFlag")
            assertEquals(NO_ANNOTATION_TARGETS, annotation.targets, "targets")

            // A finalized flag has no effect on showability (showability is NO_EFFECT).
            assertFalse(annotation.isShowabilityAnnotation(), "isShowabilityAnnotation")
        }
    }

    @Test
    fun `Test with flags keep`() {
        runFlagsTest(
            apiFlags = ApiFlags(listOf(ApiFlag("test.pkg.flags.flag_name", KEEP))),
        ) {
            val fooClass = codebase.assertClass("test.pkg.Foo")
            val annotation = fooClass.assertAnnotation(ANDROID_FLAGGED_API)

            val apiFlag = annotation.apiFlag
            assertEquals(ApiFlag("test.pkg.flags.flag_name", KEEP), apiFlag, "apiFlag")
            assertEquals(ANNOTATION_IN_ALL_STUBS, annotation.targets, "targets")

            // A kept flag has no effect on showability (showability is NO_EFFECT).
            assertFalse(annotation.isShowabilityAnnotation(), "isShowabilityAnnotation")
        }
    }

    /**
     * Verify that `@hide` and package-private members inside a visible `@FlaggedApi` class inherit
     * their enclosing class's [FlagState], whereas members of a `@hide` `@FlaggedApi` class have
     * [FlagState.NONE].
     */
    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test flagState on hidden members in FlaggedApi class`() {
        runCodebaseTest(
            inputSet(
                java(
                    """
                        package test.pkg;
                        import android.annotation.FlaggedApi;
                        @FlaggedApi("test.pkg.flags.flag_name")
                        public class VisibleFlagged {
                            /** @hide */
                            public void hiddenMethod() {}
                            void packagePrivateMethod() {}
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        import android.annotation.FlaggedApi;
                        /** @hide */
                        @FlaggedApi("test.pkg.flags.flag_name")
                        public class HiddenFlagged {
                            public void member() {}
                        }
                    """
                ),
            ),
            testFixture =
                TestFixture(
                    additionalClassPath = listOf(KnownJarFiles.stubAnnotationsJar),
                    apiFlags = ApiFlags(listOf(ApiFlag("test.pkg.flags.flag_name", KEEP))),
                ),
        ) {
            val expectedFlagged = FlagState.additionFlag("test.pkg.flags.flag_name", KEEP)
            val visibleFlagged = codebase.assertClass("test.pkg.VisibleFlagged")
            assertEquals(expectedFlagged, visibleFlagged.selectedApi.flagState)
            assertEquals(
                expectedFlagged,
                visibleFlagged.assertMethod("hiddenMethod", emptyList()).selectedApi.flagState,
            )
            assertEquals(
                expectedFlagged,
                visibleFlagged
                    .assertMethod("packagePrivateMethod", emptyList())
                    .selectedApi
                    .flagState,
            )

            // Hidden enclosing classes (`rawItemApiVariants.isEmpty()`) do not propagate flags.
            val hiddenFlagged = codebase.assertClass("test.pkg.HiddenFlagged")
            assertSame(
                FlagState.NONE,
                hiddenFlagged.assertMethod("member", emptyList()).selectedApi.flagState,
            )
        }
    }

    /**
     * Verify [SelectedApi.flagState] edge cases for packages containing only `@removed` classes,
     * `@removed` items annotated with an addition `@FlaggedApi`, and invalid `@Removed`
     * `@FlaggedApi` method overrides.
     */
    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test flagState on removed packages, removed FlaggedApi items, and invalid removed overrides`() {
        val apiSurfaces = ApiSurfaces.create()
        val apiSurfaceRules =
            ApiSurfaceRules(
                apiSurfaces,
                mapOf("main" to listOf(SurfaceSelectionRule.unannotated)),
                listOf(
                    SurfaceSelectionRule.createAnnotationRule(
                        "test.pkg.Removed",
                        effect = SurfaceSelectionRule.Effect.REMOVED,
                    )
                ),
            )

        runCodebaseTest(
            inputSet(
                java(
                    """
                        package test.pkg;
                        import java.lang.annotation.Retention;
                        import java.lang.annotation.RetentionPolicy;
                        @Retention(RetentionPolicy.SOURCE)
                        public @interface Removed {}
                    """
                ),
                java(
                    """
                        package test.removedpkg;
                        import android.annotation.FlaggedApi;
                        /** @removed */
                        @FlaggedApi("test.pkg.flags.flag_name")
                        public class RemovedFlaggedClass {}
                    """
                ),
                java(
                    """
                        package test.pkg;
                        import android.annotation.FlaggedApi;
                        public class Base {
                            public void activeMethod() {}
                        }
                        public class Sub extends Base {
                            @Removed
                            @FlaggedApi("test.pkg.flags.flag_name")
                            @Override
                            public void activeMethod() {}
                        }
                    """
                ),
            ),
            testFixture =
                TestFixture(
                    additionalClassPath = listOf(KnownJarFiles.stubAnnotationsJar),
                    apiSurfaceRules = apiSurfaceRules,
                    apiFlags = ApiFlags(listOf(ApiFlag("test.pkg.flags.flag_name", KEEP))),
                ),
        ) {
            // A package containing only `@removed` classes has only `REMOVED` variants, but the
            // package itself must still have `FlagState.NONE`.
            val removedPkg = codebase.assertPackage("test.removedpkg")
            assertSame(FlagState.NONE, removedPkg.selectedApi.flagState)

            // A `@removed` item with an addition `@FlaggedApi` retains both its addition flag and
            // `RemovalFlagState.Removed`.
            val removedFlaggedClass = codebase.assertClass("test.removedpkg.RemovedFlaggedClass")
            assertEquals(
                FlagState(
                    addition = AdditionFlagState.Flagged(setOf("test.pkg.flags.flag_name")),
                    removal = RemovalFlagState.Removed,
                ),
                removedFlaggedClass.selectedApi.flagState,
            )

            // An invalid `@Removed @FlaggedApi` override of an active superclass method has its
            // removal cleared and ignores its own `@FlaggedApi` annotation.
            val subMethod =
                codebase.assertClass("test.pkg.Sub").assertMethod("activeMethod", emptyList())
            assertSame(FlagState.NONE, subMethod.selectedApi.flagState)
            assertAndRemoveReportedIssues(
                """
                    MAIN_SRC/src/test/pkg/Base.java:10: hidden: Attempting to remove method test.pkg.Sub.activeMethod() which overrides method test.pkg.Base.activeMethod() which is already part of the API [HidingApiMethodOverride]
                """
            )
        }
    }

    /**
     * Verify that an item with `@removed` and a reverted `@FlaggedApi` that reverts to an active
     * item in the previously released API has `removed == false` and [FlagState.NONE].
     */
    @RequiresCapabilities(Capability.REVERTED_ITEMS)
    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test flagState on reverted item with removed doc tag`() {
        runCodebaseTest(
            java(
                """
                    package test.pkg;
                    public class Foo {
                        public void bar() {}
                    }
                """
            ),
            testFixture = TestFixture(checkSupportedInputFormats = false),
        ) {
            val previousCodebase = codebase
            runCodebaseTest(
                java(
                    """
                        package test.pkg;
                        import android.annotation.FlaggedApi;
                        public class Foo {
                            /** @removed */
                            @FlaggedApi("test.pkg.flags.reverted_flag")
                            public void bar() {}
                        }
                    """
                ),
                testFixture =
                    TestFixture(
                        additionalClassPath = listOf(KnownJarFiles.stubAnnotationsJar),
                        apiFlags =
                            ApiFlags(listOf(ApiFlag("test.pkg.flags.reverted_flag", REVERT))),
                        previouslyReleasedCodebase = previousCodebase,
                    ),
            ) {
                val barMethod =
                    codebase.assertClass("test.pkg.Foo").assertMethod("bar", emptyList())
                barMethod.assertItemApiVariants("ApiVariantSet[main(C)]")
                assertSame(FlagState.NONE, barMethod.selectedApi.flagState)
            }
        }
    }

    /**
     * Verify [SelectedApi.flagState] on previously released vs newly added members and nested
     * classes (including extending API surfaces, `@doconly`, and `@removed` items) inside an
     * already-released `@FlaggedApi` class.
     */
    @RequiresCapabilities(Capability.REVERTED_ITEMS)
    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test flagState on members in previously released FlaggedApi class`() {
        val apiSurfaces = ApiSurfaces.create(needsBase = true)
        val apiSurfaceRules =
            ApiSurfaceRules(
                apiSurfaces = apiSurfaces,
                byName =
                    mapOf(
                        "base" to listOf(SurfaceSelectionRule.unannotated),
                        "main" to
                            listOf(
                                SurfaceSelectionRule.createAnnotationRule("test.pkg.SystemApi"),
                            ),
                    ),
                variantRules =
                    listOf(
                        SurfaceSelectionRule.createAnnotationRule(
                            "test.pkg.DocOnly",
                            effect = SurfaceSelectionRule.Effect.DOC_ONLY,
                        ),
                    ),
            )
        val surfaceAnnotations =
            java(
                """
                    package test.pkg;
                    import java.lang.annotation.Retention;
                    import java.lang.annotation.RetentionPolicy;
                    @Retention(RetentionPolicy.SOURCE)
                    public @interface SystemApi {}
                    @Retention(RetentionPolicy.SOURCE)
                    public @interface DocOnly {}
                """
            )

        runCodebaseTest(
            inputSet(
                surfaceAnnotations,
                java(
                    """
                        package test.pkg;
                        public class ReleasedOuter {
                            public void releasedMethod() {}
                            public static class ReleasedNested {
                                private ReleasedNested() {}
                                public void releasedNestedMethod() {}
                            }
                        }
                        /** @removed */
                        public class ReleasedRemovedOuter {
                            public void releasedRemovedMethod() {}
                        }
                    """
                ),
            ),
            testFixture =
                TestFixture(
                    apiSurfaceRules = apiSurfaceRules,
                    checkSupportedInputFormats = false,
                ),
        ) {
            val previousCodebase = codebase
            runCodebaseTest(
                inputSet(
                    surfaceAnnotations,
                    java(
                        """
                            package test.pkg;
                            import android.annotation.FlaggedApi;
                            @FlaggedApi("test.pkg.flags.outer_flag")
                            public class ReleasedOuter {
                                public void releasedMethod() {}
                                public void newUnflaggedMethod() {}
                                @FlaggedApi("test.pkg.flags.inner_flag")
                                public void newFlaggedMethod() {}
                                @SystemApi
                                public void newSystemMethod() {}
                                /** @removed */
                                public void unflaggedRemovedMethod() {}
                                public static class NewUnflaggedNested {
                                    public NewUnflaggedNested() {}
                                    public void method() {}
                                }
                                @SystemApi
                                public static class NewSystemNested {
                                    public NewSystemNested() {}
                                    public void method() {}
                                }
                                @DocOnly
                                public static class NewDocOnlyNested {
                                    public NewDocOnlyNested() {}
                                    public void method() {}
                                }
                                public static class ReleasedNested {
                                    private ReleasedNested() {}
                                    public void releasedNestedMethod() {}
                                    public void newNestedMethod() {}
                                }
                            }
                            /** @removed */
                            @FlaggedApi("test.pkg.flags.outer_flag")
                            public class ReleasedRemovedOuter {
                                public void releasedRemovedMethod() {}
                                @SystemApi
                                public void newSystemRemovedMethod() {}
                            }
                        """
                    ),
                ),
                testFixture =
                    TestFixture(
                        additionalClassPath = listOf(KnownJarFiles.stubAnnotationsJar),
                        apiSurfaceRules = apiSurfaceRules,
                        apiFlags =
                            ApiFlags(
                                listOf(
                                    ApiFlag("test.pkg.flags.outer_flag", KEEP),
                                    ApiFlag("test.pkg.flags.inner_flag", KEEP),
                                ),
                            ),
                        previouslyReleasedCodebase = previousCodebase,
                    ),
            ) {
                val outerFlagged = FlagState.additionFlag("test.pkg.flags.outer_flag", KEEP)
                val innerFlagged = FlagState.additionFlag("test.pkg.flags.inner_flag", KEEP)

                val outer = codebase.assertClass("test.pkg.ReleasedOuter")
                outer.assertItemApiVariants("ApiVariantSet[base(C)]")
                assertSame(FlagState.NONE, outer.selectedApi.flagState)
                assertSame(
                    FlagState.NONE,
                    outer.assertMethod("releasedMethod", emptyList()).selectedApi.flagState,
                )

                // New unflagged members and nested classes in a previously released @FlaggedApi
                // class inherit `outer_flag`.
                assertEquals(
                    outerFlagged,
                    outer.assertMethod("newUnflaggedMethod", emptyList()).selectedApi.flagState,
                )

                // Explicitly flagged new members in a previously released outer class are governed
                // solely by their own `@FlaggedApi` annotation (`inner_flag`), not `outer_flag`.
                assertEquals(
                    innerFlagged,
                    outer.assertMethod("newFlaggedMethod", emptyList()).selectedApi.flagState,
                )

                val newSystemMethod = outer.assertMethod("newSystemMethod", emptyList())
                newSystemMethod.assertItemApiVariants("ApiVariantSet[main(C)]")
                assertEquals(outerFlagged, newSystemMethod.selectedApi.flagState)

                // An unflagged `@removed` member inside a CORE-only `@FlaggedApi` class does not
                // inherit the CORE class's addition flag.
                val unflaggedRemovedMethod =
                    outer.assertMethod("unflaggedRemovedMethod", emptyList())
                unflaggedRemovedMethod.assertItemApiVariants("ApiVariantSet[base(R)]")
                assertSame(FlagState.REMOVED, unflaggedRemovedMethod.selectedApi.flagState)

                val newNested = codebase.assertClass("test.pkg.ReleasedOuter.NewUnflaggedNested")
                assertEquals(outerFlagged, newNested.selectedApi.flagState)
                assertEquals(
                    outerFlagged,
                    newNested.assertMethod("method", emptyList()).selectedApi.flagState,
                )

                val newSystemNested = codebase.assertClass("test.pkg.ReleasedOuter.NewSystemNested")
                newSystemNested.assertItemApiVariants("ApiVariantSet[main(C)]")
                assertEquals(outerFlagged, newSystemNested.selectedApi.flagState)
                assertEquals(
                    outerFlagged,
                    newSystemNested.assertMethod("method", emptyList()).selectedApi.flagState,
                )

                val newDocOnlyNested =
                    codebase.assertClass("test.pkg.ReleasedOuter.NewDocOnlyNested")
                newDocOnlyNested.assertItemApiVariants("ApiVariantSet[base(D)]")
                val newDocOnlyMethod = newDocOnlyNested.assertMethod("method", emptyList())
                newDocOnlyMethod.assertItemApiVariants("ApiVariantSet[base(D)]")
                assertEquals(outerFlagged, newDocOnlyNested.selectedApi.flagState)
                assertEquals(outerFlagged, newDocOnlyMethod.selectedApi.flagState)

                val releasedNested = codebase.assertClass("test.pkg.ReleasedOuter.ReleasedNested")
                assertSame(FlagState.NONE, releasedNested.selectedApi.flagState)
                assertSame(
                    FlagState.NONE,
                    releasedNested
                        .assertMethod("releasedNestedMethod", emptyList())
                        .selectedApi
                        .flagState,
                )
                assertEquals(
                    outerFlagged,
                    releasedNested
                        .assertMethod("newNestedMethod", emptyList())
                        .selectedApi
                        .flagState,
                )

                val releasedRemovedOuter = codebase.assertClass("test.pkg.ReleasedRemovedOuter")
                releasedRemovedOuter.assertItemApiVariants("ApiVariantSet[base(R)]")
                assertSame(FlagState.REMOVED, releasedRemovedOuter.selectedApi.flagState)
                assertSame(
                    FlagState.REMOVED,
                    releasedRemovedOuter
                        .assertMethod("releasedRemovedMethod", emptyList())
                        .selectedApi
                        .flagState,
                )

                val newSystemRemoved =
                    releasedRemovedOuter.assertMethod("newSystemRemovedMethod", emptyList())
                newSystemRemoved.assertItemApiVariants("ApiVariantSet[main(R)]")
                assertEquals(
                    FlagState(
                        addition = AdditionFlagState.Flagged(setOf("test.pkg.flags.outer_flag")),
                        removal = RemovalFlagState.Removed,
                    ),
                    newSystemRemoved.selectedApi.flagState,
                )
            }
        }
    }

    /**
     * Verify [SelectedApi.flagState] on unflagged method overrides of `@FlaggedApi` methods,
     * including transitive overrides and overrides of multiple super methods.
     */
    @Test
    fun `Test flagState on unflagged method overrides`() {
        runCodebaseTest(
            inputSet(
                java(
                    """
                        package test.pkg;
                        import android.annotation.FlaggedApi;
                        public class Base {
                            @FlaggedApi("test.pkg.flags.flag_a")
                            public void flaggedMethod() {}
                        }
                        public class Sub extends Base {
                            @Override
                            public void flaggedMethod() {}
                        }
                        public class SubSub extends Sub {
                            @Override
                            public void flaggedMethod() {}
                        }
                        public class UnflaggedBase {
                            public void mixedMethod() {}
                        }
                        @FlaggedApi("test.pkg.flags.flag_a")
                        public interface FlaggedIfaceA {
                            void mixedMethod();
                            void bothFlagged();
                        }
                        @FlaggedApi("test.pkg.flags.flag_b")
                        public interface FlaggedIfaceB {
                            void bothFlagged();
                        }
                        public class MixedSub extends UnflaggedBase implements FlaggedIfaceA {
                            @Override
                            public void mixedMethod() {}
                        }
                        public class BothFlaggedSub implements FlaggedIfaceA, FlaggedIfaceB {
                            @Override
                            public void bothFlagged() {}
                        }
                    """
                ),
            ),
            inputSet(
                signature(
                    """
                        // Signature format: 2.0
                        package test.pkg {
                          public class Base {
                            ctor public Base();
                            method @FlaggedApi("test.pkg.flags.flag_a") public void flaggedMethod();
                          }
                          public class Sub extends test.pkg.Base {
                            ctor public Sub();
                            method public void flaggedMethod();
                          }
                          public class SubSub extends test.pkg.Sub {
                            ctor public SubSub();
                            method public void flaggedMethod();
                          }
                          public class UnflaggedBase {
                            ctor public UnflaggedBase();
                            method public void mixedMethod();
                          }
                          @FlaggedApi("test.pkg.flags.flag_a") public interface FlaggedIfaceA {
                            method public void bothFlagged();
                            method public void mixedMethod();
                          }
                          @FlaggedApi("test.pkg.flags.flag_b") public interface FlaggedIfaceB {
                            method public void bothFlagged();
                          }
                          public class MixedSub extends test.pkg.UnflaggedBase implements test.pkg.FlaggedIfaceA {
                            ctor public MixedSub();
                            method public void mixedMethod();
                          }
                          public class BothFlaggedSub implements test.pkg.FlaggedIfaceA, test.pkg.FlaggedIfaceB {
                            ctor public BothFlaggedSub();
                            method public void bothFlagged();
                          }
                        }
                    """
                ),
            ),
            testFixture =
                TestFixture(
                    additionalClassPath = listOf(KnownJarFiles.stubAnnotationsJar),
                    apiFlags =
                        ApiFlags(
                            listOf(
                                ApiFlag("test.pkg.flags.flag_a", KEEP),
                                ApiFlag("test.pkg.flags.flag_b", KEEP),
                            ),
                        ),
                ),
        ) {
            val flagA = FlagState.additionFlag("test.pkg.flags.flag_a", KEEP)
            val bothFlags =
                FlagState(
                    addition =
                        AdditionFlagState.Flagged(
                            setOf("test.pkg.flags.flag_a", "test.pkg.flags.flag_b"),
                        ),
                )
            assertEquals(
                flagA,
                codebase
                    .assertClass("test.pkg.Base")
                    .assertMethod("flaggedMethod", emptyList())
                    .selectedApi
                    .flagState,
            )

            // Unflagged overrides of a `@FlaggedApi` method inherit `flag_a` (including
            // transitively).
            assertEquals(
                flagA,
                codebase
                    .assertClass("test.pkg.Sub")
                    .assertMethod("flaggedMethod", emptyList())
                    .selectedApi
                    .flagState,
            )
            assertEquals(
                flagA,
                codebase
                    .assertClass("test.pkg.SubSub")
                    .assertMethod("flaggedMethod", emptyList())
                    .selectedApi
                    .flagState,
            )

            // Overriding both an unflagged method (`UnflaggedBase.mixedMethod`) and a flagged
            // interface method (`FlaggedIfaceA.mixedMethod`) remains finalized because the
            // unflagged super method keeps the override in the API even if `flag_a` is reverted.
            assertSame(
                FlagState.NONE,
                codebase
                    .assertClass("test.pkg.MixedSub")
                    .assertMethod("mixedMethod", emptyList())
                    .selectedApi
                    .flagState,
            )

            // When all overridden super methods are `@FlaggedApi`, the override inherits their
            // combined flags (`flag_a`, `flag_b`).
            assertEquals(
                bothFlags,
                codebase
                    .assertClass("test.pkg.BothFlaggedSub")
                    .assertMethod("bothFlagged", emptyList())
                    .selectedApi
                    .flagState,
            )
        }
    }

    /**
     * Verify that an unflagged override in a public subclass inherits `@FlaggedApi` from an
     * ancestor method even when a package-private intermediate class also overrides it.
     */
    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test flagState on override through package-private intermediate class`() {
        runCodebaseTest(
            inputSet(
                java(
                    """
                        package test.pkg;
                        import android.annotation.FlaggedApi;
                        public class PublicRoot {
                            @FlaggedApi("test.pkg.flags.flag_a")
                            public void foo() {}
                        }
                        class PkgPrivateMiddle extends PublicRoot {
                            @Override
                            public void foo() {}
                        }
                        public class PublicLeaf extends PkgPrivateMiddle {
                            @Override
                            public void foo() {}
                        }
                    """
                ),
            ),
            testFixture =
                TestFixture(
                    additionalClassPath = listOf(KnownJarFiles.stubAnnotationsJar),
                    apiFlags = ApiFlags(listOf(ApiFlag("test.pkg.flags.flag_a", KEEP))),
                ),
        ) {
            val flagA = FlagState.additionFlag("test.pkg.flags.flag_a", KEEP)
            assertEquals(
                flagA,
                codebase
                    .assertClass("test.pkg.PublicLeaf")
                    .assertMethod("foo", emptyList())
                    .selectedApi
                    .flagState,
            )
        }
    }

    /**
     * Verify that Kotlin properties with exposed backing fields (`const val` and `@JvmField`)
     * delegate [SelectedApi.wasPreviouslyReleased] and [SelectedApi.flagState] to their backing
     * field against a `FieldItem`-only `previouslyReleasedCodebase` (such as Format 2.0 signature
     * files), independent of evaluation order.
     */
    @RequiresCapabilities(Capability.KOTLIN, Capability.REVERTED_ITEMS)
    @SupportedInputFormats(InputFormat.KOTLIN)
    @Test
    fun `Test SelectedApi delegation on Kotlin exposed backing field properties`() {
        runCodebaseTest(
            inputSet(
                java(
                    """
                        package test.pkg;
                        public class Holder {
                            public static final int RELEASED_CONST = 1;
                            public static final int RELEASED_JVM_FIELD = 2;
                        }
                    """
                ),
                com.android.tools.metalava.testing.kotlin(
                    """
                        package test.pkg
                        class Unused
                    """
                ),
            ),
            testFixture = TestFixture(checkSupportedInputFormats = false),
        ) {
            val previousCodebase = codebase
            runCodebaseTest(
                inputSet(
                    com.android.tools.metalava.testing.kotlin(
                        """
                            package test.pkg
                            import android.annotation.FlaggedApi
                            object Holder {
                                @FlaggedApi("test.pkg.flags.kept_flag")
                                const val RELEASED_CONST: Int = 1
                                @FlaggedApi("test.pkg.flags.kept_flag")
                                @JvmField
                                val RELEASED_JVM_FIELD: Int = 2
                                @FlaggedApi("test.pkg.flags.kept_flag")
                                const val UNRELEASED_CONST: Int = 3
                            }
                        """
                    ),
                ),
                testFixture =
                    TestFixture(
                        additionalClassPath = listOf(KnownJarFiles.stubAnnotationsJar),
                        apiFlags = ApiFlags(listOf(ApiFlag("test.pkg.flags.kept_flag", KEEP))),
                        previouslyReleasedCodebase = previousCodebase,
                    ),
            ) {
                val keptFlagged = FlagState.additionFlag("test.pkg.flags.kept_flag", KEEP)
                val holder = codebase.assertClass("test.pkg.Holder")

                // Query `property.selectedApi` BEFORE `backingField.selectedApi`.
                val constProp = holder.assertProperty("RELEASED_CONST")
                assertTrue(constProp.selectedApi.wasPreviouslyReleased())
                assertSame(FlagState.NONE, constProp.selectedApi.flagState)
                val constField = holder.assertField("RELEASED_CONST")
                assertTrue(constField.selectedApi.wasPreviouslyReleased())
                assertSame(FlagState.NONE, constField.selectedApi.flagState)

                // Query `backingField.selectedApi` BEFORE `property.selectedApi`.
                val jvmField = holder.assertField("RELEASED_JVM_FIELD")
                assertTrue(jvmField.selectedApi.wasPreviouslyReleased())
                assertSame(FlagState.NONE, jvmField.selectedApi.flagState)
                val jvmProp = holder.assertProperty("RELEASED_JVM_FIELD")
                assertTrue(jvmProp.selectedApi.wasPreviouslyReleased())
                assertSame(FlagState.NONE, jvmProp.selectedApi.flagState)

                val unreleasedProp = holder.assertProperty("UNRELEASED_CONST")
                assertFalse(unreleasedProp.selectedApi.wasPreviouslyReleased())
                assertEquals(keptFlagged, unreleasedProp.selectedApi.flagState)
            }
        }
    }

    /**
     * Verify that a previously released `@RemovedFromApi @FlaggedApi(KEEP)` Kotlin getter-backed
     * property inside a `@FlaggedApi(KEEP)` class does not inherit the enclosing class's addition
     * flag into [SelectedApi.flagState] or [SelectedApi.codeReferenceFlagState] when checked
     * against a getter-only (Format 2.0) `previouslyReleasedCodebase`.
     */
    @RequiresCapabilities(Capability.KOTLIN, Capability.REVERTED_ITEMS)
    @SupportedInputFormats(InputFormat.KOTLIN)
    @Test
    fun `Test Format 2_0 Kotlin property FlaggedForRemoval does not inherit enclosing addition flag`() {
        val apiSurfaces = ApiSurfaces.create()
        val apiSurfaceRules =
            ApiSurfaceRules(
                apiSurfaces,
                mapOf("main" to listOf(SurfaceSelectionRule.unannotated)),
                listOf(
                    SurfaceSelectionRule.createAnnotationRule(
                        "test.pkg.Removed",
                        effect = SurfaceSelectionRule.Effect.REMOVED,
                    ),
                ),
            )
        val removedAnnotation =
            java(
                """
                    package test.pkg;
                    import java.lang.annotation.Retention;
                    import java.lang.annotation.RetentionPolicy;
                    @Retention(RetentionPolicy.SOURCE)
                    public @interface Removed {}
                """
            )

        runCodebaseTest(
            inputSet(
                java(
                    """
                        package test.pkg;
                        public class Foo {
                            public Foo() {}
                            public Object getKeptProp() { return null; }
                        }
                    """
                ),
                com.android.tools.metalava.testing.kotlin(
                    """
                        package test.pkg
                        class Unused
                    """
                ),
            ),
            testFixture = TestFixture(checkSupportedInputFormats = false),
        ) {
            val previousCodebase = codebase
            runCodebaseTest(
                inputSet(
                    removedAnnotation,
                    com.android.tools.metalava.testing.kotlin(
                        """
                            package test.pkg
                            import android.annotation.FlaggedApi
                            @FlaggedApi("test.pkg.flags.outer_flag")
                            class Foo {
                                @get:Removed
                                @get:FlaggedApi("test.pkg.flags.remove_flag")
                                val keptProp: Any
                                    get() = Any()
                            }
                        """
                    ),
                ),
                testFixture =
                    TestFixture(
                        additionalClassPath = listOf(KnownJarFiles.stubAnnotationsJar),
                        apiSurfaceRules = apiSurfaceRules,
                        apiFlags =
                            ApiFlags(
                                listOf(
                                    ApiFlag("test.pkg.flags.outer_flag", KEEP),
                                    ApiFlag("test.pkg.flags.remove_flag", KEEP),
                                )
                            ),
                        previouslyReleasedCodebase = previousCodebase,
                    ),
            ) {
                val foo = codebase.assertClass("test.pkg.Foo")
                val keptProp = foo.assertProperty("keptProp")
                assertEquals(
                    FlagState.removalFlag("test.pkg.flags.remove_flag", KEEP),
                    keptProp.selectedApi.flagState,
                )
                assertEquals(
                    FlagState.removalFlag("test.pkg.flags.remove_flag", KEEP),
                    keptProp.selectedApi.codeReferenceFlagState,
                )
            }
        }
    }

    /**
     * Verify [SelectedApi.wasPreviouslyDeprecated] across unreleased items, previously released
     * non-deprecated items, and previously released explicitly or implicitly deprecated items
     * (including across `CodebaseSnapshotTaker` snapshots).
     */
    @RequiresCapabilities(Capability.REVERTED_ITEMS)
    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test wasPreviouslyDeprecated`() {
        runCodebaseTest(
            inputSet(
                java(
                    """
                        package test.pkg;
                        public class ReleasedUndeprecated {
                            public void undeprecatedMethod() {}
                        }
                        @Deprecated
                        public class ReleasedDeprecatedOuter {
                            @Deprecated
                            public void explicitlyDeprecatedMethod() {}
                            public void implicitlyDeprecatedMethod() {}
                        }
                    """
                ),
            ),
            testFixture = TestFixture(checkSupportedInputFormats = false),
        ) {
            val previousCodebase = codebase
            runCodebaseTest(
                inputSet(
                    java(
                        """
                            package test.pkg;
                            @Deprecated
                            public class ReleasedUndeprecated {
                                @Deprecated
                                public void undeprecatedMethod() {}
                            }
                            @Deprecated
                            public class ReleasedDeprecatedOuter {
                                @Deprecated
                                public void explicitlyDeprecatedMethod() {}
                                public void implicitlyDeprecatedMethod() {}
                            }
                            @Deprecated
                            public class UnreleasedDeprecated {}
                        """
                    ),
                ),
                testFixture = TestFixture(previouslyReleasedCodebase = previousCodebase),
            ) {
                val snapshot =
                    CodebaseSnapshotTaker.takeSnapshot(
                        codebase,
                        definitionVisitorFactory = ::NonFilteringDelegatingVisitor,
                        referenceVisitorFactory = ::NonFilteringDelegatingVisitor,
                        includeDocumentation = false,
                    )
                for (target in listOf(codebase, snapshot)) {
                    val undeprecated = target.assertClass("test.pkg.ReleasedUndeprecated")
                    assertTrue(undeprecated.selectedApi.wasPreviouslyReleased())
                    assertFalse(undeprecated.selectedApi.wasPreviouslyDeprecated())
                    assertFalse(
                        undeprecated
                            .assertMethod("undeprecatedMethod", emptyList())
                            .selectedApi
                            .wasPreviouslyDeprecated(),
                    )

                    val deprecatedOuter = target.assertClass("test.pkg.ReleasedDeprecatedOuter")
                    assertTrue(deprecatedOuter.selectedApi.wasPreviouslyReleased())
                    assertTrue(deprecatedOuter.selectedApi.wasPreviouslyDeprecated())
                    assertTrue(
                        deprecatedOuter
                            .assertMethod("explicitlyDeprecatedMethod", emptyList())
                            .selectedApi
                            .wasPreviouslyDeprecated(),
                    )
                    assertTrue(
                        deprecatedOuter
                            .assertMethod("implicitlyDeprecatedMethod", emptyList())
                            .selectedApi
                            .wasPreviouslyDeprecated(),
                    )

                    val unreleased = target.assertClass("test.pkg.UnreleasedDeprecated")
                    assertFalse(unreleased.selectedApi.wasPreviouslyReleased())
                    assertFalse(unreleased.selectedApi.wasPreviouslyDeprecated())
                }
            }
        }
    }

    /**
     * Verify that Kotlin properties with exposed backing fields (`const val` and `@JvmField`)
     * delegate [SelectedApi.wasPreviouslyReleased] and [SelectedApi.wasPreviouslyDeprecated] to
     * their backing field even when `previouslyReleasedCodebase` only contains `FieldItem`s (such
     * as Format 2.0 signature files), independent of whether the property or field is queried
     * first.
     */
    @RequiresCapabilities(Capability.KOTLIN, Capability.REVERTED_ITEMS)
    @SupportedInputFormats(InputFormat.KOTLIN)
    @Test
    fun `Test wasPreviouslyDeprecated on Kotlin exposed backing field properties`() {
        runCodebaseTest(
            inputSet(
                java(
                    """
                        package test.pkg;
                        public class Holder {
                            public static final int CONST_UNDEPRECATED = 1;
                            @Deprecated
                            public static final int CONST_DEPRECATED = 2;
                            public static final int JVM_FIELD_UNDEPRECATED = 3;
                            @Deprecated
                            public static final int JVM_FIELD_DEPRECATED = 4;
                        }
                    """
                ),
                com.android.tools.metalava.testing.kotlin(
                    """
                        package test.pkg
                        class Unused
                    """
                ),
            ),
            testFixture = TestFixture(checkSupportedInputFormats = false),
        ) {
            val previousCodebase = codebase
            runCodebaseTest(
                inputSet(
                    com.android.tools.metalava.testing.kotlin(
                        """
                            package test.pkg
                            object Holder {
                                @Deprecated("newly deprecated")
                                const val CONST_UNDEPRECATED: Int = 1
                                @Deprecated("already deprecated")
                                const val CONST_DEPRECATED: Int = 2
                                @JvmField
                                @Deprecated("newly deprecated")
                                val JVM_FIELD_UNDEPRECATED: Int = 3
                                @JvmField
                                @Deprecated("already deprecated")
                                val JVM_FIELD_DEPRECATED: Int = 4
                                @Deprecated("unreleased")
                                const val CONST_UNRELEASED: Int = 5
                            }
                        """
                    ),
                ),
                testFixture = TestFixture(previouslyReleasedCodebase = previousCodebase),
            ) {
                val holder = codebase.assertClass("test.pkg.Holder")

                // Query property.selectedApi BEFORE backingField.selectedApi.
                val constUndepProp = holder.assertProperty("CONST_UNDEPRECATED")
                assertTrue(constUndepProp.selectedApi.wasPreviouslyReleased())
                assertFalse(constUndepProp.selectedApi.wasPreviouslyDeprecated())

                val constDepProp = holder.assertProperty("CONST_DEPRECATED")
                assertTrue(constDepProp.selectedApi.wasPreviouslyReleased())
                assertTrue(constDepProp.selectedApi.wasPreviouslyDeprecated())

                // Query backingField.selectedApi BEFORE property.selectedApi.
                val jvmUndepField = holder.assertField("JVM_FIELD_UNDEPRECATED")
                assertTrue(jvmUndepField.selectedApi.wasPreviouslyReleased())
                assertFalse(jvmUndepField.selectedApi.wasPreviouslyDeprecated())
                val jvmUndepProp = holder.assertProperty("JVM_FIELD_UNDEPRECATED")
                assertTrue(jvmUndepProp.selectedApi.wasPreviouslyReleased())
                assertFalse(jvmUndepProp.selectedApi.wasPreviouslyDeprecated())

                val jvmDepField = holder.assertField("JVM_FIELD_DEPRECATED")
                assertTrue(jvmDepField.selectedApi.wasPreviouslyReleased())
                assertTrue(jvmDepField.selectedApi.wasPreviouslyDeprecated())
                val jvmDepProp = holder.assertProperty("JVM_FIELD_DEPRECATED")
                assertTrue(jvmDepProp.selectedApi.wasPreviouslyReleased())
                assertTrue(jvmDepProp.selectedApi.wasPreviouslyDeprecated())

                val unreleasedProp = holder.assertProperty("CONST_UNRELEASED")
                assertFalse(unreleasedProp.selectedApi.wasPreviouslyReleased())
                assertFalse(unreleasedProp.selectedApi.wasPreviouslyDeprecated())
            }
        }
    }

    /**
     * Verify [SelectedApi.deprecatedFlagState] across unreleased items, previously released
     * non-deprecated items newly deprecated via `@Deprecated` or `@deprecated` (with kept,
     * finalized, and reverted flags, as well as inherited enclosing class flags), previously
     * released already-deprecated items, scheduled-removal items, and snapshot codebases.
     */
    @RequiresCapabilities(Capability.REVERTED_ITEMS)
    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test deprecatedFlagState`() {
        val apiSurfaces = ApiSurfaces.create()
        val apiSurfaceRules =
            ApiSurfaceRules(
                apiSurfaces,
                mapOf("main" to listOf(SurfaceSelectionRule.unannotated)),
                listOf(
                    SurfaceSelectionRule.createAnnotationRule(
                        "test.pkg.Removed",
                        effect = SurfaceSelectionRule.Effect.REMOVED,
                    ),
                ),
            )
        val removedAnnotation =
            java(
                """
                    package test.pkg;
                    import java.lang.annotation.Retention;
                    import java.lang.annotation.RetentionPolicy;
                    @Retention(RetentionPolicy.SOURCE)
                    public @interface Removed {}
                """
            )

        runCodebaseTest(
            inputSet(
                removedAnnotation,
                java(
                    """
                        package test.pkg;
                        public class ReleasedOuter {
                            public ReleasedOuter() {}
                            public void newlyDeprecatedInherited() {}
                            public void implicitlyDeprecatedMethod() {}
                            public int newlyDeprecatedField;
                        }
                        public class ReleasedUndeprecatedOuter {
                            public void undeprecatedMethod() {}
                            public int newlyDeprecatedField;
                        }
                        public class ReleasedHolder {
                            public void newlyDeprecatedKept() {}
                            public void newlyDeprecatedDocTagOnly() {}
                            public void newlyDeprecatedFinalized() {}
                            public void newlyDeprecatedReverted() {}
                            public void scheduledRemovalDeprecated() {}
                            public void unflaggedDeprecatedOverrideOfFlaggedIface() {}
                            public void flaggedDeprecatedOverrideOfFlaggedIface() {}
                            public void unflaggedDeprecatedOverrideOfRevertedIface() {}
                        }
                        @Deprecated
                        public class AlreadyDeprecatedClass {
                            @Deprecated
                            public void alreadyDeprecatedMethod() {}
                        }
                    """
                ),
            ),
            testFixture =
                TestFixture(
                    apiSurfaceRules = apiSurfaceRules,
                    checkSupportedInputFormats = false,
                ),
        ) {
            val previousCodebase = codebase
            runCodebaseTest(
                inputSet(
                    removedAnnotation,
                    java(
                        """
                            package test.pkg;
                            import android.annotation.FlaggedApi;
                            /** @deprecated newly deprecated outer class via doc tag only */
                            @FlaggedApi("test.pkg.flags.kept_flag")
                            public class ReleasedOuter {
                                @Deprecated
                                public ReleasedOuter() {}
                                @Deprecated
                                public void newlyDeprecatedInherited() {}
                                public void implicitlyDeprecatedMethod() {}
                                @Deprecated
                                public int newlyDeprecatedField;
                            }
                            @FlaggedApi("test.pkg.flags.kept_flag")
                            public class ReleasedUndeprecatedOuter {
                                public void undeprecatedMethod() {}
                                @Deprecated
                                public int newlyDeprecatedField;
                            }
                            @FlaggedApi("test.pkg.flags.iface_flag")
                            public interface UnreleasedFlaggedInterface {
                                void unflaggedDeprecatedOverrideOfFlaggedIface();
                                void flaggedDeprecatedOverrideOfFlaggedIface();
                            }
                            @FlaggedApi("test.pkg.flags.reverted_flag")
                            public interface RevertedFlaggedInterface {
                                void unflaggedDeprecatedOverrideOfRevertedIface();
                            }
                            public class ReleasedHolder
                                    implements UnreleasedFlaggedInterface, RevertedFlaggedInterface {
                                @FlaggedApi("test.pkg.flags.kept_flag")
                                @Deprecated
                                public void newlyDeprecatedKept() {}

                                /** @deprecated newly deprecated via doc tag only */
                                @FlaggedApi("test.pkg.flags.kept_flag")
                                public void newlyDeprecatedDocTagOnly() {}

                                @FlaggedApi("test.pkg.flags.finalized_flag")
                                @Deprecated
                                public void newlyDeprecatedFinalized() {}

                                @FlaggedApi("test.pkg.flags.reverted_flag")
                                @Deprecated
                                public void newlyDeprecatedReverted() {}

                                @Removed
                                @FlaggedApi("test.pkg.flags.kept_flag")
                                @Deprecated
                                public void scheduledRemovalDeprecated() {}

                                @Deprecated
                                @Override
                                public void unflaggedDeprecatedOverrideOfFlaggedIface() {}

                                @FlaggedApi("test.pkg.flags.kept_flag")
                                @Deprecated
                                @Override
                                public void flaggedDeprecatedOverrideOfFlaggedIface() {}

                                @Deprecated
                                @Override
                                public void unflaggedDeprecatedOverrideOfRevertedIface() {}
                            }
                            @FlaggedApi("test.pkg.flags.kept_flag")
                            @Deprecated
                            public class AlreadyDeprecatedClass {
                                @FlaggedApi("test.pkg.flags.kept_flag")
                                @Deprecated
                                public void alreadyDeprecatedMethod() {}
                            }
                            @FlaggedApi("test.pkg.flags.kept_flag")
                            @Deprecated
                            public class UnreleasedDeprecatedClass {}
                        """
                    ),
                ),
                testFixture =
                    TestFixture(
                        additionalClassPath = listOf(KnownJarFiles.stubAnnotationsJar),
                        apiSurfaceRules = apiSurfaceRules,
                        apiFlags =
                            ApiFlags(
                                listOf(
                                    ApiFlag("test.pkg.flags.kept_flag", KEEP),
                                    ApiFlag("test.pkg.flags.iface_flag", KEEP),
                                    ApiFlag("test.pkg.flags.finalized_flag", FINALIZE),
                                    ApiFlag("test.pkg.flags.reverted_flag", REVERT),
                                ),
                            ),
                        previouslyReleasedCodebase = previousCodebase,
                    ),
            ) {
                val keptFlagged = FlagState.additionFlag("test.pkg.flags.kept_flag", KEEP)
                val snapshot =
                    CodebaseSnapshotTaker.takeSnapshot(
                        codebase,
                        definitionVisitorFactory = ::NonFilteringDelegatingVisitor,
                        referenceVisitorFactory = ::NonFilteringDelegatingVisitor,
                        includeDocumentation = false,
                    )
                for (target in listOf(codebase, snapshot)) {
                    // Previously released outer class newly deprecated via `@deprecated` Javadoc
                    // tag, and its members (explicitly and implicitly deprecated) inheriting
                    // `@FlaggedApi` from `ReleasedOuter`.
                    val outer = target.assertClass("test.pkg.ReleasedOuter")
                    assertSame(FlagState.NONE, outer.selectedApi.flagState)
                    assertEquals(keptFlagged, outer.selectedApi.deprecatedFlagState)
                    assertEquals(
                        keptFlagged,
                        outer.assertConstructor(emptyList()).selectedApi.deprecatedFlagState,
                    )
                    assertEquals(
                        keptFlagged,
                        outer
                            .assertMethod("newlyDeprecatedInherited", emptyList())
                            .selectedApi
                            .deprecatedFlagState,
                    )
                    assertEquals(
                        keptFlagged,
                        outer
                            .assertMethod("implicitlyDeprecatedMethod", emptyList())
                            .selectedApi
                            .deprecatedFlagState,
                    )
                    assertEquals(
                        keptFlagged,
                        outer.assertField("newlyDeprecatedField").selectedApi.deprecatedFlagState,
                    )

                    // In a non-deprecated previously released `@FlaggedApi` outer class,
                    // non-deprecated members retain `FlagState.NONE`, while newly deprecated
                    // members inherit the flag.
                    val undeprecatedOuter = target.assertClass("test.pkg.ReleasedUndeprecatedOuter")
                    assertSame(FlagState.NONE, undeprecatedOuter.selectedApi.deprecatedFlagState)
                    assertSame(
                        FlagState.NONE,
                        undeprecatedOuter
                            .assertMethod("undeprecatedMethod", emptyList())
                            .selectedApi
                            .deprecatedFlagState,
                    )
                    assertEquals(
                        keptFlagged,
                        undeprecatedOuter
                            .assertField("newlyDeprecatedField")
                            .selectedApi
                            .deprecatedFlagState,
                    )

                    val holder = target.assertClass("test.pkg.ReleasedHolder")
                    val keptMethod = holder.assertMethod("newlyDeprecatedKept", emptyList())
                    assertSame(FlagState.NONE, keptMethod.selectedApi.flagState)
                    assertEquals(keptFlagged, keptMethod.selectedApi.deprecatedFlagState)

                    val docTagMethod = holder.assertMethod("newlyDeprecatedDocTagOnly", emptyList())
                    assertSame(FlagState.NONE, docTagMethod.selectedApi.flagState)
                    assertEquals(keptFlagged, docTagMethod.selectedApi.deprecatedFlagState)

                    // Finalized and reverted deprecation flags have `FlagState.NONE`.
                    assertSame(
                        FlagState.NONE,
                        holder
                            .assertMethod("newlyDeprecatedFinalized", emptyList())
                            .selectedApi
                            .deprecatedFlagState,
                    )
                    assertSame(
                        FlagState.NONE,
                        holder
                            .assertMethod("newlyDeprecatedReverted", emptyList())
                            .selectedApi
                            .deprecatedFlagState,
                    )

                    // Scheduled removal (`@Removed @FlaggedApi`) does not guard addition references
                    // in `@deprecated` (`hasRemovedAnnotation() == true`).
                    val scheduledRemoval =
                        holder.assertMethod("scheduledRemovalDeprecated", emptyList())
                    assertEquals(
                        FlagState.removalFlag("test.pkg.flags.kept_flag", KEEP),
                        scheduledRemoval.selectedApi.flagState,
                    )
                    assertSame(FlagState.NONE, scheduledRemoval.selectedApi.deprecatedFlagState)

                    // Previously released methods that newly implement an unreleased `@FlaggedApi`
                    // interface are not reverted when that interface is reverted, so
                    // `deprecatedFlagState` must not inherit overridden super-method flags.
                    val unflaggedIfaceOverride =
                        holder.assertMethod(
                            "unflaggedDeprecatedOverrideOfFlaggedIface",
                            emptyList(),
                        )
                    assertSame(FlagState.NONE, unflaggedIfaceOverride.selectedApi.flagState)
                    assertSame(
                        FlagState.NONE,
                        unflaggedIfaceOverride.selectedApi.deprecatedFlagState,
                    )
                    val flaggedIfaceOverride =
                        holder.assertMethod(
                            "flaggedDeprecatedOverrideOfFlaggedIface",
                            emptyList(),
                        )
                    assertSame(FlagState.NONE, flaggedIfaceOverride.selectedApi.flagState)
                    assertEquals(keptFlagged, flaggedIfaceOverride.selectedApi.deprecatedFlagState)
                    val revertedIfaceOverride =
                        holder.assertMethod(
                            "unflaggedDeprecatedOverrideOfRevertedIface",
                            emptyList(),
                        )
                    assertNull(revertedIfaceOverride.selectedApi.revertItem)
                    assertSame(
                        FlagState.NONE,
                        revertedIfaceOverride.selectedApi.deprecatedFlagState,
                    )

                    // Items that were already deprecated in `previouslyReleasedCodebase` keep their
                    // `@deprecated` tag on revert, so `deprecatedFlagState` must be
                    // `FlagState.NONE`.
                    val alreadyDeprecated = target.assertClass("test.pkg.AlreadyDeprecatedClass")
                    assertSame(FlagState.NONE, alreadyDeprecated.selectedApi.deprecatedFlagState)
                    assertSame(
                        FlagState.NONE,
                        alreadyDeprecated
                            .assertMethod("alreadyDeprecatedMethod", emptyList())
                            .selectedApi
                            .deprecatedFlagState,
                    )

                    // Unreleased `@FlaggedApi` items carry the flag directly in `flagState` and
                    // return `FlagState.NONE` from `deprecatedFlagState`.
                    val unreleased = target.assertClass("test.pkg.UnreleasedDeprecatedClass")
                    assertEquals(keptFlagged, unreleased.selectedApi.flagState)
                    assertSame(FlagState.NONE, unreleased.selectedApi.deprecatedFlagState)
                }
            }
        }
    }

    /**
     * Verify that Kotlin properties with exposed backing fields (`const val` and `@JvmField`)
     * delegate [SelectedApi.flagState] and [SelectedApi.deprecatedFlagState] to their backing field
     * against a `FieldItem`-only `previouslyReleasedCodebase`.
     */
    @RequiresCapabilities(Capability.KOTLIN, Capability.REVERTED_ITEMS)
    @SupportedInputFormats(InputFormat.KOTLIN)
    @Test
    fun `Test deprecatedFlagState on Kotlin exposed backing field properties`() {
        runCodebaseTest(
            inputSet(
                java(
                    """
                        package test.pkg;
                        public class Holder {
                            public static final int NEWLY_DEPRECATED_CONST = 1;
                            @Deprecated
                            public static final int ALREADY_DEPRECATED_CONST = 2;
                        }
                    """
                ),
                com.android.tools.metalava.testing.kotlin(
                    """
                        package test.pkg
                        class Unused
                    """
                ),
            ),
            testFixture = TestFixture(checkSupportedInputFormats = false),
        ) {
            val previousCodebase = codebase
            runCodebaseTest(
                inputSet(
                    com.android.tools.metalava.testing.kotlin(
                        """
                            package test.pkg
                            import android.annotation.FlaggedApi
                            object Holder {
                                @FlaggedApi("test.pkg.flags.kept_flag")
                                @Deprecated("newly deprecated")
                                const val NEWLY_DEPRECATED_CONST: Int = 1

                                @FlaggedApi("test.pkg.flags.kept_flag")
                                @Deprecated("already deprecated")
                                const val ALREADY_DEPRECATED_CONST: Int = 2

                                @FlaggedApi("test.pkg.flags.kept_flag")
                                @Deprecated("unreleased")
                                const val UNRELEASED_CONST: Int = 3
                            }
                        """
                    ),
                ),
                testFixture =
                    TestFixture(
                        additionalClassPath = listOf(KnownJarFiles.stubAnnotationsJar),
                        apiFlags = ApiFlags(listOf(ApiFlag("test.pkg.flags.kept_flag", KEEP))),
                        previouslyReleasedCodebase = previousCodebase,
                    ),
            ) {
                val keptFlagged = FlagState.additionFlag("test.pkg.flags.kept_flag", KEEP)
                val holder = codebase.assertClass("test.pkg.Holder")

                val newlyDepProp = holder.assertProperty("NEWLY_DEPRECATED_CONST")
                assertSame(FlagState.NONE, newlyDepProp.selectedApi.flagState)
                assertEquals(keptFlagged, newlyDepProp.selectedApi.deprecatedFlagState)

                val alreadyDepProp = holder.assertProperty("ALREADY_DEPRECATED_CONST")
                assertSame(FlagState.NONE, alreadyDepProp.selectedApi.flagState)
                assertSame(FlagState.NONE, alreadyDepProp.selectedApi.deprecatedFlagState)

                val unreleasedProp = holder.assertProperty("UNRELEASED_CONST")
                assertEquals(keptFlagged, unreleasedProp.selectedApi.flagState)
                assertSame(FlagState.NONE, unreleasedProp.selectedApi.deprecatedFlagState)
            }
        }
    }

    @RequiresCapabilities(Capability.REVERTED_ITEMS)
    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test reverting override skips static interface method for default interface method`() {
        runCodebaseTest(
            inputSet(
                java(
                    """
                        package test.pkg;
                        public interface AlphaFactory {
                            static void make() {}
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public interface DefaultMaker {
                            default void make() {}
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class Sub implements AlphaFactory, DefaultMaker {
                            public Sub() {}
                        }
                    """
                ),
            ),
            testFixture = TestFixture(checkSupportedInputFormats = false),
        ) {
            val previousCodebase = codebase
            runCodebaseTest(
                inputSet(
                    java(
                        """
                            package test.pkg;
                            public interface AlphaFactory {
                                static void make() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            public interface DefaultMaker {
                                default void make() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            import android.annotation.FlaggedApi;
                            public class Sub implements AlphaFactory, DefaultMaker {
                                public Sub() {}
                                @FlaggedApi("test.pkg.flags.reverted_flag")
                                @Override
                                public void make() {}
                            }
                        """
                    ),
                ),
                testFixture =
                    TestFixture(
                        additionalClassPath = listOf(KnownJarFiles.stubAnnotationsJar),
                        apiFlags =
                            ApiFlags(listOf(ApiFlag("test.pkg.flags.reverted_flag", REVERT))),
                        previouslyReleasedCodebase = previousCodebase,
                    ),
            ) {
                val subMake = codebase.assertClass("test.pkg.Sub").assertMethod("make", emptyList())
                val revertItem = subMake.selectedApi.revertItem as MethodItem

                assertFalse(revertItem.modifiers.isStatic)
                assertFalse(revertItem.modifiers.isDefault)
                assertEquals("test.pkg.Sub", revertItem.containingClass.qualifiedName)
                assertEquals("test.pkg.DefaultMaker", revertItem.inheritedFrom?.qualifiedName)
            }
        }
    }

    @RequiresCapabilities(Capability.REVERTED_ITEMS)
    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test computeSuperMethodsAdditionFlagState ignores reverted interface super methods`() {
        runCodebaseTest(
            inputSet(
                java(
                    """
                        package test.pkg;
                        public interface ExistingInterface {
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class Host {
                            public Host() {}
                        }
                    """
                ),
            ),
            testFixture = TestFixture(checkSupportedInputFormats = false),
        ) {
            val previousCodebase = codebase
            runCodebaseTest(
                inputSet(
                    java(
                        """
                            package test.pkg;
                            import android.annotation.FlaggedApi;
                            public interface ExistingInterface {
                                @FlaggedApi("test.pkg.flags.kept_flag")
                                default void doWork() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            import android.annotation.FlaggedApi;
                            @FlaggedApi("test.pkg.flags.reverted_flag")
                            public class Host implements ExistingInterface {
                                public Host() {}
                                @FlaggedApi("test.pkg.flags.finalized_flag")
                                @Override
                                public void doWork() {}
                            }
                        """
                    ),
                ),
                testFixture =
                    TestFixture(
                        additionalClassPath = listOf(KnownJarFiles.stubAnnotationsJar),
                        apiFlags =
                            ApiFlags(
                                listOf(
                                    ApiFlag("test.pkg.flags.kept_flag", KEEP),
                                    ApiFlag("test.pkg.flags.reverted_flag", REVERT),
                                    ApiFlag("test.pkg.flags.finalized_flag", FINALIZE),
                                )
                            ),
                        previouslyReleasedCodebase = previousCodebase,
                    ),
            ) {
                val hostDoWork =
                    codebase.assertClass("test.pkg.Host").assertMethod("doWork", emptyList())

                assertSame(FlagState.NONE, hostDoWork.selectedApi.flagState)
            }
        }
    }

    @RequiresCapabilities(Capability.REVERTED_ITEMS)
    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test SelectedApiUpdater propagates revert through effectiveSuperMethods`() {
        runCodebaseTest(
            inputSet(
                java(
                    """
                        package test.pkg;
                        public class OldSuper {
                            public OldSuper() {}
                            public void oldMethod() {}
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class UnrelatedSuper {
                            public UnrelatedSuper() {}
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class Mid extends OldSuper {
                            public Mid() {}
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class Sub extends Mid {
                            public Sub() {}
                            public void oldMethod() {}
                        }
                    """
                ),
            ),
            testFixture = TestFixture(checkSupportedInputFormats = false),
        ) {
            val previousCodebase = codebase
            runCodebaseTest(
                inputSet(
                    java(
                        """
                            package test.pkg;
                            import android.annotation.FlaggedApi;
                            public class OldSuper {
                                public OldSuper() {}
                                @Deprecated
                                @FlaggedApi("test.pkg.flags.reverted_flag")
                                public void oldMethod() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            public class UnrelatedSuper {
                                public UnrelatedSuper() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            import android.annotation.FlaggedApi;
                            @FlaggedApi("test.pkg.flags.reverted_flag")
                            public class Mid extends UnrelatedSuper {
                                public Mid() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            public class Sub extends Mid {
                                public Sub() {}
                                @Deprecated
                                public void oldMethod() {}
                            }
                        """
                    ),
                ),
                testFixture =
                    TestFixture(
                        additionalClassPath = listOf(KnownJarFiles.stubAnnotationsJar),
                        apiFlags =
                            ApiFlags(listOf(ApiFlag("test.pkg.flags.reverted_flag", REVERT))),
                        previouslyReleasedCodebase = previousCodebase,
                    ),
            ) {
                val subMethod =
                    codebase.assertClass("test.pkg.Sub").assertMethod("oldMethod", emptyList())

                assertTrue(subMethod.selectedApi.revert)
            }
        }
    }

    @RequiresCapabilities(Capability.REVERTED_ITEMS)
    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test snapshot preserves wasPreviouslyReleased and contentApiVariants on reverted class`() {
        val rules = publicSystemModuleRules
        runCodebaseTest(
            inputSet(
                java(
                    """
                        package test.pkg;
                        public class RevertedHost {
                            public RevertedHost() {}
                        }
                    """
                ),
            ),
            testFixture =
                TestFixture(
                    apiSurfaceRules = rules,
                    checkSupportedInputFormats = false,
                ),
        ) {
            val previousCodebase = codebase
            runCodebaseTest(
                inputSet(
                    listOf(
                        java(
                            """
                                package test.pkg;
                                import android.annotation.FlaggedApi;
                                @FlaggedApi("test.pkg.flags.reverted_flag")
                                public class RevertedHost implements AutoCloseable {
                                    public RevertedHost() {}
                                    @Override
                                    public void close() {}
                                    $SYSTEM_API
                                    @FlaggedApi("test.pkg.flags.kept_flag")
                                    public void keptSystemMethod() {}
                                }
                            """
                        ),
                    ) + TestableApiSurfaces.annotationSources
                ),
                testFixture =
                    TestFixture(
                        additionalClassPath = listOf(KnownJarFiles.stubAnnotationsJar),
                        apiSurfaceRules = rules,
                        apiFlags =
                            ApiFlags(
                                listOf(
                                    ApiFlag("test.pkg.flags.reverted_flag", REVERT),
                                    ApiFlag("test.pkg.flags.kept_flag", KEEP),
                                )
                            ),
                        previouslyReleasedCodebase = previousCodebase,
                    ),
            ) {
                val systemCore =
                    rules.apiSurfaces.byName["system"]!!.variantFor(ApiVariantType.CORE)
                val sourceHost = codebase.assertClass("test.pkg.RevertedHost")
                assertTrue(systemCore in sourceHost.selectedApi.contentApiVariants)
                assertTrue(sourceHost.selectedApi.wasPreviouslyReleased())

                val snapshot =
                    CodebaseSnapshotTaker.takeSnapshot(
                        codebase,
                        definitionVisitorFactory = ::NonFilteringDelegatingVisitor,
                        referenceVisitorFactory = ::NonFilteringDelegatingVisitor,
                        includeDocumentation = false,
                    )
                val snapshotHost = snapshot.assertClass("test.pkg.RevertedHost")

                assertTrue(systemCore in snapshotHost.selectedApi.contentApiVariants)
                assertTrue(snapshotHost.selectedApi.wasPreviouslyReleased())
            }
        }
    }

    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test SelectedApi handles mixed-flag supertype inversion cycle without StackOverflowError`() {
        val rules = publicSystemModuleRules
        runCodebaseTest(
            inputSet(
                java(
                    """
                        package test.pkg;
                        public class B {
                            public B() {}
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class A extends B {
                            public A() {}
                        }
                    """
                ),
            ),
            testFixture =
                TestFixture(
                    apiSurfaceRules = rules,
                    checkSupportedInputFormats = false,
                ),
        ) {
            val previousCodebase = codebase
            runCodebaseTest(
                inputSet(
                    listOf(
                        java(
                            """
                                package test.pkg;
                                import android.annotation.FlaggedApi;
                                @FlaggedApi("test.pkg.flags.reverted_flag")
                                public class A {
                                    public A() {}
                                    @FlaggedApi("test.pkg.flags.kept_flag")
                                    public void keptCycle() {}
                                    $HIDE
                                    public void hiddenCycle() {}
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;
                                import android.annotation.FlaggedApi;
                                @FlaggedApi("test.pkg.flags.kept_flag")
                                public class B extends A {
                                    public B() {}
                                    @FlaggedApi("test.pkg.flags.kept_flag")
                                    public void keptCycle() {}
                                    $HIDE
                                    public void hiddenCycle() {}
                                }
                            """
                        ),
                    ) + TestableApiSurfaces.annotationSources
                ),
                testFixture =
                    TestFixture(
                        additionalClassPath = listOf(KnownJarFiles.stubAnnotationsJar),
                        apiSurfaceRules = rules,
                        apiFlags =
                            ApiFlags(
                                listOf(
                                    ApiFlag("test.pkg.flags.reverted_flag", REVERT),
                                    ApiFlag("test.pkg.flags.kept_flag", KEEP),
                                )
                            ),
                        previouslyReleasedCodebase = previousCodebase,
                    ),
            ) {
                val classA = codebase.assertClass("test.pkg.A")
                val classB = codebase.assertClass("test.pkg.B")
                val keptFlag = FlagState.additionFlag("test.pkg.flags.kept_flag", KEEP)

                assertEquals(
                    ApiVariantSet.EMPTY,
                    classA.assertMethod("hiddenCycle", emptyList()).selectedApi.itemApiVariants,
                )
                assertEquals(
                    ApiVariantSet.EMPTY,
                    classB.assertMethod("hiddenCycle", emptyList()).selectedApi.itemApiVariants,
                )
                assertEquals(
                    keptFlag,
                    classA.assertMethod("keptCycle", emptyList()).selectedApi.flagState,
                )
                assertEquals(
                    keptFlag,
                    classB.assertMethod("keptCycle", emptyList()).selectedApi.flagState,
                )
                assertEquals(
                    keptFlag,
                    classA
                        .assertMethod("keptCycle", emptyList())
                        .selectedApi
                        .codeReferenceFlagState,
                )
                assertEquals(
                    keptFlag,
                    classB
                        .assertMethod("keptCycle", emptyList())
                        .selectedApi
                        .codeReferenceFlagState,
                )
            }
        }
    }

    @Test
    fun `Test SelectedApi memoizes flagState across deep diamond interface hierarchies`() {
        val depth = 24
        val javaBody = buildString {
            appendLine("package test.pkg;")
            appendLine("import android.annotation.FlaggedApi;")
            appendLine("public interface Diamond {")
            appendLine("    interface D0 {")
            appendLine("        @FlaggedApi(\"test.pkg.flags.kept_flag\")")
            appendLine("        void f();")
            appendLine("    }")
            for (i in 1..depth) {
                appendLine("    interface B$i extends D${i - 1} { @Override void f(); }")
                appendLine("    interface C$i extends D${i - 1} { @Override void f(); }")
                appendLine("    interface D$i extends B$i, C$i { @Override void f(); }")
            }
            appendLine("}")
        }
        val signatureBody = buildString {
            appendLine("// Signature format: 2.0")
            appendLine("package test.pkg {")
            appendLine("  public interface Diamond {")
            appendLine("  }")
            appendLine("  public static interface Diamond.D0 {")
            appendLine("    method @FlaggedApi(\"test.pkg.flags.kept_flag\") public void f();")
            appendLine("  }")
            for (i in 1..depth) {
                appendLine(
                    "  public static interface Diamond.B$i extends test.pkg.Diamond.D${i - 1} {"
                )
                appendLine("    method public void f();")
                appendLine("  }")
                appendLine(
                    "  public static interface Diamond.C$i extends test.pkg.Diamond.D${i - 1} {"
                )
                appendLine("    method public void f();")
                appendLine("  }")
                appendLine(
                    "  public static interface Diamond.D$i extends test.pkg.Diamond.B$i test.pkg.Diamond.C$i {"
                )
                appendLine("    method public void f();")
                appendLine("  }")
            }
            appendLine("}")
        }

        runCodebaseTest(
            inputSet(java(javaBody)),
            inputSet(signature(signatureBody)),
            testFixture =
                TestFixture(
                    additionalClassPath = listOf(KnownJarFiles.stubAnnotationsJar),
                    apiFlags = ApiFlags(listOf(ApiFlag("test.pkg.flags.kept_flag", KEEP))),
                ),
        ) {
            val leafMethod =
                codebase.assertClass("test.pkg.Diamond.D$depth").assertMethod("f", emptyList())
            val expectedFlag = FlagState.additionFlag("test.pkg.flags.kept_flag", KEEP)
            assertEquals(expectedFlag, leafMethod.selectedApi.flagState)
            assertEquals(expectedFlag, leafMethod.selectedApi.codeReferenceFlagState)
        }
    }

    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test SelectedApi handles 3-node mixed-flag supertype cycle without dropping sibling flag`() {
        val rules = publicSystemModuleRules
        runCodebaseTest(
            inputSet(
                java(
                    """
                        package test.pkg;
                        public interface E {}
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public interface C {}
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public interface B extends C {}
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public interface A extends B {}
                    """
                ),
            ),
            testFixture =
                TestFixture(
                    apiSurfaceRules = rules,
                    checkSupportedInputFormats = false,
                ),
        ) {
            val previousCodebase = codebase
            runCodebaseTest(
                inputSet(
                    listOf(
                        java(
                            """
                                package test.pkg;
                                import android.annotation.FlaggedApi;
                                public interface E {
                                    @FlaggedApi("test.pkg.flags.kept_flag_e")
                                    void f();
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;
                                import android.annotation.FlaggedApi;
                                @FlaggedApi("test.pkg.flags.reverted_flag")
                                public interface A {
                                    @FlaggedApi("test.pkg.flags.kept_flag_a")
                                    void f();
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;
                                public interface B extends C, E {
                                    @Override
                                    void f();
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;
                                public interface C extends A {
                                    @Override
                                    void f();
                                }
                            """
                        ),
                    ) + TestableApiSurfaces.annotationSources
                ),
                testFixture =
                    TestFixture(
                        additionalClassPath = listOf(KnownJarFiles.stubAnnotationsJar),
                        apiSurfaceRules = rules,
                        apiFlags =
                            ApiFlags(
                                listOf(
                                    ApiFlag("test.pkg.flags.reverted_flag", REVERT),
                                    ApiFlag("test.pkg.flags.kept_flag_a", KEEP),
                                    ApiFlag("test.pkg.flags.kept_flag_e", KEEP),
                                )
                            ),
                        previouslyReleasedCodebase = previousCodebase,
                    ),
            ) {
                val methodA = codebase.assertClass("test.pkg.A").assertMethod("f", emptyList())
                val methodB = codebase.assertClass("test.pkg.B").assertMethod("f", emptyList())
                val methodC = codebase.assertClass("test.pkg.C").assertMethod("f", emptyList())
                val keptFlagA = FlagState.additionFlag("test.pkg.flags.kept_flag_a", KEEP)
                val keptFlagE = FlagState.additionFlag("test.pkg.flags.kept_flag_e", KEEP)

                val expectedFlag = keptFlagA combineWith keptFlagE
                assertEquals(expectedFlag, methodA.selectedApi.flagState)
                assertEquals(expectedFlag, methodB.selectedApi.flagState)
                assertEquals(expectedFlag, methodC.selectedApi.flagState)
                assertEquals(expectedFlag, methodA.selectedApi.codeReferenceFlagState)
                assertEquals(expectedFlag, methodB.selectedApi.codeReferenceFlagState)
                assertEquals(expectedFlag, methodC.selectedApi.codeReferenceFlagState)
            }
        }
    }

    /**
     * Verify that a removed (`@removed` / finalized removal) previously released method overriding
     * a `KEEP`-flagged super method does not inherit the super method's addition flag into
     * `codeReferenceFlagState`.
     */
    @RequiresCapabilities(Capability.REVERTED_ITEMS)
    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test removed method overriding flagged super method does not inherit codeReferenceFlagState`() {
        val apiSurfaces = ApiSurfaces.create()
        val rulesWithRemoved =
            ApiSurfaceRules(
                apiSurfaces,
                mapOf("main" to listOf(SurfaceSelectionRule.unannotated)),
                listOf(
                    SurfaceSelectionRule.createAnnotationRule(
                        "test.pkg.Removed",
                        effect = SurfaceSelectionRule.Effect.REMOVED,
                    )
                ),
            )
        val removedAnnotation =
            java(
                """
                    package test.pkg;
                    import java.lang.annotation.Retention;
                    import java.lang.annotation.RetentionPolicy;
                    @Retention(RetentionPolicy.SOURCE)
                    public @interface Removed {}
                """
            )
        runCodebaseTest(
            inputSet(
                removedAnnotation,
                java(
                    """
                        package test.pkg;
                        public abstract class RemovedChild {
                            public abstract void action();
                        }
                    """
                ),
            ),
            testFixture =
                TestFixture(
                    apiSurfaceRules = rulesWithRemoved,
                    checkSupportedInputFormats = false,
                ),
        ) {
            val previousCodebase = codebase
            runCodebaseTest(
                inputSet(
                    removedAnnotation,
                    java(
                        """
                            package test.pkg;
                            import android.annotation.FlaggedApi;
                            public interface FlaggedParent {
                                @FlaggedApi("test.pkg.flags.kept_flag")
                                void action();
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            @Removed
                            public abstract class RemovedChild implements FlaggedParent {
                                @Override
                                public abstract void action();
                            }
                        """
                    ),
                ),
                testFixture =
                    TestFixture(
                        additionalClassPath = listOf(KnownJarFiles.stubAnnotationsJar),
                        apiSurfaceRules = rulesWithRemoved,
                        apiFlags = ApiFlags(listOf(ApiFlag("test.pkg.flags.kept_flag", KEEP))),
                        previouslyReleasedCodebase = previousCodebase,
                    ),
            ) {
                val childAction =
                    codebase
                        .assertClass("test.pkg.RemovedChild")
                        .assertMethod("action", emptyList())
                assertEquals(FlagState.REMOVED, childAction.selectedApi.flagState)
                assertEquals(FlagState.REMOVED, childAction.selectedApi.codeReferenceFlagState)
            }
        }
    }

    @RequiresCapabilities(Capability.REVERTED_ITEMS)
    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test effective supertype and supermethod helpers handle cycles, detached inheritedFrom, and generic reverts`() {
        runCodebaseTest(
            inputSet(
                java(
                    """
                        package test.pkg;
                        public class CycleA {
                            public CycleA() {}
                            public void ping() {}
                            public void onlyOnA() {}
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class CycleB extends CycleA {
                            public CycleB() {}
                            @Override
                            public void ping() {}
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public interface I1 {
                            void run();
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public interface I2 extends I1 {
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public interface MyConsumer<T> {
                            void accept(T value);
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class GenericHost implements MyConsumer<String> {
                            public GenericHost() {}
                            @Override
                            public void accept(String value) {}
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public interface HiddenRoot {
                            void fromHidden();
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class HiddenBase implements HiddenRoot {
                            public HiddenBase() {}
                            @Override
                            public void fromHidden() {}
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class PublicParent {
                            public PublicParent() {}
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class PublicChild extends PublicParent {
                            public PublicChild() {}
                        }
                    """
                ),
            ),
            testFixture = TestFixture(checkSupportedInputFormats = false),
        ) {
            val previousCodebase = codebase
            runCodebaseTest(
                inputSet(
                    java(
                        """
                            package test.pkg;
                            import android.annotation.FlaggedApi;
                            @FlaggedApi("test.pkg.flags.kept_flag")
                            public class CycleA extends CycleB {
                                public CycleA() {}
                                @Override
                                public void ping() {}
                                public void onlyOnA() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            import android.annotation.FlaggedApi;
                            @FlaggedApi("test.pkg.flags.reverted_flag")
                            public class CycleB {
                                public CycleB() {}
                                public void ping() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            import android.annotation.FlaggedApi;
                            @FlaggedApi("test.pkg.flags.kept_flag")
                            public interface I1 extends I2 {
                                void run();
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            import android.annotation.FlaggedApi;
                            @FlaggedApi("test.pkg.flags.reverted_flag")
                            public interface I2 {
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            public interface MyConsumer<T> {
                                void accept(T value);
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            import android.annotation.FlaggedApi;
                            @FlaggedApi("test.pkg.flags.reverted_flag")
                            public class GenericHost implements MyConsumer<Object> {
                                public GenericHost() {}
                                @Override
                                public void accept(Object value) {}
                                public void accept(String value) {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            public interface HiddenRoot {
                                void fromHidden();
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            public class HiddenBase implements HiddenRoot {
                                public HiddenBase() {}
                                @Override
                                public void fromHidden() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            import android.annotation.FlaggedApi;
                            @FlaggedApi("test.pkg.flags.reverted_flag")
                            public class PublicParent extends HiddenBase {
                                public PublicParent() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            public class PublicChild extends PublicParent {
                                public PublicChild() {}
                            }
                        """
                    ),
                ),
                testFixture =
                    TestFixture(
                        additionalClassPath = listOf(KnownJarFiles.stubAnnotationsJar),
                        apiFlags =
                            ApiFlags(
                                listOf(
                                    ApiFlag("test.pkg.flags.kept_flag", KEEP),
                                    ApiFlag("test.pkg.flags.reverted_flag", REVERT),
                                )
                            ),
                        previouslyReleasedCodebase = previousCodebase,
                    ),
            ) {
                // Mixed-flag cycles must terminate cleanly without StackOverflowError or infinite
                // sequences.
                val neverMatch =
                    object : FilterPredicate() {
                        override fun test(t: SelectableItem) = false
                    }
                val cycleA = codebase.assertClass("test.pkg.CycleA")
                val cycleB = codebase.assertClass("test.pkg.CycleB")
                assertEquals(listOf(cycleB), cycleA.effectiveAllSuperClasses().toList())
                assertEquals(listOf(cycleA), cycleB.effectiveAllSuperClasses().toList())
                val cycleAPing = cycleA.assertMethod("ping", emptyList())
                val cycleBPing = cycleB.assertMethod("ping", emptyList())
                assertEquals(listOf(cycleBPing), cycleAPing.effectiveSuperMethods())
                assertNull(cycleAPing.findEffectivePredicateSuperMethod(neverMatch))
                val cycleAOnly = cycleA.assertMethod("onlyOnA", emptyList())
                assertEquals(emptyList(), cycleAOnly.effectiveSuperMethods())
                assertNull(cycleAOnly.findEffectivePredicateSuperMethod(null))

                val i1 = codebase.assertClass("test.pkg.I1")
                val i2 = codebase.assertClass("test.pkg.I2")
                assertEquals(listOf(i1, i2), i1.effectiveAllInterfaces().toList())
                assertEquals(listOf(i2, i1), i2.effectiveAllInterfaces().toList())
                val i1Run = i1.assertMethod("run", emptyList())
                assertEquals(emptyList(), i1Run.effectiveSuperMethods())
                assertNull(i1Run.findEffectivePredicateSuperMethod(null))
                assertNull(i1Run.findEffectivePredicateSuperMethod(neverMatch))

                // Generic type argument reverted from MyConsumer<Object> back to
                // MyConsumer<String>: effectiveMapTypeVariables and effectiveSuperMethods follow
                // the effective hierarchy.
                val myConsumer = codebase.assertClass("test.pkg.MyConsumer")
                val genericHost = codebase.assertClass("test.pkg.GenericHost")
                val bindings = genericHost.effectiveMapTypeVariables(myConsumer)
                assertEquals(
                    "java.lang.String",
                    bindings[myConsumer.typeParameterList.single()]?.toTypeString(),
                )
                val acceptString = genericHost.assertMethod("accept", listOf("java.lang.String"))
                val consumerAccept = myConsumer.assertMethod("accept", listOf("T"))
                assertEquals(listOf(consumerAccept), acceptString.effectiveSuperMethods())

                // When an intermediate ancestor (PublicParent) reverts away extends HiddenBase, a
                // method duplicated onto PublicChild with inheritedFrom == HiddenBase must not
                // traverse HiddenBase's supertypes.
                val hiddenBase = codebase.assertClass("test.pkg.HiddenBase")
                val publicChild = codebase.assertClass("test.pkg.PublicChild")
                val duplicatedMethod =
                    hiddenBase.assertMethod("fromHidden", emptyList()).duplicate(publicChild)
                assertEquals(emptyList(), duplicatedMethod.effectiveSuperMethods())
            }
        }
    }

    @RequiresCapabilities(Capability.REVERTED_ITEMS)
    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test effectiveMapTypeVariables rebinds renamed type params and links multi-level reverted intermediates`() {
        runCodebaseTest(
            inputSet(
                java(
                    """
                        package test.pkg;
                        public interface Root<R> {
                            void consume(R value);
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class Mid<T> implements Root<T> {
                            public Mid() {}
                            @Override
                            public void consume(T value) {}
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class Sub extends Mid<String> {
                            public Sub() {}
                        }
                    """
                ),
            ),
            testFixture = TestFixture(checkSupportedInputFormats = false),
        ) {
            val previousCodebase = codebase
            runCodebaseTest(
                inputSet(
                    java(
                        """
                            package test.pkg;
                            public interface Root<R> {
                                void consume(R value);
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            import android.annotation.FlaggedApi;
                            @FlaggedApi("test.pkg.flags.reverted_flag")
                            public class Mid<U, Extra> {
                                public Mid() {}
                                public void consume(U value) {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            public class Sub extends Mid<String, Integer> {
                                public Sub() {}
                            }
                        """
                    ),
                ),
                testFixture =
                    TestFixture(
                        additionalClassPath = listOf(KnownJarFiles.stubAnnotationsJar),
                        apiFlags =
                            ApiFlags(
                                listOf(
                                    ApiFlag("test.pkg.flags.reverted_flag", REVERT),
                                )
                            ),
                        previouslyReleasedCodebase = previousCodebase,
                    ),
            ) {
                val root = codebase.assertClass("test.pkg.Root")
                val mid = codebase.assertClass("test.pkg.Mid")
                val sub = codebase.assertClass("test.pkg.Sub")
                val rootParam = root.typeParameterList.single()

                // Mid reverted from `<U, Extra>` (no Root) back to `<T> implements Root<T>`.
                // Rebinding old `T` by index to current `U` allows `Mid.effectiveMapTypeVariables`
                // to map `Root.R -> Mid.U` and `Sub.effectiveMapTypeVariables` to link across
                // `Mid` to map `Root.R -> java.lang.String`.
                assertEquals(
                    "U",
                    mid.effectiveMapTypeVariables(root)[rootParam]?.toTypeString(),
                )
                assertEquals(
                    "java.lang.String",
                    sub.effectiveMapTypeVariables(root)[rootParam]?.toTypeString(),
                )
            }
        }
    }

    @RequiresCapabilities(Capability.REVERTED_ITEMS)
    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test effectiveMapTypeVariables handles inner outer rebinding, dual revert arity changes, raw erasure, and arrays`() {
        runCodebaseTest(
            inputSet(
                java(
                    """
                        package test.pkg;
                        public interface Root<R> {
                            void consume(R value);
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class Outer<T> {
                            public class Inner implements Root<T> {
                                @Override
                                public void consume(T value) {}
                            }
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class SubInner extends Outer<String>.Inner {
                            public SubInner(Outer<String> outer) { outer.super(); }
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class MidPrepended<T> implements Root<T> {
                            @Override
                            public void consume(T value) {}
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class SubPrepended extends MidPrepended<String> {}
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class MidDropped<T> implements Root<T> {
                            @Override
                            public void consume(T value) {}
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class SubDropped extends MidDropped<String> {}
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class MidConcrete<X> implements Root<String> {
                            @Override
                            public void consume(String value) {}
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class RawSub extends MidConcrete {}
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class MidArray<X> implements Root<X[]> {
                            @Override
                            public void consume(X[] value) {}
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class SubArray extends MidArray<String> {}
                    """
                ),
            ),
            testFixture = TestFixture(checkSupportedInputFormats = false),
        ) {
            val previousCodebase = codebase
            runCodebaseTest(
                inputSet(
                    java(
                        """
                            package test.pkg;
                            public interface Root<R> {
                                void consume(R value);
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            import android.annotation.FlaggedApi;
                            public class Outer<T> {
                                @FlaggedApi("test.pkg.flags.reverted_flag")
                                public class Inner {
                                    public void consume(T value) {}
                                }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            public class SubInner extends Outer<String>.Inner {
                                public SubInner(Outer<String> outer) { outer.super(); }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            import android.annotation.FlaggedApi;
                            @FlaggedApi("test.pkg.flags.reverted_flag")
                            public class MidPrepended<Extra, T> {
                                public void consume(T value) {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            import android.annotation.FlaggedApi;
                            @FlaggedApi("test.pkg.flags.reverted_flag")
                            public class SubPrepended {}
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            import android.annotation.FlaggedApi;
                            @FlaggedApi("test.pkg.flags.reverted_flag")
                            public class MidDropped {}
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            import android.annotation.FlaggedApi;
                            @FlaggedApi("test.pkg.flags.reverted_flag")
                            public class SubDropped {}
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            public class MidConcrete<X> implements Root<String> {
                                @Override
                                public void consume(String value) {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            import android.annotation.FlaggedApi;
                            @FlaggedApi("test.pkg.flags.reverted_flag")
                            public class RawSub {}
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            public class MidArray<X> implements Root<X[]> {
                                @Override
                                public void consume(X[] value) {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            import android.annotation.FlaggedApi;
                            @FlaggedApi("test.pkg.flags.reverted_flag")
                            public class SubArray {}
                        """
                    ),
                ),
                testFixture =
                    TestFixture(
                        additionalClassPath = listOf(KnownJarFiles.stubAnnotationsJar),
                        apiFlags =
                            ApiFlags(
                                listOf(
                                    ApiFlag("test.pkg.flags.reverted_flag", REVERT),
                                )
                            ),
                        previouslyReleasedCodebase = previousCodebase,
                    ),
            ) {
                val root = codebase.assertClass("test.pkg.Root")
                val rootParam = root.typeParameterList.single()

                assertEquals(
                    "java.lang.String",
                    codebase
                        .assertClass("test.pkg.SubInner")
                        .effectiveMapTypeVariables(root)[rootParam]
                        ?.toTypeString(),
                )
                assertEquals(
                    "java.lang.String",
                    codebase
                        .assertClass("test.pkg.SubPrepended")
                        .effectiveMapTypeVariables(root)[rootParam]
                        ?.toTypeString(),
                )
                assertEquals(
                    "java.lang.String",
                    codebase
                        .assertClass("test.pkg.SubDropped")
                        .effectiveMapTypeVariables(root)[rootParam]
                        ?.toTypeString(),
                )
                assertEquals(
                    "java.lang.Object",
                    codebase
                        .assertClass("test.pkg.RawSub")
                        .effectiveMapTypeVariables(root)[rootParam]
                        ?.toTypeString(),
                )
                assertEquals(
                    "java.lang.String[]",
                    codebase
                        .assertClass("test.pkg.SubArray")
                        .effectiveMapTypeVariables(root)[rootParam]
                        ?.toTypeString(),
                )
            }
        }
    }

    /**
     * Verify that `effectiveMapTypeVariables` and `effectiveSuperMethods` resolve unqualified inner
     * supertypes through the enclosing class's effective post-revert hierarchy and propagate
     * rawness across multi-hop enclosing raw supertypes.
     */
    @RequiresCapabilities(Capability.REVERTED_ITEMS)
    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test effectiveMapTypeVariables on unqualified inner supertype with reverting enclosing class`() {
        runCodebaseTest(
            inputSet(
                java(
                    """
                        package test.pkg;
                        public class Base<T> {
                            public Base() {}
                            public class BaseInner {
                                public BaseInner() {}
                                public void accept(T value) {}
                            }
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class Outer extends Base<String> {
                            public Outer() {}
                            public class SubInner extends Base.BaseInner {
                                public SubInner() {}
                                @Override
                                public void accept(String value) {}
                            }
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class GenericSuper<X extends Number> {
                            public GenericSuper() {}
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class RawOuter<R> {
                            public RawOuter() {}
                            public class RawBase extends GenericSuper<Integer> {
                                public RawBase() {}
                            }
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class MidRawOuter extends RawOuter {
                            public MidRawOuter() {}
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class SubRawOuter extends MidRawOuter {
                            public SubRawOuter() {}
                            public class SubRawDerived extends RawBase {
                                public SubRawDerived() {}
                            }
                        }
                    """
                ),
            ),
            testFixture = TestFixture(checkSupportedInputFormats = false),
        ) {
            val previousCodebase = codebase
            runCodebaseTest(
                inputSet(
                    java(
                        """
                            package test.pkg;
                            public class Base<T> {
                                public Base() {}
                                public class BaseInner {
                                    public BaseInner() {}
                                    public void accept(T value) {}
                                }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            public class NewBase<T> extends Base<T> {
                                public NewBase() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            import android.annotation.FlaggedApi;
                            @FlaggedApi("test.pkg.flags.reverted_flag")
                            public class Outer extends NewBase<Integer> {
                                public Outer() {}
                                public class SubInner extends Base.BaseInner {
                                    public SubInner() {}
                                    public void accept(String value) {}
                                }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            public class GenericSuper<X extends Number> {
                                public GenericSuper() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            public class RawOuter<R> {
                                public RawOuter() {}
                                public class RawBase extends GenericSuper<Integer> {
                                    public RawBase() {}
                                }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            public class MidRawOuter extends RawOuter {
                                public MidRawOuter() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            import android.annotation.FlaggedApi;
                            @FlaggedApi("test.pkg.flags.reverted_flag")
                            public class SubRawOuter extends RawOuter<String> {
                                public SubRawOuter() {}
                                public class SubRawDerived extends RawBase {
                                    public SubRawDerived() {}
                                }
                            }
                        """
                    ),
                ),
                testFixture =
                    TestFixture(
                        additionalClassPath = listOf(KnownJarFiles.stubAnnotationsJar),
                        apiFlags =
                            ApiFlags(
                                listOf(
                                    ApiFlag("test.pkg.flags.reverted_flag", REVERT),
                                )
                            ),
                        previouslyReleasedCodebase = previousCodebase,
                    ),
            ) {
                val base = codebase.assertClass("test.pkg.Base")
                val baseInner = codebase.assertClass("test.pkg.Base.BaseInner")
                val subInner = codebase.assertClass("test.pkg.Outer.SubInner")
                val baseT = base.typeParameterList.single()

                assertEquals(
                    "java.lang.String",
                    subInner.effectiveMapTypeVariables(baseInner)[baseT]?.toTypeString(),
                )

                val subAccept = subInner.assertMethod("accept", listOf("java.lang.String"))
                val baseAccept = baseInner.assertMethod("accept", listOf("T"))
                assertEquals(listOf(baseAccept), subAccept.effectiveSuperMethods())

                val genericSuper = codebase.assertClass("test.pkg.GenericSuper")
                val genericX = genericSuper.typeParameterList.single()
                val subRawDerived = codebase.assertClass("test.pkg.SubRawOuter.SubRawDerived")

                assertEquals(
                    "java.lang.Number",
                    subRawDerived.effectiveMapTypeVariables(genericSuper)[genericX]?.toTypeString(),
                )
            }
        }
    }

    /**
     * Verify that `effectiveMapTypeVariables` resolves unqualified inner supertypes through a
     * reverting intermediate enclosing ancestor across both PSI and Turbine (even when Turbine
     * canonicalizes `outerClassType` arguments from the unreverted source hierarchy), while
     * preserving explicitly written qualified outer type arguments that differ from the enclosing
     * class.
     */
    @RequiresCapabilities(Capability.REVERTED_ITEMS)
    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test effectiveMapTypeVariables on unqualified inner supertype with reverting intermediate enclosing class`() {
        runCodebaseTest(
            inputSet(
                java(
                    """
                        package test.pkg;
                        public class Outer<T> {
                            public Outer() {}
                            public class BaseInner {
                                public BaseInner() {}
                            }
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class MidOuter extends Outer<String> {
                            public MidOuter() {}
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class SubOuter extends MidOuter {
                            public SubOuter() {}
                            public class SubInner extends BaseInner {
                                public SubInner() {}
                            }
                            public class ExplicitSubInner extends Outer<Double>.BaseInner {
                                public ExplicitSubInner(Outer<Double> outer) {
                                    outer.super();
                                }
                            }
                        }
                    """
                ),
            ),
            testFixture = TestFixture(checkSupportedInputFormats = false),
        ) {
            val previousCodebase = codebase
            runCodebaseTest(
                inputSet(
                    java(
                        """
                            package test.pkg;
                            public class Outer<T> {
                                public Outer() {}
                                public class BaseInner {
                                    public BaseInner() {}
                                }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            import android.annotation.FlaggedApi;
                            @FlaggedApi("test.pkg.flags.reverted_flag")
                            public class MidOuter extends Outer<Integer> {
                                public MidOuter() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            public class SubOuter extends MidOuter {
                                public SubOuter() {}
                                public class SubInner extends BaseInner {
                                    public SubInner() {}
                                }
                                public class ExplicitSubInner extends Outer<Double>.BaseInner {
                                    public ExplicitSubInner(Outer<Double> outer) {
                                        outer.super();
                                    }
                                }
                            }
                        """
                    ),
                ),
                testFixture =
                    TestFixture(
                        additionalClassPath = listOf(KnownJarFiles.stubAnnotationsJar),
                        apiFlags =
                            ApiFlags(
                                listOf(
                                    ApiFlag("test.pkg.flags.reverted_flag", REVERT),
                                )
                            ),
                        previouslyReleasedCodebase = previousCodebase,
                    ),
            ) {
                val outer = codebase.assertClass("test.pkg.Outer")
                val baseInner = codebase.assertClass("test.pkg.Outer.BaseInner")
                val subInner = codebase.assertClass("test.pkg.SubOuter.SubInner")
                val explicitSubInner = codebase.assertClass("test.pkg.SubOuter.ExplicitSubInner")
                val outerT = outer.typeParameterList.single()

                assertEquals(
                    "java.lang.String",
                    subInner.effectiveMapTypeVariables(baseInner)[outerT]?.toTypeString(),
                )
                assertEquals(
                    "java.lang.Double",
                    explicitSubInner.effectiveMapTypeVariables(baseInner)[outerT]?.toTypeString(),
                )
            }
        }
    }

    /**
     * Verify that `effectiveMapTypeVariables` preserves explicit qualified outer type arguments
     * that differ only in nested class type arguments (e.g. `Box<Double>` vs `Box<Integer>`) or
     * shadowed type-parameter declaration identity (e.g. `ShadowSubInner<T>` vs `SubOuter<T>`), and
     * falls back to raw erasure across both 2-level and 3-level non-generic intermediate enclosing
     * classes when a reverting enclosing ancestor drops the outer supertype altogether.
     */
    @RequiresCapabilities(Capability.REVERTED_ITEMS)
    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test effectiveMapTypeVariables outer qualifier parity under reversion edge cases`() {
        runCodebaseTest(
            inputSet(
                java(
                    """
                        package test.pkg;
                        public class Box<E> {
                            public Box() {}
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class Outer<T> {
                            public Outer() {}
                            public class BaseInner {
                                public BaseInner() {}
                            }
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class BoxMidOuter extends Outer<String> {
                            public BoxMidOuter() {}
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class BoxSubOuter extends BoxMidOuter {
                            public BoxSubOuter() {}
                            public class ExplicitBoxSubInner extends Outer<Box<Double>>.BaseInner {
                                public ExplicitBoxSubInner(Outer<Box<Double>> outer) {
                                    outer.super();
                                }
                            }
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class ShadowMidOuter<T> extends Outer<String> {
                            public ShadowMidOuter() {}
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class ShadowSubOuter<T> extends ShadowMidOuter<T> {
                            public ShadowSubOuter() {}
                            public class ShadowSubInner<T> extends Outer<T>.BaseInner {
                                public ShadowSubInner(Outer<T> outer) {
                                    outer.super();
                                }
                            }
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class ShadowArrayMidOuter<T> extends Outer<String> {
                            public ShadowArrayMidOuter() {}
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class ShadowArraySubOuter<T> extends ShadowArrayMidOuter<T> {
                            public ShadowArraySubOuter() {}
                            public class ShadowArraySubInner<T> extends Outer<T[]>.BaseInner {
                                public ShadowArraySubInner(Outer<T[]> outer) {
                                    outer.super();
                                }
                            }
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class DroppedMidOuter {
                            public DroppedMidOuter() {}
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class DroppedSubOuter extends DroppedMidOuter {
                            public DroppedSubOuter() {}
                            public class DroppedSubInner {
                                public DroppedSubInner() {}
                            }
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class Grand<T> {
                            public Grand() {}
                            public class Mid {
                                public Mid() {}
                                public class GrandBaseInner {
                                    public GrandBaseInner() {}
                                }
                            }
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class Dropped3MidOuter {
                            public Dropped3MidOuter() {}
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class Dropped3SubOuter extends Dropped3MidOuter {
                            public Dropped3SubOuter() {}
                            public class Dropped3SubInner {
                                public Dropped3SubInner() {}
                            }
                        }
                    """
                ),
            ),
            testFixture = TestFixture(checkSupportedInputFormats = false),
        ) {
            val previousCodebase = codebase
            runCodebaseTest(
                inputSet(
                    java(
                        """
                            package test.pkg;
                            public class Box<E> {
                                public Box() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            public class Outer<T> {
                                public Outer() {}
                                public class BaseInner {
                                    public BaseInner() {}
                                }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            import android.annotation.FlaggedApi;
                            @FlaggedApi("test.pkg.flags.reverted_flag")
                            public class BoxMidOuter extends Outer<Box<Integer>> {
                                public BoxMidOuter() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            public class BoxSubOuter extends BoxMidOuter {
                                public BoxSubOuter() {}
                                public class ExplicitBoxSubInner extends Outer<Box<Double>>.BaseInner {
                                    public ExplicitBoxSubInner(Outer<Box<Double>> outer) {
                                        outer.super();
                                    }
                                }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            import android.annotation.FlaggedApi;
                            @FlaggedApi("test.pkg.flags.reverted_flag")
                            public class ShadowMidOuter<T> extends Outer<T> {
                                public ShadowMidOuter() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            public class ShadowSubOuter<T> extends ShadowMidOuter<T> {
                                public ShadowSubOuter() {}
                                public class ShadowSubInner<T> extends Outer<T>.BaseInner {
                                    public ShadowSubInner(Outer<T> outer) {
                                        outer.super();
                                    }
                                }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            import android.annotation.FlaggedApi;
                            @FlaggedApi("test.pkg.flags.reverted_flag")
                            public class ShadowArrayMidOuter<T> extends Outer<T[]> {
                                public ShadowArrayMidOuter() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            public class ShadowArraySubOuter<T> extends ShadowArrayMidOuter<T> {
                                public ShadowArraySubOuter() {}
                                public class ShadowArraySubInner<T> extends Outer<T[]>.BaseInner {
                                    public ShadowArraySubInner(Outer<T[]> outer) {
                                        outer.super();
                                    }
                                }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            import android.annotation.FlaggedApi;
                            @FlaggedApi("test.pkg.flags.reverted_flag")
                            public class DroppedMidOuter extends Outer<Integer> {
                                public DroppedMidOuter() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            public class DroppedSubOuter extends DroppedMidOuter {
                                public DroppedSubOuter() {}
                                public class DroppedSubInner extends BaseInner {
                                    public DroppedSubInner() {}
                                }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            public class Grand<T> {
                                public Grand() {}
                                public class Mid {
                                    public Mid() {}
                                    public class GrandBaseInner {
                                        public GrandBaseInner() {}
                                    }
                                }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            import android.annotation.FlaggedApi;
                            @FlaggedApi("test.pkg.flags.reverted_flag")
                            public class Dropped3MidOuter extends Grand<Integer>.Mid {
                                public Dropped3MidOuter(Grand<Integer> grand) {
                                    grand.super();
                                }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            public class Dropped3SubOuter extends Dropped3MidOuter {
                                public Dropped3SubOuter(Grand<Integer> grand) {
                                    super(grand);
                                }
                                public class Dropped3SubInner extends GrandBaseInner {
                                    public Dropped3SubInner() {}
                                }
                            }
                        """
                    ),
                ),
                testFixture =
                    TestFixture(
                        additionalClassPath = listOf(KnownJarFiles.stubAnnotationsJar),
                        apiFlags =
                            ApiFlags(
                                listOf(
                                    ApiFlag("test.pkg.flags.reverted_flag", REVERT),
                                )
                            ),
                        previouslyReleasedCodebase = previousCodebase,
                    ),
            ) {
                val outer = codebase.assertClass("test.pkg.Outer")
                val baseInner = codebase.assertClass("test.pkg.Outer.BaseInner")
                val outerT = outer.typeParameterList.single()

                val explicitBoxSubInner =
                    codebase.assertClass("test.pkg.BoxSubOuter.ExplicitBoxSubInner")
                assertEquals(
                    "test.pkg.Box",
                    explicitBoxSubInner
                        .effectiveMapTypeVariables(baseInner)[outerT]
                        ?.toTypeString(),
                )

                val shadowSubInner = codebase.assertClass("test.pkg.ShadowSubOuter.ShadowSubInner")
                val shadowSubInnerT = shadowSubInner.typeParameterList.single()
                val shadowMapped =
                    shadowSubInner.effectiveMapTypeVariables(baseInner)[outerT] as VariableTypeItem
                assertSame(shadowSubInnerT, shadowMapped.asTypeParameter)

                val shadowArraySubInner =
                    codebase.assertClass("test.pkg.ShadowArraySubOuter.ShadowArraySubInner")
                val shadowArraySubInnerT = shadowArraySubInner.typeParameterList.single()
                val shadowArrayMapped =
                    shadowArraySubInner.effectiveMapTypeVariables(baseInner)[outerT]
                        as ArrayTypeItem
                assertSame(
                    shadowArraySubInnerT,
                    (shadowArrayMapped.componentType as VariableTypeItem).asTypeParameter,
                )

                val droppedSubInner =
                    codebase.assertClass("test.pkg.DroppedSubOuter.DroppedSubInner")
                assertEquals(
                    "java.lang.Object",
                    droppedSubInner.effectiveMapTypeVariables(baseInner)[outerT]?.toTypeString(),
                )

                val grand = codebase.assertClass("test.pkg.Grand")
                val grandBaseInner = codebase.assertClass("test.pkg.Grand.Mid.GrandBaseInner")
                val grandT = grand.typeParameterList.single()
                val dropped3SubInner =
                    codebase.assertClass("test.pkg.Dropped3SubOuter.Dropped3SubInner")
                assertEquals(
                    "java.lang.Object",
                    dropped3SubInner
                        .effectiveMapTypeVariables(grandBaseInner)[grandT]
                        ?.toTypeString(),
                )
            }
        }
    }

    /**
     * Verify `effectiveMapTypeVariables` parity across PSI and Turbine for:
     * 1. Explicit outer type arguments matching the enclosing class's unreverted source argument.
     * 2. Multi-level enclosing classes where an inner enclosing class reverts to drop the outer
     *    supertype while an outer enclosing class still provides it (directly or via inheritance).
     * 3. Reverted inner subclasses (`oldClass != null`) preserving previously released explicit
     *    outer qualifiers and resolving previously released unqualified inner supertypes under
     *    cross-flag updates.
     */
    @RequiresCapabilities(Capability.REVERTED_ITEMS)
    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test effectiveMapTypeVariables with multi-enclosing and reverted inner subclasses`() {
        runCodebaseTest(
            inputSet(
                java(
                    """
                        package test.pkg;
                        public class Outer<T> {
                            public Outer() {}
                            public class BaseInner {
                                public BaseInner() {}
                            }
                            public class DirectSubOuter extends DroppedMidOuter {
                                public DirectSubOuter() {}
                                public class DirectPublicSub extends BaseInner {
                                    public DirectPublicSub() {}
                                }
                            }
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class MidOuter extends Outer<String> {
                            public MidOuter() {}
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class SubOuter extends MidOuter {
                            public SubOuter() {}
                            public class ExplicitSameSubInner extends Outer<Integer>.BaseInner {
                                public ExplicitSameSubInner(Outer<Integer> outer) {
                                    outer.super();
                                }
                            }
                            public class RevertedExplicitSubInner extends Outer<Integer>.BaseInner {
                                public RevertedExplicitSubInner(Outer<Integer> outer) {
                                    outer.super();
                                }
                            }
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class DroppedMidOuter {
                            public DroppedMidOuter() {}
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class Wrapper extends Outer<String> {
                            public Wrapper() {}
                            public class WrapperSubOuter extends DroppedMidOuter {
                                public WrapperSubOuter() {}
                                public class WrapperPublicSub extends BaseInner {
                                    public WrapperPublicSub() {}
                                }
                            }
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class DroppedExplicitSubOuter extends DroppedMidOuter {
                            public DroppedExplicitSubOuter() {}
                            public class RevertedDroppedExplicitSubInner extends Outer<Integer>.BaseInner {
                                public RevertedDroppedExplicitSubInner(Outer<Integer> outer) {
                                    outer.super();
                                }
                            }
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class KeptMidOuter extends Outer<String> {
                            public KeptMidOuter() {}
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class KeptSubOuter extends KeptMidOuter {
                            public KeptSubOuter() {}
                            public class RevertedUnqualifiedSubInner extends BaseInner {
                                public RevertedUnqualifiedSubInner() {}
                            }
                        }
                    """
                ),
            ),
            testFixture = TestFixture(checkSupportedInputFormats = false),
        ) {
            val previousCodebase = codebase
            runCodebaseTest(
                inputSet(
                    java(
                        """
                            package test.pkg;
                            public class Outer<T> {
                                public Outer() {}
                                public class BaseInner {
                                    public BaseInner() {}
                                }
                                public class DirectSubOuter extends DroppedMidOuter {
                                    public DirectSubOuter() {}
                                    public class DirectPublicSub extends BaseInner {
                                        public DirectPublicSub() {}
                                    }
                                }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            import android.annotation.FlaggedApi;
                            @FlaggedApi("test.pkg.flags.reverted_flag")
                            public class MidOuter extends Outer<Integer> {
                                public MidOuter() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            import android.annotation.FlaggedApi;
                            public class SubOuter extends MidOuter {
                                public SubOuter() {}
                                public class ExplicitSameSubInner extends Outer<Integer>.BaseInner {
                                    public ExplicitSameSubInner(Outer<Integer> outer) {
                                        outer.super();
                                    }
                                }
                                @FlaggedApi("test.pkg.flags.reverted_flag")
                                public class RevertedExplicitSubInner extends Outer<Integer>.BaseInner {
                                    public RevertedExplicitSubInner(Outer<Integer> outer) {
                                        outer.super();
                                    }
                                }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            import android.annotation.FlaggedApi;
                            @FlaggedApi("test.pkg.flags.reverted_flag")
                            public class DroppedMidOuter extends Outer<Integer> {
                                public DroppedMidOuter() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            public class Wrapper extends Outer<String> {
                                public Wrapper() {}
                                public class WrapperSubOuter extends DroppedMidOuter {
                                    public WrapperSubOuter() {}
                                    public class WrapperPublicSub extends BaseInner {
                                        public WrapperPublicSub() {}
                                    }
                                }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            import android.annotation.FlaggedApi;
                            public class DroppedExplicitSubOuter extends DroppedMidOuter {
                                public DroppedExplicitSubOuter() {}
                                @FlaggedApi("test.pkg.flags.reverted_flag")
                                public class RevertedDroppedExplicitSubInner extends Outer<Integer>.BaseInner {
                                    public RevertedDroppedExplicitSubInner(Outer<Integer> outer) {
                                        outer.super();
                                    }
                                }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            import android.annotation.FlaggedApi;
                            @FlaggedApi("test.pkg.flags.kept_flag")
                            public class KeptMidOuter extends Outer<Integer> {
                                public KeptMidOuter() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            import android.annotation.FlaggedApi;
                            public class KeptSubOuter extends KeptMidOuter {
                                public KeptSubOuter() {}
                                @FlaggedApi("test.pkg.flags.reverted_flag")
                                public class RevertedUnqualifiedSubInner extends BaseInner {
                                    public RevertedUnqualifiedSubInner() {}
                                }
                            }
                        """
                    ),
                ),
                testFixture =
                    TestFixture(
                        additionalClassPath = listOf(KnownJarFiles.stubAnnotationsJar),
                        apiFlags =
                            ApiFlags(
                                listOf(
                                    ApiFlag("test.pkg.flags.reverted_flag", REVERT),
                                    ApiFlag("test.pkg.flags.kept_flag", KEEP),
                                )
                            ),
                        previouslyReleasedCodebase = previousCodebase,
                    ),
            ) {
                val outer = codebase.assertClass("test.pkg.Outer")
                val baseInner = codebase.assertClass("test.pkg.Outer.BaseInner")
                val outerT = outer.typeParameterList.single()

                val explicitSameSubInner =
                    codebase.assertClass("test.pkg.SubOuter.ExplicitSameSubInner")
                assertEquals(
                    "java.lang.Integer",
                    explicitSameSubInner
                        .effectiveMapTypeVariables(baseInner)[outerT]
                        ?.toTypeString(),
                )

                val wrapperPublicSub =
                    codebase.assertClass("test.pkg.Wrapper.WrapperSubOuter.WrapperPublicSub")
                assertEquals(
                    "java.lang.String",
                    wrapperPublicSub.effectiveMapTypeVariables(baseInner)[outerT]?.toTypeString(),
                )

                val directPublicSub =
                    codebase.assertClass("test.pkg.Outer.DirectSubOuter.DirectPublicSub")
                val directMapped =
                    directPublicSub.effectiveMapTypeVariables(baseInner)[outerT] as VariableTypeItem
                assertSame(outerT, directMapped.asTypeParameter)

                val revertedExplicitSubInner =
                    codebase.assertClass("test.pkg.SubOuter.RevertedExplicitSubInner")
                assertEquals(
                    "java.lang.Integer",
                    revertedExplicitSubInner
                        .effectiveMapTypeVariables(baseInner)[outerT]
                        ?.toTypeString(),
                )

                val revertedDroppedExplicitSubInner =
                    codebase.assertClass(
                        "test.pkg.DroppedExplicitSubOuter.RevertedDroppedExplicitSubInner"
                    )
                assertEquals(
                    "java.lang.Integer",
                    revertedDroppedExplicitSubInner
                        .effectiveMapTypeVariables(baseInner)[outerT]
                        ?.toTypeString(),
                )

                val revertedUnqualifiedSubInner =
                    codebase.assertClass("test.pkg.KeptSubOuter.RevertedUnqualifiedSubInner")
                assertEquals(
                    "java.lang.Integer",
                    revertedUnqualifiedSubInner
                        .effectiveMapTypeVariables(baseInner)[outerT]
                        ?.toTypeString(),
                )
            }
        }
    }

    /**
     * Verify `ApiReferenceStrategy.checkReference` from previously released `@FlaggedApi` classes,
     * members, and unannotated overrides of covariantly-narrowed `@FlaggedApi` super methods to a
     * newly added `@FlaggedApi` type distinguishes [ReferenceKind.CODE] from
     * [ReferenceKind.DOCUMENTATION] across both the source codebase and its snapshot.
     */
    @RequiresCapabilities(Capability.REVERTED_ITEMS)
    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test referenceStrategy from previously released FlaggedApi item`() {
        val apiSurfaces = ApiSurfaces.create()
        val rulesWithRemoved =
            ApiSurfaceRules(
                apiSurfaces,
                mapOf("main" to listOf(SurfaceSelectionRule.unannotated)),
                listOf(
                    SurfaceSelectionRule.createAnnotationRule(
                        "test.pkg.Removed",
                        effect = SurfaceSelectionRule.Effect.REMOVED,
                    )
                ),
            )
        val removedAnnotation =
            java(
                """
                    package test.pkg;
                    import java.lang.annotation.Retention;
                    import java.lang.annotation.RetentionPolicy;
                    @Retention(RetentionPolicy.SOURCE)
                    public @interface Removed {}
                """
            )
        runCodebaseTest(
            inputSet(
                removedAnnotation,
                java(
                    """
                        package test.pkg;
                        public class ReleasedFoo {
                            public void releasedMethod() {}
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class RevertedFoo {}
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class FinalizedFoo {}
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class RemovedFoo {}
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class Base {
                            public Object getValue() { return null; }
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class ExplicitSub extends Base {
                            @Override
                            public Object getValue() { return null; }
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public class ElidedSub extends Base {}
                    """
                ),
            ),
            testFixture =
                TestFixture(
                    apiSurfaceRules = rulesWithRemoved,
                    checkSupportedInputFormats = false,
                ),
        ) {
            val previousCodebase = codebase
            runCodebaseTest(
                inputSet(
                    removedAnnotation,
                    java(
                        """
                            package test.pkg;
                            import android.annotation.FlaggedApi;
                            @FlaggedApi("test.pkg.flags.new_flag")
                            public interface NewInterface {}
                            @FlaggedApi("test.pkg.flags.new_flag")
                            public class NewSubType {}
                            @FlaggedApi("test.pkg.flags.foo_flag")
                            public class ReleasedFoo implements NewInterface {
                                public void releasedMethod() {}
                            }
                            @FlaggedApi("test.pkg.flags.reverted_flag")
                            public class RevertedFoo {}
                            @FlaggedApi("test.pkg.flags.finalized_flag")
                            public class FinalizedFoo {}
                            @Removed
                            @FlaggedApi("test.pkg.flags.foo_flag")
                            public class RemovedFoo {}
                            public class Base {
                                @FlaggedApi("test.pkg.flags.foo_flag")
                                public NewSubType getValue() { return null; }
                            }
                            public class ExplicitSub extends Base {
                                @Override
                                public NewSubType getValue() { return null; }
                            }
                            public class ElidedSub extends Base {
                                @Override
                                public NewSubType getValue() { return null; }
                            }
                        """
                    ),
                ),
                testFixture =
                    TestFixture(
                        additionalClassPath = listOf(KnownJarFiles.stubAnnotationsJar),
                        apiSurfaceRules = rulesWithRemoved,
                        apiFlags =
                            ApiFlags(
                                listOf(
                                    ApiFlag("test.pkg.flags.new_flag", KEEP),
                                    ApiFlag("test.pkg.flags.foo_flag", KEEP),
                                    ApiFlag("test.pkg.flags.reverted_flag", REVERT),
                                    ApiFlag("test.pkg.flags.finalized_flag", FINALIZE),
                                ),
                            ),
                        previouslyReleasedCodebase = previousCodebase,
                    ),
            ) {
                val snapshot =
                    CodebaseSnapshotTaker.takeSnapshot(
                        codebase,
                        definitionVisitorFactory = ::NonFilteringDelegatingVisitor,
                        referenceVisitorFactory = ::NonFilteringDelegatingVisitor,
                        includeDocumentation = false,
                    )
                val unguardedNewFlag =
                    ReferenceCheckResult.UnguardedFlaggedApi(setOf("test.pkg.flags.new_flag"))

                for (targetCodebase in listOf(codebase, snapshot)) {
                    val strategy = targetCodebase.apiSurfaces.referenceStrategy
                    val releasedFoo = targetCodebase.assertClass("test.pkg.ReleasedFoo")
                    val releasedMethod = releasedFoo.assertMethod("releasedMethod", emptyList())
                    val revertedFoo = targetCodebase.assertClass("test.pkg.RevertedFoo")
                    val finalizedFoo = targetCodebase.assertClass("test.pkg.FinalizedFoo")
                    val removedFoo = targetCodebase.assertClass("test.pkg.RemovedFoo")
                    val explicitSubGetValue =
                        targetCodebase
                            .assertClass("test.pkg.ExplicitSub")
                            .assertMethod("getValue", emptyList())
                    val elidedSubGetValue =
                        targetCodebase
                            .assertClass("test.pkg.ElidedSub")
                            .assertMethod("getValue", emptyList())
                    val newInterface = targetCodebase.assertClass("test.pkg.NewInterface")
                    val newSubType = targetCodebase.assertClass("test.pkg.NewSubType")

                    assertSame(
                        ReferenceCheckResult.Valid,
                        strategy.checkReference(releasedFoo, newInterface, ReferenceKind.CODE),
                    )
                    assertSame(
                        ReferenceCheckResult.Valid,
                        strategy.checkReference(releasedMethod, newInterface, ReferenceKind.CODE),
                    )
                    assertSame(
                        ReferenceCheckResult.Valid,
                        strategy.checkReference(
                            explicitSubGetValue,
                            newSubType,
                            ReferenceKind.CODE,
                        ),
                    )
                    assertSame(
                        ReferenceCheckResult.Valid,
                        strategy.checkReference(elidedSubGetValue, newSubType, ReferenceKind.CODE),
                    )
                    assertEquals(
                        unguardedNewFlag,
                        strategy.checkReference(
                            releasedFoo,
                            newInterface,
                            ReferenceKind.DOCUMENTATION,
                        ),
                    )
                    assertEquals(
                        unguardedNewFlag,
                        strategy.checkReference(
                            releasedMethod,
                            newInterface,
                            ReferenceKind.DOCUMENTATION,
                        ),
                    )

                    // REVERT, FINALIZE, and scheduled-removal (@Removed @FlaggedApi) referencers
                    // must remain unguarded for ReferenceKind.CODE.
                    assertEquals(
                        unguardedNewFlag,
                        strategy.checkReference(revertedFoo, newInterface, ReferenceKind.CODE),
                    )
                    assertEquals(
                        unguardedNewFlag,
                        strategy.checkReference(finalizedFoo, newInterface, ReferenceKind.CODE),
                    )
                    assertEquals(
                        unguardedNewFlag,
                        strategy.checkReference(removedFoo, newInterface, ReferenceKind.CODE),
                    )
                }
            }
        }
    }

    @RequiresCapabilities(Capability.REVERTED_ITEMS)
    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test codeReferenceFlagState preserves flagged node above cycle-only child in 4-node cycle`() {
        runCodebaseTest(
            inputSet(
                java(
                    """
                        package test.pkg;
                        public interface E {}
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public interface C {
                            void f();
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public interface D extends C {
                            @Override
                            void f();
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public interface B {
                            void f();
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        public interface A {
                            void f();
                        }
                    """
                ),
            ),
            testFixture = TestFixture(checkSupportedInputFormats = false),
        ) {
            val previousCodebase = codebase
            runCodebaseTest(
                inputSet(
                    java(
                        """
                            package test.pkg;
                            import android.annotation.FlaggedApi;
                            public interface E {
                                @FlaggedApi("test.pkg.flags.flag_e")
                                void f();
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            import android.annotation.FlaggedApi;
                            @FlaggedApi("test.pkg.flags.reverted_flag")
                            public interface D {
                                @FlaggedApi("test.pkg.flags.finalized_flag")
                                void f();
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            import android.annotation.FlaggedApi;
                            public interface B extends D {
                                @FlaggedApi("test.pkg.flags.flag_b")
                                @Override
                                void f();
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            public interface A extends B {
                                @Override
                                void f();
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            public interface C extends A, E {
                                @Override
                                void f();
                            }
                        """
                    ),
                ),
                testFixture =
                    TestFixture(
                        additionalClassPath = listOf(KnownJarFiles.stubAnnotationsJar),
                        apiFlags =
                            ApiFlags(
                                listOf(
                                    ApiFlag("test.pkg.flags.reverted_flag", REVERT),
                                    ApiFlag("test.pkg.flags.finalized_flag", FINALIZE),
                                    ApiFlag("test.pkg.flags.flag_b", KEEP),
                                    ApiFlag("test.pkg.flags.flag_e", KEEP),
                                ),
                            ),
                        previouslyReleasedCodebase = previousCodebase,
                    ),
            ) {
                val methodC = codebase.assertClass("test.pkg.C").assertMethod("f", emptyList())
                val flagB = FlagState.additionFlag("test.pkg.flags.flag_b", KEEP)
                val flagE = FlagState.additionFlag("test.pkg.flags.flag_e", KEEP)

                assertEquals(flagB combineWith flagE, methodC.selectedApi.codeReferenceFlagState)
            }
        }
    }

    /**
     * Verify that restoring missing previously released members in [CodebaseSnapshotTaker]:
     * 1. Sets a restored constructor's `returnType` to `containingClass.type()` when the class kept
     *    newly added class type parameters (`Box` -> `Box<T>`).
     * 2. Preserves `wasPreviouslyDeprecated()` on restored `@Deprecated` members.
     * 3. Does not propagate `itemApiVariants` onto enclosing classes or packages when restoring
     *    members onto a `forReferenceOnly` class (`emit == false`).
     */
    @RequiresCapabilities(Capability.REVERTED_ITEMS)
    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test restored snapshot members preserve constructor return type, deprecation, and reference-only variants`() {
        val rules = publicSystemModuleRules
        runCodebaseTest(
            inputSet(
                listOf(
                    java(
                        """
                            package test.pkg;
                            public class Box {
                                public Box() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            public class Base {
                                public Base() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            public class Sub extends Base {
                                public Sub() {}
                                /** @deprecated */
                                @Deprecated
                                public void deprecatedPulledUp() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            public class Outer {
                                public Outer() {}
                                public static class Inner extends Base {
                                    public Inner() {}
                                    $SYSTEM_API
                                    public void innerSystemPulledUp() {}
                                }
                            }
                        """
                    ),
                    java(
                        """
                            package test.refpkg;
                            public class RefBase {
                                public RefBase() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.refpkg;
                            public class RefSub extends RefBase {
                                public RefSub() {}
                                $SYSTEM_API
                                public void refSystemMethod() {}
                            }
                        """
                    ),
                ) + TestableApiSurfaces.annotationSources
            ),
            testFixture =
                TestFixture(
                    apiSurfaceRules = rules,
                    checkSupportedInputFormats = false,
                ),
        ) {
            val previousCodebase = codebase
            runCodebaseTest(
                inputSet(
                    listOf(
                        java(
                            """
                                package test.pkg;
                                import android.annotation.FlaggedApi;
                                @FlaggedApi("test.pkg.flags.kept_flag")
                                public class Box<T> {
                                    @FlaggedApi("test.pkg.flags.reverted_flag")
                                    public Box(int x) {}
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;
                                import android.annotation.FlaggedApi;
                                public class Base {
                                    public Base() {}
                                    /** @deprecated */
                                    @Deprecated
                                    @FlaggedApi("test.pkg.flags.reverted_flag")
                                    public void deprecatedPulledUp() {}
                                    $SYSTEM_API
                                    @FlaggedApi("test.pkg.flags.reverted_flag")
                                    public void innerSystemPulledUp() {}
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;
                                public class Outer {
                                    public Outer() {}
                                    public static class Inner extends Base {
                                        public Inner() {}
                                    }
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;
                                public class Sub extends Base {
                                    public Sub() {}
                                    public test.refpkg.RefSub getRef() { return null; }
                                }
                            """
                        ),
                        java(
                            """
                                package test.refpkg;
                                import android.annotation.FlaggedApi;
                                public class RefBase {
                                    public RefBase() {}
                                    $SYSTEM_API
                                    @FlaggedApi("test.pkg.flags.reverted_flag")
                                    public void refSystemMethod() {}
                                }
                            """
                        ),
                        java(
                            """
                                package test.refpkg;
                                public class RefSub extends RefBase {
                                    public RefSub() {}
                                }
                            """
                        ),
                    ) + TestableApiSurfaces.annotationSources
                ),
                testFixture =
                    TestFixture(
                        additionalClassPath = listOf(KnownJarFiles.stubAnnotationsJar),
                        apiSurfaceRules = rules,
                        apiFlags =
                            ApiFlags(
                                listOf(
                                    ApiFlag("test.pkg.flags.kept_flag", KEEP),
                                    ApiFlag("test.pkg.flags.reverted_flag", REVERT),
                                )
                            ),
                        previouslyReleasedCodebase = previousCodebase,
                    ),
            ) {
                val systemCore =
                    rules.apiSurfaces.byName["system"]!!.variantFor(ApiVariantType.CORE)
                val snapshot =
                    CodebaseSnapshotTaker.takeSnapshot(
                        codebase,
                        definitionVisitorFactory = { delegate ->
                            object : NonFilteringDelegatingVisitor(delegate) {
                                override fun skip(item: SelectableItem): Boolean =
                                    item is PackageItem && item.qualifiedName == "test.refpkg"
                            }
                        },
                        referenceVisitorFactory = ::NonFilteringDelegatingVisitor,
                        includeDocumentation = false,
                        previouslyReleasedCodebase = previousCodebase,
                    )

                // 1. Restored Box() constructor returnType matches Box<T>, not raw Box.
                val snapshotBox = snapshot.assertClass("test.pkg.Box")
                val restoredCtor = snapshotBox.assertConstructor(emptyList())
                assertEquals(
                    snapshotBox.type.toTypeString(),
                    restoredCtor.returnType.toTypeString()
                )

                // 2. Restored @Deprecated method preserves wasPreviouslyReleased and
                // wasPreviouslyDeprecated, and variant propagation respects SelectedApi invariants:
                // contentApiVariants stays disjoint from itemApiVariants, nested-class member
                // variants do not propagate to enclosing Outer, and package contentApiVariants
                // stays empty.
                val snapshotSub = snapshot.assertClass("test.pkg.Sub")
                val restoredDeprecated = snapshotSub.assertMethod("deprecatedPulledUp", emptyList())
                assertTrue(restoredDeprecated.selectedApi.wasPreviouslyReleased())
                assertTrue(restoredDeprecated.selectedApi.wasPreviouslyDeprecated())
                assertTrue(
                    snapshotSub.selectedApi.contentApiVariants
                        .intersectionWith(snapshotSub.selectedApi.itemApiVariants)
                        .isEmpty()
                )

                val snapshotOuter = snapshot.assertClass("test.pkg.Outer")
                val snapshotInner = snapshot.assertClass("test.pkg.Outer.Inner")
                snapshotInner.assertMethod("innerSystemPulledUp", emptyList())
                assertTrue(systemCore in snapshotInner.selectedApi.contentApiVariants)
                assertFalse(systemCore in snapshotOuter.selectedApi.contentApiVariants)
                val mainPkg = snapshotInner.containingPackage
                assertTrue(systemCore in mainPkg.selectedApi.itemApiVariants)
                assertTrue(mainPkg.selectedApi.contentApiVariants.isEmpty())

                // 3. Restored member on a forReferenceOnly class does not emit and does not
                // pollute the reference class's contentApiVariants or its package's variants.
                val refSub = snapshot.resolveClass("test.refpkg.RefSub")!!
                val restoredRefMethod = refSub.assertMethod("refSystemMethod", emptyList())
                assertFalse(refSub.emit)
                assertFalse(restoredRefMethod.emit)
                assertFalse(systemCore in refSub.selectedApi.contentApiVariants)
                val refPkg = refSub.containingPackage
                assertFalse(systemCore in refPkg.selectedApi.itemApiVariants)
                assertFalse(systemCore in refPkg.selectedApi.contentApiVariants)
            }
        }
    }

    /**
     * Verify that `CodebaseSnapshotTaker.takeSnapshot` with a delta `definitionVisitor` that skips
     * an enclosing class (`a.Outer`) while emitting its nested class (`a.Outer.Inner`) and an
     * alphabetically later superclass (`b.ZBase`) defers member restoration on `a.Outer` until
     * after the definition pass completes, so `b.ZBase` is not prematurely registered as
     * non-emitted (`DUPLICATE_SOURCE_CLASS`).
     */
    @RequiresCapabilities(Capability.REVERTED_ITEMS)
    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test delta snapshot defers referenced outer class restoration until after definition pass`() {
        runCodebaseTest(
            inputSet(
                java(
                    """
                        package a;
                        import b.ZBase;
                        public class Outer extends ZBase {
                            public Outer() {}
                            public void pulledUp() {}
                            public static class Inner {
                                public Inner() {}
                            }
                        }
                    """
                ),
                java(
                    """
                        package b;
                        public class ZBase {
                            public ZBase() {}
                            public void sysMethod() {}
                        }
                    """
                ),
            ),
            testFixture = TestFixture(checkSupportedInputFormats = false),
        ) {
            val previousCodebase = codebase
            runCodebaseTest(
                inputSet(
                    java(
                        """
                            package a;
                            import b.ZBase;
                            public class Outer extends ZBase {
                                public Outer() {}
                                public static class Inner {
                                    public Inner() {}
                                }
                            }
                        """
                    ),
                    java(
                        """
                            package b;
                            import android.annotation.FlaggedApi;
                            public class ZBase {
                                public ZBase() {}
                                public void sysMethod() {}
                                @FlaggedApi("test.pkg.flags.reverted_flag")
                                public void pulledUp() {}
                            }
                        """
                    ),
                ),
                testFixture =
                    TestFixture(
                        additionalClassPath = listOf(KnownJarFiles.stubAnnotationsJar),
                        apiFlags =
                            ApiFlags(
                                listOf(
                                    ApiFlag("test.pkg.flags.reverted_flag", REVERT),
                                )
                            ),
                        previouslyReleasedCodebase = previousCodebase,
                    ),
            ) {
                val snapshot =
                    CodebaseSnapshotTaker.takeSnapshot(
                        codebase,
                        definitionVisitorFactory = { delegate ->
                            object : NonFilteringDelegatingVisitor(delegate) {
                                override fun skip(item: SelectableItem): Boolean =
                                    item is ClassItem && item.qualifiedName == "a.Outer"
                            }
                        },
                        referenceVisitorFactory = ::NonFilteringDelegatingVisitor,
                        includeDocumentation = false,
                        previouslyReleasedCodebase = previousCodebase,
                    )

                // `b.ZBase` must remain emitted (not prematurely registered as `emit = false`
                // during `a.Outer.Inner`'s definition visit) and `a.Outer` must still restore
                // `pulledUp()` as a non-emitted referenced class after the definition pass.
                val snapshotZBase = snapshot.assertClass("b.ZBase")
                assertTrue(snapshotZBase.emit)
                snapshotZBase.assertMethod("sysMethod", emptyList())

                val snapshotOuter = snapshot.resolveClass("a.Outer")!!
                assertFalse(snapshotOuter.emit)
                val restoredPulledUp = snapshotOuter.assertMethod("pulledUp", emptyList())
                assertFalse(restoredPulledUp.emit)
            }
        }
    }

    /**
     * Verify that when a previously released constructor reverts a modification (such as a reverted
     * `@Deprecated`) inside a class that kept newly added class type parameters (`Box` ->
     * `Box<T>`), `CodebaseSnapshotTaker.visitConstructor` sets its `returnType` to
     * `containingClass.type()` (`Box<T>`) rather than raw `Box`.
     */
    @RequiresCapabilities(Capability.REVERTED_ITEMS)
    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test reverted constructor inside kept generic class uses containingClass type`() {
        runCodebaseTest(
            inputSet(
                java(
                    """
                        package test.pkg;
                        public class Box {
                            public Box() {}
                        }
                    """
                ),
            ),
            testFixture = TestFixture(checkSupportedInputFormats = false),
        ) {
            val previousCodebase = codebase
            runCodebaseTest(
                inputSet(
                    java(
                        """
                            package test.pkg;
                            import android.annotation.FlaggedApi;
                            @FlaggedApi("test.pkg.flags.kept_flag")
                            public class Box<T> {
                                /** @deprecated */
                                @Deprecated
                                @FlaggedApi("test.pkg.flags.reverted_dep")
                                public Box() {}
                            }
                        """
                    ),
                ),
                testFixture =
                    TestFixture(
                        additionalClassPath = listOf(KnownJarFiles.stubAnnotationsJar),
                        apiFlags =
                            ApiFlags(
                                listOf(
                                    ApiFlag("test.pkg.flags.kept_flag", KEEP),
                                    ApiFlag("test.pkg.flags.reverted_dep", REVERT),
                                )
                            ),
                        previouslyReleasedCodebase = previousCodebase,
                    ),
            ) {
                val snapshot =
                    CodebaseSnapshotTaker.takeSnapshot(
                        codebase,
                        definitionVisitorFactory = ::NonFilteringDelegatingVisitor,
                        referenceVisitorFactory = ::NonFilteringDelegatingVisitor,
                        includeDocumentation = false,
                    )
                val snapshotBox = snapshot.assertClass("test.pkg.Box")
                val revertedCtor = snapshotBox.assertConstructor(emptyList())
                assertFalse(revertedCtor.originallyDeprecated)
                assertEquals("test.pkg.Box<T>", revertedCtor.returnType.toTypeString())
            }
        }
    }

    /**
     * Verify that `SnapshotRevertPostProcessor` restores an emitted `releasedCodebase` ancestor
     * (`z.ZzzBase`, sorting after `a.AaaSub`) before draining a deferred reference-only
     * intermediate class (`b.RefMid`, skipped by the delta `definitionVisitor` and queued in
     * `pendingReferencedClasses` via `b.RefMid.Inner`), so `b.RefMid.foo()` and `a.AaaSub.foo()`
     * both see the restored concrete `z.ZzzBase.foo()` rather than stale pre-restoration elision.
     */
    @RequiresCapabilities(Capability.REVERTED_ITEMS)
    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test delta snapshot restores released ancestor before draining deferred reference-only intermediate`() {
        runCodebaseTest(
            inputSet(
                java(
                    """
                        package a;
                        public interface Itf {
                            void foo();
                        }
                    """
                ),
                java(
                    """
                        package z;
                        import a.Itf;
                        public class ZzzBase implements Itf {
                            public ZzzBase() {}
                            @Override
                            public void foo() {}
                        }
                    """
                ),
                java(
                    """
                        package a;
                        public class AaaSub {
                            public AaaSub() {}
                            public void foo() {}
                        }
                    """
                ),
            ),
            testFixture = TestFixture(checkSupportedInputFormats = false),
        ) {
            val previousCodebase = codebase
            runCodebaseTest(
                inputSet(
                    java(
                        """
                            package a;
                            public interface Itf {
                                void foo();
                            }
                        """
                    ),
                    java(
                        """
                            package z;
                            import a.Itf;
                            import android.annotation.FlaggedApi;
                            @FlaggedApi("test.pkg.flags.reverted_flag")
                            public abstract class ZzzBase implements Itf {
                                public ZzzBase() {}
                            }
                        """
                    ),
                    java(
                        """
                            package b;
                            import android.annotation.FlaggedApi;
                            import z.ZzzBase;
                            @FlaggedApi("test.pkg.flags.kept_flag")
                            public abstract class RefMid extends ZzzBase {
                                public RefMid() {}
                                @Override
                                public abstract void foo();
                                public static class Inner {
                                    public Inner() {}
                                }
                            }
                        """
                    ),
                    java(
                        """
                            package a;
                            import android.annotation.FlaggedApi;
                            import b.RefMid;
                            @FlaggedApi("test.pkg.flags.kept_flag")
                            public class AaaSub extends RefMid {
                                public AaaSub() {}
                                @Override
                                public void foo() {}
                            }
                        """
                    ),
                ),
                testFixture =
                    TestFixture(
                        additionalClassPath = listOf(KnownJarFiles.stubAnnotationsJar),
                        apiFlags =
                            ApiFlags(
                                listOf(
                                    ApiFlag("test.pkg.flags.kept_flag", KEEP),
                                    ApiFlag("test.pkg.flags.reverted_flag", REVERT),
                                )
                            ),
                        previouslyReleasedCodebase = previousCodebase,
                    ),
            ) {
                val snapshot =
                    CodebaseSnapshotTaker.takeSnapshot(
                        codebase,
                        definitionVisitorFactory = { delegate ->
                            object : NonFilteringDelegatingVisitor(delegate) {
                                override fun skip(item: SelectableItem): Boolean =
                                    item is ClassItem && item.qualifiedName == "b.RefMid"
                            }
                        },
                        referenceVisitorFactory = ::NonFilteringDelegatingVisitor,
                        includeDocumentation = false,
                        previouslyReleasedCodebase = previousCodebase,
                    )

                val snapshotZzzBase = snapshot.assertClass("z.ZzzBase")
                val zzzBaseFoo = snapshotZzzBase.assertMethod("foo", emptyList())
                assertTrue(zzzBaseFoo.selectedApi.elidableApiVariants.isEmpty())

                val snapshotRefMid = snapshot.resolveClass("b.RefMid")!!
                assertFalse(snapshotRefMid.emit)
                val refMidFoo = snapshotRefMid.assertMethod("foo", emptyList())
                assertTrue(
                    refMidFoo.selectedApi.elidableApiVariants.isEmpty(),
                    "b.RefMid.foo() re-abstracts restored concrete z.ZzzBase.foo() and must not be elided",
                )

                val snapshotAaaSub = snapshot.assertClass("a.AaaSub")
                val aaaSubFoo = snapshotAaaSub.assertMethod("foo", emptyList())
                assertTrue(
                    aaaSubFoo.selectedApi.elidableApiVariants.isEmpty(),
                    "a.AaaSub.foo() implements non-elided abstract b.RefMid.foo() and must not be elided",
                )
            }
        }
    }

    /**
     * Verify that an on-demand reference-only intermediate class (`b.RefMid`) resolved for the
     * first time during `prepareDirectSupertypes` (not queued during the definition pass) remains
     * deferred until its emitted `releasedCodebase` ancestor (`z.ZzzBase`, sorting after
     * `a.AaaSub`) has restored `foo()`, so `b.RefMid` sees `z.ZzzBase.foo()` and does not wrongly
     * restore a duplicate `foo()`.
     */
    @RequiresCapabilities(Capability.REVERTED_ITEMS)
    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test delta snapshot defers on-demand reference-only supertype resolved during prepareDirectSupertypes`() {
        runCodebaseTest(
            inputSet(
                java(
                    """
                        package z;
                        public class ZzzBase {
                            public ZzzBase() {}
                            public void foo() {}
                        }
                    """
                ),
                java(
                    """
                        package b;
                        public class RefMid {
                            public RefMid() {}
                            public void foo() {}
                        }
                    """
                ),
                java(
                    """
                        package a;
                        public class AaaSub {
                            public AaaSub() {}
                        }
                    """
                ),
            ),
            testFixture = TestFixture(checkSupportedInputFormats = false),
        ) {
            val previousCodebase = codebase
            runCodebaseTest(
                inputSet(
                    java(
                        """
                            package z;
                            import android.annotation.FlaggedApi;
                            @FlaggedApi("test.pkg.flags.reverted_flag")
                            public class FlaggedRoot {
                                public FlaggedRoot() {}
                                public void foo() {}
                            }
                        """
                    ),
                    java(
                        """
                            package z;
                            import android.annotation.FlaggedApi;
                            @FlaggedApi("test.pkg.flags.reverted_flag")
                            public class ZzzBase extends FlaggedRoot {
                                public ZzzBase() {}
                            }
                        """
                    ),
                    java(
                        """
                            package b;
                            import android.annotation.FlaggedApi;
                            import z.ZzzBase;
                            @FlaggedApi("test.pkg.flags.kept_flag")
                            public class RefMid extends ZzzBase {
                                public RefMid() {}
                            }
                        """
                    ),
                    java(
                        """
                            package a;
                            import android.annotation.FlaggedApi;
                            import b.RefMid;
                            @FlaggedApi("test.pkg.flags.kept_flag")
                            public class AaaSub extends RefMid {
                                public AaaSub() {}
                            }
                        """
                    ),
                ),
                testFixture =
                    TestFixture(
                        additionalClassPath = listOf(KnownJarFiles.stubAnnotationsJar),
                        apiFlags =
                            ApiFlags(
                                listOf(
                                    ApiFlag("test.pkg.flags.kept_flag", KEEP),
                                    ApiFlag("test.pkg.flags.reverted_flag", REVERT),
                                )
                            ),
                        previouslyReleasedCodebase = previousCodebase,
                    ),
            ) {
                val snapshot =
                    CodebaseSnapshotTaker.takeSnapshot(
                        codebase,
                        definitionVisitorFactory = { delegate ->
                            object : NonFilteringDelegatingVisitor(delegate) {
                                override fun skip(item: SelectableItem): Boolean =
                                    item is ClassItem && item.qualifiedName == "b.RefMid"
                            }
                        },
                        referenceVisitorFactory = ::NonFilteringDelegatingVisitor,
                        includeDocumentation = false,
                        previouslyReleasedCodebase = previousCodebase,
                    )

                val snapshotZzzBase = snapshot.assertClass("z.ZzzBase")
                val zzzBaseFoo = snapshotZzzBase.assertMethod("foo", emptyList())
                assertTrue(zzzBaseFoo.selectedApi.elidableApiVariants.isEmpty())

                val snapshotRefMid = snapshot.resolveClass("b.RefMid")!!
                assertFalse(snapshotRefMid.emit)
                assertNull(
                    snapshotRefMid.methods.firstOrNull { it.name == "foo" },
                    "b.RefMid.foo() is already covered by restored concrete z.ZzzBase.foo() and must not be restored",
                )
            }
        }
    }

    /**
     * Verify that a reference-only class (`c.LateRef`) resolved on demand after
     * `postProcessSnapshot()` returns also recomputes override elision against the post-revert
     * hierarchy on source codebases.
     */
    @RequiresCapabilities(Capability.REVERTED_ITEMS)
    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test delta snapshot recomputes override elision for reference-only class resolved after postProcessSnapshot`() {
        runCodebaseTest(
            inputSet(
                java(
                    """
                        package a;
                        public interface Itf {
                            void foo();
                        }
                    """
                ),
                java(
                    """
                        package z;
                        import a.Itf;
                        public class ZzzBase implements Itf {
                            public ZzzBase() {}
                            @Override
                            public void foo() {}
                        }
                    """
                ),
            ),
            testFixture = TestFixture(checkSupportedInputFormats = false),
        ) {
            val previousCodebase = codebase
            runCodebaseTest(
                inputSet(
                    java(
                        """
                            package a;
                            public interface Itf {
                                void foo();
                            }
                        """
                    ),
                    java(
                        """
                            package z;
                            import a.Itf;
                            import android.annotation.FlaggedApi;
                            @FlaggedApi("test.pkg.flags.reverted_flag")
                            public abstract class ZzzBase implements Itf {
                                public ZzzBase() {}
                            }
                        """
                    ),
                    java(
                        """
                            package c;
                            import android.annotation.FlaggedApi;
                            import z.ZzzBase;
                            @FlaggedApi("test.pkg.flags.kept_flag")
                            public abstract class LateRef extends ZzzBase {
                                public LateRef() {}
                                @Override
                                public abstract void foo();
                            }
                        """
                    ),
                ),
                testFixture =
                    TestFixture(
                        additionalClassPath = listOf(KnownJarFiles.stubAnnotationsJar),
                        apiFlags =
                            ApiFlags(
                                listOf(
                                    ApiFlag("test.pkg.flags.kept_flag", KEEP),
                                    ApiFlag("test.pkg.flags.reverted_flag", REVERT),
                                )
                            ),
                        previouslyReleasedCodebase = previousCodebase,
                    ),
            ) {
                val snapshot =
                    CodebaseSnapshotTaker.takeSnapshot(
                        codebase,
                        definitionVisitorFactory = { delegate ->
                            object : NonFilteringDelegatingVisitor(delegate) {
                                override fun skip(item: SelectableItem): Boolean =
                                    item is ClassItem && item.qualifiedName == "c.LateRef"
                            }
                        },
                        referenceVisitorFactory = ::NonFilteringDelegatingVisitor,
                        includeDocumentation = false,
                        previouslyReleasedCodebase = previousCodebase,
                    )

                val snapshotLateRef = snapshot.resolveClass("c.LateRef")!!
                assertFalse(snapshotLateRef.emit)
                val lateRefFoo = snapshotLateRef.assertMethod("foo", emptyList())
                assertTrue(
                    lateRefFoo.selectedApi.elidableApiVariants.isEmpty(),
                    "c.LateRef.foo() re-abstracts restored concrete z.ZzzBase.foo() and must not remain elided when resolved after postProcessSnapshot()",
                )
            }
        }
    }

    /**
     * Verify how `@FlaggedApi` annotations on classpath classes and methods affect `SelectedApi`
     * visibility, revert state, flag state, flag-nesting validation, and subclass overrides.
     */
    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test classpath FlaggedApi with reverting apiFlags`() {
        runCodebaseTest(
            inputSet(
                java(
                    """
                        package test.pkg;
                        import other.pkg.FlaggedBase;
                        import other.pkg.PlainBase;
                        public class Sub extends PlainBase {
                            @Override
                            public void flaggedMethod() {}

                            public FlaggedBase.Nested getNested() {
                                return null;
                            }
                        }
                    """
                ),
            ),
            testFixture =
                TestFixture(
                    additionalClassPath =
                        listOf(
                            KnownJarFiles.stubAnnotationsJar,
                            flaggedClassPathJar.toFile(),
                        ),
                    apiFlags =
                        ApiFlags(
                            listOf(
                                ApiFlag("other.pkg.flags.kept_inner", KEEP),
                            )
                        ),
                ),
        ) {
            val subClass = codebase.assertClass("test.pkg.Sub")
            val subMethod = subClass.assertMethod("flaggedMethod", emptyList())
            val flaggedBase = codebase.resolveClass("other.pkg.FlaggedBase")!!
            val nestedClass = codebase.resolveClass("other.pkg.FlaggedBase.Nested")!!
            val mismatchedInner = flaggedBase.assertMethod("mismatchedInner", emptyList())
            val plainBase = codebase.resolveClass("other.pkg.PlainBase")!!
            val baseMethod = plainBase.assertMethod("flaggedMethod", emptyList())
            val referenceStrategy = codebase.apiSurfaces.referenceStrategy

            assertFalse(flaggedBase.selectedApi.revert, "flaggedBase.revert")
            assertTrue(flaggedBase.selectedApi.itemApiVariants.isNotEmpty(), "flaggedBase.variants")
            assertTrue(nestedClass.selectedApi.itemApiVariants.isNotEmpty(), "nestedClass.variants")
            assertTrue(
                mismatchedInner.selectedApi.itemApiVariants.isNotEmpty(),
                "mismatchedInner.variants",
            )
            assertFalse(baseMethod.selectedApi.revert, "baseMethod.revert")
            assertTrue(baseMethod.selectedApi.itemApiVariants.isNotEmpty(), "baseMethod.variants")
            assertFalse(subMethod.selectedApi.revert, "subMethod.revert")
            assertTrue(subMethod.selectedApi.itemApiVariants.isNotEmpty(), "subMethod.variants")

            assertSame(FlagState.NONE, flaggedBase.selectedApi.flagState, "flaggedBase.flagState")
            assertSame(FlagState.NONE, nestedClass.selectedApi.flagState, "nestedClass.flagState")
            assertSame(
                FlagState.NONE,
                mismatchedInner.selectedApi.flagState,
                "mismatchedInner.flagState",
            )
            assertSame(FlagState.NONE, baseMethod.selectedApi.flagState, "baseMethod.flagState")
            assertSame(FlagState.NONE, subMethod.selectedApi.flagState, "subMethod.flagState")
            assertSame(
                FlagState.NONE,
                baseMethod.selectedApi.codeReferenceFlagState,
                "baseMethod.codeReferenceFlagState",
            )
            assertSame(
                FlagState.NONE,
                subMethod.selectedApi.codeReferenceFlagState,
                "subMethod.codeReferenceFlagState",
            )
            assertNull(
                flaggedBase.selectedApi.findDirectAdditionFlaggedApi(flaggedBase),
                "flaggedBase.findDirectAdditionFlaggedApi",
            )
            assertNull(
                nestedClass.selectedApi.findEffectiveAdditionFlaggedApi(nestedClass),
                "nestedClass.findEffectiveAdditionFlaggedApi",
            )
            assertEquals(
                ReferenceCheckResult.Valid,
                referenceStrategy.checkReference(
                    subClass,
                    nestedClass,
                    ReferenceKind.DOCUMENTATION
                ),
                "doc reference to nestedClass",
            )
            assertEquals(
                ReferenceCheckResult.Valid,
                referenceStrategy.checkReference(subClass, baseMethod, ReferenceKind.CODE),
                "code reference to baseMethod",
            )

            assertAndRemoveReportedIssues("")
        }
    }

    /**
     * Verify how `@FlaggedApi` annotations on classpath classes and methods affect `flagState` and
     * `codeReferenceFlagState` when `apiFlags` is `null` (so `@FlaggedApi` uses `KEEP_ALL`).
     */
    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test classpath FlaggedApi without apiFlags`() {
        runCodebaseTest(
            inputSet(
                java(
                    """
                        package test.pkg;
                        import other.pkg.FlaggedBase;
                        import other.pkg.PlainBase;
                        public class Sub extends PlainBase {
                            @Override
                            public void flaggedMethod() {}

                            public FlaggedBase.Nested getNested() {
                                return null;
                            }
                        }
                    """
                ),
            ),
            testFixture =
                TestFixture(
                    additionalClassPath =
                        listOf(
                            KnownJarFiles.stubAnnotationsJar,
                            flaggedClassPathJar.toFile(),
                        ),
                    apiFlags = null,
                ),
        ) {
            val subClass = codebase.assertClass("test.pkg.Sub")
            val subMethod = subClass.assertMethod("flaggedMethod", emptyList())
            val flaggedBase = codebase.resolveClass("other.pkg.FlaggedBase")!!
            val nestedClass = codebase.resolveClass("other.pkg.FlaggedBase.Nested")!!
            val plainBase = codebase.resolveClass("other.pkg.PlainBase")!!
            val baseMethod = plainBase.assertMethod("flaggedMethod", emptyList())
            val referenceStrategy = codebase.apiSurfaces.referenceStrategy

            assertSame(FlagState.NONE, flaggedBase.selectedApi.flagState, "flaggedBase.flagState")
            assertSame(FlagState.NONE, nestedClass.selectedApi.flagState, "nestedClass.flagState")
            assertSame(FlagState.NONE, baseMethod.selectedApi.flagState, "baseMethod.flagState")
            assertSame(FlagState.NONE, subMethod.selectedApi.flagState, "subMethod.flagState")
            assertSame(
                FlagState.NONE,
                baseMethod.selectedApi.codeReferenceFlagState,
                "baseMethod.codeReferenceFlagState",
            )
            assertSame(
                FlagState.NONE,
                subMethod.selectedApi.codeReferenceFlagState,
                "subMethod.codeReferenceFlagState",
            )
            assertEquals(
                ReferenceCheckResult.Valid,
                referenceStrategy.checkReference(
                    subClass,
                    nestedClass,
                    ReferenceKind.DOCUMENTATION
                ),
                "doc reference to nestedClass",
            )
            assertEquals(
                ReferenceCheckResult.Valid,
                referenceStrategy.checkReference(subClass, baseMethod, ReferenceKind.CODE),
                "code reference to baseMethod",
            )
        }
    }
}
