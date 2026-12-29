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

import com.android.tools.metalava.cli.common.cliError
import java.io.File
import java.util.ServiceLoader

/**
 * Internal SPI for loading external Metalava plugin implementations from JAR files.
 *
 * Discovered via [ServiceLoader] so builds that disallow dynamic `URLClassLoader` creation can omit
 * `UrlPluginLoader` (and its `META-INF/services` descriptor) without patching callers.
 * Implementations must expose a public no-arg constructor and be safe for repeated and concurrent
 * [load] calls, as a single discovered provider instance is cached for the lifetime of the JVM.
 *
 * Implementations enforce API-surface and dependency isolation via [PluginApiPolicy], NOT execution
 * sandboxing. Callers must only supply trusted plugin JAR paths.
 */
interface PluginLoader {
    /**
     * Loads all [serviceClass] providers from [pluginJars] in declared order, applying [apiPolicy]
     * isolation and invoking [validate] on each discovered instance.
     *
     * Implementations must close any resources opened during a failed call before rethrowing.
     */
    fun <T : Any> load(
        serviceClass: Class<T>,
        pluginJars: List<File>,
        apiPolicy: PluginApiPolicy,
        pluginKindDescription: String,
        validate: (plugin: T, sourceDescription: String) -> Unit,
    ): LoadedPlugins<T>

    companion object {
        private val defaultLoader: PluginLoader? by lazy {
            resolveSingleLoader(
                ServiceLoader.load(
                    PluginLoader::class.java,
                    PluginLoader::class.java.classLoader,
                )
            )
        }

        /**
         * Returns `true` if a [PluginLoader] service provider is available on the classpath.
         *
         * Throws [IllegalStateException] if more than one provider is registered, or
         * [java.util.ServiceConfigurationError] if a registered
         * `META-INF/services/com.android.tools.metalava.plugin.PluginLoader` entry cannot be
         * instantiated (for example, if `UrlPluginLoader.kt` is excluded without removing its
         * service descriptor).
         */
        val isSupported: Boolean
            get() = defaultLoader != null

        /**
         * Loads plugins using the default discovered [PluginLoader].
         *
         * Returns [LoadedPlugins.empty] immediately when [pluginJars] is empty without touching
         * [ServiceLoader], avoiding eager provider initialization on normal runs.
         */
        fun <T : Any> load(
            serviceClass: Class<T>,
            pluginJars: List<File>,
            apiPolicy: PluginApiPolicy,
            pluginKindDescription: String,
            validate: (plugin: T, sourceDescription: String) -> Unit,
        ): LoadedPlugins<T> {
            require(pluginKindDescription.isNotBlank()) {
                "pluginKindDescription must not be blank"
            }
            if (pluginJars.isEmpty()) return LoadedPlugins.empty()
            return loadWith(
                loader = defaultLoader,
                serviceClass = serviceClass,
                pluginJars = pluginJars,
                apiPolicy = apiPolicy,
                pluginKindDescription = pluginKindDescription,
                validate = validate,
            )
        }

        /**
         * Returns the single provider from [providers], `null` if empty, or throws
         * [IllegalStateException] if multiple providers are registered.
         */
        internal fun resolveSingleLoader(providers: Iterable<PluginLoader>): PluginLoader? {
            val list = providers.toList()
            return when (list.size) {
                0 -> null
                1 -> list.single()
                else ->
                    throw IllegalStateException(
                        "Expected at most one PluginLoader implementation, found: " +
                            list.joinToString { it.javaClass.name }
                    )
            }
        }

        /** Internal overload allowing tests to inject `null` or a fake [PluginLoader]. */
        internal fun <T : Any> loadWith(
            loader: PluginLoader?,
            serviceClass: Class<T>,
            pluginJars: List<File>,
            apiPolicy: PluginApiPolicy,
            pluginKindDescription: String,
            validate: (plugin: T, sourceDescription: String) -> Unit,
        ): LoadedPlugins<T> {
            require(pluginKindDescription.isNotBlank()) {
                "pluginKindDescription must not be blank"
            }
            if (pluginJars.isEmpty()) return LoadedPlugins.empty()
            val activeLoader =
                loader
                    ?: cliError(
                        "Loading external $pluginKindDescription JARs is not supported in this " +
                            "build of Metalava."
                    )
            return activeLoader.load(
                serviceClass = serviceClass,
                pluginJars = pluginJars,
                apiPolicy = apiPolicy,
                pluginKindDescription = pluginKindDescription,
                validate = validate,
            )
        }
    }
}
