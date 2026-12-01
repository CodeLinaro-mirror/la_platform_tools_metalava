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

package com.android.tools.metalava.doc

import com.android.tools.metalava.api.docplugin.AnnotationDocPlugin
import com.android.tools.metalava.api.docplugin.DocPluginSpi
import com.android.tools.metalava.cli.common.MetalavaCliException
import com.android.tools.metalava.cli.common.cliError
import java.io.File
import java.net.URLClassLoader
import java.util.ServiceConfigurationError
import java.util.ServiceLoader

/**
 * Parent-delegating [ClassLoader] filter that exposes ONLY JDK platform classes, Kotlin stdlib,
 * JetBrains nullability annotations, and Metalava's public API packages
 * (`com.android.tools.metalava.api.model.*` including subpackages, and
 * `com.android.tools.metalava.api.docplugin` excluding subpackages) to external documentation
 * plugins.
 *
 * Internal `com.android.tools.metalava.*` classes and Metalava's third-party dependencies are
 * hidden so plugins cannot rely on internal APIs and can freely bundle their own dependencies
 * without colliding with Metalava or other plugins.
 */
private class PluginApiFilteringClassLoader(
    private val hostLoader: ClassLoader,
) : ClassLoader(getPlatformClassLoader()) {

    override fun loadClass(name: String, resolve: Boolean): Class<*> {
        if (isAllowedHostPackage(name)) {
            val loaded = hostLoader.loadClass(name)
            if (resolve) {
                resolveClass(loaded)
            }
            return loaded
        }

        // Delegate non-API classes to PlatformClassLoader (JDK/platform modules only) and guard
        // against any unexpected host AppClassLoader resolution.
        val loaded = super.loadClass(name, resolve)
        val loader = loaded.classLoader
        if (loader != null && loader !== parent) {
            throw ClassNotFoundException(name)
        }
        return loaded
    }

    private fun isAllowedHostPackage(name: String): Boolean =
        name.startsWith("com.android.tools.metalava.api.model.") ||
            name.substringBeforeLast('.') == "com.android.tools.metalava.api.docplugin" ||
            name.startsWith("kotlin.") ||
            name.startsWith("org.jetbrains.annotations.")
}

/**
 * Set of loaded [AnnotationDocPlugin] instances together with the isolated [URLClassLoader]s that
 * own their bytecode.
 *
 * Call [close] deterministically after all plugin sessions have been closed so JAR file handles are
 * released.
 */
internal class LoadedDocPlugins(
    /** Discovered plugins in declared load order. */
    val plugins: List<AnnotationDocPlugin>,
    private val classLoaders: List<URLClassLoader>,
) : AutoCloseable {
    override fun close() {
        var firstError: Throwable? = null
        for (loader in classLoaders) {
            try {
                loader.close()
            } catch (t: Throwable) {
                if (firstError == null) {
                    firstError = t
                } else {
                    firstError.addSuppressed(t)
                }
            }
        }
        if (firstError != null) {
            throw firstError
        }
    }
}

/**
 * Discovers, validates, and loads external [AnnotationDocPlugin] JARs in isolated per-JAR
 * [URLClassLoader]s.
 */
internal object DocPluginLoader {
    /**
     * Loads all [AnnotationDocPlugin] service providers from [pluginJars] in declared order.
     *
     * Each JAR is loaded in its own [URLClassLoader] backed by [PluginApiFilteringClassLoader]. If
     * any JAR is missing, declares no providers, or provides a plugin with an invalid/duplicate ID
     * or incompatible [AnnotationDocPlugin.spiVersion], any already-opened class loaders are closed
     * and a [MetalavaCliException] is thrown.
     */
    fun load(pluginJars: List<File>): LoadedDocPlugins {
        if (pluginJars.isEmpty()) {
            return LoadedDocPlugins(emptyList(), emptyList())
        }

        val apiParent = PluginApiFilteringClassLoader(AnnotationDocPlugin::class.java.classLoader)
        val loaders = mutableListOf<URLClassLoader>()
        val seenIds = mutableSetOf<String>()
        val loaded = mutableListOf<AnnotationDocPlugin>()

        try {
            for (jar in pluginJars) {
                if (!jar.isFile || !jar.canRead()) {
                    cliError("Doc plugin JAR does not exist or is not readable: $jar")
                }

                val loader = URLClassLoader(arrayOf(jar.toURI().toURL()), apiParent)
                loaders.add(loader)

                val discovered =
                    try {
                        ServiceLoader.load(AnnotationDocPlugin::class.java, loader).toList()
                    } catch (e: ServiceConfigurationError) {
                        throw MetalavaCliException(
                            stderr = "Failed to load doc plugin from $jar: ${e.message}",
                            cause = e,
                        )
                    }

                if (discovered.isEmpty()) {
                    cliError(
                        "Doc plugin JAR $jar declares no " +
                            "META-INF/services/${AnnotationDocPlugin::class.java.name} providers."
                    )
                }

                for (plugin in discovered) {
                    validatePlugin(plugin, seenIds, sourceDescription = jar.toString())
                    loaded.add(plugin)
                }
            }
            return LoadedDocPlugins(loaded, loaders)
        } catch (t: Throwable) {
            for (loader in loaders) {
                try {
                    loader.close()
                } catch (suppressed: Throwable) {
                    t.addSuppressed(suppressed)
                }
            }
            throw t
        }
    }

    /**
     * Validates a single [plugin]'s ID syntax, uniqueness against [seenIds], and SPI version
     * compatibility against [DocPluginSpi.SPI_VERSION].
     */
    fun validatePlugin(
        plugin: AnnotationDocPlugin,
        seenIds: MutableSet<String>,
        sourceDescription: String,
    ) {
        // Read as nullable because external plugins may be implemented in Java and return `null`
        // from `getId()` without a Kotlin null check at the call site.
        val id: String? = plugin.id
        if (id.isNullOrEmpty() || id.any { it == ':' || it == '=' || it.isWhitespace() }) {
            cliError(
                "Invalid doc plugin id '$id' loaded from $sourceDescription: plugin id must be " +
                    "non-empty and must not contain ':', '=', or whitespace."
            )
        }

        val spiVersion = plugin.spiVersion
        if (spiVersion != DocPluginSpi.SPI_VERSION) {
            cliError(
                "Doc plugin '$id' from $sourceDescription targets SPI version $spiVersion, " +
                    "but Metalava requires SPI version ${DocPluginSpi.SPI_VERSION}."
            )
        }

        if (!seenIds.add(id)) {
            cliError("Duplicate doc plugin id '$id' loaded from $sourceDescription.")
        }
    }
}
