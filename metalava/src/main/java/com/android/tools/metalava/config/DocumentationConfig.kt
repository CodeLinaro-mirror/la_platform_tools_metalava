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

package com.android.tools.metalava.config

data class DocumentationConfig(
    val externalPackages: List<ExternalPackageConfig> = emptyList(),
    val plugins: List<DocPluginConfig> = emptyList(),
) : CombinableConfig<DocumentationConfig> {
    /**
     * Combine with another [DocumentationConfig] by concatenating [externalPackages] and merging
     * [plugins] by [DocPluginConfig.id] (options from [other] override earlier options with the
     * same name).
     */
    override fun combineWith(other: DocumentationConfig) =
        DocumentationConfig(
            externalPackages = externalPackages + other.externalPackages,
            plugins = combinePlugins(plugins, other.plugins),
        )

    /** Extract the set of external package prefixes. */
    fun toPackagePrefixes(): Set<String> = externalPackages.mapTo(mutableSetOf()) { it.prefix }

    /** Extract documentation plugin options keyed by plugin ID and option name. */
    fun toPluginOptions(): Map<String, Map<String, String>> =
        plugins.associate { plugin ->
            plugin.id to plugin.options.associate { it.name to it.value }
        }

    /** Validate this object, i.e. check to make sure that the contained objects are consistent. */
    fun validate() {}

    /** Write this [DocumentationConfig] to [writer]. */
    internal fun writeTo(writer: ConfigWriter) {
        writer.element("documentation") {
            for (externalPackage in externalPackages) {
                externalPackage.writeTo(this)
            }
            for (plugin in plugins) {
                plugin.writeTo(this)
            }
        }
    }

    companion object {
        /**
         * Merges two plugin configuration lists in declaration order, combining options for any
         * matching plugin ID with later options overriding earlier ones of the same name.
         */
        private fun combinePlugins(
            first: List<DocPluginConfig>,
            second: List<DocPluginConfig>,
        ): List<DocPluginConfig> {
            if (first.isEmpty()) return second
            if (second.isEmpty()) return first

            val merged = linkedMapOf<String, LinkedHashMap<String, String>>()
            for (plugin in first + second) {
                val optionsByName = merged.getOrPut(plugin.id) { linkedMapOf() }
                for (option in plugin.options) {
                    optionsByName[option.name] = option.value
                }
            }
            return merged.map { (id, optionsByName) ->
                DocPluginConfig(
                    id = id,
                    options =
                        optionsByName.map { (name, value) ->
                            DocPluginOptionConfig(name = name, value = value)
                        },
                )
            }
        }
    }
}

data class ExternalPackageConfig(
    val prefix: String,
) {
    /** Write this [ExternalPackageConfig] to [writer]. */
    internal fun writeTo(writer: ConfigWriter) {
        writer.element(
            "external-package",
            attributes = { attribute("prefix", prefix) },
        )
    }
}

/** Configuration for a documentation plugin under `<documentation><plugin id="...">`. */
data class DocPluginConfig(
    /** Unique identifier matching `AnnotationDocPlugin.id`. */
    val id: String,
    /** Key-value options supplied to the plugin. */
    val options: List<DocPluginOptionConfig> = emptyList(),
) {
    /** Write this [DocPluginConfig] to [writer]. */
    internal fun writeTo(writer: ConfigWriter) {
        writer.element(
            "plugin",
            attributes = { attribute("id", id) },
        ) {
            for (option in options) {
                option.writeTo(this)
            }
        }
    }
}

/** A single `<option name="..." value="..."/>` entry inside `<documentation><plugin>`. */
data class DocPluginOptionConfig(
    /** Option key passed to `DocPluginInitContext.stringOption` / `fileOption`. */
    val name: String,
    /** Raw option value. */
    val value: String,
) {
    /** Write this [DocPluginOptionConfig] to [writer]. */
    internal fun writeTo(writer: ConfigWriter) {
        writer.element(
            "option",
            attributes = {
                attribute("name", name)
                attribute("value", value)
            },
        )
    }
}
