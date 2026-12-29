/*
 * Copyright (C) 2023 The Android Open Source Project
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

package com.android.tools.metalava.model.testsuite.packageitem

import com.android.tools.lint.checks.infrastructure.TestFiles.source
import com.android.tools.metalava.model.Item
import com.android.tools.metalava.model.provider.Capability
import com.android.tools.metalava.model.provider.InputFormat
import com.android.tools.metalava.model.source.PackageFilter
import com.android.tools.metalava.model.testing.RequiresCapabilities
import com.android.tools.metalava.model.testing.SupportedInputFormats
import com.android.tools.metalava.model.testsuite.BaseModelTest
import com.android.tools.metalava.testing.KnownSourceFiles
import com.android.tools.metalava.testing.TestFileCache
import com.android.tools.metalava.testing.TestFileCacheRule
import com.android.tools.metalava.testing.cacheIn
import com.android.tools.metalava.testing.html
import com.android.tools.metalava.testing.jarFromSources
import com.android.tools.metalava.testing.java
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import org.junit.ClassRule
import org.junit.Test

@SupportedInputFormats(InputFormat.SIGNATURE, InputFormat.JAVA)
class CommonPackageItemTest : BaseModelTest() {
    companion object {
        /** Create a [TestFileCache] whose lifespan encompasses all the tests in this class. */
        @ClassRule @JvmField val testFileCacheRule = TestFileCacheRule()

        private val otherJarFile =
            jarFromSources(
                    "other-package.jar",
                    java(
                        """
                            @PkgAnno
                            package other.pkg;
                        """
                    ),
                    java(
                        """
                            package other.pkg;
                            import java.lang.annotation.Retention;
                            import java.lang.annotation.RetentionPolicy;
                            /** Annotation comment. */
                            @Retention(RetentionPolicy.RUNTIME)
                            public @interface PkgAnno {
                            }
                        """
                    ),
                )
                .cacheIn(testFileCacheRule)

        /** Jar containing annotations used in `package-info` tests. */
        private val packageInfoAnnotationsJar =
            jarFromSources(
                    "package-info-annotations.jar",
                    java(
                        """
                            package test.anno;
                            import java.lang.annotation.Retention;
                            import java.lang.annotation.RetentionPolicy;
                            @Retention(RetentionPolicy.CLASS)
                            public @interface ClassRetentionAnno {
                                enum Scope { ONE, TWO }
                                Scope[] value();
                            }
                        """
                    ),
                    java(
                        """
                            package test.anno;
                            import java.lang.annotation.Retention;
                            import java.lang.annotation.RetentionPolicy;
                            @Retention(RetentionPolicy.RUNTIME)
                            public @interface SourceAnno {
                            }
                        """
                    ),
                    java(
                        """
                            package test.anno;
                            import java.lang.annotation.Retention;
                            import java.lang.annotation.RetentionPolicy;
                            @Retention(RetentionPolicy.RUNTIME)
                            public @interface ClassAnno {
                            }
                        """
                    ),
                    java(
                        """
                            package test.anno;
                            import java.lang.annotation.Retention;
                            import java.lang.annotation.RetentionPolicy;
                            @Retention(RetentionPolicy.RUNTIME)
                            public @interface FirstAnno {
                            }
                        """
                    ),
                    java(
                        """
                            package test.anno;
                            import java.lang.annotation.Retention;
                            import java.lang.annotation.RetentionPolicy;
                            @Retention(RetentionPolicy.RUNTIME)
                            public @interface SecondAnno {
                            }
                        """
                    ),
                )
                .cacheIn(testFileCacheRule)

        /** Jar with `test.pkg/package-info.class` annotated with `@ClassRetentionAnno`. */
        private val testPkgClassRetentionJar =
            jarFromSources(
                    "test-pkg-class-retention.jar",
                    java(
                        """
                            @ClassRetentionAnno(Scope.ONE)
                            package test.pkg;
                            import test.anno.ClassRetentionAnno;
                            import test.anno.ClassRetentionAnno.Scope;
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            public class Foo {}
                        """
                    ),
                    classPath = listOf(packageInfoAnnotationsJar),
                )
                .cacheIn(testFileCacheRule)

        /** Jar with `test.pkg/package-info.class` annotated with `@ClassAnno`. */
        private val testPkgClassAnnoJar =
            jarFromSources(
                    "test-pkg-class-anno.jar",
                    java(
                        """
                            @test.anno.ClassAnno
                            package test.pkg;
                        """
                    ),
                    classPath = listOf(packageInfoAnnotationsJar),
                )
                .cacheIn(testFileCacheRule)

        /** First jar with `other.pkg/package-info.class` annotated with `@FirstAnno`. */
        private val otherPkgFirstJar =
            jarFromSources(
                    "other-pkg-first.jar",
                    java(
                        """
                            @test.anno.FirstAnno
                            package other.pkg;
                        """
                    ),
                    java(
                        """
                            package other.pkg;
                            public class Other {}
                        """
                    ),
                    classPath = listOf(packageInfoAnnotationsJar),
                )
                .cacheIn(testFileCacheRule)

        /** Second jar with `other.pkg/package-info.class` annotated with `@SecondAnno`. */
        private val otherPkgSecondJar =
            jarFromSources(
                    "other-pkg-second.jar",
                    java(
                        """
                            @test.anno.SecondAnno
                            package other.pkg;
                        """
                    ),
                    java(
                        """
                            package other.pkg;
                            public class Other {}
                        """
                    ),
                    classPath = listOf(packageInfoAnnotationsJar),
                )
                .cacheIn(testFileCacheRule)
    }

    @RequiresCapabilities(Capability.HIDDEN_ITEMS)
    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test @hide in package html`() {
        runSourceCodebaseTest(
            inputSet(
                html(
                    "src/test/pkg/package.html",
                    """
                        <HTML>
                        <BODY>
                        @hide
                        </BODY>
                        </HTML>
                    """
                        .trimIndent(),
                ),
                java(
                    """
                        package test.pkg;

                        public class Foo {}
                    """
                ),
            ),
        ) {
            val packageItem = codebase.assertPackage("test.pkg")
            packageItem.assertItemApiVariants("ApiVariantSet[]")
        }
    }

    @RequiresCapabilities(Capability.HIDDEN_ITEMS)
    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test @hide in package info processed first`() {
        runSourceCodebaseTest(
            inputSet(
                java(
                    """
                        /**
                         * @hide
                         */
                        package test.pkg;
                    """
                ),
                java(
                    """
                        package test.pkg;

                        public class Foo {}
                    """
                ),
            ),
        ) {
            val packageItem = codebase.assertPackage("test.pkg")
            packageItem.assertItemApiVariants("ApiVariantSet[]")
        }
    }

    @RequiresCapabilities(Capability.HIDDEN_ITEMS)
    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test @hide in package info processed last`() {
        runSourceCodebaseTest(
            inputSet(
                java(
                    """
                        package test.pkg;

                        public class Foo {}
                    """
                ),
                java(
                    """
                        /**
                         * @hide
                         */
                        package test.pkg;
                    """
                ),
            ),
        ) {
            val packageItem = codebase.assertPackage("test.pkg")
            packageItem.assertItemApiVariants("ApiVariantSet[]")
        }
    }

    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test nullability annotation in package info`() {
        runSourceCodebaseTest(
            inputSet(
                KnownSourceFiles.androidxNonNullJavaSource,
                java(
                    """
                        @androidx.annotation.NonNull
                        package test.pkg;
                    """
                ),
                java(
                    """
                        package test.pkg;

                        public class Foo {}
                    """
                ),
            ),
        ) {
            val packageItem = codebase.assertPackage("test.pkg")
            assertEquals(
                "@androidx.annotation.NonNull",
                packageItem.modifiers.annotations.single().toString()
            )
        }
    }

    private fun dumpPackageContainment(start: Item): String {
        return buildString {
            val packageContainment = generateSequence(start) { it.containingPackage }
            for (item in packageContainment) {
                if (isNotEmpty()) append("-> ")
                append(item.describe())
                append("\n")
            }
        }
    }

    @Test
    fun `Test package containment`() {
        runCodebaseTest(
            signature(
                """
                    // Signature format: 2.0
                    package java.lang.invoke.mine {
                        public class Foo {
                        }
                    }
                """
            ),
            java(
                """
                    package java.lang.invoke.mine;

                    public class Foo {
                    }
                """
            ),
        ) {
            val classItem = codebase.assertClass("java.lang.invoke.mine.Foo")

            assertEquals(
                """
                    class java.lang.invoke.mine.Foo
                    -> package java.lang.invoke.mine
                    -> package java.lang.invoke
                    -> package java.lang
                    -> package java
                    -> package <root>
                """
                    .trimIndent(),
                dumpPackageContainment(classItem).trim()
            )
        }
    }

    @SupportedInputFormats(InputFormat.SIGNATURE)
    @Test
    fun `Test package location - signature`() {
        runCodebaseTest(
            signature(
                """
                    // Signature format: 2.0
                    package test.pkg {
                        public class Foo {
                        }
                    }
                """
            ),
        ) {
            val packageItem = codebase.assertPackage("test.pkg")
            val packageLocation = packageItem.fileLocation.toString()

            assertEquals("MAIN_SRC/api.txt:2", removeTestSpecificDirectories(packageLocation))

            // A signature package has no corresponding source file.
            assertNull(packageItem.sourceFile)
        }
    }

    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test package location - package-info`() {
        runCodebaseTest(
            inputSet(
                java(
                    """
                        package test.pkg;

                        public class Foo {
                        }
                    """
                ),
                java(
                    """
                        /** Some text. */
                        package test.pkg;
                    """
                ),
            ),
        ) {
            val packageItem = codebase.assertPackage("test.pkg")
            val packageLocation = packageItem.fileLocation.toString()

            assertEquals(
                "MAIN_SRC/src/test/pkg/package-info.java",
                removeTestSpecificDirectories(packageLocation)
            )

            // A package with a package-info.java file has a source file.
            val sourceFile = assertNotNull(packageItem.sourceFile)
            assertEquals(packageLocation, sourceFile.fileLocation.toString())
        }
    }

    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test package documentation (package-info) without header comment`() {
        runCodebaseTest(
            inputSet(
                java(
                    """
                        package test.pkg;

                        public class Foo {
                        }
                    """
                ),
                java(
                    """
                        /** Some text. */
                        package test.pkg;
                    """
                ),
            ),
        ) {
            val packageItem = codebase.assertPackage("test.pkg")
            packageItem.assertPrintedDocumentation(expectedOutput = "/** Some text. */")
        }
    }

    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test package documentation (package-info) with header comment`() {
        runCodebaseTest(
            inputSet(
                java(
                    """
                        package test.pkg;

                        public class Foo {
                        }
                    """
                ),
                java(
                    """
                        /* Header comment */

                        /** Package comment. */
                        package test.pkg;
                    """
                ),
            ),
        ) {
            val packageItem = codebase.assertPackage("test.pkg")
            packageItem.assertPrintedDocumentation(expectedOutput = "/** Package comment. */")
        }
    }

    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test package location - package-html`() {
        runCodebaseTest(
            inputSet(
                java(
                    """
                        package test.pkg;

                        public class Foo {
                        }
                    """
                ),
                html(
                    "src/test/pkg/package.html",
                    """
                        <HTML>
                        <BODY>
                        Some text.
                        </BODY>
                        </HTML>
                    """
                ),
            ),
        ) {
            val packageItem = codebase.assertPackage("test.pkg")
            val packageLocation = packageItem.fileLocation.toString()

            assertEquals(
                "MAIN_SRC/src/test/pkg/package.html",
                removeTestSpecificDirectories(packageLocation)
            )

            // A package with a package.html file has no corresponding source file.
            assertNull(packageItem.sourceFile)
        }
    }

    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test package documentation - package-html`() {
        runCodebaseTest(
            inputSet(
                java(
                    """
                        package test.pkg;

                        public class Foo {
                        }
                    """
                ),
                html(
                    "src/test/pkg/package.html",
                    """
                        <HTML>
                        <BODY>
                        Some text.
                        </BODY>
                        </HTML>
                    """
                ),
            ),
        ) {
            val packageItem = codebase.assertPackage("test.pkg")

            packageItem.assertPrintedDocumentation(expectedOutput = "/** Some text. */")
        }
    }

    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test invalid package - package-html`() {
        runCodebaseTest(
            inputSet(
                java(
                    """
                        package test.pkg;

                        public class Foo {
                        }
                    """
                ),
                sourcePathFiles =
                    listOf(
                        html(
                            "src/other/pkg/package.html",
                            """
                                <HTML>
                                <BODY>
                                Some text.
                                </BODY>
                                </HTML>
                            """
                        ),
                    ),
            ),
        ) {
            val packageItem = codebase.findPackage("other.pkg")
            assertNull(packageItem)
        }
    }

    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test package documentation - overview-html`() {
        runCodebaseTest(
            inputSet(
                java(
                    """
                        package test.pkg;

                        public class Foo {
                        }
                    """
                ),
                html(
                    "src/test/pkg/overview.html",
                    """
                        <HTML>
                        <BODY>
                        Overview.
                        </BODY>
                        </HTML>
                    """
                ),
            ),
        ) {
            val packageItem = codebase.assertPackage("test.pkg")

            assertEquals(
                """
                    <HTML>
                    <BODY>
                    Overview.
                    </BODY>
                    </HTML>
                """
                    .trimIndent(),
                packageItem.overviewDocumentation?.content?.trim(),
            )
        }
    }

    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test mismatching between package and directory`() {
        runCodebaseTest(
            java(
                "src/test/other/Foo.java",
                """
                    package test.pkg;

                    public class Foo {
                    }
                """
            ),
        ) {
            codebase.assertClass("test.pkg.Foo")
            // Make sure that if any errors are reported that they are included in this list of
            // known errors. This is needed because psi produces both errors, but turbine only
            // produces the first error
            assertContains(
                """
                    MAIN_SRC/src/test/other/Foo.java: error: Unable to determine the package name. This usually means that a source file was where the directory does not seem to match the package declaration; we expected the path MAIN_SRC/src/test/other/Foo.java to end with /test/pkg/Foo.java [IoError]
                    MAIN_SRC/src/test/other/Foo.java:3: error: Could not find package test.pkg for class test.pkg.Foo. This is most likely due to a mismatch between the package statement and the directory MAIN_SRC/src/test/other [InvalidPackage]
                """
                    .trimIndent(),
                removeReportedIssues()
            )
        }
    }

    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test documentation on empty packages`() {
        runCodebaseTest(
            inputSet(
                java(
                    """
                        /**
                         * Some documentation.
                         */
                        package test;
                    """
                ),
                java(
                    """
                        package test.pkg;

                        public class Foo {
                        }
                    """
                ),
            ),
        ) {
            val packageItem = codebase.assertPackage("test")
            packageItem.assertPrintedDocumentation(expectedOutput = "/** Some documentation. */")
        }
    }

    @Test
    fun `Test resolving package from jar`() {
        runCodebaseTest(
            java(
                """
                    package test.pkg;

                    public class Foo {
                    }
                """
            ),
            signature(
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class Test {
                        ctor public Test();
                      }
                    }
                """
            ),
            testFixture =
                TestFixture(
                    additionalClassPath = listOf(otherJarFile.toFile()),
                ),
        ) {
            val packageItem = codebase.assertResolvedPackage("other.pkg")

            assertEquals(
                "ModifierList(flags = [public], annotations = [@other.pkg.PkgAnno])",
                packageItem.modifiers.toString()
            )
        }
    }

    @RequiresCapabilities(Capability.PACKAGE_HTML_FILES)
    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test conflicting comments in package-info java and package html`() {
        runCodebaseTest(
            inputSet(
                java(
                    """
                        /**
                         * A package comment.
                         */
                        package test.pkg;
                    """
                ),
                source(
                        "src/test/pkg/package.html",
                        """
                        <!DOCTYPE HTML PUBLIC "-//W3C//DTD HTML 3.2 Final//EN">
                        <html>
                        <body bgcolor="white">
                        An HTML package comment
                        </BODY>
                        </html>
                    """
                    )
                    .indented(),
            ),
        ) {
            val testPackage = codebase.assertPackage("test.pkg")

            testPackage.assertPrintedDocumentation(expectedOutput = "/** A package comment. */\n")

            assertAndRemoveReportedIssues(
                expectedIssues =
                    """
                        MAIN_SRC/src/test/pkg/package-info.java: warning: It is illegal to provide both a package-info.java file and a package.html file for the same package [BothPackageInfoAndHtml]
                    """
            )
        }
    }

    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test overlapping source path dirs`() {
        // Tests what happens when the source path contains overlapping source roots.
        runCodebaseTest(
            inputSet(
                // Adds TEST-ROOT/src/a-really-long-dir-name on the source path.
                java(
                    "a-really-long-dir-name/test/pkg/Test.java",
                    """
                        package test.pkg;
                        public class Test {}
                    """
                ),
                // Adds TEST-ROOT/src/a-really-long-dir-name/shorter-dir-name on the source path.
                java(
                    "a-really-long-dir-name/shorter-dir-name/other/pkg/Other.java",
                    """
                        package other.pkg;
                        public class Other {}
                    """
                ),
                // Should be treated as being relative to the containing directory with the longest
                // path, i.e. `TEST-ROOT/src/a-really-long-dir-name/shorter-dir-name` and so be
                // applicable to the `other` package.
                html(
                    "a-really-long-dir-name/shorter-dir-name/other/package.html",
                    """
                        <HTML>
                        <BODY>
                        Some text
                        </BODY>
                        </HTML>
                    """
                ),
            )
        ) {
            val packageItem = codebase.assertPackage("other")

            packageItem.assertPrintedDocumentation(expectedOutput = "/** Some text */")
        }
    }

    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test INVALID_SOURCES is reported for package html outside source roots`() {
        runSourceCodebaseTest(
            inputSet(
                java(
                    """
                        package test.pkg;
                        public class Test {}
                    """
                ),
                html(
                    "outside/package.html",
                    """
                        <HTML>
                        <BODY>
                        Summary.
                        </BODY>
                        </HTML>
                    """
                ),
            ),
        ) {
            assertAndRemoveReportedIssues(
                expectedIssues =
                    """
                        MAIN_SRC/outside/package.html: error: Could not find source root for MAIN_SRC/outside/package.html [InvalidSources]
                    """,
            )
        }
    }

    @RequiresCapabilities(Capability.PACKAGE_HTML_FILES)
    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test package html in excluded package`() {
        runCodebaseTest(
            inputSet(
                java(
                    """
                        package test.pkg;
                        import test.referenced.Referenced;
                        public class Foo extends Referenced {}
                    """
                ),
                java(
                    """
                        package test.referenced;
                        public class Referenced {}
                    """
                ),
                html(
                    "src/test/referenced/package.html",
                    """
                        <HTML>
                        <BODY>
                        Referenced package doc.
                        </BODY>
                        </HTML>
                    """
                ),
                java(
                    """
                        /** Excluded package info. */
                        package test.unreferenced;
                    """
                ),
                html(
                    "src/test/unreferenced/package.html",
                    """
                        <HTML>
                        <BODY>
                        Unreferenced package doc.
                        </BODY>
                        </HTML>
                    """
                ),
            ),
            testFixture =
                TestFixture(
                    apiPackages = PackageFilter.parse("test.pkg"),
                ),
        ) {
            // Unreferenced excluded package with package.html (and conflicting package-info.java)
            // should not be created and should not report BothPackageInfoAndHtml.
            assertNull(codebase.findPackage("test.unreferenced"))

            // Referenced excluded package created on demand should not receive its package.html
            // documentation.
            val referencedClass = codebase.assertResolvedClass("test.referenced.Referenced")
            val referencedPackage = referencedClass.containingPackage
            referencedPackage.assertPrintedDocumentation(expectedOutput = "")
        }
    }

    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test package-info java and class with same annotation`() {
        runCodebaseTest(
            inputSet(
                java(
                    """
                        /** Package doc. */
                        @ClassRetentionAnno(Scope.ONE)
                        package test.pkg;
                        import test.anno.ClassRetentionAnno;
                        import test.anno.ClassRetentionAnno.Scope;
                    """
                ),
                java(
                    """
                        package test.pkg;

                        public class Foo {}
                    """
                ),
            ),
            testFixture =
                TestFixture(
                    additionalClassPath =
                        listOf(
                            packageInfoAnnotationsJar.toFile(),
                            testPkgClassRetentionJar.toFile(),
                        ),
                ),
        ) {
            val packageItem = codebase.assertPackage("test.pkg")

            assertEquals(
                "ModifierList(flags = [public], annotations = [@test.anno.ClassRetentionAnno({test.anno.ClassRetentionAnno.Scope.ONE})])",
                packageItem.modifiers.toString(),
            )
            packageItem.assertPrintedDocumentation(expectedOutput = "/** Package doc. */")
            assertNotNull(packageItem.sourceFile)
        }
    }

    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test package-info java shadows package-info class with different annotation`() {
        runCodebaseTest(
            inputSet(
                java(
                    """
                        @test.anno.SourceAnno
                        package test.pkg;
                    """
                ),
                java(
                    """
                        package test.pkg;

                        public class Foo {}
                    """
                ),
            ),
            testFixture =
                TestFixture(
                    additionalClassPath =
                        listOf(
                            packageInfoAnnotationsJar.toFile(),
                            testPkgClassAnnoJar.toFile(),
                        ),
                ),
        ) {
            val packageItem = codebase.assertPackage("test.pkg")

            assertEquals(
                "ModifierList(flags = [public], annotations = [@test.anno.SourceAnno])",
                packageItem.modifiers.toString(),
            )
            assertNotNull(packageItem.sourceFile)
        }
    }

    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test unannotated package-info java shadows annotated package-info class`() {
        runCodebaseTest(
            inputSet(
                java(
                    """
                        /** Package doc. */
                        package test.pkg;
                    """
                ),
                java(
                    """
                        package test.pkg;

                        public class Foo {}
                    """
                ),
            ),
            testFixture =
                TestFixture(
                    additionalClassPath =
                        listOf(
                            packageInfoAnnotationsJar.toFile(),
                            testPkgClassAnnoJar.toFile(),
                        ),
                ),
        ) {
            val packageItem = codebase.assertPackage("test.pkg")

            assertEquals(
                "ModifierList(flags = [public], annotations = [])",
                packageItem.modifiers.toString(),
            )
            packageItem.assertPrintedDocumentation(expectedOutput = "/** Package doc. */")
            assertNotNull(packageItem.sourceFile)
        }
    }

    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test package-info java on source path shadows package-info class`() {
        runCodebaseTest(
            inputSet(
                java(
                    """
                        package test.pkg;

                        public class Foo extends other.pkg.Other {}
                    """
                ),
                sourcePathFiles =
                    listOf(
                        java(
                            """
                                @test.anno.SourceAnno
                                package other.pkg;
                            """
                        ),
                        java(
                            """
                                package other.pkg;

                                public class Other {}
                            """
                        ),
                    ),
            ),
            testFixture =
                TestFixture(
                    additionalClassPath =
                        listOf(
                            packageInfoAnnotationsJar.toFile(),
                            otherPkgFirstJar.toFile(),
                        ),
                ),
        ) {
            val packageItem = codebase.assertResolvedPackage("other.pkg")

            assertEquals(
                "ModifierList(flags = [public], annotations = [@test.anno.SourceAnno])",
                packageItem.modifiers.toString(),
            )
            assertNotNull(packageItem.sourceFile)
        }
    }

    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test package-info class used when no package-info java`() {
        runCodebaseTest(
            inputSet(
                java(
                    """
                        package test.pkg;

                        public class Foo {}
                    """
                ),
            ),
            testFixture =
                TestFixture(
                    additionalClassPath =
                        listOf(
                            packageInfoAnnotationsJar.toFile(),
                            testPkgClassAnnoJar.toFile(),
                        ),
                ),
        ) {
            val packageItem = codebase.assertPackage("test.pkg")

            assertEquals(
                "ModifierList(flags = [public], annotations = [@test.anno.ClassAnno])",
                packageItem.modifiers.toString(),
            )
            assertNull(packageItem.sourceFile)
        }
    }

    @RequiresCapabilities(Capability.PACKAGE_HTML_FILES)
    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test package-info class with package html`() {
        runCodebaseTest(
            inputSet(
                java(
                    """
                        package test.pkg;

                        public class Foo {}
                    """
                ),
                html(
                    "src/test/pkg/package.html",
                    """
                        <HTML>
                        <BODY>
                        Package HTML doc.
                        </BODY>
                        </HTML>
                    """
                ),
            ),
            testFixture =
                TestFixture(
                    additionalClassPath =
                        listOf(
                            packageInfoAnnotationsJar.toFile(),
                            testPkgClassAnnoJar.toFile(),
                        ),
                ),
        ) {
            val packageItem = codebase.assertPackage("test.pkg")

            assertEquals(
                "ModifierList(flags = [public], annotations = [@test.anno.ClassAnno])",
                packageItem.modifiers.toString(),
            )
            packageItem.assertPrintedDocumentation(expectedOutput = "/** Package HTML doc. */")
            assertNull(packageItem.sourceFile)
        }
    }

    @Test
    fun `Test resolving package from multiple jars`() {
        runCodebaseTest(
            java(
                """
                    package test.pkg;

                    public class Foo {}
                """
            ),
            signature(
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class Foo {
                        ctor public Foo();
                      }
                    }
                """
            ),
            testFixture =
                TestFixture(
                    additionalClassPath =
                        listOf(
                            packageInfoAnnotationsJar.toFile(),
                            otherPkgFirstJar.toFile(),
                            otherPkgSecondJar.toFile(),
                        ),
                ),
        ) {
            val packageItem = codebase.assertResolvedPackage("other.pkg")

            assertEquals(
                "ModifierList(flags = [public], annotations = [@test.anno.FirstAnno])",
                packageItem.modifiers.toString(),
            )
            assertNull(packageItem.sourceFile)
        }
    }

    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `Test package-info class in multiple jars for source package`() {
        runCodebaseTest(
            inputSet(
                java(
                    """
                        package other.pkg;

                        public class SourceClass {}
                    """
                ),
            ),
            testFixture =
                TestFixture(
                    additionalClassPath =
                        listOf(
                            packageInfoAnnotationsJar.toFile(),
                            otherPkgFirstJar.toFile(),
                            otherPkgSecondJar.toFile(),
                        ),
                ),
        ) {
            val packageItem = codebase.assertPackage("other.pkg")

            assertEquals(
                "ModifierList(flags = [public], annotations = [@test.anno.FirstAnno])",
                packageItem.modifiers.toString(),
            )
            assertNull(packageItem.sourceFile)
        }
    }
}
