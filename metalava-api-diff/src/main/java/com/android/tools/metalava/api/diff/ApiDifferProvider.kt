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

import com.android.tools.metalava.api.model.ApiCodebase

/**
 * `ServiceLoader` provider interface backing [ApiDiffer].
 *
 * Implemented by `:metalava-api-diff-impl` and discovered automatically at runtime. External
 * callers should use [ApiDiffer] directly rather than implementing or invoking this interface.
 */
interface ApiDifferProvider {
    /** Diffs [oldCodebase] against [newCodebase] and delivers callbacks to [listener]. */
    @Suppress("ExecutorRegistration")
    fun diff(
        oldCodebase: ApiCodebase,
        newCodebase: ApiCodebase,
        options: ApiDiffOptions,
        listener: ApiDiffListener,
    )
}
