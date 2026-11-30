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

import com.android.tools.metalava.model.testing.surfaces.TestableApiSurfaces.DOC_ONLY
import com.android.tools.metalava.model.testing.surfaces.TestableApiSurfaces.HIDE
import com.android.tools.metalava.model.testing.surfaces.TestableApiSurfaces.MODULE_API
import com.android.tools.metalava.model.testing.surfaces.TestableApiSurfaces.MODULE_API_NON_RECURSIVE
import com.android.tools.metalava.model.testing.surfaces.TestableApiSurfaces.REMOVED_FROM_API
import com.android.tools.metalava.model.testing.surfaces.TestableApiSurfaces.STANDALONE_API
import com.android.tools.metalava.model.testing.surfaces.TestableApiSurfaces.SYSTEM_API
import com.android.tools.metalava.model.testing.surfaces.TestableApiSurfaces.publicStandaloneRules
import com.android.tools.metalava.model.testing.surfaces.TestableApiSurfaces.publicSystemModuleRules
import com.android.tools.metalava.testing.java
import org.junit.runners.Parameterized

/**
 * Tests verifying selected API variants across type hierarchies and inheritance relationships.
 *
 * Add tests to this class for:
 * - Classes extending superclasses or implementing interfaces that belong to different API surfaces
 *   (e.g. public class extending a `SystemApi`, `ModuleLibApi`, standalone, or removed class).
 * - Method overrides across different API surfaces, including inheriting or not inheriting API
 *   variants from super methods.
 * - Method overrides involving `@Hide` on superclass or subclass methods, specialized return types,
 *   or interfaces.
 * - Inaccessible or package-private classes implementing public interface methods or extending
 *   public classes.
 *
 * For single-class or nested-class visibility without cross-surface inheritance, see
 * [CommonParameterizedSelectedApiVisibilityTest].
 */
class CommonParameterizedSelectedApiInheritanceTest : BaseCommonParameterizedSelectedApiTest() {

    companion object : BaseCompanion() {
        @JvmStatic
        @Parameterized.Parameters
        fun params() = buildList {
            buildTests(
                name = "public class extending system class",
                surfaceRules = publicSystemModuleRules,
                sources =
                    listOf(
                        java(
                            """
                                package test.pkg;
                                $SYSTEM_API
                                public class SystemClass {
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;
                                public class PublicClass extends SystemClass {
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
                              class test.pkg.SystemClass
                                     self - ApiVariantSet[system(C)]
                                constructor test.pkg.SystemClass()
                                       self - ApiVariantSet[system(C)]
                              class test.pkg.PublicClass
                                     self - ApiVariantSet[public(C)]
                               superClass - ApiVariantSet[system(C)]
                                constructor test.pkg.PublicClass()
                                       self - ApiVariantSet[public(C)]
                        """,
                )
            }

            buildTests(
                name = "public class extending module class",
                surfaceRules = publicSystemModuleRules,
                sources =
                    listOf(
                        java(
                            """
                                package test.pkg;
                                $MODULE_API
                                public class ModuleClass {
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;
                                public class PublicClass extends ModuleClass {
                                }
                            """
                        ),
                    ),
            ) {
                surfaceTest(
                    surface = "module",
                    expected =
                        """
                            package test.pkg
                                   self - ApiVariantSet[public(C),module(C)]
                              class test.pkg.ModuleClass
                                     self - ApiVariantSet[module(C)]
                                constructor test.pkg.ModuleClass()
                                       self - ApiVariantSet[module(C)]
                              class test.pkg.PublicClass
                                     self - ApiVariantSet[public(C)]
                               superClass - ApiVariantSet[module(C)]
                                constructor test.pkg.PublicClass()
                                       self - ApiVariantSet[public(C)]
                        """,
                )
            }

            buildTests(
                name = "public class extending standalone class",
                surfaceRules = publicStandaloneRules,
                sources =
                    listOf(
                        java(
                            """
                                package test.pkg;
                                $STANDALONE_API
                                public class StandaloneClass {
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;
                                public class PublicClass extends StandaloneClass {
                                }
                            """
                        ),
                    ),
            ) {
                surfaceTest(
                    surface = "standalone",
                    expected =
                        """
                            package test.pkg
                                   self - ApiVariantSet[standalone(C)]
                              class test.pkg.StandaloneClass
                                     self - ApiVariantSet[standalone(C)]
                                constructor test.pkg.StandaloneClass()
                                       self - ApiVariantSet[standalone(C)]
                              class test.pkg.PublicClass
                                     self - ApiVariantSet[standalone(C)]
                                constructor test.pkg.PublicClass()
                                       self - ApiVariantSet[standalone(C)]
                        """,
                )
            }

            buildTests(
                name = "removed public class extending removed system class",
                surfaceRules = publicSystemModuleRules,
                sources =
                    listOf(
                        java(
                            """
                                package test.pkg;
                                $SYSTEM_API
                                $REMOVED_FROM_API
                                public class SystemClass {
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;
                                $REMOVED_FROM_API
                                public class PublicClass extends SystemClass {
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
                                   self - ApiVariantSet[public(R),system(R)]
                              class test.pkg.SystemClass
                                     self - ApiVariantSet[system(R)]
                                constructor test.pkg.SystemClass()
                                       self - ApiVariantSet[system(R)]
                              class test.pkg.PublicClass
                                     self - ApiVariantSet[public(R)]
                               superClass - ApiVariantSet[system(R)]
                                constructor test.pkg.PublicClass()
                                       self - ApiVariantSet[public(R)]
                        """,
                )
            }

            buildTests(
                name = "public class extending removed system class",
                surfaceRules = publicSystemModuleRules,
                sources =
                    listOf(
                        java(
                            """
                                package test.pkg;
                                $SYSTEM_API
                                $REMOVED_FROM_API
                                public class SystemClass {
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;
                                public class PublicClass extends SystemClass {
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
                                   self - ApiVariantSet[public(C),system(R)]
                              class test.pkg.SystemClass
                                     self - ApiVariantSet[system(R)]
                                constructor test.pkg.SystemClass()
                                       self - ApiVariantSet[system(R)]
                              class test.pkg.PublicClass
                                     self - ApiVariantSet[public(C)]
                                constructor test.pkg.PublicClass()
                                       self - ApiVariantSet[public(C)]
                        """,
                )
            }

            buildTests(
                name = "removed class overriding method from public interface marked as @Hide",
                surfaceRules = publicSystemModuleRules,
                sources =
                    listOf(
                        java(
                            """
                                package test.pkg;

                                public interface PublicInterface {
                                    void method();
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;

                                $SYSTEM_API
                                $REMOVED_FROM_API
                                public class RemovedClass implements PublicInterface {
                                    $HIDE
                                    @Override
                                    public void method() {}
                                }
                            """
                        ),
                    ),
            ) {
                surfaceTest(
                    surface = "module",
                    expected =
                        """
                            package test.pkg
                                   self - ApiVariantSet[public(C),system(R)]
                              class test.pkg.PublicInterface
                                     self - ApiVariantSet[public(C)]
                                method test.pkg.PublicInterface.method()
                                       self - ApiVariantSet[public(C)]
                              class test.pkg.RemovedClass
                                     self - ApiVariantSet[system(R)]
                                constructor test.pkg.RemovedClass()
                                       self - ApiVariantSet[system(R)]
                                method test.pkg.RemovedClass.method()
                                       self - ApiVariantSet[public(C)]
                        """,
                )
            }

            buildTests(
                name =
                    "public class overriding method from superclass marked as @Hide with specialized return type",
                surfaceRules = publicSystemModuleRules,
                expectedIssues =
                    """
                        MAIN_SRC/src/test/pkg/Middle.java: hidden: Attempting to hide method test.pkg.Middle.method() which overrides method test.pkg.Base.method() which is already part of the API [HidingApiMethodOverride]
                    """,
                sources =
                    listOf(
                        java(
                            """
                                package test.pkg;

                                public abstract class Base<T> {
                                    public abstract T method();
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;

                                public class Middle extends Base<String> {
                                    $HIDE
                                    @Override
                                    public String method() {
                                        return null;
                                    }
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;

                                public class Sub extends Middle {
                                    @Override
                                    public String method() {
                                        return null;
                                    }
                                }
                            """
                        ),
                    ),
            ) {
                surfaceTest(
                    surface = "module",
                    expected =
                        """
                            package test.pkg
                                   self - ApiVariantSet[public(C)]
                              class test.pkg.Base
                                     self - ApiVariantSet[public(C)]
                                constructor test.pkg.Base()
                                       self - ApiVariantSet[public(C)]
                                method test.pkg.Base.method()
                                       self - ApiVariantSet[public(C)]
                              class test.pkg.Middle
                                     self - ApiVariantSet[public(C)]
                                constructor test.pkg.Middle()
                                       self - ApiVariantSet[public(C)]
                                method test.pkg.Middle.method()
                                       self - ApiVariantSet[public(C)]
                              class test.pkg.Sub
                                     self - ApiVariantSet[public(C)]
                                constructor test.pkg.Sub()
                                       self - ApiVariantSet[public(C)]
                                method test.pkg.Sub.method()
                                       self - ApiVariantSet[public(C)]
                                   elidable - ApiVariantSet[public(C),system(C),module(C)]
                        """,
                )
            }

            buildTests(
                name = "system class overriding method from removed public class marked as @Hide",
                surfaceRules = publicSystemModuleRules,
                sources =
                    listOf(
                        java(
                            """
                                package test.pkg;

                                $REMOVED_FROM_API
                                public class RemovedPublicClass {
                                    public void method() {}
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;

                                $SYSTEM_API
                                public class SystemClass extends RemovedPublicClass {
                                    $HIDE
                                    @Override
                                    public void method() {}
                                }
                            """
                        ),
                    ),
            ) {
                // The removed status is not inherited by the overriding method.
                surfaceTest(
                    surface = "module",
                    expected =
                        """
                            package test.pkg
                                   self - ApiVariantSet[public(R),system(C)]
                              class test.pkg.RemovedPublicClass
                                     self - ApiVariantSet[public(R)]
                                constructor test.pkg.RemovedPublicClass()
                                       self - ApiVariantSet[public(R)]
                                method test.pkg.RemovedPublicClass.method()
                                       self - ApiVariantSet[public(R)]
                              class test.pkg.SystemClass
                                     self - ApiVariantSet[system(C)]
                                constructor test.pkg.SystemClass()
                                       self - ApiVariantSet[system(C)]
                                method test.pkg.SystemClass.method()
                                       self - ApiVariantSet[]
                                   elidable - ApiVariantSet[public(R),system(R),module(R)]
                        """,
                )
            }

            buildTests(
                name =
                    "inaccessible class implementing method from public class and public subclass overriding it",
                surfaceRules = publicSystemModuleRules,
                sources =
                    listOf(
                        java(
                            """
                                package test.pkg;

                                public abstract class PublicClass {
                                    public abstract void method();
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;

                                class InaccessibleClass extends PublicClass {
                                    @Override
                                    public void method() {}
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;

                                public class PublicSubClass extends InaccessibleClass {
                                    @Override
                                    public void method() {}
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
                              class test.pkg.PublicClass
                                     self - ApiVariantSet[public(C)]
                                constructor test.pkg.PublicClass()
                                       self - ApiVariantSet[public(C)]
                                method test.pkg.PublicClass.method()
                                       self - ApiVariantSet[public(C)]
                              class test.pkg.InaccessibleClass
                                     self - ApiVariantSet[]
                                constructor test.pkg.InaccessibleClass()
                                       self - ApiVariantSet[]
                                method test.pkg.InaccessibleClass.method()
                                       self - ApiVariantSet[]
                              class test.pkg.PublicSubClass
                                     self - ApiVariantSet[public(C)]
                                constructor test.pkg.PublicSubClass()
                                       self - ApiVariantSet[public(C)]
                                method test.pkg.PublicSubClass.method()
                                       self - ApiVariantSet[public(C)]
                        """,
                )
            }

            buildTests(
                name = "class implementing multiple interfaces from different API surfaces",
                surfaceRules = publicSystemModuleRules,
                sources =
                    listOf(
                        java(
                            """
                                package test.pkg;

                                public interface PublicInterface {
                                    void method();
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;

                                $SYSTEM_API
                                public interface SystemInterface {
                                    void method();
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;

                                $SYSTEM_API
                                public class SystemClass implements PublicInterface, SystemInterface {
                                    @Override
                                    public void method() {}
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
                              class test.pkg.PublicInterface
                                     self - ApiVariantSet[public(C)]
                                method test.pkg.PublicInterface.method()
                                       self - ApiVariantSet[public(C)]
                              class test.pkg.SystemInterface
                                     self - ApiVariantSet[system(C)]
                                method test.pkg.SystemInterface.method()
                                       self - ApiVariantSet[system(C)]
                              class test.pkg.SystemClass
                                     self - ApiVariantSet[system(C)]
                                constructor test.pkg.SystemClass()
                                       self - ApiVariantSet[system(C)]
                                method test.pkg.SystemClass.method()
                                       self - ApiVariantSet[system(C)]
                        """,
                )
            }

            buildTests(
                name = "public class overriding public method marked as @Hide",
                surfaceRules = publicSystemModuleRules,
                expectedIssues =
                    """
                        MAIN_SRC/src/test/pkg/Child.java: hidden: Attempting to hide method test.pkg.Child.method() which overrides method test.pkg.Parent.method() which is already part of the API [HidingApiMethodOverride]
                    """,
                sources =
                    listOf(
                        java(
                            """
                                package test.pkg;

                                public class Parent {
                                    public void method() {}
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;

                                public class Child extends Parent {
                                    $HIDE
                                    @Override
                                    public void method() {}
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
                                method test.pkg.Parent.method()
                                       self - ApiVariantSet[public(C)]
                              class test.pkg.Child
                                     self - ApiVariantSet[public(C)]
                                constructor test.pkg.Child()
                                       self - ApiVariantSet[public(C)]
                                method test.pkg.Child.method()
                                       self - ApiVariantSet[public(C)]
                                   elidable - ApiVariantSet[public(C)]
                        """,
                )
            }

            buildTests(
                name = "final public class overriding protected method marked as @Hide",
                surfaceRules = publicSystemModuleRules,
                sources =
                    listOf(
                        java(
                            """
                                package test.pkg;

                                public class Parent {
                                    protected void method() {}
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;

                                public final class Child extends Parent {
                                    $HIDE
                                    @Override
                                    protected void method() {}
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
                                method test.pkg.Parent.method()
                                       self - ApiVariantSet[public(C)]
                              class test.pkg.Child
                                     self - ApiVariantSet[public(C)]
                                constructor test.pkg.Child()
                                       self - ApiVariantSet[public(C)]
                                method test.pkg.Child.method()
                                       self - ApiVariantSet[public(C)]
                                   elidable - ApiVariantSet[public(C)]
                        """,
                )
            }

            buildTests(
                name =
                    "public class overriding system method from system superclass marked as @Hide",
                surfaceRules = publicSystemModuleRules,
                expectedIssues =
                    """
                        MAIN_SRC/src/test/pkg/Child.java: hidden: Attempting to hide method test.pkg.Child.method() which overrides method test.pkg.Parent.method() which is already part of the API [HidingApiMethodOverride]
                    """,
                sources =
                    listOf(
                        java(
                            """
                                package test.pkg;

                                $SYSTEM_API
                                public class Parent {
                                    public void method() {}
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;

                                public class Child extends Parent {
                                    $HIDE
                                    @Override
                                    public void method() {}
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
                              class test.pkg.Parent
                                     self - ApiVariantSet[system(C)]
                                constructor test.pkg.Parent()
                                       self - ApiVariantSet[system(C)]
                                method test.pkg.Parent.method()
                                       self - ApiVariantSet[system(C)]
                              class test.pkg.Child
                                     self - ApiVariantSet[public(C)]
                               superClass - ApiVariantSet[system(C)]
                                constructor test.pkg.Child()
                                       self - ApiVariantSet[public(C)]
                                method test.pkg.Child.method()
                                       self - ApiVariantSet[system(C)]
                                   elidable - ApiVariantSet[system(C)]
                        """,
                )
            }

            buildTests(
                name = "public class overriding public method marked as @SystemApi",
                surfaceRules = publicSystemModuleRules,
                expectedIssues =
                    """
                        MAIN_SRC/src/test/pkg/Child.java: hidden: Attempting to hide method test.pkg.Child.method() which overrides method test.pkg.Parent.method() which is already part of the API [HidingApiMethodOverride]
                    """,
                sources =
                    listOf(
                        java(
                            """
                                package test.pkg;

                                public class Parent {
                                    public void method() {}
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;

                                public class Child extends Parent {
                                    $SYSTEM_API
                                    @Override
                                    public void method() {}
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
                                method test.pkg.Parent.method()
                                       self - ApiVariantSet[public(C)]
                              class test.pkg.Child
                                     self - ApiVariantSet[public(C)]
                                constructor test.pkg.Child()
                                       self - ApiVariantSet[public(C)]
                                method test.pkg.Child.method()
                                       self - ApiVariantSet[public(C)]
                                   elidable - ApiVariantSet[public(C)]
                        """,
                )
            }

            buildTests(
                name =
                    "system class overriding system method from system superclass marked as @Hide",
                surfaceRules = publicSystemModuleRules,
                expectedIssues =
                    """
                        MAIN_SRC/src/test/pkg/Child.java: hidden: Attempting to hide method test.pkg.Child.method() which overrides method test.pkg.Parent.method() which is already part of the API [HidingApiMethodOverride]
                    """,
                sources =
                    listOf(
                        java(
                            """
                                package test.pkg;

                                $SYSTEM_API
                                public class Parent {
                                    $SYSTEM_API
                                    public void method() {}
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;

                                $SYSTEM_API
                                public class Child extends Parent {
                                    $HIDE
                                    @Override
                                    public void method() {}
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
                                   self - ApiVariantSet[system(C)]
                              class test.pkg.Parent
                                     self - ApiVariantSet[system(C)]
                                constructor test.pkg.Parent()
                                       self - ApiVariantSet[system(C)]
                                method test.pkg.Parent.method()
                                       self - ApiVariantSet[system(C)]
                              class test.pkg.Child
                                     self - ApiVariantSet[system(C)]
                                constructor test.pkg.Child()
                                       self - ApiVariantSet[system(C)]
                                method test.pkg.Child.method()
                                       self - ApiVariantSet[system(C)]
                                   elidable - ApiVariantSet[system(C)]
                        """,
                )
            }

            buildTests(
                name =
                    "non-recursive module class with unannotated methods overriding public methods",
                surfaceRules = publicSystemModuleRules,
                sources =
                    listOf(
                        java(
                            """
                                package test.pkg;

                                public interface PublicInterface {
                                    void interfaceMethod();
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;

                                public abstract class PublicClass {
                                    public abstract void abstractMethod();
                                    public void concreteMethod() {}
                                    public void finalMethod() {}
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;

                                $MODULE_API_NON_RECURSIVE
                                public class ModuleClass extends PublicClass implements PublicInterface {
                                    @Override
                                    public void interfaceMethod() {}

                                    @Override
                                    public void abstractMethod() {}

                                    @Override
                                    public void concreteMethod() {}

                                    @Override
                                    public final void finalMethod() {}
                                }
                            """
                        ),
                    ),
            ) {
                surfaceTest(
                    surface = "module",
                    expected =
                        """
                            package test.pkg
                                   self - ApiVariantSet[public(C),module(C)]
                              class test.pkg.PublicInterface
                                     self - ApiVariantSet[public(C)]
                                method test.pkg.PublicInterface.interfaceMethod()
                                       self - ApiVariantSet[public(C)]
                              class test.pkg.PublicClass
                                     self - ApiVariantSet[public(C)]
                                constructor test.pkg.PublicClass()
                                       self - ApiVariantSet[public(C)]
                                method test.pkg.PublicClass.abstractMethod()
                                       self - ApiVariantSet[public(C)]
                                method test.pkg.PublicClass.concreteMethod()
                                       self - ApiVariantSet[public(C)]
                                method test.pkg.PublicClass.finalMethod()
                                       self - ApiVariantSet[public(C)]
                              class test.pkg.ModuleClass
                                     self - ApiVariantSet[module(C)]
                                constructor test.pkg.ModuleClass()
                                       self - ApiVariantSet[]
                                method test.pkg.ModuleClass.interfaceMethod()
                                       self - ApiVariantSet[module(C)]
                                method test.pkg.ModuleClass.abstractMethod()
                                       self - ApiVariantSet[module(C)]
                                method test.pkg.ModuleClass.concreteMethod()
                                       self - ApiVariantSet[module(C)]
                                   elidable - ApiVariantSet[public(C),system(C),module(C)]
                                method test.pkg.ModuleClass.finalMethod()
                                       self - ApiVariantSet[module(C)]
                        """,
                )
            }

            // Checks how unannotated methods in a class annotated with a non-recursive show
            // annotation (`ModuleClass`) behave when overriding public methods from `PublicClass`
            // indirectly via an intermediate package-private superclass (`PackagePrivateClass`)
            // that also overrides those methods.
            buildTests(
                name =
                    "non-recursive module class with unannotated methods overriding public methods via package-private class",
                surfaceRules = publicSystemModuleRules,
                sources =
                    listOf(
                        java(
                            """
                                package test.pkg;

                                public abstract class PublicClass {
                                    public void concreteMethod() {}
                                    public void reabstractedMethod() {}
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;

                                // Intermediate package-private class that is not part of any API
                                // surface, but overrides the methods from PublicClass.
                                abstract class PackagePrivateClass extends PublicClass {
                                    @Override
                                    public void concreteMethod() {}

                                    @Override
                                    public abstract void reabstractedMethod();
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;

                                // Non-recursive module API class whose unannotated overriding
                                // methods have PackagePrivateClass's methods as their direct
                                // superMethods(), and PublicClass's methods as indirect ancestors.
                                $MODULE_API_NON_RECURSIVE
                                public abstract class ModuleClass extends PackagePrivateClass {
                                    // Identical signature to PublicClass.concreteMethod() so it is
                                    // elidable.
                                    @Override
                                    public void concreteMethod() {}

                                    // Re-abstracts PublicClass.reabstractedMethod() so it is not
                                    // elidable and must be included in the module API surface.
                                    @Override
                                    public abstract void reabstractedMethod();
                                }
                            """
                        ),
                    ),
            ) {
                surfaceTest(
                    surface = "module",
                    expected =
                        """
                            package test.pkg
                                   self - ApiVariantSet[public(C),module(C)]
                              class test.pkg.PublicClass
                                     self - ApiVariantSet[public(C)]
                                constructor test.pkg.PublicClass()
                                       self - ApiVariantSet[public(C)]
                                method test.pkg.PublicClass.concreteMethod()
                                       self - ApiVariantSet[public(C)]
                                method test.pkg.PublicClass.reabstractedMethod()
                                       self - ApiVariantSet[public(C)]
                              class test.pkg.PackagePrivateClass
                                     self - ApiVariantSet[]
                                constructor test.pkg.PackagePrivateClass()
                                       self - ApiVariantSet[]
                                method test.pkg.PackagePrivateClass.concreteMethod()
                                       self - ApiVariantSet[]
                                method test.pkg.PackagePrivateClass.reabstractedMethod()
                                       self - ApiVariantSet[]
                              class test.pkg.ModuleClass
                                     self - ApiVariantSet[module(C)]
                                constructor test.pkg.ModuleClass()
                                       self - ApiVariantSet[]
                                method test.pkg.ModuleClass.concreteMethod()
                                       self - ApiVariantSet[module(C)]
                                   elidable - ApiVariantSet[public(C),system(C),module(C)]
                                method test.pkg.ModuleClass.reabstractedMethod()
                                       self - ApiVariantSet[module(C)]
                        """,
                )
            }

            // Explicitly marking an override of an active public method with @RemovedFromApi is
            // ineffective because callers can still invoke the inherited superclass method.
            buildTests(
                name = "public class overriding public method marked as @RemovedFromApi",
                surfaceRules = publicSystemModuleRules,
                expectedIssues =
                    """
                        MAIN_SRC/src/test/pkg/Child.java: hidden: Attempting to remove method test.pkg.Child.method() which overrides method test.pkg.Parent.method() which is already part of the API [HidingApiMethodOverride]
                    """,
                sources =
                    listOf(
                        java(
                            """
                                package test.pkg;

                                public class Parent {
                                    public void method() {}
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;

                                public class Child extends Parent {
                                    $REMOVED_FROM_API
                                    @Override
                                    public void method() {}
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
                                method test.pkg.Parent.method()
                                       self - ApiVariantSet[public(C)]
                              class test.pkg.Child
                                     self - ApiVariantSet[public(C)]
                                constructor test.pkg.Child()
                                       self - ApiVariantSet[public(C)]
                                method test.pkg.Child.method()
                                       self - ApiVariantSet[public(C)]
                                   elidable - ApiVariantSet[public(C)]
                        """,
                )
            }

            // Removing an entire class that happens to override an API method is valid (only
            // explicitly removing the override itself is an error).
            buildTests(
                name = "removed public class overriding public method",
                surfaceRules = publicSystemModuleRules,
                sources =
                    listOf(
                        java(
                            """
                                package test.pkg;

                                public class Parent {
                                    public void method() {}
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;

                                $REMOVED_FROM_API
                                public class Child extends Parent {
                                    @Override
                                    public void method() {}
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
                                   self - ApiVariantSet[public(CR)]
                              class test.pkg.Parent
                                     self - ApiVariantSet[public(C)]
                                constructor test.pkg.Parent()
                                       self - ApiVariantSet[public(C)]
                                method test.pkg.Parent.method()
                                       self - ApiVariantSet[public(C)]
                              class test.pkg.Child
                                     self - ApiVariantSet[public(R)]
                                constructor test.pkg.Child()
                                       self - ApiVariantSet[public(R)]
                                method test.pkg.Child.method()
                                       self - ApiVariantSet[public(R)]
                                   elidable - ApiVariantSet[public(CR)]
                        """,
                )
            }

            // Explicitly removing an override is valid when the overridden super-method is also
            // being removed.
            buildTests(
                name = "public class overriding removed public method marked as @RemovedFromApi",
                surfaceRules = publicSystemModuleRules,
                sources =
                    listOf(
                        java(
                            """
                                package test.pkg;

                                public class Parent {
                                    $REMOVED_FROM_API
                                    public void method() {}
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;

                                public class Child extends Parent {
                                    $REMOVED_FROM_API
                                    @Override
                                    public void method() {}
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
                                   self - ApiVariantSet[public(CR)]
                              class test.pkg.Parent
                                     self - ApiVariantSet[public(C)]
                                  content - ApiVariantSet[public(R)]
                                constructor test.pkg.Parent()
                                       self - ApiVariantSet[public(C)]
                                method test.pkg.Parent.method()
                                       self - ApiVariantSet[public(R)]
                              class test.pkg.Child
                                     self - ApiVariantSet[public(C)]
                                  content - ApiVariantSet[public(R)]
                                constructor test.pkg.Child()
                                       self - ApiVariantSet[public(C)]
                                method test.pkg.Child.method()
                                       self - ApiVariantSet[public(R)]
                                   elidable - ApiVariantSet[public(R)]
                        """,
                )
            }

            // Removing a public override that widened a @SystemApi super-method to public is valid
            // because the super-method is not part of the public API surface from which the
            // override is being removed.
            buildTests(
                name = "public class overriding system method marked as @RemovedFromApi",
                surfaceRules = publicSystemModuleRules,
                sources =
                    listOf(
                        java(
                            """
                                package test.pkg;

                                public class Parent {
                                    $SYSTEM_API
                                    public void method() {}
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;

                                public class Child extends Parent {
                                    $REMOVED_FROM_API
                                    @Override
                                    public void method() {}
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
                                   self - ApiVariantSet[public(CR),system(C)]
                              class test.pkg.Parent
                                     self - ApiVariantSet[public(C)]
                                  content - ApiVariantSet[system(C)]
                                constructor test.pkg.Parent()
                                       self - ApiVariantSet[public(C)]
                                method test.pkg.Parent.method()
                                       self - ApiVariantSet[system(C)]
                              class test.pkg.Child
                                     self - ApiVariantSet[public(C)]
                                  content - ApiVariantSet[public(R)]
                                constructor test.pkg.Child()
                                       self - ApiVariantSet[public(C)]
                                method test.pkg.Child.method()
                                       self - ApiVariantSet[public(R)]
                                   elidable - ApiVariantSet[system(CR)]
                        """,
                )
            }

            buildTests(
                name = "public class implementing system interface",
                surfaceRules = publicSystemModuleRules,
                sources =
                    listOf(
                        java(
                            """
                                package test.pkg;
                                $SYSTEM_API
                                public interface SystemInterface {
                                }
                            """
                        ),
                        java(
                            """
                                package test.subpkg;
                                import test.pkg.SystemInterface;
                                public class PublicClass implements SystemInterface {
                                }
                            """
                        ),
                    ),
            ) {
                surfaceTest(
                    surface = "system",

                    // TODO(b/588340459): PublicClass should have `superClass -
                    // ApiVariantSet[system(C)]`
                    //  and test.subpkg should include `system(C)`.
                    expected =
                        """
                            package test.pkg
                                   self - ApiVariantSet[system(C)]
                              class test.pkg.SystemInterface
                                     self - ApiVariantSet[system(C)]
                            package test.subpkg
                                   self - ApiVariantSet[public(C)]
                              class test.subpkg.PublicClass
                                     self - ApiVariantSet[public(C)]
                                constructor test.subpkg.PublicClass()
                                       self - ApiVariantSet[public(C)]
                        """,
                )
            }

            buildTests(
                name = "public interface extending system interface",
                surfaceRules = publicSystemModuleRules,
                sources =
                    listOf(
                        java(
                            """
                                package test.pkg;
                                $SYSTEM_API
                                public interface SystemInterface {
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;
                                public interface PublicInterface extends SystemInterface {
                                }
                            """
                        ),
                    ),
            ) {
                surfaceTest(
                    surface = "system",

                    // TODO(b/588340459): PublicInterface should have `superClass -
                    // ApiVariantSet[system(C)]`.
                    expected =
                        """
                            package test.pkg
                                   self - ApiVariantSet[public(C),system(C)]
                              class test.pkg.SystemInterface
                                     self - ApiVariantSet[system(C)]
                              class test.pkg.PublicInterface
                                     self - ApiVariantSet[public(C)]
                        """,
                )
            }

            buildTests(
                name = "public class extending hidden class extending system class",
                surfaceRules = publicSystemModuleRules,
                sources =
                    listOf(
                        java(
                            """
                                package test.pkg;
                                $SYSTEM_API
                                public class SystemClass {
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;
                                $HIDE
                                public class HiddenMiddle extends SystemClass {
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;
                                public class PublicClass extends HiddenMiddle {
                                }
                            """
                        ),
                    ),
            ) {
                surfaceTest(
                    surface = "system",

                    // TODO(b/588340459): PublicClass should have `superClass -
                    // ApiVariantSet[system(C)]`.
                    expected =
                        """
                            package test.pkg
                                   self - ApiVariantSet[public(C),system(C)]
                              class test.pkg.SystemClass
                                     self - ApiVariantSet[system(C)]
                                constructor test.pkg.SystemClass()
                                       self - ApiVariantSet[system(C)]
                              class test.pkg.HiddenMiddle
                                     self - ApiVariantSet[]
                                constructor test.pkg.HiddenMiddle()
                                       self - ApiVariantSet[]
                              class test.pkg.PublicClass
                                     self - ApiVariantSet[public(C)]
                                constructor test.pkg.PublicClass()
                                       self - ApiVariantSet[public(C)]
                        """,
                )
            }

            buildTests(
                name = "public class implementing hidden interface extending system interface",
                surfaceRules = publicSystemModuleRules,
                sources =
                    listOf(
                        java(
                            """
                                package test.pkg;
                                $SYSTEM_API
                                public interface SystemInterface {
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;
                                $HIDE
                                public interface HiddenInterface extends SystemInterface {
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;
                                public class PublicClass implements HiddenInterface {
                                }
                            """
                        ),
                    ),
            ) {
                surfaceTest(
                    surface = "system",

                    // TODO(b/588340459): PublicClass should have `superClass -
                    // ApiVariantSet[system(C)]`.
                    expected =
                        """
                            package test.pkg
                                   self - ApiVariantSet[public(C),system(C)]
                              class test.pkg.SystemInterface
                                     self - ApiVariantSet[system(C)]
                              class test.pkg.HiddenInterface
                                     self - ApiVariantSet[]
                              class test.pkg.PublicClass
                                     self - ApiVariantSet[public(C)]
                                constructor test.pkg.PublicClass()
                                       self - ApiVariantSet[public(C)]
                        """,
                )
            }

            buildTests(
                name = "public class extending hidden class implementing system interface",
                surfaceRules = publicSystemModuleRules,
                sources =
                    listOf(
                        java(
                            """
                                package test.pkg;
                                $SYSTEM_API
                                public interface SystemInterface {
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;
                                $HIDE
                                public class HiddenMiddle implements SystemInterface {
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;
                                public class PublicClass extends HiddenMiddle {
                                }
                            """
                        ),
                    ),
            ) {
                surfaceTest(
                    surface = "system",

                    // TODO(b/588340459): PublicClass should have `superClass -
                    // ApiVariantSet[system(C)]`.
                    expected =
                        """
                            package test.pkg
                                   self - ApiVariantSet[public(C),system(C)]
                              class test.pkg.SystemInterface
                                     self - ApiVariantSet[system(C)]
                              class test.pkg.HiddenMiddle
                                     self - ApiVariantSet[]
                                constructor test.pkg.HiddenMiddle()
                                       self - ApiVariantSet[]
                              class test.pkg.PublicClass
                                     self - ApiVariantSet[public(C)]
                                constructor test.pkg.PublicClass()
                                       self - ApiVariantSet[public(C)]
                        """,
                )
            }

            buildTests(
                name = "public class extending module class extending system class",
                surfaceRules = publicSystemModuleRules,
                sources =
                    listOf(
                        java(
                            """
                                package test.pkg;
                                $SYSTEM_API
                                public class SystemClass {
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;
                                $MODULE_API
                                public class ModuleMiddle extends SystemClass {
                                }
                            """
                        ),
                        java(
                            """
                                package test.subpkg;
                                import test.pkg.ModuleMiddle;
                                public class PublicClass extends ModuleMiddle {
                                }
                            """
                        ),
                    ),
            ) {
                surfaceTest(
                    surface = "module",

                    // TODO(b/588340459): PublicClass should have `superClass -
                    // ApiVariantSet[system(C),module(C)]` and test.subpkg should include
                    // `system(C),module(C)`.
                    expected =
                        """
                            package test.pkg
                                   self - ApiVariantSet[system(C),module(C)]
                              class test.pkg.SystemClass
                                     self - ApiVariantSet[system(C)]
                                constructor test.pkg.SystemClass()
                                       self - ApiVariantSet[system(C)]
                              class test.pkg.ModuleMiddle
                                     self - ApiVariantSet[module(C)]
                                constructor test.pkg.ModuleMiddle()
                                       self - ApiVariantSet[module(C)]
                            package test.subpkg
                                   self - ApiVariantSet[public(C)]
                              class test.subpkg.PublicClass
                                     self - ApiVariantSet[public(C)]
                               superClass - ApiVariantSet[module(C)]
                                constructor test.subpkg.PublicClass()
                                       self - ApiVariantSet[public(C)]
                        """,
                )
            }

            buildTests(
                name = "public class implementing module interface extending system interface",
                surfaceRules = publicSystemModuleRules,
                sources =
                    listOf(
                        java(
                            """
                                package test.pkg;
                                $SYSTEM_API
                                public interface SystemInterface {
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;
                                $MODULE_API
                                public interface ModuleInterface extends SystemInterface {
                                }
                            """
                        ),
                        java(
                            """
                                package test.subpkg;
                                import test.pkg.ModuleInterface;
                                public class PublicClass implements ModuleInterface {
                                }
                            """
                        ),
                    ),
            ) {
                surfaceTest(
                    surface = "module",

                    // TODO(b/588340459): PublicClass should have `superClass -
                    // ApiVariantSet[system(C),module(C)]` and test.subpkg should include
                    // `system(C),module(C)`.
                    expected =
                        """
                            package test.pkg
                                   self - ApiVariantSet[system(C),module(C)]
                              class test.pkg.SystemInterface
                                     self - ApiVariantSet[system(C)]
                              class test.pkg.ModuleInterface
                                     self - ApiVariantSet[module(C)]
                            package test.subpkg
                                   self - ApiVariantSet[public(C)]
                              class test.subpkg.PublicClass
                                     self - ApiVariantSet[public(C)]
                                constructor test.subpkg.PublicClass()
                                       self - ApiVariantSet[public(C)]
                        """,
                )
            }

            buildTests(
                name = "public class extending removed public class extending system class",
                surfaceRules = publicSystemModuleRules,
                sources =
                    listOf(
                        java(
                            """
                                package test.pkg;
                                $SYSTEM_API
                                public class SystemBase {
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;
                                $REMOVED_FROM_API
                                public class RemovedMiddle extends SystemBase {
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;
                                public class PublicClass extends RemovedMiddle {
                                }
                            """
                        ),
                    ),
            ) {
                surfaceTest(
                    surface = "system",

                    // TODO(b/588340459): RemovedMiddle is only in public(R), so CORE flattening
                    // skips it and PublicClass should have `superClass - ApiVariantSet[system(C)]`.
                    expected =
                        """
                            package test.pkg
                                   self - ApiVariantSet[public(CR),system(C)]
                              class test.pkg.SystemBase
                                     self - ApiVariantSet[system(C)]
                                constructor test.pkg.SystemBase()
                                       self - ApiVariantSet[system(C)]
                              class test.pkg.RemovedMiddle
                                     self - ApiVariantSet[public(R)]
                                constructor test.pkg.RemovedMiddle()
                                       self - ApiVariantSet[public(R)]
                              class test.pkg.PublicClass
                                     self - ApiVariantSet[public(C)]
                                constructor test.pkg.PublicClass()
                                       self - ApiVariantSet[public(C)]
                        """,
                )
            }

            buildTests(
                name = "public class extending removed system class extending system class",
                surfaceRules = publicSystemModuleRules,
                sources =
                    listOf(
                        java(
                            """
                                package test.pkg;
                                $SYSTEM_API
                                public class SystemBase {
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;
                                $SYSTEM_API
                                $REMOVED_FROM_API
                                public class RemovedSystemMiddle extends SystemBase {
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;
                                public class PublicClass extends RemovedSystemMiddle {
                                }
                            """
                        ),
                    ),
            ) {
                surfaceTest(
                    surface = "system",

                    // TODO(b/588340459): RemovedSystemMiddle is only in system(R), so CORE
                    // flattening skips it and PublicClass should have `superClass -
                    // ApiVariantSet[system(C)]`.
                    expected =
                        """
                            package test.pkg
                                   self - ApiVariantSet[public(C),system(CR)]
                              class test.pkg.SystemBase
                                     self - ApiVariantSet[system(C)]
                                constructor test.pkg.SystemBase()
                                       self - ApiVariantSet[system(C)]
                              class test.pkg.RemovedSystemMiddle
                                     self - ApiVariantSet[system(R)]
                                constructor test.pkg.RemovedSystemMiddle()
                                       self - ApiVariantSet[system(R)]
                              class test.pkg.PublicClass
                                     self - ApiVariantSet[public(C)]
                                constructor test.pkg.PublicClass()
                                       self - ApiVariantSet[public(C)]
                        """,
                )
            }

            buildTests(
                name = "public class extending doc-only public class extending system class",
                surfaceRules = publicSystemModuleRules,
                sources =
                    listOf(
                        java(
                            """
                                package test.pkg;
                                $SYSTEM_API
                                public class SystemBase {
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;
                                $DOC_ONLY
                                public class DocOnlyMiddle extends SystemBase {
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;
                                public class PublicClass extends DocOnlyMiddle {
                                }
                            """
                        ),
                    ),
            ) {
                surfaceTest(
                    surface = "system",

                    // TODO(b/588340459): DocOnlyMiddle is only in public(D), so CORE flattening
                    // skips it and PublicClass should have `superClass - ApiVariantSet[system(C)]`.
                    expected =
                        """
                            package test.pkg
                                   self - ApiVariantSet[public(CD),system(C)]
                              class test.pkg.SystemBase
                                     self - ApiVariantSet[system(C)]
                                constructor test.pkg.SystemBase()
                                       self - ApiVariantSet[system(C)]
                              class test.pkg.DocOnlyMiddle
                                     self - ApiVariantSet[public(D)]
                                constructor test.pkg.DocOnlyMiddle()
                                       self - ApiVariantSet[public(D)]
                              class test.pkg.PublicClass
                                     self - ApiVariantSet[public(C)]
                                constructor test.pkg.PublicClass()
                                       self - ApiVariantSet[public(C)]
                        """,
                )
            }

            buildTests(
                name = "public class extending system class extending module class",
                surfaceRules = publicSystemModuleRules,
                sources =
                    listOf(
                        java(
                            """
                                package test.pkg;
                                $MODULE_API
                                public class ModuleBase {
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;
                                $SYSTEM_API
                                public class SystemMiddle extends ModuleBase {
                                }
                            """
                        ),
                        java(
                            """
                                package test.subpkg;
                                import test.pkg.SystemMiddle;
                                public class PublicClass extends SystemMiddle {
                                }
                            """
                        ),
                    ),
            ) {
                surfaceTest(
                    surface = "module",

                    // TODO(b/588340459): test.subpkg should include `system(C)` while PublicClass
                    // keeps only `superClass - ApiVariantSet[system(C)]` (not `module(C)`).
                    expected =
                        """
                            package test.pkg
                                   self - ApiVariantSet[system(C),module(C)]
                              class test.pkg.ModuleBase
                                     self - ApiVariantSet[module(C)]
                                constructor test.pkg.ModuleBase()
                                       self - ApiVariantSet[module(C)]
                              class test.pkg.SystemMiddle
                                     self - ApiVariantSet[system(C)]
                               superClass - ApiVariantSet[module(C)]
                                constructor test.pkg.SystemMiddle()
                                       self - ApiVariantSet[system(C)]
                            package test.subpkg
                                   self - ApiVariantSet[public(C)]
                              class test.subpkg.PublicClass
                                     self - ApiVariantSet[public(C)]
                               superClass - ApiVariantSet[system(C)]
                                constructor test.subpkg.PublicClass()
                                       self - ApiVariantSet[public(C)]
                        """,
                )
            }

            buildTests(
                name = "public class extending module class implementing system interface",
                surfaceRules = publicSystemModuleRules,
                sources =
                    listOf(
                        java(
                            """
                                package test.pkg;
                                $SYSTEM_API
                                public interface SystemInterface {
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;
                                $MODULE_API
                                public class ModuleMiddle implements SystemInterface {
                                }
                            """
                        ),
                        java(
                            """
                                package test.subpkg;
                                import test.pkg.ModuleMiddle;
                                public class PublicClass extends ModuleMiddle {
                                }
                            """
                        ),
                    ),
            ) {
                surfaceTest(
                    surface = "module",

                    // TODO(b/588340459): PublicClass should have `superClass -
                    // ApiVariantSet[system(C),module(C)]` and test.subpkg should include
                    // `system(C),module(C)`.
                    expected =
                        """
                            package test.pkg
                                   self - ApiVariantSet[system(C),module(C)]
                              class test.pkg.SystemInterface
                                     self - ApiVariantSet[system(C)]
                              class test.pkg.ModuleMiddle
                                     self - ApiVariantSet[module(C)]
                                constructor test.pkg.ModuleMiddle()
                                       self - ApiVariantSet[module(C)]
                            package test.subpkg
                                   self - ApiVariantSet[public(C)]
                              class test.subpkg.PublicClass
                                     self - ApiVariantSet[public(C)]
                               superClass - ApiVariantSet[module(C)]
                                constructor test.subpkg.PublicClass()
                                       self - ApiVariantSet[public(C)]
                        """,
                )
            }

            buildTests(
                name = "public class implementing diamond interface with wider ceiling path",
                surfaceRules = publicSystemModuleRules,
                sources =
                    listOf(
                        java(
                            """
                                package test.pkg;
                                $MODULE_API
                                public interface ModuleInterface {
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;
                                $HIDE
                                public interface SharedHidden extends ModuleInterface {
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;
                                $SYSTEM_API
                                public interface SystemInterface extends SharedHidden {
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;
                                $HIDE
                                public interface DirectHidden extends SharedHidden {
                                }
                            """
                        ),
                        java(
                            """
                                package test.subpkg;
                                import test.pkg.DirectHidden;
                                import test.pkg.SystemInterface;
                                public class PublicClass implements SystemInterface, DirectHidden {
                                }
                            """
                        ),
                    ),
            ) {
                surfaceTest(
                    surface = "module",

                    // TODO(b/588340459): PublicClass should have `superClass -
                    // ApiVariantSet[system(C),module(C)]` and test.subpkg should include
                    // `system(C),module(C)` (via DirectHidden -> SharedHidden -> ModuleInterface).
                    expected =
                        """
                            package test.pkg
                                   self - ApiVariantSet[system(C),module(C)]
                              class test.pkg.ModuleInterface
                                     self - ApiVariantSet[module(C)]
                              class test.pkg.SharedHidden
                                     self - ApiVariantSet[]
                              class test.pkg.SystemInterface
                                     self - ApiVariantSet[system(C)]
                              class test.pkg.DirectHidden
                                     self - ApiVariantSet[]
                            package test.subpkg
                                   self - ApiVariantSet[public(C)]
                              class test.subpkg.PublicClass
                                     self - ApiVariantSet[public(C)]
                                constructor test.subpkg.PublicClass()
                                       self - ApiVariantSet[public(C)]
                        """,
                )
            }

            buildTests(
                name = "removed public class extending and implementing core system supertypes",
                surfaceRules = publicSystemModuleRules,
                sources =
                    listOf(
                        java(
                            """
                                package test.pkg;
                                $SYSTEM_API
                                public class SystemBase {
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;
                                $SYSTEM_API
                                public interface SystemInterface {
                                }
                            """
                        ),
                        java(
                            """
                                package test.subpkg;
                                import test.pkg.SystemBase;
                                $REMOVED_FROM_API
                                public class RemovedPublicSub extends SystemBase {
                                }
                            """
                        ),
                        java(
                            """
                                package test.subpkg;
                                import test.pkg.SystemInterface;
                                $REMOVED_FROM_API
                                public class RemovedPublicImpl implements SystemInterface {
                                }
                            """
                        ),
                    ),
            ) {
                surfaceTest(
                    surface = "system",

                    // TODO(b/588340459): RemovedPublicSub and RemovedPublicImpl should have
                    // `superClass - ApiVariantSet[system(R)]` and test.subpkg should include
                    // `system(R)` because CORE system supertypes are visible to REMOVED classes.
                    expected =
                        """
                            package test.pkg
                                   self - ApiVariantSet[system(C)]
                              class test.pkg.SystemBase
                                     self - ApiVariantSet[system(C)]
                                constructor test.pkg.SystemBase()
                                       self - ApiVariantSet[system(C)]
                              class test.pkg.SystemInterface
                                     self - ApiVariantSet[system(C)]
                            package test.subpkg
                                   self - ApiVariantSet[public(R)]
                              class test.subpkg.RemovedPublicSub
                                     self - ApiVariantSet[public(R)]
                                constructor test.subpkg.RemovedPublicSub()
                                       self - ApiVariantSet[public(R)]
                              class test.subpkg.RemovedPublicImpl
                                     self - ApiVariantSet[public(R)]
                                constructor test.subpkg.RemovedPublicImpl()
                                       self - ApiVariantSet[public(R)]
                        """,
                )
            }

            buildTests(
                name = "doc-only public class extending core and doc-only system supertypes",
                surfaceRules = publicSystemModuleRules,
                sources =
                    listOf(
                        java(
                            """
                                package test.pkg;
                                $SYSTEM_API
                                public class SystemCoreBase {
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;
                                $SYSTEM_API
                                $DOC_ONLY
                                public class SystemDocOnlyBase {
                                }
                            """
                        ),
                        java(
                            """
                                package test.subpkg;
                                import test.pkg.SystemCoreBase;
                                $DOC_ONLY
                                public class DocOnlyFromCore extends SystemCoreBase {
                                }
                            """
                        ),
                        java(
                            """
                                package test.subpkg;
                                import test.pkg.SystemDocOnlyBase;
                                $DOC_ONLY
                                public class DocOnlyFromDocOnly extends SystemDocOnlyBase {
                                }
                            """
                        ),
                    ),
            ) {
                surfaceTest(
                    surface = "system",

                    // TODO(b/588340459): DocOnlyFromCore should have `superClass -
                    // ApiVariantSet[system(D)]` and test.subpkg should include `system(D)` because
                    // CORE system supertypes are visible to DOC_ONLY classes.
                    expected =
                        """
                            package test.pkg
                                   self - ApiVariantSet[system(CD)]
                              class test.pkg.SystemCoreBase
                                     self - ApiVariantSet[system(C)]
                                constructor test.pkg.SystemCoreBase()
                                       self - ApiVariantSet[system(C)]
                              class test.pkg.SystemDocOnlyBase
                                     self - ApiVariantSet[system(D)]
                                constructor test.pkg.SystemDocOnlyBase()
                                       self - ApiVariantSet[system(D)]
                            package test.subpkg
                                   self - ApiVariantSet[public(D)]
                              class test.subpkg.DocOnlyFromCore
                                     self - ApiVariantSet[public(D)]
                                constructor test.subpkg.DocOnlyFromCore()
                                       self - ApiVariantSet[public(D)]
                              class test.subpkg.DocOnlyFromDocOnly
                                     self - ApiVariantSet[public(D)]
                               superClass - ApiVariantSet[system(D)]
                                constructor test.subpkg.DocOnlyFromDocOnly()
                                       self - ApiVariantSet[public(D)]
                        """,
                )
            }

            buildTests(
                name = "public class stops traversal at visible public intermediate supertypes",
                surfaceRules = publicSystemModuleRules,
                sources =
                    listOf(
                        java(
                            """
                                package test.pkg;
                                $SYSTEM_API
                                public class SystemBase {
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;
                                $SYSTEM_API
                                public interface SystemInterface {
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;
                                public class PublicMiddle extends SystemBase {
                                }
                            """
                        ),
                        java(
                            """
                                package test.pkg;
                                public interface PublicInterface extends SystemInterface {
                                }
                            """
                        ),
                        java(
                            """
                                package test.subpkg;
                                import test.pkg.PublicInterface;
                                import test.pkg.PublicMiddle;
                                public class PublicSub extends PublicMiddle implements PublicInterface {
                                }
                            """
                        ),
                    ),
            ) {
                surfaceTest(
                    surface = "system",

                    // TODO(b/588340459): PublicInterface should have `superClass -
                    // ApiVariantSet[system(C)]`, while PublicSub stops at visible PublicMiddle and
                    // PublicInterface and must NOT receive `superClass - ApiVariantSet[system(C)]`.
                    expected =
                        """
                            package test.pkg
                                   self - ApiVariantSet[public(C),system(C)]
                              class test.pkg.SystemBase
                                     self - ApiVariantSet[system(C)]
                                constructor test.pkg.SystemBase()
                                       self - ApiVariantSet[system(C)]
                              class test.pkg.SystemInterface
                                     self - ApiVariantSet[system(C)]
                              class test.pkg.PublicMiddle
                                     self - ApiVariantSet[public(C)]
                               superClass - ApiVariantSet[system(C)]
                                constructor test.pkg.PublicMiddle()
                                       self - ApiVariantSet[public(C)]
                              class test.pkg.PublicInterface
                                     self - ApiVariantSet[public(C)]
                            package test.subpkg
                                   self - ApiVariantSet[public(C)]
                              class test.subpkg.PublicSub
                                     self - ApiVariantSet[public(C)]
                                constructor test.subpkg.PublicSub()
                                       self - ApiVariantSet[public(C)]
                        """,
                )
            }
        }
    }
}
