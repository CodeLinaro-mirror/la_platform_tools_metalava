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

package com.android.tools.metalava.model

import com.android.tools.metalava.api.model.ApiAnnotation
import com.android.tools.metalava.api.model.ApiAnnotationValue
import com.android.tools.metalava.api.model.ApiArrayType
import com.android.tools.metalava.api.model.ApiArrayValue
import com.android.tools.metalava.api.model.ApiClassKind
import com.android.tools.metalava.api.model.ApiClassObjectValue
import com.android.tools.metalava.api.model.ApiClassType
import com.android.tools.metalava.api.model.ApiFieldReferenceValue
import com.android.tools.metalava.api.model.ApiLiteralValue
import com.android.tools.metalava.api.model.ApiModifier
import com.android.tools.metalava.api.model.ApiModifiers
import com.android.tools.metalava.api.model.ApiNullability
import com.android.tools.metalava.api.model.ApiTargetLanguage
import com.android.tools.metalava.api.model.ApiType
import com.android.tools.metalava.api.model.ApiValue
import com.android.tools.metalava.api.model.ApiVisibility
import com.android.tools.metalava.api.model.ApiWildcardType
import com.android.tools.metalava.api.model.isAbstract
import com.android.tools.metalava.api.model.isDeprecated
import com.android.tools.metalava.api.model.isFinal
import com.android.tools.metalava.api.model.isInternal
import com.android.tools.metalava.api.model.isProtected
import com.android.tools.metalava.api.model.isPublic
import com.android.tools.metalava.api.model.isStatic
import com.android.tools.metalava.model.type.TypeItemParser
import com.android.tools.metalava.model.value.Value
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import org.junit.Test

/** Unit tests for `:metalava-model` direct implementation of `:metalava-api-model`. */
class ApiModelImplementationTest {

    @Test
    fun `VisibilityLevel maps all entries to ApiVisibility`() {
        assertEquals(ApiVisibility.PUBLIC, VisibilityLevel.PUBLIC.toApiVisibility())
        assertEquals(ApiVisibility.PROTECTED, VisibilityLevel.PROTECTED.toApiVisibility())
        assertEquals(ApiVisibility.INTERNAL, VisibilityLevel.INTERNAL.toApiVisibility())
        assertEquals(
            ApiVisibility.PACKAGE_PRIVATE,
            VisibilityLevel.PACKAGE_PRIVATE.toApiVisibility()
        )
        assertEquals(ApiVisibility.PRIVATE, VisibilityLevel.PRIVATE.toApiVisibility())
    }

    @Test
    fun `ClassKind maps all class enum entries to ApiClassKind and null for TYPEALIAS`() {
        assertEquals(ApiClassKind.CLASS, ClassKind.CLASS.apiClassKind)
        assertEquals(ApiClassKind.INTERFACE, ClassKind.INTERFACE.apiClassKind)
        assertEquals(ApiClassKind.ENUM, ClassKind.ENUM.apiClassKind)
        assertEquals(ApiClassKind.ANNOTATION_TYPE, ClassKind.ANNOTATION_TYPE.apiClassKind)
        assertEquals(ApiClassKind.RECORD, ClassKind.RECORD.apiClassKind)
        assertNull(ClassKind.TYPEALIAS.apiClassKind)
    }

    @Test
    fun `TypeNullability maps all enum entries to ApiNullability`() {
        assertEquals(ApiNullability.NONNULL, TypeNullability.NONNULL.toApiNullability())
        assertEquals(ApiNullability.NULLABLE, TypeNullability.NULLABLE.toApiNullability())
        assertEquals(ApiNullability.PLATFORM, TypeNullability.PLATFORM.toApiNullability())
        assertEquals(ApiNullability.UNDEFINED, TypeNullability.UNDEFINED.toApiNullability())

        val parser = TypeItemParser.forValueParser(ClassResolver.RETURN_NULL)
        val stringType = parser.obtainTypeFromString("java.lang.String")
        assertEquals(ApiNullability.NONNULL, parser.obtainTypeFromString("int").nullability)
        assertEquals(
            ApiNullability.NULLABLE,
            stringType.substitute(TypeNullability.NULLABLE).nullability,
        )
        assertEquals(
            ApiNullability.PLATFORM,
            stringType.substitute(TypeNullability.PLATFORM).nullability,
        )
        assertEquals(
            ApiNullability.NONNULL,
            stringType.substitute(TypeNullability.NONNULL).nullability,
        )
        val listType =
            assertIs<ApiClassType>(parser.obtainTypeFromString("java.util.List<? extends String>"))
        assertEquals(ApiNullability.UNDEFINED, listType.arguments.single().nullability)
    }

    @Test
    fun `ModifierList directly implements ApiModifiers`() {
        val anno =
            AnnotationItem.createSingleElementAnnotation(
                AnnotationContext.DEFAULT_RESOLVE_NULL,
                "android.annotation.FlaggedApi",
                Value.createLiteralValue(null, "test.flag"),
            )!!
        val modifierList: ModifierList =
            createMutableModifiers(VisibilityLevel.PUBLIC, listOf(anno))
                .apply {
                    setStatic(true)
                    setFinal(true)
                    setAbstract(true)
                    setSynchronized(true)
                    setNative(true)
                    setTransient(true)
                    setVolatile(true)
                    setStrictFp(true)
                    setDefault(true)
                    setVarArg(true)
                    setDeprecated(true)
                    setSealed(true)
                    setNonSealed(true)
                    setConst(true)
                    setInfix(true)
                    setOperator(true)
                    setInline(true)
                    setSuspend(true)
                    setValue(true)
                    setData(true)
                    setFunctional(true)
                    setCompanion(true)
                    setExhaustive(true)
                    setExpect(true)
                    setActual(true)
                }
                .toImmutable()
        val apiModifiers: ApiModifiers = modifierList
        val allApiModifiers =
            setOf(
                ApiModifier.STATIC,
                ApiModifier.ABSTRACT,
                ApiModifier.FINAL,
                ApiModifier.SYNCHRONIZED,
                ApiModifier.NATIVE,
                ApiModifier.TRANSIENT,
                ApiModifier.VOLATILE,
                ApiModifier.STRICTFP,
                ApiModifier.DEFAULT,
                ApiModifier.VARARG,
                ApiModifier.DEPRECATED,
                ApiModifier.SEALED,
                ApiModifier.NON_SEALED,
                ApiModifier.CONST,
                ApiModifier.INFIX,
                ApiModifier.OPERATOR,
                ApiModifier.INLINE,
                ApiModifier.SUSPEND,
                ApiModifier.VALUE,
                ApiModifier.DATA,
                ApiModifier.FUN,
                ApiModifier.COMPANION,
                ApiModifier.EXHAUSTIVE,
                ApiModifier.EXPECT,
                ApiModifier.ACTUAL,
            )

        assertSame(modifierList, apiModifiers)
        assertEquals(ApiVisibility.PUBLIC, apiModifiers.visibility)
        assertTrue(apiModifiers.isPublic)
        assertFalse(apiModifiers.isProtected)
        assertFalse(apiModifiers.isInternal)
        assertTrue(apiModifiers.isStatic)
        assertTrue(apiModifiers.isFinal)
        assertTrue(apiModifiers.isAbstract)
        assertTrue(apiModifiers.isDeprecated)
        assertEquals(allApiModifiers, apiModifiers.modifiers)
        for (modifier in allApiModifiers) {
            assertTrue(apiModifiers.hasModifier(modifier), "Expected $modifier")
        }

        val foundAnno: ApiAnnotation? = apiModifiers.findAnnotation("android.annotation.FlaggedApi")
        assertSame(anno, foundAnno)
        assertEquals(listOf<ApiAnnotation>(anno), apiModifiers.annotations)
        assertNull(apiModifiers.findAnnotation("test.Missing"))
    }

    @Test
    fun `TargetLanguage maps all entries and sets to unmodifiable ApiTargetLanguage sets`() {
        assertEquals(ApiTargetLanguage.KOTLIN, TargetLanguage.KOTLIN.toApiTargetLanguage())
        assertEquals(ApiTargetLanguage.JAVA, TargetLanguage.JAVA.toApiTargetLanguage())
        assertEquals(ApiTargetLanguage.BYTECODE, TargetLanguage.BYTECODE.toApiTargetLanguage())

        val cases =
            listOf(
                TargetLanguageSet.ALL to
                    setOf(
                        ApiTargetLanguage.KOTLIN,
                        ApiTargetLanguage.JAVA,
                        ApiTargetLanguage.BYTECODE,
                    ),
                TargetLanguageSet.KOTLIN_ONLY to setOf(ApiTargetLanguage.KOTLIN),
                TargetLanguageSet.BYTECODE_ONLY to setOf(ApiTargetLanguage.BYTECODE),
                TargetLanguageSet.NOT_KOTLIN to
                    setOf(ApiTargetLanguage.JAVA, ApiTargetLanguage.BYTECODE),
                TargetLanguageSet.NOT_JAVA to
                    setOf(ApiTargetLanguage.KOTLIN, ApiTargetLanguage.BYTECODE),
                TargetLanguageSet.SOURCE to setOf(ApiTargetLanguage.KOTLIN, ApiTargetLanguage.JAVA),
                setOf(TargetLanguage.JAVA) to setOf(ApiTargetLanguage.JAVA),
                emptySet<TargetLanguage>() to emptySet(),
            )
        for ((input, expected) in cases) {
            val mapped = input.toApiTargetLanguages()
            assertEquals(expected, mapped)
            if (mapped.isEmpty()) {
                assertFalse(mapped is MutableSet<*>)
            } else {
                @Suppress("UNCHECKED_CAST") val asMutable = mapped as MutableSet<ApiTargetLanguage>
                assertFailsWith<UnsupportedOperationException> {
                    asMutable.add(ApiTargetLanguage.JAVA)
                }
            }
        }
    }

    @Test
    fun `ModifierList ApiModifiers reflects protected, internal, and unset flags`() {
        val protectedModifiers: ApiModifiers = createImmutableModifiers(VisibilityLevel.PROTECTED)

        assertEquals(ApiVisibility.PROTECTED, protectedModifiers.visibility)
        assertTrue(protectedModifiers.isProtected)
        assertFalse(protectedModifiers.isPublic)
        assertFalse(protectedModifiers.isInternal)
        assertTrue(protectedModifiers.modifiers.isEmpty())
        for (modifier in
            listOf(
                ApiModifier.STATIC,
                ApiModifier.ABSTRACT,
                ApiModifier.FINAL,
                ApiModifier.SYNCHRONIZED,
                ApiModifier.NATIVE,
                ApiModifier.TRANSIENT,
                ApiModifier.VOLATILE,
                ApiModifier.STRICTFP,
                ApiModifier.DEFAULT,
                ApiModifier.VARARG,
                ApiModifier.DEPRECATED,
                ApiModifier.SEALED,
                ApiModifier.NON_SEALED,
                ApiModifier.CONST,
                ApiModifier.INFIX,
                ApiModifier.OPERATOR,
                ApiModifier.INLINE,
                ApiModifier.SUSPEND,
                ApiModifier.VALUE,
                ApiModifier.DATA,
                ApiModifier.FUN,
                ApiModifier.COMPANION,
                ApiModifier.EXHAUSTIVE,
                ApiModifier.EXPECT,
                ApiModifier.ACTUAL,
            )) {
            assertFalse(protectedModifiers.hasModifier(modifier), "Unexpected $modifier")
        }

        val internalModifiers: ApiModifiers = createImmutableModifiers(VisibilityLevel.INTERNAL)
        assertEquals(ApiVisibility.INTERNAL, internalModifiers.visibility)
        assertTrue(internalModifiers.isInternal)
        assertFalse(internalModifiers.isPublic)
    }

    @Test
    fun `Value hierarchy directly implements ApiValue subtypes`() {
        val stringVal = Value.createLiteralValue(null, "hello")
        val apiString: ApiValue = stringVal
        assertSame(stringVal, apiString)
        assertIs<ApiLiteralValue>(apiString)
        assertEquals("hello", apiString.asString())
        assertEquals("hello", apiString.underlyingValue)
        assertSame(apiString, apiString.asLiteralValue())
        assertEquals(listOf(apiString), apiString.asFlatList())
        assertEquals("\"hello\"", apiString.toValueString())

        val intVal = Value.createLiteralValue(null, 42)
        val apiInt: ApiValue = intVal
        assertEquals(42, apiInt.asInt())
        assertNull(apiInt.asString())
        assertEquals("42", apiInt.toValueString())

        val fieldRef =
            Value.createFieldReferenceValue(
                ClassResolver.RETURN_NULL,
                "test.pkg.Colors",
                "RED",
            )
        val apiFieldRef: ApiValue = fieldRef
        assertSame(fieldRef, apiFieldRef)
        assertIs<ApiFieldReferenceValue>(apiFieldRef)
        assertEquals("test.pkg.Colors", apiFieldRef.qualifiedClassName)
        assertEquals("RED", apiFieldRef.fieldName)
        assertNull(apiFieldRef.resolve())

        val typeParser = TypeItemParser.forValueParser(ClassResolver.RETURN_NULL)
        val classObj =
            Value.createClassObjectValue(
                typeParser.obtainTypeFromString("java.lang.String"),
                "java.lang.String.class",
            )
        val apiClassObj: ApiValue = classObj
        assertSame(classObj, apiClassObj)
        assertIs<ApiClassObjectValue>(apiClassObj)
        assertEquals("java.lang.String", apiClassObj.type.toErasedTypeString())

        val nestedAnno =
            AnnotationItem.createMarkerAnnotation(
                AnnotationContext.DEFAULT_RESOLVE_NULL,
                "test.pkg.Nested",
            )!!
        val annoVal = Value.createAnnotationValue(nestedAnno)
        val apiAnnoVal: ApiValue = annoVal
        assertSame(annoVal, apiAnnoVal)
        assertIs<ApiAnnotationValue>(apiAnnoVal)
        assertSame(nestedAnno, apiAnnoVal.annotation)

        val secondStringVal = Value.createLiteralValue(null, "world")
        val arrayVal = Value.createArrayValue(listOf(stringVal, secondStringVal))
        val apiArray: ApiValue = arrayVal
        assertSame(arrayVal, apiArray)
        assertIs<ApiArrayValue>(apiArray)
        assertEquals(listOf<ApiValue>(stringVal, secondStringVal), apiArray.elements)
        assertEquals(listOf<ApiValue>(stringVal, secondStringVal), apiArray.asFlatList())
        assertNull(apiArray.asLiteralValue())
    }

    @Test
    fun `TypeItem hierarchy directly implements ApiType subtypes`() {
        val parser = TypeItemParser.forValueParser(ClassResolver.RETURN_NULL)

        val stringType: ApiType = parser.obtainTypeFromString("java.lang.String")
        assertEquals("java.lang.String", stringType.toTypeString())
        assertEquals("java.lang.String", stringType.toErasedTypeString())
        assertEquals("String", stringType.toSimpleTypeString())

        val listType = parser.obtainTypeFromString("java.util.List<? extends java.lang.String>")
        val apiListType: ApiType = listType
        assertSame(listType, apiListType)
        assertIs<ApiClassType>(apiListType)
        assertEquals("java.util.List", apiListType.qualifiedName)
        assertEquals("java.util.List", apiListType.toErasedTypeString())
        assertEquals("java.util.List<? extends java.lang.String>", apiListType.toTypeString())
        assertEquals("java.util.List<? extends java.lang.String>", apiListType.toSimpleTypeString())

        val wildcard = apiListType.arguments.single()
        assertIs<ApiWildcardType>(wildcard)
        assertEquals("java.lang.String", wildcard.extendsBound?.toErasedTypeString())
        assertNull(wildcard.superBound)

        val superListType = parser.obtainTypeFromString("java.util.List<? super java.lang.Integer>")
        val superWildcard = assertIs<ApiClassType>(superListType).arguments.single()
        assertIs<ApiWildcardType>(superWildcard)
        assertEquals("java.lang.Object", superWildcard.extendsBound?.toErasedTypeString())
        assertEquals("java.lang.Integer", superWildcard.superBound?.toErasedTypeString())

        val varargsType = parser.obtainTypeFromString("java.lang.String...")
        val apiVarargs: ApiType = varargsType
        assertSame(varargsType, apiVarargs)
        assertIs<ApiArrayType>(apiVarargs)
        assertTrue(apiVarargs.isVarargs)
        assertEquals("java.lang.String", apiVarargs.componentType.toErasedTypeString())
        assertEquals("java.lang.String[]", apiVarargs.toErasedTypeString())

        val regularArrayType = parser.obtainTypeFromString("int[]")
        val apiRegularArray = assertIs<ApiArrayType>(regularArrayType)
        assertFalse(apiRegularArray.isVarargs)
        assertEquals("int", apiRegularArray.componentType.toTypeString())
        assertEquals("[I", apiRegularArray.jvmDescriptor)
        assertEquals("I", apiRegularArray.componentType.jvmDescriptor)
        assertEquals("[Ljava/lang/String;", apiVarargs.jvmDescriptor)

        val mapType: ApiType =
            parser.obtainTypeFromString("java.util.Map<java.lang.String, java.lang.Integer>")
        assertEquals("Ljava/util/Map;", mapType.jvmDescriptor)
        assertEquals(
            "java.util.Map<java.lang.String,java.lang.Integer>",
            mapType.toTypeString(spaceBetweenTypeArguments = false),
        )
        assertEquals(
            "java.util.Map<java.lang.String, java.lang.Integer>",
            mapType.toTypeString(spaceBetweenTypeArguments = true),
        )
        assertFailsWith<IllegalStateException> { wildcard.jvmDescriptor }
    }
}
