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
import com.android.tools.metalava.api.model.ApiClass
import com.android.tools.metalava.api.model.ApiClassKind
import com.android.tools.metalava.api.model.ApiClassType
import com.android.tools.metalava.api.model.ApiFieldReferenceValue
import com.android.tools.metalava.api.model.ApiModifier
import com.android.tools.metalava.api.model.ApiNullability
import com.android.tools.metalava.api.model.ApiParameterKind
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
import com.android.tools.metalava.api.reporter.ApiDiagnostic
import com.android.tools.metalava.api.reporter.ApiSeverity
import com.android.tools.metalava.model.parser.ParseException
import com.android.tools.metalava.model.text.ApiParseException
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
    fun `typealiases are exposed via ApiTypeAlias and excluded from ApiClass views`() {
        val signature =
            """
                // Signature format: 5.0
                package test.aliases {
                  public class Regular {
                    ctor public Regular();
                  }
                  public typealias StringList = java.util.List<java.lang.String>;
                  public typealias Boxed<T> = java.util.List<T>;
                }
            """
                .trimIndent()

        val codebase = SignatureReader.parse(SignatureInput.fromText("aliases.txt", signature))
        assertEquals(listOf("test.aliases.Regular"), codebase.allClasses.map { it.qualifiedName })
        assertNull(codebase.findApiClass("test.aliases.StringList"))
        assertNull(codebase.findApiTypeAlias("test.aliases.Regular"))

        val aliases = codebase.allTypeAliases
        assertEquals(
            listOf("test.aliases.StringList", "test.aliases.Boxed"),
            aliases.map { it.qualifiedName },
        )

        val stringList = assertNotNull(codebase.findApiTypeAlias("test.aliases.StringList"))
        assertEquals(aliases[0], stringList)
        assertEquals(aliases[0].hashCode(), stringList.hashCode())
        assertEquals("StringList", stringList.simpleName)
        assertEquals("StringList", stringList.fullName)
        assertEquals("java.util.List<java.lang.String>", stringList.aliasedType.toTypeString())
        assertFalse(stringList.hasTypeParameters)

        val boxed = assertNotNull(codebase.findApiTypeAlias("test.aliases.Boxed"))
        assertTrue(boxed.hasTypeParameters)
        assertEquals("java.util.List<T>", boxed.aliasedType.toTypeString())
    }

    @Test
    fun `permitTypes exposes sealed class permits clause`() {
        val signature =
            """
                // Signature format: 5.0
                package test.sealed {
                  public sealed class Shape permits test.sealed.Circle test.sealed.Square {
                  }
                  public final class Circle extends test.sealed.Shape {
                  }
                  public final class Square extends test.sealed.Shape {
                  }
                }
            """
                .trimIndent()

        val codebase = SignatureReader.parse(SignatureInput.fromText("sealed.txt", signature))
        val shape = assertNotNull(codebase.findApiClass("test.sealed.Shape"))
        assertEquals(
            listOf("test.sealed.Circle", "test.sealed.Square"),
            shape.permitTypes.map { it.qualifiedName },
        )
        assertTrue(assertNotNull(codebase.findApiClass("test.sealed.Circle")).permitTypes.isEmpty())
    }

    @Test
    fun `parse rejects empty input lists`() {
        assertFailsWith<IllegalArgumentException> { SignatureReader.parse(emptyList()) }
        assertFailsWith<IllegalArgumentException> {
            SignatureReader.parse(emptyList(), SignatureParseOptions.DEFAULT)
        }
        assertFailsWith<IllegalArgumentException> { SignatureReader.parseFiles(emptyList()) }
        assertFailsWith<IllegalArgumentException> {
            SignatureReader.parseFiles(emptyList(), SignatureParseOptions.DEFAULT)
        }
    }

    @Test
    fun `parse ignores recoverable signature issues by default`() {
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

        val unqualifiedInput = SignatureInput.fromText("unqualified.txt", unqualifiedTypeSignature)
        val unqualifiedDefault = SignatureReader.parse(unqualifiedInput)
        val unqualifiedExplicitDefault =
            SignatureReader.parse(unqualifiedInput, SignatureParseOptions.DEFAULT)
        assertNotNull(unqualifiedDefault.findApiClass("test.recoverable.Sample"))
        assertNotNull(unqualifiedExplicitDefault.findApiClass("test.recoverable.Sample"))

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

        val nullabilityInput = SignatureInput.fromText("nullability-v2.txt", kotlinNullabilityInV2)
        val nullabilityDefault = SignatureReader.parse(nullabilityInput)
        val nullabilityExplicitDefault =
            SignatureReader.parse(nullabilityInput, SignatureParseOptions.DEFAULT)
        assertNotNull(nullabilityDefault.findApiClass("test.recoverable.Sample"))
        assertNotNull(nullabilityExplicitDefault.findApiClass("test.recoverable.Sample"))
    }

    @Test
    fun `parse delivers recoverable diagnostics to configured diagnosticHandler`() {
        val unqualifiedDiagnostics = mutableListOf<ApiDiagnostic>()
        val unqualifiedOptions =
            SignatureParseOptions.builder()
                .setDiagnosticHandler(unqualifiedDiagnostics::add)
                .build()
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

        val unqualifiedCodebase =
            SignatureReader.parse(
                SignatureInput.fromText("unqualified.txt", unqualifiedTypeSignature),
                unqualifiedOptions,
            )
        assertNotNull(unqualifiedCodebase.findApiClass("test.recoverable.Sample"))
        val unqualifiedDiag = unqualifiedDiagnostics.single()
        assertEquals("UnqualifiedTypeError", unqualifiedDiag.issue.name)
        assertEquals(ApiSeverity.HIDDEN, unqualifiedDiag.issue.defaultSeverity)
        assertEquals(ApiSeverity.HIDDEN, unqualifiedDiag.effectiveSeverity)
        assertTrue(unqualifiedDiag.message.contains("UnknownType"))
        assertEquals("unqualified.txt", unqualifiedDiag.fileLocation.filename)
        assertEquals(4, unqualifiedDiag.fileLocation.line)
        assertTrue(unqualifiedDiag.formattedMessage.contains("unqualified.txt:4:"))
        assertTrue(unqualifiedDiag.formattedMessage.contains("[UnqualifiedTypeError]"))

        val nullabilityDiagnostics = mutableListOf<ApiDiagnostic>()
        val nullabilityOptions =
            SignatureParseOptions.builder()
                .setDiagnosticHandler(nullabilityDiagnostics::add)
                .build()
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

        val nullabilityCodebase =
            SignatureReader.parse(
                SignatureInput.fromText("nullability-v2.txt", kotlinNullabilityInV2),
                nullabilityOptions,
            )
        assertNotNull(nullabilityCodebase.findApiClass("test.recoverable.Sample"))
        val nullabilityDiag = nullabilityDiagnostics.single()
        assertTrue(nullabilityDiag.issue.name.isNotEmpty())
        assertTrue(nullabilityDiag.effectiveSeverity.name.isNotEmpty())
        assertTrue(nullabilityDiag.message.isNotEmpty())
        assertEquals("nullability-v2.txt", nullabilityDiag.fileLocation.filename)
        assertEquals(4, nullabilityDiag.fileLocation.line)
        assertTrue(nullabilityDiag.formattedMessage.contains("nullability-v2.txt:4:"))
    }

    @Test
    fun `parse honors legacyFormatSpecifier and rejects headerless input when unset`() {
        val headerlessSignature =
            """
                package test.legacy {
                  public class Legacy {
                    ctor public Legacy();
                    method public void run();
                  }
                }
            """
                .trimIndent()
        val input = SignatureInput.fromText("legacy.txt", headerlessSignature)
        val file =
            tempFolder.newFile("legacy.txt").apply {
                writeText(headerlessSignature, Charsets.UTF_8)
            }

        assertFailsWith<SignatureParseException> { SignatureReader.parse(input) }
        assertFailsWith<SignatureParseException> {
            SignatureReader.parse(input, SignatureParseOptions.DEFAULT)
        }

        val legacyOptions = SignatureParseOptions.builder().setLegacyFormatSpecifier("2.0").build()
        for (codebase in
            listOf(
                SignatureReader.parse(input, legacyOptions),
                SignatureReader.parse(listOf(input), legacyOptions),
                SignatureReader.parseFiles(listOf(file), legacyOptions),
            )) {
            val legacyClass = assertNotNull(codebase.findApiClass("test.legacy.Legacy"))
            assertEquals(listOf("run"), legacyClass.methods.map { it.name })
        }

        val invalidOptions =
            SignatureParseOptions.builder().setLegacyFormatSpecifier("99.0").build()
        val invalidEx =
            assertFailsWith<SignatureParseException> {
                SignatureReader.parse(input, invalidOptions)
            }
        assertEquals(
            "invalid version, found '99.0', expected one of '2.0', '4.0', '5.0', '6.0'",
            invalidEx.message,
        )
        assertNotNull(invalidEx.cause)
    }

    @Test
    fun `parse with options accepts blank input and unsorted declarations`() {
        val options = SignatureParseOptions.builder().setLegacyFormatSpecifier("2.0").build()
        val blankCodebase =
            SignatureReader.parse(SignatureInput.fromText("empty.txt", "  \n"), options)
        assertTrue(blankCodebase.allPackages.isEmpty())
        assertTrue(blankCodebase.allClasses.isEmpty())

        val unsortedSignature =
            """
                // Signature format: 2.0
                package test.zeta {
                  public class Zulu {
                    method public void second();
                    method public void first();
                  }
                  public class Alpha {
                    ctor public Alpha();
                  }
                }
                package test.alpha {
                  public interface First {
                  }
                }
            """
                .trimIndent()
        val unsortedCodebase =
            SignatureReader.parse(
                SignatureInput.fromText("unsorted.txt", unsortedSignature),
                options
            )
        assertEquals(
            setOf("test.alpha.First", "test.zeta.Alpha", "test.zeta.Zulu"),
            unsortedCodebase.allClasses.map { it.qualifiedName }.toSet(),
        )
    }

    @Test
    fun `isForRemoval is exposed across parsed and streamed declarations distinct from Deprecated`() {
        val signature =
            """
                // Signature format: 5.0
                package test.removal {
                  public class KeptClass {
                    ctor public KeptClass();
                  }
                  @ForRemoval public class MarkedClass {
                    ctor @ForRemoval public MarkedClass();
                    ctor public MarkedClass(int);
                    method @Deprecated(forRemoval=true) public void deprecatedForRemovalOnly();
                    method @ForRemoval public void removedMethod();
                    property public int keptProp;
                    property @ForRemoval public int removedProp;
                    field public static final int KEPT_FIELD = 2;
                    field @ForRemoval public static final int REMOVED_FIELD = 1;
                  }
                  public typealias KeptAlias = java.lang.String;
                  @ForRemoval public typealias RemovedAlias = java.lang.String;
                }
            """
                .trimIndent()

        val input = SignatureInput.fromText("removal.txt", signature)
        val codebase = SignatureReader.parse(input)

        val markedClass = assertNotNull(codebase.findApiClass("test.removal.MarkedClass"))
        assertTrue(markedClass.isForRemoval)
        assertEquals(listOf(true, false), markedClass.constructors.map { it.isForRemoval })
        val removedMethod = markedClass.methods.single { it.name == "removedMethod" }
        val deprecatedOnly = markedClass.methods.single { it.name == "deprecatedForRemovalOnly" }
        assertTrue(removedMethod.isForRemoval)
        assertFalse(deprecatedOnly.isForRemoval)
        assertTrue(markedClass.properties.single { it.name == "removedProp" }.isForRemoval)
        assertFalse(markedClass.properties.single { it.name == "keptProp" }.isForRemoval)
        assertTrue(assertNotNull(markedClass.findField("REMOVED_FIELD")).isForRemoval)
        assertFalse(assertNotNull(markedClass.findField("KEPT_FIELD")).isForRemoval)

        assertFalse(assertNotNull(codebase.findApiClass("test.removal.KeptClass")).isForRemoval)
        assertTrue(
            assertNotNull(codebase.findApiTypeAlias("test.removal.RemovedAlias")).isForRemoval
        )
        assertFalse(assertNotNull(codebase.findApiTypeAlias("test.removal.KeptAlias")).isForRemoval)

        // Verify streaming parity via SignatureReader.streamClasses.
        SignatureReader.streamClasses(listOf(input)).use { stream ->
            val streamed = stream.toList().associateBy { it.qualifiedName }
            val streamedMarked = assertNotNull(streamed["test.removal.MarkedClass"])
            assertTrue(streamedMarked.isForRemoval)
            assertEquals(listOf(true, false), streamedMarked.constructors.map { it.isForRemoval })
            assertTrue(streamedMarked.methods.single { it.name == "removedMethod" }.isForRemoval)
            assertFalse(
                streamedMarked.methods.single { it.name == "deprecatedForRemovalOnly" }.isForRemoval
            )
            assertTrue(assertNotNull(streamedMarked.findField("REMOVED_FIELD")).isForRemoval)
            assertFalse(assertNotNull(streamedMarked.findField("KEPT_FIELD")).isForRemoval)
            assertFalse(assertNotNull(streamed["test.removal.KeptClass"]).isForRemoval)
        }
    }

    @Test
    fun `parameter publicName hasDefaultValue and parameterKind are exposed in parsed and streamed views`() {
        val signature =
            """
                // Signature format: 5.0
                package test.params {
                  public class Sample {
                    method public void kotlinStyle(context String ctx, receiver int recv, optional String label, int);
                    method public suspend Object? fetch(String id, kotlin.coroutines.Continuation<? super String>);
                  }
                }
            """
                .trimIndent()

        val input = SignatureInput.fromText("params.txt", signature)
        val codebase = SignatureReader.parse(input)
        val parsed = assertNotNull(codebase.findApiClass("test.params.Sample"))

        fun verifyClass(cls: ApiClass) {
            val kotlinStyle = cls.methods.single { it.name == "kotlinStyle" }
            assertEquals(
                listOf("ctx", "recv", "label", null),
                kotlinStyle.parameters.map { it.publicName },
            )
            assertEquals(
                listOf(false, false, true, false),
                kotlinStyle.parameters.map { it.hasDefaultValue },
            )
            assertEquals(
                listOf(
                    ApiParameterKind.CONTEXT,
                    ApiParameterKind.RECEIVER,
                    ApiParameterKind.VALUE,
                    ApiParameterKind.VALUE,
                ),
                kotlinStyle.parameters.map { it.parameterKind },
            )

            val fetch = cls.methods.single { it.name == "fetch" }
            assertEquals(
                listOf(ApiParameterKind.VALUE, ApiParameterKind.CONTINUATION),
                fetch.parameters.map { it.parameterKind },
            )
        }

        verifyClass(parsed)
        SignatureReader.streamClasses(listOf(input)).use { stream ->
            verifyClass(stream.toList().single())
        }
    }

    @Test
    fun `multi-dimensional array type-use annotations match JLS 10_2 across parse and stream`() {
        val signature =
            """
                // Signature format: 5.0
                package test.arrays {
                  public class Holder {
                    method public @test.arrays.A String @test.arrays.B []! @test.arrays.C []? matrix();
                    method public String[] ? []! spacedNulls();
                    method public void varargs(java.util.List<@test.arrays.A String> @test.arrays.B [] @test.arrays.C ...);
                  }
                }
            """
                .trimIndent()

        val input = SignatureInput.fromText("arrays.txt", signature)
        val parsedClass =
            assertNotNull(SignatureReader.parse(input).findApiClass("test.arrays.Holder"))
        val streamedClass =
            SignatureReader.streamClasses(listOf(input)).use { stream -> stream.toList().single() }

        fun verify(cls: ApiClass) {
            val matrix2d = cls.methods.single { it.name == "matrix" }.returnType as ApiArrayType
            assertEquals("java.lang.String[][]", matrix2d.toTypeString())
            assertEquals(
                listOf("test.arrays.B"),
                matrix2d.annotations.map { it.qualifiedName },
            )
            assertEquals(ApiNullability.NULLABLE, matrix2d.nullability)

            val matrix1d = matrix2d.componentType as ApiArrayType
            assertEquals("java.lang.String[]", matrix1d.toTypeString())
            assertEquals(
                listOf("test.arrays.C"),
                matrix1d.annotations.map { it.qualifiedName },
            )
            assertEquals(ApiNullability.PLATFORM, matrix1d.nullability)

            val element = matrix1d.componentType as ApiClassType
            assertEquals("java.lang.String", element.qualifiedName)
            assertEquals(
                listOf("test.arrays.A"),
                element.annotations.map { it.qualifiedName },
            )

            val spaced2d =
                cls.methods.single { it.name == "spacedNulls" }.returnType as ApiArrayType
            assertEquals(ApiNullability.PLATFORM, spaced2d.nullability)
            val spaced1d = spaced2d.componentType as ApiArrayType
            assertEquals(ApiNullability.NULLABLE, spaced1d.nullability)

            val varargs2d =
                cls.methods.single { it.name == "varargs" }.parameters.single().type as ApiArrayType
            assertTrue(varargs2d.isVarargs)
            assertEquals(
                listOf("test.arrays.B"),
                varargs2d.annotations.map { it.qualifiedName },
            )
            val varargs1d = varargs2d.componentType as ApiArrayType
            assertFalse(varargs1d.isVarargs)
            assertEquals(
                listOf("test.arrays.C"),
                varargs1d.annotations.map { it.qualifiedName },
            )
            val varargsElem = varargs1d.componentType as ApiClassType
            assertEquals("java.util.List", varargsElem.qualifiedName)
            assertEquals(
                listOf("test.arrays.A"),
                varargsElem.arguments.single().annotations.map { it.qualifiedName },
            )
        }

        verify(parsedClass)
        verify(streamedClass)
    }

    @Test
    fun `type annotations and nullability-aware toTypeString are exposed in parsed and streamed views`() {
        val signature =
            """
                // Signature format: 5.0
                package test.types {
                  public class Sample {
                    method public java.util.Map<java.lang.String?, @test.types.Range(from=0) java.lang.Integer>? mapMethod();
                    method public java.lang.String @test.types.NonEmpty []? arrayMethod();
                    method public void paramMethod(@test.types.Tag java.lang.String! value);
                  }
                }
            """
                .trimIndent()

        val input = SignatureInput.fromText("types.txt", signature)
        val codebase = SignatureReader.parse(input)
        val parsed = assertNotNull(codebase.findApiClass("test.types.Sample"))

        fun verifyClass(cls: ApiClass) {
            val mapReturn = cls.methods.single { it.name == "mapMethod" }.returnType as ApiClassType
            assertEquals(
                "java.util.Map<java.lang.String?,java.lang.Integer>?",
                mapReturn.toTypeString(
                    spaceBetweenTypeArguments = false,
                    includeNullability = true,
                ),
            )
            assertEquals(
                "java.util.Map<java.lang.String?, java.lang.Integer>?",
                mapReturn.toTypeString(
                    spaceBetweenTypeArguments = true,
                    includeNullability = true,
                ),
            )
            assertEquals(
                "java.util.Map<java.lang.String, java.lang.Integer>",
                mapReturn.toTypeString(
                    spaceBetweenTypeArguments = true,
                    includeNullability = false,
                ),
            )
            assertTrue(mapReturn.annotations.isEmpty())
            assertEquals(
                listOf("test.types.Range"),
                mapReturn.arguments[1].annotations.map { it.qualifiedName }
            )
            assertEquals(
                "0",
                mapReturn.arguments[1].annotations[0].attributeValue("from")?.toValueString()
            )

            val arrayReturn =
                cls.methods.single { it.name == "arrayMethod" }.returnType as ApiArrayType
            assertEquals(
                "java.lang.String[]?",
                arrayReturn.toTypeString(
                    spaceBetweenTypeArguments = false,
                    includeNullability = true,
                ),
            )
            assertEquals(
                listOf("test.types.NonEmpty"),
                arrayReturn.annotations.map { it.qualifiedName }
            )
            assertTrue(arrayReturn.componentType.annotations.isEmpty())

            val paramType = cls.methods.single { it.name == "paramMethod" }.parameters[0].type
            assertEquals(
                "java.lang.String!",
                paramType.toTypeString(
                    spaceBetweenTypeArguments = false,
                    includeNullability = true,
                ),
            )
        }

        verifyClass(parsed)
        SignatureReader.streamClasses(listOf(input)).use { stream ->
            verifyClass(stream.toList().single())
        }
    }

    @Test
    fun `isFileFacade and ApiClassType packageName className outerClassType work in parsed and streamed views`() {
        val signature =
            """
                // Signature format: 5.0
                package test.facade {
                  public final class ${'$'}TopLevelDeclarations {
                    method public static java.util.Map.Entry<java.lang.String, java.lang.Integer> entry();
                    method public static @test.facade.Tag java.lang.String annotatedTopLevel();
                    method public static @test.facade.Tag java.util.Map<java.lang.String, java.lang.Integer>.Entry annotatedNested();
                  }
                  public class Regular {
                    ctor public Regular();
                  }
                }
            """
                .trimIndent()

        val input = SignatureInput.fromText("facade.txt", signature)
        val codebase = SignatureReader.parse(input)

        fun verify(facade: ApiClass, regular: ApiClass) {
            assertTrue(facade.isFileFacade)
            assertFalse(regular.isFileFacade)

            val entryType = facade.methods.single { it.name == "entry" }.returnType as ApiClassType
            assertEquals("java.util.Map.Entry", entryType.qualifiedName)
            assertEquals("java.util", entryType.packageName)
            assertEquals("Entry", entryType.className)
            val mapOuter = assertNotNull(entryType.outerClassType)
            assertEquals("java.util.Map", mapOuter.qualifiedName)
            assertEquals("java.util", mapOuter.packageName)
            assertEquals("Map", mapOuter.className)
            assertNull(mapOuter.outerClassType)

            val annotatedTop =
                facade.methods.single { it.name == "annotatedTopLevel" }.returnType as ApiClassType
            assertEquals("java.lang", annotatedTop.packageName)
            assertEquals("String", annotatedTop.className)
            assertNull(annotatedTop.outerClassType)
            assertEquals(
                listOf("test.facade.Tag"),
                annotatedTop.annotations.map { it.qualifiedName }
            )

            val annotatedNested =
                facade.methods.single { it.name == "annotatedNested" }.returnType as ApiClassType
            assertEquals("java.util", annotatedNested.packageName)
            assertEquals("Entry", annotatedNested.className)
            assertEquals(
                listOf("test.facade.Tag"),
                annotatedNested.annotations.map { it.qualifiedName },
            )
            val paramOuter = assertNotNull(annotatedNested.outerClassType)
            assertEquals("java.util.Map", paramOuter.qualifiedName)
            assertEquals(2, paramOuter.arguments.size)
            assertTrue(paramOuter.annotations.isEmpty())
        }

        verify(
            assertNotNull(codebase.findApiClass("test.facade.\$TopLevelDeclarations")),
            assertNotNull(codebase.findApiClass("test.facade.Regular")),
        )
        SignatureReader.streamClasses(listOf(input)).use { stream ->
            val byName = stream.toList().associateBy { it.qualifiedName }
            verify(
                assertNotNull(byName["test.facade.\$TopLevelDeclarations"]),
                assertNotNull(byName["test.facade.Regular"]),
            )
        }
    }

    @Test
    fun `legacy string literal concatenations parse cleanly in annotations and fields`() {
        val signature =
            """
                // Signature format: 4.0
                package test.legacy {
                  public class ComposeSample {
                    method @kotlin.Deprecated(message="This is an experimental API " + "subject to change.") public void run();
                    field public static final String MESSAGE = "hello " + "world";
                  }
                }
            """
                .trimIndent()

        val codebase = SignatureReader.parse(SignatureInput.fromText("legacy.txt", signature))
        val cls = assertNotNull(codebase.findApiClass("test.legacy.ComposeSample"))
        val run = cls.methods.single { it.name == "run" }
        val deprecated = assertNotNull(run.modifiers.findAnnotation("kotlin.Deprecated"))
        assertEquals(
            "This is an experimental API subject to change.",
            deprecated.attributeValue("message")?.asString(),
        )
        val field = assertNotNull(cls.findField("MESSAGE"))
        assertEquals("hello world", field.constantValue?.asString())
    }

    @Test
    fun `SignatureParseException exposes structured detached fileLocation for parse and stream errors`() {
        val malformed =
            """
                // Signature format: 5.0
                package test.broken {
                  public class Sample {
                    method public void broken(
                  }
                }
            """
                .trimIndent()

        val parseError =
            assertFailsWith<SignatureParseException> {
                SignatureReader.parse(SignatureInput.fromText("broken.txt", malformed))
            }
        val parseLocation = assertNotNull(parseError.fileLocation)
        assertTrue(parseLocation.filename.orEmpty().endsWith("broken.txt"))
        assertTrue(parseLocation.line >= 4)
        // Verify both fileLocation and the wrapped ParseException.cause location are detached
        // snapshots rather than retaining LineMapFileLocation / backing apiText buffers.
        assertEquals("FixedFileLocation", parseLocation.javaClass.simpleName)
        val parseCause = assertNotNull(parseError.cause as? ParseException)
        val causeLocation = assertNotNull(parseCause.location)
        assertEquals("FixedFileLocation", causeLocation.javaClass.simpleName)

        val streamError =
            assertFailsWith<SignatureParseException> {
                SignatureReader.streamClasses(
                        listOf(SignatureInput.fromText("stream-broken.txt", malformed))
                    )
                    .use { it.toList() }
            }
        val streamLocation = assertNotNull(streamError.fileLocation)
        assertTrue(streamLocation.filename.orEmpty().endsWith("stream-broken.txt"))
        assertTrue(streamLocation.line >= 4)
        assertEquals("FixedFileLocation", streamLocation.javaClass.simpleName)
        val streamCause = assertNotNull(streamError.cause as? ParseException)
        assertEquals("FixedFileLocation", assertNotNull(streamCause.location).javaClass.simpleName)

        // Plain ParseException from truncated annotation attributes at EOF must be wrapped as
        // SignatureParseException rather than escaping unchecked from SignatureReader.parse.
        val truncatedAnnotation =
            """
                // Signature format: 5.0
                package test.broken {
                  public class Sample {
                    method @test.Anno(a =
            """
                .trimIndent()
        val truncatedError =
            assertFailsWith<SignatureParseException> {
                SignatureReader.parse(SignatureInput.fromText("trunc.txt", truncatedAnnotation))
            }
        assertTrue(truncatedError.cause is ParseException)
        assertFalse(truncatedError.cause is ApiParseException)

        // Location-less format specifier validation errors leave fileLocation null.
        val specifierError =
            assertFailsWith<SignatureParseException> {
                SignatureReader.parse(
                    SignatureInput.fromText("ok.txt", "package test.ok {}"),
                    SignatureParseOptions.builder()
                        .setLegacyFormatSpecifier("not-a-valid-version")
                        .build(),
                )
            }
        assertNull(specifierError.fileLocation)
    }
}
