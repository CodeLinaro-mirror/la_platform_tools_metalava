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

package com.android.tools.metalava.api.signature

import com.android.tools.metalava.api.model.ApiClassKind
import com.android.tools.metalava.api.model.ApiModifier
import com.android.tools.metalava.api.model.ApiTargetLanguage
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.function.Consumer
import java.util.function.Predicate
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import org.junit.Test

/**
 * Tests for K-way sorted merging, enriched delta-only streaming, enclosing type-parameter scope
 * preservation across fast-skipped base classes, fail-fast sort validation, and stream resource
 * safety using ONLY `com.android.tools.metalava.api.*` imports.
 */
class KWaySignatureStreamTest {
    private fun sig(name: String, text: String): SignatureInput =
        SignatureInput.fromText(name, text.trimIndent())

    @Test
    fun `4-way merge combines public, system, system-removed, and module-lib surfaces`() {
        val publicApi =
            sig(
                "public.txt",
                """
                    // Signature format: 2.0
                    package android.telephony {
                      public class MmTelFeature implements android.telephony.BaseIface {
                        ctor public MmTelFeature();
                        method public void shared(java.lang.String arg);
                        field public static final int STATE = 1;
                      }
                      public class PublicOnly {
                      }
                    }
                """
            )
        val systemApi =
            sig(
                "system.txt",
                """
                    // Signature format: 5.0
                    package android.telephony {
                      @android.annotation.SystemApi public class MmTelFeature extends android.telephony.ImsFeature implements android.telephony.SysIface {
                        method @android.annotation.SystemApi public void shared(String? arg);
                        method public void systemMethod();
                        field public static final int STATE = 2;
                      }
                    }
                """
            )
        val systemRemoved =
            sig(
                "system-removed.txt",
                """
                    // Signature format: 2.0
                    package android.telephony {
                      public class MmTelFeature {
                        method public void oldRemovedMethod();
                      }
                    }
                """
            )
        val moduleLib =
            sig(
                "module-lib.txt",
                """
                    // Signature format: 2.0
                    package android.telephony {
                      public class MmTelFeature {
                        method public void moduleMethod();
                      }
                      public class ModuleOnly {
                      }
                    }
                """
            )

        val classes =
            SignatureReader.streamClasses(listOf(publicApi, systemApi, systemRemoved, moduleLib))
                .use { it.toList() }

        assertEquals(
            listOf(
                "android.telephony.MmTelFeature",
                "android.telephony.ModuleOnly",
                "android.telephony.PublicOnly",
            ),
            classes.map { it.qualifiedName },
        )

        val feature = classes[0]
        assertEquals("android.telephony.ImsFeature", feature.superClassType?.toErasedTypeString())
        assertEquals(
            listOf("android.telephony.SysIface"),
            feature.interfaceTypes.map { it.toErasedTypeString() },
        )
        assertNotNull(feature.modifiers.findAnnotation("android.annotation.SystemApi"))

        // v2 `java.lang.String` and v5 `String?` collide and the wider definition replaces
        // narrower.
        assertEquals(
            listOf("shared", "systemMethod", "oldRemovedMethod", "moduleMethod"),
            feature.methods.map { it.name },
        )
        assertNotNull(feature.methods[0].modifiers.findAnnotation("android.annotation.SystemApi"))
        assertEquals(2, feature.findField("STATE")?.constantValue?.asInt())
    }

    @Test
    fun `merge rejects incompatible class kind, modifiers, type parameters, and package annotations`() {
        val classFile =
            sig(
                "a.txt",
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class Foo<T extends CharSequence> {
                      }
                    }
                """
            )

        val interfaceFile =
            sig(
                "b.txt",
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public interface Foo<T extends CharSequence> {
                      }
                    }
                """
            )
        assertFailsWith<SignatureParseException> {
            SignatureReader.streamClasses(listOf(classFile, interfaceFile)).use { it.toList() }
        }

        val finalClassFile =
            sig(
                "c.txt",
                """
                    // Signature format: 2.0
                    package test.pkg {
                      @android.annotation.SystemApi public final class Foo<T extends java.lang.CharSequence> {
                      }
                    }
                """
            )
        assertFailsWith<SignatureParseException> {
            SignatureReader.streamClasses(listOf(classFile, finalClassFile)).use { it.toList() }
        }

        // With shouldAllowClassModifierChanges = true, wider modifiers and annotations replace.
        val allowed =
            SignatureReader.streamClasses(
                    listOf(classFile, finalClassFile),
                    SignatureStreamOptions.builder()
                        .setShouldAllowClassModifierChanges(true)
                        .build(),
                )
                .use { it.toList().single() }
        assertTrue(allowed.modifiers.hasModifier(ApiModifier.FINAL))
        assertNotNull(allowed.modifiers.findAnnotation("android.annotation.SystemApi"))

        val deprecatedClassFile =
            sig(
                "deprecated.txt",
                """
                    // Signature format: 2.0
                    package test.pkg {
                      @Deprecated public class Foo<T extends java.lang.CharSequence> {
                      }
                    }
                """
            )
        val noneOptions =
            SignatureStreamOptions.builder().setAnnotationMode(AnnotationMode.NONE).build()
        val allowChangeNoneOptions =
            noneOptions.toBuilder().setShouldAllowClassModifierChanges(true).build()
        assertFailsWith<SignatureParseException> {
            SignatureReader.streamClasses(listOf(classFile, deprecatedClassFile), noneOptions).use {
                it.toList()
            }
        }
        assertFailsWith<SignatureParseException> {
            SignatureReader.streamClasses(listOf(deprecatedClassFile, classFile), noneOptions).use {
                it.toList()
            }
        }
        val newlyDeprecated =
            SignatureReader.streamClasses(
                    listOf(classFile, deprecatedClassFile),
                    allowChangeNoneOptions,
                )
                .use { it.toList().single() }
        assertTrue(newlyDeprecated.modifiers.hasModifier(ApiModifier.DEPRECATED))
        val clearedDeprecated =
            SignatureReader.streamClasses(
                    listOf(deprecatedClassFile, classFile),
                    allowChangeNoneOptions,
                )
                .use { it.toList().single() }
        assertFalse(clearedDeprecated.modifiers.hasModifier(ApiModifier.DEPRECATED))

        val wrongTypeParamFile =
            sig(
                "d.txt",
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class Foo<U extends CharSequence> {
                      }
                    }
                """
            )
        val tpEx =
            assertFailsWith<SignatureParseException> {
                SignatureReader.streamClasses(listOf(classFile, wrongTypeParamFile)).use {
                    it.toList()
                }
            }
        assertTrue(tpEx.message.orEmpty().contains("Inconsistent type parameter list"))

        val pkgA =
            sig(
                "pkg-a.txt",
                """
                    // Signature format: 2.0
                    package @android.annotation.SystemApi test.pkg {
                      public class A {}
                    }
                """
            )
        val pkgB =
            sig(
                "pkg-b.txt",
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class B {}
                    }
                """
            )
        val pkgEx =
            assertFailsWith<SignatureParseException> {
                SignatureReader.streamClasses(listOf(pkgA, pkgB)).use { it.toList() }
            }
        assertTrue(pkgEx.message.orEmpty().contains("Contradicting declaration of package"))
    }

    @Test
    fun `streamEnrichedDelta preserves enclosing type scope across fast-skipped base outer class`() {
        val base =
            sig(
                "public.txt",
                """
                    // Signature format: 2.0
                    package test.generic {
                      public class Outer<T extends CharSequence> {
                        ctor public Outer();
                        method public T publicOnly();
                      }
                    }
                """
            )
        val delta =
            sig(
                "system.txt",
                """
                    // Signature format: 2.0
                    package test.generic {
                      public class Outer.Inner {
                        ctor public Outer.Inner();
                        method public T getItem();
                      }
                    }
                """
            )

        val classes =
            SignatureReader.streamEnrichedDelta(
                    listOf(base),
                    listOf(delta),
                    SignatureStreamOptions.DEFAULT,
                )
                .use { it.toList() }

        assertEquals(listOf("test.generic.Outer.Inner"), classes.map { it.qualifiedName })
        val returnType = classes.single().methods.single().returnType
        assertEquals("T", returnType.toTypeString())
        assertEquals("java.lang.CharSequence", returnType.toErasedTypeString())
        assertEquals("Ljava/lang/CharSequence;", returnType.jvmDescriptor)
    }

    @Test
    fun `streamEnrichedDelta invokes baseClassObserver only for matching untouched base classes`() {
        val base1 =
            sig(
                "base1.txt",
                """
                    // Signature format: 2.0
                    package test.obs {
                      public interface BeforeDelta {
                        method public void a();
                      }
                      public class ModifiedClass {
                        method public void fromBase();
                      }
                      public class SkippedClass {
                        method public void ignored();
                      }
                      public interface TrailingInterface {
                        method public void z1();
                      }
                    }
                """
            )
        val base2 =
            sig(
                "base2.txt",
                """
                    // Signature format: 2.0
                    package test.obs {
                      public interface TrailingInterface {
                        method public void z2();
                      }
                    }
                """
            )
        val delta =
            sig(
                "delta.txt",
                """
                    // Signature format: 2.0
                    package test.obs {
                      public class ModifiedClass {
                        method public void fromDelta();
                      }
                    }
                """
            )

        val predicateCalls = AtomicInteger(0)
        val headerLines = mutableMapOf<String, Int>()
        val observed = mutableMapOf<String, List<String>>()

        val emitted =
            SignatureReader.streamEnrichedDelta(
                    listOf(base1, base2),
                    listOf(delta),
                    Predicate { header ->
                        predicateCalls.incrementAndGet()
                        headerLines[header.qualifiedName] = header.fileLocation.line
                        header.kind == ApiClassKind.INTERFACE
                    },
                    Consumer { cls -> observed[cls.qualifiedName] = cls.methods.map { it.name } },
                    SignatureStreamOptions.DEFAULT,
                )
                .use { it.toList() }

        assertEquals(listOf("test.obs.ModifiedClass"), emitted.map { it.qualifiedName })
        assertEquals(listOf("fromBase", "fromDelta"), emitted.single().methods.map { it.name })

        // Predicate invoked once per untouched base key: BeforeDelta, SkippedClass,
        // TrailingInterface.
        assertEquals(3, predicateCalls.get())
        assertEquals(
            mapOf(
                "test.obs.BeforeDelta" to 3,
                "test.obs.SkippedClass" to 9,
                "test.obs.TrailingInterface" to 12,
            ),
            headerLines,
        )
        assertEquals(
            mapOf(
                "test.obs.BeforeDelta" to listOf("a"),
                "test.obs.TrailingInterface" to listOf("z1", "z2"),
            ),
            observed,
        )
    }

    @Test
    fun `streamEnrichedDelta stops early at delta EOF when no observer is provided`() {
        val baseBytes =
            """
                // Signature format: 2.0
                package test.a {
                  public class First {
                    method public void baseMethod();
                  }
                }
                package test.z {
                  public class VeryLate {
                    not_a_valid_member_keyword Broken;
                  }
                }
            """
                .trimIndent()
                .toByteArray(Charsets.UTF_8)
        val baseStream = TrackingInputStream(baseBytes)
        val deltaStream =
            TrackingInputStream(
                """
                    // Signature format: 2.0
                    package test.a {
                      public class First {
                        method public void deltaMethod();
                      }
                    }
                """
                    .trimIndent()
                    .toByteArray(Charsets.UTF_8)
            )
        val emptyDeltaStream = TrackingInputStream("  \n".toByteArray(Charsets.UTF_8))

        val emitted =
            SignatureReader.streamEnrichedDelta(
                    listOf(SignatureInput.fromStream("base.txt", baseStream)),
                    listOf(
                        SignatureInput.fromStream("delta.txt", deltaStream),
                        SignatureInput.fromStream("empty-delta.txt", emptyDeltaStream),
                    ),
                    SignatureStreamOptions.DEFAULT,
                )
                .use { it.toList() }

        // Stops before parsing `test.z.VeryLate`'s body once all delta inputs hit EOF, and leaves
        // caller-owned InputStreams open per SignatureInput.fromStream's contract.
        assertEquals(listOf("test.a.First"), emitted.map { it.qualifiedName })
        assertFalse(baseStream.closed.get())
        assertFalse(deltaStream.closed.get())
        assertFalse(emptyDeltaStream.closed.get())
    }

    @Test
    fun `streamEnrichedDelta skips delta class excluded by requiredTargetLanguage`() {
        val base =
            sig(
                "base.txt",
                """
                    // Signature format: 5.0
                    package test.lang {
                      public class Shared {
                        method public void javaMethod();
                      }
                    }
                """
            )
        val delta =
            sig(
                "delta.txt",
                """
                    // Signature format: 5.0
                    package test.lang {
                      @InaccessibleFromJava public class Shared {
                        method @InaccessibleFromJava public void kotlinOnly();
                      }
                    }
                """
            )

        val observed = mutableListOf<String>()
        val emitted =
            SignatureReader.streamEnrichedDelta(
                    listOf(base),
                    listOf(delta),
                    Predicate { true },
                    Consumer { observed.add(it.qualifiedName) },
                    SignatureStreamOptions.builder()
                        .setRequiredTargetLanguage(ApiTargetLanguage.JAVA)
                        .build(),
                )
                .use { it.toList() }

        assertTrue(emitted.isEmpty())
        assertEquals(listOf("test.lang.Shared"), observed)
    }

    @Test
    fun `streams read lazily and leave caller-owned streams open`() {
        val sampleBytes =
            """
                // Signature format: 2.0
                package test.res {
                  public class A {}
                  public class B {}
                }
            """
                .trimIndent()
                .toByteArray(Charsets.UTF_8)

        // 1. Closing an unconsumed stream performs zero I/O.
        val unused = TrackingInputStream(sampleBytes)
        SignatureReader.streamClasses(listOf(SignatureInput.fromStream("unused.txt", unused)))
            .close()
        assertEquals(0, unused.bytesRead.get())
        assertFalse(unused.closed.get())

        // 2. Early termination via findFirst() returns the first class and leaves the caller-owned
        // stream open.
        val early = TrackingInputStream(sampleBytes)
        val first =
            SignatureReader.streamClasses(listOf(SignatureInput.fromStream("early.txt", early)))
                .use { it.findFirst().orElseThrow() }
        assertEquals("test.res.A", first.qualifiedName)
        assertFalse(early.closed.get())

        // 3. Failure while reading the second input wraps IOException in SignatureParseException
        // and leaves the first caller-owned stream open.
        val firstOpened = TrackingInputStream(sampleBytes)
        val failingSecond =
            object : InputStream() {
                override fun read(): Int = throw IOException("open failure")
            }
        assertFailsWith<SignatureParseException> {
            SignatureReader.streamClasses(
                    listOf(
                        SignatureInput.fromStream("first.txt", firstOpened),
                        SignatureInput.fromStream("second.txt", failingSecond),
                    )
                )
                .use { it.toList() }
        }
        assertFalse(firstOpened.closed.get())
    }

    @Test
    fun `fail-fast sort validation rejects duplicate keys and unsorted typealiases`() {
        val duplicateClass =
            sig(
                "dup.txt",
                """
                    // Signature format: 2.0
                    package test.sort {
                      public class Same {}
                      public class Same {}
                    }
                """
            )
        val dupEx =
            assertFailsWith<SignatureParseException> {
                SignatureReader.streamClasses(listOf(duplicateClass)).use { it.toList() }
            }
        assertTrue(dupEx.message.orEmpty().contains("not sorted"))

        val unsortedTypeAlias =
            sig(
                "ta.txt",
                """
                    // Signature format: 5.0
                    package test.sort {
                      public typealias Alias = String;
                      public class AfterAlias {}
                    }
                """
            )
        val taEx =
            assertFailsWith<SignatureParseException> {
                SignatureReader.streamClasses(listOf(unsortedTypeAlias)).use { it.toList() }
            }
        assertTrue(taEx.message.orEmpty().contains("not sorted"))

        // Sorted typealias after classes is skipped cleanly without error.
        val sortedTypeAlias =
            sig(
                "ta-ok.txt",
                """
                    // Signature format: 5.0
                    package test.sort {
                      public class BeforeAlias {}
                      public typealias Alias = String;
                    }
                """
            )
        val okClasses = SignatureReader.streamClasses(listOf(sortedTypeAlias)).use { it.toList() }
        assertEquals(listOf("test.sort.BeforeAlias"), okClasses.map { it.qualifiedName })
    }

    @Test
    fun `large classes and typealias blocks report SignatureParseException with detached line numbers`() {
        val paddingMethods =
            (1..600).joinToString("\n") {
                "    method public void paddingMethod$it(String first, int second);"
            }
        val baseBig =
            SignatureInput.fromText(
                "base-big.txt",
                "// Signature format: 2.0\npackage test.big {\n  public class Huge {\n$paddingMethods\n  }\n}\n",
            )
        val deltaBig =
            SignatureInput.fromText(
                "delta-big.txt",
                "// Signature format: 2.0\npackage test.big {\n  public final class Huge {\n$paddingMethods\n  }\n}\n",
            )
        val mergeEx =
            assertFailsWith<SignatureParseException> {
                SignatureReader.streamClasses(listOf(baseBig, deltaBig)).use { it.toList() }
            }
        assertTrue(
            mergeEx.message.orEmpty().contains("delta-big.txt:3:"),
            "Expected line 3 diagnostic, got: ${mergeEx.message}",
        )

        val paddingAliases =
            (1..450).joinToString("\n") {
                "  public typealias Alias${it.toString().padStart(3, '0')} = java.lang.String;"
            }
        val pkgBase =
            SignatureInput.fromText(
                "pkg-base.txt",
                "// Signature format: 5.0\npackage @android.annotation.SystemApi test.ta {\n  public typealias Only = String;\n}\n",
            )
        val pkgDelta =
            SignatureInput.fromText(
                "pkg-delta.txt",
                "// Signature format: 5.0\npackage test.ta {\n$paddingAliases\n}\n",
            )
        val pkgEx =
            assertFailsWith<SignatureParseException> {
                SignatureReader.streamClasses(listOf(pkgBase, pkgDelta)).use { it.toList() }
            }
        assertTrue(
            pkgEx.message.orEmpty().contains("pkg-delta.txt:2:"),
            "Expected line 2 package diagnostic, got: ${pkgEx.message}",
        )
    }

    @Test
    fun `contradicting package annotations are caught for empty and typealias-only packages`() {
        val emptyAnnotated =
            sig(
                "empty-anno.txt",
                """
                    // Signature format: 5.0
                    package @android.annotation.SystemApi test.pkg {
                    }
                    package test.zzz {
                      public class Last {}
                    }
                """
            )
        val populatedPlain =
            sig(
                "plain.txt",
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Item {}
                    }
                """
            )
        assertFailsWith<SignatureParseException> {
            SignatureReader.streamClasses(listOf(emptyAnnotated, populatedPlain)).use {
                it.toList()
            }
        }

        val typeAliasOnlyAnnotated =
            sig(
                "ta-only.txt",
                """
                    // Signature format: 5.0
                    package @android.annotation.SystemApi test.pkg {
                      public typealias Only = String;
                    }
                """
            )
        assertFailsWith<SignatureParseException> {
            SignatureReader.streamClasses(listOf(typeAliasOnlyAnnotated, populatedPlain)).use {
                it.toList()
            }
        }
    }

    @Test
    fun `malformed lazy annotation attribute values on merged classes throw SignatureParseException`() {
        for (badAttr in listOf("@pkg.A({1 2})", "@pkg.A(1 2)")) {
            val first =
                sig(
                    "first.txt",
                    """
                        // Signature format: 2.0
                        package test.bad {
                          $badAttr public class Broken {}
                        }
                    """
                )
            val second =
                sig(
                    "second.txt",
                    """
                        // Signature format: 2.0
                        package test.bad {
                          @pkg.B public class Broken {}
                        }
                    """
                )
            assertFailsWith<SignatureParseException> {
                SignatureReader.streamClasses(listOf(first, second)).use { it.toList() }
            }
        }
    }

    @Test
    fun `merging preserves KotlinOnly overloads differing only in nullability`() {
        val base =
            sig(
                "base.txt",
                """
                    // Signature format: 5.0
                    package test.kt {
                      public class Overloads {
                        ctor @KotlinOnly public Overloads(String);
                        ctor @KotlinOnly public Overloads(String?);
                        method @KotlinOnly public void bar(String);
                        method @KotlinOnly public void bar(String?);
                      }
                    }
                """
            )
        val delta =
            sig(
                "delta.txt",
                """
                    // Signature format: 5.0
                    package test.kt {
                      public class Overloads {
                        ctor public Overloads(int);
                        method public void other();
                      }
                    }
                """
            )

        val merged = SignatureReader.streamClasses(listOf(base, delta)).use { it.toList() }.single()
        assertEquals(3, merged.constructors.size)
        assertEquals(listOf("bar", "bar", "other"), merged.methods.map { it.name })
    }

    @Test
    fun `shouldAllowClassModifierChanges updates static selfTypeString for nested classes and replaces existing annotations`() {
        val allowChanges =
            SignatureStreamOptions.builder().setShouldAllowClassModifierChanges(true).build()

        // non-static -> static on Outer.Inner inside generic Outer<T>, plus child Outer.Inner.Deep.
        val baseNonStatic =
            sig(
                "base-ns.txt",
                """
                    // Signature format: 2.0
                    package test.nest {
                      public class Outer<T> {}
                      @pkg.OldAnno public class Outer.Inner {
                        ctor public Outer.Inner();
                      }
                      public class Outer.Inner.Deep {
                        ctor public Outer.Inner.Deep();
                      }
                    }
                """
            )
        val deltaStatic =
            sig(
                "delta-s.txt",
                """
                    // Signature format: 2.0
                    package test.nest {
                      @pkg.NewAnno public static class Outer.Inner {
                        method public void added();
                      }
                    }
                """
            )
        val toStatic =
            SignatureReader.streamClasses(listOf(baseNonStatic, deltaStatic), allowChanges).use {
                it.toList()
            }
        val innerStatic = toStatic.single { it.fullName == "Outer.Inner" }
        assertTrue(innerStatic.modifiers.hasModifier(ApiModifier.STATIC))
        assertEquals(
            listOf("pkg.NewAnno"),
            innerStatic.modifiers.annotations.map { it.qualifiedName },
        )
        assertEquals(
            "test.nest.Outer.Inner",
            innerStatic.constructors.single().returnType.toTypeString(),
        )
        val deepUnderStatic = toStatic.single { it.fullName == "Outer.Inner.Deep" }
        assertEquals(
            "test.nest.Outer.Inner.Deep",
            deepUnderStatic.constructors.single().returnType.toTypeString(),
        )

        // static -> non-static on Outer.Inner<U> inside generic Outer<T>, plus child Deep.
        val baseStatic =
            sig(
                "base-s.txt",
                """
                    // Signature format: 2.0
                    package test.nest {
                      public class Outer<T> {}
                      public static class Outer.Inner<U> {
                        ctor public Outer.Inner();
                      }
                      public class Outer.Inner.Deep {
                        ctor public Outer.Inner.Deep();
                      }
                    }
                """
            )
        val deltaNonStatic =
            sig(
                "delta-ns.txt",
                """
                    // Signature format: 2.0
                    package test.nest {
                      public class Outer.Inner<U> {
                        method public void added();
                      }
                    }
                """
            )
        val toNonStatic =
            SignatureReader.streamClasses(listOf(baseStatic, deltaNonStatic), allowChanges).use {
                it.toList()
            }
        val innerNonStatic = toNonStatic.single { it.fullName == "Outer.Inner" }
        assertFalse(innerNonStatic.modifiers.hasModifier(ApiModifier.STATIC))
        assertEquals(
            "test.nest.Outer<T>.Inner<U>",
            innerNonStatic.constructors.single().returnType.toTypeString(),
        )
        val deepUnderNonStatic = toNonStatic.single { it.fullName == "Outer.Inner.Deep" }
        assertEquals(
            "test.nest.Outer<T>.Inner<U>.Deep",
            deepUnderNonStatic.constructors.single().returnType.toTypeString(),
        )

        // Untouched base fast-skip path in streamEnrichedDelta: static toggled across two base
        // inputs with shouldAllowClassModifierChanges = true.
        val fastSkipBase1 =
            sig(
                "fs-base1.txt",
                """
                    // Signature format: 5.0
                    package test.nest {
                      public class Outer<T> {}
                      public class Outer.Inner {}
                    }
                """
            )
        val fastSkipBase2 =
            sig(
                "fs-base2.txt",
                """
                    // Signature format: 5.0
                    package test.nest {
                      public static class Outer.Inner {}
                    }
                """
            )
        val fastSkipDelta =
            sig(
                "fs-delta.txt",
                """
                    // Signature format: 5.0
                    package test.nest {
                      public class Outer.Inner.Deep {
                        ctor public Outer.Inner.Deep();
                      }
                    }
                """
            )
        val fastSkipStatic =
            SignatureReader.streamEnrichedDelta(
                    listOf(fastSkipBase1, fastSkipBase2),
                    listOf(fastSkipDelta),
                    allowChanges,
                )
                .use { it.toList() }
        assertEquals(
            "test.nest.Outer.Inner.Deep",
            fastSkipStatic.single().constructors.single().returnType.toTypeString(),
        )

        // Untouched base fast-skip path when requiredTargetLanguage excludes a narrower base
        // cursor whose static modifier differs from the single remaining target-matching cursor.
        val filteredBase1 =
            sig(
                "flt-base1.txt",
                """
                    // Signature format: 5.0
                    package test.nest {
                      public class Outer<T> {}
                      @InaccessibleFromJava public static class Outer.Inner {}
                    }
                """
            )
        val filteredBase2 =
            sig(
                "flt-base2.txt",
                """
                    // Signature format: 5.0
                    package test.nest {
                      public class Outer.Inner {}
                    }
                """
            )
        val javaOnly =
            SignatureStreamOptions.builder()
                .setRequiredTargetLanguage(ApiTargetLanguage.JAVA)
                .build()
        val fastSkipFiltered =
            SignatureReader.streamEnrichedDelta(
                    listOf(filteredBase1, filteredBase2),
                    listOf(fastSkipDelta),
                    javaOnly,
                )
                .use { it.toList() }
        assertEquals(
            "test.nest.Outer<T>.Inner.Deep",
            fastSkipFiltered.single().constructors.single().returnType.toTypeString(),
        )
    }

    @Test
    fun `streamEnrichedDelta validates contradicting delta package before notifying observer and handles empty deltas and throwing callbacks`() {
        val base =
            sig(
                "base.txt",
                """
                    // Signature format: 5.0
                    package test.lang {
                      public class Shared {}
                    }
                """
            )
        val contradictingDelta =
            sig(
                "delta.txt",
                """
                    // Signature format: 5.0
                    package @android.annotation.SystemApi test.lang {
                      @InaccessibleFromJava public class Shared {}
                    }
                """
            )
        val observerCalls = AtomicInteger(0)
        assertFailsWith<SignatureParseException> {
            SignatureReader.streamEnrichedDelta(
                    listOf(base),
                    listOf(contradictingDelta),
                    Predicate { true },
                    Consumer { observerCalls.incrementAndGet() },
                    SignatureStreamOptions.builder()
                        .setRequiredTargetLanguage(ApiTargetLanguage.JAVA)
                        .build(),
                )
                .use { it.toList() }
        }
        assertEquals(0, observerCalls.get())

        val baseBytes =
            """
                // Signature format: 2.0
                package test.empty {
                  public class OnlyBase {}
                }
            """
                .trimIndent()
                .toByteArray(Charsets.UTF_8)

        // Empty delta without observer reads zero bytes from baseInputs.
        val unreadBase = TrackingInputStream(baseBytes)
        val noneEmitted =
            SignatureReader.streamEnrichedDelta(
                    listOf(SignatureInput.fromStream("base.txt", unreadBase)),
                    emptyList(),
                    SignatureStreamOptions.DEFAULT,
                )
                .use { it.toList() }
        assertTrue(noneEmitted.isEmpty())
        assertEquals(0, unreadBase.bytesRead.get())
        assertFalse(unreadBase.closed.get())

        // Empty delta with observer still observes all base classes.
        val observedNames = mutableListOf<String>()
        val observedBase = TrackingInputStream(baseBytes)
        val emptyWithObserver =
            SignatureReader.streamEnrichedDelta(
                    listOf(SignatureInput.fromStream("base.txt", observedBase)),
                    emptyList(),
                    Predicate { true },
                    Consumer { observedNames.add(it.qualifiedName) },
                    SignatureStreamOptions.DEFAULT,
                )
                .use { it.toList() }
        assertTrue(emptyWithObserver.isEmpty())
        assertEquals(listOf("test.empty.OnlyBase"), observedNames)
        assertFalse(observedBase.closed.get())

        // Throwing predicate and throwing observer propagate and leave caller-owned streams open.
        val predBase = TrackingInputStream(baseBytes)
        assertFailsWith<IllegalStateException> {
            SignatureReader.streamEnrichedDelta(
                    listOf(SignatureInput.fromStream("base.txt", predBase)),
                    emptyList(),
                    Predicate { throw IllegalStateException("predicate boom") },
                    Consumer {},
                    SignatureStreamOptions.DEFAULT,
                )
                .use { it.toList() }
        }
        assertFalse(predBase.closed.get())

        val obsBase = TrackingInputStream(baseBytes)
        assertFailsWith<IllegalStateException> {
            SignatureReader.streamEnrichedDelta(
                    listOf(SignatureInput.fromStream("base.txt", obsBase)),
                    emptyList(),
                    Predicate { true },
                    Consumer { throw IllegalStateException("observer boom") },
                    SignatureStreamOptions.DEFAULT,
                )
                .use { it.toList() }
        }
        assertFalse(obsBase.closed.get())
    }

    @Test
    fun `merged members rebind owners`() {
        // Constructor replacement across surfaces and owner/parent rebinding on merged members.
        val base =
            sig(
                "base.txt",
                """
                    // Signature format: 2.0
                    package test.rebind {
                      public class Box {
                        ctor public Box(String);
                        method public void m(int);
                        field public static final int F = 1;
                      }
                    }
                """
            )
        val delta =
            sig(
                "delta.txt",
                """
                    // Signature format: 2.0
                    package test.rebind {
                      public class Box {
                        ctor @Deprecated public Box(String);
                        ctor public Box();
                      }
                    }
                """
            )
        val merged = SignatureReader.streamClasses(listOf(base, delta)).use { it.toList() }.single()
        assertEquals(2, merged.constructors.size)
        assertTrue(merged.constructors[0].modifiers.hasModifier(ApiModifier.DEPRECATED))
        for (ctor in merged.constructors) {
            assertSame(merged, ctor.containingClass)
            assertSame(merged, ctor.parent)
            for (param in ctor.parameters) {
                assertSame(ctor, param.parent)
                assertSame(merged, param.containingClass)
            }
        }
        val method = merged.methods.single()
        assertSame(merged, method.containingClass)
        assertSame(merged, method.parent)
        assertSame(method, method.parameters.single().parent)
        assertSame(merged, method.parameters.single().containingClass)
        val field = merged.fields.single()
        assertSame(merged, field.containingClass)
        assertSame(merged, field.parent)
    }

    @Test
    fun `stream closes cleanly after post-prime error and drops outer type args when inner becomes static`() {
        val failing =
            sig(
                "failing.txt",
                """
                    // Signature format: 2.0
                    package test.err {
                      public class A {
                      }
                      public class B {
                        not_a_member void broken();
                      }
                      public class C {
                      }
                    }
                """
            )
        SignatureReader.streamClasses(listOf(failing)).use { stream ->
            val iter = stream.iterator()
            assertTrue(iter.hasNext())
            assertEquals("test.err.A", iter.next().qualifiedName)
            assertFailsWith<SignatureParseException> { iter.hasNext() }
            assertFalse(iter.hasNext())
        }

        val narrower =
            sig(
                "narrow.txt",
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class Outer<T> {
                      }
                      public class Outer.Inner<U> {
                        ctor public Outer.Inner();
                      }
                    }
                """
            )
        val wider =
            sig(
                "wide.txt",
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class Outer<T> {
                      }
                      public static class Outer.Inner<U> {
                        ctor public Outer.Inner();
                      }
                    }
                """
            )
        val options =
            SignatureStreamOptions.builder().setShouldAllowClassModifierChanges(true).build()
        val classes =
            SignatureReader.streamClasses(listOf(narrower, wider), options).use { it.toList() }
        val inner = classes.single { it.fullName == "Outer.Inner" }
        assertTrue(inner.modifiers.hasModifier(ApiModifier.STATIC))
        assertEquals(
            "test.pkg.Outer.Inner<U>",
            inner.constructors.single().returnType.toTypeString()
        )
    }

    /** [InputStream] wrapper tracking bytes read and close state. */
    private class TrackingInputStream(
        bytes: ByteArray,
    ) : InputStream() {
        /** Underlying in-memory stream backing reads. */
        private val delegate = ByteArrayInputStream(bytes)

        /** Total number of bytes read from [delegate]. */
        val bytesRead = AtomicInteger(0)

        /** Whether [close] has been invoked. */
        val closed = AtomicBoolean(false)

        override fun read(): Int {
            val result = delegate.read()
            if (result >= 0) {
                bytesRead.incrementAndGet()
            }
            return result
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val result = delegate.read(b, off, len)
            if (result > 0) {
                bytesRead.addAndGet(result)
            }
            return result
        }

        override fun close() {
            closed.set(true)
            delegate.close()
        }
    }
}
