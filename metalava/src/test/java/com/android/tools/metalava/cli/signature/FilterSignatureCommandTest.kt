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

package com.android.tools.metalava.cli.signature

import com.android.tools.metalava.ARG_CONFIG_FILE
import com.android.tools.metalava.CONFIG_FILE_OPTIONS_HELP
import com.android.tools.metalava.cli.common.BaseCommandTest
import com.android.tools.metalava.cli.common.ISSUE_REPORTING_OPTIONS_HELP
import com.android.tools.metalava.model.text.assertSignatureContents
import com.android.tools.metalava.testing.signature
import com.android.tools.metalava.testing.xml
import java.io.File
import org.junit.Test

/** Name of the `--output-file` option. */
private const val ARG_OUTPUT_FILE = "--output-file"

/** Expected help text for the `filter-signature` sub-command. */
private val filterSignatureHelp =
    """
Usage: metalava filter-signature [options]

  Filter signature files using configured API flags.

  Reads signature files defining an API surface (and optionally its removed API) and writes filtered signature files
  after applying any `<api-flags>` from `--config-file`, reverting flagged changes against `--previously-released-api`
  and `--previously-released-removed-api` if provided.

Options:
  --api-files <files>                        One or more signature files (separated by `${File.pathSeparator}`) defining the current API
                                             from narrowest to widest API surface. The last file is the target signature
                                             file to filter; any preceding files are base surface signature files that
                                             it extends. (required)
  --removed-api-files <files>                One or more signature files (separated by `${File.pathSeparator}`) defining the current removed
                                             API from narrowest to widest API surface, corresponding to the surfaces in
                                             `--api-files`.
  --previously-released-api <files>          One or more signature files (separated by `${File.pathSeparator}`) defining the previously
                                             released API from narrowest to widest API surface, used when reverting
                                             flagged changes to previously released APIs.
  --previously-released-removed-api <files>  One or more signature files (separated by `${File.pathSeparator}`) defining the previously
                                             released removed API from narrowest to widest API surface, used when
                                             reverting flagged changes to previously released removed APIs.
  --output-file <file>                       The output file into which the filtered signature file will be written. If
                                             neither `--format` nor `--use-same-format-as` is specified, preserves the
                                             format of the last file in `--api-files` (or `2.0` if empty). (required)
  --output-removed-file <file>               The output file into which the filtered removed signature file will be
                                             written. If neither `--format` nor `--use-same-format-as` is specified,
                                             preserves the format of the last file in `--removed-api-files` (falling
                                             back to the format used for `--output-file` if empty or omitted).
  -h, -?, --help                             Show this message and exit

$CONFIG_FILE_OPTIONS_HELP

$ISSUE_REPORTING_OPTIONS_HELP

${signatureFormatOptionsHelp(defaultFileFormat = null)}
    """
        .trimIndent()

/** Tests for [FilterSignatureCommand]. */
class FilterSignatureCommandTest :
    BaseCommandTest<FilterSignatureCommand>({ FilterSignatureCommand() }) {

    @Test
    fun `Test help`() {
        commandTest {
            args += listOf("filter-signature", "--help")

            expectedStdout = filterSignatureHelp
        }
    }

    @Test
    fun `Test standalone signature file filtering with kept, finalized, and reverted flags`() {
        commandTest {
            args += "filter-signature"

            args +=
                ARG_CONFIG_FILE to
                    xml(
                        "config.xml",
                        """
                            <config xmlns="http://www.google.com/tools/metalava/config">
                              <api-flags>
                                <api-flag package="test.pkg" name="kept_flag" mutability="mutable" status="enabled"/>
                                <api-flag package="test.pkg" name="finalized_flag" mutability="immutable" status="enabled"/>
                                <api-flag package="test.pkg" name="disabled_flag" mutability="immutable" status="disabled"/>
                              </api-flags>
                            </config>
                        """,
                    )

            val output = outputFile("filtered.txt")
            args += ARG_OUTPUT_FILE to output

            args +=
                ARG_API_FILES to
                    signature(
                        "api.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                              public class Foo {
                                ctor public Foo();
                                ctor @FlaggedApi("test.pkg.disabled_flag") public Foo(int);
                                method @FlaggedApi("test.pkg.kept_flag") public void keptMethod();
                                method @FlaggedApi("test.pkg.finalized_flag") public void finalizedMethod();
                                method @FlaggedApi("test.pkg.disabled_flag") public void disabledMethod();
                                method @FlaggedApi("test.pkg.unlisted_flag") public void unlistedMethod();
                                field @FlaggedApi("test.pkg.kept_flag") public static final int KEPT_FIELD = 1; // 0x1
                                field @FlaggedApi("test.pkg.finalized_flag") public static final int FINALIZED_FIELD = 2; // 0x2
                                field @FlaggedApi("test.pkg.disabled_flag") public static final int DISABLED_FIELD = 3; // 0x3
                              }
                              @FlaggedApi("test.pkg.kept_flag") public class KeptClass {
                                ctor public KeptClass();
                                method public void keptClassMethod();
                                method @FlaggedApi("test.pkg.disabled_flag") public void disabledMemberInKeptClass();
                              }
                              @FlaggedApi("test.pkg.finalized_flag") public class FinalizedClass {
                                ctor public FinalizedClass();
                                method public void finalizedClassMethod();
                              }
                              @FlaggedApi("test.pkg.disabled_flag") public class DisabledClass {
                                ctor public DisabledClass();
                                method public void disabledClassMethod();
                              }
                              public class DisabledClass.NestedInDisabledClass {
                                ctor public DisabledClass.NestedInDisabledClass();
                              }
                            }
                        """,
                    )

            verify {
                output.assertSignatureContents(
                    """
                        // Signature format: 2.0
                        package test.pkg {
                          public class FinalizedClass {
                            ctor public FinalizedClass();
                            method public void finalizedClassMethod();
                          }
                          public class Foo {
                            ctor public Foo();
                            method public void finalizedMethod();
                            method @FlaggedApi("test.pkg.kept_flag") public void keptMethod();
                            field public static final int FINALIZED_FIELD = 2; // 0x2
                            field @FlaggedApi("test.pkg.kept_flag") public static final int KEPT_FIELD = 1; // 0x1
                          }
                          @FlaggedApi("test.pkg.kept_flag") public class KeptClass {
                            ctor public KeptClass();
                            method public void keptClassMethod();
                          }
                        }
                    """
                )
            }
        }
    }

    @Test
    fun `Test superclass and interface promotion when flagged supertypes are dropped`() {
        commandTest {
            args += "filter-signature"

            args +=
                ARG_CONFIG_FILE to
                    xml(
                        "config.xml",
                        """
                            <config xmlns="http://www.google.com/tools/metalava/config">
                              <api-flags/>
                            </config>
                        """,
                    )

            val output = outputFile("filtered.txt")
            args += ARG_OUTPUT_FILE to output

            args +=
                ARG_API_FILES to
                    signature(
                        "api.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                              public class BaseClass {
                                ctor public BaseClass();
                              }
                              public interface BaseInterface {
                              }
                              @FlaggedApi("test.pkg.disabled_flag") public class FlaggedSuperClass extends test.pkg.BaseClass {
                                ctor public FlaggedSuperClass();
                              }
                              @FlaggedApi("test.pkg.disabled_flag") public interface FlaggedInterface extends test.pkg.BaseInterface {
                              }
                              public class SubClass extends test.pkg.FlaggedSuperClass implements test.pkg.FlaggedInterface {
                                ctor public SubClass();
                              }
                            }
                        """,
                    )

            verify {
                output.assertSignatureContents(
                    """
                        // Signature format: 2.0
                        package test.pkg {
                          public class BaseClass {
                            ctor public BaseClass();
                          }
                          public interface BaseInterface {
                          }
                          public class SubClass extends test.pkg.BaseClass implements test.pkg.BaseInterface {
                            ctor public SubClass();
                          }
                        }
                    """
                )
            }
        }
    }

    @Test
    fun `Test dropped annotation class removed from annotated items`() {
        commandTest {
            args += "filter-signature"

            args +=
                ARG_CONFIG_FILE to
                    xml(
                        "config.xml",
                        """
                            <config xmlns="http://www.google.com/tools/metalava/config">
                              <api-flags>
                                <api-flag package="test.pkg" name="kept_flag" mutability="mutable" status="enabled"/>
                              </api-flags>
                            </config>
                        """,
                    )

            val output = outputFile("filtered.txt")
            args += ARG_OUTPUT_FILE to output

            args +=
                ARG_API_FILES to
                    signature(
                        "api.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                              @FlaggedApi("test.pkg.disabled_flag") @java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.CLASS) public @interface DroppedAnnotation {
                              }
                              @FlaggedApi("test.pkg.kept_flag") @java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.CLASS) public @interface KeptAnnotation {
                              }
                              @test.pkg.DroppedAnnotation @test.pkg.KeptAnnotation public class Foo {
                                ctor public Foo();
                                method @NonNull @test.pkg.DroppedAnnotation @test.pkg.KeptAnnotation public String bar(@Nullable @test.pkg.DroppedAnnotation String);
                              }
                            }
                        """,
                    )

            verify {
                output.assertSignatureContents(
                    """
                        // Signature format: 2.0
                        package test.pkg {
                          @test.pkg.KeptAnnotation public class Foo {
                            ctor public Foo();
                            method @NonNull @test.pkg.KeptAnnotation public String bar(@Nullable String);
                          }
                          @FlaggedApi("test.pkg.kept_flag") @java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.CLASS) public @interface KeptAnnotation {
                          }
                        }
                    """
                )
            }
        }
    }

    @Test
    fun `Test reverting flagged changes against previously released API`() {
        commandTest {
            args += "filter-signature"

            args +=
                ARG_CONFIG_FILE to
                    xml(
                        "config.xml",
                        """
                            <config xmlns="http://www.google.com/tools/metalava/config">
                              <api-flags/>
                            </config>
                        """,
                    )

            args +=
                ARG_PREVIOUSLY_RELEASED_API to
                    signature(
                        "prev-api.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                              public class Bar {
                                ctor public Bar();
                                method public void method();
                                field public static int field;
                              }
                              public final class Foo {
                                method public void existingMethod();
                              }
                            }
                        """,
                    )

            val output = outputFile("filtered.txt")
            args += ARG_OUTPUT_FILE to output

            args +=
                ARG_API_FILES to
                    signature(
                        "current-api.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                              @Deprecated @FlaggedApi("test.pkg.disabled_flag") public class Bar {
                                ctor @Deprecated public Bar();
                                method @Deprecated public void method();
                                field @Deprecated public static int field;
                              }
                              @FlaggedApi("test.pkg.disabled_flag") public final class Foo {
                                ctor public Foo();
                                method public void existingMethod();
                                method public void newMethod();
                                field public final int newField;
                              }
                            }
                        """,
                    )

            verify {
                output.assertSignatureContents(
                    """
                        // Signature format: 2.0
                        package test.pkg {
                          public class Bar {
                            ctor public Bar();
                            method public void method();
                            field public static int field;
                          }
                          public final class Foo {
                            method public void existingMethod();
                          }
                        }
                    """
                )
            }
        }
    }

    @Test
    fun `Test delta signature file filtering`() {
        commandTest {
            args += "filter-signature"

            args +=
                ARG_CONFIG_FILE to
                    xml(
                        "config.xml",
                        """
                            <config xmlns="http://www.google.com/tools/metalava/config">
                              <api-flags>
                                <api-flag package="test.pkg" name="kept_flag" mutability="mutable" status="enabled"/>
                                <api-flag package="test.pkg" name="finalized_flag" mutability="immutable" status="enabled"/>
                                <api-flag package="test.pkg" name="disabled_flag" mutability="immutable" status="disabled"/>
                              </api-flags>
                            </config>
                        """,
                    )

            val output = outputFile("filtered-system.txt")
            args += ARG_OUTPUT_FILE to output

            args +=
                ARG_API_FILES to
                    signature(
                        "public.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                              public class Foo {
                                ctor public Foo();
                                method public void publicMethod();
                              }
                            }
                        """,
                    )
            args +=
                ARG_API_FILES to
                    signature(
                        "system.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                              public class Foo {
                                method @FlaggedApi("test.pkg.kept_flag") public void keptSystemMethod();
                                method @FlaggedApi("test.pkg.finalized_flag") public void finalizedSystemMethod();
                                method @FlaggedApi("test.pkg.disabled_flag") public void disabledSystemMethod();
                              }
                              @FlaggedApi("test.pkg.disabled_flag") public class DisabledSystemClass {
                                ctor public DisabledSystemClass();
                                method public void bar();
                              }
                            }
                        """,
                    )

            verify {
                output.assertSignatureContents(
                    """
                        // Signature format: 2.0
                        package test.pkg {
                          public class Foo {
                            method public void finalizedSystemMethod();
                            method @FlaggedApi("test.pkg.kept_flag") public void keptSystemMethod();
                          }
                        }
                    """
                )
            }
        }
    }

    /**
     * Verifies that when `filter-signature` writes a delta signature file (`system.txt`) on top of
     * a base signature file (`public.txt`), unchanged generic classes in `public.txt` whose
     * `extends` or `implements` types reference their type parameters are not spuriously re-emitted
     * as empty class stubs in the delta output.
     */
    @Test
    fun `Test delta signature file filtering with generic supertypes in base surface`() {
        commandTest {
            args += "filter-signature"

            args +=
                ARG_CONFIG_FILE to
                    xml(
                        "config.xml",
                        """
                            <config xmlns="http://www.google.com/tools/metalava/config">
                              <api-flags/>
                            </config>
                        """,
                    )

            val output = outputFile("filtered-system.txt")
            args += ARG_OUTPUT_FILE to output

            args +=
                ARG_API_FILES to
                    signature(
                        "public.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                              public class Foo {
                              }
                              public class GenericImpl<T> implements test.pkg.GenericInterface<T> {
                                ctor public GenericImpl();
                              }
                              public interface GenericInterface<T> {
                              }
                              public final class GenericSub<T extends test.pkg.Foo> extends test.pkg.GenericSuper<T> {
                              }
                              public abstract class GenericSuper<T extends test.pkg.Foo> {
                              }
                            }
                        """,
                    )
            args +=
                ARG_API_FILES to
                    signature(
                        "system.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                              public class Foo {
                                method public void systemMethod();
                              }
                            }
                        """,
                    )

            verify {
                output.assertSignatureContents(
                    """
                        // Signature format: 2.0
                        package test.pkg {
                          public class Foo {
                            method public void systemMethod();
                          }
                        }
                    """
                )
            }
        }
    }

    @Test
    fun `Test delta signature file filtering when class moves from system to public behind reverted flag`() {
        commandTest {
            args += "filter-signature"

            args +=
                ARG_CONFIG_FILE to
                    xml(
                        "config.xml",
                        """
                            <config xmlns="http://www.google.com/tools/metalava/config">
                              <api-flags/>
                            </config>
                        """,
                    )

            args +=
                ARG_PREVIOUSLY_RELEASED_API to
                    signature(
                        "prev-public.txt",
                        """
                            // Signature format: 2.0
                        """,
                    )
            args +=
                ARG_PREVIOUSLY_RELEASED_API to
                    signature(
                        "prev-system.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                              public final class Foo {
                              }
                            }
                        """,
                    )

            val output = outputFile("filtered-system.txt")
            args += ARG_OUTPUT_FILE to output

            args +=
                ARG_API_FILES to
                    signature(
                        "public.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                              @FlaggedApi("test.pkg.disabled_flag") public final class Foo {
                                ctor public Foo();
                                method public void method();
                                field public final int field;
                              }
                            }
                        """,
                    )
            args +=
                ARG_API_FILES to
                    signature(
                        "system.txt",
                        """
                            // Signature format: 2.0
                        """,
                    )

            verify {
                output.assertSignatureContents(
                    """
                        // Signature format: 2.0
                        package test.pkg {
                          public final class Foo {
                          }
                        }
                    """
                )
            }
        }
    }

    @Test
    fun `Test preserving signature format from target signature file`() {
        commandTest {
            args += "filter-signature"

            args +=
                ARG_CONFIG_FILE to
                    xml(
                        "config.xml",
                        """
                            <config xmlns="http://www.google.com/tools/metalava/config">
                              <api-flags>
                                <api-flag package="test.pkg" name="finalized_flag" mutability="immutable" status="enabled"/>
                              </api-flags>
                            </config>
                        """,
                    )

            val output = outputFile("filtered.txt")
            args += ARG_OUTPUT_FILE to output

            args +=
                ARG_API_FILES to
                    signature(
                        "api.txt",
                        """
                            // Signature format: 5.0
                            package test.pkg {
                              public final class Foo {
                                ctor public Foo();
                                method @FlaggedApi("test.pkg.finalized_flag") public String? finalizedMethod(String);
                                method @FlaggedApi("test.pkg.disabled_flag") public String? disabledMethod(String);
                              }
                            }
                        """,
                    )

            verify {
                output.assertSignatureContents(
                    """
                        // Signature format: 5.0
                        package test.pkg {
                          public final class Foo {
                            ctor public Foo();
                            method public String? finalizedMethod(String);
                          }
                        }
                    """
                )
            }
        }
    }

    @Test
    fun `Test method overrides of reverted super methods are dropped or reverted`() {
        commandTest {
            args += "filter-signature"

            args +=
                ARG_CONFIG_FILE to
                    xml(
                        "config.xml",
                        """
                            <config xmlns="http://www.google.com/tools/metalava/config">
                              <api-flags/>
                            </config>
                        """,
                    )

            args +=
                ARG_PREVIOUSLY_RELEASED_API to
                    signature(
                        "prev-api.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                              public class Base {
                                ctor public Base();
                                method public void existingMethod();
                              }
                              public class Sub extends test.pkg.Base {
                                ctor public Sub();
                              }
                            }
                        """,
                    )

            val output = outputFile("filtered.txt")
            args += ARG_OUTPUT_FILE to output

            args +=
                ARG_API_FILES to
                    signature(
                        "current-api.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                              public class Base {
                                ctor public Base();
                                method public void existingMethod();
                                method @FlaggedApi("test.pkg.disabled_flag") public void newSuperMethod();
                              }
                              public class Sub extends test.pkg.Base {
                                ctor public Sub();
                                method @FlaggedApi("test.pkg.disabled_flag") public final void existingMethod();
                                method public final void newSuperMethod();
                              }
                            }
                        """,
                    )

            verify {
                output.assertSignatureContents(
                    """
                        // Signature format: 2.0
                        package test.pkg {
                          public class Base {
                            ctor public Base();
                            method public void existingMethod();
                          }
                          public class Sub extends test.pkg.Base {
                            ctor public Sub();
                          }
                        }
                    """
                )
            }
        }
    }

    @Test
    fun `Test ForRemoval and FlaggedApi transitions between current and removed signature files`() {
        commandTest {
            args += "filter-signature"

            args +=
                ARG_CONFIG_FILE to
                    xml(
                        "config.xml",
                        """
                            <config xmlns="http://www.google.com/tools/metalava/config">
                              <api-flags>
                                <api-flag package="test.pkg" name="kept_flag" mutability="mutable" status="enabled"/>
                                <api-flag package="test.pkg" name="finalized_flag" mutability="immutable" status="enabled"/>
                                <api-flag package="test.pkg" name="reverted_flag" mutability="immutable" status="disabled"/>
                              </api-flags>
                            </config>
                        """,
                    )

            args +=
                ARG_API_FILES to
                    signature(
                        "current.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                              @ForRemoval @FlaggedApi("test.pkg.finalized_flag") public class FinalizedRemovedClass {
                                ctor public FinalizedRemovedClass();
                                method public void method();
                              }
                              public class Foo {
                                ctor public Foo();
                                method @ForRemoval @FlaggedApi("test.pkg.finalized_flag") public void finalizedRemovedMethod();
                                method @ForRemoval @FlaggedApi("test.pkg.kept_flag") public void keptRemovedMethod();
                                method @ForRemoval @FlaggedApi("test.pkg.reverted_flag") public void revertedRemovedMethod();
                                field @ForRemoval @FlaggedApi("test.pkg.finalized_flag") public static final int FINALIZED_REMOVED_FIELD = 1; // 0x1
                                field @ForRemoval @FlaggedApi("test.pkg.kept_flag") public static final int KEPT_REMOVED_FIELD = 2; // 0x2
                                field @ForRemoval @FlaggedApi("test.pkg.reverted_flag") public static final int REVERTED_REMOVED_FIELD = 3; // 0x3
                              }
                              @ForRemoval @FlaggedApi("test.pkg.kept_flag") public class KeptRemovedClass {
                                ctor public KeptRemovedClass();
                                method public void method();
                              }
                              @ForRemoval @FlaggedApi("test.pkg.reverted_flag") public class RevertedRemovedClass {
                                ctor public RevertedRemovedClass();
                                method public void method();
                              }
                            }
                        """,
                    )

            args +=
                ARG_REMOVED_API_FILES to
                    signature(
                        "removed.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                              public class Foo {
                                method public void alreadyRemovedMethod();
                              }
                            }
                        """,
                    )

            val outputCurrent = outputFile("filtered-current.txt")
            val outputRemoved = outputFile("filtered-removed.txt")
            args += ARG_OUTPUT_FILE to outputCurrent
            args += ARG_OUTPUT_REMOVED_FILE to outputRemoved

            verify {
                outputCurrent.assertSignatureContents(
                    """
                        // Signature format: 2.0
                        package test.pkg {
                          public class Foo {
                            ctor public Foo();
                            method @ForRemoval @FlaggedApi("test.pkg.kept_flag") public void keptRemovedMethod();
                            method public void revertedRemovedMethod();
                            field @ForRemoval @FlaggedApi("test.pkg.kept_flag") public static final int KEPT_REMOVED_FIELD = 2; // 0x2
                            field public static final int REVERTED_REMOVED_FIELD = 3; // 0x3
                          }
                          @ForRemoval @FlaggedApi("test.pkg.kept_flag") public class KeptRemovedClass {
                            ctor public KeptRemovedClass();
                            method public void method();
                          }
                          public class RevertedRemovedClass {
                            ctor public RevertedRemovedClass();
                            method public void method();
                          }
                        }
                    """
                )
                outputRemoved.assertSignatureContents(
                    """
                        // Signature format: 2.0
                        package test.pkg {
                          public class FinalizedRemovedClass {
                            ctor public FinalizedRemovedClass();
                            method public void method();
                          }
                          public class Foo {
                            method public void alreadyRemovedMethod();
                            method public void finalizedRemovedMethod();
                            field public static final int FINALIZED_REMOVED_FIELD = 1; // 0x1
                          }
                        }
                    """
                )
            }
        }
    }

    @Test
    fun `Test removed member on class whose flagged change in current API is reverted`() {
        commandTest {
            args += "filter-signature"

            args +=
                ARG_CONFIG_FILE to
                    xml(
                        "config.xml",
                        """
                            <config xmlns="http://www.google.com/tools/metalava/config">
                              <api-flags/>
                            </config>
                        """,
                    )

            args +=
                ARG_PREVIOUSLY_RELEASED_API to
                    signature(
                        "prev-current.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                              public class Foo {
                                ctor public Foo();
                                method public void existingMethod();
                              }
                            }
                        """,
                    )

            args +=
                ARG_PREVIOUSLY_RELEASED_REMOVED_API to
                    signature(
                        "prev-removed.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                              public class Foo {
                                method public void existingRemovedMethod();
                              }
                            }
                        """,
                    )

            args +=
                ARG_API_FILES to
                    signature(
                        "current.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                              @Deprecated @FlaggedApi("test.pkg.disabled_flag") public class Foo {
                                ctor @Deprecated public Foo();
                                method @Deprecated public void existingMethod();
                                method public void newFlaggedMethod();
                              }
                            }
                        """,
                    )

            args +=
                ARG_REMOVED_API_FILES to
                    signature(
                        "removed.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                              @Deprecated @FlaggedApi("test.pkg.disabled_flag") public class Foo {
                                method @Deprecated @FlaggedApi("test.pkg.disabled_flag") public void existingRemovedMethod();
                                method public void unflaggedRemovedMethod();
                              }
                            }
                        """,
                    )

            val outputCurrent = outputFile("filtered-current.txt")
            val outputRemoved = outputFile("filtered-removed.txt")
            args += ARG_OUTPUT_FILE to outputCurrent
            args += ARG_OUTPUT_REMOVED_FILE to outputRemoved

            verify {
                outputCurrent.assertSignatureContents(
                    """
                        // Signature format: 2.0
                        package test.pkg {
                          public class Foo {
                            ctor public Foo();
                            method public void existingMethod();
                          }
                        }
                    """
                )
                outputRemoved.assertSignatureContents(
                    """
                        // Signature format: 2.0
                        package test.pkg {
                          public class Foo {
                            method public void existingRemovedMethod();
                            method public void unflaggedRemovedMethod();
                          }
                        }
                    """
                )
            }
        }
    }

    @Test
    fun `Test empty removed signature file preserves empty output when no items are removed`() {
        commandTest {
            args += "filter-signature"

            args +=
                ARG_CONFIG_FILE to
                    xml(
                        "config.xml",
                        """
                            <config xmlns="http://www.google.com/tools/metalava/config">
                              <api-flags/>
                            </config>
                        """,
                    )

            args +=
                ARG_API_FILES to
                    signature(
                        "current.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                              public class Foo {
                                ctor public Foo();
                                method @ForRemoval @FlaggedApi("test.pkg.reverted_flag") public void revertedRemovedMethod();
                              }
                            }
                        """,
                    )

            args +=
                ARG_REMOVED_API_FILES to
                    signature(
                        "removed.txt",
                        "",
                    )

            val outputCurrent = outputFile("filtered-current.txt")
            val outputRemoved = outputFile("filtered-removed.txt")
            args += ARG_OUTPUT_FILE to outputCurrent
            args += ARG_OUTPUT_REMOVED_FILE to outputRemoved

            verify {
                outputCurrent.assertSignatureContents(
                    """
                        // Signature format: 2.0
                        package test.pkg {
                          public class Foo {
                            ctor public Foo();
                            method public void revertedRemovedMethod();
                          }
                        }
                    """
                )
                outputRemoved.assertSignatureContents("")
            }
        }
    }

    @Test
    fun `Test delta signature file filtering with removed API files`() {
        commandTest {
            args += "filter-signature"

            args +=
                ARG_CONFIG_FILE to
                    xml(
                        "config.xml",
                        """
                            <config xmlns="http://www.google.com/tools/metalava/config">
                              <api-flags>
                                <api-flag package="test.pkg" name="finalized_flag" mutability="immutable" status="enabled"/>
                                <api-flag package="test.pkg" name="reverted_flag" mutability="immutable" status="disabled"/>
                              </api-flags>
                            </config>
                        """,
                    )

            args +=
                ARG_API_FILES to
                    signature(
                        "public.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                              public class Foo {
                                ctor public Foo();
                                method @ForRemoval @FlaggedApi("test.pkg.finalized_flag") public void finalizedPublicRemovedMethod();
                                method public void publicMethod();
                              }
                            }
                        """,
                    )
            args +=
                ARG_API_FILES to
                    signature(
                        "system.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                              public class Foo {
                                method @ForRemoval @FlaggedApi("test.pkg.finalized_flag") public void finalizedSystemRemovedMethod();
                                method @ForRemoval @FlaggedApi("test.pkg.reverted_flag") public void revertedSystemRemovedMethod();
                              }
                            }
                        """,
                    )

            args +=
                ARG_REMOVED_API_FILES to
                    signature(
                        "public-removed.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                              public class Foo {
                                method public void alreadyRemovedPublicMethod();
                              }
                            }
                        """,
                    )
            args +=
                ARG_REMOVED_API_FILES to
                    signature(
                        "system-removed.txt",
                        "",
                    )

            val outputSystem = outputFile("filtered-system.txt")
            val outputSystemRemoved = outputFile("filtered-system-removed.txt")
            args += ARG_OUTPUT_FILE to outputSystem
            args += ARG_OUTPUT_REMOVED_FILE to outputSystemRemoved

            verify {
                outputSystem.assertSignatureContents(
                    """
                        // Signature format: 2.0
                        package test.pkg {
                          public class Foo {
                            method public void revertedSystemRemovedMethod();
                          }
                        }
                    """
                )
                outputSystemRemoved.assertSignatureContents(
                    """
                        // Signature format: 2.0
                        package test.pkg {
                          public class Foo {
                            method public void finalizedSystemRemovedMethod();
                          }
                        }
                    """
                )
            }
        }
    }

    @Test
    fun `Test mismatched number of api-files and removed-api-files`() {
        commandTest {
            args += "filter-signature"

            args +=
                ARG_API_FILES to
                    signature(
                        "public.txt",
                        """
                            // Signature format: 2.0
                        """,
                    )
            args +=
                ARG_API_FILES to
                    signature(
                        "system.txt",
                        """
                            // Signature format: 2.0
                        """,
                    )

            args +=
                ARG_REMOVED_API_FILES to
                    signature(
                        "public-removed.txt",
                        """
                            // Signature format: 2.0
                        """,
                    )

            val output = outputFile("filtered.txt")
            args += ARG_OUTPUT_FILE to output

            expectedStderr =
                "Aborting: --removed-api-files must specify the same number of files (1) as --api-files (2)"
        }
    }

    @Test
    fun `Test nested class implementing undefined nested interface of same outer class`() {
        commandTest {
            args += "filter-signature"

            args +=
                ARG_CONFIG_FILE to
                    xml(
                        "config.xml",
                        """
                            <config xmlns="http://www.google.com/tools/metalava/config">
                              <api-flags/>
                            </config>
                        """,
                    )

            val output = outputFile("filtered.txt")
            args += ARG_OUTPUT_FILE to output

            args +=
                ARG_API_FILES to
                    signature(
                        "api.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                              public class Outer {
                              }
                              public static final class Outer.Nested implements test.pkg.Outer.UndefinedInterface {
                                method public void foo();
                              }
                            }
                        """,
                    )

            verify {
                output.assertSignatureContents(
                    """
                        // Signature format: 2.0
                        package test.pkg {
                          public class Outer {
                          }
                          public static final class Outer.Nested implements test.pkg.Outer.UndefinedInterface {
                            method public void foo();
                          }
                        }
                    """
                )
            }
        }
    }

    @Test
    fun `Test overriding output format from 6_0 style=java to 2_0 with header-only removed file`() {
        commandTest {
            args += "filter-signature"

            args += ARG_FORMAT to "2.0:overloaded-method-order=source,add-additional-overrides=yes"

            args +=
                ARG_CONFIG_FILE to
                    xml(
                        "config.xml",
                        """
                            <config xmlns="http://www.google.com/tools/metalava/config">
                              <api-flags>
                                <api-flag package="test.pkg" name="kept_flag" mutability="mutable" status="enabled"/>
                                <api-flag package="test.pkg" name="finalized_flag" mutability="immutable" status="enabled"/>
                                <api-flag package="test.pkg" name="disabled_flag" mutability="immutable" status="disabled"/>
                              </api-flags>
                            </config>
                        """,
                    )

            args +=
                ARG_API_FILES to
                    signature(
                        "current.txt",
                        """
                            // Signature format: 6.0
                            // - style=java
                            package test.pkg {
                              public record DataRecord {
                                record_component #0 name: String;
                                record_component #1 count: int;
                                ctor public DataRecord(String, int);
                                method public int count();
                                method public String name();
                              }
                              public class Foo {
                                ctor public Foo();
                                method @FlaggedApi("test.pkg.disabled_flag") public void disabledMethod();
                                method @FlaggedApi("test.pkg.finalized_flag") public java.util.Map<String, Integer> finalizedMethod(String);
                                method @FlaggedApi("test.pkg.kept_flag") public void keptMethod();
                              }
                            }
                        """,
                    )

            args +=
                ARG_REMOVED_API_FILES to
                    signature(
                        "removed.txt",
                        """
                            // Signature format: 6.0
                            // - style=java
                        """,
                    )

            val outputCurrent = outputFile("filtered-current.txt")
            val outputRemoved = outputFile("filtered-removed.txt")
            args += ARG_OUTPUT_FILE to outputCurrent
            args += ARG_OUTPUT_REMOVED_FILE to outputRemoved

            verify {
                outputCurrent.assertSignatureContents(
                    """
                        // Signature format: 2.0
                        package test.pkg {
                          public final class DataRecord {
                            ctor public DataRecord(String, int);
                            method public int count();
                            method public String name();
                          }
                          public class Foo {
                            ctor public Foo();
                            method public java.util.Map<java.lang.String,java.lang.Integer> finalizedMethod(String);
                            method @FlaggedApi("test.pkg.kept_flag") public void keptMethod();
                          }
                        }
                    """
                )
                outputRemoved.assertSignatureContents(
                    """
                        // Signature format: 2.0
                    """
                )
            }
        }
    }

    @Test
    fun `Test overriding output format from 6_0 style=java to 2_0 with non-empty removed file`() {
        commandTest {
            args += "filter-signature"

            args += ARG_FORMAT to "2.0:overloaded-method-order=source,add-additional-overrides=yes"

            args +=
                ARG_CONFIG_FILE to
                    xml(
                        "config.xml",
                        """
                            <config xmlns="http://www.google.com/tools/metalava/config">
                              <api-flags>
                                <api-flag package="test.pkg" name="finalized_flag" mutability="immutable" status="enabled"/>
                              </api-flags>
                            </config>
                        """,
                    )

            args +=
                ARG_API_FILES to
                    signature(
                        "current.txt",
                        """
                            // Signature format: 6.0
                            // - style=java
                            package test.pkg {
                              public class Foo {
                                ctor public Foo();
                                method @ForRemoval @FlaggedApi("test.pkg.finalized_flag") public java.util.List<String> finalizedRemovedMethod();
                                method public void keptCoreMethod();
                              }
                            }
                        """,
                    )

            args +=
                ARG_REMOVED_API_FILES to
                    signature(
                        "removed.txt",
                        """
                            // Signature format: 6.0
                            // - style=java
                            package test.pkg {
                              public class Foo {
                                method public java.util.Map<String, Integer> alreadyRemovedMethod();
                              }
                            }
                        """,
                    )

            val outputCurrent = outputFile("filtered-current.txt")
            val outputRemoved = outputFile("filtered-removed.txt")
            args += ARG_OUTPUT_FILE to outputCurrent
            args += ARG_OUTPUT_REMOVED_FILE to outputRemoved

            verify {
                outputCurrent.assertSignatureContents(
                    """
                        // Signature format: 2.0
                        package test.pkg {
                          public class Foo {
                            ctor public Foo();
                            method public void keptCoreMethod();
                          }
                        }
                    """
                )
                outputRemoved.assertSignatureContents(
                    """
                        // Signature format: 2.0
                        package test.pkg {
                          public class Foo {
                            method public java.util.Map<java.lang.String,java.lang.Integer> alreadyRemovedMethod();
                            method public java.util.List<java.lang.String> finalizedRemovedMethod();
                          }
                        }
                    """
                )
            }
        }
    }

    @Test
    fun `Test --use-same-format-as overrides input signature format`() {
        commandTest {
            args += "filter-signature"

            args +=
                ARG_USE_SAME_FORMAT_AS to
                    signature(
                        "reference-format.txt",
                        """
                            // Signature format: 2.0
                        """,
                    )

            args +=
                ARG_CONFIG_FILE to
                    xml(
                        "config.xml",
                        """
                            <config xmlns="http://www.google.com/tools/metalava/config">
                              <api-flags/>
                            </config>
                        """,
                    )

            args +=
                ARG_API_FILES to
                    signature(
                        "current.txt",
                        """
                            // Signature format: 6.0
                            // - style=java
                            package test.pkg {
                              public class Foo {
                                ctor public Foo();
                              }
                            }
                        """,
                    )

            val output = outputFile("filtered.txt")
            args += ARG_OUTPUT_FILE to output

            verify {
                output.assertSignatureContents(
                    """
                        // Signature format: 2.0
                        package test.pkg {
                          public class Foo {
                            ctor public Foo();
                          }
                        }
                    """
                )
            }
        }
    }

    /**
     * Verifies that `filter-signature` restores previously released methods and constant fields on
     * a subclass when they were pulled up into a superclass or elided behind an interface added to
     * a superclass under a reverted `@FlaggedApi`.
     */
    @Test
    fun `Test restoring pulled-up and elided members when supertypes or super members are reverted`() {
        commandTest {
            args += "filter-signature"

            args +=
                ARG_CONFIG_FILE to
                    xml(
                        "config.xml",
                        """
                            <config xmlns="http://www.google.com/tools/metalava/config">
                              <api-flags/>
                            </config>
                        """,
                    )

            args +=
                ARG_PREVIOUSLY_RELEASED_API to
                    signature(
                        "prev-api.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                              public class Base {
                                ctor public Base();
                              }
                              public interface HelperInterface {
                                method public default void defaultMethod();
                              }
                              public class Sub extends test.pkg.Base {
                                ctor public Sub();
                                method public void defaultMethod();
                                method public void pulledUpMethod();
                                field public static final int PULLED_UP_CONST = 1; // 0x1
                              }
                            }
                        """,
                    )

            val output = outputFile("filtered.txt")
            args += ARG_OUTPUT_FILE to output

            args +=
                ARG_API_FILES to
                    signature(
                        "current-api.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                              @FlaggedApi("test.pkg.disabled_flag") public class Base implements test.pkg.HelperInterface {
                                ctor public Base();
                                method public void pulledUpMethod();
                                field public static final int PULLED_UP_CONST = 1; // 0x1
                              }
                              public interface HelperInterface {
                                method public default void defaultMethod();
                              }
                              public class Sub extends test.pkg.Base {
                                ctor public Sub();
                              }
                            }
                        """,
                    )

            verify {
                output.assertSignatureContents(
                    """
                        // Signature format: 2.0
                        package test.pkg {
                          public class Base {
                            ctor public Base();
                          }
                          public interface HelperInterface {
                            method public default void defaultMethod();
                          }
                          public class Sub extends test.pkg.Base {
                            ctor public Sub();
                            method public void defaultMethod();
                            method public void pulledUpMethod();
                            field public static final int PULLED_UP_CONST = 1; // 0x1
                          }
                        }
                    """
                )
            }
        }
    }

    /**
     * Verifies that `filter-signature` does not resurrect previously released methods or fields
     * that were intentionally deleted from a class carrying a lingering `@FlaggedApi` annotation
     * whose supertypes and `abstract` modifier did not change.
     */
    @Test
    fun `Test reverting lingering class FlaggedApi does not resurrect deleted members`() {
        commandTest {
            args += "filter-signature"

            args +=
                ARG_CONFIG_FILE to
                    xml(
                        "config.xml",
                        """
                            <config xmlns="http://www.google.com/tools/metalava/config">
                              <api-flags/>
                            </config>
                        """,
                    )

            args +=
                ARG_PREVIOUSLY_RELEASED_API to
                    signature(
                        "prev-api.txt",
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
                    )

            val output = outputFile("filtered.txt")
            args += ARG_OUTPUT_FILE to output

            args +=
                ARG_API_FILES to
                    signature(
                        "current-api.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                              @FlaggedApi("test.pkg.disabled_flag") public class Manager {
                                ctor public Manager();
                                method public void existingMethod();
                              }
                            }
                        """,
                    )

            verify {
                output.assertSignatureContents(
                    """
                        // Signature format: 2.0
                        package test.pkg {
                          public class Manager {
                            ctor public Manager();
                            method public void existingMethod();
                          }
                        }
                    """
                )
            }
        }
    }

    /**
     * Verifies that `filter-signature` does not recompute override elision on a parsed signature
     * codebase even when ancestor supertypes are reverted against `prev-api.txt`, preserving:
     * - overrides on `@Deprecated` classes of `@Deprecated` superclass methods, and
     * - diamond interface methods whose intermediate interface overrides were already elided under
     *   `add-additional-overrides=yes`.
     */
    @Test
    fun `Test filtering signature file preserves deprecated overrides and diamond interface methods`() {
        commandTest {
            args += "filter-signature"

            args +=
                ARG_CONFIG_FILE to
                    xml(
                        "config.xml",
                        """
                            <config xmlns="http://www.google.com/tools/metalava/config">
                              <api-flags/>
                            </config>
                        """,
                    )

            args +=
                ARG_PREVIOUSLY_RELEASED_API to
                    signature(
                        "prev-api.txt",
                        """
                            // Signature format: 6.0
                            // - style=java
                            package test.pkg {
                              @Deprecated public class DeprecatedBase {
                                ctor @Deprecated public DeprecatedBase();
                                method @Deprecated public void onStart();
                              }
                              @Deprecated public class DeprecatedSub extends test.pkg.DeprecatedBase {
                                ctor @Deprecated public DeprecatedSub();
                                method @Deprecated public void onStart();
                              }
                              public interface Diamond extends test.pkg.Left test.pkg.Right {
                                method public void op();
                              }
                              public interface ExtraInterface {
                              }
                              public interface Left extends test.pkg.Root {
                              }
                              public interface Right extends test.pkg.Root {
                              }
                              public interface Root {
                                method public void op();
                              }
                            }
                        """,
                    )

            val output = outputFile("filtered.txt")
            args += ARG_OUTPUT_FILE to output

            args +=
                ARG_API_FILES to
                    signature(
                        "current-api.txt",
                        """
                            // Signature format: 6.0
                            // - style=java
                            package test.pkg {
                              @Deprecated @FlaggedApi("test.pkg.disabled_flag") public class DeprecatedBase implements test.pkg.ExtraInterface {
                                ctor @Deprecated public DeprecatedBase();
                                method @Deprecated public void onStart();
                              }
                              @Deprecated public class DeprecatedSub extends test.pkg.DeprecatedBase {
                                ctor @Deprecated public DeprecatedSub();
                                method @Deprecated public void onStart();
                              }
                              public interface Diamond extends test.pkg.Left test.pkg.Right {
                                method public void op();
                              }
                              public interface ExtraInterface {
                              }
                              @FlaggedApi("test.pkg.disabled_flag") public interface Left extends test.pkg.ExtraInterface test.pkg.Root {
                              }
                              public interface Right extends test.pkg.Root {
                              }
                              public interface Root {
                                method public void op();
                              }
                            }
                        """,
                    )

            verify {
                output.assertSignatureContents(
                    """
                        // Signature format: 6.0
                        // - style=java
                        package test.pkg {
                          @Deprecated public class DeprecatedBase {
                            ctor @Deprecated public DeprecatedBase();
                            method @Deprecated public void onStart();
                          }
                          @Deprecated public class DeprecatedSub extends test.pkg.DeprecatedBase {
                            ctor @Deprecated public DeprecatedSub();
                            method @Deprecated public void onStart();
                          }
                          public interface Diamond extends test.pkg.Left test.pkg.Right {
                            method public void op();
                          }
                          public interface ExtraInterface {
                          }
                          public interface Left extends test.pkg.Root {
                          }
                          public interface Right extends test.pkg.Root {
                          }
                          public interface Root {
                            method public void op();
                          }
                        }
                    """
                )
            }
        }
    }

    /**
     * Verifies that `filter-signature` with `add-additional-overrides=yes` restores a previously
     * released concrete override of an interface `default` method when the intermediate superclass
     * that covered it in the current API is reverted.
     */
    @Test
    fun `Test restoring concrete override of interface default method with add-additional-overrides`() {
        commandTest {
            args += "filter-signature"

            args +=
                ARG_CONFIG_FILE to
                    xml(
                        "config.xml",
                        """
                            <config xmlns="http://www.google.com/tools/metalava/config">
                              <api-flags/>
                            </config>
                        """,
                    )

            args +=
                ARG_PREVIOUSLY_RELEASED_API to
                    signature(
                        "prev-api.txt",
                        """
                            // Signature format: 6.0
                            // - style=java
                            package test.pkg {
                              public interface ExistingDefaultInterface {
                                method public default void action();
                              }
                              public class Sub implements test.pkg.ExistingDefaultInterface {
                                ctor public Sub();
                                method public void action();
                              }
                            }
                        """,
                    )

            val output = outputFile("filtered.txt")
            args += ARG_OUTPUT_FILE to output

            args +=
                ARG_API_FILES to
                    signature(
                        "current-api.txt",
                        """
                            // Signature format: 6.0
                            // - style=java
                            package test.pkg {
                              public interface ExistingDefaultInterface {
                                method public default void action();
                              }
                              @FlaggedApi("test.pkg.disabled_flag") public class RevertedMid implements test.pkg.ExistingDefaultInterface {
                                ctor public RevertedMid();
                                method public void action();
                              }
                              @FlaggedApi("test.pkg.disabled_flag") public class Sub extends test.pkg.RevertedMid implements test.pkg.ExistingDefaultInterface {
                                ctor public Sub();
                              }
                            }
                        """,
                    )

            verify {
                output.assertSignatureContents(
                    """
                        // Signature format: 6.0
                        // - style=java
                        package test.pkg {
                          public interface ExistingDefaultInterface {
                            method public default void action();
                          }
                          public class Sub implements test.pkg.ExistingDefaultInterface {
                            ctor public Sub();
                            method public void action();
                          }
                        }
                    """
                )
            }
        }
    }

    /**
     * Verifies that two-surface (`public` + `system`) `filter-signature` restores a previously
     * released `@SystemApi` method onto a subclass in the `system` delta signature file when the
     * method was pulled up into a superclass under a reverted `@FlaggedApi`.
     */
    @Test
    fun `Test delta signature file filtering restores pulled-up system method`() {
        commandTest {
            args += "filter-signature"

            args +=
                ARG_CONFIG_FILE to
                    xml(
                        "config.xml",
                        """
                            <config xmlns="http://www.google.com/tools/metalava/config">
                              <api-flags/>
                            </config>
                        """,
                    )

            args +=
                ARG_PREVIOUSLY_RELEASED_API to
                    signature(
                        "prev-public.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                              public class Bar {
                                ctor public Bar();
                              }
                              public class Foo extends test.pkg.Bar {
                                ctor public Foo();
                              }
                            }
                        """,
                    )
            args +=
                ARG_PREVIOUSLY_RELEASED_API to
                    signature(
                        "prev-system.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                              public class Foo extends test.pkg.Bar {
                                method public void systemMethod();
                              }
                            }
                        """,
                    )

            val output = outputFile("filtered-system.txt")
            args += ARG_OUTPUT_FILE to output

            args +=
                ARG_API_FILES to
                    signature(
                        "public.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                              public class Bar {
                                ctor public Bar();
                              }
                              public class Foo extends test.pkg.Bar {
                                ctor public Foo();
                              }
                            }
                        """,
                    )
            args +=
                ARG_API_FILES to
                    signature(
                        "system.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                              public class Bar {
                                method @FlaggedApi("test.pkg.disabled_flag") public void systemMethod();
                              }
                            }
                        """,
                    )

            verify {
                output.assertSignatureContents(
                    """
                        // Signature format: 2.0
                        package test.pkg {
                          public class Foo extends test.pkg.Bar {
                            method public void systemMethod();
                          }
                        }
                    """
                )
            }
        }
    }

    @Test
    fun `Test delta signature file filtering with ForRemoval class split across surfaces`() {
        commandTest {
            args += "filter-signature"

            args +=
                ARG_CONFIG_FILE to
                    xml(
                        "config.xml",
                        """
                            <config xmlns="http://www.google.com/tools/metalava/config">
                              <api-flags>
                                <api-flag package="test.pkg" name="kept_flag" mutability="mutable" status="enabled"/>
                                <api-flag package="test.pkg" name="finalized_flag" mutability="immutable" status="enabled"/>
                                <api-flag package="test.pkg" name="reverted_flag" mutability="immutable" status="disabled"/>
                              </api-flags>
                            </config>
                        """,
                    )

            args +=
                ARG_API_FILES to
                    signature(
                        "public.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                              @ForRemoval @Deprecated @FlaggedApi("test.pkg.finalized_flag") public class FinalizedClass {
                                ctor @Deprecated public FinalizedClass();
                                method @Deprecated public void publicMethod();
                              }
                              @ForRemoval @Deprecated @FlaggedApi("test.pkg.kept_flag") public class KeptClass {
                                ctor @Deprecated public KeptClass();
                                method @Deprecated public void publicMethod();
                              }
                              @ForRemoval @Deprecated @FlaggedApi("test.pkg.reverted_flag") public class RevertedClass {
                                ctor @Deprecated public RevertedClass();
                                method @Deprecated public void publicMethod();
                              }
                            }
                        """,
                    )
            args +=
                ARG_API_FILES to
                    signature(
                        "module-lib.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                              @ForRemoval @Deprecated @FlaggedApi("test.pkg.finalized_flag") public class FinalizedClass {
                                method @Deprecated public void moduleLibMethod();
                              }
                              @ForRemoval @Deprecated @FlaggedApi("test.pkg.finalized_flag") public static interface FinalizedClass.Callback {
                                method @Deprecated public void onEvent();
                              }
                              @Deprecated public static interface FinalizedClass.UnannotatedCallback {
                                method @Deprecated public void onUnannotatedEvent();
                              }
                              @ForRemoval @Deprecated @FlaggedApi("test.pkg.kept_flag") public class KeptClass {
                                method @Deprecated public void moduleLibMethod();
                              }
                              @ForRemoval @Deprecated @FlaggedApi("test.pkg.kept_flag") public static interface KeptClass.Callback {
                                method @Deprecated public void onEvent();
                              }
                              @ForRemoval @Deprecated @FlaggedApi("test.pkg.reverted_flag") public class RevertedClass {
                                method @Deprecated public void moduleLibMethod();
                              }
                              @ForRemoval @Deprecated @FlaggedApi("test.pkg.reverted_flag") public static interface RevertedClass.Callback {
                                method @Deprecated public void onEvent();
                              }
                            }
                        """,
                    )

            args +=
                ARG_REMOVED_API_FILES to
                    signature(
                        "public-removed.txt",
                        "",
                    )
            args +=
                ARG_REMOVED_API_FILES to
                    signature(
                        "module-lib-removed.txt",
                        "",
                    )

            val outputModuleLib = outputFile("filtered-module-lib.txt")
            val outputModuleLibRemoved = outputFile("filtered-module-lib-removed.txt")
            args += ARG_OUTPUT_FILE to outputModuleLib
            args += ARG_OUTPUT_REMOVED_FILE to outputModuleLibRemoved

            verify {
                outputModuleLib.assertSignatureContents(
                    """
                        // Signature format: 2.0
                        package test.pkg {
                          @ForRemoval @Deprecated @FlaggedApi("test.pkg.kept_flag") public class KeptClass {
                            method @Deprecated public void moduleLibMethod();
                          }
                          @ForRemoval @Deprecated @FlaggedApi("test.pkg.kept_flag") public static interface KeptClass.Callback {
                            method @Deprecated public void onEvent();
                          }
                          @Deprecated public class RevertedClass {
                            method @Deprecated public void moduleLibMethod();
                          }
                          @Deprecated public static interface RevertedClass.Callback {
                            method @Deprecated public void onEvent();
                          }
                        }
                    """
                )
                outputModuleLibRemoved.assertSignatureContents(
                    """
                        // Signature format: 2.0
                        package test.pkg {
                          @Deprecated public class FinalizedClass {
                            method @Deprecated public void moduleLibMethod();
                          }
                          @Deprecated public static interface FinalizedClass.Callback {
                            method @Deprecated public void onEvent();
                          }
                          @Deprecated public static interface FinalizedClass.UnannotatedCallback {
                            method @Deprecated public void onUnannotatedEvent();
                          }
                        }
                    """
                )
            }
        }
    }

    /**
     * Verifies `filter-signature` with `add-additional-overrides=minimal`:
     * - restores a previously released concrete override of an interface `default` method on a
     *   non-`final` class when the covering intermediate superclass is reverted,
     * - does not restore a single interface `default` override on a `final` class,
     * - does not restore `Object.toString()` on a class implementing an interface declaring
     *   `toString()` even when `java.lang.Object` is not declared in the signature files, and
     * - restores `toString()` when a visible abstract superclass re-abstracts `toString()`.
     */
    @Test
    fun `Test filter-signature with add-additional-overrides=minimal`() {
        commandTest {
            args += "filter-signature"

            args +=
                ARG_CONFIG_FILE to
                    xml(
                        "config.xml",
                        """
                            <config xmlns="http://www.google.com/tools/metalava/config">
                              <api-flags/>
                            </config>
                        """,
                    )

            args +=
                ARG_PREVIOUSLY_RELEASED_API to
                    signature(
                        "prev-api.txt",
                        """
                            // Signature format: 6.0
                            // - style=java
                            // - add-additional-overrides=minimal
                            package test.pkg {
                              public abstract class AbstractToStringBase {
                                ctor public AbstractToStringBase();
                                method public abstract String toString();
                              }
                              public class AbstractToStringSub extends test.pkg.AbstractToStringBase {
                                ctor public AbstractToStringSub();
                                method public String toString();
                              }
                              public interface ExistingDefaultInterface {
                                method public default void action();
                              }
                              public final class FinalSub implements test.pkg.ExistingDefaultInterface {
                                ctor public FinalSub();
                                method public void action();
                              }
                              public interface Named {
                                method public String toString();
                              }
                              public class NamedSub implements test.pkg.Named {
                                ctor public NamedSub();
                                method public String toString();
                              }
                              public class OpenSub implements test.pkg.ExistingDefaultInterface {
                                ctor public OpenSub();
                                method public void action();
                              }
                            }
                        """,
                    )

            val output = outputFile("filtered.txt")
            args += ARG_OUTPUT_FILE to output

            args +=
                ARG_API_FILES to
                    signature(
                        "current-api.txt",
                        """
                            // Signature format: 6.0
                            // - style=java
                            // - add-additional-overrides=minimal
                            package test.pkg {
                              public abstract class AbstractToStringBase {
                                ctor public AbstractToStringBase();
                                method public abstract String toString();
                              }
                              @FlaggedApi("test.pkg.disabled_flag") public class RevertedAbstractToStringMid extends test.pkg.AbstractToStringBase {
                                ctor public RevertedAbstractToStringMid();
                                method public String toString();
                              }
                              @FlaggedApi("test.pkg.disabled_flag") public class AbstractToStringSub extends test.pkg.RevertedAbstractToStringMid {
                                ctor public AbstractToStringSub();
                              }
                              public interface ExistingDefaultInterface {
                                method public default void action();
                              }
                              public interface Named {
                                method public String toString();
                              }
                              @FlaggedApi("test.pkg.disabled_flag") public class RevertedMid implements test.pkg.ExistingDefaultInterface test.pkg.Named {
                                ctor public RevertedMid();
                                method public void action();
                                method public String toString();
                              }
                              @FlaggedApi("test.pkg.disabled_flag") public final class FinalSub extends test.pkg.RevertedMid implements test.pkg.ExistingDefaultInterface {
                                ctor public FinalSub();
                              }
                              @FlaggedApi("test.pkg.disabled_flag") public class NamedSub extends test.pkg.RevertedMid implements test.pkg.Named {
                                ctor public NamedSub();
                              }
                              @FlaggedApi("test.pkg.disabled_flag") public class OpenSub extends test.pkg.RevertedMid implements test.pkg.ExistingDefaultInterface {
                                ctor public OpenSub();
                              }
                            }
                        """,
                    )

            verify {
                output.assertSignatureContents(
                    """
                        // Signature format: 6.0
                        // - style=java
                        // - add-additional-overrides=minimal
                        package test.pkg {
                          public abstract class AbstractToStringBase {
                            ctor public AbstractToStringBase();
                            method public abstract String toString();
                          }
                          public class AbstractToStringSub extends test.pkg.AbstractToStringBase {
                            ctor public AbstractToStringSub();
                            method public String toString();
                          }
                          public interface ExistingDefaultInterface {
                            method public default void action();
                          }
                          public final class FinalSub implements test.pkg.ExistingDefaultInterface {
                            ctor public FinalSub();
                          }
                          public interface Named {
                            method public String toString();
                          }
                          public class NamedSub implements test.pkg.Named {
                            ctor public NamedSub();
                          }
                          public class OpenSub implements test.pkg.ExistingDefaultInterface {
                            ctor public OpenSub();
                            method public void action();
                          }
                        }
                    """
                )
            }
        }
    }

    /**
     * Verifies `filter-signature` with `add-additional-overrides=minimal` and Kotlin-style nulls:
     * - restores `Object` overrides with explicit incompatible nullability (`String? toString()`
     *   and non-null `equals(Object)`),
     * - elides default-nullability `Object` overrides (`String toString()` and `equals(Object?)`),
     *   and
     * - restores an `abstract` re-abstraction of `Object.toString()` on an abstract class even when
     *   an implemented interface also declares `toString()`.
     */
    @Test
    fun `Test filter-signature with add-additional-overrides=minimal preserves Object nullability and abstract re-abstractions`() {
        commandTest {
            args += "filter-signature"

            args +=
                ARG_CONFIG_FILE to
                    xml(
                        "config.xml",
                        """
                            <config xmlns="http://www.google.com/tools/metalava/config">
                              <api-flags/>
                            </config>
                        """,
                    )

            args +=
                ARG_PREVIOUSLY_RELEASED_API to
                    signature(
                        "prev-api.txt",
                        """
                            // Signature format: 6.0
                            // - add-additional-overrides=minimal
                            package test.pkg {
                              public abstract class AbstractNamed implements test.pkg.Named {
                                ctor public AbstractNamed();
                                method public abstract String toString();
                              }
                              public class DefaultNullabilitySub implements test.pkg.Named {
                                ctor public DefaultNullabilitySub();
                                method public boolean equals(Object?);
                                method public String toString();
                              }
                              public class ExplicitNullabilitySub implements test.pkg.Named {
                                ctor public ExplicitNullabilitySub();
                                method public boolean equals(Object);
                                method public String? toString();
                              }
                              public interface Named {
                                method public String toString();
                              }
                            }
                        """,
                    )

            val output = outputFile("filtered.txt")
            args += ARG_OUTPUT_FILE to output

            args +=
                ARG_API_FILES to
                    signature(
                        "current-api.txt",
                        """
                            // Signature format: 6.0
                            // - add-additional-overrides=minimal
                            package test.pkg {
                              public interface Named {
                                method public String toString();
                              }
                              @FlaggedApi("test.pkg.disabled_flag") public abstract class RevertedAbstractMid implements test.pkg.Named {
                                ctor public RevertedAbstractMid();
                                method public abstract String toString();
                              }
                              @FlaggedApi("test.pkg.disabled_flag") public abstract class AbstractNamed extends test.pkg.RevertedAbstractMid implements test.pkg.Named {
                                ctor public AbstractNamed();
                              }
                              @FlaggedApi("test.pkg.disabled_flag") public class RevertedConcreteMid implements test.pkg.Named {
                                ctor public RevertedConcreteMid();
                                method public boolean equals(Object);
                                method public String? toString();
                              }
                              @FlaggedApi("test.pkg.disabled_flag") public class DefaultNullabilitySub extends test.pkg.RevertedConcreteMid implements test.pkg.Named {
                                ctor public DefaultNullabilitySub();
                              }
                              @FlaggedApi("test.pkg.disabled_flag") public class ExplicitNullabilitySub extends test.pkg.RevertedConcreteMid implements test.pkg.Named {
                                ctor public ExplicitNullabilitySub();
                              }
                            }
                        """,
                    )

            verify {
                output.assertSignatureContents(
                    """
                        // Signature format: 6.0
                        // - add-additional-overrides=minimal
                        package test.pkg {
                          public abstract class AbstractNamed implements test.pkg.Named {
                            ctor public AbstractNamed();
                            method public abstract String toString();
                          }
                          public class DefaultNullabilitySub implements test.pkg.Named {
                            ctor public DefaultNullabilitySub();
                          }
                          public class ExplicitNullabilitySub implements test.pkg.Named {
                            ctor public ExplicitNullabilitySub();
                            method public boolean equals(Object);
                            method public String? toString();
                          }
                          public interface Named {
                            method public String toString();
                          }
                        }
                    """
                )
            }
        }
    }

    /**
     * Verifies `filter-signature` with `add-additional-overrides=minimal` when `java.lang.Object`
     * is partially populated in the signature codebase (declaring only `finalize()` without
     * `equals`/`hashCode`/`toString`, as in merged `current.txt` + `removed.txt` or delta
     * signatures):
     * - concrete `equals`/`hashCode`/`toString` overrides are still elided against implicit
     *   `java.lang.Object`, and
     * - `abstract` re-abstractions of `Object` methods (`toString()` and `finalize()`) on an
     *   abstract class implementing an interface with the same methods are retained rather than
     *   falsely elided against the interface.
     */
    @Test
    fun `Test filter-signature with add-additional-overrides=minimal handles partially populated java lang Object`() {
        commandTest {
            args += "filter-signature"

            args +=
                ARG_CONFIG_FILE to
                    xml(
                        "config.xml",
                        """
                            <config xmlns="http://www.google.com/tools/metalava/config">
                              <api-flags/>
                            </config>
                        """,
                    )

            args +=
                ARG_PREVIOUSLY_RELEASED_API to
                    signature(
                        "prev-api.txt",
                        """
                            // Signature format: 6.0
                            // - style=java
                            // - add-additional-overrides=minimal
                            package java.lang {
                              public class Object {
                                method protected void finalize() throws Throwable;
                              }
                            }
                            package test.pkg {
                              public abstract class AbstractNamed implements test.pkg.Named {
                                ctor public AbstractNamed();
                                method public abstract String toString();
                              }
                              public class ConcreteNamed implements test.pkg.Named {
                                ctor public ConcreteNamed();
                                method public boolean equals(Object);
                                method public int hashCode();
                                method public String toString();
                              }
                              public interface Named {
                                method public String toString();
                              }
                            }
                        """,
                    )

            val output = outputFile("filtered.txt")
            args += ARG_OUTPUT_FILE to output

            args +=
                ARG_API_FILES to
                    signature(
                        "current-api.txt",
                        """
                            // Signature format: 6.0
                            // - style=java
                            // - add-additional-overrides=minimal
                            package java.lang {
                              public class Object {
                                method protected void finalize() throws Throwable;
                              }
                            }
                            package test.pkg {
                              public interface Named {
                                method public String toString();
                              }
                              @FlaggedApi("test.pkg.disabled_flag") public abstract class RevertedAbstractMid implements test.pkg.Named {
                                ctor public RevertedAbstractMid();
                                method public abstract String toString();
                              }
                              @FlaggedApi("test.pkg.disabled_flag") public abstract class AbstractNamed extends test.pkg.RevertedAbstractMid implements test.pkg.Named {
                                ctor public AbstractNamed();
                              }
                              @FlaggedApi("test.pkg.disabled_flag") public class RevertedConcreteMid implements test.pkg.Named {
                                ctor public RevertedConcreteMid();
                                method public boolean equals(Object);
                                method public int hashCode();
                                method public String toString();
                              }
                              @FlaggedApi("test.pkg.disabled_flag") public class ConcreteNamed extends test.pkg.RevertedConcreteMid implements test.pkg.Named {
                                ctor public ConcreteNamed();
                              }
                            }
                        """,
                    )

            verify {
                output.assertSignatureContents(
                    """
                        // Signature format: 6.0
                        // - style=java
                        // - add-additional-overrides=minimal
                        package java.lang {
                          public class Object {
                            method protected void finalize() throws Throwable;
                          }
                        }
                        package test.pkg {
                          public abstract class AbstractNamed implements test.pkg.Named {
                            ctor public AbstractNamed();
                            method public abstract String toString();
                          }
                          public class ConcreteNamed implements test.pkg.Named {
                            ctor public ConcreteNamed();
                          }
                          public interface Named {
                            method public String toString();
                          }
                        }
                    """
                )
            }
        }
    }
}
