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

package com.android.tools.metalava.manifest

import com.android.tools.metalava.reporter.IssueProvider
import com.android.tools.metalava.reporter.IssueSet
import com.android.tools.metalava.reporter.Severity
import com.android.tools.metalava.reporter.SuppressionMode

/** Diagnostic issues reported when parsing Android manifest files in `:metalava`. */
object ManifestIssues : IssueSet() {
    /** Reported when an input file such as `AndroidManifest.xml` cannot be parsed. */
    val PARSE_ERROR by
        issue(
            Severity.ERROR,
            summary = "An `AndroidManifest.xml` file passed via `--manifest` could not be parsed",
            suppression = SuppressionMode.BASELINE_AND_CLI,
        )
}

/**
 * [IssueProvider] registered in `META-INF/services/` for automatic discovery of [ManifestIssues].
 */
internal class ManifestIssueProvider : IssueProvider by ManifestIssues
