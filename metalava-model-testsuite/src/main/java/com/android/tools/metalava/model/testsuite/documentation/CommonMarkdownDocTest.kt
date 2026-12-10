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

package com.android.tools.metalava.model.testsuite.documentation

import com.android.tools.lint.checks.infrastructure.TestFiles
import com.android.tools.metalava.model.api.flags.ApiFlag
import com.android.tools.metalava.model.api.flags.ApiFlagAction
import com.android.tools.metalava.model.api.flags.ApiFlags
import com.android.tools.metalava.model.doc.DocCommentOutputFormat
import com.android.tools.metalava.model.provider.InputFormat
import com.android.tools.metalava.model.testing.SupportedInputFormats
import com.android.tools.metalava.model.testsuite.BaseModelTest
import com.android.tools.metalava.testing.java
import com.android.tools.metalava.testing.kotlin
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Test

/**
 * Cross-model (PSI + Turbine) tests for JEP 467 `///` Markdown documentation comments gated on Java
 * language level 23+.
 */
class CommonMarkdownDocTest : BaseModelTest() {
    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test Java below 23 preserves existing triple-slash ignoring and shadowing`() {
        runSourceCodebaseTest(
            inputSet(
                java(
                    """
                        package test.pkg;

                        /// Standalone markdown-like comment
                        public class Standalone {
                            /** Traditional doc */
                            /// Shadowing triple-slash comment
                            public int shadowedA, shadowedB;

                            /// Preceding triple-slash comment
                            /** Traditional doc wins */
                            public void traditionalAfterTripleSlash() {}
                        }
                    """
                ),
            ),
            testFixture = TestFixture(javaLanguageLevel = "21"),
        ) {
            val cls = codebase.assertClass("test.pkg.Standalone")
            cls.assertPrintedDocumentation(expectedOutput = "", message = "class")
            cls.assertField("shadowedA")
                .assertPrintedDocumentation(expectedOutput = "", message = "shadowedA")
            cls.assertField("shadowedB")
                .assertPrintedDocumentation(expectedOutput = "", message = "shadowedB")
            cls.assertMethod("traditionalAfterTripleSlash", emptyList())
                .assertPrintedDocumentation(
                    expectedOutput = "/** Traditional doc wins */",
                    message = "traditionalAfterTripleSlash",
                )
        }
    }

    @SupportedInputFormats(InputFormat.KOTLIN)
    @Test
    fun `Test Kotlin ignores triple-slash comments even with Java 23`() {
        runSourceCodebaseTest(
            inputSet(
                kotlin(
                    """
                        package test.pkg

                        /// Kotlin line comment
                        class Standalone {
                            /** KDoc comment */
                            /// Kotlin line comment after KDoc
                            fun method() {}
                        }
                    """
                ),
            ),
            testFixture = TestFixture(javaLanguageLevel = "23"),
        ) {
            val cls = codebase.assertClass("test.pkg.Standalone")
            cls.assertPrintedDocumentation(expectedOutput = "", message = "kotlin class")
            cls.assertMethod("method", emptyList())
                .assertPrintedDocumentation(
                    expectedOutput = "/** KDoc comment */",
                    message = "kotlin method",
                )
        }
    }

    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test Java 23 Markdown doc comments across declarations and CRLF`() {
        val crlfClass =
            "package test.pkg;\r\n\r\n" +
                "/// First CRLF line.\r\n" +
                "///\r\n" +
                "/// Second CRLF *paragraph*.\r\n" +
                "public class CrlfClass {}\r\n"

        runSourceCodebaseTest(
            inputSet(
                java(
                    """
                        /// Package *overview*.
                        // Intervening line comment
                        package test.pkg;
                    """
                ),
                java(
                    """
                        package test.pkg;

                        /// # Class Heading
                        ///
                        /// Class *summary*.
                        public class Sample {
                            /// Constructor doc.
                            public Sample() {}

                            /// # Method Heading
                            ///
                            /// Method doc.
                            public void method() {}

                            /** Traditional doc */
                            /// Markdown doc wins on both fields.
                            public int first, second;
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;

                        /// Record doc.
                        public record Point(int x, int y) {}
                    """
                ),
                java(
                    """
                        package test.pkg;

                        /// Enum doc.
                        public enum Color {
                            /// Red constant.
                            RED,
                        }
                    """
                ),
                // Use `TestFiles.file()` directly rather than `java()` so `trimIndent()` does not
                // normalize `\r\n` to `\n`.
                TestFiles.file().to("src/test/pkg/CrlfClass.java").withSource(crlfClass),
            ),
            testFixture = TestFixture(javaLanguageLevel = "23"),
        ) {
            val pkg = codebase.assertPackage("test.pkg")
            pkg.assertPrintedDocumentation(
                expectedOutput = "/** Package <em>overview</em>. */",
                message = "package",
            )

            val sample = codebase.assertClass("test.pkg.Sample")
            sample.assertPrintedDocumentation(
                expectedOutput =
                    """
                        /**
                         * <h2 id="class-heading">Class Heading</h2>
                         * <p>Class <em>summary</em>.</p>
                         */
                    """,
                message = "class",
            )
            sample
                .assertConstructor(emptyList())
                .assertPrintedDocumentation(
                    expectedOutput = "/** Constructor doc. */",
                    message = "constructor",
                )
            sample
                .assertMethod("method", emptyList())
                .assertPrintedDocumentation(
                    expectedOutput =
                        """
                            /**
                             * <h4 id="method-heading">Method Heading</h4>
                             * <p>Method doc.</p>
                             */
                        """,
                    message = "method",
                )
            sample
                .assertField("first")
                .assertPrintedDocumentation(
                    expectedOutput = "/** Markdown doc wins on both fields. */",
                    message = "first",
                )
            sample
                .assertField("second")
                .assertPrintedDocumentation(
                    expectedOutput = "/** Markdown doc wins on both fields. */",
                    message = "second",
                )

            val point = codebase.assertClass("test.pkg.Point")
            point.assertPrintedDocumentation(
                expectedOutput = "/** Record doc. */",
                message = "record",
            )

            val color = codebase.assertClass("test.pkg.Color")
            color.assertPrintedDocumentation(
                expectedOutput = "/** Enum doc. */",
                message = "enum",
            )
            color
                .assertField("RED")
                .assertPrintedDocumentation(
                    expectedOutput = "/** Red constant. */",
                    message = "enum constant",
                )

            val crlf = codebase.assertClass("test.pkg.CrlfClass")
            crlf.assertPrintedDocumentation(
                expectedOutput =
                    """
                        /**
                         * <p>First CRLF line.</p>
                         * <p>Second CRLF <em>paragraph</em>.</p>
                         */
                    """,
                message = "CRLF class",
            )
        }
    }

    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test Java 23 Markdown JEP 467 links, diagnostics, and PRESERVE format`() {
        runSourceCodebaseTest(
            inputSet(
                java(
                    """
                        package test.other;

                        public class Other {}
                    """
                ),
                java(
                    """
                        package test.pkg;

                        public interface Base {
                            void inherited();
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;

                        /** @hide */
                        public class HiddenHelper {}
                    """
                ),
                java(
                    """
                        package test.pkg;

                        import test.other.Other;

                        /// See [Other], [Outer.Inner][], [the *base*][Base],
                        /// [String#copyValueOf(char\[\])], [Base#inherited()], [HiddenHelper],
                        /// [NoSuchClass], [Other##frag], and [Custom].
                        ///
                        /// [Custom]: https://example.com
                        public class Linker implements Base {
                            @Override
                            public void inherited() {}

                            public static class Outer {
                                public static class Inner {}
                            }
                        }
                    """
                ),
            ),
            testFixture = TestFixture(javaLanguageLevel = "23"),
        ) {
            val linker = codebase.assertClass("test.pkg.Linker")
            linker.assertPrintedDocumentation(
                expectedOutput =
                    """
                        /**
                         * See {@link test.other.Other Other}, {@link test.pkg.Linker.Outer.Inner Outer.Inner}, {@linkplain test.pkg.Base the <em>base</em>},
                         * {@link java.lang.String#copyValueOf(char[]) String.copyValueOf(char[])}, {@link test.pkg.Base#inherited() Base.inherited()}, ERROR[hidden: HiddenHelper],
                         * {@link NoSuchClass}, {@link test.other.Other##frag}, and <a href="https://example.com">Custom</a>.
                         */
                    """,
                message = "HTML",
                outputFormat = DocCommentOutputFormat.HTML,
            )
            linker.assertPrintedDocumentation(
                expectedOutput =
                    """
                        /// See [`Other`][test.other.Other], [`Outer.Inner`][test.pkg.Linker.Outer.Inner], [the *base*][test.pkg.Base],
                        /// [`String.copyValueOf(char[])`][java.lang.String#copyValueOf(char\[\])], [`Base.inherited()`][test.pkg.Base#inherited()], ERROR\[hidden: HiddenHelper\],
                        /// [NoSuchClass], [test.other.Other##frag], and [Custom].
                        ///
                        /// [Custom]: https://example.com
                    """,
                message = "PRESERVE",
                outputFormat = DocCommentOutputFormat.PRESERVE,
            )
            assertAndRemoveReportedIssues(
                """
                    MAIN_SRC/src/test/pkg/Linker.java:6:58: warning: Class test.pkg.HiddenHelper is hidden (ErrorWhenNew) [HiddenDocReference]
                    MAIN_SRC/src/test/pkg/Linker.java:7:6: warning: Could not resolve 'NoSuchClass' in 'class test.pkg.Linker' (ErrorWhenNew) [UnresolvedLink]
                    MAIN_SRC/src/test/pkg/Linker.java:7:21: warning: Malformed reference `Other##frag`, URI fragment reference requires a label (ErrorWhenNew) [MalformedDocReference]
                """
            )
        }
    }

    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test Java 25 Markdown block tags, unsupported surface tags, deprecated, and conditional if`() {
        runSourceCodebaseTest(
            inputSet(
                java(
                    """
                        package test.pkg;

                        public class Flags {
                            public static final String FEATURE = "test.pkg.feature";
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;

                        /// Summary.
                        /// @hide
                        public class HiddenAttempt {}
                    """
                ),
                java(
                    """
                        package test.pkg;

                        /// Summary.
                        ///
                        /// {@if (flag(Flags.FEATURE)) {
                        /// Enabled *feature* note.
                        /// } else {
                        /// Disabled note.
                        /// }}
                        ///
                        /// @param <T> **type** param
                        /// @param x input value
                        /// @throws IllegalArgumentException if `x` < 0
                        /// @deprecated Use something else.
                        @Deprecated
                        public class Tagged<T> {
                            /// Summary.
                            /// @removed
                            public void removedAttempt() {}

                            /// Summary.
                            /// @deprecated Without annotation.
                            public void deprecatedDocOnly() {}
                        }
                    """
                ),
            ),
            testFixture =
                TestFixture(
                    javaLanguageLevel = "25",
                    apiFlags =
                        ApiFlags(
                            listOf(
                                ApiFlag(
                                    "test.pkg.feature",
                                    ApiFlagAction.KEEP,
                                    isExported = true,
                                ),
                            )
                        ),
                ),
        ) {
            // Legacy `@hide` in `///` does not hide items; printing reports UnsupportedDocTag and
            // strips `@hide`.
            val hidden = codebase.assertClass("test.pkg.HiddenAttempt")
            assertFalse(hidden.documentation?.isHidden == true, "HiddenAttempt.isHidden")
            assertFalse(
                hidden.documentation?.hasBlockTagOfType("hide") == true,
                "HiddenAttempt.hasBlockTagOfType(hide)",
            )
            hidden.assertPrintedDocumentation(
                expectedOutput = "/** Summary. */",
                message = "HiddenAttempt",
            )

            // `@Deprecated` + `/// @deprecated` marks the item deprecated and prints `@deprecated`.
            val tagged = codebase.assertClass("test.pkg.Tagged")
            tagged.selectedApi
            assertTrue(tagged.originallyDeprecated, "Tagged.originallyDeprecated")
            tagged.assertPrintedDocumentation(
                expectedOutput =
                    """
                        /**
                         * <p>Summary.</p>
                         * <p>Enabled <em>feature</em> note.</p>
                         *
                         * @param <T> <strong>type</strong> param
                         * @param x input value
                         * @throws java.lang.IllegalArgumentException if <code>x</code> &lt; 0
                         * @deprecated Use something else.
                         */
                    """,
                message = "tagged",
            )
            assertTrue(tagged.documentation?.hasBlockTagOfType("deprecated") == true, "deprecated")

            // Legacy `@removed` in `///` does not mark items removed; printing reports
            // UnsupportedDocTag and strips `@removed`.
            val removed = tagged.assertMethod("removedAttempt", emptyList())
            assertFalse(removed.documentation?.isRemoved == true, "removedAttempt.isRemoved")
            removed.assertPrintedDocumentation(
                expectedOutput = "/** Summary. */",
                message = "removedAttempt",
            )

            // `/// @deprecated` without `@Deprecated` does not mark the item deprecated (matching
            // `javac` 23+); printing reports DeprecationMismatch and strips `@deprecated`.
            val deprecatedDocOnly = tagged.assertMethod("deprecatedDocOnly", emptyList())
            deprecatedDocOnly.selectedApi
            assertFalse(deprecatedDocOnly.originallyDeprecated, "deprecatedDocOnly")
            assertFalse(
                deprecatedDocOnly.documentation?.isDeprecated == true,
                "deprecatedDocOnly.isDeprecated",
            )
            deprecatedDocOnly.assertPrintedDocumentation(
                expectedOutput = "/** Summary. */",
                message = "deprecatedDocOnly",
            )

            assertAndRemoveReportedIssues(
                """
                    MAIN_SRC/src/test/pkg/HiddenAttempt.java:4:6: error: Use of '@hide' is not supported in Markdown documentation comments [UnsupportedDocTag]
                    MAIN_SRC/src/test/pkg/Tagged.java:18:10: error: Use of '@removed' is not supported in Markdown documentation comments [UnsupportedDocTag]
                    MAIN_SRC/src/test/pkg/Tagged.java:23: error: Method test.pkg.Tagged.deprecatedDocOnly(): @Deprecated annotation (not present) and @deprecated doc tag (present) do not match [DeprecationMismatch]
                """
            )
        }
    }
}
