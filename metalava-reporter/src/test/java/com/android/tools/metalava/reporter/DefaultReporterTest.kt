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

            reporter.report(
                TestIssues.TEST_ERROR,
                File("frameworks/base/core/res/AndroidManifest.xml"),
                "relative path",
            )
            reporter.report(
                TestIssues.TEST_ERROR,
                File("./frameworks/base/core/res/AndroidManifest.xml"),
                "dot-relative path",
            )
            reporter.report(
                TestIssues.TEST_ERROR,
                File(".."),
                "parent of rootFolder",
            )
            reporter.report(
                TestIssues.TEST_ERROR,
                File("../outside/AndroidManifest.xml"),
                "outside rootFolder",
            )
            reporter.writeSavedReports()
        }

        assertThat(stringWriter.toString().trimEnd())
            .isEqualTo(
                """
                    ..: error: parent of rootFolder [TestError]
                    ../outside/AndroidManifest.xml: error: outside rootFolder [TestError]
                    frameworks/base/core/res/AndroidManifest.xml: error: dot-relative path [TestError]
                    frameworks/base/core/res/AndroidManifest.xml: error: relative path [TestError]
                """
                    .trimIndent()
            )
    }

    @Test
    fun `reporting handles mismatched relative and absolute rootFolder and location paths`() {
        val customRootMessages = mutableListOf<String>()
        val customRootEnvironment =
            object : ReporterEnvironment {
                override val rootFolder: Path = temporaryFolder.root.toPath()

                override fun printReport(message: String, severity: Severity) {
                    customRootMessages.add(message.trim())
                }
            }

        val customRootReporter =
            DefaultReporter(
                environment = customRootEnvironment,
                issueConfiguration = IssueConfiguration(),
            )
        customRootReporter.report(
            TestIssues.TEST_ERROR,
            File("frameworks/base/core/res/AndroidManifest.xml"),
            "relative under different root",
        )
        customRootReporter.writeSavedReports()

        assertThat(customRootMessages)
            .containsExactly(
                "frameworks/base/core/res/AndroidManifest.xml: error: relative under different root [TestError]"
            )

        val relativeRootMessages = mutableListOf<String>()
        val relativeRootEnvironment =
            object : ReporterEnvironment {
                override val rootFolder: Path = Path.of("frameworks/base")

                override fun printReport(message: String, severity: Severity) {
                    relativeRootMessages.add(message.trim())
                }
            }

        val relativeRootReporter =
            DefaultReporter(
                environment = relativeRootEnvironment,
                issueConfiguration = IssueConfiguration(),
            )
        relativeRootReporter.report(
            TestIssues.TEST_ERROR,
            Path.of("frameworks/base/core/res/AndroidManifest.xml").toAbsolutePath().toFile(),
            "absolute under relative root",
        )
        relativeRootReporter.writeSavedReports()

        assertThat(relativeRootMessages)
            .containsExactly(
                "core/res/AndroidManifest.xml: error: absolute under relative root [TestError]"
            )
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

        val writeOutput = StringWriter()
        PrintWriter(writeOutput).use { writer ->
            val reporter =
                DefaultReporter(
                    environment = DefaultReporterEnvironment(stdout = writer, stderr = writer),
                    issueConfiguration = IssueConfiguration(),
                    baseline = writeBaseline,
                )
            reporter.report(
                TestIssues.TEST_ERROR,
                File("frameworks/base/core/res/AndroidManifest.xml"),
                "in source path",
            )
            reporter.report(
                TestIssues.TEST_ERROR,
                File("./other/AndroidManifest.xml"),
                "in root folder",
            )
            reporter.writeSavedReports()
        }
        writeBaseline.close()

        assertThat(baselineFile.readText().trimEnd())
            .isEqualTo(
                """
                    // Baseline format: 1.0
                    TestError: core/res/AndroidManifest.xml:
                        in source path
                    TestError: other/AndroidManifest.xml:
                        in root folder
                """
                    .trimIndent()
            )

        // Verify the written baseline suppresses the same relative-path reports on reload.
        val readBaseline =
            Baseline.Builder()
                .apply {
                    description = "test"
                    file = baselineFile
                }
                .build(baselineConfig)!!

        val readOutput = StringWriter()
        PrintWriter(readOutput).use { writer ->
            val reporter =
                DefaultReporter(
                    environment = DefaultReporterEnvironment(stdout = writer, stderr = writer),
                    issueConfiguration = IssueConfiguration(),
                    baseline = readBaseline,
                )
            reporter.report(
                TestIssues.TEST_ERROR,
                File("frameworks/base/core/res/AndroidManifest.xml"),
                "in source path",
            )
            reporter.report(
                TestIssues.TEST_ERROR,
                File("./other/AndroidManifest.xml"),
                "in root folder",
            )
            reporter.writeSavedReports()
        }

        assertThat(readOutput.toString()).isEmpty()
    }

    @Test
    fun `writeSavedReports invokes structured ReporterEnvironment hook with resolved docUrl`() {
        val captured = mutableListOf<Triple<Report, String, String?>>()
        val registry = IssueRegistry.of(TestIssues)
        val formatter =
            DefaultReportFormatter.forIssueDocUrlTemplate(
                issueDocUrlTemplate = "https://example.com/issues/{issue}",
                issueRegistry = registry,
            )
        val environment =
            object : ReporterEnvironment {
                override val rootFolder: Path = temporaryFolder.root.toPath()

                override fun printReport(message: String, severity: Severity) {
                    throw AssertionError("Structured printReport overload should be called instead")
                }

                override fun printReport(
                    report: Report,
                    formattedMessage: String,
                    docUrl: String?,
                ) {
                    captured.add(Triple(report, formattedMessage, docUrl))
                }
            }

        val reporter =
            DefaultReporter(
                environment = environment,
                issueConfiguration = IssueConfiguration(),
                config = DefaultReporter.Config(outputReportFormatter = formatter),
            )
        reporter.report(
            TestIssues.TEST_ERROR,
            File("src/Sample.java"),
            "structured hook message",
        )
        reporter.writeSavedReports()

        val (report, formatted, docUrl) = captured.single()
        assertThat(report.issue).isSameInstanceAs(TestIssues.TEST_ERROR)
        assertThat(report.severity).isEqualTo(Severity.ERROR)
        assertThat(report.message).isEqualTo("structured hook message")
        assertThat(docUrl).isEqualTo("https://example.com/issues/TestError")
        assertThat(formatted)
            .isEqualTo(
                "src/Sample.java: error: structured hook message [TestError] " +
                    "(see https://example.com/issues/TestError)"
            )
    }
}
