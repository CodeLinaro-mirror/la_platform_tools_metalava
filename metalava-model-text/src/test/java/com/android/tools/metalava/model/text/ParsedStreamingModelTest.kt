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

import com.android.tools.metalava.api.model.ApiArrayType
import com.android.tools.metalava.api.model.ApiClassKind
import com.android.tools.metalava.api.model.ApiClassType
import com.android.tools.metalava.api.model.ApiModifier
import com.android.tools.metalava.api.model.ApiNullability
import com.android.tools.metalava.api.model.ApiTargetLanguage
import com.android.tools.metalava.api.model.ApiWildcardType
import com.android.tools.metalava.api.model.isDeprecated
import com.android.tools.metalava.api.model.isString
import com.android.tools.metalava.api.signature.AnnotationMode
import com.android.tools.metalava.api.signature.SignatureStreamOptions
import com.android.tools.metalava.model.parser.LineMap
import com.android.tools.metalava.model.type.TypeString
import com.google.common.truth.Truth.assertThat
import java.nio.file.Path
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import org.junit.Test

/** Unit tests for [ParsedSignatureType], [ParsedClass], and [SingleClassCollector]. */
class ParsedStreamingModelTest {

    /** Parses the first class declaration in [body] using [SingleClassCollector]. */
    private fun parseSingleClass(
        body: String,
        options: SignatureStreamOptions = SignatureStreamOptions.DEFAULT,
        enclosingScope: ErasedTypeScope = ErasedTypeScope.Empty,
        kotlinNameTypeOrder: Boolean = false,
    ): ParsedClass {
        val apiText = body.trimIndent()
        val lineMap = LineMap.create(apiText)
        val path = Path.of("test.txt")
        val collector = SingleClassCollector(path, lineMap, options)
        val parser =
            SingleSignatureFileParser(collector, path, apiText, lineMap, kotlinNameTypeOrder)
        assertNotNull(parser.parseNextHeader())
        val stub =
            ParsedPackageStub(
                collector.currentPackageName,
                collector.currentPackageModifiers,
                collector.currentPackageLocation,
            )
        collector.prepareForBody(stub, enclosingScope)
        parser.parseClassBody()
        return checkNotNull(collector.completedClass)
    }

    @Test
    fun `ParsedSignatureType lazily classifies arrays, varargs, wildcards, classes, primitives, and type vars`() {
        val scope =
            ErasedTypeScope.Empty.extend(
                listOf(
                    ParsedTypeParameter(
                        "T",
                        isReified = false,
                        bounds = listOf(TypeString("Number", 0))
                    ),
                ),
                STREAMING_TYPE_RESOLVER,
            )

        val mapType =
            assertIs<ApiClassType>(
                ParsedSignatureType.create(
                    "java.util.Map<String, ? extends java.util.List<? super T>>",
                    scope,
                )
            )
        assertEquals("java.util.Map", mapType.qualifiedName)
        assertEquals("Ljava/util/Map;", mapType.jvmDescriptor)
        assertEquals(
            "java.util.Map<java.lang.String,? extends java.util.List<? super T>>",
            mapType.toTypeString(false),
        )
        assertEquals(
            "java.util.Map<java.lang.String, ? extends java.util.List<? super T>>",
            mapType.toTypeString(true),
        )
        assertEquals(2, mapType.arguments.size)
        assertTrue(mapType.arguments[0].isString())
        val wildcard = assertIs<ApiWildcardType>(mapType.arguments[1])
        assertNull(wildcard.superBound)
        assertFailsWith<IllegalStateException> { wildcard.jvmDescriptor }
        val listType = assertIs<ApiClassType>(assertNotNull(wildcard.extendsBound))
        assertEquals("java.util.List", listType.qualifiedName)
        val innerWildcard = assertIs<ApiWildcardType>(listType.arguments.single())
        assertEquals("java.lang.Object", innerWildcard.extendsBound?.toTypeString())
        val typeVar = assertNotNull(innerWildcard.superBound)
        assertFalse(typeVar is ApiClassType)
        assertEquals("T", typeVar.toTypeString())
        assertEquals("java.lang.Number", typeVar.toErasedTypeString())
        assertEquals("Ljava/lang/Number;", typeVar.jvmDescriptor)

        // Unbounded wildcard also carries an implicit `java.lang.Object` upper bound.
        val unboundedWildcard = assertIs<ApiWildcardType>(ParsedSignatureType.create("?", scope))
        assertEquals("java.lang.Object", unboundedWildcard.extendsBound?.toTypeString())
        assertNull(unboundedWildcard.superBound)

        // Nested class with parameterized outer class returns only innermost type arguments.
        val entryType =
            assertIs<ApiClassType>(
                ParsedSignatureType.create("java.util.Map<String, Integer>.Entry", scope)
            )
        assertEquals("java.util.Map.Entry", entryType.qualifiedName)
        assertThat(entryType.arguments).isEmpty()

        // Hyphenated/mangled class names split array dimensions and generic arguments properly.
        val hyphenArray =
            assertIs<ApiArrayType>(ParsedSignatureType.create("test.pkg.-Foo-Bar[]", scope))
        assertFalse(hyphenArray.isVarargs)
        assertEquals("[Ltest/pkg/-Foo-Bar;", hyphenArray.jvmDescriptor)
        assertEquals(
            "test.pkg.-Foo-Bar",
            assertIs<ApiClassType>(hyphenArray.componentType).qualifiedName
        )
        val hyphenGeneric =
            assertIs<ApiClassType>(ParsedSignatureType.create("test.pkg.-Foo-Bar<String>", scope))
        assertEquals("test.pkg.-Foo-Bar", hyphenGeneric.qualifiedName)
        assertTrue(hyphenGeneric.arguments.single().isString())

        // Annotated multi-dimensional array and varargs peel one dimension at a time.
        val multiArray =
            assertIs<ApiArrayType>(
                ParsedSignatureType.create("String @Anno(v=\"[]\") [] @Other []...", scope)
            )
        assertTrue(multiArray.isVarargs)
        assertEquals("[[[Ljava/lang/String;", multiArray.jvmDescriptor)
        assertEquals("java.lang.String[][][]", multiArray.toErasedTypeString())
        val midArray = assertIs<ApiArrayType>(multiArray.componentType)
        assertFalse(midArray.isVarargs)
        val innerArray = assertIs<ApiArrayType>(midArray.componentType)
        assertFalse(innerArray.isVarargs)
        assertTrue(innerArray.componentType.isString())

        // Kotlin `vararg` keyword on a non-ellipsis type synthesizes the varargs array dimension.
        val kotlinVararg =
            assertIs<ApiArrayType>(
                ParsedSignatureType.create("String?", scope, isVarargsModifier = true)
            )
        assertTrue(kotlinVararg.isVarargs)
        assertEquals("java.lang.String...", kotlinVararg.toTypeString())
        assertEquals("java.lang.String[]", kotlinVararg.toErasedTypeString())
        assertEquals("[Ljava/lang/String;", kotlinVararg.jvmDescriptor)
        assertTrue(kotlinVararg.componentType.isString())

        // Kotlin `vararg` on an array element type adds one outer varargs dimension.
        val kotlinArrayVararg =
            assertIs<ApiArrayType>(
                ParsedSignatureType.create("String[]", scope, isVarargsModifier = true)
            )
        assertTrue(kotlinArrayVararg.isVarargs)
        assertEquals("java.lang.String[]...", kotlinArrayVararg.toTypeString())
        assertEquals("java.lang.String[][]", kotlinArrayVararg.toErasedTypeString())
        assertEquals("[[Ljava/lang/String;", kotlinArrayVararg.jvmDescriptor)
        val kotlinArrayComponent = assertIs<ApiArrayType>(kotlinArrayVararg.componentType)
        assertFalse(kotlinArrayComponent.isVarargs)
        assertTrue(kotlinArrayComponent.componentType.isString())
    }

    @Test
    fun `SingleClassCollector honors AnnotationMode NONE, FILTERED, and ALL while tracking Deprecated and ForRemoval`() {
        val signature =
            """
                package test.pkg {
                  @Deprecated @ForRemoval @FlaggedApi("test.flag") @Other(a = (1)) public class Sample {
                    method @java.lang.Deprecated @FlaggedApi("test.m") public void work();
                  }
                }
            """

        val none =
            parseSingleClass(
                signature,
                SignatureStreamOptions.builder().setAnnotationMode(AnnotationMode.NONE).build(),
            )
        assertThat(none.modifiers.annotations).isEmpty()
        assertTrue(none.modifiers.isDeprecated)
        assertTrue(none.header.isForRemoval)
        assertThat(none.methods.single().modifiers.annotations).isEmpty()
        assertTrue(none.methods.single().modifiers.isDeprecated)

        val filtered =
            parseSingleClass(
                signature,
                SignatureStreamOptions.builder()
                    .setAnnotationMode(
                        AnnotationMode.filtered { it == "android.annotation.FlaggedApi" }
                    )
                    .build(),
            )
        assertThat(filtered.modifiers.annotations.map { it.qualifiedName })
            .containsExactly("android.annotation.FlaggedApi")
        assertEquals(
            "test.flag",
            filtered.modifiers
                .findAnnotation("android.annotation.FlaggedApi")
                ?.attributeValue("value")
                ?.asString(),
        )
        assertTrue(filtered.modifiers.isDeprecated)
        assertTrue(filtered.header.isForRemoval)
        assertTrue(filtered.methods.single().modifiers.isDeprecated)

        val all = parseSingleClass(signature, SignatureStreamOptions.DEFAULT)
        assertThat(all.modifiers.annotations.map { it.qualifiedName })
            .containsExactly(
                "java.lang.Deprecated",
                "android.annotation.FlaggedApi",
                "androidx.annotation.Other",
            )
        assertTrue(all.modifiers.isDeprecated)
        assertTrue(all.header.isForRemoval)
    }

    @Test
    fun `SingleClassCollector normalizes implicit modifiers, supertypes, constants, enum methods, and target languages`() {
        val iface =
            parseSingleClass(
                """
                    package test.pkg {
                      public interface MyIface {
                        method public void implAbstract();
                        method public default void hasDefault();
                        method public static void isStatic();
                        method @KotlinOnly public void kotlinOnly();
                      }
                    }
                """,
                SignatureStreamOptions.builder()
                    .setRequiredTargetLanguage(ApiTargetLanguage.BYTECODE)
                    .build(),
            )
        assertNull(iface.superClassType)
        assertNull(iface.superClass)
        assertEquals(
            ApiNullability.NONNULL,
            ParsedSignatureType.create("int", ErasedTypeScope.Empty).nullability,
        )
        assertEquals(
            ApiNullability.NONNULL,
            ParsedSignatureType.create(
                    "@androidx.annotation.IntRange(from=0) int",
                    ErasedTypeScope.Empty,
                )
                .nullability,
        )
        assertEquals(
            ApiNullability.NULLABLE,
            ParsedSignatureType.create("java.lang.String?", ErasedTypeScope.Empty).nullability,
        )
        assertEquals(
            ApiNullability.PLATFORM,
            ParsedSignatureType.create("java.lang.String!", ErasedTypeScope.Empty).nullability,
        )
        assertEquals(
            ApiNullability.UNDEFINED,
            ParsedSignatureType.create("java.lang.String", ErasedTypeScope.Empty).nullability,
        )
        assertEquals(
            ApiNullability.UNDEFINED,
            ParsedSignatureType.create("java.util.List<String?>", ErasedTypeScope.Empty)
                .nullability,
        )
        assertEquals(
            ApiNullability.NULLABLE,
            (ParsedSignatureType.create("java.util.List<String?>", ErasedTypeScope.Empty)
                    as ApiClassType)
                .arguments
                .single()
                .nullability,
        )
        assertEquals(
            ApiNullability.UNDEFINED,
            ParsedSignatureType.create("String?[]", ErasedTypeScope.Empty).nullability,
        )
        assertEquals(
            ApiNullability.NULLABLE,
            (ParsedSignatureType.create("String?[]", ErasedTypeScope.Empty) as ApiArrayType)
                .componentType
                .nullability,
        )
        assertEquals(
            ApiNullability.UNDEFINED,
            ParsedSignatureType.create("? extends String?", ErasedTypeScope.Empty).nullability,
        )
        val kotlinVarargNullable =
            ParsedSignatureType.create(
                "String?",
                ErasedTypeScope.Empty,
                isVarargsModifier = true,
            ) as ApiArrayType
        assertEquals(ApiNullability.UNDEFINED, kotlinVarargNullable.nullability)
        assertEquals(ApiNullability.NULLABLE, kotlinVarargNullable.componentType.nullability)
        assertNull(iface.containingClass)
        assertSame(iface.containingPackage, iface.parent)
        assertThat(iface.containingPackage.allClasses).isEmpty()
        assertThat(iface.containingPackage.allTypeAliases).isEmpty()
        assertTrue(iface.modifiers.hasModifier(ApiModifier.ABSTRACT))
        assertThat(iface.methods.map { it.name })
            .containsExactly("implAbstract", "hasDefault", "isStatic")
        assertTrue(iface.methods[0].modifiers.hasModifier(ApiModifier.ABSTRACT))
        assertFalse(iface.methods[1].modifiers.hasModifier(ApiModifier.ABSTRACT))
        assertTrue(iface.methods[1].modifiers.hasModifier(ApiModifier.DEFAULT))
        assertFalse(iface.methods[2].modifiers.hasModifier(ApiModifier.ABSTRACT))

        val box =
            parseSingleClass(
                """
                    package test.pkg {
                      public class Box<T extends java.lang.CharSequence, U> {
                        ctor public <C extends java.lang.Number> Box(C value);
                        method public inline <reified R> R cast(Object value);
                      }
                    }
                """
            )
        assertEquals(listOf("T", "U"), box.typeParameters.map { it.name })
        assertEquals(
            listOf("java.lang.CharSequence"),
            box.typeParameters[0].typeBounds.map { it.toErasedTypeString() },
        )
        assertEquals(
            listOf("java.lang.Object"),
            box.typeParameters[1].typeBounds.map { it.toErasedTypeString() },
        )
        assertFalse(box.typeParameters[0].isReified)
        val ctorParam = box.constructors.single().typeParameters.single()
        assertEquals("C", ctorParam.name)
        assertEquals(
            listOf("java.lang.Number"),
            ctorParam.typeBounds.map { it.toErasedTypeString() },
        )
        assertFalse(ctorParam.isReified)
        val castParam = box.methods.single().typeParameters.single()
        assertEquals("R", castParam.name)
        assertTrue(castParam.isReified)
        assertEquals(
            setOf(ApiTargetLanguage.KOTLIN, ApiTargetLanguage.JAVA, ApiTargetLanguage.BYTECODE),
            box.methods.single().supportedTargetLanguages,
        )
        val restricted =
            parseSingleClass(
                """
                    package test.pkg {
                      public class Restricted {
                        method @InaccessibleFromKotlin public void javaOnly();
                      }
                    }
                """
            )
        assertEquals(
            setOf(ApiTargetLanguage.JAVA, ApiTargetLanguage.BYTECODE),
            restricted.methods.single().supportedTargetLanguages,
        )
        assertTrue(box.permitTypes.isEmpty())

        val sealedShape =
            parseSingleClass(
                """
                    package test.pkg {
                      public sealed class Shape permits test.pkg.Zebra test.pkg.Alpha {
                      }
                    }
                """
            )
        assertEquals(
            listOf("test.pkg.Alpha", "test.pkg.Zebra"),
            sealedShape.permitTypes.map { it.qualifiedName },
        )

        val anno =
            parseSingleClass(
                """
                    package test.pkg {
                      public @interface MyAnno {
                        method public abstract String label() default "abc";
                        method public abstract String value();
                      }
                    }
                """
            )
        assertNull(anno.superClassType)
        assertNull(anno.methods.single { it.name == "label" }.defaultValue)
        assertThat(anno.interfaceTypes.map { it.qualifiedName })
            .containsExactly("java.lang.annotation.Annotation")

        val enumSig =
            """
                package test.pkg {
                  public enum Color {
                    method public static test.pkg.Color valueOf(String);
                    method public static test.pkg.Color[] values();
                    method public static kotlin.enums.EnumEntries<test.pkg.Color> getEntries();
                    method public int code();
                    enum_constant public static final test.pkg.Color RED;
                  }
                }
            """
        val enumSkipped = parseSingleClass(enumSig)
        assertEquals(ApiClassKind.ENUM, enumSkipped.kind)
        assertEquals("java.lang.Enum<test.pkg.Color>", enumSkipped.superClassType?.toTypeString())
        assertEquals("java.lang.Enum", enumSkipped.superClassType?.qualifiedName)
        assertThat(enumSkipped.methods.map { it.name }).containsExactly("code")
        assertTrue(enumSkipped.fields.single().isEnumConstant)

        val constants =
            parseSingleClass(
                """
                    package test.pkg {
                      public class Constants {
                        field public static final byte B = 7;
                        field public static final short S = 9;
                        field public static final int NEG = 0xffffffff;
                        field public static final double NAN = (0.0/0.0);
                        field public static final char CH = 'z';
                        field public static final boolean FLAG = true;
                        field public static final String TEXT = "hi\n";
                        field public static final String NULL_STR = null;
                        field public int NON_CONST = 5;
                      }
                    }
                """
            )
        assertEquals("java.lang.Object", constants.superClassType?.qualifiedName)
        assertEquals(
            7.toByte(),
            constants.findField("B")?.constantValue?.asLiteralValue()?.underlyingValue
        )
        assertEquals(
            9.toShort(),
            constants.findField("S")?.constantValue?.asLiteralValue()?.underlyingValue
        )
        assertEquals(-1, constants.findField("NEG")?.constantValue?.asInt())
        assertTrue(
            (constants.findField("NAN")?.constantValue?.asLiteralValue()?.underlyingValue as Double)
                .isNaN()
        )
        assertEquals(
            'z',
            constants.findField("CH")?.constantValue?.asLiteralValue()?.underlyingValue
        )
        assertEquals(true, constants.findField("FLAG")?.constantValue?.asBoolean())
        assertEquals("hi\n", constants.findField("TEXT")?.constantValue?.asString())
        assertNull(constants.findField("NULL_STR")?.constantValue)
        assertNull(constants.findField("NON_CONST")?.constantValue)
    }

    @Test
    fun `SingleClassCollector fails fast on unclosed annotation arguments in NONE and FILTERED modes`() {
        val bad = "package test.pkg { @Anno(1 public class Broken {} }"
        for (mode in
            listOf(
                AnnotationMode.NONE,
                AnnotationMode.filtered { false },
                AnnotationMode.filtered { true },
            )) {
            assertFailsWith<ApiParseException> {
                parseSingleClass(
                    bad,
                    SignatureStreamOptions.builder().setAnnotationMode(mode).build(),
                )
            }
        }
    }

    @Test
    fun `SingleClassCollector handles spaced Deprecated, marker, and hyphenated filtered annotations`() {
        val signature =
            """
                package test.pkg {
                  @Deprecated(forRemoval = true, since = "35") @pkg.Marker @pkg.-MyAnno(1) @pkg.MyAnno(foo-bar = 2) public class Sample {
                    method @java . lang . Deprecated public void spaced();
                  }
                }
            """

        val none =
            parseSingleClass(
                signature,
                SignatureStreamOptions.builder().setAnnotationMode(AnnotationMode.NONE).build(),
            )
        assertTrue(none.modifiers.isDeprecated)
        assertTrue(none.methods.single().modifiers.isDeprecated)

        val filtered =
            parseSingleClass(
                signature,
                SignatureStreamOptions.builder()
                    .setAnnotationMode(
                        AnnotationMode.filtered {
                            it == "pkg.Marker" || it == "pkg.-MyAnno" || it == "pkg.MyAnno"
                        }
                    )
                    .build(),
            )
        assertTrue(filtered.modifiers.isDeprecated)
        assertTrue(filtered.methods.single().modifiers.isDeprecated)
        assertThat(filtered.modifiers.annotations.map { it.qualifiedName })
            .containsExactly("pkg.Marker", "pkg.-MyAnno", "pkg.MyAnno")
        assertEquals(
            1,
            filtered.modifiers.findAnnotation("pkg.-MyAnno")?.attributeValue("value")?.asInt()
        )
        assertEquals(
            2,
            filtered.modifiers.findAnnotation("pkg.MyAnno")?.attributeValue("foo-bar")?.asInt()
        )
    }

    @Test
    fun `SingleClassCollector resolves nested enum supertype, varargs modifier, generic valueOf, non-constant fields, and itemDescriptions`() {
        val nestedEnum =
            parseSingleClass(
                """
                    package test.pkg {
                      public enum Outer.Color {
                        method public static test.pkg.Outer.Color valueOf(String);
                        method public static <T extends String> test.pkg.Outer.Color valueOf(T);
                        enum_constant public static final test.pkg.Outer.Color RED;
                      }
                    }
                """
            )
        val enumSuper = assertNotNull(nestedEnum.superClassType)
        assertEquals("java.lang.Enum<test.pkg.Outer.Color>", enumSuper.toTypeString())
        assertEquals("Ltest/pkg/Outer\$Color;", enumSuper.arguments.single().jvmDescriptor)
        assertThat(nestedEnum.methods.map { it.name }).containsExactly("valueOf")
        assertTrue(nestedEnum.methods.single().hasTypeParameters)
        assertEquals("class test.pkg.Outer.Color", nestedEnum.itemDescription)
        assertEquals("package test.pkg", nestedEnum.containingPackage.itemDescription)
        assertEquals(
            "package <root>",
            ParsedPackageStub("", nestedEnum.containingPackage.modifiers).itemDescription,
        )
        assertEquals(
            "enum constant test.pkg.Outer.Color.RED",
            nestedEnum.fields.single().itemDescription
        )

        val cls =
            parseSingleClass(
                """
                    package test.pkg {
                      public class Widget {
                        ctor public Widget(String... tags);
                        method public void draw(int x, String label);
                        field public static final Object OBJ = "hello";
                        field public static final Integer BOXED = 42;
                      }
                    }
                """
            )
        val ctor = cls.constructors.single()
        val method = cls.methods.single()
        val field = cls.fields.first()
        assertTrue(ctor.parameters.single().modifiers.hasModifier(ApiModifier.VARARG))
        assertEquals("constructor test.pkg.Widget(java.lang.String...)", ctor.itemDescription)
        assertEquals(
            "parameter tags in test.pkg.Widget(java.lang.String... tags)",
            ctor.parameters.single().itemDescription,
        )
        assertEquals(
            "method test.pkg.Widget.draw(int,String)",
            method.itemDescription,
        )
        assertEquals(
            "parameter label in test.pkg.Widget.draw(int x, String label)",
            method.parameters[1].itemDescription,
        )
        assertEquals("field test.pkg.Widget.OBJ", cls.findField("OBJ")?.itemDescription)
        assertNull(cls.findField("OBJ")?.constantValue)
        assertNull(cls.findField("BOXED")?.constantValue)
        assertFailsWith<IllegalStateException> { ctor.bindContainingClass(cls) }
        assertFailsWith<IllegalStateException> { method.bindContainingClass(cls) }
        assertFailsWith<IllegalStateException> { field.bindContainingClass(cls) }
        assertFailsWith<IllegalStateException> { ctor.parameters.single().bindOwner(ctor) }
    }

    @Test
    fun `SingleClassCollector resolves detached FileLocations`() {
        val methods = (1..20).joinToString("\n") { "    method public void m$it(String a, int b);" }
        val signature =
            """
                package test.pkg {
                  public class Large {
                $methods
                  }
                }
            """
                .trimIndent()
        val lineMap = LineMap.create(signature)
        val path = Path.of("large.txt")
        val collector = SingleClassCollector(path, lineMap, SignatureStreamOptions.DEFAULT)
        val parser =
            SingleSignatureFileParser(
                collector,
                path,
                signature,
                lineMap,
                kotlinNameTypeOrder = false,
            )
        assertNotNull(parser.parseNextHeader())
        val stub =
            ParsedPackageStub(
                collector.currentPackageName,
                collector.currentPackageModifiers,
                collector.currentPackageLocation,
            )
        collector.prepareForBody(stub, ErasedTypeScope.Empty)
        parser.parseClassBody()
        val completed = checkNotNull(collector.completedClass)

        assertEquals(1, collector.currentPackageLocation.line)
        assertEquals(2, completed.header.fileLocation.line)
    }

    @Test
    fun `ParsedClass selfClassType preserves root-package names and drops outer args when static`() {
        val sample = parseSingleClass("package test.pkg {\n  public class Seed {}\n}")
        val sampleStatic = parseSingleClass("package test.pkg {\n  public static class Seed {}\n}")
        val rootStub = ParsedPackageStub("", sample.containingPackage.modifiers)
        val typeParams =
            listOf(
                ParsedTypeParameter("A", isReified = false, bounds = emptyList()),
                ParsedTypeParameter("B", isReified = false, bounds = emptyList()),
            )
        val scope = ErasedTypeScope.Empty.extend(typeParams, STREAMING_TYPE_RESOLVER)
        val header =
            ParsedClassHeader(
                packageName = "",
                fullName = "Outer.Pair",
                classKind = sample.header.classKind,
                modifiers = sample.header.modifiers,
                targetLanguages = sample.header.targetLanguages,
                fileLocation = sample.header.fileLocation,
                typeParameters = typeParams,
                explicitSuperClassTypeString = null,
                explicitInterfaceTypeStrings = emptyList(),
                isForRemoval = false,
                packageStub = rootStub,
            )
        val cls = ParsedClass(header, scope, emptyList(), emptyList(), emptyList())
        val selfType = cls.selfClassType
        assertEquals("Outer.Pair", selfType.qualifiedName)
        assertEquals("", selfType.packageName)
        assertEquals("Pair", selfType.className)
        assertEquals("Outer.Pair<A,B>", selfType.toTypeString())
        assertEquals("Outer.Pair<A, B>", selfType.toTypeString(spaceBetweenTypeArguments = true))
        assertEquals("Outer.Pair", selfType.toErasedTypeString())
        assertEquals("Outer.Pair<A,B>", selfType.toSimpleTypeString())
        assertEquals("Outer.Pair<A,B>", selfType.toString())
        assertEquals("LOuter\$Pair;", selfType.jvmDescriptor)
        assertThat(selfType.arguments.map { it.toTypeString() }).containsExactly("A", "B").inOrder()
        val selfOuter = assertNotNull(selfType.outerClassType)
        assertEquals("Outer", selfOuter.qualifiedName)
        assertEquals("", selfOuter.packageName)
        assertEquals("Outer", selfOuter.className)
        assertEquals("LOuter;", selfOuter.jvmDescriptor)
        assertNull(selfOuter.outerClassType)
        assertThat(selfOuter.arguments).isEmpty()

        val outerScope =
            ErasedTypeScope.Empty.extend(
                listOf(ParsedTypeParameter("T", isReified = false, bounds = emptyList())),
                STREAMING_TYPE_RESOLVER,
            )
        val nonStaticScope = outerScope.extend(typeParams, STREAMING_TYPE_RESOLVER)
        val merger = ParsedClassMerger(allowClassModifierChanges = true)

        val nonStaticClass =
            ParsedClass(
                header.copy(selfTypeString = "Outer<T>.Pair<A, B>"),
                nonStaticScope,
                emptyList(),
                emptyList(),
                emptyList(),
            )
        val staticClass =
            ParsedClass(
                header.copy(modifiers = sampleStatic.header.modifiers, selfTypeString = null),
                scope,
                emptyList(),
                emptyList(),
                emptyList(),
            )
        val mergedToStatic = merger.merge(narrower = nonStaticClass, wider = staticClass)
        assertNull(mergedToStatic.header.selfTypeString)
        assertEquals("Outer.Pair<A,B>", mergedToStatic.selfClassType.toTypeString())
        assertEquals("Outer.Pair<A,B>", mergedToStatic.selfClassType.toString())
        assertFalse(mergedToStatic.typeScope.contains("T"))
        assertTrue(mergedToStatic.typeScope.contains("A"))

        val nonStaticWider =
            ParsedClass(
                header.copy(
                    selfTypeString = "Outer<T>.Pair<A, B>",
                    explicitSuperClassTypeString = "test.pkg.Base<T>",
                ),
                nonStaticScope,
                emptyList(),
                emptyList(),
                emptyList(),
            )
        val mergedToNonStatic = merger.merge(narrower = staticClass, wider = nonStaticWider)
        assertEquals("Outer<T>.Pair<A, B>", mergedToNonStatic.header.selfTypeString)
        assertEquals("Outer<T>.Pair<A,B>", mergedToNonStatic.selfClassType.toTypeString())
        assertEquals("", mergedToNonStatic.selfClassType.packageName)
        val nonStaticOuter = assertNotNull(mergedToNonStatic.selfClassType.outerClassType)
        assertEquals("Outer", nonStaticOuter.qualifiedName)
        assertEquals("", nonStaticOuter.packageName)
        assertEquals("Outer", nonStaticOuter.className)
        assertEquals("LOuter;", nonStaticOuter.jvmDescriptor)
        assertEquals("Outer<T>", nonStaticOuter.toTypeString())
        assertThat(nonStaticOuter.arguments.map { it.toTypeString() }).containsExactly("T")
        assertNull(nonStaticOuter.outerClassType)
        assertTrue(mergedToNonStatic.typeScope.contains("T"))
        assertTrue(mergedToNonStatic.typeScope.contains("A"))
        assertEquals("test.pkg.Base<T>", mergedToNonStatic.superClassType?.toTypeString())
    }

    @Test
    fun `ParsedStreamingModel exposes detached fileLocation on package, header, class, members, and parameters`() {
        val parsed =
            parseSingleClass(
                """
                    package test.pkg {
                      public class Located {
                        ctor public Located(String arg);
                        method public void work(int value);
                        field public static final int COUNT = 1;
                      }
                    }
                """
            )

        assertEquals("test.txt", parsed.containingPackage.fileLocation.filename)
        assertEquals(1, parsed.containingPackage.fileLocation.line)

        assertEquals("test.txt", parsed.header.fileLocation.filename)
        assertEquals(2, parsed.header.fileLocation.line)
        assertSame(parsed.header.fileLocation, parsed.fileLocation)

        val ctor = parsed.constructors.single()
        assertEquals("test.txt", ctor.fileLocation.filename)
        assertEquals(3, ctor.fileLocation.line)
        assertEquals(3, ctor.parameters.single().fileLocation.line)
        assertEquals(3, ctor.copyUnbound().fileLocation.line)

        val method = parsed.methods.single()
        assertEquals("test.txt", method.fileLocation.filename)
        assertEquals(4, method.fileLocation.line)
        assertEquals(4, method.parameters.single().fileLocation.line)
        assertEquals(4, method.copyUnbound().fileLocation.line)

        val field = parsed.fields.single()
        assertEquals("test.txt", field.fileLocation.filename)
        assertEquals(5, field.fileLocation.line)
        assertEquals(5, field.copyUnbound().fileLocation.line)
    }
}
