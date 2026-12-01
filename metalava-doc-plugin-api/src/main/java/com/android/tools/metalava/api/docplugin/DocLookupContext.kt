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

import com.android.tools.metalava.api.model.ApiClass
import com.android.tools.metalava.api.model.ApiItem
import com.android.tools.metalava.api.model.ApiType

/**
 * Per-invocation lookup and diagnostic context provided to [AnnotationDocSession.process].
 *
 * Implemented exclusively by Metalava. All [ApiItem] instances passed back to methods on this
 * interface must originate from the active Metalava invocation.
 */
interface DocLookupContext {
    /**
     * Looks up a class declared in the API sources being processed by its fully qualified name
     * (e.g., `"android.app.admin.DevicePolicyManager"`), or returns `null` if not present in the
     * source codebase.
     */
    fun findClass(qualifiedName: String): ApiClass?

    /**
     * Resolves a class by its erased fully qualified name, searching both the API sources and the
     * compile classpath (for example, `"android.Manifest.permission"` or
     * `"android.content.ContentProvider"`), or returns `null` if it cannot be resolved.
     */
    fun resolveClass(erasedName: String): ApiClass?

    /**
     * Resolves the declaration of [type] (when [type] represents a class or interface type) across
     * both the API sources and the compile classpath, or returns `null` if [type] is not a class
     * type or cannot be resolved.
     */
    fun resolveClass(type: ApiType): ApiClass?

    /**
     * Reports a plugin error diagnostic anchored to [target]'s source location and prefixed with
     * this plugin's [AnnotationDocPlugin.id]. Fails the Metalava invocation unless downgraded via
     * severity configuration.
     */
    fun reportError(target: ApiItem, message: String)

    /**
     * Reports a non-fatal plugin warning diagnostic anchored to [target]'s source location and
     * prefixed with this plugin's [AnnotationDocPlugin.id].
     */
    fun reportWarning(target: ApiItem, message: String)
}
