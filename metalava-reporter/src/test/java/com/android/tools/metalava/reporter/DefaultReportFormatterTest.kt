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
import org.junit.Assert.assertThrows
import org.junit.Test

class DefaultReportFormatterTest {

    @Test
    fun `default formatter omits documentation URL suffix`() {
        val report =
            Report(
                severity = Severity.ERROR,
                relativePath = "src/test/Foo.java",
                line = 42,
                message = "Cannot open file for write.",
                issue = Issues.IO_ERROR,
            )

        assertThat(DefaultReportFormatter.DEFAULT.format(report))
            .isEqualTo("src/test/Foo.java:42: error: Cannot open file for write. [IoError]")
        assertThat(DefaultReportFormatter.forIssueDocUrlTemplate(null))
            .isSameInstanceAs(DefaultReportFormatter.DEFAULT)
    }

    @Test
    fun `formats single-line suffix when issueDocUrlTemplate is configured`() {
        val report =
            Report(
                severity = Severity.WARNING_ERROR_WHEN_NEW,
                relativePath = "src/test/Foo.java",
                line = 42,
                message = "Something failed",
                issue = Issues.IO_ERROR,
            )

        val internalFormatter =
            DefaultReportFormatter.forIssueDocUrlTemplate("http://go/metalava-issue/{issue}")
        assertThat(internalFormatter.format(report))
            .isEqualTo(
                "src/test/Foo.java:42: warning: Something failed (ErrorWhenNew) [IoError] " +
                    "(see http://go/metalava-issue/IoError)"
            )

        val publicFormatter =
            DefaultReportFormatter.forIssueDocUrlTemplate(
                "https://android.googlesource.com/platform/tools/metalava/+/refs/heads/" +
                    "metalava-main/docs/issues/{issue}.md"
            )
        assertThat(publicFormatter.format(report))
            .isEqualTo(
                "src/test/Foo.java:42: warning: Something failed (ErrorWhenNew) [IoError] " +
                    "(see https://android.googlesource.com/platform/tools/metalava/+/refs/heads/" +
                    "metalava-main/docs/issues/IoError.md)"
            )
    }

    @Test
    fun `omits documentation URL suffix when report has no issue`() {
        val report =
            Report(
                severity = Severity.INFO,
                relativePath = "src/test/Foo.java",
                line = 1,
                message = "General note",
                issue = null,
            )

        val formatter =
            DefaultReportFormatter.forIssueDocUrlTemplate("https://example.com/issues/{issue}.md")
        assertThat(formatter.format(report)).isEqualTo("src/test/Foo.java:1: info: General note")
    }

    @Test
    fun `rejects invalid issueDocUrlTemplate values`() {
        val blankError =
            assertThrows(IllegalArgumentException::class.java) {
                DefaultReportFormatter.forIssueDocUrlTemplate("   ")
            }
        assertThat(blankError.message).contains("must not be blank")

        val whitespaceError =
            assertThrows(IllegalArgumentException::class.java) {
                DefaultReportFormatter.forIssueDocUrlTemplate("https://example.com/ {issue}")
            }
        assertThat(whitespaceError.message).contains("must not contain whitespace")

        val newlineError =
            assertThrows(IllegalArgumentException::class.java) {
                DefaultReportFormatter.forIssueDocUrlTemplate("https://example.com/{issue}\n")
            }
        assertThat(newlineError.message).contains("must not contain whitespace")

        val schemeError =
            assertThrows(IllegalArgumentException::class.java) {
                DefaultReportFormatter.forIssueDocUrlTemplate("go/metalava-issue/{issue}")
            }
        assertThat(schemeError.message).contains("must start with 'http://' or 'https://'")

        val placeholderError =
            assertThrows(IllegalArgumentException::class.java) {
                DefaultReportFormatter.forIssueDocUrlTemplate("https://example.com/issues/")
            }
        assertThat(placeholderError.message).contains("must contain '{issue}'")
    }
}
