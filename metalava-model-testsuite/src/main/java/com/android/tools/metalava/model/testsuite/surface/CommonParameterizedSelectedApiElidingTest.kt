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

package com.android.tools.metalava.model.testsuite.surface

import com.android.tools.metalava.model.AdditionalOverrides
import com.android.tools.metalava.model.api.SelectedApi
import com.android.tools.metalava.model.testing.CodebaseCreatorConfig
import com.android.tools.metalava.model.testing.surfaces.TestableApiSurfaces.HIDE
import com.android.tools.metalava.model.testing.surfaces.TestableApiSurfaces.REMOVED_FROM_API
import com.android.tools.metalava.model.testing.surfaces.TestableApiSurfaces.SYSTEM_API
import com.android.tools.metalava.model.testing.surfaces.TestableApiSurfaces.publicSystemModuleRules
import com.android.tools.metalava.model.testsuite.ModelSuiteRunner
import com.android.tools.metalava.testing.java
import com.android.tools.metalava.testing.junit4.ParameterFilter
import org.junit.runners.Parameterized

/**
 * Tests verifying [SelectedApi.elidableApiVariants] for method overrides across different hierarchy
 * relationships and API surfaces, parameterized by [AdditionalOverrides] to test all
 * `addAdditionalOverrides` modes.
 */
class CommonParameterizedSelectedApiElidingTest : BaseCommonParameterizedSelectedApiTest() {

    /** Parameter indicating which additional overrides mode should be used. */
    @Parameterized.Parameter(1) lateinit var addAdditionalOverrides: AdditionalOverrides

    override fun additionalOverridesForTest(): AdditionalOverrides = addAdditionalOverrides

    companion object : BaseCompanion() {
        /** List of tests before computing the cross product with [AdditionalOverrides]. */
        private val tests = buildList {
            buildTests(
                name = "same-surface duplicate override",
                surfaceRules = publicSystemModuleRules,
                sources =
                    listOf(
                        java(
                            """
                                package test.pkg;
                                public class Parent {
                                    public void foo() {}
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;
                                public class Child extends Parent {
                                    @Override
                                    public void foo() {}
                                }
                            """
                        ),
                    ),
            ) {
                surfaceTest(
                    surface = "public",
                    expected =
                        """
                            package test.pkg
                                   self - ApiVariantSet[public(C)]
                              class test.pkg.Parent
                                     self - ApiVariantSet[public(C)]
                                constructor test.pkg.Parent()
                                       self - ApiVariantSet[public(C)]
                                method test.pkg.Parent.foo()
                                       self - ApiVariantSet[public(C)]
                              class test.pkg.Child
                                     self - ApiVariantSet[public(C)]
                                constructor test.pkg.Child()
                                       self - ApiVariantSet[public(C)]
                                method test.pkg.Child.foo()
                                       self - ApiVariantSet[public(C)]
                                   elidable - ApiVariantSet[public(C)]
                        """,
                )
            }

            buildTests(
                name = "cross-surface override narrower over wider",
                surfaceRules = publicSystemModuleRules,
                sources =
                    listOf(
                        java(
                            """
                                package test.pkg;
                                $SYSTEM_API
                                public class SystemParent {
                                    public void foo() {}
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;
                                public class PublicChild extends SystemParent {
                                    @Override
                                    public void foo() {}
                                }
                            """
                        ),
                    ),
            ) {
                surfaceTest(
                    surface = "system",
                    expected =
                        """
                            package test.pkg
                                   self - ApiVariantSet[public(C),system(C)]
                              class test.pkg.SystemParent
                                     self - ApiVariantSet[system(C)]
                                constructor test.pkg.SystemParent()
                                       self - ApiVariantSet[system(C)]
                                method test.pkg.SystemParent.foo()
                                       self - ApiVariantSet[system(C)]
                              class test.pkg.PublicChild
                                     self - ApiVariantSet[public(C)]
                               superClass - ApiVariantSet[system(C)]
                                constructor test.pkg.PublicChild()
                                       self - ApiVariantSet[public(C)]
                                method test.pkg.PublicChild.foo()
                                       self - ApiVariantSet[public(C)]
                                   elidable - ApiVariantSet[system(C)]
                        """,
                )
            }

            buildTests(
                name = "cross-surface override wider over narrower",
                surfaceRules = publicSystemModuleRules,
                sources =
                    listOf(
                        java(
                            """
                                package test.pkg;
                                public class PublicParent {
                                    public void foo() {}
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;
                                $SYSTEM_API
                                public class SystemChild extends PublicParent {
                                    @Override
                                    public void foo() {}
                                }
                            """
                        ),
                    ),
            ) {
                surfaceTest(
                    surface = "system",
                    expected =
                        """
                            package test.pkg
                                   self - ApiVariantSet[public(C),system(C)]
                              class test.pkg.PublicParent
                                     self - ApiVariantSet[public(C)]
                                constructor test.pkg.PublicParent()
                                       self - ApiVariantSet[public(C)]
                                method test.pkg.PublicParent.foo()
                                       self - ApiVariantSet[public(C)]
                              class test.pkg.SystemChild
                                     self - ApiVariantSet[system(C)]
                                constructor test.pkg.SystemChild()
                                       self - ApiVariantSet[system(C)]
                                method test.pkg.SystemChild.foo()
                                       self - ApiVariantSet[system(C)]
                                   elidable - ApiVariantSet[public(C),system(C)]
                        """,
                )
            }

            buildTests(
                name = "re-abstracted method",
                surfaceRules = publicSystemModuleRules,
                sources =
                    listOf(
                        java(
                            """
                                package test.pkg;
                                public class ConcreteParent {
                                    public void foo() {}
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;
                                public abstract class AbstractChild extends ConcreteParent {
                                    @Override
                                    public abstract void foo();
                                }
                            """
                        ),
                    ),
            ) {
                surfaceTest(
                    surface = "public",
                    expected =
                        """
                            package test.pkg
                                   self - ApiVariantSet[public(C)]
                              class test.pkg.ConcreteParent
                                     self - ApiVariantSet[public(C)]
                                constructor test.pkg.ConcreteParent()
                                       self - ApiVariantSet[public(C)]
                                method test.pkg.ConcreteParent.foo()
                                       self - ApiVariantSet[public(C)]
                              class test.pkg.AbstractChild
                                     self - ApiVariantSet[public(C)]
                                constructor test.pkg.AbstractChild()
                                       self - ApiVariantSet[public(C)]
                                method test.pkg.AbstractChild.foo()
                                       self - ApiVariantSet[public(C)]
                        """,
                )
            }

            buildTests(
                name = "intermediate inaccessible class",
                surfaceRules = publicSystemModuleRules,
                sources =
                    listOf(
                        java(
                            """
                                package test.pkg;
                                public class PublicGrandParent {
                                    public void foo() {}
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;
                                class InaccessibleParent extends PublicGrandParent {
                                    @Override
                                    public void foo() {}
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;
                                public class PublicChild extends InaccessibleParent {
                                    @Override
                                    public void foo() {}
                                }
                            """
                        ),
                    ),
            ) {
                surfaceTest(
                    surface = "public",
                    expected =
                        """
                            package test.pkg
                                   self - ApiVariantSet[public(C)]
                              class test.pkg.PublicGrandParent
                                     self - ApiVariantSet[public(C)]
                                constructor test.pkg.PublicGrandParent()
                                       self - ApiVariantSet[public(C)]
                                method test.pkg.PublicGrandParent.foo()
                                       self - ApiVariantSet[public(C)]
                              class test.pkg.InaccessibleParent
                                     self - ApiVariantSet[]
                                constructor test.pkg.InaccessibleParent()
                                       self - ApiVariantSet[]
                                method test.pkg.InaccessibleParent.foo()
                                       self - ApiVariantSet[]
                              class test.pkg.PublicChild
                                     self - ApiVariantSet[public(C)]
                                constructor test.pkg.PublicChild()
                                       self - ApiVariantSet[public(C)]
                                method test.pkg.PublicChild.foo()
                                       self - ApiVariantSet[public(C)]
                                   elidable - ApiVariantSet[public(C)]
                        """,
                )
            }

            buildTests(
                name = "specialized return type",
                surfaceRules = publicSystemModuleRules,
                sources =
                    listOf(
                        java(
                            """
                                package test.pkg;
                                public class Parent {
                                    public Object foo() { return null; }
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;
                                public class Child extends Parent {
                                    @Override
                                    public String foo() { return null; }
                                }
                            """
                        ),
                    ),
            ) {
                surfaceTest(
                    surface = "public",
                    expected =
                        """
                            package test.pkg
                                   self - ApiVariantSet[public(C)]
                              class test.pkg.Parent
                                     self - ApiVariantSet[public(C)]
                                constructor test.pkg.Parent()
                                       self - ApiVariantSet[public(C)]
                                method test.pkg.Parent.foo()
                                       self - ApiVariantSet[public(C)]
                              class test.pkg.Child
                                     self - ApiVariantSet[public(C)]
                                constructor test.pkg.Child()
                                       self - ApiVariantSet[public(C)]
                                method test.pkg.Child.foo()
                                       self - ApiVariantSet[public(C)]
                        """,
                )
            }

            buildTests(
                name = "hidden method with specialized return type",
                surfaceRules = publicSystemModuleRules,
                expectedIssues =
                    """
                        MAIN_SRC/src/test/pkg/Child.java: hidden: Attempting to hide method test.pkg.Child.method(int,String) which overrides method test.pkg.Parent.method(int,String) which is already part of the API [HidingApiMethodOverride]
                    """,
                sources =
                    listOf(
                        java(
                            """
                                package test.pkg;
                                public class Parent {
                                    protected Object method(int p1, String p2) { return null; }
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;
                                public class Child extends Parent {
                                    $HIDE
                                    @Override
                                    public String method(int q1, String q2) { return null; }
                                }
                            """
                        ),
                    ),
            ) {
                surfaceTest(
                    surface = "public",
                    expected =
                        """
                            package test.pkg
                                   self - ApiVariantSet[public(C)]
                              class test.pkg.Parent
                                     self - ApiVariantSet[public(C)]
                                constructor test.pkg.Parent()
                                       self - ApiVariantSet[public(C)]
                                method test.pkg.Parent.method(int,String)
                                       self - ApiVariantSet[public(C)]
                              class test.pkg.Child
                                     self - ApiVariantSet[public(C)]
                                constructor test.pkg.Child()
                                       self - ApiVariantSet[public(C)]
                                method test.pkg.Child.method(int,String)
                                       self - ApiVariantSet[public(C)]
                        """,
                )
            }

            buildTests(
                name = "required override for text stubs",
                surfaceRules = publicSystemModuleRules,
                sources =
                    listOf(
                        java(
                            """
                                package test.pkg;
                                public interface InterfaceA {
                                    default void foo() {}
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;
                                public interface InterfaceB {
                                    void foo();
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;
                                public class Child implements InterfaceA, InterfaceB {
                                    @Override
                                    public void foo() {}
                                }
                            """
                        ),
                    ),
            ) {
                additionalOverridesTest(
                    surface = "public",
                    expected =
                        """
                            package test.pkg
                                   self - ApiVariantSet[public(C)]
                              class test.pkg.InterfaceA
                                     self - ApiVariantSet[public(C)]
                                method test.pkg.InterfaceA.foo()
                                       self - ApiVariantSet[public(C)]
                              class test.pkg.InterfaceB
                                     self - ApiVariantSet[public(C)]
                                method test.pkg.InterfaceB.foo()
                                       self - ApiVariantSet[public(C)]
                              class test.pkg.Child
                                     self - ApiVariantSet[public(C)]
                                constructor test.pkg.Child()
                                       self - ApiVariantSet[public(C)]
                                method test.pkg.Child.foo()
                                       self - ApiVariantSet[public(C)]
                        """,
                    expectedLegacyNo =
                        """
                            package test.pkg
                                   self - ApiVariantSet[public(C)]
                              class test.pkg.InterfaceA
                                     self - ApiVariantSet[public(C)]
                                method test.pkg.InterfaceA.foo()
                                       self - ApiVariantSet[public(C)]
                              class test.pkg.InterfaceB
                                     self - ApiVariantSet[public(C)]
                                method test.pkg.InterfaceB.foo()
                                       self - ApiVariantSet[public(C)]
                              class test.pkg.Child
                                     self - ApiVariantSet[public(C)]
                                constructor test.pkg.Child()
                                       self - ApiVariantSet[public(C)]
                                method test.pkg.Child.foo()
                                       self - ApiVariantSet[public(C)]
                                   elidable - ApiVariantSet[public(C)]
                        """,
                )
            }

            buildTests(
                name = "override of javadoc deprecated method is not elided",
                surfaceRules = publicSystemModuleRules,
                sources =
                    listOf(
                        java(
                            """
                                package test.pkg;
                                public class Parent {
                                    /**
                                     * @deprecated
                                     */
                                    public void foo() {}
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;
                                public class Child extends Parent {
                                    @Override
                                    public void foo() {}
                                }
                            """
                        ),
                    ),
            ) {
                surfaceTest(
                    surface = "public",
                    expected =
                        """
                            package test.pkg
                                   self - ApiVariantSet[public(C)]
                              class test.pkg.Parent
                                     self - ApiVariantSet[public(C)]
                                constructor test.pkg.Parent()
                                       self - ApiVariantSet[public(C)]
                                method test.pkg.Parent.foo()
                                       self - ApiVariantSet[public(C)]
                              class test.pkg.Child
                                     self - ApiVariantSet[public(C)]
                                constructor test.pkg.Child()
                                       self - ApiVariantSet[public(C)]
                                method test.pkg.Child.foo()
                                       self - ApiVariantSet[public(C)]
                        """,
                )
            }

            buildTests(
                name =
                    "override in deprecated class of javadoc deprecated method in deprecated superclass is not elided",
                surfaceRules = publicSystemModuleRules,
                sources =
                    listOf(
                        java(
                            """
                                package test.pkg;
                                @Deprecated
                                public class Parent {
                                    /**
                                     * @deprecated
                                     */
                                    public void foo() {}
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;
                                @Deprecated
                                public class Child extends Parent {
                                    @Override
                                    public void foo() {}
                                }
                            """
                        ),
                    ),
            ) {
                surfaceTest(
                    surface = "public",
                    expected =
                        """
                            package test.pkg
                                   self - ApiVariantSet[public(C)]
                              class test.pkg.Parent
                                     self - ApiVariantSet[public(C)]
                                constructor test.pkg.Parent()
                                       self - ApiVariantSet[public(C)]
                                method test.pkg.Parent.foo()
                                       self - ApiVariantSet[public(C)]
                              class test.pkg.Child
                                     self - ApiVariantSet[public(C)]
                                constructor test.pkg.Child()
                                       self - ApiVariantSet[public(C)]
                                method test.pkg.Child.foo()
                                       self - ApiVariantSet[public(C)]
                        """,
                )
            }

            buildTests(
                name =
                    "override in deprecated class of javadoc deprecated method in non-deprecated superclass is not elided",
                surfaceRules = publicSystemModuleRules,
                sources =
                    listOf(
                        java(
                            """
                                package test.pkg;
                                public class Parent {
                                    /**
                                     * @deprecated
                                     */
                                    public void foo() {}
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;
                                @Deprecated
                                public class Child extends Parent {
                                    @Override
                                    public void foo() {}
                                }
                            """
                        ),
                    ),
            ) {
                surfaceTest(
                    surface = "public",
                    expected =
                        """
                            package test.pkg
                                   self - ApiVariantSet[public(C)]
                              class test.pkg.Parent
                                     self - ApiVariantSet[public(C)]
                                constructor test.pkg.Parent()
                                       self - ApiVariantSet[public(C)]
                                method test.pkg.Parent.foo()
                                       self - ApiVariantSet[public(C)]
                              class test.pkg.Child
                                     self - ApiVariantSet[public(C)]
                                constructor test.pkg.Child()
                                       self - ApiVariantSet[public(C)]
                                method test.pkg.Child.foo()
                                       self - ApiVariantSet[public(C)]
                        """,
                )
            }

            buildTests(
                name = "final class single default interface method",
                surfaceRules = publicSystemModuleRules,
                sources =
                    listOf(
                        java(
                            """
                                package test.pkg;
                                public interface DefaultParent {
                                    default void foo() {}
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;
                                public final class FinalChild implements DefaultParent {
                                    @Override
                                    public void foo() {}
                                }
                            """
                        ),
                    ),
            ) {
                val elided =
                    """
                        package test.pkg
                               self - ApiVariantSet[public(C)]
                          class test.pkg.DefaultParent
                                 self - ApiVariantSet[public(C)]
                            method test.pkg.DefaultParent.foo()
                                   self - ApiVariantSet[public(C)]
                          class test.pkg.FinalChild
                                 self - ApiVariantSet[public(C)]
                            constructor test.pkg.FinalChild()
                                   self - ApiVariantSet[public(C)]
                            method test.pkg.FinalChild.foo()
                                   self - ApiVariantSet[public(C)]
                               elidable - ApiVariantSet[public(C)]
                    """
                val retained =
                    """
                        package test.pkg
                               self - ApiVariantSet[public(C)]
                          class test.pkg.DefaultParent
                                 self - ApiVariantSet[public(C)]
                            method test.pkg.DefaultParent.foo()
                                   self - ApiVariantSet[public(C)]
                          class test.pkg.FinalChild
                                 self - ApiVariantSet[public(C)]
                            constructor test.pkg.FinalChild()
                                   self - ApiVariantSet[public(C)]
                            method test.pkg.FinalChild.foo()
                                   self - ApiVariantSet[public(C)]
                    """
                additionalOverridesTest(
                    surface = "public",
                    expected = elided,
                    expectedLegacyYes = retained,
                )
            }

            buildTests(
                name = "object toString on class implementing interface",
                surfaceRules = publicSystemModuleRules,
                sources =
                    listOf(
                        java(
                            """
                                package test.pkg;
                                public interface Named {
                                    String toString();
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;
                                public class NamedImpl implements Named {
                                    @Override
                                    public String toString() { return ""; }
                                }
                            """
                        ),
                    ),
            ) {
                val elided =
                    """
                        package test.pkg
                               self - ApiVariantSet[public(C)]
                          class test.pkg.Named
                                 self - ApiVariantSet[public(C)]
                            method test.pkg.Named.toString()
                                   self - ApiVariantSet[public(C)]
                          class test.pkg.NamedImpl
                                 self - ApiVariantSet[public(C)]
                            constructor test.pkg.NamedImpl()
                                   self - ApiVariantSet[public(C)]
                            method test.pkg.NamedImpl.toString()
                                   self - ApiVariantSet[public(C)]
                               elidable - ApiVariantSet[public(C)]
                    """
                val retained =
                    """
                        package test.pkg
                               self - ApiVariantSet[public(C)]
                          class test.pkg.Named
                                 self - ApiVariantSet[public(C)]
                            method test.pkg.Named.toString()
                                   self - ApiVariantSet[public(C)]
                          class test.pkg.NamedImpl
                                 self - ApiVariantSet[public(C)]
                            constructor test.pkg.NamedImpl()
                                   self - ApiVariantSet[public(C)]
                            method test.pkg.NamedImpl.toString()
                                   self - ApiVariantSet[public(C)]
                    """
                additionalOverridesTest(
                    surface = "public",
                    expected = elided,
                    expectedLegacyYes = retained,
                )
            }

            buildTests(
                name = "cross-surface abstract superclass re-abstracting Object method",
                surfaceRules = publicSystemModuleRules,
                sources =
                    listOf(
                        java(
                            """
                                package test.pkg;
                                $SYSTEM_API
                                public abstract class SystemBase {
                                    @Override
                                    public abstract String toString();
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;
                                public class PublicChild extends SystemBase {
                                    @Override
                                    public String toString() { return ""; }
                                }
                            """
                        ),
                    ),
            ) {
                additionalOverridesTest(
                    surface = "system",
                    expected =
                        """
                            package test.pkg
                                   self - ApiVariantSet[public(C),system(C)]
                              class test.pkg.SystemBase
                                     self - ApiVariantSet[system(C)]
                                constructor test.pkg.SystemBase()
                                       self - ApiVariantSet[system(C)]
                                method test.pkg.SystemBase.toString()
                                       self - ApiVariantSet[system(C)]
                              class test.pkg.PublicChild
                                     self - ApiVariantSet[public(C)]
                                  content - ApiVariantSet[system(C)]
                               superClass - ApiVariantSet[system(C)]
                                constructor test.pkg.PublicChild()
                                       self - ApiVariantSet[public(C)]
                                method test.pkg.PublicChild.toString()
                                       self - ApiVariantSet[public(C)]
                                 superClass - ApiVariantSet[system(C)]
                                   elidable - ApiVariantSet[public(C)]
                        """,
                    expectedLegacyYes =
                        """
                            package test.pkg
                                   self - ApiVariantSet[public(C),system(C)]
                              class test.pkg.SystemBase
                                     self - ApiVariantSet[system(C)]
                                constructor test.pkg.SystemBase()
                                       self - ApiVariantSet[system(C)]
                                method test.pkg.SystemBase.toString()
                                       self - ApiVariantSet[system(C)]
                              class test.pkg.PublicChild
                                     self - ApiVariantSet[public(C)]
                               superClass - ApiVariantSet[system(C)]
                                constructor test.pkg.PublicChild()
                                       self - ApiVariantSet[public(C)]
                                method test.pkg.PublicChild.toString()
                                       self - ApiVariantSet[public(C)]
                        """,
                    expectedLegacyNo =
                        """
                            package test.pkg
                                   self - ApiVariantSet[public(C),system(C)]
                              class test.pkg.SystemBase
                                     self - ApiVariantSet[system(C)]
                                constructor test.pkg.SystemBase()
                                       self - ApiVariantSet[system(C)]
                                method test.pkg.SystemBase.toString()
                                       self - ApiVariantSet[system(C)]
                              class test.pkg.PublicChild
                                     self - ApiVariantSet[public(C)]
                               superClass - ApiVariantSet[system(C)]
                                constructor test.pkg.PublicChild()
                                       self - ApiVariantSet[public(C)]
                                method test.pkg.PublicChild.toString()
                                       self - ApiVariantSet[public(C)]
                                   elidable - ApiVariantSet[public(C),system(C)]
                        """,
                )
            }

            buildTests(
                name = "cross-surface removed class extending system abstract superclass",
                surfaceRules = publicSystemModuleRules,
                sources =
                    listOf(
                        java(
                            """
                                package test.pkg;
                                $SYSTEM_API
                                public abstract class SystemBase {
                                    @Override
                                    public abstract String toString();
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;
                                $REMOVED_FROM_API
                                public class RemovedChild extends SystemBase {
                                    @Override
                                    public String toString() { return ""; }
                                }
                            """
                        ),
                    ),
            ) {
                additionalOverridesTest(
                    surface = "system",
                    expected =
                        """
                            package test.pkg
                                   self - ApiVariantSet[public(R),system(CR)]
                              class test.pkg.SystemBase
                                     self - ApiVariantSet[system(C)]
                                constructor test.pkg.SystemBase()
                                       self - ApiVariantSet[system(C)]
                                method test.pkg.SystemBase.toString()
                                       self - ApiVariantSet[system(C)]
                              class test.pkg.RemovedChild
                                     self - ApiVariantSet[public(R)]
                                  content - ApiVariantSet[system(R)]
                               superClass - ApiVariantSet[system(R)]
                                constructor test.pkg.RemovedChild()
                                       self - ApiVariantSet[public(R)]
                                method test.pkg.RemovedChild.toString()
                                       self - ApiVariantSet[public(R)]
                                 superClass - ApiVariantSet[system(R)]
                                   elidable - ApiVariantSet[public(CR)]
                        """,
                    expectedLegacyYes =
                        """
                            package test.pkg
                                   self - ApiVariantSet[public(R),system(CR)]
                              class test.pkg.SystemBase
                                     self - ApiVariantSet[system(C)]
                                constructor test.pkg.SystemBase()
                                       self - ApiVariantSet[system(C)]
                                method test.pkg.SystemBase.toString()
                                       self - ApiVariantSet[system(C)]
                              class test.pkg.RemovedChild
                                     self - ApiVariantSet[public(R)]
                               superClass - ApiVariantSet[system(R)]
                                constructor test.pkg.RemovedChild()
                                       self - ApiVariantSet[public(R)]
                                method test.pkg.RemovedChild.toString()
                                       self - ApiVariantSet[public(R)]
                        """,
                    expectedLegacyNo =
                        """
                            package test.pkg
                                   self - ApiVariantSet[public(R),system(CR)]
                              class test.pkg.SystemBase
                                     self - ApiVariantSet[system(C)]
                                constructor test.pkg.SystemBase()
                                       self - ApiVariantSet[system(C)]
                                method test.pkg.SystemBase.toString()
                                       self - ApiVariantSet[system(C)]
                              class test.pkg.RemovedChild
                                     self - ApiVariantSet[public(R)]
                               superClass - ApiVariantSet[system(R)]
                                constructor test.pkg.RemovedChild()
                                       self - ApiVariantSet[public(R)]
                                method test.pkg.RemovedChild.toString()
                                       self - ApiVariantSet[public(R)]
                                   elidable - ApiVariantSet[public(CR),system(CR)]
                        """,
                )
            }

            buildTests(
                name = "elided override in deprecated intermediate superclass",
                surfaceRules = publicSystemModuleRules,
                sources =
                    listOf(
                        java(
                            """
                                package test.pkg;
                                public class Base {
                                    public Base() {}
                                    public void foo() {}
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;
                                @Deprecated
                                public class DeprecatedMid extends Base {
                                    public DeprecatedMid() {}
                                    @Override
                                    public void foo() {}
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;
                                public class Sub extends DeprecatedMid {
                                    public Sub() {}
                                    @Override
                                    public void foo() {}
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;
                                @Deprecated
                                $SYSTEM_API
                                public abstract class DeprecatedSystemMid {
                                    public DeprecatedSystemMid() {}
                                    @Override
                                    public int hashCode() { return 0; }
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;
                                public class PublicSub extends DeprecatedSystemMid {
                                    public PublicSub() {}
                                    @Override
                                    public int hashCode() { return 1; }
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;
                                public class ExplicitlyDeprecatedMethodMid extends Base {
                                    public ExplicitlyDeprecatedMethodMid() {}
                                    @Deprecated
                                    @Override
                                    public void foo() {}
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;
                                public class UndeprecatingSub extends ExplicitlyDeprecatedMethodMid {
                                    public UndeprecatingSub() {}
                                    @Override
                                    public void foo() {}
                                }
                            """
                        ),
                    ),
            ) {
                val expectedLegacy =
                    """
                        package test.pkg
                               self - ApiVariantSet[public(C),system(C)]
                          class test.pkg.Base
                                 self - ApiVariantSet[public(C)]
                            constructor test.pkg.Base()
                                   self - ApiVariantSet[public(C)]
                            method test.pkg.Base.foo()
                                   self - ApiVariantSet[public(C)]
                          class test.pkg.DeprecatedMid
                                 self - ApiVariantSet[public(C)]
                            constructor test.pkg.DeprecatedMid()
                                   self - ApiVariantSet[public(C)]
                            method test.pkg.DeprecatedMid.foo()
                                   self - ApiVariantSet[public(C)]
                               elidable - ApiVariantSet[public(C),system(C)]
                          class test.pkg.Sub
                                 self - ApiVariantSet[public(C)]
                            constructor test.pkg.Sub()
                                   self - ApiVariantSet[public(C)]
                            method test.pkg.Sub.foo()
                                   self - ApiVariantSet[public(C)]
                               elidable - ApiVariantSet[public(C),system(C)]
                          class test.pkg.DeprecatedSystemMid
                                 self - ApiVariantSet[system(C)]
                            constructor test.pkg.DeprecatedSystemMid()
                                   self - ApiVariantSet[system(C)]
                            method test.pkg.DeprecatedSystemMid.hashCode()
                                   self - ApiVariantSet[system(C)]
                               elidable - ApiVariantSet[public(C),system(C)]
                          class test.pkg.PublicSub
                                 self - ApiVariantSet[public(C)]
                           superClass - ApiVariantSet[system(C)]
                            constructor test.pkg.PublicSub()
                                   self - ApiVariantSet[public(C)]
                            method test.pkg.PublicSub.hashCode()
                                   self - ApiVariantSet[public(C)]
                               elidable - ApiVariantSet[public(C),system(C)]
                          class test.pkg.ExplicitlyDeprecatedMethodMid
                                 self - ApiVariantSet[public(C)]
                            constructor test.pkg.ExplicitlyDeprecatedMethodMid()
                                   self - ApiVariantSet[public(C)]
                            method test.pkg.ExplicitlyDeprecatedMethodMid.foo()
                                   self - ApiVariantSet[public(C)]
                          class test.pkg.UndeprecatingSub
                                 self - ApiVariantSet[public(C)]
                            constructor test.pkg.UndeprecatingSub()
                                   self - ApiVariantSet[public(C)]
                            method test.pkg.UndeprecatingSub.foo()
                                   self - ApiVariantSet[public(C)]
                               elidable - ApiVariantSet[public(C),system(C)]
                    """
                additionalOverridesTest(
                    surface = "system",
                    expected =
                        """
                            package test.pkg
                                   self - ApiVariantSet[public(C),system(C)]
                              class test.pkg.Base
                                     self - ApiVariantSet[public(C)]
                                constructor test.pkg.Base()
                                       self - ApiVariantSet[public(C)]
                                method test.pkg.Base.foo()
                                       self - ApiVariantSet[public(C)]
                              class test.pkg.DeprecatedMid
                                     self - ApiVariantSet[public(C)]
                                constructor test.pkg.DeprecatedMid()
                                       self - ApiVariantSet[public(C)]
                                method test.pkg.DeprecatedMid.foo()
                                       self - ApiVariantSet[public(C)]
                                   elidable - ApiVariantSet[public(C),system(C)]
                              class test.pkg.Sub
                                     self - ApiVariantSet[public(C)]
                                constructor test.pkg.Sub()
                                       self - ApiVariantSet[public(C)]
                                method test.pkg.Sub.foo()
                                       self - ApiVariantSet[public(C)]
                                   elidable - ApiVariantSet[public(C),system(C)]
                              class test.pkg.DeprecatedSystemMid
                                     self - ApiVariantSet[system(C)]
                                constructor test.pkg.DeprecatedSystemMid()
                                       self - ApiVariantSet[system(C)]
                                method test.pkg.DeprecatedSystemMid.hashCode()
                                       self - ApiVariantSet[system(C)]
                                   elidable - ApiVariantSet[public(C),system(C)]
                              class test.pkg.PublicSub
                                     self - ApiVariantSet[public(C)]
                               superClass - ApiVariantSet[system(C)]
                                constructor test.pkg.PublicSub()
                                       self - ApiVariantSet[public(C)]
                                method test.pkg.PublicSub.hashCode()
                                       self - ApiVariantSet[public(C)]
                                   elidable - ApiVariantSet[public(C),system(C)]
                              class test.pkg.ExplicitlyDeprecatedMethodMid
                                     self - ApiVariantSet[public(C)]
                                constructor test.pkg.ExplicitlyDeprecatedMethodMid()
                                       self - ApiVariantSet[public(C)]
                                method test.pkg.ExplicitlyDeprecatedMethodMid.foo()
                                       self - ApiVariantSet[public(C)]
                              class test.pkg.UndeprecatingSub
                                     self - ApiVariantSet[public(C)]
                                constructor test.pkg.UndeprecatingSub()
                                       self - ApiVariantSet[public(C)]
                                method test.pkg.UndeprecatingSub.foo()
                                       self - ApiVariantSet[public(C)]
                        """,
                    expectedLegacyYes = expectedLegacy,
                    expectedLegacyNo = expectedLegacy,
                )
            }

            buildTests(
                name = "base-surface emitted deprecated override remains visible in wider surface",
                surfaceRules = publicSystemModuleRules,
                sources =
                    listOf(
                        java(
                            """
                                package test.pkg;
                                $SYSTEM_API
                                public class SystemGrandParent {
                                    public SystemGrandParent() {}
                                    public void foo() {}
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;
                                @Deprecated
                                public class PublicMid extends SystemGrandParent {
                                    public PublicMid() {}
                                    @Override
                                    public void foo() {}
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;
                                $SYSTEM_API
                                public class SystemSub extends PublicMid {
                                    public SystemSub() {}
                                    @Override
                                    public void foo() {}
                                }
                            """
                        ),
                    ),
            ) {
                val expectedLegacy =
                    """
                        package test.pkg
                               self - ApiVariantSet[public(C),system(C)]
                          class test.pkg.SystemGrandParent
                                 self - ApiVariantSet[system(C)]
                            constructor test.pkg.SystemGrandParent()
                                   self - ApiVariantSet[system(C)]
                            method test.pkg.SystemGrandParent.foo()
                                   self - ApiVariantSet[system(C)]
                          class test.pkg.PublicMid
                                 self - ApiVariantSet[public(C)]
                           superClass - ApiVariantSet[system(C)]
                            constructor test.pkg.PublicMid()
                                   self - ApiVariantSet[public(C)]
                            method test.pkg.PublicMid.foo()
                                   self - ApiVariantSet[public(C)]
                               elidable - ApiVariantSet[system(C)]
                          class test.pkg.SystemSub
                                 self - ApiVariantSet[system(C)]
                            constructor test.pkg.SystemSub()
                                   self - ApiVariantSet[system(C)]
                            method test.pkg.SystemSub.foo()
                                   self - ApiVariantSet[system(C)]
                               elidable - ApiVariantSet[system(C)]
                    """
                additionalOverridesTest(
                    surface = "system",
                    expected =
                        """
                            package test.pkg
                                   self - ApiVariantSet[public(C),system(C)]
                              class test.pkg.SystemGrandParent
                                     self - ApiVariantSet[system(C)]
                                constructor test.pkg.SystemGrandParent()
                                       self - ApiVariantSet[system(C)]
                                method test.pkg.SystemGrandParent.foo()
                                       self - ApiVariantSet[system(C)]
                              class test.pkg.PublicMid
                                     self - ApiVariantSet[public(C)]
                               superClass - ApiVariantSet[system(C)]
                                constructor test.pkg.PublicMid()
                                       self - ApiVariantSet[public(C)]
                                method test.pkg.PublicMid.foo()
                                       self - ApiVariantSet[public(C)]
                                   elidable - ApiVariantSet[system(C)]
                              class test.pkg.SystemSub
                                     self - ApiVariantSet[system(C)]
                                constructor test.pkg.SystemSub()
                                       self - ApiVariantSet[system(C)]
                                method test.pkg.SystemSub.foo()
                                       self - ApiVariantSet[system(C)]
                        """,
                    expectedLegacyYes = expectedLegacy,
                    expectedLegacyNo = expectedLegacy,
                )
            }

            buildTests(
                name = "cross-surface re-abstraction delta is only populated under minimal",
                surfaceRules = publicSystemModuleRules,
                sources =
                    listOf(
                        java(
                            """
                                package test.pkg;
                                public interface PublicAbstractItf {
                                    void foo();
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;
                                $SYSTEM_API
                                public class SystemConcreteBase implements PublicAbstractItf {
                                    public SystemConcreteBase() {}
                                    @Override
                                    public void foo() {}
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;
                                public abstract class PublicAbstractSub extends SystemConcreteBase {
                                    public PublicAbstractSub() {}
                                    @Override
                                    public abstract void foo();
                                }
                            """
                        ),
                    ),
            ) {
                val expectedLegacy =
                    """
                        package test.pkg
                               self - ApiVariantSet[public(C),system(C)]
                          class test.pkg.PublicAbstractItf
                                 self - ApiVariantSet[public(C)]
                            method test.pkg.PublicAbstractItf.foo()
                                   self - ApiVariantSet[public(C)]
                          class test.pkg.SystemConcreteBase
                                 self - ApiVariantSet[system(C)]
                            constructor test.pkg.SystemConcreteBase()
                                   self - ApiVariantSet[system(C)]
                            method test.pkg.SystemConcreteBase.foo()
                                   self - ApiVariantSet[system(C)]
                          class test.pkg.PublicAbstractSub
                                 self - ApiVariantSet[public(C)]
                           superClass - ApiVariantSet[system(C)]
                            constructor test.pkg.PublicAbstractSub()
                                   self - ApiVariantSet[public(C)]
                            method test.pkg.PublicAbstractSub.foo()
                                   self - ApiVariantSet[public(C)]
                               elidable - ApiVariantSet[public(C)]
                    """
                additionalOverridesTest(
                    surface = "system",
                    expected =
                        """
                            package test.pkg
                                   self - ApiVariantSet[public(C),system(C)]
                              class test.pkg.PublicAbstractItf
                                     self - ApiVariantSet[public(C)]
                                method test.pkg.PublicAbstractItf.foo()
                                       self - ApiVariantSet[public(C)]
                              class test.pkg.SystemConcreteBase
                                     self - ApiVariantSet[system(C)]
                                constructor test.pkg.SystemConcreteBase()
                                       self - ApiVariantSet[system(C)]
                                method test.pkg.SystemConcreteBase.foo()
                                       self - ApiVariantSet[system(C)]
                              class test.pkg.PublicAbstractSub
                                     self - ApiVariantSet[public(C)]
                                  content - ApiVariantSet[system(C)]
                               superClass - ApiVariantSet[system(C)]
                                constructor test.pkg.PublicAbstractSub()
                                       self - ApiVariantSet[public(C)]
                                method test.pkg.PublicAbstractSub.foo()
                                       self - ApiVariantSet[public(C)]
                                 superClass - ApiVariantSet[system(C)]
                                   elidable - ApiVariantSet[public(C)]
                        """,
                    expectedLegacyYes = expectedLegacy,
                    expectedLegacyNo = expectedLegacy,
                )
            }

            buildTests(
                name = "javadoc deprecated override of non-deprecated method",
                surfaceRules = publicSystemModuleRules,
                sources =
                    listOf(
                        java(
                            """
                                package test.pkg;
                                public class Parent {
                                    public void foo() {}
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;
                                public class Child extends Parent {
                                    /** @deprecated Use something else. */
                                    @Override
                                    public void foo() {}

                                    /** @deprecated Use something else. */
                                    @Override
                                    public String toString() { return ""; }
                                }
                            """
                        ),
                    ),
            ) {
                surfaceTest(
                    surface = "public",

                    // TODO(b/319838410): Neither Child.foo() nor Child.toString() should be
                    // elidable because both are deprecated via Javadoc while their overridden
                    // super methods are not.
                    expected =
                        """
                            package test.pkg
                                   self - ApiVariantSet[public(C)]
                              class test.pkg.Parent
                                     self - ApiVariantSet[public(C)]
                                constructor test.pkg.Parent()
                                       self - ApiVariantSet[public(C)]
                                method test.pkg.Parent.foo()
                                       self - ApiVariantSet[public(C)]
                              class test.pkg.Child
                                     self - ApiVariantSet[public(C)]
                                constructor test.pkg.Child()
                                       self - ApiVariantSet[public(C)]
                                method test.pkg.Child.foo()
                                       self - ApiVariantSet[public(C)]
                                   elidable - ApiVariantSet[public(C)]
                                method test.pkg.Child.toString()
                                       self - ApiVariantSet[public(C)]
                                   elidable - ApiVariantSet[public(C)]
                        """,
                )
            }

            buildTests(
                name = "javadoc deprecated override of deprecated method",
                surfaceRules = publicSystemModuleRules,
                sources =
                    listOf(
                        java(
                            """
                                package test.pkg;
                                public class Parent {
                                    @Deprecated
                                    public void annotationDeprecated() {}

                                    /** @deprecated Use something else. */
                                    public void javadocDeprecated() {}
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;
                                public class Child extends Parent {
                                    /** @deprecated Use something else. */
                                    @Override
                                    public void annotationDeprecated() {}

                                    /** @deprecated Use something else. */
                                    @Override
                                    public void javadocDeprecated() {}
                                }
                            """
                        ),
                    ),
            ) {
                surfaceTest(
                    surface = "public",

                    // TODO(b/319838410): Both Child.annotationDeprecated() and
                    // Child.javadocDeprecated() should be elidable because both override already
                    // deprecated super methods.
                    expected =
                        """
                            package test.pkg
                                   self - ApiVariantSet[public(C)]
                              class test.pkg.Parent
                                     self - ApiVariantSet[public(C)]
                                constructor test.pkg.Parent()
                                       self - ApiVariantSet[public(C)]
                                method test.pkg.Parent.annotationDeprecated()
                                       self - ApiVariantSet[public(C)]
                                method test.pkg.Parent.javadocDeprecated()
                                       self - ApiVariantSet[public(C)]
                              class test.pkg.Child
                                     self - ApiVariantSet[public(C)]
                                constructor test.pkg.Child()
                                       self - ApiVariantSet[public(C)]
                                method test.pkg.Child.annotationDeprecated()
                                       self - ApiVariantSet[public(C)]
                                method test.pkg.Child.javadocDeprecated()
                                       self - ApiVariantSet[public(C)]
                        """,
                )
            }

            buildTests(
                name = "javadoc deprecated override in javadoc deprecated class",
                surfaceRules = publicSystemModuleRules,
                sources =
                    listOf(
                        java(
                            """
                                package test.pkg;
                                public class Parent {
                                    public void foo() {}
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;
                                /** @deprecated Use something else. */
                                public class Child extends Parent {
                                    /** @deprecated Use something else. */
                                    @Override
                                    public void foo() {}
                                }
                            """
                        ),
                    ),
            ) {
                surfaceTest(
                    surface = "public",
                    expected =
                        """
                            package test.pkg
                                   self - ApiVariantSet[public(C)]
                              class test.pkg.Parent
                                     self - ApiVariantSet[public(C)]
                                constructor test.pkg.Parent()
                                       self - ApiVariantSet[public(C)]
                                method test.pkg.Parent.foo()
                                       self - ApiVariantSet[public(C)]
                              class test.pkg.Child
                                     self - ApiVariantSet[public(C)]
                                constructor test.pkg.Child()
                                       self - ApiVariantSet[public(C)]
                                method test.pkg.Child.foo()
                                       self - ApiVariantSet[public(C)]
                                   elidable - ApiVariantSet[public(C)]
                        """,
                )
            }
        }

        /**
         * Compute the Cartesian product of [tests] and [AdditionalOverrides.entries] to create
         * parameterized test instances.
         */
        @JvmStatic
        @Parameterized.Parameters
        fun params(): List<Array<Any>> {
            return AdditionalOverrides.entries.flatMap { addAdditionalOverrides ->
                tests.map { p -> arrayOf(p, addAdditionalOverrides) }
            }
        }

        /**
         * Filter out any test parameter combinations that are not valid for a specific
         * [additionalOverrides] or [CodebaseCreatorConfig].
         * - Tests created via [BaseCommonParameterizedSelectedApiTest.Builder.surfaceTest] have
         *   `testParams.addAdditionalOverrides == null` and run under all [AdditionalOverrides]
         *   values.
         * - Tests created via
         *   [BaseCommonParameterizedSelectedApiTest.Builder.additionalOverridesTest] have
         *   `testParams.addAdditionalOverrides` set to a specific [AdditionalOverrides] value and
         *   only run under the matching setting.
         */
        @JvmStatic
        @ParameterFilter
        fun parameterFilter(
            config: CodebaseCreatorConfig<ModelSuiteRunner>,
            testParams: TestParams,
            additionalOverrides: AdditionalOverrides,
        ) =
            BaseCommonParameterizedSelectedApiTest.parameterFilter(config, testParams) &&
                (testParams.addAdditionalOverrides == null ||
                    testParams.addAdditionalOverrides == additionalOverrides)
    }
}
