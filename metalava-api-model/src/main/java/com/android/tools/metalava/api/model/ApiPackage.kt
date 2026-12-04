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

/** Read-only view of an API package declaration. */
interface ApiPackage : ApiItem {
    /** Fully qualified dot-separated package name (empty string for the default package). */
    val qualifiedName: String

    /**
     * All top-level and nested classes declared in this package, excluding Kotlin `typealias`
     * declarations (see [allTypeAliases]).
     */
    val allClasses: List<ApiClass>

    /** All Kotlin `typealias` declarations in this package. */
    val allTypeAliases: List<ApiTypeAlias>
}
