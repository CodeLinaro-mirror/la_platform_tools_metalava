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

import java.io.File

/**
 * Initialization context passed to [AnnotationDocPlugin.createSession] once per Metalava
 * invocation.
 *
 * Provides access to plugin-scoped options configured via `--doc-plugin-option <id>:<key>=<value>`
 * or XML `<documentation><plugin>` configuration. Implemented exclusively by Metalava.
 */
interface DocPluginInitContext {
    /**
     * Returns the string option value configured for [key] under this plugin's
     * [AnnotationDocPlugin.id], or `null` if the option was not supplied.
     */
    fun stringOption(key: String): String?

    /**
     * Returns the [File] configured for [key] under this plugin's [AnnotationDocPlugin.id], or
     * `null` if the option was not supplied or is invalid.
     *
     * Reports a configuration error and returns `null` if the option is present but does not point
     * to a readable file. Callers with a required file option should check `stringOption(key) ==
     * null` before calling [reportConfigError] to avoid emitting a duplicate "missing option" error
     * when an invalid path was supplied.
     */
    fun fileOption(key: String): File?

    /**
     * Returns `true` if at least one `AndroidManifest.xml` file was configured via `--manifest`.
     *
     * Plugins that require manifest permission metadata can check this during
     * [AnnotationDocPlugin.createSession] and call [reportConfigError] once rather than failing
     * repeatedly for each annotated item.
     */
    fun hasManifest(): Boolean

    /**
     * Reports a fatal plugin configuration or initialization error (for example, a missing required
     * option or malformed input file), causing the invocation to fail before documentation
     * enhancement proceeds.
     */
    fun reportConfigError(message: String)
}
