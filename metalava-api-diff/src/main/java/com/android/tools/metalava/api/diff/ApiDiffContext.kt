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

package com.android.tools.metalava.api.diff

import com.android.tools.metalava.api.model.ApiItem

/** Read-only wrapper around an API item's documentation comment. */
interface ApiDocumentation {
    /** Formatted documentation comment text. */
    val text: String
}

/**
 * Read-only context supplied to [ApiDiffListener.onDiffStart] for the duration of a single
 * [ApiDiffer.diff] call.
 */
interface ApiDiffContext {
    /** Display name of the baseline/old API from [ApiDiffOptions.oldApiName]. */
    val oldApiName: String

    /** Display name of the current/new API from [ApiDiffOptions.newApiName]. */
    val newApiName: String

    /**
     * Returns the [ApiDocumentation] for an old or new [item], or `null` if documentation is absent
     * or unavailable (for example, when loaded from a signature file).
     *
     * @throws IllegalArgumentException if [item] does not belong to either codebase being diffed.
     */
    fun documentationFor(item: ApiItem): ApiDocumentation?
}
