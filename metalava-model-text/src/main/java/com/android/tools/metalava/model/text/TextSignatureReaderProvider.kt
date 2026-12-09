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

import com.android.tools.metalava.api.model.ApiClass
import com.android.tools.metalava.api.model.ApiClassHeader
import com.android.tools.metalava.api.model.ApiCodebase
import com.android.tools.metalava.api.model.InternalMetalavaModelApi
import com.android.tools.metalava.api.reporter.ApiDiagnostic
import com.android.tools.metalava.api.signature.SignatureInput
import com.android.tools.metalava.api.signature.SignatureParseException
import com.android.tools.metalava.api.signature.SignatureParseOptions
import com.android.tools.metalava.api.signature.SignatureReaderProvider
import com.android.tools.metalava.api.signature.SignatureStreamOptions
import com.android.tools.metalava.model.Codebase
import com.android.tools.metalava.reporter.AbstractBasicReporter
import com.android.tools.metalava.reporter.BaseReporter
import com.android.tools.metalava.reporter.FileLocation
import com.android.tools.metalava.reporter.Issues
import com.android.tools.metalava.reporter.Reportable
import com.android.tools.metalava.reporter.Severity
import java.io.File
import java.io.IOException
import java.util.Spliterator
import java.util.Spliterators
import java.util.function.Consumer
import java.util.function.Predicate
import java.util.stream.Stream
import java.util.stream.StreamSupport

/**
 * [SignatureReaderProvider] implementation backed by `:metalava-model-text`'s [ApiFile] parser.
 *
 * Registered via
 * `META-INF/services/com.android.tools.metalava.api.signature.SignatureReaderProvider` for
 * automatic `ServiceLoader` discovery by
 * [com.android.tools.metalava.api.signature.SignatureReader].
 */
@OptIn(InternalMetalavaModelApi::class)
class TextSignatureReaderProvider : SignatureReaderProvider {
    @Throws(SignatureParseException::class)
    override fun parse(
        inputs: List<SignatureInput>,
        options: SignatureParseOptions,
    ): ApiCodebase {
        require(inputs.isNotEmpty()) { "inputs must not be empty" }
        val signatureFiles = inputs.map { SignatureFileFromInput(it) }
        val formatForLegacyFiles = parseLegacyFormat(options.legacyFormatSpecifier)
        val codebaseConfig = createCodebaseConfig(options.diagnosticHandler)
        return try {
            ApiFile.parseApi(
                signatureFiles,
                codebaseConfig = codebaseConfig,
                formatForLegacyFiles = formatForLegacyFiles,
            )
        } catch (e: ApiParseException) {
            throw SignatureParseException(e.message ?: "Failed to parse signature input", e)
        } catch (e: IOException) {
            throw SignatureParseException(e.message ?: "Failed to read signature input", e)
        }
    }

    @Throws(SignatureParseException::class)
    override fun streamClasses(
        inputs: List<SignatureInput>,
        options: SignatureStreamOptions,
    ): Stream<ApiClass> {
        require(inputs.isNotEmpty()) { "inputs must not be empty" }
        val legacyFormat = parseLegacyFormat(options.legacyFormatSpecifier)
        val iterator =
            KWaySignatureIterator(
                baseInputs = emptyList(),
                deltaInputs = inputs.toList(),
                isEnrichedDelta = false,
                shouldObserveBaseClass = null,
                baseClassObserver = null,
                options = options,
                legacyFormat = legacyFormat,
            )
        return toStream(iterator)
    }

    @Throws(SignatureParseException::class)
    override fun streamEnrichedDelta(
        baseInputs: List<SignatureInput>,
        deltaInputs: List<SignatureInput>,
        shouldObserveBaseClass: Predicate<ApiClassHeader>?,
        baseClassObserver: Consumer<ApiClass>?,
        options: SignatureStreamOptions,
    ): Stream<ApiClass> {
        require((shouldObserveBaseClass == null) == (baseClassObserver == null)) {
            "shouldObserveBaseClass and baseClassObserver must either both be null or both be non-null"
        }
        val legacyFormat = parseLegacyFormat(options.legacyFormatSpecifier)
        val iterator =
            KWaySignatureIterator(
                baseInputs = baseInputs.toList(),
                deltaInputs = deltaInputs.toList(),
                isEnrichedDelta = true,
                shouldObserveBaseClass = shouldObserveBaseClass,
                baseClassObserver = baseClassObserver,
                options = options,
                legacyFormat = legacyFormat,
            )
        return toStream(iterator)
    }

    /**
     * Parses an optional legacy [FileFormat] [specifier], wrapping errors in
     * [SignatureParseException].
     */
    @Throws(SignatureParseException::class)
    private fun parseLegacyFormat(specifier: String?): FileFormat? {
        if (specifier == null) {
            return null
        }
        return try {
            FileFormat.parseSpecifier(specifier)
        } catch (e: ApiParseException) {
            throw SignatureParseException(
                e.message ?: "Invalid legacy format specifier: '$specifier'",
                e,
            )
        }
    }

    /**
     * Wraps [iterator] in a sequential non-null [Stream] that closes [iterator] automatically on
     * EOF, iteration failure, or [Stream.close].
     */
    private fun toStream(iterator: KWaySignatureIterator): Stream<ApiClass> {
        val spliterator =
            object :
                Spliterators.AbstractSpliterator<ApiClass>(
                    Long.MAX_VALUE,
                    Spliterator.ORDERED or Spliterator.NONNULL or Spliterator.IMMUTABLE,
                ) {
                override fun tryAdvance(action: Consumer<in ApiClass>): Boolean =
                    try {
                        val next = iterator.nextOrNull()
                        if (next == null) {
                            iterator.close()
                            false
                        } else {
                            action.accept(next)
                            true
                        }
                    } catch (t: Throwable) {
                        iterator.close()
                        throw t
                    }

                override fun trySplit(): Spliterator<ApiClass>? = null
            }
        return StreamSupport.stream(spliterator, /* parallel= */ false).onClose { iterator.close() }
    }

    /**
     * [SignatureFile] adapter over [SignatureInput] that reads contents verbatim (without
     * [String.trimIndent]) and preserves the original [File] when available.
     */
    private class SignatureFileFromInput(
        /** Wrapped public [SignatureInput] backing this [SignatureFile]. */
        private val input: SignatureInput,
    ) : SignatureFile() {
        override val file: File = input.getFile() ?: File(input.filename)

        override fun readContents(): String =
            try {
                input.readContents()
            } catch (e: IOException) {
                throw SignatureParseException(
                    "Failed to read '${input.filename}': ${e.message ?: e}",
                    e
                )
            }

        override fun toString(): String = input.filename
    }
}

/**
 * Returns [DEFAULT_CODEBASE_CONFIG] when [diagnosticHandler] is `null`, or a [Codebase.Config]
 * forwarding recoverable reports to [diagnosticHandler].
 */
private fun createCodebaseConfig(
    diagnosticHandler: Consumer<ApiDiagnostic>?,
): Codebase.Config =
    if (diagnosticHandler == null) {
        DEFAULT_CODEBASE_CONFIG
    } else {
        Codebase.Config(reporter = DiagnosticHandlerReporter(diagnosticHandler))
    }

/** Silent non-throwing reporter used when no [SignatureParseOptions.diagnosticHandler] is set. */
private object NO_OP_REPORTER : BaseReporter() {
    override fun report(
        id: Issues.Issue,
        reportable: Reportable?,
        message: String,
        location: FileLocation,
        maximumSeverity: Severity,
    ): Boolean = false
}

/** Shared default [Codebase.Config] avoiding per-parse allocation on the silent path. */
private val DEFAULT_CODEBASE_CONFIG = Codebase.Config(reporter = NO_OP_REPORTER)

/** [AbstractBasicReporter] adapter emitting [ApiDiagnostic] values to [handler]. */
private class DiagnosticHandlerReporter(
    private val handler: Consumer<ApiDiagnostic>,
) : AbstractBasicReporter() {
    override fun handleReport(report: Report): Boolean {
        handler.accept(
            DefaultApiDiagnostic(
                issueName = report.issue.name,
                severity = report.issue.defaultLevel.toString(),
                message = report.message,
                filename = report.path?.toString(),
                line = report.line,
                characterPosition = report.charPosition,
                formattedMessage = report.format(),
            )
        )
        return true
    }
}

/** Immutable [ApiDiagnostic] snapshot populated from an [AbstractBasicReporter] report. */
private class DefaultApiDiagnostic(
    override val issueName: String,
    override val severity: String,
    override val message: String,
    override val filename: String?,
    override val line: Int,
    override val characterPosition: Int,
    override val formattedMessage: String,
) : ApiDiagnostic
