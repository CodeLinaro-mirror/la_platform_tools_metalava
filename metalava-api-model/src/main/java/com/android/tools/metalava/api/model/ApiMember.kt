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

package com.android.tools.metalava.api.model

/**
 * Read-only view of a member declared on an [ApiClass] (field, method, constructor, or property).
 */
interface ApiMember : ApiItem {
    /** Simple name of this member. */
    val name: String

    /**
     * Target languages in which this member is visible (defaults to all three [ApiTargetLanguage]
     * values when no target-language modifier is written).
     *
     * Named `supportedTargetLanguages` to avoid a JVM getter clash with internal
     * `Item.targetLanguages`.
     */
    val supportedTargetLanguages: Set<ApiTargetLanguage>

    /**
     * Whether this member carried Metalava's synthetic `@ForRemoval` marker (distinct from Java's
     * `@Deprecated(forRemoval = true)`).
     */
    val isForRemoval: Boolean

    override val containingClass: ApiClass
}
