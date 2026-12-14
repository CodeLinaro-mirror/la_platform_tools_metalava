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

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue
import org.junit.Test

class ModifierListTest {
    @Test
    fun `Test non-sealed`() {
        val modifiers = createMutableModifiers(0)
        assertFalse(modifiers.isNonSealed, message = "before setting")
        modifiers.setNonSealed(true)
        assertTrue(modifiers.isNonSealed, message = "after setting to true")
        modifiers.setNonSealed(false)
        assertFalse(modifiers.isNonSealed, message = "after setting to false")
    }

    @Test
    fun `Test mayBeSubtypeOfJavaSealedType - no flags`() {
        val modifiers = createMutableModifiers(0)
        assertFalse(modifiers.mayBeSubtypeOfJavaSealedType())
    }

    @Test
    fun `Test mayBeSubtypeOfJavaSealedType - final`() {
        val modifiers = createMutableModifiers(0).apply { setFinal(true) }
        assertTrue(modifiers.mayBeSubtypeOfJavaSealedType())
    }

    @Test
    fun `Test mayBeSubtypeOfJavaSealedType - sealed`() {
        val modifiers = createMutableModifiers(0).apply { setSealed(true) }
        assertTrue(modifiers.mayBeSubtypeOfJavaSealedType())
    }

    @Test
    fun `Test mayBeSubtypeOfJavaSealedType - non-sealed`() {
        val modifiers = createMutableModifiers(0).apply { setNonSealed(true) }
        assertTrue(modifiers.mayBeSubtypeOfJavaSealedType())
    }

    @Test
    fun `Test DefaultModifierList create is thread-safe under concurrent cache population`() {
        // Generate 64 distinct combinations from uncommon modifier bits (2^6 = 64) so concurrent
        // insertions cross multiple map resize thresholds even if common combinations are already
        // cached by earlier tests in the same JVM.
        val uncommonBits =
            intArrayOf(
                ModifierFlags.STRICT_FP,
                ModifierFlags.TRANSIENT,
                ModifierFlags.VOLATILE,
                ModifierFlags.NATIVE,
                ModifierFlags.INFIX,
                ModifierFlags.OPERATOR,
            )
        val flagCombinations =
            (0 until (1 shl uncommonBits.size)).map { mask ->
                var flags = ModifierFlags.PRIVATE
                for (bitIndex in uncommonBits.indices) {
                    if (mask and (1 shl bitIndex) != 0) {
                        flags = flags or uncommonBits[bitIndex]
                    }
                }
                flags
            }

        val seenByFlags = ConcurrentHashMap<Int, ModifierList>()
        val threadCount = 16
        val executor = Executors.newFixedThreadPool(threadCount)
        try {
            val barrier = CyclicBarrier(threadCount)
            val futures =
                (0 until threadCount).map { threadIndex ->
                    executor.submit {
                        barrier.await(10, TimeUnit.SECONDS)
                        repeat(flagCombinations.size * 8) { iteration ->
                            val flags =
                                flagCombinations[
                                    (iteration + (threadIndex % 4)) % flagCombinations.size]
                            val created = DefaultModifierList.create(flags)
                            val canonical = seenByFlags.putIfAbsent(flags, created) ?: created
                            assertSame(canonical, created)
                            assertTrue(created.annotations.isEmpty())
                        }
                    }
                }
            for (future in futures) {
                future.get(30, TimeUnit.SECONDS)
            }
            assertEquals(flagCombinations.size, seenByFlags.size)
        } finally {
            executor.shutdownNow()
        }
    }
}
