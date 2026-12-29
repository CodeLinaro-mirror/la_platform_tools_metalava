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

import com.android.tools.metalava.api.model.ApiAnnotation
import com.android.tools.metalava.api.model.ApiArrayType
import com.android.tools.metalava.api.model.ApiClassType
import com.android.tools.metalava.api.model.ApiNullability
import com.android.tools.metalava.api.model.ApiType
import com.android.tools.metalava.api.model.ApiWildcardType
import com.android.tools.metalava.model.WellKnownTypes
import com.android.tools.metalava.model.parser.SharedTokenType
import com.android.tools.metalava.model.text.ErasedTypeDescriptorResolver.Companion.isNonEllipsisDot
import com.android.tools.metalava.model.text.ErasedTypeDescriptorResolver.Companion.scanIdentifierEnd
import com.android.tools.metalava.model.text.ErasedTypeDescriptorResolver.Companion.skipBalanced
import com.android.tools.metalava.model.text.ErasedTypeDescriptorResolver.Companion.skipPostSegment
import com.android.tools.metalava.model.text.ErasedTypeDescriptorResolver.Companion.skipQuoted
import com.android.tools.metalava.model.text.ErasedTypeDescriptorResolver.Companion.skipWhitespace
import com.android.tools.metalava.model.text.ErasedTypeDescriptorResolver.Companion.skipWhitespaceAndAnnotations
import com.android.tools.metalava.model.text.parser.SignatureFileLexer
import com.android.tools.metalava.model.value.ValueParser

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

    override fun toTypeString(
        spaceBetweenTypeArguments: Boolean,
        includeNullability: Boolean,
    ): String =
        if (!includeNullability) {
            toTypeString(spaceBetweenTypeArguments)
        } else {
            STREAMING_TYPE_RESOLVER.resolveSourceType(
                rawType,
                scope = scope,
                isVarargs = varargsFlag,
                spaceBetweenTypeArguments = spaceBetweenTypeArguments,
                includeNullability = true,
            )
        }

    /**
     * Formats the compact source-style representation of this type while preserving `?` and `!`
     * nullability suffixes, used to distinguish `@KotlinOnly` callable overloads during merging.
     */
    internal fun toNullabilityAwareTypeString(): String =
        toTypeString(spaceBetweenTypeArguments = false, includeNullability = true)

    override fun toErasedTypeString(): String = cachedErasedTypeString

    override fun toSimpleTypeString(): String = cachedSimpleTypeString

    override val annotations: List<ApiAnnotation> by
        lazy(LazyThreadSafetyMode.NONE) { parseLeadingAnnotations(rawType) }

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
            val arrayInfo = collectArrayDimensions(trimmed)
            if (
                arrayInfo != null && (arrayInfo.dimensions.last().isEllipsis || !isVarargsModifier)
            ) {
                return createParsedArrayType(
                    trimmed,
                    scope,
                    arrayInfo,
                    arrayInfo.dimensions.lastIndex
                )
            }
            if (isVarargsModifier) {
                // Kotlin `vararg` parameter whose element type is non-ellipsis (including an array
                // type such as `T[]`), adding one outer varargs array dimension.
                return ParsedArrayType(
                    rawType = trimmed,
                    scope = scope,
                    isVarargs = true,
                    annotationsSource = null,
                    annotationsOffset = -1,
                    componentTypeFactory = { create(trimmed, scope) },
                    isSyntheticVarargs = true,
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

        /** Single parsed array dimension slice inside an array type string. */
        private class ArrayDimensionSlice(
            /** Start offset of any leading `@Annotation`s preceding this `[]` or `...`. */
            val annotationsStart: Int,

            /** Start offset of `[` or `...` (equal to [annotationsStart] when unannotated). */
            val bracketsStart: Int,

            /** End offset after `]`/`...` and any immediately following `?`/`!` suffix. */
            val endOffset: Int,

            /** Whether this dimension was written as a `...` ellipsis. */
            val isEllipsis: Boolean,
        )

        /** Parsed array dimensions collected left-to-right following [baseEnd]. */
        private class ArrayDimensionsInfo(
            /** End offset of the deepest non-array base component type (including nullability). */
            val baseEnd: Int,

            /** Consecutive array dimensions ordered left-to-right as written in source. */
            val dimensions: List<ArrayDimensionSlice>,
        )

        /**
         * Builds a [ParsedArrayType] for [dimIndex] (where `dimensions.lastIndex` is the outermost
         * dimension and `0` is the innermost 1D array).
         *
         * Matches JLS 10.2 and `DefaultTypeItemParser`: type-use annotations on multi-dimensional
         * arrays (`@A String @B [] @C []`) apply outer-to-inner (`dimensions[size - 1 -
         * dimIndex]`), whereas Metalava nullability suffixes (`String! []! []?`) and varargs
         * ellipses apply inner-to-outer (`dimensions[dimIndex]`).
         */
        private fun createParsedArrayType(
            fullRawType: String,
            scope: ErasedTypeScope,
            info: ArrayDimensionsInfo,
            dimIndex: Int,
        ): ParsedArrayType {
            val dim = info.dimensions[dimIndex]
            val annotationDim = info.dimensions[info.dimensions.size - 1 - dimIndex]
            val sliceRawType =
                if (dimIndex == info.dimensions.lastIndex) {
                    fullRawType
                } else {
                    fullRawType.substring(0, dim.endOffset).trimEnd()
                }
            val hasAnnotations = annotationDim.annotationsStart < annotationDim.bracketsStart
            return ParsedArrayType(
                rawType = sliceRawType,
                scope = scope,
                isVarargs = dim.isEllipsis,
                annotationsSource = if (hasAnnotations) fullRawType else null,
                annotationsOffset = if (hasAnnotations) annotationDim.annotationsStart else -1,
                componentTypeFactory = {
                    if (dimIndex > 0) {
                        createParsedArrayType(fullRawType, scope, info, dimIndex - 1)
                    } else {
                        create(fullRawType.substring(0, info.baseEnd).trimEnd(), scope)
                    }
                },
                isSyntheticVarargs = false,
            )
        }

        /**
         * Scans [type] forward past the base type and all consecutive `[]` or `...` dimensions,
         * returning `null` if [type] is not an array type.
         */
        private fun collectArrayDimensions(type: String): ArrayDimensionsInfo? {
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

            val baseEnd = pos
            var dimensions: MutableList<ArrayDimensionSlice>? = null
            while (pos < length) {
                val annStart = skipWhitespace(type, pos)
                val bracketsStart = skipWhitespaceAndAnnotations(type, annStart)
                if (bracketsStart >= length) break
                val c = type[bracketsStart]
                when {
                    c == '[' -> {
                        var end = skipWhitespace(type, bracketsStart + 1)
                        if (end < length && type[end] == ']') {
                            end = skipDimensionNullability(type, end + 1)
                            if (dimensions == null) {
                                dimensions = mutableListOf()
                            }
                            dimensions.add(
                                ArrayDimensionSlice(
                                    annotationsStart = annStart,
                                    bracketsStart = bracketsStart,
                                    endOffset = end,
                                    isEllipsis = false,
                                )
                            )
                            pos = end
                        } else {
                            break
                        }
                    }
                    c == '.' && !isNonEllipsisDot(type, bracketsStart) -> {
                        val end = skipDimensionNullability(type, bracketsStart + 3)
                        if (dimensions == null) {
                            dimensions = mutableListOf()
                        }
                        dimensions.add(
                            ArrayDimensionSlice(
                                annotationsStart = annStart,
                                bracketsStart = bracketsStart,
                                endOffset = end,
                                isEllipsis = true,
                            )
                        )
                        pos = end
                    }
                    else -> break
                }
            }

            return if (dimensions.isNullOrEmpty()) null
            else ArrayDimensionsInfo(baseEnd, dimensions)
        }

        /**
         * Advances past any `?`/`!` nullability suffix characters following an array dimension,
         * permitting optional intervening whitespace (matching `DefaultTypeItemParser`).
         */
        private fun skipDimensionNullability(type: String, start: Int): Int {
            var end = start
            var scan = skipWhitespace(type, start)
            while (scan < type.length && (type[scan] == '?' || type[scan] == '!')) {
                end = scan + 1
                scan = skipWhitespace(type, end)
            }
            return end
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
         * Parses any leading `@Annotation` usages starting at [start] in [type], returning
         * [emptyList] without lexing when no `@` precedes the next non-whitespace token.
         */
        internal fun parseLeadingAnnotations(type: String, start: Int = 0): List<ApiAnnotation> {
            val pos = skipWhitespace(type, start)
            if (pos >= type.length || type[pos] != '@') {
                return emptyList()
            }
            val end = skipWhitespaceAndAnnotations(type, pos)
            val slice = type.substring(pos, end)
            val tokenStream = SignatureFileLexer(slice).tokenize()
            return buildList {
                while (tokenStream.match(SharedTokenType.AT)) {
                    ValueParser.DEFAULT.parseAnnotationItem(
                            tokenStream,
                            slice,
                            unshorten = true,
                        )
                        ?.let { add(it) }
                }
            }
        }

        /**
         * Parses type-use annotations on a class type [type]: leading annotations at offset 0 plus
         * any annotations placed immediately after the last top-level `.` before the innermost
         * nested class segment (matching `DefaultTypeItemParser`).
         */
        internal fun parseClassTypeAnnotations(type: String): List<ApiAnnotation> {
            if ('@' !in type) return emptyList()
            val leading = parseLeadingAnnotations(type, 0)
            val length = type.length
            var pos = skipWhitespaceAndAnnotations(type, 0)
            var lastDotStart = -1
            while (pos < length) {
                pos = scanIdentifierEnd(type, pos)
                pos = skipPostSegment(type, pos)
                if (isNonEllipsisDot(type, pos)) {
                    lastDotStart = pos + 1
                    pos = skipWhitespaceAndAnnotations(type, pos + 1)
                } else {
                    break
                }
            }
            val inner =
                if (lastDotStart >= 0) parseLeadingAnnotations(type, lastDotStart) else emptyList()
            return when {
                inner.isEmpty() -> leading
                leading.isEmpty() -> inner
                else -> leading + inner
            }
        }

        /**
         * Extracts the enclosing outer [ApiClassType] from a nested class [type] string (such as
         * `java.util.Map<K, V>.Entry`), or returns `null` when [type] refers to a top-level class.
         */
        internal fun parseOuterClassType(
            type: String,
            scope: ErasedTypeScope,
        ): ApiClassType? {
            val length = type.length
            val baseStart = skipWhitespaceAndAnnotations(type, 0)
            var pos = baseStart
            if (pos >= length) return null

            // Scan the package prefix and outermost class segment (ending at the first segment
            // containing an uppercase character, a post-dot type-use annotation, or generic type
            // arguments). Leading annotations at offset 0 belong to the innermost nested class.
            val segStart = pos
            val segEnd = scanIdentifierEnd(type, segStart)
            var foundOuterClass = hasUpperCase(type, segStart, segEnd)
            pos = skipPostSegment(type, segEnd)
            if (pos > segEnd && type.substring(segEnd, pos).contains('<')) {
                foundOuterClass = true
            }
            while (!foundOuterClass && isNonEllipsisDot(type, pos)) {
                val afterDot = pos + 1
                val nextStart = skipWhitespaceAndAnnotations(type, afterDot)
                val hadAnn = nextStart > skipWhitespace(type, afterDot)
                val nextEnd = scanIdentifierEnd(type, nextStart)
                val afterSegment = skipPostSegment(type, nextEnd)
                foundOuterClass =
                    hadAnn ||
                        hasUpperCase(type, nextStart, nextEnd) ||
                        (afterSegment > nextEnd &&
                            type.substring(nextEnd, afterSegment).contains('<'))
                pos = afterSegment
            }

            // If another `.` follows the outermost class segment, find the last top-level `.` so
            // everything before it forms the immediate enclosing outer class type.
            var lastNestedDot = -1
            while (isNonEllipsisDot(type, pos)) {
                lastNestedDot = pos
                pos = skipWhitespaceAndAnnotations(type, pos + 1)
                pos = scanIdentifierEnd(type, pos)
                pos = skipPostSegment(type, pos)
            }
            if (lastNestedDot < 0) return null
            val outerRaw = type.substring(baseStart, lastNestedDot).trim()
            return if (outerRaw.isEmpty()) null else ParsedClassType(outerRaw, scope)
        }

        private fun hasUpperCase(text: String, start: Int, end: Int): Boolean {
            for (i in start until end) {
                if (text[i].isUpperCase()) return true
            }
            return false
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

    override val className: String
        get() = qualifiedName.substringAfterLast('.')

    override val outerClassType: ApiClassType? by
        lazy(LazyThreadSafetyMode.NONE) { parseOuterClassType(rawType, scope) }

    override val jvmDescriptor: String
        get() = explicitJvmDescriptor ?: super.jvmDescriptor

    override val arguments: List<ApiType> by
        lazy(LazyThreadSafetyMode.NONE) { parseInnermostTypeArguments(rawType, scope) }

    override val annotations: List<ApiAnnotation> by
        lazy(LazyThreadSafetyMode.NONE) { parseClassTypeAnnotations(rawType) }
}

/** Lazy [ApiArrayType] backed by a raw signature array or varargs type string. */
internal class ParsedArrayType(
    rawType: String,
    scope: ErasedTypeScope,
    override val isVarargs: Boolean,

    /** Full source type string holding this dimension's annotations, or `null` when unannotated. */
    private val annotationsSource: String?,

    /** Start offset in [annotationsSource] of this dimension's annotations, or `-1` when none. */
    private val annotationsOffset: Int,

    /** Lazy factory creating the single-dimension-peeled element type. */
    componentTypeFactory: () -> ApiType,

    /**
     * `true` for Kotlin `vararg` parameters whose raw type lacks a trailing `...`, so any trailing
     * `?`/`!` belongs to [componentType] rather than this outer array.
     */
    private val isSyntheticVarargs: Boolean,
) : ParsedSignatureType(rawType, scope, varargsFlag = isVarargs), ApiArrayType {
    override val componentType: ApiType by lazy(LazyThreadSafetyMode.NONE, componentTypeFactory)

    override val annotations: List<ApiAnnotation> by
        lazy(LazyThreadSafetyMode.NONE) {
            if (annotationsSource == null || annotationsOffset < 0) {
                emptyList()
            } else {
                parseLeadingAnnotations(annotationsSource, annotationsOffset)
            }
        }

    override val nullability: ApiNullability
        get() = if (isSyntheticVarargs) ApiNullability.UNDEFINED else super.nullability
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
