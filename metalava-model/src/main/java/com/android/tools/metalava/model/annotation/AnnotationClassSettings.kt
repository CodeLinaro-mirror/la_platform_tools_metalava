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

package com.android.tools.metalava.model.annotation

import com.android.tools.metalava.model.AnnotationTarget

/**
 * Configured properties for a matching annotation class.
 *
 * Wrapping [targets] in a data class allows additional annotation-level settings to be added
 * without changing [AnnotationClassSettings] lookup signatures.
 */
data class AnnotationClassProperties(
    /** The set of [AnnotationTarget]s where matching annotations should be included. */
    val targets: Set<AnnotationTarget>,
)

/** Encapsulates lookup of configured [AnnotationClassProperties] by annotation class name. */
class AnnotationClassSettings
private constructor(
    /** Exact annotation class qualified name to properties mappings. */
    private val byQualifiedName: Map<String, AnnotationClassProperties>,
) {
    /**
     * Return the configured [AnnotationClassProperties] for the annotation with [qualifiedName], or
     * `null` if no entry matches.
     */
    operator fun get(qualifiedName: String): AnnotationClassProperties? =
        byQualifiedName[qualifiedName]

    override fun equals(other: Any?): Boolean =
        this === other ||
            (other is AnnotationClassSettings && byQualifiedName == other.byQualifiedName)

    override fun hashCode(): Int = byQualifiedName.hashCode()

    override fun toString(): String = "AnnotationClassSettings(byQualifiedName=$byQualifiedName)"

    companion object {
        /** An empty [AnnotationClassSettings] containing no mappings. */
        val EMPTY = AnnotationClassSettings(emptyMap())

        /** Create an [AnnotationClassSettings] from an exact qualified-name [map]. */
        fun of(map: Map<String, AnnotationClassProperties>): AnnotationClassSettings =
            if (map.isEmpty()) EMPTY else AnnotationClassSettings(map.toMap())

        /** Build an [AnnotationClassSettings] using a [Builder]. */
        fun build(block: Builder.() -> Unit): AnnotationClassSettings =
            Builder().apply(block).build()
    }

    /** Builder for constructing an immutable [AnnotationClassSettings] instance. */
    class Builder {
        private val byQualifiedName = mutableMapOf<String, AnnotationClassProperties>()

        /** Associate the exact annotation [qualifiedName] with [properties]. */
        fun put(qualifiedName: String, properties: AnnotationClassProperties) {
            byQualifiedName[qualifiedName] = properties
        }

        /** Add all entries from [other], overriding any matching entries already recorded. */
        fun putAll(other: AnnotationClassSettings) {
            byQualifiedName.putAll(other.byQualifiedName)
        }

        /** Build an immutable [AnnotationClassSettings] from the recorded entries. */
        fun build(): AnnotationClassSettings =
            if (byQualifiedName.isEmpty()) EMPTY
            else AnnotationClassSettings(byQualifiedName.toMap())
    }
}
