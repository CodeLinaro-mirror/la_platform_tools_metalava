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

package com.android.tools.metalava.api.signature

import com.android.tools.metalava.api.model.InternalMetalavaModelApi
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Input source representing a single API signature document passed to [SignatureReader].
 *
 * Construct instances using [fromFile], [fromText], or [fromStream].
 */
class SignatureInput
private constructor(
    /** Display filename used in diagnostics and error messages. */
    val filename: String,
    private val backingFile: File?,
    private val textContents: String?,
    private val streamSource: InputStream?,
) {
    private val streamConsumed = AtomicBoolean(false)

    /**
     * Returns the backing [File] when constructed via [fromFile], or `null` for text/stream inputs.
     *
     * Exposed as a method rather than a Kotlin property because Kotlin forbids `@RequiresOptIn`
     * markers on property getters (`@get:`), ensuring `@InternalMetalavaModelApi` is emitted on the
     * JVM method for Java callers as well.
     */
    @InternalMetalavaModelApi fun getFile(): File? = backingFile

    /**
     * Reads the full UTF-8 signature text from this input.
     *
     * For [fromStream] inputs, callers remain responsible for closing the supplied [InputStream],
     * and reading more than once throws [IllegalStateException].
     */
    @InternalMetalavaModelApi
    @Throws(IOException::class)
    fun readContents(): String =
        when {
            backingFile != null -> backingFile.readText(Charsets.UTF_8)
            textContents != null -> textContents
            streamSource != null -> {
                check(streamConsumed.compareAndSet(false, true)) {
                    "Stream-backed SignatureInput '$filename' has already been read"
                }
                streamSource.bufferedReader(Charsets.UTF_8).readText()
            }
            else -> error("Invalid SignatureInput state for '$filename'")
        }

    override fun toString(): String = "SignatureInput($filename)"

    companion object {
        /** Creates a [SignatureInput] backed by [file]. */
        @Suppress("StreamFiles")
        @JvmStatic
        fun fromFile(file: File): SignatureInput =
            SignatureInput(
                filename = file.path,
                backingFile = file,
                textContents = null,
                streamSource = null,
            )

        /** Creates a [SignatureInput] from in-memory signature [contents] named [filename]. */
        @JvmStatic
        fun fromText(filename: String, contents: String): SignatureInput =
            SignatureInput(
                filename = filename,
                backingFile = null,
                textContents = contents,
                streamSource = null,
            )

        /**
         * Creates a [SignatureInput] backed by UTF-8 bytes read lazily from [inputStream] during
         * [SignatureReader.parse], identified in diagnostics as [filename].
         *
         * The resulting input is single-use (attempting to parse or read it more than once throws
         * [IllegalStateException]). [inputStream] must remain open until parsing completes, and
         * callers remain responsible for closing it afterwards.
         */
        @JvmStatic
        fun fromStream(filename: String, inputStream: InputStream): SignatureInput =
            SignatureInput(
                filename = filename,
                backingFile = null,
                textContents = null,
                streamSource = inputStream,
            )
    }
}
