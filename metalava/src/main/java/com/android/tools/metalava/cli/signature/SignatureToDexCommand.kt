/*
 * Copyright (C) 2023 The Android Open Source Project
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

package com.android.tools.metalava.cli.signature

import com.android.tools.metalava.api.signature.AnnotationMode
import com.android.tools.metalava.api.signature.SignatureInput
import com.android.tools.metalava.api.signature.SignatureParseException
import com.android.tools.metalava.api.signature.SignatureReader
import com.android.tools.metalava.api.signature.SignatureStreamOptions
import com.android.tools.metalava.cli.common.MetalavaSubCommand
import com.android.tools.metalava.cli.common.cliError
import com.android.tools.metalava.cli.common.existingFile
import com.android.tools.metalava.cli.common.newFile
import com.android.tools.metalava.cli.common.tracer
import com.android.tools.metalava.trace
import com.github.ajalt.clikt.parameters.arguments.argument
import com.github.ajalt.clikt.parameters.arguments.multiple
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.options.required
import java.io.IOException

const val ARG_OUT = "--out"

class SignatureToDexCommand :
    MetalavaSubCommand(
        help =
            """
                Convert API signature files into a file containing a list of DEX signatures.

                Each input signature file must be sorted in canonical signature order.
            """
                .trimIndent(),
    ) {

    private val apiFiles by
        argument(
                name = "<api-file>",
                help = "API signature files to convert to DEX signatures.",
            )
            .existingFile()
            .multiple(required = true)

    private val outFile by
        option(
                ARG_OUT,
                help = "Output DEX signatures file.",
            )
            .newFile()
            .required()

    override fun run() {
        val options =
            SignatureStreamOptions.builder().setAnnotationMode(AnnotationMode.NONE).build()
        val inputs = apiFiles.map(SignatureInput::fromFile)

        tracer.trace("stream DEX API") {
            var createdOutput = false
            var completed = false
            try {
                SignatureReader.streamClasses(inputs, options).use { stream ->
                    outFile.bufferedWriter(Charsets.UTF_8).use { writer ->
                        createdOutput = true
                        val dexWriter = DexApiWriter(writer)
                        stream.forEach(dexWriter::writeClass)
                    }
                }
                completed = true
            } catch (ex: SignatureParseException) {
                cliError("Unable to parse signature file: ${ex.message}")
            } catch (ex: IOException) {
                val message =
                    if (createdOutput) "Failed to write file" else "Cannot open file for write"
                cliError("$message: $outFile (${ex.message})")
            } finally {
                if (createdOutput && !completed) {
                    outFile.delete()
                }
            }
        }
    }
}
