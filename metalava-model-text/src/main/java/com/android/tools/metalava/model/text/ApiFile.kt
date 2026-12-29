/*
 * Copyright (C) 2020 The Android Open Source Project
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

import com.android.tools.metalava.model.ClassOrigin
import com.android.tools.metalava.model.ClassPathResolver
import com.android.tools.metalava.model.Codebase
import com.android.tools.metalava.model.Item
import com.android.tools.metalava.model.TargetLanguage
import com.android.tools.metalava.model.TargetLanguageSet
import com.android.tools.metalava.model.api.surface.ApiSurfaces
import com.android.tools.metalava.model.api.surface.ApiVariant
import com.android.tools.metalava.model.api.surface.ApiVariantType
import com.android.tools.metalava.model.item.DefaultCodebase
import com.android.tools.metalava.model.multiplatform.MultiplatformCodebase
import com.android.tools.metalava.model.parser.LineMap
import com.android.tools.metalava.model.text.CustomizableProperty.Companion.KOTLIN_NAME_TYPE_ORDER
import com.android.tools.metalava.reporter.FileLocation
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.StringReader
import kotlin.text.Charsets.UTF_8

/** Encapsulates information needed to process a signature file. */
sealed class SignatureFile {
    /** The underlying signature [File]. */
    abstract val file: File

    /**
     * The [ClassOrigin] of classes and type aliases loaded from [file].
     *
     * Defaults to [ClassOrigin.COMMAND_LINE] so classes are marked to be emitted. Signature files
     * loaded from `--api-path` use [ClassOrigin.CLASS_PATH] so their classes can be resolved
     * without being emitted.
     */
    open val classOrigin: ClassOrigin
        get() = ClassOrigin.COMMAND_LINE

    /**
     * Indicates whether [file] is for the main API surface, i.e. the one that is being created, or
     * a base API surface that it extends.
     */
    protected open val forMainApiSurface: Boolean
        get() = true

    /** The [ApiVariantType] of the signature files. */
    protected open val apiVariantType: ApiVariantType
        get() = ApiVariantType.CORE

    /**
     * Get the [ApiVariant] that this signature file represents.
     *
     * If [forMainApiSurface] is `false` then [apiSurfaces] must provide a non-null value for
     * [ApiSurfaces.base]. An exception will be thrown if it is not.
     *
     * @param apiSurfaces the [ApiSurfaces] the returned [Codebase] is required to support.
     */
    fun apiVariantFor(apiSurfaces: ApiSurfaces): ApiVariant {
        val apiSurface =
            if (forMainApiSurface) apiSurfaces.main
            else
                apiSurfaces.base
                    ?: error("$file expects a base API surface to be available but it is not")
        return apiSurface.variantFor(apiVariantType)
    }

    /** Read the contents of this signature file. */
    abstract fun readContents(): String

    companion object {
        /** Create a list of [SignatureFile]s from a varargs array of [File]s. */
        fun fromFiles(vararg files: File): List<SignatureFile> =
            files.map {
                SignatureFileFromFile(
                    it,
                )
            }

        /**
         * Create a list of [SignatureFile]s from a list of [File]s.
         *
         * @param files the list of [File]s.
         * @param classOrigin the [ClassOrigin] of classes loaded from [files].
         * @param apiVariantTypeChooser A lambda that will be called with the [File] of each item in
         *   [files] and whose return value will be stored in [SignatureFile.apiVariantType].
         * @param forMainApiSurfacePredicate A predicate that will be called with the index and
         *   [File] of each item in [files] and whose return value will be stored in
         *   [SignatureFile.forMainApiSurface].
         */
        fun fromFiles(
            files: List<File>,
            classOrigin: ClassOrigin = ClassOrigin.COMMAND_LINE,
            apiVariantTypeChooser: (File) -> ApiVariantType = { ApiVariantType.CORE },
            forMainApiSurfacePredicate: (Int, File) -> Boolean = { _, _ -> true },
        ): List<SignatureFile> =
            files.mapIndexed { index, file ->
                SignatureFileFromFile(
                    file,
                    classOrigin = classOrigin,
                    forMainApiSurface = forMainApiSurfacePredicate(index, file),
                    apiVariantType = apiVariantTypeChooser(file),
                )
            }

        /** Create a [SignatureFile] that wraps an [InputStream]. */
        fun fromStream(filename: String, inputStream: InputStream): SignatureFile {
            return SignatureFileFromStream(File(filename), inputStream)
        }

        /**
         * Create a [SignatureFile] that wraps a [String].
         *
         * @param filename the name of the file, used for error reporting.
         * @param contents the contents of the file, will be trimmed using [String.trimIndent].
         * @param classOrigin the [ClassOrigin] of classes loaded from [contents].
         */
        fun fromText(
            filename: String,
            contents: String,
            classOrigin: ClassOrigin = ClassOrigin.COMMAND_LINE,
        ): SignatureFile {
            return SignatureFileFromText(File(filename), contents.trimIndent(), classOrigin)
        }
    }

    /** A [SignatureFile] that will read the text from the [file]. */
    private data class SignatureFileFromFile(
        override val file: File,
        override val classOrigin: ClassOrigin = ClassOrigin.COMMAND_LINE,
        override val forMainApiSurface: Boolean = true,
        override val apiVariantType: ApiVariantType = ApiVariantType.CORE,
    ) : SignatureFile() {
        override fun readContents() =
            try {
                file.readText(UTF_8)
            } catch (ex: IOException) {
                throw ApiParseException(
                        "Error reading API file",
                        location = FileLocation.createLocation(file.toPath()),
                    )
                    .apply { initCause(ex) }
            }
    }

    /** A [SignatureFile] that wraps an [InputStream]. */
    private data class SignatureFileFromStream(
        override val file: File,
        val inputStream: InputStream,
    ) : SignatureFile() {
        override fun readContents() = inputStream.bufferedReader().readText()
    }

    /** A [SignatureFile] that wraps a [String]. */
    private data class SignatureFileFromText(
        override val file: File,
        val contents: String,
        override val classOrigin: ClassOrigin = ClassOrigin.COMMAND_LINE,
    ) : SignatureFile() {
        override fun readContents() = contents
    }
}

class ApiFile
private constructor(
    /** Location to use for the created [Codebase]. */
    codebaseLocation: File,
    /** Description to use for the created [Codebase]. */
    codebaseDescription: String,
    /** [Codebase.Config] to use for the created [Codebase]. */
    codebaseConfig: Codebase.Config,
    /** [ClassPathResolver] to use for the created [Codebase]. */
    classPathResolver: ClassPathResolver?,
    private val formatForLegacyFiles: FileFormat?,
    private val allowClassModifierChanges: Boolean,
    /** The [TargetLanguageSet] to use if an item does not have one specified. */
    private val defaultTargetLanguageSet: Set<TargetLanguage> = TargetLanguageSet.ALL,
) {
    private val assembler =
        TextCodebaseAssembler.createAssembler(
            codebaseLocation,
            codebaseDescription,
            codebaseConfig,
            classPathResolver
        )

    private val codebase = assembler.codebase

    companion object {
        /**
         * Parse API signature files.
         *
         * Used by non-Metalava Kotlin code.
         */
        fun parseApi(
            files: List<File>,
        ) = parseApi(SignatureFile.fromFiles(files))

        /**
         * Read API signature files into a [DefaultCodebase].
         *
         * Note: when reading from them multiple files, [DefaultCodebase.location] would refer to
         * the first file specified. each [Item.fileLocation] would correctly point out the source
         * file of each item.
         *
         * @param signatureFiles input signature files
         */
        fun parseApi(
            signatureFiles: List<SignatureFile>,
            codebaseConfig: Codebase.Config = Codebase.Config.NOOP,
            description: String? = null,
            classPathResolver: ClassPathResolver? = null,
            formatForLegacyFiles: FileFormat? = null,
            /** Whether different signature files can have non-equivalent modifiers for a class. */
            allowClassModifierChanges: Boolean = false,
            /** Provides the caller with access to the [TextTypeParser.Stats]. */
            apiStatsConsumer: (TextTypeParser.Stats) -> Unit = {},
        ): Codebase {
            require(signatureFiles.isNotEmpty()) { "files must not be empty" }
            val actualDescription =
                description
                    ?: buildString {
                        append("Codebase loaded from ")
                        signatureFiles.joinTo(this)
                        if (classPathResolver == null) {
                            append(" without a class path resolver")
                        } else {
                            append(" with class path resolver ")
                            append(classPathResolver)
                        }
                    }
            val parser =
                ApiFile(
                    codebaseLocation = signatureFiles[0].file,
                    codebaseDescription = actualDescription,
                    codebaseConfig = codebaseConfig,
                    classPathResolver = classPathResolver,
                    formatForLegacyFiles = formatForLegacyFiles,
                    allowClassModifierChanges = allowClassModifierChanges
                )
            return parser.parseMultipleFiles(signatureFiles, apiStatsConsumer)
        }

        /**
         * Parses the [signatureFiles] into a [MultiplatformCodebase].
         *
         * Each signature file represents a source set. If there is a common signature file, all
         * other signature files are parsed as a delta on the common one.
         */
        fun parseMultiplatformApi(
            signatureFiles: List<SignatureFile>,
            codebaseConfig: Codebase.Config = Codebase.Config.NOOP,
        ): MultiplatformCodebase {
            // Find the common signature file, if it exists.
            val commonSignatureFile =
                signatureFiles.firstOrNull {
                    it.file.nameWithoutExtension ==
                        MultiplatformSignatureWriter.COMMON_SOURCE_SET_NAME
                }
            val sourceSetToCodebase =
                if (commonSignatureFile != null) {
                    // When there is a common source set, each other signature file is parsed as an
                    // extension on common.
                    val commonNameToSourceSet = parseSourceSet(codebaseConfig, commonSignatureFile)
                    signatureFiles.associate { signatureFile ->
                        if (signatureFile == commonSignatureFile) {
                            commonNameToSourceSet
                        } else {
                            parseSourceSet(codebaseConfig, signatureFile, commonSignatureFile)
                        }
                    }
                } else {
                    // When there is no common source set, each signature file is parsed separately.
                    signatureFiles.associate { signatureFile ->
                        parseSourceSet(codebaseConfig, signatureFile)
                    }
                }
            return MultiplatformCodebase(sourceSetToCodebase)
        }

        /**
         * Parses the [sourceSetSignatureFile], returning a pair of the name of the source set to
         * the [Codebase] for the source set.
         *
         * If [baseSignatureFile] is not null, it is parsed first with [sourceSetSignatureFile]
         * treated as an extension.
         */
        private fun parseSourceSet(
            codebaseConfig: Codebase.Config,
            sourceSetSignatureFile: SignatureFile,
            baseSignatureFile: SignatureFile? = null,
        ): Pair<String, Codebase> {
            val name = sourceSetSignatureFile.file.nameWithoutExtension
            val parser =
                ApiFile(
                    codebaseLocation = sourceSetSignatureFile.file,
                    codebaseDescription = "Codebase for source set $name",
                    codebaseConfig = codebaseConfig,
                    classPathResolver = null,
                    formatForLegacyFiles = null,
                    allowClassModifierChanges = true,
                    defaultTargetLanguageSet = TargetLanguageSet.KOTLIN_ONLY,
                )
            // Parse the base file first if it exists.
            val codebase =
                parser.parseMultipleFiles(listOfNotNull(baseSignatureFile) + sourceSetSignatureFile)
            return name to codebase
        }

        /**
         * Parse the API signature file from the [inputStream].
         *
         * This will consume the whole contents of the [inputStream] but it is the caller's
         * responsibility to close it.
         */
        @JvmStatic
        @Throws(ApiParseException::class)
        fun parseApi(filename: String, inputStream: InputStream): Codebase {
            val signatureFile = SignatureFile.fromStream(filename, inputStream)
            return parseApi(listOf(signatureFile))
        }

        /**
         * Parses [signatureFiles] and notifies [consumer] of all parsed packages, classes, type
         * aliases, and members without requiring a [Codebase] to be constructed.
         *
         * @param signatureFiles the signature files to parse; must not be empty.
         * @param consumer the [SignatureFileConsumer] notified of parsed declarations.
         * @param formatForLegacyFiles optional [FileFormat] to use when parsing legacy signature
         *   files without a format header.
         */
        fun consumeApi(
            signatureFiles: List<SignatureFile>,
            consumer: SignatureFileConsumer,
            formatForLegacyFiles: FileFormat? = null,
        ) {
            require(signatureFiles.isNotEmpty()) { "files must not be empty" }
            var appending = false
            for (signatureFile in signatureFiles) {
                // When we're appending, and the content is empty, there is nothing to do.
                val apiText = signatureFile.readContents()
                if (appending && apiText.isBlank()) {
                    continue
                }

                val path = signatureFile.file.toPath()

                // Parse the header of the signature file to determine the format. If the signature
                // file is empty then `parseHeader` will return null, so it will default to
                // `FileFormat.V2`.
                val format =
                    FileFormat.parseHeader(path, StringReader(apiText), formatForLegacyFiles)
                        ?: FileFormat.V2

                val lineMap = LineMap.create(apiText)
                consumer.startFile(signatureFile, path, lineMap, format)

                val parser =
                    SingleSignatureFileParser(
                        consumer = consumer,
                        path = path,
                        apiText = apiText,
                        lineMap = lineMap,
                        kotlinNameTypeOrder = format[KOTLIN_NAME_TYPE_ORDER],
                    )

                parser.parse()

                consumer.endFile()

                appending = true
            }

            consumer.finish()
        }
    }

    /**
     * Parses all the [signatureFiles], treating the first file as the base API and all other files
     * as extensions.
     */
    private fun parseMultipleFiles(
        signatureFiles: List<SignatureFile>,
        apiStatsConsumer: (TextTypeParser.Stats) -> Unit = {},
    ): Codebase {
        val builder = createCodebaseBuilder(apiStatsConsumer)
        consumeApi(signatureFiles, builder, formatForLegacyFiles)
        return codebase
    }

    /**
     * Creates the [SignatureFileCodebaseBuilder] shared across all signature files parsed by
     * [parseMultipleFiles].
     *
     * @param apiStatsConsumer consumer of [TextTypeParser.Stats] after all signature files have
     *   been parsed.
     */
    private fun createCodebaseBuilder(
        apiStatsConsumer: (TextTypeParser.Stats) -> Unit,
    ): SignatureFileCodebaseBuilder {
        return SignatureFileCodebaseBuilder(
            assembler = assembler,
            defaultTargetLanguageSet = defaultTargetLanguageSet,
            classMerger = ClassMerger(allowClassModifierChanges),
            apiStatsConsumer = apiStatsConsumer,
        )
    }
}
