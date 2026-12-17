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

package com.android.tools.metalava.api.docplugin.testing

import com.android.tools.metalava.api.reporter.ApiDiagnostic

/**
 * Result of executing Metalava's real `DocAnalyzer` + doc stub writer via [DocPluginTestFixture].
 */
data class DocPluginTestResult(
    /** Generated documentation stub files keyed by relative path (e.g. `"test/pkg/Foo.java"`). */
    val stubs: Map<String, String>,
    /** Formatted Metalava issues reported during the invocation. */
    val issues: List<String>,
    /** Standard output captured from Metalava. */
    val stdout: String,
    /** Standard error captured from Metalava. */
    val stderr: String,
    /** Process-equivalent exit code returned by Metalava (`0` on success). */
    val exitCode: Int,
    /** Structured Metalava diagnostics reported during the invocation. */
    val diagnostics: List<ApiDiagnostic> = emptyList(),
) {
    /**
     * Returns the generated documentation stub for [qualifiedClassName] (e.g. `"test.pkg.Foo"`), or
     * `null` if no stub file was generated for that class.
     */
    fun stubFor(qualifiedClassName: String): String? =
        stubs["${qualifiedClassName.replace('.', '/')}.java"]
}
