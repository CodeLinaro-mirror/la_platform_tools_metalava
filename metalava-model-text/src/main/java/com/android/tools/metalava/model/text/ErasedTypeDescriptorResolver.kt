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

/**
 * Resolves raw signature file type strings into erased JVM internal names (`pkg/Outer$Inner`), JVM
 * type descriptors (`I`, `[Ljava/lang/String;`, etc.), and source/erased/simple type strings
 * without constructing [com.android.tools.metalava.model.TypeItem] instances.
 */
class ErasedTypeDescriptorResolver {

    /**
     * Resolves a class or interface [type] string (such as from an `extends` or `implements`
     * clause) to its erased JVM internal name (e.g. `java/lang/Object` or `test/pkg/Outer$Inner`).
     *
     * @param type the raw type string from the signature file.
     * @param scope the [ErasedTypeScope] of in-scope type parameters.
     * @return the erased JVM internal name without `L` or `;` delimiters.
     * @throws IllegalStateException if [type] is a wildcard type.
     */
    fun resolveInternalName(
        type: String,
        scope: ErasedTypeScope = ErasedTypeScope.Empty,
    ): String {
        val sb = StringBuilder(type.length)
        val scanner = TypeScanner(type)
        scanner.appendClassInternalName(sb, scope)
        return sb.toString()
    }

    /**
     * Resolves a class or interface [type] string (such as from an `extends` or `implements`
     * clause) to its erased dot-separated qualified name (e.g. `java.lang.Object` or
     * `test.pkg.Outer.Inner`).
     *
     * @param type the raw type string from the signature file.
     * @param scope the [ErasedTypeScope] of in-scope type parameters.
     * @return the erased dot-separated qualified class name.
     * @throws IllegalStateException if [type] is a wildcard type.
     */
    fun resolveQualifiedName(
        type: String,
        scope: ErasedTypeScope = ErasedTypeScope.Empty,
    ): String {
        val sb = StringBuilder(type.length + 10)
        val scanner = TypeScanner(type)
        scanner.appendClassQualifiedName(sb, scope)
        return sb.toString()
    }

    /**
     * Resolves a parameter, return, or bound [type] string to its erased JVM descriptor (e.g. `I`,
     * `Ljava/lang/String;`, `[[Ltest/pkg/Outer$Inner;`).
     *
     * @param type the raw type string from the signature file.
     * @param scope the [ErasedTypeScope] of in-scope type parameters.
     * @param isVarargs whether the parameter is a varargs parameter (or has a `...` suffix in its
     *   [type] string). If `true` and [type] does not already end with `...`, an extra `[` array
     *   dimension is prepended.
     * @return the erased JVM type descriptor.
     * @throws IllegalStateException if [type] is a wildcard type.
     */
    fun resolveDescriptor(
        type: String,
        scope: ErasedTypeScope = ErasedTypeScope.Empty,
        isVarargs: Boolean = false,
    ): String {
        val sb = StringBuilder(type.length + 16)
        appendDescriptor(sb, type, scope, isVarargs)
        return sb.toString()
    }

    /**
     * Internal overload used by [ErasedTypeScope] while resolving a type parameter bound so
     * recursive lookups carry the call-stack [resolving] cycle-detection chain without allocating a
     * wrapper scope.
     */
    internal fun resolveDescriptor(
        type: String,
        scope: ErasedTypeScope,
        resolving: ErasedTypeScope.ResolvingEntry,
    ): String {
        val sb = StringBuilder(type.length + 16)
        TypeScanner(type).appendDescriptor(sb, scope, isVarargs = false, resolving = resolving)
        return sb.toString()
    }

    /**
     * Appends the erased JVM descriptor for [type] directly to [out].
     *
     * @param out the [StringBuilder] to append the descriptor to.
     * @param type the raw type string from the signature file.
     * @param scope the [ErasedTypeScope] of in-scope type parameters.
     * @param isVarargs whether an extra array dimension should be added if [type] does not already
     *   include a trailing `...` varargs suffix.
     * @throws IllegalStateException if [type] is a wildcard type.
     */
    fun appendDescriptor(
        out: StringBuilder,
        type: String,
        scope: ErasedTypeScope = ErasedTypeScope.Empty,
        isVarargs: Boolean = false,
    ) {
        val scanner = TypeScanner(type)
        scanner.appendDescriptor(out, scope, isVarargs)
    }

    /**
     * Appends the source-style representation of [type] (matching
     * [com.android.tools.metalava.model.TypeItem.toTypeString] with qualified `java.lang.` names,
     * preserved generic type arguments, and stripped annotations, optionally preserving `?`/`!`
     * nullability suffixes) directly to [out].
     *
     * @param out the [StringBuilder] to append the formatted type string to.
     * @param type the raw type string from the signature file.
     * @param scope the [ErasedTypeScope] of in-scope type parameters.
     * @param isVarargs whether the outermost array dimension should be formatted as `...`.
     * @param spaceBetweenTypeArguments whether `, ` (with a space) should be used between generic
     *   type arguments instead of `,`.
     * @param includeNullability whether trailing `?` and `!` nullability suffixes should be
     *   preserved on types, type arguments, and array dimensions.
     */
    fun appendSourceType(
        out: StringBuilder,
        type: String,
        scope: ErasedTypeScope = ErasedTypeScope.Empty,
        isVarargs: Boolean = false,
        spaceBetweenTypeArguments: Boolean = false,
        includeNullability: Boolean = false,
    ) {
        val scanner = TypeScanner(type)
        scanner.appendSourceType(
            out,
            scope,
            isVarargs,
            spaceBetweenTypeArguments,
            includeNullability,
        )
    }

    /** Resolves the source-style representation of [type], matching [appendSourceType]. */
    fun resolveSourceType(
        type: String,
        scope: ErasedTypeScope = ErasedTypeScope.Empty,
        isVarargs: Boolean = false,
        spaceBetweenTypeArguments: Boolean = false,
        includeNullability: Boolean = false,
    ): String {
        val sb = StringBuilder(type.length + 16)
        appendSourceType(
            sb,
            type,
            scope,
            isVarargs,
            spaceBetweenTypeArguments,
            includeNullability,
        )
        return sb.toString()
    }

    /**
     * Resolves the erased source-style representation of [type], matching
     * [com.android.tools.metalava.model.TypeItem.toErasedTypeString] across primitives, classes,
     * type variables, arrays, varargs (rendered as `[]`), and wildcards.
     */
    fun resolveErasedTypeString(
        type: String,
        scope: ErasedTypeScope = ErasedTypeScope.Empty,
        isVarargs: Boolean = false,
    ): String {
        val sb = StringBuilder(type.length + 16)
        val scanner = TypeScanner(type)
        scanner.appendErasedTypeString(sb, scope, isVarargs)
        return sb.toString()
    }

    /**
     * Resolves the simplified source-style representation of [type], matching
     * [com.android.tools.metalava.model.TypeItem.toSimpleTypeString] (legacy `java.lang.` prefix
     * stripping for top-level, non-nested types at the start of the string, and only generic
     * component types for varargs).
     */
    fun resolveSimpleTypeString(
        type: String,
        scope: ErasedTypeScope = ErasedTypeScope.Empty,
        isVarargs: Boolean = false,
    ): String {
        val formatted =
            resolveSourceType(
                type,
                scope = scope,
                isVarargs = isVarargs,
                spaceBetweenTypeArguments = false,
            )
        if (!formatted.startsWith(JAVA_LANG_PREFIX)) {
            return formatted
        }
        val rest = formatted.substring(JAVA_LANG_PREFIX.length)
        var headEnd = rest.length
        var hasTypeArgs = false
        for (i in rest.indices) {
            when (rest[i]) {
                '<' -> {
                    headEnd = i
                    hasTypeArgs = true

                    // Skip matching `<...>` so a nested class of a generic `java.lang.*` outer
                    // class (e.g. `java.lang.Outer<String>.Inner`) keeps `java.lang.` for
                    // non-varargs types, matching `StripJavaLangPrefix.LEGACY` (varargs uses
                    // `VARARGS`, which still strips).
                    val afterAngles = skipBalanced(rest, i, '<', '>')
                    if (isNonEllipsisDot(rest, afterAngles) && !formatted.endsWith("...")) {
                        return formatted
                    }
                    break
                }
                '[' -> {
                    headEnd = i
                    break
                }
                '.' -> {
                    if (!isNonEllipsisDot(rest, i)) {
                        headEnd = i
                        break
                    }

                    // Either a subpackage (java.lang.reflect.Method) or a nested class
                    // (java.lang.Thread.State); legacy stripping keeps `java.lang.`.
                    return formatted
                }
            }
        }
        if (headEnd == 0 || (formatted.endsWith("...") && !hasTypeArgs)) {
            return formatted
        }
        return rest
    }

    /**
     * Lightweight character scanner over a single [type] string that skips annotations, generic
     * type arguments, and nullability markers while extracting the erased base type and array
     * dimensions.
     */
    private class TypeScanner(private val type: String) {
        private val length = type.length
        private var pos = 0

        /**
         * Parses a class or interface type and appends its JVM internal name (`pkg/Outer$Inner`) to
         * [out].
         */
        fun appendClassInternalName(out: StringBuilder, scope: ErasedTypeScope) {
            skipWhitespaceAndAnnotations()
            if (pos < length && type[pos] == '?') {
                error("Cannot get internal name of wildcard type $type")
            }
            val firstStart = pos
            val firstEnd = scanIdentifier()
            skipPostSegmentTokens()

            // Single-identifier class name (e.g. `Object`, `String`, `Comparable<T>`) or type
            // parameter.
            if (!isPackageOrNestedClassDot()) {
                val simpleName = type.substring(firstStart, firstEnd)
                val typeParamDesc = scope.findDescriptor(simpleName)
                if (typeParamDesc != null) {
                    if (typeParamDesc.startsWith('L') && typeParamDesc.endsWith(';')) {
                        out.append(typeParamDesc, 1, typeParamDesc.length - 1)
                    } else {
                        out.append(typeParamDesc)
                    }
                } else if (simpleName == "dynamic") {
                    out.append("dynamic")
                } else {
                    out.append("java/lang/").append(simpleName)
                }
                return
            }

            appendMultiSegmentInternalName(out, firstStart, firstEnd)
        }

        /**
         * Parses a class or interface type and appends its dot-separated qualified name
         * (`pkg.Outer.Inner`) to [out].
         */
        fun appendClassQualifiedName(out: StringBuilder, scope: ErasedTypeScope) {
            skipWhitespaceAndAnnotations()
            if (pos < length && type[pos] == '?') {
                error("Cannot get qualified name of wildcard type $type")
            }
            val firstStart = pos
            val firstEnd = scanIdentifier()
            skipPostSegmentTokens()

            if (!isPackageOrNestedClassDot()) {
                val simpleName = type.substring(firstStart, firstEnd)
                val typeParamDesc = scope.findDescriptor(simpleName)
                if (typeParamDesc != null) {
                    val start = if (typeParamDesc.startsWith('L')) 1 else 0
                    val end =
                        if (typeParamDesc.endsWith(';')) typeParamDesc.length - 1
                        else typeParamDesc.length
                    for (i in start until end) {
                        val c = typeParamDesc[i]
                        out.append(if (c == '/' || c == '$') '.' else c)
                    }
                } else if (simpleName == "dynamic") {
                    out.append("dynamic")
                } else {
                    out.append("java.lang.").append(simpleName)
                }
                return
            }

            if (containsUpperCase(firstStart, firstEnd)) {
                out.append("java.lang.")
            }
            out.append(type, firstStart, firstEnd)

            while (isPackageOrNestedClassDot()) {
                pos++ // consume '.'
                skipWhitespaceAndAnnotations()
                val nextStart = pos
                val nextEnd = scanIdentifier()
                skipPostSegmentTokens()
                out.append('.').append(type, nextStart, nextEnd)
            }
        }

        /**
         * Parses any type (type parameter, primitive, class, or array/varargs) and appends its JVM
         * type descriptor to [out].
         */
        fun appendDescriptor(
            out: StringBuilder,
            scope: ErasedTypeScope,
            isVarargs: Boolean,
            resolving: ErasedTypeScope.ResolvingEntry? = null,
        ) {
            // Remember the insertion point in `out` so array `[` prefixes can be inserted once all
            // trailing `[]` and `...` dimensions have been counted.
            val descriptorStart = out.length

            skipWhitespaceAndAnnotations()
            if (pos < length && type[pos] == '?') {
                error("Cannot get internal name of wildcard type $type")
            }
            val firstStart = pos
            val firstEnd = scanIdentifier()
            skipPostSegmentTokens()

            if (!isPackageOrNestedClassDot()) {
                // Single-identifier base type: check in-scope type parameters first (in case a
                // Kotlin type parameter shadows a class or primitive name), then primitives, then
                // unqualified `java.lang.*` classes.
                val simpleName = type.substring(firstStart, firstEnd)
                val typeParamDesc = scope.findDescriptor(simpleName, resolving)
                if (typeParamDesc != null) {
                    out.append(typeParamDesc)
                } else {
                    val primitiveDescriptor = primitiveDescriptor(simpleName)
                    if (primitiveDescriptor != null) {
                        out.append(primitiveDescriptor)
                    } else if (simpleName == "dynamic") {
                        out.append("Ldynamic;")
                    } else {
                        out.append("Ljava/lang/").append(simpleName).append(';')
                    }
                }
            } else {
                // Multi-segment qualified class or nested class (`java.lang.String`,
                // `Thread.State`, `android.Manifest.permission`, etc.).
                out.append('L')
                appendMultiSegmentInternalName(out, firstStart, firstEnd)
                out.append(';')
            }

            // Count any trailing `[]` and `...` dimensions after the base type.
            val dimensions = countArrayDimensions(isVarargs)
            for (i in 0 until dimensions) {
                out.insert(descriptorStart, '[')
            }
        }

        /**
         * Parses any type (wildcard, type parameter, primitive, class, or array/varargs) and
         * appends its erased source-style string to [out] (with varargs rendered as `[]`).
         *
         * @return `true` if the parsed type was a bare (non-array) type variable.
         */
        fun appendErasedTypeString(
            out: StringBuilder,
            scope: ErasedTypeScope,
            isVarargs: Boolean,
        ): Boolean {
            skipWhitespaceAndAnnotations()
            if (pos < length && type[pos] == '?') {
                pos++ // consume '?'
                skipWhitespace()
                if (pos < length && isIdentifierChar(type[pos])) {
                    val kwStart = pos
                    val kwEnd = scanIdentifier()
                    val kwLength = kwEnd - kwStart
                    if (kwLength == 5 && type.regionMatches(kwStart, "super", 0, 5)) {
                        out.append("? super ")
                        appendErasedTypeString(out, scope, isVarargs = false)
                        return false
                    }
                    if (kwLength == 7 && type.regionMatches(kwStart, "extends", 0, 7)) {
                        val wildcardStart = out.length
                        out.append("? extends ")
                        val boundStart = out.length
                        val boundWasTypeVar = appendErasedTypeString(out, scope, isVarargs = false)
                        if (
                            !boundWasTypeVar &&
                                out.length - boundStart == JAVA_LANG_OBJECT_QUALIFIED_NAME.length &&
                                out.regionMatches(
                                    boundStart,
                                    JAVA_LANG_OBJECT_QUALIFIED_NAME,
                                    0,
                                    JAVA_LANG_OBJECT_QUALIFIED_NAME.length,
                                )
                        ) {
                            out.setLength(wildcardStart)
                            out.append('?')
                        }
                        return false
                    }
                }
                out.append('?')
                return false
            }

            val firstStart = pos
            val firstEnd = scanIdentifier()
            skipPostSegmentTokens()

            var isTypeVar = false
            if (!isPackageOrNestedClassDot()) {
                val simpleName = type.substring(firstStart, firstEnd)
                val typeParamDesc = scope.findDescriptor(simpleName)
                if (typeParamDesc != null) {
                    isTypeVar = true
                    appendDescriptorAsErasedSourceType(out, typeParamDesc)
                } else if (primitiveDescriptor(simpleName) != null || simpleName == "dynamic") {
                    out.append(simpleName)
                } else {
                    out.append(JAVA_LANG_PREFIX).append(simpleName)
                }
            } else {
                if (containsUpperCase(firstStart, firstEnd)) {
                    out.append(JAVA_LANG_PREFIX)
                }
                out.append(type, firstStart, firstEnd)
                while (isPackageOrNestedClassDot()) {
                    pos++ // consume '.'
                    skipWhitespaceAndAnnotations()
                    val nextStart = pos
                    val nextEnd = scanIdentifier()
                    skipPostSegmentTokens()
                    out.append('.').append(type, nextStart, nextEnd)
                }
            }

            val dimensions = countArrayDimensions(isVarargs)
            for (i in 0 until dimensions) {
                out.append("[]")
            }
            return isTypeVar && dimensions == 0
        }

        /** Converts a JVM descriptor (from [ErasedTypeScope]) into an erased dot-separated type. */
        private fun appendDescriptorAsErasedSourceType(out: StringBuilder, descriptor: String) {
            var dims = 0
            while (dims < descriptor.length && descriptor[dims] == '[') {
                dims++
            }
            if (dims < descriptor.length && descriptor[dims] == 'L' && descriptor.endsWith(';')) {
                for (i in (dims + 1) until descriptor.length - 1) {
                    val c = descriptor[i]
                    out.append(if (c == '/' || c == '$') '.' else c)
                }
            } else if (dims == descriptor.length - 1) {
                out.append(
                    when (descriptor[dims]) {
                        'Z' -> "boolean"
                        'B' -> "byte"
                        'C' -> "char"
                        'D' -> "double"
                        'F' -> "float"
                        'I' -> "int"
                        'J' -> "long"
                        'S' -> "short"
                        'V' -> "void"
                        else -> descriptor.substring(dims)
                    }
                )
            } else {
                out.append(descriptor, dims, descriptor.length)
            }
            for (i in 0 until dims) {
                out.append("[]")
            }
        }

        /**
         * Parses any type (wildcard, type parameter, primitive, class, or array/varargs) and
         * appends its source-style representation to [out].
         */
        fun appendSourceType(
            out: StringBuilder,
            scope: ErasedTypeScope,
            isVarargs: Boolean,
            spaceBetweenTypeArguments: Boolean,
            includeNullability: Boolean,
        ) {
            skipWhitespaceAndAnnotations()
            if (pos < length && type[pos] == '?') {
                appendWildcardSourceType(
                    out,
                    scope,
                    spaceBetweenTypeArguments,
                    includeNullability,
                )
                return
            }

            val firstStart = pos
            val firstEnd = scanIdentifier()
            skipWhitespace()

            val hasTypeArgs = pos < length && type[pos] == '<'
            val nullStart = pos
            if (!hasTypeArgs) {
                skipNullabilitySuffixes()
            }
            val nullEnd = pos
            val hasDot = !hasTypeArgs && isPackageOrNestedClassDot()

            if (!hasTypeArgs && !hasDot) {
                val simpleName = type.substring(firstStart, firstEnd)
                if (
                    scope.contains(simpleName) ||
                        primitiveDescriptor(simpleName) != null ||
                        simpleName == "dynamic"
                ) {
                    out.append(simpleName)
                } else {
                    out.append(JAVA_LANG_PREFIX).append(simpleName)
                }
                if (includeNullability) {
                    appendNullabilityRange(out, nullStart, nullEnd)
                }
            } else {
                if (hasTypeArgs || containsUpperCase(firstStart, firstEnd)) {
                    out.append(JAVA_LANG_PREFIX)
                }
                out.append(type, firstStart, firstEnd)
                if (hasTypeArgs) {
                    appendSourceTypeArguments(
                        out,
                        scope,
                        spaceBetweenTypeArguments,
                        includeNullability,
                    )
                    consumeNullabilitySuffixes(out, includeNullability)
                } else if (includeNullability) {
                    appendNullabilityRange(out, nullStart, nullEnd)
                }
                while (isPackageOrNestedClassDot()) {
                    pos++ // consume '.'
                    skipWhitespaceAndAnnotations()
                    val nextStart = pos
                    val nextEnd = scanIdentifier()
                    out.append('.').append(type, nextStart, nextEnd)
                    skipWhitespace()
                    if (pos < length && type[pos] == '<') {
                        appendSourceTypeArguments(
                            out,
                            scope,
                            spaceBetweenTypeArguments,
                            includeNullability,
                        )
                    }
                    consumeNullabilitySuffixes(out, includeNullability)
                }
            }

            appendSourceArrayDimensions(out, isVarargs, includeNullability)
        }

        /**
         * Appends a wildcard type (`?`, `? extends Bound`, or `? super Bound`) to [out], omitting `
         * extends java.lang.Object` to match
         * [com.android.tools.metalava.model.TypeItem.toTypeString].
         */
        private fun appendWildcardSourceType(
            out: StringBuilder,
            scope: ErasedTypeScope,
            spaceBetweenTypeArguments: Boolean,
            includeNullability: Boolean,
        ) {
            pos++ // consume '?'
            skipWhitespace()
            if (pos < length && isIdentifierChar(type[pos])) {
                val kwStart = pos
                val kwEnd = scanIdentifier()
                val kwLength = kwEnd - kwStart
                if (kwLength == 5 && type.regionMatches(kwStart, "super", 0, 5)) {
                    out.append("? super ")
                    appendSourceType(
                        out,
                        scope,
                        isVarargs = false,
                        spaceBetweenTypeArguments = spaceBetweenTypeArguments,
                        includeNullability = includeNullability,
                    )
                    return
                }
                if (kwLength == 7 && type.regionMatches(kwStart, "extends", 0, 7)) {
                    val wildcardStart = out.length
                    out.append("? extends ")
                    val boundStart = out.length
                    appendSourceType(
                        out,
                        scope,
                        isVarargs = false,
                        spaceBetweenTypeArguments = spaceBetweenTypeArguments,
                        includeNullability = includeNullability,
                    )
                    if (
                        out.length - boundStart == JAVA_LANG_OBJECT_QUALIFIED_NAME.length &&
                            out.regionMatches(
                                boundStart,
                                JAVA_LANG_OBJECT_QUALIFIED_NAME,
                                0,
                                JAVA_LANG_OBJECT_QUALIFIED_NAME.length,
                            )
                    ) {
                        out.setLength(wildcardStart)
                        out.append('?')
                    }
                    return
                }
            }
            out.append('?')
        }

        /**
         * Appends a `<...>` generic type argument list to [out], formatting each type argument with
         * [appendSourceType].
         */
        private fun appendSourceTypeArguments(
            out: StringBuilder,
            scope: ErasedTypeScope,
            spaceBetweenTypeArguments: Boolean,
            includeNullability: Boolean,
        ) {
            pos++ // consume '<'
            out.append('<')
            var first = true
            while (pos < length) {
                skipWhitespace()
                if (pos < length && type[pos] == '>') {
                    pos++
                    break
                }
                if (!first) {
                    out.append(',')
                    if (spaceBetweenTypeArguments) {
                        out.append(' ')
                    }
                }
                first = false
                appendSourceType(
                    out,
                    scope,
                    isVarargs = false,
                    spaceBetweenTypeArguments = spaceBetweenTypeArguments,
                    includeNullability = includeNullability,
                )
                skipWhitespace()
                if (pos < length && type[pos] == ',') {
                    pos++
                }
            }
            out.append('>')
        }

        /**
         * Appends trailing `[]` array brackets and `...` varargs suffixes to [out], stripping any
         * interspersed annotations and optionally preserving `?`/`!` nullability suffixes.
         */
        private fun appendSourceArrayDimensions(
            out: StringBuilder,
            isVarargs: Boolean,
            includeNullability: Boolean,
        ) {
            var sawEllipsis = false
            while (pos < length) {
                skipWhitespaceAndAnnotations()
                if (pos >= length) break
                val c = type[pos]
                when {
                    c == '[' -> {
                        pos++
                        skipWhitespace()
                        if (pos < length && type[pos] == ']') {
                            pos++
                        }
                        out.append("[]")
                    }
                    c == '.' && !isNonEllipsisDot(type, pos) -> {
                        pos += 3
                        sawEllipsis = true
                        out.append("...")
                    }
                    c == '?' || c == '!' -> {
                        if (includeNullability) {
                            out.append(c)
                        }
                        pos++
                    }
                    else -> break
                }
            }
            if (isVarargs && !sawEllipsis) {
                out.append("...")
            }
        }

        /**
         * Consumes whitespace and any `?` or `!` nullability suffixes at [pos], appending the
         * suffix characters to [out] when [includeNullability] is `true`.
         */
        private fun consumeNullabilitySuffixes(out: StringBuilder, includeNullability: Boolean) {
            val start = pos
            skipNullabilitySuffixes()
            if (includeNullability) {
                appendNullabilityRange(out, start, pos)
            }
        }

        /** Appends any `?` or `!` nullability characters in `[start, end)` to [out]. */
        private fun appendNullabilityRange(out: StringBuilder, start: Int, end: Int) {
            for (i in start until end) {
                val c = type[i]
                if (c == '?' || c == '!') {
                    out.append(c)
                }
            }
        }

        /** Skips whitespace and any `?` or `!` nullability suffixes at [pos]. */
        private fun skipNullabilitySuffixes() {
            while (pos < length) {
                skipWhitespace()
                if (pos < length && (type[pos] == '?' || type[pos] == '!')) {
                    pos++
                } else {
                    break
                }
            }
        }

        /**
         * Appends a multi-segment qualified class name starting from the already-scanned first
         * identifier `[firstStart, firstEnd)`, converting package `.` separators to `/` and nested
         * class `.` separators (after the first class segment) to `$`.
         */
        private fun appendMultiSegmentInternalName(
            out: StringBuilder,
            firstStart: Int,
            firstEnd: Int,
        ) {
            var seenClassSegment = containsUpperCase(firstStart, firstEnd)
            if (seenClassSegment) {
                // If the first segment starts with an uppercase letter (e.g. `Thread.State`), it
                // is an unqualified `java.lang` outer class followed by nested class segments.
                out.append("java/lang/")
            }
            out.append(type, firstStart, firstEnd)

            while (isPackageOrNestedClassDot()) {
                pos++ // consume '.'
                val hadAnnotation = skipWhitespaceAndAnnotations()
                val nextStart = pos
                val nextEnd = scanIdentifier()
                skipPostSegmentTokens()

                if (seenClassSegment) {
                    // Every segment after the outer class segment is a nested class.
                    out.append('$')
                } else {
                    // Still in package segments; the separator before this segment is `/`.
                    out.append('/')
                    // A segment is the outer class segment if it contains an uppercase character or
                    // was preceded by a type-use annotation (e.g. `pkg.@Anno lowerCaseClass`).
                    if (hadAnnotation || containsUpperCase(nextStart, nextEnd)) {
                        seenClassSegment = true
                    }
                }
                out.append(type, nextStart, nextEnd)
            }
        }

        /**
         * Counts trailing `[]` array brackets and `...` varargs ellipses, skipping any interspersed
         * whitespace, type-use annotations, and `?`/`!` nullability suffixes.
         */
        private fun countArrayDimensions(isVarargs: Boolean): Int {
            var dimensions = 0
            var sawEllipsis = false
            while (pos < length) {
                skipWhitespaceAndAnnotations()
                if (pos >= length) break
                val c = type[pos]
                when {
                    c == '[' -> {
                        pos++
                        skipWhitespace()
                        if (pos < length && type[pos] == ']') {
                            pos++
                        }
                        dimensions++
                    }
                    c == '.' && !isNonEllipsisDot(type, pos) -> {
                        pos += 3
                        dimensions++
                        sawEllipsis = true
                    }
                    c == '?' || c == '!' -> {
                        pos++
                    }
                    else -> break
                }
            }
            if (isVarargs && !sawEllipsis) {
                dimensions++
            }
            return dimensions
        }

        /**
         * Returns `true` if [pos] is at a `.` separator between package or class segments (and not
         * a `...` varargs ellipsis).
         */
        private fun isPackageOrNestedClassDot(): Boolean = isNonEllipsisDot(type, pos)

        /**
         * Skips whitespace, generic `<...>` type argument lists, and `?`/`!` nullability suffixes
         * immediately following an identifier segment.
         */
        private fun skipPostSegmentTokens() {
            pos = skipPostSegment(type, pos)
        }

        /**
         * Skips whitespace and any `@...` type-use annotations at [pos].
         *
         * @return `true` if at least one annotation was skipped.
         */
        private fun skipWhitespaceAndAnnotations(): Boolean {
            val afterWhitespace = skipWhitespace(type, pos)
            pos = skipWhitespaceAndAnnotations(type, afterWhitespace)
            return pos > afterWhitespace
        }

        /** Advances [pos] past any whitespace characters. */
        private fun skipWhitespace() {
            pos = skipWhitespace(type, pos)
        }

        /**
         * Scans a Java/Kotlin identifier starting at [pos] and returns the exclusive end offset.
         */
        private fun scanIdentifier(): Int {
            pos = scanIdentifierEnd(type, pos)
            return pos
        }

        /** Returns `true` if any character in `[start, end)` is an uppercase character. */
        private fun containsUpperCase(start: Int, end: Int): Boolean {
            for (i in start until end) {
                if (type[i].isUpperCase()) return true
            }
            return false
        }
    }

    companion object {
        /** Package prefix prepended to unqualified `java.lang` types in source representations. */
        private const val JAVA_LANG_PREFIX = "java.lang."

        /** Fully qualified name of `java.lang.Object`. */
        private const val JAVA_LANG_OBJECT_QUALIFIED_NAME = "java.lang.Object"

        /**
         * Skips whitespace and any `@...` type-use annotations starting at [start], returning the
         * index of the first character after them.
         */
        internal fun skipWhitespaceAndAnnotations(type: String, start: Int): Int {
            var pos = start
            while (pos < type.length) {
                pos = skipWhitespace(type, pos)
                if (pos < type.length && type[pos] == '@') {
                    pos = skipAnnotation(type, pos)
                } else {
                    break
                }
            }
            return pos
        }

        /** Skips a single `@QualifiedName(...)` annotation starting at `@` at [start]. */
        private fun skipAnnotation(type: String, start: Int): Int {
            var pos = skipWhitespace(type, start + 1)
            pos = scanIdentifierEnd(type, pos)
            pos = skipWhitespace(type, pos)
            while (isNonEllipsisDot(type, pos)) {
                pos = skipWhitespace(type, pos + 1)
                pos = scanIdentifierEnd(type, pos)
                pos = skipWhitespace(type, pos)
            }
            if (pos < type.length && type[pos] == '(') {
                pos = skipBalanced(type, pos, '(', ')')
            }
            return pos
        }

        /**
         * Skips whitespace, generic `<...>` type argument lists, and `?`/`!` nullability suffixes
         * immediately following an identifier segment starting at [start].
         */
        internal fun skipPostSegment(type: String, start: Int): Int {
            var pos = start
            while (pos < type.length) {
                pos = skipWhitespace(type, pos)
                if (pos >= type.length) break
                when (type[pos]) {
                    '<' -> pos = skipBalanced(type, pos, '<', '>')
                    '?',
                    '!' -> pos++
                    else -> break
                }
            }
            return pos
        }

        /**
         * Skips balanced delimiters from [open] at [start] to the matching [close], respecting
         * string and character literals.
         */
        internal fun skipBalanced(type: String, start: Int, open: Char, close: Char): Int {
            var pos = start + 1
            var depth = 1
            while (pos < type.length && depth > 0) {
                when (val c = type[pos++]) {
                    open -> depth++
                    close -> depth--
                    '"',
                    '\'' -> pos = skipQuoted(type, pos, c)
                }
            }
            return pos
        }

        /** Skips a string or character literal starting immediately after its opening [quote]. */
        internal fun skipQuoted(type: String, start: Int, quote: Char): Int {
            var pos = start
            while (pos < type.length) {
                val c = type[pos++]
                if (c == '\\' && pos < type.length) {
                    pos++
                } else if (c == quote) {
                    break
                }
            }
            return pos
        }

        /** Advances [start] past any whitespace characters and returns the resulting index. */
        internal fun skipWhitespace(type: String, start: Int): Int {
            var pos = start
            while (pos < type.length && type[pos].isWhitespace()) {
                pos++
            }
            return pos
        }

        /**
         * Scans a Java/Kotlin signature identifier starting at [start] and returns the exclusive
         * end offset.
         */
        internal fun scanIdentifierEnd(type: String, start: Int): Int {
            var pos = start
            while (pos < type.length && isIdentifierChar(type[pos])) {
                pos++
            }
            return pos
        }

        /**
         * Returns `true` if [pos] is at a `.` separator between package or class segments (and not
         * a `...` varargs ellipsis).
         */
        internal fun isNonEllipsisDot(type: String, pos: Int): Boolean {
            if (pos >= type.length || type[pos] != '.') return false
            return !(pos + 2 < type.length && type[pos + 1] == '.' && type[pos + 2] == '.')
        }

        /**
         * Returns `true` if [c] can appear in an identifier inside a signature file (including `-`
         * for hyphenated/mangled Kotlin names accepted by `SignatureFileLexer`).
         */
        private fun isIdentifierChar(c: Char): Boolean =
            c.isLetterOrDigit() || c == '_' || c == '$' || c == '-'

        /**
         * Returns the single-character JVM descriptor for a primitive type name, or `null` if
         * [name] is not a primitive keyword.
         */
        private fun primitiveDescriptor(name: String): String? =
            when (name) {
                "boolean" -> "Z"
                "byte" -> "B"
                "char" -> "C"
                "double" -> "D"
                "float" -> "F"
                "int" -> "I"
                "long" -> "J"
                "short" -> "S"
                "void" -> "V"
                else -> null
            }
    }
}
