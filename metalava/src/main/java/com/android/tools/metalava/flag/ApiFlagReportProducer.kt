/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.tools.metalava.flag

import com.android.tools.metalava.model.ANDROID_FLAGGED_API
import com.android.tools.metalava.model.AnnotationItem
import com.android.tools.metalava.model.ClassKind
import com.android.tools.metalava.model.MutableModifierList
import com.android.tools.metalava.model.SourcePosition
import com.android.tools.metalava.model.TargetLanguage
import com.android.tools.metalava.model.VisibilityLevel
import com.android.tools.metalava.model.api.flags.ApiFlags
import com.android.tools.metalava.model.api.flags.optionalFlagName
import com.android.tools.metalava.model.createMutableModifiers
import com.android.tools.metalava.model.parser.LineMap
import com.android.tools.metalava.model.parser.ParseException
import com.android.tools.metalava.model.parser.SharedTokenType
import com.android.tools.metalava.model.parser.TokenStream
import com.android.tools.metalava.model.text.ApiFile
import com.android.tools.metalava.model.text.ApiParseException
import com.android.tools.metalava.model.text.FileFormat
import com.android.tools.metalava.model.text.ParsedParameter
import com.android.tools.metalava.model.text.ParsedRecordComponent
import com.android.tools.metalava.model.text.ParsedTypeParameter
import com.android.tools.metalava.model.text.SignatureFile
import com.android.tools.metalava.model.text.SignatureFileConsumer
import com.android.tools.metalava.model.text.scanQualifiedAnnotationName
import com.android.tools.metalava.model.text.skipBalancedParens
import com.android.tools.metalava.model.type.TypeString
import com.android.tools.metalava.model.value.ValueParser
import com.android.tools.metalava.model.value.ValueProviderException
import com.android.tools.metalava.reporter.FileLocation
import java.io.File
import java.nio.file.Path

/**
 * Streams signature files via [ApiFile.consumeApi] (without allocating a
 * [com.android.tools.metalava.model.Codebase]) to collect `@FlaggedApi` flag names and produce
 * [ApiFlagReport] instances.
 */
object ApiFlagReportProducer {
    /** Shortened simple name of [ANDROID_FLAGGED_API] as written in signature files. */
    private const val FLAGGED_API_SIMPLE_NAME = "FlaggedApi"

    /**
     * Collects all unique flag names referenced in `@FlaggedApi` annotations across [apiFiles] by
     * streaming each file independently without constructing a
     * [com.android.tools.metalava.model.Codebase].
     *
     * Covers packages containing at least one class or `typealias` (matching
     * `DefaultPackageItem.emit`), classes, `typealias`es, constructors, methods, fields, enum
     * constants, Kotlin properties, and — when [includeParameters] is `true` — callable parameters
     * and property context parameters.
     *
     * @throws ApiParseException if reading or parsing any signature file or `@FlaggedApi` attribute
     *   fails.
     */
    fun collectFlagNames(
        apiFiles: List<File>,
        includeParameters: Boolean,
    ): Set<String> {
        if (apiFiles.isEmpty()) {
            return emptySet()
        }
        val flagNames = mutableSetOf<String>()
        val consumer = FlagCollectingConsumer(includeParameters, flagNames)
        ApiFile.consumeApi(SignatureFile.fromFiles(apiFiles), consumer)
        return flagNames
    }

    /**
     * Produces an [ApiFlagReport] by extracting all flag names used in [apiFiles] (excluding
     * parameter-level annotations) and querying their status from [apiFlags].
     *
     * @throws ApiParseException if reading or parsing any signature file or `@FlaggedApi` attribute
     *   fails.
     */
    fun produceFlagReport(apiFiles: List<File>, apiFlags: ApiFlags): ApiFlagReport {
        val allFlagNames = collectFlagNames(apiFiles, includeParameters = false)
        val referencedFlags = allFlagNames.sorted().map { flagName -> apiFlags[flagName] }
        return ApiFlagReport(referencedFlags)
    }

    /**
     * Lightweight [SignatureFileConsumer] that fast-skips all non-`@FlaggedApi` annotations without
     * allocating [AnnotationItem] instances and parses files without allocating a `Codebase`.
     */
    private class FlagCollectingConsumer(
        /** Whether to collect flags from callable parameters and property context parameters. */
        private val includeParameters: Boolean,

        /** Destination set accumulating discovered flag names. */
        private val flagNames: MutableSet<String>,
    ) : SignatureFileConsumer {
        /** Path of the file currently being parsed, used for diagnostic [FileLocation]s. */
        private lateinit var path: Path

        /** Line map of the file currently being parsed, used for diagnostic [FileLocation]s. */
        private lateinit var lineMap: LineMap

        /**
         * Modifiers of the active `package` block, deferred until its first class or `typealias` so
         * completely empty packages are omitted (matching `DefaultPackageItem.emit`).
         */
        private var pendingPackageModifiers: MutableModifierList? = null

        /** Character offset of the active `package` header, resolved only on error. */
        private var pendingPackageOffset: Int = 0

        override fun startFile(
            signatureFile: SignatureFile,
            path: Path,
            lineMap: LineMap,
            format: FileFormat,
        ) {
            this.path = path
            this.lineMap = lineMap
            pendingPackageModifiers = null
            pendingPackageOffset = 0
        }

        override fun startPackage(
            sourcePosition: SourcePosition,
            modifiers: MutableModifierList,
            name: String,
        ) {
            if (modifiers.annotations().isNotEmpty()) {
                pendingPackageModifiers = modifiers
                pendingPackageOffset = sourcePosition.offset
            } else {
                pendingPackageModifiers = null
                pendingPackageOffset = 0
            }
        }

        override fun endPackage() {
            pendingPackageModifiers = null
            pendingPackageOffset = 0
        }

        override fun consumeTypeAlias(
            sourcePosition: SourcePosition,
            modifiers: MutableModifierList,
            name: String,
            typeParameters: List<ParsedTypeParameter>,
            aliasedTypeString: TypeString,
        ) {
            flushPendingPackageFlags()
            collectFromModifiers(modifiers, sourcePosition.offset)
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
            flushPendingPackageFlags()
            collectFromModifiers(modifiers, sourcePosition.offset)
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
            collectFromModifiers(modifiers, sourcePosition.offset)
            if (includeParameters) {
                collectFromParameters(parameters, sourcePosition.offset)
            }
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
            collectFromModifiers(modifiers, sourcePosition.offset)
            if (includeParameters) {
                collectFromParameters(parameters, sourcePosition.offset)
            }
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
            collectFromModifiers(modifiers, sourcePosition.offset)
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
            collectFromModifiers(modifiers, sourcePosition.offset)
            if (includeParameters) {
                collectFromParameters(contextParameters, sourcePosition.offset)
            }
        }

        override fun parseModifierAnnotations(
            tokenStream: TokenStream,
            apiText: String,
            visibilityLevel: VisibilityLevel,
        ): MutableModifierList {
            var annotations: MutableList<AnnotationItem>? = null
            while (tokenStream.match(SharedTokenType.AT)) {
                var isFlaggedApi = false
                tokenStream.scanQualifiedAnnotationName(apiText, ::fileLocation) {
                    nameStart,
                    nameEnd,
                    nameBuilder ->
                    isFlaggedApi = isFlaggedApiName(apiText, nameStart, nameEnd, nameBuilder)
                }
                if (tokenStream.peekType() == SharedTokenType.PAREN_OPEN) {
                    val openParen = tokenStream.consume()
                    val closeEndOffset = tokenStream.skipBalancedParens(::fileLocation)
                    if (isFlaggedApi) {
                        val argsText = apiText.substring(openParen.startOffset, closeEndOffset)
                        val annotationItem =
                            try {
                                ValueParser.DEFAULT.parseAnnotationItem(
                                    "@$ANDROID_FLAGGED_API$argsText",
                                    unshorten = false,
                                )
                            } catch (ex: ParseException) {
                                throw wrapParseFailure(
                                    ex,
                                    fileLocation(openParen.startOffset),
                                )
                            } catch (ex: ValueProviderException) {
                                throw wrapParseFailure(
                                    ex,
                                    fileLocation(openParen.startOffset),
                                )
                            }
                        if (annotationItem != null) {
                            val list =
                                annotations
                                    ?: mutableListOf<AnnotationItem>().also { annotations = it }
                            list.add(annotationItem)
                        }
                    }
                }
            }
            return createMutableModifiers(visibilityLevel, annotations ?: emptyList())
        }

        /** Records deferred package-level flags once the package contains a declaration. */
        private fun flushPendingPackageFlags() {
            val modifiers = pendingPackageModifiers ?: return
            val offset = pendingPackageOffset
            pendingPackageModifiers = null
            pendingPackageOffset = 0
            collectFromModifiers(modifiers, offset)
        }

        /** Extracts all `@FlaggedApi` flag names attached to [parameters]. */
        private fun collectFromParameters(
            parameters: List<ParsedParameter>,
            offset: Int,
        ) {
            for (parameter in parameters) {
                collectFromModifiers(parameter.modifiers, offset)
            }
        }

        /**
         * Extracts all `@FlaggedApi` flag names attached to [modifiers] into [flagNames], resolving
         * a diagnostic [FileLocation] from [offset] only if extraction fails.
         */
        private fun collectFromModifiers(modifiers: MutableModifierList, offset: Int) {
            for (annotation in modifiers.annotations()) {
                val flagName =
                    try {
                        annotation.optionalFlagName
                    } catch (ex: ParseException) {
                        throw wrapParseFailure(ex, fileLocation(offset))
                    } catch (ex: ValueProviderException) {
                        throw wrapParseFailure(ex, fileLocation(offset))
                    }
                if (flagName != null) {
                    flagNames += flagName
                }
            }
        }

        /**
         * Returns `true` if the scanned annotation name matches `FlaggedApi` or
         * `android.annotation.FlaggedApi` without allocating when [nameBuilder] is `null`.
         */
        private fun isFlaggedApiName(
            apiText: String,
            nameStart: Int,
            nameEnd: Int,
            nameBuilder: StringBuilder?,
        ): Boolean {
            if (nameBuilder != null) {
                return ANDROID_FLAGGED_API.contentEquals(nameBuilder)
            }
            val length = nameEnd - nameStart
            return (length == FLAGGED_API_SIMPLE_NAME.length &&
                apiText.regionMatches(nameStart, FLAGGED_API_SIMPLE_NAME, 0, length)) ||
                (length == ANDROID_FLAGGED_API.length &&
                    apiText.regionMatches(nameStart, ANDROID_FLAGGED_API, 0, length))
        }

        /** Resolves [offset] into a [FileLocation] for diagnostic reporting. */
        private fun fileLocation(offset: Int): FileLocation =
            FileLocation.createLocation(path, lineMap.lineNumber(offset))

        /** Wraps a non-[ApiParseException] parse or value error in an [ApiParseException]. */
        private fun wrapParseFailure(ex: Exception, location: FileLocation): ApiParseException =
            if (ex is ApiParseException) {
                ex
            } else {
                ApiParseException(ex.message ?: "Invalid @FlaggedApi annotation", location).apply {
                    initCause(ex)
                }
            }
    }
}
