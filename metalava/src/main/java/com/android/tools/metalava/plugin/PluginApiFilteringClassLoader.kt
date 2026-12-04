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

/**
 * Parent-delegating [ClassLoader] filter that exposes ONLY JDK platform classes and the host
 * classes permitted by [apiPolicy] to external plugins.
 *
 * Internal `com.android.tools.metalava.*` classes and Metalava's third-party dependencies are
 * hidden so plugins cannot rely on internal APIs and can freely bundle their own dependencies
 * without colliding with Metalava or other plugins. Because the parent is [getPlatformClassLoader]
 * rather than [hostLoader], host resources (such as `version.properties` and host
 * `META-INF/services/` descriptors) are also not exposed.
 *
 * Package filtering enforces API-surface and dependency isolation; it is NOT a security sandbox.
 */
internal class PluginApiFilteringClassLoader(
    private val hostLoader: ClassLoader,
    private val apiPolicy: PluginApiPolicy,
) : ClassLoader(getPlatformClassLoader()) {

    override fun loadClass(name: String, resolve: Boolean): Class<*> {
        if (apiPolicy.isAllowedHostClass(name)) {
            val loaded = hostLoader.loadClass(name)
            if (resolve) {
                resolveClass(loaded)
            }
            return loaded
        }

        // Delegate non-API classes to PlatformClassLoader (JDK/platform modules only) and guard
        // against any named boot-layer modules owned by AppClassLoader (such as jdk.compiler or
        // --module-path test modules) before resolving.
        val loaded = super.loadClass(name, false)
        val loader = loaded.classLoader
        if (loader != null && loader !== parent) {
            throw ClassNotFoundException(name)
        }
        if (resolve) {
            resolveClass(loaded)
        }
        return loaded
    }

    companion object {
        init {
            registerAsParallelCapable()
        }
    }
}
