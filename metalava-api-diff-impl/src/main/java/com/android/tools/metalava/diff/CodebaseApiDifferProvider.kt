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

package com.android.tools.metalava.diff

import com.android.tools.metalava.api.diff.ApiDiffContext
import com.android.tools.metalava.api.diff.ApiDiffListener
import com.android.tools.metalava.api.diff.ApiDiffOptions
import com.android.tools.metalava.api.diff.ApiDiffSummary
import com.android.tools.metalava.api.diff.ApiDifferProvider
import com.android.tools.metalava.api.model.ApiCodebase
import com.android.tools.metalava.model.Codebase

/**
 * [ApiDifferProvider] implementation backed by Metalava [Codebase] instances.
 *
 * Registered via `META-INF/services/com.android.tools.metalava.api.diff.ApiDifferProvider`.
 */
class CodebaseApiDifferProvider : ApiDifferProvider {
    override fun diff(
        oldCodebase: ApiCodebase,
        newCodebase: ApiCodebase,
        options: ApiDiffOptions,
        listener: ApiDiffListener,
    ) {
        if (oldCodebase !is Codebase) {
            throw IllegalArgumentException(
                "Unsupported oldCodebase implementation: ${oldCodebase.javaClass.name}"
            )
        }
        if (newCodebase !is Codebase) {
            throw IllegalArgumentException(
                "Unsupported newCodebase implementation: ${newCodebase.javaClass.name}"
            )
        }

        val context = CodebaseApiDiffContext(options.oldApiName, options.newApiName)
        listener.onDiffStart(context)
        listener.onDiffEnd(SimpleApiDiffSummary(options.oldApiName, options.newApiName))
    }
}

/** [ApiDiffContext] backed by the Metalava [Codebase] instances being diffed. */
private class CodebaseApiDiffContext(
    override val oldApiName: String,
    override val newApiName: String,
) : ApiDiffContext

/** Concrete [ApiDiffSummary] implementation produced by [CodebaseApiDifferProvider]. */
private class SimpleApiDiffSummary(
    override val oldApiName: String,
    override val newApiName: String,
) : ApiDiffSummary
