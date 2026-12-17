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

import com.android.tools.metalava.api.model.ApiAnnotation
import com.android.tools.metalava.api.model.ApiItem

/**
 * Per-invocation processing session created by [AnnotationDocPlugin.createSession].
 *
 * A single session instance is reused across all matching annotations encountered during a
 * documentation-enhancement run (allowing the plugin to cache parsed external data such as XML
 * metadata or compiled templates). Metalava invokes [close] deterministically once documentation
 * enhancement finishes, even if errors were reported.
 */
interface AnnotationDocSession : AutoCloseable {
    /**
     * Inspects [annotation] applied to [target] (an API package, class, member, or parameter) and
     * emits any generated documentation through [sink].
     *
     * Use [context] for codebase/classpath class lookups, typed annotation binding, surface-aware
     * Javadoc linking, feature-flag queries, conditional Javadoc formatting, and diagnostic
     * reporting.
     */
    fun process(
        annotation: ApiAnnotation,
        target: ApiItem,
        context: DocLookupContext,
        sink: DocOutputSink,
    )

    /** Releases any resources held by this session after documentation enhancement ends. */
    override fun close() {}
}
