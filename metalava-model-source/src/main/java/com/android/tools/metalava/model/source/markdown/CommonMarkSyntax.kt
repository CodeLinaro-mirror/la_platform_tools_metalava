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

package com.android.tools.metalava.model.source.markdown

/**
 * Find the exclusive end offset of the line containing [from] in [text] (stopping at `\n`, `\r`, or
 * [limit]).
 */
internal fun findLineEnd(text: String, from: Int, limit: Int = text.length): Int {
    var i = from
    while (i < limit && text[i] != '\n' && text[i] != '\r') {
        i++
    }
    return i
}
