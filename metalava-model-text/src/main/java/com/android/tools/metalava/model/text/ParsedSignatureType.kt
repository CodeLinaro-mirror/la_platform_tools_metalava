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

package com.android.tools.metalava.model.text

import com.android.tools.metalava.api.model.ApiArrayType
import com.android.tools.metalava.api.model.ApiClassType
import com.android.tools.metalava.api.model.ApiNullability
import com.android.tools.metalava.api.model.ApiType
import com.android.tools.metalava.api.model.ApiWildcardType
import com.android.tools.metalava.model.WellKnownTypes
import com.android.tools.metalava.model.text.ErasedTypeDescriptorResolver.Companion.isNonEllipsisDot
import com.android.tools.metalava.model.text.ErasedTypeDescriptorResolver.Companion.scanIdentifierEnd
import com.android.tools.metalava.model.text.ErasedTypeDescriptorResolver.Companion.skipBalanced
import com.android.tools.metalava.model.text.ErasedTypeDescriptorResolver.Companion.skipPostSegment
import com.android.tools.metalava.model.text.ErasedTypeDescriptorResolver.Companion.skipQuoted
import com.android.tools.metalava.model.text.ErasedTypeDescriptorResolver.Companion.skipWhitespace
import com.android.tools.metalava.model.text.ErasedTypeDescriptorResolver.Companion.skipWhitespaceAndAnnotations

/** Shared stateless resolver used by streaming [ParsedSignatureType] instances. */
internal val STREAMING_TYPE_RESOLVER = ErasedTypeDescriptorResolver()

/**
 * Lazy, codebase-free [ApiType] backed by a raw signature file [rawType] string and enclosing
 * [scope].
 *
 * String representations, JVM descriptors, and structural children (generic arguments, array
 * component types, and wildcard bounds) are computed on first access so consumers that only inspect
 * erased or source type strings allocate no nested AST nodes.
 */
internal open class ParsedSignatureType(
    /** Raw type text sliced from the signature file. */
    val rawType: String,

    /** Enclosing type parameter scope active where this type appeared. */
    val scope: ErasedTypeScope,

    /** Whether this type represents a varargs parameter (including Kotlin `vararg` keyword). */
    private val varargsFlag: Boolean = false,
) : ApiType {
    /** Lazily formatted compact source-style type string without spaces after argument commas. */
    private val cachedTypeString: String by
        lazy(LazyThreadSafetyMode.NONE) {
            STREAMING_TYPE_RESOLVER.resolveSourceType(
                rawType,
                scope = scope,
                isVarargs = varargsFlag,
                spaceBetweenTypeArguments = false,
            )
        }

    /** Lazily formatted source-style type string with `, ` between generic type arguments. */
    private val cachedSpacedTypeString: String by
        lazy(LazyThreadSafetyMode.NONE) {
            STREAMING_TYPE_RESOLVER.resolveSourceType(
                rawType,
                scope = scope,
                isVarargs = varargsFlag,
                spaceBetweenTypeArguments = true,
            )
        }

    /** Lazily formatted erased source-style type string (varargs rendered as `[]`). */
    private val cachedErasedTypeString: String by
        lazy(LazyThreadSafetyMode.NONE) {
            STREAMING_TYPE_RESOLVER.resolveErasedTypeString(
                rawType,
                scope = scope,
                isVarargs = varargsFlag,
            )
        }

    /** Lazily formatted simplified source-style type string (legacy `java.lang.` stripping). */
    private val cachedSimpleTypeString: String by
        lazy(LazyThreadSafetyMode.NONE) {
            STREAMING_TYPE_RESOLVER.resolveSimpleTypeString(
                rawType,
                scope = scope,
                isVarargs = varargsFlag,
            )
        }

    /** Lazily resolved erased JVM/DEX type descriptor. */
    private val cachedJvmDescriptor: String by
        lazy(LazyThreadSafetyMode.NONE) {
            STREAMING_TYPE_RESOLVER.resolveDescriptor(
                rawType,
                scope = scope,
                isVarargs = varargsFlag,
            )
        }

    override fun toTypeString(): String = cachedTypeString

    override fun toTypeString(spaceBetweenTypeArguments: Boolean): String =
        if (spaceBetweenTypeArguments) cachedSpacedTypeString else cachedTypeString

    /**
     * Formats the compact source-style representation of this type while preserving `?` and `!`
     * nullability suffixes, used to distinguish `@KotlinOnly` callable overloads during merging.
     */
    internal fun toNullabilityAwareTypeString(): String =
        STREAMING_TYPE_RESOLVER.resolveSourceType(
            rawType,
            scope = scope,
            isVarargs = varargsFlag,
            spaceBetweenTypeArguments = false,
            includeNullability = true,
        )

    override fun toErasedTypeString(): String = cachedErasedTypeString

    override fun toSimpleTypeString(): String = cachedSimpleTypeString

    override val nullability: ApiNullability
        get() {
            val trimmed = rawType.trim()
            return when {
                trimmed.endsWith('?') -> ApiNullability.NULLABLE
                trimmed.endsWith('!') -> ApiNullability.PLATFORM
                extractSingleUnparameterizedIdentifier(
                    trimmed,
                    skipWhitespaceAndAnnotations(trimmed, 0),
                ) in PRIMITIVE_NAMES -> ApiNullability.NONNULL
                else -> ApiNullability.UNDEFINED
            }
        }

    override val jvmDescriptor: String
        get() = cachedJvmDescriptor

    override fun toString(): String = toTypeString()

    companion object {
        /** Java primitive type keywords recognized as non-class [ParsedSignatureType]s. */
        private val PRIMITIVE_NAMES =
            setOf("boolean", "byte", "char", "double", "float", "int", "long", "short", "void")

        /**
         * Creates the appropriate [ParsedSignatureType] subtype ([ParsedArrayType],
         * [ParsedWildcardType], [ParsedClassType], or base [ParsedSignatureType] for primitives and
         * type variables) by inspecting only the outer syntactic shape of [rawType].
         */
        fun create(
            rawType: String,
            scope: ErasedTypeScope,
            isVarargsModifier: Boolean = false,
        ): ParsedSignatureType {
            val trimmed = rawType.trim()
            val arraySplit = splitOutermostArrayDimension(trimmed)
            if (arraySplit != null && (arraySplit.isEllipsis || !isVarargsModifier)) {
                return ParsedArrayType(
                    rawType = trimmed,
                    scope = scope,
                    isVarargs = arraySplit.isEllipsis,
                    componentRawType = arraySplit.componentRawType,
                )
            }
            if (isVarargsModifier) {
                // Kotlin `vararg` parameter whose element type is non-ellipsis (including an array
                // type such as `T[]`), adding one outer varargs array dimension.
                return ParsedArrayType(
                    rawType = trimmed,
                    scope = scope,
                    isVarargs = true,
                    componentRawType = trimmed,
                )
            }

            val start = skipWhitespaceAndAnnotations(trimmed, 0)
            if (start < trimmed.length && trimmed[start] == '?') {
                return ParsedWildcardType(trimmed, scope)
            }

            val singleIdent = extractSingleUnparameterizedIdentifier(trimmed, start)
            if (
                singleIdent != null &&
                    (singleIdent in PRIMITIVE_NAMES ||
                        singleIdent == "dynamic" ||
                        scope.contains(singleIdent))
            ) {
                return ParsedSignatureType(trimmed, scope)
            }

            return ParsedClassType(trimmed, scope)
        }

        /** Result of peeling the single outermost `[]` or `...` dimension off a type string. */
        private class ArrayDimensionSplit(
            /** Raw type text remaining after removing the outermost dimension. */
            val componentRawType: String,

            /** Whether the peeled outermost dimension was written as a `...` ellipsis. */
            val isEllipsis: Boolean,
        )

        /**
         * Scans [type] forward past the base type and any array dimensions, returning the split for
         * the last (outermost) `[]` or `...` dimension, or `null` if [type] is not an array type.
         */
        private fun splitOutermostArrayDimension(type: String): ArrayDimensionSplit? {
            val length = type.length
            var pos = skipWhitespaceAndAnnotations(type, 0)
            if (pos >= length || type[pos] == '?') {
                return null
            }

            // Skip the base identifier / qualified name with any nested `<...>` and nullability.
            pos = scanIdentifierEnd(type, pos)
            pos = skipPostSegment(type, pos)
            while (isNonEllipsisDot(type, pos)) {
                pos = skipWhitespaceAndAnnotations(type, pos + 1)
                pos = scanIdentifierEnd(type, pos)
                pos = skipPostSegment(type, pos)
            }

            // Record the end of the component immediately preceding the outermost array dimension
            // (before any type-use annotation attached to that outermost dimension).
            var lastComponentEnd = -1
            var lastIsEllipsis = false
            while (pos < length) {
                val beforeDim = pos
                pos = skipWhitespaceAndAnnotations(type, pos)
                if (pos >= length) break
                val c = type[pos]
                when {
                    c == '[' -> {
                        pos++
                        pos = skipWhitespace(type, pos)
                        if (pos < length && type[pos] == ']') {
                            pos++
                            lastComponentEnd = beforeDim
                            lastIsEllipsis = false
                        } else {
                            break
                        }
                    }
                    c == '.' && !isNonEllipsisDot(type, pos) -> {
                        pos += 3
                        lastComponentEnd = beforeDim
                        lastIsEllipsis = true
                    }
                    c == '?' || c == '!' -> {
                        pos++
                    }
                    else -> break
                }
            }

            if (lastComponentEnd < 0) {
                return null
            }
            return ArrayDimensionSplit(
                componentRawType = type.substring(0, lastComponentEnd).trimEnd(),
                isEllipsis = lastIsEllipsis,
            )
        }

        /**
         * If [type] starting at [start] consists of a single unqualified identifier (with only
         * optional trailing `?`/`!` nullability markers and whitespace), returns that identifier;
         * otherwise returns `null`.
         */
        private fun extractSingleUnparameterizedIdentifier(type: String, start: Int): String? {
            val end = scanIdentifierEnd(type, start)
            if (end == start) return null
            var pos = end
            while (pos < type.length) {
                val c = type[pos]
                if (c.isWhitespace() || c == '?' || c == '!') {
                    pos++
                } else {
                    return null
                }
            }
            return type.substring(start, end)
        }

        /**
         * Extracts the top-level generic type arguments of the innermost class segment of [type],
         * or returns [emptyList] if that segment is unparameterized.
         */
        internal fun parseInnermostTypeArguments(
            type: String,
            scope: ErasedTypeScope,
        ): List<ApiType> {
            val length = type.length
            var pos = skipWhitespaceAndAnnotations(type, 0)
            var lastArgsStart = -1
            var lastArgsEnd = -1

            while (pos < length) {
                pos = scanIdentifierEnd(type, pos)
                pos = skipWhitespace(type, pos)
                if (pos < length && type[pos] == '<') {
                    val argsStart = pos + 1
                    val afterAngles = skipBalanced(type, pos, '<', '>')
                    lastArgsStart = argsStart
                    lastArgsEnd = afterAngles - 1
                    pos = afterAngles
                } else {
                    lastArgsStart = -1
                    lastArgsEnd = -1
                }
                while (
                    pos < length &&
                        (type[pos].isWhitespace() || type[pos] == '?' || type[pos] == '!')
                ) {
                    pos++
                }
                if (isNonEllipsisDot(type, pos)) {
                    pos = skipWhitespaceAndAnnotations(type, pos + 1)
                } else {
                    break
                }
            }

            if (lastArgsStart < 0 || lastArgsEnd <= lastArgsStart) {
                return emptyList()
            }

            return buildList {
                var argStart = lastArgsStart
                var angleDepth = 0
                var parenDepth = 0
                var i = lastArgsStart
                while (i < lastArgsEnd) {
                    when (val c = type[i]) {
                        '<' -> angleDepth++
                        '>' -> if (angleDepth > 0) angleDepth--
                        '(' -> parenDepth++
                        ')' -> if (parenDepth > 0) parenDepth--
                        '"',
                        '\'' -> {
                            i = skipQuoted(type, i + 1, c)
                            continue
                        }
                        ',' -> {
                            if (angleDepth == 0 && parenDepth == 0) {
                                val arg = type.substring(argStart, i).trim()
                                if (arg.isNotEmpty()) {
                                    add(create(arg, scope))
                                }
                                argStart = i + 1
                            }
                        }
                    }
                    i++
                }
                val lastArg = type.substring(argStart, lastArgsEnd).trim()
                if (lastArg.isNotEmpty()) {
                    add(create(lastArg, scope))
                }
            }
        }

        /**
         * Parses `(extendsBound, superBound)` from a wildcard [type] string, supplying an implicit
         * `java.lang.Object` upper bound when omitted to match eager `DefaultTypeItemParser`.
         */
        internal fun parseWildcardBounds(
            type: String,
            scope: ErasedTypeScope,
        ): Pair<ApiType?, ApiType?> {
            var pos = skipWhitespaceAndAnnotations(type, 0)
            if (pos >= type.length || type[pos] != '?') {
                return WellKnownTypes.JAVA_LANG_OBJECT_NON_NULL_TYPE to null
            }
            pos = skipWhitespace(type, pos + 1)
            val kwStart = pos
            val kwEnd = scanIdentifierEnd(type, pos)
            val kw = type.substring(kwStart, kwEnd)
            val boundText = type.substring(kwEnd).trim()
            if (boundText.isEmpty()) {
                return WellKnownTypes.JAVA_LANG_OBJECT_NON_NULL_TYPE to null
            }
            return when (kw) {
                "extends" -> create(boundText, scope) to null
                "super" -> WellKnownTypes.JAVA_LANG_OBJECT_NON_NULL_TYPE to create(boundText, scope)
                else -> WellKnownTypes.JAVA_LANG_OBJECT_NON_NULL_TYPE to null
            }
        }
    }
}

/** Lazy [ApiClassType] backed by a raw signature class/interface type string. */
internal class ParsedClassType(
    rawType: String,
    scope: ErasedTypeScope,

    /** Optional precomputed JVM descriptor (used for class self-types to preserve `$` nesting). */
    private val explicitJvmDescriptor: String? = null,
) : ParsedSignatureType(rawType, scope, varargsFlag = false), ApiClassType {
    override val qualifiedName: String
        get() = toErasedTypeString()

    override val jvmDescriptor: String
        get() = explicitJvmDescriptor ?: super.jvmDescriptor

    override val arguments: List<ApiType> by
        lazy(LazyThreadSafetyMode.NONE) { parseInnermostTypeArguments(rawType, scope) }
}

/** Lazy [ApiArrayType] backed by a raw signature array or varargs type string. */
internal class ParsedArrayType(
    rawType: String,
    scope: ErasedTypeScope,
    override val isVarargs: Boolean,

    /** Raw type text for the single-dimension-peeled element type. */
    private val componentRawType: String,
) : ParsedSignatureType(rawType, scope, varargsFlag = isVarargs), ApiArrayType {
    override val componentType: ApiType by
        lazy(LazyThreadSafetyMode.NONE) { create(componentRawType, scope) }

    override val nullability: ApiNullability
        get() =
            if (rawType.trimEnd() == componentRawType.trimEnd()) {
                // Kotlin `vararg` parameter without explicit `...`: any trailing `?`/`!` in
                // rawType belongs to componentType rather than the outer array.
                ApiNullability.UNDEFINED
            } else {
                super.nullability
            }
}

/** Lazy [ApiWildcardType] backed by a raw signature wildcard type string. */
internal class ParsedWildcardType(
    rawType: String,
    scope: ErasedTypeScope,
) : ParsedSignatureType(rawType, scope, varargsFlag = false), ApiWildcardType {
    /** Lazily parsed `(extendsBound, superBound)` pair. */
    private val bounds: Pair<ApiType?, ApiType?> by
        lazy(LazyThreadSafetyMode.NONE) { parseWildcardBounds(rawType, scope) }

    override val extendsBound: ApiType?
        get() = bounds.first

    override val superBound: ApiType?
        get() = bounds.second

    override val nullability: ApiNullability
        get() = ApiNullability.UNDEFINED

    override val jvmDescriptor: String
        get() = error("Cannot get internal name of wildcard type ${toTypeString()}")
}
