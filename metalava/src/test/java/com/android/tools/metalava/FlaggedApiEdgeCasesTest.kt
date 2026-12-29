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

package com.android.tools.metalava

import com.android.tools.metalava.api.ApiAnalysisIssues
import com.android.tools.metalava.cli.common.ARG_STUB_PACKAGES
import com.android.tools.metalava.compatibility.CompatibilityIssues
import com.android.tools.metalava.model.ANDROID_FLAGGED_API
import com.android.tools.metalava.model.ANDROID_REQUIRES_FLAG
import com.android.tools.metalava.model.ANDROID_SYSTEM_API
import com.android.tools.metalava.model.provider.Capability
import com.android.tools.metalava.model.testing.RequiresCapabilities
import com.android.tools.metalava.model.text.FileFormat
import com.android.tools.metalava.testing.KnownSourceFiles.flaggedApiSource
import com.android.tools.metalava.testing.KnownSourceFiles.requiresFlagSource
import com.android.tools.metalava.testing.java
import com.android.tools.metalava.testing.kotlin
import com.android.tools.metalava.testing.xml
import org.junit.Test

/**
 * Edge case tests of [ANDROID_FLAGGED_API] that cannot be tested in [ParameterizedFlaggedApiTest].
 */
class FlaggedApiEdgeCasesTest : DriverTest() {
    @Test
    fun `Test FlaggedApi annotation is replaced by RequiresFlag annotation in stubs`() {
        check(
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            public class Test {
                                @$ANDROID_FLAGGED_API("flag.name")
                                public void method();
                            }
                        """
                    ),
                    flaggedApiSource
                ),
            expectedStubFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class Test {
                            public Test() { throw new RuntimeException("Stub!"); }
                            @$ANDROID_REQUIRES_FLAG("flag.name")
                            public void method() { throw new RuntimeException("Stub!"); }
                            }
                        """
                    )
                ),
        )
    }

    @Test
    fun `Test combining FlaggedApi and RequiresFlag annotations results in a multipleFlagging error`() {
        check(
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            public class Test {
                                @$ANDROID_FLAGGED_API("flag.name")
                                @$ANDROID_REQUIRES_FLAG("another.flag")
                                public void method();
                            }
                        """
                    ),
                    requiresFlagSource,
                    flaggedApiSource
                ),
            expectedStubFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class Test {
                            public Test() { throw new RuntimeException("Stub!"); }
                            @$ANDROID_REQUIRES_FLAG("flag.name")
                            public void method() { throw new RuntimeException("Stub!"); }
                            }
                        """
                    )
                ),
            checkCompilation = true,
            expectedIssues =
                """
                    src/test/pkg/Test.java:6: error: @RequiresFlag can not be placed on APIs that are already flagged. [MultipleFlagging]
                """,
        )
    }

    @Test
    fun `Test override flagged method from source path no previously released API`() {
        check(
            // Revert all FlaggedApi annotations.
            configFiles = arrayOf(KnownConfigFiles.configEmptyApiFlags),
            extraArguments =
                arrayOf(
                    // Ignore any classes other than test.pkg.
                    ARG_STUB_PACKAGES,
                    "test.pkg*"
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            import $ANDROID_FLAGGED_API;

                            @$ANDROID_FLAGGED_API("flag.name")
                            public final class Test {
                                private Test() {}
                                public void method() {}
                                public int field = 0;
                            }
                        """
                    ),
                    flaggedApiSource
                ),
            expectedIssues =
                """
                    src/test/pkg/Test.java:5: error: Cannot revert class test.pkg.Test (or any other API item) as no previously released API has been provided [NoPreviouslyReleasedApi]
                """,
        )
    }

    @Test
    fun `Test override flagged method from source path with previously released API`() {
        check(
            // Revert all FlaggedApi annotations.
            configFiles = arrayOf(KnownConfigFiles.configEmptyApiFlags),
            extraArguments =
                arrayOf(
                    // Ignore any classes other than test.pkg.
                    ARG_STUB_PACKAGES,
                    "test.pkg*"
                ),
            sourceFiles =
                arrayOf(
                    // A class that will be ignored during the initial codebase creation. However,
                    // as it is referenced from test.pkg.Test class below it will be loaded in later
                    // and that will result in it having an origin of ClassOrigin.SOURCE_PATH
                    // instead of ClassOrigin.COMMAND_LINE like test.pkg.Test.
                    java(
                        """
                            package other.pkg;

                            public abstract class Other {
                                @$ANDROID_FLAGGED_API("flag.name")
                                public abstract void method();
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public final class Test extends other.pkg.Other {
                                private Test() {}
                                // Overrides the flagged method in other.pkg.Other. The flagged
                                // status of the overridden method should not be ignored because
                                // while the containing class is not contributing to this API a
                                // previously released API is provided so reverting will result in
                                // the correct behavior.
                                @Override public void method() {}
                            }
                        """
                    ),
                    flaggedApiSource
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class Test extends other.pkg.Other {
                      }
                    }
                """,
            expectedStubFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public final class Test extends other.pkg.Other {
                            Test() { throw new RuntimeException("Stub!"); }
                            }
                        """
                    )
                ),
        )
    }

    @Test
    fun `Test reverting class with non-recursive annotation`() {
        check(
            apiSurface = KnownApiSurface.NON_RECURSIVE_SYSTEM,
            // Use an empty api flags which defaults all flags to disabled.
            configFiles = arrayOf(KnownConfigFiles.configEmptyApiFlags),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            @$ANDROID_FLAGGED_API("flag.name")
                            @$ANDROID_SYSTEM_API
                            public class Test {
                                // A member of a class that is annotated with a show annotation but
                                // is not marked as @hide. Usually, that would usually report an
                                // error but the show annotation is a non-recursive show annotation
                                // so the @hide is not required.
                                @$ANDROID_SYSTEM_API
                                public void method() {}
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            expectedStubFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class Test {
                            Test() { throw new RuntimeException("Stub!"); }
                            public void method() { throw new RuntimeException("Stub!"); }
                            }
                        """
                    )
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class Test {
                        method public void method();
                      }
                    }
                """,
        )
    }

    @Test
    fun `Test unresolvable flag field`() {
        check(
            configFiles = arrayOf(KnownConfigFiles.configEmptyApiFlags),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            @$ANDROID_FLAGGED_API(UnresolvableFlag.FLAG_NAME)
                            public class Test {
                            }
                        """
                    ),
                    flaggedApiSource
                ),
            expectedApiSignature =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Test {
                      }
                    }
                """,
            expectedStubFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class Test {
                            Test() { throw new RuntimeException("Stub!"); }
                            }
                        """
                    )
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class Test {
                      }
                    }
                """,
        )
    }

    @Test
    fun `Test flagged API inheritance in signature files`() {
        check(
            format = FileFormat.V6,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            @$ANDROID_FLAGGED_API(Test.FLAG_NAME1)
                            public class Test {
                                private Test() {}

                                public static final String FLAG_NAME1 = "flag.name1";
                                public static final String FLAG_NAME2 = "flag.name2";

                                public class Nested {
                                    private Nested() {}

                                    public class NestedTwice {
                                        private NestedTwice() {}
                                    }
                                }

                                @$ANDROID_FLAGGED_API(Test.FLAG_NAME2)
                                public class FlaggedNested {
                                    private FlaggedNested() {}

                                    public class FlaggedNestedTwice {
                                        private FlaggedNestedTwice() {}
                                    }
                                }
                            }
                        """
                    ),
                    flaggedApiSource
                ),
            expectedApiSignature =
                """
                    // Signature format: 6.0
                    package test.pkg {
                      @FlaggedApi("flag.name1") public class Test {
                        field public static final String FLAG_NAME1 = "flag.name1";
                        field public static final String FLAG_NAME2 = "flag.name2";
                      }
                      @FlaggedApi("flag.name2") public class Test.FlaggedNested {
                      }
                      @FlaggedApi("flag.name2") public class Test.FlaggedNested.FlaggedNestedTwice {
                      }
                      @FlaggedApi("flag.name1") public class Test.Nested {
                      }
                      @FlaggedApi("flag.name1") public class Test.Nested.NestedTwice {
                      }
                    }
                """,
            expectedStubFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            @$ANDROID_REQUIRES_FLAG("flag.name1")
                            public class Test {
                            Test() { throw new RuntimeException("Stub!"); }
                            @$ANDROID_REQUIRES_FLAG("flag.name1") public static final java.lang.String FLAG_NAME1 = "flag.name1";
                            @$ANDROID_REQUIRES_FLAG("flag.name1") public static final java.lang.String FLAG_NAME2 = "flag.name2";
                            @$ANDROID_REQUIRES_FLAG("flag.name2")
                            public class FlaggedNested {
                            FlaggedNested() { throw new RuntimeException("Stub!"); }
                            @$ANDROID_REQUIRES_FLAG("flag.name2")
                            public class FlaggedNestedTwice {
                            FlaggedNestedTwice() { throw new RuntimeException("Stub!"); }
                            }
                            }
                            @$ANDROID_REQUIRES_FLAG("flag.name1")
                            public class Nested {
                            Nested() { throw new RuntimeException("Stub!"); }
                            @$ANDROID_REQUIRES_FLAG("flag.name1")
                            public class NestedTwice {
                            NestedTwice() { throw new RuntimeException("Stub!"); }
                            }
                            }
                            }
                        """
                    ),
                ),
        )
    }

    @Test
    fun `Test flagged API inheritance with RemovedFromApi`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            format = FileFormat.V6,
            configFiles =
                arrayOf(
                    xml(
                        "config-flags.xml",
                        """
                            <config xmlns="http://www.google.com/tools/metalava/config">
                                <api-flags>
                                    <api-flag package="test.pkg" name="kept_flag" mutability="mutable" status="enabled"/>
                                    <api-flag package="test.pkg" name="kept_removed_flag" mutability="mutable" status="enabled"/>
                                </api-flags>
                            </config>
                        """,
                    ),
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;
                            import android.annotation.RemovedFromApi;

                            @FlaggedApi("test.pkg.kept_flag")
                            public class Test {
                                public Test() {}

                                @RemovedFromApi
                                @FlaggedApi("test.pkg.reverted_flag")
                                public void revertedMethod() {}

                                @RemovedFromApi
                                @FlaggedApi("test.pkg.kept_removed_flag")
                                public void keptMethod() {}

                                @RemovedFromApi
                                @FlaggedApi("test.pkg.reverted_flag")
                                public static class RevertedNested {
                                    public RevertedNested() {}

                                    public static class NestedTwice {
                                        public NestedTwice() {}
                                    }
                                }

                                @RemovedFromApi
                                @FlaggedApi("test.pkg.kept_removed_flag")
                                public static class KeptNested {
                                    public KeptNested() {}

                                    public static class NestedTwice {
                                        public NestedTwice() {}
                                    }
                                }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;
                            import android.annotation.RemovedFromApi;

                            @RemovedFromApi
                            @FlaggedApi("test.pkg.kept_removed_flag")
                            public class KeptRemovedClass {
                                public KeptRemovedClass() {}

                                public void method() {}
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            expectedApiSignature =
                """
                    // Signature format: 6.0
                    package test.pkg {
                      @ForRemoval @FlaggedApi("test.pkg.kept_removed_flag") public class KeptRemovedClass {
                        ctor public KeptRemovedClass();
                        method public void method();
                      }
                      @FlaggedApi("test.pkg.kept_flag") public class Test {
                        ctor public Test();
                        method @ForRemoval @FlaggedApi("test.pkg.kept_removed_flag") public void keptMethod();
                        method public void revertedMethod();
                      }
                      @ForRemoval @FlaggedApi("test.pkg.kept_removed_flag") public static class Test.KeptNested {
                        ctor public Test.KeptNested();
                      }
                      @ForRemoval @FlaggedApi("test.pkg.kept_removed_flag") public static class Test.KeptNested.NestedTwice {
                        ctor public Test.KeptNested.NestedTwice();
                      }
                      @FlaggedApi("test.pkg.kept_flag") public static class Test.RevertedNested {
                        ctor public Test.RevertedNested();
                      }
                      @FlaggedApi("test.pkg.kept_flag") public static class Test.RevertedNested.NestedTwice {
                        ctor public Test.RevertedNested.NestedTwice();
                      }
                    }
                """,
            expectedStubFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class KeptRemovedClass {
                            public KeptRemovedClass() { throw new RuntimeException("Stub!"); }
                            public void method() { throw new RuntimeException("Stub!"); }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            @$ANDROID_REQUIRES_FLAG("test.pkg.kept_flag")
                            public class Test {
                            @$ANDROID_REQUIRES_FLAG("test.pkg.kept_flag")
                            public Test() { throw new RuntimeException("Stub!"); }
                            @$ANDROID_REQUIRES_FLAG("test.pkg.kept_flag")
                            public void keptMethod() { throw new RuntimeException("Stub!"); }
                            @$ANDROID_REQUIRES_FLAG("test.pkg.kept_flag")
                            public void revertedMethod() { throw new RuntimeException("Stub!"); }
                            @$ANDROID_REQUIRES_FLAG("test.pkg.kept_flag")
                            public static class KeptNested {
                            @$ANDROID_REQUIRES_FLAG("test.pkg.kept_flag")
                            public KeptNested() { throw new RuntimeException("Stub!"); }
                            @$ANDROID_REQUIRES_FLAG("test.pkg.kept_flag")
                            public static class NestedTwice {
                            @$ANDROID_REQUIRES_FLAG("test.pkg.kept_flag")
                            public NestedTwice() { throw new RuntimeException("Stub!"); }
                            }
                            }
                            @$ANDROID_REQUIRES_FLAG("test.pkg.kept_flag")
                            public static class RevertedNested {
                            @$ANDROID_REQUIRES_FLAG("test.pkg.kept_flag")
                            public RevertedNested() { throw new RuntimeException("Stub!"); }
                            @$ANDROID_REQUIRES_FLAG("test.pkg.kept_flag")
                            public static class NestedTwice {
                            @$ANDROID_REQUIRES_FLAG("test.pkg.kept_flag")
                            public NestedTwice() { throw new RuntimeException("Stub!"); }
                            }
                            }
                            }
                        """
                    ),
                ),
        )
    }

    @Test
    fun `Test RequiresFlag annotation in source appears in stubs`() {
        check(
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            public class Test {
                                @$ANDROID_REQUIRES_FLAG("flag.name")
                                public void method();
                            }
                        """
                    ),
                    requiresFlagSource,
                ),
            expectedStubFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class Test {
                            public Test() { throw new RuntimeException("Stub!"); }
                            @$ANDROID_REQUIRES_FLAG("flag.name")
                            public void method() { throw new RuntimeException("Stub!"); }
                            }
                        """
                    )
                ),
        )
    }

    @Test
    fun `Test FlaggedApi annotation is removed from stubs for finalized APIs that become deprecated`() {
        check(
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            import android.annotation.FlaggedApi;

                            public class Test {
                                /** @deprecated */
                                @Deprecated
                                @FlaggedApi("flag.name")
                                public void method() {}
                            }
                        """
                    ),
                    flaggedApiSource
                ),
            checkCompatibilityApiReleased =
                """
                // Signature format: 2.0
                package test.pkg {
                  public class Test {
                    ctor public Test();
                    method public void method();
                  }
                }
            """,
            expectedApiSignature =
                """
                // Signature format: 5.0
                package test.pkg {
                  public class Test {
                    ctor public Test();
                    method @Deprecated @FlaggedApi("flag.name") public void method();
                  }
                }
            """,
            expectedStubFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class Test {
                            public Test() { throw new RuntimeException("Stub!"); }
                            /** @deprecated */
                            @Deprecated
                            public void method() { throw new RuntimeException("Stub!"); }
                            }
                        """
                    )
                ),
            extraArguments = arrayOf("--check-compatibility", "disabled")
        )
    }

    @Test
    fun `Test FlaggedApi annotation is removed from stubs for finalized API with annotation updates`() {
        check(
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            import android.annotation.FlaggedApi;
                            import android.annotation.Nullable;

                            public class Test {
                                @FlaggedApi("flag.name")
                                @Nullable
                                public Object method() { return null; }
                            }
                        """
                    ),
                    flaggedApiSource,
                    nullableSource
                ),
            checkCompatibilityApiReleased =
                """
                // Signature format: 2.0
                package test.pkg {
                  public class Test {
                    ctor public Test();
                    method public java.lang.Object method();
                  }
                }
            """,
            expectedApiSignature =
                """
                // Signature format: 5.0
                package test.pkg {
                  public class Test {
                    ctor public Test();
                    method @FlaggedApi("flag.name") public Object? method();
                  }
                }
            """,
            expectedStubFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class Test {
                            public Test() { throw new RuntimeException("Stub!"); }
                            @android.annotation.Nullable
                            public java.lang.Object method() { throw new RuntimeException("Stub!"); }
                            }
                        """
                    )
                ),
            extraArguments = arrayOf("--check-compatibility", "disabled")
        )
    }

    @Test
    fun `Test FlaggedApi annotation is removed from stubs for finalized Class Apis`() {
        check(
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            import android.annotation.FlaggedApi;
                            /** @deprecated */
                            @Deprecated
                            @FlaggedApi("flag.name")
                            public class Test {
                                public Object method() { return null; }
                            }
                        """
                    ),
                    flaggedApiSource,
                    nullableSource
                ),
            checkCompatibilityApiReleased =
                """
                // Signature format: 2.0
                package test.pkg {
                  public class Test {
                    ctor public Test();
                    method public java.lang.Object method();
                  }
                }
            """,
            expectedApiSignature =
                """
                // Signature format: 5.0
                package test.pkg {
                  @Deprecated @FlaggedApi("flag.name") public class Test {
                    ctor @Deprecated public Test();
                    method @Deprecated public Object! method();
                  }
                }
            """,
            expectedStubFiles =
                arrayOf(
                    java(
                        """
                             package test.pkg;
                             /** @deprecated */
                             @SuppressWarnings({"unchecked", "deprecation", "all"})
                             @Deprecated
                             public class Test {
                             @Deprecated
                             public Test() { throw new RuntimeException("Stub!"); }
                             @Deprecated
                             public java.lang.Object method() { throw new RuntimeException("Stub!"); }
                             }
                        """
                    )
                ),
            extraArguments = arrayOf("--check-compatibility", "disabled")
        )
    }

    @Test
    fun `Test FlaggedApi is removed from class in stubs and RequiresFlag is added to new method but not old method`() {
        check(
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            import android.annotation.FlaggedApi;

                            @FlaggedApi("flag.name")
                            public class Test {
                                public Test() {}
                                public void oldMethod() {}
                                public void newMethod() {}
                            }
                        """
                    ),
                    flaggedApiSource
                ),
            checkCompatibilityApiReleased =
                """
                // Signature format: 2.0
                package test.pkg {
                  public class Test {
                    ctor public Test();
                    method public void oldMethod();
                  }
                }
            """,
            expectedStubFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class Test {
                            public Test() { throw new RuntimeException("Stub!"); }
                            @android.annotation.RequiresFlag("flag.name")
                            public void newMethod() { throw new RuntimeException("Stub!"); }
                            public void oldMethod() { throw new RuntimeException("Stub!"); }
                            }
                        """
                    )
                ),
            extraArguments = arrayOf("--check-compatibility", "disabled")
        )
    }

    @Test
    fun `Test non-signature annotations are preserved in stubs when reverting flagged API`() {
        check(
            // Revert all FlaggedApi annotations.
            configFiles = arrayOf(KnownConfigFiles.configEmptyApiFlags),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            import android.annotation.FlaggedApi;

                            public class Test {
                                @FlaggedApi("flag.name")
                                @android.view.ViewDebug.ExportedProperty
                                public void method() {}
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class Test {
                        ctor public Test();
                        method public void method();
                      }
                    }
                """,
            expectedApiSignature =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Test {
                        ctor public Test();
                        method public void method();
                      }
                    }
                """,
            expectedStubFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class Test {
                            public Test() { throw new RuntimeException("Stub!"); }
                            @android.view.ViewDebug.ExportedProperty
                            public void method() { throw new RuntimeException("Stub!"); }
                            }
                        """
                    )
                ),
        )
    }

    @Test
    fun `Test conditional javadoc FlaggedApi doc references with kept flags`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            docStubs = true,
            configFiles =
                arrayOf(
                    xml(
                        "config-flags.xml",
                        """
                            <config xmlns="http://www.google.com/tools/metalava/config">
                                <api-flags>
                                    <api-flag package="test.pkg.flags" name="foo_bar" mutability="mutable" status="enabled"/>
                                </api-flags>
                            </config>
                        """,
                    ),
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg.flags;
                            /** @hide */
                            public class Flags {
                                public static final String FLAG_FOO_BAR = "test.pkg.flags.foo_bar";
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            import android.annotation.FlaggedApi;
                            import test.pkg.flags.Flags;

                            @FlaggedApi(Flags.FLAG_FOO_BAR)
                            public class NewReplacement {}
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            import android.annotation.FlaggedApi;
                            import test.pkg.flags.Flags;

                            public class Foo {
                                /**
                                 * Existing method. {@if (flag(Flags.FLAG_FOO_BAR)) {{@link NewReplacement} and {@link #NEW_CONSTANT}}}
                                 *
                                 * @if (flag(Flags.FLAG_FOO_BAR)) {
                                 *     :@see NewReplacement
                                 * }
                                 */
                                public void existingMethod() {}

                                @FlaggedApi(Flags.FLAG_FOO_BAR)
                                public static final int NEW_CONSTANT = 1;
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            expectedStubFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class Foo {
                            public Foo() { throw new RuntimeException("Stub!"); }
                            /**
                             * Existing method. {@link test.pkg.NewReplacement NewReplacement} and {@link #NEW_CONSTANT}
                             * @see test.pkg.NewReplacement NewReplacement
                             */
                            public void existingMethod() { throw new RuntimeException("Stub!"); }
                            @$ANDROID_FLAGGED_API("test.pkg.flags.foo_bar") public static final int NEW_CONSTANT = 1;
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            @$ANDROID_FLAGGED_API("test.pkg.flags.foo_bar")
                            public class NewReplacement {
                            @$ANDROID_FLAGGED_API("test.pkg.flags.foo_bar")
                            public NewReplacement() { throw new RuntimeException("Stub!"); }
                            }
                        """
                    ),
                ),
            skipEmitPackages = listOf("test.pkg.flags", ANDROID_ANNOTATION_PACKAGE),
        )
    }

    @Test
    fun `Test newly deprecated FlaggedApi doc references with kept flags`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            docStubs = true,
            configFiles =
                arrayOf(
                    xml(
                        "config-flags.xml",
                        """
                            <config xmlns="http://www.google.com/tools/metalava/config">
                                <api-flags>
                                    <api-flag package="test.pkg.flags" name="foo_bar" mutability="mutable" status="enabled"/>
                                </api-flags>
                            </config>
                        """,
                    ),
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg.flags;
                            /** @hide */
                            public class Flags {
                                public static final String FLAG_FOO_BAR = "test.pkg.flags.foo_bar";
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            import android.annotation.FlaggedApi;
                            import test.pkg.flags.Flags;

                            @FlaggedApi(Flags.FLAG_FOO_BAR)
                            public class NewReplacement {}
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            import android.annotation.FlaggedApi;
                            import test.pkg.flags.Flags;

                            public class Foo {
                                /**
                                 * Existing method.
                                 *
                                 * @deprecated Use {@link NewReplacement} and {@link #NEW_CONSTANT} instead.
                                 */
                                @FlaggedApi(Flags.FLAG_FOO_BAR)
                                @Deprecated
                                public void oldMethod() {}

                                @FlaggedApi(Flags.FLAG_FOO_BAR)
                                public static final int NEW_CONSTANT = 1;
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class Foo {
                        ctor public Foo();
                        method public void oldMethod();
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
                            /**
                             * Existing method.
                             * @deprecated Use {@link test.pkg.NewReplacement NewReplacement} and {@link #NEW_CONSTANT} instead.
                             */
                            @Deprecated
                            public void oldMethod() { throw new RuntimeException("Stub!"); }
                            @$ANDROID_FLAGGED_API("test.pkg.flags.foo_bar") public static final int NEW_CONSTANT = 1;
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            @$ANDROID_FLAGGED_API("test.pkg.flags.foo_bar")
                            public class NewReplacement {
                            @$ANDROID_FLAGGED_API("test.pkg.flags.foo_bar")
                            public NewReplacement() { throw new RuntimeException("Stub!"); }
                            }
                        """
                    ),
                ),
            skipEmitPackages = listOf("test.pkg.flags", ANDROID_ANNOTATION_PACKAGE),
        )
    }

    /**
     * Verify that reverting a `@FlaggedApi` specialized override whose erased JVM descriptor
     * differs from the parameterized superclass method hides the override rather than failing to
     * resolve the superclass's type parameters.
     */
    @Test
    fun `Test reverting specialized override of generic superclass method`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles = arrayOf(KnownConfigFiles.configEmptyApiFlags),
            checkCompilation = true,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            public class GenericSuper<T> {
                                public GenericSuper() {}
                                public T get(T input) { return input; }
                                public T getValue() { return null; }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            public class Sub extends GenericSuper<String> {
                                public Sub() {}

                                @FlaggedApi("test.pkg.reverted_flag")
                                @Override
                                public String get(String input) { return input; }

                                @FlaggedApi("test.pkg.reverted_flag")
                                @Override
                                public String getValue() { return ""; }
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class GenericSuper<T> {
                        ctor public GenericSuper();
                        method public T get(T);
                        method public T getValue();
                      }
                      public class Sub extends test.pkg.GenericSuper<java.lang.String> {
                        ctor public Sub();
                      }
                    }
                """,
            expectedApiSignature =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class GenericSuper<T> {
                        ctor public GenericSuper();
                        method public T get(T);
                        method public T getValue();
                      }
                      public class Sub extends test.pkg.GenericSuper<java.lang.String> {
                        ctor public Sub();
                      }
                    }
                """,
            expectedStubFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class GenericSuper<T> {
                            public GenericSuper() { throw new RuntimeException("Stub!"); }
                            public T get(T input) { throw new RuntimeException("Stub!"); }
                            public T getValue() { throw new RuntimeException("Stub!"); }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class Sub extends test.pkg.GenericSuper<java.lang.String> {
                            public Sub() { throw new RuntimeException("Stub!"); }
                            }
                        """
                    ),
                ),
            format = FileFormat.V2,
        )
    }

    /**
     * Verify that reverting a `@FlaggedApi` specialized override on a `@SystemApi` subclass of a
     * `public` parameterized superclass hides the override rather than retaining it in the `system`
     * surface via `MethodSourceSelectedApi.searchSuperMethods`.
     */
    @Test
    fun `Test reverting specialized override on SystemApi subclass of public generic superclass`() {
        check(
            apiSurface = KnownApiSurface.SYSTEM,
            configFiles = arrayOf(KnownConfigFiles.configEmptyApiFlags),
            checkCompilation = true,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            public class GenericSuper<T> {
                                public GenericSuper() {}
                                public T get(T input) { return input; }
                                public T getValue() { return null; }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;
                            import android.annotation.SystemApi;

                            @SystemApi
                            public class SystemSub extends GenericSuper<String> {
                                public SystemSub() {}

                                @FlaggedApi("test.pkg.reverted_flag")
                                @Override
                                public String get(String input) { return input; }

                                @FlaggedApi("test.pkg.reverted_flag")
                                @Override
                                public String getValue() { return ""; }
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class GenericSuper<T> {
                        ctor public GenericSuper();
                        method public T get(T);
                        method public T getValue();
                      }
                      public class SystemSub extends test.pkg.GenericSuper<java.lang.String> {
                        ctor public SystemSub();
                      }
                    }
                """,
            expectedApiSignature =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class SystemSub extends test.pkg.GenericSuper<java.lang.String> {
                        ctor public SystemSub();
                      }
                    }
                """,
            format = FileFormat.V2,
        )
    }

    /**
     * Verify that reverting a `@FlaggedApi` override on a subclass of a parameterized superclass
     * whose erased JVM descriptor matches the superclass method substitutes the subclass's type
     * arguments rather than failing to resolve the superclass's type parameters.
     */
    @Test
    fun `Test reverting same-erasure override of generic superclass method`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles = arrayOf(KnownConfigFiles.configEmptyApiFlags),
            checkCompilation = true,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            public class BoundedSuper<T extends Number> {
                                public BoundedSuper() {}
                                public T compute(T input) { return input; }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            public class BoundedSub extends BoundedSuper<Number> {
                                public BoundedSub() {}

                                @FlaggedApi("test.pkg.reverted_flag")
                                @Override
                                public Number compute(Number input) { return input; }
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class BoundedSub extends test.pkg.BoundedSuper<java.lang.Number> {
                        ctor public BoundedSub();
                      }
                      public class BoundedSuper<T extends java.lang.Number> {
                        ctor public BoundedSuper();
                        method public T compute(T);
                      }
                    }
                """,
            expectedApiSignature =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class BoundedSub extends test.pkg.BoundedSuper<java.lang.Number> {
                        ctor public BoundedSub();
                      }
                      public class BoundedSuper<T extends java.lang.Number> {
                        ctor public BoundedSuper();
                        method public T compute(T);
                      }
                    }
                """,
            expectedStubFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class BoundedSub extends test.pkg.BoundedSuper<java.lang.Number> {
                            public BoundedSub() { throw new RuntimeException("Stub!"); }
                            public java.lang.Number compute(java.lang.Number input) { throw new RuntimeException("Stub!"); }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class BoundedSuper<T extends java.lang.Number> {
                            public BoundedSuper() { throw new RuntimeException("Stub!"); }
                            public T compute(T input) { throw new RuntimeException("Stub!"); }
                            }
                        """
                    ),
                ),
            format = FileFormat.V2,
        )
    }

    /**
     * Verify that reverting a same-erasure `@FlaggedApi` override of a parameterized superclass
     * method referencing class type parameters in `throws` clauses or method type parameter bounds
     * substitutes the subclass's type arguments cleanly.
     */
    @Test
    fun `Test reverting same-erasure override with class type parameters in throws and method bounds`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles = arrayOf(KnownConfigFiles.configEmptyApiFlags),
            checkCompilation = true,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            public class CheckedSuper<E extends Throwable> {
                                public CheckedSuper() {}
                                public void execute() throws E {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;
                            import java.io.IOException;

                            public class IoSub extends CheckedSuper<IOException> {
                                public IoSub() {}

                                @FlaggedApi("test.pkg.reverted_flag")
                                @Override
                                public void execute() throws IOException {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public class BoundedMethodSuper<T extends Number> {
                                public BoundedMethodSuper() {}
                                public <U extends T> void process(U input) {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            public class BoundedMethodSub extends BoundedMethodSuper<Number> {
                                public BoundedMethodSub() {}

                                @FlaggedApi("test.pkg.reverted_flag")
                                @Override
                                public <U extends Number> void process(U input) {}
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class BoundedMethodSub extends test.pkg.BoundedMethodSuper<java.lang.Number> {
                        ctor public BoundedMethodSub();
                      }
                      public class BoundedMethodSuper<T extends java.lang.Number> {
                        ctor public BoundedMethodSuper();
                        method public <U extends T> void process(U);
                      }
                      public class CheckedSuper<E extends java.lang.Throwable> {
                        ctor public CheckedSuper();
                        method public void execute() throws E;
                      }
                      public class IoSub extends test.pkg.CheckedSuper<java.io.IOException> {
                        ctor public IoSub();
                      }
                    }
                """,
            expectedApiSignature =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class BoundedMethodSub extends test.pkg.BoundedMethodSuper<java.lang.Number> {
                        ctor public BoundedMethodSub();
                      }
                      public class BoundedMethodSuper<T extends java.lang.Number> {
                        ctor public BoundedMethodSuper();
                        method public <U extends T> void process(U);
                      }
                      public class CheckedSuper<E extends java.lang.Throwable> {
                        ctor public CheckedSuper();
                        method public void execute() throws E;
                      }
                      public class IoSub extends test.pkg.CheckedSuper<java.io.IOException> {
                        ctor public IoSub();
                      }
                    }
                """,
            format = FileFormat.V2,
        )
    }

    /**
     * Verify that reverting a `@FlaggedApi` override of an interface `default` method on a concrete
     * class strips the `default` modifier so the generated stub compiles cleanly.
     */
    @Test
    fun `Test reverting override of interface default method`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles = arrayOf(KnownConfigFiles.configEmptyApiFlags),
            checkCompilation = true,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            public interface DefaultInterface {
                                default void onAction() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            public class Sub implements DefaultInterface {
                                public Sub() {}

                                @FlaggedApi("test.pkg.reverted_flag")
                                @Override
                                public void onAction() {}
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public interface DefaultInterface {
                        method public default void onAction();
                      }
                      public class Sub implements test.pkg.DefaultInterface {
                        ctor public Sub();
                      }
                    }
                """,
            expectedApiSignature =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public interface DefaultInterface {
                        method public default void onAction();
                      }
                      public class Sub implements test.pkg.DefaultInterface {
                        ctor public Sub();
                        method public void onAction();
                      }
                    }
                """,
            expectedStubFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public interface DefaultInterface {
                            public default void onAction() { throw new RuntimeException("Stub!"); }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class Sub implements test.pkg.DefaultInterface {
                            public Sub() { throw new RuntimeException("Stub!"); }
                            public void onAction() { throw new RuntimeException("Stub!"); }
                            }
                        """
                    ),
                ),
            format = FileFormat.V2,
        )
    }

    /**
     * Verify that reverting a `@FlaggedApi` override of an `abstract` superclass method or a
     * non-`default` interface method on a concrete class strips the `abstract` modifier so the
     * generated stub compiles cleanly.
     */
    @Test
    fun `Test reverting override of abstract superclass and interface methods`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles = arrayOf(KnownConfigFiles.configEmptyApiFlags),
            checkCompilation = true,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            public abstract class AbstractSuper {
                                public AbstractSuper() {}
                                public abstract void fromSuper();
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public interface ActionInterface {
                                void fromInterface();
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            public class Sub extends AbstractSuper implements ActionInterface {
                                public Sub() {}

                                /** @deprecated */
                                @FlaggedApi("test.pkg.reverted_flag")
                                @Deprecated
                                @Override
                                public void fromSuper() {}

                                /** @deprecated */
                                @FlaggedApi("test.pkg.reverted_flag")
                                @Deprecated
                                @Override
                                public void fromInterface() {}
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public abstract class AbstractSuper {
                        ctor public AbstractSuper();
                        method public abstract void fromSuper();
                      }
                      public interface ActionInterface {
                        method public void fromInterface();
                      }
                      public class Sub extends test.pkg.AbstractSuper implements test.pkg.ActionInterface {
                        ctor public Sub();
                      }
                    }
                """,
            expectedApiSignature =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public abstract class AbstractSuper {
                        ctor public AbstractSuper();
                        method public abstract void fromSuper();
                      }
                      public interface ActionInterface {
                        method public void fromInterface();
                      }
                      public class Sub extends test.pkg.AbstractSuper implements test.pkg.ActionInterface {
                        ctor public Sub();
                        method public void fromInterface();
                        method public void fromSuper();
                      }
                    }
                """,
            expectedStubFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public abstract class AbstractSuper {
                            public AbstractSuper() { throw new RuntimeException("Stub!"); }
                            public abstract void fromSuper();
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public interface ActionInterface {
                            public void fromInterface();
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class Sub extends test.pkg.AbstractSuper implements test.pkg.ActionInterface {
                            public Sub() { throw new RuntimeException("Stub!"); }
                            /** */
                            public void fromInterface() { throw new RuntimeException("Stub!"); }
                            /** */
                            public void fromSuper() { throw new RuntimeException("Stub!"); }
                            }
                        """
                    ),
                ),
            format = FileFormat.V2,
        )
    }

    /**
     * Verify that reverting a `@FlaggedApi` instance method matching a `static` interface method,
     * or a `@FlaggedApi` `static` method matching a superclass `static` method, hides the reverted
     * method rather than synthesizing a `static` method onto the subclass.
     */
    @Test
    fun `Test reverting methods matching ancestor static methods`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles = arrayOf(KnownConfigFiles.configEmptyApiFlags),
            checkCompilation = true,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            public interface Factory {
                                static void create() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public class SuperWithStatic {
                                public SuperWithStatic() {}
                                public static void helper() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            public class Sub extends SuperWithStatic implements Factory {
                                public Sub() {}

                                @FlaggedApi("test.pkg.reverted_flag")
                                public void create() {}

                                @FlaggedApi("test.pkg.reverted_flag")
                                public static void helper() {}
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public interface Factory {
                        method public static void create();
                      }
                      public class Sub extends test.pkg.SuperWithStatic implements test.pkg.Factory {
                        ctor public Sub();
                      }
                      public class SuperWithStatic {
                        ctor public SuperWithStatic();
                        method public static void helper();
                      }
                    }
                """,
            expectedApiSignature =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public interface Factory {
                        method public static void create();
                      }
                      public class Sub extends test.pkg.SuperWithStatic implements test.pkg.Factory {
                        ctor public Sub();
                      }
                      public class SuperWithStatic {
                        ctor public SuperWithStatic();
                        method public static void helper();
                      }
                    }
                """,
            expectedStubFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public interface Factory {
                            public static void create() { throw new RuntimeException("Stub!"); }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class Sub extends test.pkg.SuperWithStatic implements test.pkg.Factory {
                            public Sub() { throw new RuntimeException("Stub!"); }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class SuperWithStatic {
                            public SuperWithStatic() { throw new RuntimeException("Stub!"); }
                            public static void helper() { throw new RuntimeException("Stub!"); }
                            }
                        """
                    ),
                ),
            format = FileFormat.V2,
        )
    }

    /**
     * Verify that when a `@SystemApi` subclass inherits a matching method from both a generic
     * superclass (whose erased signature differs after substitution) and a `public` interface
     * (whose erased signature matches), `findRevertItem` continues past the mismatched generic
     * superclass and reverts to the matching interface method rather than returning `null` and
     * retaining unreverted modifiers (such as `@Deprecated`).
     */
    @Test
    fun `Test reverting override matching both generic superclass and same-erasure interface`() {
        check(
            apiSurface = KnownApiSurface.SYSTEM,
            configFiles = arrayOf(KnownConfigFiles.configEmptyApiFlags),
            checkCompilation = true,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            public class GenericSuper<T> {
                                public GenericSuper() {}
                                public T get(T input) { return input; }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public interface StringGetter {
                                String get(String input);
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;
                            import android.annotation.SystemApi;

                            @SystemApi
                            public class SystemSub extends GenericSuper<String> implements StringGetter {
                                public SystemSub() {}

                                /** @deprecated */
                                @Deprecated
                                @FlaggedApi("test.pkg.reverted_flag")
                                @Override
                                public String get(String input) { return input; }
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class GenericSuper<T> {
                        ctor public GenericSuper();
                        method public T get(T);
                      }
                      public interface StringGetter {
                        method public String get(String);
                      }
                      public class SystemSub extends test.pkg.GenericSuper<java.lang.String> implements test.pkg.StringGetter {
                        ctor public SystemSub();
                      }
                    }
                """,
            expectedApiSignature =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class SystemSub extends test.pkg.GenericSuper<java.lang.String> implements test.pkg.StringGetter {
                        ctor public SystemSub();
                      }
                    }
                """,
            format = FileFormat.V2,
        )
    }

    /**
     * Verify that when a newly added class (`KEEP`) extends a generic superclass specializing only
     * the return type (`T getValue()` -> `String getValue()`) and also implements a same-erasure
     * interface (`String getValue()`), reverting a `@FlaggedApi` override on the subclass still
     * retains the method via the same-erasure interface rather than hiding it because the generic
     * superclass method was checked first.
     */
    @Test
    fun `Test reverting return-specialized override matching generic superclass and same-erasure interface`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles =
                arrayOf(
                    xml(
                        "config.xml",
                        """
                            <config xmlns="http://www.google.com/tools/metalava/config">
                                <api-flags>
                                    <api-flag package="test.pkg" name="kept_flag" mutability="mutable" status="enabled"/>
                                    <api-flag package="test.pkg" name="reverted_flag" mutability="immutable" status="disabled"/>
                                </api-flags>
                            </config>
                        """,
                    )
                ),
            checkCompilation = true,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            public class GenericSuper<T> {
                                public GenericSuper() {}
                                public T getValue() { return null; }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public interface StringSupplier {
                                String getValue();
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            @FlaggedApi("test.pkg.kept_flag")
                            public class NewSub extends GenericSuper<String> implements StringSupplier {
                                public NewSub() {}

                                @FlaggedApi("test.pkg.reverted_flag")
                                @Override
                                public String getValue() { return ""; }
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class GenericSuper<T> {
                        ctor public GenericSuper();
                        method public T getValue();
                      }
                      public interface StringSupplier {
                        method public String getValue();
                      }
                    }
                """,
            expectedApiSignature =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class GenericSuper<T> {
                        ctor public GenericSuper();
                        method public T getValue();
                      }
                      @FlaggedApi("test.pkg.kept_flag") public class NewSub extends test.pkg.GenericSuper<java.lang.String> implements test.pkg.StringSupplier {
                        ctor public NewSub();
                        method public String getValue();
                      }
                      public interface StringSupplier {
                        method public String getValue();
                      }
                    }
                """,
            format = FileFormat.V2,
        )
    }

    /**
     * Verify that reverting a `@FlaggedApi` override on a class extending a JDK/classpath
     * superclass that declares a package-private method with the same signature (e.g.
     * `java.util.HashMap.reinitialize()`) skips the inaccessible package-private superclass method
     * and reverts to the public interface method (`Reinitializable.reinitialize()`) instead.
     */
    @Test
    fun `Test reverting override matching package-private superclass method and public interface`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles = arrayOf(KnownConfigFiles.configEmptyApiFlags),
            checkCompilation = true,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            public interface Reinitializable {
                                void reinitialize();
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;
                            import java.util.HashMap;

                            public class MyMap extends HashMap<String, String> implements Reinitializable {
                                public MyMap() {}

                                @FlaggedApi("test.pkg.reverted_flag")
                                @Override
                                public void reinitialize() {}
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class MyMap extends java.util.HashMap<java.lang.String,java.lang.String> implements test.pkg.Reinitializable {
                        ctor public MyMap();
                      }
                      public interface Reinitializable {
                        method public void reinitialize();
                      }
                    }
                """,
            expectedApiSignature =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class MyMap extends java.util.HashMap<java.lang.String,java.lang.String> implements test.pkg.Reinitializable {
                        ctor public MyMap();
                        method public void reinitialize();
                      }
                      public interface Reinitializable {
                        method public void reinitialize();
                      }
                    }
                """,
            format = FileFormat.V2,
        )
    }

    /**
     * Verify that reverting a `@FlaggedApi` covariant override (`String get()`) on a class
     * extending a broader-return-type superclass (`Object get()`) and implementing an exact-erasure
     * interface (`String get()`) prefers the exact-erasure interface method rather than duplicating
     * `Object get()` from the superclass (which breaks stub compilation).
     */
    @Test
    fun `Test reverting covariant override prefers exact-erasure interface over broader superclass`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles = arrayOf(KnownConfigFiles.configEmptyApiFlags),
            checkCompilation = true,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            public abstract class Base {
                                public Base() {}
                                public abstract Object get();
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public interface StringGetter {
                                String get();
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            public abstract class Sub extends Base implements StringGetter {
                                public Sub() {}

                                @FlaggedApi("test.pkg.reverted_flag")
                                @Override
                                public abstract String get();
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public abstract class Base {
                        ctor public Base();
                        method public abstract Object get();
                      }
                      public interface StringGetter {
                        method public String get();
                      }
                      public abstract class Sub extends test.pkg.Base implements test.pkg.StringGetter {
                        ctor public Sub();
                      }
                    }
                """,

            // CompatibilityCheck's `findMethod` resolves `Base.get()` (`Object`) before
            // `StringGetter.get()` (`String`) on the elided previously released `Sub`.
            extraArguments = arrayOf("--hide", "ChangedType"),
            expectedApiSignature =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public abstract class Base {
                        ctor public Base();
                        method public abstract Object get();
                      }
                      public interface StringGetter {
                        method public String get();
                      }
                      public abstract class Sub extends test.pkg.Base implements test.pkg.StringGetter {
                        ctor public Sub();
                        method public abstract String get();
                      }
                    }
                """,
            expectedStubFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public abstract class Base {
                            public Base() { throw new RuntimeException("Stub!"); }
                            public abstract java.lang.Object get();
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public interface StringGetter {
                            public java.lang.String get();
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public abstract class Sub extends test.pkg.Base implements test.pkg.StringGetter {
                            public Sub() { throw new RuntimeException("Stub!"); }
                            public abstract java.lang.String get();
                            }
                        """
                    ),
                ),
            format = FileFormat.V2,
        )
    }

    /**
     * Verify that reverting a `@FlaggedApi` override of a superclass method that was `final` in the
     * previously released API (un-finalized under the same reverted flag) does not duplicate or
     * unhide the `final` method on the subclass (which would fail stub compilation).
     */
    @Test
    fun `Test reverting override of previously final superclass method does not emit final override`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles = arrayOf(KnownConfigFiles.configEmptyApiFlags),
            checkCompilation = true,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            public class Base {
                                public Base() {}

                                @FlaggedApi("test.pkg.reverted_flag")
                                public void foo() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            public class Sub extends Base {
                                public Sub() {}

                                @FlaggedApi("test.pkg.reverted_flag")
                                @Override
                                public void foo() {}
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class Base {
                        ctor public Base();
                        method public final void foo();
                      }
                      public class Sub extends test.pkg.Base {
                        ctor public Sub();
                      }
                    }
                """,
            expectedApiSignature =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class Base {
                        ctor public Base();
                        method public final void foo();
                      }
                      public class Sub extends test.pkg.Base {
                        ctor public Sub();
                      }
                    }
                """,
            expectedStubFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class Base {
                            public Base() { throw new RuntimeException("Stub!"); }
                            public final void foo() { throw new RuntimeException("Stub!"); }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class Sub extends test.pkg.Base {
                            public Sub() { throw new RuntimeException("Stub!"); }
                            }
                        """
                    ),
                ),
            format = FileFormat.V2,
        )
    }

    /**
     * Verify that reverting a `@FlaggedApi` override on a wider-surface (`@SystemApi`) class
     * implementing a narrower-surface (`public`) abstract interface method preserves the wider
     * surface's `ApiVariantSet` so the non-elidable override is emitted in Format 5.0 `system`
     * delta signatures rather than being dropped as `public`.
     */
    @Test
    fun `Test reverting wider-surface override of narrower-surface interface preserves wider surface`() {
        check(
            apiSurface = KnownApiSurface.SYSTEM,
            configFiles = arrayOf(KnownConfigFiles.configEmptyApiFlags),
            checkCompilation = true,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package base.pkg;

                            public interface PublicItf {
                                void foo();
                            }
                        """
                    ),
                    java(
                        """
                            package sys.pkg;

                            import android.annotation.FlaggedApi;
                            import android.annotation.SystemApi;
                            import base.pkg.PublicItf;

                            @SystemApi
                            public class SystemSub implements PublicItf {
                                public SystemSub() {}

                                /** @deprecated */
                                @Deprecated
                                @FlaggedApi("test.pkg.reverted_flag")
                                @Override
                                public void foo() {}
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleasedList =
                listOf(
                    """
                        // Signature format: 2.0
                        package base.pkg {
                          public interface PublicItf {
                            method public void foo();
                          }
                        }
                    """,
                    """
                        // Signature format: 2.0
                        package sys.pkg {
                          public class SystemSub implements base.pkg.PublicItf {
                            ctor public SystemSub();
                          }
                        }
                    """,
                ),
            expectedApiSignature =
                """
                    // Signature format: 5.0
                    package sys.pkg {
                      public class SystemSub implements base.pkg.PublicItf {
                        ctor public SystemSub();
                        method public void foo();
                      }
                    }
                """,
            format = FileFormat.V5,
        )
    }

    /**
     * Verify that when a previously released class has a `KEEP` `@FlaggedApi` annotation (e.g.
     * because it adds a new superinterface) and its previously released constructor, field, and
     * method each have a reverted `@FlaggedApi` change (e.g. `@Deprecated`), the reverted members
     * preserve `wasPreviouslyReleased` in the snapshot and do NOT gain `@RequiresFlag` in generated
     * stubs, while genuinely new members do.
     */
    @Test
    fun `Test reverted previously released members do not gain RequiresFlag in stubs`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles =
                arrayOf(
                    xml(
                        "config.xml",
                        """
                            <config xmlns="http://www.google.com/tools/metalava/config">
                              <api-flags>
                                <api-flag package="test.pkg" name="kept_flag" mutability="mutable" status="enabled"/>
                                <api-flag package="test.pkg" name="reverted_flag" mutability="immutable" status="disabled"/>
                              </api-flags>
                            </config>
                        """,
                    )
                ),
            checkCompilation = true,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            public interface DefaultInterface {
                                default void onAction() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            @FlaggedApi("test.pkg.kept_flag")
                            public class Host implements DefaultInterface, AutoCloseable {
                                /** @deprecated */
                                @Deprecated
                                @FlaggedApi("test.pkg.reverted_flag")
                                public Host() {}

                                /** @deprecated */
                                @Deprecated
                                @FlaggedApi("test.pkg.reverted_flag")
                                public static final int OLD_FIELD = 1;

                                /** @deprecated */
                                @Deprecated
                                @FlaggedApi("test.pkg.reverted_flag")
                                public void oldMethod() {}

                                /** @deprecated */
                                @Deprecated
                                @FlaggedApi("test.pkg.reverted_flag")
                                @Override
                                public void onAction() {}

                                @Override
                                public void close() {}
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public interface DefaultInterface {
                        method public default void onAction();
                      }
                      public class Host implements test.pkg.DefaultInterface {
                        ctor public Host();
                        method public void oldMethod();
                        field public static final int OLD_FIELD = 1;
                      }
                    }
                """,
            expectedStubFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public interface DefaultInterface {
                            public default void onAction() { throw new RuntimeException("Stub!"); }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class Host implements java.lang.AutoCloseable, test.pkg.DefaultInterface {
                            /** */
                            public Host() { throw new RuntimeException("Stub!"); }
                            @android.annotation.RequiresFlag("test.pkg.kept_flag")
                            public void close() { throw new RuntimeException("Stub!"); }
                            /** */
                            public void oldMethod() { throw new RuntimeException("Stub!"); }
                            /** */
                            public void onAction() { throw new RuntimeException("Stub!"); }
                            /** */
                            public static final int OLD_FIELD = 1;
                            }
                        """
                    ),
                ),
            format = FileFormat.V2,
        )
    }

    /**
     * Verify that `SelectedApiUpdater` resolves super methods via `effectiveSuperMethods()` rather
     * than raw source `superMethods()`, so a kept method on a class whose `implements` clause
     * reverted is not falsely reverted because of a reverted method on the reverted interface.
     */
    @Test
    fun `Test SelectedApiUpdater uses effectiveSuperMethods for revert propagation`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles =
                arrayOf(
                    xml(
                        "config.xml",
                        """
                            <config xmlns="http://www.google.com/tools/metalava/config">
                              <api-flags>
                                <api-flag package="test.pkg" name="kept_flag" mutability="mutable" status="enabled"/>
                                <api-flag package="test.pkg" name="reverted_flag" mutability="immutable" status="disabled"/>
                              </api-flags>
                            </config>
                        """,
                    )
                ),
            checkCompilation = true,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            public interface ExistingInterface {
                                @FlaggedApi("test.pkg.reverted_flag")
                                default void doWork() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            @FlaggedApi("test.pkg.reverted_flag")
                            public class Host implements ExistingInterface {
                                public Host() {}

                                @FlaggedApi("test.pkg.kept_flag")
                                @Override
                                public void doWork() {}
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public interface ExistingInterface {
                      }
                      public class Host {
                        ctor public Host();
                      }
                    }
                """,
            expectedApiSignature =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public interface ExistingInterface {
                      }
                      public class Host {
                        ctor public Host();
                        method @FlaggedApi("test.pkg.kept_flag") public void doWork();
                      }
                    }
                """,
            format = FileFormat.V2,
        )
    }

    /**
     * Verify that an unannotated previously released class referencing a newly added `@FlaggedApi`
     * interface as both a supertype and a type parameter bound continues to report both
     * `HiddenSuperclass` and `ReferencesHidden` when the flag is unfinalized, since reverting the
     * flag would strip the interface without reverting the class.
     */
    @Test
    fun `Test unannotated previously released class implementing newly added FlaggedApi interface`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles =
                arrayOf(
                    xml(
                        "config-flags.xml",
                        """
                            <config xmlns="http://www.google.com/tools/metalava/config">
                                <api-flags>
                                    <api-flag package="test.pkg" name="kept_flag" mutability="mutable" status="enabled"/>
                                </api-flags>
                            </config>
                        """,
                    ),
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            @FlaggedApi("test.pkg.kept_flag")
                            public interface NewInterface {}
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public class Foo<T extends NewInterface> implements NewInterface {
                                public Foo() {}
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class Foo {
                        ctor public Foo();
                      }
                    }
                """,
            expectedIssues =
                """
                    src/test/pkg/Foo.java:3: warning: Public class test.pkg.Foo stripped of unavailable superclass test.pkg.NewInterface [HiddenSuperclass]
                    src/test/pkg/Foo.java:3: error: Class test.pkg.NewInterface is guarded by @FlaggedApi(test.pkg.kept_flag) but was referenced (as type parameter) from public class test.pkg.Foo [ReferencesHidden]
                """,
            expectedApiSignature =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class Foo<T extends test.pkg.NewInterface> implements test.pkg.NewInterface {
                        ctor public Foo();
                      }
                      @FlaggedApi("test.pkg.kept_flag") public interface NewInterface {
                      }
                    }
                """,
            format = FileFormat.V2,
        )
    }

    /**
     * Verify that `ApiAnalyzer.handleStripping` inspects effective post-revert member signatures
     * and deprecation status rather than reporting false-positive `ReferencesDeprecated` or
     * `ExtendsDeprecated` diagnostics on changes that are reverted.
     */
    @Test
    fun `Test ApiAnalyzer handleStripping uses effective post-revert signatures and deprecation`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles = arrayOf(KnownConfigFiles.configEmptyApiFlags),
            extraArguments =
                arrayOf(
                    "--warning",
                    "ReferencesDeprecated",
                    "--warning",
                    "ExtendsDeprecated",
                    "--hide",
                    "ChangedType",
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            /** @deprecated */
                            @Deprecated
                            public class AlreadyDeprecated {
                                public AlreadyDeprecated() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            /** @deprecated */
                            @Deprecated
                            @FlaggedApi("test.pkg.reverted_flag")
                            public class NewlyDeprecated {
                                public NewlyDeprecated() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public class Child extends NewlyDeprecated {
                                public Child() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;
                            import java.util.List;

                            public class Host {
                                public Host() {}

                                @FlaggedApi("test.pkg.reverted_flag")
                                public List<AlreadyDeprecated> getList() { return null; }

                                @FlaggedApi("test.pkg.reverted_flag")
                                public void accept(List<AlreadyDeprecated> list) {}

                                public void useNewlyDeprecated(NewlyDeprecated value) {}
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      @Deprecated public class AlreadyDeprecated {
                        ctor @Deprecated public AlreadyDeprecated();
                      }
                      public class Child extends test.pkg.NewlyDeprecated {
                        ctor public Child();
                      }
                      public class Host {
                        ctor public Host();
                        method public void accept(java.util.List);
                        method public java.util.List getList();
                        method public void useNewlyDeprecated(test.pkg.NewlyDeprecated);
                      }
                      public class NewlyDeprecated {
                        ctor public NewlyDeprecated();
                      }
                    }
                """,
            expectedIssues = "",
            expectedApiSignature =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      @Deprecated public class AlreadyDeprecated {
                        ctor @Deprecated public AlreadyDeprecated();
                      }
                      public class Child extends test.pkg.NewlyDeprecated {
                        ctor public Child();
                      }
                      public class Host {
                        ctor public Host();
                        method public void accept(java.util.List);
                        method public java.util.List getList();
                        method public void useNewlyDeprecated(test.pkg.NewlyDeprecated);
                      }
                      public class NewlyDeprecated {
                        ctor public NewlyDeprecated();
                      }
                    }
                """,
            format = FileFormat.V2,
        )
    }

    /**
     * Verify that a newly added (unreleased) class overriding both a finalized super method and a
     * kept `@FlaggedApi` super method with the same erased signature still reports an unguarded
     * reference to a `@FlaggedApi` exception in its `throws` clause (since reverting `flag_b` keeps
     * `C.foo()` in the API via `A.foo()` without reverting `C.foo()`'s signature).
     */
    @Test
    fun `Test unreleased class overriding finalized and kept super methods checks code references`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles =
                arrayOf(
                    xml(
                        "config-flags.xml",
                        """
                            <config xmlns="http://www.google.com/tools/metalava/config">
                                <api-flags>
                                    <api-flag package="test.pkg" name="flag_b" mutability="mutable" status="enabled"/>
                                </api-flags>
                            </config>
                        """,
                    ),
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            public interface A {
                                void foo();
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            public interface B {
                                @FlaggedApi("test.pkg.flag_b")
                                default void foo() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            @FlaggedApi("test.pkg.flag_b")
                            public class FlaggedException extends RuntimeException {
                                public FlaggedException() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public class C implements A, B {
                                public C() {}

                                @Override
                                public void foo() throws FlaggedException {}
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public interface A {
                        method public void foo();
                      }
                      public interface B {
                      }
                    }
                """,
            expectedIssues =
                """
                    src/test/pkg/C.java:7: error: Class test.pkg.FlaggedException is guarded by @FlaggedApi(test.pkg.flag_b) but was referenced (as exception) from public method test.pkg.C.foo() [ReferencesHidden]
                """,
            format = FileFormat.V2,
        )
    }

    /**
     * Verify that when a previously released Kotlin property is newly `@Deprecated` under a
     * reverted `@FlaggedApi` against a Format 2.0 `previouslyReleasedCodebase` (where the getter
     * reverts to the non-deprecated Format 2.0 method while the `PropertyItem` itself has `revert
     * == true` and `revertItem == null`), `ApiAnalyzer.handleStripping` still reports
     * `ReferencesDeprecated` on the reverted getter rather than consulting the unreverted source
     * property's deprecation.
     */
    @RequiresCapabilities(Capability.KOTLIN)
    @Test
    fun `Test reverted Kotlin property deprecation against Format 2_0 does not suppress ReferencesDeprecated`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles = arrayOf(KnownConfigFiles.configEmptyApiFlags),
            extraArguments =
                arrayOf(
                    "--warning",
                    "ReferencesDeprecated",
                    "--hide",
                    "RemovedFromKotlin",
                ),
            sourceFiles =
                arrayOf(
                    kotlin(
                        """
                            package test.pkg

                            import android.annotation.FlaggedApi

                            @Deprecated("old")
                            class DeprecatedType

                            @FlaggedApi("test.pkg.reverted_flag")
                            class Host {
                                @Deprecated("reverted")
                                val prop: DeprecatedType = DeprecatedType()
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      @Deprecated public final class DeprecatedType {
                        ctor @Deprecated public DeprecatedType();
                      }
                      public final class Host {
                        ctor public Host();
                        method @NonNull public test.pkg.DeprecatedType getProp();
                      }
                    }
                """,
            expectedIssues =
                """
                    src/test/pkg/DeprecatedType.kt:11: warning: Return type references deprecated type test.pkg.DeprecatedType in test.pkg.Host.getProp(): this method should also be deprecated [ReferencesDeprecated]
                """,
            format = FileFormat.V4,
        )
    }

    /**
     * Verify that:
     * 1. A previously released member annotated with `@RemovedFromApi` and a finalized
     *    `@FlaggedApi` inside a previously released class whose own `@FlaggedApi` is reverted moves
     *    to the removed API rather than inheriting the enclosing class's revert state.
     * 2. Unreleased members inside that reverted class — whether unannotated or annotated with
     *    `@RemovedFromApi` and an unfinalized (`KEEP` or `REVERT`) `@FlaggedApi` — remain hidden
     *    when the enclosing class reverts.
     * 3. A previously released subclass method with a finalized `@RemovedFromApi @FlaggedApi` moves
     *    to the removed API even when a previously released superclass declares a matching
     *    `@FlaggedApi` method that is hidden on revert.
     */
    @Test
    fun `Test finalized RemovedFromApi member inside reverted class`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles =
                arrayOf(
                    xml(
                        "config-flags.xml",
                        """
                            <config xmlns="http://www.google.com/tools/metalava/config">
                                <api-flags>
                                    <api-flag package="test.pkg" name="finalized_flag" mutability="immutable" status="enabled"/>
                                    <api-flag package="test.pkg" name="kept_removed_flag" mutability="mutable" status="enabled"/>
                                    <api-flag package="test.pkg" name="reverted_removed_flag" mutability="immutable" status="disabled"/>
                                </api-flags>
                            </config>
                        """,
                    ),
                ),
            checkCompilation = true,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;
                            import android.annotation.RemovedFromApi;

                            @FlaggedApi("test.pkg.reverted_flag")
                            public class Foo {
                                public Foo() {}

                                @RemovedFromApi
                                @FlaggedApi("test.pkg.finalized_flag")
                                public void finalizedRemoved() {}

                                @RemovedFromApi
                                @FlaggedApi("test.pkg.kept_removed_flag")
                                public void keptRemovedNewMethod() {}

                                @RemovedFromApi
                                @FlaggedApi("test.pkg.reverted_removed_flag")
                                public void revertedRemovedNewMethod() {}

                                public void unannotatedNewMethod() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            public class Super {
                                public Super() {}

                                @FlaggedApi("test.pkg.reverted_flag")
                                public void overriddenRemoved() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;
                            import android.annotation.RemovedFromApi;

                            public class Sub extends Super {
                                public Sub() {}

                                @RemovedFromApi
                                @FlaggedApi("test.pkg.finalized_flag")
                                @Override
                                public void overriddenRemoved() {}
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class Foo {
                        ctor public Foo();
                        method public void finalizedRemoved();
                      }
                      public class Sub extends test.pkg.Super {
                        ctor public Sub();
                        method public void overriddenRemoved();
                      }
                      public class Super {
                        ctor public Super();
                      }
                    }
                """,
            extraArguments =
                arrayOf(
                    "--hide",
                    CompatibilityIssues.REMOVED_METHOD.name,
                ),
            expectedApiSignature =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class Foo {
                        ctor public Foo();
                      }
                      public class Sub extends test.pkg.Super {
                        ctor public Sub();
                      }
                      public class Super {
                        ctor public Super();
                      }
                    }
                """,
            removedApi =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class Foo {
                        method public void finalizedRemoved();
                      }
                      public class Sub extends test.pkg.Super {
                        method public void overriddenRemoved();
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
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class Sub extends test.pkg.Super {
                            public Sub() { throw new RuntimeException("Stub!"); }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class Super {
                            public Super() { throw new RuntimeException("Stub!"); }
                            }
                        """
                    ),
                ),
            format = FileFormat.V2,
        )
    }

    /**
     * Verify that an unannotated previously released member inside a class marked with a finalized
     * `@RemovedFromApi @FlaggedApi` stays in the removed API even when it overrides a reverted
     * `@FlaggedApi` method on its superclass (`parent.removed == true`).
     */
    @Test
    fun `Test member of finalized RemovedFromApi class overriding reverted super method`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles =
                arrayOf(
                    xml(
                        "config-flags.xml",
                        """
                            <config xmlns="http://www.google.com/tools/metalava/config">
                                <api-flags>
                                    <api-flag package="test.pkg" name="finalized_flag" mutability="immutable" status="enabled"/>
                                </api-flags>
                            </config>
                        """,
                    ),
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            public class Super {
                                public Super() {}

                                @FlaggedApi("test.pkg.reverted_flag")
                                public void overriddenRemoved() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;
                            import android.annotation.RemovedFromApi;

                            @RemovedFromApi
                            @FlaggedApi("test.pkg.finalized_flag")
                            public class RemovedSub extends Super {
                                public RemovedSub() {}

                                @Override
                                public void overriddenRemoved() {}
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class RemovedSub extends test.pkg.Super {
                        ctor public RemovedSub();
                        method public void overriddenRemoved();
                      }
                      public class Super {
                        ctor public Super();
                      }
                    }
                """,
            extraArguments =
                arrayOf(
                    "--hide",
                    CompatibilityIssues.REMOVED_CLASS.name,
                ),
            expectedApiSignature =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class Super {
                        ctor public Super();
                      }
                    }
                """,
            removedApi =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class RemovedSub extends test.pkg.Super {
                        ctor public RemovedSub();
                        method public void overriddenRemoved();
                      }
                    }
                """,
            format = FileFormat.V2,
        )
    }

    /**
     * Verify that a previously released member marked with Javadoc `@removed` moves to the removed
     * API rather than reverting into the core API when enclosed in a reverted class or overriding a
     * reverted superclass method (`item.hasRemovedDocTag == true`).
     */
    @Test
    fun `Test removed doc tag member inside reverted class or overriding reverted super method`() {
        check(
            configFiles = arrayOf(KnownConfigFiles.configEmptyApiFlags),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            @FlaggedApi("test.pkg.reverted_flag")
                            public class Foo {
                                public Foo() {}

                                /** @removed */
                                public void docRemoved() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            public class Super {
                                public Super() {}

                                @FlaggedApi("test.pkg.reverted_flag")
                                public void overriddenDocRemoved() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public class Sub extends Super {
                                public Sub() {}

                                /** @removed */
                                @Override
                                public void overriddenDocRemoved() {}
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class Foo {
                        ctor public Foo();
                        method public void docRemoved();
                      }
                      public class Sub extends test.pkg.Super {
                        ctor public Sub();
                        method public void overriddenDocRemoved();
                      }
                      public class Super {
                        ctor public Super();
                      }
                    }
                """,
            extraArguments =
                arrayOf(
                    "--hide",
                    CompatibilityIssues.REMOVED_METHOD.name,
                ),
            expectedApiSignature =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class Foo {
                        ctor public Foo();
                      }
                      public class Sub extends test.pkg.Super {
                        ctor public Sub();
                      }
                      public class Super {
                        ctor public Super();
                      }
                    }
                """,
            removedApi =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class Foo {
                        method public void docRemoved();
                      }
                      public class Sub extends test.pkg.Super {
                        method public void overriddenDocRemoved();
                      }
                    }
                """,
            format = FileFormat.V2,
        )
    }

    /**
     * Verify that previously released members annotated with `@RemovedFromApi` and a `KEEP`
     * `@FlaggedApi` inside a reverted previously released class or overriding a reverted super
     * method do NOT inherit revert (which would silently drop `@ForRemoval` and `@FlaggedApi`),
     * while unreleased `@RemovedFromApi @FlaggedApi(KEEP)` members inside a reverted class still
     * inherit revert and remain hidden.
     */
    @Test
    fun `Test previously released kept RemovedFromApi member inside reverted class`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles =
                arrayOf(
                    xml(
                        "config-flags.xml",
                        """
                            <config xmlns="http://www.google.com/tools/metalava/config">
                                <api-flags>
                                    <api-flag package="test.pkg" name="kept_removed_flag" mutability="mutable" status="enabled"/>
                                </api-flags>
                            </config>
                        """,
                    ),
                ),
            checkCompilation = true,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;
                            import android.annotation.RemovedFromApi;

                            public interface DefaultBase {
                                @RemovedFromApi
                                @FlaggedApi("test.pkg.kept_removed_flag")
                                default void elidedKeptRemoved() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;
                            import android.annotation.RemovedFromApi;

                            @FlaggedApi("test.pkg.reverted_flag")
                            public class Foo implements DefaultBase {
                                public Foo() {}

                                @RemovedFromApi
                                @FlaggedApi("test.pkg.kept_removed_flag")
                                public void keptRemovedReleased() {}

                                /** @deprecated */
                                @Deprecated
                                @RemovedFromApi
                                @FlaggedApi("test.pkg.kept_removed_flag")
                                @Override
                                public void elidedKeptRemoved() {}

                                @RemovedFromApi
                                @FlaggedApi("test.pkg.kept_removed_flag")
                                public void keptRemovedNew() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            public class Super {
                                public Super() {}

                                @FlaggedApi("test.pkg.reverted_flag")
                                public void overriddenKeptRemoved() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;
                            import android.annotation.RemovedFromApi;

                            public class Sub extends Super {
                                public Sub() {}

                                @RemovedFromApi
                                @FlaggedApi("test.pkg.kept_removed_flag")
                                @Override
                                public void overriddenKeptRemoved() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;
                            import android.annotation.RemovedFromApi;

                            @RemovedFromApi
                            @FlaggedApi("test.pkg.kept_removed_flag")
                            public class KeptRemovedSub extends Super {
                                public KeptRemovedSub() {}

                                /** @deprecated */
                                @Deprecated
                                @Override
                                public void overriddenKeptRemoved() {}
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public interface DefaultBase {
                        method public default void elidedKeptRemoved();
                      }
                      public class Foo implements test.pkg.DefaultBase {
                        ctor public Foo();
                        method public void keptRemovedReleased();
                      }
                      public class KeptRemovedSub extends test.pkg.Super {
                        ctor public KeptRemovedSub();
                        method public void overriddenKeptRemoved();
                      }
                      public class Sub extends test.pkg.Super {
                        ctor public Sub();
                        method public void overriddenKeptRemoved();
                      }
                      public class Super {
                        ctor public Super();
                      }
                    }
                """,
            expectedApiSignature =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public interface DefaultBase {
                        method @ForRemoval @FlaggedApi("test.pkg.kept_removed_flag") public default void elidedKeptRemoved();
                      }
                      public class Foo implements test.pkg.DefaultBase {
                        ctor public Foo();
                        method @ForRemoval @Deprecated @FlaggedApi("test.pkg.kept_removed_flag") public void elidedKeptRemoved();
                        method @ForRemoval @FlaggedApi("test.pkg.kept_removed_flag") public void keptRemovedReleased();
                      }
                      @ForRemoval @FlaggedApi("test.pkg.kept_removed_flag") public class KeptRemovedSub extends test.pkg.Super {
                        ctor public KeptRemovedSub();
                        method @Deprecated public void overriddenKeptRemoved();
                      }
                      public class Sub extends test.pkg.Super {
                        ctor public Sub();
                        method @ForRemoval @FlaggedApi("test.pkg.kept_removed_flag") public void overriddenKeptRemoved();
                      }
                      public class Super {
                        ctor public Super();
                      }
                    }
                """,
            format = FileFormat.V2,
        )
    }

    /**
     * Verify that previously released Kotlin properties (`const val`, `@JvmField`, and
     * getter-backed `val`) annotated with `@RemovedFromApi @FlaggedApi(KEEP)` inside a reverted
     * class retain `@ForRemoval @FlaggedApi` against a Format 2.0 previously released signature
     * file (which emits only the backing field or getter rather than a `property` declaration).
     */
    @RequiresCapabilities(Capability.KOTLIN)
    @Test
    fun `Test previously released kept RemovedFromApi Kotlin properties inside reverted class`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles =
                arrayOf(
                    xml(
                        "config-flags.xml",
                        """
                            <config xmlns="http://www.google.com/tools/metalava/config">
                                <api-flags>
                                    <api-flag package="test.pkg" name="kept_removed_flag" mutability="mutable" status="enabled"/>
                                </api-flags>
                            </config>
                        """,
                    ),
                ),
            extraArguments =
                arrayOf(
                    "--hide",
                    "RemovedFromKotlin",
                ),
            sourceFiles =
                arrayOf(
                    kotlin(
                        """
                            package test.pkg

                            import android.annotation.FlaggedApi
                            import android.annotation.RemovedFromApi

                            @FlaggedApi("test.pkg.reverted_flag")
                            object Foo {
                                @get:RemovedFromApi
                                @get:FlaggedApi("test.pkg.kept_removed_flag")
                                val keptProp: Int = 1

                                @RemovedFromApi
                                @FlaggedApi("test.pkg.kept_removed_flag")
                                @JvmField
                                val keptJvmField: Int = 2

                                @RemovedFromApi
                                @FlaggedApi("test.pkg.kept_removed_flag")
                                const val KEPT_CONST: Int = 3
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public final class Foo {
                        method public int getKeptProp();
                        field public static final test.pkg.Foo INSTANCE;
                        field public static final int KEPT_CONST = 3;
                        field public static final int keptJvmField;
                      }
                    }
                """,
            expectedApiSignature =
                """
                    // Signature format: 4.0
                    package test.pkg {
                      public final class Foo {
                        method @InaccessibleFromKotlin @ForRemoval @FlaggedApi("test.pkg.kept_removed_flag") public int getKeptProp();
                        property @ForRemoval @FlaggedApi("test.pkg.kept_removed_flag") public int keptProp;
                        field public static final test.pkg.Foo! INSTANCE;
                        field @ForRemoval @FlaggedApi("test.pkg.kept_removed_flag") public static final int KEPT_CONST = 3; // 0x3
                        field @ForRemoval @FlaggedApi("test.pkg.kept_removed_flag") public static final int keptJvmField;
                      }
                    }
                """,
            format = FileFormat.V4,
        )
    }

    /**
     * Verify that previously released items scheduled for removal (`@RemovedFromApi` +
     * `@FlaggedApi(KEEP)`) do not inherit enclosing-class or super-method addition flags in
     * `codeReferenceFlagState` or `deprecatedFlagState`, since they do not inherit revert when
     * those addition flags revert.
     */
    @Test
    fun `Test previously released FlaggedForRemoval items do not inherit code or deprecated flags`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            docStubs = true,
            configFiles =
                arrayOf(
                    xml(
                        "config-flags.xml",
                        """
                            <config xmlns="http://www.google.com/tools/metalava/config">
                                <api-flags>
                                    <api-flag package="test.pkg" name="add_flag" mutability="mutable" status="enabled"/>
                                    <api-flag package="test.pkg" name="remove_flag" mutability="mutable" status="enabled"/>
                                </api-flags>
                            </config>
                        """,
                    ),
                ),
            extraArguments =
                arrayOf(
                    "--hide",
                    "ChangedType",
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            @FlaggedApi("test.pkg.add_flag")
                            public class NewType {
                                public NewType() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;
                            import android.annotation.RemovedFromApi;

                            @FlaggedApi("test.pkg.add_flag")
                            public class Foo {
                                public Foo() {}

                                @RemovedFromApi
                                @FlaggedApi("test.pkg.remove_flag")
                                public NewType oldMethod() { return null; }

                                /** @deprecated Use {@link NewType} instead. */
                                @Deprecated
                                @RemovedFromApi
                                @FlaggedApi("test.pkg.remove_flag")
                                public void deprecatedMethod() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            public class Base {
                                public Base() {}

                                @FlaggedApi("test.pkg.add_flag")
                                public NewType getVal() { return null; }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;
                            import android.annotation.RemovedFromApi;

                            @RemovedFromApi
                            @FlaggedApi("test.pkg.remove_flag")
                            public class Sub extends Base {
                                public Sub() {}

                                @Override
                                public NewType getVal() { return null; }
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class Base {
                        ctor public Base();
                      }
                      public class Foo {
                        ctor public Foo();
                        method public Object oldMethod();
                        method public void deprecatedMethod();
                      }
                      public class Sub extends test.pkg.Base {
                        ctor public Sub();
                        method public Object getVal();
                      }
                    }
                """,
            expectedIssues =
                """
                    src/test/pkg/Foo.java:12: error: Class test.pkg.NewType is guarded by @FlaggedApi(test.pkg.add_flag) but was referenced (in return type) from public method test.pkg.Foo.oldMethod() [ReferencesHidden]
                    src/test/pkg/Foo.java:14: warning: Class test.pkg.NewType is guarded by @FlaggedApi(test.pkg.add_flag) (ErrorWhenNew) [HiddenDocReference]
                    src/test/pkg/Sub.java:12: error: Class test.pkg.NewType is guarded by @FlaggedApi(test.pkg.add_flag) but was referenced (in return type) from public method test.pkg.Sub.getVal() [ReferencesHidden]
                """,
            expectedStubFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class Base {
                            public Base() { throw new RuntimeException("Stub!"); }
                            @$ANDROID_FLAGGED_API("test.pkg.add_flag")
                            public test.pkg.NewType getVal() { throw new RuntimeException("Stub!"); }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class Foo {
                            public Foo() { throw new RuntimeException("Stub!"); }
                            /** @deprecated Use ERROR[guarded by @FlaggedApi(test.pkg.add_flag): NewType] instead. */
                            @Deprecated
                            public void deprecatedMethod() { throw new RuntimeException("Stub!"); }
                            public test.pkg.NewType oldMethod() { throw new RuntimeException("Stub!"); }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            @$ANDROID_FLAGGED_API("test.pkg.add_flag")
                            public class NewType {
                            @$ANDROID_FLAGGED_API("test.pkg.add_flag")
                            public NewType() { throw new RuntimeException("Stub!"); }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class Sub extends test.pkg.Base {
                            public Sub() { throw new RuntimeException("Stub!"); }
                            public test.pkg.NewType getVal() { throw new RuntimeException("Stub!"); }
                            }
                        """
                    ),
                ),
            skipEmitPackages = listOf(ANDROID_ANNOTATION_PACKAGE),
            format = FileFormat.V2,
        )
    }

    /**
     * Verify that previously released elided overrides scheduled for removal (`@RemovedFromApi` +
     * `@FlaggedApi(KEEP)`, directly or via a nested `forRemoval` class) do not inherit enclosing
     * addition flags in `flagState` or `codeReferenceFlagState`.
     */
    @Test
    fun `Test previously released elided override FlaggedForRemoval does not inherit enclosing addition flag`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles =
                arrayOf(
                    xml(
                        "config-flags.xml",
                        """
                            <config xmlns="http://www.google.com/tools/metalava/config">
                                <api-flags>
                                    <api-flag package="test.pkg" name="add_flag" mutability="mutable" status="enabled"/>
                                    <api-flag package="test.pkg" name="remove_flag" mutability="mutable" status="enabled"/>
                                </api-flags>
                            </config>
                        """,
                    ),
                ),
            extraArguments =
                arrayOf(
                    "--hide",
                    "ChangedType",
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            @FlaggedApi("test.pkg.add_flag")
                            public class NewType {
                                public NewType() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;
                            import android.annotation.RemovedFromApi;

                            public interface DefaultBase {
                                @RemovedFromApi
                                @FlaggedApi("test.pkg.remove_flag")
                                default Object elidedMethod() { return null; }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;
                            import android.annotation.RemovedFromApi;

                            @FlaggedApi("test.pkg.add_flag")
                            public class Sub implements DefaultBase {
                                public Sub() {}

                                @RemovedFromApi
                                @FlaggedApi("test.pkg.remove_flag")
                                @Override
                                public NewType elidedMethod() { return null; }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;
                            import android.annotation.RemovedFromApi;

                            @FlaggedApi("test.pkg.add_flag")
                            public class Outer {
                                public Outer() {}

                                @RemovedFromApi
                                @FlaggedApi("test.pkg.remove_flag")
                                public static class RemovedNested implements DefaultBase {
                                    public RemovedNested() {}

                                    @Override
                                    public NewType elidedMethod() { return null; }
                                }
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public interface DefaultBase {
                        method public default Object elidedMethod();
                      }
                      public class Outer {
                        ctor public Outer();
                      }
                      public static class Outer.RemovedNested implements test.pkg.DefaultBase {
                        ctor public Outer.RemovedNested();
                      }
                      public class Sub implements test.pkg.DefaultBase {
                        ctor public Sub();
                      }
                    }
                """,
            expectedIssues =
                """
                    src/test/pkg/Outer.java:16: error: Class test.pkg.NewType is guarded by @FlaggedApi(test.pkg.add_flag) but was referenced (in return type) from public method test.pkg.Outer.RemovedNested.elidedMethod() [ReferencesHidden]
                    src/test/pkg/Sub.java:13: error: Class test.pkg.NewType is guarded by @FlaggedApi(test.pkg.add_flag) but was referenced (in return type) from public method test.pkg.Sub.elidedMethod() [ReferencesHidden]
                """,
            format = FileFormat.V2,
        )
    }

    /**
     * Verify that a previously released Format 2.0 getter-backed Kotlin property scheduled for
     * removal (`@RemovedFromApi @FlaggedApi(KEEP)`) inside a `@FlaggedApi` class does not inherit
     * the enclosing class's addition flag in `flagState` or `codeReferenceFlagState`.
     */
    @RequiresCapabilities(Capability.KOTLIN)
    @Test
    fun `Test previously released Format 2_0 Kotlin property FlaggedForRemoval does not inherit enclosing addition flag`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles =
                arrayOf(
                    xml(
                        "config-flags.xml",
                        """
                            <config xmlns="http://www.google.com/tools/metalava/config">
                                <api-flags>
                                    <api-flag package="test.pkg" name="add_flag" mutability="mutable" status="enabled"/>
                                    <api-flag package="test.pkg" name="remove_flag" mutability="mutable" status="enabled"/>
                                </api-flags>
                            </config>
                        """,
                    ),
                ),
            extraArguments =
                arrayOf(
                    "--hide",
                    "ChangedType",
                    "--hide",
                    "RemovedFromKotlin",
                ),
            sourceFiles =
                arrayOf(
                    kotlin(
                        """
                            package test.pkg

                            import android.annotation.FlaggedApi
                            import android.annotation.RemovedFromApi

                            @FlaggedApi("test.pkg.add_flag")
                            class NewType

                            @FlaggedApi("test.pkg.add_flag")
                            class Foo {
                                @get:RemovedFromApi
                                @get:FlaggedApi("test.pkg.remove_flag")
                                val keptProp: NewType? = null
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public final class Foo {
                        ctor public Foo();
                        method public Object getKeptProp();
                      }
                    }
                """,
            expectedIssues =
                """
                    src/test/pkg/NewType.kt:13: error: Class test.pkg.NewType is guarded by @FlaggedApi(test.pkg.add_flag) but was referenced (in return type) from public method test.pkg.Foo.getKeptProp() [ReferencesHidden]
                """,
            format = FileFormat.V4,
        )
    }

    /**
     * Verify that reverting an unrelated `@FlaggedApi` interface addition on a `@Deprecated` class
     * preserves a previously released override of a `@Deprecated` superclass method that does not
     * repeat `@Deprecated` in source (which was explicitly emitted in the previously released
     * signature file).
     */
    @Test
    fun `Test reverting class supertype preserves previously released deprecated override`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles = arrayOf(KnownConfigFiles.configEmptyApiFlags),
            checkCompilation = true,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            public interface FlaggedInterface {}
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            /** @deprecated */
                            @Deprecated
                            public class DeprecatedBase {
                                public DeprecatedBase() {}

                                /** @deprecated */
                                @Deprecated
                                public void onStart() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            /** @deprecated */
                            @Deprecated
                            @FlaggedApi("test.pkg.reverted_flag")
                            public class DeprecatedSub extends DeprecatedBase implements FlaggedInterface {
                                public DeprecatedSub() {}

                                @Override
                                public void onStart() {}
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      @Deprecated public class DeprecatedBase {
                        ctor @Deprecated public DeprecatedBase();
                        method @Deprecated public void onStart();
                      }
                      @Deprecated public class DeprecatedSub extends test.pkg.DeprecatedBase {
                        ctor @Deprecated public DeprecatedSub();
                        method @Deprecated public void onStart();
                      }
                      public interface FlaggedInterface {
                      }
                    }
                """,
            expectedApiSignature =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      @Deprecated public class DeprecatedBase {
                        ctor @Deprecated public DeprecatedBase();
                        method @Deprecated public void onStart();
                      }
                      @Deprecated public class DeprecatedSub extends test.pkg.DeprecatedBase {
                        ctor @Deprecated public DeprecatedSub();
                        method @Deprecated public void onStart();
                      }
                      public interface FlaggedInterface {
                      }
                    }
                """,
            format = FileFormat.V2,
        )
    }

    /**
     * Verify that when a `@Deprecated` superclass reverts to its previously released signature
     * (whose method carries a signature-synthesized `@Deprecated` modifier even though source did
     * not repeat `@Deprecated` on the method), a non-reverted `@Deprecated` subclass override that
     * likewise omits `@Deprecated` in source stays elided instead of being spuriously emitted.
     */
    @Test
    fun `Test reverting deprecated superclass preserves elision of deprecated subclass override`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles = arrayOf(KnownConfigFiles.configEmptyApiFlags),
            checkCompilation = true,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            public interface FlaggedInterface {}
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            /** @deprecated */
                            @Deprecated
                            @FlaggedApi("test.pkg.reverted_flag")
                            public class DeprecatedBase implements FlaggedInterface {
                                public DeprecatedBase() {}

                                public void onStart() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            /** @deprecated */
                            @Deprecated
                            public class DeprecatedSub extends DeprecatedBase {
                                public DeprecatedSub() {}

                                @Override
                                public void onStart() {}
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      @Deprecated public class DeprecatedBase {
                        ctor @Deprecated public DeprecatedBase();
                        method @Deprecated public void onStart();
                      }
                      @Deprecated public class DeprecatedSub extends test.pkg.DeprecatedBase {
                        ctor @Deprecated public DeprecatedSub();
                      }
                      public interface FlaggedInterface {
                      }
                    }
                """,
            expectedApiSignature =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      @Deprecated public class DeprecatedBase {
                        ctor @Deprecated public DeprecatedBase();
                        method @Deprecated public void onStart();
                      }
                      @Deprecated public class DeprecatedSub extends test.pkg.DeprecatedBase {
                        ctor @Deprecated public DeprecatedSub();
                      }
                      public interface FlaggedInterface {
                      }
                    }
                """,
            format = FileFormat.V2,
        )
    }

    /**
     * Verify that when a `@Deprecated` superclass reverts to its previously released signature
     * (whose method carries a signature-synthesized `@Deprecated` modifier not repeated in source),
     * an explicitly `@Deprecated` override on a non-deprecated subclass is not falsely elided.
     */
    @Test
    fun `Test reverting deprecated superclass does not elide deprecated override on non-deprecated subclass`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles =
                arrayOf(
                    xml(
                        "config-flags.xml",
                        """
                            <config xmlns="http://www.google.com/tools/metalava/config">
                                <api-flags>
                                    <api-flag package="test.pkg" name="kept_flag" mutability="mutable" status="enabled"/>
                                </api-flags>
                            </config>
                        """,
                    ),
                ),
            checkCompilation = true,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            public interface FlaggedInterface {}
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            /** @deprecated */
                            @Deprecated
                            @FlaggedApi("test.pkg.reverted_flag")
                            public class DeprecatedBase implements FlaggedInterface {
                                public DeprecatedBase() {}

                                public void onStart() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            @FlaggedApi("test.pkg.kept_flag")
                            public class NonDeprecatedSub extends DeprecatedBase {
                                public NonDeprecatedSub() {}

                                /** @deprecated */
                                @Deprecated
                                @Override
                                public void onStart() {}
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      @Deprecated public class DeprecatedBase {
                        ctor @Deprecated public DeprecatedBase();
                        method @Deprecated public void onStart();
                      }
                      public interface FlaggedInterface {
                      }
                      public class NonDeprecatedSub {
                        ctor public NonDeprecatedSub();
                        method @Deprecated public void onStart();
                      }
                    }
                """,
            extraArguments =
                arrayOf(
                    "--hide",
                    CompatibilityIssues.CHANGED_SUPERCLASS.name,
                ),
            expectedApiSignature =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      @Deprecated public class DeprecatedBase {
                        ctor @Deprecated public DeprecatedBase();
                        method @Deprecated public void onStart();
                      }
                      public interface FlaggedInterface {
                      }
                      @FlaggedApi("test.pkg.kept_flag") public class NonDeprecatedSub extends test.pkg.DeprecatedBase {
                        ctor public NonDeprecatedSub();
                        method @Deprecated public void onStart();
                      }
                    }
                """,
            format = FileFormat.V2,
        )
    }

    /**
     * Verify that an undeprecated reverted subclass override whose `revertItem` is synthesized from
     * an undeprecated previously released generic superclass is not falsely elided when the generic
     * superclass is newly `@Deprecated` (without repeating `@Deprecated` on its method) under a
     * kept `@FlaggedApi`.
     */
    @Test
    fun `Test synthesized reverted override not elided against kept deprecated generic superclass`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles =
                arrayOf(
                    xml(
                        "config-flags.xml",
                        """
                            <config xmlns="http://www.google.com/tools/metalava/config">
                                <api-flags>
                                    <api-flag package="test.pkg" name="kept_flag" mutability="mutable" status="enabled"/>
                                </api-flags>
                            </config>
                        """,
                    ),
                ),
            checkCompilation = true,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            /** @deprecated */
                            @Deprecated
                            @FlaggedApi("test.pkg.kept_flag")
                            public class GenericBase<T> {
                                public GenericBase() {}

                                public T get() { return null; }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            public class Sub extends GenericBase<Object> {
                                public Sub() {}

                                @FlaggedApi("test.pkg.reverted_flag")
                                @Override
                                public Object get() { return null; }
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class GenericBase<T> {
                        ctor public GenericBase();
                        method public T get();
                      }
                      public class Sub extends test.pkg.GenericBase<java.lang.Object> {
                        ctor public Sub();
                      }
                    }
                """,
            expectedApiSignature =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      @Deprecated @FlaggedApi("test.pkg.kept_flag") public class GenericBase<T> {
                        ctor @Deprecated public GenericBase();
                        method @Deprecated public T get();
                      }
                      public class Sub extends test.pkg.GenericBase<java.lang.Object> {
                        ctor public Sub();
                        method public Object get();
                      }
                    }
                """,
            format = FileFormat.V2,
        )
    }

    /**
     * Verify that when a previously released outer class reverts its `@Deprecated` modifier while a
     * newly added nested class under a kept `@FlaggedApi` overrides an undeprecated superclass
     * method with `@Deprecated`, the nested override is not elided once the outer class is no
     * longer deprecated.
     */
    @Test
    fun `Test reverting outer class deprecation does not elide kept nested deprecated override`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles =
                arrayOf(
                    xml(
                        "config-flags.xml",
                        """
                            <config xmlns="http://www.google.com/tools/metalava/config">
                                <api-flags>
                                    <api-flag package="test.pkg" name="kept_flag" mutability="mutable" status="enabled"/>
                                </api-flags>
                            </config>
                        """,
                    ),
                ),
            checkCompilation = true,
            sourceFiles =
                arrayOf(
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

                            import android.annotation.FlaggedApi;

                            /** @deprecated */
                            @Deprecated
                            @FlaggedApi("test.pkg.reverted_flag")
                            public class Outer {
                                public Outer() {}

                                @FlaggedApi("test.pkg.kept_flag")
                                public static class Inner extends Base {
                                    public Inner() {}

                                    /** @deprecated */
                                    @Deprecated
                                    @Override
                                    public void foo() {}
                                }
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class Base {
                        ctor public Base();
                        method public void foo();
                      }
                      public class Outer {
                        ctor public Outer();
                      }
                    }
                """,
            expectedApiSignature =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class Base {
                        ctor public Base();
                        method public void foo();
                      }
                      public class Outer {
                        ctor public Outer();
                      }
                      @FlaggedApi("test.pkg.kept_flag") public static class Outer.Inner extends test.pkg.Base {
                        ctor public Outer.Inner();
                        method @Deprecated public void foo();
                      }
                    }
                """,
            format = FileFormat.V2,
        )
    }

    /**
     * Verify that recomputing override elision terminates cleanly without overflowing the stack on
     * a mixed-flag hierarchy inversion cycle (`A extends B` in previous release, `B extends A`
     * under a kept flag, `C extends B` with a `@Deprecated` override that never matches `A.foo()`
     * or `B.foo()`).
     */
    @Test
    fun `Test recomputing override elision terminates on mixed-flag supertype inversion cycle`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles =
                arrayOf(
                    xml(
                        "config-flags.xml",
                        """
                            <config xmlns="http://www.google.com/tools/metalava/config">
                                <api-flags>
                                    <api-flag package="test.pkg" name="kept_flag" mutability="mutable" status="enabled"/>
                                </api-flags>
                            </config>
                        """,
                    ),
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            @FlaggedApi("test.pkg.reverted_flag")
                            public class A {
                                public A() {}

                                public void foo() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            @FlaggedApi("test.pkg.kept_flag")
                            public class B extends A {
                                public B() {}

                                @Override
                                public void foo() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public class C extends B {
                                public C() {}

                                /** @deprecated */
                                @Deprecated
                                @Override
                                public void foo() {}
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class A extends test.pkg.B {
                        ctor public A();
                        method public void foo();
                      }
                      public class B {
                        ctor public B();
                        method public void foo();
                      }
                      public class C extends test.pkg.B {
                        ctor public C();
                        method @Deprecated public void foo();
                      }
                    }
                """,
            extraArguments =
                arrayOf(
                    "--hide",
                    CompatibilityIssues.CHANGED_SUPERCLASS.name,
                ),
            expectedApiSignature =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class A extends test.pkg.B {
                        ctor public A();
                        method public void foo();
                      }
                      @FlaggedApi("test.pkg.kept_flag") public class B extends test.pkg.A {
                        ctor public B();
                      }
                      public class C extends test.pkg.B {
                        ctor public C();
                        method @Deprecated public void foo();
                      }
                    }
                """,
            format = FileFormat.V2,
        )
    }

    /**
     * Verify that when a previously concrete class becomes `abstract` and deletes its public
     * constructor and concrete implementation of an inherited `abstract` method under a reverted
     * flag, reverting restores both the constructor and the concrete method so the generated stubs
     * compile cleanly.
     */
    @Test
    fun `Test reverting abstract class modifier restores deleted concrete method and constructor`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles = arrayOf(KnownConfigFiles.configEmptyApiFlags),
            checkCompilation = true,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            public abstract class AbstractBase {
                                public AbstractBase() {}
                                public abstract void bar();
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            @FlaggedApi("test.pkg.reverted_flag")
                            public abstract class Mid extends AbstractBase {
                                private Mid() {}
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public abstract class AbstractBase {
                        ctor public AbstractBase();
                        method public abstract void bar();
                      }
                      public class Mid extends test.pkg.AbstractBase {
                        ctor public Mid();
                        method public void bar();
                      }
                    }
                """,
            expectedApiSignature =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public abstract class AbstractBase {
                        ctor public AbstractBase();
                        method public abstract void bar();
                      }
                      public class Mid extends test.pkg.AbstractBase {
                        ctor public Mid();
                        method public void bar();
                      }
                    }
                """,
            expectedStubFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public abstract class AbstractBase {
                            public AbstractBase() { throw new RuntimeException("Stub!"); }
                            public abstract void bar();
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class Mid extends test.pkg.AbstractBase {
                            public Mid() { throw new RuntimeException("Stub!"); }
                            public void bar() { throw new RuntimeException("Stub!"); }
                            }
                        """
                    ),
                ),
            format = FileFormat.V2,
        )
    }

    /**
     * Verify that reverting a lingering `@FlaggedApi` on a previously released class whose
     * supertypes and `abstract` modifier did not change does not resurrect constructors, methods
     * (including ones referencing deleted classes), or constant fields that were intentionally
     * deleted from source.
     */
    @Test
    fun `Test reverting lingering class FlaggedApi does not resurrect deleted members`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles = arrayOf(KnownConfigFiles.configEmptyApiFlags),
            checkCompilation = true,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            @FlaggedApi("test.pkg.reverted_flag")
                            public class Manager {
                                public Manager() {}
                                public void existingMethod() {}
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class DeletedException extends java.lang.Exception {
                        ctor public DeletedException();
                      }
                      public class Manager {
                        ctor public Manager();
                        ctor public Manager(int);
                        method public void deletedMethod() throws test.pkg.DeletedException;
                        method public void existingMethod();
                        field public static final int DELETED_CONST = 1; // 0x1
                      }
                    }
                """,
            extraArguments =
                arrayOf(
                    "--hide",
                    CompatibilityIssues.REMOVED_CLASS.name,
                    "--hide",
                    CompatibilityIssues.REMOVED_FIELD.name,
                    "--hide",
                    CompatibilityIssues.REMOVED_METHOD.name,
                ),
            expectedApiSignature =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class Manager {
                        ctor public Manager();
                        method public void existingMethod();
                      }
                    }
                """,
            expectedStubFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class Manager {
                            public Manager() { throw new RuntimeException("Stub!"); }
                            public void existingMethod() { throw new RuntimeException("Stub!"); }
                            }
                        """
                    ),
                ),
            format = FileFormat.V2,
        )
    }

    /**
     * Verify that a source-based run with `FileFormat.V6` (`add-additional-overrides=yes`) restores
     * a previously released concrete override of an interface `default` method onto a subclass (and
     * does not re-elide it) when the superclass method that covered it reverts.
     */
    @Test
    fun `Test restoring concrete override of interface default method with add-additional-overrides`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles = arrayOf(KnownConfigFiles.configEmptyApiFlags),
            checkCompilation = true,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            public interface ExistingDefaultInterface {
                                default void action() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            public class Base {
                                public Base() {}

                                @FlaggedApi("test.pkg.reverted_flag")
                                public void action() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public class Sub extends Base implements ExistingDefaultInterface {
                                public Sub() {}
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 6.0
                    package test.pkg {
                      public class Base {
                        ctor public Base();
                      }
                      public interface ExistingDefaultInterface {
                        method public default void action();
                      }
                      public class Sub extends test.pkg.Base implements test.pkg.ExistingDefaultInterface {
                        ctor public Sub();
                        method public void action();
                      }
                    }
                """,
            expectedApiSignature =
                """
                    // Signature format: 6.0
                    package test.pkg {
                      public class Base {
                        ctor public Base();
                      }
                      public interface ExistingDefaultInterface {
                        method public default void action();
                      }
                      public class Sub extends test.pkg.Base implements test.pkg.ExistingDefaultInterface {
                        ctor public Sub();
                        method public void action();
                      }
                    }
                """,
            format = FileFormat.V6,
        )
    }

    /**
     * Verify that restoring missing previously released members works cleanly when:
     * 1. A class keeps newly added class type parameters while reverting a newly added constructor
     *    (restoring its implicit no-arg constructor with return type matching `Box<T>`).
     * 2. A class renames its class type parameter (`RenamedBox<E>` -> `RenamedBox<T>`) while a
     *    pulled-up generic method on its superclass is reverted (mapping `E -> T` instead of
     *    failing to resolve `E`).
     */
    @Test
    fun `Test restoring members when class adds or renames type parameters`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles =
                arrayOf(
                    xml(
                        "config-flags.xml",
                        """
                            <config xmlns="http://www.google.com/tools/metalava/config">
                                <api-flags>
                                    <api-flag package="test.pkg" name="kept_flag" mutability="mutable" status="enabled"/>
                                </api-flags>
                            </config>
                        """,
                    ),
                ),
            checkCompilation = true,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            @FlaggedApi("test.pkg.kept_flag")
                            public class Box<T> {
                                @FlaggedApi("test.pkg.reverted_flag")
                                public Box(int x) {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            public class Base<X> {
                                public Base() {}

                                @FlaggedApi("test.pkg.reverted_flag")
                                public X getItem() { return null; }

                                @FlaggedApi("test.pkg.reverted_flag")
                                public <U extends X> void accept(U value) {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public class RenamedBox<T> extends Base<T> {
                                public RenamedBox() {}
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class Base<X> {
                        ctor public Base();
                      }
                      public class Box {
                        ctor public Box();
                      }
                      public class RenamedBox<E> extends test.pkg.Base<E> {
                        ctor public RenamedBox();
                        method public <U extends E> void accept(U);
                        method public E getItem();
                      }
                    }
                """,
            expectedApiSignature =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class Base<X> {
                        ctor public Base();
                      }
                      @FlaggedApi("test.pkg.kept_flag") public class Box<T> {
                        ctor public Box();
                      }
                      public class RenamedBox<T> extends test.pkg.Base<T> {
                        ctor public RenamedBox();
                        method public <U extends T> void accept(U);
                        method public T getItem();
                      }
                    }
                """,
            format = FileFormat.V2,
        )
    }

    /**
     * Verify that reverting an unrelated supertype change on a subclass of a generic superclass
     * does not restore redundant specialized overrides that are already covered by the post-revert
     * generic superclass.
     */
    @Test
    fun `Test reverting supertype does not restore redundant generic superclass overrides`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles = arrayOf(KnownConfigFiles.configEmptyApiFlags),
            checkCompilation = true,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import java.util.List;

                            public class GenericSuper<T> {
                                public GenericSuper() {}

                                public List<T> getItems() { return null; }

                                public void accept(T value) {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public interface ExtraInterface {}
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            @FlaggedApi("test.pkg.reverted_flag")
                            public class Sub extends GenericSuper<String> implements ExtraInterface {
                                public Sub() {}
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public interface ExtraInterface {
                      }
                      public class GenericSuper<T> {
                        ctor public GenericSuper();
                        method public void accept(T);
                        method public java.util.List<T> getItems();
                      }
                      public class Sub extends test.pkg.GenericSuper<java.lang.String> {
                        ctor public Sub();
                        method public void accept(String);
                        method public java.util.List<java.lang.String> getItems();
                      }
                    }
                """,
            expectedApiSignature =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public interface ExtraInterface {
                      }
                      public class GenericSuper<T> {
                        ctor public GenericSuper();
                        method public void accept(T);
                        method public java.util.List<T> getItems();
                      }
                      public class Sub extends test.pkg.GenericSuper<java.lang.String> {
                        ctor public Sub();
                      }
                    }
                """,
            format = FileFormat.V2,
        )
    }

    /**
     * Verify that `StubGenerator` restores concrete overrides required for `javac` compilation when
     * a pulled-up superclass method reverts on a concrete subclass that either:
     * 1. extends an `abstract` superclass and implements a `default` interface with the same
     *    method, or
     * 2. implements two unrelated interfaces with conflicting `default` methods.
     */
    @Test
    fun `Test reverting intermediate superclass restores required stub overrides`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles = arrayOf(KnownConfigFiles.configEmptyApiFlags),
            checkCompilation = true,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            public abstract class AbstractBase {
                                public AbstractBase() {}
                                public abstract void action();
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public interface DefaultItf {
                                default void action() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            public abstract class Mid1 extends AbstractBase {
                                public Mid1() {}

                                @FlaggedApi("test.pkg.reverted_flag")
                                @Override
                                public void action() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public class Sub1 extends Mid1 implements DefaultItf {
                                public Sub1() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public interface ItfA {
                                default void action() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public interface ItfB {
                                default void action() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            public class Base2 {
                                public Base2() {}

                                @FlaggedApi("test.pkg.reverted_flag")
                                public void action() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public class Sub2 extends Base2 implements ItfA, ItfB {
                                public Sub2() {}
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public abstract class AbstractBase {
                        ctor public AbstractBase();
                        method public abstract void action();
                      }
                      public class Base2 {
                        ctor public Base2();
                      }
                      public interface DefaultItf {
                        method public default void action();
                      }
                      public interface ItfA {
                        method public default void action();
                      }
                      public interface ItfB {
                        method public default void action();
                      }
                      public abstract class Mid1 extends test.pkg.AbstractBase {
                        ctor public Mid1();
                      }
                      public class Sub1 extends test.pkg.Mid1 implements test.pkg.DefaultItf {
                        ctor public Sub1();
                        method public void action();
                      }
                      public class Sub2 extends test.pkg.Base2 implements test.pkg.ItfA test.pkg.ItfB {
                        ctor public Sub2();
                        method public void action();
                      }
                    }
                """,
            expectedStubFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public abstract class AbstractBase {
                            public AbstractBase() { throw new RuntimeException("Stub!"); }
                            public abstract void action();
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class Base2 {
                            public Base2() { throw new RuntimeException("Stub!"); }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public interface DefaultItf {
                            public default void action() { throw new RuntimeException("Stub!"); }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public interface ItfA {
                            public default void action() { throw new RuntimeException("Stub!"); }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public interface ItfB {
                            public default void action() { throw new RuntimeException("Stub!"); }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public abstract class Mid1 extends test.pkg.AbstractBase {
                            public Mid1() { throw new RuntimeException("Stub!"); }
                            public abstract void action();
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class Sub1 extends test.pkg.Mid1 implements test.pkg.DefaultItf {
                            public Sub1() { throw new RuntimeException("Stub!"); }
                            public void action() { throw new RuntimeException("Stub!"); }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class Sub2 extends test.pkg.Base2 implements test.pkg.ItfA, test.pkg.ItfB {
                            public Sub2() { throw new RuntimeException("Stub!"); }
                            public void action() { throw new RuntimeException("Stub!"); }
                            }
                        """
                    ),
                ),
            format = FileFormat.V2,
        )
    }

    /**
     * Verify that pulling Kotlin properties up into a superclass or newly added `@FlaggedApi`
     * interface restores those properties onto the subclass when the flag is reverted (and passes
     * compatibility checks in mixed-flag builds).
     */
    @RequiresCapabilities(Capability.KOTLIN)
    @Test
    fun `Test pulling Kotlin property up into reverted supertype restores property`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles =
                arrayOf(
                    xml(
                        "config-flags.xml",
                        """
                            <config xmlns="http://www.google.com/tools/metalava/config">
                                <api-flags>
                                    <api-flag package="test.pkg" name="kept_flag" mutability="mutable" status="enabled"/>
                                </api-flags>
                            </config>
                        """,
                    ),
                ),
            sourceFiles =
                arrayOf(
                    kotlin(
                        """
                            package test.pkg

                            import android.annotation.FlaggedApi

                            @FlaggedApi("test.pkg.kept_flag")
                            class KeptClass

                            open class Bar {
                                @get:FlaggedApi("test.pkg.reverted_flag")
                                open val pulledUpProp: Int
                                    get() = 1
                            }

                            @FlaggedApi("test.pkg.reverted_flag")
                            interface NewHelper {
                                val helperProp: Int
                                    get() = 2
                            }

                            @FlaggedApi("test.pkg.reverted_flag")
                            class Foo : Bar(), NewHelper

                            class BarOnlySub : Bar()
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 4.0
                    package test.pkg {
                      public class Bar {
                        ctor public Bar();
                      }
                      public final class BarOnlySub extends test.pkg.Bar {
                        ctor public BarOnlySub();
                        method @InaccessibleFromKotlin public int getPulledUpProp();
                        property public final int pulledUpProp;
                      }
                      public final class Foo extends test.pkg.Bar {
                        ctor public Foo();
                        method @InaccessibleFromKotlin public int getHelperProp();
                        method @InaccessibleFromKotlin public int getPulledUpProp();
                        property public final int helperProp;
                        property public final int pulledUpProp;
                      }
                    }
                """,
            expectedApiSignature =
                """
                    // Signature format: 4.0
                    package test.pkg {
                      public class Bar {
                        ctor public Bar();
                      }
                      public final class BarOnlySub extends test.pkg.Bar {
                        ctor public BarOnlySub();
                        method @InaccessibleFromKotlin public int getPulledUpProp();
                        property public final int pulledUpProp;
                      }
                      public final class Foo extends test.pkg.Bar {
                        ctor public Foo();
                        method @InaccessibleFromKotlin public int getHelperProp();
                        method @InaccessibleFromKotlin public int getPulledUpProp();
                        property public final int helperProp;
                        property public final int pulledUpProp;
                      }
                      @FlaggedApi("test.pkg.kept_flag") public final class KeptClass {
                        ctor public KeptClass();
                      }
                    }
                """,
            format = FileFormat.V4,
        )
    }

    /**
     * Verify that restoring missing previously released members does not spuriously restore
     * already-inherited Kotlin properties when `Base<T>` already provides an equivalent `var`
     * property (whose signature-loaded `setterVisibility` is `null`), an `open` property covered by
     * a `final` subclass, or a generic property whose type matches after substituting `Base<T>`.
     */
    @RequiresCapabilities(Capability.KOTLIN)
    @Test
    fun `Test restoring members skips equivalent inherited var, open, and generic Kotlin properties`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles = arrayOf(KnownConfigFiles.configEmptyApiFlags),
            sourceFiles =
                arrayOf(
                    kotlin(
                        """
                            package test.pkg

                            import android.annotation.FlaggedApi

                            open class Base<T>(private val value: T) {
                                open var mutableVal: Int = 0
                                open val openProp: Int = 1
                                open val genericProp: T
                                    get() = value
                            }

                            @FlaggedApi("test.pkg.reverted_flag")
                            interface ExtraItf

                            @FlaggedApi("test.pkg.reverted_flag")
                            class Sub : Base<String>(""), ExtraItf
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 4.0
                    package test.pkg {
                      public class Base<T> {
                        ctor public Base(T value);
                        method @InaccessibleFromKotlin public T getGenericProp();
                        method @InaccessibleFromKotlin public int getMutableVal();
                        method @InaccessibleFromKotlin public int getOpenProp();
                        method @InaccessibleFromKotlin public void setMutableVal(int);
                        property public T genericProp;
                        property public int mutableVal;
                        property public int openProp;
                      }
                      public final class Sub extends test.pkg.Base<java.lang.String> {
                        ctor public Sub();
                        property public final String genericProp;
                        property public final int mutableVal;
                        property public final int openProp;
                      }
                    }
                """,
            extraArguments =
                arrayOf(
                    "--hide",
                    CompatibilityIssues.REMOVED_PROPERTY.name,
                ),
            expectedApiSignature =
                """
                    // Signature format: 4.0
                    package test.pkg {
                      public class Base<T> {
                        ctor public Base(T value);
                        method @InaccessibleFromKotlin public T getGenericProp();
                        method @InaccessibleFromKotlin public int getMutableVal();
                        method @InaccessibleFromKotlin public int getOpenProp();
                        method @InaccessibleFromKotlin public void setMutableVal(int);
                        property public T genericProp;
                        property public int mutableVal;
                        property public int openProp;
                      }
                      public final class Sub extends test.pkg.Base<java.lang.String> {
                        ctor public Sub();
                      }
                    }
                """,
            format = FileFormat.V4,
        )
    }

    /**
     * Verify that restoring missing previously released members substitutes generic superclass type
     * arguments when checking whether a previously released field on a subclass is already covered
     * by an inherited generic field.
     */
    @Test
    fun `Test restoring members skips equivalent inherited generic field`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles = arrayOf(KnownConfigFiles.configEmptyApiFlags),
            checkCompilation = true,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            public class GenericBase<T> {
                                public GenericBase() {}
                                public T value;
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            @FlaggedApi("test.pkg.reverted_flag")
                            public interface ExtraItf {}
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            @FlaggedApi("test.pkg.reverted_flag")
                            public class Sub extends GenericBase<String> implements ExtraItf {
                                public Sub() {}
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class GenericBase<T> {
                        ctor public GenericBase();
                        field public T value;
                      }
                      public class Sub extends test.pkg.GenericBase<java.lang.String> {
                        ctor public Sub();
                        field public String value;
                      }
                    }
                """,
            extraArguments =
                arrayOf(
                    "--hide",
                    CompatibilityIssues.CHANGED_TYPE.name,
                ),
            expectedApiSignature =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class GenericBase<T> {
                        ctor public GenericBase();
                        field public T value;
                      }
                      public class Sub extends test.pkg.GenericBase<java.lang.String> {
                        ctor public Sub();
                      }
                    }
                """,
            format = FileFormat.V2,
        )
    }

    /**
     * Verify that pulling a generic Kotlin extension property (`open val X.extProp: Int`) up into
     * `Base<X>` under a reverted flag restores `String.extProp` onto `Sub : Base<String>` even when
     * `Sub`'s own supertypes did not change.
     */
    @RequiresCapabilities(Capability.KOTLIN)
    @Test
    fun `Test pulling up generic extension property into reverted superclass restores property`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles = arrayOf(KnownConfigFiles.configEmptyApiFlags),
            sourceFiles =
                arrayOf(
                    kotlin(
                        """
                            package test.pkg

                            import android.annotation.FlaggedApi

                            open class Base<X> {
                                @get:FlaggedApi("test.pkg.reverted_flag")
                                open val X.extProp: Int
                                    get() = 1
                            }

                            class Sub : Base<String>()
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 4.0
                    package test.pkg {
                      public class Base<X> {
                        ctor public Base();
                      }
                      public final class Sub extends test.pkg.Base<java.lang.String> {
                        ctor public Sub();
                        method @InaccessibleFromKotlin public int getExtProp(String);
                        property public final int String.extProp;
                      }
                    }
                """,
            expectedApiSignature =
                """
                    // Signature format: 4.0
                    package test.pkg {
                      public class Base<X> {
                        ctor public Base();
                      }
                      public final class Sub extends test.pkg.Base<java.lang.String> {
                        ctor public Sub();
                        method @InaccessibleFromKotlin public int getExtProp(String);
                        property public final int String.extProp;
                      }
                    }
                """,
            format = FileFormat.V4,
        )
    }

    /**
     * Verify that pulling a method up into a generic superclass `Base<X>` under a reverted flag
     * restores the method onto a subclass with a bounded renamed class type parameter
     * (`RenamedBox<T extends Number> extends Base<T>`, previously `RenamedBox<E extends Number>`),
     * and does not restore a member whose renamed signature was intentionally moved to `@removed`.
     */
    @Test
    fun `Test restoring pulled-up method with bounded renamed class type parameter`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles = arrayOf(KnownConfigFiles.configEmptyApiFlags),
            checkCompilation = true,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            public class Base<X> {
                                public Base() {}

                                @FlaggedApi("test.pkg.reverted_flag")
                                public void accept(X value) {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.RemovedFromApi;

                            public class RenamedBox<T extends Number> extends Base<T> {
                                public RenamedBox() {}

                                @RemovedFromApi
                                public void removedMethod(T value) {}
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class Base<X> {
                        ctor public Base();
                      }
                      public class RenamedBox<E extends java.lang.Number> extends test.pkg.Base<E> {
                        ctor public RenamedBox();
                        method public void accept(E);
                        method public void removedMethod(E);
                      }
                    }
                """,
            extraArguments =
                arrayOf(
                    "--hide",
                    CompatibilityIssues.REMOVED_METHOD.name,
                ),
            expectedApiSignature =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class Base<X> {
                        ctor public Base();
                      }
                      public class RenamedBox<T extends java.lang.Number> extends test.pkg.Base<T> {
                        ctor public RenamedBox();
                        method public void accept(T);
                      }
                    }
                """,
            format = FileFormat.V2,
        )
    }

    /**
     * Verify that restoring a previously released undeprecated method onto a non-deprecated
     * subclass of a `@Deprecated` generic superclass (whose method does not repeat `@Deprecated`)
     * does not falsely treat the `@Deprecated` generic superclass method as covering it.
     */
    @Test
    fun `Test restoring method does not treat deprecated generic superclass method as covering it`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles = arrayOf(KnownConfigFiles.configEmptyApiFlags),
            checkCompilation = true,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            /** @deprecated */
                            @Deprecated
                            public class GenericBase<T> {
                                public GenericBase() {}

                                public T get() { return null; }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            @FlaggedApi("test.pkg.reverted_flag")
                            public interface ExtraItf {
                                default String get() { return null; }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            @FlaggedApi("test.pkg.reverted_flag")
                            public class Sub extends GenericBase<String> implements ExtraItf {
                                public Sub() {}
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      @Deprecated public class GenericBase<T> {
                        ctor @Deprecated public GenericBase();
                        method @Deprecated public T get();
                      }
                      public class Sub extends test.pkg.GenericBase<java.lang.String> {
                        ctor public Sub();
                        method public String get();
                      }
                    }
                """,
            expectedApiSignature =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      @Deprecated public class GenericBase<T> {
                        ctor @Deprecated public GenericBase();
                        method @Deprecated public T get();
                      }
                      public class Sub extends test.pkg.GenericBase<java.lang.String> {
                        ctor public Sub();
                        method public String get();
                      }
                    }
                """,
            format = FileFormat.V2,
        )
    }

    /**
     * Verify that restoring missing previously released members and recomputing elision terminates
     * cleanly on a mixed-flag supertype inversion cycle when `restoredSnapshotMethods` is
     * non-empty.
     */
    @Test
    fun `Test restoring members terminates on mixed-flag supertype inversion cycle`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles =
                arrayOf(
                    xml(
                        "config-flags.xml",
                        """
                            <config xmlns="http://www.google.com/tools/metalava/config">
                                <api-flags>
                                    <api-flag package="test.pkg" name="kept_flag" mutability="mutable" status="enabled"/>
                                </api-flags>
                            </config>
                        """,
                    ),
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            @FlaggedApi("test.pkg.reverted_flag")
                            public class A {
                                public A() {}

                                public void foo() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            @FlaggedApi("test.pkg.kept_flag")
                            public class B extends A {
                                public B() {}

                                @Override
                                public void foo() {}

                                @FlaggedApi("test.pkg.reverted_flag")
                                public void pulled() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public class C extends B {
                                public C() {}

                                /** @deprecated */
                                @Deprecated
                                @Override
                                public void foo() {}
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class A extends test.pkg.B {
                        ctor public A();
                        method public void foo();
                        method public void pulled();
                      }
                      public class B {
                        ctor public B();
                        method public void foo();
                      }
                      public class C extends test.pkg.B {
                        ctor public C();
                        method @Deprecated public void foo();
                      }
                    }
                """,
            extraArguments =
                arrayOf(
                    "--hide",
                    CompatibilityIssues.CHANGED_SUPERCLASS.name,
                ),
            expectedApiSignature =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class A extends test.pkg.B {
                        ctor public A();
                        method public void foo();
                        method public void pulled();
                      }
                      @FlaggedApi("test.pkg.kept_flag") public class B extends test.pkg.A {
                        ctor public B();
                      }
                      public class C extends test.pkg.B {
                        ctor public C();
                        method @Deprecated public void foo();
                      }
                    }
                """,
            format = FileFormat.V2,
        )
    }

    /**
     * Verify that restoring pulled-up fields and Kotlin properties terminates cleanly without
     * overflowing the stack on a mixed-flag hierarchy inversion cycle (`A : B` in previous release,
     * `B : A` under a kept flag).
     */
    @RequiresCapabilities(Capability.KOTLIN)
    @Test
    fun `Test restoring missing pulled-up field and property terminates on mixed-flag supertype inversion cycle`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles =
                arrayOf(
                    xml(
                        "config-flags.xml",
                        """
                            <config xmlns="http://www.google.com/tools/metalava/config">
                                <api-flags>
                                    <api-flag package="test.pkg" name="kept_flag" mutability="mutable" status="enabled"/>
                                </api-flags>
                            </config>
                        """,
                    ),
                ),
            sourceFiles =
                arrayOf(
                    kotlin(
                        """
                            package test.pkg

                            import android.annotation.FlaggedApi

                            @FlaggedApi("test.pkg.reverted_flag")
                            open class A
                        """
                    ),
                    kotlin(
                        """
                            package test.pkg

                            import android.annotation.FlaggedApi

                            @FlaggedApi("test.pkg.kept_flag")
                            open class B : A() {
                                @field:FlaggedApi("test.pkg.reverted_flag")
                                @JvmField
                                val pulledField: Int = 1

                                @get:FlaggedApi("test.pkg.reverted_flag")
                                val pulledProp: Int = 2
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 4.0
                    package test.pkg {
                      public class A extends test.pkg.B {
                        ctor public A();
                        method @InaccessibleFromKotlin public int getPulledProp();
                        property public int pulledProp;
                        field public final int pulledField;
                      }
                      public class B {
                        ctor public B();
                      }
                    }
                """,
            extraArguments =
                arrayOf(
                    "--hide",
                    CompatibilityIssues.CHANGED_SUPERCLASS.name,
                ),
            expectedApiSignature =
                """
                    // Signature format: 4.0
                    package test.pkg {
                      public class A extends test.pkg.B {
                        ctor public A();
                        method @InaccessibleFromKotlin public int getPulledProp();
                        property public int pulledProp;
                        field public final int pulledField;
                      }
                      @FlaggedApi("test.pkg.kept_flag") public class B extends test.pkg.A {
                        ctor public B();
                      }
                    }
                """,
            format = FileFormat.V4,
        )
    }

    /**
     * Verify that restoring missing previously released properties substitutes generic ancestor
     * type variables when checking whether an inherited Kotlin extension property already covers a
     * previously released subclass property.
     */
    @RequiresCapabilities(Capability.KOTLIN)
    @Test
    fun `Test restoring missing members avoids duplicating inherited generic Kotlin extension property`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles =
                arrayOf(
                    xml(
                        "config-flags.xml",
                        """
                            <config xmlns="http://www.google.com/tools/metalava/config">
                                <api-flags>
                                    <api-flag package="test.pkg" name="kept_flag" mutability="mutable" status="enabled"/>
                                </api-flags>
                            </config>
                        """,
                    ),
                ),
            sourceFiles =
                arrayOf(
                    kotlin(
                        """
                            package test.pkg

                            interface Extra
                        """
                    ),
                    kotlin(
                        """
                            package test.pkg

                            import android.annotation.FlaggedApi

                            @FlaggedApi("test.pkg.reverted_flag")
                            open class Base<T> : Extra {
                                open val T.extProp: Int
                                    get() = 1
                            }
                        """
                    ),
                    kotlin(
                        """
                            package test.pkg

                            import android.annotation.FlaggedApi

                            @FlaggedApi("test.pkg.kept_flag")
                            class Sub : Base<String>()
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 4.0
                    package test.pkg {
                      public class Base<T> {
                        ctor public Base();
                        method @InaccessibleFromKotlin public int getExtProp(T);
                        property public int T.extProp;
                      }
                      public interface Extra {
                      }
                      public final class Sub {
                        ctor public Sub();
                        method @InaccessibleFromKotlin public int getExtProp(String);
                        property public final int String.extProp;
                      }
                    }
                """,
            extraArguments =
                arrayOf(
                    "--hide",
                    CompatibilityIssues.CHANGED_SUPERCLASS.name,
                    "--hide",
                    CompatibilityIssues.PARAMETER_KIND_CHANGE.name,
                    "--hide",
                    CompatibilityIssues.REMOVED_PROPERTY.name,
                ),
            expectedApiSignature =
                """
                    // Signature format: 4.0
                    package test.pkg {
                      public class Base<T> {
                        ctor public Base();
                        method @InaccessibleFromKotlin public int getExtProp(T);
                        property public int T.extProp;
                      }
                      public interface Extra {
                      }
                      @FlaggedApi("test.pkg.kept_flag") public final class Sub extends test.pkg.Base<java.lang.String> {
                        ctor public Sub();
                      }
                    }
                """,
            format = FileFormat.V4,
        )
    }

    /**
     * Verify that override elision and member restoration substitute outer class type parameters
     * captured by a non-static inner superclass (whose own `typeParameterList` is empty).
     */
    @Test
    fun `Test override elision and member restoration on non-static inner superclass of generic outer class`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles =
                arrayOf(
                    xml(
                        "config-flags.xml",
                        """
                            <config xmlns="http://www.google.com/tools/metalava/config">
                                <api-flags>
                                    <api-flag package="test.pkg" name="kept_flag" mutability="mutable" status="enabled"/>
                                </api-flags>
                            </config>
                        """,
                    ),
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            public interface Extra {}
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            public class Outer<T> {
                                public Outer() {}

                                @FlaggedApi("test.pkg.reverted_flag")
                                public class Base implements Extra {
                                    public Base() {}

                                    public final T value = null;

                                    public void accept(T value) {}
                                }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            @FlaggedApi("test.pkg.kept_flag")
                            public class Sub extends Outer<String>.Base {
                                public Sub(Outer<String> outer) {
                                    outer.super();
                                }

                                @Override
                                public void accept(String value) {}
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public interface Extra {
                      }
                      public class Outer<T> {
                        ctor public Outer();
                      }
                      public class Outer.Base {
                        ctor public Outer.Base();
                        method public void accept(T);
                        field public final T value;
                      }
                      public class Sub extends test.pkg.Outer<java.lang.String>.Base {
                        ctor public Sub(test.pkg.Outer<java.lang.String>);
                        field public final String value;
                      }
                    }
                """,
            extraArguments =
                arrayOf(
                    "--hide",
                    CompatibilityIssues.CHANGED_TYPE.name,
                ),
            expectedApiSignature =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public interface Extra {
                      }
                      public class Outer<T> {
                        ctor public Outer();
                      }
                      public class Outer.Base {
                        ctor public Outer.Base();
                        method public void accept(T);
                        field public final T value;
                      }
                      @FlaggedApi("test.pkg.kept_flag") public class Sub extends test.pkg.Outer<java.lang.String>.Base {
                        ctor public Sub(test.pkg.Outer<java.lang.String>);
                      }
                    }
                """,
            format = FileFormat.V2,
        )
    }

    /**
     * Verify that restoring missing previously released undeprecated fields and Kotlin properties
     * does not treat an inherited `@Deprecated` superclass field or property as equivalent.
     */
    @RequiresCapabilities(Capability.KOTLIN)
    @Test
    fun `Test restoring missing undeprecated field and property over deprecated superclass`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles =
                arrayOf(
                    xml(
                        "config-flags.xml",
                        """
                            <config xmlns="http://www.google.com/tools/metalava/config">
                                <api-flags>
                                    <api-flag package="test.pkg" name="kept_flag" mutability="mutable" status="enabled"/>
                                </api-flags>
                            </config>
                        """,
                    ),
                ),
            sourceFiles =
                arrayOf(
                    kotlin(
                        """
                            package test.pkg

                            interface Extra
                        """
                    ),
                    kotlin(
                        """
                            package test.pkg

                            import android.annotation.FlaggedApi

                            @Deprecated("Deprecated base")
                            @FlaggedApi("test.pkg.kept_flag")
                            open class Base {
                                @JvmField
                                val value: Int = 1

                                open val prop: Int = 2
                            }
                        """
                    ),
                    kotlin(
                        """
                            package test.pkg

                            import android.annotation.FlaggedApi

                            @FlaggedApi("test.pkg.reverted_flag")
                            class Sub : Base(), Extra
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 4.0
                    package test.pkg {
                      public class Base {
                        ctor public Base();
                      }
                      public interface Extra {
                      }
                      public final class Sub extends test.pkg.Base {
                        ctor public Sub();
                        method @InaccessibleFromKotlin public int getProp();
                        property public int prop;
                        property public final int value;
                        field public final int value;
                      }
                    }
                """,
            extraArguments =
                arrayOf(
                    "--hide",
                    CompatibilityIssues.CHANGED_DEPRECATED.name,
                ),
            expectedApiSignature =
                """
                    // Signature format: 4.0
                    package test.pkg {
                      @Deprecated @FlaggedApi("test.pkg.kept_flag") public class Base {
                        ctor @Deprecated public Base();
                        method @InaccessibleFromKotlin @Deprecated public int getProp();
                        property @Deprecated public int prop;
                        property @Deprecated public final int value;
                        field @Deprecated public final int value;
                      }
                      public interface Extra {
                      }
                      public final class Sub extends test.pkg.Base {
                        ctor public Sub();
                        method @InaccessibleFromKotlin public int getProp();
                        property public int prop;
                        property public final int value;
                        field public final int value;
                      }
                    }
                """,
            format = FileFormat.V4,
        )
    }

    /**
     * Verify that restoring missing previously released members visits a snapshot class's new
     * (kept) supertypes before the subclass, even when the subclass sorts alphabetically before its
     * new superclass (`AlphaSub` before `ZetaSuper`).
     */
    @Test
    fun `Test restoring missing members visits snapshot supertypes before alphabetically earlier subclass`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles =
                arrayOf(
                    xml(
                        "config-flags.xml",
                        """
                            <config xmlns="http://www.google.com/tools/metalava/config">
                                <api-flags>
                                    <api-flag package="test.pkg" name="kept_flag" mutability="mutable" status="enabled"/>
                                </api-flags>
                            </config>
                        """,
                    ),
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            public class PulledUpRoot {
                                public PulledUpRoot() {}

                                public static final int VALUE = 1;
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            @FlaggedApi("test.pkg.reverted_flag")
                            public class ZetaSuper extends PulledUpRoot {
                                public ZetaSuper() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            @FlaggedApi("test.pkg.kept_flag")
                            public class AlphaSub extends ZetaSuper {
                                public AlphaSub() {}
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class AlphaSub {
                        ctor public AlphaSub();
                        field public static final int VALUE = 1;
                      }
                      public class PulledUpRoot {
                        ctor public PulledUpRoot();
                        field public static final int VALUE = 1;
                      }
                      public class ZetaSuper {
                        ctor public ZetaSuper();
                        field public static final int VALUE = 1;
                      }
                    }
                """,
            extraArguments =
                arrayOf(
                    "--hide",
                    CompatibilityIssues.CHANGED_SUPERCLASS.name,
                ),
            expectedApiSignature =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      @FlaggedApi("test.pkg.kept_flag") public class AlphaSub extends test.pkg.ZetaSuper {
                        ctor public AlphaSub();
                      }
                      public class PulledUpRoot {
                        ctor public PulledUpRoot();
                        field public static final int VALUE = 1; // 0x1
                      }
                      public class ZetaSuper {
                        ctor public ZetaSuper();
                        field public static final int VALUE = 1; // 0x1
                      }
                    }
                """,
            format = FileFormat.V2,
        )
    }

    /**
     * Verify that restoring a Kotlin extension property whose receiver differs only in nullability
     * from a generic superclass's extension property (`T?.extProp` vs `String.extProp`) does not
     * treat the nullable superclass receiver as equivalent and drop the subclass property.
     */
    @RequiresCapabilities(Capability.KOTLIN)
    @Test
    fun `Test restoring Kotlin extension property distinguishes receiver nullability`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles = arrayOf(KnownConfigFiles.configEmptyApiFlags),
            extraArguments =
                arrayOf(
                    "--hide",
                    CompatibilityIssues.PARAMETER_KIND_CHANGE.name,
                ),
            sourceFiles =
                arrayOf(
                    kotlin(
                        """
                            package test.pkg

                            import android.annotation.FlaggedApi

                            open class Base<T> {
                                open val T?.extProp: Int
                                    get() = 1
                            }

                            @FlaggedApi("test.pkg.reverted_flag")
                            open class Mid : Base<String>() {
                                open val String.extProp: Int
                                    get() = 2
                            }

                            @FlaggedApi("test.pkg.reverted_flag")
                            class Sub : Mid()
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 4.0
                    package test.pkg {
                      public class Base<T> {
                        ctor public Base();
                        method @InaccessibleFromKotlin public int getExtProp(receiver T?);
                        property public int T?.extProp;
                      }
                      public final class Sub extends test.pkg.Base<java.lang.String> {
                        ctor public Sub();
                        method @InaccessibleFromKotlin public int getExtProp(receiver String);
                        property public int String.extProp;
                      }
                    }
                """,
            expectedApiSignature =
                """
                    // Signature format: 4.0
                    package test.pkg {
                      public class Base<T> {
                        ctor public Base();
                        method @InaccessibleFromKotlin public int getExtProp(receiver T?);
                        property public int T?.extProp;
                      }
                      public final class Sub extends test.pkg.Base<java.lang.String> {
                        ctor public Sub();
                        method @InaccessibleFromKotlin public int getExtProp(receiver String);
                        property public int String.extProp;
                      }
                    }
                """,
            format = FileFormat.V4,
        )
    }

    /**
     * Verify that restoring a Kotlin property on a concrete subclass whose immediate superclass
     * re-declares the property as `abstract` does not climb past that intermediate superclass to a
     * concrete grandparent property and skip restoring the subclass's property.
     */
    @RequiresCapabilities(Capability.KOTLIN)
    @Test
    fun `Test restoring Kotlin property does not climb past abstract intermediate override`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles = arrayOf(KnownConfigFiles.configEmptyApiFlags),
            checkCompilation = true,
            sourceFiles =
                arrayOf(
                    kotlin(
                        """
                            package test.pkg

                            import android.annotation.FlaggedApi

                            open class GrandBase {
                                open val prop: Int
                                    get() = 1
                            }

                            abstract class Mid : GrandBase() {
                                abstract override val prop: Int
                            }

                            @FlaggedApi("test.pkg.reverted_flag")
                            open class Mid2 : Mid() {
                                override val prop: Int
                                    get() = 2
                            }

                            @FlaggedApi("test.pkg.reverted_flag")
                            class Sub : Mid2()
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 4.0
                    package test.pkg {
                      public class GrandBase {
                        ctor public GrandBase();
                        method @InaccessibleFromKotlin public int getProp();
                        property public int prop;
                      }
                      public abstract class Mid extends test.pkg.GrandBase {
                        ctor public Mid();
                        method @InaccessibleFromKotlin public abstract int getProp();
                        property public abstract int prop;
                      }
                      public final class Sub extends test.pkg.Mid {
                        ctor public Sub();
                        method @InaccessibleFromKotlin public int getProp();
                        property public int prop;
                      }
                    }
                """,
            expectedApiSignature =
                """
                    // Signature format: 4.0
                    package test.pkg {
                      public class GrandBase {
                        ctor public GrandBase();
                        method @InaccessibleFromKotlin public int getProp();
                        property public int prop;
                      }
                      public abstract class Mid extends test.pkg.GrandBase {
                        ctor public Mid();
                        method @InaccessibleFromKotlin public abstract int getProp();
                        property public abstract int prop;
                      }
                      public final class Sub extends test.pkg.Mid {
                        ctor public Sub();
                        method @InaccessibleFromKotlin public int getProp();
                        property public int prop;
                      }
                    }
                """,
            expectedStubFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class GrandBase {
                            public GrandBase() { throw new RuntimeException("Stub!"); }
                            public int getProp() { throw new RuntimeException("Stub!"); }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public abstract class Mid extends test.pkg.GrandBase {
                            public Mid() { throw new RuntimeException("Stub!"); }
                            public abstract int getProp();
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public final class Sub extends test.pkg.Mid {
                            public Sub() { throw new RuntimeException("Stub!"); }
                            public int getProp() { throw new RuntimeException("Stub!"); }
                            }
                        """
                    ),
                ),
            format = FileFormat.V4,
        )
    }

    /**
     * Verify that restoring a Kotlin property on a concrete subclass (`Sub : Mid(), DefaultItf`)
     * whose grandparent superclass (`GrandBase`) declares the property as `abstract` does not fall
     * through to `DefaultItf`'s concrete default property and drop `Sub.prop`.
     */
    @RequiresCapabilities(Capability.KOTLIN)
    @Test
    fun `Test restoring Kotlin property does not fall through from abstract grandparent to default interface`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles = arrayOf(KnownConfigFiles.configEmptyApiFlags),
            checkCompilation = true,
            sourceFiles =
                arrayOf(
                    kotlin(
                        """
                            package test.pkg

                            import android.annotation.FlaggedApi

                            abstract class GrandBase {
                                abstract val prop: Int
                            }

                            abstract class Mid : GrandBase()

                            interface DefaultItf {
                                val prop: Int
                                    get() = 1
                            }

                            @FlaggedApi("test.pkg.reverted_flag")
                            open class RevertedMid : Mid(), DefaultItf {
                                override val prop: Int
                                    get() = 2
                            }

                            @FlaggedApi("test.pkg.reverted_flag")
                            class Sub : RevertedMid()
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 4.0
                    package test.pkg {
                      public interface DefaultItf {
                        method @InaccessibleFromKotlin public default int getProp();
                        property public default int prop;
                      }
                      public abstract class GrandBase {
                        ctor public GrandBase();
                        method @InaccessibleFromKotlin public abstract int getProp();
                        property public abstract int prop;
                      }
                      public abstract class Mid extends test.pkg.GrandBase {
                        ctor public Mid();
                      }
                      public final class Sub extends test.pkg.Mid implements test.pkg.DefaultItf {
                        ctor public Sub();
                        method @InaccessibleFromKotlin public int getProp();
                        property public int prop;
                      }
                    }
                """,
            expectedApiSignature =
                """
                    // Signature format: 4.0
                    package test.pkg {
                      public interface DefaultItf {
                        method @InaccessibleFromKotlin public default int getProp();
                        property public default int prop;
                      }
                      public abstract class GrandBase {
                        ctor public GrandBase();
                        method @InaccessibleFromKotlin public abstract int getProp();
                        property public abstract int prop;
                      }
                      public abstract class Mid extends test.pkg.GrandBase {
                        ctor public Mid();
                      }
                      public final class Sub extends test.pkg.Mid implements test.pkg.DefaultItf {
                        ctor public Sub();
                        method @InaccessibleFromKotlin public int getProp();
                        property public int prop;
                      }
                    }
                """,
            expectedStubFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public interface DefaultItf {
                            public default int getProp() { throw new RuntimeException("Stub!"); }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public abstract class GrandBase {
                            public GrandBase() { throw new RuntimeException("Stub!"); }
                            public abstract int getProp();
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public abstract class Mid extends test.pkg.GrandBase {
                            public Mid() { throw new RuntimeException("Stub!"); }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public final class Sub extends test.pkg.Mid implements test.pkg.DefaultItf {
                            public Sub() { throw new RuntimeException("Stub!"); }
                            public int getProp() { throw new RuntimeException("Stub!"); }
                            }
                        """
                    ),
                ),
            format = FileFormat.V4,
        )
    }

    /**
     * Verify that creating a delta snapshot when a non-emitted enclosing class in an earlier
     * package (`a.Outer`) references an emitted superclass in a later package (`b.ZBase`) does not
     * prematurely register `b.ZBase` as non-emitted (`DuplicateSourceClass`) during the definition
     * pass.
     */
    @Test
    fun `Test delta snapshot defers member restoration for referenced outer class until after definition pass`() {
        check(
            apiSurface = KnownApiSurface.SYSTEM,
            configFiles = arrayOf(KnownConfigFiles.configEmptyApiFlags),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package a;

                            import android.annotation.SystemApi;
                            import b.ZBase;

                            public class Outer extends ZBase {
                                public Outer() {}

                                @SystemApi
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
                            import android.annotation.SystemApi;

                            public class ZBase {
                                public ZBase() {}

                                @SystemApi
                                public void sysMethod() {}

                                @FlaggedApi("test.pkg.reverted_flag")
                                public void pulledUp() {}
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleasedList =
                listOf(
                    """
                        // Signature format: 2.0
                        package a {
                          public class Outer extends b.ZBase {
                            ctor public Outer();
                            method public void pulledUp();
                          }
                        }
                        package b {
                          public class ZBase {
                            ctor public ZBase();
                          }
                        }
                    """,
                    """
                        // Signature format: 2.0
                        package a {
                          public static class Outer.Inner {
                            ctor public Outer.Inner();
                          }
                        }
                        package b {
                          public class ZBase {
                            method public void sysMethod();
                          }
                        }
                    """,
                ),
            expectedApiSignature =
                """
                    // Signature format: 5.0
                    package a {
                      public static class Outer.Inner {
                        ctor public Outer.Inner();
                      }
                    }
                    package b {
                      public class ZBase {
                        method public void sysMethod();
                      }
                    }
                """,
            format = FileFormat.V5,
        )
    }

    /**
     * Verify that `CompatibilityCheck` runs against the reverted API snapshot when some
     * `@FlaggedApi` items are reverted while another flag in the same build is kept, avoiding
     * spurious `ChangedAbstract` and `RemovedMethod` errors on reverted classes.
     */
    @Test
    fun `Test compatibility check with reverted abstract class and kept flag`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles =
                arrayOf(
                    xml(
                        "config-flags.xml",
                        """
                            <config xmlns="http://www.google.com/tools/metalava/config">
                                <api-flags>
                                    <api-flag package="test.pkg" name="kept_flag" mutability="mutable" status="enabled"/>
                                </api-flags>
                            </config>
                        """,
                    ),
                ),
            checkCompilation = true,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            public abstract class AbstractBase {
                                public AbstractBase() {}
                                public abstract void bar();
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            @FlaggedApi("test.pkg.reverted_flag")
                            public abstract class Mid extends AbstractBase {
                                private Mid() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            public class Other {
                                public Other() {}

                                @FlaggedApi("test.pkg.kept_flag")
                                public void keptMethod() {}
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public abstract class AbstractBase {
                        ctor public AbstractBase();
                        method public abstract void bar();
                      }
                      public class Mid extends test.pkg.AbstractBase {
                        ctor public Mid();
                        method public void bar();
                      }
                      public class Other {
                        ctor public Other();
                      }
                    }
                """,
            expectedApiSignature =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public abstract class AbstractBase {
                        ctor public AbstractBase();
                        method public abstract void bar();
                      }
                      public class Mid extends test.pkg.AbstractBase {
                        ctor public Mid();
                        method public void bar();
                      }
                      public class Other {
                        ctor public Other();
                        method @FlaggedApi("test.pkg.kept_flag") public void keptMethod();
                      }
                    }
                """,
            format = FileFormat.V2,
        )
    }

    /**
     * Verify that when a codebase contains reverted `@FlaggedApi` items, `CompatibilityCheck` still
     * reports real breaking changes on unreverted items with their original source `file:line`.
     */
    @Test
    fun `Test compatibility check with reverted items reports real breaking change with source location`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles =
                arrayOf(
                    xml(
                        "config-flags.xml",
                        """
                            <config xmlns="http://www.google.com/tools/metalava/config">
                                <api-flags>
                                    <api-flag package="test.pkg" name="kept_flag" mutability="mutable" status="enabled"/>
                                </api-flags>
                            </config>
                        """,
                    ),
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            @FlaggedApi("test.pkg.reverted_flag")
                            public abstract class RevertedAbstract {
                                private RevertedAbstract() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            public class Other {
                                public Other() {}

                                public long changedReturn() { return 0L; }

                                @FlaggedApi("test.pkg.kept_flag")
                                public void keptMethod() {}
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class Other {
                        ctor public Other();
                        method public int changedReturn();
                      }
                      public class RevertedAbstract {
                        ctor public RevertedAbstract();
                      }
                    }
                """,
            expectedIssues =
                """
                    src/test/pkg/Other.java:8: error: Binary breaking change: Method test.pkg.Other.changedReturn has changed return type from int to long [ChangedType]
                """,
            format = FileFormat.V2,
        )
    }

    /**
     * Verify that when a codebase contains reverted `@FlaggedApi` items and both
     * `checkCompatibilityApiReleased` and `checkCompatibilityRemovedApiReleased` are configured,
     * the reverted snapshot preserves `REMOVED` APIs (avoiding spurious errors on kept removed
     * methods) while still reporting genuinely deleted removed methods.
     */
    @Test
    fun `Test compatibility check with reverted items checks removed API released`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles =
                arrayOf(
                    xml(
                        "config-flags.xml",
                        """
                            <config xmlns="http://www.google.com/tools/metalava/config">
                                <api-flags>
                                    <api-flag package="test.pkg" name="kept_flag" mutability="mutable" status="enabled"/>
                                </api-flags>
                            </config>
                        """,
                    ),
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            @FlaggedApi("test.pkg.reverted_flag")
                            public abstract class RevertedAbstract {
                                private RevertedAbstract() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;
                            import android.annotation.RemovedFromApi;

                            public class Other {
                                public Other() {}

                                @RemovedFromApi
                                public void keptRemoved() {}

                                @FlaggedApi("test.pkg.kept_flag")
                                public void keptMethod() {}
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class Other {
                        ctor public Other();
                      }
                      public class RevertedAbstract {
                        ctor public RevertedAbstract();
                      }
                    }
                """,
            checkCompatibilityRemovedApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class Other {
                        method public void deletedFromRemoved();
                        method public void keptRemoved();
                      }
                    }
                """,
            expectedIssues =
                """
                    removed-released-api.txt:4: error: Binary breaking change: Removed method test.pkg.Other.deletedFromRemoved() [RemovedMethod]
                """,
            format = FileFormat.V2,
        )
    }

    /**
     * Verify that `CompatibilityCheck` terminates cleanly without overflowing the stack when a
     * mixed-flag build creates a supertype inversion cycle (`A <-> B` and `I <-> J`) with genuinely
     * removed methods and fields.
     */
    @Test
    fun `Test compatibility check terminates on mixed-flag supertype inversion cycle with removed members`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles =
                arrayOf(
                    xml(
                        "config-flags.xml",
                        """
                            <config xmlns="http://www.google.com/tools/metalava/config">
                                <api-flags>
                                    <api-flag package="test.pkg" name="kept_flag" mutability="mutable" status="enabled"/>
                                </api-flags>
                            </config>
                        """,
                    ),
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            @FlaggedApi("test.pkg.reverted_flag")
                            public class A {
                                public A() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            @FlaggedApi("test.pkg.kept_flag")
                            public class B extends A {
                                public B() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            @FlaggedApi("test.pkg.reverted_flag")
                            public interface I {
                                default void run() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            @FlaggedApi("test.pkg.kept_flag")
                            public interface J extends I {
                                @Override
                                default void run() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public class Impl implements I, J {
                                public Impl() {}

                                @Override
                                public void run() {}
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class A extends test.pkg.B {
                        ctor public A();
                      }
                      public class B {
                        ctor public B();
                      }
                      public interface I extends test.pkg.J {
                        method public default void run();
                      }
                      public class Impl implements test.pkg.I test.pkg.J {
                        ctor public Impl();
                        method public void run();
                      }
                      public interface J {
                        method public default void run();
                      }
                    }
                """,
            checkCompatibilityRemovedApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class B {
                        method public void deletedRemovedMethod();
                        field public static final int DELETED_REMOVED_FIELD = 1;
                      }
                      public interface J {
                        method public default void deletedRemovedItfMethod();
                      }
                    }
                """,
            extraArguments =
                arrayOf(
                    "--hide",
                    CompatibilityIssues.CHANGED_SUPERCLASS.name,
                    "--hide",
                    CompatibilityIssues.REMOVED_INTERFACE.name,
                    "--hide",
                    CompatibilityIssues.ADDED_INTERFACE.name,
                ),
            expectedIssues =
                """
                    removed-released-api.txt:4: error: Binary breaking change: Removed method test.pkg.B.deletedRemovedMethod() [RemovedMethod]
                    removed-released-api.txt:5: error: Binary breaking change: Removed field test.pkg.B.DELETED_REMOVED_FIELD [RemovedField]
                    removed-released-api.txt:8: error: Binary breaking change: Removed method test.pkg.J.deletedRemovedItfMethod() [RemovedMethod]
                """,
            format = FileFormat.V2,
        )
    }

    /**
     * Verify that under `FileFormat.V2` (`add-additional-overrides=no` for signature output),
     * `CompatibilityCheck` still constructs its reverted snapshot with
     * `add-additional-overrides=minimal` so a required concrete override of an abstract superclass
     * method and interface default method is restored rather than reported as `ChangedAbstract`.
     */
    @Test
    fun `Test compatibility check restores required concrete override under Format V2`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles =
                arrayOf(
                    xml(
                        "config-flags.xml",
                        """
                            <config xmlns="http://www.google.com/tools/metalava/config">
                                <api-flags>
                                    <api-flag package="test.pkg" name="kept_flag" mutability="mutable" status="enabled"/>
                                </api-flags>
                            </config>
                        """,
                    ),
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            public abstract class AbstractBase {
                                public AbstractBase() {}
                                public abstract void run();
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public interface DefaultRunner {
                                default void run() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public class ConcreteHelper extends AbstractBase {
                                public ConcreteHelper() {}
                                @Override
                                public void run() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            @FlaggedApi("test.pkg.reverted_flag")
                            public class Runner extends ConcreteHelper implements DefaultRunner {
                                public Runner() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            public class Other {
                                public Other() {}

                                @FlaggedApi("test.pkg.kept_flag")
                                public void keptMethod() {}
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public abstract class AbstractBase {
                        ctor public AbstractBase();
                        method public abstract void run();
                      }
                      public class ConcreteHelper extends test.pkg.AbstractBase {
                        ctor public ConcreteHelper();
                        method public void run();
                      }
                      public interface DefaultRunner {
                        method public default void run();
                      }
                      public class Other {
                        ctor public Other();
                      }
                      public class Runner extends test.pkg.AbstractBase implements test.pkg.DefaultRunner {
                        ctor public Runner();
                        method public void run();
                      }
                    }
                """,
            format = FileFormat.V2,
        )
    }

    /**
     * Verify that an acyclic hidden diamond hierarchy retains required concrete overrides under
     * `add-additional-overrides=yes` (regression guard so cycle protection in
     * `MethodItem.requiresOverride` does not treat a shared diamond ancestor as a cycle back-edge).
     */
    @Test
    fun `Test acyclic hidden diamond retains required concrete override in add-additional-overrides format`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            checkCompilation = true,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            public interface Top {
                                default void foo() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            interface Left extends Top {
                                @Override
                                void foo();
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            interface Right extends Top {
                                @Override
                                void foo();
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            abstract class Bottom implements Left, Right {
                                @Override
                                public abstract void foo();
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public class Impl extends Bottom {
                                public Impl() {}

                                @Override
                                public void foo() {}
                            }
                        """
                    ),
                ),
            extraArguments = arrayOf("--format-defaults", "add-additional-overrides=yes"),
            expectedApiSignature =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Impl implements test.pkg.Top {
                        ctor public Impl();
                        method public void foo();
                      }
                      public interface Top {
                        method public default void foo();
                      }
                    }
                """,
            format = FileFormat.V5,
        )
    }

    /**
     * Verify that `CompatibilityCheck` terminates cleanly on mixed-flag supertype cycles when
     * checking a `CORE` method throwing a `@removed` cyclic exception (`ClassItem.allSuperClasses`)
     * and adding a kept abstract method to cyclic effectively-sealed abstract classes.
     */
    @Test
    fun `Test compatibility check handles mixed-flag supertype cycles in throws and effectively sealed classes`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles =
                arrayOf(
                    xml(
                        "config-flags.xml",
                        """
                            <config xmlns="http://www.google.com/tools/metalava/config">
                                <api-flags>
                                    <api-flag package="test.pkg" name="kept_flag" mutability="mutable" status="enabled"/>
                                </api-flags>
                            </config>
                        """,
                    ),
                ),
            checkCompilation = false,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            /** @removed */
                            @FlaggedApi("test.pkg.reverted_flag")
                            public class ExA extends Exception {
                                public ExA() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            /** @removed */
                            @FlaggedApi("test.pkg.kept_flag")
                            public class ExB extends ExA {
                                public ExB() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public class Thrower {
                                public Thrower() {}
                                public void run() throws ExB {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            @FlaggedApi("test.pkg.reverted_flag")
                            public abstract class SealedA {
                                SealedA() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            @FlaggedApi("test.pkg.kept_flag")
                            public abstract class SealedB extends SealedA {
                                SealedB() {}

                                @FlaggedApi("test.pkg.kept_flag")
                                public abstract void addedAbstract();
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public abstract class SealedA extends test.pkg.SealedB {
                      }
                      public abstract class SealedB {
                      }
                      public class Thrower {
                        ctor public Thrower();
                        method public void run() throws java.lang.Exception;
                      }
                    }
                """,
            checkCompatibilityRemovedApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class ExA extends test.pkg.ExB {
                        ctor public ExA();
                      }
                      public class ExB extends java.lang.Exception {
                        ctor public ExB();
                      }
                    }
                """,
            extraArguments =
                arrayOf(
                    "--hide",
                    CompatibilityIssues.CHANGED_SUPERCLASS.name,
                    "--hide",
                    CompatibilityIssues.CHANGED_THROWS.name,
                    "--hide",
                    ApiAnalysisIssues.HIDDEN_SUPERCLASS.name,
                    "--hide",
                    ApiAnalysisIssues.REFERENCES_HIDDEN.name,
                ),
            format = FileFormat.V2,
        )
    }

    /**
     * Verify that `CompatibilityCheck` terminates cleanly on a mixed-flag Kotlin supertype cycle
     * when removing a parameter default value (which walks `ClassItem.filteredMethods` with
     * `includeSuperClassMethods = true`).
     */
    @RequiresCapabilities(Capability.KOTLIN)
    @Test
    fun `Test compatibility check handles mixed-flag Kotlin supertype cycle when checking default params`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles =
                arrayOf(
                    xml(
                        "config-flags.xml",
                        """
                            <config xmlns="http://www.google.com/tools/metalava/config">
                                <api-flags>
                                    <api-flag package="test.pkg" name="kept_flag" mutability="mutable" status="enabled"/>
                                </api-flags>
                            </config>
                        """,
                    ),
                ),
            checkCompilation = false,
            sourceFiles =
                arrayOf(
                    kotlin(
                        """
                            package test.pkg

                            import android.annotation.FlaggedApi

                            @FlaggedApi("test.pkg.reverted_flag")
                            open class KtA

                            @FlaggedApi("test.pkg.kept_flag")
                            open class KtB : KtA() {
                                fun action(x: Int) {}
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 4.0
                    package test.pkg {
                      public class KtA extends test.pkg.KtB {
                        ctor public KtA();
                      }
                      public class KtB {
                        ctor public KtB();
                        method public final void action(optional int x);
                      }
                    }
                """,
            extraArguments =
                arrayOf(
                    "--hide",
                    CompatibilityIssues.CHANGED_SUPERCLASS.name,
                ),
            expectedIssues =
                """
                    src/test/pkg/KtA.kt:10: error: Source breaking change: Attempted to remove default value from parameter x in test.pkg.KtB.action(int x) [DefaultValueChange]
                """,
            format = FileFormat.V4,
        )
    }

    /**
     * Verify that `HiddenAspectsInheritor` does not mistake a reverted `@FlaggedApi` interface
     * implemented by a package-private superclass for a `@Hide` interface and inline its unreleased
     * constants onto a public subclass.
     */
    @Test
    fun `Test hidden aspects inheritance does not inline constants from reverted supertypes`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles = arrayOf(KnownConfigFiles.configEmptyApiFlags),
            checkCompilation = true,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            @FlaggedApi("test.pkg.reverted_flag")
                            public interface RevertedConstants {
                                int UNRELEASED_CONST = 42;
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            class PackagePrivateBase implements RevertedConstants {
                                public static final int EXISTING_HIDDEN_CONST = 1;
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public class PublicSub extends PackagePrivateBase {
                                public PublicSub() {}
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class PublicSub {
                        ctor public PublicSub();
                        field public static final int EXISTING_HIDDEN_CONST = 1; // 0x1
                      }
                    }
                """,
            expectedApiSignature =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class PublicSub {
                        ctor public PublicSub();
                        field public static final int EXISTING_HIDDEN_CONST = 1; // 0x1
                      }
                    }
                """,
            format = FileFormat.V2,
        )
    }

    /**
     * Verify that a reverted nested class extending a `@Hide` superclass whose closest visible
     * ancestor still matches the previously released superclass preserves extracted `@IntDef`
     * annotations, `DocAnalyzer`-enhanced documentation, and previously released hidden constants
     * without leaking unreleased members from the `@Hide` superclass.
     */
    @Test
    fun `Test reverted class extending hidden superclass preserves extracted annotations and enhanced docs`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles = arrayOf(KnownConfigFiles.configEmptyApiFlags),
            docStubs = true,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;
                            import android.annotation.Hide;
                            import android.annotation.IntDef;
                            import android.annotation.NonNull;
                            import java.lang.annotation.Retention;
                            import java.lang.annotation.RetentionPolicy;

                            @FlaggedApi("test.pkg.reverted_flag")
                            public final class KeyManager {
                                public static final int STATE_UNVERIFIED = 0;
                                public static final int STATE_VERIFIED = 1;

                                @Hide
                                @IntDef(value = {STATE_UNVERIFIED, STATE_VERIFIED})
                                @Retention(RetentionPolicy.SOURCE)
                                public @interface VerificationState {}

                                private KeyManager() {}

                                @Hide
                                abstract static class BaseKey {
                                    public static final int EXISTING_HIDDEN_CONST = 7;
                                    public static final int UNRELEASED_HIDDEN_CONST = 9;

                                    /** Returns verification state. */
                                    @VerificationState
                                    public int getState() {
                                        return STATE_UNVERIFIED;
                                    }

                                    /** Returns account id. */
                                    @NonNull
                                    public String getAccountId() {
                                        return "";
                                    }

                                    public void unreleasedHiddenMethod() {}
                                }

                                public static final class ContactKey extends BaseKey {
                                    public ContactKey() {}
                                }
                            }
                        """
                    ),
                    flaggedApiSource,
                    intDefAnnotationSource,
                    nonNullSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public final class KeyManager {
                        field public static final int STATE_UNVERIFIED = 0; // 0x0
                        field public static final int STATE_VERIFIED = 1; // 0x1
                      }
                      public static final class KeyManager.ContactKey {
                        ctor public KeyManager.ContactKey();
                        method @NonNull public String getAccountId();
                        method public int getState();
                        field public static final int EXISTING_HIDDEN_CONST = 7; // 0x7
                      }
                    }
                """,
            expectedApiSignature =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public final class KeyManager {
                        field public static final int STATE_UNVERIFIED = 0; // 0x0
                        field public static final int STATE_VERIFIED = 1; // 0x1
                      }
                      public static final class KeyManager.ContactKey {
                        ctor public KeyManager.ContactKey();
                        method @NonNull public String getAccountId();
                        method public int getState();
                        field public static final int EXISTING_HIDDEN_CONST = 7; // 0x7
                      }
                    }
                """,
            extractAnnotations =
                mapOf(
                    "test.pkg" to
                        """
                            <?xml version="1.0" encoding="UTF-8"?>
                            <root>
                              <item name="test.pkg.KeyManager.ContactKey int getState()">
                                <annotation name="androidx.annotation.IntDef">
                                  <val name="value" val="{test.pkg.KeyManager.STATE_UNVERIFIED, test.pkg.KeyManager.STATE_VERIFIED}" />
                                </annotation>
                              </item>
                            </root>
                        """
                ),
            expectedStubFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public final class KeyManager {
                            KeyManager() { throw new RuntimeException("Stub!"); }
                            public static final int STATE_UNVERIFIED = 0;
                            public static final int STATE_VERIFIED = 1;
                            public static final class ContactKey {
                            public ContactKey() { throw new RuntimeException("Stub!"); }
                            /**
                             * Returns account id.
                             * @return This value will never be {@code null}.
                             */
                            @androidx.annotation.NonNull
                            public java.lang.String getAccountId() { throw new RuntimeException("Stub!"); }
                            /**
                             * Returns verification state.
                             *
                             * @return Value is one of the following:
                             * <ul>
                             *   <li>{@link test.pkg.KeyManager#STATE_UNVERIFIED}</li>
                             *   <li>{@link test.pkg.KeyManager#STATE_VERIFIED}</li>
                             * </ul>
                             */
                            public int getState() { throw new RuntimeException("Stub!"); }
                            public static final int EXISTING_HIDDEN_CONST = 7;
                            }
                            }
                        """
                    ),
                ),
            format = FileFormat.V2,
        )
    }

    /**
     * Verify that a reverted `@SystemApi` class extending a `@Hide` superclass that implements a
     * `@SystemApi` interface with a `default` method retains the concrete override in stubs.
     */
    @Test
    fun `Test reverted class extending hidden superclass retains override of interface default method in stubs`() {
        check(
            apiSurface = KnownApiSurface.SYSTEM,
            configFiles = arrayOf(KnownConfigFiles.configEmptyApiFlags),
            checkCompilation = true,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import android.annotation.SystemApi;

                            @SystemApi
                            public interface OnDeviceModel {
                                default void prewarm() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.Hide;

                            @Hide
                            public abstract class BaseOnDeviceModel implements OnDeviceModel {
                                @Override
                                public void prewarm() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;
                            import android.annotation.SystemApi;

                            @SystemApi
                            @FlaggedApi("test.pkg.reverted_flag")
                            public final class ContentProtectionModel extends BaseOnDeviceModel {
                                public ContentProtectionModel() {}
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public final class ContentProtectionModel implements test.pkg.OnDeviceModel {
                        ctor public ContentProtectionModel();
                        method public void prewarm();
                      }
                      public interface OnDeviceModel {
                        method public default void prewarm();
                      }
                    }
                """,
            expectedStubFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public final class ContentProtectionModel implements test.pkg.OnDeviceModel {
                            public ContentProtectionModel() { throw new RuntimeException("Stub!"); }
                            public void prewarm() { throw new RuntimeException("Stub!"); }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public interface OnDeviceModel {
                            public default void prewarm() { throw new RuntimeException("Stub!"); }
                            }
                        """
                    ),
                ),
            format = FileFormat.V2,
        )
    }

    /**
     * Verify that an unflagged subclass of a reverted class does not reach through the reverted
     * class into a newly added hidden superclass to inherit unreleased concrete methods.
     */
    @Test
    fun `Test subclass of reverted class does not inherit methods from reverted superclass hidden base`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles = arrayOf(KnownConfigFiles.configEmptyApiFlags),
            checkCompilation = true,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            public interface PublicInterface {
                                void action();
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            class HiddenHelper implements PublicInterface {
                                @Override
                                public void action() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            @FlaggedApi("test.pkg.reverted_flag")
                            public class Parent extends HiddenHelper {
                                public Parent() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public abstract class SubParent extends Parent implements PublicInterface {
                                public SubParent() {}
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class Parent {
                        ctor public Parent();
                      }
                      public interface PublicInterface {
                        method public void action();
                      }
                      public abstract class SubParent extends test.pkg.Parent implements test.pkg.PublicInterface {
                        ctor public SubParent();
                      }
                    }
                """,
            expectedApiSignature =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class Parent {
                        ctor public Parent();
                      }
                      public interface PublicInterface {
                        method public void action();
                      }
                      public abstract class SubParent extends test.pkg.Parent implements test.pkg.PublicInterface {
                        ctor public SubParent();
                      }
                    }
                """,
            expectedStubFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class Parent {
                            public Parent() { throw new RuntimeException("Stub!"); }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public interface PublicInterface {
                            public void action();
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public abstract class SubParent extends test.pkg.Parent implements test.pkg.PublicInterface {
                            public SubParent() { throw new RuntimeException("Stub!"); }
                            }
                        """
                    ),
                ),
            format = FileFormat.V2,
        )
    }

    /**
     * Verify that `HiddenAspectsInheritor.inheritInterfacesFromHiddenSuperClasses` maps type
     * variables along effective post-revert supertypes when inheriting a generic interface from a
     * `@Hide` superclass (`HiddenRoot<T>`) above an intermediate reverted superclass (`Mid`),
     * substituting `PublicContainer<String>` onto `Sub` instead of adding raw `PublicContainer<T>`
     * with an unbound type variable.
     */
    @Test
    fun `Test unflagged subclass does not inherit raw type variables from hidden superclass above reverted ancestor`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles = arrayOf(KnownConfigFiles.configEmptyApiFlags),
            extraArguments = arrayOf("--hide", ApiAnalysisIssues.HIDDEN_SUPERCLASS.name),
            checkCompilation = true,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            public interface PublicContainer<T> {}
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.Hide;

                            @Hide
                            public class HiddenRoot<T> implements PublicContainer<T> {
                                public HiddenRoot() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public class PublicBase extends HiddenRoot<String> {
                                public PublicBase() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            @FlaggedApi("test.pkg.reverted_flag")
                            public class RevertedOther {
                                public RevertedOther() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            @FlaggedApi("test.pkg.reverted_flag")
                            public class Mid extends RevertedOther {
                                public Mid() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public class Sub extends Mid {
                                public Sub() {}
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class Mid extends test.pkg.PublicBase implements test.pkg.PublicContainer<java.lang.String> {
                        ctor public Mid();
                      }
                      public class PublicBase implements test.pkg.PublicContainer<java.lang.String> {
                        ctor public PublicBase();
                      }
                      public interface PublicContainer<T> {
                      }
                      public class Sub extends test.pkg.Mid implements test.pkg.PublicContainer<java.lang.String> {
                        ctor public Sub();
                      }
                    }
                """,
            expectedApiSignature =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class Mid extends test.pkg.PublicBase implements test.pkg.PublicContainer<java.lang.String> {
                        ctor public Mid();
                      }
                      public class PublicBase implements test.pkg.PublicContainer<java.lang.String> {
                        ctor public PublicBase();
                      }
                      public interface PublicContainer<T> {
                      }
                      public class Sub extends test.pkg.Mid implements test.pkg.PublicContainer<java.lang.String> {
                        ctor public Sub();
                      }
                    }
                """,
            format = FileFormat.V2,
        )
    }

    /**
     * Verify that when a reverted class newly extends a package-private superclass whose closest
     * visible ancestor still matches the reverted superclass, `HiddenAspectsInheritor` does not
     * duplicate methods whose `revertItem` was synthesized from an ancestor interface (`default`
     * methods, which would produce invalid `public default` methods on a class stub, or `abstract`
     * methods, which would leak into the class stub).
     */
    @Test
    fun `Test reverted class extending hidden helper does not leak default or abstract interface overrides`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles = arrayOf(KnownConfigFiles.configEmptyApiFlags),
            checkCompilation = true,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            public interface PublicInterface {
                                default void action() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            class HiddenHelper {
                                public void action() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            @FlaggedApi("test.pkg.reverted_flag")
                            public class MyClass extends HiddenHelper implements PublicInterface {
                                public MyClass() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public interface AbstractInterface {
                                void work();
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public class GrandParent {
                                public GrandParent() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            class HiddenWorkHelper extends GrandParent implements AbstractInterface {
                                @Override
                                public void work() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            @FlaggedApi("test.pkg.reverted_flag")
                            public abstract class Child extends HiddenWorkHelper implements AbstractInterface {
                                public Child() {}
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public interface AbstractInterface {
                        method public void work();
                      }
                      public abstract class Child extends test.pkg.GrandParent implements test.pkg.AbstractInterface {
                        ctor public Child();
                      }
                      public class GrandParent {
                        ctor public GrandParent();
                      }
                      public class MyClass implements test.pkg.PublicInterface {
                        ctor public MyClass();
                      }
                      public interface PublicInterface {
                        method public default void action();
                      }
                    }
                """,
            expectedStubFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public interface AbstractInterface {
                            public void work();
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public abstract class Child extends test.pkg.GrandParent implements test.pkg.AbstractInterface {
                            public Child() { throw new RuntimeException("Stub!"); }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class GrandParent {
                            public GrandParent() { throw new RuntimeException("Stub!"); }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class MyClass implements test.pkg.PublicInterface {
                            public MyClass() { throw new RuntimeException("Stub!"); }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public interface PublicInterface {
                            public default void action() { throw new RuntimeException("Stub!"); }
                            }
                        """
                    ),
                ),
            format = FileFormat.V2,
        )
    }

    /**
     * Verify that a reverted class implementing a non-reverted `@Hide` constants interface still
     * inlines its previously released constants (without leaking unreleased constants or reporting
     * `RemovedField`).
     */
    @Test
    fun `Test reverted class preserves released constants from non-reverted hidden interface`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles = arrayOf(KnownConfigFiles.configEmptyApiFlags),
            checkCompilation = true,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import android.annotation.Hide;

                            @Hide
                            public interface HiddenConstants {
                                int RELEASED_CONST = 1;
                                int UNRELEASED_CONST = 2;
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            @FlaggedApi("test.pkg.reverted_flag")
                            public class Host implements HiddenConstants, AutoCloseable {
                                public Host() {}

                                @Override
                                public void close() {}
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class Host {
                        ctor public Host();
                        field public static final int RELEASED_CONST = 1; // 0x1
                      }
                    }
                """,
            expectedApiSignature =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class Host {
                        ctor public Host();
                        field public static final int RELEASED_CONST = 1; // 0x1
                      }
                    }
                """,
            expectedStubFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class Host {
                            public Host() { throw new RuntimeException("Stub!"); }
                            public static final int RELEASED_CONST = 1;
                            }
                        """
                    ),
                ),
            format = FileFormat.V2,
        )
    }

    /**
     * Verify that when an unannotated public class inherits a `@FlaggedApi`-reverted method from a
     * package-private hidden superclass whose `revertItem` is synthesized from an implemented
     * public interface (`inheritedFrom != null`), `HiddenAspectsInheritor` skips the duplicated
     * method instead of leaking it into the subclass stub.
     */
    @Test
    fun `Test reverted method on hidden superclass does not leak into unannotated subclass stub`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles = arrayOf(KnownConfigFiles.configEmptyApiFlags),
            checkCompilation = true,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            public interface PublicInterface {
                                default void action() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            class HiddenHelper {
                                @FlaggedApi("test.pkg.reverted_flag")
                                public void action() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public class MyClass extends HiddenHelper implements PublicInterface {
                                public MyClass() {}
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class MyClass implements test.pkg.PublicInterface {
                        ctor public MyClass();
                      }
                      public interface PublicInterface {
                        method public default void action();
                      }
                    }
                """,
            expectedApiSignature =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class MyClass implements test.pkg.PublicInterface {
                        ctor public MyClass();
                      }
                      public interface PublicInterface {
                        method public default void action();
                      }
                    }
                """,
            expectedStubFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class MyClass implements test.pkg.PublicInterface {
                            public MyClass() { throw new RuntimeException("Stub!"); }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public interface PublicInterface {
                            public default void action() { throw new RuntimeException("Stub!"); }
                            }
                        """
                    ),
                ),
            format = FileFormat.V2,
        )
    }

    /**
     * Verify that duplicating a concrete method from a hidden generic superclass located above a
     * reverted intermediate superclass substitutes type arguments along effective (post-revert)
     * supertypes instead of leaking unbound type variables or stale reverted type arguments.
     */
    @Test
    fun `Test inheriting concrete method from hidden generic superclass above reverted intermediate`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles = arrayOf(KnownConfigFiles.configEmptyApiFlags),
            checkCompilation = true,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import java.util.List;

                            public interface PublicContainer<T> {
                                void accept(List<T> value);
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import java.util.List;

                            abstract class HiddenRoot<T> implements PublicContainer<T> {
                                HiddenRoot() {}

                                @Override
                                public void accept(List<T> value) {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public class PublicBase extends HiddenRoot<String> {
                                public PublicBase() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import java.util.List;

                            public class RevertedOther implements PublicContainer<String> {
                                public RevertedOther() {}

                                @Override
                                public void accept(List<String> value) {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            @FlaggedApi("test.pkg.reverted_flag")
                            public class Mid extends RevertedOther {
                                public Mid() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public class Sub extends Mid implements PublicContainer<String> {
                                public Sub() {}
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class Mid extends test.pkg.PublicBase {
                        ctor public Mid();
                      }
                      public class PublicBase implements test.pkg.PublicContainer<java.lang.String> {
                        ctor public PublicBase();
                        method public void accept(java.util.List<java.lang.String>);
                      }
                      public interface PublicContainer<T> {
                        method public void accept(java.util.List<T>);
                      }
                      public class RevertedOther implements test.pkg.PublicContainer<java.lang.String> {
                        ctor public RevertedOther();
                        method public void accept(java.util.List<java.lang.String>);
                      }
                      public class Sub extends test.pkg.Mid implements test.pkg.PublicContainer<java.lang.String> {
                        ctor public Sub();
                      }
                    }
                """,
            expectedApiSignature =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class Mid extends test.pkg.PublicBase {
                        ctor public Mid();
                      }
                      public class PublicBase implements test.pkg.PublicContainer<java.lang.String> {
                        ctor public PublicBase();
                        method public void accept(java.util.List<java.lang.String>);
                      }
                      public interface PublicContainer<T> {
                        method public void accept(java.util.List<T>);
                      }
                      public class RevertedOther implements test.pkg.PublicContainer<java.lang.String> {
                        ctor public RevertedOther();
                        method public void accept(java.util.List<java.lang.String>);
                      }
                      public class Sub extends test.pkg.Mid implements test.pkg.PublicContainer<java.lang.String> {
                        ctor public Sub();
                      }
                    }
                """,
            format = FileFormat.V2,
        )
    }

    /**
     * Verify that a reverted class extending a non-reverted hidden superclass preserves
     * non-reverted `@RemovedFromApi` methods inherited from that hidden superclass in
     * `--removed-api`.
     */
    @Test
    fun `Test reverted class preserves non-reverted RemovedFromApi method from hidden superclass`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles = arrayOf(KnownConfigFiles.configEmptyApiFlags),
            checkCompilation = true,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            public interface Extra {}
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.RemovedFromApi;

                            class HiddenBase {
                                HiddenBase() {}

                                public void coreFromHidden() {}

                                @RemovedFromApi
                                public void removedFromHidden() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            @FlaggedApi("test.pkg.reverted_flag")
                            public class RevertedSub extends HiddenBase implements Extra {
                                public RevertedSub() {}
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public interface Extra {
                      }
                      public class RevertedSub {
                        ctor public RevertedSub();
                        method public void coreFromHidden();
                      }
                    }
                """,
            checkCompatibilityRemovedApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class RevertedSub {
                        method public void removedFromHidden();
                      }
                    }
                """,
            expectedApiSignature =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public interface Extra {
                      }
                      public class RevertedSub {
                        ctor public RevertedSub();
                        method public void coreFromHidden();
                      }
                    }
                """,
            removedApi =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class RevertedSub {
                        method public void removedFromHidden();
                      }
                    }
                """,
            format = FileFormat.V2,
        )
    }

    /**
     * Verify that `HiddenAspectsInheritor` does not climb through a completely reverted class
     * (`RevertedMid`) into a hidden superclass above it (`HiddenRoot`) and leak `HiddenRoot`'s
     * concrete interface implementation or hidden constants onto `PublicSub`, while still
     * inheriting constants from the direct non-reverted hidden superclass (`PackagePrivateMid`)
     * when no non-hidden ancestor is reachable.
     */
    @Test
    fun `Test hidden aspects inheritance stops at completely reverted intermediate superclass`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles = arrayOf(KnownConfigFiles.configEmptyApiFlags),
            checkCompilation = true,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            public interface PublicInterface {
                                void action();
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            interface HiddenRootConstants {
                                int ROOT_CONST = 2;
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            abstract class HiddenRoot implements PublicInterface, HiddenRootConstants {
                                @Override
                                public void action() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            @FlaggedApi("test.pkg.reverted_flag")
                            public class RevertedMid extends HiddenRoot {
                                public RevertedMid() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            class PackagePrivateMid extends RevertedMid {
                                public static final int MID_CONST = 1;
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public abstract class PublicSub extends PackagePrivateMid implements PublicInterface {
                                public PublicSub() {}
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public interface PublicInterface {
                        method public void action();
                      }
                      public abstract class PublicSub implements test.pkg.PublicInterface {
                        ctor public PublicSub();
                        field public static final int MID_CONST = 1; // 0x1
                      }
                    }
                """,
            extraArguments =
                arrayOf(
                    "--hide",
                    ApiAnalysisIssues.HIDDEN_SUPERCLASS.name,
                ),
            expectedApiSignature =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public interface PublicInterface {
                        method public void action();
                      }
                      public abstract class PublicSub implements test.pkg.PublicInterface {
                        ctor public PublicSub();
                        field public static final int MID_CONST = 1; // 0x1
                      }
                    }
                """,
            format = FileFormat.V2,
        )
    }

    /**
     * Verify that under `add-additional-overrides=minimal` on an extending surface (`system`),
     * `SnapshotRevertPostProcessor.isCoveredBySnapshotSuperMethod` checks wider extending surfaces
     * so a previously released `public` override of `Object.toString()` required by a `@SystemApi`
     * abstract superclass is restored into the `system` delta.
     */
    @Test
    fun `Test multi-surface revert restores base-surface Object override required by SystemApi abstract superclass under minimal`() {
        val sources =
            arrayOf(
                java(
                    """
                        package test.pkg;

                        import android.annotation.SystemApi;

                        @SystemApi
                        public abstract class SystemBase {
                            public SystemBase() {}
                            @Override
                            public abstract String toString();
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;

                        import android.annotation.FlaggedApi;
                        import android.annotation.SystemApi;

                        @FlaggedApi("test.pkg.disabled_flag")
                        @SystemApi
                        public class RevertedMid extends SystemBase {
                            public RevertedMid() {}
                            @Override
                            public String toString() { return ""; }
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;

                        import android.annotation.FlaggedApi;

                        @FlaggedApi("test.pkg.disabled_flag")
                        public class PublicChild extends RevertedMid {
                            public PublicChild() {}
                        }
                    """
                ),
                flaggedApiSource,
            )

        check(
            apiSurface = KnownApiSurface.SYSTEM,
            configFiles =
                arrayOf(
                    xml(
                        "config-flags.xml",
                        """
                            <config xmlns="http://www.google.com/tools/metalava/config">
                                <api-flags/>
                            </config>
                        """,
                    ),
                ),
            checkCompilation = true,
            sourceFiles = sources,
            checkCompatibilityApiReleasedList =
                listOf(
                    """
                        // Signature format: 5.0
                        package test.pkg {
                          public class PublicChild {
                            ctor public PublicChild();
                            method public String toString();
                          }
                        }
                    """,
                    """
                        // Signature format: 5.0
                        package test.pkg {
                          public class PublicChild extends test.pkg.SystemBase {
                          }
                          public abstract class SystemBase {
                            ctor public SystemBase();
                            method public abstract String toString();
                          }
                        }
                    """,
                ),
            extraArguments = arrayOf("--format-defaults", "add-additional-overrides=minimal"),
            expectedApiSignature =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class PublicChild extends test.pkg.SystemBase {
                        method public String toString();
                      }
                      public abstract class SystemBase {
                        ctor public SystemBase();
                        method public abstract String toString();
                      }
                    }
                """,
            format = FileFormat.V5,
        )
    }

    /**
     * Verify that `SnapshotRevertPostProcessor.recomputeElidableApiVariants` under
     * `add-additional-overrides=minimal` recomputes both `elidableApiVariants` (when reverting
     * `final` <-> non-`final` on a class overriding a single interface `default` method) and
     * `superClassApiVariants` (when reverting `SystemBase.toString()` from concrete back to
     * `abstract`).
     */
    @Test
    fun `Test source revert recomputes minimal elision for reverted final class and SystemApi abstract method`() {
        check(
            apiSurface = KnownApiSurface.SYSTEM,
            configFiles =
                arrayOf(
                    xml(
                        "config-flags.xml",
                        """
                            <config xmlns="http://www.google.com/tools/metalava/config">
                                <api-flags/>
                            </config>
                        """,
                    ),
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import android.annotation.SystemApi;

                            @SystemApi
                            public interface DefaultItf {
                                default void action() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;
                            import android.annotation.SystemApi;

                            @FlaggedApi("test.pkg.disabled_flag")
                            @SystemApi
                            public final class RevertedFinalImpl implements DefaultItf {
                                public RevertedFinalImpl() {}
                                @Override
                                public void action() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;
                            import android.annotation.SystemApi;

                            @SystemApi
                            public abstract class SystemBase {
                                public SystemBase() {}
                                @FlaggedApi("test.pkg.disabled_flag")
                                @Override
                                public String toString() { return ""; }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public class PublicChild extends SystemBase {
                                public PublicChild() {}
                                @Override
                                public String toString() { return ""; }
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 5.0
                    // - add-additional-overrides=minimal
                    package test.pkg {
                      public interface DefaultItf {
                        method public default void action();
                      }
                      public class PublicChild extends test.pkg.SystemBase {
                        ctor public PublicChild();
                        method public String toString();
                      }
                      public class RevertedFinalImpl implements test.pkg.DefaultItf {
                        ctor public RevertedFinalImpl();
                        method public void action();
                      }
                      public abstract class SystemBase {
                        ctor public SystemBase();
                        method public abstract String toString();
                      }
                    }
                """,
            extraArguments = arrayOf("--format-defaults", "add-additional-overrides=minimal"),
            expectedApiSignature =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public interface DefaultItf {
                        method public default void action();
                      }
                      public class PublicChild extends test.pkg.SystemBase {
                        method public String toString();
                      }
                      public class RevertedFinalImpl implements test.pkg.DefaultItf {
                        ctor public RevertedFinalImpl();
                        method public void action();
                      }
                      public abstract class SystemBase {
                        ctor public SystemBase();
                        method public abstract String toString();
                      }
                    }
                """,
            format = FileFormat.V5,
        )
    }

    @Test
    fun `Test minimal snapshot elision processes supertypes before alphabetically earlier subclasses`() {
        check(
            configFiles = arrayOf(KnownConfigFiles.configEmptyApiFlags),
            checkCompilation = true,
            sourceFiles =
                arrayOf(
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

                            import android.annotation.FlaggedApi;

                            // Named `ZzzMid` so alphabetical order visits `AaaSub` first.
                            // Before revert, `ZzzMid.foo()` is NOT elided (because it re-abstracts
                            // concrete `Base.foo()` under the disabled flag, which also prevents
                            // `AaaSub.foo()` from being elided). After revert to the previously
                            // released `ZzzMid` (where `foo()` was not re-abstracted), `ZzzMid.foo()`
                            // reverts away/becomes elided and `AaaSub.foo()` must then also be
                            // elided against `Base.foo()`.
                            /** @deprecated */
                            @Deprecated
                            public abstract class ZzzMid extends Base {
                                public ZzzMid() {}
                                @FlaggedApi("test.pkg.disabled_flag")
                                @Override
                                public abstract void foo();
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public class AaaSub extends ZzzMid {
                                public AaaSub() {}
                                @Override
                                public void foo() {}
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 5.0
                    // - add-additional-overrides=minimal
                    package test.pkg {
                      public class AaaSub extends test.pkg.ZzzMid {
                        ctor public AaaSub();
                      }
                      public class Base {
                        ctor public Base();
                        method public void foo();
                      }
                      @Deprecated public abstract class ZzzMid extends test.pkg.Base {
                        ctor @Deprecated public ZzzMid();
                      }
                    }
                """,
            extraArguments = arrayOf("--format-defaults", "add-additional-overrides=minimal"),
            expectedApiSignature =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class AaaSub extends test.pkg.ZzzMid {
                        ctor public AaaSub();
                      }
                      public class Base {
                        ctor public Base();
                        method public void foo();
                      }
                      @Deprecated public abstract class ZzzMid extends test.pkg.Base {
                        ctor @Deprecated public ZzzMid();
                      }
                    }
                """,
            format = FileFormat.V5,
        )
    }

    /**
     * Verify that `SnapshotRevertPostProcessor` interleaves supertype elision recomputation with
     * member restoration under `add-additional-overrides=minimal`: when `GrandBase` reverts to
     * restore concrete `foo()`, unflagged `AbstractMid.foo()` (previously elided in source against
     * `Itf.foo()`) must have its stale elision cleared before `ConcreteSub` checks
     * `isCoveredBySnapshotSuperMethod()`, so `ConcreteSub.foo()` is restored rather than skipped.
     */
    @Test
    fun `Test minimal snapshot revert recomputes intermediate abstract elision before restoring subclass override`() {
        check(
            configFiles = arrayOf(KnownConfigFiles.configEmptyApiFlags),
            checkCompilation = true,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            public interface Itf {
                                void foo();
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            @FlaggedApi("test.pkg.disabled_flag")
                            public abstract class GrandBase implements Itf {
                                public GrandBase() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public abstract class AbstractMid extends GrandBase {
                                public AbstractMid() {}
                                @Override
                                public abstract void foo();
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            @FlaggedApi("test.pkg.disabled_flag")
                            public class NewHelper extends AbstractMid {
                                public NewHelper() {}
                                @Override
                                public void foo() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            @FlaggedApi("test.pkg.disabled_flag")
                            public class ConcreteSub extends NewHelper {
                                public ConcreteSub() {}
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 5.0
                    // - add-additional-overrides=minimal
                    package test.pkg {
                      public abstract class AbstractMid extends test.pkg.GrandBase {
                        ctor public AbstractMid();
                        method public abstract void foo();
                      }
                      public class ConcreteSub extends test.pkg.AbstractMid {
                        ctor public ConcreteSub();
                        method public void foo();
                      }
                      public class GrandBase implements test.pkg.Itf {
                        ctor public GrandBase();
                        method public void foo();
                      }
                      public interface Itf {
                        method public void foo();
                      }
                    }
                """,
            extraArguments = arrayOf("--format-defaults", "add-additional-overrides=minimal"),
            expectedApiSignature =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public abstract class AbstractMid extends test.pkg.GrandBase {
                        ctor public AbstractMid();
                        method public abstract void foo();
                      }
                      public class ConcreteSub extends test.pkg.AbstractMid {
                        ctor public ConcreteSub();
                        method public void foo();
                      }
                      public class GrandBase implements test.pkg.Itf {
                        ctor public GrandBase();
                        method public void foo();
                      }
                      public interface Itf {
                        method public void foo();
                      }
                    }
                """,
            format = FileFormat.V5,
        )
    }
}
