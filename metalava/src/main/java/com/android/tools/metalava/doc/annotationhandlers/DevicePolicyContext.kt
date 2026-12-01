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

import com.android.tools.metalava.api.docplugin.DocLookupContext

/** Contextual information for generating device policy documentation. */
class DevicePolicyContext(
    val lookup: DocLookupContext,
    val policyHistory: DevicePolicyHistory = DevicePolicyHistory.EMPTY,
) {
    /**
     * Returns true if the given feature flag is reverted (disabled) in this codebase configuration.
     */
    fun isFlagReverted(flag: String): Boolean = lookup.isFlagReverted(flag)

    /** Returns the display label for [version]. */
    fun getApiVersionLabel(version: String): String = lookup.apiVersionLabel(version)

    /** Returns the display label for unfinalized APIs (active flagged changes). */
    fun getApiVersionLabel(): String = lookup.unfinalizedApiVersionLabel()
}
