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

package com.android.tools.metalava.model.type

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Test

/** Unit tests for [JavaLangPackage]. */
class JavaLangPackageTest {
    /** Test [JavaLangPackage] backed by a fixed [knownClasses] set that counts [check] calls. */
    private class CountingJavaLangPackage(
        private val knownClasses: Set<String>,
        maxNegativeCacheSize: Int,
    ) : JavaLangPackage(maxNegativeCacheSize) {
        val totalChecks = AtomicInteger()
        val checksPerName = ConcurrentHashMap<String, AtomicInteger>()

        override fun check(name: String): Boolean {
            totalChecks.incrementAndGet()
            checksPerName.computeIfAbsent(name) { AtomicInteger() }.incrementAndGet()
            return name in knownClasses
        }
    }

    @Test
    fun `DEFAULT resolves bootstrap java lang classes and rejects missing ones`() {
        assertTrue(JavaLangPackage.DEFAULT.containsQualified("java.lang.Object"))
        assertTrue(JavaLangPackage.DEFAULT.containsQualified("java.lang.String"))
        assertTrue(JavaLangPackage.DEFAULT.containsQualified("java.lang.AutoCloseable"))
        assertFalse(JavaLangPackage.DEFAULT.containsQualified("java.lang.DoesNotExistInBootstrap"))
    }

    @Test
    fun `DEFAULT rejects names outside direct java lang package`() {
        assertFailsWith<IllegalArgumentException> {
            JavaLangPackage.DEFAULT.containsQualified("java.util.List")
        }
        assertFailsWith<IllegalArgumentException> {
            JavaLangPackage.DEFAULT.containsQualified("java.lang.reflect.Method")
        }
    }

    @Test
    fun `Negative cache is bounded while positive hits remain cached`() {
        val pkg =
            CountingJavaLangPackage(
                knownClasses = setOf("java.lang.Object", "java.lang.String"),
                maxNegativeCacheSize = 2,
            )

        // First two distinct misses are cached.
        assertFalse(pkg.containsQualified("java.lang.MissingA"))
        assertFalse(pkg.containsQualified("java.lang.MissingA"))
        assertEquals(1, pkg.checksPerName["java.lang.MissingA"]?.get())

        assertFalse(pkg.containsQualified("java.lang.MissingB"))
        assertFalse(pkg.containsQualified("java.lang.MissingB"))
        assertEquals(1, pkg.checksPerName["java.lang.MissingB"]?.get())

        // Once the negative cache is full, additional distinct misses are not retained.
        assertFalse(pkg.containsQualified("java.lang.MissingC"))
        assertFalse(pkg.containsQualified("java.lang.MissingC"))
        assertEquals(2, pkg.checksPerName["java.lang.MissingC"]?.get())

        // Positive hits are still cached even after the negative cache cap is reached.
        assertTrue(pkg.containsQualified("java.lang.Object"))
        assertTrue(pkg.containsQualified("java.lang.Object"))
        assertEquals(1, pkg.checksPerName["java.lang.Object"]?.get())
    }

    @Test
    fun `Zero negative cache size disables negative caching without affecting positive caching`() {
        val pkg =
            CountingJavaLangPackage(
                knownClasses = setOf("java.lang.String"),
                maxNegativeCacheSize = 0,
            )

        assertFalse(pkg.containsQualified("java.lang.Missing"))
        assertFalse(pkg.containsQualified("java.lang.Missing"))
        assertEquals(2, pkg.checksPerName["java.lang.Missing"]?.get())

        assertTrue(pkg.containsQualified("java.lang.String"))
        assertTrue(pkg.containsQualified("java.lang.String"))
        assertEquals(1, pkg.checksPerName["java.lang.String"]?.get())
    }

    @Test
    fun `Negative maxNegativeCacheSize is rejected`() {
        assertFailsWith<IllegalArgumentException> {
            CountingJavaLangPackage(knownClasses = emptySet(), maxNegativeCacheSize = -1)
        }
    }

    @Test
    fun `Concurrent lookups respect negative cache bound`() {
        val maxNegative = 8
        val distinctMissing = 64
        val pkg =
            CountingJavaLangPackage(
                knownClasses = setOf("java.lang.Object", "java.lang.String"),
                maxNegativeCacheSize = maxNegative,
            )

        val threadCount = 8
        val executor = Executors.newFixedThreadPool(threadCount)
        try {
            val barrier = CyclicBarrier(threadCount)
            val futures =
                (0 until threadCount).map { threadIndex ->
                    executor.submit {
                        barrier.await(10, TimeUnit.SECONDS)
                        repeat(distinctMissing) { i ->
                            val idx = (i + threadIndex * 7) % distinctMissing
                            assertFalse(pkg.containsQualified("java.lang.Missing$idx"))
                            assertTrue(pkg.containsQualified("java.lang.Object"))
                        }
                    }
                }
            for (future in futures) {
                future.get(30, TimeUnit.SECONDS)
            }
        } finally {
            executor.shutdownNow()
        }

        // Probe every missing name once more: at most maxNegative names may have been cached and
        // therefore skip check() on this pass.
        val beforeProbe = pkg.totalChecks.get()
        for (i in 0 until distinctMissing) {
            assertFalse(pkg.containsQualified("java.lang.Missing$i"))
        }
        val probeChecks = pkg.totalChecks.get() - beforeProbe
        val cachedNegativeCount = distinctMissing - probeChecks
        assertTrue(
            cachedNegativeCount <= maxNegative,
            "Expected at most $maxNegative cached negative entries, got $cachedNegativeCount",
        )
    }
}
