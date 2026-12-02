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

import com.android.tools.metalava.api.model.ApiCodebase
import com.android.tools.metalava.api.model.InternalMetalavaModelApi
import java.io.File
import java.util.ServiceLoader

/**
 * Entry point for parsing Metalava API signature files (`.txt`) into a read-only [ApiCodebase].
 *
 * Backed at runtime by a [SignatureReaderProvider] discovered via [ServiceLoader] (provided by
 * `:metalava-model-text`).
 */
class SignatureReader private constructor() {
    companion object {
        /**
         * Parses one or more signature [files] into a single [ApiCodebase].
         *
         * @throws IllegalArgumentException if [files] is empty.
         * @throws SignatureParseException if any file cannot be read or contains invalid syntax.
         */
        @JvmStatic
        @Throws(SignatureParseException::class)
        fun parseFiles(files: List<File>): ApiCodebase {
            require(files.isNotEmpty()) { "files must not be empty" }
            return parse(files.map(SignatureInput::fromFile))
        }

        /**
         * Parses a single [SignatureInput] into an [ApiCodebase].
         *
         * @throws SignatureParseException if [input] cannot be read or contains invalid syntax.
         */
        @JvmStatic
        @Throws(SignatureParseException::class)
        fun parse(input: SignatureInput): ApiCodebase = parse(listOf(input))

        /**
         * Parses one or more [SignatureInput]s into a single [ApiCodebase].
         *
         * @throws IllegalArgumentException if [inputs] is empty.
         * @throws SignatureParseException if any input cannot be read or contains invalid syntax.
         */
        @JvmStatic
        @Throws(SignatureParseException::class)
        fun parse(inputs: List<SignatureInput>): ApiCodebase {
            require(inputs.isNotEmpty()) { "inputs must not be empty" }
            return parseWithLoadedProvider(inputs)
        }

        @OptIn(InternalMetalavaModelApi::class)
        private fun parseWithLoadedProvider(inputs: List<SignatureInput>): ApiCodebase =
            loadProvider().parse(inputs)

        @OptIn(InternalMetalavaModelApi::class)
        private fun loadProvider(): SignatureReaderProvider {
            val ownLoader = SignatureReader::class.java.classLoader
            val ownProvider =
                ServiceLoader.load(SignatureReaderProvider::class.java, ownLoader).firstOrNull()
            if (ownProvider != null) {
                return ownProvider
            }

            // Fall back to the thread context classloader so isolated/plugin environments can
            // supply the runtime implementation separately from the API module's classloader.
            val contextLoader = Thread.currentThread().contextClassLoader
            if (contextLoader != null && contextLoader !== ownLoader) {
                val contextProvider =
                    ServiceLoader.load(SignatureReaderProvider::class.java, contextLoader)
                        .firstOrNull()
                if (contextProvider != null) {
                    return contextProvider
                }
            }

            throw IllegalStateException(
                "No SignatureReaderProvider found on the classpath. Ensure the Metalava " +
                    "signature reader runtime (metalava-model-text) is available at runtime."
            )
        }
    }
}
