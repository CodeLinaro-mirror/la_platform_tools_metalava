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
import java.io.FileFilter
import kotlin.random.Random
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Unit tests for [ApiVersion] and [ApiVersionSelector]. */
class ApiVersionSelectorTest {

    @get:Rule val tempFolder = TemporaryFolder()

    @Test
    fun `ApiVersion numeric and prerelease ordering`() {
        val ordered =
            listOf(
                "0.9",
                "1.0-alpha1",
                "1.0-alpha2",
                "1.0-alpha9",
                "1.0-alpha10",
                "1.0-beta01",
                "1.0-rc01",
                "1.0",
                "1.0.1-alpha01",
                "1.0.1",
                "1.1",
                "1.2",
                "1.10",
                "2.0-alpha01",
                "2.0",
            )
        val parsed = ordered.map { ApiVersion.parse(it) }
        assertThat(parsed.reversed().sorted()).isEqualTo(parsed)
        assertThat(parsed.shuffled(Random(0)).sorted()).isEqualTo(parsed)
    }

    @Test
    fun `ApiVersion rejects malformed and overflowing version strings`() {
        val invalid =
            listOf(
                "",
                "1",
                "1.0.0.0",
                "v1.0",
                "1.0-SNAPSHOT",
                "1.0-alpha",
                "1.0-gamma01",
                "latest",
                "1.0.txt",
                "99999999999999999999.0",
                "1.0-alpha99999999999999999999",
            )
        for (raw in invalid) {
            val ex =
                assertThrows("Expected failure for '$raw'", IllegalArgumentException::class.java) {
                    ApiVersion.parse(raw)
                }
            assertThat(ex.message).contains("Invalid API version '$raw'")
        }
    }

    @Test
    fun `ApiVersion constructor enforces invariants`() {
        assertThrows(IllegalArgumentException::class.java) {
            ApiVersion(major = -1, minor = 0, patch = 0, stage = null, stageNum = null)
        }
        assertThrows(IllegalArgumentException::class.java) {
            ApiVersion(
                major = 1,
                minor = 0,
                patch = 0,
                stage = ApiVersion.Stage.ALPHA,
                stageNum = null,
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            ApiVersion(major = 1, minor = 0, patch = 0, stage = null, stageNum = 1)
        }
        assertThrows(IllegalArgumentException::class.java) {
            ApiVersion(
                major = 1,
                minor = 0,
                patch = 0,
                stage = ApiVersion.Stage.ALPHA,
                stageNum = -1,
            )
        }
    }

    @Test
    fun `selectLatest returns null when inputs are missing or empty and still validates apiVersion`() {
        val missingFile = File(tempFolder.root, "does-not-exist.txt")
        assertThat(ApiVersionSelector.selectLatest(emptyList(), "1.0")).isNull()
        assertThat(ApiVersionSelector.selectLatest(listOf(missingFile), "1.0")).isNull()

        assertThrows(IllegalArgumentException::class.java) {
            ApiVersionSelector.selectLatest(emptyList(), "not-a-version")
        }
    }

    @Test
    fun `selectLatest picks highest numeric SemVer version and ignores directories and non-txt files`() {
        val dir = tempFolder.newFolder("released")
        val nestedDir = File(dir, "nested-surface").apply { mkdirs() }
        File(nestedDir, "9.9.txt").writeText("// other surface\n")
        val readme = File(dir, "README.md").apply { writeText("ignored\n") }

        val files =
            listOf(
                    "1.0-alpha01.txt",
                    "1.0-alpha9.txt",
                    "1.0-alpha10.txt",
                    "1.0-beta01.txt",
                    "1.0-rc01.txt",
                    "1.0.txt",
                    "1.2.txt",
                    "1.10.txt",
                )
                .map { File(dir, it).apply { writeText("// sig\n") } }
        val allEntries = files + listOf(nestedDir, readme)

        // Equal to currentVersion (immediately after finalizing a release before bumping
        // apiVersion).
        assertThat(ApiVersionSelector.selectLatest(allEntries, "1.10")?.name).isEqualTo("1.10.txt")

        // Strictly below currentVersion.
        assertThat(ApiVersionSelector.selectLatest(allEntries, "1.11")?.name).isEqualTo("1.10.txt")
    }

    @Test
    fun `selectLatest fails fast on snapshot newer than configured apiVersion`() {
        val dir = tempFolder.newFolder("released-newer")
        val files =
            listOf("1.0.txt", "1.1.txt").map { File(dir, it).apply { writeText("// sig\n") } }

        val ex =
            assertThrows(IllegalArgumentException::class.java) {
                ApiVersionSelector.selectLatest(files, "1.0")
            }
        assertThat(ex.message).contains("1.1.txt")
        assertThat(ex.message).contains("1.0")
        assertThat(ex.message).contains("Bump apiVersion")
    }

    @Test
    fun `selectLatest fails fast on ambiguous normalized filenames`() {
        val dir = tempFolder.newFolder("released-dup")
        val files =
            listOf("1.0.txt", "1.0.0.txt").map { File(dir, it).apply { writeText("// sig\n") } }

        val ex =
            assertThrows(IllegalArgumentException::class.java) {
                ApiVersionSelector.selectLatest(files, "1.1")
            }
        assertThat(ex.message).contains("Ambiguous released API files")
        assertThat(ex.message).contains("1.0.0.txt")
        assertThat(ex.message).contains("1.0.txt")
    }

    @Test
    fun `selectLatest fails fast on ambiguous prerelease zero-padding`() {
        val dir = tempFolder.newFolder("released-dup-pre")
        val files =
            listOf("1.0-alpha1.txt", "1.0-alpha01.txt").map {
                File(dir, it).apply { writeText("// sig\n") }
            }

        val ex =
            assertThrows(IllegalArgumentException::class.java) {
                ApiVersionSelector.selectLatest(files, "1.0")
            }
        assertThat(ex.message).contains("Ambiguous released API files")
    }

    @Test
    fun `selectLatest fails fast on non-matching txt filename`() {
        val dir = tempFolder.newFolder("released-bad")
        val badFile = File(dir, "latest.txt").apply { writeText("// sig\n") }

        val ex =
            assertThrows(IllegalArgumentException::class.java) {
                ApiVersionSelector.selectLatest(listOf(badFile), "1.0")
            }
        assertThat(ex.message).contains("Invalid API version 'latest'")
    }

    @Test
    fun `validateForFinalization enforces immutability and strict monotonicity`() {
        val missingDir = File(tempFolder.root, "released-missing")
        assertThat(ApiVersionSelector.validateForFinalization(missingDir, "1.0-alpha01"))
            .isEqualTo(ApiVersion.parse("1.0-alpha01"))

        val dir = tempFolder.newFolder("released-finalize")
        assertThat(ApiVersionSelector.validateForFinalization(dir, "1.0-alpha01"))
            .isEqualTo(ApiVersion.parse("1.0-alpha01"))

        File(dir, "1.0-alpha01.txt").writeText("// sig\n")
        assertThat(ApiVersionSelector.validateForFinalization(dir, "1.0"))
            .isEqualTo(ApiVersion.parse("1.0"))

        File(dir, "1.0.txt").writeText("// sig\n")

        // Immutability: exact match and normalized match both fail.
        val dupExact =
            assertThrows(IllegalArgumentException::class.java) {
                ApiVersionSelector.validateForFinalization(dir, "1.0")
            }
        assertThat(dupExact.message).contains("immutable")

        val dupNorm =
            assertThrows(IllegalArgumentException::class.java) {
                ApiVersionSelector.validateForFinalization(dir, "1.0.0")
            }
        assertThat(dupNorm.message).contains("immutable")

        // Strict monotonicity: older version fails.
        val older =
            assertThrows(IllegalArgumentException::class.java) {
                ApiVersionSelector.validateForFinalization(dir, "1.0-rc01")
            }
        assertThat(older.message).contains("strictly greater")

        // Higher version succeeds.
        assertThat(ApiVersionSelector.validateForFinalization(dir, "1.1"))
            .isEqualTo(ApiVersion.parse("1.1"))
    }

    @Test
    fun `validateForFinalization fails fast when releasedDir is not a directory or cannot be listed`() {
        val regularFile = tempFolder.newFile("released-file")
        val nonDirEx =
            assertThrows(IllegalArgumentException::class.java) {
                ApiVersionSelector.validateForFinalization(regularFile, "1.0")
            }
        assertThat(nonDirEx.message).contains("exists and is not a directory")

        val existingDir = tempFolder.newFolder("released-unreadable")
        val unreadableDir =
            object : File(existingDir.path) {
                override fun listFiles(filter: FileFilter?): Array<File>? = null
            }
        val unreadableEx =
            assertThrows(IllegalStateException::class.java) {
                ApiVersionSelector.validateForFinalization(unreadableDir, "1.0")
            }
        assertThat(unreadableEx.message).contains("Failed to list released API directory")
    }
}
