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

package com.android.tools.metalava.api.signature

import com.android.tools.metalava.api.model.ApiModifier
import com.android.tools.metalava.api.model.InternalMetalavaModelApi
import java.util.Objects
import java.util.function.Predicate

/**
 * Policy controlling how streaming methods on [SignatureReader] handle modifier annotations during
 * parsing.
 *
 * Regardless of mode, `@Deprecated` / `@java.lang.Deprecated` and `@ForRemoval` are always
 * recognized to populate [ApiModifier.DEPRECATED] and internal removal state.
 */
class AnnotationMode
private constructor(
    /** Human-readable mode label returned by [toString]. */
    private val description: String,

    /** Optional filter predicate used by [filtered]; `null` for [ALL] and [NONE]. */
    private val predicate: Predicate<String>?,
) {
    /**
     * Returns the filter predicate configured via [filtered], or `null` for [ALL] and [NONE].
     *
     * Exposed as a method rather than a Kotlin property so `@InternalMetalavaModelApi` is emitted
     * on the JVM method for Java callers as well.
     */
    @InternalMetalavaModelApi fun getPredicate(): Predicate<String>? = predicate

    override fun equals(other: Any?): Boolean =
        this === other ||
            (other is AnnotationMode &&
                description == other.description &&
                predicate == other.predicate)

    override fun hashCode(): Int = Objects.hash(description, predicate)

    override fun toString(): String = description

    companion object {
        /**
         * Parses every modifier annotation (with shortened names expanded) using codebase-free
         * value parsing.
         */
        @JvmField val ALL: AnnotationMode = AnnotationMode("ALL", null)

        /**
         * Skips all modifier annotations without allocating
         * [com.android.tools.metalava.api.model.ApiAnnotation] instances, while still recognizing
         * `@Deprecated` and `@ForRemoval`.
         */
        @JvmField val NONE: AnnotationMode = AnnotationMode("NONE", null)

        /**
         * Returns a mode that parses only modifier annotations whose unshortened qualified name
         * satisfies [predicate], skipping non-matching annotations without allocating
         * [com.android.tools.metalava.api.model.ApiAnnotation] instances.
         *
         * @param predicate tested against each annotation's unshortened qualified name. Must be
         *   thread-safe if the returned [AnnotationMode] is shared concurrently across threads.
         */
        @JvmStatic
        fun filtered(
            predicate: Predicate<String>,
        ): AnnotationMode = AnnotationMode("FILTERED", predicate)
    }
}
