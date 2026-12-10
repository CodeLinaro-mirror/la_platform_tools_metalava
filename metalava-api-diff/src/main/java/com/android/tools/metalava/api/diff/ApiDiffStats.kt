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

/** Summary metadata delivered to [ApiDiffListener.onChangedClassEnd]. */
interface ApiClassDiffStats

/** Summary metadata delivered to [ApiDiffListener.onChangedPackageEnd]. */
interface ApiPackageDiffStats

/** Summary delivered to [ApiDiffListener.onDiffEnd] at the end of a single [ApiDiffer.diff]. */
interface ApiDiffSummary {
    /** Display name of the baseline/old API. */
    val oldApiName: String

    /** Display name of the current/new API. */
    val newApiName: String
}
