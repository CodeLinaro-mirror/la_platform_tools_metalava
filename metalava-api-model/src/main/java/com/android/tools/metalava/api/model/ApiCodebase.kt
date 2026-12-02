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
 */
interface ApiCodebase {
    /** All packages declared in this codebase. */
    val allPackages: List<ApiPackage>

    /** All top-level and nested classes across every package in this codebase. */
    val allClasses: List<ApiClass>
        get() = allPackages.flatMap { it.allClasses }

    /**
     * Finds a class present in this codebase by its fully qualified name (using `.` for nested
     * classes, e.g. `"java.util.Map.Entry"`), or returns `null` if absent.
     *
     * Depending on the backing implementation, this may include non-emitted classpath or fabricated
     * stub classes; use [findApiClass] to restrict lookups to emitted API classes.
     */
    fun findClass(className: String): ApiClass?

    /**
     * Finds an emitted API class declared in this codebase by its fully qualified name (using `.`
     * for nested classes, e.g. `"java.util.Map.Entry"`), or returns `null` if absent or non-emitted
     * (for example, a classpath type or fabricated stub).
     */
    fun findApiClass(className: String): ApiClass?
}
