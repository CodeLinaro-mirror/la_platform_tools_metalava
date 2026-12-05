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

package com.android.tools.metalava

import com.android.tools.metalava.reporter.IssueProvider
import com.android.tools.metalava.reporter.IssueSet
import com.android.tools.metalava.reporter.Issues.Category
import com.android.tools.metalava.reporter.Severity

/** Diagnostic issues reported by [AndroidApiChecks] in `:metalava`. */
object AndroidApiCheckIssues : IssueSet() {
    /**
     * Reported when documentation mentions `null` on an API declaration that omits `@NonNull` or
     * `@Nullable`.
     */
    val NULLABLE by issue(Severity.HIDDEN, Category.DOCUMENTATION)

    /**
     * Reported when documentation mentions constant names on an `int` API declaration that omits
     * `@IntDef`.
     */
    val INT_DEF by issue(Severity.HIDDEN, Category.DOCUMENTATION)

    /** Reported when an API requiring permissions lacks matching `@RequiresPermission` metadata. */
    val REQUIRES_PERMISSION by issue(Severity.ERROR, Category.DOCUMENTATION)

    /** Reported when conditional `@RequiresPermission` usage is not explained in documentation. */
    val CONDITIONAL_REQUIRES_PERMISSION_NOT_EXPLAINED by issue(Severity.HIDDEN, Category.API_LINT)

    /** Reported when a broadcast action lacks `@BroadcastBehavior` documentation/annotations. */
    val BROADCAST_BEHAVIOR by issue(Severity.ERROR, Category.DOCUMENTATION)

    /** Reported when an SDK constant lacks `@SdkConstant` metadata. */
    val SDK_CONSTANT by issue(Severity.ERROR, Category.DOCUMENTATION)

    /** Reported when public API documentation contains a `TODO` marker. */
    val TODO by issue(Severity.ERROR, Category.DOCUMENTATION)

    /**
     * Reported when `@param` or `@return` prose violates documentation style rules (such as
     * capitalization, terminal punctuation, or parentheticals).
     */
    val INVALID_PARAM_OR_RETURN by issue(Severity.HIDDEN, Category.UNKNOWN)
}

/**
 * [IssueProvider] registered in `META-INF/services/` for automatic discovery of
 * [AndroidApiCheckIssues].
 */
internal class AndroidApiCheckIssueProvider : IssueProvider by AndroidApiCheckIssues
