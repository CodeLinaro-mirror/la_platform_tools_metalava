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

package com.android.tools.metalava.doc.annotationhandlers

import com.android.tools.metalava.apilevels.ApiVersion
import com.android.tools.metalava.doc.ApiVersionLabelProvider
import com.android.tools.metalava.model.FilterPredicate
import com.android.tools.metalava.model.Item

/** Contextual information for [BaseDevicePolicyAnnotationHandler]. */
class DevicePolicyContext(
    val filterReference: FilterPredicate?,
    val policyHistory: DevicePolicyHistory? = null,
    private val apiVersionLabelProvider: ApiVersionLabelProvider = ApiVersion::toString,
) {
    /**
     * Returns true if the given feature flag is reverted (disabled) in this codebase configuration.
     */
    fun isFlagReverted(flag: String, item: Item): Boolean {
        val apiFlags = item.codebase.config.apiFlags ?: return true
        return apiFlags[flag]?.action?.revert ?: true
    }

    /** Returns the display label for [version] (using `"10000"` for active flagged changes). */
    fun getApiVersionLabel(version: String = UNFINALIZED_API_VERSION): String =
        apiVersionLabelProvider(ApiVersion.fromString(version))

    private companion object {
        const val UNFINALIZED_API_VERSION = "10000"
    }
}
