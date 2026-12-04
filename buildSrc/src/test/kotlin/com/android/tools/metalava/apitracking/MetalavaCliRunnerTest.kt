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

package com.android.tools.metalava.apitracking

import com.google.common.truth.Truth.assertThat
import java.io.File
import org.gradle.api.GradleException
import org.gradle.testfixtures.ProjectBuilder
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Unit tests for [MetalavaCliRunner]. */
class MetalavaCliRunnerTest {

    @get:Rule val tempFolder = TemporaryFolder()

    @Test
    fun `quoteArgFileEntry quotes special Clikt characters including hash and preserves plain paths`() {
        assertThat(MetalavaCliRunner.quoteArgFileEntry("/tmp/plain/Foo.java"))
            .isEqualTo("/tmp/plain/Foo.java")
        assertThat(MetalavaCliRunner.quoteArgFileEntry("/tmp/ws#1/Foo.java"))
            .isEqualTo("\"/tmp/ws#1/Foo.java\"")
        assertThat(MetalavaCliRunner.quoteArgFileEntry("/tmp/with space/Foo.java"))
            .isEqualTo("\"/tmp/with space/Foo.java\"")
        assertThat(MetalavaCliRunner.quoteArgFileEntry("/tmp/it's/Foo.java"))
            .isEqualTo("\"/tmp/it's/Foo.java\"")
        assertThat(MetalavaCliRunner.quoteArgFileEntry("""/tmp/a"b\c/Foo.java"""))
            .isEqualTo(""""/tmp/a\"b\\c/Foo.java"""")
    }

    @Test
    fun `writeSourcesResponseFile writes deterministic quoted java and kotlin files only`() {
        val project = ProjectBuilder.builder().withProjectDir(tempFolder.root).build()
        val srcDir = File(tempFolder.root, "ws#1/src main")
        srcDir.mkdirs()
        val javaFile =
            File(srcDir, "pkg/B.java").apply {
                parentFile.mkdirs()
                writeText("package pkg; public class B {}\n")
            }
        val ktFile = File(srcDir, "pkg/A.kt").apply { writeText("package pkg\nclass A\n") }
        File(srcDir, "pkg/ignored.txt").writeText("ignored\n")

        val responseFile = File(tempFolder.root, "out/sources.rsp")
        val existingDirs =
            MetalavaCliRunner.writeSourcesResponseFile(project.files(srcDir), responseFile)

        assertThat(existingDirs).containsExactly(srcDir.absoluteFile.normalize())
        assertThat(responseFile.readLines(Charsets.UTF_8))
            .containsExactly(
                "\"${ktFile.absoluteFile.normalize().absolutePath}\"",
                "\"${javaFile.absoluteFile.normalize().absolutePath}\"",
            )
            .inOrder()
    }

    @Test
    fun `writeSourcesResponseFile fails with configured directories when none exist`() {
        val project = ProjectBuilder.builder().withProjectDir(tempFolder.root).build()
        val missingDir = File(tempFolder.root, "does-not-exist")
        val responseFile = File(tempFolder.root, "out/sources.rsp")

        val ex =
            assertThrows(GradleException::class.java) {
                MetalavaCliRunner.writeSourcesResponseFile(project.files(missingDir), responseFile)
            }
        assertThat(ex.message).contains(missingDir.absolutePath)
    }

    @Test
    fun `boundLines preserves short output and truncates oversized output`() {
        assertThat(MetalavaCliRunner.boundLines("")).isEqualTo("" to false)
        assertThat(MetalavaCliRunner.boundLines("a\nb")).isEqualTo("a\nb" to false)

        val total = MetalavaCliRunner.MAX_EXCEPTION_OUTPUT_LINES + 25
        val bigText = (1..total).joinToString("\n") { "line-$it" }
        val (bounded, truncated) = MetalavaCliRunner.boundLines(bigText)
        assertThat(truncated).isTrue()
        assertThat(bounded).contains("line-1")
        assertThat(bounded).contains("line-${MetalavaCliRunner.MAX_EXCEPTION_OUTPUT_LINES}")
        assertThat(bounded)
            .doesNotContain("line-${MetalavaCliRunner.MAX_EXCEPTION_OUTPUT_LINES + 1}")
        assertThat(bounded).contains("... (25 more lines omitted)")
    }

    @Test
    fun `singleOptionalFile handles empty, missing, single existing, and rejects multiple files`() {
        val project = ProjectBuilder.builder().withProjectDir(tempFolder.root).build()

        val empty = project.objects.fileCollection()
        assertThat(empty.singleOptionalFile("prop")).isNull()

        val missing = File(tempFolder.root, "missing.txt")
        assertThat(project.objects.fileCollection().from(missing).singleOptionalFile("prop"))
            .isNull()

        val existingA = File(tempFolder.root, "a.txt").apply { writeText("a\n") }
        val existingB = File(tempFolder.root, "b.txt").apply { writeText("b\n") }
        assertThat(project.objects.fileCollection().from(existingA).singleOptionalFile("prop"))
            .isEqualTo(existingA)

        val ex =
            assertThrows(GradleException::class.java) {
                project.objects
                    .fileCollection()
                    .from(existingA, existingB)
                    .singleOptionalFile("checkedInApiFiles")
            }
        assertThat(ex.message).contains("Expected at most one file for 'checkedInApiFiles'")
        assertThat(ex.message).contains("a.txt")
        assertThat(ex.message).contains("b.txt")
    }

    @Test
    fun `withSilentBaselinePlaceholder creates, cleans empty placeholder on failure, and preserves existing`() {
        // Creates parent directories and placeholder file when missing, keeping written content on
        // success.
        val created = File(tempFolder.root, "nested/api/compat-baseline.txt")
        MetalavaCliRunner.withSilentBaselinePlaceholder(created) {
            assertThat(created.isFile).isTrue()
            created.writeText("// Baseline format: 1.0\n")
        }
        assertThat(created.readText()).isEqualTo("// Baseline format: 1.0\n")

        // Cleans up an empty placeholder if block throws before writing anything.
        val failedEmpty = File(tempFolder.root, "failed/api/lint-baseline.txt")
        assertThrows(IllegalStateException::class.java) {
            MetalavaCliRunner.withSilentBaselinePlaceholder(failedEmpty) {
                assertThat(failedEmpty.isFile).isTrue()
                throw IllegalStateException("boom")
            }
        }
        assertThat(failedEmpty.exists()).isFalse()

        // Preserves an already-existing baseline file (even if empty) when block throws.
        val preExisting =
            File(tempFolder.root, "existing/compat-baseline.txt").apply {
                parentFile.mkdirs()
                writeText("existing content\n")
            }
        assertThrows(IllegalStateException::class.java) {
            MetalavaCliRunner.withSilentBaselinePlaceholder(preExisting) {
                throw IllegalStateException("boom")
            }
        }
        assertThat(preExisting.isFile).isTrue()
        assertThat(preExisting.readText()).isEqualTo("existing content\n")

        // Handles paths whose parentFile is null without throwing a NullPointerException.
        val noParentFile =
            object : File(tempFolder.root, "no-parent-baseline.txt") {
                override fun getParentFile(): File? = null
            }
        MetalavaCliRunner.withSilentBaselinePlaceholder(noParentFile) {
            assertThat(noParentFile.isFile).isTrue()
            noParentFile.writeText("ok\n")
        }
        assertThat(noParentFile.readText()).isEqualTo("ok\n")
    }
}
