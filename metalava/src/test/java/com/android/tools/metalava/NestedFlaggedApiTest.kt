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

import com.android.tools.lint.checks.infrastructure.TestFile
import com.android.tools.metalava.compatibility.CompatibilityIssues
import com.android.tools.metalava.config.ApiFlagActionConfig.Mutability.IMMUTABLE
import com.android.tools.metalava.config.ApiFlagActionConfig.Mutability.MUTABLE
import com.android.tools.metalava.config.ApiFlagActionConfig.Status.DISABLED
import com.android.tools.metalava.config.ApiFlagActionConfig.Status.ENABLED
import com.android.tools.metalava.config.ApiFlagConfig
import com.android.tools.metalava.config.ApiFlagsConfig
import com.android.tools.metalava.config.Config
import com.android.tools.metalava.config.toTestFile
import com.android.tools.metalava.model.ANDROID_FLAGGED_API
import com.android.tools.metalava.model.ANDROID_SYSTEM_API
import com.android.tools.metalava.model.api.flags.ApiFlagAction
import com.android.tools.metalava.model.api.flags.ApiFlagAction.FINALIZE
import com.android.tools.metalava.model.api.flags.ApiFlagAction.KEEP
import com.android.tools.metalava.model.api.flags.ApiFlagAction.REVERT
import com.android.tools.metalava.model.provider.Capability
import com.android.tools.metalava.model.testing.RequiresCapabilities
import com.android.tools.metalava.model.text.FORMAT_V6_WITH_JAVA_SEALED_CLASSES
import com.android.tools.metalava.model.text.FileFormat
import com.android.tools.metalava.testing.KnownSourceFiles.flaggedApiSource
import com.android.tools.metalava.testing.java
import com.android.tools.metalava.testing.kotlin
import org.junit.Test

/**
 * Tests for nested `@FlaggedApi` annotations, e.g. `outer` on an outer class and `nested` on a
 * nested class or class member.
 */
class NestedFlaggedApiTest : DriverTest() {
    /** Create an [ApiFlagConfig] for flag [name] that produces [action]. */
    private fun createApiFlagConfig(name: String, action: ApiFlagAction): ApiFlagConfig =
        when (action) {
            REVERT ->
                ApiFlagConfig(
                    pkg = "test.pkg",
                    name = name,
                    mutability = IMMUTABLE,
                    status = DISABLED,
                    isExported = true,
                )
            KEEP ->
                ApiFlagConfig(
                    pkg = "test.pkg",
                    name = name,
                    mutability = MUTABLE,
                    status = ENABLED,
                    isExported = true,
                )
            FINALIZE ->
                ApiFlagConfig(
                    pkg = "test.pkg",
                    name = name,
                    mutability = IMMUTABLE,
                    status = ENABLED,
                    isExported = true,
                )
        }

    /**
     * Create a flags configuration [TestFile] for [flags] (pairs of flag name and [ApiFlagAction]).
     */
    private fun flagsConfigFile(vararg flags: Pair<String, ApiFlagAction>): TestFile {
        val config =
            Config(
                apiFlags =
                    ApiFlagsConfig(
                        flags = flags.map { (name, action) -> createApiFlagConfig(name, action) }
                    )
            )
        return config.toTestFile("flags-config.xml")
    }

    /**
     * Check the behavior of nested `@FlaggedApi` annotations (`outer` on the outer class `Foo` and
     * `nested` on a nested class and method) when configured with [outerAction] and [nestedAction].
     */
    private fun checkNestedFlags(
        outerAction: ApiFlagAction,
        nestedAction: ApiFlagAction,
        checkCompatibilityApiReleased: String =
            """
                // Signature format: 5.0
            """,
        expectedApiSignature: String,
        expectedStubFiles: Array<TestFile> = emptyArray(),
        expectedIssues: String = "",
    ) {
        check(
            configFiles =
                arrayOf(flagsConfigFile("outer" to outerAction, "nested" to nestedAction)),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import $ANDROID_FLAGGED_API;

                            @FlaggedApi("test.pkg.outer")
                            public class Foo {
                                public Foo() {}

                                public void method() {}

                                @FlaggedApi("test.pkg.nested")
                                public void flaggedMethod() {}

                                public static class Nested {
                                    public Nested() {}
                                    public void method() {}
                                }

                                @FlaggedApi("test.pkg.nested")
                                public static class FlaggedNested {
                                    public FlaggedNested() {}
                                    public void method() {}
                                }
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased = checkCompatibilityApiReleased,
            expectedApiSignature = expectedApiSignature,
            expectedStubFiles = expectedStubFiles,
            stubPaths = expectedStubFiles.map { it.targetRelativePath }.toTypedArray(),
            expectedIssues = expectedIssues,
        )
    }

    @Test
    fun `Test outer revert and nested revert`() {
        checkNestedFlags(
            outerAction = REVERT,
            nestedAction = REVERT,
            expectedApiSignature =
                """
                    // Signature format: 5.0
                """,
            expectedStubFiles = emptyArray(),
        )
    }

    @Test
    fun `Test outer revert and nested keep`() {
        checkNestedFlags(
            outerAction = REVERT,
            nestedAction = KEEP,
            expectedApiSignature =
                """
                    // Signature format: 5.0
                """,
            expectedStubFiles = emptyArray(),
            expectedIssues =
                """
                    src/test/pkg/Foo.java:5: error: @FlaggedApi flag test.pkg.outer is reverted but contains flags in a conflicting state [InvalidFlagNesting]
                    src/test/pkg/Foo.java:11: error: @FlaggedApi flag test.pkg.nested is not-finalized but is contained by a flag in a conflicting state [InvalidFlagNesting]
                    src/test/pkg/Foo.java:19: error: @FlaggedApi flag test.pkg.nested is not-finalized but is contained by a flag in a conflicting state [InvalidFlagNesting]
                """,
        )
    }

    @Test
    fun `Test outer revert and nested keep with outer in previously released API`() {
        // Because Foo was in the previously released API, reverting test.pkg.outer reverts Foo to
        // its previously released state (public class Foo {}) rather than removing it, and reverts
        // unflagged new members (Foo(), method(), Nested). However, flaggedMethod() and
        // FlaggedNested are explicitly guarded by test.pkg.nested (KEEP) inside an existing class
        // Foo, so they are kept in the signature and stubs, and no InvalidFlagNesting issue should
        // be reported.
        checkNestedFlags(
            outerAction = REVERT,
            nestedAction = KEEP,
            checkCompatibilityApiReleased =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Foo {
                      }
                    }
                """,
            expectedApiSignature =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Foo {
                        method @FlaggedApi("test.pkg.nested") public void flaggedMethod();
                      }
                      @FlaggedApi("test.pkg.nested") public static class Foo.FlaggedNested {
                        ctor public Foo.FlaggedNested();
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
                            public class Foo {
                            Foo() { throw new RuntimeException("Stub!"); }
                            @android.annotation.RequiresFlag("test.pkg.nested")
                            public void flaggedMethod() { throw new RuntimeException("Stub!"); }
                            @android.annotation.RequiresFlag("test.pkg.nested")
                            public static class FlaggedNested {
                            @android.annotation.RequiresFlag("test.pkg.nested")
                            public FlaggedNested() { throw new RuntimeException("Stub!"); }
                            @android.annotation.RequiresFlag("test.pkg.nested")
                            public void method() { throw new RuntimeException("Stub!"); }
                            }
                            }
                        """
                    ),
                ),
        )
    }

    @Test
    fun `Test outer revert and nested finalize`() {
        checkNestedFlags(
            outerAction = REVERT,
            nestedAction = FINALIZE,
            expectedApiSignature =
                """
                    // Signature format: 5.0
                """,
            expectedStubFiles = emptyArray(),
            expectedIssues =
                """
                    src/test/pkg/Foo.java:5: error: @FlaggedApi flag test.pkg.outer is reverted but contains flags in a conflicting state [InvalidFlagNesting]
                    src/test/pkg/Foo.java:11: error: @FlaggedApi flag test.pkg.nested is finalized but is contained by a flag in a conflicting state [InvalidFlagNesting]
                    src/test/pkg/Foo.java:19: error: @FlaggedApi flag test.pkg.nested is finalized but is contained by a flag in a conflicting state [InvalidFlagNesting]
                """,
        )
    }

    @Test
    fun `Test outer revert and nested finalize with outer in previously released API`() {
        // Because Foo was in the previously released API, reverting test.pkg.outer reverts Foo to
        // its previously released state (public class Foo {}) rather than removing it, and reverts
        // unflagged new members (Foo(), method(), Nested). However, flaggedMethod() and
        // FlaggedNested are explicitly guarded by test.pkg.nested (FINALIZE) inside an existing
        // class Foo, so they are included as finalized (unflagged) APIs in the signature and stubs,
        // and no InvalidFlagNesting issue should be reported.
        checkNestedFlags(
            outerAction = REVERT,
            nestedAction = FINALIZE,
            checkCompatibilityApiReleased =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Foo {
                      }
                    }
                """,
            expectedApiSignature =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Foo {
                        method public void flaggedMethod();
                      }
                      public static class Foo.FlaggedNested {
                        ctor public Foo.FlaggedNested();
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
                            public class Foo {
                            Foo() { throw new RuntimeException("Stub!"); }
                            public void flaggedMethod() { throw new RuntimeException("Stub!"); }
                            public static class FlaggedNested {
                            public FlaggedNested() { throw new RuntimeException("Stub!"); }
                            public void method() { throw new RuntimeException("Stub!"); }
                            }
                            }
                        """
                    ),
                ),
        )
    }

    @Test
    fun `Test outer keep and nested revert`() {
        checkNestedFlags(
            outerAction = KEEP,
            nestedAction = REVERT,
            expectedApiSignature =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      @FlaggedApi("test.pkg.outer") public class Foo {
                        ctor public Foo();
                        method public void method();
                      }
                      @FlaggedApi("test.pkg.outer") public static class Foo.Nested {
                        ctor public Foo.Nested();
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
                            @android.annotation.RequiresFlag("test.pkg.outer")
                            public class Foo {
                            @android.annotation.RequiresFlag("test.pkg.outer")
                            public Foo() { throw new RuntimeException("Stub!"); }
                            @android.annotation.RequiresFlag("test.pkg.outer")
                            public void method() { throw new RuntimeException("Stub!"); }
                            @android.annotation.RequiresFlag("test.pkg.outer")
                            public static class Nested {
                            @android.annotation.RequiresFlag("test.pkg.outer")
                            public Nested() { throw new RuntimeException("Stub!"); }
                            @android.annotation.RequiresFlag("test.pkg.outer")
                            public void method() { throw new RuntimeException("Stub!"); }
                            }
                            }
                        """
                    ),
                ),
        )
    }

    @Test
    fun `Test outer keep and nested keep`() {
        checkNestedFlags(
            outerAction = KEEP,
            nestedAction = KEEP,
            expectedApiSignature =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      @FlaggedApi("test.pkg.outer") public class Foo {
                        ctor public Foo();
                        method @FlaggedApi("test.pkg.nested") public void flaggedMethod();
                        method public void method();
                      }
                      @FlaggedApi("test.pkg.nested") public static class Foo.FlaggedNested {
                        ctor public Foo.FlaggedNested();
                        method public void method();
                      }
                      @FlaggedApi("test.pkg.outer") public static class Foo.Nested {
                        ctor public Foo.Nested();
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
                            @android.annotation.RequiresFlag("test.pkg.outer")
                            public class Foo {
                            @android.annotation.RequiresFlag("test.pkg.outer")
                            public Foo() { throw new RuntimeException("Stub!"); }
                            @android.annotation.RequiresFlag("test.pkg.nested")
                            public void flaggedMethod() { throw new RuntimeException("Stub!"); }
                            @android.annotation.RequiresFlag("test.pkg.outer")
                            public void method() { throw new RuntimeException("Stub!"); }
                            @android.annotation.RequiresFlag("test.pkg.nested")
                            public static class FlaggedNested {
                            @android.annotation.RequiresFlag("test.pkg.nested")
                            public FlaggedNested() { throw new RuntimeException("Stub!"); }
                            @android.annotation.RequiresFlag("test.pkg.nested")
                            public void method() { throw new RuntimeException("Stub!"); }
                            }
                            @android.annotation.RequiresFlag("test.pkg.outer")
                            public static class Nested {
                            @android.annotation.RequiresFlag("test.pkg.outer")
                            public Nested() { throw new RuntimeException("Stub!"); }
                            @android.annotation.RequiresFlag("test.pkg.outer")
                            public void method() { throw new RuntimeException("Stub!"); }
                            }
                            }
                        """
                    ),
                ),
        )
    }

    @Test
    fun `Test outer keep and nested finalize`() {
        checkNestedFlags(
            outerAction = KEEP,
            nestedAction = FINALIZE,
            expectedApiSignature =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      @FlaggedApi("test.pkg.outer") public class Foo {
                        ctor public Foo();
                        method public void flaggedMethod();
                        method public void method();
                      }
                      public static class Foo.FlaggedNested {
                        ctor public Foo.FlaggedNested();
                        method public void method();
                      }
                      @FlaggedApi("test.pkg.outer") public static class Foo.Nested {
                        ctor public Foo.Nested();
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
                            @android.annotation.RequiresFlag("test.pkg.outer")
                            public class Foo {
                            @android.annotation.RequiresFlag("test.pkg.outer")
                            public Foo() { throw new RuntimeException("Stub!"); }
                            public void flaggedMethod() { throw new RuntimeException("Stub!"); }
                            @android.annotation.RequiresFlag("test.pkg.outer")
                            public void method() { throw new RuntimeException("Stub!"); }
                            public static class FlaggedNested {
                            public FlaggedNested() { throw new RuntimeException("Stub!"); }
                            public void method() { throw new RuntimeException("Stub!"); }
                            }
                            @android.annotation.RequiresFlag("test.pkg.outer")
                            public static class Nested {
                            @android.annotation.RequiresFlag("test.pkg.outer")
                            public Nested() { throw new RuntimeException("Stub!"); }
                            @android.annotation.RequiresFlag("test.pkg.outer")
                            public void method() { throw new RuntimeException("Stub!"); }
                            }
                            }
                        """
                    ),
                ),
            expectedIssues =
                """
                    src/test/pkg/Foo.java:5: error: @FlaggedApi flag test.pkg.outer is not-finalized but contains flags in a conflicting state [InvalidFlagNesting]
                    src/test/pkg/Foo.java:11: error: @FlaggedApi flag test.pkg.nested is finalized but is contained by a flag in a conflicting state [InvalidFlagNesting]
                    src/test/pkg/Foo.java:19: error: @FlaggedApi flag test.pkg.nested is finalized but is contained by a flag in a conflicting state [InvalidFlagNesting]
                """,
        )
    }

    @Test
    fun `Test outer keep and nested finalize with outer in previously released API`() {
        // Because Foo was in the previously released API, Foo is already part of the released API,
        // so finalizing nested items inside Foo does not conflict with Foo's @FlaggedApi.
        checkNestedFlags(
            outerAction = KEEP,
            nestedAction = FINALIZE,
            checkCompatibilityApiReleased =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Foo {
                      }
                    }
                """,
            expectedApiSignature =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      @FlaggedApi("test.pkg.outer") public class Foo {
                        ctor public Foo();
                        method public void flaggedMethod();
                        method public void method();
                      }
                      public static class Foo.FlaggedNested {
                        ctor public Foo.FlaggedNested();
                        method public void method();
                      }
                      @FlaggedApi("test.pkg.outer") public static class Foo.Nested {
                        ctor public Foo.Nested();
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
                            public class Foo {
                            @android.annotation.RequiresFlag("test.pkg.outer")
                            public Foo() { throw new RuntimeException("Stub!"); }
                            public void flaggedMethod() { throw new RuntimeException("Stub!"); }
                            @android.annotation.RequiresFlag("test.pkg.outer")
                            public void method() { throw new RuntimeException("Stub!"); }
                            public static class FlaggedNested {
                            public FlaggedNested() { throw new RuntimeException("Stub!"); }
                            public void method() { throw new RuntimeException("Stub!"); }
                            }
                            @android.annotation.RequiresFlag("test.pkg.outer")
                            public static class Nested {
                            @android.annotation.RequiresFlag("test.pkg.outer")
                            public Nested() { throw new RuntimeException("Stub!"); }
                            @android.annotation.RequiresFlag("test.pkg.outer")
                            public void method() { throw new RuntimeException("Stub!"); }
                            }
                            }
                        """
                    ),
                ),
        )
    }

    @Test
    fun `Test outer finalize and nested revert`() {
        checkNestedFlags(
            outerAction = FINALIZE,
            nestedAction = REVERT,
            expectedApiSignature =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Foo {
                        ctor public Foo();
                        method public void method();
                      }
                      public static class Foo.Nested {
                        ctor public Foo.Nested();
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
                            public class Foo {
                            public Foo() { throw new RuntimeException("Stub!"); }
                            public void method() { throw new RuntimeException("Stub!"); }
                            public static class Nested {
                            public Nested() { throw new RuntimeException("Stub!"); }
                            public void method() { throw new RuntimeException("Stub!"); }
                            }
                            }
                        """
                    ),
                ),
        )
    }

    @Test
    fun `Test outer finalize and nested keep`() {
        checkNestedFlags(
            outerAction = FINALIZE,
            nestedAction = KEEP,
            expectedApiSignature =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Foo {
                        ctor public Foo();
                        method @FlaggedApi("test.pkg.nested") public void flaggedMethod();
                        method public void method();
                      }
                      @FlaggedApi("test.pkg.nested") public static class Foo.FlaggedNested {
                        ctor public Foo.FlaggedNested();
                        method public void method();
                      }
                      public static class Foo.Nested {
                        ctor public Foo.Nested();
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
                            public class Foo {
                            public Foo() { throw new RuntimeException("Stub!"); }
                            @android.annotation.RequiresFlag("test.pkg.nested")
                            public void flaggedMethod() { throw new RuntimeException("Stub!"); }
                            public void method() { throw new RuntimeException("Stub!"); }
                            @android.annotation.RequiresFlag("test.pkg.nested")
                            public static class FlaggedNested {
                            @android.annotation.RequiresFlag("test.pkg.nested")
                            public FlaggedNested() { throw new RuntimeException("Stub!"); }
                            @android.annotation.RequiresFlag("test.pkg.nested")
                            public void method() { throw new RuntimeException("Stub!"); }
                            }
                            public static class Nested {
                            public Nested() { throw new RuntimeException("Stub!"); }
                            public void method() { throw new RuntimeException("Stub!"); }
                            }
                            }
                        """
                    ),
                ),
        )
    }

    @Test
    fun `Test outer finalize and nested finalize`() {
        checkNestedFlags(
            outerAction = FINALIZE,
            nestedAction = FINALIZE,
            expectedApiSignature =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Foo {
                        ctor public Foo();
                        method public void flaggedMethod();
                        method public void method();
                      }
                      public static class Foo.FlaggedNested {
                        ctor public Foo.FlaggedNested();
                        method public void method();
                      }
                      public static class Foo.Nested {
                        ctor public Foo.Nested();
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
                            public class Foo {
                            public Foo() { throw new RuntimeException("Stub!"); }
                            public void flaggedMethod() { throw new RuntimeException("Stub!"); }
                            public void method() { throw new RuntimeException("Stub!"); }
                            public static class FlaggedNested {
                            public FlaggedNested() { throw new RuntimeException("Stub!"); }
                            public void method() { throw new RuntimeException("Stub!"); }
                            }
                            public static class Nested {
                            public Nested() { throw new RuntimeException("Stub!"); }
                            public void method() { throw new RuntimeException("Stub!"); }
                            }
                            }
                        """
                    ),
                ),
        )
    }

    @Test
    fun `Test outer revert, nested1 finalize, nested2 revert, nested3 finalize`() {
        check(
            configFiles =
                arrayOf(
                    flagsConfigFile(
                        "outer" to REVERT,
                        "nested1" to FINALIZE,
                        "nested2" to REVERT,
                        "nested3" to FINALIZE,
                    )
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import $ANDROID_FLAGGED_API;

                            @FlaggedApi("test.pkg.outer")
                            public class Foo {
                                public Foo() {}

                                @FlaggedApi("test.pkg.nested1")
                                public static class Nested1 {
                                    public Nested1() {}

                                    @FlaggedApi("test.pkg.nested2")
                                    public static class Nested2 {
                                        public Nested2() {}

                                        @FlaggedApi("test.pkg.nested3")
                                        public void method() {}
                                    }
                                }
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 5.0
                """,
            expectedApiSignature =
                """
                    // Signature format: 5.0
                """,
            expectedStubFiles = emptyArray(),
            stubPaths = emptyArray(),
            expectedIssues =
                """
                    src/test/pkg/Foo.java:5: error: @FlaggedApi flag test.pkg.outer is reverted but contains flags in a conflicting state [InvalidFlagNesting]
                    src/test/pkg/Foo.java:9: error: @FlaggedApi flag test.pkg.nested1 is finalized but is contained by a flag in a conflicting state [InvalidFlagNesting]
                    src/test/pkg/Foo.java:13: error: @FlaggedApi flag test.pkg.nested2 is reverted but contains flags in a conflicting state [InvalidFlagNesting]
                    src/test/pkg/Foo.java:17: error: @FlaggedApi flag test.pkg.nested3 is finalized but is contained by a flag in a conflicting state [InvalidFlagNesting]
                """,
        )
    }

    @Test
    fun `Test outer revert, nested1 revert, nested2 finalize`() {
        check(
            configFiles =
                arrayOf(
                    flagsConfigFile(
                        "outer" to REVERT,
                        "nested1" to REVERT,
                        "nested2" to FINALIZE,
                    )
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import $ANDROID_FLAGGED_API;

                            @FlaggedApi("test.pkg.outer")
                            public class Foo {
                                public Foo() {}

                                @FlaggedApi("test.pkg.nested1")
                                public static class Nested1 {
                                    public Nested1() {}

                                    @FlaggedApi("test.pkg.nested2")
                                    public void method() {}
                                }
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 5.0
                """,
            expectedApiSignature =
                """
                    // Signature format: 5.0
                """,
            expectedStubFiles = emptyArray(),
            stubPaths = emptyArray(),
            expectedIssues =
                """
                    src/test/pkg/Foo.java:5: error: @FlaggedApi flag test.pkg.outer is reverted but contains flags in a conflicting state [InvalidFlagNesting]
                    src/test/pkg/Foo.java:9: error: @FlaggedApi flag test.pkg.nested1 is reverted but contains flags in a conflicting state [InvalidFlagNesting]
                    src/test/pkg/Foo.java:13: error: @FlaggedApi flag test.pkg.nested2 is finalized but is contained by a flag in a conflicting state [InvalidFlagNesting]
                """,
        )
    }

    @Test
    fun `Test outer revert and nested finalize on SystemApi class in public surface`() {
        // Because Foo is annotated with @SystemApi, it is explicitly hidden from the public API
        // surface, so its @FlaggedApi annotation and those of its members should not be checked
        // for invalid flag nesting when generating the public surface.
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles =
                arrayOf(
                    flagsConfigFile(
                        "outer" to REVERT,
                        "nested" to FINALIZE,
                    )
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import $ANDROID_FLAGGED_API;
                            import $ANDROID_SYSTEM_API;

                            @FlaggedApi("test.pkg.outer")
                            @SystemApi
                            public class Foo {
                                public Foo() {}

                                @FlaggedApi("test.pkg.nested")
                                public void flaggedMethod() {}
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 5.0
                """,
            expectedApiSignature =
                """
                    // Signature format: 5.0
                """,
            expectedStubFiles = emptyArray(),
            stubPaths = emptyArray(),
        )
    }

    /**
     * Verify that when a previously released class adds a `@FlaggedApi` type parameter whose flag
     * is reverted while enclosed members and nested classes use a kept flag, items referencing or
     * capturing the type parameter report `InvalidFlagNesting` and revert alongside the class
     * header, while independent members remain kept.
     */
    @Test
    fun `Test outer revert and nested keep on newly added class type parameter`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            checkCompilation = true,
            configFiles =
                arrayOf(
                    flagsConfigFile(
                        "outer" to REVERT,
                        "nested" to KEEP,
                    )
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import $ANDROID_FLAGGED_API;

                            @FlaggedApi("test.pkg.outer")
                            public class Box<T> {
                                public Box() {}

                                @FlaggedApi("test.pkg.nested")
                                public Box(String label) {}

                                @FlaggedApi("test.pkg.nested")
                                public Box(T initialValue) {}

                                @FlaggedApi("test.pkg.nested")
                                public void accept(T value) {}

                                @FlaggedApi("test.pkg.nested")
                                public void independentMethod() {}

                                @FlaggedApi("test.pkg.nested")
                                public class Inner {
                                    public Inner() {}
                                }

                                @FlaggedApi("test.pkg.nested")
                                public static class StaticNested {
                                    public StaticNested() {}
                                }
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Box {
                        ctor public Box();
                      }
                    }
                """,
            expectedIssues =
                """
                    src/test/pkg/Box.java:5: error: @FlaggedApi flag test.pkg.outer is reverted but contains flags in a conflicting state [InvalidFlagNesting]
                    src/test/pkg/Box.java:12: error: @FlaggedApi flag test.pkg.nested is not-finalized but is contained by a flag in a conflicting state [InvalidFlagNesting]
                    src/test/pkg/Box.java:15: error: @FlaggedApi flag test.pkg.nested is not-finalized but is contained by a flag in a conflicting state [InvalidFlagNesting]
                    src/test/pkg/Box.java:21: error: @FlaggedApi flag test.pkg.nested is not-finalized but is contained by a flag in a conflicting state [InvalidFlagNesting]
                """,
            expectedApiSignature =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Box {
                        ctor public Box();
                        ctor @FlaggedApi("test.pkg.nested") public Box(String!);
                        method @FlaggedApi("test.pkg.nested") public void independentMethod();
                      }
                      @FlaggedApi("test.pkg.nested") public static class Box.StaticNested {
                        ctor public Box.StaticNested();
                      }
                    }
                """,
            expectedStubFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class Box {
                            public Box() { throw new RuntimeException("Stub!"); }
                            @android.annotation.RequiresFlag("test.pkg.nested")
                            public Box(java.lang.String label) { throw new RuntimeException("Stub!"); }
                            @android.annotation.RequiresFlag("test.pkg.nested")
                            public void independentMethod() { throw new RuntimeException("Stub!"); }
                            @android.annotation.RequiresFlag("test.pkg.nested")
                            public static class StaticNested {
                            @android.annotation.RequiresFlag("test.pkg.nested")
                            public StaticNested() { throw new RuntimeException("Stub!"); }
                            }
                            }
                        """
                    ),
                ),
        )
    }

    /**
     * Verify that when a previously released class adds a `@FlaggedApi` type parameter whose flag
     * is reverted while enclosed members and nested classes use a finalized flag, items referencing
     * or capturing the type parameter report `InvalidFlagNesting` (`is finalized`) and revert/hide,
     * while independent items finalize cleanly (stripping `@FlaggedApi` and `@RequiresFlag`).
     */
    @Test
    fun `Test outer revert and nested finalize on newly added class type parameter`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            checkCompilation = true,
            configFiles =
                arrayOf(
                    flagsConfigFile(
                        "outer" to REVERT,
                        "nested" to FINALIZE,
                    )
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import $ANDROID_FLAGGED_API;

                            @FlaggedApi("test.pkg.outer")
                            public class Box<T> {
                                public Box() {}

                                @FlaggedApi("test.pkg.nested")
                                public Box(String label) {}

                                @FlaggedApi("test.pkg.nested")
                                public Box(T initialValue) {}

                                @FlaggedApi("test.pkg.nested")
                                public void accept(T value) {}

                                @FlaggedApi("test.pkg.nested")
                                public void independentMethod() {}

                                @FlaggedApi("test.pkg.nested")
                                public class Inner {
                                    public Inner() {}
                                }

                                @FlaggedApi("test.pkg.nested")
                                public static class StaticNested {
                                    public StaticNested() {}
                                }
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Box {
                        ctor public Box();
                      }
                    }
                """,
            expectedIssues =
                """
                    src/test/pkg/Box.java:5: error: @FlaggedApi flag test.pkg.outer is reverted but contains flags in a conflicting state [InvalidFlagNesting]
                    src/test/pkg/Box.java:12: error: @FlaggedApi flag test.pkg.nested is finalized but is contained by a flag in a conflicting state [InvalidFlagNesting]
                    src/test/pkg/Box.java:15: error: @FlaggedApi flag test.pkg.nested is finalized but is contained by a flag in a conflicting state [InvalidFlagNesting]
                    src/test/pkg/Box.java:21: error: @FlaggedApi flag test.pkg.nested is finalized but is contained by a flag in a conflicting state [InvalidFlagNesting]
                """,
            expectedApiSignature =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Box {
                        ctor public Box();
                        ctor public Box(String!);
                        method public void independentMethod();
                      }
                      public static class Box.StaticNested {
                        ctor public Box.StaticNested();
                      }
                    }
                """,
            expectedStubFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class Box {
                            public Box() { throw new RuntimeException("Stub!"); }
                            public Box(java.lang.String label) { throw new RuntimeException("Stub!"); }
                            public void independentMethod() { throw new RuntimeException("Stub!"); }
                            public static class StaticNested {
                            public StaticNested() { throw new RuntimeException("Stub!"); }
                            }
                            }
                        """
                    ),
                ),
        )
    }

    /**
     * Verify that when a previously released class adds a `@FlaggedApi` type parameter whose flag
     * is kept while enclosed members and nested classes use a finalized flag, items referencing or
     * capturing the type parameter report `InvalidFlagNesting`.
     */
    @Test
    fun `Test outer keep and nested finalize on newly added class type parameter`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            checkCompilation = true,
            configFiles =
                arrayOf(
                    flagsConfigFile(
                        "outer" to KEEP,
                        "nested" to FINALIZE,
                    )
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import $ANDROID_FLAGGED_API;

                            @FlaggedApi("test.pkg.outer")
                            public class Box<T> {
                                public Box() {}

                                @FlaggedApi("test.pkg.nested")
                                public Box(String label) {}

                                @FlaggedApi("test.pkg.nested")
                                public Box(T initialValue) {}

                                @FlaggedApi("test.pkg.nested")
                                public void accept(T value) {}

                                @FlaggedApi("test.pkg.nested")
                                public void independentMethod() {}

                                @FlaggedApi("test.pkg.nested")
                                public class Inner {
                                    public Inner() {}
                                }

                                @FlaggedApi("test.pkg.nested")
                                public static class StaticNested {
                                    public StaticNested() {}
                                }
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Box {
                        ctor public Box();
                      }
                    }
                """,
            expectedIssues =
                """
                    src/test/pkg/Box.java:5: error: @FlaggedApi flag test.pkg.outer is not-finalized but contains flags in a conflicting state [InvalidFlagNesting]
                    src/test/pkg/Box.java:12: error: @FlaggedApi flag test.pkg.nested is finalized but is contained by a flag in a conflicting state [InvalidFlagNesting]
                    src/test/pkg/Box.java:15: error: @FlaggedApi flag test.pkg.nested is finalized but is contained by a flag in a conflicting state [InvalidFlagNesting]
                    src/test/pkg/Box.java:21: error: @FlaggedApi flag test.pkg.nested is finalized but is contained by a flag in a conflicting state [InvalidFlagNesting]
                """,
            expectedApiSignature =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      @FlaggedApi("test.pkg.outer") public class Box<T> {
                        ctor public Box();
                        ctor public Box(String!);
                        ctor public Box(T);
                        method public void accept(T);
                        method public void independentMethod();
                      }
                      public class Box.Inner {
                        ctor public Box.Inner();
                      }
                      public static class Box.StaticNested {
                        ctor public Box.StaticNested();
                      }
                    }
                """,
            expectedStubFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class Box<T> {
                            public Box() { throw new RuntimeException("Stub!"); }
                            public Box(java.lang.String label) { throw new RuntimeException("Stub!"); }
                            public Box(T initialValue) { throw new RuntimeException("Stub!"); }
                            public void accept(T value) { throw new RuntimeException("Stub!"); }
                            public void independentMethod() { throw new RuntimeException("Stub!"); }
                            public class Inner {
                            public Inner() { throw new RuntimeException("Stub!"); }
                            }
                            public static class StaticNested {
                            public StaticNested() { throw new RuntimeException("Stub!"); }
                            }
                            }
                        """
                    ),
                ),
        )
    }

    /**
     * Verify that an unannotated newly added non-static inner class inside a previously released
     * class adding a `@FlaggedApi` type parameter propagates its dependency on the outer class to
     * enclosed `@FlaggedApi` members (reporting `InvalidFlagNesting` on both the outer class and
     * the enclosed member, and hiding the inner class and member on outer revert).
     */
    @Test
    fun `Test unannotated inner class propagates outer type parameter dependency to nested members`() {
        // Outer KEEP, nested FINALIZE:
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            checkCompilation = true,
            configFiles =
                arrayOf(
                    flagsConfigFile(
                        "outer" to KEEP,
                        "nested" to FINALIZE,
                    )
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import $ANDROID_FLAGGED_API;

                            @FlaggedApi("test.pkg.outer")
                            public class OnlyUnflaggedInnerBox<T> {
                                public OnlyUnflaggedInnerBox() {}

                                public class UnflaggedInner {
                                    public UnflaggedInner() {}

                                    @FlaggedApi("test.pkg.nested")
                                    public void innerMethod() {}
                                }
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class OnlyUnflaggedInnerBox {
                        ctor public OnlyUnflaggedInnerBox();
                      }
                    }
                """,
            expectedIssues =
                """
                    src/test/pkg/OnlyUnflaggedInnerBox.java:5: error: @FlaggedApi flag test.pkg.outer is not-finalized but contains flags in a conflicting state [InvalidFlagNesting]
                    src/test/pkg/OnlyUnflaggedInnerBox.java:12: error: @FlaggedApi flag test.pkg.nested is finalized but is contained by a flag in a conflicting state [InvalidFlagNesting]
                """,
        )

        // Outer REVERT, nested KEEP:
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            checkCompilation = true,
            configFiles =
                arrayOf(
                    flagsConfigFile(
                        "outer" to REVERT,
                        "nested" to KEEP,
                    )
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import $ANDROID_FLAGGED_API;

                            @FlaggedApi("test.pkg.outer")
                            public class OnlyUnflaggedInnerBox<T> {
                                public OnlyUnflaggedInnerBox() {}

                                public class UnflaggedInner {
                                    public UnflaggedInner() {}

                                    @FlaggedApi("test.pkg.nested")
                                    public void innerMethod() {}
                                }
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class OnlyUnflaggedInnerBox {
                        ctor public OnlyUnflaggedInnerBox();
                      }
                    }
                """,
            expectedIssues =
                """
                    src/test/pkg/OnlyUnflaggedInnerBox.java:5: error: @FlaggedApi flag test.pkg.outer is reverted but contains flags in a conflicting state [InvalidFlagNesting]
                    src/test/pkg/OnlyUnflaggedInnerBox.java:12: error: @FlaggedApi flag test.pkg.nested is not-finalized but is contained by a flag in a conflicting state [InvalidFlagNesting]
                """,
            expectedApiSignature =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class OnlyUnflaggedInnerBox {
                        ctor public OnlyUnflaggedInnerBox();
                      }
                    }
                """,
        )
    }

    /**
     * Verify that adding a second type parameter (`Box<T>` -> `Box<T, U>`) to an already-generic
     * previously released class leaves members referencing only pre-existing `T` unaffected, while
     * bounding members referencing newly added `U` in field types, return types, and callable
     * type-parameter bounds (`<V extends U>`).
     */
    @Test
    fun `Test adding type parameter to already generic class bounds only new type parameter positions`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            checkCompilation = true,
            extraArguments = arrayOf("--hide", "ChangedType"),
            configFiles =
                arrayOf(
                    flagsConfigFile(
                        "outer" to KEEP,
                        "nested" to FINALIZE,
                    )
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import $ANDROID_FLAGGED_API;

                            @FlaggedApi("test.pkg.outer")
                            public class GenericBox<T, U> {
                                public GenericBox() {}

                                @FlaggedApi("test.pkg.nested")
                                public T preExistingField;

                                @FlaggedApi("test.pkg.nested")
                                public U addedField;

                                @FlaggedApi("test.pkg.nested")
                                public T getPreExisting() { return null; }

                                @FlaggedApi("test.pkg.nested")
                                public U getAdded() { return null; }

                                @FlaggedApi("test.pkg.nested")
                                public <V extends T> void boundedByPreExisting(V value) {}

                                @FlaggedApi("test.pkg.nested")
                                public <V extends U> void boundedByAdded(V value) {}
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class GenericBox<T> {
                        ctor public GenericBox();
                      }
                    }
                """,
            expectedIssues =
                """
                    src/test/pkg/GenericBox.java:5: error: @FlaggedApi flag test.pkg.outer is not-finalized but contains flags in a conflicting state [InvalidFlagNesting]
                    src/test/pkg/GenericBox.java:12: error: @FlaggedApi flag test.pkg.nested is finalized but is contained by a flag in a conflicting state [InvalidFlagNesting]
                    src/test/pkg/GenericBox.java:18: error: @FlaggedApi flag test.pkg.nested is finalized but is contained by a flag in a conflicting state [InvalidFlagNesting]
                    src/test/pkg/GenericBox.java:24: error: @FlaggedApi flag test.pkg.nested is finalized but is contained by a flag in a conflicting state [InvalidFlagNesting]
                """,
        )
    }

    /**
     * Verify that when a previously released nested class (`Sub<U> extends Base<T>`) is forced to
     * revert because its superclass clause references a reverted enclosing type parameter `T`:
     * 1. Independent finalized members inside `Sub` do not report false `InvalidFlagNesting`
     *    against `Sub`'s `KEEP` flag (since `Sub` reverts to `oldSub` and remains in the API).
     * 2. `Sub`'s newly added type parameter `<U>` has its `typeParameterFlagAction` capped to
     *    `REVERT`, so enclosed `KEEP` members referencing `U` report `InvalidFlagNesting` and
     *    revert cleanly instead of crashing snapshot generation.
     */
    @Test
    fun `Test previously released nested class forced to revert by enclosing type parameter`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            checkCompilation = true,
            configFiles =
                arrayOf(
                    flagsConfigFile(
                        "outer" to REVERT,
                        "nested" to KEEP,
                        "other_keep" to KEEP,
                        "finalized" to FINALIZE,
                    )
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            public class Base<X> {
                                public Base() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import $ANDROID_FLAGGED_API;

                            @FlaggedApi("test.pkg.outer")
                            public class Outer<T> {
                                public Outer() {}

                                @FlaggedApi("test.pkg.nested")
                                public class Sub<U> extends Base<T> {
                                    public Sub() {}

                                    @FlaggedApi("test.pkg.finalized")
                                    public void unrelated() {}

                                    @FlaggedApi("test.pkg.other_keep")
                                    public void takeU(U value) {}
                                }
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Base<X> {
                        ctor public Base();
                      }
                      public class Outer {
                        ctor public Outer();
                      }
                      public class Outer.Sub {
                        ctor public Outer.Sub();
                      }
                    }
                """,
            expectedIssues =
                """
                    src/test/pkg/Outer.java:5: error: @FlaggedApi flag test.pkg.outer is reverted but contains flags in a conflicting state [InvalidFlagNesting]
                    src/test/pkg/Outer.java:9: error: @FlaggedApi flag test.pkg.nested is not-finalized but is contained by a flag in a conflicting state [InvalidFlagNesting]
                    src/test/pkg/Outer.java:16: error: @FlaggedApi flag test.pkg.other_keep is not-finalized but is contained by a flag in a conflicting state [InvalidFlagNesting]
                """,
            expectedApiSignature =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Base<X> {
                        ctor public Base();
                      }
                      public class Outer {
                        ctor public Outer();
                      }
                      public class Outer.Sub {
                        ctor public Outer.Sub();
                        method public void unrelated();
                      }
                    }
                """,
        )
    }

    /**
     * Verify that inherited non-removal `@FlaggedApi` annotations from enclosing classes are
     * resolved both when:
     * 1. A previously released unannotated nested class (`StaticNested<T>`) adds `<T>` under its
     *    enclosing class's `@FlaggedApi`.
     * 2. An unannotated new member (`accept(T)`) inside a previously released `@FlaggedApi` inner
     *    class inherits that inner class's finalized flag while referencing an outer class's
     *    unfinalized type parameter `T`.
     */
    @Test
    fun `Test inherited enclosing FlaggedApi on newly added type parameters and dependent members`() {
        // Case 1a: Outer REVERT, unannotated previously released StaticNested<T>, nested KEEP
        // accept(T):
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            checkCompilation = true,
            configFiles =
                arrayOf(
                    flagsConfigFile(
                        "outer" to REVERT,
                        "nested" to KEEP,
                    )
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import $ANDROID_FLAGGED_API;

                            @FlaggedApi("test.pkg.outer")
                            public class Outer {
                                public Outer() {}

                                public static class StaticNested<T> {
                                    public StaticNested() {}

                                    @FlaggedApi("test.pkg.nested")
                                    public void accept(T value) {}
                                }
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Outer {
                        ctor public Outer();
                      }
                      public static class Outer.StaticNested {
                        ctor public Outer.StaticNested();
                      }
                    }
                """,
            expectedIssues =
                """
                    src/test/pkg/Outer.java:5: error: @FlaggedApi flag test.pkg.outer is reverted but contains flags in a conflicting state [InvalidFlagNesting]
                    src/test/pkg/Outer.java:12: error: @FlaggedApi flag test.pkg.nested is not-finalized but is contained by a flag in a conflicting state [InvalidFlagNesting]
                """,
            expectedApiSignature =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Outer {
                        ctor public Outer();
                      }
                      public static class Outer.StaticNested {
                        ctor public Outer.StaticNested();
                      }
                    }
                """,
        )

        // Case 1b: Outer KEEP, unannotated previously released StaticNested<T>, nested FINALIZE
        // accept(T):
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            checkCompilation = true,
            configFiles =
                arrayOf(
                    flagsConfigFile(
                        "outer" to KEEP,
                        "nested" to FINALIZE,
                    )
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import $ANDROID_FLAGGED_API;

                            @FlaggedApi("test.pkg.outer")
                            public class Outer {
                                public Outer() {}

                                public static class StaticNested<T> {
                                    public StaticNested() {}

                                    @FlaggedApi("test.pkg.nested")
                                    public void accept(T value) {}
                                }
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Outer {
                        ctor public Outer();
                      }
                      public static class Outer.StaticNested {
                        ctor public Outer.StaticNested();
                      }
                    }
                """,
            expectedIssues =
                """
                    src/test/pkg/Outer.java:5: error: @FlaggedApi flag test.pkg.outer is not-finalized but contains flags in a conflicting state [InvalidFlagNesting]
                    src/test/pkg/Outer.java:12: error: @FlaggedApi flag test.pkg.nested is finalized but is contained by a flag in a conflicting state [InvalidFlagNesting]
                """,
        )

        // Case 2: Outer KEEP Box<T>, previously released Inner with FINALIZE flag adding
        // unannotated accept(T):
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            checkCompilation = true,
            configFiles =
                arrayOf(
                    flagsConfigFile(
                        "outer" to KEEP,
                        "nested" to FINALIZE,
                    )
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import $ANDROID_FLAGGED_API;

                            @FlaggedApi("test.pkg.outer")
                            public class Box<T> {
                                public Box() {}

                                @FlaggedApi("test.pkg.nested")
                                public class Inner {
                                    public Inner() {}

                                    public void accept(T value) {}
                                }
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Box {
                        ctor public Box();
                      }
                      public class Box.Inner {
                        ctor public Box.Inner();
                      }
                    }
                """,
            expectedIssues =
                """
                    src/test/pkg/Box.java:5: error: @FlaggedApi flag test.pkg.outer is not-finalized but contains flags in a conflicting state [InvalidFlagNesting]
                    src/test/pkg/Box.java:13: error: @FlaggedApi flag test.pkg.nested is finalized but is contained by a flag in a conflicting state [InvalidFlagNesting]
                """,
        )
    }

    /**
     * Verify that `CodebaseSnapshotTaker.visitConstructor` uses `containingClass.type()`
     * unconditionally, avoiding a crash when an outer class reverts `<T>` while a previously
     * released non-static inner class keeps a constructor (whose source `returnType` carried outer
     * `Box<T>`).
     */
    @Test
    fun `Test previously released non-static inner class constructor when outer type parameter reverts`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            checkCompilation = true,
            configFiles =
                arrayOf(
                    flagsConfigFile(
                        "outer" to REVERT,
                        "nested" to KEEP,
                    )
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import $ANDROID_FLAGGED_API;

                            @FlaggedApi("test.pkg.outer")
                            public class Box<T> {
                                public Box() {}

                                @FlaggedApi("test.pkg.nested")
                                public class Inner {
                                    public Inner() {}

                                    @FlaggedApi("test.pkg.nested")
                                    public Inner(String label) {}
                                }
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Box {
                        ctor public Box();
                      }
                      public class Box.Inner {
                        ctor public Box.Inner();
                      }
                    }
                """,
            expectedApiSignature =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Box {
                        ctor public Box();
                      }
                      @FlaggedApi("test.pkg.nested") public class Box.Inner {
                        ctor public Box.Inner();
                        ctor @FlaggedApi("test.pkg.nested") public Box.Inner(String!);
                      }
                    }
                """,
        )
    }

    /**
     * Verify that a previously released `sealed` non-static inner class and its previously released
     * non-static inner subclass snapshot cleanly without crashing or false `InvalidFlagNesting`
     * when the enclosing class reverts a newly added `@FlaggedApi` type parameter `<T>`.
     */
    @Test
    fun `Test sealed inner class when outer type parameter reverts`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            checkCompilation = true,
            format = FORMAT_V6_WITH_JAVA_SEALED_CLASSES,
            javaLanguageLevel = "17",
            configFiles =
                arrayOf(
                    flagsConfigFile(
                        "outer" to REVERT,
                        "nested" to KEEP,
                    )
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import $ANDROID_FLAGGED_API;

                            @FlaggedApi("test.pkg.outer")
                            public class Box<T> {
                                public Box() {}

                                @FlaggedApi("test.pkg.nested")
                                public sealed class Base {
                                    public Base() {}
                                }

                                @FlaggedApi("test.pkg.nested")
                                public final class Sub extends Base {
                                    public Sub() {}
                                }
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Box {
                        ctor public Box();
                      }
                      public sealed class Box.Base permits test.pkg.Box.Sub {
                        ctor public Box.Base();
                      }
                      public final class Box.Sub extends test.pkg.Box.Base {
                        ctor public Box.Sub();
                      }
                    }
                """,
            expectedApiSignature =
                """
                    // Signature format: 6.0
                    // - style=java
                    // - java-sealed-classes=yes
                    package test.pkg {
                      public class Box {
                        ctor public Box();
                      }
                      @FlaggedApi("test.pkg.nested") public sealed exhaustive class Box.Base permits test.pkg.Box.Sub {
                        ctor public Box.Base();
                      }
                      @FlaggedApi("test.pkg.nested") public final class Box.Sub extends test.pkg.Box.Base {
                        ctor public Box.Sub();
                      }
                    }
                """,
        )
    }

    /**
     * Verify that previously released members referencing a previously released non-static inner
     * class (whose implicit `outerClassType` carries `Box<T>`) do not falsely trigger
     * `InvalidFlagNesting`, do not lose `@ForRemoval`, and snapshot `Box<T>.Inner` cleanly to
     * `Box.Inner` when `Box<T>` reverts — while explicit `Box<List<T>>.Inner` and references to a
     * newly added non-static inner class `NewInner` are still bounded by `Box`'s `<T>`.
     */
    @Test
    fun `Test previously released non-static inner class references when outer adds type parameter`() {
        // Case 1: Outer KEEP, api35 FINALIZE on Inner and its members.
        // `self()` only references `Box<T>` implicitly via previously released `Box.Inner`, so it
        // must not report InvalidFlagNesting, while `explicitNested(Box<List<T>>.Inner)` and
        // `makeNewInner()` (referencing unreleased `NewInner`) still report InvalidFlagNesting.
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            checkCompilation = true,
            extraArguments = arrayOf("--hide", "ChangedType"),
            configFiles =
                arrayOf(
                    flagsConfigFile(
                        "outer" to KEEP,
                        "api35" to FINALIZE,
                    )
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import $ANDROID_FLAGGED_API;
                            import java.util.List;

                            @FlaggedApi("test.pkg.outer")
                            public class Box<T> {
                                public Box() {}

                                @FlaggedApi("test.pkg.api35")
                                public class Inner {
                                    public Inner() {}

                                    public Inner self() { return this; }

                                    @FlaggedApi("test.pkg.api35")
                                    public void explicitNested(Box<List<T>>.Inner other) {}
                                }

                                @FlaggedApi("test.pkg.api35")
                                public class NewInner {
                                    public NewInner() {}
                                }

                                @FlaggedApi("test.pkg.api35")
                                public NewInner makeNewInner() { return null; }
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Box {
                        ctor public Box();
                      }
                      public class Box.Inner {
                        ctor public Box.Inner();
                        method public test.pkg.Box.Inner! self();
                      }
                    }
                """,
            expectedIssues =
                """
                    src/test/pkg/Box.java:6: error: @FlaggedApi flag test.pkg.outer is not-finalized but contains flags in a conflicting state [InvalidFlagNesting]
                    src/test/pkg/Box.java:16: error: @FlaggedApi flag test.pkg.api35 is finalized but is contained by a flag in a conflicting state [InvalidFlagNesting]
                    src/test/pkg/Box.java:20: error: @FlaggedApi flag test.pkg.api35 is finalized but is contained by a flag in a conflicting state [InvalidFlagNesting]
                    src/test/pkg/Box.java:25: error: @FlaggedApi flag test.pkg.api35 is finalized but is contained by a flag in a conflicting state [InvalidFlagNesting]
                """,
        )

        // Case 2: Outer REVERT, nested KEEP on Inner, rem KEEP on `@RemovedFromApi self()`, plus
        // a method shadowing `<T>` returning `Inner`.
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            checkCompilation = true,
            configFiles =
                arrayOf(
                    flagsConfigFile(
                        "outer" to REVERT,
                        "nested" to KEEP,
                        "rem" to KEEP,
                    )
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import $ANDROID_FLAGGED_API;
                            import android.annotation.RemovedFromApi;

                            @FlaggedApi("test.pkg.outer")
                            public class Box<T> {
                                public Box() {}

                                public Inner getInner() { return null; }

                                @FlaggedApi("test.pkg.nested")
                                public class Inner {
                                    public Inner() {}

                                    @RemovedFromApi
                                    @FlaggedApi("test.pkg.rem")
                                    public Inner self() { return this; }

                                    @FlaggedApi("test.pkg.nested")
                                    public <T> Inner shadowedSelf() { return this; }
                                }
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Box {
                        ctor public Box();
                        method public test.pkg.Box.Inner! getInner();
                      }
                      public class Box.Inner {
                        ctor public Box.Inner();
                        method public test.pkg.Box.Inner! self();
                      }
                    }
                """,
            expectedApiSignature =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Box {
                        ctor public Box();
                        method public test.pkg.Box.Inner! getInner();
                      }
                      @FlaggedApi("test.pkg.nested") public class Box.Inner {
                        ctor public Box.Inner();
                        method @ForRemoval @FlaggedApi("test.pkg.rem") public test.pkg.Box.Inner! self();
                        method @FlaggedApi("test.pkg.nested") public <T> test.pkg.Box.Inner! shadowedSelf();
                      }
                    }
                """,
        )
    }

    /**
     * Verify that `@RemovedFromApi` (whether `KEEP`, `REVERT`, or `FINALIZE`) members or enclosing
     * classes referencing a newly added class type parameter never emit false `InvalidFlagNesting`,
     * and revert/hide cleanly instead of crashing when the outer class type parameter reverts.
     */
    @Test
    fun `Test removed and for-removal members referencing newly added class type parameter`() {
        // Case 1: Outer KEEP, api35 FINALIZE enclosing class: removed/for-removal members must not
        // inherit `api35` or report false InvalidFlagNesting.
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            checkCompilation = true,
            configFiles =
                arrayOf(
                    flagsConfigFile(
                        "outer" to KEEP,
                        "api35" to FINALIZE,
                        "rem_keep" to KEEP,
                        "rem_revert" to REVERT,
                        "rem_finalize" to FINALIZE,
                    )
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import $ANDROID_FLAGGED_API;
                            import android.annotation.RemovedFromApi;

                            @FlaggedApi("test.pkg.outer")
                            public class Box<T> {
                                public Box() {}

                                @FlaggedApi("test.pkg.api35")
                                public class Inner {
                                    public Inner() {}

                                    @RemovedFromApi
                                    @FlaggedApi("test.pkg.rem_keep")
                                    public void removedKeep(T value) {}

                                    @RemovedFromApi
                                    @FlaggedApi("test.pkg.rem_revert")
                                    public void removedRevert(T value) {}

                                    @RemovedFromApi
                                    @FlaggedApi("test.pkg.rem_finalize")
                                    public void removedFinalize(T value) {}
                                }
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Box {
                        ctor public Box();
                      }
                      public class Box.Inner {
                        ctor public Box.Inner();
                      }
                    }
                """,
            expectedIssues = "",
        )

        // Case 2: Outer REVERT: unreleased `@RemovedFromApi` members (and an unannotated member
        // inside a previously released `@RemovedFromApi @FlaggedApi(KEEP)` enclosing class)
        // referencing `T` must hide cleanly without crashing snapshot generation or emitting
        // InvalidFlagNesting.
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            checkCompilation = true,
            configFiles =
                arrayOf(
                    flagsConfigFile(
                        "outer" to REVERT,
                        "api35" to FINALIZE,
                        "rem_keep" to KEEP,
                        "rem_finalize" to FINALIZE,
                    )
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import $ANDROID_FLAGGED_API;
                            import android.annotation.RemovedFromApi;

                            @FlaggedApi("test.pkg.outer")
                            public class Box<T> {
                                public Box() {}

                                @FlaggedApi("test.pkg.api35")
                                public class Inner {
                                    public Inner() {}

                                    @RemovedFromApi
                                    @FlaggedApi("test.pkg.rem_keep")
                                    public void removedKeep(T value) {}

                                    @RemovedFromApi
                                    @FlaggedApi("test.pkg.rem_finalize")
                                    public void removedFinalize(T value) {}
                                }

                                @RemovedFromApi
                                @FlaggedApi("test.pkg.rem_keep")
                                public class ForRemovalInner {
                                    public ForRemovalInner() {}

                                    public void takeT(T value) {}
                                }
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Box {
                        ctor public Box();
                      }
                      public class Box.ForRemovalInner {
                        ctor public Box.ForRemovalInner();
                      }
                      public class Box.Inner {
                        ctor public Box.Inner();
                      }
                    }
                """,
            expectedApiSignature =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Box {
                        ctor public Box();
                      }
                      @ForRemoval @FlaggedApi("test.pkg.rem_keep") public class Box.ForRemovalInner {
                        ctor public Box.ForRemovalInner();
                      }
                      public class Box.Inner {
                        ctor public Box.Inner();
                      }
                    }
                """,
            removedApi =
                """
                    // Signature format: 5.0
                """,
        )
    }

    /**
     * Verify that Javadoc `@removed` members and enclosing classes (when API surfaces are not
     * configured, so `@removed` doc tags are active) referencing a newly added class type parameter
     * do not inherit enclosing addition flags or report false `InvalidFlagNesting`, and hide
     * cleanly when the outer class type parameter reverts.
     */
    @Test
    fun `Test Javadoc removed members referencing newly added class type parameter`() {
        // Case 1: Outer KEEP, api35 FINALIZE enclosing class: Javadoc `@removed` member and member
        // inside a Javadoc `@removed` class must not inherit `api35` or report false
        // InvalidFlagNesting.
        check(
            checkCompilation = true,
            configFiles =
                arrayOf(
                    flagsConfigFile(
                        "outer" to KEEP,
                        "api35" to FINALIZE,
                    )
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import $ANDROID_FLAGGED_API;

                            @FlaggedApi("test.pkg.outer")
                            public class Box<T> {
                                public Box() {}

                                @FlaggedApi("test.pkg.api35")
                                public class Inner {
                                    public Inner() {}

                                    /** @removed */
                                    public void javadocRemoved(T value) {}
                                }

                                /** @removed */
                                @FlaggedApi("test.pkg.api35")
                                public class JavadocRemovedInner {
                                    public JavadocRemovedInner() {}

                                    public void memberInJavadocRemoved(T value) {}
                                }
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Box {
                        ctor public Box();
                      }
                      public class Box.Inner {
                        ctor public Box.Inner();
                      }
                      public class Box.JavadocRemovedInner {
                        ctor public Box.JavadocRemovedInner();
                      }
                    }
                """,
            expectedIssues = "",
        )

        // Case 2: Outer REVERT: unreleased Javadoc `@removed` member referencing `T` must hide
        // cleanly without crashing snapshot generation or emitting InvalidFlagNesting.
        check(
            checkCompilation = true,
            configFiles =
                arrayOf(
                    flagsConfigFile(
                        "outer" to REVERT,
                        "api35" to FINALIZE,
                    )
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import $ANDROID_FLAGGED_API;

                            @FlaggedApi("test.pkg.outer")
                            public class Box<T> {
                                public Box() {}

                                @FlaggedApi("test.pkg.api35")
                                public class Inner {
                                    public Inner() {}

                                    /** @removed */
                                    public void javadocRemoved(T value) {}
                                }
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Box {
                        ctor public Box();
                      }
                      public class Box.Inner {
                        ctor public Box.Inner();
                      }
                    }
                """,
            expectedApiSignature =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Box {
                        ctor public Box();
                      }
                      public class Box.Inner {
                        ctor public Box.Inner();
                      }
                    }
                """,
            removedApi =
                """
                    // Signature format: 5.0
                """,
        )
    }

    /**
     * Verify that a method or nested class shadowing the enclosing class's newly added type
     * parameter name `<T>` does not depend on the enclosing class's `<T>`, while a sibling
     * unshadowed reference to `T` is still bounded.
     */
    @Test
    fun `Test shadowed type parameter does not depend on enclosing newly added type parameter`() {
        // Case 1: Outer KEEP, nested FINALIZE:
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            checkCompilation = true,
            configFiles =
                arrayOf(
                    flagsConfigFile(
                        "outer" to KEEP,
                        "nested" to FINALIZE,
                    )
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import $ANDROID_FLAGGED_API;

                            @FlaggedApi("test.pkg.outer")
                            public class Box<T> {
                                public Box() {}

                                @FlaggedApi("test.pkg.nested")
                                public <T> T shadowedMethod(T value) { return value; }

                                @FlaggedApi("test.pkg.nested")
                                public T unshadowedMethod(T value) { return value; }

                                @FlaggedApi("test.pkg.nested")
                                public static class Shadow<T> {
                                    public Shadow() {}
                                    public T id(T value) { return value; }
                                }
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Box {
                        ctor public Box();
                      }
                    }
                """,
            expectedIssues =
                """
                    src/test/pkg/Box.java:5: error: @FlaggedApi flag test.pkg.outer is not-finalized but contains flags in a conflicting state [InvalidFlagNesting]
                    src/test/pkg/Box.java:12: error: @FlaggedApi flag test.pkg.nested is finalized but is contained by a flag in a conflicting state [InvalidFlagNesting]
                """,
        )

        // Case 2: Outer REVERT, nested KEEP: shadowedMethod and Shadow<T> remain kept cleanly.
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            checkCompilation = true,
            configFiles =
                arrayOf(
                    flagsConfigFile(
                        "outer" to REVERT,
                        "nested" to KEEP,
                    )
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import $ANDROID_FLAGGED_API;

                            @FlaggedApi("test.pkg.outer")
                            public class Box<T> {
                                public Box() {}

                                @FlaggedApi("test.pkg.nested")
                                public <T> T shadowedMethod(T value) { return value; }

                                @FlaggedApi("test.pkg.nested")
                                public static class Shadow<T> {
                                    public Shadow() {}
                                    public T id(T value) { return value; }
                                }
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Box {
                        ctor public Box();
                      }
                    }
                """,
            expectedApiSignature =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Box {
                        ctor public Box();
                        method @FlaggedApi("test.pkg.nested") public <T> T shadowedMethod(T);
                      }
                      @FlaggedApi("test.pkg.nested") public static class Box.Shadow<T> {
                        ctor public Box.Shadow();
                        method public T id(T);
                      }
                    }
                """,
        )
    }

    /**
     * Verify that a `throws T` clause referencing an enclosing class's newly added type parameter
     * `<T extends Throwable>` is bounded by the outer class's flag action.
     */
    @Test
    fun `Test throws clause referencing newly added class type parameter`() {
        // Case 1: Outer REVERT, nested KEEP:
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            checkCompilation = true,
            configFiles =
                arrayOf(
                    flagsConfigFile(
                        "outer" to REVERT,
                        "nested" to KEEP,
                    )
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import $ANDROID_FLAGGED_API;

                            @FlaggedApi("test.pkg.outer")
                            public class Box<T extends Throwable> {
                                public Box() {}

                                @FlaggedApi("test.pkg.nested")
                                public void boom() throws T {}
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Box {
                        ctor public Box();
                      }
                    }
                """,
            expectedIssues =
                """
                    src/test/pkg/Box.java:5: error: @FlaggedApi flag test.pkg.outer is reverted but contains flags in a conflicting state [InvalidFlagNesting]
                    src/test/pkg/Box.java:9: error: @FlaggedApi flag test.pkg.nested is not-finalized but is contained by a flag in a conflicting state [InvalidFlagNesting]
                """,
            expectedApiSignature =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Box {
                        ctor public Box();
                      }
                    }
                """,
        )

        // Case 2: Outer KEEP, nested FINALIZE:
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            checkCompilation = true,
            configFiles =
                arrayOf(
                    flagsConfigFile(
                        "outer" to KEEP,
                        "nested" to FINALIZE,
                    )
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import $ANDROID_FLAGGED_API;

                            @FlaggedApi("test.pkg.outer")
                            public class Box<T extends Throwable> {
                                public Box() {}

                                @FlaggedApi("test.pkg.nested")
                                public void boom() throws T {}
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Box {
                        ctor public Box();
                      }
                    }
                """,
            expectedIssues =
                """
                    src/test/pkg/Box.java:5: error: @FlaggedApi flag test.pkg.outer is not-finalized but contains flags in a conflicting state [InvalidFlagNesting]
                    src/test/pkg/Box.java:9: error: @FlaggedApi flag test.pkg.nested is finalized but is contained by a flag in a conflicting state [InvalidFlagNesting]
                """,
        )
    }

    /**
     * Verify that Kotlin properties (regular, `@JvmField`, and member extension properties)
     * referencing a newly added class type parameter `<T>` are bounded by the outer class's flag
     * action.
     */
    @RequiresCapabilities(Capability.KOTLIN)
    @Test
    fun `Test Kotlin properties referencing newly added class type parameter`() {
        // Case 1: Outer REVERT, nested KEEP:
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            format = FileFormat.V5,
            configFiles =
                arrayOf(
                    flagsConfigFile(
                        "outer" to REVERT,
                        "nested" to KEEP,
                    )
                ),
            sourceFiles =
                arrayOf(
                    kotlin(
                        """
                            package test.pkg

                            import $ANDROID_FLAGGED_API

                            @FlaggedApi("test.pkg.outer")
                            class Box<T>() {
                                @get:FlaggedApi("test.pkg.nested")
                                val prop: T?
                                    get() = null

                                @JvmField
                                @FlaggedApi("test.pkg.nested")
                                val jvmFieldProp: T? = null

                                @get:FlaggedApi("test.pkg.nested")
                                val T.extProp: Int
                                    get() = 0

                                @get:FlaggedApi("test.pkg.nested")
                                val independentProp: String
                                    get() = ""
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public final class Box {
                        ctor public Box();
                      }
                    }
                """,
            expectedIssues =
                """
                    src/test/pkg/Box.kt:5: error: @FlaggedApi flag test.pkg.outer is reverted but contains flags in a conflicting state [InvalidFlagNesting]
                    src/test/pkg/Box.kt:7: error: @FlaggedApi flag test.pkg.nested is not-finalized but is contained by a flag in a conflicting state [InvalidFlagNesting]
                    src/test/pkg/Box.kt:12: error: @FlaggedApi flag test.pkg.nested is not-finalized but is contained by a flag in a conflicting state [InvalidFlagNesting]
                    src/test/pkg/Box.kt:15: error: @FlaggedApi flag test.pkg.nested is not-finalized but is contained by a flag in a conflicting state [InvalidFlagNesting]
                """,
            expectedApiSignature =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public final class Box {
                        ctor public Box();
                        method @InaccessibleFromKotlin @FlaggedApi("test.pkg.nested") public String getIndependentProp();
                        property @FlaggedApi("test.pkg.nested") public String independentProp;
                      }
                    }
                """,
        )

        // Case 2: Outer KEEP, nested FINALIZE:
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            format = FileFormat.V5,
            configFiles =
                arrayOf(
                    flagsConfigFile(
                        "outer" to KEEP,
                        "nested" to FINALIZE,
                    )
                ),
            sourceFiles =
                arrayOf(
                    kotlin(
                        """
                            package test.pkg

                            import $ANDROID_FLAGGED_API

                            @FlaggedApi("test.pkg.outer")
                            class Box<T>() {
                                @get:FlaggedApi("test.pkg.nested")
                                val prop: T?
                                    get() = null

                                @JvmField
                                @FlaggedApi("test.pkg.nested")
                                val jvmFieldProp: T? = null

                                @get:FlaggedApi("test.pkg.nested")
                                val T.extProp: Int
                                    get() = 0

                                @get:FlaggedApi("test.pkg.nested")
                                val independentProp: String
                                    get() = ""
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public final class Box {
                        ctor public Box();
                      }
                    }
                """,
            expectedIssues =
                """
                    src/test/pkg/Box.kt:5: error: @FlaggedApi flag test.pkg.outer is not-finalized but contains flags in a conflicting state [InvalidFlagNesting]
                    src/test/pkg/Box.kt:7: error: @FlaggedApi flag test.pkg.nested is finalized but is contained by a flag in a conflicting state [InvalidFlagNesting]
                    src/test/pkg/Box.kt:12: error: @FlaggedApi flag test.pkg.nested is finalized but is contained by a flag in a conflicting state [InvalidFlagNesting]
                    src/test/pkg/Box.kt:15: error: @FlaggedApi flag test.pkg.nested is finalized but is contained by a flag in a conflicting state [InvalidFlagNesting]
                """,
        )
    }

    /**
     * Verify that Kotlin `inner class` references (`Box<T>.Inner` produced by `KaTypeItemFactory`)
     * on previously released members do not falsely trigger `InvalidFlagNesting` and snapshot
     * cleanly to `Box.Inner` when `Box<T>` reverts.
     */
    @RequiresCapabilities(Capability.KOTLIN)
    @Test
    fun `Test Kotlin previously released inner class references when outer adds type parameter`() {
        // Case 1: Outer KEEP, api35 FINALIZE: `self()` must not report false InvalidFlagNesting.
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            format = FileFormat.V5,
            extraArguments = arrayOf("--hide", "ChangedType"),
            configFiles =
                arrayOf(
                    flagsConfigFile(
                        "outer" to KEEP,
                        "api35" to FINALIZE,
                    )
                ),
            sourceFiles =
                arrayOf(
                    kotlin(
                        """
                            package test.pkg

                            import $ANDROID_FLAGGED_API

                            @FlaggedApi("test.pkg.outer")
                            class Box<T>() {
                                @FlaggedApi("test.pkg.api35")
                                inner class Inner() {
                                    fun self(): Inner = this
                                }
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public final class Box {
                        ctor public Box();
                      }
                      public final class Box.Inner {
                        ctor public Box.Inner();
                        method public test.pkg.Box.Inner self();
                      }
                    }
                """,
            expectedIssues = "",
        )

        // Case 2: Outer REVERT, nested KEEP: `self()` snapshots `Box<T>.Inner` -> `Box.Inner`.
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            format = FileFormat.V5,
            configFiles =
                arrayOf(
                    flagsConfigFile(
                        "outer" to REVERT,
                        "nested" to KEEP,
                    )
                ),
            sourceFiles =
                arrayOf(
                    kotlin(
                        """
                            package test.pkg

                            import $ANDROID_FLAGGED_API

                            @FlaggedApi("test.pkg.outer")
                            class Box<T>() {
                                @FlaggedApi("test.pkg.nested")
                                inner class Inner() {
                                    fun self(): Inner = this
                                }
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public final class Box {
                        ctor public Box();
                      }
                      public final class Box.Inner {
                        ctor public Box.Inner();
                        method public test.pkg.Box.Inner self();
                      }
                    }
                """,
            expectedApiSignature =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public final class Box {
                        ctor public Box();
                      }
                      @FlaggedApi("test.pkg.nested") public final class Box.Inner {
                        ctor public Box.Inner();
                        method public test.pkg.Box.Inner self();
                      }
                    }
                """,
        )
    }

    /**
     * Verify that when two sibling previously released nested classes inherit the same enclosing
     * `@FlaggedApi` annotation and each introduces a newly added type parameter referenced by a
     * conflicting finalized member, `InvalidFlagNesting` is reported only once on the shared outer
     * `@FlaggedApi` annotation and once on each conflicting member.
     */
    @Test
    fun `Test sibling nested classes inheriting outer FlaggedApi report outer conflict once`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            checkCompilation = true,
            configFiles =
                arrayOf(
                    flagsConfigFile(
                        "outer" to KEEP,
                        "nested" to FINALIZE,
                    )
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import $ANDROID_FLAGGED_API;

                            @FlaggedApi("test.pkg.outer")
                            public class Outer {
                                public Outer() {}

                                public static class Nested1<T> {
                                    public Nested1() {}

                                    @FlaggedApi("test.pkg.nested")
                                    public void accept1(T value) {}
                                }

                                public static class Nested2<U> {
                                    public Nested2() {}

                                    @FlaggedApi("test.pkg.nested")
                                    public void accept2(U value) {}
                                }
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Outer {
                        ctor public Outer();
                      }
                      public static class Outer.Nested1 {
                        ctor public Outer.Nested1();
                      }
                      public static class Outer.Nested2 {
                        ctor public Outer.Nested2();
                      }
                    }
                """,
            expectedIssues =
                """
                    src/test/pkg/Outer.java:5: error: @FlaggedApi flag test.pkg.outer is not-finalized but contains flags in a conflicting state [InvalidFlagNesting]
                    src/test/pkg/Outer.java:12: error: @FlaggedApi flag test.pkg.nested is finalized but is contained by a flag in a conflicting state [InvalidFlagNesting]
                    src/test/pkg/Outer.java:19: error: @FlaggedApi flag test.pkg.nested is finalized but is contained by a flag in a conflicting state [InvalidFlagNesting]
                """,
        )
    }

    /**
     * Verify that aligning implicit `outerClassType` arguments on reverted outer classes:
     * 1. Aligns `Box<T, U>.Inner` -> `Box<T>.Inner` when reverting an added second type parameter
     *    on an already-generic outer class.
     * 2. Aligns `Box<T>.Inner` -> `Box<X>.Inner` inside `Box.Inner` when reverting a type parameter
     *    rename, without corrupting explicit `Box<T>.Inner` references in unrelated classes
     *    (`Alpha<T>` before `Box`, `Zeta<T>` after `Box`) or in `static <T>` methods inside `Box`.
     */
    @Test
    fun `Test reverting outer class type parameter preserves explicit type arguments on unrelated and static references`() {
        // Case 1: Box<T, U> reverts to Box<T> with previously released non-static Box.Inner.
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            checkCompilation = true,
            configFiles =
                arrayOf(
                    flagsConfigFile(
                        "outer" to REVERT,
                        "nested" to KEEP,
                    )
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import $ANDROID_FLAGGED_API;

                            @FlaggedApi("test.pkg.outer")
                            public class Box<T, U> {
                                public Box() {}

                                @FlaggedApi("test.pkg.nested")
                                public class Inner {
                                    public Inner() {}
                                    public Box<T, U>.Inner self() { return this; }
                                }
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Box<T> {
                        ctor public Box();
                      }
                      public class Box.Inner {
                        ctor public Box.Inner();
                        method public test.pkg.Box<T>.Inner! self();
                      }
                    }
                """,
            expectedApiSignature =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Box<T> {
                        ctor public Box();
                      }
                      @FlaggedApi("test.pkg.nested") public class Box.Inner {
                        ctor public Box.Inner();
                        method public test.pkg.Box<T>.Inner! self();
                      }
                    }
                """,
        )

        // Case 2: Box<T> reverts rename back to Box<X>; unrelated Alpha<T> (before Box), Zeta<T>
        // (after Box), and Box's own static <T> method must preserve their own `T` in
        // `Box<T>.Inner`, while Box.Inner's implicit `self()` aligns `Box<T>.Inner` ->
        // `Box<X>.Inner`.
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            checkCompilation = true,
            configFiles =
                arrayOf(
                    flagsConfigFile(
                        "outer" to REVERT,
                        "nested" to KEEP,
                    )
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            public class Alpha<T> {
                                public Alpha() {}
                                public void take(Box<T>.Inner x) {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import $ANDROID_FLAGGED_API;

                            @FlaggedApi("test.pkg.outer")
                            public class Box<T> {
                                public Box() {}

                                @FlaggedApi("test.pkg.nested")
                                public static <T> void takeStatic(Box<T>.Inner x) {}

                                @FlaggedApi("test.pkg.nested")
                                public class Inner {
                                    public Inner() {}
                                    public Box<T>.Inner self() { return this; }
                                }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public class Zeta<T> {
                                public Zeta() {}
                                public void take(Box<T>.Inner x) {}
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Alpha<T> {
                        ctor public Alpha();
                        method public void take(test.pkg.Box<T>.Inner!);
                      }
                      public class Box<X> {
                        ctor public Box();
                      }
                      public class Box.Inner {
                        ctor public Box.Inner();
                        method public test.pkg.Box<X>.Inner! self();
                      }
                      public class Zeta<T> {
                        ctor public Zeta();
                        method public void take(test.pkg.Box<T>.Inner!);
                      }
                    }
                """,
            expectedApiSignature =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Alpha<T> {
                        ctor public Alpha();
                        method public void take(test.pkg.Box<T>.Inner!);
                      }
                      public class Box<X> {
                        ctor public Box();
                        method @FlaggedApi("test.pkg.nested") public static <T> void takeStatic(test.pkg.Box<T>.Inner!);
                      }
                      @FlaggedApi("test.pkg.nested") public class Box.Inner {
                        ctor public Box.Inner();
                        method public test.pkg.Box<X>.Inner! self();
                      }
                      public class Zeta<T> {
                        ctor public Zeta();
                        method public void take(test.pkg.Box<T>.Inner!);
                      }
                    }
                """,
        )
    }

    /**
     * Verify that explicit parameterized references to an enclosing class whose type-parameter
     * arity changed (such as `Box<String>`, `static class Sub extends Box<String>`,
     * `Box<String>.Inner`, `<U> void take(Box<U>.Inner)`, and `GenericBox<String, Integer>`) are
     * bounded by the enclosing class's flag, while raw `Box` and pure type-parameter renames
     * (`RenamedBox<X>` -> `RenamedBox<T>`) are not.
     */
    @Test
    fun `Test explicit parameterized references to enclosing class adding type parameters`() {
        // Case 1: Outer REVERT, nested KEEP: explicit parameterized references must report
        // InvalidFlagNesting and hide cleanly so stubs compile, while raw Box and pure-rename
        // RenamedBox<String> stay kept.
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            checkCompilation = true,
            configFiles =
                arrayOf(
                    flagsConfigFile(
                        "outer" to REVERT,
                        "nested" to KEEP,
                    )
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import $ANDROID_FLAGGED_API;

                            @FlaggedApi("test.pkg.outer")
                            public class Box<T> {
                                public Box() {}

                                public class Inner {
                                    public Inner() {}
                                }

                                @FlaggedApi("test.pkg.nested")
                                public Box<String> makeStringBox() { return null; }

                                @FlaggedApi("test.pkg.nested")
                                public Box makeRawBox() { return null; }

                                @FlaggedApi("test.pkg.nested")
                                public void takeConcrete(Box<String>.Inner x) {}

                                @FlaggedApi("test.pkg.nested")
                                public <U> void takeMethodVar(Box<U>.Inner x) {}

                                @FlaggedApi("test.pkg.nested")
                                public static <T> void takeStatic(Box<T>.Inner x) {}

                                @FlaggedApi("test.pkg.nested")
                                public static class Sub extends Box<String> {
                                    public Sub() {}
                                }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import $ANDROID_FLAGGED_API;

                            @FlaggedApi("test.pkg.outer")
                            public class GenericBox<T, U> {
                                public GenericBox() {}

                                @FlaggedApi("test.pkg.nested")
                                public GenericBox<String, Integer> make() { return null; }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import $ANDROID_FLAGGED_API;

                            @FlaggedApi("test.pkg.outer")
                            public class RenamedBox<T> {
                                public RenamedBox() {}

                                @FlaggedApi("test.pkg.nested")
                                public RenamedBox<String> make() { return null; }
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Box {
                        ctor public Box();
                      }
                      public class Box.Inner {
                        ctor public Box.Inner();
                      }
                      public class GenericBox<T> {
                        ctor public GenericBox();
                      }
                      public class RenamedBox<X> {
                        ctor public RenamedBox();
                      }
                    }
                """,
            expectedIssues =
                """
                    src/test/pkg/Box.java:5: error: @FlaggedApi flag test.pkg.outer is reverted but contains flags in a conflicting state [InvalidFlagNesting]
                    src/test/pkg/Box.java:13: error: @FlaggedApi flag test.pkg.nested is not-finalized but is contained by a flag in a conflicting state [InvalidFlagNesting]
                    src/test/pkg/Box.java:19: error: @FlaggedApi flag test.pkg.nested is not-finalized but is contained by a flag in a conflicting state [InvalidFlagNesting]
                    src/test/pkg/Box.java:22: error: @FlaggedApi flag test.pkg.nested is not-finalized but is contained by a flag in a conflicting state [InvalidFlagNesting]
                    src/test/pkg/Box.java:25: error: @FlaggedApi flag test.pkg.nested is not-finalized but is contained by a flag in a conflicting state [InvalidFlagNesting]
                    src/test/pkg/Box.java:28: error: @FlaggedApi flag test.pkg.nested is not-finalized but is contained by a flag in a conflicting state [InvalidFlagNesting]
                    src/test/pkg/GenericBox.java:5: error: @FlaggedApi flag test.pkg.outer is reverted but contains flags in a conflicting state [InvalidFlagNesting]
                    src/test/pkg/GenericBox.java:9: error: @FlaggedApi flag test.pkg.nested is not-finalized but is contained by a flag in a conflicting state [InvalidFlagNesting]
                """,
            expectedApiSignature =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Box {
                        ctor public Box();
                        method @FlaggedApi("test.pkg.nested") public test.pkg.Box! makeRawBox();
                      }
                      public class Box.Inner {
                        ctor public Box.Inner();
                      }
                      public class GenericBox<T> {
                        ctor public GenericBox();
                      }
                      public class RenamedBox<X> {
                        ctor public RenamedBox();
                        method @FlaggedApi("test.pkg.nested") public test.pkg.RenamedBox<java.lang.String!>! make();
                      }
                    }
                """,
        )

        // Case 2: Outer KEEP, nested FINALIZE: explicit parameterized references to arity-changed
        // enclosing classes must report InvalidFlagNesting, while raw Box and pure-rename
        // RenamedBox<String> stay clean.
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            checkCompilation = true,
            configFiles =
                arrayOf(
                    flagsConfigFile(
                        "outer" to KEEP,
                        "nested" to FINALIZE,
                    )
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import $ANDROID_FLAGGED_API;

                            @FlaggedApi("test.pkg.outer")
                            public class Box<T> {
                                public Box() {}

                                public class Inner {
                                    public Inner() {}
                                }

                                @FlaggedApi("test.pkg.nested")
                                public Box<String> makeStringBox() { return null; }

                                @FlaggedApi("test.pkg.nested")
                                public Box makeRawBox() { return null; }

                                @FlaggedApi("test.pkg.nested")
                                public void takeConcrete(Box<String>.Inner x) {}

                                @FlaggedApi("test.pkg.nested")
                                public <U> void takeMethodVar(Box<U>.Inner x) {}

                                @FlaggedApi("test.pkg.nested")
                                public static <T> void takeStatic(Box<T>.Inner x) {}

                                @FlaggedApi("test.pkg.nested")
                                public static class Sub extends Box<String> {
                                    public Sub() {}
                                }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import $ANDROID_FLAGGED_API;

                            @FlaggedApi("test.pkg.outer")
                            public class GenericBox<T, U> {
                                public GenericBox() {}

                                @FlaggedApi("test.pkg.nested")
                                public GenericBox<String, Integer> make() { return null; }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import $ANDROID_FLAGGED_API;

                            @FlaggedApi("test.pkg.outer")
                            public class RenamedBox<T> {
                                public RenamedBox() {}

                                @FlaggedApi("test.pkg.nested")
                                public RenamedBox<String> make() { return null; }
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Box {
                        ctor public Box();
                      }
                      public class Box.Inner {
                        ctor public Box.Inner();
                      }
                      public class GenericBox<T> {
                        ctor public GenericBox();
                      }
                      public class RenamedBox<X> {
                        ctor public RenamedBox();
                      }
                    }
                """,
            extraArguments =
                arrayOf(
                    "--hide",
                    CompatibilityIssues.CHANGED_TYPE.name,
                ),
            expectedIssues =
                """
                    src/test/pkg/Box.java:5: error: @FlaggedApi flag test.pkg.outer is not-finalized but contains flags in a conflicting state [InvalidFlagNesting]
                    src/test/pkg/Box.java:13: error: @FlaggedApi flag test.pkg.nested is finalized but is contained by a flag in a conflicting state [InvalidFlagNesting]
                    src/test/pkg/Box.java:19: error: @FlaggedApi flag test.pkg.nested is finalized but is contained by a flag in a conflicting state [InvalidFlagNesting]
                    src/test/pkg/Box.java:22: error: @FlaggedApi flag test.pkg.nested is finalized but is contained by a flag in a conflicting state [InvalidFlagNesting]
                    src/test/pkg/Box.java:25: error: @FlaggedApi flag test.pkg.nested is finalized but is contained by a flag in a conflicting state [InvalidFlagNesting]
                    src/test/pkg/Box.java:28: error: @FlaggedApi flag test.pkg.nested is finalized but is contained by a flag in a conflicting state [InvalidFlagNesting]
                    src/test/pkg/GenericBox.java:5: error: @FlaggedApi flag test.pkg.outer is not-finalized but contains flags in a conflicting state [InvalidFlagNesting]
                    src/test/pkg/GenericBox.java:9: error: @FlaggedApi flag test.pkg.nested is finalized but is contained by a flag in a conflicting state [InvalidFlagNesting]
                """,
        )
    }

    /**
     * Verify that a previously released `@RemovedFromApi @FlaggedApi(KEEP)` nested class forced to
     * revert by an enclosing reverting type parameter still records its own newly added type
     * parameters (`Sub<U>`) even though `effectiveAnnotation == null`, so enclosed members
     * referencing `U` revert cleanly instead of crashing `CodebaseSnapshotTaker`.
     */
    @Test
    fun `Test reverting previously released for-removal nested class records newly added type parameters`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            checkCompilation = true,
            configFiles =
                arrayOf(
                    flagsConfigFile(
                        "outer" to REVERT,
                        "rem_keep" to KEEP,
                        "nested" to KEEP,
                    )
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            public class Base<X> {
                                public Base() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import $ANDROID_FLAGGED_API;
                            import android.annotation.RemovedFromApi;

                            @FlaggedApi("test.pkg.outer")
                            public class Outer<T> {
                                public Outer() {}

                                @RemovedFromApi
                                @FlaggedApi("test.pkg.rem_keep")
                                public class Sub<U> extends Base<T> {
                                    public Sub() {}

                                    @FlaggedApi("test.pkg.nested")
                                    public void takeU(U value) {}
                                }
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Base<X> {
                        ctor public Base();
                      }
                      public class Outer {
                        ctor public Outer();
                      }
                      public class Outer.Sub {
                        ctor public Outer.Sub();
                      }
                    }
                """,
            expectedIssues =
                """
                    src/test/pkg/Outer.java:15: error: @FlaggedApi flag test.pkg.nested is not-finalized but is contained by a flag in a conflicting state [InvalidFlagNesting]
                """,
            expectedApiSignature =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Base<X> {
                        ctor public Base();
                      }
                      public class Outer {
                        ctor public Outer();
                      }
                      public class Outer.Sub {
                        ctor public Outer.Sub();
                      }
                    }
                """,
        )
    }

    /**
     * Verify that a nested Java `record` whose record component references an enclosing class's
     * newly added `@FlaggedApi` type parameter (`Box` -> `Box<T>`) is bounded by the outer flag on
     * both `(REVERT, KEEP)` (reverting the record and reporting `InvalidFlagNesting`) and `(KEEP,
     * FINALIZE)` (reporting `InvalidFlagNesting`).
     */
    @Test
    fun `Test nested record referencing newly added outer type parameter`() {
        // Case 1: Outer REVERT, nested KEEP.
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            checkCompilation = true,
            javaLanguageLevel = "17",
            configFiles =
                arrayOf(
                    flagsConfigFile(
                        "outer" to REVERT,
                        "nested" to KEEP,
                    )
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import $ANDROID_FLAGGED_API;

                            @FlaggedApi("test.pkg.outer")
                            public class Box<T> {
                                public Box() {}

                                @FlaggedApi("test.pkg.nested")
                                public record Holder(Box<String> box) {}
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Box {
                        ctor public Box();
                      }
                    }
                """,
            expectedIssues =
                """
                    src/test/pkg/Box.java:5: error: @FlaggedApi flag test.pkg.outer is reverted but contains flags in a conflicting state [InvalidFlagNesting]
                    src/test/pkg/Box.java:9: error: @FlaggedApi flag test.pkg.nested is not-finalized but is contained by a flag in a conflicting state [InvalidFlagNesting]
                """,
            expectedApiSignature =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Box {
                        ctor public Box();
                      }
                    }
                """,
        )

        // Case 2: Outer KEEP, nested FINALIZE.
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            checkCompilation = true,
            javaLanguageLevel = "17",
            configFiles =
                arrayOf(
                    flagsConfigFile(
                        "outer" to KEEP,
                        "nested" to FINALIZE,
                    )
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import $ANDROID_FLAGGED_API;

                            @FlaggedApi("test.pkg.outer")
                            public class Box<T> {
                                public Box() {}

                                @FlaggedApi("test.pkg.nested")
                                public record Holder(Box<String> box) {}
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Box {
                        ctor public Box();
                      }
                    }
                """,
            expectedIssues =
                """
                    src/test/pkg/Box.java:5: error: @FlaggedApi flag test.pkg.outer is not-finalized but contains flags in a conflicting state [InvalidFlagNesting]
                    src/test/pkg/Box.java:9: error: @FlaggedApi flag test.pkg.nested is finalized but is contained by a flag in a conflicting state [InvalidFlagNesting]
                """,
        )
    }

    /**
     * Verify that when a previously released member reverts to its `previouslyReleasedCodebase`
     * declaration inside a **kept** outer class whose type parameters changed (`Box<T>` -> `Box<T,
     * U>`, `Box<X>` -> `Box<T>`, or `Box` -> `Box<T>`), `SnapshotTypeItemFactory` aligns implicit
     * outer type arguments on non-static inner classes (`Box<...>.Inner`) with the snapshotted
     * outer class while leaving raw standalone or static nested class references untouched.
     */
    @Test
    fun `Test reverted member inside kept outer class aligns implicit outer type arguments`() {
        // Case 1: Box<T> -> kept Box<T, U> with reverted Inner.self() and restored
        // Inner.restored().
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            checkCompilation = true,
            extraArguments = arrayOf("--hide", CompatibilityIssues.CHANGED_TYPE.name),
            configFiles =
                arrayOf(
                    flagsConfigFile(
                        "outer" to KEEP,
                        "reverted" to REVERT,
                    )
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import $ANDROID_FLAGGED_API;

                            @FlaggedApi("test.pkg.reverted")
                            public interface Extra {}
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import $ANDROID_FLAGGED_API;

                            @FlaggedApi("test.pkg.outer")
                            public class Box<T, U> {
                                public Box() {}

                                @FlaggedApi("test.pkg.reverted")
                                public class Inner implements Extra {
                                    public Inner() {}

                                    /** @deprecated */
                                    @Deprecated
                                    @FlaggedApi("test.pkg.reverted")
                                    public Inner self() { return this; }
                                }
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Box<T> {
                        ctor public Box();
                      }
                      public class Box.Inner {
                        ctor public Box.Inner();
                        method public test.pkg.Box<T>.Inner! restored();
                        method public test.pkg.Box<T>.Inner! self();
                      }
                    }
                """,
            expectedApiSignature =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      @FlaggedApi("test.pkg.outer") public class Box<T, U> {
                        ctor public Box();
                      }
                      @FlaggedApi("test.pkg.outer") public class Box.Inner {
                        ctor public Box.Inner();
                        method public test.pkg.Box<T,U>.Inner! restored();
                        method public test.pkg.Box<T,U>.Inner! self();
                      }
                    }
                """,
        )

        // Case 2: Box<X> -> kept Box<T> with reverted Inner.self().
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            checkCompilation = true,
            extraArguments = arrayOf("--hide", CompatibilityIssues.CHANGED_TYPE.name),
            configFiles =
                arrayOf(
                    flagsConfigFile(
                        "outer" to KEEP,
                        "reverted" to REVERT,
                    )
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import $ANDROID_FLAGGED_API;

                            @FlaggedApi("test.pkg.outer")
                            public class Box<T> {
                                public Box() {}

                                public class Inner {
                                    public Inner() {}

                                    /** @deprecated */
                                    @Deprecated
                                    @FlaggedApi("test.pkg.reverted")
                                    public Inner self() { return this; }
                                }
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Box<X> {
                        ctor public Box();
                      }
                      public class Box.Inner {
                        ctor public Box.Inner();
                        method public test.pkg.Box<X>.Inner! self();
                      }
                    }
                """,
            expectedApiSignature =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      @FlaggedApi("test.pkg.outer") public class Box<T> {
                        ctor public Box();
                      }
                      @FlaggedApi("test.pkg.outer") public class Box.Inner {
                        ctor public Box.Inner();
                        method public test.pkg.Box<T>.Inner! self();
                      }
                    }
                """,
        )

        // Case 3: Box -> kept Box<T> with reverted Inner.self() and static StaticNested.self().
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            checkCompilation = true,
            extraArguments = arrayOf("--hide", CompatibilityIssues.CHANGED_TYPE.name),
            configFiles =
                arrayOf(
                    flagsConfigFile(
                        "outer" to KEEP,
                        "reverted" to REVERT,
                    )
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import $ANDROID_FLAGGED_API;

                            @FlaggedApi("test.pkg.outer")
                            public class Box<T> {
                                public Box() {}

                                public class Inner {
                                    public Inner() {}

                                    /** @deprecated */
                                    @Deprecated
                                    @FlaggedApi("test.pkg.reverted")
                                    public Inner self() { return this; }
                                }

                                public static class StaticNested {
                                    public StaticNested() {}

                                    /** @deprecated */
                                    @Deprecated
                                    @FlaggedApi("test.pkg.reverted")
                                    public StaticNested self() { return this; }
                                }
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Box {
                        ctor public Box();
                      }
                      public class Box.Inner {
                        ctor public Box.Inner();
                        method public test.pkg.Box.Inner! self();
                      }
                      public static class Box.StaticNested {
                        ctor public Box.StaticNested();
                        method public test.pkg.Box.StaticNested! self();
                      }
                    }
                """,
            expectedApiSignature =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      @FlaggedApi("test.pkg.outer") public class Box<T> {
                        ctor public Box();
                      }
                      @FlaggedApi("test.pkg.outer") public class Box.Inner {
                        ctor public Box.Inner();
                        method public test.pkg.Box<T>.Inner! self();
                      }
                      @FlaggedApi("test.pkg.outer") public static class Box.StaticNested {
                        ctor public Box.StaticNested();
                        method public test.pkg.Box.StaticNested! self();
                      }
                    }
                """,
        )
    }

    /**
     * Verify that decreasing a previously released class's type-parameter arity (`Box<T, U>` ->
     * `@FlaggedApi("outer") Box<T>`) bounds enclosed members explicitly parameterizing `Box` (e.g.
     * `Box<String> make()`) on both `(REVERT, KEEP)` and `(KEEP, FINALIZE)`.
     */
    @Test
    fun `Test type parameter arity decrease bounds explicit parameterized references`() {
        // Case 1: Outer REVERT, nested KEEP.
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            checkCompilation = true,
            configFiles =
                arrayOf(
                    flagsConfigFile(
                        "outer" to REVERT,
                        "nested" to KEEP,
                    )
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import $ANDROID_FLAGGED_API;

                            @FlaggedApi("test.pkg.outer")
                            public class Box<T> {
                                public Box() {}

                                @FlaggedApi("test.pkg.nested")
                                public Box<String> make() { return null; }
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Box<T, U> {
                        ctor public Box();
                      }
                    }
                """,
            expectedIssues =
                """
                    src/test/pkg/Box.java:5: error: @FlaggedApi flag test.pkg.outer is reverted but contains flags in a conflicting state [InvalidFlagNesting]
                    src/test/pkg/Box.java:9: error: @FlaggedApi flag test.pkg.nested is not-finalized but is contained by a flag in a conflicting state [InvalidFlagNesting]
                """,
            expectedApiSignature =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Box<T, U> {
                        ctor public Box();
                      }
                    }
                """,
        )

        // Case 2: Outer KEEP, nested FINALIZE.
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            checkCompilation = true,
            extraArguments = arrayOf("--hide", CompatibilityIssues.CHANGED_TYPE.name),
            configFiles =
                arrayOf(
                    flagsConfigFile(
                        "outer" to KEEP,
                        "nested" to FINALIZE,
                    )
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import $ANDROID_FLAGGED_API;

                            @FlaggedApi("test.pkg.outer")
                            public class Box<T> {
                                public Box() {}

                                @FlaggedApi("test.pkg.nested")
                                public Box<String> make() { return null; }
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Box<T, U> {
                        ctor public Box();
                      }
                    }
                """,
            expectedIssues =
                """
                    src/test/pkg/Box.java:5: error: @FlaggedApi flag test.pkg.outer is not-finalized but contains flags in a conflicting state [InvalidFlagNesting]
                    src/test/pkg/Box.java:9: error: @FlaggedApi flag test.pkg.nested is finalized but is contained by a flag in a conflicting state [InvalidFlagNesting]
                """,
        )
    }

    /**
     * Verify that a `@FlaggedApi` member inside a newly added unannotated `static` nested class
     * hidden by a reverting outer class (`Box` -> `@FlaggedApi("outer") Box<T>`) still reports
     * `InvalidFlagNesting` when the member explicitly references `Box<String>`.
     */
    @Test
    fun `Test member inside unannotated hidden static nested class referencing reverted outer type parameter`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            checkCompilation = true,
            configFiles =
                arrayOf(
                    flagsConfigFile(
                        "outer" to REVERT,
                        "nested" to KEEP,
                    )
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import $ANDROID_FLAGGED_API;

                            @FlaggedApi("test.pkg.outer")
                            public class Box<T> {
                                public Box() {}

                                public static class StaticHolder {
                                    public StaticHolder() {}

                                    @FlaggedApi("test.pkg.nested")
                                    public Box<String> make() { return null; }
                                }
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Box {
                        ctor public Box();
                      }
                    }
                """,
            expectedIssues =
                """
                    src/test/pkg/Box.java:5: error: @FlaggedApi flag test.pkg.outer is reverted but contains flags in a conflicting state [InvalidFlagNesting]
                    src/test/pkg/Box.java:12: error: @FlaggedApi flag test.pkg.nested is not-finalized but is contained by a flag in a conflicting state [InvalidFlagNesting]
                """,
            expectedApiSignature =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Box {
                        ctor public Box();
                      }
                    }
                """,
        )
    }
}
