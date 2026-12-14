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

/** Read-only view of a diagnostic reported by Metalava while reading or processing API inputs. */
interface ApiDiagnostic {
    /** Metalava issue identifier name (for example, `"UnqualifiedTypeError"`). */
    val issueName: String

    /**
     * Default severity name of the issue (for example, `"error"`, `"warning"`, `"info"`, or
     * `"hidden"`).
     */
    val severity: String

    /** Human-readable diagnostic message. */
    val message: String

    /** Source filename or path associated with this diagnostic, or `null` if unavailable. */
    val filename: String?

    /** 1-based line number within [filename], or a non-positive value if unavailable. */
    val line: Int

    /** 1-based character position within [line], or a non-positive value if unavailable. */
    val characterPosition: Int

    /** Single-line formatted diagnostic string matching Metalava's standard report format. */
    val formattedMessage: String
}
