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
    /** Structured issue definition that produced this diagnostic. */
    val issue: ApiIssue

    /** Concrete effective severity at which this diagnostic was reported. */
    val effectiveSeverity: ApiSeverity

    /** Human-readable diagnostic message. */
    val message: String

    /** Source or signature file location associated with this diagnostic. */
    val fileLocation: ApiFileLocation

    /** Single-line formatted diagnostic string matching Metalava's standard report format. */
    val formattedMessage: String
}
