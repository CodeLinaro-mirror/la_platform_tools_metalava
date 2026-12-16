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

import com.android.tools.metalava.api.diff.ApiClassChange
import com.android.tools.metalava.api.diff.ApiClassDiffStats
import com.android.tools.metalava.api.diff.ApiConstructorChange
import com.android.tools.metalava.api.diff.ApiDiffContext
import com.android.tools.metalava.api.diff.ApiDiffListener
import com.android.tools.metalava.api.diff.ApiDiffOptions
import com.android.tools.metalava.api.diff.ApiDiffSummary
import com.android.tools.metalava.api.diff.ApiDiffer
import com.android.tools.metalava.api.diff.ApiFieldChange
import com.android.tools.metalava.api.diff.ApiInheritanceChangeKind
import com.android.tools.metalava.api.diff.ApiMethodChange
import com.android.tools.metalava.api.diff.ApiPackageChange
import com.android.tools.metalava.api.diff.ApiPackageDiffStats
import com.android.tools.metalava.api.diff.ApiPropertyChange
import com.android.tools.metalava.api.diff.ApiTypeAliasChange
import com.android.tools.metalava.api.model.ApiArrayType
import com.android.tools.metalava.api.model.ApiClass
import com.android.tools.metalava.api.model.ApiClassType
import com.android.tools.metalava.api.model.ApiCodebase
import com.android.tools.metalava.api.model.ApiConstructor
import com.android.tools.metalava.api.model.ApiField
import com.android.tools.metalava.api.model.ApiMethod
import com.android.tools.metalava.api.model.ApiModifier
import com.android.tools.metalava.api.model.ApiNullability
import com.android.tools.metalava.api.model.ApiPackage
import com.android.tools.metalava.api.model.ApiParameterKind
import com.android.tools.metalava.api.model.ApiProperty
import com.android.tools.metalava.api.model.ApiTargetLanguage
import com.android.tools.metalava.api.model.ApiTypeAlias
import com.android.tools.metalava.api.model.ApiVisibility
import com.android.tools.metalava.api.reporter.ApiDiagnostic
import com.android.tools.metalava.api.reporter.ApiSeverity
import com.android.tools.metalava.api.signature.SignatureInput
import com.android.tools.metalava.api.signature.SignatureReader
import com.android.tools.metalava.model.AnnotationItem
import com.android.tools.metalava.model.ClassItem
import com.android.tools.metalava.model.ClassKind
import com.android.tools.metalava.model.Codebase
import com.android.tools.metalava.model.ConstructorItem
import com.android.tools.metalava.model.FieldItem
import com.android.tools.metalava.model.ItemDocumentation
import com.android.tools.metalava.model.ItemVisitor
import com.android.tools.metalava.model.MethodItem
import com.android.tools.metalava.model.ModelIssues
import com.android.tools.metalava.model.PackageItem
import com.android.tools.metalava.model.PackageList
import com.android.tools.metalava.model.PropertyItem
import com.android.tools.metalava.model.SelectableItem
import com.android.tools.metalava.model.SkeletonClassItem
import com.android.tools.metalava.model.SourceLanguage
import com.android.tools.metalava.model.TypeParameterItem
import com.android.tools.metalava.model.TypeParameterList
import com.android.tools.metalava.model.TypeStringConfiguration
import com.android.tools.metalava.model.VisibilityLevel
import com.android.tools.metalava.model.asApiTypeAlias
import com.android.tools.metalava.model.createImmutableModifiers
import com.android.tools.metalava.model.doc.DocCommentOutputFormat
import com.android.tools.metalava.model.doc.DocContent
import com.android.tools.metalava.model.doc.DocContentOwner
import com.android.tools.metalava.model.doc.DocContentPredicate
import com.android.tools.metalava.model.item.DefaultCodebase
import com.android.tools.metalava.model.item.DefaultItemFactory
import com.android.tools.metalava.model.value.ValueProviderException
import com.android.tools.metalava.reporter.IssueRegistry
import com.google.common.truth.Truth.assertThat
import java.io.PrintWriter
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
    fun `removed packages emit typealiases after classes including typealias-only packages`() {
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
                "remPkgStart:test.aliasOnly",
                "remTypeAlias:Only",
                "remPkgEnd:test.aliasOnly",
                "remPkgStart:test.mixed",
                "remClass:KeptClass",
                "remTypeAlias:Alias",
                "remPkgEnd:test.mixed",
                "end",
            )
            .inOrder()
        val summary = result.summary!!
        assertThat(summary.oldPackageCount).isEqualTo(3)
        assertThat(summary.newPackageCount).isEqualTo(1)
        assertThat(summary.packagesRemoved).isEqualTo(2)

        // Filtering to JAVA excludes Kotlin-only typealiases and typealias-only packages.
        val javaResult =
            runDiff(
                oldApi,
                newApi,
                ApiDiffOptions.builder("1.0", "2.0")
                    .setRequiredTargetLanguage(ApiTargetLanguage.JAVA)
                    .build(),
            )
        assertThat(javaResult.events)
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
        assertThat(summary.oldPackageCount).isEqualTo(1)
        assertThat(summary.newPackageCount).isEqualTo(1)
        assertThat(summary.packagesRemoved).isEqualTo(0)
        assertThat(summary.packagesAdded).isEqualTo(0)
        assertThat(summary.packagesChanged).isEqualTo(0)
        assertThat(summary.percentDifference).isEqualTo(0.0)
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
                "chgTypeAlias:AliasOnly",
                "remTypeAlias:AliasToClass",
                "addTypeAlias:ClassToAlias",
                "chgPkgEnd:test.pkg",
                "end",
            )
            .inOrder()
        assertThat(result.typeAliasChanges.getValue("AliasOnly").hasAliasedTypeChanged()).isTrue()
    }

    @Test
    fun `matched packages transitioning to or from typealias-only emit changed package callbacks`() {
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
                "chgPkgStart:test.addedFromAlias",
                "addClass:SameName",
                "addClass:SameName.Inner",
                "remTypeAlias:SameName",
                "chgPkgEnd:test.addedFromAlias",
                "chgPkgStart:test.removedToAlias",
                "remClass:SameName",
                "remClass:SameName.Inner",
                "addTypeAlias:SameName",
                "chgPkgEnd:test.removedToAlias",
                "chgPkgStart:test.stillAliasOnly",
                "addTypeAlias:NewAlias",
                "remTypeAlias:OldAlias",
                "chgPkgEnd:test.stillAliasOnly",
                "end",
            )
            .inOrder()

        // In Java-only mode, Kotlin typealiases are excluded so transitions become added/removed
        // packages and typealias-only packages are omitted.
        val javaResult =
            runDiff(
                oldApi,
                newApi,
                ApiDiffOptions.builder("1.0", "2.0")
                    .setRequiredTargetLanguage(ApiTargetLanguage.JAVA)
                    .build(),
            )
        assertThat(javaResult.events)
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
    fun `constructor removals and additions emit bracketed in canonical parameter order`() {
        // CodebaseComparator orders fewer parameters first, so (double, double) vs.
        // (java.lang.CharSequence) and (int, int) vs. (java.lang.String) verify that
        // CALLABLE_SIGNATURE_COMPARATOR sorts element-wise by erased parameter type.
        val oldApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public class Ctors {
                    ctor public Ctors();
                    ctor public Ctors(java.lang.CharSequence);
                    ctor public Ctors(double, double);
                  }
                }
            """
        val newApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public class Ctors {
                    ctor public Ctors();
                    ctor public Ctors(java.lang.String);
                    ctor public Ctors(int, int);
                  }
                }
            """
        val result = runDiff(oldApi, newApi)

        assertThat(result.events)
            .containsExactly(
                "start:1.0->2.0",
                "chgPkgStart:test.pkg",
                "chgClassStart:Ctors",
                "remCtor:double,double",
                "remCtor:java.lang.CharSequence",
                "addCtor:int,int",
                "addCtor:java.lang.String",
                "chgClassEnd:Ctors",
                "chgPkgEnd:test.pkg",
                "end",
            )
            .inOrder()
    }

    @Test
    fun `overloaded method removals and additions sort by name then canonical signature`() {
        val oldApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public class Methods {
                    ctor public Methods();
                    method public void beta();
                    method public void alpha(java.lang.CharSequence);
                    method public void alpha(double, double);
                  }
                }
            """
        val newApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public class Methods {
                    ctor public Methods();
                    method public void zeta();
                    method public void alpha(java.util.List<java.lang.String>);
                    method public void alpha(java.util.List<java.lang.Integer>);
                    method public void alpha(java.lang.String);
                    method public void alpha(int, int);
                  }
                }
            """
        val events = mutableListOf<String>()
        fun ApiMethod.sig(): String =
            "$name(${parameters.joinToString(",") { it.type.toTypeString() }})"
        ApiDiffer.diff(
            parse(oldApi, "old.txt"),
            parse(newApi, "new.txt"),
            ApiDiffOptions.builder("1.0", "2.0").build(),
            object : ApiDiffListener {
                override fun onChangedClassStart(
                    oldClass: ApiClass,
                    newClass: ApiClass,
                    changes: ApiClassChange,
                ) {
                    events.add("chgClassStart:${newClass.fullName}")
                }

                override fun onRemovedMethod(oldMethod: ApiMethod) {
                    events.add("rem:${oldMethod.sig()}")
                }

                override fun onAddedMethod(newMethod: ApiMethod) {
                    events.add("add:${newMethod.sig()}")
                }

                override fun onChangedClassEnd(
                    oldClass: ApiClass,
                    newClass: ApiClass,
                    stats: ApiClassDiffStats,
                ) {
                    events.add("chgClassEnd:${newClass.fullName}")
                }
            },
        )

        assertThat(events)
            .containsExactly(
                "chgClassStart:Methods",
                "rem:alpha(double,double)",
                "rem:alpha(java.lang.CharSequence)",
                "rem:beta()",
                "add:alpha(int,int)",
                "add:alpha(java.lang.String)",
                "add:alpha(java.util.List<java.lang.Integer>)",
                "add:alpha(java.util.List<java.lang.String>)",
                "add:zeta()",
                "chgClassEnd:Methods",
            )
            .inOrder()
    }

    @Test
    fun `field and enum constant removals and additions emit sorted by name`() {
        val oldApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public enum Color {
                    enum_constant public static final test.pkg.Color RED;
                    enum_constant public static final test.pkg.Color BLUE;
                  }
                  public class Fields {
                    ctor public Fields();
                    field public int ZETA;
                    field public int ALPHA;
                  }
                }
            """
        val newApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public enum Color {
                    enum_constant public static final test.pkg.Color YELLOW;
                    enum_constant public static final test.pkg.Color GREEN;
                  }
                  public class Fields {
                    ctor public Fields();
                    field public int OMEGA;
                    field public int BETA;
                  }
                }
            """
        val events = mutableListOf<String>()
        ApiDiffer.diff(
            parse(oldApi, "old.txt"),
            parse(newApi, "new.txt"),
            ApiDiffOptions.builder("1.0", "2.0").build(),
            object : ApiDiffListener {
                override fun onChangedClassStart(
                    oldClass: ApiClass,
                    newClass: ApiClass,
                    changes: ApiClassChange,
                ) {
                    events.add("chgClassStart:${newClass.fullName}")
                }

                override fun onRemovedField(oldField: ApiField) {
                    events.add("rem:${oldField.name}:enum=${oldField.isEnumConstant}")
                }

                override fun onAddedField(newField: ApiField) {
                    events.add("add:${newField.name}:enum=${newField.isEnumConstant}")
                }

                override fun onChangedClassEnd(
                    oldClass: ApiClass,
                    newClass: ApiClass,
                    stats: ApiClassDiffStats,
                ) {
                    events.add("chgClassEnd:${newClass.fullName}")
                }
            },
        )

        assertThat(events)
            .containsExactly(
                "chgClassStart:Color",
                "rem:BLUE:enum=true",
                "rem:RED:enum=true",
                "add:GREEN:enum=true",
                "add:YELLOW:enum=true",
                "chgClassEnd:Color",
                "chgClassStart:Fields",
                "rem:ALPHA:enum=false",
                "rem:ZETA:enum=false",
                "add:BETA:enum=false",
                "add:OMEGA:enum=false",
                "chgClassEnd:Fields",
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

        val summary = result.summary!!
        assertThat(summary.oldPackageCount).isEqualTo(1)
        assertThat(summary.newPackageCount).isEqualTo(1)
        assertThat(summary.packagesRemoved).isEqualTo(1)
        assertThat(summary.packagesAdded).isEqualTo(1)
        assertThat(summary.packagesChanged).isEqualTo(0)

        // Highest-level counts exclude classes inside added/removed packages.
        assertThat(summary.classesRemoved).isEqualTo(0)
        assertThat(summary.classesAdded).isEqualTo(0)
        assertThat(summary.percentDifference).isWithin(0.001).of(100.0)
    }

    @Test
    fun `changed classes bracket events interleave flat and buffer nested frames`() {
        val oldApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public class OuterUnchanged {
                    ctor public OuterUnchanged();
                  }
                  public static class OuterUnchanged.InnerChanged {
                    ctor public OuterUnchanged.InnerChanged();
                  }
                  public class Beta {
                    ctor public Beta();
                  }
                  public class OuterChanged {
                    ctor public OuterChanged();
                  }
                  public static interface OuterChanged.InnerChanged {
                  }
                  public class Alpha {
                    ctor public Alpha();
                  }
                }
            """
        val newApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public class Gamma {
                    ctor public Gamma();
                  }
                  public class OuterUnchanged {
                    ctor public OuterUnchanged();
                  }
                  public static class OuterUnchanged.InnerChanged implements java.lang.Cloneable {
                    ctor public OuterUnchanged.InnerChanged();
                  }
                  public class Beta implements java.io.Serializable {
                    ctor public Beta();
                  }
                  public class OuterChanged implements java.io.Serializable {
                    ctor public OuterChanged();
                  }
                  public static interface OuterChanged.InnerChanged extends java.io.Serializable {
                  }
                }
            """
        val result = runDiff(oldApi, newApi)

        assertThat(result.events)
            .containsExactly(
                "start:1.0->2.0",
                "chgPkgStart:test.pkg",
                "remClass:Alpha",
                "chgClassStart:Beta",
                "chgClassEnd:Beta",
                "addClass:Gamma",
                "chgClassStart:OuterChanged",
                "chgClassEnd:OuterChanged",
                "chgClassStart:OuterChanged.InnerChanged",
                "chgClassEnd:OuterChanged.InnerChanged",
                "chgClassStart:OuterUnchanged.InnerChanged",
                "chgClassEnd:OuterUnchanged.InnerChanged",
                "chgPkgEnd:test.pkg",
                "end",
            )
            .inOrder()
        assertThat(result.classStats.keys)
            .containsExactly(
                "Beta",
                "OuterChanged",
                "OuterChanged.InnerChanged",
                "OuterUnchanged.InnerChanged",
            )
        val summary = result.summary!!
        assertThat(summary.packagesChanged).isEqualTo(1)
        assertThat(summary.classesRemoved).isEqualTo(1)
        assertThat(summary.classesAdded).isEqualTo(1)
        assertThat(summary.classesChanged).isEqualTo(4)
    }

    @Test
    fun `nested classes emit flat in fullName order interleaved by status`() {
        val oldApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public class Outer {
                    ctor public Outer();
                    method public void stay();
                  }
                  public static class Outer.Changed {
                    ctor public Outer.Changed();
                    method public void oldMethod();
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
                    method public void stay();
                    method public void extra();
                  }
                  public static class Outer.Added {
                    ctor public Outer.Added();
                  }
                  public static class Outer.Added.Deep {
                    ctor public Outer.Added.Deep();
                  }
                  public static class Outer.Changed {
                    ctor public Outer.Changed();
                    method public void newMethod();
                  }
                }
            """
        val result = runDiff(oldApi, newApi)

        assertThat(result.events)
            .containsExactly(
                "start:1.0->2.0",
                "chgPkgStart:test.pkg",
                "chgClassStart:Outer",
                "addMethod:extra",
                "chgClassEnd:Outer",
                "addClass:Outer.Added",
                "addClass:Outer.Added.Deep",
                "chgClassStart:Outer.Changed",
                "remMethod:oldMethod",
                "addMethod:newMethod",
                "chgClassEnd:Outer.Changed",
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
    fun `class header changes cover kind superclass and interfaces`() {
        val oldApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public class Base {
                    ctor public Base();
                  }
                  public class ExplicitObject extends java.lang.Object {
                    ctor public ExplicitObject();
                  }
                  public class KindChange {
                    ctor public KindChange();
                  }
                  public class HeaderChange implements java.io.Serializable {
                    ctor public HeaderChange();
                    field public int goneField;
                  }
                  public class GenericIface implements java.lang.Comparable<java.lang.String> {
                    ctor public GenericIface();
                  }
                }
            """
        val newApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public class Base {
                    ctor public Base();
                  }
                  public class ExplicitObject {
                    ctor public ExplicitObject();
                  }
                  public interface KindChange {
                  }
                  public class HeaderChange extends test.pkg.Base implements java.lang.Cloneable {
                    ctor public HeaderChange();
                    ctor public HeaderChange(int);
                    ctor public HeaderChange(int, int);
                    field public int addedField;
                  }
                  public class GenericIface implements java.lang.Comparable<java.lang.Integer> {
                    ctor public GenericIface();
                  }
                }
            """
        val result = runDiff(oldApi, newApi)

        // Explicit and omitted java.lang.Object superclasses on a class produce no diff.
        assertThat(result.classChanges).doesNotContainKey("ExplicitObject")

        // Class (java.lang.Object) -> interface (null) normalizes effective superclass to equal.
        val kindChange = result.classChanges.getValue("KindChange")
        assertThat(kindChange.hasKindChanged()).isTrue()
        assertThat(kindChange.hasSuperClassChanged()).isFalse()
        assertThat(kindChange.hasDeclarationChanges()).isTrue()

        val headerChange = result.classChanges.getValue("HeaderChange")
        assertThat(headerChange.hasKindChanged()).isFalse()
        assertThat(headerChange.hasSuperClassChanged()).isTrue()
        assertThat(headerChange.removedInterfaces.map { it.qualifiedName })
            .containsExactly("java.io.Serializable")
        assertThat(headerChange.addedInterfaces.map { it.qualifiedName })
            .containsExactly("java.lang.Cloneable")
        assertThrows(UnsupportedOperationException::class.java) {
            (headerChange.removedInterfaces as MutableList).clear()
        }
        assertThat(result.events)
            .containsAtLeast(
                "addCtor:int",
                "addCtor:int,int",
                "remField:goneField",
                "addField:addedField",
            )
            .inOrder()

        val genericIfaceChange = result.classChanges.getValue("GenericIface")
        assertThat(genericIfaceChange.removedInterfaces.map { it.toTypeString() })
            .containsExactly("java.lang.Comparable<java.lang.String>")
        assertThat(genericIfaceChange.addedInterfaces.map { it.toTypeString() })
            .containsExactly("java.lang.Comparable<java.lang.Integer>")
    }

    @Test
    fun `changed constructors sort canonically cover added throws and trigger isolated class diffs`() {
        val oldApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public class CtorOnly {
                    ctor public CtorOnly(String) throws java.io.IOException;
                    ctor public CtorOnly(int, int) throws java.lang.IllegalStateException, java.io.IOException;
                  }
                }
            """
        val newApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public class CtorOnly {
                    ctor public CtorOnly(String) throws java.lang.IllegalArgumentException;
                    ctor public CtorOnly(int, int) throws java.lang.UnsupportedOperationException, java.lang.IllegalArgumentException;
                  }
                }
            """
        val result = runDiff(oldApi, newApi)

        // CodebaseComparator visits fewer-parameter CtorOnly(String) first; canonical ordering
        // re-sorts element-wise by erased parameter types so (int,int) precedes (java.lang.String).
        assertThat(result.events)
            .containsExactly(
                "start:1.0->2.0",
                "chgPkgStart:test.pkg",
                "chgClassStart:CtorOnly",
                "chgCtor:int,int",
                "chgCtor:java.lang.String",
                "chgClassEnd:CtorOnly",
                "chgPkgEnd:test.pkg",
                "end",
            )
            .inOrder()

        val twoIntChange = result.constructorChanges.getValue("CtorOnly(int,int)")
        assertThat(twoIntChange.removedThrowsTypes.map { it.toTypeString() })
            .containsExactly("java.io.IOException", "java.lang.IllegalStateException")
            .inOrder()
        assertThat(twoIntChange.addedThrowsTypes.map { it.toTypeString() })
            .containsExactly(
                "java.lang.IllegalArgumentException",
                "java.lang.UnsupportedOperationException",
            )
            .inOrder()
        assertThrows(UnsupportedOperationException::class.java) {
            (twoIntChange.removedThrowsTypes as MutableList).clear()
        }
        assertThrows(UnsupportedOperationException::class.java) {
            (twoIntChange.addedThrowsTypes as MutableList).clear()
        }

        val stringChange = result.constructorChanges.getValue("CtorOnly(java.lang.String)")
        assertThat(stringChange.removedThrowsTypes.map { it.toTypeString() })
            .containsExactly("java.io.IOException")
        assertThat(stringChange.addedThrowsTypes.map { it.toTypeString() })
            .containsExactly("java.lang.IllegalArgumentException")
    }

    @Test
    fun `changed methods sort overloads canonically and cover isolated return type diffs`() {
        val oldApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public class MethodOnly {
                    ctor public MethodOnly();
                    method public java.util.List<java.lang.String> overload(String);
                    method public void overload(int, int);
                  }
                }
            """
        val newApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public class MethodOnly {
                    ctor public MethodOnly();
                    method public java.util.List<java.lang.Integer> overload(String);
                    method public void overload(int, int) throws java.io.IOException;
                  }
                }
            """
        val events = mutableListOf<String>()
        val changesBySig = mutableMapOf<String, ApiMethodChange>()
        ApiDiffer.diff(
            parse(oldApi, "old.txt"),
            parse(newApi, "new.txt"),
            ApiDiffOptions.builder("1.0", "2.0").build(),
            object : ApiDiffListener {
                override fun onChangedClassStart(
                    oldClass: ApiClass,
                    newClass: ApiClass,
                    changes: ApiClassChange,
                ) {
                    events.add("chgClassStart:${newClass.fullName}")
                }

                override fun onChangedMethod(
                    oldMethod: ApiMethod,
                    newMethod: ApiMethod,
                    changes: ApiMethodChange,
                ) {
                    val params = newMethod.parameters.joinToString(",") { it.type.toTypeString() }
                    val sig = "${newMethod.name}($params)"
                    events.add("chgMethod:$sig")
                    changesBySig[sig] = changes
                }

                override fun onChangedClassEnd(
                    oldClass: ApiClass,
                    newClass: ApiClass,
                    stats: ApiClassDiffStats,
                ) {
                    events.add("chgClassEnd:${newClass.fullName}")
                }
            },
        )

        // CodebaseComparator visits fewer-parameter overload(String) first; METHOD_COMPARATOR
        // re-sorts overloads element-wise so overload(int,int) precedes overload(java.lang.String).
        assertThat(events)
            .containsExactly(
                "chgClassStart:MethodOnly",
                "chgMethod:overload(int,int)",
                "chgMethod:overload(java.lang.String)",
                "chgClassEnd:MethodOnly",
            )
            .inOrder()

        val returnOnly = changesBySig.getValue("overload(java.lang.String)")
        assertThat(returnOnly.hasReturnTypeChanged()).isTrue()
        assertThat(returnOnly.removedThrowsTypes).isEmpty()
        assertThat(returnOnly.addedThrowsTypes).isEmpty()

        val throwsOnly = changesBySig.getValue("overload(int,int)")
        assertThat(throwsOnly.hasReturnTypeChanged()).isFalse()
        assertThat(throwsOnly.removedThrowsTypes).isEmpty()
        assertThat(throwsOnly.addedThrowsTypes.map { it.toTypeString() })
            .containsExactly("java.io.IOException")
    }

    @Test
    fun `member changes cover return type throws constant values and canonical ordering`() {
        val oldApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public class Sample {
                    ctor public Sample(int) throws java.io.IOException;
                    ctor public Sample(String);
                    method public int compute() throws java.io.IOException;
                    method public <E extends java.io.IOException, F extends java.io.IOException> void fail() throws E;
                    method public void goneMethod();
                    field public static final int CONST = 1;
                    field public static final int DROPPED_CONST = 42;
                    field public static final int GAINED_CONST;
                    field public static final byte KIND_CONST = 1;
                    field public int goneField;
                    field public int widened;
                  }
                }
            """
        val newApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public class Sample {
                    ctor public Sample(int);
                    ctor public Sample(long);
                    ctor public Sample(double);
                    method public void addedMethod();
                    method public long compute() throws java.lang.IllegalStateException;
                    method public <E extends java.io.IOException, F extends java.io.IOException> void fail() throws F;
                    field public static final int CONST = 2;
                    field public static final int DROPPED_CONST;
                    field public static final int GAINED_CONST = 7;
                    field public static final int KIND_CONST = 1;
                    field public int addedField;
                    field public long widened;
                  }
                }
            """
        val result = runDiff(oldApi, newApi)

        assertThat(result.events)
            .containsExactly(
                "start:1.0->2.0",
                "chgPkgStart:test.pkg",
                "chgClassStart:Sample",
                "remCtor:java.lang.String",
                "addCtor:double",
                "addCtor:long",
                "chgCtor:int",
                "remMethod:goneMethod",
                "addMethod:addedMethod",
                "chgMethod:compute",
                "chgMethod:fail",
                "remField:goneField",
                "addField:addedField",
                "chgField:CONST",
                "chgField:DROPPED_CONST",
                "chgField:GAINED_CONST",
                "chgField:KIND_CONST",
                "chgField:widened",
                "chgClassEnd:Sample",
                "chgPkgEnd:test.pkg",
                "end",
            )
            .inOrder()

        assertThat(
                result.constructorChanges.getValue("Sample(int)").removedThrowsTypes.map {
                    it.toErasedTypeString()
                }
            )
            .containsExactly("java.io.IOException")

        val computeChange = result.methodChanges.getValue("Sample.compute")
        assertThat(computeChange.hasReturnTypeChanged()).isTrue()
        assertThat(computeChange.removedThrowsTypes.map { it.toErasedTypeString() })
            .containsExactly("java.io.IOException")
        assertThat(computeChange.addedThrowsTypes.map { it.toErasedTypeString() })
            .containsExactly("java.lang.IllegalStateException")

        val failChange = result.methodChanges.getValue("Sample.fail")
        assertThat(failChange.hasReturnTypeChanged()).isFalse()
        assertThat(failChange.removedThrowsTypes.map { it.toTypeString() }).containsExactly("E")
        assertThat(failChange.addedThrowsTypes.map { it.toTypeString() }).containsExactly("F")

        val constChange = result.fieldChanges.getValue("Sample.CONST")
        assertThat(constChange.hasTypeChanged()).isFalse()
        assertThat(constChange.hasConstantValueChanged()).isTrue()
        assertThat(constChange.hasEnumConstantChanged()).isFalse()

        val droppedConstChange = result.fieldChanges.getValue("Sample.DROPPED_CONST")
        assertThat(droppedConstChange.hasTypeChanged()).isFalse()
        assertThat(droppedConstChange.hasConstantValueChanged()).isTrue()
        assertThat(droppedConstChange.hasEnumConstantChanged()).isFalse()

        val gainedConstChange = result.fieldChanges.getValue("Sample.GAINED_CONST")
        assertThat(gainedConstChange.hasTypeChanged()).isFalse()
        assertThat(gainedConstChange.hasConstantValueChanged()).isTrue()
        assertThat(gainedConstChange.hasEnumConstantChanged()).isFalse()

        val kindConstChange = result.fieldChanges.getValue("Sample.KIND_CONST")
        assertThat(kindConstChange.hasTypeChanged()).isTrue()
        assertThat(kindConstChange.hasConstantValueChanged()).isTrue()
        assertThat(kindConstChange.hasEnumConstantChanged()).isFalse()

        val widenedChange = result.fieldChanges.getValue("Sample.widened")
        assertThat(widenedChange.hasTypeChanged()).isTrue()
        assertThat(widenedChange.hasConstantValueChanged()).isFalse()
        assertThat(widenedChange.hasEnumConstantChanged()).isFalse()

        val sampleStats = result.classStats.getValue("Sample")
        assertThat(sampleStats.oldLocalMemberCount).isEqualTo(11)
        assertThat(sampleStats.newLocalMemberCount).isEqualTo(12)
        assertThat(sampleStats.constructorsRemoved).isEqualTo(1)
        assertThat(sampleStats.constructorsAdded).isEqualTo(2)
        assertThat(sampleStats.constructorsChanged).isEqualTo(1)
        assertThat(sampleStats.methodsRemoved).isEqualTo(1)
        assertThat(sampleStats.methodsAdded).isEqualTo(1)
        assertThat(sampleStats.methodsChanged).isEqualTo(2)
        assertThat(sampleStats.fieldsRemoved).isEqualTo(1)
        assertThat(sampleStats.fieldsAdded).isEqualTo(1)
        assertThat(sampleStats.fieldsChanged).isEqualTo(5)
        assertThat(sampleStats.totalMemberChanges).isEqualTo(15)
        assertThat(sampleStats.percentDifference).isWithin(0.001).of(100.0)

        val summary = result.summary!!
        assertThat(summary.packagesChanged).isEqualTo(1)
        assertThat(summary.classesChanged).isEqualTo(1)
        assertThat(summary.constructorsRemoved).isEqualTo(1)
        assertThat(summary.constructorsAdded).isEqualTo(2)
        assertThat(summary.constructorsChanged).isEqualTo(1)
        assertThat(summary.methodsRemoved).isEqualTo(1)
        assertThat(summary.methodsAdded).isEqualTo(1)
        assertThat(summary.methodsChanged).isEqualTo(2)
        assertThat(summary.fieldsRemoved).isEqualTo(1)
        assertThat(summary.fieldsAdded).isEqualTo(1)
        assertThat(summary.fieldsChanged).isEqualTo(5)
    }

    @Test
    fun `field-only class changes and enum constant transitions are reported`() {
        val oldApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public enum Color {
                    enum_constant public static final test.pkg.Color RED;
                    field public static final test.pkg.Color GREEN;
                  }
                  public class FieldOnly {
                    field public int count;
                  }
                }
            """
        val newApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public enum Color {
                    field public static final test.pkg.Color RED;
                    enum_constant public static final test.pkg.Color GREEN;
                  }
                  public class FieldOnly {
                    field public long count;
                  }
                }
            """
        val result = runDiff(oldApi, newApi)

        assertThat(result.events)
            .containsExactly(
                "start:1.0->2.0",
                "chgPkgStart:test.pkg",
                "chgClassStart:Color",
                "chgField:GREEN",
                "chgField:RED",
                "chgClassEnd:Color",
                "chgClassStart:FieldOnly",
                "chgField:count",
                "chgClassEnd:FieldOnly",
                "chgPkgEnd:test.pkg",
                "end",
            )
            .inOrder()

        val redChange = result.fieldChanges.getValue("Color.RED")
        assertThat(redChange.hasTypeChanged()).isFalse()
        assertThat(redChange.hasConstantValueChanged()).isFalse()
        assertThat(redChange.hasEnumConstantChanged()).isTrue()

        val greenChange = result.fieldChanges.getValue("Color.GREEN")
        assertThat(greenChange.hasTypeChanged()).isFalse()
        assertThat(greenChange.hasConstantValueChanged()).isFalse()
        assertThat(greenChange.hasEnumConstantChanged()).isTrue()

        val countChange = result.fieldChanges.getValue("FieldOnly.count")
        assertThat(countChange.hasTypeChanged()).isTrue()
        assertThat(countChange.hasConstantValueChanged()).isFalse()
        assertThat(countChange.hasEnumConstantChanged()).isFalse()
    }

    @Test
    fun `constructor and field modifier changes and native filtering are tracked`() {
        val oldApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public class CtorModOnly {
                    ctor public CtorModOnly();
                  }
                  public class FieldModOnly {
                    ctor public FieldModOnly();
                    field public volatile int count;
                  }
                  public class NativeOnly {
                    ctor public NativeOnly();
                    method public native void nativeWork();
                  }
                }
            """
        val newApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public class CtorModOnly {
                    ctor @Deprecated public CtorModOnly();
                  }
                  public class FieldModOnly {
                    ctor public FieldModOnly();
                    field public final int count;
                  }
                  public class NativeOnly {
                    ctor public NativeOnly();
                    method public void nativeWork();
                  }
                }
            """
        val defaultResult = runDiff(oldApi, newApi)

        // native is ignored when shouldTrackImplementationModifiers == false.
        assertThat(defaultResult.classChanges).doesNotContainKey("NativeOnly")

        val ctorChange = defaultResult.constructorChanges.getValue("CtorModOnly()")
        assertThat(ctorChange.modifierChanges.addedModifiers)
            .containsExactly(ApiModifier.DEPRECATED)
        assertThat(ctorChange.modifierChanges.removedModifiers).isEmpty()

        val fieldChange = defaultResult.fieldChanges.getValue("FieldModOnly.count")
        assertThat(fieldChange.modifierChanges.addedModifiers).containsExactly(ApiModifier.FINAL)
        assertThat(fieldChange.modifierChanges.removedModifiers)
            .containsExactly(ApiModifier.VOLATILE)

        val withImplMods =
            runDiff(
                oldApi,
                newApi,
                ApiDiffOptions.builder("1.0", "2.0")
                    .setShouldTrackImplementationModifiers(true)
                    .build(),
            )
        val nativeChange = withImplMods.methodChanges.getValue("NativeOnly.nativeWork")
        assertThat(nativeChange.modifierChanges.removedModifiers)
            .containsExactly(ApiModifier.NATIVE)
        assertThat(nativeChange.modifierChanges.addedModifiers).isEmpty()
    }

    @Test
    fun `visibility-only changes are tracked on classes constructors methods and fields`() {
        val oldApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  protected class VisClass {
                    ctor protected VisClass();
                  }
                  public class CtorVisOnly {
                    ctor protected CtorVisOnly();
                  }
                  public class MethodVisOnly {
                    ctor public MethodVisOnly();
                    method protected void run();
                  }
                  public class FieldVisOnly {
                    ctor public FieldVisOnly();
                    field public int value;
                  }
                }
            """
        val newApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public class VisClass {
                    ctor protected VisClass();
                  }
                  public class CtorVisOnly {
                    ctor public CtorVisOnly();
                  }
                  public class MethodVisOnly {
                    ctor public MethodVisOnly();
                    method public void run();
                  }
                  public class FieldVisOnly {
                    ctor public FieldVisOnly();
                    field protected int value;
                  }
                }
            """
        val result = runDiff(oldApi, newApi)

        val classVis = result.classChanges.getValue("VisClass").modifierChanges
        assertThat(classVis.isEmpty).isFalse()
        assertThat(classVis.addedModifiers).isEmpty()
        assertThat(classVis.removedModifiers).isEmpty()
        assertThat(classVis.hasVisibilityChanged()).isTrue()
        assertThat(classVis.oldVisibility).isEqualTo(ApiVisibility.PROTECTED)
        assertThat(classVis.newVisibility).isEqualTo(ApiVisibility.PUBLIC)

        val ctorVis = result.constructorChanges.getValue("CtorVisOnly()").modifierChanges
        assertThat(ctorVis.isEmpty).isFalse()
        assertThat(ctorVis.addedModifiers).isEmpty()
        assertThat(ctorVis.removedModifiers).isEmpty()
        assertThat(ctorVis.hasVisibilityChanged()).isTrue()
        assertThat(ctorVis.oldVisibility).isEqualTo(ApiVisibility.PROTECTED)
        assertThat(ctorVis.newVisibility).isEqualTo(ApiVisibility.PUBLIC)

        val methodVis = result.methodChanges.getValue("MethodVisOnly.run").modifierChanges
        assertThat(methodVis.isEmpty).isFalse()
        assertThat(methodVis.addedModifiers).isEmpty()
        assertThat(methodVis.removedModifiers).isEmpty()
        assertThat(methodVis.hasVisibilityChanged()).isTrue()
        assertThat(methodVis.oldVisibility).isEqualTo(ApiVisibility.PROTECTED)
        assertThat(methodVis.newVisibility).isEqualTo(ApiVisibility.PUBLIC)

        val fieldVis = result.fieldChanges.getValue("FieldVisOnly.value").modifierChanges
        assertThat(fieldVis.isEmpty).isFalse()
        assertThat(fieldVis.addedModifiers).isEmpty()
        assertThat(fieldVis.removedModifiers).isEmpty()
        assertThat(fieldVis.hasVisibilityChanged()).isTrue()
        assertThat(fieldVis.oldVisibility).isEqualTo(ApiVisibility.PUBLIC)
        assertThat(fieldVis.newVisibility).isEqualTo(ApiVisibility.PROTECTED)
    }

    @Test
    fun `modifier visibility and deprecation changes are tracked`() {
        val oldApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  protected class ModChange {
                    ctor protected ModChange();
                  }
                  @Deprecated public class AlreadyDeprecated {
                    ctor public AlreadyDeprecated();
                  }
                  public class ImplMods {
                    ctor public ImplMods();
                    method public synchronized void work();
                  }
                }
            """
        val newApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  @Deprecated public final class ModChange {
                    ctor protected ModChange();
                  }
                  @Deprecated(forRemoval=true) public class AlreadyDeprecated {
                    ctor public AlreadyDeprecated();
                  }
                  public class ImplMods {
                    ctor public ImplMods();
                    method public void work();
                  }
                }
            """
        val defaultResult = runDiff(oldApi, newApi)

        // synchronized is ignored when shouldTrackImplementationModifiers == false.
        assertThat(defaultResult.classChanges).doesNotContainKey("ImplMods")

        val modChange = defaultResult.classChanges.getValue("ModChange")
        assertThat(modChange.modifierChanges.hasVisibilityChanged()).isTrue()
        assertThat(modChange.modifierChanges.oldVisibility).isEqualTo(ApiVisibility.PROTECTED)
        assertThat(modChange.modifierChanges.newVisibility).isEqualTo(ApiVisibility.PUBLIC)
        assertThat(modChange.modifierChanges.addedModifiers)
            .containsExactly(ApiModifier.DEPRECATED, ApiModifier.FINAL)
        assertThat(modChange.isNewlyDeprecated).isTrue()

        val alreadyDeprecated = defaultResult.classChanges.getValue("AlreadyDeprecated")
        assertThat(alreadyDeprecated.isNewlyDeprecated).isFalse()
        assertThat(alreadyDeprecated.modifierChanges.hasDeprecatedForRemovalChanged()).isTrue()
        assertThat(alreadyDeprecated.modifierChanges.isOldDeprecatedForRemoval).isFalse()
        assertThat(alreadyDeprecated.modifierChanges.isNewDeprecatedForRemoval).isTrue()

        val withImplMods =
            runDiff(
                oldApi,
                newApi,
                ApiDiffOptions.builder("1.0", "2.0")
                    .setShouldTrackImplementationModifiers(true)
                    .build(),
            )
        val workChange = withImplMods.methodChanges.getValue("ImplMods.work")
        assertThat(workChange.modifierChanges.removedModifiers)
            .containsExactly(ApiModifier.SYNCHRONIZED)
        assertThat(workChange.modifierChanges.hasVisibilityChanged()).isFalse()
        assertThat(workChange.modifierChanges.oldVisibility).isNull()
        assertThat(workChange.modifierChanges.newVisibility).isNull()
    }

    @Test
    fun `forRemoval persistence and member transitions are tracked`() {
        val oldApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  @Deprecated(forRemoval=true) public class StillForRemovalUnchanged {
                    ctor public StillForRemovalUnchanged();
                  }
                  @Deprecated(forRemoval=true) public class StillForRemovalChanged {
                    ctor public StillForRemovalChanged();
                  }
                  public class MemberForRemoval {
                    ctor public MemberForRemoval();
                    method @Deprecated public void markForRemoval();
                    field @Deprecated(forRemoval=true) public static final int CLEAR_FOR_REMOVAL = 1;
                  }
                }
            """
        val newApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  @Deprecated(forRemoval=true) public class StillForRemovalUnchanged {
                    ctor public StillForRemovalUnchanged();
                  }
                  @Deprecated(forRemoval=true) public final class StillForRemovalChanged {
                    ctor public StillForRemovalChanged();
                  }
                  public class MemberForRemoval {
                    ctor public MemberForRemoval();
                    method @Deprecated(forRemoval=true) public void markForRemoval();
                    field @Deprecated public static final int CLEAR_FOR_REMOVAL = 1;
                  }
                }
            """
        val result = runDiff(oldApi, newApi)

        assertThat(result.classChanges).doesNotContainKey("StillForRemovalUnchanged")

        val stillChanged = result.classChanges.getValue("StillForRemovalChanged")
        assertThat(stillChanged.isNewlyDeprecated).isFalse()
        assertThat(stillChanged.modifierChanges.addedModifiers).containsExactly(ApiModifier.FINAL)
        assertThat(stillChanged.modifierChanges.isOldDeprecatedForRemoval).isTrue()
        assertThat(stillChanged.modifierChanges.isNewDeprecatedForRemoval).isTrue()
        assertThat(stillChanged.modifierChanges.hasDeprecatedForRemovalChanged()).isFalse()

        val methodChange = result.methodChanges.getValue("MemberForRemoval.markForRemoval")
        assertThat(methodChange.modifierChanges.isOldDeprecatedForRemoval).isFalse()
        assertThat(methodChange.modifierChanges.isNewDeprecatedForRemoval).isTrue()
        assertThat(methodChange.modifierChanges.hasDeprecatedForRemovalChanged()).isTrue()

        val fieldChange = result.fieldChanges.getValue("MemberForRemoval.CLEAR_FOR_REMOVAL")
        assertThat(fieldChange.modifierChanges.isOldDeprecatedForRemoval).isTrue()
        assertThat(fieldChange.modifierChanges.isNewDeprecatedForRemoval).isFalse()
        assertThat(fieldChange.modifierChanges.hasDeprecatedForRemovalChanged()).isTrue()
    }

    @Test
    fun `parameter type changes are tracked on matched callables`() {
        val oldApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public class Box {
                    ctor public Box(String[]);
                    ctor public Box(int, String[]);
                    method public void set(String[]);
                    method public void setMulti(int, String[]);
                    method public int returnOnly(int);
                  }
                }
            """
        val newApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public class Box {
                    ctor public Box(String...);
                    ctor public Box(int, String...);
                    method public void set(String...);
                    method public void setMulti(int, String...);
                    method public long returnOnly(int);
                  }
                }
            """
        val result =
            runDiff(
                oldApi,
                newApi,
                ApiDiffOptions.builder("1.0", "2.0")
                    .setShouldMergeSingleSignatureChanges(false)
                    .build(),
            )

        val ctorChange = result.constructorChanges.getValue("Box(java.lang.String...)")
        assertThat(ctorChange.hasParameterTypesChanged()).isTrue()
        assertThat(ctorChange.parameterChanges).hasSize(1)
        assertThat(ctorChange.parameterChanges[0].index).isEqualTo(0)
        assertThat(ctorChange.parameterChanges[0].hasTypeChanged()).isTrue()
        assertThat(ctorChange.parameterChanges[0].oldParameter.type.toTypeString())
            .isEqualTo("java.lang.String[]")
        assertThat(ctorChange.parameterChanges[0].newParameter.type.toTypeString())
            .isEqualTo("java.lang.String...")

        val multiCtorChange = result.constructorChanges.getValue("Box(int,java.lang.String...)")
        assertThat(multiCtorChange.hasParameterTypesChanged()).isTrue()
        assertThat(multiCtorChange.parameterChanges).hasSize(1)
        assertThat(multiCtorChange.parameterChanges[0].index).isEqualTo(1)
        assertThat(multiCtorChange.parameterChanges[0].hasTypeChanged()).isTrue()

        val setChange = result.methodChanges.getValue("Box.set")
        assertThat(setChange.hasParameterTypesChanged()).isTrue()
        assertThat(setChange.parameterChanges).hasSize(1)
        assertThat(setChange.parameterChanges[0].index).isEqualTo(0)
        assertThat(setChange.parameterChanges[0].hasTypeChanged()).isTrue()
        assertThat(setChange.parameterChanges[0].oldParameter.type.toTypeString())
            .isEqualTo("java.lang.String[]")
        assertThat(setChange.parameterChanges[0].newParameter.type.toTypeString())
            .isEqualTo("java.lang.String...")

        val multiSetChange = result.methodChanges.getValue("Box.setMulti")
        assertThat(multiSetChange.hasParameterTypesChanged()).isTrue()
        assertThat(multiSetChange.parameterChanges).hasSize(1)
        assertThat(multiSetChange.parameterChanges[0].index).isEqualTo(1)
        assertThat(multiSetChange.parameterChanges[0].hasTypeChanged()).isTrue()

        val returnOnlyChange = result.methodChanges.getValue("Box.returnOnly")
        assertThat(returnOnlyChange.hasReturnTypeChanged()).isTrue()
        assertThat(returnOnlyChange.hasParameterTypesChanged()).isFalse()
        assertThat(returnOnlyChange.parameterChanges).isEmpty()
    }

    @Test
    fun `single signature changes merge only when option is enabled`() {
        val oldApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public class Box {
                    ctor public Box(int);
                    method public void set(int);
                    method public void resize(int);
                  }
                }
            """
        val newApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public class Box {
                    ctor public Box(String);
                    method public void set(String);
                    method public void resize(int, int);
                  }
                }
            """
        val merged = runDiff(oldApi, newApi)
        assertThat(merged.events)
            .containsExactly(
                "start:1.0->2.0",
                "chgPkgStart:test.pkg",
                "chgClassStart:Box",
                "chgCtor:java.lang.String",
                "chgMethod:resize",
                "chgMethod:set",
                "chgClassEnd:Box",
                "chgPkgEnd:test.pkg",
                "end",
            )
            .inOrder()

        val ctorChange = merged.constructorChanges.getValue("Box(java.lang.String)")
        assertThat(ctorChange.hasParameterTypesChanged()).isTrue()
        assertThat(ctorChange.parameterChanges).hasSize(1)
        assertThat(ctorChange.parameterChanges[0].hasTypeChanged()).isTrue()

        val setChange = merged.methodChanges.getValue("Box.set")
        assertThat(setChange.hasParameterTypesChanged()).isTrue()
        assertThat(setChange.parameterChanges).hasSize(1)
        assertThat(setChange.parameterChanges[0].hasTypeChanged()).isTrue()

        val resizeChange = merged.methodChanges.getValue("Box.resize")
        assertThat(resizeChange.hasParameterTypesChanged()).isTrue()
        assertThat(resizeChange.parameterChanges).isEmpty()

        val unmerged =
            runDiff(
                oldApi,
                newApi,
                ApiDiffOptions.builder("1.0", "2.0")
                    .setShouldMergeSingleSignatureChanges(false)
                    .build(),
            )
        assertThat(unmerged.events)
            .containsExactly(
                "start:1.0->2.0",
                "chgPkgStart:test.pkg",
                "chgClassStart:Box",
                "remCtor:int",
                "addCtor:java.lang.String",
                "remMethod:resize",
                "remMethod:set",
                "addMethod:resize",
                "addMethod:set",
                "chgClassEnd:Box",
                "chgPkgEnd:test.pkg",
                "end",
            )
            .inOrder()
    }

    @Test
    fun `single signature merge skips disjoint targetLanguages and multi-overload edits`() {
        val oldApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public class Sample {
                    ctor @InaccessibleFromKotlin public Sample(int);
                    method @InaccessibleFromKotlin public void splitLang(int);
                    method public void keepOverload();
                    method public void keepOverload(int);
                    method public void twoToOne(int);
                    method public void twoToOne(long);
                    method public void oneToTwo(int);
                    method public void twoToTwo(int);
                    method public void twoToTwo(long);
                  }
                }
            """
        val newApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public class Sample {
                    ctor @KotlinOnly public Sample(String);
                    method @KotlinOnly public void splitLang(String);
                    method public void keepOverload();
                    method public void keepOverload(String);
                    method public void twoToOne(String);
                    method public void oneToTwo(String);
                    method public void oneToTwo(boolean);
                    method public void twoToTwo(String);
                    method public void twoToTwo(boolean);
                  }
                }
            """
        val result = runDiff(oldApi, newApi)

        assertThat(result.events)
            .containsExactly(
                "start:1.0->2.0",
                "chgPkgStart:test.pkg",
                "chgClassStart:Sample",
                "remCtor:int",
                "addCtor:java.lang.String",
                "remMethod:oneToTwo",
                "remMethod:splitLang",
                "remMethod:twoToOne",
                "remMethod:twoToOne",
                "remMethod:twoToTwo",
                "remMethod:twoToTwo",
                "addMethod:oneToTwo",
                "addMethod:oneToTwo",
                "addMethod:splitLang",
                "addMethod:twoToOne",
                "addMethod:twoToTwo",
                "addMethod:twoToTwo",
                "chgMethod:keepOverload",
                "chgClassEnd:Sample",
                "chgPkgEnd:test.pkg",
                "end",
            )
            .inOrder()
        assertThat(result.constructorChanges).isEmpty()
        assertThat(result.methodChanges.keys).containsExactly("Sample.keepOverload")
        assertThat(result.methodChanges.getValue("Sample.keepOverload").hasParameterTypesChanged())
            .isTrue()
    }

    @Test
    fun `annotations track added removed paired changed and filters`() {
        val oldApi =
            """
                // Signature format: 5.0
                package @test.pkg.PkgAnn("v1") test.pkg {
                  @java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.RUNTIME) public @interface Ann {
                    method public String value();
                  }
                  @java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.RUNTIME) public @interface Ignored {
                  }
                  @java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.RUNTIME) public @interface PkgAnn {
                    method public String value();
                  }
                  @java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.RUNTIME) public @interface RemovedAnn {
                  }
                  @test.pkg.Ann("old") @test.pkg.RemovedAnn @test.pkg.Ignored public class Target {
                    ctor @test.pkg.Ann("c1") public Target();
                    method public void take(@test.pkg.Ann("p1") int x);
                    field @test.pkg.RemovedAnn public int value;
                  }
                }
            """
        val newApi =
            """
                // Signature format: 5.0
                package @test.pkg.PkgAnn("v2") test.pkg {
                  @java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.RUNTIME) public @interface AddedAnn {
                  }
                  @java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.RUNTIME) public @interface Ann {
                    method public String value();
                  }
                  @java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.RUNTIME) public @interface Ignored {
                  }
                  @java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.RUNTIME) public @interface PkgAnn {
                    method public String value();
                  }
                  @test.pkg.Ann("new") @test.pkg.AddedAnn public class Target {
                    ctor @test.pkg.Ann("c2") public Target();
                    method public void take(@test.pkg.Ann("p2") int x);
                    field @test.pkg.AddedAnn public int value;
                  }
                }
            """
        val options =
            ApiDiffOptions.builder("1.0", "2.0")
                .setAnnotationFilter { it.qualifiedName != "test.pkg.Ignored" }
                .build()
        val result = runDiff(oldApi, newApi, options)

        val pkgChange = result.packageChanges.getValue("test.pkg")
        assertThat(pkgChange.hasDeclarationChanges()).isTrue()
        assertThat(pkgChange.annotationChanges.changed.map { it.oldAnnotation.qualifiedName })
            .containsExactly("test.pkg.PkgAnn")

        val classAnn = result.classChanges.getValue("Target").annotationChanges
        assertThat(classAnn.removed.map { it.qualifiedName }).containsExactly("test.pkg.RemovedAnn")
        assertThat(classAnn.added.map { it.qualifiedName }).containsExactly("test.pkg.AddedAnn")
        assertThat(classAnn.changed).hasSize(1)
        assertThat(classAnn.changed[0].oldAnnotation.explicitAttributeValue("value")?.asString())
            .isEqualTo("old")
        assertThat(classAnn.changed[0].newAnnotation.explicitAttributeValue("value")?.asString())
            .isEqualTo("new")

        val ctorAnn = result.constructorChanges.getValue("Target()").annotationChanges
        assertThat(ctorAnn.removed).isEmpty()
        assertThat(ctorAnn.added).isEmpty()
        assertThat(ctorAnn.changed).hasSize(1)
        assertThat(ctorAnn.changed[0].oldAnnotation.explicitAttributeValue("value")?.asString())
            .isEqualTo("c1")
        assertThat(ctorAnn.changed[0].newAnnotation.explicitAttributeValue("value")?.asString())
            .isEqualTo("c2")

        val takeChange = result.methodChanges.getValue("Target.take")
        assertThat(takeChange.hasParameterTypesChanged()).isFalse()
        assertThat(takeChange.parameterChanges).hasSize(1)
        assertThat(takeChange.parameterChanges[0].index).isEqualTo(0)
        assertThat(takeChange.parameterChanges[0].hasTypeChanged()).isFalse()
        assertThat(takeChange.parameterChanges[0].annotationChanges.changed).hasSize(1)

        val fieldAnn = result.fieldChanges.getValue("Target.value").annotationChanges
        assertThat(fieldAnn.removed.map { it.qualifiedName }).containsExactly("test.pkg.RemovedAnn")
        assertThat(fieldAnn.added.map { it.qualifiedName }).containsExactly("test.pkg.AddedAnn")
        assertThat(fieldAnn.changed).isEmpty()

        val noPkgAnn =
            runDiff(
                oldApi,
                newApi,
                options.toBuilder().setShouldTrackPackageAnnotations(false).build(),
            )
        assertThat(noPkgAnn.packageChanges.getValue("test.pkg").hasDeclarationChanges()).isFalse()

        val noAnn =
            runDiff(
                oldApi,
                newApi,
                options.toBuilder().setShouldTrackAnnotations(false).build(),
            )
        assertThat(noAnn.packageChanges.getValue("test.pkg").hasDeclarationChanges()).isFalse()
        assertThat(noAnn.classChanges).doesNotContainKey("Target")
        assertThat(noAnn.constructorChanges).isEmpty()
        assertThat(noAnn.methodChanges).isEmpty()
        assertThat(noAnn.fieldChanges).isEmpty()
    }

    @Test
    fun `repeatable annotations pair sort canonically and ignore attribute order`() {
        val oldApi =
            """
                // Signature format: 5.0
                package @test.pkg.PkgOnly("v1") test.pkg {
                  public class Stable {
                    ctor public Stable();
                    method @test.pkg.Pair(a=1, b=2) @test.pkg.Tag("a") @test.pkg.Tag("b") public void onePaired();
                    method @test.pkg.Tag("z") @test.pkg.Tag("a") public void multiUnmatched();
                  }
                }
            """
        val newApi =
            """
                // Signature format: 5.0
                package @test.pkg.PkgOnly("v2") test.pkg {
                  public class Stable {
                    ctor public Stable();
                    method @test.pkg.Pair(b=2, a=1) @test.pkg.Tag("a") @test.pkg.Tag("c") public void onePaired();
                    method @test.pkg.Tag("y") @test.pkg.Tag("b") public void multiUnmatched();
                  }
                }
            """
        val result = runDiff(oldApi, newApi)

        val onePaired = result.methodChanges.getValue("Stable.onePaired").annotationChanges
        assertThat(onePaired.removed).isEmpty()
        assertThat(onePaired.added).isEmpty()
        assertThat(onePaired.changed).hasSize(1)
        assertThat(onePaired.changed[0].oldAnnotation.explicitAttributeValue("value")?.asString())
            .isEqualTo("b")
        assertThat(onePaired.changed[0].newAnnotation.explicitAttributeValue("value")?.asString())
            .isEqualTo("c")

        val multi = result.methodChanges.getValue("Stable.multiUnmatched").annotationChanges
        assertThat(multi.changed).isEmpty()
        assertThat(multi.removed.map { it.explicitAttributeValue("value")?.asString() })
            .containsExactly("a", "z")
            .inOrder()
        assertThat(multi.added.map { it.explicitAttributeValue("value")?.asString() })
            .containsExactly("b", "y")
            .inOrder()

        // Package-annotation-only diff (all classes unchanged) still triggers package callback.
        val pkgOnly =
            runDiff(
                """
                    // Signature format: 5.0
                    package @test.pkg.PkgOnly("v1") test.pkg {
                      public class Stable {
                        ctor public Stable();
                      }
                    }
                """,
                """
                    // Signature format: 5.0
                    package @test.pkg.PkgOnly("v2") test.pkg {
                      public class Stable {
                        ctor public Stable();
                      }
                    }
                """,
            )
        assertThat(pkgOnly.events)
            .containsExactly("start:1.0->2.0", "chgPkgStart:test.pkg", "chgPkgEnd:test.pkg", "end")
            .inOrder()
        assertThat(pkgOnly.packageChanges.getValue("test.pkg").hasDeclarationChanges()).isTrue()
    }

    @Test
    fun `default annotation filter handles deprecation on packages parameters and attributed forms`() {
        val oldApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public class Sample {
                    ctor public Sample();
                    method public void bareDep();
                    method public void paramDep(int x);
                    method @Deprecated(since="34") public void sinceDep();
                    method @kotlin.Deprecated(message="old") public void kotlinDep();
                    method public void nullability(@androidx.annotation.NonNull String s);
                  }
                }
            """
        val newApi =
            """
                // Signature format: 5.0
                package @Deprecated test.pkg {
                  public class Sample {
                    ctor public Sample();
                    method @Deprecated public void bareDep();
                    method public void paramDep(@Deprecated int x);
                    method @Deprecated(since="35") public void sinceDep();
                    method @kotlin.Deprecated(message="new") public void kotlinDep();
                    method public void nullability(@androidx.annotation.Nullable String s);
                  }
                }
            """
        val result = runDiff(oldApi, newApi)

        val pkgChange = result.packageChanges.getValue("test.pkg")
        assertThat(pkgChange.hasDeclarationChanges()).isTrue()
        assertThat(pkgChange.modifierChanges.addedModifiers).containsExactly(ApiModifier.DEPRECATED)
        assertThat(pkgChange.annotationChanges.isEmpty).isTrue()

        val bareDep = result.methodChanges.getValue("Sample.bareDep")
        assertThat(bareDep.modifierChanges.addedModifiers).containsExactly(ApiModifier.DEPRECATED)
        assertThat(bareDep.annotationChanges.isEmpty).isTrue()

        val paramDep = result.methodChanges.getValue("Sample.paramDep")
        assertThat(paramDep.parameterChanges).hasSize(1)
        assertThat(paramDep.parameterChanges[0].modifierChanges.addedModifiers)
            .containsExactly(ApiModifier.DEPRECATED)
        assertThat(paramDep.parameterChanges[0].annotationChanges.isEmpty).isTrue()

        val sinceDep = result.methodChanges.getValue("Sample.sinceDep")
        assertThat(sinceDep.annotationChanges.changed).hasSize(1)
        assertThat(
                sinceDep.annotationChanges.changed[0]
                    .newAnnotation
                    .explicitAttributeValue("since")
                    ?.asString()
            )
            .isEqualTo("35")

        val kotlinDep = result.methodChanges.getValue("Sample.kotlinDep")
        assertThat(kotlinDep.annotationChanges.changed).hasSize(1)
        assertThat(
                kotlinDep.annotationChanges.changed[0]
                    .newAnnotation
                    .explicitAttributeValue("message")
                    ?.asString()
            )
            .isEqualTo("new")

        // Nullability annotations are excluded from annotationChanges under default options.
        assertThat(result.methodChanges).doesNotContainKey("Sample.nullability")
    }

    @Test
    fun `classFilter handles nested classes independently and suppresses empty filtered packages`() {
        val oldApi =
            """
                // Signature format: 5.0
                package test.nested {
                  public class Outer {
                    ctor public Outer();
                  }
                  public static class Outer.Inner {
                    ctor public Outer.Inner();
                  }
                }
                package test.filtered {
                  public class Only {
                    ctor public Only();
                  }
                }
            """
        val newApi =
            """
                // Signature format: 5.0
                package test.nested {
                  public class Outer {
                    ctor public Outer();
                    method public void outerAdded();
                  }
                  public static class Outer.Inner {
                    ctor public Outer.Inner();
                    method public void innerAdded();
                  }
                }
                package @Deprecated @test.ann.Tag test.filtered {
                  public class Only {
                    ctor public Only();
                    method public void ignored();
                  }
                }
            """
        // Include only Outer.Inner (excluding Outer and test.filtered.Only).
        val innerOnly =
            runDiff(
                oldApi,
                newApi,
                ApiDiffOptions.builder("1.0", "2.0")
                    .setClassFilter { it == "test.nested.Outer.Inner" }
                    .build(),
            )
        assertThat(innerOnly.events)
            .containsExactly(
                "start:1.0->2.0",
                "chgPkgStart:test.nested",
                "chgClassStart:Outer.Inner",
                "addMethod:innerAdded",
                "chgClassEnd:Outer.Inner",
                "chgPkgEnd:test.nested",
                "end",
            )
            .inOrder()

        // Include only Outer (excluding Outer.Inner and test.filtered.Only); test.filtered's
        // package-level deprecation/annotation changes are still suppressed when all its classes
        // are filtered out.
        val outerOnly =
            runDiff(
                oldApi,
                newApi,
                ApiDiffOptions.builder("1.0", "2.0")
                    .setClassFilter { it == "test.nested.Outer" }
                    .build(),
            )
        assertThat(outerOnly.events)
            .containsExactly(
                "start:1.0->2.0",
                "chgPkgStart:test.nested",
                "chgClassStart:Outer",
                "addMethod:outerAdded",
                "chgClassEnd:Outer",
                "chgPkgEnd:test.nested",
                "end",
            )
            .inOrder()
    }

    @Test
    fun `class diff statistics count unchanged local members merged signatures and exclude inherited members`() {
        val oldApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public class LocalStats {
                    ctor public LocalStats();
                    method public void unchanged();
                    method public void mergeMe(int);
                    field public int kept;
                  }
                  public interface InheritedOnly {
                    method public int fromHidden();
                  }
                }
            """
        val newApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public class LocalStats {
                    ctor public LocalStats();
                    method public void unchanged();
                    method public void mergeMe(String);
                    field public int kept;
                  }
                  public interface InheritedOnly {
                    method public long fromHidden();
                  }
                }
            """
        val inherited = setOf("test.pkg.InheritedOnly#fromHidden")
        val oldCodebase =
            DocumentedCodebase(parse(oldApi, "old.txt") as Codebase, emptyMap(), inherited)
        val newCodebase =
            DocumentedCodebase(parse(newApi, "new.txt") as Codebase, emptyMap(), inherited)
        val listener = RecordingListener()
        ApiDiffer.diff(
            oldCodebase,
            newCodebase,
            ApiDiffOptions.builder("1.0", "2.0").build(),
            listener,
        )

        val localStats = listener.classStats.getValue("LocalStats")
        assertThat(localStats.oldLocalMemberCount).isEqualTo(4)
        assertThat(localStats.newLocalMemberCount).isEqualTo(4)
        assertThat(localStats.constructorsRemoved).isEqualTo(0)
        assertThat(localStats.constructorsAdded).isEqualTo(0)
        assertThat(localStats.constructorsChanged).isEqualTo(0)
        assertThat(localStats.methodsRemoved).isEqualTo(0)
        assertThat(localStats.methodsAdded).isEqualTo(0)
        assertThat(localStats.methodsChanged).isEqualTo(1)
        assertThat(localStats.fieldsRemoved).isEqualTo(0)
        assertThat(localStats.fieldsAdded).isEqualTo(0)
        assertThat(localStats.fieldsChanged).isEqualTo(0)
        assertThat(localStats.totalMemberChanges).isEqualTo(1)
        // (2 * 1 changed method) / (4 old + 4 new local members) = 25.0%
        assertThat(localStats.percentDifference).isWithin(0.001).of(25.0)

        val inheritedStats = listener.classStats.getValue("InheritedOnly")
        assertThat(inheritedStats.oldLocalMemberCount).isEqualTo(0)
        assertThat(inheritedStats.newLocalMemberCount).isEqualTo(0)
        assertThat(inheritedStats.methodsChanged).isEqualTo(1)
        assertThat(inheritedStats.totalMemberChanges).isEqualTo(1)
        // 0 local members with weightedChanges > 0 reports 100.0% rather than 0.0%.
        assertThat(inheritedStats.percentDifference).isWithin(0.001).of(100.0)

        // (2 * (0.25 + 1.0)) / (2 + 2) = 62.5%
        assertThat(listener.packageStats.getValue("test.pkg").percentDifference)
            .isWithin(0.001)
            .of(62.5)
        assertThat(listener.summary!!.percentDifference).isWithin(0.001).of(62.5)
    }

    @Test
    fun `package and class filters exclude matching diffs`() {
        val oldApi =
            """
                // Signature format: 5.0
                package test.keep {
                  public class Keep {
                    ctor public Keep();
                  }
                  public class Drop {
                    ctor public Drop();
                  }
                }
                package test.skip {
                  public class Gone {
                    ctor public Gone();
                  }
                }
                package test.skip.removed {
                  public class RemovedOnly {
                    ctor public RemovedOnly();
                  }
                }
            """
        val newApi =
            """
                // Signature format: 5.0
                package test.keep {
                  public class Keep {
                    ctor public Keep();
                    method public void added();
                  }
                  public class Drop {
                    ctor public Drop();
                    method public void ignored();
                  }
                }
                package test.skip {
                  public class NewOnly {
                    ctor public NewOnly();
                  }
                }
                package test.skip.added {
                  public class AddedOnly {
                    ctor public AddedOnly();
                  }
                }
            """
        // Standalone packageFilter excludes test.skip, test.skip.removed, and test.skip.added while
        // keeping both Keep and Drop in test.keep.
        val packageOnly =
            runDiff(
                oldApi,
                newApi,
                ApiDiffOptions.builder("1.0", "2.0").setPackageFilter { it == "test.keep" }.build(),
            )
        assertThat(packageOnly.events)
            .containsExactly(
                "start:1.0->2.0",
                "chgPkgStart:test.keep",
                "chgClassStart:Drop",
                "addMethod:ignored",
                "chgClassEnd:Drop",
                "chgClassStart:Keep",
                "addMethod:added",
                "chgClassEnd:Keep",
                "chgPkgEnd:test.keep",
                "end",
            )
            .inOrder()

        // Combined packageFilter + classFilter: classFilter would allow test.skip.Gone, so
        // packageFilter must independently exclude test.skip while classFilter excludes Drop.
        val options =
            ApiDiffOptions.builder("1.0", "2.0")
                .setPackageFilter { it == "test.keep" }
                .setClassFilter { it == "test.keep.Keep" || it == "test.skip.Gone" }
                .build()
        val result = runDiff(oldApi, newApi, options)

        assertThat(result.events)
            .containsExactly(
                "start:1.0->2.0",
                "chgPkgStart:test.keep",
                "chgClassStart:Keep",
                "addMethod:added",
                "chgClassEnd:Keep",
                "chgPkgEnd:test.keep",
                "end",
            )
            .inOrder()
        val keepPkgStats = result.packageStats.getValue("test.keep")
        assertThat(keepPkgStats.oldClassCount).isEqualTo(1)
        assertThat(keepPkgStats.newClassCount).isEqualTo(1)
        assertThat(keepPkgStats.classesRemoved).isEqualTo(0)
        assertThat(keepPkgStats.classesAdded).isEqualTo(0)
        assertThat(keepPkgStats.classesChanged).isEqualTo(1)
        assertThat(result.summary!!.oldPackageCount).isEqualTo(1)
        assertThat(result.summary!!.newPackageCount).isEqualTo(1)
        // Keep: 1 added method / (1 old + 2 new local members) = 33.333%
        assertThat(result.summary!!.percentDifference).isWithin(0.001).of(100.0 / 3.0)

        // Packages whose classes are all excluded by classFilter emit no empty callbacks and do not
        // inflate summary package counts or dilute summary.percentDifference.
        val classOnlyFilter =
            ApiDiffOptions.builder("1.0", "2.0").setClassFilter { it == "test.keep.Keep" }.build()
        val classFiltered = runDiff(oldApi, newApi, classOnlyFilter)
        assertThat(classFiltered.events)
            .containsExactly(
                "start:1.0->2.0",
                "chgPkgStart:test.keep",
                "chgClassStart:Keep",
                "addMethod:added",
                "chgClassEnd:Keep",
                "chgPkgEnd:test.keep",
                "end",
            )
            .inOrder()
        assertThat(classFiltered.summary!!.oldPackageCount).isEqualTo(1)
        assertThat(classFiltered.summary!!.newPackageCount).isEqualTo(1)
        assertThat(classFiltered.summary!!.packagesRemoved).isEqualTo(0)
        assertThat(classFiltered.summary!!.packagesAdded).isEqualTo(0)
        assertThat(classFiltered.summary!!.percentDifference)
            .isWithin(0.001)
            .of(result.summary!!.percentDifference)
    }

    @Test
    fun `empty class header change reports 100 percent difference`() {
        val oldApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public interface Marker {
                  }
                  public interface Unchanged {
                  }
                }
            """
        val newApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  @Deprecated public interface Marker {
                  }
                  public interface Unchanged {
                  }
                }
            """
        val result = runDiff(oldApi, newApi)

        val classStats = result.classStats.getValue("Marker")
        assertThat(classStats.oldLocalMemberCount).isEqualTo(0)
        assertThat(classStats.newLocalMemberCount).isEqualTo(0)
        assertThat(classStats.totalMemberChanges).isEqualTo(0)
        assertThat(classStats.percentDifference).isWithin(0.001).of(100.0)

        val pkgStats = result.packageStats.getValue("test.pkg")

        // (0 + 0 + 2 * 1.0) / (2 + 2) = 50%
        assertThat(pkgStats.percentDifference).isWithin(0.001).of(50.0)

        // (0 + 0 + 2 * 0.5) / (1 + 1) = 50%
        assertThat(result.summary!!.percentDifference).isWithin(0.001).of(50.0)

        // Empty codebases (0 packages on both sides) report 0.0% difference.
        val emptyApi = "// Signature format: 5.0\n"
        val emptyResult = runDiff(emptyApi, emptyApi)
        assertThat(emptyResult.summary!!.oldPackageCount).isEqualTo(0)
        assertThat(emptyResult.summary!!.newPackageCount).isEqualTo(0)
        assertThat(emptyResult.summary!!.percentDifference).isWithin(0.001).of(0.0)
    }

    @Test
    fun `package diff statistics count unchanged nested removed added and declaration-only packages`() {
        val oldApi =
            """
                // Signature format: 5.0
                package test.mixed {
                  public typealias IgnoredAlias = java.lang.String;
                  public typealias AliasToClass = java.lang.String;
                  public class ClassToAlias {
                    ctor public ClassToAlias();
                  }
                  public class EmittedRemoved {
                    ctor public EmittedRemoved();
                  }
                  public class EmittedAdded {
                    ctor public EmittedAdded();
                  }
                  public class FilteredOut {
                    ctor public FilteredOut();
                  }
                  public class UnchangedOuter {
                    ctor public UnchangedOuter();
                  }
                  public static class UnchangedOuter.UnchangedInner {
                    ctor public UnchangedOuter.UnchangedInner();
                  }
                  public class ChangedClass {
                    ctor public ChangedClass();
                  }
                  public class WholeRemoved {
                    ctor public WholeRemoved();
                  }
                }
                package @test.declonly.PkgAnn("v1") test.declonly {
                  public class Stable {
                    ctor public Stable();
                  }
                  public static class Stable.Nested {
                    ctor public Stable.Nested();
                  }
                }
            """
        val newApi =
            """
                // Signature format: 5.0
                package test.mixed {
                  public typealias IgnoredAlias = java.lang.String;
                  public class AliasToClass {
                    ctor public AliasToClass();
                  }
                  public typealias ClassToAlias = java.lang.String;
                  public class EmittedRemoved {
                    ctor public EmittedRemoved();
                  }
                  public class EmittedAdded {
                    ctor public EmittedAdded();
                  }
                  public class FilteredOut {
                    ctor public FilteredOut();
                    method public void ignored();
                  }
                  public class UnchangedOuter {
                    ctor public UnchangedOuter();
                  }
                  public static class UnchangedOuter.UnchangedInner {
                    ctor public UnchangedOuter.UnchangedInner();
                  }
                  public class ChangedClass {
                    ctor public ChangedClass();
                    method public void added();
                  }
                  public class WholeAdded {
                    ctor public WholeAdded();
                  }
                }
                package @test.declonly.PkgAnn("v2") test.declonly {
                  public class Stable {
                    ctor public Stable();
                  }
                  public static class Stable.Nested {
                    ctor public Stable.Nested();
                  }
                }
            """
        val oldCodebase = parse(oldApi, "old.txt") as Codebase
        val newCodebase = parse(newApi, "new.txt") as Codebase
        oldCodebase.findClass("test.mixed.EmittedAdded")!!.emit = false
        newCodebase.findClass("test.mixed.EmittedRemoved")!!.emit = false

        val listener = RecordingListener()
        ApiDiffer.diff(
            oldCodebase,
            newCodebase,
            ApiDiffOptions.builder("1.0", "2.0")
                .setClassFilter { it != "test.mixed.FilteredOut" }
                .build(),
            listener,
        )

        // test.mixed old included classes (6): ClassToAlias, EmittedRemoved, UnchangedOuter,
        //   UnchangedOuter.UnchangedInner, ChangedClass, WholeRemoved.
        // test.mixed new included classes (6): AliasToClass, EmittedAdded, UnchangedOuter,
        //   UnchangedOuter.UnchangedInner, ChangedClass, WholeAdded.
        // test.mixed old included typealiases (2): IgnoredAlias, AliasToClass.
        // test.mixed new included typealiases (2): IgnoredAlias, ClassToAlias.
        // Excluded: FilteredOut (classFilter).
        // Removed classes (3): ClassToAlias (typealias transition), EmittedRemoved (emit=false),
        //   WholeRemoved (removedClassItem).
        // Added classes (3): AliasToClass (typealias transition), EmittedAdded (emit=true),
        //   WholeAdded (addedClassItem).
        // Changed classes (1): ChangedClass.
        // Removed typealiases (1): AliasToClass; Added typealiases (1): ClassToAlias.
        val mixedStats = listener.packageStats.getValue("test.mixed")
        assertThat(mixedStats.oldClassCount).isEqualTo(6)
        assertThat(mixedStats.newClassCount).isEqualTo(6)
        assertThat(mixedStats.oldTypeAliasCount).isEqualTo(2)
        assertThat(mixedStats.newTypeAliasCount).isEqualTo(2)
        assertThat(mixedStats.classesRemoved).isEqualTo(3)
        assertThat(mixedStats.classesAdded).isEqualTo(3)
        assertThat(mixedStats.classesChanged).isEqualTo(1)
        assertThat(mixedStats.typeAliasesRemoved).isEqualTo(1)
        assertThat(mixedStats.typeAliasesAdded).isEqualTo(1)
        assertThat(mixedStats.typeAliasesChanged).isEqualTo(0)

        // test.declonly has only a package annotation change; its 2 unchanged classes (Stable and
        // Stable.Nested) are still counted accurately in oldClassCount/newClassCount.
        val declOnlyStats = listener.packageStats.getValue("test.declonly")
        assertThat(declOnlyStats.oldClassCount).isEqualTo(2)
        assertThat(declOnlyStats.newClassCount).isEqualTo(2)
        assertThat(declOnlyStats.oldTypeAliasCount).isEqualTo(0)
        assertThat(declOnlyStats.newTypeAliasCount).isEqualTo(0)
        assertThat(declOnlyStats.classesRemoved).isEqualTo(0)
        assertThat(declOnlyStats.classesAdded).isEqualTo(0)
        assertThat(declOnlyStats.classesChanged).isEqualTo(0)
        assertThat(declOnlyStats.typeAliasesRemoved).isEqualTo(0)
        assertThat(declOnlyStats.typeAliasesAdded).isEqualTo(0)
        assertThat(declOnlyStats.typeAliasesChanged).isEqualTo(0)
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
                        method public void take(int);
                      }
                    }
                """
            )
        val foreignCodebase =
            object : ApiCodebase {
                override val allPackages: List<ApiPackage> = emptyList()

                override fun findApiClass(className: String): ApiClass? = null

                override fun findApiTypeAlias(typeAliasName: String): ApiTypeAlias? = null
            }
        val options = ApiDiffOptions.builder("1.0", "2.0").build()
        val listener = object : ApiDiffListener {}

        assertThrows(IllegalArgumentException::class.java) {
            ApiDiffer.diff(foreignCodebase, valid, options, listener)
        }
        assertThrows(IllegalArgumentException::class.java) {
            ApiDiffer.diff(valid, foreignCodebase, options, listener)
        }

        val unrelated =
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
        val validClass = valid.findApiClass("test.pkg.Foo")!!
        val unrelatedClass = unrelated.findApiClass("test.pkg.Foo")!!
        var capturedContext: ApiDiffContext? = null
        ApiDiffer.diff(
            valid,
            valid,
            options.toBuilder().setShouldTrackDocChanges(true).build(),
            object : ApiDiffListener {
                override fun onDiffStart(context: ApiDiffContext) {
                    capturedContext = context
                    assertThat(context.documentationFor(validClass)).isNull()
                    val param = validClass.methods.single().parameters.single()
                    assertThat(context.documentationFor(param)).isNull()
                }
            },
        )
        assertThrows(IllegalArgumentException::class.java) {
            capturedContext!!.documentationFor(unrelatedClass)
        }
    }

    @Test
    fun `documentation changes duplicate live docs cache lookups and handle blank text`() {
        val signature =
            """
                // Signature format: 5.0
                package test.pkg {
                  public class Docs {
                    ctor public Docs();
                    method public void addedDoc();
                    method public void removedDoc();
                    method public void changedDoc();
                    method public void unchangedDoc();
                    method public void blankDoc();
                    method public void emptyShellDoc();
                    field public int value;
                  }
                  public class ClassDocOnly {
                    ctor public ClassDocOnly();
                  }
                }
                package test.doconly {
                  public class Unchanged {
                    ctor public Unchanged();
                  }
                }
            """
        val oldPkgDoc = TestItemDocumentation("/** Old package doc. */")
        val newPkgDoc = TestItemDocumentation("/** New package doc. */")
        val oldDocOnlyPkgDoc = TestItemDocumentation("/** Old doc-only package. */")
        val newDocOnlyPkgDoc = TestItemDocumentation("/** New doc-only package. */")
        val oldClassDoc = TestItemDocumentation("/** Old class doc. */")
        val newClassDoc = TestItemDocumentation("/** New class doc. */")
        val oldClassDocOnly = TestItemDocumentation("/** Old class-only doc. */")
        val newClassDocOnly = TestItemDocumentation("/** New class-only doc. */")
        val oldCtorDoc = TestItemDocumentation("/** Old ctor doc. */")
        val newCtorDoc = TestItemDocumentation("/** New ctor doc. */")
        val newAddedDoc = TestItemDocumentation("/** Added method doc. */")
        val oldRemovedDoc = TestItemDocumentation("/** Removed method doc. */")
        val oldChangedDoc = TestItemDocumentation("/** Old method doc. */")
        val newChangedDoc = TestItemDocumentation("/** New method doc. */")
        val oldSameDoc = TestItemDocumentation("/** Unchanged doc. */")
        val newSameDoc = TestItemDocumentation("/** Unchanged doc. */")
        val oldBlankDoc = TestItemDocumentation("   \n  ")
        val oldEmptyShellDoc = TestItemDocumentation("/** */\n")
        val oldFieldDoc = TestItemDocumentation("/** Old field doc. */")
        val newFieldDoc = TestItemDocumentation("/** New field doc. */")

        val oldCodebase =
            DocumentedCodebase(
                parse(signature, "old.txt") as Codebase,
                mapOf(
                    "test.pkg" to oldPkgDoc,
                    "test.doconly" to oldDocOnlyPkgDoc,
                    "test.pkg.Docs" to oldClassDoc,
                    "test.pkg.ClassDocOnly" to oldClassDocOnly,
                    "test.pkg.Docs#<init>" to oldCtorDoc,
                    "test.pkg.Docs#removedDoc" to oldRemovedDoc,
                    "test.pkg.Docs#changedDoc" to oldChangedDoc,
                    "test.pkg.Docs#unchangedDoc" to oldSameDoc,
                    "test.pkg.Docs#blankDoc" to oldBlankDoc,
                    "test.pkg.Docs#emptyShellDoc" to oldEmptyShellDoc,
                    "test.pkg.Docs#value" to oldFieldDoc,
                ),
            )
        val newCodebase =
            DocumentedCodebase(
                parse(signature, "new.txt") as Codebase,
                mapOf(
                    "test.pkg" to newPkgDoc,
                    "test.doconly" to newDocOnlyPkgDoc,
                    "test.pkg.Docs" to newClassDoc,
                    "test.pkg.ClassDocOnly" to newClassDocOnly,
                    "test.pkg.Docs#<init>" to newCtorDoc,
                    "test.pkg.Docs#addedDoc" to newAddedDoc,
                    "test.pkg.Docs#changedDoc" to newChangedDoc,
                    "test.pkg.Docs#unchangedDoc" to newSameDoc,
                    "test.pkg.Docs#value" to newFieldDoc,
                ),
            )

        val listener = RecordingListener()
        var contextInCallback: ApiDiffContext? = null
        var rereadClassDocText: String? = null
        var rereadBlankDocText: String? = "sentinel"
        var rereadEmptyShellText: String? = "sentinel"
        val trackingListener =
            object : ApiDiffListener by listener {
                override fun onDiffStart(context: ApiDiffContext) {
                    contextInCallback = context
                    listener.onDiffStart(context)
                }

                override fun onChangedClassStart(
                    oldClass: ApiClass,
                    newClass: ApiClass,
                    changes: ApiClassChange,
                ) {
                    if (oldClass.fullName == "Docs") {
                        rereadClassDocText = contextInCallback!!.documentationFor(oldClass)?.text
                        rereadBlankDocText =
                            contextInCallback!!
                                .documentationFor(oldClass.methods.first { it.name == "blankDoc" })
                                ?.text
                        rereadEmptyShellText =
                            contextInCallback!!
                                .documentationFor(
                                    oldClass.methods.first { it.name == "emptyShellDoc" }
                                )
                                ?.text
                    }
                    listener.onChangedClassStart(oldClass, newClass, changes)
                }
            }

        ApiDiffer.diff(
            oldCodebase,
            newCodebase,
            ApiDiffOptions.builder("1.0", "2.0").setShouldTrackDocChanges(true).build(),
            trackingListener,
        )

        val pkgChange = listener.packageChanges.getValue("test.pkg")
        assertThat(pkgChange.hasDeclarationChanges()).isTrue()
        val pkgDocChange = pkgChange.docChange!!
        assertThat(pkgDocChange.oldDocumentation!!.text).isEqualTo("/** Old package doc. */")
        assertThat(pkgDocChange.newDocumentation!!.text).isEqualTo("/** New package doc. */")

        // Doc-only package with unchanged classes still triggers onChangedPackageStart.
        val docOnlyPkgChange = listener.packageChanges.getValue("test.doconly")
        assertThat(docOnlyPkgChange.hasDeclarationChanges()).isTrue()
        assertThat(docOnlyPkgChange.docChange!!.oldDocumentation!!.text)
            .isEqualTo("/** Old doc-only package. */")
        assertThat(docOnlyPkgChange.docChange!!.newDocumentation!!.text)
            .isEqualTo("/** New doc-only package. */")
        assertThat(listener.classChanges).doesNotContainKey("Unchanged")

        // Doc-only class with unchanged members still triggers onChangedClassStart.
        val docOnlyClassChange = listener.classChanges.getValue("ClassDocOnly")
        assertThat(docOnlyClassChange.hasDeclarationChanges()).isTrue()
        assertThat(docOnlyClassChange.docChange!!.oldDocumentation!!.text)
            .isEqualTo("/** Old class-only doc. */")
        assertThat(docOnlyClassChange.docChange!!.newDocumentation!!.text)
            .isEqualTo("/** New class-only doc. */")

        val classDocChange = listener.classChanges.getValue("Docs").docChange!!
        assertThat(classDocChange.oldDocumentation!!.text).isEqualTo("/** Old class doc. */")
        assertThat(classDocChange.newDocumentation!!.text).isEqualTo("/** New class doc. */")
        assertThat(rereadClassDocText).isEqualTo("/** Old class doc. */")
        assertThat(rereadBlankDocText).isNull()
        assertThat(rereadEmptyShellText).isNull()

        val ctorDocChange = listener.constructorChanges.getValue("Docs()").docChange!!
        assertThat(ctorDocChange.oldDocumentation!!.text).isEqualTo("/** Old ctor doc. */")
        assertThat(ctorDocChange.newDocumentation!!.text).isEqualTo("/** New ctor doc. */")

        val addedDocChange = listener.methodChanges.getValue("Docs.addedDoc").docChange!!
        assertThat(addedDocChange.oldDocumentation).isNull()
        assertThat(addedDocChange.newDocumentation!!.text).isEqualTo("/** Added method doc. */")

        val removedDocChange = listener.methodChanges.getValue("Docs.removedDoc").docChange!!
        assertThat(removedDocChange.oldDocumentation!!.text).isEqualTo("/** Removed method doc. */")
        assertThat(removedDocChange.newDocumentation).isNull()

        val changedDocChange = listener.methodChanges.getValue("Docs.changedDoc").docChange!!
        assertThat(changedDocChange.oldDocumentation!!.text).isEqualTo("/** Old method doc. */")
        assertThat(changedDocChange.newDocumentation!!.text).isEqualTo("/** New method doc. */")

        assertThat(listener.methodChanges).doesNotContainKey("Docs.unchangedDoc")
        assertThat(listener.methodChanges).doesNotContainKey("Docs.blankDoc")
        assertThat(listener.methodChanges).doesNotContainKey("Docs.emptyShellDoc")

        val fieldDocChange = listener.fieldChanges.getValue("Docs.value").docChange!!
        assertThat(fieldDocChange.oldDocumentation!!.text).isEqualTo("/** Old field doc. */")
        assertThat(fieldDocChange.newDocumentation!!.text).isEqualTo("/** New field doc. */")

        // Verify live docs were never printed directly and repeated lookups (including negative
        // hits for blank/empty-shell docs) were cached.
        assertThat(oldClassDoc.directPrintCount).isEqualTo(0)
        assertThat(oldClassDoc.duplicateCount).isEqualTo(1)
        assertThat(oldClassDoc.duplicatePrintCount).isEqualTo(1)
        assertThat(oldBlankDoc.directPrintCount).isEqualTo(0)
        assertThat(oldBlankDoc.duplicateCount).isEqualTo(1)
        assertThat(oldEmptyShellDoc.directPrintCount).isEqualTo(0)
        assertThat(oldEmptyShellDoc.duplicateCount).isEqualTo(1)

        // When shouldTrackDocChanges is false, doc edits emit no diff while lookup still works.
        val untracked = RecordingListener()
        var untrackedLookup: String? = null
        ApiDiffer.diff(
            oldCodebase,
            newCodebase,
            ApiDiffOptions.builder("1.0", "2.0").setShouldTrackDocChanges(false).build(),
            object : ApiDiffListener by untracked {
                override fun onDiffStart(context: ApiDiffContext) {
                    untracked.onDiffStart(context)
                    untrackedLookup =
                        context.documentationFor(oldCodebase.findApiClass("test.pkg.Docs")!!)?.text
                }
            },
        )
        assertThat(untracked.events).containsExactly("start:1.0->2.0", "end").inOrder()
        assertThat(untrackedLookup).isEqualTo("/** Old class doc. */")
    }

    @Test
    fun `documentationFor unwraps ApiTypeAlias and rejects foreign typealiases`() {
        val signature =
            """
                // Signature format: 5.0
                package test.pkg {
                  public typealias Alias = java.lang.String;
                  public class Host {
                    ctor public Host();
                  }
                }
            """
        val oldCodebase =
            DocumentedCodebase(
                parse(signature, "old.txt") as Codebase,
                mapOf("test.pkg.Alias" to TestItemDocumentation("/** Alias doc. */")),
            )
        val newCodebase = DocumentedCodebase(parse(signature, "new.txt") as Codebase, emptyMap())
        val unrelatedCodebase =
            DocumentedCodebase(parse(signature, "other.txt") as Codebase, emptyMap())

        val oldAlias = oldCodebase.findPackage("test.pkg")!!.allTypeAliases.single()
        val oldAliasFromCodebase = oldCodebase.allTypeAliases.single()
        val foreignAlias = unrelatedCodebase.allTypeAliases.single()

        var lookedUpDoc: String? = null
        var lookedUpCodebaseDoc: String? = null
        ApiDiffer.diff(
            oldCodebase,
            newCodebase,
            ApiDiffOptions.builder("1.0", "2.0").build(),
            object : ApiDiffListener {
                override fun onDiffStart(context: ApiDiffContext) {
                    lookedUpDoc = context.documentationFor(oldAlias)?.text
                    lookedUpCodebaseDoc = context.documentationFor(oldAliasFromCodebase)?.text
                    assertThrows(IllegalArgumentException::class.java) {
                        context.documentationFor(foreignAlias)
                    }
                }
            },
        )
        assertThat(lookedUpDoc).isEqualTo("/** Alias doc. */")
        assertThat(lookedUpCodebaseDoc).isEqualTo("/** Alias doc. */")
    }

    @Test
    fun `sealed and non-sealed modifier changes are reported`() {
        val oldApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public class BecomesSealed {
                    ctor public BecomesSealed();
                  }
                  public sealed class Unsealed {
                    ctor public Unsealed();
                  }
                  public class BecomesNonSealed extends test.pkg.BecomesSealed {
                    ctor public BecomesNonSealed();
                  }
                }
            """
        val newApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public sealed class BecomesSealed permits test.pkg.BecomesNonSealed {
                    ctor public BecomesSealed();
                  }
                  public class Unsealed {
                    ctor public Unsealed();
                  }
                  public non-sealed class BecomesNonSealed extends test.pkg.BecomesSealed {
                    ctor public BecomesNonSealed();
                  }
                }
            """
        val result = runDiff(oldApi, newApi)

        assertThat(result.classChanges.getValue("BecomesSealed").modifierChanges.addedModifiers)
            .containsExactly(ApiModifier.SEALED)
        assertThat(result.classChanges.getValue("Unsealed").modifierChanges.removedModifiers)
            .containsExactly(ApiModifier.SEALED)
        assertThat(result.classChanges.getValue("BecomesNonSealed").modifierChanges.addedModifiers)
            .containsExactly(ApiModifier.NON_SEALED)
    }

    @Test
    fun `superclass and interface generic type-argument nullability respects shouldTrackNullability`() {
        val oldApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public class Base<T> {
                  }
                  public interface Fn<A, B> {
                  }
                  public class SubClass extends test.pkg.Base<java.lang.String> implements test.pkg.Fn<java.lang.Integer, java.lang.Object> {
                  }
                  public interface SubInterface extends test.pkg.Fn<java.lang.Integer, java.lang.Object> {
                  }
                }
            """
        val newApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public class Base<T> {
                  }
                  public interface Fn<A, B> {
                  }
                  public class SubClass extends test.pkg.Base<java.lang.String?> implements test.pkg.Fn<java.lang.Integer, java.lang.Object!> {
                  }
                  public interface SubInterface extends test.pkg.Fn<java.lang.Integer, java.lang.Object?> {
                  }
                }
            """

        val tracked = runDiff(oldApi, newApi)
        val subClassChange = tracked.classChanges.getValue("SubClass")
        assertThat(subClassChange.hasSuperClassChanged()).isTrue()
        assertThat(subClassChange.removedInterfaces).hasSize(1)
        assertThat(subClassChange.addedInterfaces).hasSize(1)
        assertThat(subClassChange.removedInterfaces.single().arguments[1].nullability.name)
            .isEqualTo("nonnull")
        assertThat(subClassChange.addedInterfaces.single().arguments[1].nullability.name)
            .isEqualTo("platform")

        val subInterfaceChange = tracked.classChanges.getValue("SubInterface")
        assertThat(subInterfaceChange.hasSuperClassChanged()).isFalse()
        assertThat(subInterfaceChange.removedInterfaces).hasSize(1)
        assertThat(subInterfaceChange.addedInterfaces).hasSize(1)
        assertThat(subInterfaceChange.removedInterfaces.single().arguments[1].nullability.name)
            .isEqualTo("nonnull")
        assertThat(subInterfaceChange.addedInterfaces.single().arguments[1].nullability.name)
            .isEqualTo("nullable")

        val untracked =
            runDiff(
                oldApi,
                newApi,
                ApiDiffOptions.builder("1.0", "2.0").setShouldTrackNullability(false).build(),
            )
        assertThat(untracked.classChanges).isEmpty()
        assertThat(untracked.events).containsExactly("start:1.0->2.0", "end").inOrder()
    }

    @Test
    fun `nullability changes are tracked separately and can be disabled`() {
        val oldApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public class Nulls {
                    ctor public Nulls(String);
                    method public String getName();
                    method public void setName(String!);
                    method public java.util.List<String> getItems();
                    method public void setWildcard(java.util.List<? extends String>);
                    field public String! label;
                    field public String[] tags;
                  }
                }
            """
        val newApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public class Nulls {
                    ctor public Nulls(String?);
                    method public String? getName();
                    method public void setName(String);
                    method public java.util.List<String?> getItems();
                    method public void setWildcard(java.util.List<? extends String?>);
                    field public String label;
                    field public String?[] tags;
                  }
                }
            """
        val tracked = runDiff(oldApi, newApi)

        val ctorChange = tracked.constructorChanges.getValue("Nulls(java.lang.String)")
        assertThat(ctorChange.hasParameterTypesChanged()).isFalse()
        assertThat(ctorChange.parameterChanges).hasSize(1)
        assertThat(ctorChange.parameterChanges[0].hasTypeChanged()).isFalse()
        assertThat(ctorChange.parameterChanges[0].hasNullabilityChanged()).isTrue()

        val getName = tracked.methodChanges.getValue("Nulls.getName")
        assertThat(getName.hasReturnTypeChanged()).isFalse()
        assertThat(getName.hasReturnNullabilityChanged()).isTrue()

        val setName = tracked.methodChanges.getValue("Nulls.setName")
        assertThat(setName.hasParameterTypesChanged()).isFalse()
        assertThat(setName.parameterChanges).hasSize(1)
        assertThat(setName.parameterChanges[0].hasTypeChanged()).isFalse()
        assertThat(setName.parameterChanges[0].hasNullabilityChanged()).isTrue()

        val getItems = tracked.methodChanges.getValue("Nulls.getItems")
        assertThat(getItems.hasReturnTypeChanged()).isFalse()
        assertThat(getItems.hasReturnNullabilityChanged()).isTrue()

        val setWildcard = tracked.methodChanges.getValue("Nulls.setWildcard")
        assertThat(setWildcard.hasParameterTypesChanged()).isFalse()
        assertThat(setWildcard.parameterChanges).hasSize(1)
        assertThat(setWildcard.parameterChanges[0].hasTypeChanged()).isFalse()
        assertThat(setWildcard.parameterChanges[0].hasNullabilityChanged()).isTrue()

        val label = tracked.fieldChanges.getValue("Nulls.label")
        assertThat(label.hasTypeChanged()).isFalse()
        assertThat(label.hasNullabilityChanged()).isTrue()

        val tags = tracked.fieldChanges.getValue("Nulls.tags")
        assertThat(tags.hasTypeChanged()).isFalse()
        assertThat(tags.hasNullabilityChanged()).isTrue()

        val disabled =
            runDiff(
                oldApi,
                newApi,
                ApiDiffOptions.builder("1.0", "2.0").setShouldTrackNullability(false).build(),
            )
        assertThat(disabled.events).containsExactly("start:1.0->2.0", "end").inOrder()
    }

    @Test
    fun `nested undefined to nonnull type variable nullability changes are tracked`() {
        val oldApi =
            """
                // Signature format: 2.0
                package test.pkg {
                  public class Base<T> {
                    ctor public Base();
                  }
                  public interface Iface<T> {
                  }
                  public class Sub<T> extends test.pkg.Base<T> implements test.pkg.Iface<T> {
                    ctor public Sub();
                    method public java.util.List<T> getList();
                    method public void setWildcard(java.util.List<? extends T>);
                    field public T[] items;
                  }
                }
            """
        val newApi =
            """
                // Signature format: 2.0
                package test.pkg {
                  public class Base<T> {
                    ctor public Base();
                  }
                  public interface Iface<T> {
                  }
                  public class Sub<T> extends test.pkg.Base<@androidx.annotation.NonNull T> implements test.pkg.Iface<@androidx.annotation.NonNull T> {
                    ctor public Sub();
                    method public java.util.List<@androidx.annotation.NonNull T> getList();
                    method public void setWildcard(java.util.List<? extends @androidx.annotation.NonNull T>);
                    field public @androidx.annotation.NonNull T[] items;
                  }
                }
            """
        // Verify the fixture isolates nested UNDEFINED -> NONNULL transitions (identical outer
        // PLATFORM nullability on both sides).
        val oldSub = parse(oldApi, "old.txt").findApiClass("test.pkg.Sub")!!
        val newSub = parse(newApi, "new.txt").findApiClass("test.pkg.Sub")!!
        val oldListType = oldSub.methods.single { it.name == "getList" }.returnType as ApiClassType
        val newListType = newSub.methods.single { it.name == "getList" }.returnType as ApiClassType
        assertThat(oldListType.nullability).isEqualTo(ApiNullability.PLATFORM)
        assertThat(newListType.nullability).isEqualTo(ApiNullability.PLATFORM)
        assertThat(oldListType.arguments.single().nullability).isEqualTo(ApiNullability.UNDEFINED)
        assertThat(newListType.arguments.single().nullability).isEqualTo(ApiNullability.NONNULL)
        val oldArrayType = oldSub.findField("items")!!.type as ApiArrayType
        val newArrayType = newSub.findField("items")!!.type as ApiArrayType
        assertThat(oldArrayType.nullability).isEqualTo(ApiNullability.PLATFORM)
        assertThat(newArrayType.nullability).isEqualTo(ApiNullability.PLATFORM)
        assertThat(oldArrayType.componentType.nullability).isEqualTo(ApiNullability.UNDEFINED)
        assertThat(newArrayType.componentType.nullability).isEqualTo(ApiNullability.NONNULL)

        val tracked = runDiff(oldApi, newApi)

        val subChange = tracked.classChanges.getValue("Sub")
        assertThat(subChange.hasSuperClassChanged()).isTrue()
        assertThat(subChange.removedInterfaces.map { it.qualifiedName })
            .containsExactly("test.pkg.Iface")
        assertThat(subChange.addedInterfaces.map { it.qualifiedName })
            .containsExactly("test.pkg.Iface")

        val getList = tracked.methodChanges.getValue("Sub.getList")
        assertThat(getList.hasReturnTypeChanged()).isFalse()
        assertThat(getList.hasReturnNullabilityChanged()).isTrue()

        val setWildcard = tracked.methodChanges.getValue("Sub.setWildcard")
        assertThat(setWildcard.hasParameterTypesChanged()).isFalse()
        assertThat(setWildcard.parameterChanges).hasSize(1)
        assertThat(setWildcard.parameterChanges[0].hasTypeChanged()).isFalse()
        assertThat(setWildcard.parameterChanges[0].hasNullabilityChanged()).isTrue()

        val items = tracked.fieldChanges.getValue("Sub.items")
        assertThat(items.hasTypeChanged()).isFalse()
        assertThat(items.hasNullabilityChanged()).isTrue()

        val disabled =
            runDiff(
                oldApi,
                newApi,
                ApiDiffOptions.builder("1.0", "2.0").setShouldTrackNullability(false).build(),
            )
        assertThat(disabled.events).containsExactly("start:1.0->2.0", "end").inOrder()
    }

    @Test
    fun `java nullability annotations report nullability change without annotation diff`() {
        val oldApi =
            """
                // Signature format: 2.0
                package test.pkg {
                  public class Annotated {
                    ctor public Annotated(String);
                    method public String getName();
                    method public void setName(@androidx.annotation.Nullable String);
                    field public String label;
                  }
                }
            """
        val newApi =
            """
                // Signature format: 2.0
                package test.pkg {
                  public class Annotated {
                    ctor public Annotated(@androidx.annotation.NonNull String);
                    method @androidx.annotation.Nullable public String getName();
                    method public void setName(@androidx.annotation.NonNull String);
                    field @androidx.annotation.NonNull public String label;
                  }
                }
            """
        val tracked = runDiff(oldApi, newApi)

        val ctorChange = tracked.constructorChanges.getValue("Annotated(java.lang.String)")
        assertThat(ctorChange.annotationChanges.isEmpty).isTrue()
        assertThat(ctorChange.parameterChanges).hasSize(1)
        assertThat(ctorChange.parameterChanges[0].hasTypeChanged()).isFalse()
        assertThat(ctorChange.parameterChanges[0].hasNullabilityChanged()).isTrue()
        assertThat(ctorChange.parameterChanges[0].annotationChanges.isEmpty).isTrue()

        val getName = tracked.methodChanges.getValue("Annotated.getName")
        assertThat(getName.hasReturnTypeChanged()).isFalse()
        assertThat(getName.hasReturnNullabilityChanged()).isTrue()
        assertThat(getName.annotationChanges.isEmpty).isTrue()

        val setName = tracked.methodChanges.getValue("Annotated.setName")
        assertThat(setName.parameterChanges).hasSize(1)
        assertThat(setName.parameterChanges[0].hasTypeChanged()).isFalse()
        assertThat(setName.parameterChanges[0].hasNullabilityChanged()).isTrue()
        assertThat(setName.parameterChanges[0].annotationChanges.isEmpty).isTrue()

        val label = tracked.fieldChanges.getValue("Annotated.label")
        assertThat(label.hasTypeChanged()).isFalse()
        assertThat(label.hasNullabilityChanged()).isTrue()
        assertThat(label.annotationChanges.isEmpty).isTrue()

        val disabled =
            runDiff(
                oldApi,
                newApi,
                ApiDiffOptions.builder("1.0", "2.0").setShouldTrackNullability(false).build(),
            )
        assertThat(disabled.events).containsExactly("start:1.0->2.0", "end").inOrder()
    }

    @Test
    fun `simultaneous type and nullability changes are reported independently`() {
        val oldApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public class Combined {
                    method public String returnBoth();
                    method public String returnTypeOnly();
                    method public void paramBoth(String);
                    method public void paramTypeOnly(String);
                    field public String fieldBoth;
                    field public String fieldTypeOnly;
                  }
                }
            """
        val newApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public class Combined {
                    method public CharSequence? returnBoth();
                    method public CharSequence returnTypeOnly();
                    method public void paramBoth(CharSequence?);
                    method public void paramTypeOnly(CharSequence);
                    field public CharSequence? fieldBoth;
                    field public CharSequence fieldTypeOnly;
                  }
                }
            """
        val tracked = runDiff(oldApi, newApi)

        val returnBoth = tracked.methodChanges.getValue("Combined.returnBoth")
        assertThat(returnBoth.hasReturnTypeChanged()).isTrue()
        assertThat(returnBoth.hasReturnNullabilityChanged()).isTrue()

        val returnTypeOnly = tracked.methodChanges.getValue("Combined.returnTypeOnly")
        assertThat(returnTypeOnly.hasReturnTypeChanged()).isTrue()
        assertThat(returnTypeOnly.hasReturnNullabilityChanged()).isFalse()

        val paramBoth = tracked.methodChanges.getValue("Combined.paramBoth")
        assertThat(paramBoth.hasParameterTypesChanged()).isTrue()
        assertThat(paramBoth.parameterChanges).hasSize(1)
        assertThat(paramBoth.parameterChanges[0].hasTypeChanged()).isTrue()
        assertThat(paramBoth.parameterChanges[0].hasNullabilityChanged()).isTrue()

        val paramTypeOnly = tracked.methodChanges.getValue("Combined.paramTypeOnly")
        assertThat(paramTypeOnly.hasParameterTypesChanged()).isTrue()
        assertThat(paramTypeOnly.parameterChanges).hasSize(1)
        assertThat(paramTypeOnly.parameterChanges[0].hasTypeChanged()).isTrue()
        assertThat(paramTypeOnly.parameterChanges[0].hasNullabilityChanged()).isFalse()

        val fieldBoth = tracked.fieldChanges.getValue("Combined.fieldBoth")
        assertThat(fieldBoth.hasTypeChanged()).isTrue()
        assertThat(fieldBoth.hasNullabilityChanged()).isTrue()

        val fieldTypeOnly = tracked.fieldChanges.getValue("Combined.fieldTypeOnly")
        assertThat(fieldTypeOnly.hasTypeChanged()).isTrue()
        assertThat(fieldTypeOnly.hasNullabilityChanged()).isFalse()
    }

    @Test
    fun `type parameter changes are tracked on classes constructors and methods`() {
        val oldApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public class Container<T extends java.lang.CharSequence> {
                    ctor public <C> Container();
                    method public <M> void rename();
                    method public <A> void addParam();
                    method public inline <T> void toggleReified();
                    method public <T extends java.lang.Runnable & java.lang.Comparable<T>> void reorderBounds();
                    method public <B extends java.lang.Number> void boundNullability();
                    method public <B extends java.util.List<String>> void nestedBoundNullability();
                  }
                  public class Unchanged<T> {
                    ctor public Unchanged();
                  }
                }
            """
        val newApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public class Container<T extends java.lang.Number> {
                    ctor public <C extends java.lang.Comparable<C>> Container();
                    method public <N> void rename();
                    method public <A, B> void addParam();
                    method public inline <reified T> void toggleReified();
                    method public <T extends java.lang.Comparable<T> & java.lang.Runnable> void reorderBounds();
                    method public <B extends java.lang.Number?> void boundNullability();
                    method public <B extends java.util.List<String?>> void nestedBoundNullability();
                  }
                  public class Unchanged<T> {
                    ctor public Unchanged();
                  }
                }
            """
        val result = runDiff(oldApi, newApi)

        assertThat(result.classChanges).doesNotContainKey("Unchanged")
        assertThat(result.classChanges.getValue("Container").hasTypeParametersChanged()).isTrue()
        assertThat(result.classChanges.getValue("Container").hasDeclarationChanges()).isTrue()
        assertThat(result.constructorChanges.getValue("Container()").hasTypeParametersChanged())
            .isTrue()
        assertThat(result.methodChanges.getValue("Container.rename").hasTypeParametersChanged())
            .isTrue()
        assertThat(result.methodChanges.getValue("Container.addParam").hasTypeParametersChanged())
            .isTrue()
        assertThat(
                result.methodChanges.getValue("Container.toggleReified").hasTypeParametersChanged()
            )
            .isTrue()
        assertThat(
                result.methodChanges.getValue("Container.reorderBounds").hasTypeParametersChanged()
            )
            .isTrue()
        assertThat(
                result.methodChanges
                    .getValue("Container.boundNullability")
                    .hasTypeParametersChanged()
            )
            .isTrue()
        assertThat(
                result.methodChanges
                    .getValue("Container.nestedBoundNullability")
                    .hasTypeParametersChanged()
            )
            .isTrue()

        val withoutNullability =
            runDiff(
                oldApi,
                newApi,
                ApiDiffOptions.builder("1.0", "2.0").setShouldTrackNullability(false).build(),
            )
        assertThat(withoutNullability.methodChanges).doesNotContainKey("Container.boundNullability")
        assertThat(withoutNullability.methodChanges)
            .doesNotContainKey("Container.nestedBoundNullability")
        assertThat(
                withoutNullability.methodChanges
                    .getValue("Container.toggleReified")
                    .hasTypeParametersChanged()
            )
            .isTrue()
        assertThat(
                withoutNullability.methodChanges
                    .getValue("Container.reorderBounds")
                    .hasTypeParametersChanged()
            )
            .isTrue()
    }

    @Test
    fun `type parameter nested undefined to nonnull bound nullability changes are tracked`() {
        val oldApi =
            """
                // Signature format: 2.0
                package test.pkg {
                  public class Bounds {
                    method public <T, U extends java.util.List<T>> void nestedBound();
                  }
                }
            """
        val newApi =
            """
                // Signature format: 2.0
                package test.pkg {
                  public class Bounds {
                    method public <T, U extends java.util.List<@androidx.annotation.NonNull T>> void nestedBound();
                  }
                }
            """
        val tracked = runDiff(oldApi, newApi)
        assertThat(tracked.methodChanges.getValue("Bounds.nestedBound").hasTypeParametersChanged())
            .isTrue()

        val disabled =
            runDiff(
                oldApi,
                newApi,
                ApiDiffOptions.builder("1.0", "2.0").setShouldTrackNullability(false).build(),
            )
        assertThat(disabled.events).containsExactly("start:1.0->2.0", "end").inOrder()
    }

    @Test
    fun `requiredTargetLanguage filters additions counts and language transitions`() {
        val oldApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public class Interop {
                    ctor public Interop();
                    method public void hiddenLater();
                  }
                }
                package test.javaonly.removed {
                  @InaccessibleFromKotlin public class OnlyOldJava {
                    ctor public OnlyOldJava();
                  }
                }
                package test.javaonly.matched {
                  @InaccessibleFromKotlin public class AlwaysJava {
                    ctor public AlwaysJava();
                  }
                }
            """
        val newApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public class Interop {
                    ctor public Interop();
                    method @InaccessibleFromKotlin public void hiddenLater();
                    method @InaccessibleFromKotlin public void javaOnly();
                  }
                }
                package test.javaonly.added {
                  @InaccessibleFromKotlin public class OnlyNewJava {
                    ctor public OnlyNewJava();
                  }
                }
                package test.javaonly.matched {
                  @InaccessibleFromKotlin public class AlwaysJava {
                    ctor public AlwaysJava();
                  }
                }
            """
        val javaResult =
            runDiff(
                oldApi,
                newApi,
                ApiDiffOptions.builder("1.0", "2.0")
                    .setRequiredTargetLanguage(ApiTargetLanguage.JAVA)
                    .build(),
            )
        assertThat(javaResult.events)
            .containsExactly(
                "start:1.0->2.0",
                "addPkgStart:test.javaonly.added",
                "addClass:OnlyNewJava",
                "addPkgEnd:test.javaonly.added",
                "remPkgStart:test.javaonly.removed",
                "remClass:OnlyOldJava",
                "remPkgEnd:test.javaonly.removed",
                "chgPkgStart:test.pkg",
                "chgClassStart:Interop",
                "addMethod:javaOnly",
                "chgClassEnd:Interop",
                "chgPkgEnd:test.pkg",
                "end",
            )
            .inOrder()
        assertThat(javaResult.classStats.getValue("Interop").newLocalMemberCount).isEqualTo(3)

        val kotlinResult =
            runDiff(
                oldApi,
                newApi,
                ApiDiffOptions.builder("1.0", "2.0")
                    .setRequiredTargetLanguage(ApiTargetLanguage.KOTLIN)
                    .build(),
            )
        assertThat(kotlinResult.events)
            .containsExactly(
                "start:1.0->2.0",
                "chgPkgStart:test.pkg",
                "chgClassStart:Interop",
                "remMethod:hiddenLater",
                "chgClassEnd:Interop",
                "chgPkgEnd:test.pkg",
                "end",
            )
            .inOrder()
        assertThat(kotlinResult.classStats.getValue("Interop").oldLocalMemberCount).isEqualTo(2)
        assertThat(kotlinResult.classStats.getValue("Interop").newLocalMemberCount).isEqualTo(1)

        // Packages whose classes are all excluded by requiredTargetLanguage do not emit callbacks
        // or inflate summary counts.
        assertThat(kotlinResult.summary!!.oldPackageCount).isEqualTo(1)
        assertThat(kotlinResult.summary!!.newPackageCount).isEqualTo(1)
        assertThat(kotlinResult.summary!!.packagesRemoved).isEqualTo(0)
        assertThat(kotlinResult.summary!!.packagesAdded).isEqualTo(0)
    }

    @Test
    fun `requiredTargetLanguage handles split and unified overloads inherited lookups and transitions`() {
        val oldApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  @InaccessibleFromKotlin public class BecomesKotlin {
                    ctor public BecomesKotlin();
                  }
                  public class LeavesKotlin {
                    ctor public LeavesKotlin();
                  }
                  public class Base {
                    method @InaccessibleFromKotlin public String inherited();
                    method @KotlinOnly public String? inherited();
                    method @InaccessibleFromKotlin public String overrideAdded();
                    method @KotlinOnly public String overrideAdded();
                  }
                  public class Sub extends test.pkg.Base {
                    method public String inherited();
                  }
                  public class CtorEntersKotlin {
                    ctor public CtorEntersKotlin();
                    ctor @InaccessibleFromKotlin public CtorEntersKotlin(long);
                  }
                  public class CtorLeavesKotlin {
                    ctor public CtorLeavesKotlin();
                    ctor public CtorLeavesKotlin(int);
                  }
                  public class Transitions {
                    ctor public Transitions(String);
                    ctor @InaccessibleFromKotlin public Transitions(boolean);
                    ctor @KotlinOnly public Transitions(boolean);
                    method public String splitUnchanged(String);
                    method public String splitKotlinChanged(String);
                    method @InaccessibleFromKotlin public void unifyMe(String);
                    method @KotlinOnly public void unifyMe(String);
                    field public int leavesKotlin;
                    field @InaccessibleFromKotlin public int entersKotlin;
                  }
                }
            """
        val newApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public class BecomesKotlin {
                    ctor public BecomesKotlin();
                  }
                  @InaccessibleFromKotlin public class LeavesKotlin {
                    ctor public LeavesKotlin();
                  }
                  public class Base {
                    method @InaccessibleFromKotlin public String inherited();
                    method @KotlinOnly public String? inherited();
                    method @InaccessibleFromKotlin public String overrideAdded();
                    method @KotlinOnly public String overrideAdded();
                  }
                  public class Sub extends test.pkg.Base {
                    method public String? overrideAdded();
                  }
                  public class CtorEntersKotlin {
                    ctor public CtorEntersKotlin();
                    ctor public CtorEntersKotlin(long);
                  }
                  public class CtorLeavesKotlin {
                    ctor public CtorLeavesKotlin();
                    ctor @InaccessibleFromKotlin public CtorLeavesKotlin(int);
                  }
                  public class Transitions {
                    ctor @InaccessibleFromKotlin public Transitions(String);
                    ctor @KotlinOnly public Transitions(String);
                    ctor public Transitions(boolean);
                    method @InaccessibleFromKotlin public String splitUnchanged(String);
                    method @KotlinOnly public String splitUnchanged(String);
                    method @InaccessibleFromKotlin public String splitKotlinChanged(String);
                    method @KotlinOnly public String? splitKotlinChanged(String);
                    method public void unifyMe(String);
                    field @InaccessibleFromKotlin public int leavesKotlin;
                    field public int entersKotlin;
                  }
                }
            """

        val kotlinResult =
            runDiff(
                oldApi,
                newApi,
                ApiDiffOptions.builder("1.0", "2.0")
                    .setRequiredTargetLanguage(ApiTargetLanguage.KOTLIN)
                    .build(),
            )
        assertThat(kotlinResult.events)
            .containsExactly(
                "start:1.0->2.0",
                "chgPkgStart:test.pkg",
                "addClass:BecomesKotlin",
                "chgClassStart:CtorEntersKotlin",
                "addCtor:long",
                "chgClassEnd:CtorEntersKotlin",
                "chgClassStart:CtorLeavesKotlin",
                "remCtor:int",
                "chgClassEnd:CtorLeavesKotlin",
                "remClass:LeavesKotlin",
                "chgClassStart:Sub",
                "chgMethod:inherited",
                "chgMethod:overrideAdded",
                "chgClassEnd:Sub",
                "chgClassStart:Transitions",
                "chgMethod:splitKotlinChanged",
                "remField:leavesKotlin",
                "addField:entersKotlin",
                "chgClassEnd:Transitions",
                "chgPkgEnd:test.pkg",
                "end",
            )
            .inOrder()
        assertThat(
                kotlinResult.methodChanges.getValue("Sub.inherited").hasReturnNullabilityChanged()
            )
            .isTrue()
        assertThat(
                kotlinResult.methodChanges
                    .getValue("Sub.overrideAdded")
                    .hasReturnNullabilityChanged()
            )
            .isTrue()
        assertThat(
                kotlinResult.methodChanges
                    .getValue("Transitions.splitKotlinChanged")
                    .hasReturnNullabilityChanged()
            )
            .isTrue()
        assertThat(kotlinResult.constructorChanges).isEmpty()

        val javaResult =
            runDiff(
                oldApi,
                newApi,
                ApiDiffOptions.builder("1.0", "2.0")
                    .setRequiredTargetLanguage(ApiTargetLanguage.JAVA)
                    .build(),
            )
        assertThat(javaResult.events)
            .containsExactly(
                "start:1.0->2.0",
                "chgPkgStart:test.pkg",
                "chgClassStart:Sub",
                "chgMethod:inherited",
                "chgMethod:overrideAdded",
                "chgClassEnd:Sub",
                "chgPkgEnd:test.pkg",
                "end",
            )
            .inOrder()
        val javaInherited = javaResult.methodChanges.getValue("Sub.inherited")
        assertThat(javaInherited.hasReturnNullabilityChanged()).isFalse()
        assertThat(javaInherited.inheritanceChange?.kind)
            .isEqualTo(ApiInheritanceChangeKind.LOCAL_TO_INHERITED)
        assertThat(javaInherited.inheritanceChange?.newInheritedFrom).isEqualTo("test.pkg.Base")
        assertThat(
                javaResult.methodChanges.getValue("Sub.overrideAdded").hasReturnNullabilityChanged()
            )
            .isTrue()
    }

    @Test
    fun `sealed permitTypes additions and removals are tracked`() {
        val oldApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public sealed class Shape permits test.pkg.Circle test.pkg.Square {
                  }
                  public final class Circle extends test.pkg.Shape {
                    ctor public Circle();
                  }
                  public final class Square extends test.pkg.Shape {
                    ctor public Square();
                  }
                }
            """
        val newApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public sealed class Shape permits test.pkg.Circle test.pkg.Triangle {
                  }
                  public final class Circle extends test.pkg.Shape {
                    ctor public Circle();
                  }
                  public final class Triangle extends test.pkg.Shape {
                    ctor public Triangle();
                  }
                }
            """
        val result = runDiff(oldApi, newApi)

        val shapeChange = result.classChanges.getValue("Shape")
        assertThat(shapeChange.hasDeclarationChanges()).isTrue()
        assertThat(shapeChange.removedPermitTypes.map { it.qualifiedName })
            .containsExactly("test.pkg.Square")
        assertThat(shapeChange.addedPermitTypes.map { it.qualifiedName })
            .containsExactly("test.pkg.Triangle")

        // Explicit permits vs implicit sealed subtypes in a package with an uppercase segment must
        // match cleanly by qualified name without outerClassType-induced remove+add churn.
        val explicitPermitsApi =
            """
                // Signature format: 5.0
                package test.Pkg {
                  public sealed class Shape permits test.Pkg.Circle {
                  }
                  public final class Circle extends test.Pkg.Shape {
                    ctor public Circle();
                  }
                }
            """
        val implicitPermitsApi =
            """
                // Signature format: 5.0
                package test.Pkg {
                  public sealed class Shape {
                  }
                  public final class Circle extends test.Pkg.Shape {
                    ctor public Circle();
                  }
                }
            """
        val uppercasePkgResult = runDiff(explicitPermitsApi, implicitPermitsApi)
        assertThat(uppercasePkgResult.classChanges).isEmpty()
    }

    @Test
    fun `annotation default value changes are tracked`() {
        val oldApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  @java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.RUNTIME) public @interface Config {
                    method public abstract String label() default "a";
                    method public abstract int retries();
                    method public abstract boolean enabled() default true;
                    method public abstract int unchanged() default 7;
                  }
                }
            """
        val newApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  @java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.RUNTIME) public @interface Config {
                    method public abstract String label() default "b";
                    method public abstract int retries() default 1;
                    method public abstract boolean enabled();
                    method public abstract int unchanged() default 7;
                  }
                }
            """
        val result = runDiff(oldApi, newApi)

        assertThat(result.methodChanges.getValue("Config.label").hasDefaultValueChanged()).isTrue()
        assertThat(result.methodChanges.getValue("Config.retries").hasDefaultValueChanged())
            .isTrue()
        assertThat(result.methodChanges.getValue("Config.enabled").hasDefaultValueChanged())
            .isTrue()
        assertThat(result.methodChanges).doesNotContainKey("Config.unchanged")
    }

    @Test
    fun `inherited member transitions are tracked for methods and fields and can be disabled`() {
        val oldApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public class Base {
                    ctor public Base();
                    method public void movedDown();
                    field public static final int DOWN_FIELD = 1;
                  }
                  public class Sub extends test.pkg.Base {
                    ctor public Sub();
                    method public void movedUp();
                    field public static final int UP_FIELD = 2;
                  }
                }
            """
        val newApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public class Base {
                    ctor public Base();
                    method public void movedUp();
                    field public static final int UP_FIELD = 2;
                  }
                  public class Sub extends test.pkg.Base {
                    ctor public Sub();
                    method public void movedDown();
                    field public static final int DOWN_FIELD = 1;
                  }
                }
            """
        val tracked = runDiff(oldApi, newApi)

        val upMethod = tracked.methodChanges.getValue("Sub.movedUp").inheritanceChange!!
        assertThat(upMethod.kind).isEqualTo(ApiInheritanceChangeKind.LOCAL_TO_INHERITED)
        assertThat(upMethod.oldInheritedFrom).isNull()
        assertThat(upMethod.newInheritedFrom).isEqualTo("test.pkg.Base")

        val downMethod = tracked.methodChanges.getValue("Sub.movedDown").inheritanceChange!!
        assertThat(downMethod.kind).isEqualTo(ApiInheritanceChangeKind.INHERITED_TO_LOCAL)
        assertThat(downMethod.oldInheritedFrom).isEqualTo("test.pkg.Base")
        assertThat(downMethod.newInheritedFrom).isNull()

        val upField = tracked.fieldChanges.getValue("Sub.UP_FIELD").inheritanceChange!!
        assertThat(upField.kind).isEqualTo(ApiInheritanceChangeKind.LOCAL_TO_INHERITED)
        assertThat(upField.oldInheritedFrom).isNull()
        assertThat(upField.newInheritedFrom).isEqualTo("test.pkg.Base")

        val downField = tracked.fieldChanges.getValue("Sub.DOWN_FIELD").inheritanceChange!!
        assertThat(downField.kind).isEqualTo(ApiInheritanceChangeKind.INHERITED_TO_LOCAL)
        assertThat(downField.oldInheritedFrom).isEqualTo("test.pkg.Base")
        assertThat(downField.newInheritedFrom).isNull()

        val subStats = tracked.classStats.getValue("Sub")

        // Sub has ctor + movedUp + UP_FIELD locally in old, and ctor + movedDown + DOWN_FIELD in
        // new.
        assertThat(subStats.oldLocalMemberCount).isEqualTo(3)
        assertThat(subStats.newLocalMemberCount).isEqualTo(3)

        val disabled =
            runDiff(
                oldApi,
                newApi,
                ApiDiffOptions.builder("1.0", "2.0").setShouldTrackInheritedMembers(false).build(),
            )
        assertThat(disabled.methodChanges).isEmpty()
        assertThat(disabled.fieldChanges).isEmpty()
        assertThat(disabled.events)
            .containsExactly(
                "start:1.0->2.0",
                "chgPkgStart:test.pkg",
                "chgClassStart:Base",
                "remMethod:movedDown",
                "addMethod:movedUp",
                "remField:DOWN_FIELD",
                "addField:UP_FIELD",
                "chgClassEnd:Base",
                "chgClassStart:Sub",
                "remMethod:movedUp",
                "addMethod:movedDown",
                "remField:UP_FIELD",
                "addField:DOWN_FIELD",
                "chgClassEnd:Sub",
                "chgPkgEnd:test.pkg",
                "end",
            )
            .inOrder()
    }

    @Test
    fun `shouldTrackInheritedMembers false suppresses pre-existing inheritedFrom transitions`() {
        val oldApi =
            parse(
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Sub {
                        ctor public Sub();
                        method public int unchanged();
                        method public int widened();
                      }
                    }
                """
            )
        val newApi =
            DocumentedCodebase(
                delegate =
                    parse(
                        """
                            // Signature format: 5.0
                            package test.pkg {
                              public class Sub {
                                ctor public Sub();
                                method public int unchanged();
                                method public long widened();
                              }
                            }
                        """
                    )
                        as Codebase,
                docs = emptyMap(),
                inheritedMethods = setOf("test.pkg.Sub#unchanged", "test.pkg.Sub#widened"),
            )

        val enabledListener = RecordingListener()
        ApiDiffer.diff(
            oldApi,
            newApi,
            ApiDiffOptions.builder("1.0", "2.0").setShouldTrackInheritedMembers(true).build(),
            enabledListener,
        )
        assertThat(enabledListener.methodChanges.getValue("Sub.unchanged").inheritanceChange?.kind)
            .isEqualTo(ApiInheritanceChangeKind.LOCAL_TO_INHERITED)
        assertThat(enabledListener.methodChanges.getValue("Sub.widened").inheritanceChange?.kind)
            .isEqualTo(ApiInheritanceChangeKind.LOCAL_TO_INHERITED)

        val disabledListener = RecordingListener()
        ApiDiffer.diff(
            oldApi,
            newApi,
            ApiDiffOptions.builder("1.0", "2.0").setShouldTrackInheritedMembers(false).build(),
            disabledListener,
        )
        assertThat(disabledListener.methodChanges.keys).containsExactly("Sub.widened")
        assertThat(disabledListener.methodChanges.getValue("Sub.widened").hasReturnTypeChanged())
            .isTrue()
        assertThat(disabledListener.methodChanges.getValue("Sub.widened").inheritanceChange)
            .isNull()
    }

    @Test
    fun `typealias diffing reports aliased type nullability type params modifiers annotations and docs`() {
        val oldApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public typealias Stable = java.lang.String;
                  public typealias TypeChanged = java.lang.String;
                  public typealias NullChanged = java.lang.String;
                  public typealias ParamChanged<T> = java.util.List<T>;
                  public typealias ModChanged = java.lang.String;
                  @test.pkg.Tag("v1") public typealias AnnChanged = java.lang.String;
                  public typealias DocChanged = java.lang.String;
                  public typealias RemovedAlias = java.lang.String;
                }
            """
        val newApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public typealias Stable = java.lang.String;
                  public typealias TypeChanged = java.lang.CharSequence;
                  public typealias NullChanged = java.lang.String?;
                  public typealias ParamChanged<T extends java.lang.CharSequence> = java.util.List<T>;
                  public deprecated typealias ModChanged = java.lang.String;
                  @test.pkg.Tag("v2") public typealias AnnChanged = java.lang.String;
                  public typealias DocChanged = java.lang.String;
                  public typealias AddedAlias = java.lang.Integer;
                }
            """
        val oldCodebase =
            DocumentedCodebase(
                parse(oldApi, "old.txt") as Codebase,
                mapOf("test.pkg.DocChanged" to TestItemDocumentation("/** Old alias doc. */")),
            )
        val newCodebase =
            DocumentedCodebase(
                parse(newApi, "new.txt") as Codebase,
                mapOf("test.pkg.DocChanged" to TestItemDocumentation("/** New alias doc. */")),
            )

        val listener = RecordingListener()
        ApiDiffer.diff(
            oldCodebase,
            newCodebase,
            ApiDiffOptions.builder("1.0", "2.0").setShouldTrackDocChanges(true).build(),
            listener,
        )

        assertThat(listener.events)
            .containsExactly(
                "start:1.0->2.0",
                "chgPkgStart:test.pkg",
                "addTypeAlias:AddedAlias",
                "chgTypeAlias:AnnChanged",
                "chgTypeAlias:DocChanged",
                "chgTypeAlias:ModChanged",
                "chgTypeAlias:NullChanged",
                "chgTypeAlias:ParamChanged",
                "remTypeAlias:RemovedAlias",
                "chgTypeAlias:TypeChanged",
                "chgPkgEnd:test.pkg",
                "end",
            )
            .inOrder()

        val typeChanged = listener.typeAliasChanges.getValue("TypeChanged")
        assertThat(typeChanged.hasAliasedTypeChanged()).isTrue()
        assertThat(typeChanged.hasAliasedTypeNullabilityChanged()).isFalse()
        assertThat(typeChanged.hasTypeParametersChanged()).isFalse()
        assertThat(typeChanged.isNewlyDeprecated).isFalse()

        val nullChanged = listener.typeAliasChanges.getValue("NullChanged")
        assertThat(nullChanged.hasAliasedTypeChanged()).isFalse()
        assertThat(nullChanged.hasAliasedTypeNullabilityChanged()).isTrue()

        val paramChanged = listener.typeAliasChanges.getValue("ParamChanged")
        assertThat(paramChanged.hasTypeParametersChanged()).isTrue()
        assertThat(paramChanged.hasAliasedTypeChanged()).isFalse()

        val modChanged = listener.typeAliasChanges.getValue("ModChanged")
        assertThat(modChanged.modifierChanges.addedModifiers)
            .containsExactly(ApiModifier.DEPRECATED)
        assertThat(modChanged.isNewlyDeprecated).isTrue()

        val annChanged = listener.typeAliasChanges.getValue("AnnChanged")
        assertThat(annChanged.annotationChanges.changed).hasSize(1)
        assertThat(annChanged.annotationChanges.changed[0].oldAnnotation.qualifiedName)
            .isEqualTo("test.pkg.Tag")

        val docChanged = listener.typeAliasChanges.getValue("DocChanged")
        assertThat(docChanged.docChange?.oldDocumentation?.text).isEqualTo("/** Old alias doc. */")
        assertThat(docChanged.docChange?.newDocumentation?.text).isEqualTo("/** New alias doc. */")

        val pkgStats = listener.packageStats.getValue("test.pkg")
        assertThat(pkgStats.oldClassCount).isEqualTo(0)
        assertThat(pkgStats.newClassCount).isEqualTo(0)
        assertThat(pkgStats.oldTypeAliasCount).isEqualTo(8)
        assertThat(pkgStats.newTypeAliasCount).isEqualTo(8)
        assertThat(pkgStats.typeAliasesRemoved).isEqualTo(1)
        assertThat(pkgStats.typeAliasesAdded).isEqualTo(1)
        assertThat(pkgStats.typeAliasesChanged).isEqualTo(6)
        // (1 + 1 + 2 * 6) / (8 + 8) = 14 / 16 = 87.5%
        assertThat(pkgStats.percentDifference).isWithin(0.001).of(87.5)

        val summary = listener.summary!!
        assertThat(summary.typeAliasesRemoved).isEqualTo(1)
        assertThat(summary.typeAliasesAdded).isEqualTo(1)
        assertThat(summary.typeAliasesChanged).isEqualTo(6)

        // With nullability tracking disabled, NullChanged is omitted.
        val noNullResult =
            runDiff(
                oldApi,
                newApi,
                ApiDiffOptions.builder("1.0", "2.0").setShouldTrackNullability(false).build(),
            )
        assertThat(noNullResult.typeAliasChanges.keys).doesNotContain("NullChanged")
    }

    @Test
    fun `added packages emit classes before typealiases in ascending fullName order`() {
        val oldApi = "// Signature format: 5.0\n"
        val newApi =
            """
                // Signature format: 5.0
                package test.added {
                  public typealias BetaAlias = java.lang.String;
                  public typealias AlphaAlias = java.lang.Integer;
                  public class ZetaClass {
                    ctor public ZetaClass();
                  }
                  public class AlphaClass {
                    ctor public AlphaClass();
                  }
                }
            """
        val result = runDiff(oldApi, newApi)

        assertThat(result.events)
            .containsExactly(
                "start:1.0->2.0",
                "addPkgStart:test.added",
                "addClass:AlphaClass",
                "addClass:ZetaClass",
                "addTypeAlias:AlphaAlias",
                "addTypeAlias:BetaAlias",
                "addPkgEnd:test.added",
                "end",
            )
            .inOrder()
    }

    @Test
    fun `property diffing emits properties between methods and fields in canonical order`() {
        val oldApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public class Foo {
                    ctor public Foo();
                    method public void removedMethod();
                    property public int removedProp;
                    property public int typeChanged;
                    property public String nullChanged;
                    property public <T> int T.typeParamChanged;
                    property public int modChanged;
                    property @test.pkg.Tag("v1") public int annChanged;
                    property public int docChanged;
                    property public int String.ext;
                    property public int Integer.ext;
                    property public int ext;
                    property public int ctx(context String);
                    property public int ctx(context Integer);
                    field public static final int REMOVED_FIELD = 1;
                  }
                }
            """
        val newApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public class Foo {
                    ctor public Foo();
                    method public void addedMethod();
                    property public int addedProp;
                    property public long typeChanged;
                    property public String? nullChanged;
                    property public <T extends java.lang.CharSequence> int T.typeParamChanged;
                    property public deprecated int modChanged;
                    property @test.pkg.Tag("v2") public int annChanged;
                    property public int docChanged;
                    field public static final int ADDED_FIELD = 2;
                  }
                }
            """
        val oldCodebase =
            DocumentedCodebase(
                parse(oldApi, "old.txt") as Codebase,
                mapOf("test.pkg.Foo#docChanged" to TestItemDocumentation("/** Old prop doc. */")),
            )
        val newCodebase =
            DocumentedCodebase(
                parse(newApi, "new.txt") as Codebase,
                mapOf("test.pkg.Foo#docChanged" to TestItemDocumentation("/** New prop doc. */")),
            )

        val listener = RecordingListener()
        ApiDiffer.diff(
            oldCodebase,
            newCodebase,
            ApiDiffOptions.builder("1.0", "2.0").setShouldTrackDocChanges(true).build(),
            listener,
        )

        assertThat(listener.events)
            .containsExactly(
                "start:1.0->2.0",
                "chgPkgStart:test.pkg",
                "chgClassStart:Foo",
                "remMethod:removedMethod",
                "addMethod:addedMethod",
                "remProp:ctx(java.lang.Integer)",
                "remProp:ctx(java.lang.String)",
                "remProp:ext",
                "remProp:java.lang.Integer.ext",
                "remProp:java.lang.String.ext",
                "remProp:removedProp",
                "addProp:addedProp",
                "chgProp:annChanged",
                "chgProp:docChanged",
                "chgProp:modChanged",
                "chgProp:nullChanged",
                "chgProp:typeChanged",
                "chgProp:T.typeParamChanged",
                "remField:REMOVED_FIELD",
                "addField:ADDED_FIELD",
                "chgClassEnd:Foo",
                "chgPkgEnd:test.pkg",
                "end",
            )
            .inOrder()

        assertThat(listener.propertyChanges.getValue("Foo.typeChanged").hasTypeChanged()).isTrue()
        assertThat(listener.propertyChanges.getValue("Foo.typeChanged").hasNullabilityChanged())
            .isFalse()
        assertThat(listener.propertyChanges.getValue("Foo.nullChanged").hasTypeChanged()).isFalse()
        assertThat(listener.propertyChanges.getValue("Foo.nullChanged").hasNullabilityChanged())
            .isTrue()
        assertThat(
                listener.propertyChanges
                    .getValue("Foo.T.typeParamChanged")
                    .hasTypeParametersChanged()
            )
            .isTrue()
        assertThat(
                listener.propertyChanges.getValue("Foo.modChanged").modifierChanges.addedModifiers
            )
            .containsExactly(ApiModifier.DEPRECATED)
        assertThat(listener.propertyChanges.getValue("Foo.annChanged").annotationChanges.changed)
            .hasSize(1)
        assertThat(
                listener.propertyChanges
                    .getValue("Foo.docChanged")
                    .docChange
                    ?.oldDocumentation
                    ?.text
            )
            .isEqualTo("/** Old prop doc. */")
        assertThat(
                listener.propertyChanges
                    .getValue("Foo.docChanged")
                    .docChange
                    ?.newDocumentation
                    ?.text
            )
            .isEqualTo("/** New prop doc. */")

        val stats = listener.classStats.getValue("Foo")
        assertThat(stats.propertiesRemoved).isEqualTo(6)
        assertThat(stats.propertiesAdded).isEqualTo(1)
        assertThat(stats.propertiesChanged).isEqualTo(6)
        assertThat(stats.totalMemberChanges)
            .isEqualTo(
                stats.constructorsRemoved +
                    stats.constructorsAdded +
                    stats.constructorsChanged +
                    stats.methodsRemoved +
                    stats.methodsAdded +
                    stats.methodsChanged +
                    stats.propertiesRemoved +
                    stats.propertiesAdded +
                    stats.propertiesChanged +
                    stats.fieldsRemoved +
                    stats.fieldsAdded +
                    stats.fieldsChanged
            )
        val summary = listener.summary!!
        assertThat(summary.propertiesRemoved).isEqualTo(6)
        assertThat(summary.propertiesAdded).isEqualTo(1)
        assertThat(summary.propertiesChanged).isEqualTo(6)

        // Filtering to JAVA excludes Kotlin-only properties while keeping Java methods and fields.
        val javaResult =
            runDiff(
                oldApi,
                newApi,
                ApiDiffOptions.builder("1.0", "2.0")
                    .setRequiredTargetLanguage(ApiTargetLanguage.JAVA)
                    .build(),
            )
        assertThat(javaResult.events)
            .containsExactly(
                "start:1.0->2.0",
                "chgPkgStart:test.pkg",
                "chgClassStart:Foo",
                "remMethod:removedMethod",
                "addMethod:addedMethod",
                "remField:REMOVED_FIELD",
                "addField:ADDED_FIELD",
                "chgClassEnd:Foo",
                "chgPkgEnd:test.pkg",
                "end",
            )
            .inOrder()
    }

    @Test
    fun `property diffing tracks extension receiver and context parameter changes`() {
        val oldApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public class Extensions {
                    property public int String.extNull;
                    property public int java.util.List<@test.pkg.TagA String>.extAnn;
                    property public int ctxNull(context String s);
                    property public int ctxAnn(context @test.pkg.TagA String s);
                    property public int ctxTypeAnn(context java.util.List<@test.pkg.TagA String> s);
                    property public int ctxName(context String first);
                    property public int ctxBroken(context @test.pkg.Tag(value=bad + 1) String s);
                  }
                }
            """
        val newApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public class Extensions {
                    property public int String?.extNull;
                    property public int java.util.List<@test.pkg.TagB String>.extAnn;
                    property public int ctxNull(context String? s);
                    property public int ctxAnn(context @test.pkg.TagB String s);
                    property public int ctxTypeAnn(context java.util.List<@test.pkg.TagB String> s);
                    property public int ctxName(context String second);
                    property public int ctxBroken(context @test.pkg.Tag(value=bad + 1) String s);
                  }
                }
            """

        val diagnostics = mutableListOf<ApiDiagnostic>()
        val result =
            runDiff(
                oldApi,
                newApi,
                ApiDiffOptions.builder("1.0", "2.0")
                    .setShouldTrackParameterNames(true)
                    .setDiagnosticHandler { diagnostics.add(it) }
                    .build(),
            )

        assertThat(result.propertyChanges.keys)
            .containsExactly(
                "Extensions.java.lang.String.extNull",
                "Extensions.java.util.List<java.lang.String>.extAnn",
                "Extensions.ctxNull(java.lang.String)",
                "Extensions.ctxAnn(java.lang.String)",
                "Extensions.ctxTypeAnn(java.util.List<java.lang.String>)",
                "Extensions.ctxName(java.lang.String)",
            )

        val extNull = result.propertyChanges.getValue("Extensions.java.lang.String.extNull")
        assertThat(extNull.hasReceiverTypeChanged()).isFalse()
        assertThat(extNull.hasReceiverNullabilityChanged()).isTrue()
        assertThat(extNull.contextParameterChanges).isEmpty()

        val extAnn =
            result.propertyChanges.getValue("Extensions.java.util.List<java.lang.String>.extAnn")
        assertThat(extAnn.hasReceiverTypeChanged()).isTrue()
        assertThat(extAnn.hasReceiverNullabilityChanged()).isFalse()
        assertThat(extAnn.hasTypeChanged()).isFalse()

        val ctxNull = result.propertyChanges.getValue("Extensions.ctxNull(java.lang.String)")
        assertThat(ctxNull.hasReceiverTypeChanged()).isFalse()
        assertThat(ctxNull.contextParameterChanges).hasSize(1)
        assertThat(ctxNull.contextParameterChanges[0].index).isEqualTo(0)
        assertThat(ctxNull.contextParameterChanges[0].hasNullabilityChanged()).isTrue()
        assertThat(ctxNull.contextParameterChanges[0].hasTypeChanged()).isFalse()

        val ctxAnn = result.propertyChanges.getValue("Extensions.ctxAnn(java.lang.String)")
        assertThat(ctxAnn.contextParameterChanges).hasSize(1)
        assertThat(
                ctxAnn.contextParameterChanges[0].annotationChanges.removed.map { it.qualifiedName }
            )
            .containsExactly("test.pkg.TagA")
        assertThat(
                ctxAnn.contextParameterChanges[0].annotationChanges.added.map { it.qualifiedName }
            )
            .containsExactly("test.pkg.TagB")

        val ctxTypeAnn =
            result.propertyChanges.getValue(
                "Extensions.ctxTypeAnn(java.util.List<java.lang.String>)"
            )
        assertThat(ctxTypeAnn.contextParameterChanges).hasSize(1)
        assertThat(ctxTypeAnn.contextParameterChanges[0].hasTypeChanged()).isTrue()

        val ctxName = result.propertyChanges.getValue("Extensions.ctxName(java.lang.String)")
        assertThat(ctxName.contextParameterChanges).hasSize(1)
        assertThat(ctxName.contextParameterChanges[0].hasNameChanged()).isTrue()

        // Malformed context parameter annotation reports once per API with the property's line.
        assertThat(diagnostics).hasSize(2)
        for (diagnostic in diagnostics) {
            assertThat(diagnostic.issue.name).isEqualTo("InvalidSignatureValue")
            assertThat(diagnostic.fileLocation.line).isEqualTo(10)
        }

        // Disabling nullability, annotations, and parameter names suppresses all property diffs.
        val quietResult =
            runDiff(
                oldApi,
                newApi,
                ApiDiffOptions.builder("1.0", "2.0")
                    .setShouldTrackNullability(false)
                    .setShouldTrackAnnotations(false)
                    .setShouldTrackParameterNames(false)
                    .build(),
            )
        assertThat(quietResult.propertyChanges).isEmpty()
    }

    @Test
    fun `property diffing tracks mutability setter visibility accessors backing field and inheritance`() {
        val oldApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public class Base {
                    ctor public Base();
                    method public int getInheritedVar();
                    method public void setInheritedVar(int);
                    property public int inheritedVar;
                  }
                  public class Sub extends test.pkg.Base {
                    ctor public Sub();
                    method public int getValToVar();
                    property public int valToVar;
                    method public int getSetterVis();
                    method public void setSetterVis(int);
                    property public int setterVis;
                    method public int getPrivateSet();
                    method public void setPrivateSet(int);
                    property public int privateSet;
                    method public int getGetterAnn();
                    property public int getterAnn;
                    method public int getBacked();
                    field public int backedField;
                    property public int backed;
                    method public int getInheritedVar();
                    method public void setInheritedVar(int);
                    property public int inheritedVar;
                  }
                }
            """
        val newApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public class Base {
                    ctor public Base();
                    method public int getInheritedVar();
                    method public void setInheritedVar(int);
                    property public int inheritedVar;
                  }
                  public class Sub extends test.pkg.Base {
                    ctor public Sub();
                    method public int getValToVar();
                    method public void setValToVar(int);
                    property public int valToVar;
                    method public int getSetterVis();
                    method protected void setSetterVis(int);
                    property public int setterVis;
                    method public int getPrivateSet();
                    property public int privateSet;
                    method @test.pkg.GetterTag public int getGetterAnn();
                    property public int getterAnn;
                    method public int getBacked();
                    field public deprecated int backedField;
                    property public int backed;
                  }
                }
            """
        val oldCodebase = parse(oldApi, "old.txt") as Codebase
        val newCodebase = parse(newApi, "new.txt") as Codebase

        // Attach real getter/setter/backingField/setterVisibility via DefaultItemFactory so
        // DefaultPropertyItem.duplicate() is exercised during inheritance matching.
        linkProperty(
            oldCodebase,
            "test.pkg.Base",
            "inheritedVar",
            getterName = "getInheritedVar",
            setterName = "setInheritedVar",
            setterVisibility = VisibilityLevel.PUBLIC,
        )
        linkProperty(
            newCodebase,
            "test.pkg.Base",
            "inheritedVar",
            getterName = "getInheritedVar",
            setterName = "setInheritedVar",
            setterVisibility = VisibilityLevel.PUBLIC,
        )
        linkProperty(
            oldCodebase,
            "test.pkg.Sub",
            "inheritedVar",
            getterName = "getInheritedVar",
            setterName = "setInheritedVar",
            setterVisibility = VisibilityLevel.PUBLIC,
        )
        linkProperty(
            oldCodebase,
            "test.pkg.Sub",
            "valToVar",
            getterName = "getValToVar",
            setterName = null,
            setterVisibility = null,
        )
        linkProperty(
            newCodebase,
            "test.pkg.Sub",
            "valToVar",
            getterName = "getValToVar",
            setterName = "setValToVar",
            setterVisibility = VisibilityLevel.PUBLIC,
        )
        linkProperty(
            oldCodebase,
            "test.pkg.Sub",
            "setterVis",
            getterName = "getSetterVis",
            setterName = "setSetterVis",
            setterVisibility = VisibilityLevel.PUBLIC,
        )
        linkProperty(
            newCodebase,
            "test.pkg.Sub",
            "setterVis",
            getterName = "getSetterVis",
            setterName = "setSetterVis",
            setterVisibility = VisibilityLevel.PROTECTED,
        )
        linkProperty(
            oldCodebase,
            "test.pkg.Sub",
            "privateSet",
            getterName = "getPrivateSet",
            setterName = "setPrivateSet",
            setterVisibility = VisibilityLevel.PUBLIC,
        )
        linkProperty(
            newCodebase,
            "test.pkg.Sub",
            "privateSet",
            getterName = "getPrivateSet",
            setterName = null,
            setterVisibility = VisibilityLevel.PRIVATE,
        )
        linkProperty(
            oldCodebase,
            "test.pkg.Sub",
            "getterAnn",
            getterName = "getGetterAnn",
        )
        linkProperty(
            newCodebase,
            "test.pkg.Sub",
            "getterAnn",
            getterName = "getGetterAnn",
        )
        linkProperty(
            oldCodebase,
            "test.pkg.Sub",
            "backed",
            getterName = "getBacked",
            backingFieldName = "backedField",
        )
        linkProperty(
            newCodebase,
            "test.pkg.Sub",
            "backed",
            getterName = "getBacked",
            backingFieldName = "backedField",
        )

        val listener = RecordingListener()
        ApiDiffer.diff(
            oldCodebase,
            newCodebase,
            ApiDiffOptions.builder("1.0", "2.0").build(),
            listener,
        )

        val valToVar = listener.propertyChanges.getValue("Sub.valToVar")
        assertThat(valToVar.hasMutabilityChanged()).isTrue()
        assertThat(valToVar.hasSetterVisibilityChanged()).isFalse()
        assertThat(valToVar.oldSetterVisibility).isNull()
        assertThat(valToVar.newSetterVisibility).isNull()
        assertThat(valToVar.getterChanges).isNull()
        assertThat(valToVar.setterChanges).isNull()

        val setterVis = listener.propertyChanges.getValue("Sub.setterVis")
        assertThat(setterVis.hasMutabilityChanged()).isFalse()
        assertThat(setterVis.hasSetterVisibilityChanged()).isTrue()
        assertThat(setterVis.oldSetterVisibility).isEqualTo(ApiVisibility.PUBLIC)
        assertThat(setterVis.newSetterVisibility).isEqualTo(ApiVisibility.PROTECTED)
        assertThat(setterVis.setterChanges).isNotNull()
        assertThat(setterVis.setterChanges!!.modifierChanges.oldVisibility)
            .isEqualTo(ApiVisibility.PUBLIC)
        assertThat(setterVis.setterChanges!!.modifierChanges.newVisibility)
            .isEqualTo(ApiVisibility.PROTECTED)
        assertThat(setterVis.setterChanges!!.inheritanceChange).isNull()

        val privateSet = listener.propertyChanges.getValue("Sub.privateSet")
        assertThat(privateSet.hasMutabilityChanged()).isTrue()
        assertThat(privateSet.hasSetterVisibilityChanged()).isTrue()
        assertThat(privateSet.oldSetterVisibility).isEqualTo(ApiVisibility.PUBLIC)
        assertThat(privateSet.newSetterVisibility).isEqualTo(ApiVisibility.PRIVATE)
        assertThat(privateSet.setterChanges).isNull()

        val getterAnn = listener.propertyChanges.getValue("Sub.getterAnn")
        assertThat(getterAnn.getterChanges).isNotNull()
        assertThat(getterAnn.getterChanges!!.annotationChanges.added.map { it.qualifiedName })
            .containsExactly("test.pkg.GetterTag")
        assertThat(getterAnn.getterChanges!!.inheritanceChange).isNull()

        val backed = listener.propertyChanges.getValue("Sub.backed")
        assertThat(backed.backingFieldChanges).isNotNull()
        assertThat(backed.backingFieldChanges!!.modifierChanges.addedModifiers)
            .containsExactly(ApiModifier.DEPRECATED)
        assertThat(backed.backingFieldChanges!!.inheritanceChange).isNull()

        // Inherited var duplicated by DefaultPropertyItem.duplicate() must NOT falsely report
        // mutability change even though duplicate() nulls setter on the duplicate.
        val inheritedVar = listener.propertyChanges.getValue("Sub.inheritedVar")
        assertThat(inheritedVar.inheritanceChange?.kind)
            .isEqualTo(ApiInheritanceChangeKind.LOCAL_TO_INHERITED)
        assertThat(inheritedVar.inheritanceChange?.newInheritedFrom).isEqualTo("test.pkg.Base")
        assertThat(inheritedVar.hasMutabilityChanged()).isFalse()
        assertThat(inheritedVar.hasSetterVisibilityChanged()).isFalse()
        assertThat(inheritedVar.getterChanges).isNull()
        assertThat(inheritedVar.setterChanges).isNull()
    }

    @Test
    fun `forRemoval marker changes fire callbacks across all declarations distinct from Deprecated`() {
        val oldApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public class AddedForRemoval {
                    ctor public AddedForRemoval();
                  }
                  @ForRemoval public class RemovedForRemoval {
                    ctor public RemovedForRemoval();
                  }
                  @ForRemoval public class UnchangedForRemoval {
                    ctor public UnchangedForRemoval();
                  }
                  public class Members {
                    ctor public Members();
                    ctor @ForRemoval public Members(int);
                    method public void markMethod();
                    method @ForRemoval public void unmarkMethod();
                    method @ForRemoval public void stayMarkedButChangeReturn();
                    method @ForRemoval public void stayMarkedUnchanged();
                    method public void deprecatedForRemovalOnly();
                    property public int markProp;
                    property @ForRemoval public int unmarkProp;
                    field public static final int MARK_FIELD = 1;
                    field @ForRemoval public static final int UNMARK_FIELD = 2;
                  }
                  public typealias MarkAlias = java.lang.String;
                  @ForRemoval public typealias UnmarkAlias = java.lang.String;
                  @ForRemoval public typealias UnchangedAlias = java.lang.String;
                }
            """
        val newApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  @ForRemoval public class AddedForRemoval {
                    ctor public AddedForRemoval();
                  }
                  public class RemovedForRemoval {
                    ctor public RemovedForRemoval();
                  }
                  @ForRemoval public class UnchangedForRemoval {
                    ctor public UnchangedForRemoval();
                  }
                  public class Members {
                    ctor @ForRemoval public Members();
                    ctor public Members(int);
                    method @ForRemoval @FlaggedApi("test.flag") public void markMethod();
                    method public void unmarkMethod();
                    method @ForRemoval public int stayMarkedButChangeReturn();
                    method @ForRemoval public void stayMarkedUnchanged();
                    method @Deprecated(forRemoval=true) public void deprecatedForRemovalOnly();
                    property @ForRemoval public int markProp;
                    property public int unmarkProp;
                    field @ForRemoval public static final int MARK_FIELD = 1;
                    field public static final int UNMARK_FIELD = 2;
                  }
                  @ForRemoval public typealias MarkAlias = java.lang.String;
                  public typealias UnmarkAlias = java.lang.String;
                  @ForRemoval public typealias UnchangedAlias = java.lang.String;
                }
            """
        val result = runDiff(oldApi, newApi)

        assertThat(result.classChanges.keys)
            .containsExactly("AddedForRemoval", "Members", "RemovedForRemoval")
        assertThat(result.classChanges.getValue("AddedForRemoval").hasDeclarationChanges()).isTrue()
        assertThat(result.classChanges.getValue("AddedForRemoval").hasForRemovalChanged()).isTrue()
        assertThat(result.classChanges.getValue("AddedForRemoval").isOldForRemoval).isFalse()
        assertThat(result.classChanges.getValue("AddedForRemoval").isNewForRemoval).isTrue()
        assertThat(
                result.classChanges
                    .getValue("AddedForRemoval")
                    .modifierChanges
                    .hasDeprecatedForRemovalChanged()
            )
            .isFalse()

        assertThat(result.classChanges.getValue("RemovedForRemoval").hasForRemovalChanged())
            .isTrue()
        assertThat(result.classChanges.getValue("RemovedForRemoval").isOldForRemoval).isTrue()
        assertThat(result.classChanges.getValue("RemovedForRemoval").isNewForRemoval).isFalse()

        // Constructor @ForRemoval add/remove.
        val ctorAdded = result.constructorChanges.getValue("Members()")
        assertThat(ctorAdded.hasForRemovalChanged()).isTrue()
        assertThat(ctorAdded.isOldForRemoval).isFalse()
        assertThat(ctorAdded.isNewForRemoval).isTrue()

        val ctorRemoved = result.constructorChanges.getValue("Members(int)")
        assertThat(ctorRemoved.hasForRemovalChanged()).isTrue()
        assertThat(ctorRemoved.isOldForRemoval).isTrue()
        assertThat(ctorRemoved.isNewForRemoval).isFalse()

        // Method @ForRemoval add, remove, preserved across another edit, omitted when unchanged,
        // and distinct from @Deprecated(forRemoval = true).
        assertThat(result.methodChanges.keys)
            .containsExactly(
                "Members.markMethod",
                "Members.unmarkMethod",
                "Members.stayMarkedButChangeReturn",
                "Members.deprecatedForRemovalOnly",
            )
        val markMethod = result.methodChanges.getValue("Members.markMethod")
        assertThat(markMethod.hasForRemovalChanged()).isTrue()
        assertThat(markMethod.isOldForRemoval).isFalse()
        assertThat(markMethod.isNewForRemoval).isTrue()
        assertThat(markMethod.annotationChanges.added.map { it.qualifiedName })
            .containsExactly("android.annotation.FlaggedApi")

        val unmarkMethod = result.methodChanges.getValue("Members.unmarkMethod")
        assertThat(unmarkMethod.hasForRemovalChanged()).isTrue()
        assertThat(unmarkMethod.isOldForRemoval).isTrue()
        assertThat(unmarkMethod.isNewForRemoval).isFalse()

        val stayMarked = result.methodChanges.getValue("Members.stayMarkedButChangeReturn")
        assertThat(stayMarked.hasReturnTypeChanged()).isTrue()
        assertThat(stayMarked.hasForRemovalChanged()).isFalse()
        assertThat(stayMarked.isOldForRemoval).isTrue()
        assertThat(stayMarked.isNewForRemoval).isTrue()

        val depOnly = result.methodChanges.getValue("Members.deprecatedForRemovalOnly")
        assertThat(depOnly.hasForRemovalChanged()).isFalse()
        assertThat(depOnly.isOldForRemoval).isFalse()
        assertThat(depOnly.isNewForRemoval).isFalse()
        assertThat(depOnly.modifierChanges.hasDeprecatedForRemovalChanged()).isTrue()
        assertThat(depOnly.modifierChanges.isNewDeprecatedForRemoval).isTrue()

        // Property @ForRemoval add/remove.
        val markProp = result.propertyChanges.getValue("Members.markProp")
        assertThat(markProp.hasForRemovalChanged()).isTrue()
        assertThat(markProp.isOldForRemoval).isFalse()
        assertThat(markProp.isNewForRemoval).isTrue()

        val unmarkProp = result.propertyChanges.getValue("Members.unmarkProp")
        assertThat(unmarkProp.hasForRemovalChanged()).isTrue()
        assertThat(unmarkProp.isOldForRemoval).isTrue()
        assertThat(unmarkProp.isNewForRemoval).isFalse()

        // Field @ForRemoval add/remove.
        val markField = result.fieldChanges.getValue("Members.MARK_FIELD")
        assertThat(markField.hasForRemovalChanged()).isTrue()
        assertThat(markField.isOldForRemoval).isFalse()
        assertThat(markField.isNewForRemoval).isTrue()

        val unmarkField = result.fieldChanges.getValue("Members.UNMARK_FIELD")
        assertThat(unmarkField.hasForRemovalChanged()).isTrue()
        assertThat(unmarkField.isOldForRemoval).isTrue()
        assertThat(unmarkField.isNewForRemoval).isFalse()

        // TypeAlias @ForRemoval add/remove (and omitted when unchanged).
        assertThat(result.typeAliasChanges.keys).containsExactly("MarkAlias", "UnmarkAlias")
        assertThat(result.typeAliasChanges.getValue("MarkAlias").hasForRemovalChanged()).isTrue()
        assertThat(result.typeAliasChanges.getValue("MarkAlias").isOldForRemoval).isFalse()
        assertThat(result.typeAliasChanges.getValue("MarkAlias").isNewForRemoval).isTrue()
        assertThat(result.typeAliasChanges.getValue("UnmarkAlias").hasForRemovalChanged()).isTrue()
        assertThat(result.typeAliasChanges.getValue("UnmarkAlias").isOldForRemoval).isTrue()
        assertThat(result.typeAliasChanges.getValue("UnmarkAlias").isNewForRemoval).isFalse()
    }

    @Test
    fun `parameter diffing tracks public names default values parameter kinds and varargs`() {
        val oldApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public class Params {
                    ctor public Params(String oldName);
                    method public void renamedOnly(String before);
                    method public void unnamedUnchanged(String);
                    method public void defaultAdded(String label);
                    method public void defaultRemoved(optional String label);
                    method public void kindChanged(receiver String target, context String scope);
                    method public void varargsChanged(String[] values);
                  }
                }
            """
        val newApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public class Params {
                    ctor public Params(String newName);
                    method public void renamedOnly(String after);
                    method public void unnamedUnchanged(String);
                    method public void defaultAdded(optional String label);
                    method public void defaultRemoved(String label);
                    method public void kindChanged(String target, String scope);
                    method public void varargsChanged(String... values);
                  }
                }
            """

        // Default options (shouldTrackParameterNames = false): rename-only constructor/method are
        // omitted, while default-value, parameter-kind, and varargs changes are still reported.
        val defaultResult = runDiff(oldApi, newApi)
        assertThat(defaultResult.constructorChanges).isEmpty()
        assertThat(defaultResult.methodChanges.keys)
            .containsExactly(
                "Params.defaultAdded",
                "Params.defaultRemoved",
                "Params.kindChanged",
                "Params.varargsChanged",
            )

        val defaultAdded = defaultResult.methodChanges.getValue("Params.defaultAdded")
        assertThat(defaultAdded.hasParameterTypesChanged()).isFalse()
        assertThat(defaultAdded.parameterChanges).hasSize(1)
        assertThat(defaultAdded.parameterChanges[0].hasDefaultValueChanged()).isTrue()
        assertThat(defaultAdded.parameterChanges[0].oldParameter.hasDefaultValue).isFalse()
        assertThat(defaultAdded.parameterChanges[0].newParameter.hasDefaultValue).isTrue()
        assertThat(defaultAdded.parameterChanges[0].hasNameChanged()).isFalse()
        assertThat(defaultAdded.parameterChanges[0].hasKindChanged()).isFalse()
        assertThat(defaultAdded.parameterChanges[0].hasVarargsChanged()).isFalse()

        val defaultRemoved = defaultResult.methodChanges.getValue("Params.defaultRemoved")
        assertThat(defaultRemoved.parameterChanges.single().hasDefaultValueChanged()).isTrue()
        assertThat(defaultRemoved.parameterChanges.single().oldParameter.hasDefaultValue).isTrue()
        assertThat(defaultRemoved.parameterChanges.single().newParameter.hasDefaultValue).isFalse()

        val kindChanged = defaultResult.methodChanges.getValue("Params.kindChanged")
        assertThat(kindChanged.parameterChanges).hasSize(2)
        assertThat(kindChanged.parameterChanges[0].index).isEqualTo(0)
        assertThat(kindChanged.parameterChanges[0].hasKindChanged()).isTrue()
        assertThat(kindChanged.parameterChanges[0].oldParameter.parameterKind)
            .isEqualTo(ApiParameterKind.RECEIVER)
        assertThat(kindChanged.parameterChanges[0].newParameter.parameterKind)
            .isEqualTo(ApiParameterKind.VALUE)
        assertThat(kindChanged.parameterChanges[1].index).isEqualTo(1)
        assertThat(kindChanged.parameterChanges[1].hasKindChanged()).isTrue()
        assertThat(kindChanged.parameterChanges[1].oldParameter.parameterKind)
            .isEqualTo(ApiParameterKind.CONTEXT)
        assertThat(kindChanged.parameterChanges[1].newParameter.parameterKind)
            .isEqualTo(ApiParameterKind.VALUE)

        val varargsChanged = defaultResult.methodChanges.getValue("Params.varargsChanged")
        assertThat(varargsChanged.parameterChanges.single().hasVarargsChanged()).isTrue()
        assertThat(varargsChanged.parameterChanges.single().hasTypeChanged()).isTrue()

        // Opt-in parameter name tracking reports rename-only constructor and method edits while
        // still skipping unnamed parameters whose publicName is null on both sides.
        val trackedResult =
            runDiff(
                oldApi,
                newApi,
                ApiDiffOptions.builder("1.0", "2.0").setShouldTrackParameterNames(true).build(),
            )
        assertThat(trackedResult.constructorChanges.keys)
            .containsExactly("Params(java.lang.String)")
        val ctorParam =
            trackedResult.constructorChanges
                .getValue("Params(java.lang.String)")
                .parameterChanges
                .single()
        assertThat(ctorParam.hasNameChanged()).isTrue()
        assertThat(ctorParam.oldParameter.publicName).isEqualTo("oldName")
        assertThat(ctorParam.newParameter.publicName).isEqualTo("newName")

        assertThat(trackedResult.methodChanges.keys)
            .containsExactly(
                "Params.renamedOnly",
                "Params.defaultAdded",
                "Params.defaultRemoved",
                "Params.kindChanged",
                "Params.varargsChanged",
            )
        val renamedParam =
            trackedResult.methodChanges.getValue("Params.renamedOnly").parameterChanges.single()
        assertThat(renamedParam.hasNameChanged()).isTrue()
        assertThat(renamedParam.hasTypeChanged()).isFalse()
        assertThat(renamedParam.oldParameter.publicName).isEqualTo("before")
        assertThat(renamedParam.newParameter.publicName).isEqualTo("after")
    }

    @Test
    fun `type-use annotations are diffed when annotation tracking is enabled`() {
        val oldApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public class TypeUse implements java.util.List<java.lang.Integer> {
                    method public java.util.List<java.lang.Integer> genericArg();
                    method public java.lang.String[] arrayAnn();
                    method public void paramGeneric(java.util.List<java.lang.Integer> items);
                    method public java.util.List<java.lang.String> nullabilityOnly();
                    method public java.util.List<?> wildcardBoundAdded();
                    method public java.util.List<? extends @test.pkg.Tag Object> wildcardBoundRemoved();
                    method public java.util.List<?> wildcardUnannotatedBound();
                    method public <T extends java.lang.Number> void boundAnn();
                    method public <T extends java.lang.Number> void typeParamDeclAnn();
                    method public <T extends java.lang.Number> void typeParamDeclAnnSame();
                    property public int propTypeAnn;
                    field public int fieldTypeAnn;
                  }
                  public typealias AliasTypeAnn = java.util.List<java.lang.Integer>;
                }
            """
        val newApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public class TypeUse implements java.util.List<@test.pkg.Range(from=0) java.lang.Integer> {
                    method public java.util.List<@test.pkg.Range(from=0) java.lang.Integer> genericArg();
                    method public java.lang.String @test.pkg.NonEmpty [] arrayAnn();
                    method public void paramGeneric(java.util.List<@test.pkg.Range(from=0) java.lang.Integer> items);
                    method public java.util.List<@androidx.annotation.Nullable java.lang.String?> nullabilityOnly();
                    method public java.util.List<? extends @test.pkg.Tag Object> wildcardBoundAdded();
                    method public java.util.List<?> wildcardBoundRemoved();
                    method public java.util.List<? extends Object> wildcardUnannotatedBound();
                    method public <T extends @test.pkg.Range(from=0) java.lang.Number> void boundAnn();
                    method public <T extends java.lang.Number> void typeParamDeclAnn();
                    method public <T extends java.lang.Number> void typeParamDeclAnnSame();
                    property public @test.pkg.Tag int propTypeAnn;
                    field public @test.pkg.Tag int fieldTypeAnn;
                  }
                  public typealias AliasTypeAnn = java.util.List<@test.pkg.Range(from=0) java.lang.Integer>;
                }
            """

        // Attach declaration annotations directly to TypeParameterItem.modifiers (as produced by
        // source-backed PSI/Turbine codebases).
        val oldCodebase = parse(oldApi, "old.txt") as Codebase
        val newCodebase = parse(newApi, "new.txt") as Codebase
        annotateMethodTypeParam(
            oldCodebase,
            "test.pkg.TypeUse",
            "typeParamDeclAnn",
            "test.pkg.TagA"
        )
        annotateMethodTypeParam(
            newCodebase,
            "test.pkg.TypeUse",
            "typeParamDeclAnn",
            "test.pkg.TagB"
        )
        annotateMethodTypeParam(
            oldCodebase,
            "test.pkg.TypeUse",
            "typeParamDeclAnnSame",
            "test.pkg.TagA",
        )
        annotateMethodTypeParam(
            newCodebase,
            "test.pkg.TypeUse",
            "typeParamDeclAnnSame",
            "test.pkg.TagA",
        )

        val result = RecordingListener()
        ApiDiffer.diff(
            oldCodebase,
            newCodebase,
            ApiDiffOptions.builder("1.0", "2.0").build(),
            result,
        )

        val clsChange = result.classChanges.getValue("TypeUse")
        assertThat(clsChange.removedInterfaces).hasSize(1)
        assertThat(clsChange.addedInterfaces).hasSize(1)
        assertThat((clsChange.addedInterfaces[0].arguments[0]).annotations.map { it.qualifiedName })
            .containsExactly("test.pkg.Range")

        val genericArg = result.methodChanges.getValue("TypeUse.genericArg")
        assertThat(genericArg.hasReturnTypeChanged()).isTrue()
        assertThat(genericArg.hasReturnNullabilityChanged()).isFalse()

        val arrayAnn = result.methodChanges.getValue("TypeUse.arrayAnn")
        assertThat(arrayAnn.hasReturnTypeChanged()).isTrue()

        val paramGeneric = result.methodChanges.getValue("TypeUse.paramGeneric")
        assertThat(paramGeneric.hasParameterTypesChanged()).isTrue()
        assertThat(paramGeneric.parameterChanges).hasSize(1)
        assertThat(paramGeneric.parameterChanges[0].hasTypeChanged()).isTrue()
        assertThat(
                (paramGeneric.parameterChanges[0].newParameter.type as ApiClassType)
                    .arguments[0]
                    .annotations
                    .map { it.qualifiedName }
            )
            .containsExactly("test.pkg.Range")

        // Filtered-out nullability annotations must NOT trigger hasReturnTypeChanged().
        val nullabilityOnly = result.methodChanges.getValue("TypeUse.nullabilityOnly")
        assertThat(nullabilityOnly.hasReturnTypeChanged()).isFalse()
        assertThat(nullabilityOnly.hasReturnNullabilityChanged()).isTrue()

        assertThat(
                result.methodChanges.getValue("TypeUse.wildcardBoundAdded").hasReturnTypeChanged()
            )
            .isTrue()
        assertThat(
                result.methodChanges.getValue("TypeUse.wildcardBoundRemoved").hasReturnTypeChanged()
            )
            .isTrue()
        assertThat(result.methodChanges).doesNotContainKey("TypeUse.wildcardUnannotatedBound")
        assertThat(result.methodChanges.getValue("TypeUse.boundAnn").hasTypeParametersChanged())
            .isTrue()
        assertThat(
                result.methodChanges.getValue("TypeUse.typeParamDeclAnn").hasTypeParametersChanged()
            )
            .isTrue()
        assertThat(result.methodChanges).doesNotContainKey("TypeUse.typeParamDeclAnnSame")
        assertThat(result.propertyChanges.getValue("TypeUse.propTypeAnn").hasTypeChanged()).isTrue()
        assertThat(result.fieldChanges.getValue("TypeUse.fieldTypeAnn").hasTypeChanged()).isTrue()
        assertThat(result.typeAliasChanges.getValue("AliasTypeAnn").hasAliasedTypeChanged())
            .isTrue()

        // Disabling annotation tracking suppresses all non-nullability type-use annotation diffs.
        val noAnnResult = RecordingListener()
        ApiDiffer.diff(
            oldCodebase,
            newCodebase,
            ApiDiffOptions.builder("1.0", "2.0").setShouldTrackAnnotations(false).build(),
            noAnnResult,
        )
        assertThat(noAnnResult.classChanges.getValue("TypeUse").hasDeclarationChanges()).isFalse()
        assertThat(noAnnResult.methodChanges.keys).containsExactly("TypeUse.nullabilityOnly")
        assertThat(noAnnResult.propertyChanges).isEmpty()
        assertThat(noAnnResult.fieldChanges).isEmpty()
        assertThat(noAnnResult.typeAliasChanges).isEmpty()

        // Kotlin-name-type-order files attach annotations after `:` to ApiType.annotations.
        val oldKotlinOrder =
            """
                // Signature format: 5.0
                // - kotlin-name-type-order=yes
                package test.compose {
                  public class Host {
                    method public setContent(content: kotlin.jvm.functions.Function0<kotlin.Unit>): void;
                  }
                }
            """
        val newKotlinOrder =
            """
                // Signature format: 5.0
                // - kotlin-name-type-order=yes
                package test.compose {
                  public class Host {
                    method public setContent(content: @androidx.compose.runtime.Composable kotlin.jvm.functions.Function0<kotlin.Unit>): void;
                  }
                }
            """
        val composeResult = runDiff(oldKotlinOrder, newKotlinOrder)
        val setContent = composeResult.methodChanges.getValue("Host.setContent")
        assertThat(setContent.hasParameterTypesChanged()).isTrue()
        assertThat(setContent.parameterChanges).hasSize(1)
        assertThat(setContent.parameterChanges[0].hasTypeChanged()).isTrue()
        assertThat(
                setContent.parameterChanges[0].newParameter.type.annotations.map {
                    it.qualifiedName
                }
            )
            .containsExactly("androidx.compose.runtime.Composable")
    }

    @Test
    fun `diagnosticHandler recovers from malformed lazy signature values and falls back to raw text`() {
        assertThat(IssueRegistry.default.findIssueById("InvalidSignatureValue"))
            .isSameInstanceAs(ModelIssues.INVALID_SIGNATURE_VALUE)

        val brokenAnnotationApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public class BrokenAnn {
                    method @test.pkg.Tag(value=bad + 1) public void run();
                  }
                }
            """
        val brokenDefaultApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public @interface BrokenDefault {
                    method public abstract int count() default bad + 1;
                  }
                }
            """
        val brokenFieldApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public class BrokenField {
                    field public static final int VALUE = bad + 1;
                  }
                }
            """

        // Without diagnosticHandler, lazy value evaluation errors propagate fail-fast.
        assertThrows(ValueProviderException::class.java) {
            runDiff(brokenAnnotationApi, brokenAnnotationApi)
        }
        assertThrows(ValueProviderException::class.java) {
            runDiff(brokenDefaultApi, brokenDefaultApi)
        }
        assertThrows(ValueProviderException::class.java) { runDiff(brokenFieldApi, brokenFieldApi) }

        // With diagnosticHandler, identical malformed raw values emit structured diagnostics once
        // per failing target, do not produce spurious diffs, and allow subsequent classes to diff.
        val oldSame =
            """
                // Signature format: 5.0
                package test.pkg {
                  public @interface Ann {
                    method public abstract int count() default bad + 1;
                  }
                  public class Sample extends test.pkg.Base<@test.pkg.Tag(value=bad + 1) java.lang.String> {
                    method @test.pkg.Tag(value=bad + 1) public void sameBrokenAnn();
                    method @Deprecated(forRemoval=bad + 1, since="35") public void brokenDeprecated();
                    method public java.util.List<@test.pkg.Tag(value=bad + 1) java.lang.String> brokenTypeAnn();
                    method public void intactMethod();
                    field public static final int SAME_BROKEN = bad + 1;
                  }
                  public class Zebra {
                    method public void stillDiffed();
                  }
                }
            """
        val newSame =
            """
                // Signature format: 5.0
                package test.pkg {
                  public @interface Ann {
                    method public abstract int count() default bad + 1;
                  }
                  public class Sample extends test.pkg.Base<@test.pkg.Tag(value=bad + 1) java.lang.String> {
                    method @test.pkg.Tag(value=bad + 1) public void sameBrokenAnn();
                    method @Deprecated(forRemoval=bad + 1, since="35") public void brokenDeprecated();
                    method public java.util.List<@test.pkg.Tag(value=bad + 1) java.lang.String> brokenTypeAnn();
                    method public void intactMethod();
                    method public void addedMethod();
                    field public static final int SAME_BROKEN = bad + 1;
                  }
                  public class Zebra {
                    method public int stillDiffed();
                  }
                }
            """
        val sameDiagnostics = mutableListOf<ApiDiagnostic>()
        val sameResult =
            runDiff(
                oldSame,
                newSame,
                ApiDiffOptions.builder("1.0", "2.0")
                    .setDiagnosticHandler { sameDiagnostics.add(it) }
                    .build(),
            )

        // Six malformed values in old.txt + six in new.txt = 12 deduplicated diagnostics.
        assertThat(sameDiagnostics).hasSize(12)
        for (diagnostic in sameDiagnostics) {
            assertThat(diagnostic.issue.name).isEqualTo("InvalidSignatureValue")
            assertThat(diagnostic.effectiveSeverity).isEqualTo(ApiSeverity.ERROR)
            assertThat(diagnostic.fileLocation.filename).isNotNull()
            assertThat(diagnostic.fileLocation.line).isGreaterThan(0)
            assertThat(diagnostic.formattedMessage).contains("[InvalidSignatureValue]")
        }
        assertThat(sameDiagnostics.count { it.fileLocation.filename!!.endsWith("old.txt") })
            .isEqualTo(6)
        assertThat(sameDiagnostics.count { it.fileLocation.filename!!.endsWith("new.txt") })
            .isEqualTo(6)

        // Identical broken values must NOT produce spurious changes; valid changes still report.
        assertThat(sameResult.classChanges.keys).containsExactly("Sample", "Zebra")
        assertThat(sameResult.classChanges.getValue("Sample").hasDeclarationChanges()).isFalse()
        assertThat(sameResult.methodChanges.keys).containsExactly("Zebra.stillDiffed")
        assertThat(sameResult.fieldChanges).isEmpty()
        assertThat(sameResult.events).contains("addMethod:addedMethod")

        // Differing malformed raw values and broken-vs-valid transitions ARE reported as changes,
        // and a raw fallback never collides with a valid string literal of the same text.
        val oldChanged =
            """
                // Signature format: 5.0
                package test.pkg {
                  public @interface Ann {
                    method public abstract int count() default bad + 1;
                  }
                  public class Sample {
                    method @test.pkg.Tag(value=bad + 1) public void changedBrokenAnn();
                    method @test.pkg.Tag(value=bad + 1) public void brokenToStringLiteral();
                    field public static final int CHANGED_BROKEN = bad + 1;
                    field public static final int BROKEN_TO_VALID = bad + 1;
                  }
                }
            """
        val newChanged =
            """
                // Signature format: 5.0
                package test.pkg {
                  public @interface Ann {
                    method public abstract int count() default bad + 2;
                  }
                  public class Sample {
                    method @test.pkg.Tag(value=bad + 2) public void changedBrokenAnn();
                    method @test.pkg.Tag(value="bad + 1") public void brokenToStringLiteral();
                    field public static final int CHANGED_BROKEN = bad + 2;
                    field public static final int BROKEN_TO_VALID = 42;
                  }
                }
            """
        val changedDiagnostics = mutableListOf<ApiDiagnostic>()
        val changedResult =
            runDiff(
                oldChanged,
                newChanged,
                ApiDiffOptions.builder("1.0", "2.0")
                    .setDiagnosticHandler { changedDiagnostics.add(it) }
                    .build(),
            )
        assertThat(changedDiagnostics).hasSize(8)
        assertThat(changedResult.methodChanges.getValue("Ann.count").hasDefaultValueChanged())
            .isTrue()
        assertThat(
                changedResult.methodChanges
                    .getValue("Sample.changedBrokenAnn")
                    .annotationChanges
                    .changed
            )
            .hasSize(1)
        assertThat(
                changedResult.methodChanges
                    .getValue("Sample.brokenToStringLiteral")
                    .annotationChanges
                    .changed
            )
            .hasSize(1)
        assertThat(
                changedResult.fieldChanges
                    .getValue("Sample.CHANGED_BROKEN")
                    .hasConstantValueChanged()
            )
            .isTrue()
        assertThat(
                changedResult.fieldChanges
                    .getValue("Sample.BROKEN_TO_VALID")
                    .hasConstantValueChanged()
            )
            .isTrue()
    }

    @Test
    fun `fault-tolerant diagnostics deduplicate inherited method and property parameter annotations`() {
        val oldApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public class Base {
                    method @test.pkg.Tag(value="ok") public void brokenMethodAnn();
                    method public void brokenParamAnn(@test.pkg.Tag(value="ok") String p);
                    method public void brokenParamTypeAnn(java.util.List<@test.pkg.Tag(value="ok") String> p);
                    property public int brokenCtxProp(context @test.pkg.Tag(value="ok") String s);
                  }
                  public class Sub1 extends test.pkg.Base {
                    method @test.pkg.Tag(value="ok") public void brokenMethodAnn();
                    method public void brokenParamAnn(@test.pkg.Tag(value="ok") String p);
                    method public void brokenParamTypeAnn(java.util.List<@test.pkg.Tag(value="ok") String> p);
                    property public int brokenCtxProp(context @test.pkg.Tag(value="ok") String s);
                  }
                  public class Sub2 extends test.pkg.Base {
                    method @test.pkg.Tag(value="ok") public void brokenMethodAnn();
                    method public void brokenParamAnn(@test.pkg.Tag(value="ok") String p);
                    method public void brokenParamTypeAnn(java.util.List<@test.pkg.Tag(value="ok") String> p);
                    property public int brokenCtxProp(context @test.pkg.Tag(value="ok") String s);
                  }
                }
            """
        val newApi =
            """
                // Signature format: 5.0
                package test.pkg {
                  public class Base {
                    method @test.pkg.Tag(value=bad + 1) public void brokenMethodAnn();
                    method public void brokenParamAnn(@test.pkg.Tag(value=bad + 1) String p);
                    method public void brokenParamTypeAnn(java.util.List<@test.pkg.Tag(value=bad + 1) String> p);
                    property public int brokenCtxProp(context @test.pkg.Tag(value=bad + 1) String s);
                  }
                  public class Sub1 extends test.pkg.Base {
                  }
                  public class Sub2 extends test.pkg.Base {
                  }
                }
            """

        val diagnostics = mutableListOf<ApiDiagnostic>()
        val result =
            runDiff(
                oldApi,
                newApi,
                ApiDiffOptions.builder("1.0", "2.0")
                    .setDiagnosticHandler { diagnostics.add(it) }
                    .build(),
            )

        // Each of the 4 malformed annotations on Base must be reported exactly once even though
        // Sub1 and Sub2 both inherit duplicated MethodItem / PropertyItem / ParameterItem copies.
        assertThat(diagnostics).hasSize(4)
        for (diagnostic in diagnostics) {
            assertThat(diagnostic.issue.name).isEqualTo("InvalidSignatureValue")
            assertThat(diagnostic.fileLocation.filename.orEmpty()).endsWith("new.txt")
        }
        assertThat(result.methodChanges.keys)
            .containsAtLeast(
                "Base.brokenMethodAnn",
                "Sub1.brokenMethodAnn",
                "Sub2.brokenMethodAnn",
                "Base.brokenParamAnn",
                "Sub1.brokenParamAnn",
                "Sub2.brokenParamAnn",
                "Base.brokenParamTypeAnn",
                "Sub1.brokenParamTypeAnn",
                "Sub2.brokenParamTypeAnn",
            )
        assertThat(result.propertyChanges.keys)
            .containsAtLeast(
                "Base.brokenCtxProp(java.lang.String)",
                "Sub1.brokenCtxProp(java.lang.String)",
                "Sub2.brokenCtxProp(java.lang.String)",
            )
    }

    private fun linkProperty(
        codebase: Codebase,
        className: String,
        propertyName: String,
        getterName: String? = null,
        setterName: String? = null,
        backingFieldName: String? = null,
        setterVisibility: VisibilityLevel? = null,
    ) {
        val cls = codebase.findClass(className) as SkeletonClassItem
        val existing = cls.properties.single { it.name == propertyName }
        val getter = getterName?.let { name -> cls.methods.single { it.name == name } }
        val setter = setterName?.let { name -> cls.methods.single { it.name == name } }
        val backingField = backingFieldName?.let { name -> cls.fields.single { it.name == name } }
        val factory = DefaultItemFactory(codebase as DefaultCodebase, SourceLanguage.KOTLIN)
        val replacement =
            factory.createPropertyItem(
                modifiers = existing.modifiers,
                name = existing.name,
                containingClass = cls,
                type = existing.type,
                receiver = existing.receiver,
                typeParameterList = existing.typeParameterList,
                setterVisibility = setterVisibility,
                contextParameterFactory = { emptyList() },
                getter = getter,
                setter = setter,
                backingField = backingField,
            )
        cls.replaceOrAddProperty(replacement)
    }

    private fun annotateMethodTypeParam(
        codebase: Codebase,
        className: String,
        methodName: String,
        annotationName: String,
    ) {
        val cls = codebase.findClass(className) as SkeletonClassItem
        val existing = cls.methods.single { it.name == methodName }
        val factory = DefaultItemFactory(codebase as DefaultCodebase, SourceLanguage.JAVA)
        val annotatedParams =
            existing.typeParameterList.map { param ->
                val ann =
                    checkNotNull(AnnotationItem.createMarkerAnnotation(codebase, annotationName))
                factory
                    .createTypeParameterItem(
                        modifiers =
                            createImmutableModifiers(
                                VisibilityLevel.PACKAGE_PRIVATE,
                                annotations = param.modifiers.annotations + ann,
                            ),
                        name = param.name,
                        isReified = param.isReified,
                    )
                    .apply { bounds = param.typeBounds }
            }
        val typeParamList =
            object : TypeParameterList, List<TypeParameterItem> by annotatedParams {
                override fun toSource(configuration: TypeStringConfiguration): String =
                    existing.typeParameterList.toSource(configuration)

                override fun toString(): String = toSource()

                override fun equals(other: Any?): Boolean = annotatedParams == other

                override fun hashCode(): Int = annotatedParams.hashCode()
            }
        val replacement =
            factory.createMethodItem(
                modifiers = existing.modifiers,
                documentationFactory = ItemDocumentation.NONE_FACTORY,
                name = existing.name,
                containingClass = cls,
                typeParameterList = typeParamList,
                returnType = existing.returnType,
                parameterItemsFactory = { emptyList() },
                throwsTypes = existing.throwsTypes,
                defaultValueProvider = null,
                isExtensionMethod = existing.isExtensionMethod,
            )
        cls.replaceOrAddMethod(replacement)
    }

    private class RecordingListener : ApiDiffListener {
        val events = mutableListOf<String>()
        val packageChanges = mutableMapOf<String, ApiPackageChange>()
        val packageStats = mutableMapOf<String, ApiPackageDiffStats>()
        val classChanges = mutableMapOf<String, ApiClassChange>()
        val classStats = mutableMapOf<String, ApiClassDiffStats>()
        val typeAliasChanges = mutableMapOf<String, ApiTypeAliasChange>()
        val constructorChanges = mutableMapOf<String, ApiConstructorChange>()
        val methodChanges = mutableMapOf<String, ApiMethodChange>()
        val propertyChanges = mutableMapOf<String, ApiPropertyChange>()
        val fieldChanges = mutableMapOf<String, ApiFieldChange>()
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

        override fun onChangedClassStart(
            oldClass: ApiClass,
            newClass: ApiClass,
            changes: ApiClassChange,
        ) {
            events.add("chgClassStart:${newClass.fullName}")
            classChanges[newClass.fullName] = changes
        }

        override fun onChangedClassEnd(
            oldClass: ApiClass,
            newClass: ApiClass,
            stats: ApiClassDiffStats,
        ) {
            events.add("chgClassEnd:${newClass.fullName}")
            classStats[newClass.fullName] = stats
        }

        override fun onRemovedConstructor(oldConstructor: ApiConstructor) {
            events.add("remCtor:${paramSignature(oldConstructor)}")
        }

        override fun onAddedConstructor(newConstructor: ApiConstructor) {
            events.add("addCtor:${paramSignature(newConstructor)}")
        }

        override fun onChangedConstructor(
            oldConstructor: ApiConstructor,
            newConstructor: ApiConstructor,
            changes: ApiConstructorChange,
        ) {
            val sig = paramSignature(newConstructor)
            events.add("chgCtor:$sig")
            constructorChanges["${newConstructor.containingClass.fullName}($sig)"] = changes
        }

        override fun onRemovedMethod(oldMethod: ApiMethod) {
            events.add("remMethod:${oldMethod.name}")
        }

        override fun onAddedMethod(newMethod: ApiMethod) {
            events.add("addMethod:${newMethod.name}")
        }

        override fun onChangedMethod(
            oldMethod: ApiMethod,
            newMethod: ApiMethod,
            changes: ApiMethodChange,
        ) {
            events.add("chgMethod:${newMethod.name}")
            methodChanges["${newMethod.containingClass.fullName}.${newMethod.name}"] = changes
        }

        override fun onRemovedProperty(oldProperty: ApiProperty) {
            events.add("remProp:${propertyKey(oldProperty)}")
        }

        override fun onAddedProperty(newProperty: ApiProperty) {
            events.add("addProp:${propertyKey(newProperty)}")
        }

        override fun onChangedProperty(
            oldProperty: ApiProperty,
            newProperty: ApiProperty,
            changes: ApiPropertyChange,
        ) {
            val key = propertyKey(newProperty)
            events.add("chgProp:$key")
            propertyChanges["${newProperty.containingClass.fullName}.$key"] = changes
        }

        override fun onRemovedField(oldField: ApiField) {
            events.add("remField:${oldField.name}")
        }

        override fun onAddedField(newField: ApiField) {
            events.add("addField:${newField.name}")
        }

        override fun onChangedField(
            oldField: ApiField,
            newField: ApiField,
            changes: ApiFieldChange,
        ) {
            events.add("chgField:${newField.name}")
            fieldChanges["${newField.containingClass.fullName}.${newField.name}"] = changes
        }

        override fun onRemovedTypeAlias(oldTypeAlias: ApiTypeAlias) {
            events.add("remTypeAlias:${oldTypeAlias.fullName}")
        }

        override fun onAddedTypeAlias(newTypeAlias: ApiTypeAlias) {
            events.add("addTypeAlias:${newTypeAlias.fullName}")
        }

        override fun onChangedTypeAlias(
            oldTypeAlias: ApiTypeAlias,
            newTypeAlias: ApiTypeAlias,
            changes: ApiTypeAliasChange,
        ) {
            events.add("chgTypeAlias:${newTypeAlias.fullName}")
            typeAliasChanges[newTypeAlias.fullName] = changes
        }

        override fun onDiffEnd(summary: ApiDiffSummary) {
            events.add("end")
            this.summary = summary
        }

        private fun paramSignature(ctor: ApiConstructor): String =
            ctor.parameters.joinToString(",") { it.type.toTypeString() }

        private fun propertyKey(property: ApiProperty): String = buildString {
            property.receiver?.let {
                append(it.toTypeString())
                append('.')
            }
            append(property.name)
            if (property.contextParameters.isNotEmpty()) {
                append('(')
                append(property.contextParameters.joinToString(",") { it.type.toTypeString() })
                append(')')
            }
        }
    }

    /**
     * Test [ItemDocumentation] stub that rejects direct [print] calls on the live instance and
     * counts [duplicate] and duplicated [print] invocations to verify non-mutating cached lookup.
     */
    private class TestItemDocumentation(
        private val text: String,
        private val parent: TestItemDocumentation? = null,
    ) : ItemDocumentation {
        var directPrintCount = 0
        var duplicateCount = 0
        var duplicatePrintCount = 0

        override val isHidden: Boolean = false
        override val isRemoved: Boolean = false
        override val isDeprecated: Boolean = false
        override val mainDescription: DocContent? = null
        override val mainDescriptionOwner: DocContentOwner
            get() = error("Unused in test")

        override fun duplicate(item: SelectableItem): ItemDocumentation {
            duplicateCount++
            return TestItemDocumentation(text, parent = this)
        }

        override fun snapshot(item: SelectableItem): ItemDocumentation = duplicate(item)

        override fun hasBlockTagOfType(blockTagType: String): Boolean = false

        override fun print(writer: PrintWriter, outputFormat: DocCommentOutputFormat) {
            if (parent == null) {
                directPrintCount++
                throw AssertionError("Live ItemDocumentation must be duplicated before printing")
            }
            parent.duplicatePrintCount++
            writer.print(text)
        }

        override fun blockTagDescription(tagTypeName: String): DocContent? = null

        override fun blockTagDescriptionOwner(tagTypeName: String): DocContentOwner =
            error("Unused in test")

        override fun paramTagDescription(name: String): DocContent? = null

        override fun paramTagDescriptionOwner(name: String): DocContentOwner =
            error("Unused in test")

        override fun check(predicate: DocContentPredicate): Boolean = false

        override fun requiresSourceComment(): Boolean = text.isNotBlank()

        override fun removeDeprecatedSection() {}

        override fun addUniqueBlockTagSectionWithSimpleText(tagTypeName: String, text: String) {}

        override fun appendDocComment(text: String) {}

        override fun appendReturnDoc(text: String) {}

        override fun appendParamDoc(name: String, text: String) {}
    }

    /**
     * Delegating [Codebase] attaching [TestItemDocumentation] entries to signature-parsed items.
     */
    private class DocumentedCodebase(
        private val delegate: Codebase,
        docs: Map<String, TestItemDocumentation>,
        inheritedMethods: Set<String> = emptySet(),
    ) : Codebase by delegate {
        private val wrappedPackages =
            delegate.getPackages().packages.map {
                DocumentedPackageItem(it, this, docs, inheritedMethods)
            }
        private val classesByName =
            wrappedPackages.flatMap { it.allClasses() }.associateBy { it.qualifiedName }

        override fun accept(visitor: ItemVisitor) {
            visitor.visit(this)
        }

        override fun getPackages(): PackageList = PackageList(wrappedPackages)

        override val allPackages: List<PackageItem>
            get() = wrappedPackages

        override val allClasses: List<ClassItem>
            get() = wrappedPackages.flatMap { it.allClasses }

        override val allTypeAliases: List<ApiTypeAlias>
            get() = wrappedPackages.flatMap { it.allTypeAliases }

        override fun findPackage(pkgName: String): PackageItem? =
            wrappedPackages.firstOrNull { it.qualifiedName == pkgName }

        override fun findClass(className: String): ClassItem? = classesByName[className]

        override fun findApiClass(className: String): ClassItem? =
            classesByName[className]?.takeIf { it.emit && it.classKind != ClassKind.TYPEALIAS }

        override fun findApiTypeAlias(typeAliasName: String): ApiTypeAlias? =
            classesByName[typeAliasName]
                ?.takeIf { it.emit && it.classKind == ClassKind.TYPEALIAS }
                ?.asApiTypeAlias()
    }

    /** Delegating [PackageItem] overriding [codebase], [documentation], and child wrappers. */
    private class DocumentedPackageItem(
        private val delegate: PackageItem,
        override val codebase: Codebase,
        docs: Map<String, TestItemDocumentation>,
        inheritedMethods: Set<String> = emptySet(),
    ) : PackageItem by delegate {
        private val wrappedTopLevel =
            delegate.topLevelClasses.map {
                DocumentedClassItem(it, codebase, docs, inheritedMethods)
            }

        override val documentation: ItemDocumentation? = docs[delegate.qualifiedName]

        override fun accept(visitor: ItemVisitor) {
            visitor.visit(this)
        }

        override val topLevelClasses: List<ClassItem>
            get() = wrappedTopLevel

        override fun allClasses(): Sequence<ClassItem> =
            wrappedTopLevel.asSequence().flatMap { flattenClasses(it) }

        override val allClasses: List<ClassItem>
            get() = allClasses().filter { it.classKind != ClassKind.TYPEALIAS }.toList()

        override val allTypeAliases: List<ApiTypeAlias>
            get() =
                allClasses()
                    .filter { it.emit && it.classKind == ClassKind.TYPEALIAS }
                    .map { it.asApiTypeAlias() }
                    .toList()

        private fun flattenClasses(cls: ClassItem): Sequence<ClassItem> =
            sequenceOf(cls) + cls.nestedClasses.asSequence().flatMap { flattenClasses(it) }
    }

    /** Delegating [ClassItem] overriding [codebase], [documentation], and member wrappers. */
    private class DocumentedClassItem(
        private val delegate: ClassItem,
        override val codebase: Codebase,
        docs: Map<String, TestItemDocumentation>,
        inheritedMethods: Set<String> = emptySet(),
    ) : ClassItem by delegate {
        private val wrappedNested =
            delegate.nestedClasses.map { DocumentedClassItem(it, codebase, docs, inheritedMethods) }
        private val wrappedConstructors =
            delegate.constructors.map { DocumentedConstructorItem(it, codebase, docs) }
        private val wrappedMethods =
            delegate.methods.map { DocumentedMethodItem(it, codebase, docs, inheritedMethods) }
        private val wrappedProperties =
            delegate.properties.map { DocumentedPropertyItem(it, codebase, docs) }
        private val wrappedFields = delegate.fields.map { DocumentedFieldItem(it, codebase, docs) }

        override val documentation: ItemDocumentation? = docs[delegate.qualifiedName]

        override fun accept(visitor: ItemVisitor) {
            visitor.visit(this)
        }

        override val nestedClasses: List<ClassItem>
            get() = wrappedNested

        override val constructors: List<ConstructorItem>
            get() = wrappedConstructors

        override val methods: List<MethodItem>
            get() = wrappedMethods

        override val properties: List<PropertyItem>
            get() = wrappedProperties

        override val fields: List<FieldItem>
            get() = wrappedFields
    }

    /** Delegating [ConstructorItem] overriding [codebase] and [documentation]. */
    private class DocumentedConstructorItem(
        private val delegate: ConstructorItem,
        override val codebase: Codebase,
        docs: Map<String, TestItemDocumentation>,
    ) : ConstructorItem by delegate {
        override val documentation: ItemDocumentation? =
            docs["${delegate.containingClass.qualifiedName}#<init>"]

        override fun accept(visitor: ItemVisitor) {
            visitor.visit(this)
        }
    }

    /** Delegating [MethodItem] overriding [codebase], [documentation], and [inheritedFrom]. */
    private class DocumentedMethodItem(
        private val delegate: MethodItem,
        override val codebase: Codebase,
        docs: Map<String, TestItemDocumentation>,
        inheritedMethods: Set<String> = emptySet(),
    ) : MethodItem by delegate {
        private val memberKey = "${delegate.containingClass.qualifiedName}#${delegate.name}"

        override val documentation: ItemDocumentation? = docs[memberKey]

        override val inheritedFrom: ClassItem? =
            if (memberKey in inheritedMethods) delegate.containingClass else delegate.inheritedFrom

        override fun accept(visitor: ItemVisitor) {
            visitor.visit(this)
        }
    }

    /** Delegating [PropertyItem] overriding [codebase] and [documentation]. */
    private class DocumentedPropertyItem(
        private val delegate: PropertyItem,
        override val codebase: Codebase,
        docs: Map<String, TestItemDocumentation>,
    ) : PropertyItem by delegate {
        override val documentation: ItemDocumentation? =
            docs["${delegate.containingClass.qualifiedName}#${delegate.name}"]

        override fun accept(visitor: ItemVisitor) {
            visitor.visit(this)
        }
    }

    /** Delegating [FieldItem] overriding [codebase] and [documentation]. */
    private class DocumentedFieldItem(
        private val delegate: FieldItem,
        override val codebase: Codebase,
        docs: Map<String, TestItemDocumentation>,
    ) : FieldItem by delegate {
        override val documentation: ItemDocumentation? =
            docs["${delegate.containingClass.qualifiedName}#${delegate.name}"]

        override fun accept(visitor: ItemVisitor) {
            visitor.visit(this)
        }
    }
}
