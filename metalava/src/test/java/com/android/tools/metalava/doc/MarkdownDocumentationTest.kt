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

package com.android.tools.metalava.doc

import com.android.tools.metalava.AndroidApiCheckIssues
import com.android.tools.metalava.DriverTest
import com.android.tools.metalava.intDefAnnotationSource
import com.android.tools.metalava.nonNullSource
import com.android.tools.metalava.nullableSource
import com.android.tools.metalava.requiresPermissionSource
import com.android.tools.metalava.testing.java
import org.junit.Test

/** End-to-end tests for JEP 467 `///` Markdown documentation comments in Metalava. */
class MarkdownDocumentationTest : DriverTest() {
    @Test
    fun `Test Markdown doc stubs generation with Java 23`() {
        check(
            javaLanguageLevel = "23",
            docStubs = true,
            checkCompilation = true,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            public class Helper {}
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            /// # Overview
                            ///
                            /// Uses [Helper], [the *helper*][Helper], and [String#copyValueOf(char\[\])].
                            ///
                            /// | Col | Value |
                            /// | :--- | ---: |
                            /// | `a|b` | 1 |
                            ///
                            /// ```java
                            /// @Override
                            /// public String toString() {
                            ///     /* comment */
                            ///     return "ok";
                            /// }
                            /// ```
                            public class Sample {
                                /// # Usage
                                ///
                                /// Computes e.g. a result for `x`.
                                ///
                                /// @param x **positive** value
                                /// @return the computed value
                                /// @throws IllegalArgumentException if `x` < 0
                                public int compute(int x) {
                                    return x;
                                }
                            }
                        """
                    ),
                ),
            // TODO(b/591714134): Enable Java 23+ Markdown doc comments in PSI and Turbine so
            // `///` comments are converted to comment-safe HTML Javadoc in doc stubs.
            expectedStubFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class Helper {
                            public Helper() { throw new RuntimeException("Stub!"); }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class Sample {
                            public Sample() { throw new RuntimeException("Stub!"); }
                            public int compute(int x) { throw new RuntimeException("Stub!"); }
                            }
                        """
                    ),
                ),
        )
    }

    @Test
    fun `Test cross-format annotation documentation composition`() {
        check(
            javaLanguageLevel = "23",
            docStubs = true,
            checkCompilation = true,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import java.lang.annotation.Retention;
                            import java.lang.annotation.RetentionPolicy;

                            /**
                             * @classDoc Javadoc class note
                             * @memberDoc Javadoc member note
                             * @paramDoc Javadoc param note
                             * @returnDoc Javadoc return note
                             * @hide
                             */
                            @Retention(RetentionPolicy.SOURCE)
                            public @interface TraditionalDocAnno {}
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import java.lang.annotation.Retention;
                            import java.lang.annotation.RetentionPolicy;

                            /// @classDoc Markdown *class* note
                            /// @memberDoc Markdown *member* note
                            /// @paramDoc Markdown *param* note
                            /// @returnDoc Markdown *return* note
                            @Retention(RetentionPolicy.SOURCE)
                            @interface MarkdownDocAnno {}
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            /** Traditional class summary */
                            @MarkdownDocAnno
                            public class TraditionalTarget {
                                /**
                                 * Traditional method summary
                                 * @param p traditional param
                                 * @return traditional return
                                 */
                                @MarkdownDocAnno
                                public int method(@MarkdownDocAnno int p) {
                                    return p;
                                }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            /// Markdown *class* summary
                            @TraditionalDocAnno
                            @MarkdownDocAnno
                            public class MarkdownTarget {
                                /// Markdown *method* summary
                                /// @param p markdown `param`
                                /// @return markdown `return`
                                @TraditionalDocAnno
                                @MarkdownDocAnno
                                public int method(@TraditionalDocAnno @MarkdownDocAnno int p) {
                                    return p;
                                }
                            }
                        """
                    ),
                ),
            // TODO(b/591714134): Enable Java 23+ Markdown doc comments so `@MarkdownDocAnno` and
            // `MarkdownTarget` `///` comments compose with traditional Javadoc comments.
            expectedStubFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            /** Traditional class summary */
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class TraditionalTarget {
                            public TraditionalTarget() { throw new RuntimeException("Stub!"); }
                            /**
                             * Traditional method summary
                             *
                             * @param p traditional param
                             * @return traditional return
                             */
                            public int method(int p) { throw new RuntimeException("Stub!"); }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            /** Javadoc class note */
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class MarkdownTarget {
                            public MarkdownTarget() { throw new RuntimeException("Stub!"); }
                            /**
                             * Javadoc member note
                             *
                             * @param p Javadoc param note
                             * @return Javadoc return note
                             */
                            public int method(int p) { throw new RuntimeException("Stub!"); }
                            }
                        """
                    ),
                ),
        )
    }

    @Test
    fun `Test DocAnalyzer enhancements with Markdown comments`() {
        check(
            javaLanguageLevel = "23",
            docStubs = true,
            checkCompilation = false,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package android;

                            public class Manifest {
                                public static final class permission {
                                    public static final String CAMERA = "android.permission.CAMERA";
                                }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.Manifest;
                            import android.annotation.IntDef;
                            import android.annotation.NonNull;
                            import android.annotation.Nullable;
                            import android.annotation.RequiresPermission;
                            import java.lang.annotation.Retention;
                            import java.lang.annotation.RetentionPolicy;

                            public class Enhanced {
                                public static final int MODE_A = 0;
                                public static final int MODE_B = 1;

                                @IntDef({MODE_A, MODE_B})
                                @Retention(RetentionPolicy.SOURCE)
                                private @interface Mode {}

                                /// Captures a frame or returns `null` when unavailable.
                                ///
                                /// @param mode the capture mode
                                /// @param tag non-empty tag
                                @RequiresPermission(Manifest.permission.CAMERA)
                                @Nullable
                                public String capture(@Mode int mode, @NonNull String tag) {
                                    return null;
                                }
                            }
                        """
                    ),
                    intDefAnnotationSource,
                    nonNullSource,
                    nullableSource,
                    requiresPermissionSource,
                ),
            // TODO(b/591714134): Enable Java 23+ Markdown doc comments so `DocAnalyzer` enhances
            // `///` comments rather than generating docs from scratch.
            expectedStubFiles =
                arrayOf(
                    java(
                        """
                            package android;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class Manifest {
                            public Manifest() { throw new RuntimeException("Stub!"); }
                            public static final class permission {
                            public permission() { throw new RuntimeException("Stub!"); }
                            public static final java.lang.String CAMERA = "android.permission.CAMERA";
                            }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class Enhanced {
                            public Enhanced() { throw new RuntimeException("Stub!"); }
                            /**
                             * Requires {@link android.Manifest.permission#CAMERA}
                             *
                             * @param mode Value is one of the following:
                             * <ul>
                             *   <li>{@link #MODE_A}</li>
                             *   <li>{@link #MODE_B}</li>
                             * </ul>
                             * @param tag This value must never be {@code null}.
                             * @return This value may be {@code null}.
                             */
                            @androidx.annotation.Nullable
                            public java.lang.String capture(int mode, @androidx.annotation.NonNull java.lang.String tag) { throw new RuntimeException("Stub!"); }
                            public static final int MODE_A = 0;
                            public static final int MODE_B = 1;
                            }
                        """
                    ),
                ),
        )
    }

    @Test
    fun `Test AndroidApiChecks on Markdown comments`() {
        check(
            javaLanguageLevel = "23",
            extraArguments =
                warningIssues(
                    AndroidApiCheckIssues.INVALID_PARAM_OR_RETURN,
                    AndroidApiCheckIssues.NULLABLE,
                    AndroidApiCheckIssues.INT_DEF,
                ),
            // TODO(b/591714134): Enable Java 23+ Markdown doc comments so `AndroidApiChecks`
            // inspects `///` documentation and reports Todo, Nullable, RequiresPermission, IntDef,
            // and InvalidParamOrReturn issues.
            expectedIssues = "",
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package android;

                            public class Manifest {
                                public static final class permission {
                                    public static final String CAMERA = "android.permission.CAMERA";
                                }
                            }
                        """
                    ),
                    java(
                        """
                            package android.pkg;

                            import android.Manifest;
                            import android.annotation.Nullable;

                            /// TODO: Finish documenting this class.
                            public class Checks {
                                public static final int STYLE_NORMAL = 0;

                                /// Requires [android.Manifest.permission#CAMERA].
                                ///
                                /// @param badParam Uppercase bad (parens).
                                /// @return may be `null`
                                public String checkBad(int badParam) {
                                    return null;
                                }

                                /// Sets mode.
                                ///
                                /// @param mode one of `STYLE_NORMAL`
                                public void missingIntDef(int mode) {}

                                /// Good summary referencing [Checks#checkBad(int)] and [java.lang.String].
                                ///
                                /// @param good value from [Checks#checkBad(int)] or [java.lang.String]
                                /// @return formatted [java.lang.String] result
                                @Nullable
                                public String checkGood(int good) {
                                    return null;
                                }
                            }
                        """
                    ),
                    nullableSource,
                ),
        )
    }

    @Test
    fun `Test Deprecated and inheritDoc detection in Markdown comments`() {
        check(
            javaLanguageLevel = "23",
            // TODO(b/591714134): Enable Java 23+ Markdown doc comments so `@deprecated` and
            // `{@inheritDoc}` inside `///` comments satisfy DeprecationMismatch checks.
            expectedIssues =
                """
                    src/test/pkg/DepTest.java:8: error: Method test.pkg.DepTest.matchingTag(): @Deprecated annotation (present) and @deprecated doc tag (not present) do not match [DeprecationMismatch]
                    src/test/pkg/DepTest.java:12: error: Method test.pkg.DepTest.missingTag(): @Deprecated annotation (present) and @deprecated doc tag (not present) do not match [DeprecationMismatch]
                    src/test/pkg/DepTest.java:17: error: Method test.pkg.DepTest.Base.overrideInherit(): @Deprecated annotation (present) and @deprecated doc tag (not present) do not match [DeprecationMismatch]
                    src/test/pkg/DepTest.java:21: error: Method test.pkg.DepTest.Base.overrideCodeOnly(): @Deprecated annotation (present) and @deprecated doc tag (not present) do not match [DeprecationMismatch]
                    src/test/pkg/DepTest.java:28: error: Method test.pkg.DepTest.Sub.overrideInherit(): @Deprecated annotation (present) and @deprecated doc tag (not present) do not match [DeprecationMismatch]
                    src/test/pkg/DepTest.java:33: error: Method test.pkg.DepTest.Sub.overrideCodeOnly(): @Deprecated annotation (present) and @deprecated doc tag (not present) do not match [DeprecationMismatch]
                """,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            public class DepTest {
                                /// Matches annotation.
                                ///
                                /// @deprecated Use something else.
                                @Deprecated
                                public void matchingTag() {}

                                /// Missing deprecated tag.
                                @Deprecated
                                public void missingTag() {}

                                public static class Base {
                                    /// @deprecated Replaced in subclass.
                                    @Deprecated
                                    public void overrideInherit() {}

                                    /// @deprecated Replaced in subclass.
                                    @Deprecated
                                    public void overrideCodeOnly() {}
                                }

                                public static class Sub extends Base {
                                    /// {@inheritDoc}
                                    @Deprecated
                                    @Override
                                    public void overrideInherit() {}

                                    /// Mentions `{@inheritDoc}` only in code span.
                                    @Deprecated
                                    @Override
                                    public void overrideCodeOnly() {}
                                }
                            }
                        """
                    ),
                ),
        )
    }

    @Test
    fun `Test apiSince enhancement on Markdown comments`() {
        check(
            javaLanguageLevel = "23",
            docStubs = true,
            checkCompilation = true,
            applyApiLevelsXml =
                """
                    <?xml version="1.0" encoding="utf-8"?>
                    <api version="3">
                        <class name="test/pkg/Versioned" since="35">
                            <extends name="java/lang/Object"/>
                            <method name="&lt;init&gt;()V"/>
                            <method name="feature()V" since="36"/>
                        </class>
                    </api>
                """,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            /// Versioned *API* class.
                            public class Versioned {
                                /// Added in API 36.
                                public void feature() {}
                            }
                        """
                    ),
                ),
            // TODO(b/591714134): Enable Java 23+ Markdown doc comments so `@apiSince` appends to
            // the converted `///` documentation.
            expectedStubFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            /** @apiSince 35 */
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class Versioned {
                            public Versioned() { throw new RuntimeException("Stub!"); }
                            /** @apiSince 36 */
                            public void feature() { throw new RuntimeException("Stub!"); }
                            }
                        """
                    ),
                ),
        )
    }

    @Test
    fun `Test Java below 23 doc stubs ignores triple-slash comments`() {
        check(
            javaLanguageLevel = "21",
            docStubs = true,
            checkCompilation = true,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            /// Ignored on Java 21
                            public class Legacy {
                                /** Traditional doc */
                                public void method() {}
                            }
                        """
                    ),
                ),
            expectedStubFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class Legacy {
                            public Legacy() { throw new RuntimeException("Stub!"); }
                            /** Traditional doc */
                            public void method() { throw new RuntimeException("Stub!"); }
                            }
                        """
                    ),
                ),
        )
    }

    @Test
    fun `Test Markdown surface tags and doc-only deprecated ignored on api run and reported on doc stubs`() {
        val source =
            java(
                """
                    package test.pkg;

                    /// Summary.
                    /// @hide
                    public class SurfaceAndDep {
                        /// Removed summary.
                        /// @removed
                        public void removedAttempt() {}

                        /// Doc-only summary.
                        /// @doconly
                        public void docOnlyAttempt() {}

                        /// Doc-only deprecation.
                        /// @deprecated Without annotation.
                        public void deprecatedDocOnly() {}

                        /// Proper deprecation.
                        /// @deprecated With annotation.
                        @Deprecated
                        public void deprecatedWithAnnotation() {}
                    }
                """
            )

        check(
            javaLanguageLevel = "23",
            sourceFiles = arrayOf(source),
            // TODO(b/591714134): Enable Java 23+ Markdown doc comments so `/// @deprecated`
            // matches `@Deprecated` on the API run too.
            expectedIssues =
                """
                    src/test/pkg/SurfaceAndDep.java:21: error: Method test.pkg.SurfaceAndDep.deprecatedWithAnnotation(): @Deprecated annotation (present) and @deprecated doc tag (not present) do not match [DeprecationMismatch]
                """,
            expectedApiSignature =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class SurfaceAndDep {
                        ctor public SurfaceAndDep();
                        method public void deprecatedDocOnly();
                        method @Deprecated public void deprecatedWithAnnotation();
                        method public void docOnlyAttempt();
                        method public void removedAttempt();
                      }
                    }
                """,
        )

        // TODO(b/591714134): Enable Java 23+ Markdown doc comments so doc-stub generation parses
        // `///` comments, reports UnsupportedDocTag for `@hide`/`@removed`/`@doconly` and
        // DeprecationMismatch for doc-only `@deprecated`, and emits the converted stubs.
        check(
            javaLanguageLevel = "23",
            docStubs = true,
            checkCompilation = true,
            sourceFiles = arrayOf(source),
            expectedIssues =
                """
                    src/test/pkg/SurfaceAndDep.java:21: error: Method test.pkg.SurfaceAndDep.deprecatedWithAnnotation(): @Deprecated annotation (present) and @deprecated doc tag (not present) do not match [DeprecationMismatch]
                """,
            expectedStubFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class SurfaceAndDep {
                            public SurfaceAndDep() { throw new RuntimeException("Stub!"); }
                            public void deprecatedDocOnly() { throw new RuntimeException("Stub!"); }
                            @Deprecated
                            public void deprecatedWithAnnotation() { throw new RuntimeException("Stub!"); }
                            public void docOnlyAttempt() { throw new RuntimeException("Stub!"); }
                            public void removedAttempt() { throw new RuntimeException("Stub!"); }
                            }
                        """
                    ),
                ),
        )
    }
}
