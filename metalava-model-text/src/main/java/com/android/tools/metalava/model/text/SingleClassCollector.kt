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

import com.android.tools.metalava.api.model.ApiParameterKind
import com.android.tools.metalava.api.model.InternalMetalavaModelApi
import com.android.tools.metalava.api.model.isString
import com.android.tools.metalava.api.signature.AnnotationMode
import com.android.tools.metalava.api.signature.SignatureStreamOptions
import com.android.tools.metalava.model.AnnotationContext
import com.android.tools.metalava.model.AnnotationItem
import com.android.tools.metalava.model.ClassKind
import com.android.tools.metalava.model.JAVA_LANG_DEPRECATED
import com.android.tools.metalava.model.MutableModifierList
import com.android.tools.metalava.model.ParameterKind
import com.android.tools.metalava.model.SourcePosition
import com.android.tools.metalava.model.TargetLanguage
import com.android.tools.metalava.model.VisibilityLevel
import com.android.tools.metalava.model.createMutableModifiers
import com.android.tools.metalava.model.parser.LineMap
import com.android.tools.metalava.model.parser.SharedTokenType
import com.android.tools.metalava.model.parser.TokenStream
import com.android.tools.metalava.model.text.parser.SignatureFileLexer
import com.android.tools.metalava.model.toTargetLanguage
import com.android.tools.metalava.model.type.TypeString
import com.android.tools.metalava.model.value.ValueParser
import com.android.tools.metalava.reporter.FileLocation
import java.nio.file.Path

/**
 * Pull-driven [SignatureFileConsumer] that collects one [ParsedClassHeader] and (when the caller
 * invokes [SingleSignatureFileParser.parseClassBody]) one [ParsedClass] at a time with zero
 * [com.android.tools.metalava.model.Codebase] allocation.
 *
 * @param options streaming options controlling annotation retention and target-language filtering.
 */
@OptIn(InternalMetalavaModelApi::class)
internal class SingleClassCollector(
    /** Source path used to construct detached diagnostic [FileLocation]s. */
    private val path: Path,

    /** Line map for the active signature file text, resolved eagerly into detached locations. */
    private val lineMap: LineMap,
    options: SignatureStreamOptions,
) : SignatureFileConsumer {
    /** Annotation retention mode extracted from [options]. */
    private val annotationMode = options.annotationMode

    /** Optional qualified-name predicate when [annotationMode] is filtered. */
    private val annotationPredicate = annotationMode.getPredicate()

    /**
     * Internal [TargetLanguage] filter mapped from [SignatureStreamOptions.requiredTargetLanguage].
     */
    private val requiredTargetLanguage: TargetLanguage? =
        options.requiredTargetLanguage?.toTargetLanguage()

    /** Current package name reported by [startPackage]. */
    var currentPackageName: String = ""
        private set

    /** Current package modifiers reported by [startPackage]. */
    var currentPackageModifiers: MutableModifierList =
        createMutableModifiers(VisibilityLevel.PACKAGE_PRIVATE)
        private set

    /** Source position of the active `package` header, for package-consistency error reporting. */
    var currentPackageLocation: FileLocation = FileLocation.UNKNOWN
        private set

    /** Header captured by the most recent [startClass] callback, or `null` after a `typealias`. */
    var currentHeader: ParsedClassHeader? = null
        private set

    /** Location of the most recent `typealias` declaration, for sort-order error reporting. */
    var currentTypeAliasLocation: FileLocation = FileLocation.UNKNOWN
        private set

    /** Completed [ParsedClass] produced by the most recent [endClass] callback. */
    var completedClass: ParsedClass? = null
        private set

    /**
     * Whether the declaration currently being parsed carried the synthetic `@ForRemoval` marker.
     */
    private var currentItemHasRemovedAnnotation: Boolean = false

    /** Package stub injected by the driving cursor/iterator before collecting a class body. */
    private var activePackageStub: ParsedPackageStub? = null

    /** Enclosing + own class [ErasedTypeScope] active while collecting a class body. */
    private var activeClassTypeScope: ErasedTypeScope = ErasedTypeScope.Empty

    /** Optional qualified self type string including outer type parameters for inner classes. */
    private var activeSelfTypeString: String? = null

    /**
     * Queue of `package` headers observed via [startPackage] that have not yet been drained for
     * cross-file annotation consistency checks (ensuring empty and `typealias`-only packages are
     * validated).
     */
    private val pendingPackages = mutableListOf<SeenPackage>()

    /** Constructors accumulated for the currently open class body. */
    private var constructors = mutableListOf<ParsedConstructor>()

    /** Methods accumulated for the currently open class body. */
    private var methods = mutableListOf<ParsedMethod>()

    /** Fields and enum constants accumulated for the currently open class body. */
    private var fields = mutableListOf<ParsedField>()

    override fun startFile(
        signatureFile: SignatureFile,
        path: Path,
        lineMap: LineMap,
        format: FileFormat,
    ) {}

    /**
     * Configures the shared [packageStub] and parent [enclosingTypeScope] before invoking
     * [SingleSignatureFileParser.parseClassBody] for [currentHeader].
     */
    fun prepareForBody(
        packageStub: ParsedPackageStub,
        enclosingTypeScope: ErasedTypeScope,
        selfTypeString: String? = null,
    ): ErasedTypeScope {
        val header = checkNotNull(currentHeader) { "No pending class header" }
        val classScope = enclosingTypeScope.extend(header.typeParameters, STREAMING_TYPE_RESOLVER)
        activePackageStub = packageStub
        activeClassTypeScope = classScope
        activeSelfTypeString = selfTypeString
        constructors = mutableListOf()
        methods = mutableListOf()
        fields = mutableListOf()
        completedClass = null
        return classScope
    }

    /** Clears pending header/body state after skipping a class body. */
    fun clearPendingClass() {
        currentHeader = null
        completedClass = null
    }

    /**
     * Returns `true` if [targetLanguages] matches [SignatureStreamOptions.requiredTargetLanguage].
     */
    fun matchesTargetLanguage(targetLanguages: Set<TargetLanguage>): Boolean {
        val required = requiredTargetLanguage ?: return true
        return required in targetLanguages
    }

    /**
     * Drains recorded `package` headers up to (and including, if [includeLast] is `true`) the most
     * recently opened package.
     */
    fun drainPendingPackages(includeLast: Boolean): List<SeenPackage> {
        val count = if (includeLast) pendingPackages.size else pendingPackages.size - 1
        if (count <= 0) {
            return emptyList()
        }
        if (count == pendingPackages.size) {
            val drained = pendingPackages.toList()
            pendingPackages.clear()
            return drained
        }
        val drained = pendingPackages.subList(0, count).toList()
        pendingPackages.subList(0, count).clear()
        return drained
    }

    /**
     * Resolves [offset] eagerly into a detached [FileLocation] so retained [ParsedClass] instances
     * do not pin the full signature file text or [LineMap].
     */
    private fun eagerFileLocation(offset: Int): FileLocation =
        FileLocation.createLocation(path, lineMap.lineNumber(offset))

    override fun startPackage(
        sourcePosition: SourcePosition,
        modifiers: MutableModifierList,
        name: String,
    ) {
        val location = eagerFileLocation(sourcePosition.offset)
        currentPackageName = name
        currentPackageModifiers = modifiers
        currentPackageLocation = location
        pendingPackages.add(SeenPackage(name, modifiers, location))
        currentHeader = null
        completedClass = null
    }

    override fun endPackage() {
        currentHeader = null
    }

    override fun beforeClass() {
        currentItemHasRemovedAnnotation = false
        currentHeader = null
        completedClass = null
    }

    override fun consumeTypeAlias(
        sourcePosition: SourcePosition,
        modifiers: MutableModifierList,
        name: String,
        typeParameters: List<ParsedTypeParameter>,
        aliasedTypeString: TypeString,
    ) {
        // Kotlin typealiases are excluded from initial streaming output, while their location is
        // retained so fail-fast sort validation can report accurate line numbers.
        currentHeader = null
        completedClass = null
        currentTypeAliasLocation = eagerFileLocation(sourcePosition.offset)
    }

    override fun startClass(
        sourcePosition: SourcePosition,
        modifiers: MutableModifierList,
        targetLanguages: Set<TargetLanguage>,
        classKind: ClassKind,
        fullName: String,
        typeParameters: List<ParsedTypeParameter>,
        superClassTypeString: TypeString?,
        interfaceTypeStrings: List<TypeString>,
        permitTypeStrings: List<TypeString>,
        recordComponents: List<ParsedRecordComponent>?,
    ) {
        val stub =
            activePackageStub?.takeIf { it.qualifiedName == currentPackageName }
                ?: ParsedPackageStub(
                    currentPackageName,
                    currentPackageModifiers,
                    currentPackageLocation,
                )
        currentHeader =
            ParsedClassHeader(
                packageName = currentPackageName,
                fullName = fullName,
                classKind = classKind,
                modifiers = modifiers,
                targetLanguages = targetLanguages,
                fileLocation = eagerFileLocation(sourcePosition.offset),
                typeParameters = typeParameters,
                explicitSuperClassTypeString = superClassTypeString?.type,
                explicitInterfaceTypeStrings = interfaceTypeStrings.map { it.type },
                explicitPermitTypeStrings = permitTypeStrings.map { it.type },
                isForRemoval = currentItemHasRemovedAnnotation,
                packageStub = stub,
            )
    }

    override fun endClass() {
        val header = checkNotNull(currentHeader) { "endClass called without active header" }
        val stub = activePackageStub ?: header.packageStub
        val selfType = activeSelfTypeString ?: header.selfTypeString
        val boundHeader =
            if (header.packageStub === stub && header.selfTypeString == selfType) {
                header
            } else {
                header.copy(packageStub = stub, selfTypeString = selfType)
            }
        completedClass =
            ParsedClass(
                header = boundHeader,
                typeScope = activeClassTypeScope,
                constructors = constructors,
                methods = methods,
                fields = fields,
            )
        currentHeader = null
    }

    override fun beforeMember() {
        currentItemHasRemovedAnnotation = false
    }

    override fun consumeConstructor(
        sourcePosition: SourcePosition,
        modifiers: MutableModifierList,
        targetLanguages: Set<TargetLanguage>,
        name: String,
        typeParameters: List<ParsedTypeParameter>,
        parameters: List<ParsedParameter>,
        throwsTypeStrings: List<TypeString>,
    ) {
        if (!matchesTargetLanguage(targetLanguages)) return
        val callableScope = activeClassTypeScope.extend(typeParameters, STREAMING_TYPE_RESOLVER)
        constructors.add(
            ParsedConstructor(
                name = name,
                modifiers = modifiers,
                targetLanguages = targetLanguages,
                fileLocation = eagerFileLocation(sourcePosition.offset),
                parsedTypeParameters = typeParameters,
                typeScope = callableScope,
                parameters =
                    parameters.map {
                        it.toStreamingParameter(
                            callableScope,
                            isSuspendCallable = false,
                            parameterCount = parameters.size,
                        )
                    },
                throwsTypes =
                    throwsTypeStrings.map { ParsedSignatureType.create(it.type, callableScope) },
                isForRemoval = currentItemHasRemovedAnnotation,
            )
        )
    }

    override fun consumeMethod(
        sourcePosition: SourcePosition,
        modifiers: MutableModifierList,
        targetLanguages: Set<TargetLanguage>,
        name: String,
        returnTypeString: TypeString,
        typeParameters: List<ParsedTypeParameter>,
        parameters: List<ParsedParameter>,
        throwsTypeStrings: List<TypeString>,
        defaultAnnotationMethodValue: String?,
    ) {
        if (!matchesTargetLanguage(targetLanguages)) return
        val header = checkNotNull(currentHeader) { "consumeMethod called without active header" }
        val callableScope = activeClassTypeScope.extend(typeParameters, STREAMING_TYPE_RESOLVER)

        // Ignore legacy synthetic enum methods to stay consistent with newer signature files and
        // SignatureFileCodebaseBuilder; consumers that need them synthesize them directly.
        if (
            header.classKind == ClassKind.ENUM &&
                isSyntheticEnumMethod(name, parameters, callableScope)
        ) {
            return
        }

        if (
            header.classKind == ClassKind.INTERFACE && !modifiers.isDefault && !modifiers.isStatic
        ) {
            modifiers.setAbstract(true)
        }

        methods.add(
            ParsedMethod(
                name = name,
                modifiers = modifiers,
                targetLanguages = targetLanguages,
                fileLocation = eagerFileLocation(sourcePosition.offset),
                parsedTypeParameters = typeParameters,
                typeScope = callableScope,
                returnType = ParsedSignatureType.create(returnTypeString.type, callableScope),
                parameters =
                    parameters.map {
                        it.toStreamingParameter(
                            callableScope,
                            isSuspendCallable = modifiers.isSuspend,
                            parameterCount = parameters.size,
                        )
                    },
                throwsTypes =
                    throwsTypeStrings.map { ParsedSignatureType.create(it.type, callableScope) },
                isForRemoval = currentItemHasRemovedAnnotation,
            )
        )
    }

    override fun consumeField(
        sourcePosition: SourcePosition,
        modifiers: MutableModifierList,
        targetLanguages: Set<TargetLanguage>,
        name: String,
        typeString: TypeString,
        valueString: String?,
        isEnumConstant: Boolean,
    ) {
        if (!matchesTargetLanguage(targetLanguages)) return
        fields.add(
            ParsedField(
                name = name,
                modifiers = modifiers,
                targetLanguages = targetLanguages,
                fileLocation = eagerFileLocation(sourcePosition.offset),
                type = ParsedSignatureType.create(typeString.type, activeClassTypeScope),
                isEnumConstant = isEnumConstant,
                rawValueString = valueString,
                isForRemoval = currentItemHasRemovedAnnotation,
            )
        )
    }

    override fun consumeProperty(
        sourcePosition: SourcePosition,
        modifiers: MutableModifierList,
        name: String,
        receiverTypeString: TypeString?,
        typeString: TypeString,
        typeParameters: List<ParsedTypeParameter>,
        contextParameters: List<ParsedParameter>,
    ) {
        // Kotlin properties are intentionally excluded from initial streaming output.
    }

    override fun parseModifierAnnotations(
        tokenStream: TokenStream,
        apiText: String,
        visibilityLevel: VisibilityLevel,
    ): MutableModifierList =
        when {
            annotationMode == AnnotationMode.ALL ->
                parseAllAnnotations(tokenStream, apiText, visibilityLevel)
            annotationMode == AnnotationMode.NONE ->
                skipAllAnnotations(tokenStream, apiText, visibilityLevel)
            else -> parseFilteredAnnotations(tokenStream, apiText, visibilityLevel)
        }

    /** Parses and retains all modifier annotations, tracking `@ForRemoval` and `@Deprecated`. */
    private fun parseAllAnnotations(
        tokenStream: TokenStream,
        apiText: String,
        visibilityLevel: VisibilityLevel,
    ): MutableModifierList {
        val annotations = buildList {
            while (tokenStream.match(SharedTokenType.AT)) {
                if (consumeIfForRemoval(tokenStream, apiText)) {
                    currentItemHasRemovedAnnotation = true
                    continue
                }
                ValueParser.DEFAULT.parseAnnotationItem(tokenStream, apiText, unshorten = true)
                    ?.let { add(it) }
            }
        }
        val modifiers = createMutableModifiers(visibilityLevel, annotations)
        if (annotations.any { it.qualifiedName == JAVA_LANG_DEPRECATED }) {
            modifiers.setDeprecated(true)
        }
        return modifiers
    }

    /**
     * Skips all modifier annotations without allocating [AnnotationItem] instances while still
     * tracking `@ForRemoval` and `@Deprecated`.
     */
    private fun skipAllAnnotations(
        tokenStream: TokenStream,
        apiText: String,
        visibilityLevel: VisibilityLevel,
    ): MutableModifierList {
        var deprecated = false
        while (tokenStream.match(SharedTokenType.AT)) {
            if (consumeIfForRemoval(tokenStream, apiText)) {
                currentItemHasRemovedAnnotation = true
                continue
            }
            tokenStream.scanQualifiedAnnotationName(apiText, ::eagerFileLocation) {
                nameStart,
                nameEnd,
                nameBuilder ->
                if (nameBuilder == null) {
                    val nameLength = nameEnd - nameStart
                    if (
                        apiText.regionMatchesExactly(
                            nameStart,
                            nameLength,
                            DEPRECATED_SIMPLE_NAME,
                        ) ||
                            apiText.regionMatchesExactly(
                                nameStart,
                                nameLength,
                                JAVA_LANG_DEPRECATED,
                            )
                    ) {
                        deprecated = true
                    }
                } else {
                    if (JAVA_LANG_DEPRECATED.contentEquals(nameBuilder)) {
                        deprecated = true
                    }
                }
            }

            if (tokenStream.match(SharedTokenType.PAREN_OPEN)) {
                tokenStream.skipBalancedParens(::eagerFileLocation)
            }
        }
        val modifiers = createMutableModifiers(visibilityLevel)
        if (deprecated) {
            modifiers.setDeprecated(true)
        }
        return modifiers
    }

    /**
     * Parses only modifier annotations whose unshortened qualified name satisfies
     * [annotationPredicate], while skipping all others and tracking `@ForRemoval` and
     * `@Deprecated`.
     */
    private fun parseFilteredAnnotations(
        tokenStream: TokenStream,
        apiText: String,
        visibilityLevel: VisibilityLevel,
    ): MutableModifierList {
        val predicate = checkNotNull(annotationPredicate)
        var deprecated = false
        var annotations: MutableList<AnnotationItem>? = null
        while (tokenStream.match(SharedTokenType.AT)) {
            if (consumeIfForRemoval(tokenStream, apiText)) {
                currentItemHasRemovedAnnotation = true
                continue
            }
            var rawName = ""
            tokenStream.scanQualifiedAnnotationName(apiText, ::eagerFileLocation) {
                nameStart,
                nameEnd,
                nameBuilder ->
                rawName = nameBuilder?.toString() ?: apiText.substring(nameStart, nameEnd)
            }

            val qualifiedName = AnnotationItem.unshortenAnnotation(rawName)
            if (qualifiedName == JAVA_LANG_DEPRECATED) {
                deprecated = true
            }

            if (!predicate.test(qualifiedName)) {
                if (tokenStream.match(SharedTokenType.PAREN_OPEN)) {
                    tokenStream.skipBalancedParens(::eagerFileLocation)
                }
                continue
            }

            val annotationItem =
                if (tokenStream.peekType() == SharedTokenType.PAREN_OPEN) {
                    val openParen = tokenStream.consume()
                    val closeEndOffset = tokenStream.skipBalancedParens(::eagerFileLocation)
                    val argsText = apiText.substring(openParen.startOffset, closeEndOffset)
                    val fullText = "@$qualifiedName$argsText"
                    ValueParser.DEFAULT.parseAnnotationItem(
                        SignatureFileLexer(fullText).tokenize(),
                        fullText,
                        unshorten = false,
                    )
                } else {
                    AnnotationItem.createWithAttributes(
                        AnnotationContext.DEFAULT_RESOLVE_NULL,
                        FileLocation.UNKNOWN,
                        qualifiedName,
                        emptyList(),
                    )
                }
            if (annotationItem != null) {
                val list = annotations ?: mutableListOf<AnnotationItem>().also { annotations = it }
                list.add(annotationItem)
            }
        }
        val modifiers = createMutableModifiers(visibilityLevel, annotations ?: emptyList())
        if (deprecated) {
            modifiers.setDeprecated(true)
        }
        return modifiers
    }

    /** Consumes the next token and returns `true` if it matches [FOR_REMOVAL_ANNOTATION]. */
    private fun consumeIfForRemoval(tokenStream: TokenStream, apiText: String): Boolean {
        val nextToken = tokenStream.peek()
        if (
            nextToken.endOffset - nextToken.startOffset == FOR_REMOVAL_ANNOTATION.length &&
                apiText.regionMatches(
                    nextToken.startOffset,
                    FOR_REMOVAL_ANNOTATION,
                    0,
                    FOR_REMOVAL_ANNOTATION.length,
                )
        ) {
            tokenStream.consume()
            return true
        }
        return false
    }

    /**
     * Converts this [ParsedParameter] into a [ParsedStreamingParameter], setting the `vararg`
     * modifier flag when the type uses ellipsis (`...`) syntax to match eager
     * `DefaultParameterItem`.
     */
    private fun ParsedParameter.toStreamingParameter(
        scope: ErasedTypeScope,
        isSuspendCallable: Boolean,
        parameterCount: Int,
    ): ParsedStreamingParameter {
        val parsedType =
            ParsedSignatureType.create(
                rawType = typeString.type,
                scope = scope,
                isVarargsModifier = modifiers.isVarArg,
            )
        if (parsedType is ParsedArrayType && parsedType.isVarargs && !modifiers.isVarArg) {
            modifiers.setVarArg(true)
        }
        val kind =
            if (isSuspendCallable && index == parameterCount - 1) {
                ApiParameterKind.CONTINUATION
            } else {
                (optionalKind ?: ParameterKind.VALUE).apiParameterKind
            }
        return ParsedStreamingParameter(
            name = name,
            type = parsedType,
            modifiers = modifiers,
            publicName = publicName,
            hasDefaultValue = hasDefaultValue,
            parameterKind = kind,
        )
    }

    /**
     * Returns `true` if a method declared on an `enum` is one of the compiler-synthesized enum
     * methods (`values()`, `getEntries()`, or `valueOf(java.lang.String)`).
     */
    private fun isSyntheticEnumMethod(
        name: String,
        parameters: List<ParsedParameter>,
        scope: ErasedTypeScope,
    ): Boolean {
        if (parameters.isEmpty() && (name == "values" || name == "getEntries")) {
            return true
        }
        return parameters.size == 1 &&
            name == "valueOf" &&
            !parameters[0].modifiers.isVarArg &&
            ParsedSignatureType.create(
                    rawType = parameters[0].typeString.type,
                    scope = scope,
                    isVarargsModifier = false,
                )
                .isString()
    }

    /** Returns `true` if the [length]-character slice at [start] equals [other] verbatim. */
    private fun String.regionMatchesExactly(start: Int, length: Int, other: String): Boolean =
        length == other.length && regionMatches(start, other, 0, length)

    /** Snapshot of a `package` header recorded for annotation consistency validation. */
    internal class SeenPackage(
        /** Qualified name of the declared package. */
        val name: String,

        /** Parsed modifier list (including annotations) for this `package` block. */
        val modifiers: MutableModifierList,

        /** Detached source location of the `package` keyword. */
        val location: FileLocation,
    )

    companion object {
        /** Unqualified signature-file spelling of `java.lang.Deprecated`. */
        private const val DEPRECATED_SIMPLE_NAME = "Deprecated"
    }
}
