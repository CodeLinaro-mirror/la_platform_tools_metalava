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

package com.android.tools.metalava.api.docplugin

import com.android.tools.metalava.api.model.ApiItem

/**
 * Target location within an [ApiItem]'s documentation where generated fragments are appended via
 * [DocOutputSink.append].
 */
enum class DocPlacement {
    /**
     * Appends to the target's primary description: the main Javadoc body for packages, classes,
     * fields, methods, and constructors, or the enclosing callable's `@param` block tag when the
     * target is an `ApiParameter`.
     */
    MAIN,

    /**
     * Appends to the `@return` block tag of an `ApiMethod`. Calling [DocOutputSink.append] with
     * [RETURN] on a non-method target reports a plugin error.
     */
    RETURN,
}

/**
 * Sink used by [AnnotationDocSession.process] to append generated HTML/Javadoc fragments to the
 * annotated target item.
 *
 * Implemented exclusively by Metalava. All emitted content subsequently passes through Metalava's
 * conditional-tag evaluation and Javadoc link validation.
 */
interface DocOutputSink {
    /** Appends [doc] to the target item's [DocPlacement.MAIN] documentation section. */
    fun append(doc: String) = append(doc, DocPlacement.MAIN)

    /**
     * Appends [doc] (HTML and inline Javadoc tags such as `{@link ...}`, `{@code ...}`, or inline
     * `{@if ...}`) to the target item at [placement].
     *
     * Block-level conditional tags (such as `@if (...) { :@see ... }`) are supported only when
     * appending to [DocPlacement.MAIN] on non-parameter, non-record-component items;
     * [DocPlacement.RETURN], `ApiParameter`, and record-component documentation accept inline
     * Javadoc content only.
     */
    fun append(doc: String, placement: DocPlacement)
}
