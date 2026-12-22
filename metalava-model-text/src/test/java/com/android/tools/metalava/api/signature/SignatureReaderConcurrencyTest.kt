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

package com.android.tools.metalava.api.signature

import com.android.tools.metalava.api.model.ApiClass
import com.android.tools.metalava.api.model.ApiCodebase
import com.android.tools.metalava.api.reporter.ApiDiagnostic
import com.android.tools.metalava.api.reporter.ApiSeverity
import java.lang.ref.WeakReference
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Test

/**
 * Concurrency and memory-retention end-to-end tests for [SignatureReader] using only the public
 * `com.android.tools.metalava.api.*` surface.
 */
class SignatureReaderConcurrencyTest {

    @Test
    fun `concurrent parse, streamClasses, and streamEnrichedDelta across threads`() {
        val threadCount = 16
        val iterationsPerThread = 12
        val executor = Executors.newFixedThreadPool(threadCount)
        try {
            val barrier = CyclicBarrier(threadCount)
            val sharedDiagnostics = ConcurrentLinkedQueue<ApiDiagnostic>()
            val sharedDiagnosticOptions =
                SignatureParseOptions.builder().setDiagnosticHandler(sharedDiagnostics::add).build()
            val sharedFilteredStreamOptions =
                SignatureStreamOptions.builder()
                    .setAnnotationMode(
                        AnnotationMode.filtered { name ->
                            name == "android.annotation.FlaggedApi" ||
                                name == "test.concurrent.PkgAnno"
                        }
                    )
                    .build()

            val futures =
                (0 until threadCount).map { threadIndex ->
                    executor.submit {
                        barrier.await(10, TimeUnit.SECONDS)
                        repeat(iterationsPerThread) { iter ->
                            val header =
                                when ((threadIndex + iter) % 4) {
                                    0 -> "// Signature format: 2.0"
                                    1 -> "// Signature format: 4.0"
                                    2 -> "// Signature format: 5.0\n// - style=java"
                                    else -> "// Signature format: 5.0\n// - style=kotlin"
                                }
                            val tag = "t${threadIndex}_i$iter"
                            val baseText =
                                "$header\n" +
                                    """
                                        package @test.concurrent.PkgAnno("pkg-$tag") test.concurrent {
                                          public interface BaseIface {
                                            method public void ping();
                                          }
                                          public enum Mode {
                                            enum_constant public static final test.concurrent.Mode FAST;
                                          }
                                          @android.annotation.FlaggedApi("flag.$tag") public class Outer<T extends U, U extends CharSequence> implements test.concurrent.BaseIface {
                                            ctor public Outer();
                                            method @test.concurrent.Special(nan=java.lang.Double.NaN, inf=java.lang.Float.POSITIVE_INFINITY, cls=java.lang.String.class, mode=test.concurrent.Mode.FAST) public T compute(int count, String... args);
                                            method public void ping();
                                            field public static final double SPECIAL = (0.0/0.0);
                                            field public static final int COUNT = 7;
                                          }
                                          public class Outer.Inner {
                                            ctor public Outer.Inner();
                                            method public T getValue();
                                            method public void useUnknown(UnknownType$tag u);
                                          }
                                        }
                                    """
                                        .trimIndent()
                            val deltaText =
                                "$header\n" +
                                    """
                                        package @test.concurrent.PkgAnno("pkg-$tag") test.concurrent {
                                          public class Outer.Inner {
                                            method public U extraDeltaMethod();
                                          }
                                        }
                                    """
                                        .trimIndent()

                            // 1. Eager parse with DEFAULT options.
                            val defaultCodebase =
                                SignatureReader.parse(
                                    SignatureInput.fromText("base-$tag.txt", baseText),
                                    SignatureParseOptions.DEFAULT,
                                )
                            verifyParsedCodebase(defaultCodebase, tag)

                            // 2. Eager parse with shared thread-safe diagnosticHandler.
                            val diagCodebase =
                                SignatureReader.parse(
                                    SignatureInput.fromText("diag-$tag.txt", baseText),
                                    sharedDiagnosticOptions,
                                )
                            verifyParsedCodebase(diagCodebase, tag)

                            // 3. Streaming with DEFAULT, NONE, and shared filtered options.
                            val streamOptions =
                                when (iter % 3) {
                                    0 -> SignatureStreamOptions.DEFAULT
                                    1 ->
                                        SignatureStreamOptions.builder()
                                            .setAnnotationMode(AnnotationMode.NONE)
                                            .build()
                                    else -> sharedFilteredStreamOptions
                                }
                            SignatureReader.streamClasses(
                                    listOf(SignatureInput.fromText("stream-$tag.txt", baseText)),
                                    streamOptions,
                                )
                                .use { stream ->
                                    val classes = stream.toList()
                                    assertEquals(
                                        listOf(
                                            "test.concurrent.BaseIface",
                                            "test.concurrent.Mode",
                                            "test.concurrent.Outer",
                                            "test.concurrent.Outer.Inner",
                                        ),
                                        classes.map { it.qualifiedName },
                                    )
                                    val outer = classes[2]
                                    val flaggedApi =
                                        outer.modifiers.findAnnotation(
                                            "android.annotation.FlaggedApi"
                                        )
                                    val compute =
                                        assertNotNull(outer.methods.find { it.name == "compute" })
                                    val special =
                                        compute.modifiers.findAnnotation("test.concurrent.Special")
                                    when (iter % 3) {
                                        0 -> {
                                            assertEquals(
                                                "flag.$tag",
                                                assertNotNull(flaggedApi)
                                                    .attributeValue("value")
                                                    ?.asString(),
                                            )
                                            assertNotNull(special)
                                        }
                                        1 -> {
                                            assertNull(flaggedApi)
                                            assertNull(special)
                                        }
                                        else -> {
                                            assertEquals(
                                                "flag.$tag",
                                                assertNotNull(flaggedApi)
                                                    .attributeValue("value")
                                                    ?.asString(),
                                            )
                                            assertNull(special)
                                        }
                                    }

                                    val inner = classes.last()
                                    val getValue =
                                        assertNotNull(inner.methods.find { it.name == "getValue" })
                                    assertEquals(
                                        "Ljava/lang/CharSequence;",
                                        getValue.returnType.jvmDescriptor,
                                    )
                                }

                            // 4. Streaming enriched delta with base observer.
                            val observedBase = mutableListOf<String>()
                            SignatureReader.streamEnrichedDelta(
                                    listOf(SignatureInput.fromText("base-$tag.txt", baseText)),
                                    listOf(SignatureInput.fromText("delta-$tag.txt", deltaText)),
                                    { headerItem ->
                                        headerItem.qualifiedName.endsWith(".BaseIface")
                                    },
                                    { observedClass ->
                                        observedBase.add(observedClass.qualifiedName)
                                    },
                                    sharedFilteredStreamOptions,
                                )
                                .use { stream ->
                                    val deltaClasses = stream.toList()
                                    assertEquals(
                                        listOf("test.concurrent.Outer.Inner"),
                                        deltaClasses.map { it.qualifiedName },
                                    )
                                    val deltaInner = deltaClasses.single()
                                    val extra =
                                        assertNotNull(
                                            deltaInner.methods.find {
                                                it.name == "extraDeltaMethod"
                                            }
                                        )
                                    assertEquals(
                                        "Ljava/lang/CharSequence;",
                                        extra.returnType.jvmDescriptor,
                                    )
                                }
                            assertEquals(listOf("test.concurrent.BaseIface"), observedBase)
                        }
                    }
                }

            for (future in futures) {
                future.get(60, TimeUnit.SECONDS)
            }
            assertEquals(threadCount * iterationsPerThread, sharedDiagnostics.size)
            for (diagnostic in sharedDiagnostics) {
                assertEquals("UnqualifiedTypeError", diagnostic.issue.name)
                assertEquals(ApiSeverity.HIDDEN, diagnostic.effectiveSeverity)
                assertNotNull(diagnostic.fileLocation.filename)
                assertTrue(diagnostic.fileLocation.line > 0)
            }
        } finally {
            executor.shutdownNow()
        }
    }

    /** Verifies key classes, methods, types, and annotations in a parsed [codebase]. */
    private fun verifyParsedCodebase(codebase: ApiCodebase, tag: String) {
        val outer = assertNotNull(codebase.findApiClass("test.concurrent.Outer"))
        assertEquals(
            "flag.$tag",
            outer.modifiers
                .findAnnotation("android.annotation.FlaggedApi")
                ?.attributeValue("value")
                ?.asString(),
        )
        assertEquals("java.lang.Object", outer.superClassType?.toErasedTypeString())
        val compute = assertNotNull(outer.methods.find { it.name == "compute" })
        assertEquals("Ljava/lang/CharSequence;", compute.returnType.jvmDescriptor)
        assertEquals("int", compute.parameters[0].type.toErasedTypeString())
        assertEquals("java.lang.String[]", compute.parameters[1].type.toErasedTypeString())
        val specialAnno = assertNotNull(compute.modifiers.findAnnotation("test.concurrent.Special"))
        val nanValue =
            specialAnno.attributeValue("nan")?.asLiteralValue()?.underlyingValue as? Double
        assertTrue(nanValue != null && nanValue.isNaN())
        val infValue =
            specialAnno.attributeValue("inf")?.asLiteralValue()?.underlyingValue as? Float
        assertEquals(Float.POSITIVE_INFINITY, infValue)
        assertEquals("java.lang.String.class", specialAnno.attributeValue("cls")?.toValueString())

        val inner = assertNotNull(codebase.findApiClass("test.concurrent.Outer.Inner"))
        val getValue = assertNotNull(inner.methods.find { it.name == "getValue" })
        assertEquals("Ljava/lang/CharSequence;", getValue.returnType.jvmDescriptor)
    }

    /**
     * Parses a signature with a unique annotation name in a separate stack frame and returns only
     * [WeakReference]s to the parsed [ApiCodebase] and its backing signature text so no local
     * strong reference prevents garbage collection.
     */
    private fun parseWeakCodebase(
        index: Int,
        retainedDiagnostics: MutableList<ApiDiagnostic>? = null,
    ): List<WeakReference<Any>> {
        val signatureText =
            """
                // Signature format: 2.0
                package test.gc {
                  public class Sample$index {
                    method @test.gc.UniqueAnno$index public String greet(UnknownGcType$index value);
                  }
                }
            """
                .trimIndent()
        val options =
            if (retainedDiagnostics == null) {
                SignatureParseOptions.DEFAULT
            } else {
                SignatureParseOptions.builder()
                    .setDiagnosticHandler(retainedDiagnostics::add)
                    .build()
            }
        val codebase =
            SignatureReader.parse(
                SignatureInput.fromText("gc-$index.txt", signatureText),
                options,
            )
        assertNotNull(codebase.findApiClass("test.gc.Sample$index"))
        return listOf(WeakReference(codebase), WeakReference(signatureText))
    }

    @Test
    fun `repeated parse calls with default options and retained diagnostics do not pin codebases`() {
        val retainedDiagnostics = mutableListOf<ApiDiagnostic>()
        val references =
            (0 until 4).flatMap { parseWeakCodebase(it) } +
                (4 until 8).flatMap { parseWeakCodebase(it, retainedDiagnostics) }
        assertEquals(4, retainedDiagnostics.size)

        for (attempt in 0 until 20) {
            System.gc()

            // Allocate a small short-lived buffer to nudge young/old GC cycles if needed.
            val scratch = ByteArray(64 * 1024)
            assertTrue(scratch.isNotEmpty())
            if (references.all { it.get() == null }) {
                break
            }
            Thread.sleep(25)
        }

        val retainedCount = references.count { it.get() != null }
        assertEquals(
            0,
            retainedCount,
            "Expected all parsed ApiCodebase instances and signature texts to be garbage-collected, but $retainedCount remained strongly reachable",
        )

        // Keep retainedDiagnostics strongly reachable across the GC loop so any accidental back-
        // reference from ApiDiagnostic.fileLocation to LineMap/Codebase would fail the assertion.
        assertEquals(4, retainedDiagnostics.count { it.fileLocation.line == 4 })
    }

    @Test
    fun `distinct streamed ApiClass instances can be processed concurrently by worker pool`() {
        val innerClassCount = 32
        val signatureText = buildString {
            appendLine("// Signature format: 2.0")
            appendLine(
                """package @test.stream.PkgAnno(name="shared-pkg", count=42) test.stream {"""
            )
            appendLine("  public class Outer<T extends U, U extends CharSequence> {")
            appendLine("    ctor public Outer();")
            appendLine("  }")
            for (i in 0 until innerClassCount) {
                val padded = i.toString().padStart(2, '0')
                appendLine("  public class Outer.Inner$padded {")
                appendLine("    ctor public Outer.Inner$padded();")
                appendLine("    method public T first$padded();")
                appendLine("    method public U second$padded(int value, String label);")
                appendLine("  }")
            }
            appendLine("}")
        }

        val workerPool = Executors.newFixedThreadPool(8)
        try {
            val startGate = CountDownLatch(1)
            val workerFutures = mutableListOf<Future<String>>()
            try {
                SignatureReader.streamClasses(
                        listOf(SignatureInput.fromText("nested.txt", signatureText)),
                        SignatureStreamOptions.DEFAULT,
                    )
                    .use { stream ->
                        stream.forEach { apiClass: ApiClass ->
                            // Hand each distinct ApiClass instance to a worker thread after
                            // sequential consumption on the producer thread, holding workers at
                            // startGate until all classes are queued so they race on cold shared
                            // package and scope state.
                            workerFutures.add(
                                workerPool.submit<String> {
                                    assertTrue(
                                        startGate.await(10, TimeUnit.SECONDS),
                                        "Timed out waiting for worker start gate",
                                    )
                                    val pkgAnno =
                                        assertNotNull(
                                            apiClass.containingPackage.modifiers.findAnnotation(
                                                "test.stream.PkgAnno"
                                            )
                                        )
                                    assertEquals(
                                        "shared-pkg",
                                        pkgAnno.attributeValue("name")?.asString(),
                                    )
                                    assertEquals(42, pkgAnno.attributeValue("count")?.asInt())
                                    assertEquals(
                                        "java.lang.Object",
                                        apiClass.superClassType?.toTypeString(),
                                    )
                                    assertEquals(
                                        "java.lang.Object",
                                        apiClass.superClassType?.toErasedTypeString(),
                                    )
                                    if (apiClass.fullName.startsWith("Outer.Inner")) {
                                        val first =
                                            assertNotNull(
                                                apiClass.methods.find {
                                                    it.name.startsWith("first")
                                                }
                                            )
                                        val second =
                                            assertNotNull(
                                                apiClass.methods.find {
                                                    it.name.startsWith("second")
                                                }
                                            )
                                        assertEquals(
                                            "Ljava/lang/CharSequence;",
                                            first.returnType.jvmDescriptor,
                                        )
                                        assertEquals(
                                            "Ljava/lang/CharSequence;",
                                            second.returnType.jvmDescriptor,
                                        )
                                        assertEquals("I", second.parameters[0].type.jvmDescriptor)
                                        assertEquals(
                                            "Ljava/lang/String;",
                                            second.parameters[1].type.jvmDescriptor,
                                        )
                                    }
                                    apiClass.qualifiedName
                                }
                            )
                        }
                    }
            } finally {
                startGate.countDown()
            }

            val processed = workerFutures.map { it.get(30, TimeUnit.SECONDS) }
            assertEquals(innerClassCount + 1, processed.size)
            assertEquals("test.stream.Outer", processed.first())
            assertEquals("test.stream.Outer.Inner31", processed.last())
        } finally {
            workerPool.shutdownNow()
        }
    }
}
