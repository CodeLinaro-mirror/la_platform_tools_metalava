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

package com.android.tools.metalava.doc

import com.android.tools.metalava.reporter.IssueProvider
import com.android.tools.metalava.reporter.IssueSet
import com.android.tools.metalava.reporter.Issues.Category
import com.android.tools.metalava.reporter.Severity

/** Diagnostic issues reported by documentation plugins in `:metalava`. */
object DocPluginIssues : IssueSet() {
    /** Reported when a documentation plugin emits an error diagnostic or fails during execution. */
    val DOC_PLUGIN_ERROR by
        issue(
            Severity.ERROR,
            Category.DOCUMENTATION,
            summary = "A documentation plugin emitted an error or produced invalid documentation",
        )

    /** Reported when a documentation plugin emits a warning diagnostic. */
    val DOC_PLUGIN_WARNING by
        issue(
            Severity.WARNING,
            Category.DOCUMENTATION,
            summary = "A documentation plugin emitted a warning diagnostic on an API element",
        )
}

/**
 * [IssueProvider] registered in `META-INF/services/` for automatic discovery of [DocPluginIssues].
 */
internal class DocPluginIssueProvider : IssueProvider by DocPluginIssues
