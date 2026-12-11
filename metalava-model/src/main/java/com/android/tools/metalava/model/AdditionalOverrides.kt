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

    /**
     * Legacy mode that retains additional overrides needed to compile stubs and their reverse
     * dependencies, including some overrides that are not strictly required (such as
     * `java.lang.Object` methods on classes implementing interfaces, single interface `default`
     * method overrides on non-subclassable classes, and interface overrides of multiple `abstract`
     * super methods).
     */
    YES,

    /**
     * Retain only the additional overrides strictly needed to compile stubs and their reverse
     * dependencies.
     *
     * Compared to [YES], this elides:
     * - concrete overrides of `java.lang.Object` methods (`equals`, `hashCode`, `toString`) when no
     *   visible abstract superclass re-abstracts them, even if an implemented interface also
     *   declares them,
     * - concrete overrides of a single visible interface `default` method on non-subclassable
     *   (`final`, `enum`, or `record`) classes,
     * - interface methods inheriting only `abstract` superinterface methods (no JLS §9.4.1.3
     *   `default` conflict), and
     * - overrides that would only be required by super methods outside the target API surface.
     */
    MINIMAL,
    ;

    /**
     * Whether type comparison for override elision should also compare erased types (taking type
     * parameter bounds into account).
     */
    val compareErasedTypes: Boolean
        get() = this != NO
}
