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

/**
 * Internal `ServiceLoader` provider interface backing eager [SignatureReader.parse] and
 * [SignatureReader.parseFiles] operations.
 *
 * Streaming operations are backed separately by [SignatureStreamProvider]. Implemented by
 * `:metalava-model-text` and discovered automatically at runtime. External callers should use
 * [SignatureReader] directly rather than implementing or invoking this interface.
 */
@InternalMetalavaModelApi
interface SignatureReaderProvider {
    /**
     * Parses one or more signature [inputs] into a read-only [ApiCodebase] using
     * [SignatureParseOptions.DEFAULT].
     */
    @Throws(SignatureParseException::class)
    fun parse(inputs: List<SignatureInput>): ApiCodebase =
        parse(inputs, SignatureParseOptions.DEFAULT)

    /** Parses one or more signature [inputs] into a read-only [ApiCodebase] using [options]. */
    @Throws(SignatureParseException::class)
    fun parse(
        inputs: List<SignatureInput>,
        options: SignatureParseOptions,
    ): ApiCodebase
}
