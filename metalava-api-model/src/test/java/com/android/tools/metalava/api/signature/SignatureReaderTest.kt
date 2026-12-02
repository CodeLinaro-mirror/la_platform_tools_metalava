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

import com.android.tools.metalava.api.model.ApiCodebase
import com.android.tools.metalava.api.model.ApiModifier
import com.android.tools.metalava.api.model.ApiTargetLanguage
import com.android.tools.metalava.api.model.FakeApiClass
import com.android.tools.metalava.api.model.FakeApiCodebase
import com.android.tools.metalava.api.model.FakeApiModifiers
import com.android.tools.metalava.api.model.FakeApiPackage
import com.android.tools.metalava.api.model.InternalMetalavaModelApi
import com.android.tools.metalava.api.model.isDeprecated
import com.google.common.truth.Truth.assertThat
import java.io.ByteArrayInputStream
import java.io.File
import java.net.URL
import java.util.Collections
import java.util.Enumeration
import java.util.function.Predicate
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
    fun `SignatureParseException preserves message and cause`() {
        val simple = SignatureParseException("bad token")
        assertThat(simple.message).isEqualTo("bad token")
        assertThat(simple.cause).isNull()

        val root = IllegalStateException("root")
        val wrapped = SignatureParseException("wrapped", root)
        assertThat(wrapped.message).isEqualTo("wrapped")
        assertThat(wrapped.cause).isSameInstanceAs(root)
    }

    @Test
    fun `SignatureReader rejects empty inputs and reports missing provider`() {
        assertThrows(IllegalArgumentException::class.java) { SignatureReader.parse(emptyList()) }
        assertThrows(IllegalArgumentException::class.java) {
            SignatureReader.parseFiles(emptyList())
        }

        val ex =
            assertThrows(IllegalStateException::class.java) {
                SignatureReader.parse(SignatureInput.fromText("api.txt", ""))
            }
        assertThat(ex.message).contains("SignatureReaderProvider")
    }

    @Test
    fun `SignatureReader discovers ServiceLoader provider and propagates SignatureParseException`() {
        val servicesDir =
            File(tempFolder.newFolder("services-root"), "META-INF/services").apply { mkdirs() }
        File(servicesDir, SignatureReaderProvider::class.java.name)
            .writeText("${TestSignatureReaderProvider::class.java.name}\n", Charsets.UTF_8)
        val serviceUrl = File(servicesDir, SignatureReaderProvider::class.java.name).toURI().toURL()

        val originalTccl = Thread.currentThread().contextClassLoader
        val testLoader =
            object : ClassLoader(originalTccl) {
                override fun getResources(name: String): Enumeration<URL> =
                    if (name == "META-INF/services/${SignatureReaderProvider::class.java.name}") {
                        Collections.enumeration(listOf(serviceUrl))
                    } else {
                        super.getResources(name)
                    }
            }

        Thread.currentThread().contextClassLoader = testLoader
        try {
            val file = tempFolder.newFile("good.txt").apply { writeText("ok", Charsets.UTF_8) }
            val codebase = SignatureReader.parseFiles(listOf(file))
            assertThat(codebase.allPackages.map { it.qualifiedName }).containsExactly(file.path)

            val parseEx =
                assertThrows(SignatureParseException::class.java) {
                    SignatureReader.parse(SignatureInput.fromText("bad.txt", "FAIL"))
                }
            assertThat(parseEx.message).contains("bad.txt")
        } finally {
            Thread.currentThread().contextClassLoader = originalTccl
        }
    }

    class TestSignatureReaderProvider : SignatureReaderProvider {
        override fun parse(inputs: List<SignatureInput>): ApiCodebase {
            for (input in inputs) {
                if (input.readContents() == "FAIL") {
                    throw SignatureParseException("Simulated failure in ${input.filename}")
                }
            }
            return FakeApiCodebase(inputs.map { FakeApiPackage(it.filename) })
        }
    }
}
