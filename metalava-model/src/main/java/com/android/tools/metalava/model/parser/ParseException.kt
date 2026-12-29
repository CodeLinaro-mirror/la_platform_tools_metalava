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
package com.android.tools.metalava.model.parser

import com.android.tools.metalava.reporter.FileLocation

open class ParseException(
    message: String,
    location: FileLocation? = null,
) : Exception(message) {
    /** Detached source location for this parse error, if known. */
    val location: FileLocation? = location?.detached()

    override val message: String
        get() {
            return buildString {
                location?.appendTo(this)
                if (isNotEmpty()) {
                    append(": ")
                }
                append(super.message)
            }
        }
}
