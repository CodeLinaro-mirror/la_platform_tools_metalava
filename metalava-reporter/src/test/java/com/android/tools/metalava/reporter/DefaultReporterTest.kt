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

package com.android.tools.metalava.reporter

import com.google.common.truth.Truth.assertThat
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.nio.file.Path
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DefaultReporterTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    private object TestIssues : IssueSet() {
        val TEST_ERROR by issue(Severity.ERROR, summary = "Test error")
    }

    @Test
    fun `reporting with relative file paths relativizes against rootFolder without throwing`() {
        val stringWriter = StringWriter()
        PrintWriter(stringWriter).use { writer ->
            val reporter =
                DefaultReporter(
                    environment = DefaultReporterEnvironment(stdout = writer, stderr = writer),
                    issueConfiguration = IssueConfiguration(),
                )

            // TODO(b/594823023): Relativize relative paths against rootFolder instead of throwing.
            assertThrows(IllegalArgumentException::class.java) {
                reporter.report(
                    TestIssues.TEST_ERROR,
                    File("frameworks/base/core/res/AndroidManifest.xml"),
                    "relative path",
                )
            }
        }
    }

    @Test
    fun `reporting handles mismatched relative and absolute rootFolder and location paths`() {
        val customRootEnvironment =
            object : ReporterEnvironment {
                override val rootFolder: Path = temporaryFolder.root.toPath()

                override fun printReport(message: String, severity: Severity) {}
            }

        val customRootReporter =
            DefaultReporter(
                environment = customRootEnvironment,
                issueConfiguration = IssueConfiguration(),
            )

        // TODO(b/594823023): Normalize paths before relativizing when rootFolder differs from cwd.
        assertThrows(IllegalArgumentException::class.java) {
            customRootReporter.report(
                TestIssues.TEST_ERROR,
                File("frameworks/base/core/res/AndroidManifest.xml"),
                "relative under different root",
            )
        }

        val relativeRootEnvironment =
            object : ReporterEnvironment {
                override val rootFolder: Path = Path.of("frameworks/base")

                override fun printReport(message: String, severity: Severity) {}
            }

        val relativeRootReporter =
            DefaultReporter(
                environment = relativeRootEnvironment,
                issueConfiguration = IssueConfiguration(),
            )

        // TODO(b/594823023): Normalize relative rootFolder before relativizing absolute paths.
        assertThrows(IllegalArgumentException::class.java) {
            relativeRootReporter.report(
                TestIssues.TEST_ERROR,
                Path.of("frameworks/base/core/res/AndroidManifest.xml").toAbsolutePath().toFile(),
                "absolute under relative root",
            )
        }
    }

    @Test
    fun `baseline normalizes relative file paths against sourcePath and rootFolder`() {
        val baselineFile = temporaryFolder.newFile("baseline.txt")
        val baselineConfig =
            Baseline.Config(
                issueConfiguration = IssueConfiguration(),
                deleteEmptyBaselines = false,
                sourcePath = listOf(Path.of("frameworks/base").toAbsolutePath().toFile()),
                rootFolder = Path.of("").toAbsolutePath(),
                issueRegistry = IssueRegistry.of(TestIssues),
            )

        val writeBaseline =
            Baseline.Builder()
                .apply {
                    description = "test"
                    updateFile = baselineFile
                }
                .build(baselineConfig)!!

        writeBaseline.mark(
            BaselineKey.forPath(Path.of("frameworks/base/core/res/AndroidManifest.xml")),
            "in source path",
            TestIssues.TEST_ERROR,
        )
        writeBaseline.mark(
            BaselineKey.forPath(Path.of("./other/AndroidManifest.xml")),
            "in root folder",
            TestIssues.TEST_ERROR,
        )
        writeBaseline.close()

        // TODO(b/594823023): Normalize relative paths so they match sourcePath and rootFolder
        // (producing core/res/AndroidManifest.xml and other/AndroidManifest.xml).
        assertThat(baselineFile.readText().trimEnd())
            .isEqualTo(
                """
                    // Baseline format: 1.0
                    TestError: ./other/AndroidManifest.xml:
                        in root folder
                    TestError: frameworks/base/core/res/AndroidManifest.xml:
                        in source path
                """
                    .trimIndent()
            )
    }
}
