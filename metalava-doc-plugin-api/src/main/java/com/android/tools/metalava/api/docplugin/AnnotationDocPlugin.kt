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

import com.android.tools.metalava.api.reporter.ApiIssueProvider

/** ServiceLoader entry point for an annotation-to-documentation plugin. */
interface AnnotationDocPlugin {
    /**
     * Stable unique identifier, e.g. `"android.devicepolicy"` or `"android.car.property"`.
     *
     * Must be non-empty and must not contain `:`, `=`, or whitespace, because CLI options use the
     * syntax `--doc-plugin-option <id>:<key>=<value>`.
     */
    val id: String

    /** Fully-qualified annotation names handled by this plugin (enables O(1) dispatch). */
    val supportedAnnotations: Set<String>

    /**
     * SPI version required by this plugin.
     *
     * Implementations must return [DocPluginSpi.SPI_VERSION] directly (for example, `override val
     * spiVersion: Int = DocPluginSpi.SPI_VERSION` in Kotlin or `return DocPluginSpi.SPI_VERSION;`
     * in Java) so the compile-time constant is inlined into the plugin's own bytecode for fail-fast
     * version checks against both older and newer Metalava hosts.
     */
    val spiVersion: Int

    /**
     * Optional [ApiIssueProvider] declaring custom diagnostic issues owned by this plugin, or
     * `null` if this plugin only reports diagnostics via [DocLookupContext.reportError] and
     * [DocLookupContext.reportWarning].
     *
     * Invoked once during plugin loading before CLI issue severity flags, XML issue configurations,
     * and baselines are resolved. Implementations must return a deterministic provider without
     * relying on [createSession] having run.
     */
    val issueProvider: ApiIssueProvider?
        get() = null

    /** Create a per-invocation session initialized with plugin-specific options. */
    fun createSession(context: DocPluginInitContext): AnnotationDocSession
}
