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

package com.android.tools.metalava.diff

import com.android.tools.metalava.api.diff.ApiDiffContext
import com.android.tools.metalava.api.diff.ApiDiffListener
import com.android.tools.metalava.api.diff.ApiDiffOptions
import com.android.tools.metalava.api.diff.ApiDiffSummary
import com.android.tools.metalava.api.diff.ApiDiffer
import com.android.tools.metalava.api.diff.ApiPackageChange
import com.android.tools.metalava.api.diff.ApiPackageDiffStats
import com.android.tools.metalava.api.model.ApiClass
import com.android.tools.metalava.api.model.ApiCodebase
import com.android.tools.metalava.api.model.ApiPackage
import com.android.tools.metalava.api.signature.SignatureInput
import com.android.tools.metalava.api.signature.SignatureReader
import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test

/** End-to-end tests for [ApiDiffer] backed by [CodebaseApiDifferProvider]. */
class CodebaseApiDifferTest {
    private fun parse(signature: String, filename: String = "api.txt"): ApiCodebase =
        SignatureReader.parse(SignatureInput.fromText(filename, signature.trimIndent() + "\n"))

    private fun runDiff(
        oldSignature: String,
        newSignature: String,
        options: ApiDiffOptions = ApiDiffOptions.builder("1.0", "2.0").build(),
    ): RecordingListener {
        val listener = RecordingListener()
        ApiDiffer.diff(
            parse(oldSignature, "old.txt"),
            parse(newSignature, "new.txt"),
            options,
            listener,
        )
        return listener
    }

    @Test
    fun `removed packages skip typealiases and empty typealias-only packages`() {
        val oldApi =
            """
                // Signature format: 5.0
                package test.aliasOnly {
                  public typealias Only = java.lang.String;
                }
                package test.mixed {
                  public typealias Alias = java.lang.String;
                  public class KeptClass {
                    ctor public KeptClass();
                  }
                }
                package test.retained {
                  public class Retained {
                    ctor public Retained();
                  }
                }
            """
        val newApi =
            """
                // Signature format: 5.0
                package test.retained {
                  public class Retained {
                    ctor public Retained();
                  }
                }
            """
        val result = runDiff(oldApi, newApi)

        assertThat(result.events)
            .containsExactly(
                "start:1.0->2.0",
                "remPkgStart:test.mixed",
                "remClass:KeptClass",
                "remPkgEnd:test.mixed",
                "end",
            )
            .inOrder()
    }

    @Test
    fun `unchanged codebase emits only start and end`() {
        val api =
            """
                // Signature format: 5.0
                package test.pkg {
                  public class Foo {
                    ctor public Foo();
                    method public void bar();
                    field public static final int X = 1;
                  }
                }
            """
        val result = runDiff(api, api)

        assertThat(result.events).containsExactly("start:1.0->2.0", "end").inOrder()
        val summary = result.summary!!
        assertThat(summary.oldApiName).isEqualTo("1.0")
        assertThat(summary.newApiName).isEqualTo("2.0")
    }

    @Test
    fun `changed packages report typealias and class transitions with nested classes once`() {
        val oldApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public typealias AliasOnly = java.lang.String;
                  public typealias AliasToClass = java.lang.String;
                  public class ClassToAlias {
                    ctor public ClassToAlias();
                  }
                  public static class ClassToAlias.Inner {
                    ctor public ClassToAlias.Inner();
                  }
                }
            """
        val newApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public typealias AliasOnly = java.lang.Integer;
                  public class AliasToClass {
                    ctor public AliasToClass();
                  }
                  public static class AliasToClass.Inner {
                    ctor public AliasToClass.Inner();
                  }
                  public typealias ClassToAlias = java.lang.String;
                }
            """
        val result = runDiff(oldApi, newApi)

        assertThat(result.events)
            .containsExactly(
                "start:1.0->2.0",
                "chgPkgStart:test.pkg",
                "addClass:AliasToClass",
                "addClass:AliasToClass.Inner",
                "remClass:ClassToAlias",
                "remClass:ClassToAlias.Inner",
                "chgPkgEnd:test.pkg",
                "end",
            )
            .inOrder()
    }

    @Test
    fun `matched packages transitioning to or from typealias-only emit added or removed package callbacks`() {
        val oldApi =
            """
                // Signature format: 5.0
                package test.addedFromAlias {
                  public typealias SameName = java.lang.String;
                }
                package test.removedToAlias {
                  public class SameName {
                    ctor public SameName();
                  }
                  public static class SameName.Inner {
                    ctor public SameName.Inner();
                  }
                }
                package test.stillAliasOnly {
                  public typealias OldAlias = java.lang.String;
                }
            """
        val newApi =
            """
                // Signature format: 5.0
                package test.addedFromAlias {
                  public class SameName {
                    ctor public SameName();
                  }
                  public static class SameName.Inner {
                    ctor public SameName.Inner();
                  }
                }
                package test.removedToAlias {
                  public typealias SameName = java.lang.String;
                }
                package test.stillAliasOnly {
                  public typealias NewAlias = java.lang.Integer;
                }
            """
        val result = runDiff(oldApi, newApi)

        assertThat(result.events)
            .containsExactly(
                "start:1.0->2.0",
                "addPkgStart:test.addedFromAlias",
                "addClass:SameName",
                "addClass:SameName.Inner",
                "addPkgEnd:test.addedFromAlias",
                "remPkgStart:test.removedToAlias",
                "remClass:SameName",
                "remClass:SameName.Inner",
                "remPkgEnd:test.removedToAlias",
                "end",
            )
            .inOrder()
    }

    @Test
    fun `fabricated outer class stubs follow emit state without duplicating nested classes`() {
        val oldApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public static class ExposedEmpty.Inner {
                    ctor public ExposedEmpty.Inner();
                  }
                  public static class ExposedWithMember.Inner {
                    ctor public ExposedWithMember.Inner();
                  }
                  public class RemovedEmpty {
                  }
                  public static class RemovedEmpty.Inner {
                    ctor public RemovedEmpty.Inner();
                  }
                  public static class RemovedEmpty.RemovedNested {
                    ctor public RemovedEmpty.RemovedNested();
                  }
                  public class RemovedWithMember {
                    method public void gone();
                  }
                  public static class RemovedWithMember.Inner {
                    ctor public RemovedWithMember.Inner();
                  }
                }
            """
        val newApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public class ExposedEmpty {
                  }
                  public static class ExposedEmpty.AddedNested {
                    ctor public ExposedEmpty.AddedNested();
                  }
                  public static class ExposedEmpty.Inner {
                    ctor public ExposedEmpty.Inner();
                  }
                  public class ExposedWithMember {
                    method public void added();
                  }
                  public static class ExposedWithMember.Inner {
                    ctor public ExposedWithMember.Inner();
                  }
                  public static class RemovedEmpty.Inner {
                    ctor public RemovedEmpty.Inner();
                  }
                  public static class RemovedWithMember.Inner {
                    ctor public RemovedWithMember.Inner();
                  }
                }
            """
        val result = runDiff(oldApi, newApi)

        assertThat(result.events)
            .containsExactly(
                "start:1.0->2.0",
                "chgPkgStart:test.pkg",
                "addClass:ExposedEmpty",
                "addClass:ExposedEmpty.AddedNested",
                "addClass:ExposedWithMember",
                "remClass:RemovedEmpty",
                "remClass:RemovedEmpty.RemovedNested",
                "remClass:RemovedWithMember",
                "chgPkgEnd:test.pkg",
                "end",
            )
            .inOrder()

        // Neither side declares StubOnly, but parsing test.a first forces StubKind.INTERFACE in
        // oldApi before StubOnly.Inner is declared (while newApi fabricates StubKind.CLASS).
        val stubKindOld =
            """
                // Signature format: 5.0
                package test.a {
                  public class Ref implements test.pkg.StubOnly {
                  }
                }
                package test.pkg {
                  public static class StubOnly.Inner {
                    ctor public StubOnly.Inner();
                  }
                }
            """
        val stubKindNew =
            """
                // Signature format: 5.0
                package test.pkg {
                  public static class StubOnly.Inner {
                    ctor public StubOnly.Inner();
                  }
                }
            """
        val stubKindResult = runDiff(stubKindOld, stubKindNew)

        assertThat(stubKindResult.events)
            .containsExactly(
                "start:1.0->2.0",
                "remPkgStart:test.a",
                "remClass:Ref",
                "remPkgEnd:test.a",
                "end",
            )
            .inOrder()
    }

    @Test
    fun `added and removed packages emit nested classes flat without member callbacks`() {
        val oldApi =
            """
                // Signature format: 5.0
                package test.removed {
                  public class Outer {
                    ctor public Outer();
                    method public void gone();
                  }
                  public static class Outer.Inner {
                    ctor public Outer.Inner();
                  }
                  public class Alpha {
                    ctor public Alpha();
                  }
                }
            """
        val newApi =
            """
                // Signature format: 5.0
                package test.added {
                  public class Zeta {
                    ctor public Zeta();
                  }
                  public class Beta {
                    ctor public Beta();
                    field public int value;
                  }
                  public static class Beta.Child {
                    ctor public Beta.Child();
                  }
                }
            """
        val result = runDiff(oldApi, newApi)

        assertThat(result.events)
            .containsExactly(
                "start:1.0->2.0",
                "addPkgStart:test.added",
                "addClass:Beta",
                "addClass:Beta.Child",
                "addClass:Zeta",
                "addPkgEnd:test.added",
                "remPkgStart:test.removed",
                "remClass:Alpha",
                "remClass:Outer",
                "remClass:Outer.Inner",
                "remPkgEnd:test.removed",
                "end",
            )
            .inOrder()
    }

    @Test
    fun `changed package emits added and removed nested classes flat in fullName order`() {
        val oldApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public class Outer {
                    ctor public Outer();
                  }
                  public static class Outer.Removed {
                    ctor public Outer.Removed();
                  }
                  public static class Outer.Removed.Deep {
                    ctor public Outer.Removed.Deep();
                  }
                }
            """
        val newApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public class Outer {
                    ctor public Outer();
                  }
                  public static class Outer.Added {
                    ctor public Outer.Added();
                  }
                  public static class Outer.Added.Deep {
                    ctor public Outer.Added.Deep();
                  }
                }
            """
        val result = runDiff(oldApi, newApi)

        assertThat(result.events)
            .containsExactly(
                "start:1.0->2.0",
                "chgPkgStart:test.pkg",
                "addClass:Outer.Added",
                "addClass:Outer.Added.Deep",
                "remClass:Outer.Removed",
                "remClass:Outer.Removed.Deep",
                "chgPkgEnd:test.pkg",
                "end",
            )
            .inOrder()
        assertThat(result.packageChanges.getValue("test.pkg").hasDeclarationChanges()).isFalse()
        assertThat(result.packageStats).containsKey("test.pkg")
    }

    @Test
    fun `rejects foreign codebase implementations`() {
        val valid =
            parse(
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Foo {
                        ctor public Foo();
                      }
                    }
                """
            )
        val foreignCodebase =
            object : ApiCodebase {
                override val allPackages: List<ApiPackage> = emptyList()

                override fun findApiClass(className: String): ApiClass? = null
            }
        val options = ApiDiffOptions.builder("1.0", "2.0").build()
        val listener = object : ApiDiffListener {}

        assertThrows(IllegalArgumentException::class.java) {
            ApiDiffer.diff(foreignCodebase, valid, options, listener)
        }
        assertThrows(IllegalArgumentException::class.java) {
            ApiDiffer.diff(valid, foreignCodebase, options, listener)
        }
    }

    private class RecordingListener : ApiDiffListener {
        val events = mutableListOf<String>()
        val packageChanges = mutableMapOf<String, ApiPackageChange>()
        val packageStats = mutableMapOf<String, ApiPackageDiffStats>()
        var summary: ApiDiffSummary? = null

        override fun onDiffStart(context: ApiDiffContext) {
            events.add("start:${context.oldApiName}->${context.newApiName}")
        }

        override fun onRemovedPackageStart(oldPackage: ApiPackage) {
            events.add("remPkgStart:${oldPackage.qualifiedName}")
        }

        override fun onRemovedPackageEnd(oldPackage: ApiPackage) {
            events.add("remPkgEnd:${oldPackage.qualifiedName}")
        }

        override fun onAddedPackageStart(newPackage: ApiPackage) {
            events.add("addPkgStart:${newPackage.qualifiedName}")
        }

        override fun onAddedPackageEnd(newPackage: ApiPackage) {
            events.add("addPkgEnd:${newPackage.qualifiedName}")
        }

        override fun onRemovedClass(oldClass: ApiClass) {
            events.add("remClass:${oldClass.fullName}")
        }

        override fun onAddedClass(newClass: ApiClass) {
            events.add("addClass:${newClass.fullName}")
        }

        override fun onChangedPackageStart(
            oldPackage: ApiPackage,
            newPackage: ApiPackage,
            changes: ApiPackageChange,
        ) {
            events.add("chgPkgStart:${newPackage.qualifiedName}")
            packageChanges[newPackage.qualifiedName] = changes
        }

        override fun onChangedPackageEnd(
            oldPackage: ApiPackage,
            newPackage: ApiPackage,
            stats: ApiPackageDiffStats,
        ) {
            events.add("chgPkgEnd:${newPackage.qualifiedName}")
            packageStats[newPackage.qualifiedName] = stats
        }

        override fun onDiffEnd(summary: ApiDiffSummary) {
            events.add("end")
            this.summary = summary
        }
    }
}
