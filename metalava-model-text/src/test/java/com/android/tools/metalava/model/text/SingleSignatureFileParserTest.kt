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
            assertThat(typeParams.map { it.name() }).containsExactly("X", "DEF", "T", "U").inOrder()
            assertThat(typeParams[0].typeBounds().map { it.toTypeString() })
                .containsExactly("java.lang.Object")
            assertThat(typeParams[1].typeBounds().map { it.toTypeString() }).containsExactly("X")
            assertThat(typeParams[2].typeBounds().map { it.toTypeString() })
                .containsExactly("java.lang.Comparable<? super T>")
            assertThat(typeParams[3].typeBounds().map { it.toTypeString() })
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

    /** Creates a [SignatureFileConsumer] that appends parsed declaration events to [events]. */
    private fun recordingConsumer(events: MutableList<String>): SignatureFileConsumer =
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
