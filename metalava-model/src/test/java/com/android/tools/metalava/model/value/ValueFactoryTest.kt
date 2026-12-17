/*
 * Copyright (C) 2025 The Android Open Source Project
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
package com.android.tools.metalava.model.value

import com.android.tools.metalava.model.AnnotationContext
import com.android.tools.metalava.model.ClassResolver
import com.android.tools.metalava.model.testing.arrayTypeItem
import com.android.tools.metalava.model.testing.classTypeItem
import com.android.tools.metalava.model.testing.stringType
import com.android.tools.metalava.model.testing.value.arrayValue
import com.android.tools.metalava.model.testing.value.arrayValueFromAny
import com.android.tools.metalava.model.testing.value.classObjectValue
import com.android.tools.metalava.model.testing.value.fieldReferenceValue
import com.android.tools.metalava.model.testing.value.literalValue
import com.android.tools.metalava.model.testing.variableTypeItem
import com.android.tools.metalava.model.testing.wildcardTypeItem
import com.android.tools.metalava.model.type.TypeItemParser
import com.android.tools.metalava.model.type.UnqualifiedClassHandler
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test

/**
 * Tests [ValueFactory] behavior that is not covered by the other parameterized tests that test
 * different aspects of this.
 */
class ValueFactoryTest {
    @Test
    fun `createLiteralValue - no type item - invalid underlyingValue`() {
        val exception =
            assertThrows(IllegalStateException::class.java) {
                Value.createLiteralValue(null, ValueFactoryTest::class.java)
            }

        assertEquals(
            "Underlying value 'class com.android.tools.metalava.model.value.ValueFactoryTest' of class java.lang.Class is not supported",
            exception.message
        )
    }

    @Test
    fun `createArrayValue - empty`() {
        val firstEmpty = Value.createArrayValue(emptyList())
        val secondEmpty = arrayValueFromAny()
        assertSame(firstEmpty, secondEmpty)
    }

    @Test
    fun `createArrayValue - mixture of kinds`() {
        val exception =
            assertThrows(IllegalStateException::class.java) {
                arrayValueFromAny(1, 1.0f, 2, 3.0, "text")
            }

        assertEquals(
            """
                Expected array elements to be all of the same kind but found 4 different kinds of value:
                    int -> IntValue(1), IntValue(2)
                    float -> FloatValue(1.0f)
                    double -> DoubleValue(3.0)
                    string -> StringValue("text")
            """
                .trimIndent(),
            exception.message?.trimEnd()
        )
    }

    @Test
    fun `createArrayValue - mixture of one kind plus field`() {
        val arrayValue =
            arrayValue(
                literalValue("text"),
                fieldReferenceValue("test.pkg.Foo", "FIELD"),
            )

        assertEquals("{\"text\", test.pkg.Foo.FIELD}", arrayValue.toValueString())
    }

    @Test
    fun `createClassObjectValue - invalid variable type`() {
        val exception =
            assertThrows(IllegalStateException::class.java) {
                classObjectValue(variableTypeItem("T"))
            }

        assertEquals("'T' is an invalid type for a class object value", exception.message)
    }

    @Test
    fun `createClassObjectValue - array of invalid variable type`() {
        val exception =
            assertThrows(IllegalStateException::class.java) {
                classObjectValue(arrayTypeItem(variableTypeItem("T")))
            }

        assertEquals("'T' is an invalid type for a class object value", exception.message)
    }

    @Test
    fun `createClassObjectValue - invalid wildcard type`() {
        val exception =
            assertThrows(IllegalStateException::class.java) { classObjectValue(wildcardTypeItem()) }

        assertEquals("'?' is an invalid type for a class object value", exception.message)
    }

    @Test
    fun `createClassObjectValue - invalid class arguments`() {
        val exception =
            assertThrows(IllegalStateException::class.java) {
                classObjectValue(classTypeItem("java.util.List", arguments = listOf(stringType())))
            }

        assertEquals(
            "'java.util.List<java.lang.String>' is an invalid type for a class object value as it has type arguments",
            exception.message
        )
    }

    @Test
    fun `ValueFactory and DefaultTypeItemParser handle concurrent lazy init`() {
        val threadCount = 16
        val executor = Executors.newFixedThreadPool(threadCount)
        try {
            repeat(20) {
                val sharedTypeParser =
                    TypeItemParser(
                        AnnotationContext.DEFAULT_RESOLVE_NULL,
                        UnqualifiedClassHandler.PREFIX_WITH_JAVA_LANG,
                    )
                val barrier = CyclicBarrier(threadCount)
                val futures =
                    (0 until threadCount).map {
                        executor.submit {
                            barrier.await(10, TimeUnit.SECONDS)
                            repeat(10) {
                                // Directly invoke field-reference creation so
                                // ValueFactory.specialFieldsToReplacementValue is exercised rather
                                // than ValueParser's knownNamedConstantValues fast path.
                                assertEquals(
                                    DoubleValue.NaN,
                                    Value.createFieldReferenceValue(
                                        ClassResolver.THROWING,
                                        "java.lang.Double",
                                        "NaN",
                                    ),
                                )
                                assertEquals(
                                    FloatValue.POSITIVE_INFINITY,
                                    Value.createFieldReferenceValue(
                                        ClassResolver.THROWING,
                                        "java.lang.Float",
                                        "POSITIVE_INFINITY",
                                    ),
                                )
                                assertEquals(
                                    DoubleValue.NEGATIVE_INFINITY,
                                    Value.createFieldReferenceValueWithDeferredConstantValue(
                                        ClassResolver.THROWING,
                                        "java.lang.Double",
                                        "NEGATIVE_INFINITY",
                                        optionalTypeItem = null,
                                    ),
                                )

                                val annotatedType =
                                    sharedTypeParser.obtainTypeFromString(
                                        "@test.TypeAnno java.lang.String"
                                    )
                                assertEquals("java.lang.String", annotatedType.toErasedTypeString())
                                assertEquals(
                                    listOf("test.TypeAnno"),
                                    annotatedType.modifiers.annotations.map { it.qualifiedName },
                                )
                            }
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
    fun `DefaultValueParser folds legacy string literal concatenations`() {
        val parser = ValueParser.DEFAULT

        val single = parser.parse(stringType(), "\"hello \" + \"world\" + \"!\"")
        assertEquals("\"hello world!\"", single?.toValueString())

        val escaped = parser.parse(stringType(), "\"line1\\n\" + \"line2\\t\\\"ok\\\"\"")
        assertEquals(literalValue("line1\nline2\t\"ok\""), escaped)

        val array =
            parser.parse(
                arrayTypeItem(stringType()),
                "{\"part1 \" + \"part2\", \"solo\", \"a\" + \"b\" + \"c\"}",
            )
        assertEquals(arrayValueFromAny("part1 part2", "solo", "abc"), array)

        val fieldConst =
            parser.providerFor(stringType(), "\"foo\" + \"bar\"", ValueUseSite.FIELD).value
        assertEquals(literalValue("foobar"), fieldConst)

        // Malformed concatenations must still fail fast.
        assertThrows(ValueProviderException::class.java) {
            parser.parse(stringType(), "\"hello\" + 42")
        }
        assertThrows(ValueProviderException::class.java) {
            parser.parse(stringType(), "\"hello\" +")
        }
        assertThrows(ValueProviderException::class.java) {
            parser.providerFor(stringType(), "\"hello\" + 42", ValueUseSite.FIELD).value
        }
    }
}
