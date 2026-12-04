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

import com.android.tools.metalava.model.JAVA_LANG_OBJECT
import com.android.tools.metalava.model.MutableModifierList
import com.android.tools.metalava.model.TargetLanguage
import com.android.tools.metalava.model.TargetLanguageSet
import com.android.tools.metalava.reporter.FileLocation

/**
 * Merges overlapping [ParsedClass] definitions ordered from narrower to wider API surface (for
 * example, `current.txt` followed by `system-current.txt` and `system-removed.txt`) without
 * constructing a [com.android.tools.metalava.model.Codebase].
 *
 * Neither input [ParsedClass] nor its modifier lists or member bindings are mutated.
 */
internal class ParsedClassMerger(
    /**
     * Whether class modifiers and annotations are allowed to change (and be replaced rather than
     * combined) when merging a wider surface definition into a narrower one.
     */
    private val allowClassModifierChanges: Boolean,
) {
    /**
     * Validates compatibility between [narrower] and [wider] headers and returns a merged
     * [ParsedClassHeader], using [narrowerScope] and [widerScope] to canonicalize type parameter
     * bounds.
     *
     * @throws ApiParseException if class kinds, type parameter lists, or (when
     *   [allowClassModifierChanges] is `false`) modifiers are incompatible.
     */
    fun mergeHeaders(
        narrower: ParsedClassHeader,
        narrowerScope: ErasedTypeScope,
        wider: ParsedClassHeader,
        widerScope: ErasedTypeScope,
    ): ParsedClassHeader {
        if (narrower.classKind != wider.classKind) {
            throw ApiParseException(
                "Incompatible ${narrower.classKind.signatureKeyword} ${narrower.qualifiedName} definitions",
                wider.fileLocation,
            )
        }

        validateTypeParameters(narrower, narrowerScope, wider, widerScope)

        val mergedModifiers =
            mergeModifiers(
                itemDescription =
                    "${narrower.classKind.signatureKeyword} ${narrower.qualifiedName}",
                narrowerModifiers = narrower.modifiers,
                widerModifiers = wider.modifiers,
                widerLocation = wider.fileLocation,
            )

        val mergedSuperClass =
            wider.explicitSuperClassTypeString ?: narrower.explicitSuperClassTypeString
        val mergedInterfaces =
            if (wider.explicitInterfaceTypeStrings.isNotEmpty()) {
                wider.explicitInterfaceTypeStrings
            } else {
                narrower.explicitInterfaceTypeStrings
            }

        val mergedSelfTypeString =
            if (allowClassModifierChanges) {
                wider.selfTypeString
                    ?: if (mergedModifiers.isStatic) null else narrower.selfTypeString
            } else {
                narrower.selfTypeString
            }

        return narrower.copy(
            modifiers = mergedModifiers,
            explicitSuperClassTypeString = mergedSuperClass,
            explicitInterfaceTypeStrings = mergedInterfaces,
            isForRemoval = narrower.isForRemoval || wider.isForRemoval,
            selfTypeString = mergedSelfTypeString,
        )
    }

    /**
     * Merges [wider] on top of [narrower], returning a newly bound [ParsedClass] whose members
     * preserve insertion order with colliding wider declarations replacing narrower ones.
     *
     * @throws ApiParseException if the class headers are incompatible.
     */
    fun merge(narrower: ParsedClass, wider: ParsedClass): ParsedClass {
        val mergedHeader =
            mergeHeaders(
                narrower = narrower.header,
                narrowerScope = narrower.typeScope,
                wider = wider.header,
                widerScope = wider.typeScope,
            )

        val mergedTypeScope =
            if (mergedHeader.modifiers.isStatic != narrower.header.modifiers.isStatic) {
                wider.typeScope
            } else {
                narrower.typeScope
            }

        val mergedConstructors = mergeConstructors(narrower.constructors, wider.constructors)
        val mergedMethods = mergeMethods(narrower.methods, wider.methods)
        val mergedFields = mergeFields(narrower.fields, wider.fields)

        return ParsedClass(
            header = mergedHeader,
            typeScope = mergedTypeScope,
            constructors = mergedConstructors,
            methods = mergedMethods,
            fields = mergedFields,
        )
    }

    /**
     * Merges [narrowerModifiers] and [widerModifiers] without mutating either input, enforcing
     * modifier equivalence unless [allowClassModifierChanges] is `true`.
     */
    private fun mergeModifiers(
        itemDescription: String,
        narrowerModifiers: MutableModifierList,
        widerModifiers: MutableModifierList,
        widerLocation: FileLocation,
    ): MutableModifierList {
        if (!allowClassModifierChanges && !narrowerModifiers.equivalentTo(null, widerModifiers)) {
            throw ApiParseException(
                "Incompatible $itemDescription definitions",
                widerLocation,
            )
        }

        // Round-trip through toImmutable() so we always obtain a fresh mutable copy without
        // mutating narrowerModifiers in place.
        val merged = narrowerModifiers.toImmutable().toMutable()
        if (allowClassModifierChanges) {
            val widerAnnotations = LinkedHashSet(widerModifiers.annotations)
            if (merged.annotations.toSet() != widerAnnotations) {
                merged.mutateAnnotations {
                    clear()
                    addAll(widerAnnotations)
                }
            }
            if (!widerModifiers.equivalentTo(null, merged)) {
                merged.makeEquivalentTo(widerModifiers.toImmutable())
            }
        } else {
            val seen = HashSet(merged.annotations)
            val extraAnnotations = widerModifiers.annotations.filter { seen.add(it) }
            if (extraAnnotations.isNotEmpty()) {
                merged.mutateAnnotations { addAll(extraAnnotations) }
            }
        }
        return merged
    }

    /**
     * Verifies that [narrower] and [wider] declare equivalent canonicalized type parameter lists,
     * throwing [ApiParseException] on mismatch.
     */
    private fun validateTypeParameters(
        narrower: ParsedClassHeader,
        narrowerScope: ErasedTypeScope,
        wider: ParsedClassHeader,
        widerScope: ErasedTypeScope,
    ) {
        val narrowerParams = narrower.typeParameters
        val widerParams = wider.typeParameters
        if (narrowerParams.isEmpty() && widerParams.isEmpty()) {
            return
        }
        val normalizedNarrower = normalizeTypeParameters(narrowerParams, narrowerScope)
        val normalizedWider = normalizeTypeParameters(widerParams, widerScope)
        if (normalizedNarrower != normalizedWider) {
            throw ApiParseException(
                "Inconsistent type parameter list for ${narrower.qualifiedName}, " +
                    "this has ${formatTypeParameters(normalizedWider)} but it was previously " +
                    "defined as ${formatTypeParameters(normalizedNarrower)} at " +
                    "${narrower.fileLocation}",
                wider.fileLocation,
            )
        }
    }

    /** Merges constructors from [narrower] and [wider], replacing colliding signatures. */
    private fun mergeConstructors(
        narrower: List<ParsedConstructor>,
        wider: List<ParsedConstructor>,
    ): List<ParsedConstructor> {
        if (narrower.isEmpty()) return wider.map { it.copyUnbound() }
        if (wider.isEmpty()) return narrower.map { it.copyUnbound() }
        val byKey =
            LinkedHashMap<CallableSignatureKey, ParsedConstructor>(narrower.size + wider.size)
        for (ctor in narrower) {
            byKey[CallableSignatureKey.of(ctor)] = ctor.copyUnbound()
        }
        for (ctor in wider) {
            byKey[CallableSignatureKey.of(ctor)] = ctor.copyUnbound()
        }
        return ArrayList(byKey.values)
    }

    /** Merges methods from [narrower] and [wider], replacing colliding signatures. */
    private fun mergeMethods(
        narrower: List<ParsedMethod>,
        wider: List<ParsedMethod>,
    ): List<ParsedMethod> {
        if (narrower.isEmpty()) return wider.map { it.copyUnbound() }
        if (wider.isEmpty()) return narrower.map { it.copyUnbound() }
        val byKey = LinkedHashMap<CallableSignatureKey, ParsedMethod>(narrower.size + wider.size)
        for (method in narrower) {
            byKey[CallableSignatureKey.of(method)] = method.copyUnbound()
        }
        for (method in wider) {
            byKey[CallableSignatureKey.of(method)] = method.copyUnbound()
        }
        return ArrayList(byKey.values)
    }

    /** Merges fields and enum constants from [narrower] and [wider], replacing colliding names. */
    private fun mergeFields(
        narrower: List<ParsedField>,
        wider: List<ParsedField>,
    ): List<ParsedField> {
        if (narrower.isEmpty()) return wider.map { it.copyUnbound() }
        if (wider.isEmpty()) return narrower.map { it.copyUnbound() }
        val byName = LinkedHashMap<String, ParsedField>(narrower.size + wider.size)
        for (field in narrower) {
            byName[field.name] = field.copyUnbound()
        }
        for (field in wider) {
            byName[field.name] = field.copyUnbound()
        }
        return ArrayList(byName.values)
    }

    /** Normalized class type parameter metadata used for cross-file consistency validation. */
    private data class NormalizedTypeParameter(
        /** Simple name of the type parameter. */
        val name: String,

        /** Whether the type parameter was declared `reified`. */
        val isReified: Boolean,

        /** Canonicalized upper bound type strings (with implicit `java.lang.Object` omitted). */
        val bounds: List<String>,
    )

    /**
     * Canonical identity key for deduplicating and replacing constructors and methods across
     * signature files regardless of format-version differences (e.g. `java.lang.String` vs
     * `String?`, or `String...` vs `vararg String`), while preserving nullability for `@KotlinOnly`
     * callables to match `CallableItem.equalParameterTypes`.
     */
    private data class CallableSignatureKey(
        /** Simple callable name. */
        val name: String,

        /** Canonicalized parameter type strings. */
        val parameterTypes: List<String>,

        /** Number of declared type parameters. */
        val typeParameterCount: Int,

        /** Canonicalized upper bounds for each declared type parameter. */
        val typeParameterBounds: List<List<String>>,

        /** Target languages on which this callable is visible. */
        val targetLanguages: Set<TargetLanguage>,
    ) {
        companion object {
            /** Builds a canonical [CallableSignatureKey] for [ctor]. */
            fun of(ctor: ParsedConstructor): CallableSignatureKey =
                CallableSignatureKey(
                    name = ctor.name,
                    parameterTypes = formatParameterTypes(ctor.parameters, ctor.targetLanguages),
                    typeParameterCount = ctor.parsedTypeParameters.size,
                    typeParameterBounds =
                        ctor.parsedTypeParameters.map { normalizeBounds(it, ctor.typeScope) },
                    targetLanguages = ctor.targetLanguages,
                )

            /** Builds a canonical [CallableSignatureKey] for [method]. */
            fun of(method: ParsedMethod): CallableSignatureKey =
                CallableSignatureKey(
                    name = method.name,
                    parameterTypes =
                        formatParameterTypes(method.parameters, method.targetLanguages),
                    typeParameterCount = method.parsedTypeParameters.size,
                    typeParameterBounds =
                        method.parsedTypeParameters.map { normalizeBounds(it, method.typeScope) },
                    targetLanguages = method.targetLanguages,
                )

            /**
             * Formats parameter type strings for [parameters], retaining `?`/`!` nullability
             * suffixes when [targetLanguages] is [TargetLanguageSet.KOTLIN_ONLY].
             */
            private fun formatParameterTypes(
                parameters: List<ParsedStreamingParameter>,
                targetLanguages: Set<TargetLanguage>,
            ): List<String> {
                val includeNullability = targetLanguages == TargetLanguageSet.KOTLIN_ONLY
                return parameters.map { param ->
                    if (includeNullability) {
                        param.type.toNullabilityAwareTypeString()
                    } else {
                        param.type.toTypeString()
                    }
                }
            }
        }
    }

    companion object {
        /** Converts [typeParameters] to [NormalizedTypeParameter]s within [scope]. */
        private fun normalizeTypeParameters(
            typeParameters: List<ParsedTypeParameter>,
            scope: ErasedTypeScope,
        ): List<NormalizedTypeParameter> =
            typeParameters.map { param ->
                NormalizedTypeParameter(
                    name = param.name,
                    isReified = param.isReified,
                    bounds = normalizeBounds(param, scope),
                )
            }

        /**
         * Resolves upper bounds of [param] to canonical source type strings, dropping a sole
         * explicit `java.lang.Object` bound so it matches an unbounded declaration.
         */
        private fun normalizeBounds(
            param: ParsedTypeParameter,
            scope: ErasedTypeScope,
        ): List<String> {
            if (param.bounds.isEmpty()) {
                return emptyList()
            }
            val resolved =
                param.bounds.map { bound ->
                    STREAMING_TYPE_RESOLVER.resolveSourceType(
                        bound.type,
                        scope = scope,
                        spaceBetweenTypeArguments = false,
                    )
                }
            return if (resolved.size == 1 && resolved[0] == JAVA_LANG_OBJECT) {
                emptyList()
            } else {
                resolved
            }
        }

        /** Formats [params] in signature syntax (`<T extends Foo>`) for mismatch diagnostics. */
        private fun formatTypeParameters(params: List<NormalizedTypeParameter>): String {
            if (params.isEmpty()) {
                return ""
            }
            return params.joinToString(prefix = "<", postfix = ">") { param ->
                buildString {
                    if (param.isReified) {
                        append("reified ")
                    }
                    append(param.name)
                    if (param.bounds.isNotEmpty()) {
                        append(" extends ")
                        param.bounds.joinTo(this, separator = " & ")
                    }
                }
            }
        }
    }
}
