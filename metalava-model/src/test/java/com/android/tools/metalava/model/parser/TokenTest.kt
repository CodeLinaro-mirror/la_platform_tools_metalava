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

package com.android.tools.metalava.model.parser

import java.lang.invoke.MethodHandles
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertSame
import org.junit.Test

/** Unit tests for [Token] and [TokenType]. */
class TokenTest {
    @Test
    fun `TokenType registry safely publishes dynamically registered TokenTypes`() {
        val producerCount = 2
        val typesPerProducer = 2
        val totalTypes = producerCount * typesPerProducer
        val consumerCount = 14
        val threadCount = producerCount + consumerCount
        val publishedIds = IntArray(totalTypes) { -1 }
        val intArrayVarHandle = MethodHandles.arrayElementVarHandle(IntArray::class.java)

        val executor = Executors.newFixedThreadPool(threadCount)
        try {
            val barrier = CyclicBarrier(threadCount)
            val producerFutures =
                (0 until producerCount).map { producerIndex ->
                    executor.submit {
                        barrier.await(10, TimeUnit.SECONDS)
                        for (localIndex in 0 until typesPerProducer) {
                            val slot = producerIndex * typesPerProducer + localIndex
                            val customType = TokenType("TEST_CONCURRENT_TOKEN_TYPE_$slot")

                            // Publish the id with opaque semantics (no happens-before edge) so
                            // consumers rely on TokenType's AtomicReferenceArray for visibility.
                            intArrayVarHandle.setOpaque(publishedIds, slot, customType.id)
                        }
                    }
                }
            val consumerFutures =
                (0 until consumerCount).map {
                    executor.submit {
                        barrier.await(10, TimeUnit.SECONDS)
                        val deadlineNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
                        for (slot in 0 until totalTypes) {
                            var id = -1
                            while (id < 0) {
                                if (
                                    System.nanoTime() >= deadlineNanos ||
                                        Thread.currentThread().isInterrupted
                                ) {
                                    error(
                                        "Timed out waiting for producer to publish TokenType id for slot $slot"
                                    )
                                }
                                id = intArrayVarHandle.getOpaque(publishedIds, slot) as Int
                                if (id < 0) {
                                    Thread.onSpinWait()
                                }
                            }
                            val expectedName = "TEST_CONCURRENT_TOKEN_TYPE_$slot"
                            val resolved = TokenType.byId(id)
                            assertEquals(expectedName, resolved.name)
                            val token = Token(resolved, 0, 4)
                            assertSame(resolved, token.type)
                        }
                    }
                }
            for (future in producerFutures + consumerFutures) {
                future.get(30, TimeUnit.SECONDS)
            }
        } finally {
            executor.shutdownNow()
        }
    }
}
