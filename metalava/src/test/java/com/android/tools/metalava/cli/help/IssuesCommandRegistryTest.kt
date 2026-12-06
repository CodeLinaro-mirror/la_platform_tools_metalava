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

package com.android.tools.metalava.cli.help

import com.android.tools.metalava.cli.common.BaseCommandTest
import com.android.tools.metalava.reporter.IssueRegistry
import com.android.tools.metalava.reporter.IssueSet
import com.android.tools.metalava.reporter.Issues.Category
import com.android.tools.metalava.reporter.Severity
import org.junit.Test

class IssuesCommandRegistryTest :
    BaseCommandTest<IssuesCommand>({ IssuesCommand(IssueRegistry.of(CustomHelpIssues)) }) {

    private object CustomHelpIssues : IssueSet() {
        val ZEBRA_CUSTOM by
            issue(Severity.WARNING, Category.DOCUMENTATION, summary = "Zebra custom issue")
        val ALPHA_CUSTOM by issue(Severity.ERROR, Category.API_LINT, summary = "Alpha custom issue")
    }

    @Test
    fun `lists only issues from injected IssueRegistry in sorted order`() {
        commandTest {
            args += listOf("issues")
            expectedStdout =
                """
                    Usage: metalava issues <issue>?

                      Provides help related to issues and issue reporting

                    Available Issues                             |  Category                             |   Default Severity
                    ---------------------------------------------+---------------------------------------+--------------------
                      AlphaCustom                                |  api_lint                             |   error
                      ZebraCustom                                |  documentation                        |   warning
                """
                    .trimIndent()
        }
    }

    @Test
    fun `rejects core issue omitted from injected IssueRegistry`() {
        commandTest {
            args += listOf("issues", "ParseError")
            expectedStderr =
                """
                    Aborting: Usage: metalava issues <issue>?

                    Error: no such issue: "ParseError"
                """
                    .trimIndent()
        }
    }
}
