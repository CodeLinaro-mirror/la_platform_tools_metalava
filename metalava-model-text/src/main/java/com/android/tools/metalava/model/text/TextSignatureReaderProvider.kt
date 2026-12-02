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
import com.android.tools.metalava.api.signature.SignatureInput
import com.android.tools.metalava.api.signature.SignatureParseException
import com.android.tools.metalava.api.signature.SignatureReaderProvider
import java.io.File
import java.io.IOException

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
    override fun parse(inputs: List<SignatureInput>): ApiCodebase {
        require(inputs.isNotEmpty()) { "inputs must not be empty" }
        val signatureFiles = inputs.map { SignatureFileFromInput(it) }
        return try {
            ApiFile.parseApi(signatureFiles)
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
