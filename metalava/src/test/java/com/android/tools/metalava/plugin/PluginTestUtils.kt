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

package com.android.tools.metalava.plugin

import org.junit.Assert.fail
import org.junit.Assume.assumeTrue

/**
 * Environment variable set by builds that intentionally omit `UrlPluginLoader` so JAR-loading tests
 * skip via JUnit assumption instead of failing.
 */
internal const val ALLOW_MISSING_PLUGIN_LOADER_ENV = "METALAVA_ALLOW_MISSING_PLUGIN_LOADER"

/**
 * Asserts that an external [PluginLoader] provider is available in this test environment.
 *
 * When running in a build that intentionally omits `UrlPluginLoader` (signaled by setting
 * `METALAVA_ALLOW_MISSING_PLUGIN_LOADER=true`), skips the calling test via JUnit assumption instead
 * of failing. In all other builds (such as Gradle and Soong), a missing provider fails immediately
 * so a broken `META-INF/services` registration cannot silently skip coverage.
 */
internal fun requirePluginLoadingSupported() {
    checkPluginLoadingSupported(
        isSupported = PluginLoader.isSupported,
        allowMissing = System.getenv(ALLOW_MISSING_PLUGIN_LOADER_ENV) == "true",
    )
}

/**
 * Evaluates the [requirePluginLoadingSupported] policy for explicit [isSupported] and
 * [allowMissing] flags so all branches can be unit-tested directly.
 */
internal fun checkPluginLoadingSupported(
    isSupported: Boolean,
    allowMissing: Boolean,
) {
    if (!isSupported) {
        assumeTrue("External plugin loading is disabled in this build", !allowMissing)
        fail(
            "No PluginLoader service provider was found on the classpath. " +
                "Verify META-INF/services/${PluginLoader::class.java.name} is packaged."
        )
    }
}
