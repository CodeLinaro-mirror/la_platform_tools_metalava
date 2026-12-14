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
 * Read-only view of an API codebase, typically returned by
 * [com.android.tools.metalava.api.signature.SignatureReader].
 *
 * Although this interface exposes no mutators, instances (and the model objects reachable from
 * them) are **not** safe for concurrent multi-threaded reads due to internal lazy initialization
 * and caching. Confine each instance to a single thread at a time (or synchronize externally), and
 * use safe publication when transferring an instance between threads.
 */
interface ApiCodebase {
    /** All packages declared in this codebase. */
    val allPackages: List<ApiPackage>

    /**
     * All top-level and nested classes across every package in this codebase, excluding Kotlin
     * `typealias` declarations (see [allTypeAliases]).
     */
    val allClasses: List<ApiClass>
        get() = allPackages.flatMap { it.allClasses }

    /** All Kotlin `typealias` declarations across every package in this codebase. */
    val allTypeAliases: List<ApiTypeAlias>
        get() = allPackages.flatMap { it.allTypeAliases }

    /**
     * Finds an emitted API class declared in this codebase by its fully qualified name (using `.`
     * for nested classes, e.g. `"java.util.Map.Entry"`), or returns `null` if absent, non-emitted
     * (for example, a classpath type or fabricated stub), or a Kotlin `typealias` (use
     * [findApiTypeAlias] instead).
     */
    fun findApiClass(className: String): ApiClass?

    /**
     * Finds an emitted Kotlin `typealias` declared in this codebase by its fully qualified name
     * (e.g. `"foo.StringList"`), or returns `null` if absent, non-emitted, or not a `typealias`.
     */
    fun findApiTypeAlias(typeAliasName: String): ApiTypeAlias?
}
