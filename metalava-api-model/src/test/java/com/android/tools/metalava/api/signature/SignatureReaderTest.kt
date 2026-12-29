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

@file:OptIn(InternalMetalavaModelApi::class)

package com.android.tools.metalava.api.signature

import com.android.tools.metalava.api.model.ApiClass
import com.android.tools.metalava.api.model.ApiClassHeader
import com.android.tools.metalava.api.model.ApiCodebase
import com.android.tools.metalava.api.model.ApiModifier
import com.android.tools.metalava.api.model.ApiTargetLanguage
import com.android.tools.metalava.api.model.FakeApiClass
import com.android.tools.metalava.api.model.FakeApiCodebase
import com.android.tools.metalava.api.model.FakeApiModifiers
import com.android.tools.metalava.api.model.FakeApiPackage
import com.android.tools.metalava.api.model.InternalMetalavaModelApi
import com.android.tools.metalava.api.model.isDeprecated
import com.android.tools.metalava.api.reporter.ApiDiagnostic
import com.android.tools.metalava.api.reporter.ApiFileLocation
import com.google.common.truth.Truth.assertThat
import java.io.ByteArrayInputStream
import java.io.File
import java.net.URL
import java.util.Collections
import java.util.Enumeration
import java.util.concurrent.atomic.AtomicInteger
import java.util.function.Consumer
import java.util.function.Predicate
import java.util.stream.Stream
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Unit tests for [SignatureInput], [SignatureParseException], and [SignatureReader] discovery. */
class SignatureReaderTest {
    @get:Rule val tempFolder = TemporaryFolder()

    @Test
    fun `SignatureInput factories read file, text, and stream inputs`() {
        val file = tempFolder.newFile("api.txt")
        file.writeText("// Signature format: 5.0\n", Charsets.UTF_8)

        val fileInput = SignatureInput.fromFile(file)
        assertThat(fileInput.filename).isEqualTo(file.path)
        assertThat(fileInput.getFile()).isEqualTo(file)
        assertThat(fileInput.readContents()).isEqualTo("// Signature format: 5.0\n")

        val textInput = SignatureInput.fromText("in-memory.txt", "package foo {}")
        assertThat(textInput.filename).isEqualTo("in-memory.txt")
        assertThat(textInput.getFile()).isNull()
        assertThat(textInput.readContents()).isEqualTo("package foo {}")

        val streamInput =
            SignatureInput.fromStream(
                "stream.txt",
                ByteArrayInputStream("package bar {}".toByteArray(Charsets.UTF_8)),
            )
        assertThat(streamInput.filename).isEqualTo("stream.txt")
        assertThat(streamInput.getFile()).isNull()
        assertThat(streamInput.readContents()).isEqualTo("package bar {}")

        // File and text inputs may be read repeatedly; stream inputs are single-use.
        assertThat(fileInput.readContents()).isEqualTo("// Signature format: 5.0\n")
        assertThat(textInput.readContents()).isEqualTo("package foo {}")
        val reuseEx = assertThrows(IllegalStateException::class.java) { streamInput.readContents() }
        assertThat(reuseEx.message).contains("stream.txt")
    }

    @Test
    fun `SignatureStreamOptions, AnnotationMode, ApiTargetLanguage, and ApiClassHeader defaults`() {
        val defaults = SignatureStreamOptions.DEFAULT
        assertThat(defaults.annotationMode).isEqualTo(AnnotationMode.ALL)
        assertThat(defaults.legacyFormatSpecifier).isNull()
        assertThat(defaults.shouldAllowClassModifierChanges).isFalse()
        assertThat(defaults.requiredTargetLanguage).isNull()

        val predicate = Predicate<String> { it == "android.annotation.FlaggedApi" }
        val filtered = AnnotationMode.filtered(predicate)
        assertThat(filtered.toString()).isEqualTo("FILTERED")
        assertThat(filtered.getPredicate()).isSameInstanceAs(predicate)
        assertThat(AnnotationMode.NONE.toString()).isEqualTo("NONE")
        assertThat(AnnotationMode.NONE.getPredicate()).isNull()
        assertThat(AnnotationMode.ALL).isNotEqualTo(AnnotationMode.NONE)

        val custom =
            defaults
                .toBuilder()
                .setAnnotationMode(filtered)
                .setLegacyFormatSpecifier("2.0")
                .setShouldAllowClassModifierChanges(true)
                .setRequiredTargetLanguage(ApiTargetLanguage.BYTECODE)
                .build()
        assertThat(custom.annotationMode).isEqualTo(filtered)
        assertThat(custom.legacyFormatSpecifier).isEqualTo("2.0")
        assertThat(custom.shouldAllowClassModifierChanges).isTrue()
        assertThat(custom.requiredTargetLanguage).isSameInstanceAs(ApiTargetLanguage.BYTECODE)
        assertThat(custom).isEqualTo(custom.toBuilder().build())
        assertThat(custom.hashCode()).isEqualTo(custom.toBuilder().build().hashCode())
        assertThat(custom).isNotEqualTo(defaults)

        val nested =
            FakeApiClass("android.view.WindowManager.LayoutParams", FakeApiPackage("android.view"))
        assertThat(nested.packageName).isEqualTo("android.view")
        assertThat(nested.jvmInternalName).isEqualTo("android/view/WindowManager\$LayoutParams")

        val rootNested = FakeApiClass("Outer.Inner", FakeApiPackage(""))
        assertThat(rootNested.packageName).isEmpty()
        assertThat(rootNested.jvmInternalName).isEqualTo("Outer\$Inner")

        val deprecated = FakeApiModifiers(modifiers = setOf(ApiModifier.DEPRECATED))
        assertThat(deprecated.isDeprecated).isTrue()
        assertThat(FakeApiModifiers().isDeprecated).isFalse()

        assertThat(
                listOf(
                        ApiTargetLanguage.KOTLIN,
                        ApiTargetLanguage.JAVA,
                        ApiTargetLanguage.BYTECODE,
                    )
                    .map { it.name to it.toString() }
            )
            .containsExactly(
                "kotlin" to "kotlin",
                "java" to "java",
                "bytecode" to "bytecode",
            )
        assertThat(
                listOf(
                        ApiModifier.SYNCHRONIZED,
                        ApiModifier.NATIVE,
                        ApiModifier.TRANSIENT,
                        ApiModifier.VOLATILE,
                        ApiModifier.STRICTFP,
                        ApiModifier.DEFAULT,
                        ApiModifier.VARARG,
                        ApiModifier.DEPRECATED,
                    )
                    .map { it.name to it.toString() }
            )
            .containsExactly(
                "synchronized" to "synchronized",
                "native" to "native",
                "transient" to "transient",
                "volatile" to "volatile",
                "strictfp" to "strictfp",
                "default" to "default",
                "vararg" to "vararg",
                "deprecated" to "deprecated",
            )
    }

    @Test
    fun `SignatureParseOptions defaults, builder, toBuilder, equality, and toString`() {
        val defaults = SignatureParseOptions.DEFAULT
        assertThat(defaults.legacyFormatSpecifier).isNull()
        assertThat(defaults.diagnosticHandler).isNull()

        val handler = Consumer<ApiDiagnostic> {}
        val custom =
            defaults
                .toBuilder()
                .setLegacyFormatSpecifier("2.0")
                .setDiagnosticHandler(handler)
                .build()
        assertThat(custom.legacyFormatSpecifier).isEqualTo("2.0")
        assertThat(custom.diagnosticHandler).isSameInstanceAs(handler)

        val copy = custom.toBuilder().build()
        assertThat(custom).isEqualTo(copy)
        assertThat(custom.hashCode()).isEqualTo(copy.hashCode())
        assertThat(custom).isNotEqualTo(defaults)
        assertThat(custom).isNotEqualTo(custom.toBuilder().setLegacyFormatSpecifier("3.0").build())
        assertThat(custom).isNotEqualTo(custom.toBuilder().setDiagnosticHandler(null).build())
        assertThat(custom.toString()).contains("legacyFormatSpecifier=2.0")
        assertThat(custom.toString()).contains("diagnosticHandler=$handler")
    }

    @Test
    fun `SignatureReader stream validation rejects empty inputs`() {
        assertThrows(IllegalArgumentException::class.java) {
            SignatureReader.streamClasses(emptyList())
        }
        assertThrows(IllegalArgumentException::class.java) {
            SignatureReader.streamClasses(emptyList(), SignatureStreamOptions.DEFAULT)
        }
    }

    @Test
    fun `SignatureParseException preserves message, cause, and optional fileLocation`() {
        val simple = SignatureParseException("bad token")
        assertThat(simple.message).isEqualTo("bad token")
        assertThat(simple.cause).isNull()
        assertThat(simple.fileLocation).isNull()

        val root = IllegalStateException("root")
        val wrapped = SignatureParseException("wrapped", root)
        assertThat(wrapped.message).isEqualTo("wrapped")
        assertThat(wrapped.cause).isSameInstanceAs(root)
        assertThat(wrapped.fileLocation).isNull()

        val location =
            object : ApiFileLocation {
                override val filename: String = "broken.txt"
                override val line: Int = 7
                override val characterPosition: Int = 3
            }
        val located = SignatureParseException("located", root, location)
        assertThat(located.message).isEqualTo("located")
        assertThat(located.cause).isSameInstanceAs(root)
        assertThat(located.fileLocation).isSameInstanceAs(location)
    }

    @Test
    fun `SignatureReader rejects empty inputs and reports missing providers`() {
        assertThrows(IllegalArgumentException::class.java) { SignatureReader.parse(emptyList()) }
        assertThrows(IllegalArgumentException::class.java) {
            SignatureReader.parse(emptyList(), SignatureParseOptions.DEFAULT)
        }
        assertThrows(IllegalArgumentException::class.java) {
            SignatureReader.parseFiles(emptyList())
        }
        assertThrows(IllegalArgumentException::class.java) {
            SignatureReader.parseFiles(emptyList(), SignatureParseOptions.DEFAULT)
        }

        val readerEx =
            assertThrows(IllegalStateException::class.java) {
                SignatureReader.parse(SignatureInput.fromText("api.txt", ""))
            }
        assertThat(readerEx.message).contains("SignatureReaderProvider")

        val streamEx =
            assertThrows(IllegalStateException::class.java) {
                SignatureReader.streamClasses(listOf(SignatureInput.fromText("api.txt", "")))
            }
        assertThat(streamEx.message).contains("SignatureStreamProvider")

        val deltaEx =
            assertThrows(IllegalStateException::class.java) {
                SignatureReader.streamEnrichedDelta(
                    listOf(SignatureInput.fromText("base.txt", "")),
                    listOf(SignatureInput.fromText("delta.txt", "")),
                    SignatureStreamOptions.DEFAULT,
                )
            }
        assertThat(deltaEx.message).contains("SignatureStreamProvider")
    }

    @Test
    fun `SignatureReader discovers ServiceLoader providers independently and propagates SignatureParseException`() {
        val originalTccl = Thread.currentThread().contextClassLoader
        val readerOnlyLoader =
            createServiceClassLoader(
                parent = originalTccl,
                serviceClass = SignatureReaderProvider::class.java,
                providerClass = TestSignatureReaderProvider::class.java,
            )

        Thread.currentThread().contextClassLoader = readerOnlyLoader
        try {
            val file = tempFolder.newFile("good.txt").apply { writeText("ok", Charsets.UTF_8) }
            val codebase = SignatureReader.parseFiles(listOf(file))
            assertThat(codebase.allPackages.map { it.qualifiedName }).containsExactly(file.path)
            assertThat(TestSignatureReaderProvider.lastParseOptions)
                .isSameInstanceAs(SignatureParseOptions.DEFAULT)

            val parseOptions =
                SignatureParseOptions.builder()
                    .setLegacyFormatSpecifier("2.0")
                    .setDiagnosticHandler {}
                    .build()
            val singleInput = SignatureInput.fromText("single-parse.txt", "ok")
            SignatureReader.parse(singleInput, parseOptions)
            assertThat(TestSignatureReaderProvider.lastParseOptions).isSameInstanceAs(parseOptions)

            TestSignatureReaderProvider.lastParseOptions = null
            SignatureReader.parse(listOf(singleInput), parseOptions)
            assertThat(TestSignatureReaderProvider.lastParseOptions).isSameInstanceAs(parseOptions)

            TestSignatureReaderProvider.lastParseOptions = null
            SignatureReader.parseFiles(listOf(file), parseOptions)
            assertThat(TestSignatureReaderProvider.lastParseOptions).isSameInstanceAs(parseOptions)

            // Verify the default single-argument SPI bridge delegates with DEFAULT options.
            val directProvider: SignatureReaderProvider = TestSignatureReaderProvider()
            directProvider.parse(listOf(singleInput))
            assertThat(TestSignatureReaderProvider.lastParseOptions)
                .isSameInstanceAs(SignatureParseOptions.DEFAULT)

            val parseEx =
                assertThrows(SignatureParseException::class.java) {
                    SignatureReader.parse(SignatureInput.fromText("bad.txt", "FAIL"))
                }
            assertThat(parseEx.message).contains("bad.txt")

            // Registering only SignatureReaderProvider must not satisfy streaming lookups.
            val missingStreamEx =
                assertThrows(IllegalStateException::class.java) {
                    SignatureReader.streamClasses(listOf(SignatureInput.fromText("a.txt", "")))
                }
            assertThat(missingStreamEx.message).contains("SignatureStreamProvider")
        } finally {
            TestSignatureReaderProvider.lastParseOptions = null
            Thread.currentThread().contextClassLoader = originalTccl
        }

        val streamOnlyLoader =
            createServiceClassLoader(
                parent = originalTccl,
                serviceClass = SignatureStreamProvider::class.java,
                providerClass = TestSignatureStreamProvider::class.java,
            )

        Thread.currentThread().contextClassLoader = streamOnlyLoader
        try {
            // Registering only SignatureStreamProvider must not satisfy eager parse lookups.
            val missingReaderEx =
                assertThrows(IllegalStateException::class.java) {
                    SignatureReader.parse(SignatureInput.fromText("a.txt", ""))
                }
            assertThat(missingReaderEx.message).contains("SignatureReaderProvider")

            val streamed =
                SignatureReader.streamClasses(listOf(SignatureInput.fromText("a.txt", ""))).toList()
            assertThat(streamed.map { it.qualifiedName }).containsExactly("test.a.txt")

            val customOptions =
                SignatureStreamOptions.builder().setAnnotationMode(AnnotationMode.NONE).build()
            val singleCustom =
                SignatureReader.streamClasses(
                        listOf(SignatureInput.fromText("single.txt", "")),
                        customOptions,
                    )
                    .toList()
            assertThat(singleCustom.map { it.qualifiedName }).containsExactly("test.single.txt")
            assertThat(TestSignatureStreamProvider.lastOptions).isEqualTo(customOptions)

            val delta =
                SignatureReader.streamEnrichedDelta(
                        listOf(SignatureInput.fromText("base.txt", "")),
                        listOf(SignatureInput.fromText("delta.txt", "")),
                        SignatureStreamOptions.DEFAULT,
                    )
                    .toList()
            assertThat(delta.map { it.qualifiedName }).containsExactly("test.delta.txt")

            val predicate = Predicate<ApiClassHeader> { true }
            val observer = Consumer<ApiClass> {}
            val observedOptions =
                SignatureStreamOptions.builder().setShouldAllowClassModifierChanges(true).build()
            val observedDelta =
                SignatureReader.streamEnrichedDelta(
                        listOf(SignatureInput.fromText("base.txt", "")),
                        listOf(SignatureInput.fromText("delta2.txt", "")),
                        predicate,
                        observer,
                        observedOptions,
                    )
                    .toList()
            assertThat(observedDelta.map { it.qualifiedName }).containsExactly("test.delta2.txt")
            assertThat(TestSignatureStreamProvider.lastPredicate).isSameInstanceAs(predicate)
            assertThat(TestSignatureStreamProvider.lastObserver).isSameInstanceAs(observer)
            assertThat(TestSignatureStreamProvider.lastOptions).isSameInstanceAs(observedOptions)
        } finally {
            TestSignatureStreamProvider.lastOptions = null
            TestSignatureStreamProvider.lastPredicate = null
            TestSignatureStreamProvider.lastObserver = null
            Thread.currentThread().contextClassLoader = originalTccl
        }
    }

    @Test
    fun `SignatureReader caches ServiceLoader providers from its own classloader`() {
        val readerServiceUrl =
            writeServiceDescriptor(
                SignatureReaderProvider::class.java,
                CountingSignatureReaderProvider::class.java,
            )
        val streamServiceUrl =
            writeServiceDescriptor(
                SignatureStreamProvider::class.java,
                CountingSignatureStreamProvider::class.java,
            )
        val readerLookupCount = AtomicInteger()
        val streamLookupCount = AtomicInteger()
        val isolatedLoader =
            createIsolatedReaderClassLoader(
                readerServiceUrl = readerServiceUrl,
                streamServiceUrl = streamServiceUrl,
                onReaderLookup = { readerLookupCount.incrementAndGet() },
                onStreamLookup = { streamLookupCount.incrementAndGet() },
            )

        CountingSignatureReaderProvider.instantiationCount.set(0)
        CountingSignatureStreamProvider.instantiationCount.set(0)
        try {
            val isolatedReader = isolatedLoader.loadClass(SignatureReader::class.java.name)
            val parseMethod = isolatedReader.getMethod("parse", SignatureInput::class.java)
            val first =
                parseMethod.invoke(null, SignatureInput.fromText("first.txt", "ok")) as ApiCodebase
            val second =
                parseMethod.invoke(null, SignatureInput.fromText("second.txt", "ok")) as ApiCodebase

            assertThat(first.allPackages.map { it.qualifiedName }).containsExactly("first.txt")
            assertThat(second.allPackages.map { it.qualifiedName }).containsExactly("second.txt")
            assertThat(readerLookupCount.get()).isEqualTo(1)
            assertThat(CountingSignatureReaderProvider.instantiationCount.get()).isEqualTo(1)
            assertThat(streamLookupCount.get()).isEqualTo(0)

            val streamMethod = isolatedReader.getMethod("streamClasses", List::class.java)
            @Suppress("UNCHECKED_CAST")
            val firstStream =
                streamMethod.invoke(null, listOf(SignatureInput.fromText("s1.txt", "ok")))
                    as Stream<ApiClass>
            @Suppress("UNCHECKED_CAST")
            val secondStream =
                streamMethod.invoke(null, listOf(SignatureInput.fromText("s2.txt", "ok")))
                    as Stream<ApiClass>

            assertThat(firstStream.use { it.toList() }.map { it.qualifiedName })
                .containsExactly("stream.s1.txt")
            assertThat(secondStream.use { it.toList() }.map { it.qualifiedName })
                .containsExactly("stream.s2.txt")
            assertThat(streamLookupCount.get()).isEqualTo(1)
            assertThat(CountingSignatureStreamProvider.instantiationCount.get()).isEqualTo(1)
        } finally {
            CountingSignatureReaderProvider.instantiationCount.set(0)
            CountingSignatureStreamProvider.instantiationCount.set(0)
        }
    }

    @Test
    fun `SignatureReader does not cache thread context classloader providers`() {
        val originalTccl = Thread.currentThread().contextClassLoader
        val firstReaderLoader =
            createServiceClassLoader(
                parent = originalTccl,
                serviceClass = SignatureReaderProvider::class.java,
                providerClass = TestSignatureReaderProvider::class.java,
            )
        val secondReaderLoader =
            createServiceClassLoader(
                parent = originalTccl,
                serviceClass = SignatureReaderProvider::class.java,
                providerClass = AlternateSignatureReaderProvider::class.java,
            )
        val firstStreamLoader =
            createServiceClassLoader(
                parent = originalTccl,
                serviceClass = SignatureStreamProvider::class.java,
                providerClass = TestSignatureStreamProvider::class.java,
            )
        val secondStreamLoader =
            createServiceClassLoader(
                parent = originalTccl,
                serviceClass = SignatureStreamProvider::class.java,
                providerClass = AlternateSignatureStreamProvider::class.java,
            )

        try {
            Thread.currentThread().contextClassLoader = firstReaderLoader
            val first = SignatureReader.parse(SignatureInput.fromText("api.txt", "ok"))
            assertThat(first.allPackages.map { it.qualifiedName }).containsExactly("api.txt")

            Thread.currentThread().contextClassLoader = secondReaderLoader
            val second = SignatureReader.parse(SignatureInput.fromText("api.txt", "ok"))
            assertThat(second.allPackages.map { it.qualifiedName }).containsExactly("alt.api.txt")

            Thread.currentThread().contextClassLoader = firstStreamLoader
            val firstStream =
                SignatureReader.streamClasses(listOf(SignatureInput.fromText("api.txt", "ok")))
                    .use { it.toList() }
            assertThat(firstStream.map { it.qualifiedName }).containsExactly("test.api.txt")

            Thread.currentThread().contextClassLoader = secondStreamLoader
            val secondStream =
                SignatureReader.streamClasses(listOf(SignatureInput.fromText("api.txt", "ok")))
                    .use { it.toList() }
            assertThat(secondStream.map { it.qualifiedName }).containsExactly("alt.api.txt")
        } finally {
            TestSignatureReaderProvider.lastParseOptions = null
            TestSignatureStreamProvider.lastOptions = null
            Thread.currentThread().contextClassLoader = originalTccl
        }

        assertThrows(IllegalStateException::class.java) {
            SignatureReader.parse(SignatureInput.fromText("api.txt", "ok"))
        }
        assertThrows(IllegalStateException::class.java) {
            SignatureReader.streamClasses(listOf(SignatureInput.fromText("api.txt", "ok")))
        }
    }

    @Test
    fun `SignatureReader selects first ServiceLoader provider without instantiating later providers`() {
        val readerServiceUrl =
            writeServiceDescriptor(
                SignatureReaderProvider::class.java,
                TestSignatureReaderProvider::class.java,
                CountingSignatureReaderProvider::class.java,
            )
        val streamServiceUrl =
            writeServiceDescriptor(
                SignatureStreamProvider::class.java,
                TestSignatureStreamProvider::class.java,
                CountingSignatureStreamProvider::class.java,
            )
        val isolatedLoader =
            createIsolatedReaderClassLoader(
                readerServiceUrl = readerServiceUrl,
                streamServiceUrl = streamServiceUrl,
            )

        val originalTccl = Thread.currentThread().contextClassLoader
        CountingSignatureReaderProvider.instantiationCount.set(0)
        CountingSignatureStreamProvider.instantiationCount.set(0)
        try {
            // Own-classloader cached lookup must select the first registered provider lazily
            // without instantiating subsequent entries.
            val isolatedReader = isolatedLoader.loadClass(SignatureReader::class.java.name)
            val parseMethod = isolatedReader.getMethod("parse", SignatureInput::class.java)
            val ownParsed =
                parseMethod.invoke(null, SignatureInput.fromText("own.txt", "ok")) as ApiCodebase
            assertThat(ownParsed.allPackages.map { it.qualifiedName }).containsExactly("own.txt")
            assertThat(CountingSignatureReaderProvider.instantiationCount.get()).isEqualTo(0)

            val streamMethod = isolatedReader.getMethod("streamClasses", List::class.java)
            @Suppress("UNCHECKED_CAST")
            val ownStream =
                streamMethod.invoke(null, listOf(SignatureInput.fromText("own.txt", "ok")))
                    as Stream<ApiClass>
            assertThat(ownStream.use { it.toList() }.map { it.qualifiedName })
                .containsExactly("test.own.txt")
            assertThat(CountingSignatureStreamProvider.instantiationCount.get()).isEqualTo(0)

            // Thread context classloader fallback must likewise pick the first provider lazily.
            Thread.currentThread().contextClassLoader =
                createServiceClassLoader(
                    parent = originalTccl,
                    serviceClass = SignatureReaderProvider::class.java,
                    providerClasses =
                        listOf(
                            TestSignatureReaderProvider::class.java,
                            CountingSignatureReaderProvider::class.java,
                        ),
                )
            val tcclParsed = SignatureReader.parse(SignatureInput.fromText("tccl.txt", "ok"))
            assertThat(tcclParsed.allPackages.map { it.qualifiedName }).containsExactly("tccl.txt")
            assertThat(CountingSignatureReaderProvider.instantiationCount.get()).isEqualTo(0)

            Thread.currentThread().contextClassLoader =
                createServiceClassLoader(
                    parent = originalTccl,
                    serviceClass = SignatureStreamProvider::class.java,
                    providerClasses =
                        listOf(
                            TestSignatureStreamProvider::class.java,
                            CountingSignatureStreamProvider::class.java,
                        ),
                )
            val tcclStreamed =
                SignatureReader.streamClasses(listOf(SignatureInput.fromText("tccl.txt", "ok")))
                    .use { it.toList() }
            assertThat(tcclStreamed.map { it.qualifiedName }).containsExactly("test.tccl.txt")
            assertThat(CountingSignatureStreamProvider.instantiationCount.get()).isEqualTo(0)
        } finally {
            TestSignatureReaderProvider.lastParseOptions = null
            TestSignatureStreamProvider.lastOptions = null
            CountingSignatureReaderProvider.instantiationCount.set(0)
            CountingSignatureStreamProvider.instantiationCount.set(0)
            Thread.currentThread().contextClassLoader = originalTccl
        }
    }

    /**
     * Creates a child-first [ClassLoader] loading an isolated copy of [SignatureReader] with
     * [readerServiceUrl] and [streamServiceUrl] exposed as its `META-INF/services` descriptors.
     */
    private fun createIsolatedReaderClassLoader(
        readerServiceUrl: URL,
        streamServiceUrl: URL,
        onReaderLookup: () -> Unit = {},
        onStreamLookup: () -> Unit = {},
    ): ClassLoader {
        val readerServiceResource = "META-INF/services/${SignatureReaderProvider::class.java.name}"
        val streamServiceResource = "META-INF/services/${SignatureStreamProvider::class.java.name}"
        val readerName = SignatureReader::class.java.name
        val parent = SignatureReader::class.java.classLoader
        return object : ClassLoader(parent) {
            override fun loadClass(name: String, resolve: Boolean): Class<*> {
                if (name == readerName || name.startsWith("$readerName\$")) {
                    synchronized(getClassLoadingLock(name)) {
                        val existing = findLoadedClass(name)
                        if (existing != null) {
                            return existing
                        }
                        val resourcePath = "${name.replace('.', '/')}.class"
                        val bytes =
                            checkNotNull(parent.getResourceAsStream(resourcePath)) {
                                    "Missing class bytes for $resourcePath"
                                }
                                .use { it.readBytes() }
                        val defined = defineClass(name, bytes, 0, bytes.size)
                        if (resolve) {
                            resolveClass(defined)
                        }
                        return defined
                    }
                }
                return super.loadClass(name, resolve)
            }

            override fun getResources(name: String): Enumeration<URL> =
                when (name) {
                    readerServiceResource -> {
                        onReaderLookup()
                        Collections.enumeration(listOf(readerServiceUrl))
                    }
                    streamServiceResource -> {
                        onStreamLookup()
                        Collections.enumeration(listOf(streamServiceUrl))
                    }
                    else -> super.getResources(name)
                }
        }
    }

    /** Writes a `META-INF/services` file for [serviceClass] listing [providerClasses] in order. */
    private fun <T> writeServiceDescriptor(
        serviceClass: Class<T>,
        vararg providerClasses: Class<out T>,
    ): URL {
        val servicesDir = File(tempFolder.newFolder(), "META-INF/services").apply { mkdirs() }
        val descriptor = File(servicesDir, serviceClass.name)
        descriptor.writeText(
            providerClasses.joinToString(separator = "\n", postfix = "\n") { it.name },
            Charsets.UTF_8,
        )
        return descriptor.toURI().toURL()
    }

    /** Creates a [ClassLoader] exposing a single [providerClass] for [serviceClass]. */
    private fun <T> createServiceClassLoader(
        parent: ClassLoader?,
        serviceClass: Class<T>,
        providerClass: Class<out T>,
    ): ClassLoader =
        createServiceClassLoader(
            parent = parent,
            serviceClass = serviceClass,
            providerClasses = listOf(providerClass),
        )

    /** Creates a [ClassLoader] exposing [providerClasses] in order for [serviceClass]. */
    private fun <T> createServiceClassLoader(
        parent: ClassLoader?,
        serviceClass: Class<T>,
        providerClasses: List<Class<out T>>,
    ): ClassLoader {
        val serviceResource = "META-INF/services/${serviceClass.name}"
        val serviceUrl = writeServiceDescriptor(serviceClass, *providerClasses.toTypedArray())
        return object : ClassLoader(parent) {
            override fun getResources(name: String): Enumeration<URL> =
                if (name == serviceResource) {
                    Collections.enumeration(listOf(serviceUrl))
                } else {
                    super.getResources(name)
                }
        }
    }

    class CountingSignatureReaderProvider : SignatureReaderProvider {
        init {
            instantiationCount.incrementAndGet()
        }

        override fun parse(
            inputs: List<SignatureInput>,
            options: SignatureParseOptions,
        ): ApiCodebase = FakeApiCodebase(inputs.map { FakeApiPackage(it.filename) })

        companion object {
            val instantiationCount = AtomicInteger()
        }
    }

    class CountingSignatureStreamProvider : SignatureStreamProvider {
        init {
            instantiationCount.incrementAndGet()
        }

        override fun streamClasses(
            inputs: List<SignatureInput>,
            options: SignatureStreamOptions,
        ): Stream<ApiClass> =
            inputs.stream().map { FakeApiClass("stream.${it.filename}", FakeApiPackage("stream")) }

        override fun streamEnrichedDelta(
            baseInputs: List<SignatureInput>,
            deltaInputs: List<SignatureInput>,
            shouldObserveBaseClass: Predicate<ApiClassHeader>?,
            baseClassObserver: Consumer<ApiClass>?,
            options: SignatureStreamOptions,
        ): Stream<ApiClass> = Stream.empty()

        companion object {
            val instantiationCount = AtomicInteger()
        }
    }

    class AlternateSignatureReaderProvider : SignatureReaderProvider {
        override fun parse(
            inputs: List<SignatureInput>,
            options: SignatureParseOptions,
        ): ApiCodebase = FakeApiCodebase(inputs.map { FakeApiPackage("alt.${it.filename}") })
    }

    class AlternateSignatureStreamProvider : SignatureStreamProvider {
        override fun streamClasses(
            inputs: List<SignatureInput>,
            options: SignatureStreamOptions,
        ): Stream<ApiClass> =
            inputs.stream().map { FakeApiClass("alt.${it.filename}", FakeApiPackage("alt")) }

        override fun streamEnrichedDelta(
            baseInputs: List<SignatureInput>,
            deltaInputs: List<SignatureInput>,
            shouldObserveBaseClass: Predicate<ApiClassHeader>?,
            baseClassObserver: Consumer<ApiClass>?,
            options: SignatureStreamOptions,
        ): Stream<ApiClass> = Stream.empty()
    }

    class TestSignatureReaderProvider : SignatureReaderProvider {
        override fun parse(
            inputs: List<SignatureInput>,
            options: SignatureParseOptions,
        ): ApiCodebase {
            lastParseOptions = options
            for (input in inputs) {
                if (input.readContents() == "FAIL") {
                    throw SignatureParseException("Simulated failure in ${input.filename}")
                }
            }
            return FakeApiCodebase(inputs.map { FakeApiPackage(it.filename) })
        }

        companion object {
            var lastParseOptions: SignatureParseOptions? = null
        }
    }

    class TestSignatureStreamProvider : SignatureStreamProvider {
        override fun streamClasses(
            inputs: List<SignatureInput>,
            options: SignatureStreamOptions,
        ): Stream<ApiClass> {
            lastOptions = options
            return inputs.stream().map {
                FakeApiClass("test.${it.filename}", FakeApiPackage("test"))
            }
        }

        override fun streamEnrichedDelta(
            baseInputs: List<SignatureInput>,
            deltaInputs: List<SignatureInput>,
            shouldObserveBaseClass: Predicate<ApiClassHeader>?,
            baseClassObserver: Consumer<ApiClass>?,
            options: SignatureStreamOptions,
        ): Stream<ApiClass> {
            lastPredicate = shouldObserveBaseClass
            lastObserver = baseClassObserver
            lastOptions = options
            return deltaInputs.stream().map {
                FakeApiClass("test.${it.filename}", FakeApiPackage("test"))
            }
        }

        companion object {
            var lastOptions: SignatureStreamOptions? = null
            var lastPredicate: Predicate<ApiClassHeader>? = null
            var lastObserver: Consumer<ApiClass>? = null
        }
    }
}
