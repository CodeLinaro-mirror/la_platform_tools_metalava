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

package com.android.tools.metalava.model.text

import com.android.tools.metalava.reporter.IssueProvider
import com.android.tools.metalava.reporter.IssueSet
import com.android.tools.metalava.reporter.Severity
import com.android.tools.metalava.reporter.SuppressionMode

/** Diagnostic issues owned by `:metalava-model-text`. */
object TextModelIssues : IssueSet() {
    /** Reported when a signature file contains invalid or inconsistent constructs. */
    val SIGNATURE_FILE_ERROR by
        issue(
            Severity.ERROR,
            summary = "A signature file contains invalid or inconsistent constructs",
            suppression = SuppressionMode.BASELINE_AND_CLI,
        )
}

/**
 * [IssueProvider] registered in `META-INF/services/` for automatic discovery of [TextModelIssues].
 */
internal class TextModelIssueProvider : IssueProvider by TextModelIssues
