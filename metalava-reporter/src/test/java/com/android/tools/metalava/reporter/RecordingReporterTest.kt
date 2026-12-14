/*
 * Copyright (C) 2025 The Android Open Source Project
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

import com.android.tools.metalava.api.reporter.ApiDiagnostic
import com.android.tools.metalava.api.reporter.ApiSeverity
import java.io.File
import java.nio.file.Path
import java.nio.file.Paths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

private val NULL_REPORTABLE: Reportable? = null

class RecordingReporterTest {
    private object TestIssues : IssueSet() {
        val ALPHA_ERROR by issue(Severity.ERROR, summary = "Alpha test error")
        val BETA_ERROR by issue(Severity.ERROR, summary = "Beta test error")
        val CHILD_ERROR by
            issue(
                parent = ALPHA_ERROR,
                category = Issues.Category.UNKNOWN,
                summary = "Child error inheriting AlphaError",
            )
    }

    /** Context object used to supply [reporter] to the lambda in [checkReporter]. */
    private class Context(val reporter: Reporter)

    /**
     * Check output of a [RecordingReporter].
     *
     * Invokes [test] with a [Context] that contains the [Reporter] being tested. Checks the
     * reported issues against the [expectedOutput].
     */
    private fun checkReporter(
        expectedOutput: String,
        sortIssues: Boolean = false,
        test: Context.() -> Unit,
    ) {
        val reporter = RecordingReporter(sortIssues = sortIssues)
        val context = Context(reporter)
        context.test()
        assertEquals(expectedOutput, reporter.removeIssues())
    }

    @Test
    fun `Test reporter with unknown file location`() {
        checkReporter(
            expectedOutput = "error: message [AlphaError]",
        ) {
            reporter.report(
                TestIssues.ALPHA_ERROR,
                NULL_REPORTABLE,
                "message",
                FileLocation.UNKNOWN
            )
        }
    }

    @Test
    fun `Test reporter with file location with path only`() {
        checkReporter(
            expectedOutput = "file.txt: error: message [AlphaError]",
        ) {
            reporter.report(
                TestIssues.ALPHA_ERROR,
                NULL_REPORTABLE,
                "message",
                FileLocation.forFile(File("file.txt"))
            )
        }
    }

    @Test
    fun `Test reporter with file location with path and line number`() {
        checkReporter(
            expectedOutput = "file.txt:9: error: message [AlphaError]",
        ) {
            reporter.report(
                TestIssues.ALPHA_ERROR,
                NULL_REPORTABLE,
                "message",
                FileLocation.createLocation(Paths.get("file.txt"), line = 9)
            )
        }
    }

    @Test
    fun `Test reporter with file location with path and line number and character position`() {
        checkReporter(
            expectedOutput = "file.txt:9:12: error: message [AlphaError]",
        ) {
            reporter.report(
                TestIssues.ALPHA_ERROR,
                NULL_REPORTABLE,
                "message",
                FileLocation.createLocation(Paths.get("file.txt"), line = 9, characterPosition = 12)
            )
        }
    }

    @Test
    fun `Test reporter sorts issues`() {
        checkReporter(
            sortIssues = true,
            expectedOutput =
                """
                    error: message [AlphaError]
                    file1.txt:9:12: error: message 1 [AlphaError]
                    file1.txt:9:12: error: message 2 [AlphaError]
                    file1.txt:9:12: error: message [BetaError]
                    file1.txt:9:15: error: message [AlphaError]
                    file1.txt:10:1: error: message [AlphaError]
                    file2.txt:1:1: error: message [AlphaError]
                """
                    .trimIndent(),
        ) {
            val file1 = Paths.get("file1.txt")
            val file2 = Paths.get("file2.txt")
            reporter.report(
                TestIssues.ALPHA_ERROR,
                NULL_REPORTABLE,
                "message",
                FileLocation.createLocation(file2, line = 1, characterPosition = 1)
            )
            reporter.report(
                TestIssues.ALPHA_ERROR,
                NULL_REPORTABLE,
                "message",
                FileLocation.createLocation(file1, line = 10, characterPosition = 1)
            )
            reporter.report(
                TestIssues.ALPHA_ERROR,
                NULL_REPORTABLE,
                "message",
                FileLocation.createLocation(file1, line = 9, characterPosition = 15)
            )
            reporter.report(
                TestIssues.BETA_ERROR,
                NULL_REPORTABLE,
                "message",
                FileLocation.createLocation(file1, line = 9, characterPosition = 12)
            )
            reporter.report(
                TestIssues.ALPHA_ERROR,
                NULL_REPORTABLE,
                "message 2",
                FileLocation.createLocation(file1, line = 9, characterPosition = 12)
            )
            reporter.report(
                TestIssues.ALPHA_ERROR,
                NULL_REPORTABLE,
                "message 1",
                FileLocation.createLocation(file1, line = 9, characterPosition = 12)
            )
            reporter.report(
                TestIssues.ALPHA_ERROR,
                NULL_REPORTABLE,
                "message",
                FileLocation.UNKNOWN
            )
        }
    }

    @Test
    fun `Test isSuppressed honors excluded issues`() {
        val reporter = RecordingReporter(excludedIssues = setOf(TestIssues.ALPHA_ERROR))
        assertTrue(reporter.isSuppressed(TestIssues.ALPHA_ERROR))
        assertFalse(reporter.isSuppressed(TestIssues.BETA_ERROR))
        assertFalse(
            reporter.report(
                TestIssues.ALPHA_ERROR,
                NULL_REPORTABLE,
                "ignored",
                FileLocation.UNKNOWN,
            )
        )
        assertTrue(
            reporter.report(
                TestIssues.BETA_ERROR,
                NULL_REPORTABLE,
                "kept",
                FileLocation.UNKNOWN,
            )
        )
        assertEquals("error: kept [BetaError]", reporter.removeIssues())
    }

    @Test
    fun `Test effective severity honors maximumSeverity and resolves INHERIT child issues`() {
        checkReporter(
            expectedOutput =
                """
                    warning: capped to warning [AlphaError]
                    hidden: capped to hidden [AlphaError]
                    error: inherited error [ChildError]
                    info: inherited capped to info [ChildError]
                """
                    .trimIndent(),
        ) {
            reporter.report(
                TestIssues.ALPHA_ERROR,
                NULL_REPORTABLE,
                "capped to warning",
                FileLocation.UNKNOWN,
                maximumSeverity = Severity.WARNING,
            )
            reporter.report(
                TestIssues.ALPHA_ERROR,
                NULL_REPORTABLE,
                "capped to hidden",
                FileLocation.UNKNOWN,
                maximumSeverity = Severity.HIDDEN,
            )
            reporter.report(
                TestIssues.CHILD_ERROR,
                NULL_REPORTABLE,
                "inherited error",
                FileLocation.UNKNOWN,
            )
            reporter.report(
                TestIssues.CHILD_ERROR,
                NULL_REPORTABLE,
                "inherited capped to info",
                FileLocation.UNKNOWN,
                maximumSeverity = Severity.INFO,
            )
        }

        val reporter = RecordingReporter()
        assertThrows(IllegalArgumentException::class.java) {
            reporter.report(
                TestIssues.ALPHA_ERROR,
                NULL_REPORTABLE,
                "invalid max severity",
                FileLocation.UNKNOWN,
                maximumSeverity = Severity.INHERIT,
            )
        }

        // Invalid maximumSeverity must still fail fast even when the issue is suppressed.
        val suppressedReporter = RecordingReporter(excludedIssues = setOf(TestIssues.ALPHA_ERROR))
        assertThrows(IllegalArgumentException::class.java) {
            suppressedReporter.report(
                TestIssues.ALPHA_ERROR,
                NULL_REPORTABLE,
                "invalid max severity on suppressed issue",
                FileLocation.UNKNOWN,
                maximumSeverity = Severity.INHERIT,
            )
        }
    }

    @Test
    fun `Test AbstractBasicReporter detaches FileLocation and converts Report to ApiDiagnostic`() {
        val captured = mutableListOf<ApiDiagnostic>()
        val reporter =
            object : AbstractBasicReporter() {
                override fun handleReport(report: Report): Boolean {
                    captured.add(report.toApiDiagnostic())
                    return true
                }
            }
        val liveLocation =
            object : FileLocation() {
                override val path: Path = Paths.get("src/Foo.java")
                override val line: Int = 10
                override val characterPosition: Int = 3
            }

        assertTrue(
            reporter.report(
                TestIssues.CHILD_ERROR,
                NULL_REPORTABLE,
                "capped child",
                liveLocation,
                maximumSeverity = Severity.WARNING,
            )
        )

        val diag = captured.single()
        assertEquals("ChildError", diag.issue.name)
        assertEquals(ApiSeverity.ERROR, diag.issue.defaultSeverity)
        assertEquals(ApiSeverity.WARNING, diag.effectiveSeverity)
        assertEquals("capped child", diag.message)
        assertNotSame(liveLocation, diag.fileLocation)
        assertEquals(liveLocation, diag.fileLocation)
        assertEquals(diag.fileLocation, liveLocation)
        assertEquals("src/Foo.java", diag.fileLocation.filename)
        assertEquals(10, diag.fileLocation.line)
        assertEquals(3, diag.fileLocation.characterPosition)
        assertEquals("src/Foo.java:10:3: warning: capped child [ChildError]", diag.formattedMessage)
    }
}
