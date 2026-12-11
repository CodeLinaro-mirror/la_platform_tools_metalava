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

package com.android.tools.metalava.model

/**
 * Controls which additional overriding methods are retained in API signature files even when a
 * super method with an equivalent signature exists in the API.
 */
enum class AdditionalOverrides {
    /**
     * Do not retain additional overrides solely for stub compilation; elide any override whose
     * signature matches an ancestor method in the API without comparing erased type parameter
     * bounds.
     */
    NO,

    /** Retain additional overrides needed to compile stubs and their reverse dependencies. */
    YES,
    ;

    /**
     * Whether type comparison for override elision should also compare erased types (taking type
     * parameter bounds into account).
     */
    val compareErasedTypes: Boolean
        get() = this != NO
}
