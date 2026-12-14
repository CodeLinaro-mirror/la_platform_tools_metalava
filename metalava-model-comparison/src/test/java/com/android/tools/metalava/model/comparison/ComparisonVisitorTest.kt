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

package com.android.tools.metalava.model.comparison

import com.android.tools.lint.checks.infrastructure.TestFile
import com.android.tools.metalava.model.Assertions
import com.android.tools.metalava.model.ClassItem
import com.android.tools.metalava.model.Codebase
import com.android.tools.metalava.model.ConstructorItem
import com.android.tools.metalava.model.FieldItem
import com.android.tools.metalava.model.FilterPredicate
import com.android.tools.metalava.model.MethodItem
import com.android.tools.metalava.model.PackageItem
import com.android.tools.metalava.model.PropertyItem
import com.android.tools.metalava.model.SelectableItem
import com.android.tools.metalava.model.TargetLanguage
import com.android.tools.metalava.model.api.surface.ApiSurfacePredicate
import com.android.tools.metalava.model.api.surface.ApiSurfaces
import com.android.tools.metalava.model.api.surface.ApiVariantType
import com.android.tools.metalava.model.multiplatform.MultiplatformCodebase
import com.android.tools.metalava.model.text.ApiFile
import com.android.tools.metalava.model.text.SignatureFile
import com.android.tools.metalava.model.visitors.ApiType
import com.android.tools.metalava.testing.BaseTemporaryFolderOwner
import com.android.tools.metalava.testing.signature
import org.junit.Assert.assertEquals
import org.junit.Test

class ComparisonVisitorTest : BaseTemporaryFolderOwner(), Assertions {
    @Test
    fun `prefer first's real children even when first is only implied`() {
        val newSignatureFiles =
            listOf(
                SignatureFile.fromText(
                    "first.txt",
                    """
                        // Signature format: 2.0
                        package pkg {
                            public class Outer.Inner {
                                method public pkg.TypeInFirst foobar();
                            }
                            public class TypeInFirst {
                            }
                        }
                    """
                ),
                SignatureFile.fromText(
                    "second.txt",
                    """
                        // Signature format: 2.0
                        package pkg {
                            public class Outer {
                            }
                            public class Outer.Inner {
                                method public pkg.TypeInSecond foobar();
                            }
                            public class TypeInSecond {
                            }
                        }
                    """
                ),
            )
        val new =
            MergedCodebase(
                // Parse each signature file on its own.
                newSignatureFiles.map { ApiFile.parseApi(listOf(it)) }
            )

        val oldSignatureFile =
            SignatureFile.fromText(
                "old.txt",
                """
                    // Signature format: 2.0
                    package pkg {
                        public class Outer {
                        }
                        public class Outer.Inner {
                        }
                    }
                """
            )
        val old = MergedCodebase(listOf(ApiFile.parseApi(listOf(oldSignatureFile))))
        var methodType: String? = null
        CodebaseComparator.compare(
            object : ComparisonVisitor() {
                override fun addedMethodItem(new: MethodItem) {
                    methodType = new.type.toSimpleTypeString()
                }
            },
            old,
            new
        )
        assertEquals("pkg.TypeInFirst", methodType)
    }

    @Test
    fun `Test make sure that method with emit=false is ignored during comparison`() {

        fun TestFile.readCodebase(): Codebase {
            val signatureFiles = SignatureFile.fromFiles(toFile())
            return ApiFile.parseApi(signatureFiles, Codebase.Config.NOOP)
        }

        val signatureFile =
            signature(
                "old.txt",
                """
                        // Signature format: 2.0
                        package test.pkg {
                            public class Foo {
                                method public void foo();
                            }
                        }
                    """
            )

        // Create a codebase with a method that has emit = false
        val oldCodebase =
            signatureFile.readCodebase().apply {
                // Mark the method as emit=false
                assertClass("test.pkg.Foo").methods.forEach { it.emit = false }
            }

        // Create an identical codebase except that the method has emit = true, the default.
        val newCodebase = signatureFile.readCodebase()

        // Compare the two.
        val differences = mutableListOf<String>()
        CodebaseComparator.compare(
            object : ComparisonVisitor() {
                override fun compareMethodItems(old: MethodItem, new: MethodItem) {
                    differences += "$old was changed"
                }

                override fun addedMethodItem(new: MethodItem) {
                    differences += "$new was added"
                }

                override fun removedMethodItem(old: MethodItem, from: ClassItem) {
                    differences += "$old was removed"
                }
            },
            oldCodebase,
            newCodebase
        )
        // TODO(b/347885819): The method should be treated as being added not changed.
        assertEquals("method test.pkg.Foo.foo() was changed", differences.joinToString("\n"))
    }

    @Test
    fun `Comparing multiplatform codebases`() {
        fun parseMultiplatform(vararg files: TestFile): MultiplatformCodebase {
            val signatureFiles = SignatureFile.fromFiles(files.map { it.toFile() })
            return ApiFile.parseMultiplatformApi(signatureFiles, Codebase.Config.NOOP)
        }

        val oldCodebase =
            parseMultiplatform(
                signature(
                    "commonMain.txt",
                    """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Common {
                        method public void changed();
                        method public void removed();
                      }
                    }
                    """
                ),
                signature(
                    "androidMain.txt",
                    """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Android {
                      }
                    }
                    """
                ),
            )

        val newCodebase =
            parseMultiplatform(
                signature(
                    "commonMain.txt",
                    """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Common {
                        method public void added();
                        method @test.pkg.Anno public void changed();
                      }
                    }
                    """
                ),
                signature(
                    "nativeMain.txt",
                    """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Native {
                      }
                    }
                    """
                )
            )

        var differences = mutableListOf<String>()
        CodebaseComparator.compareMultiplatform(
            object : ComparisonVisitor() {
                override fun addedCodebase(new: Codebase) {
                    differences += "$new was added"
                }

                override fun removedCodebase(old: Codebase) {
                    differences += "$old was removed"
                }

                override fun compareMethodItems(old: MethodItem, new: MethodItem) {
                    differences += "$old was changed"
                }

                override fun addedMethodItem(new: MethodItem) {
                    differences += "$new was added"
                }

                override fun removedMethodItem(old: MethodItem, from: ClassItem) {
                    differences += "$old was removed"
                }
            },
            old = oldCodebase,
            new = newCodebase,
        )

        assertEquals(
            """
            Codebase for source set androidMain was removed
            Codebase for source set nativeMain was added
            method test.pkg.Common.added() was added
            method test.pkg.Common.changed() was changed
            method test.pkg.Common.removed() was removed
            """
                .trimIndent(),
            differences.sorted().joinToString("\n")
        )
    }

    /**
     * Reads a [Codebase] from a [base] and [current] signature file using [apiSurfaces].
     *
     * The [current] file is treated as the main API surface delta, extending the [base] surface.
     */
    private fun readCodebase(
        apiSurfaces: ApiSurfaces,
        base: TestFile,
        current: TestFile,
    ): Codebase {
        val signatureFiles =
            SignatureFile.fromFiles(
                listOf(base.toFile(), current.toFile()),
                forMainApiSurfacePredicate = { _, file -> file.name.endsWith("-current.txt") },
            )
        return ApiFile.parseApi(
            signatureFiles,
            codebaseConfig = Codebase.Config(apiSurfaces = apiSurfaces),
        )
    }

    @Test
    fun `Test surfaceFilter filters remaining items in old and new`() {
        val apiSurfaces = ApiSurfaces.create(needsBase = true)

        val oldCodebase =
            readCodebase(
                apiSurfaces,
                base =
                    signature(
                        "old-base.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                                public class Bar {
                                    method public void bar();
                                }
                                public class Foo {
                                    method public void bar();
                                    method public void baseMethod();
                                }
                            }
                        """
                    ),
                current =
                    signature(
                        "old-current.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                                public class Bar {
                                    method public void bar();
                                }
                                public class Foo {
                                    method public void bar();
                                }
                            }
                        """
                    ),
            )

        val newCodebase =
            readCodebase(
                apiSurfaces,
                base =
                    signature(
                        "new-base.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                                public class Bar {
                                    method public void bar();
                                    method public void baseMethod();
                                }
                                public class Foo {
                                    method public void bar();
                                }
                            }
                        """
                    ),
                current =
                    signature(
                        "new-current.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                                public class Bar {
                                    method public void bar();
                                }
                                public class Foo {
                                    method public void bar();
                                }
                            }
                        """
                    ),
            )

        val surfaceFilter =
            ApiSurfacePredicate.forDelta(
                ApiType.CORE,
                apiSurfaces.main,
            )
        val referenceFilter =
            ApiSurfacePredicate.referenceFilter(
                ApiType.CORE,
                apiSurfaces.main,
            )

        val differences = mutableListOf<String>()
        CodebaseComparator.compare(
            object : ComparisonVisitor() {
                override fun addedMethodItem(new: MethodItem) {
                    differences += "$new was added"
                }

                override fun removedMethodItem(old: MethodItem, from: ClassItem) {
                    differences += "$old was removed"
                }
            },
            old = oldCodebase,
            new = newCodebase,
            surfaceFilter = surfaceFilter,
            referenceFilter = referenceFilter,
        )

        assertEquals("", differences.sorted().joinToString("\n"))
    }

    @Test
    fun `Test items moved to base surface are not reported as removed`() {
        val apiSurfaces = ApiSurfaces.create(needsBase = true)

        val oldCodebase =
            readCodebase(
                apiSurfaces,
                base =
                    signature(
                        "old-base.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                                public class Bar {
                                    method public void bar();
                                }
                            }
                        """
                    ),
                current =
                    signature(
                        "old-current.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                                public class Bar {
                                    method public void bar();
                                }
                                public class Foo {
                                    method public void foo();
                                }
                            }
                        """
                    ),
            )

        val newCodebase =
            readCodebase(
                apiSurfaces,
                base =
                    signature(
                        "new-base.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                                public class Bar {
                                    method public void bar();
                                }
                                public class Foo {
                                    method public void foo();
                                }
                            }
                        """
                    ),
                current =
                    signature(
                        "new-current.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                                public class Bar {
                                    method public void bar();
                                }
                            }
                        """
                    ),
            )

        val surfaceFilter =
            ApiSurfacePredicate.forDelta(
                ApiType.CORE,
                apiSurfaces.main,
            )
        val referenceFilter =
            ApiSurfacePredicate.referenceFilter(
                ApiType.CORE,
                apiSurfaces.main,
            )

        val differences = mutableListOf<String>()
        CodebaseComparator.compare(
            object : ComparisonVisitor() {
                override fun addedClassItem(new: ClassItem) {
                    differences += "$new was added"
                }

                override fun removedClassItem(old: ClassItem, from: SelectableItem) {
                    differences += "$old was removed"
                }

                override fun addedMethodItem(new: MethodItem) {
                    differences += "$new was added"
                }

                override fun removedMethodItem(old: MethodItem, from: ClassItem) {
                    differences += "$old was removed"
                }
            },
            old = oldCodebase,
            new = newCodebase,
            surfaceFilter = surfaceFilter,
            referenceFilter = referenceFilter,
        )

        assertEquals("", differences.sorted().joinToString("\n"))
    }

    @Test
    fun `Test removed class present in new codebase does not report removed members`() {
        val apiSurfaces = ApiSurfaces.create()
        val codebaseConfig = Codebase.Config(apiSurfaces = apiSurfaces)

        val oldCodebase =
            ApiFile.parseApi(
                SignatureFile.fromFiles(
                    signature(
                            "old.txt",
                            """
                                // Signature format: 2.0
                                package test.pkg {
                                    public class Bar {
                                    }
                                    public class Foo {
                                        method public void foo();
                                    }
                                }
                            """
                        )
                        .toFile()
                ),
                codebaseConfig = codebaseConfig,
            )

        val newCodebase =
            ApiFile.parseApi(
                SignatureFile.fromFiles(
                    listOf(
                        signature(
                                "current.txt",
                                """
                                    // Signature format: 2.0
                                    package test.pkg {
                                        public class Bar {
                                        }
                                    }
                                """
                            )
                            .toFile()
                    )
                ) +
                    SignatureFile.fromFiles(
                        listOf(
                            signature(
                                    "removed.txt",
                                    """
                                        // Signature format: 2.0
                                        package test.pkg {
                                            public class Foo {
                                                method public void foo();
                                            }
                                        }
                                    """
                                )
                                .toFile()
                        ),
                        apiVariantTypeChooser = { ApiVariantType.REMOVED },
                    ),
                codebaseConfig = codebaseConfig,
            )

        val filter = ApiSurfacePredicate.wholeCoreApi(apiSurfaces.main)

        val differences = mutableListOf<String>()
        CodebaseComparator.compare(
            object : ComparisonVisitor() {
                override fun removedClassItem(old: ClassItem, from: SelectableItem) {
                    differences += "$old was removed"
                }

                override fun removedMethodItem(old: MethodItem, from: ClassItem) {
                    differences += "$old was removed"
                }
            },
            old = oldCodebase,
            new = newCodebase,
            surfaceFilter = filter,
            referenceFilter = filter,
        )

        assertEquals(
            "class test.pkg.Foo was removed",
            differences.sorted().joinToString("\n"),
        )
    }

    @Test
    fun `field moved from superclass to subclass`() {
        val old =
            ApiFile.parseApi(
                listOf(
                    SignatureFile.fromText(
                        "old.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                              public class Base {
                                field public static final int VALUE = 1;
                              }
                              public class Sub extends test.pkg.Base {
                              }
                            }
                        """
                            .trimIndent(),
                    )
                )
            )
        val new =
            ApiFile.parseApi(
                listOf(
                    SignatureFile.fromText(
                        "new.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                              public class Base {
                                field public static final int VALUE = 1;
                              }
                              public class Sub extends test.pkg.Base {
                                field public static final int VALUE = 1;
                              }
                            }
                        """
                            .trimIndent(),
                    )
                )
            )

        val events = mutableListOf<String>()
        CodebaseComparator.compare(
            object : ComparisonVisitor() {
                override fun compareFieldItems(old: FieldItem, new: FieldItem) {
                    events +=
                        "compare ${old.describe()} (inheritedFrom=${old.inheritedFrom}) -> ${new.describe()}"
                }

                override fun addedFieldItem(new: FieldItem) {
                    events += "added ${new.describe()}"
                }
            },
            old = old,
            new = new,
        )

        assertEquals(
            """
                compare field test.pkg.Base.VALUE (inheritedFrom=null) -> field test.pkg.Base.VALUE
                compare field test.pkg.Sub.VALUE (inheritedFrom=class test.pkg.Base) -> field test.pkg.Sub.VALUE
            """
                .trimIndent(),
            events.joinToString("\n"),
        )
    }

    @Test
    fun `field removed from superclass and added to subclass`() {
        val old =
            ApiFile.parseApi(
                listOf(
                    SignatureFile.fromText(
                        "old.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                              public class Base {
                                field public static final int VALUE = 1;
                              }
                              public class Sub extends test.pkg.Base {
                              }
                            }
                        """
                            .trimIndent(),
                    )
                )
            )
        val new =
            ApiFile.parseApi(
                listOf(
                    SignatureFile.fromText(
                        "new.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                              public class Base {
                              }
                              public class Sub extends test.pkg.Base {
                                field public static final int VALUE = 1;
                              }
                            }
                        """
                            .trimIndent(),
                    )
                )
            )

        val events = mutableListOf<String>()
        CodebaseComparator.compare(
            object : ComparisonVisitor() {
                override fun compareFieldItems(old: FieldItem, new: FieldItem) {
                    events +=
                        "compare ${old.describe()} (inheritedFrom=${old.inheritedFrom}) -> ${new.describe()}"
                }

                override fun addedFieldItem(new: FieldItem) {
                    events += "added ${new.describe()}"
                }

                override fun removedFieldItem(old: FieldItem, from: ClassItem) {
                    events += "removed ${old.describe()} from ${from.describe()}"
                }
            },
            old = old,
            new = new,
        )

        assertEquals(
            """
                removed field test.pkg.Base.VALUE from class test.pkg.Base
                compare field test.pkg.Sub.VALUE (inheritedFrom=class test.pkg.Base) -> field test.pkg.Sub.VALUE
            """
                .trimIndent(),
            events.joinToString("\n"),
        )
    }

    @Test
    fun `field excluded by surfaceFilter on same class does not re-match itself`() {
        val old =
            ApiFile.parseApi(
                listOf(
                    SignatureFile.fromText(
                        "old.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                              public class Bar {
                                field public int field;
                              }
                            }
                        """
                            .trimIndent(),
                    )
                )
            )
        val new =
            ApiFile.parseApi(
                listOf(
                    SignatureFile.fromText(
                        "new.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                              public class Bar {
                                field @test.pkg.SystemApi public int field;
                              }
                            }
                        """
                            .trimIndent(),
                    )
                )
            )

        val events = mutableListOf<String>()
        CodebaseComparator.compare(
            object : ComparisonVisitor() {
                override fun compareFieldItems(old: FieldItem, new: FieldItem) {
                    events += "compare ${old.describe()} -> ${new.describe()}"
                }

                override fun addedFieldItem(new: FieldItem) {
                    events += "added ${new.describe()}"
                }
            },
            old = old,
            new = new,
            surfaceFilter =
                filterPredicate { item ->
                    item !is FieldItem ||
                        item.modifiers.findAnnotation("test.pkg.SystemApi") != null
                },
        )

        assertEquals("added field test.pkg.Bar.field", events.joinToString("\n"))
    }

    @Test
    fun `superclass field excluded by referenceFilter does not match subclass addition`() {
        val old =
            ApiFile.parseApi(
                listOf(
                    SignatureFile.fromText(
                        "old.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                              public class Base {
                                field public int HIDDEN;
                              }
                              public class Sub extends test.pkg.Base {
                              }
                            }
                        """
                            .trimIndent(),
                    )
                )
            )
        val new =
            ApiFile.parseApi(
                listOf(
                    SignatureFile.fromText(
                        "new.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                              public class Base {
                              }
                              public class Sub extends test.pkg.Base {
                                field @test.pkg.Visible public int HIDDEN;
                              }
                            }
                        """
                            .trimIndent(),
                    )
                )
            )

        val events = mutableListOf<String>()
        val filter = filterPredicate { item ->
            item !is FieldItem || item.modifiers.findAnnotation("test.pkg.Visible") != null
        }
        CodebaseComparator.compare(
            object : ComparisonVisitor() {
                override fun compareFieldItems(old: FieldItem, new: FieldItem) {
                    events += "compare ${old.describe()} -> ${new.describe()}"
                }

                override fun addedFieldItem(new: FieldItem) {
                    events += "added ${new.describe()}"
                }
            },
            old = old,
            new = new,
            surfaceFilter = filter,
            referenceFilter = filter,
        )

        assertEquals("added field test.pkg.Sub.HIDDEN", events.joinToString("\n"))
    }

    @Test
    fun `after hooks bracket package and class traversal`() {
        val old =
            ApiFile.parseApi(
                listOf(
                    SignatureFile.fromText(
                        "old.txt",
                        """
                            // Signature format: 2.0
                            package test.kept {
                              public class Outer {
                                method public void stay();
                              }
                              public static class Outer.Inner {
                              }
                              public class Removed {
                              }
                            }
                            package test.removed {
                              public class Gone {
                              }
                            }
                        """
                            .trimIndent(),
                    )
                )
            )
        val new =
            ApiFile.parseApi(
                listOf(
                    SignatureFile.fromText(
                        "new.txt",
                        """
                            // Signature format: 2.0
                            package test.added {
                              public class Fresh {
                              }
                            }
                            package test.kept {
                              public class Added {
                              }
                              public class Outer {
                                method public void stay();
                              }
                              public static class Outer.Inner {
                              }
                            }
                        """
                            .trimIndent(),
                    )
                )
            )

        val events = mutableListOf<String>()
        CodebaseComparator.compare(
            object : ComparisonVisitor() {
                override fun comparePackageItems(old: PackageItem, new: PackageItem) {
                    events += "compare pkg ${new.qualifiedName}"
                }

                override fun afterComparePackageItems(old: PackageItem, new: PackageItem) {
                    events += "afterCompare pkg ${new.qualifiedName}"
                }

                override fun addedPackageItem(new: PackageItem) {
                    events += "added pkg ${new.qualifiedName}"
                }

                override fun removedPackageItem(old: PackageItem, from: PackageItem?) {
                    events += "removed pkg ${old.qualifiedName}"
                }

                override fun compareClassItems(old: ClassItem, new: ClassItem) {
                    events += "compare cls ${new.qualifiedName}"
                }

                override fun afterCompareClassItems(old: ClassItem, new: ClassItem) {
                    events += "afterCompare cls ${new.qualifiedName}"
                }

                override fun addedClassItem(new: ClassItem) {
                    events += "added cls ${new.qualifiedName}"
                }

                override fun removedClassItem(old: ClassItem, from: SelectableItem) {
                    events += "removed cls ${old.qualifiedName}"
                }

                override fun compareMethodItems(old: MethodItem, new: MethodItem) {
                    events += "compare method ${new.name}"
                }
            },
            old = old,
            new = new,
        )

        assertEquals(
            """
                added pkg test.added
                compare pkg test.kept
                added cls test.kept.Added
                compare cls test.kept.Outer
                compare method stay
                compare cls test.kept.Outer.Inner
                afterCompare cls test.kept.Outer.Inner
                afterCompare cls test.kept.Outer
                removed cls test.kept.Removed
                afterCompare pkg test.kept
                removed pkg test.removed
            """
                .trimIndent(),
            events.joinToString("\n"),
        )
    }

    @Test
    fun `after hooks match surfaceFilter and referenceFilter exit branches`() {
        val old =
            ApiFile.parseApi(
                listOf(
                    SignatureFile.fromText(
                        "old.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                              @test.pkg.Ref public class BaseOnly {
                                method @test.pkg.Surface public void stay();
                              }
                              @test.pkg.Surface public class Demoted {
                                method @test.pkg.Surface public void gone();
                              }
                              @test.pkg.Surface public class MovedToBase {
                                method @test.pkg.Surface public void stay();
                              }
                              @test.pkg.Ref public class Promoted {
                                method @test.pkg.Surface public void stay();
                              }
                            }
                        """
                            .trimIndent(),
                    )
                )
            )
        val new =
            ApiFile.parseApi(
                listOf(
                    SignatureFile.fromText(
                        "new.txt",
                        """
                            // Signature format: 2.0
                            package test.pkg {
                              @test.pkg.Ref public class BaseOnly {
                                method @test.pkg.Surface public void stay();
                              }
                              public class Demoted {
                                method @test.pkg.Ref public void keptInRef();
                              }
                              @test.pkg.Ref public class MovedToBase {
                                method @test.pkg.Surface public void stay();
                              }
                              @test.pkg.Surface public class Promoted {
                                method @test.pkg.Surface public void stay();
                              }
                            }
                        """
                            .trimIndent(),
                    )
                )
            )

        val surfaceFilter = filterPredicate { item ->
            item is PackageItem || item.modifiers.findAnnotation("test.pkg.Surface") != null
        }
        val referenceFilter = filterPredicate { item ->
            item is PackageItem ||
                item.modifiers.findAnnotation("test.pkg.Surface") != null ||
                item.modifiers.findAnnotation("test.pkg.Ref") != null
        }

        val events = mutableListOf<String>()
        CodebaseComparator.compare(
            object : ComparisonVisitor() {
                override fun compareClassItems(old: ClassItem, new: ClassItem) {
                    events += "compare cls ${new.simpleName}"
                }

                override fun afterCompareClassItems(old: ClassItem, new: ClassItem) {
                    events += "afterCompare cls ${new.simpleName}"
                }

                override fun addedClassItem(new: ClassItem) {
                    events += "added cls ${new.simpleName}"
                }

                override fun removedClassItem(old: ClassItem, from: SelectableItem) {
                    events += "removed cls ${old.simpleName}"
                }

                override fun compareMethodItems(old: MethodItem, new: MethodItem) {
                    events += "compare method ${new.containingClass.simpleName}.${new.name}"
                }
            },
            old = old,
            new = new,
            surfaceFilter = surfaceFilter,
            referenceFilter = referenceFilter,
        )

        assertEquals(
            """
                compare method BaseOnly.stay
                removed cls Demoted
                compare cls MovedToBase
                compare method MovedToBase.stay
                afterCompare cls MovedToBase
                added cls Promoted
                compare method Promoted.stay
            """
                .trimIndent(),
            events.joinToString("\n"),
        )
    }

    @Test
    fun `requiredTargetLanguage filters split overloads and inherited split superclass methods`() {
        val old =
            ApiFile.parseApi(
                listOf(
                    SignatureFile.fromText(
                        "old.txt",
                        """
                            // Signature format: 5.0
                            package test.pkg {
                              public class Base {
                                method @InaccessibleFromKotlin public String inherited();
                                method @KotlinOnly public String? inherited();
                              }
                              public class Sub extends test.pkg.Base {
                                method public String inherited();
                              }
                              public class Split {
                                ctor public Split(String);
                                method public String splitMe(String);
                                method @InaccessibleFromKotlin public void unifyMe(String);
                                method @KotlinOnly public void unifyMe(String);
                              }
                            }
                        """,
                    )
                )
            )
        val new =
            ApiFile.parseApi(
                listOf(
                    SignatureFile.fromText(
                        "new.txt",
                        """
                            // Signature format: 5.0
                            package test.pkg {
                              public class Base {
                                method @InaccessibleFromKotlin public String inherited();
                                method @KotlinOnly public String? inherited();
                              }
                              public class Sub extends test.pkg.Base {
                              }
                              public class Split {
                                ctor @InaccessibleFromKotlin public Split(String);
                                ctor @KotlinOnly public Split(String);
                                method @InaccessibleFromKotlin public String splitMe(String);
                                method @KotlinOnly public String? splitMe(String);
                                method public void unifyMe(String);
                              }
                            }
                        """,
                    )
                )
            )

        fun collectEvents(language: TargetLanguage): List<String> {
            val events = mutableListOf<String>()
            CodebaseComparator.compare(
                object : ComparisonVisitor() {
                    override fun compareConstructorItems(
                        old: ConstructorItem,
                        new: ConstructorItem,
                    ) {
                        events +=
                            "cmp ctor ${new.containingClass.simpleName} ${new.targetLanguages}"
                    }

                    override fun addedConstructorItem(new: ConstructorItem) {
                        events +=
                            "add ctor ${new.containingClass.simpleName} ${new.targetLanguages}"
                    }

                    override fun removedConstructorItem(old: ConstructorItem, from: ClassItem) {
                        events += "rem ctor ${from.simpleName} ${old.targetLanguages}"
                    }

                    override fun compareMethodItems(old: MethodItem, new: MethodItem) {
                        events +=
                            "cmp method ${new.containingClass.simpleName}.${new.name} " +
                                "${old.returnType.nullability}->${new.returnType.nullability} " +
                                "inherited=${new.inheritedFrom?.simpleName}"
                    }

                    override fun addedMethodItem(new: MethodItem) {
                        events += "add method ${new.containingClass.simpleName}.${new.name}"
                    }

                    override fun removedMethodItem(old: MethodItem, from: ClassItem) {
                        events += "rem method ${from.simpleName}.${old.name}"
                    }
                },
                old = old,
                new = new,
                requiredTargetLanguage = language,
            )
            return events
        }

        // Parsed signature codebases are preFiltered = true; requiredTargetLanguage must still
        // filter members during tree construction.
        assertEquals(true, old.preFiltered)
        assertEquals(true, new.preFiltered)

        assertEquals(
            """
                cmp method Base.inherited nullable->nullable inherited=null
                cmp ctor Split [KOTLIN]
                cmp method Split.splitMe nonnull->nullable inherited=null
                cmp method Split.unifyMe nonnull->nonnull inherited=null
                cmp method Sub.inherited nonnull->nullable inherited=Base
            """
                .trimIndent(),
            collectEvents(TargetLanguage.KOTLIN).joinToString("\n"),
        )
        assertEquals(
            """
                cmp method Base.inherited nonnull->nonnull inherited=null
                cmp ctor Split [JAVA, BYTECODE]
                cmp method Split.splitMe nonnull->nonnull inherited=null
                cmp method Split.unifyMe nonnull->nonnull inherited=null
                cmp method Sub.inherited nonnull->nonnull inherited=Base
            """
                .trimIndent(),
            collectEvents(TargetLanguage.JAVA).joinToString("\n"),
        )
    }

    @Test
    fun `resolveInheritedMembers false reports moved members as added and removed`() {
        val old =
            ApiFile.parseApi(
                listOf(
                    SignatureFile.fromText(
                        "old.txt",
                        """
                            // Signature format: 5.0
                            package test.pkg {
                              public class Base {
                                method public void pulledDownMethod();
                                method public void pushedUpMethod();
                                property public int pulledDownProp;
                                property public int pushedUpProp;
                                field public static final int PULLED_DOWN = 1;
                                field public static final int PUSHED_UP = 2;
                              }
                              public class Sub extends test.pkg.Base {
                                method public void pushedUpMethod();
                                property public int pushedUpProp;
                                field public static final int PUSHED_UP = 2;
                              }
                            }
                        """
                            .trimIndent(),
                    )
                )
            )
        val new =
            ApiFile.parseApi(
                listOf(
                    SignatureFile.fromText(
                        "new.txt",
                        """
                            // Signature format: 5.0
                            package test.pkg {
                              public class Base {
                                method public void pulledDownMethod();
                                method public void pushedUpMethod();
                                property public int pulledDownProp;
                                property public int pushedUpProp;
                                field public static final int PULLED_DOWN = 1;
                                field public static final int PUSHED_UP = 2;
                              }
                              public class Sub extends test.pkg.Base {
                                method public void pulledDownMethod();
                                property public int pulledDownProp;
                                field public static final int PULLED_DOWN = 1;
                              }
                            }
                        """
                            .trimIndent(),
                    )
                )
            )

        val events = mutableListOf<String>()
        CodebaseComparator.compare(
            object : ComparisonVisitor() {
                override fun addedFieldItem(new: FieldItem) {
                    events += "added ${new.describe()}"
                }

                override fun removedFieldItem(old: FieldItem, from: ClassItem) {
                    events += "removed ${old.describe()}"
                }

                override fun addedMethodItem(new: MethodItem) {
                    events += "added ${new.describe()}"
                }

                override fun removedMethodItem(old: MethodItem, from: ClassItem) {
                    events += "removed ${old.describe()}"
                }

                override fun addedPropertyItem(new: PropertyItem) {
                    events += "added ${new.describe()}"
                }

                override fun removedPropertyItem(old: PropertyItem, from: ClassItem) {
                    events += "removed ${old.describe()}"
                }
            },
            old = old,
            new = new,
            resolveInheritedMembers = false,
        )

        assertEquals(
            """
                added method test.pkg.Sub.pulledDownMethod()
                removed method test.pkg.Sub.pushedUpMethod()
                added field test.pkg.Sub.PULLED_DOWN
                removed field test.pkg.Sub.PUSHED_UP
                added property test.pkg.Sub#pulledDownProp
                removed property test.pkg.Sub#pushedUpProp
            """
                .trimIndent(),
            events.joinToString("\n"),
        )
    }

    @Test
    fun `separateTypeAliases orders typealiases last and splits class-to-typealias`() {
        val old =
            ApiFile.parseApi(
                listOf(
                    SignatureFile.fromText(
                        "old.txt",
                        """
                            // Signature format: 5.0
                            package test.pkg {
                              public class Foo {
                              }
                              public class Zzz {
                              }
                              public typealias Aaa = String;
                            }
                        """
                            .trimIndent(),
                    )
                )
            )
        val new =
            ApiFile.parseApi(
                listOf(
                    SignatureFile.fromText(
                        "new.txt",
                        """
                            // Signature format: 5.0
                            package test.pkg {
                              public class Zzz {
                              }
                              public typealias Aaa = String;
                              public typealias Foo = String;
                            }
                        """
                            .trimIndent(),
                    )
                )
            )

        val events = mutableListOf<String>()
        CodebaseComparator.compare(
            object : ComparisonVisitor() {
                override fun compareClassItems(old: ClassItem, new: ClassItem) {
                    events += "compare ${old.describe()} -> ${new.describe()}"
                }

                override fun addedClassItem(new: ClassItem) {
                    events += "added ${new.describe()}"
                }

                override fun removedClassItem(old: ClassItem, from: SelectableItem) {
                    events += "removed ${old.describe()}"
                }
            },
            old = old,
            new = new,
            separateTypeAliases = true,
        )

        assertEquals(
            """
                removed class test.pkg.Foo
                compare class test.pkg.Zzz -> class test.pkg.Zzz
                compare typealias test.pkg.Aaa -> typealias test.pkg.Aaa
                added typealias test.pkg.Foo
            """
                .trimIndent(),
            events.joinToString("\n"),
        )
    }

    @Test
    fun `separateTypeAliases keeps same-named class and typealias distinct in MergedCodebase`() {
        val classPart =
            ApiFile.parseApi(
                listOf(
                    SignatureFile.fromText(
                        "class.txt",
                        """
                            // Signature format: 5.0
                            package test.pkg {
                              public class Foo {
                              }
                            }
                        """
                            .trimIndent(),
                    )
                )
            )
        val aliasPart =
            ApiFile.parseApi(
                listOf(
                    SignatureFile.fromText(
                        "alias.txt",
                        """
                            // Signature format: 5.0
                            package test.pkg {
                              public typealias Foo = String;
                            }
                        """
                            .trimIndent(),
                    )
                )
            )
        val empty =
            ApiFile.parseApi(
                listOf(
                    SignatureFile.fromText(
                        "empty.txt",
                        """
                            // Signature format: 5.0
                        """
                            .trimIndent(),
                    )
                )
            )

        val events = mutableListOf<String>()
        CodebaseComparator.compare(
            object : ComparisonVisitor() {
                override fun compareClassItems(old: ClassItem, new: ClassItem) {
                    events += "compare ${old.describe()} -> ${new.describe()}"
                }

                override fun addedClassItem(new: ClassItem) {
                    events += "added ${new.describe()}"
                }
            },
            old = MergedCodebase(listOf(classPart, aliasPart)),
            new = MergedCodebase(listOf(classPart, aliasPart)),
            separateTypeAliases = true,
        )
        assertEquals(
            """
                compare class test.pkg.Foo -> class test.pkg.Foo
                compare typealias test.pkg.Foo -> typealias test.pkg.Foo
            """
                .trimIndent(),
            events.joinToString("\n"),
        )

        val addedEvents = mutableListOf<String>()
        CodebaseComparator.compare(
            object : ComparisonVisitor() {
                override fun addedPackageItem(new: PackageItem) {
                    addedEvents += "added pkg ${new.qualifiedName}"
                }
            },
            old = MergedCodebase(listOf(empty)),
            new = MergedCodebase(listOf(classPart, aliasPart)),
            separateTypeAliases = true,
        )
        assertEquals("added pkg test.pkg", addedEvents.joinToString("\n"))
    }

    private fun filterPredicate(predicate: (SelectableItem) -> Boolean): FilterPredicate =
        object : FilterPredicate() {
            override fun test(item: SelectableItem): Boolean = predicate(item)
        }
}
