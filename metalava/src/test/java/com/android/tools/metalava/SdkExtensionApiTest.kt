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

package com.android.tools.metalava

import com.android.tools.metalava.cli.common.ARG_STUB_PACKAGES
import com.android.tools.metalava.lint.ApiLintIssues
import com.android.tools.metalava.model.ANDROID_FLAGGED_API
import com.android.tools.metalava.model.ANDROID_SDK_EXTENSION_API
import com.android.tools.metalava.model.SDK_EXTENSION_API_FLAG_GUARDED
import com.android.tools.metalava.model.provider.Capability
import com.android.tools.metalava.model.testing.RequiresCapabilities
import com.android.tools.metalava.testing.KnownSourceFiles.flaggedApiSource
import com.android.tools.metalava.testing.KnownSourceFiles.sdkExtensionApiSource
import com.android.tools.metalava.testing.java
import com.android.tools.metalava.testing.kotlin
import com.android.tools.metalava.testing.xml
import org.junit.Test

class SdkExtensionApiTest : DriverTest() {
    private val versionCodesSource =
        java(
            """
                package android.os;

                public class Build {
                    private Build() {}
                    public static class VERSION_CODES {
                        private VERSION_CODES() {}
                        public static final int Q = 29;
                        public static final int R = 30;
                        public static final int S_V2 = 32;
                        public static final int TIRAMISU = 33;
                        public static final int UPSIDE_DOWN_CAKE = 34;
                        public static final int CUR_DEVELOPMENT = 10000;
                    }
                    public static class VERSION_CODES_FULL {
                        private VERSION_CODES_FULL() {}
                        public static final int BAKLAVA_1 = 3600001;
                    }
                }
            """
        )

    private val sdkExtensionsSource =
        java(
            """
                package android.os.ext;

                public class SdkExtensions {
                    private SdkExtensions() {}
                    public static final int AD_SERVICES = 1000000;
                }
            """
        )

    @Test
    fun `Test SdkExtensionApi emitted to signature file with inlined decimal values and stripped from stubs`() {
        check(
            extraArguments = arrayOf(ARG_STUB_PACKAGES, "test.pkg*"),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import android.os.Build;
                            import android.os.ext.SdkExtensions;
                            import $ANDROID_SDK_EXTENSION_API;

                            @SdkExtensionApi(Build.VERSION_CODES.R)
                            public class Foo {
                                @SdkExtensionApi(Build.VERSION_CODES.TIRAMISU)
                                public Foo() {}

                                @SdkExtensionApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
                                public void method() {}

                                @SdkExtensionApi(SdkExtensions.AD_SERVICES)
                                public static final int CONST = 1;
                            }
                        """
                    ),
                    versionCodesSource,
                    sdkExtensionsSource,
                    sdkExtensionApiSource,
                ),
            expectedApiSignature =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      @SdkExtensionApi(30) public class Foo {
                        ctor @SdkExtensionApi(33) public Foo();
                        method @SdkExtensionApi(34) public void method();
                        field @SdkExtensionApi(1000000) public static final int CONST = 1; // 0x1
                      }
                    }
                """,
            expectedStubFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class Foo {
                            public Foo() { throw new RuntimeException("Stub!"); }
                            public void method() { throw new RuntimeException("Stub!"); }
                            public static final int CONST = 1;
                            }
                        """
                    )
                ),
        )
    }

    @RequiresCapabilities(Capability.KOTLIN)
    @Test
    fun `Test SdkExtensionApi emitted to signature file with inlined decimal values from Kotlin source`() {
        check(
            extraArguments = arrayOf(ARG_STUB_PACKAGES, "test.pkg*"),
            sourceFiles =
                arrayOf(
                    kotlin(
                        """
                            package test.pkg

                            import android.os.Build
                            import $ANDROID_SDK_EXTENSION_API

                            @SdkExtensionApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
                            class KotlinFoo {
                                @SdkExtensionApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
                                fun bar() {}
                            }
                        """
                    ),
                    versionCodesSource,
                    sdkExtensionApiSource,
                ),
            expectedApiSignature =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      @SdkExtensionApi(34) public final class KotlinFoo {
                        ctor public KotlinFoo();
                        method @SdkExtensionApi(34) public void bar();
                      }
                    }
                """,
        )
    }

    @Test
    fun `Test nested classes inherit closest enclosing SdkExtensionApi in signature files`() {
        check(
            extraArguments = arrayOf(ARG_STUB_PACKAGES, "test.pkg*"),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import android.os.Build;
                            import $ANDROID_SDK_EXTENSION_API;

                            @SdkExtensionApi(Build.VERSION_CODES.R)
                            public class Outer {
                                public Outer() {}
                                public void outerMethod() {}

                                public static class UnannotatedNested {
                                    public UnannotatedNested() {}
                                    public void nestedMethod() {}

                                    public static class DeeplyNested {
                                        public DeeplyNested() {}
                                    }
                                }

                                @SdkExtensionApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
                                public static class OverriddenNested {
                                    public OverriddenNested() {}

                                    public static class DeepUnderOverridden {
                                        public DeepUnderOverridden() {}
                                    }
                                }
                            }
                        """
                    ),
                    versionCodesSource,
                    sdkExtensionApiSource,
                ),
            expectedApiSignature =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      @SdkExtensionApi(30) public class Outer {
                        ctor public Outer();
                        method public void outerMethod();
                      }
                      @SdkExtensionApi(34) public static class Outer.OverriddenNested {
                        ctor public Outer.OverriddenNested();
                      }
                      @SdkExtensionApi(34) public static class Outer.OverriddenNested.DeepUnderOverridden {
                        ctor public Outer.OverriddenNested.DeepUnderOverridden();
                      }
                      @SdkExtensionApi(30) public static class Outer.UnannotatedNested {
                        ctor public Outer.UnannotatedNested();
                        method public void nestedMethod();
                      }
                      @SdkExtensionApi(30) public static class Outer.UnannotatedNested.DeeplyNested {
                        ctor public Outer.UnannotatedNested.DeeplyNested();
                      }
                    }
                """,
        )
    }

    @Test
    fun `Test unflagged SdkExtensionApi changes on previously released API`() {
        check(
            extraArguments =
                arrayOf(ARG_STUB_PACKAGES, "test.pkg*") +
                    warningIssues(ApiLintIssues.UNFLAGGED_API),
            apiLint =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Foo {
                        ctor public Foo();
                        method public void addedAnnotation();
                        method @SdkExtensionApi(33) public void changedAnnotation();
                        method @SdkExtensionApi(33) public void removedAnnotation();
                      }
                    }
                """,
            expectedIssues =
                """
                    src/test/pkg/Foo.java:10: warning: Changes to modifiers, from 'public' to '@android.annotation.SdkExtensionApi(34) public' must be flagged with @FlaggedApi: method test.pkg.Foo.addedAnnotation() [UnflaggedApi]
                    src/test/pkg/Foo.java:13: warning: Changes to modifiers, from '@android.annotation.SdkExtensionApi(33) public' to '@android.annotation.SdkExtensionApi(34) public' must be flagged with @FlaggedApi: method test.pkg.Foo.changedAnnotation() [UnflaggedApi]
                    src/test/pkg/Foo.java:15: warning: Changes to modifiers, from '@android.annotation.SdkExtensionApi(33) public' to 'public' must be flagged with @FlaggedApi: method test.pkg.Foo.removedAnnotation() [UnflaggedApi]
                """,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import android.os.Build;
                            import $ANDROID_SDK_EXTENSION_API;

                            public class Foo {
                                public Foo() {}

                                @SdkExtensionApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
                                public void addedAnnotation() {}

                                @SdkExtensionApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
                                public void changedAnnotation() {}

                                public void removedAnnotation() {}
                            }
                        """
                    ),
                    versionCodesSource,
                    sdkExtensionApiSource,
                ),
        )
    }

    @Test
    fun `Test FlaggedApi on SdkExtensionApi changes with KEEP, REVERT, and FINALIZE`() {
        val previouslyReleasedApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  @SdkExtensionApi(30) public class ExistingExtensionOuter {
                    ctor public ExistingExtensionOuter();
                  }
                  @SdkExtensionApi(30) public static class ExistingExtensionOuter.UnchangedNested {
                    ctor public ExistingExtensionOuter.UnchangedNested();
                  }
                  public class Foo {
                    ctor public Foo();
                    method public void addedKept();
                    method public void addedFinalized();
                    method public void addedReverted();
                  }
                  public class Outer {
                    ctor public Outer();
                    method public void keptInnerMethod();
                  }
                  public static class Outer.UnannotatedNested {
                    ctor public Outer.UnannotatedNested();
                  }
                }
            """

        check(
            extraArguments =
                arrayOf(ARG_STUB_PACKAGES, "test.pkg*") +
                    warningIssues(ApiLintIssues.UNFLAGGED_API),
            configFiles =
                arrayOf(
                    xml(
                        "config-flags.xml",
                        """
                            <config xmlns="http://www.google.com/tools/metalava/config">
                                <api-flags>
                                    <api-flag package="test.pkg" name="kept_flag" mutability="mutable" status="enabled" is-exported="true"/>
                                    <api-flag package="test.pkg" name="finalized_flag" mutability="immutable" status="enabled" is-exported="true"/>
                                </api-flags>
                            </config>
                        """,
                    ),
                ),
            apiLint = previouslyReleasedApi,
            checkCompatibilityApiReleased = previouslyReleasedApi,
            expectedIssues = "",
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            /** @hide */
                            public class Flags {
                                public static final String FLAG_KEPT_FLAG = "test.pkg.kept_flag";
                                public static final String FLAG_FINALIZED_FLAG = "test.pkg.finalized_flag";
                                public static final String FLAG_REVERTED_FLAG = "test.pkg.reverted_flag";
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.os.Build;
                            import $ANDROID_SDK_EXTENSION_API;

                            @SdkExtensionApi(Build.VERSION_CODES.R)
                            public class ExistingExtensionOuter {
                                public ExistingExtensionOuter() {}

                                public static class UnchangedNested {
                                    public UnchangedNested() {}
                                }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import $ANDROID_FLAGGED_API;
                            import android.os.Build;
                            import $ANDROID_SDK_EXTENSION_API;

                            public class Foo {
                                public Foo() {}

                                @FlaggedApi(Flags.FLAG_KEPT_FLAG)
                                @SdkExtensionApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
                                public void addedKept() {}

                                @FlaggedApi(Flags.FLAG_FINALIZED_FLAG)
                                @SdkExtensionApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
                                public void addedFinalized() {}

                                @FlaggedApi(Flags.FLAG_REVERTED_FLAG)
                                @SdkExtensionApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
                                public void addedReverted() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import $ANDROID_FLAGGED_API;
                            import android.os.Build;
                            import $ANDROID_SDK_EXTENSION_API;

                            @FlaggedApi(Flags.FLAG_REVERTED_FLAG)
                            @SdkExtensionApi(Build.VERSION_CODES.R)
                            public class Outer {
                                public Outer() {}

                                @FlaggedApi(Flags.FLAG_KEPT_FLAG)
                                @SdkExtensionApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
                                public void keptInnerMethod() {}

                                public static class UnannotatedNested {
                                    public UnannotatedNested() {}
                                }
                            }
                        """
                    ),
                    flaggedApiSource,
                    versionCodesSource,
                    sdkExtensionApiSource,
                ),
            expectedApiSignature =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      @SdkExtensionApi(30) public class ExistingExtensionOuter {
                        ctor public ExistingExtensionOuter();
                      }
                      @SdkExtensionApi(30) public static class ExistingExtensionOuter.UnchangedNested {
                        ctor public ExistingExtensionOuter.UnchangedNested();
                      }
                      public class Foo {
                        ctor public Foo();
                        method @SdkExtensionApi(34) public void addedFinalized();
                        method @FlaggedApi("test.pkg.kept_flag") @SdkExtensionApi(34) public void addedKept();
                        method public void addedReverted();
                      }
                      public class Outer {
                        ctor public Outer();
                        method @FlaggedApi("test.pkg.kept_flag") @SdkExtensionApi(34) public void keptInnerMethod();
                      }
                      public static class Outer.UnannotatedNested {
                        ctor public Outer.UnannotatedNested();
                      }
                    }
                """,
        )
    }

    @Test
    fun `Test ApiLint rejects literal and invalid SdkExtensionApi values`() {
        check(
            extraArguments = arrayOf(ARG_STUB_PACKAGES, "test.pkg*"),
            apiLint =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Foo {
                        ctor public Foo();
                        method public void existingWithInvalidFloor();
                      }
                    }
                """,
            expectedIssues =
                """
                    src/test/pkg/Foo.java:9: error: Invalid @SdkExtensionApi value 32: must be a major Android SDK level >= 30 and < 10000 (excluding 32), SdkExtensions.AD_SERVICES, or SdkExtensionApi.FLAG_GUARDED [InvalidSdkExtensionApi]
                    src/test/pkg/Foo.java:12: error: @SdkExtensionApi must reference a symbolic constant from android.os.Build.VERSION_CODES, android.os.ext.SdkExtensions, or android.annotation.SdkExtensionApi, not a literal [InvalidSdkExtensionApi]
                    src/test/pkg/Foo.java:15: error: Invalid @SdkExtensionApi value 29: must be a major Android SDK level >= 30 and < 10000 (excluding 32), SdkExtensions.AD_SERVICES, or SdkExtensionApi.FLAG_GUARDED [InvalidSdkExtensionApi]
                """,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import android.os.Build;
                            import $ANDROID_SDK_EXTENSION_API;

                            public class Foo {
                                public Foo() {}

                                @SdkExtensionApi(Build.VERSION_CODES.S_V2)
                                public void existingWithInvalidFloor() {}

                                @SdkExtensionApi(34)
                                public void literalValue() {}

                                @SdkExtensionApi(Build.VERSION_CODES.Q)
                                public void preRFloor() {}
                            }
                        """
                    ),
                    versionCodesSource,
                    sdkExtensionApiSource,
                ),
        )
    }

    @Test
    fun `Test ApiLint rejects CUR_DEVELOPMENT and VERSION_CODES_FULL SdkExtensionApi values`() {
        check(
            extraArguments = arrayOf(ARG_STUB_PACKAGES, "test.pkg*"),
            apiLint = "",
            expectedIssues =
                """
                    src/test/pkg/Foo.java:9: error: Invalid @SdkExtensionApi value 10000: must be a major Android SDK level >= 30 and < 10000 (excluding 32), SdkExtensions.AD_SERVICES, or SdkExtensionApi.FLAG_GUARDED [InvalidSdkExtensionApi]
                    src/test/pkg/Foo.java:12: error: Invalid @SdkExtensionApi value 3600001: must be a major Android SDK level >= 30 and < 10000 (excluding 32), SdkExtensions.AD_SERVICES, or SdkExtensionApi.FLAG_GUARDED [InvalidSdkExtensionApi]
                """,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import android.os.Build;
                            import $ANDROID_SDK_EXTENSION_API;

                            public class Foo {
                                public Foo() {}

                                @SdkExtensionApi(Build.VERSION_CODES.CUR_DEVELOPMENT)
                                public void curDevelopmentFloor() {}

                                @SdkExtensionApi(Build.VERSION_CODES_FULL.BAKLAVA_1)
                                public void minorVersionFloor() {}
                            }
                        """
                    ),
                    versionCodesSource,
                    sdkExtensionApiSource,
                ),
        )
    }

    @Test
    fun `Test ApiLint rejects enclosing class SdkExtensionApi contradictions`() {
        check(
            extraArguments = arrayOf(ARG_STUB_PACKAGES, "test.pkg*"),
            apiLint = "",
            expectedIssues =
                """
                    src/test/pkg/Foo.java:11: error: @SdkExtensionApi(33) on method test.pkg.Foo.lowerFloorThanClass() cannot be lower than @SdkExtensionApi(34) on enclosing class test.pkg.Foo [InvalidSdkExtensionApi]
                    src/test/pkg/Foo.java:14: error: @SdkExtensionApi(1000000) on method test.pkg.Foo.mixedAdServices() conflicts with @SdkExtensionApi(34) on enclosing class test.pkg.Foo: cannot mix AD_SERVICES and dessert extension floors [InvalidSdkExtensionApi]
                    src/test/pkg/Foo.java:17: error: @SdkExtensionApi(30) on class test.pkg.Foo.LowerNested cannot be lower than @SdkExtensionApi(34) on enclosing class test.pkg.Foo [InvalidSdkExtensionApi]
                """,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import android.os.Build;
                            import android.os.ext.SdkExtensions;
                            import $ANDROID_SDK_EXTENSION_API;

                            @SdkExtensionApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
                            public class Foo {
                                public Foo() {}

                                @SdkExtensionApi(Build.VERSION_CODES.TIRAMISU)
                                public void lowerFloorThanClass() {}

                                @SdkExtensionApi(SdkExtensions.AD_SERVICES)
                                public void mixedAdServices() {}

                                @SdkExtensionApi(Build.VERSION_CODES.R)
                                public static class LowerNested {
                                    public LowerNested() {}
                                }
                            }
                        """
                    ),
                    versionCodesSource,
                    sdkExtensionsSource,
                    sdkExtensionApiSource,
                ),
        )
    }

    @Test
    fun `Test ApiLint allows flagged SdkExtensionApi FLAG_GUARDED`() {
        check(
            extraArguments = arrayOf(ARG_STUB_PACKAGES, "test.pkg*"),
            apiLint = "",
            expectedIssues = "",
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            /** @hide */
                            public class Flags {
                                public static final String FLAG_FEATURE = "test.pkg.feature";
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import $ANDROID_FLAGGED_API;
                            import $ANDROID_SDK_EXTENSION_API;

                            @FlaggedApi(Flags.FLAG_FEATURE)
                            @SdkExtensionApi(SdkExtensionApi.FLAG_GUARDED)
                            public class FlagGuardedClass {
                                public FlagGuardedClass() {}

                                @SdkExtensionApi(SdkExtensionApi.FLAG_GUARDED)
                                public void explicitFlagGuardedMethod() {}

                                public static class InheritedNested {
                                    public InheritedNested() {}
                                }

                                @SdkExtensionApi(SdkExtensionApi.FLAG_GUARDED)
                                public static class ExplicitFlagGuardedNested {
                                    public ExplicitFlagGuardedNested() {}
                                }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import $ANDROID_FLAGGED_API;
                            import $ANDROID_SDK_EXTENSION_API;

                            public class FlaggedMembers {
                                public FlaggedMembers() {}

                                @FlaggedApi(Flags.FLAG_FEATURE)
                                @SdkExtensionApi(SdkExtensionApi.FLAG_GUARDED)
                                public void flaggedMethod() {}

                                @FlaggedApi(Flags.FLAG_FEATURE)
                                @SdkExtensionApi(SdkExtensionApi.FLAG_GUARDED)
                                public static final int FLAGGED_FIELD = 1;
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import $ANDROID_FLAGGED_API;
                            import android.os.Build;
                            import $ANDROID_SDK_EXTENSION_API;

                            @SdkExtensionApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
                            public class ExistingDessertClass {
                                public ExistingDessertClass() {}

                                @FlaggedApi(Flags.FLAG_FEATURE)
                                @SdkExtensionApi(SdkExtensionApi.FLAG_GUARDED)
                                public void newFlagGuardedMethod() {}

                                @FlaggedApi(Flags.FLAG_FEATURE)
                                @SdkExtensionApi(SdkExtensionApi.FLAG_GUARDED)
                                public static class NewFlagGuardedNested {
                                    public NewFlagGuardedNested() {}
                                }
                            }
                        """
                    ),
                    flaggedApiSource,
                    versionCodesSource,
                    sdkExtensionApiSource,
                ),
        )
    }

    @Test
    fun `Test ApiLint rejects unflagged SdkExtensionApi FLAG_GUARDED`() {
        check(
            extraArguments = arrayOf(ARG_STUB_PACKAGES, "test.pkg*"),
            apiLint =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Foo {
                        ctor public Foo();
                        method @SdkExtensionApi(34) public void previouslyReleasedMethod();
                        method @SdkExtensionApi(1000000) public void previouslyReleasedAdServicesMethod();
                        method @SdkExtensionApi($SDK_EXTENSION_API_FLAG_GUARDED) public void previouslyReleasedFlagGuardedMethod();
                        method public void previouslyReleasedUnannotatedMethod();
                      }
                      @SdkExtensionApi(33) public class PreviouslyReleasedExtensionClass {
                        ctor public PreviouslyReleasedExtensionClass();
                        method public void inheritedFloorMethod();
                      }
                    }
                """,
            expectedIssues =
                """
                    src/test/pkg/Foo.java:8: error: @SdkExtensionApi(SdkExtensionApi.FLAG_GUARDED) on method test.pkg.Foo.newUnflaggedMethod() requires @FlaggedApi on the item or an enclosing class [InvalidSdkExtensionApi]
                    src/test/pkg/Foo.java:11: error: @SdkExtensionApi(SdkExtensionApi.FLAG_GUARDED) on method test.pkg.Foo.previouslyReleasedMethod() requires @FlaggedApi on the item or an enclosing class; this API was previously released with @SdkExtensionApi(34), so replace SdkExtensionApi.FLAG_GUARDED with the corresponding android.os.Build.VERSION_CODES constant [InvalidSdkExtensionApi]
                    src/test/pkg/Foo.java:14: error: @SdkExtensionApi(SdkExtensionApi.FLAG_GUARDED) on method test.pkg.Foo.previouslyReleasedAdServicesMethod() requires @FlaggedApi on the item or an enclosing class; this API was previously released with @SdkExtensionApi(1000000), so replace SdkExtensionApi.FLAG_GUARDED with SdkExtensions.AD_SERVICES [InvalidSdkExtensionApi]
                    src/test/pkg/Foo.java:17: error: @SdkExtensionApi(SdkExtensionApi.FLAG_GUARDED) on method test.pkg.Foo.previouslyReleasedFlagGuardedMethod() requires @FlaggedApi on the item or an enclosing class [InvalidSdkExtensionApi]
                    src/test/pkg/Foo.java:20: error: @SdkExtensionApi(SdkExtensionApi.FLAG_GUARDED) on method test.pkg.Foo.previouslyReleasedUnannotatedMethod() requires @FlaggedApi on the item or an enclosing class [InvalidSdkExtensionApi]
                    src/test/pkg/PreviouslyReleasedExtensionClass.java:10: error: @SdkExtensionApi(SdkExtensionApi.FLAG_GUARDED) on method test.pkg.PreviouslyReleasedExtensionClass.inheritedFloorMethod() requires @FlaggedApi on the item or an enclosing class; this API was previously released with @SdkExtensionApi(33), so replace SdkExtensionApi.FLAG_GUARDED with the corresponding android.os.Build.VERSION_CODES constant [InvalidSdkExtensionApi]
                    src/test/pkg/UnflaggedClass.java:5: error: @SdkExtensionApi(SdkExtensionApi.FLAG_GUARDED) on class test.pkg.UnflaggedClass requires @FlaggedApi on the item or an enclosing class [InvalidSdkExtensionApi]
                """,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import $ANDROID_SDK_EXTENSION_API;

                            public class Foo {
                                public Foo() {}

                                @SdkExtensionApi(SdkExtensionApi.FLAG_GUARDED)
                                public void newUnflaggedMethod() {}

                                @SdkExtensionApi(SdkExtensionApi.FLAG_GUARDED)
                                public void previouslyReleasedMethod() {}

                                @SdkExtensionApi(SdkExtensionApi.FLAG_GUARDED)
                                public void previouslyReleasedAdServicesMethod() {}

                                @SdkExtensionApi(SdkExtensionApi.FLAG_GUARDED)
                                public void previouslyReleasedFlagGuardedMethod() {}

                                @SdkExtensionApi(SdkExtensionApi.FLAG_GUARDED)
                                public void previouslyReleasedUnannotatedMethod() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.os.Build;
                            import $ANDROID_SDK_EXTENSION_API;

                            @SdkExtensionApi(Build.VERSION_CODES.TIRAMISU)
                            public class PreviouslyReleasedExtensionClass {
                                public PreviouslyReleasedExtensionClass() {}

                                @SdkExtensionApi(SdkExtensionApi.FLAG_GUARDED)
                                public void inheritedFloorMethod() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import $ANDROID_SDK_EXTENSION_API;

                            @SdkExtensionApi(SdkExtensionApi.FLAG_GUARDED)
                            public class UnflaggedClass {
                                public UnflaggedClass() {}
                            }
                        """
                    ),
                    versionCodesSource,
                    sdkExtensionApiSource,
                ),
        )
    }

    @Test
    fun `Test ApiLint rejects SdkExtensionApi FLAG_GUARDED with only removal FlaggedApi`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            extraArguments = arrayOf(ARG_STUB_PACKAGES, "test.pkg*"),
            configFiles =
                arrayOf(
                    xml(
                        "config-flags.xml",
                        """
                            <config xmlns="http://www.google.com/tools/metalava/config">
                                <api-flags>
                                    <api-flag package="test.pkg" name="kept_removed_flag" mutability="mutable" status="enabled"/>
                                    <api-flag package="test.pkg" name="finalized_flag" mutability="immutable" status="enabled"/>
                                </api-flags>
                            </config>
                        """,
                    ),
                ),
            apiLint =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Base {
                        ctor public Base();
                        method public void activeMethod();
                      }
                      public class Sub extends test.pkg.Base {
                        ctor public Sub();
                        method @SdkExtensionApi(34) public void activeMethod();
                      }
                      public class Foo {
                        ctor public Foo();
                        method @SdkExtensionApi(34) public void removalFlaggedMethod();
                        method @SdkExtensionApi(34) public void finalizedFlagDriftMethod();
                      }
                      public class RemovalFlaggedClass {
                        ctor public RemovalFlaggedClass();
                        method @SdkExtensionApi(34) public void memberInRemovalFlaggedClass();
                      }
                    }
                """,
            expectedIssues =
                """
                    src/test/pkg/Foo.java:11: warning: @FlaggedApi flag test.pkg.kept_removed_flag is not exported (ErrorWhenNew) [UnexportedFlaggedApi]
                    src/test/pkg/Foo.java:12: error: @SdkExtensionApi(SdkExtensionApi.FLAG_GUARDED) on method test.pkg.Foo.removalFlaggedMethod() requires @FlaggedApi on the item or an enclosing class; this API was previously released with @SdkExtensionApi(34), so replace SdkExtensionApi.FLAG_GUARDED with the corresponding android.os.Build.VERSION_CODES constant [InvalidSdkExtensionApi]
                    src/test/pkg/Foo.java:15: warning: @FlaggedApi flag test.pkg.finalized_flag is not exported (ErrorWhenNew) [UnexportedFlaggedApi]
                    src/test/pkg/RemovalFlaggedClass.java:8: warning: @FlaggedApi flag test.pkg.kept_removed_flag is not exported (ErrorWhenNew) [UnexportedFlaggedApi]
                    src/test/pkg/RemovalFlaggedClass.java:12: error: @SdkExtensionApi(SdkExtensionApi.FLAG_GUARDED) on method test.pkg.RemovalFlaggedClass.memberInRemovalFlaggedClass() requires @FlaggedApi on the item or an enclosing class; this API was previously released with @SdkExtensionApi(34), so replace SdkExtensionApi.FLAG_GUARDED with the corresponding android.os.Build.VERSION_CODES constant [InvalidSdkExtensionApi]
                    src/test/pkg/Sub.java:13: error: @SdkExtensionApi(SdkExtensionApi.FLAG_GUARDED) on method test.pkg.Sub.activeMethod() requires @FlaggedApi on the item or an enclosing class; this API was previously released with @SdkExtensionApi(34), so replace SdkExtensionApi.FLAG_GUARDED with the corresponding android.os.Build.VERSION_CODES constant [InvalidSdkExtensionApi]
                    src/test/pkg/Sub.java:14: error: Attempting to remove method test.pkg.Sub.activeMethod() which overrides method test.pkg.Base.activeMethod() which is already part of the API [HidingApiMethodOverride]
                """,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            /** @hide */
                            public class Flags {
                                private Flags() {}
                                public static final String FLAG_KEPT_REMOVED_FLAG = "test.pkg.kept_removed_flag";
                                public static final String FLAG_FINALIZED_FLAG = "test.pkg.finalized_flag";
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public class Base {
                                public Base() {}
                                public void activeMethod() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import $ANDROID_FLAGGED_API;
                            import android.annotation.RemovedFromApi;
                            import $ANDROID_SDK_EXTENSION_API;

                            public class Sub extends Base {
                                public Sub() {}

                                @Override
                                @RemovedFromApi
                                @FlaggedApi(Flags.FLAG_KEPT_REMOVED_FLAG)
                                @SdkExtensionApi(SdkExtensionApi.FLAG_GUARDED)
                                public void activeMethod() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import $ANDROID_FLAGGED_API;
                            import android.annotation.RemovedFromApi;
                            import $ANDROID_SDK_EXTENSION_API;

                            public class Foo {
                                public Foo() {}

                                @RemovedFromApi
                                @FlaggedApi(Flags.FLAG_KEPT_REMOVED_FLAG)
                                @SdkExtensionApi(SdkExtensionApi.FLAG_GUARDED)
                                public void removalFlaggedMethod() {}

                                @FlaggedApi(Flags.FLAG_FINALIZED_FLAG)
                                @SdkExtensionApi(SdkExtensionApi.FLAG_GUARDED)
                                public void finalizedFlagDriftMethod() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import $ANDROID_FLAGGED_API;
                            import android.annotation.RemovedFromApi;
                            import $ANDROID_SDK_EXTENSION_API;

                            @RemovedFromApi
                            @FlaggedApi(Flags.FLAG_KEPT_REMOVED_FLAG)
                            public class RemovalFlaggedClass {
                                public RemovalFlaggedClass() {}

                                @SdkExtensionApi(SdkExtensionApi.FLAG_GUARDED)
                                public void memberInRemovalFlaggedClass() {}
                            }
                        """
                    ),
                    flaggedApiSource,
                    sdkExtensionApiSource,
                ),
        )
    }

    @Test
    fun `Test ApiLint rejects unflagged SdkExtensionApi FLAG_GUARDED on deprecated APIs`() {
        check(
            extraArguments = arrayOf(ARG_STUB_PACKAGES, "test.pkg*"),
            apiLint =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Foo {
                        ctor public Foo();
                        method @Deprecated @SdkExtensionApi(34) public void previouslyReleasedDeprecatedMethod();
                      }
                      @Deprecated public class DeprecatedOuter {
                        ctor @Deprecated public DeprecatedOuter();
                      }
                    }
                """,
            expectedIssues =
                """
                    src/test/pkg/DeprecatedOuter.java:10: error: @SdkExtensionApi(SdkExtensionApi.FLAG_GUARDED) on method test.pkg.DeprecatedOuter.memberInDeprecatedClass() requires @FlaggedApi on the item or an enclosing class [InvalidSdkExtensionApi]
                    src/test/pkg/Foo.java:10: error: @SdkExtensionApi(SdkExtensionApi.FLAG_GUARDED) on method test.pkg.Foo.newDeprecatedMethod() requires @FlaggedApi on the item or an enclosing class [InvalidSdkExtensionApi]
                    src/test/pkg/Foo.java:15: error: @SdkExtensionApi(SdkExtensionApi.FLAG_GUARDED) on method test.pkg.Foo.previouslyReleasedDeprecatedMethod() requires @FlaggedApi on the item or an enclosing class; this API was previously released with @SdkExtensionApi(34), so replace SdkExtensionApi.FLAG_GUARDED with the corresponding android.os.Build.VERSION_CODES constant [InvalidSdkExtensionApi]
                """,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import $ANDROID_SDK_EXTENSION_API;

                            public class Foo {
                                public Foo() {}

                                /** @deprecated */
                                @Deprecated
                                @SdkExtensionApi(SdkExtensionApi.FLAG_GUARDED)
                                public void newDeprecatedMethod() {}

                                /** @deprecated */
                                @Deprecated
                                @SdkExtensionApi(SdkExtensionApi.FLAG_GUARDED)
                                public void previouslyReleasedDeprecatedMethod() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import $ANDROID_SDK_EXTENSION_API;

                            /** @deprecated */
                            @Deprecated
                            public class DeprecatedOuter {
                                public DeprecatedOuter() {}

                                @SdkExtensionApi(SdkExtensionApi.FLAG_GUARDED)
                                public void memberInDeprecatedClass() {}
                            }
                        """
                    ),
                    sdkExtensionApiSource,
                ),
        )
    }

    @Test
    fun `Test ApiLint rejects enclosing class contradictions with SdkExtensionApi FLAG_GUARDED`() {
        check(
            extraArguments = arrayOf(ARG_STUB_PACKAGES, "test.pkg*"),
            apiLint = "",
            expectedIssues =
                """
                    src/test/pkg/AdServicesOuter.java:12: error: @SdkExtensionApi(SdkExtensionApi.FLAG_GUARDED) on method test.pkg.AdServicesOuter.mixedWithAdServices() conflicts with @SdkExtensionApi(1000000) on enclosing class test.pkg.AdServicesOuter: cannot mix AD_SERVICES and dessert extension floors [InvalidSdkExtensionApi]
                    src/test/pkg/FlagGuardedOuter.java:13: error: @SdkExtensionApi(34) on method test.pkg.FlagGuardedOuter.concreteInFlagGuardedClass() cannot be lower than @SdkExtensionApi(SdkExtensionApi.FLAG_GUARDED) on enclosing class test.pkg.FlagGuardedOuter [InvalidSdkExtensionApi]
                    src/test/pkg/FlagGuardedOuter.java:16: error: @SdkExtensionApi(1000000) on method test.pkg.FlagGuardedOuter.adServicesInFlagGuardedClass() conflicts with @SdkExtensionApi(SdkExtensionApi.FLAG_GUARDED) on enclosing class test.pkg.FlagGuardedOuter: cannot mix AD_SERVICES and dessert extension floors [InvalidSdkExtensionApi]
                    src/test/pkg/FlagGuardedOuter.java:19: error: @SdkExtensionApi(34) on class test.pkg.FlagGuardedOuter.ConcreteNestedInFlagGuardedClass cannot be lower than @SdkExtensionApi(SdkExtensionApi.FLAG_GUARDED) on enclosing class test.pkg.FlagGuardedOuter [InvalidSdkExtensionApi]
                """,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            /** @hide */
                            public class Flags {
                                public static final String FLAG_FEATURE = "test.pkg.feature";
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import $ANDROID_FLAGGED_API;
                            import android.os.ext.SdkExtensions;
                            import $ANDROID_SDK_EXTENSION_API;

                            @SdkExtensionApi(SdkExtensions.AD_SERVICES)
                            public class AdServicesOuter {
                                public AdServicesOuter() {}

                                @FlaggedApi(Flags.FLAG_FEATURE)
                                @SdkExtensionApi(SdkExtensionApi.FLAG_GUARDED)
                                public void mixedWithAdServices() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import $ANDROID_FLAGGED_API;
                            import android.os.Build;
                            import android.os.ext.SdkExtensions;
                            import $ANDROID_SDK_EXTENSION_API;

                            @FlaggedApi(Flags.FLAG_FEATURE)
                            @SdkExtensionApi(SdkExtensionApi.FLAG_GUARDED)
                            public class FlagGuardedOuter {
                                public FlagGuardedOuter() {}

                                @SdkExtensionApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
                                public void concreteInFlagGuardedClass() {}

                                @SdkExtensionApi(SdkExtensions.AD_SERVICES)
                                public void adServicesInFlagGuardedClass() {}

                                @SdkExtensionApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
                                public static class ConcreteNestedInFlagGuardedClass {
                                    public ConcreteNestedInFlagGuardedClass() {}
                                }
                            }
                        """
                    ),
                    flaggedApiSource,
                    versionCodesSource,
                    sdkExtensionsSource,
                    sdkExtensionApiSource,
                ),
        )
    }

    @Test
    fun `Test CompatibilityCheck warns on SdkExtensionApi changes`() {
        check(
            extraArguments = arrayOf(ARG_STUB_PACKAGES, "test.pkg*"),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Foo {
                        ctor public Foo();
                        method public void addedAnnotation();
                        method @SdkExtensionApi(33) public void droppedAnnotation();
                        method @SdkExtensionApi(34) public void loweredFloor();
                        method @SdkExtensionApi(33) public void raisedFloor();
                        method @SdkExtensionApi(33) public void switchedToAdServices();
                        method @SdkExtensionApi(33) public void unchangedFloor();
                      }
                      public class PromotedToClass {
                        ctor @SdkExtensionApi(33) public PromotedToClass();
                        method @SdkExtensionApi(33) public void keptViaClass();
                      }
                    }
                """,
            expectedIssues =
                """
                    src/test/pkg/Foo.java:12: warning: Method test.pkg.Foo.droppedAnnotation() has removed @SdkExtensionApi(33) [ChangedSdkExtensionApi]
                    src/test/pkg/Foo.java:14: warning: Method test.pkg.Foo.loweredFloor() has changed @SdkExtensionApi floor from 34 to 33 [ChangedSdkExtensionApi]
                    src/test/pkg/Foo.java:17: warning: Method test.pkg.Foo.raisedFloor() has changed @SdkExtensionApi floor from 33 to 34 [ChangedSdkExtensionApi]
                    src/test/pkg/Foo.java:20: warning: Method test.pkg.Foo.switchedToAdServices() has changed @SdkExtensionApi floor from 33 to 1000000 [ChangedSdkExtensionApi]
                """,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import android.os.Build;
                            import android.os.ext.SdkExtensions;
                            import $ANDROID_SDK_EXTENSION_API;

                            public class Foo {
                                public Foo() {}

                                @SdkExtensionApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
                                public void addedAnnotation() {}
                                public void droppedAnnotation() {}

                                @SdkExtensionApi(Build.VERSION_CODES.TIRAMISU)
                                public void loweredFloor() {}

                                @SdkExtensionApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
                                public void raisedFloor() {}

                                @SdkExtensionApi(SdkExtensions.AD_SERVICES)
                                public void switchedToAdServices() {}

                                @SdkExtensionApi(Build.VERSION_CODES.TIRAMISU)
                                public void unchangedFloor() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.os.Build;
                            import $ANDROID_SDK_EXTENSION_API;

                            @SdkExtensionApi(Build.VERSION_CODES.TIRAMISU)
                            public class PromotedToClass {
                                public PromotedToClass() {}
                                public void keptViaClass() {}
                            }
                        """
                    ),
                    versionCodesSource,
                    sdkExtensionsSource,
                    sdkExtensionApiSource,
                ),
        )
    }

    @Test
    fun `Test CompatibilityCheck warns on class and field SdkExtensionApi changes`() {
        check(
            extraArguments = arrayOf(ARG_STUB_PACKAGES, "test.pkg*"),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Fields {
                        ctor public Fields();
                        field @SdkExtensionApi(33) public static final int droppedField = 1; // 0x1
                        field @SdkExtensionApi(33) public static final int raisedField = 2; // 0x2
                        field @SdkExtensionApi(33) public static final int unchangedField = 3; // 0x3
                      }
                      @SdkExtensionApi(33) public class MemberDropsOverride {
                        ctor public MemberDropsOverride();
                        method @SdkExtensionApi(34) public void droppedOverride();
                      }
                      @SdkExtensionApi(33) public class RaisedClass {
                        ctor public RaisedClass();
                        method public void inheritsClassFloor();
                        field public static final int INHERITS_CLASS_FLOOR = 1; // 0x1
                      }
                      @SdkExtensionApi(33) public static class RaisedClass.Nested {
                        ctor public RaisedClass.Nested();
                      }
                      @SdkExtensionApi(33) public class RemovedClass {
                        ctor public RemovedClass();
                        method public void inheritsClassFloor();
                      }
                    }
                """,
            // Changes to a class floor are only reported on the class, not on the members and
            // nested classes that inherit the floor from it, e.g.
            // `RaisedClass.inheritsClassFloor()`,
            // `RaisedClass.INHERITS_CLASS_FLOOR`, `RaisedClass.Nested` and
            // `RemovedClass.inheritsClassFloor()`. Removing a member's own floor so that it
            // inherits
            // a different floor from its class, e.g. `MemberDropsOverride.droppedOverride()`, is
            // reported on the member. `Fields.unchangedField` is not reported.
            expectedIssues =
                """
                    src/test/pkg/Fields.java:9: warning: Field test.pkg.Fields.droppedField has removed @SdkExtensionApi(33) [ChangedSdkExtensionApi]
                    src/test/pkg/Fields.java:11: warning: Field test.pkg.Fields.raisedField has changed @SdkExtensionApi floor from 33 to 34 [ChangedSdkExtensionApi]
                    src/test/pkg/MemberDropsOverride.java:9: warning: Method test.pkg.MemberDropsOverride.droppedOverride() has changed @SdkExtensionApi floor from 34 to 33 [ChangedSdkExtensionApi]
                    src/test/pkg/RaisedClass.java:6: warning: Class test.pkg.RaisedClass has changed @SdkExtensionApi floor from 33 to 34 [ChangedSdkExtensionApi]
                    src/test/pkg/RemovedClass.java:3: warning: Class test.pkg.RemovedClass has removed @SdkExtensionApi(33) [ChangedSdkExtensionApi]
                """,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import android.os.Build;
                            import $ANDROID_SDK_EXTENSION_API;

                            public class Fields {
                                public Fields() {}

                                public static final int droppedField = 1;

                                @SdkExtensionApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
                                public static final int raisedField = 2;

                                @SdkExtensionApi(Build.VERSION_CODES.TIRAMISU)
                                public static final int unchangedField = 3;
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.os.Build;
                            import $ANDROID_SDK_EXTENSION_API;

                            @SdkExtensionApi(Build.VERSION_CODES.TIRAMISU)
                            public class MemberDropsOverride {
                                public MemberDropsOverride() {}
                                public void droppedOverride() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.os.Build;
                            import $ANDROID_SDK_EXTENSION_API;

                            @SdkExtensionApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
                            public class RaisedClass {
                                public RaisedClass() {}
                                public void inheritsClassFloor() {}
                                public static final int INHERITS_CLASS_FLOOR = 1;

                                public static class Nested {
                                    public Nested() {}
                                }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public class RemovedClass {
                                public RemovedClass() {}
                                public void inheritsClassFloor() {}
                            }
                        """
                    ),
                    versionCodesSource,
                    sdkExtensionApiSource,
                ),
        )
    }

    @Test
    fun `Test CompatibilityCheck warns on SdkExtensionApi changes when members move to a super class`() {
        check(
            extraArguments = arrayOf(ARG_STUB_PACKAGES, "test.pkg*"),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      @SdkExtensionApi(34) public class AnnotatedBase {
                        ctor public AnnotatedBase();
                      }
                      @SdkExtensionApi(33) public class AnnotatedSub extends test.pkg.AnnotatedBase {
                        ctor public AnnotatedSub();
                        method public void movedToAnnotatedBase();
                      }
                      public class UnannotatedBase {
                        ctor public UnannotatedBase();
                      }
                      @SdkExtensionApi(33) public class UnannotatedSub extends test.pkg.UnannotatedBase {
                        ctor public UnannotatedSub();
                        method public void movedToUnannotatedBase();
                      }
                    }
                """,
            // When a member is moved to a super class, ComparisonVisitor compares the old member
            // with a duplicate of the super class member whose containing class is the sub class,
            // so the effective floor of the moved member is still inherited from the sub class and
            // is unchanged.
            expectedIssues = "",
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import android.os.Build;
                            import $ANDROID_SDK_EXTENSION_API;

                            @SdkExtensionApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
                            public class AnnotatedBase {
                                public AnnotatedBase() {}
                                public void movedToAnnotatedBase() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.os.Build;
                            import $ANDROID_SDK_EXTENSION_API;

                            @SdkExtensionApi(Build.VERSION_CODES.TIRAMISU)
                            public class AnnotatedSub extends AnnotatedBase {
                                public AnnotatedSub() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public class UnannotatedBase {
                                public UnannotatedBase() {}
                                public void movedToUnannotatedBase() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.os.Build;
                            import $ANDROID_SDK_EXTENSION_API;

                            @SdkExtensionApi(Build.VERSION_CODES.TIRAMISU)
                            public class UnannotatedSub extends UnannotatedBase {
                                public UnannotatedSub() {}
                            }
                        """
                    ),
                    versionCodesSource,
                    sdkExtensionApiSource,
                ),
        )
    }

    @Test
    fun `Test CompatibilityCheck handles SdkExtensionApi FLAG_GUARDED during drift window`() {
        check(
            extraArguments = arrayOf(ARG_STUB_PACKAGES, "test.pkg*"),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      @SdkExtensionApi(34) public class DriftClass {
                        ctor public DriftClass();
                        method public void inheritedMethod();
                        method @SdkExtensionApi(34) public void explicitFlagGuardedMethod();
                        method @SdkExtensionApi(35) public void droppedOverrideMethod();
                      }
                      @SdkExtensionApi(34) public static class DriftClass.InheritedNested {
                        ctor public DriftClass.InheritedNested();
                      }
                      @SdkExtensionApi(35) public static class DriftClass.SeparatelyFlaggedNested {
                        ctor public DriftClass.SeparatelyFlaggedNested();
                      }
                      public class DriftMembers {
                        ctor public DriftMembers();
                        method @SdkExtensionApi(34) public void flagGuardedMethod();
                        field @SdkExtensionApi(34) public static final int FLAG_GUARDED_FIELD = 1; // 0x1
                        method @SdkExtensionApi(34) public void unflagGuardedMethod();
                        method @SdkExtensionApi(34) public void cleanedUpMethod();
                        method @SdkExtensionApi(34) public void changedConcreteFloorFlaggedMethod();
                        method @SdkExtensionApi(34) public void removedFloorFlaggedMethod();
                        method @SdkExtensionApi(1000000) public void adServicesToFlagGuardedMethod();
                      }
                      @SdkExtensionApi(34) public class UnflaggedDriftClass {
                        ctor public UnflaggedDriftClass();
                        method @SdkExtensionApi(35) public void flaggedDroppedOverrideMethod();
                      }
                    }
                """,
            // TODO(b/507875039): Ignore ChangedSdkExtensionApi warnings for dessert-release items
            //  with a direct flagged @SdkExtensionApi(SdkExtensionApi.FLAG_GUARDED) (or nested
            //  classes with a direct non-removal @FlaggedApi inheriting FLAG_GUARDED from a
            //  flagged enclosing class), while continuing to warn on unflagged FLAG_GUARDED,
            //  dropped overriding member floors, AD_SERVICES transitions, and flagged concrete
            //  floor changes or removals.
            expectedIssues =
                """
                    src/test/pkg/DriftClass.java:7: warning: Class test.pkg.DriftClass has changed @SdkExtensionApi floor from 34 to 1000000000 [ChangedSdkExtensionApi]
                    src/test/pkg/DriftClass.java:11: warning: Method test.pkg.DriftClass.droppedOverrideMethod() has changed @SdkExtensionApi floor from 35 to 1000000000 [ChangedSdkExtensionApi]
                    src/test/pkg/DriftClass.java:13: warning: Method test.pkg.DriftClass.explicitFlagGuardedMethod() has changed @SdkExtensionApi floor from 34 to 1000000000 [ChangedSdkExtensionApi]
                    src/test/pkg/DriftClass.java:21: warning: Class test.pkg.DriftClass.SeparatelyFlaggedNested has changed @SdkExtensionApi floor from 35 to 1000000000 [ChangedSdkExtensionApi]
                    src/test/pkg/DriftMembers.java:11: warning: Method test.pkg.DriftMembers.flagGuardedMethod() has changed @SdkExtensionApi floor from 34 to 1000000000 [ChangedSdkExtensionApi]
                    src/test/pkg/DriftMembers.java:15: warning: Field test.pkg.DriftMembers.FLAG_GUARDED_FIELD has changed @SdkExtensionApi floor from 34 to 1000000000 [ChangedSdkExtensionApi]
                    src/test/pkg/DriftMembers.java:18: warning: Method test.pkg.DriftMembers.unflagGuardedMethod() has changed @SdkExtensionApi floor from 34 to 1000000000 [ChangedSdkExtensionApi]
                    src/test/pkg/DriftMembers.java:25: warning: Method test.pkg.DriftMembers.changedConcreteFloorFlaggedMethod() has changed @SdkExtensionApi floor from 34 to 33 [ChangedSdkExtensionApi]
                    src/test/pkg/DriftMembers.java:29: warning: Method test.pkg.DriftMembers.removedFloorFlaggedMethod() has removed @SdkExtensionApi(34) [ChangedSdkExtensionApi]
                    src/test/pkg/DriftMembers.java:32: warning: Method test.pkg.DriftMembers.adServicesToFlagGuardedMethod() has changed @SdkExtensionApi floor from 1000000 to 1000000000 [ChangedSdkExtensionApi]
                    src/test/pkg/UnflaggedDriftClass.java:6: warning: Class test.pkg.UnflaggedDriftClass has changed @SdkExtensionApi floor from 34 to 1000000000 [ChangedSdkExtensionApi]
                    src/test/pkg/UnflaggedDriftClass.java:11: warning: Method test.pkg.UnflaggedDriftClass.flaggedDroppedOverrideMethod() has changed @SdkExtensionApi floor from 35 to 1000000000 [ChangedSdkExtensionApi]
                """,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            /** @hide */
                            public class Flags {
                                public static final String FLAG_FEATURE = "test.pkg.feature";
                                public static final String FLAG_OTHER = "test.pkg.other";
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import $ANDROID_FLAGGED_API;
                            import $ANDROID_SDK_EXTENSION_API;

                            @FlaggedApi(Flags.FLAG_FEATURE)
                            @SdkExtensionApi(SdkExtensionApi.FLAG_GUARDED)
                            public class DriftClass {
                                public DriftClass() {}
                                public void inheritedMethod() {}
                                public void droppedOverrideMethod() {}

                                @SdkExtensionApi(SdkExtensionApi.FLAG_GUARDED)
                                public void explicitFlagGuardedMethod() {}

                                public static class InheritedNested {
                                    public InheritedNested() {}
                                }

                                @FlaggedApi(Flags.FLAG_OTHER)
                                public static class SeparatelyFlaggedNested {
                                    public SeparatelyFlaggedNested() {}
                                }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import $ANDROID_FLAGGED_API;
                            import android.os.Build;
                            import $ANDROID_SDK_EXTENSION_API;

                            public class DriftMembers {
                                public DriftMembers() {}

                                @FlaggedApi(Flags.FLAG_FEATURE)
                                @SdkExtensionApi(SdkExtensionApi.FLAG_GUARDED)
                                public void flagGuardedMethod() {}

                                @FlaggedApi(Flags.FLAG_FEATURE)
                                @SdkExtensionApi(SdkExtensionApi.FLAG_GUARDED)
                                public static final int FLAG_GUARDED_FIELD = 1;

                                @SdkExtensionApi(SdkExtensionApi.FLAG_GUARDED)
                                public void unflagGuardedMethod() {}

                                @SdkExtensionApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
                                public void cleanedUpMethod() {}

                                @FlaggedApi(Flags.FLAG_FEATURE)
                                @SdkExtensionApi(Build.VERSION_CODES.TIRAMISU)
                                public void changedConcreteFloorFlaggedMethod() {}

                                @FlaggedApi(Flags.FLAG_FEATURE)
                                public void removedFloorFlaggedMethod() {}

                                @FlaggedApi(Flags.FLAG_FEATURE)
                                @SdkExtensionApi(SdkExtensionApi.FLAG_GUARDED)
                                public void adServicesToFlagGuardedMethod() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import $ANDROID_FLAGGED_API;
                            import $ANDROID_SDK_EXTENSION_API;

                            @SdkExtensionApi(SdkExtensionApi.FLAG_GUARDED)
                            public class UnflaggedDriftClass {
                                public UnflaggedDriftClass() {}

                                @FlaggedApi(Flags.FLAG_FEATURE)
                                public void flaggedDroppedOverrideMethod() {}
                            }
                        """
                    ),
                    flaggedApiSource,
                    versionCodesSource,
                    sdkExtensionApiSource,
                ),
        )
    }
}
