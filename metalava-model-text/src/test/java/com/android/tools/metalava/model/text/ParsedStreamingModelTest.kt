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
import com.android.tools.metalava.api.model.ApiClassType
import com.android.tools.metalava.api.model.ApiWildcardType
import com.android.tools.metalava.api.model.isString
import com.android.tools.metalava.model.type.TypeString
import com.google.common.truth.Truth.assertThat
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Test

/** Unit tests for [ParsedSignatureType]. */
class ParsedStreamingModelTest {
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
}
