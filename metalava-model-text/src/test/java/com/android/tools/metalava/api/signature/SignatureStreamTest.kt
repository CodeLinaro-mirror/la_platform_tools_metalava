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

import com.android.tools.metalava.api.model.ApiArrayType
import com.android.tools.metalava.api.model.ApiCallable
import com.android.tools.metalava.api.model.ApiClass
import com.android.tools.metalava.api.model.ApiClassType
import com.android.tools.metalava.api.model.ApiFieldReferenceValue
import com.android.tools.metalava.api.model.ApiModifier
import com.android.tools.metalava.api.model.ApiTargetLanguage
import com.android.tools.metalava.api.model.ApiType
import com.android.tools.metalava.api.model.ApiTypeParameter
import com.android.tools.metalava.api.model.ApiWildcardType
import com.android.tools.metalava.api.model.isDeprecated
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.function.Predicate
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * End-to-end tests for [SignatureReader.streamClasses] using ONLY
 * `com.android.tools.metalava.api.*` imports, including differential parity checks against eager
 * [SignatureReader.parse].
 */
class SignatureStreamTest {

    @get:Rule val tempFolder = TemporaryFolder()

    @Test
    fun `streamClasses matches eager parse across v2, v4, v5, and v6 signature files`() {
        val v2 =
            """
                // Signature format: 2.0
                package android.test {
                  public interface Callback {
                    method public void onDone(String result);
                    method public default void onProgress(int percent);
                    method public static android.test.Callback noop();
                  }
                  public @interface FeatureAnnotation {
                    method public abstract Class<?> enumClass() default Object.class;
                    method public abstract int minVersion() default 34;
                    method public abstract String value();
                  }
                  @Deprecated public abstract class Manager<T extends CharSequence> extends java.lang.Exception implements android.test.Callback {
                    ctor protected Manager(String... tags) throws java.io.IOException;
                    method @android.annotation.FlaggedApi("android.test.flag") public abstract <U> java.util.List<? extends U> query(java.util.Map<String, ? super T> map, U key);
                    method public synchronized native void nativeOp(int[] values);
                    field public static final String FEATURE = "android.software.sample";
                    field public static final int COUNT = 42;
                    field public static final long BIG = 9876543210L;
                    field public static final boolean ENABLED = true;
                    field public static final char LETTER = 'Z';
                    field public static final double RATIO = 1.5;
                    field public static final float SCALE = 2.5f;
                    field public transient volatile Object state;
                  }
                  public static final class Manager.Builder {
                    ctor public Manager.Builder();
                    method public android.test.Manager<String> build();
                  }
                  public class Manager.Inner {
                    ctor public Manager.Inner();
                    method public T getValue();
                  }
                  public enum Mode {
                    enum_constant public static final android.test.Mode FAST;
                    enum_constant public static final android.test.Mode SAFE;
                  }
                }
            """
                .trimIndent()

        val v4 =
            """
                // Signature format: 4.0
                package android.v4 {
                  public class Sample {
                    ctor public Sample(String? name);
                    method public java.util.List<String!> items(int... ids);
                    method public String label();
                  }
                }
            """
                .trimIndent()

        val v5 =
            """
                // Signature format: 5.0
                package android.v5 {
                  public final class KtSample {
                    ctor public KtSample(String name, optional int count);
                    method public operator String get(int index);
                    method public suspend String load(String? token);
                    method public void log(String... tags);
                  }
                }
            """
                .trimIndent()

        val v6 =
            """
                // Signature format: 5.0
                // - kotlin-name-type-order=yes
                package android.kt {
                  public final class OrderSample {
                    ctor public OrderSample(name: String, tags: String...);
                    method public format(input: java.util.Map<String, ? extends Number>?): String;
                    field public static final TAG: String = "OrderSample";
                  }
                }
            """
                .trimIndent()

        for ((name, text) in
            listOf("v2.txt" to v2, "v4.txt" to v4, "v5.txt" to v5, "v6.txt" to v6)) {
            assertParityWithEagerParse(name, text)
        }

        // Verify ground-truth modifiers (including synchronized and native, which SignatureWriter
        // strips on regular methods) that could otherwise fail identically on both eager and
        // streaming paths when sharing SingleSignatureFileParser.
        val v2Manager =
            SignatureReader.streamClasses(listOf(SignatureInput.fromText("v2.txt", v2)))
                .use { it.toList() }
                .single { it.qualifiedName == "android.test.Manager" }
        val nativeOp = v2Manager.methods.single { it.name == "nativeOp" }
        assertTrue(nativeOp.modifiers.hasModifier(ApiModifier.SYNCHRONIZED))
        assertTrue(nativeOp.modifiers.hasModifier(ApiModifier.NATIVE))
        val stateField = assertNotNull(v2Manager.findField("state"))
        assertTrue(stateField.modifiers.hasModifier(ApiModifier.TRANSIENT))
        assertTrue(stateField.modifiers.hasModifier(ApiModifier.VOLATILE))
    }

    @Test
    fun `streamClasses exposes codebase-free null contracts and lazy type hierarchy`() {
        val text =
            """
                // Signature format: 2.0
                package android.contracts {
                  public enum Mode {
                    enum_constant public static final android.contracts.Mode FAST;
                  }
                  public class Outer {
                    field @android.contracts.Ref(android.contracts.Mode.FAST) public static final String NAME = "ok";
                    field @android.contracts.WithDefault(value="explicit") public static final int NUM = 7;
                    method public java.util.Map<String, ? super Number> transform(String... args);
                  }
                  public static class Outer.Nested {
                    ctor public Outer.Nested();
                  }
                }
            """
                .trimIndent()

        val classes =
            SignatureReader.streamClasses(listOf(SignatureInput.fromText("contracts.txt", text)))
                .use { it.toList() }

        assertEquals(
            listOf(
                "android.contracts.Mode",
                "android.contracts.Outer",
                "android.contracts.Outer.Nested",
            ),
            classes.map { it.qualifiedName },
        )

        val outer = classes[1]
        val nested = classes[2]
        assertSame(outer.containingPackage, nested.containingPackage)
        assertTrue(outer.containingPackage.allClasses.isEmpty())
        assertNull(outer.superClass)
        assertNull(nested.containingClass)
        assertEquals("android/contracts/Outer\$Nested", nested.jvmInternalName)
        assertEquals(
            "Landroid/contracts/Outer\$Nested;",
            nested.constructors.single().returnType.jvmDescriptor
        )

        val nameField = assertNotNull(outer.findField("NAME"))
        assertEquals("ok", nameField.constantValue?.asString())
        val refAnno = assertNotNull(nameField.modifiers.findAnnotation("android.contracts.Ref"))
        val refValue = assertIs<ApiFieldReferenceValue>(refAnno.attributeValue("value"))
        assertEquals("android.contracts.Mode", refValue.qualifiedClassName)
        assertEquals("FAST", refValue.fieldName)
        assertNull(refValue.resolve())

        val numField = assertNotNull(outer.findField("NUM"))
        val defaultAnno =
            assertNotNull(numField.modifiers.findAnnotation("android.contracts.WithDefault"))
        assertEquals("explicit", defaultAnno.attributeValue("value")?.asString())
        assertNull(defaultAnno.attributeValue("unspecifiedDefault"))

        val method = outer.methods.single()
        val returnMap = assertIs<ApiClassType>(method.returnType)
        assertEquals(
            "java.util.Map<java.lang.String,? super java.lang.Number>",
            returnMap.toTypeString()
        )
        assertEquals(
            "java.util.Map<java.lang.String, ? super java.lang.Number>",
            returnMap.toTypeString(true),
        )
        assertEquals("Ljava/util/Map;", returnMap.jvmDescriptor)
        assertEquals(2, returnMap.arguments.size)
        val wildcard = assertIs<ApiWildcardType>(returnMap.arguments[1])
        assertEquals("java.lang.Object", wildcard.extendsBound?.toTypeString())
        assertEquals("java.lang.Number", wildcard.superBound?.toTypeString())

        val paramType = assertIs<ApiArrayType>(method.parameters.single().type)
        assertTrue(paramType.isVarargs)
        assertEquals("java.lang.String", paramType.componentType.toErasedTypeString())
        assertEquals("[Ljava/lang/String;", paramType.jvmDescriptor)
    }

    @Test
    fun `streamClasses honors AnnotationMode ALL, NONE, and filtered while preserving DEPRECATED`() {
        val text =
            """
                // Signature format: 2.0
                package android.annos {
                  @Deprecated @android.annotation.FlaggedApi("flag.a") @android.annotation.SystemApi public class Foo {
                    method @Deprecated @android.annotation.FlaggedApi("flag.b") public void bar();
                  }
                }
            """
                .trimIndent()
        val input = SignatureInput.fromText("annos.txt", text)

        val all =
            SignatureReader.streamClasses(
                    listOf(input),
                    SignatureStreamOptions.builder().setAnnotationMode(AnnotationMode.ALL).build(),
                )
                .use { it.toList().single() }
        assertTrue(all.modifiers.isDeprecated)
        assertTrue(all.modifiers.hasModifier(ApiModifier.DEPRECATED))
        assertEquals(
            setOf(
                "java.lang.Deprecated",
                "android.annotation.FlaggedApi",
                "android.annotation.SystemApi",
            ),
            all.modifiers.annotations.map { it.qualifiedName }.toSet(),
        )

        val none =
            SignatureReader.streamClasses(
                    listOf(input),
                    SignatureStreamOptions.builder().setAnnotationMode(AnnotationMode.NONE).build(),
                )
                .use { it.toList().single() }
        assertTrue(none.modifiers.isDeprecated)
        assertTrue(none.modifiers.annotations.isEmpty())
        assertTrue(none.methods.single().modifiers.isDeprecated)
        assertTrue(none.methods.single().modifiers.annotations.isEmpty())

        val filtered =
            SignatureReader.streamClasses(
                    listOf(input),
                    SignatureStreamOptions.builder()
                        .setAnnotationMode(
                            AnnotationMode.filtered(
                                Predicate { it == "android.annotation.FlaggedApi" }
                            )
                        )
                        .build(),
                )
                .use { it.toList().single() }
        assertTrue(filtered.modifiers.isDeprecated)
        assertEquals(
            listOf("android.annotation.FlaggedApi"),
            filtered.modifiers.annotations.map { it.qualifiedName },
        )
        assertEquals(
            "flag.a",
            filtered.modifiers
                .findAnnotation("android.annotation.FlaggedApi")
                ?.attributeValue("value")
                ?.asString(),
        )
        assertTrue(filtered.methods.single().modifiers.isDeprecated)
        assertEquals(
            "flag.b",
            filtered.methods
                .single()
                .modifiers
                .findAnnotation("android.annotation.FlaggedApi")
                ?.attributeValue("value")
                ?.asString(),
        )
    }

    @Test
    fun `streamClasses supports legacy format specifier and rejects invalid specifiers eagerly`() {
        val legacyText =
            """
                package android.legacy {
                  public class OldApi {
                    ctor public OldApi();
                    method public void run();
                  }
                }
            """
                .trimIndent()

        val classes =
            SignatureReader.streamClasses(
                    listOf(SignatureInput.fromText("legacy.txt", legacyText)),
                    SignatureStreamOptions.builder().setLegacyFormatSpecifier("2.0").build(),
                )
                .use { stream ->
                    assertFalse(stream.isParallel)
                    stream.toList()
                }
        assertEquals(listOf("android.legacy.OldApi"), classes.map { it.qualifiedName })

        val badEx =
            assertFailsWith<SignatureParseException> {
                SignatureReader.streamClasses(
                    listOf(SignatureInput.fromText("legacy.txt", legacyText)),
                    SignatureStreamOptions.builder().setLegacyFormatSpecifier("99.0").build(),
                )
            }
        assertEquals(
            "invalid version, found '99.0', expected one of '2.0', '4.0', '5.0', '6.0'",
            badEx.message,
        )
        assertNotNull(badEx.cause)
    }

    @Test
    fun `streamClasses rejects unsorted single file`() {
        val unsortedText =
            """
                // Signature format: 2.0
                package android.unsorted {
                  public class Zebra {
                  }
                  public class Alpha {
                  }
                }
            """
                .trimIndent()
        val input = SignatureInput.fromText("unsorted.txt", unsortedText)

        val strictEx =
            assertFailsWith<SignatureParseException> {
                SignatureReader.streamClasses(listOf(input)).use { it.toList() }
            }
        assertTrue(strictEx.message.orEmpty().contains("not sorted"))
        assertTrue(strictEx.message.orEmpty().contains("unsorted.txt"))
    }

    @Test
    fun `streamClasses skips synthetic enum methods and filters target language`() {
        val text =
            """
                // Signature format: 5.0
                package android.opts {
                  public enum Color {
                    method public static kotlin.enums.EnumEntries<android.opts.Color> getEntries();
                    method public static android.opts.Color valueOf(String name);
                    method public static android.opts.Color[] values();
                    method public String hex();
                    enum_constant public static final android.opts.Color RED;
                  }
                }
            """
                .trimIndent()
        val input = SignatureInput.fromText("opts.txt", text)

        val skipped = SignatureReader.streamClasses(listOf(input)).use { it.toList().single() }
        assertEquals(listOf("hex"), skipped.methods.map { it.name })

        val kotlinOnlyText =
            """
                // Signature format: 5.0
                package android.targets {
                  public class Both {
                    method public void shared();
                    method @InaccessibleFromJava public void ktOnly();
                  }
                  @InaccessibleFromJava public class KotlinOnly {
                    method public void hiddenFromJava();
                  }
                }
            """
                .trimIndent()
        val javaOnly =
            SignatureReader.streamClasses(
                    listOf(SignatureInput.fromText("targets.txt", kotlinOnlyText)),
                    SignatureStreamOptions.builder()
                        .setRequiredTargetLanguage(ApiTargetLanguage.JAVA)
                        .build(),
                )
                .use { it.toList() }
        assertEquals(listOf("android.targets.Both"), javaOnly.map { it.qualifiedName })
        assertEquals(listOf("shared"), javaOnly.single().methods.map { it.name })
    }

    @Test
    fun `streamClasses wraps syntax, missing file, and IO errors in SignatureParseException`() {
        val badText =
            """
                // Signature format: 2.0
                package test.broken {
                  public class Broken {
                    not_a_keyword foo();
                  }
                }
            """
                .trimIndent()
        val syntaxEx =
            assertFailsWith<SignatureParseException> {
                SignatureReader.streamClasses(
                        listOf(SignatureInput.fromText("broken.txt", badText))
                    )
                    .use { it.toList() }
            }
        assertTrue(syntaxEx.message.orEmpty().contains("broken.txt"))
        assertTrue(syntaxEx.message.orEmpty().contains(":4:"))
        assertNotNull(syntaxEx.cause)

        val missingFile = File(tempFolder.root, "missing.txt")
        val missingEx =
            assertFailsWith<SignatureParseException> {
                SignatureReader.streamClasses(listOf(SignatureInput.fromFile(missingFile))).use {
                    it.toList()
                }
            }
        assertTrue(missingEx.message.orEmpty().contains(missingFile.path))
        assertIs<IOException>(missingEx.cause)

        val failingStream =
            object : InputStream() {
                override fun read(): Int = throw IOException("boom")
            }
        val ioEx =
            assertFailsWith<SignatureParseException> {
                SignatureReader.streamClasses(
                        listOf(SignatureInput.fromStream("failing.txt", failingStream))
                    )
                    .use { it.toList() }
            }
        assertTrue(ioEx.message.orEmpty().contains("failing.txt"))
        assertTrue(ioEx.message.orEmpty().contains("boom"))
        assertIs<IOException>(ioEx.cause)

        val emptyClasses =
            SignatureReader.streamClasses(
                    listOf(
                        SignatureInput.fromStream(
                            "empty.txt",
                            ByteArrayInputStream("   \n".toByteArray(Charsets.UTF_8)),
                        )
                    )
                )
                .use { it.toList() }
        assertTrue(emptyClasses.isEmpty())
    }

    @Test
    fun `explicit permitTypes match eager parse in sorted order`() {
        val streamed =
            assertParityWithEagerParse(
                "permits.txt",
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public final class Alpha extends test.pkg.Shape {
                        ctor public Alpha();
                      }
                      public sealed class Shape permits test.pkg.Zebra test.pkg.Alpha {
                      }
                      public final class Zebra extends test.pkg.Shape {
                        ctor public Zebra();
                      }
                    }
                """
                    .trimIndent(),
            )
        val shape = streamed.single { it.qualifiedName == "test.pkg.Shape" }
        assertEquals(
            listOf("test.pkg.Alpha", "test.pkg.Zebra"),
            shape.permitTypes.map { it.qualifiedName },
        )
    }

    /** Verifies streaming [text] matches eager [SignatureReader.parse] across all emitted items. */
    private fun assertParityWithEagerParse(filename: String, text: String): List<ApiClass> {
        val input = SignatureInput.fromText(filename, text)
        val eagerClasses = SignatureReader.parse(input).allClasses.sortedBy { it.qualifiedName }
        val streamedClasses =
            SignatureReader.streamClasses(listOf(input))
                .use { it.toList() }
                .sortedBy { it.qualifiedName }

        assertEquals(
            eagerClasses.map { it.qualifiedName },
            streamedClasses.map { it.qualifiedName },
            "Class list mismatch for $filename",
        )

        for ((eager, streamed) in eagerClasses.zip(streamedClasses)) {
            assertClassParity(filename, eager, streamed)
        }
        return streamedClasses
    }

    /** Asserts full structural parity between an eagerly parsed [ApiClass] and a streamed one. */
    private fun assertClassParity(filename: String, eager: ApiClass, streamed: ApiClass) {
        val ctx = "$filename:${eager.qualifiedName}"

        // Eager parsing synthesizes @androidx.annotation.NonNull/@Nullable modifier annotations
        // from Kotlin-style nullability suffixes in v4+ files; streaming exposes only explicit
        // modifier annotations.
        val syntheticNullability =
            setOf("androidx.annotation.NonNull", "androidx.annotation.Nullable")
        assertEquals(eager.packageName, streamed.packageName, "$ctx packageName")
        assertEquals(eager.fullName, streamed.fullName, "$ctx fullName")
        assertEquals(eager.simpleName, streamed.simpleName, "$ctx simpleName")
        assertEquals(eager.kind, streamed.kind, "$ctx kind")
        assertEquals(eager.fileLocation.line, streamed.fileLocation.line, "$ctx fileLocation.line")
        assertEquals(
            eager.containingPackage.fileLocation.line,
            streamed.containingPackage.fileLocation.line,
            "$ctx containingPackage.fileLocation.line",
        )
        assertEquals(eager.jvmInternalName, streamed.jvmInternalName, "$ctx jvmInternalName")
        assertEquals(eager.hasTypeParameters, streamed.hasTypeParameters, "$ctx hasTypeParameters")
        assertTypeParametersParity(ctx, eager.typeParameters, streamed.typeParameters)
        assertEquals(
            eager.supportedTargetLanguages,
            streamed.supportedTargetLanguages,
            "$ctx targetLanguages",
        )
        assertEquals(eager.modifiers.visibility, streamed.modifiers.visibility, "$ctx visibility")
        assertEquals(eager.modifiers.modifiers, streamed.modifiers.modifiers, "$ctx modifiers")
        assertEquals(
            eager.modifiers.annotations.map { it.qualifiedName },
            streamed.modifiers.annotations.map { it.qualifiedName },
            "$ctx annotations",
        )

        assertNullableTypeParity(
            "$ctx superClassType",
            eager.superClassType,
            streamed.superClassType
        )

        assertEquals(
            eager.interfaceTypes.size,
            streamed.interfaceTypes.size,
            "$ctx interfaceTypes count",
        )
        for ((ei, si) in eager.interfaceTypes.zip(streamed.interfaceTypes)) {
            assertTypeParity("$ctx interface", ei, si)
        }

        // Eager parsing synthesizes implicit permits when omitted; compare whenever explicit
        // permits are present in the streamed class.
        if (streamed.permitTypes.isNotEmpty()) {
            assertEquals(
                eager.permitTypes.size,
                streamed.permitTypes.size,
                "$ctx permitTypes count",
            )
            for ((ep, sp) in eager.permitTypes.zip(streamed.permitTypes)) {
                assertTypeParity("$ctx permit", ep, sp)
            }
        }

        assertEquals(eager.constructors.size, streamed.constructors.size, "$ctx constructors count")
        for ((ec, sc) in eager.constructors.zip(streamed.constructors)) {
            assertCallableParity("$ctx ctor", ec, sc, syntheticNullability)
        }

        assertEquals(eager.methods.size, streamed.methods.size, "$ctx methods count")
        for ((em, sm) in eager.methods.zip(streamed.methods)) {
            val mctx = "$ctx.${em.name}"
            assertEquals(em.hasTypeParameters, sm.hasTypeParameters, "$mctx hasTypeParameters")
            assertCallableParity(mctx, em, sm, syntheticNullability)
        }

        assertEquals(eager.fields.size, streamed.fields.size, "$ctx fields count")
        for ((ef, sf) in eager.fields.zip(streamed.fields)) {
            val fctx = "$ctx.${ef.name}"
            assertEquals(ef.name, sf.name, "$fctx name")
            assertEquals(ef.fileLocation.line, sf.fileLocation.line, "$fctx fileLocation.line")
            assertEquals(
                ef.supportedTargetLanguages,
                sf.supportedTargetLanguages,
                "$fctx targetLanguages",
            )
            assertEquals(ef.isEnumConstant, sf.isEnumConstant, "$fctx isEnumConstant")
            assertEquals(ef.modifiers.visibility, sf.modifiers.visibility, "$fctx visibility")
            assertEquals(ef.modifiers.modifiers, sf.modifiers.modifiers, "$fctx modifiers")
            assertEquals(
                ef.modifiers.annotations
                    .map { it.qualifiedName }
                    .filterNot { it in syntheticNullability },
                sf.modifiers.annotations.map { it.qualifiedName },
                "$fctx annotations",
            )
            assertTypeParity("$fctx type", ef.type, sf.type)
            assertEquals(
                ef.constantValue?.asLiteralValue()?.underlyingValue,
                sf.constantValue?.asLiteralValue()?.underlyingValue,
                "$fctx constantValue",
            )
        }
    }

    /** Recursively asserts parity between an eagerly parsed [ApiType] and a streamed one. */
    private fun assertTypeParity(ctx: String, eager: ApiType, streamed: ApiType) {
        assertEquals(eager.toTypeString(), streamed.toTypeString(), "$ctx toTypeString()")
        assertEquals(
            eager.toTypeString(true),
            streamed.toTypeString(true),
            "$ctx toTypeString(true)",
        )
        assertEquals(
            eager.toErasedTypeString(),
            streamed.toErasedTypeString(),
            "$ctx toErasedTypeString()",
        )
        assertEquals(
            eager.toSimpleTypeString(),
            streamed.toSimpleTypeString(),
            "$ctx toSimpleTypeString()",
        )
        if (eager !is ApiWildcardType) {
            assertEquals(eager.jvmDescriptor, streamed.jvmDescriptor, "$ctx jvmDescriptor")
        }
        assertEquals(eager is ApiClassType, streamed is ApiClassType, "$ctx is ApiClassType")
        assertEquals(eager is ApiArrayType, streamed is ApiArrayType, "$ctx is ApiArrayType")
        assertEquals(
            eager is ApiWildcardType,
            streamed is ApiWildcardType,
            "$ctx is ApiWildcardType",
        )
        if (eager is ApiClassType && streamed is ApiClassType) {
            assertEquals(eager.qualifiedName, streamed.qualifiedName, "$ctx qualifiedName")
            assertEquals(eager.arguments.size, streamed.arguments.size, "$ctx arguments count")
            for ((index, pair) in eager.arguments.zip(streamed.arguments).withIndex()) {
                assertTypeParity("$ctx arg[$index]", pair.first, pair.second)
            }
        }
        if (eager is ApiArrayType && streamed is ApiArrayType) {
            assertEquals(eager.isVarargs, streamed.isVarargs, "$ctx isVarargs")
            assertTypeParity("$ctx componentType", eager.componentType, streamed.componentType)
        }
        if (eager is ApiWildcardType && streamed is ApiWildcardType) {
            assertNullableTypeParity("$ctx extendsBound", eager.extendsBound, streamed.extendsBound)
            assertNullableTypeParity("$ctx superBound", eager.superBound, streamed.superBound)
        }
    }

    private fun assertCallableParity(
        ctx: String,
        eager: ApiCallable,
        streamed: ApiCallable,
        syntheticNullability: Set<String>,
    ) {
        assertEquals(eager.name, streamed.name, "$ctx name")
        assertEquals(eager.fileLocation.line, streamed.fileLocation.line, "$ctx fileLocation.line")
        assertEquals(
            eager.supportedTargetLanguages,
            streamed.supportedTargetLanguages,
            "$ctx targetLanguages",
        )
        assertTypeParametersParity(ctx, eager.typeParameters, streamed.typeParameters)
        assertEquals(eager.modifiers.visibility, streamed.modifiers.visibility, "$ctx visibility")
        assertEquals(eager.modifiers.modifiers, streamed.modifiers.modifiers, "$ctx modifiers")
        assertEquals(
            eager.modifiers.annotations
                .map { it.qualifiedName }
                .filterNot { it in syntheticNullability },
            streamed.modifiers.annotations.map { it.qualifiedName },
            "$ctx annotations",
        )
        assertTypeParity("$ctx returnType", eager.returnType, streamed.returnType)
        assertEquals(eager.parameters.size, streamed.parameters.size, "$ctx param count")
        for ((ep, sp) in eager.parameters.zip(streamed.parameters)) {
            assertEquals(ep.name, sp.name, "$ctx param name")
            assertEquals(
                ep.fileLocation.line,
                sp.fileLocation.line,
                "$ctx param ${ep.name} fileLocation.line",
            )
            assertEquals(
                ep.modifiers.modifiers,
                sp.modifiers.modifiers,
                "$ctx param ${ep.name} modifiers",
            )
            assertTypeParity("$ctx param ${ep.name}", ep.type, sp.type)
        }
        assertEquals(
            eager.throwsTypes.map { it.toErasedTypeString() },
            streamed.throwsTypes.map { it.toErasedTypeString() },
            "$ctx throws",
        )
    }

    private fun assertTypeParametersParity(
        ctx: String,
        eager: List<ApiTypeParameter>,
        streamed: List<ApiTypeParameter>,
    ) {
        assertEquals(eager.size, streamed.size, "$ctx typeParameters count")
        for ((etp, stp) in eager.zip(streamed)) {
            val tpCtx = "$ctx typeParam ${etp.name}"
            assertEquals(etp.name, stp.name, "$tpCtx name")
            assertEquals(etp.isReified, stp.isReified, "$tpCtx isReified")
            assertEquals(
                etp.modifiers.visibility,
                stp.modifiers.visibility,
                "$tpCtx visibility",
            )
            assertEquals(etp.typeBounds.size, stp.typeBounds.size, "$tpCtx typeBounds count")
            for ((index, pair) in etp.typeBounds.zip(stp.typeBounds).withIndex()) {
                assertTypeParity("$tpCtx bound[$index]", pair.first, pair.second)
            }
        }
    }

    private fun assertNullableTypeParity(ctx: String, eager: ApiType?, streamed: ApiType?) {
        if (eager == null) {
            assertNull(streamed, ctx)
        } else {
            assertNotNull(streamed, ctx)
            assertTypeParity(ctx, eager, streamed)
        }
    }
}
