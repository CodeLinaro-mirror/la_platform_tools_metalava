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

package com.android.tools.metalava.model.text

import com.android.tools.metalava.model.ClassKind
import com.android.tools.metalava.model.MutableModifierList
import com.android.tools.metalava.model.SourcePosition
import com.android.tools.metalava.model.TargetLanguage
import com.android.tools.metalava.model.VisibilityLevel
import com.android.tools.metalava.model.createMutableModifiers
import com.android.tools.metalava.model.parser.LineMap
import com.android.tools.metalava.model.parser.TokenStream
import com.android.tools.metalava.model.type.TypeString
import com.google.common.truth.Truth.assertThat
import java.nio.file.Path
import kotlin.test.assertFailsWith
import org.junit.Test

class SingleSignatureFileParserTest : BaseTextCodebaseTest() {

    @Test
    fun testTypeParameterNames() {
        runSignatureTest(
            signature(
                """
                    // Signature format: 2.0
                    package test.pkg {
                        public class Foo<X, DEF extends X, T extends java.lang.Comparable<? super T>, U extends java.util.List<java.lang.Number> & java.util.RandomAccess> {
                        }
                    }
                """
            ),
        ) {
            val typeParams = codebase.assertClass("test.pkg.Foo").typeParameterList
            assertThat(typeParams.map { it.name }).containsExactly("X", "DEF", "T", "U").inOrder()
            assertThat(typeParams[0].typeBounds.map { it.toTypeString() })
                .containsExactly("java.lang.Object")
            assertThat(typeParams[1].typeBounds.map { it.toTypeString() }).containsExactly("X")
            assertThat(typeParams[2].typeBounds.map { it.toTypeString() })
                .containsExactly("java.lang.Comparable<? super T>")
            assertThat(typeParams[3].typeBounds.map { it.toTypeString() })
                .containsExactly("java.util.List<java.lang.Number>", "java.util.RandomAccess")
                .inOrder()
        }
    }

    @Test
    fun `pull parser supports skipClassBody across braces in literals, comments, and annotations`() {
        val text =
            """
                package empty.pkg {
                }
                package test.pkg {
                  public class Skipped {
                    field public static final String CLOSING_BRACE = "} not end {";
                    field public static final char CHAR_BRACE = '}';
                    // comment with } and {
                    method @Anno(values = {"a", "}", "b"}) public void noisy();
                    ${(1..60).joinToString("\n    ") { "field public static final int F$it = $it;" }}
                  }
                  public class Kept {
                    method public void keepMe();
                  }
                  public typealias Alias = String;
                }
            """
                .trimIndent()

        val events = mutableListOf<String>()
        val consumer = recordingConsumer(events)

        val parser =
            SingleSignatureFileParser(
                consumer = consumer,
                path = Path.of("test.txt"),
                apiText = text,
                lineMap = LineMap.create(text),
                kotlinNameTypeOrder = false,
            )

        assertFailsWith<IllegalStateException> { parser.parseClassBody() }
        assertFailsWith<IllegalStateException> { parser.skipClassBody() }

        val firstKey = parser.parseNextHeader()
        assertThat(firstKey).isEqualTo(DeclarationKey("test.pkg", false, "Skipped"))
        assertThat(parser.hasPendingBody).isTrue()
        assertFailsWith<IllegalStateException> { parser.parseNextHeader() }
        parser.skipClassBody()
        assertThat(parser.hasPendingBody).isFalse()

        val secondKey = parser.parseNextHeader()
        assertThat(secondKey).isEqualTo(DeclarationKey("test.pkg", false, "Kept"))
        assertThat(parser.hasPendingBody).isTrue()
        parser.parseClassBody()
        assertThat(parser.hasPendingBody).isFalse()

        val thirdKey = parser.parseNextHeader()
        assertThat(thirdKey).isEqualTo(DeclarationKey("test.pkg", true, "Alias"))
        assertThat(parser.hasPendingBody).isFalse()
        assertFailsWith<IllegalStateException> { parser.parseClassBody() }
        assertFailsWith<IllegalStateException> { parser.skipClassBody() }

        assertThat(parser.parseNextHeader()).isNull()
        assertThat(parser.parseNextHeader()).isNull()
        assertThat(events)
            .containsExactly(
                "startPackage:empty.pkg",
                "endPackage",
                "startPackage:test.pkg",
                "startClass:Skipped",
                "startClass:Kept",
                "method:keepMe",
                "endClass",
                "typealias:Alias",
                "endPackage",
            )
            .inOrder()
    }

    @Test
    fun `DeclarationKey compareTo and toString follow canonical ordering`() {
        val rootClass = DeclarationKey("", isTypeAlias = false, "Root")
        val rootAlias = DeclarationKey("", isTypeAlias = true, "RootAlias")
        val alphaA = DeclarationKey("a.pkg", isTypeAlias = false, "Alpha")
        val alphaNested = DeclarationKey("a.pkg", isTypeAlias = false, "Alpha.Inner")
        val alphaAlias = DeclarationKey("a.pkg", isTypeAlias = true, "AaaAlias")
        val betaClass = DeclarationKey("b.pkg", isTypeAlias = false, "Beta")

        val sorted =
            listOf(betaClass, alphaAlias, alphaNested, rootAlias, alphaA, rootClass).sorted()
        assertThat(sorted)
            .containsExactly(rootClass, rootAlias, alphaA, alphaNested, alphaAlias, betaClass)
            .inOrder()

        assertThat(rootClass.toString()).isEqualTo("Root")
        assertThat(rootAlias.toString()).isEqualTo("typealias RootAlias")
        assertThat(alphaNested.toString()).isEqualTo("a.pkg.Alpha.Inner")
        assertThat(alphaAlias.toString()).isEqualTo("typealias a.pkg.AaaAlias")
    }

    @Test
    fun `skipClassBody handles escaped quotes, record components, and fails on unbalanced EOF`() {
        val text =
            """
                package first.pkg {
                  public record Point {
                    record_component #0 x: int;
                    record_component #1 y: int;
                    field public static final String ESC = "\"}";
                    field public static final String SLASH = "\\";
                    method public void skipped();
                  }
                }
                package second.pkg {
                  public class After {
                    method public void ok();
                  }
                }
                package trailing.empty {
                }
            """
                .trimIndent()

        val events = mutableListOf<String>()
        val parser =
            SingleSignatureFileParser(
                consumer = recordingConsumer(events),
                path = Path.of("records.txt"),
                apiText = text,
                lineMap = LineMap.create(text),
                kotlinNameTypeOrder = false,
            )

        assertThat(parser.parseNextHeader()).isEqualTo(DeclarationKey("first.pkg", false, "Point"))
        assertThat(parser.hasPendingBody).isTrue()
        parser.skipClassBody()
        assertThat(parser.hasPendingBody).isFalse()

        assertThat(parser.parseNextHeader()).isEqualTo(DeclarationKey("second.pkg", false, "After"))
        parser.parseClassBody()

        assertThat(parser.parseNextHeader()).isNull()
        assertThat(events)
            .containsExactly(
                "startPackage:first.pkg",
                "startClass:Point[x,y]",
                "endPackage",
                "startPackage:second.pkg",
                "startClass:After",
                "method:ok",
                "endClass",
                "endPackage",
                "startPackage:trailing.empty",
                "endPackage",
            )
            .inOrder()

        val unbalanced =
            """
                package broken.pkg {
                  public class Unclosed {
                    method public void f();
            """
                .trimIndent()
        val brokenParser =
            SingleSignatureFileParser(
                consumer = recordingConsumer(mutableListOf()),
                path = Path.of("broken.txt"),
                apiText = unbalanced,
                lineMap = LineMap.create(unbalanced),
                kotlinNameTypeOrder = false,
            )
        assertThat(brokenParser.parseNextHeader())
            .isEqualTo(DeclarationKey("broken.pkg", false, "Unclosed"))
        assertFailsWith<ApiParseException> { brokenParser.skipClassBody() }
    }

    @Test
    fun `parseKeywordModifiers populates visibility and all modifier flags`() {
        val text =
            """
                package test.pkg {
                  public abstract sealed class SealedDefault {
                  }
                  protected sealed exhaustive class SealedExhaustive {
                  }
                  internal sealed nonexhaustive class SealedNonExhaustive {
                  }
                  private non-sealed final data value class RichClass {
                    method public static deprecated synchronized native strictfp void javaMods();
                    method public default infix operator inline suspend void kotlinMods(vararg String args);
                    field public transient volatile int state;
                  }
                  fun interface SamIface {
                  }
                }
            """
                .trimIndent()

        val classModifiers = mutableMapOf<String, MutableModifierList>()
        val methodModifiers = mutableMapOf<String, MutableModifierList>()
        val methodParams = mutableMapOf<String, List<ParsedParameter>>()
        val fieldModifiers = mutableMapOf<String, MutableModifierList>()

        parseAll(
            text = text,
            consumer =
                recordingConsumer(
                    onClass = { name, modifiers -> classModifiers[name] = modifiers },
                    onMethod = { name, modifiers, params, _ ->
                        methodModifiers[name] = modifiers
                        methodParams[name] = params
                    },
                    onField = { name, modifiers, _ -> fieldModifiers[name] = modifiers },
                ),
        )

        val sealedDefault = checkNotNull(classModifiers["SealedDefault"])
        assertThat(sealedDefault.isPublic).isTrue()
        assertThat(sealedDefault.isAbstract).isTrue()
        assertThat(sealedDefault.isSealed).isTrue()
        assertThat(sealedDefault.isExhaustive).isFalse()

        val sealedExhaustive = checkNotNull(classModifiers["SealedExhaustive"])
        assertThat(sealedExhaustive.isProtected).isTrue()
        assertThat(sealedExhaustive.isSealed).isTrue()
        assertThat(sealedExhaustive.isExhaustive).isTrue()

        val sealedNonExhaustive = checkNotNull(classModifiers["SealedNonExhaustive"])
        assertThat(sealedNonExhaustive.isInternal).isTrue()
        assertThat(sealedNonExhaustive.isSealed).isTrue()
        assertThat(sealedNonExhaustive.isExhaustive).isFalse()

        val richClass = checkNotNull(classModifiers["RichClass"])
        assertThat(richClass.isPrivate).isTrue()
        assertThat(richClass.isNonSealed).isTrue()
        assertThat(richClass.isFinal).isTrue()
        assertThat(richClass.isData).isTrue()
        assertThat(richClass.isValue).isTrue()

        val samIface = checkNotNull(classModifiers["SamIface"])
        assertThat(samIface.isPackagePrivate).isTrue()
        assertThat(samIface.isFunctional).isTrue()

        val javaMods = checkNotNull(methodModifiers["javaMods"])
        assertThat(javaMods.isPublic).isTrue()
        assertThat(javaMods.isStatic).isTrue()
        assertThat(javaMods.isDeprecated).isTrue()
        assertThat(javaMods.isSynchronized).isTrue()
        assertThat(javaMods.isNative).isTrue()
        assertThat(javaMods.isStrictFp).isTrue()

        val kotlinMods = checkNotNull(methodModifiers["kotlinMods"])
        assertThat(kotlinMods.isDefault).isTrue()
        assertThat(kotlinMods.isInfix).isTrue()
        assertThat(kotlinMods.isOperator).isTrue()
        assertThat(kotlinMods.isInline).isTrue()
        assertThat(kotlinMods.isSuspend).isTrue()
        assertThat(kotlinMods.isNative).isFalse()
        assertThat(kotlinMods.isSynchronized).isFalse()
        assertThat(kotlinMods.isStrictFp).isFalse()
        assertThat(checkNotNull(methodParams["kotlinMods"]).single().modifiers.isVarArg).isTrue()

        val stateField = checkNotNull(fieldModifiers["state"])
        assertThat(stateField.isTransient).isTrue()
        assertThat(stateField.isVolatile).isTrue()
    }

    @Test
    fun `scanValueUntilSemicolon handles nested angle brackets, parens, braces, and stray closing angles`() {
        val text =
            """
                package test.pkg {
                  public @interface Defaults {
                    method public abstract Class<?> genericClass() default java.util.List<String>.class;
                    method public abstract Class<?> nestedGenericClass() default java.util.Map<String, java.util.List<Integer>>.class;
                    method public abstract test.pkg.Inner nestedAnno() default @test.pkg.Inner(values = {"a;b", "c"}, nested = (1));
                    field public static final boolean STRAY_GT = 2 > 1;
                    field public static final int AFTER = 42;
                  }
                }
            """
                .trimIndent()

        val methodDefaults = mutableMapOf<String, String?>()
        val fieldValues = mutableMapOf<String, String?>()

        parseAll(
            text = text,
            consumer =
                recordingConsumer(
                    onMethod = { name, _, _, defaultValue -> methodDefaults[name] = defaultValue },
                    onField = { name, _, valueString -> fieldValues[name] = valueString },
                ),
        )

        assertThat(methodDefaults)
            .containsExactly(
                "genericClass",
                "java.util.List<String>.class",
                "nestedGenericClass",
                "java.util.Map<String, java.util.List<Integer>>.class",
                "nestedAnno",
                """@test.pkg.Inner(values = {"a;b", "c"}, nested = (1))""",
            )
        assertThat(fieldValues)
            .containsExactly(
                "STRAY_GT",
                "2 > 1",
                "AFTER",
                "42",
            )
    }

    @Test
    fun `parser reports ApiParseException for invalid class kind, throws syntax, and Kotlin-order names`() {
        val invalidClassKind =
            assertFailsWith<ApiParseException> {
                parseAll(
                    text =
                        """
                            package test.pkg {
                              public widget Foo {
                              }
                            }
                        """
                            .trimIndent(),
                )
            }
        assertThat(invalidClassKind.message)
            .isEqualTo(
                "test.txt:2: expected one of interface, enum, @interface, class, record, typealias; found: widget"
            )

        val missingMethodColon =
            assertFailsWith<ApiParseException> {
                parseAll(
                    text =
                        """
                            package test.pkg {
                              public class Foo {
                                method public bar() String;
                              }
                            }
                        """
                            .trimIndent(),
                    kotlinNameTypeOrder = true,
                )
            }
        assertThat(missingMethodColon.message)
            .contains("""Expecting ":" after parameter list, found String.""")

        val spaceSeparatedThrows =
            assertFailsWith<ApiParseException> {
                parseAll(
                    text =
                        """
                            package test.pkg {
                              public class Foo {
                                method public void bar() throws java.io.IOException java.lang.Exception;
                              }
                            }
                        """
                            .trimIndent(),
                )
            }
        assertThat(spaceSeparatedThrows.message).contains("Expected ',' or ';' got java")

        for (badThrows in
            listOf(
                "throws , java.io.IOException;",
                "throws java.io.IOException, , java.lang.Exception;",
            )) {
            val commaEx =
                assertFailsWith<ApiParseException> {
                    parseAll(
                        text =
                            """
                                package test.pkg {
                                  public class Foo {
                                    method public void bar() $badThrows
                                  }
                                }
                            """
                                .trimIndent(),
                    )
                }
            assertThat(commaEx.message).contains("Expected exception, got ','")
        }

        val nonIdentKotlinField =
            assertFailsWith<ApiParseException> {
                parseAll(
                    text =
                        """
                            package test.pkg {
                              public class Foo {
                                field public 123: int;
                              }
                            }
                        """
                            .trimIndent(),
                    kotlinNameTypeOrder = true,
                )
            }
        assertThat(nonIdentKotlinField.message).contains("Expected identifier: 123")

        val nonIdentKotlinParam =
            assertFailsWith<ApiParseException> {
                parseAll(
                    text =
                        """
                            package test.pkg {
                              public class Foo {
                                method public bar(123: int): void;
                              }
                            }
                        """
                            .trimIndent(),
                    kotlinNameTypeOrder = true,
                )
            }
        assertThat(nonIdentKotlinParam.message).contains("Expected identifier: 123")

        val nonIdentRecordComponent =
            assertFailsWith<ApiParseException> {
                parseAll(
                    text =
                        """
                            package test.pkg {
                              public record Point {
                                record_component #0 123: int;
                              }
                            }
                        """
                            .trimIndent(),
                )
            }
        assertThat(nonIdentRecordComponent.message).contains("Expected identifier: 123")

        val missingFieldColon =
            assertFailsWith<ApiParseException> {
                parseAll(
                    text =
                        """
                            package test.pkg {
                              public class Foo {
                                field public count int;
                              }
                            }
                        """
                            .trimIndent(),
                    kotlinNameTypeOrder = true,
                )
            }
        assertThat(missingFieldColon.message)
            .contains("""Expecting name ending with ":" but found count.""")

        val missingRecordComponentColon =
            assertFailsWith<ApiParseException> {
                parseAll(
                    text =
                        """
                            package test.pkg {
                              public record Point {
                                record_component #0 x int;
                              }
                            }
                        """
                            .trimIndent(),
                )
            }
        assertThat(missingRecordComponentColon.message)
            .contains("""Expecting name ending with ":" but found x.""")
    }

    /** Parses [text] to completion with [SingleSignatureFileParser] and [consumer]. */
    private fun parseAll(
        text: String,
        kotlinNameTypeOrder: Boolean = false,
        consumer: SignatureFileConsumer = recordingConsumer(),
    ) {
        SingleSignatureFileParser(
                consumer = consumer,
                path = Path.of("test.txt"),
                apiText = text,
                lineMap = LineMap.create(text),
                kotlinNameTypeOrder = kotlinNameTypeOrder,
            )
            .parse()
    }

    /**
     * Creates a [SignatureFileConsumer] that appends parsed declaration events to [events] and
     * invokes optional [onClass], [onMethod], and [onField] inspection hooks.
     */
    private fun recordingConsumer(
        events: MutableList<String> = mutableListOf(),
        onClass: (String, MutableModifierList) -> Unit = { _, _ -> },
        onMethod: (String, MutableModifierList, List<ParsedParameter>, String?) -> Unit =
            { _, _, _, _ ->
            },
        onField: (String, MutableModifierList, String?) -> Unit = { _, _, _ -> },
    ): SignatureFileConsumer =
        object : SignatureFileConsumer {
            override fun startFile(
                signatureFile: SignatureFile,
                path: Path,
                lineMap: LineMap,
                format: FileFormat,
            ) {}

            override fun parseModifierAnnotations(
                tokenStream: TokenStream,
                apiText: String,
                visibilityLevel: VisibilityLevel,
            ): MutableModifierList = createMutableModifiers(visibilityLevel)

            override fun startPackage(
                sourcePosition: SourcePosition,
                modifiers: MutableModifierList,
                name: String,
            ) {
                events += "startPackage:$name"
            }

            override fun endPackage() {
                events += "endPackage"
            }

            override fun consumeTypeAlias(
                sourcePosition: SourcePosition,
                modifiers: MutableModifierList,
                name: String,
                typeParameters: List<ParsedTypeParameter>,
                aliasedTypeString: TypeString,
            ) {
                events += "typealias:$name"
            }

            override fun startClass(
                sourcePosition: SourcePosition,
                modifiers: MutableModifierList,
                targetLanguages: Set<TargetLanguage>,
                classKind: ClassKind,
                fullName: String,
                typeParameters: List<ParsedTypeParameter>,
                superClassTypeString: TypeString?,
                interfaceTypeStrings: List<TypeString>,
                permitTypeStrings: List<TypeString>,
                recordComponents: List<ParsedRecordComponent>?,
            ) {
                onClass(fullName, modifiers)
                val suffix =
                    recordComponents?.let { comps -> "[${comps.joinToString(",") { it.name }}]" }
                        ?: ""
                events += "startClass:$fullName$suffix"
            }

            override fun endClass() {
                events += "endClass"
            }

            override fun consumeConstructor(
                sourcePosition: SourcePosition,
                modifiers: MutableModifierList,
                targetLanguages: Set<TargetLanguage>,
                name: String,
                typeParameters: List<ParsedTypeParameter>,
                parameters: List<ParsedParameter>,
                throwsTypeStrings: List<TypeString>,
            ) {}

            override fun consumeMethod(
                sourcePosition: SourcePosition,
                modifiers: MutableModifierList,
                targetLanguages: Set<TargetLanguage>,
                name: String,
                returnTypeString: TypeString,
                typeParameters: List<ParsedTypeParameter>,
                parameters: List<ParsedParameter>,
                throwsTypeStrings: List<TypeString>,
                defaultAnnotationMethodValue: String?,
            ) {
                onMethod(name, modifiers, parameters, defaultAnnotationMethodValue)
                events += "method:$name"
            }

            override fun consumeField(
                sourcePosition: SourcePosition,
                modifiers: MutableModifierList,
                targetLanguages: Set<TargetLanguage>,
                name: String,
                typeString: TypeString,
                valueString: String?,
                isEnumConstant: Boolean,
            ) {
                onField(name, modifiers, valueString)
                events += "field:$name"
            }

            override fun consumeProperty(
                sourcePosition: SourcePosition,
                modifiers: MutableModifierList,
                name: String,
                receiverTypeString: TypeString?,
                typeString: TypeString,
                typeParameters: List<ParsedTypeParameter>,
                contextParameters: List<ParsedParameter>,
            ) {}
        }
}
