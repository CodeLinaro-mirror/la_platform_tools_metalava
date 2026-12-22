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

package com.android.tools.metalava

import com.android.tools.metalava.model.text.FileFormat
import com.android.tools.metalava.testing.java
import java.nio.file.Files
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TracingTest : DriverTest() {

    @Test
    fun `Check that running tracing produces a file`() {
        check(
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            public class ClassMcClassface {}
                        """
                    ),
                ),
            format = FileFormat.V5,
            expectedApiSignature =
                """
                    package test.pkg {
                      public class ClassMcClassface {
                        ctor public ClassMcClassface();
                      }
                    }
                """,
            enableTracing = true
        )
    }

    @Test
    fun `Check that emitting many trace batches writes trace data`() {
        val traceFile = newFile("many-batches.perfetto-trace")
        val tracePath = traceFile.toPath()
        createTraceDriver(traceFile.path).use { traceDriver ->
            val tracer = traceDriver.tracer
            var previousSize = 0L

            for (round in 1..50) {
                for (batch in 1..16) {
                    for (i in 1..16) {
                        tracer.trace("batch-$round-$batch-$i") {}
                    }
                }
                traceDriver.flush()
                val currentSize = Files.size(tracePath)
                assertTrue(
                    "Expected trace file to grow on round $round " +
                        "(previousSize=$previousSize, currentSize=$currentSize)",
                    currentSize > previousSize,
                )
                previousSize = currentSize
            }
        }
        assertTrue("Trace file exists", traceFile.exists())
        assertTrue("Trace file is not empty", Files.size(tracePath) > 0)
    }

    @Test
    fun `Check that concurrent tracing and flushing succeeds`() {
        val traceFile = newFile("concurrent-batches.perfetto-trace")
        val tracePath = traceFile.toPath()
        createTraceDriver(traceFile.path).use { traceDriver ->
            val tracer = traceDriver.tracer
            val threadCount = 4
            val readyLatch = CountDownLatch(threadCount)
            val startLatch = CountDownLatch(1)
            val failures = ConcurrentLinkedQueue<Throwable>()
            val threads =
                List(threadCount) { threadId ->
                    Thread {
                            try {
                                readyLatch.countDown()
                                startLatch.await()
                                for (round in 1..10) {
                                    for (batch in 1..8) {
                                        for (i in 1..16) {
                                            tracer.trace(
                                                "thread-$threadId-round-$round-batch-$batch-$i"
                                            ) {}
                                        }
                                    }
                                    traceDriver.flush()
                                }
                            } catch (t: Throwable) {
                                failures.add(t)
                            }
                        }
                        .apply { start() }
                }

            try {
                assertTrue(
                    "Worker threads did not become ready within timeout",
                    readyLatch.await(10, TimeUnit.SECONDS),
                )
            } finally {
                startLatch.countDown()
            }

            for (thread in threads) {
                thread.join(30_000)
                assertFalse("Worker thread did not finish within timeout", thread.isAlive)
            }

            failures.firstOrNull()?.let { throw AssertionError("Concurrent tracing failed", it) }
        }
        assertTrue("Trace file exists", traceFile.exists())
        assertTrue("Trace file is not empty", Files.size(tracePath) > 0)
    }
}
