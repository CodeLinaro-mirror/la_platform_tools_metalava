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

/** Read-only view of a type reference in an API signature. */
interface ApiType {
    /**
     * Generates the canonical string representation of this type including type arguments (e.g.
     * `"java.util.List<java.lang.String>"`), without spaces after commas between type arguments.
     */
    fun toTypeString(): String

    /**
     * Generates the string representation of this type including type arguments, inserting `", "`
     * between generic type arguments when [spaceBetweenTypeArguments] is `true` or `","` when
     * `false` (matching [toTypeString]).
     */
    fun toTypeString(spaceBetweenTypeArguments: Boolean): String

    /**
     * Generates the string representation of this type including type arguments, inserting `", "`
     * between generic type arguments when [spaceBetweenTypeArguments] is `true` and preserving
     * Kotlin-style nullability suffixes (`?` for nullable, `!` for platform) when
     * [includeNullability] is `true`.
     */
    fun toTypeString(
        spaceBetweenTypeArguments: Boolean,
        includeNullability: Boolean,
    ): String

    /**
     * Generates the string representation of this type with generic type arguments erased (e.g.
     * `"java.util.List"`).
     */
    fun toErasedTypeString(): String

    /**
     * Generates a simplified string representation of this type with leading `java.lang.` prefix
     * stripped (e.g. `"String"` for `java.lang.String`).
     */
    fun toSimpleTypeString(): String

    /** Nullability of this type reference. */
    val nullability: ApiNullability

    /** Type-use annotations attached directly to this type reference, in declaration order. */
    val annotations: List<ApiAnnotation>

    /**
     * Erased JVM/DEX type descriptor for this type (e.g. `"Ljava/util/Map;"`, `"I"`, or
     * `"[Ljava/lang/String;"`).
     *
     * @throws IllegalStateException if this type is an [ApiWildcardType].
     */
    val jvmDescriptor: String
}

/** Read-only view of a class or interface type reference (possibly parameterized). */
interface ApiClassType : ApiType {
    /** Fully qualified erased class name (e.g. `"java.util.Map.Entry"`). */
    val qualifiedName: String

    /**
     * Unqualified simple class name of this type (e.g. `"String"` for `"java.lang.String"` and
     * `"Entry"` for `"java.util.Map.Entry"`).
     */
    val className: String

    /** Enclosing outer class type when this type represents a nested class, or `null` otherwise. */
    val outerClassType: ApiClassType?

    /**
     * Dot-separated package name of this class type (e.g. `"java.util"` for
     * `"java.util.Map.Entry"`), or `""` for the root package.
     */
    val packageName: String
        get() {
            var outermost: ApiClassType = this
            while (true) {
                outermost = outermost.outerClassType ?: break
            }
            val outermostName = outermost.qualifiedName
            val dotIndex = outermostName.lastIndexOf('.')
            return if (dotIndex < 0) "" else outermostName.substring(0, dotIndex)
        }

    /** Generic type arguments supplied to this class type, or empty if unparameterized. */
    val arguments: List<ApiType>
}

/** Read-only view of an array or varargs type reference. */
interface ApiArrayType : ApiType {
    /** Element type of this array. */
    val componentType: ApiType

    /** `true` if this array represents a varargs (`...`) parameter type. */
    val isVarargs: Boolean
}

/** Read-only view of a wildcard type argument (`?`, `? extends T`, or `? super T`). */
interface ApiWildcardType : ApiType {
    /** Upper (`extends`) bound of this wildcard, or `null` if none is specified. */
    val extendsBound: ApiType?

    /** Lower (`super`) bound of this wildcard, or `null` if none is specified. */
    val superBound: ApiType?
}
