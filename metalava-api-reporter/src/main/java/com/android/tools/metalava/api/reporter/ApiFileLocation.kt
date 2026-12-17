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
 * Read-only location identifying a line (and optional column) within a source or signature file.
 *
 * Unavailable locations report a `null` [filename] and non-positive [line] and [characterPosition]
 * values. Even when [filename] is present, [line] or [characterPosition] may be non-positive when
 * finer-grained coordinates are unavailable.
 */
interface ApiFileLocation {
    /** Source or signature filename or path, or `null` if unavailable. */
    val filename: String?

    /** 1-based line number within [filename], or a non-positive value if unavailable. */
    val line: Int

    /** 1-based character position within [line], or a non-positive value if unavailable. */
    val characterPosition: Int
}
