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

import com.android.tools.metalava.api.reporter.ApiFileLocation

/** Checked exception thrown when parsing an API signature file fails. */
class SignatureParseException : Exception {
    /** Source or signature file location where the parse error occurred, or `null` if unknown. */
    val fileLocation: ApiFileLocation?

    /** Creates an exception with the given diagnostic [message]. */
    constructor(message: String) : this(message, cause = null, fileLocation = null)

    /** Creates an exception with the given diagnostic [message] and underlying [cause]. */
    constructor(message: String, cause: Throwable?) : this(message, cause, fileLocation = null)

    /**
     * Creates an exception with the given diagnostic [message], optional [cause], and optional
     * structured [fileLocation].
     */
    constructor(
        message: String,
        cause: Throwable?,
        fileLocation: ApiFileLocation?,
    ) : super(message, cause) {
        this.fileLocation = fileLocation
    }
}
