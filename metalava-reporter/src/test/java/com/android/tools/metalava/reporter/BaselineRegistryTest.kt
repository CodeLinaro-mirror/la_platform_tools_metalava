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

import com.android.tools.metalava.reporter.Issues.Category
import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BaselineRegistryTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    private object CustomIssues : IssueSet() {
        val CUSTOM_BASELINE_ISSUE by
            issue(Severity.ERROR, Category.API_LINT, summary = "Custom baseline issue")
    }

    @Test
    fun `resolves issues from injected IssueRegistry instead of global Issues`() {
        val baselineFile = temporaryFolder.newFile("baseline.txt")
        baselineFile.writeText(
            """
                // Baseline format: 1.0
                CustomBaselineIssue: test.pkg.Foo#bar():
                    Custom baseline message

                IoError: test.pkg.Foo#baz():
                    Core IO error message

                CompletelyUnknownIssue: test.pkg.Foo#qux():
                    Unknown issue message
            """
                .trimIndent() + "\n"
        )

        val customKey = BaselineKey.forElementId("test.pkg.Foo#bar()")
        val ioKey = BaselineKey.forElementId("test.pkg.Foo#baz()")

        val withCustomRegistry =
            Baseline.Builder()
                .apply {
                    description = "custom"
                    file = baselineFile
                }
                .build(
                    Baseline.Config(
                        issueConfiguration = IssueConfiguration(),
                        deleteEmptyBaselines = false,
                        sourcePath = emptyList(),
                        issueRegistry = IssueRegistry.of(CustomIssues),
                    )
                )!!

        assertThat(withCustomRegistry.mark(customKey, "msg", CustomIssues.CUSTOM_BASELINE_ISSUE))
            .isTrue()
        // IoError is in global Issues but intentionally excluded from the custom registry.
        assertThat(withCustomRegistry.mark(ioKey, "msg", Issues.IO_ERROR)).isFalse()

        val withDefaultRegistry =
            Baseline.Builder()
                .apply {
                    description = "default"
                    file = baselineFile
                }
                .build(
                    Baseline.Config(
                        issueConfiguration = IssueConfiguration(),
                        deleteEmptyBaselines = false,
                        sourcePath = emptyList(),
                    )
                )!!

        assertThat(withDefaultRegistry.mark(customKey, "msg", CustomIssues.CUSTOM_BASELINE_ISSUE))
            .isFalse()
        assertThat(withDefaultRegistry.mark(ioKey, "msg", Issues.IO_ERROR)).isTrue()
    }
}
