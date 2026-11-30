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

import com.android.tools.metalava.cli.common.ARG_STUB_PACKAGES
import com.android.tools.metalava.model.ANDROID_FLAGGED_API
import com.android.tools.metalava.model.ANDROID_REQUIRES_FLAG
import com.android.tools.metalava.model.ANDROID_SYSTEM_API
import com.android.tools.metalava.model.provider.Capability
import com.android.tools.metalava.model.testing.RequiresCapabilities
import com.android.tools.metalava.model.text.FileFormat
import com.android.tools.metalava.reporter.Issues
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
            skipEmitPackages = listOf("test.pkg.flags", "android.annotation"),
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
            skipEmitPackages = listOf("test.pkg.flags", "android.annotation"),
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
                // TODO(b/588340459): BoundedSub.compute(Number) should be elided once post-revert
                //  elision is recomputed.
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class BoundedSub extends test.pkg.BoundedSuper<java.lang.Number> {
                        ctor public BoundedSub();
                        method public Number compute(Number);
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
                // TODO(b/588340459): IoSub.execute() should be elided once findDuplicateSuperMethod
                //  substitutes generic superclass type parameters.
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
                        method public void execute() throws java.io.IOException;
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
                // TODO(b/588340459): SystemSub.get(String) should be elided once post-revert
                //  elision is recomputed.
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class SystemSub extends test.pkg.GenericSuper<java.lang.String> implements test.pkg.StringGetter {
                        ctor public SystemSub();
                        method public String get(String);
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
                // TODO(b/588340459): MyMap.reinitialize() should be elided once post-revert
                //  override elision is recomputed.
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

            // TODO(b/588340459): Remove once CompatibilityCheck runs against the reverted snapshot.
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

            // TODO(b/588340459): Remove once CompatibilityCheck runs against the reverted snapshot.
            extraArguments = arrayOf("--hide", "RemovedFinalStrict"),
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
                    Issues.REMOVED_METHOD.name,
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
                    Issues.REMOVED_CLASS.name,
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
                    Issues.REMOVED_METHOD.name,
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
            skipEmitPackages = listOf("android.annotation"),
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
                    Issues.CHANGED_SUPERCLASS.name,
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
                // TODO(b/588340459): Outer.Inner.foo() is @Deprecated overriding undeprecated
                //  Base.foo() and must not be elided once Outer's deprecation is reverted.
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
                    Issues.CHANGED_SUPERCLASS.name,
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
}
