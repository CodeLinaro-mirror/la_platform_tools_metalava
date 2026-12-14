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
import com.android.tools.metalava.plugin.LoadedPlugins
import com.android.tools.metalava.plugin.PluginApiPolicy
import com.android.tools.metalava.plugin.PluginLoader
import java.io.File

/**
 * Discovers, validates, and loads external [AnnotationDocPlugin] JARs via the shared [PluginLoader]
 * SPI.
 */
internal object DocPluginLoader {
    /**
     * API visibility policy exposing ONLY `com.android.tools.metalava.api.docplugin` (excluding
     * subpackages), `com.android.tools.metalava.api.model.*` (including subpackages),
     * `com.android.tools.metalava.api.reporter.*` (including subpackages), and the standard Kotlin
     * runtime prefixes to external documentation plugins.
     */
    private val DOC_PLUGIN_API_POLICY =
        PluginApiPolicy(
            exactPackages = setOf("com.android.tools.metalava.api.docplugin"),
            packagePrefixes =
                setOf(
                    "com.android.tools.metalava.api.model.",
                    "com.android.tools.metalava.api.reporter.",
                ) + PluginApiPolicy.KOTLIN_RUNTIME_PREFIXES,
        )

    /**
     * Loads all [AnnotationDocPlugin] service providers from [pluginJars] in declared order.
     *
     * Delegates JAR validation, isolation, and `ServiceLoader` discovery to [PluginLoader]. If
     * external plugin loading is unavailable in this build, or if any JAR is missing, invalid,
     * declares no providers, or provides a plugin with an invalid/duplicate ID or incompatible
     * [AnnotationDocPlugin.spiVersion], any already-opened loaders are closed and a
     * [MetalavaCliException] is thrown.
     */
    fun load(pluginJars: List<File>): LoadedPlugins<AnnotationDocPlugin> {
        val seenIds = mutableSetOf<String>()
        return PluginLoader.load(
            serviceClass = AnnotationDocPlugin::class.java,
            pluginJars = pluginJars,
            apiPolicy = DOC_PLUGIN_API_POLICY,
            pluginKindDescription = "doc plugin",
        ) { plugin, sourceDescription ->
            validatePlugin(plugin, seenIds, sourceDescription)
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
