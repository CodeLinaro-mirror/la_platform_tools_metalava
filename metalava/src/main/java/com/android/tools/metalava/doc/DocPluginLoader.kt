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
import com.android.tools.metalava.api.reporter.ApiIssue
import com.android.tools.metalava.cli.common.MetalavaCliException
import com.android.tools.metalava.cli.common.cliError
import com.android.tools.metalava.plugin.LoadedPlugins
import com.android.tools.metalava.plugin.PluginApiPolicy
import com.android.tools.metalava.plugin.PluginLoader
import com.android.tools.metalava.reporter.ApiIssueProviderAdapter
import com.android.tools.metalava.reporter.Issues
import java.io.File

/**
 * Validated [AnnotationDocPlugin] instances and their adapted custom issue providers loaded once
 * per Metalava invocation before CLI issue severity options and baselines are resolved.
 *
 * Closing this holder releases the underlying JAR [LoadedPlugins] class loaders.
 */
internal class LoadedDocPlugins
private constructor(
    private val loadedJars: LoadedPlugins<AnnotationDocPlugin>,
    /** All validated plugins (from JARs followed by in-process test plugins) in declared order. */
    val plugins: List<AnnotationDocPlugin>,
    /** Adapted internal issue providers contributed by plugins declaring an `issueProvider`. */
    val adaptedProviders: List<ApiIssueProviderAdapter>,
    /** Per-plugin lookup from each plugin's declared [ApiIssue]s to internal [Issues.Issue]s. */
    val issuesByPluginId: Map<String, Map<ApiIssue, Issues.Issue>>,
) : AutoCloseable {
    override fun close() {
        loadedJars.close()
    }

    companion object {
        val EMPTY =
            LoadedDocPlugins(
                loadedJars = LoadedPlugins.empty(),
                plugins = emptyList(),
                adaptedProviders = emptyList(),
                issuesByPluginId = emptyMap(),
            )

        internal fun create(
            loadedJars: LoadedPlugins<AnnotationDocPlugin>,
            plugins: List<AnnotationDocPlugin>,
            adaptedProviders: List<ApiIssueProviderAdapter>,
            issuesByPluginId: Map<String, Map<ApiIssue, Issues.Issue>>,
        ): LoadedDocPlugins =
            LoadedDocPlugins(
                loadedJars = loadedJars,
                plugins = plugins,
                adaptedProviders = adaptedProviders,
                issuesByPluginId = issuesByPluginId,
            )
    }
}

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
     * Loads all plugins from [pluginJars], validates them together with [extraPlugins], and adapts
     * any non-null [AnnotationDocPlugin.issueProvider] into an [ApiIssueProviderAdapter].
     *
     * If any validation or adaptation error occurs, all opened JAR class loaders are closed before
     * rethrowing.
     */
    fun loadAll(
        pluginJars: List<File>,
        extraPlugins: List<AnnotationDocPlugin> = emptyList(),
        jarLoader: (List<File>) -> LoadedPlugins<AnnotationDocPlugin> = ::load,
    ): LoadedDocPlugins {
        if (pluginJars.isEmpty() && extraPlugins.isEmpty()) {
            return LoadedDocPlugins.EMPTY
        }

        val loadedJars = jarLoader(pluginJars)
        try {
            val seenIds = loadedJars.plugins.mapTo(mutableSetOf()) { it.id }
            for (extraPlugin in extraPlugins) {
                validatePlugin(
                    plugin = extraPlugin,
                    seenIds = seenIds,
                    sourceDescription = extraPlugin.javaClass.name,
                )
            }

            val allPlugins = loadedJars.plugins + extraPlugins
            val adaptedProviders = mutableListOf<ApiIssueProviderAdapter>()
            val issuesByPluginId = linkedMapOf<String, Map<ApiIssue, Issues.Issue>>()

            for (plugin in allPlugins) {
                val apiIssueProvider =
                    try {
                        plugin.issueProvider
                    } catch (e: RuntimeException) {
                        if (e !is IllegalArgumentException && e !is IllegalStateException) throw e
                        val detail = e.message
                        val message =
                            if (detail == null) {
                                "Invalid issueProvider returned by doc plugin '${plugin.id}'."
                            } else {
                                "Invalid issueProvider returned by doc plugin '${plugin.id}': " +
                                    detail
                            }
                        throw MetalavaCliException(stderr = message, cause = e)
                    } ?: continue
                val adapter =
                    try {
                        ApiIssueProviderAdapter(plugin.id, apiIssueProvider)
                    } catch (e: RuntimeException) {
                        if (e !is IllegalArgumentException && e !is IllegalStateException) throw e
                        val detail = e.message
                        val message =
                            when {
                                detail == null ->
                                    "Invalid issueProvider returned by doc plugin '${plugin.id}'."
                                detail.startsWith("Plugin '${plugin.id}'") -> detail
                                else ->
                                    "Invalid issueProvider returned by doc plugin '${plugin.id}':" +
                                        " $detail"
                            }
                        throw MetalavaCliException(stderr = message, cause = e)
                    }
                adaptedProviders.add(adapter)
                issuesByPluginId[plugin.id] = adapter.apiToInternal
            }

            return LoadedDocPlugins.create(
                loadedJars = loadedJars,
                plugins = allPlugins,
                adaptedProviders = adaptedProviders,
                issuesByPluginId = issuesByPluginId,
            )
        } catch (t: Throwable) {
            try {
                loadedJars.close()
            } catch (suppressed: Throwable) {
                t.addSuppressed(suppressed)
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
