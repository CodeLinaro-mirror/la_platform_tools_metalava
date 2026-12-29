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
 * Extensible constant class describing how callers can suppress a diagnostic [ApiIssue].
 *
 * Modeled as a closed-constructor constant class rather than an `enum class` so additional
 * suppression modes can be introduced without breaking exhaustive `when` or `switch` statements in
 * callers.
 */
class ApiSuppressionMode
private constructor(
    /** Human-readable name identifying this suppression mode (for example, `"standard"`). */
    val name: String,
) {
    override fun toString(): String = name

    companion object {
        /**
         * Issue is reported on source items and supports source-level suppression annotations
         * (`@SuppressLint` / `@SuppressWarnings` / `@Suppress`), baseline files, CLI severity
         * flags, and XML `<issues>` configuration.
         */
        @JvmField val STANDARD = ApiSuppressionMode("standard")

        /**
         * Issue is reported outside individual source items and cannot be suppressed via source
         * annotations; supports baseline files, CLI severity flags, and XML `<issues>`
         * configuration only.
         */
        @JvmField val BASELINE_AND_CLI = ApiSuppressionMode("baseline-and-cli")
    }
}
