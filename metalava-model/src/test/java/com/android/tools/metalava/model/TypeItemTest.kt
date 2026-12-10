/*
 * Copyright (C) 2018 The Android Open Source Project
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

import com.android.tools.metalava.model.testing.arrayTypeItem
import com.android.tools.metalava.model.testing.primitiveTypeForKind
import com.android.tools.metalava.model.testing.stringType
import com.android.tools.metalava.model.testing.variableTypeItem
import com.android.tools.metalava.model.testing.wildcardTypeItem
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import org.junit.Test

class TypeItemTest {
    @Test
    fun `Test ArrayTypeItem substitute`() {
        val originalModifiers = TypeModifiers.emptyNonNullModifiers
        val originalComponent = primitiveTypeForKind(PrimitiveTypeItem.Primitive.INT)
        val originalVarargs = false
        val original =
            TypeItem.createArrayType(
                originalModifiers,
                originalComponent,
                originalVarargs,
            )

        // Make sure that substituting identical modifiers returns the original.
        assertSame(original, original.substitute(modifiers = originalModifiers))

        // Make sure that substituting different modifiers returns a new copy with the new
        // modifiers.
        original.substitute(modifiers = TypeModifiers.emptyPlatformModifiers).let { substitute ->
            assertNotSame(original, substitute)
            assertEquals(TypeModifiers.emptyPlatformModifiers, substitute.modifiers)
        }

        // Make sure that substituting an identical component returns the original.
        assertSame(original, original.substitute(componentType = originalComponent))

        // Make sure that substituting a different component returns a new copy with the new
        // component.
        val longPrimitive = primitiveTypeForKind(PrimitiveTypeItem.Primitive.LONG)
        original.substitute(componentType = longPrimitive).let { substitute ->
            assertNotSame(original, substitute)
            assertEquals(longPrimitive, substitute.componentType)
        }

        // Make sure that substituting an identical isVarargs returns the original.
        assertSame(original, original.substitute(isVarargs = originalVarargs))

        // Make sure that substituting a different isVarargs returns a new copy with the new
        // isVarargs.
        original.substitute(isVarargs = !originalVarargs).let { substitute ->
            assertNotSame(original, substitute)
            assertEquals(!originalVarargs, substitute.isVarargs)
        }
    }

    @Test
    fun `Test substitute preserves isValueClassType`() {
        val newModifiers = TypeModifiers.emptyPlatformModifiers

        val primitiveType =
            primitiveTypeForKind(PrimitiveTypeItem.Primitive.INT, isValueClassType = true)
        assertEquals(true, primitiveType.substitute(modifiers = newModifiers).isValueClassType)

        val arrayType = arrayTypeItem(primitiveType, isValueClassType = true)
        assertEquals(true, arrayType.substitute(modifiers = newModifiers).isValueClassType)

        val classType = stringType(isValueClassType = true)
        assertEquals(true, classType.substitute(modifiers = newModifiers).isValueClassType)

        val lambdaType =
            TypeItem.createLambdaType(
                modifiers = TypeModifiers.emptyNonNullModifiers,
                qualifiedName = "kotlin.jvm.functions.Function0",
                arguments = emptyList(),
                outerClassType = null,
                isSuspend = false,
                receiverType = null,
                parameterTypes = emptyList(),
                returnType = primitiveTypeForKind(PrimitiveTypeItem.Primitive.VOID),
                isValueClassType = true,
            )
        assertEquals(true, lambdaType.substitute(modifiers = newModifiers).isValueClassType)

        val variableType = variableTypeItem("T", isValueClassType = true)
        assertEquals(true, variableType.substitute(modifiers = newModifiers).isValueClassType)
    }

    @Test
    fun `Test WildcardTypeItem isValueClassType throws`() {
        val wildcard = wildcardTypeItem()
        val exception = assertFailsWith<IllegalStateException> { wildcard.isValueClassType }
        assertEquals("? cannot be a value class type", exception.message)
    }

    @Test
    fun `Test shared TypeItem singletons are thread-safe to format`() {
        val sharedTypes =
            listOf(
                WellKnownTypes.JAVA_LANG_OBJECT_NON_NULL_TYPE to "java.lang.Object",
                WellKnownTypes.JAVA_LANG_OBJECT_NULLABLE_TYPE to "java.lang.Object",
                WellKnownTypes.JAVA_LANG_OBJECT_PLATFORM_TYPE to "java.lang.Object",
                WellKnownTypes.JAVA_LANG_ENUM_NON_NULL_TYPE to "java.lang.Enum",
                WellKnownTypes.JAVA_LANG_ANNOTATION_NON_NULL_TYPE to
                    "java.lang.annotation.Annotation",
                WellKnownTypes.JAVA_LANG_RECORD_NON_NULL_TYPE to "java.lang.Record",
            ) +
                PrimitiveTypeItem.Primitive.entries.map { kind ->
                    TypeItem.createPrimitiveType(TypeModifiers.emptyNonNullModifiers, kind) to
                        kind.primitiveName
                }

        val threadCount = 16
        val executor = Executors.newFixedThreadPool(threadCount)
        try {
            val sharedBarrier = CyclicBarrier(threadCount)
            val sharedFutures =
                (0 until threadCount).map {
                    executor.submit {
                        sharedBarrier.await(10, TimeUnit.SECONDS)
                        repeat(200) {
                            for ((type, expected) in sharedTypes) {
                                assertEquals(expected, type.toTypeString())
                                assertEquals(expected, type.toErasedTypeString())
                            }
                        }
                    }
                }
            for (future in sharedFutures) {
                future.get(30, TimeUnit.SECONDS)
            }

            // Also stress cold initialization of cachedDefaultType and cachedErasedType on fresh
            // DefaultTypeItem instances every iteration.
            repeat(50) { iteration ->
                val simpleName = "test.pkg.Fresh$iteration"
                val simpleType =
                    TypeItem.createClassType(
                        modifiers = TypeModifiers.emptyNonNullModifiers,
                        qualifiedName = simpleName,
                        arguments = emptyList(),
                        outerClassType = null,
                    )
                val genericName = "test.pkg.FreshBox$iteration"
                val genericType =
                    TypeItem.createClassType(
                        modifiers = TypeModifiers.emptyNonNullModifiers,
                        qualifiedName = genericName,
                        arguments = listOf(stringType()),
                        outerClassType = null,
                    )
                val barrier = CyclicBarrier(threadCount)
                val futures =
                    (0 until threadCount).map {
                        executor.submit {
                            barrier.await(10, TimeUnit.SECONDS)
                            assertEquals(simpleName, simpleType.toTypeString())
                            assertEquals(simpleName, simpleType.toErasedTypeString())
                            assertEquals(
                                "$genericName<java.lang.String>",
                                genericType.toTypeString(),
                            )
                            assertEquals(genericName, genericType.toErasedTypeString())
                        }
                    }
                for (future in futures) {
                    future.get(30, TimeUnit.SECONDS)
                }
            }
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun `Test DefaultTypeItem caches default and erased type strings`() {
        val type =
            TypeItem.createClassType(
                modifiers = TypeModifiers.emptyNonNullModifiers,
                qualifiedName = "test.pkg.Box",
                arguments = listOf(stringType()),
                outerClassType = null,
            )

        // Default configuration strings are cached across repeated calls and `toString()`.
        val firstDefault = type.toTypeString()
        assertEquals("test.pkg.Box<java.lang.String>", firstDefault)
        assertSame(firstDefault, type.toTypeString())
        assertSame(firstDefault, type.toString())

        // Non-default configurations format independently without overwriting the cached default.
        val stripped =
            type.toTypeString(
                TypeStringConfiguration(stripJavaLangPrefix = StripJavaLangPrefix.ALWAYS)
            )
        assertEquals("test.pkg.Box<String>", stripped)
        assertSame(firstDefault, type.toTypeString())

        // Erased type strings are cached independently across repeated calls.
        val firstErased = type.toErasedTypeString()
        assertEquals("test.pkg.Box", firstErased)
        assertSame(firstErased, type.toErasedTypeString())
    }
}
