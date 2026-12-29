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

package com.android.tools.metalava.cli.flag

import com.android.tools.metalava.ARG_CONFIG_FILE
import com.android.tools.metalava.cli.common.BaseCommandTest
import com.android.tools.metalava.testing.signature
import com.android.tools.metalava.testing.xml
import kotlin.test.assertEquals
import org.junit.Test

class FlagReportCommandTest : BaseCommandTest<FlagReportCommand>({ FlagReportCommand() }) {
    private fun flagsConfigXml(body: String = ""): String =
        if (body.isEmpty()) {
            """
                <config xmlns="http://www.google.com/tools/metalava/config"
                    xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
                    xsi:schemaLocation="http://www.google.com/tools/metalava/config ../../../../../../../resources/schemas/config.xsd">
                    <api-flags/>
                </config>
            """
        } else {
            """
                <config xmlns="http://www.google.com/tools/metalava/config"
                    xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
                    xsi:schemaLocation="http://www.google.com/tools/metalava/config ../../../../../../../resources/schemas/config.xsd">
                    <api-flags>
                ${body.trimIndent().prependIndent("                        ")}
                    </api-flags>
                </config>
            """
        }

    @Test
    fun `Test basic report`() {
        commandTest {
            args += "flag-report"

            args +=
                ARG_CONFIG_FILE to
                    xml(
                        "config-empty-api-flags.xml",
                        flagsConfigXml(
                            """
                                <api-flag package="test.pkg" name="kept_flag" mutability="mutable" status="disabled"/>
                                <api-flag package="test.pkg" name="finalized_flag" mutability="immutable" status="enabled"/>
                                <api-flag package="test.pkg" name="reverted_flag" mutability="immutable" status="disabled"/>
                            """
                        ),
                    )

            val outputFile = outputFile("flag-report.csv")
            args += "--output-file" to outputFile

            args +=
                signature(
                    """
                    // Signature format: 2.0
                    package test.pkg {
                      @FlaggedApi("test.pkg.unknown_flag") public class FooWithUnknownFlag {
                      }
                      @FlaggedApi("test.pkg.kept_flag") public class FooWithKeptFlag {
                      }
                      @FlaggedApi("test.pkg.finalized_flag") public class FooWithFinalizedFlag {
                      }
                      @FlaggedApi("test.pkg.reverted_flag") public class FooWithRevertedFlag {
                      }
                    }
                """
                )

            verify {
                assertEquals(
                    """
                        test.pkg.finalized_flag,known,finalized,unexported
                        test.pkg.kept_flag,known,kept,unexported
                        test.pkg.reverted_flag,known,reverted,unexported
                        test.pkg.unknown_flag,unknown,reverted
                    """
                        .trimIndent(),
                    outputFile.readText().trimEnd()
                )
            }
        }
    }

    @Test
    fun `Test repeated invocations do not retain flags from earlier runs`() {
        val configXml =
            flagsConfigXml(
                """
                    <api-flag package="test.pkg" name="kept_flag" mutability="mutable" status="disabled"/>
                    <api-flag package="test.pkg" name="finalized_flag" mutability="immutable" status="enabled"/>
                """
            )

        commandTest {
            args += "flag-report"
            args += ARG_CONFIG_FILE to xml("config-first.xml", configXml)
            val firstOutput = outputFile("first.csv")
            args += "--output-file" to firstOutput
            args +=
                signature(
                    "first.txt",
                    """
                        // Signature format: 2.0
                        package test.pkg {
                          @FlaggedApi("test.pkg.kept_flag") public class First {}
                        }
                    """,
                )
            verify {
                assertEquals(
                    "test.pkg.kept_flag,known,kept,unexported",
                    firstOutput.readText().trimEnd(),
                )
            }
        }

        commandTest {
            args += "flag-report"
            args += ARG_CONFIG_FILE to xml("config-second.xml", configXml)
            val secondOutput = outputFile("second.csv")
            args += "--output-file" to secondOutput
            args +=
                signature(
                    "second.txt",
                    """
                        // Signature format: 2.0
                        package test.pkg {
                          @FlaggedApi("test.pkg.finalized_flag") public class Second {}
                        }
                    """,
                )
            verify {
                assertEquals(
                    "test.pkg.finalized_flag,known,finalized,unexported",
                    secondOutput.readText().trimEnd(),
                )
            }
        }
    }

    @Test
    fun `Test omits parameter and empty-package flags while including typealias and property flags`() {
        commandTest {
            args += "flag-report"
            args += ARG_CONFIG_FILE to xml("config.xml", flagsConfigXml())
            val outputFile = outputFile("report.csv")
            args += "--output-file" to outputFile
            args +=
                signature(
                    "api.txt",
                    """
                        // Signature format: 5.0
                        package @FlaggedApi("test.pkg.empty_pkg") empty.pkg {
                        }
                        package @FlaggedApi("test.pkg.alias_pkg") alias.pkg {
                          @FlaggedApi("test.pkg.alias_flag") public typealias Alias = String;
                        }
                        package test.pkg {
                          public class Sample {
                            method public void work(@FlaggedApi("test.pkg.param_flag") int value);
                            property @FlaggedApi("test.pkg.prop_flag") public final String prop (@FlaggedApi("test.pkg.ctx_flag") String ctx);
                          }
                        }
                    """,
                )

            verify {
                assertEquals(
                    """
                        test.pkg.alias_flag,unknown,reverted
                        test.pkg.alias_pkg,unknown,reverted
                        test.pkg.prop_flag,unknown,reverted
                    """
                        .trimIndent(),
                    outputFile.readText().trimEnd(),
                )
            }
        }
    }

    @Test
    fun `Test invalid signature file reports CLI error`() {
        commandTest {
            args += "flag-report"
            args += ARG_CONFIG_FILE to xml("config.xml", flagsConfigXml())
            val outputFile = outputFile("report.csv")
            args += "--output-file" to outputFile
            args +=
                signature(
                    "broken.txt",
                    """
                        // Signature format: 2.0
                        package test.pkg {
                          public class Broken {
                            not_a_member void bad();
                          }
                        }
                    """,
                )

            expectedStderr =
                """
                    Aborting: Unable to parse signature file: TESTROOT/broken.txt:4: expected one of ctor, enum_constant, field, method, property
                """
                    .trimIndent()
        }
    }

    @Test
    fun `Test skips unrelated annotations and collects flags across member kinds`() {
        commandTest {
            args += "flag-report"
            args += ARG_CONFIG_FILE to xml("config.xml", flagsConfigXml())
            val outputFile = outputFile("report.csv")
            args += "--output-file" to outputFile
            args +=
                signature(
                    "api.txt",
                    """
                        // Signature format: 2.0
                        package test.pkg {
                          @Deprecated @SuppressLint("Before", "Nested(a)") @FlaggedApi("test.pkg.class_flag") @SuppressLint("After") @Deprecated public class Sample {
                            ctor @android.annotation.FlaggedApi("test.pkg.ctor_flag") public Sample();
                            method @Deprecated @FlaggedApi(value = "test.pkg.method_flag") @SuppressLint("Trailing") public void work();
                            field @android . annotation . FlaggedApi("test.pkg.field_flag") public static final int VALUE = 1;
                          }
                          public enum Kind {
                            enum_constant @Deprecated @FlaggedApi("test.pkg.enum_flag") public static final test.pkg.Kind FIRST;
                          }
                        }
                    """,
                )

            verify {
                assertEquals(
                    """
                        test.pkg.class_flag,unknown,reverted
                        test.pkg.ctor_flag,unknown,reverted
                        test.pkg.enum_flag,unknown,reverted
                        test.pkg.field_flag,unknown,reverted
                        test.pkg.method_flag,unknown,reverted
                    """
                        .trimIndent(),
                    outputFile.readText().trimEnd(),
                )
            }
        }
    }

    @Test
    fun `Test malformed FlaggedApi annotation reports CLI error`() {
        commandTest {
            args += "flag-report"
            args += ARG_CONFIG_FILE to xml("config.xml", flagsConfigXml())
            val outputFile = outputFile("bad-attr.csv")
            args += "--output-file" to outputFile
            args +=
                signature(
                    "bad-attr.txt",
                    """
                        // Signature format: 2.0
                        package test.pkg {
                          public class Broken {
                            method @FlaggedApi(1 2) public void bad();
                          }
                        }
                    """,
                )

            expectedStderr =
                "Aborting: Unable to parse signature file: TESTROOT/bad-attr.txt:4: Unknown token <1 2> of null"
        }

        commandTest {
            args += "flag-report"
            args += ARG_CONFIG_FILE to xml("config.xml", flagsConfigXml())
            val outputFile = outputFile("unclosed.csv")
            args += "--output-file" to outputFile
            args +=
                signature(
                    "unclosed.txt",
                    """
                        // Signature format: 2.0
                        package test.pkg {
                          public class Broken {
                            method @FlaggedApi("test.pkg.flag" public void bad();
                          }
                        }
                    """,
                )

            expectedStderr =
                "Aborting: Unable to parse signature file: TESTROOT/unclosed.txt:6: Unexpected end of file"
        }
    }
}
