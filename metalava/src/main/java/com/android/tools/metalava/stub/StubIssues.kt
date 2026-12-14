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

package com.android.tools.metalava.stub

import com.android.tools.metalava.reporter.IssueProvider
import com.android.tools.metalava.reporter.IssueSet
import com.android.tools.metalava.reporter.Issues.Category
import com.android.tools.metalava.reporter.Severity

/** Diagnostic issues reported during stub generation in `:metalava`. */
object StubIssues : IssueSet() {
    /**
     * Reported when `@RequiresFlag` is applied to an API that is already annotated with
     * `@FlaggedApi`.
     */
    val MULTIPLE_FLAGGING by
        issue(
            Severity.ERROR,
            Category.API_LINT,
            summary = "API element is annotated with both `@FlaggedApi` and `@RequiresFlag`",
        )
}

/** [IssueProvider] registered in `META-INF/services/` for automatic discovery of [StubIssues]. */
internal class StubIssueProvider : IssueProvider by StubIssues
