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

import com.android.tools.metalava.api.model.ApiCodebase
import com.android.tools.metalava.api.model.InternalMetalavaModelApi
import com.android.tools.metalava.api.reporter.ApiDiagnostic
import com.android.tools.metalava.api.signature.SignatureInput
import com.android.tools.metalava.api.signature.SignatureParseException
import com.android.tools.metalava.api.signature.SignatureParseOptions
import com.android.tools.metalava.api.signature.SignatureReaderProvider
import com.android.tools.metalava.model.Codebase
import com.android.tools.metalava.reporter.AbstractBasicReporter
import com.android.tools.metalava.reporter.BaseReporter
import com.android.tools.metalava.reporter.FileLocation
import com.android.tools.metalava.reporter.Issues
import com.android.tools.metalava.reporter.Reportable
import com.android.tools.metalava.reporter.Severity
import java.io.File
import java.io.IOException
import java.util.function.Consumer

/**
 * [SignatureReaderProvider] implementation backed by `:metalava-model-text`'s [ApiFile] parser.
 *
 * Registered via
 * `META-INF/services/com.android.tools.metalava.api.signature.SignatureReaderProvider` for
 * automatic `ServiceLoader` discovery by
 * [com.android.tools.metalava.api.signature.SignatureReader]. Streaming operations are provided
 * separately by [TextSignatureStreamProvider].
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
 * Creates a fresh [Codebase.Config] per parse using [NO_OP_REPORTER] when [diagnosticHandler] is
 * `null`, or a [DiagnosticHandlerReporter] forwarding recoverable reports to [diagnosticHandler].
 *
 * Always allocates a new [Codebase.Config] so each parsed codebase gets its own
 * [com.android.tools.metalava.model.AnnotationManager] rather than sharing an unsynchronized cache
 * that retains parsed codebases across parses.
 */
private fun createCodebaseConfig(
    diagnosticHandler: Consumer<ApiDiagnostic>?,
): Codebase.Config =
    Codebase.Config(
        reporter =
            if (diagnosticHandler == null) {
                NO_OP_REPORTER
            } else {
                DiagnosticHandlerReporter(diagnosticHandler)
            }
    )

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
