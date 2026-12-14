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

package com.android.tools.metalava.api.reporter

/**
 * Extensible constant class describing a public Metalava diagnostic routing category.
 *
 * Modeled as a closed-constructor constant class rather than an `enum class` so additional
 * categories can be introduced in future releases without breaking exhaustive `when` or `switch`
 * statements in callers.
 *
 * Only a minimal subset of Metalava's internal categories is exposed publicly; diagnostics whose
 * internal category has no corresponding public constant are reported as [UNKNOWN]. Callers must
 * not rely on an issue's category being or remaining [UNKNOWN] across Metalava versions, as a
 * future release may expose a more specific [ApiIssueCategory] constant for it.
 */
class ApiIssueCategory
private constructor(
    /** PascalCase identifier used in CLI flags, XML `<issues>` configs, and reporting. */
    val id: String,

    /** Human-readable description displayed in help output and documentation. */
    val description: String,
) {
    override fun toString(): String = id

    companion object {
        /** Documentation and Javadoc checks. */
        @JvmField val DOCUMENTATION = ApiIssueCategory("Documentation", "Documentation")

        /**
         * Default category for general diagnostics without a specialized public routing bucket, and
         * fallback for internal Metalava categories that are not exposed as public constants.
         *
         * Callers must not rely on a diagnostic's category being or remaining [UNKNOWN] across
         * Metalava versions, because a future release may introduce a more specific
         * [ApiIssueCategory] constant for that issue.
         */
        @JvmField val UNKNOWN = ApiIssueCategory("Unknown", "Default")
    }
}
