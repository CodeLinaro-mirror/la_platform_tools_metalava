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
import com.android.tools.metalava.api.model.ApiClassKind
import com.android.tools.metalava.api.model.ApiClassType
import com.android.tools.metalava.api.model.ApiFieldReferenceValue
import com.android.tools.metalava.api.model.ApiModifier
import com.android.tools.metalava.api.model.ApiVisibility
import com.android.tools.metalava.api.model.ApiWildcardType
import com.android.tools.metalava.api.model.isAbstract
import com.android.tools.metalava.api.model.isClass
import com.android.tools.metalava.api.model.isConstructor
import com.android.tools.metalava.api.model.isEnum
import com.android.tools.metalava.api.model.isFinal
import com.android.tools.metalava.api.model.isInterface
import com.android.tools.metalava.api.model.isProtected
import com.android.tools.metalava.api.model.isPublic
import com.android.tools.metalava.api.model.isStatic
import com.android.tools.metalava.api.model.isString
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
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
 * End-to-end tests exercising [SignatureReader] and the `:metalava-api-model` surface using ONLY
 * `com.android.tools.metalava.api.*` imports (zero `com.android.tools.metalava.model.*` imports).
 */
class SignatureReaderEndToEndTest {

    @get:Rule val tempFolder = TemporaryFolder()

    @Test
    fun `parse fromText traverses full API model and consumer patterns`() {
        val signatureText =
            """
                // Signature format: 2.0
                package android.test {
                  public @interface FeatureAnnotation {
                    method public abstract Class<?> enumClass() default Object.class;
                    method public abstract int minVersion() default 34;
                    method public abstract String value();
                  }
                  public enum Mode {
                    enum_constant public static final android.test.Mode FAST;
                    enum_constant public static final android.test.Mode SAFE;
                  }
                  public interface Callback {
                    method public void onDone(String result);
                  }
                  @android.annotation.FlaggedApi("android.test.class_flag") public abstract class Manager<T> extends java.lang.Exception implements android.test.Callback {
                    ctor protected Manager(String... tags) throws java.io.IOException;
                    method @android.annotation.FlaggedApi("android.test.method_flag") public abstract <U> java.util.List<? extends U> query(U key);
                    field @android.test.FeatureAnnotation(value="android.test.feature_flag", enumClass=android.test.Mode.class) public static final String FEATURE_SAMPLE = "android.software.sample";
                    field @android.test.Ref(android.test.Mode.FAST) public static final int DEFAULT_COUNT = 5;
                  }
                  public static final class Manager.Builder {
                    ctor public Manager.Builder();
                    method public android.test.Manager<java.lang.String> build();
                  }
                }
            """
                .trimIndent()

        val codebase = SignatureReader.parse(SignatureInput.fromText("current.txt", signatureText))

        assertEquals(listOf("android.test"), codebase.allPackages.map { it.qualifiedName })
        assertEquals(
            setOf(
                "android.test.FeatureAnnotation",
                "android.test.Mode",
                "android.test.Callback",
                "android.test.Manager",
                "android.test.Manager.Builder",
            ),
            codebase.allClasses.map { it.qualifiedName }.toSet(),
        )

        // FlaggedApi consumer pattern: inspect annotations on classes and methods.
        val manager = assertNotNull(codebase.findApiClass("android.test.Manager"))
        assertTrue(manager.isClass)
        assertTrue(manager.modifiers.isPublic)
        assertTrue(manager.modifiers.isAbstract)
        assertTrue(manager.hasTypeParameters)
        assertEquals("Manager", manager.simpleName)
        assertEquals("Manager", manager.fullName)
        assertEquals("java.lang.Exception", manager.superClassType?.toErasedTypeString())
        assertEquals(
            listOf("android.test.Callback"),
            manager.interfaceTypes.map { it.toErasedTypeString() },
        )

        val classFlag = manager.modifiers.findAnnotation("android.annotation.FlaggedApi")
        assertEquals("android.test.class_flag", classFlag?.attributeValue("value")?.asString())
        assertNull(classFlag?.attributeValue("nonExistent"))
        // Accessing attributes on undeclared annotations must not pollute allPackages.
        assertEquals(listOf("android.test"), codebase.allPackages.map { it.qualifiedName })

        // Bedstead consumer pattern: varargs, throws, protected visibility, wildcards, nested
        // classes.
        val ctor = manager.constructors.single()
        assertTrue(ctor.isConstructor)
        assertTrue(ctor.modifiers.isProtected)
        assertEquals(ApiVisibility.PROTECTED, ctor.modifiers.visibility)
        assertEquals("android.test.Manager", ctor.returnType.toErasedTypeString())
        assertEquals(
            listOf("java.io.IOException"),
            ctor.throwsTypes.map { it.toErasedTypeString() }
        )
        val tagsParam = ctor.parameters.single()
        val varargsType = assertIs<ApiArrayType>(tagsParam.type)
        assertTrue(varargsType.isVarargs)
        assertEquals("java.lang.String", varargsType.componentType.toErasedTypeString())
        assertEquals("java.lang.String[]", varargsType.toErasedTypeString())

        val queryMethod = manager.methods.single { it.name == "query" }
        assertFalse(queryMethod.isConstructor)
        assertTrue(queryMethod.hasTypeParameters)
        assertEquals(
            "android.test.method_flag",
            queryMethod.modifiers
                .findAnnotation("android.annotation.FlaggedApi")
                ?.attributeValue("value")
                ?.asString(),
        )
        val returnList = assertIs<ApiClassType>(queryMethod.returnType)
        assertEquals("java.util.List", returnList.qualifiedName)
        val wildcard = assertIs<ApiWildcardType>(returnList.arguments.single())
        assertEquals("U", wildcard.extendsBound?.toTypeString())

        // Nested class pattern.
        val builder = assertNotNull(codebase.findApiClass("android.test.Manager.Builder"))
        assertEquals("Builder", builder.simpleName)
        assertEquals("Manager.Builder", builder.fullName)
        assertSame(manager, builder.containingClass)
        assertTrue(builder.modifiers.isStatic)
        assertTrue(builder.modifiers.isFinal)
        assertTrue(builder.modifiers.hasModifier(ApiModifier.STATIC))
        assertTrue(builder.modifiers.hasModifier(ApiModifier.FINAL))

        // Enum & interface pattern.
        val mode = assertNotNull(codebase.findApiClass("android.test.Mode"))
        assertTrue(mode.isEnum)
        assertEquals(ApiClassKind.ENUM, mode.kind)
        val fastEnum = assertNotNull(mode.findField("FAST"))
        assertTrue(fastEnum.isEnumConstant)

        val callback = assertNotNull(codebase.findApiClass("android.test.Callback"))
        assertTrue(callback.isInterface)

        // SystemFeatures consumer pattern: String constant fields + value resolution.
        val featureField = assertNotNull(manager.findField("FEATURE_SAMPLE"))
        assertFalse(featureField.isEnumConstant)
        assertTrue(featureField.type.isString())
        assertEquals("android.software.sample", featureField.constantValue?.asString())

        val countField = assertNotNull(manager.findField("DEFAULT_COUNT"))
        assertEquals(5, countField.constantValue?.asInt())
        val refAnno = assertNotNull(countField.modifiers.findAnnotation("android.test.Ref"))
        val refVal = assertIs<ApiFieldReferenceValue>(refAnno.attributeValue("value"))
        assertEquals("android.test.Mode", refVal.qualifiedClassName)
        assertEquals("FAST", refVal.fieldName)
        assertSame(fastEnum, refVal.resolve())

        // Verify default attribute resolution on parsed annotation.
        val featureAnno =
            assertNotNull(featureField.modifiers.findAnnotation("android.test.FeatureAnnotation"))
        assertNull(featureAnno.explicitAttributeValue("minVersion"))
        assertEquals(34, featureAnno.attributeValue("minVersion")?.asInt())
    }

    @Test
    fun `parseFiles merges multiple signature files`() {
        val baseFile =
            tempFolder.newFile("base.txt").apply {
                writeText(
                    """
                        // Signature format: 2.0
                        package test.base {
                          public class BaseClass {
                            ctor public BaseClass();
                            method public void baseMethod();
                          }
                        }
                    """
                        .trimIndent()
                )
            }
        val extFile =
            tempFolder.newFile("ext.txt").apply {
                writeText(
                    """
                        // Signature format: 2.0
                        package test.base {
                          public class BaseClass {
                            method public void extMethod();
                          }
                        }
                        package test.ext {
                          public interface ExtInterface {
                          }
                        }
                    """
                        .trimIndent()
                )
            }

        val codebase = SignatureReader.parseFiles(listOf(baseFile, extFile))

        assertEquals(listOf("test.base", "test.ext"), codebase.allPackages.map { it.qualifiedName })
        val baseClass = assertNotNull(codebase.findApiClass("test.base.BaseClass"))
        assertEquals(setOf("baseMethod", "extMethod"), baseClass.methods.map { it.name }.toSet())
        assertNotNull(codebase.findApiClass("test.ext.ExtInterface"))
    }

    @Test
    fun `parse fromStream reads UTF-8 signature stream`() {
        val text =
            """
                // Signature format: 2.0
                package test.stream {
                  public class Streamed {
                    field public static final String GREETING = "héllo";
                  }
                }
            """
                .trimIndent()

        ByteArrayInputStream(text.toByteArray(Charsets.UTF_8)).use { stream ->
            val codebase = SignatureReader.parse(SignatureInput.fromStream("stream.txt", stream))
            val cls = assertNotNull(codebase.findApiClass("test.stream.Streamed"))
            assertEquals("héllo", cls.findField("GREETING")?.constantValue?.asString())
        }
    }

    @Test
    fun `parse throws SignatureParseException on malformed syntax`() {
        val badText =
            """
                // Signature format: 2.0
                package test.broken {
                  public class Broken {
                    not_a_valid_member_keyword foo();
                  }
                }
            """
                .trimIndent()

        val ex =
            assertFailsWith<SignatureParseException> {
                SignatureReader.parse(SignatureInput.fromText("broken.txt", badText))
            }
        assertTrue(
            ex.message.orEmpty().contains("broken.txt"),
            "Expected filename in exception message, got: ${ex.message}",
        )
        assertNotNull(ex.cause)
    }

    @Test
    fun `parse throws SignatureParseException on missing file and IO error`() {
        val missingFile = File(tempFolder.root, "does-not-exist.txt")
        val fileEx =
            assertFailsWith<SignatureParseException> {
                SignatureReader.parseFiles(listOf(missingFile))
            }
        assertTrue(fileEx.message.orEmpty().contains(missingFile.path))
        assertIs<IOException>(fileEx.cause)

        val failingStream =
            object : InputStream() {
                override fun read(): Int = throw IOException("simulated read failure")
            }
        val streamEx =
            assertFailsWith<SignatureParseException> {
                SignatureReader.parse(SignatureInput.fromStream("failing.txt", failingStream))
            }
        assertTrue(streamEx.message.orEmpty().contains("failing.txt"))
        assertTrue(streamEx.message.orEmpty().contains("simulated read failure"))
        assertIs<IOException>(streamEx.cause)

        val nullMessageStream =
            object : InputStream() {
                override fun read(): Int = throw IOException()
            }
        val multiEx =
            assertFailsWith<SignatureParseException> {
                SignatureReader.parse(
                    listOf(
                        SignatureInput.fromText(
                            "ok.txt",
                            "// Signature format: 2.0\npackage test.ok {\n  public class Ok {}\n}\n",
                        ),
                        SignatureInput.fromStream("second-failing.txt", nullMessageStream),
                    )
                )
            }
        assertTrue(multiEx.message.orEmpty().contains("second-failing.txt"))
        assertIs<IOException>(multiEx.cause)
    }

    @Test
    fun `findApiClass excludes non-emitted stub classes`() {
        val deltaSignature =
            """
                // Signature format: 2.0
                package test.delta {
                  public static class Outer.Inner {
                    ctor public Outer.Inner();
                  }
                }
            """
                .trimIndent()

        val codebase = SignatureReader.parse(SignatureInput.fromText("delta.txt", deltaSignature))
        assertNull(codebase.findApiClass("test.delta.Outer"))
        val inner = assertNotNull(codebase.findApiClass("test.delta.Outer.Inner"))
        assertEquals("Outer.Inner", inner.fullName)
        assertEquals("test.delta.Outer", assertNotNull(inner.containingClass).qualifiedName)
    }

    @Test
    fun `parse rejects empty input lists`() {
        assertFailsWith<IllegalArgumentException> { SignatureReader.parse(emptyList()) }
        assertFailsWith<IllegalArgumentException> { SignatureReader.parseFiles(emptyList()) }
    }

    @Test
    fun `parse currently throws IllegalStateException on recoverable signature issues`() {
        val unqualifiedTypeSignature =
            """
                // Signature format: 2.0
                package test.recoverable {
                  public class Sample {
                    method public void accept(UnknownType value);
                  }
                }
            """
                .trimIndent()

        // TODO(b/582325190): Parsing should succeed silently by default and report recoverable
        //  diagnostics only when a SignatureParseOptions.diagnosticHandler is configured.
        val unqualifiedEx =
            assertFailsWith<IllegalStateException> {
                SignatureReader.parse(
                    SignatureInput.fromText("unqualified.txt", unqualifiedTypeSignature)
                )
            }
        assertTrue(
            unqualifiedEx.message.orEmpty().contains("UnqualifiedTypeError"),
            "Expected UnqualifiedTypeError in message, got: ${unqualifiedEx.message}",
        )

        val kotlinNullabilityInV2 =
            """
                // Signature format: 2.0
                package test.recoverable {
                  public class Sample {
                    method public String? label();
                  }
                }
            """
                .trimIndent()

        // TODO(b/582325190): Parsing should succeed silently by default instead of throwing from
        //  ThrowingReporter on Kotlin-style nullability suffixes in format 2.0 files.
        val nullabilityEx =
            assertFailsWith<IllegalStateException> {
                SignatureReader.parse(
                    SignatureInput.fromText("nullability-v2.txt", kotlinNullabilityInV2)
                )
            }
        assertTrue(
            nullabilityEx.message.orEmpty().contains("nullability-v2.txt"),
            "Expected filename in message, got: ${nullabilityEx.message}",
        )
    }
}
