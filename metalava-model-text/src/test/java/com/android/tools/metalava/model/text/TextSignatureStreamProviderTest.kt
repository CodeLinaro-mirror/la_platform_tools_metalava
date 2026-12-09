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

import com.android.tools.metalava.api.model.InternalMetalavaModelApi
import com.android.tools.metalava.api.signature.SignatureInput
import com.android.tools.metalava.api.signature.SignatureParseException
import com.android.tools.metalava.api.signature.SignatureStreamOptions
import java.util.Spliterator
import java.util.function.Consumer
import java.util.function.Predicate
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import org.junit.Test

/** Unit tests verifying direct SPI contracts of [TextSignatureStreamProvider]. */
@OptIn(InternalMetalavaModelApi::class)
class TextSignatureStreamProviderTest {

    private val provider = TextSignatureStreamProvider()

    @Test
    fun `streamClasses rejects empty inputs directly`() {
        val ex =
            assertFailsWith<IllegalArgumentException> {
                provider.streamClasses(emptyList(), SignatureStreamOptions.DEFAULT)
            }
        assertEquals("inputs must not be empty", ex.message)
    }

    @Test
    fun `streamEnrichedDelta rejects mismatched observer nullability`() {
        val input =
            SignatureInput.fromText(
                "api.txt",
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class Foo {}
                    }
                """
                    .trimIndent(),
            )
        val expectedMessage =
            "shouldObserveBaseClass and baseClassObserver must either both be null or both be non-null"

        val predicateOnlyEx =
            assertFailsWith<IllegalArgumentException> {
                provider.streamEnrichedDelta(
                    baseInputs = listOf(input),
                    deltaInputs = emptyList(),
                    shouldObserveBaseClass = Predicate { true },
                    baseClassObserver = null,
                    options = SignatureStreamOptions.DEFAULT,
                )
            }
        assertEquals(expectedMessage, predicateOnlyEx.message)

        val observerOnlyEx =
            assertFailsWith<IllegalArgumentException> {
                provider.streamEnrichedDelta(
                    baseInputs = listOf(input),
                    deltaInputs = emptyList(),
                    shouldObserveBaseClass = null,
                    baseClassObserver = Consumer {},
                    options = SignatureStreamOptions.DEFAULT,
                )
            }
        assertEquals(expectedMessage, observerOnlyEx.message)
    }

    @Test
    fun `returned streams are sequential and use a non-splittable spliterator`() {
        val signatureText =
            """
                // Signature format: 2.0
                package test.pkg {
                  public class Alpha {}
                  public class Beta {}
                  public class Gamma {}
                }
            """
                .trimIndent()
        val input = SignatureInput.fromText("api.txt", signatureText)

        provider.streamClasses(listOf(input), SignatureStreamOptions.DEFAULT).use { stream ->
            assertFalse(stream.isParallel)
            val spliterator = stream.spliterator()
            assertNull(spliterator.trySplit())
            assertTrue(spliterator.hasCharacteristics(Spliterator.ORDERED))
            assertTrue(spliterator.hasCharacteristics(Spliterator.NONNULL))
            assertTrue(spliterator.hasCharacteristics(Spliterator.IMMUTABLE))
        }

        provider
            .streamEnrichedDelta(
                baseInputs = emptyList(),
                deltaInputs = listOf(input),
                shouldObserveBaseClass = null,
                baseClassObserver = null,
                options = SignatureStreamOptions.DEFAULT,
            )
            .use { stream ->
                assertFalse(stream.isParallel)
                val spliterator = stream.spliterator()
                assertNull(spliterator.trySplit())
            }

        // Even when a caller requests `.parallel()`, the non-splittable spliterator drains all
        // elements sequentially on the calling thread without splitting into buffered batches.
        val callerThread = Thread.currentThread()
        val parallelNames =
            provider.streamClasses(listOf(input), SignatureStreamOptions.DEFAULT).use { stream ->
                stream
                    .parallel()
                    .map {
                        assertSame(callerThread, Thread.currentThread())
                        it.qualifiedName
                    }
                    .toList()
            }
        assertEquals(listOf("test.pkg.Alpha", "test.pkg.Beta", "test.pkg.Gamma"), parallelNames)
    }

    @Test
    fun `parseLegacyFormat propagates FileFormat parseSpecifier diagnostic messages`() {
        assertNull(parseLegacyFormat(null))
        assertEquals(FileFormat.V2, parseLegacyFormat("2.0"))

        val badVersion = assertFailsWith<SignatureParseException> { parseLegacyFormat("99.0") }
        assertIs<ApiParseException>(badVersion.cause)
        assertEquals(
            "invalid version, found '99.0', expected one of '2.0', '4.0', '5.0', '6.0'",
            badVersion.message,
        )

        val badProperty =
            assertFailsWith<SignatureParseException> { parseLegacyFormat("5.0:unknown=yes") }
        assertIs<ApiParseException>(badProperty.cause)
        assertTrue(
            badProperty.message.orEmpty().contains("unknown format property name `unknown`"),
            "Unexpected message: ${badProperty.message}",
        )
    }
}
