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

import com.android.tools.metalava.cli.common.MetalavaCliException
import com.android.tools.metalava.cli.common.cliError
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.util.Locale
import java.util.ServiceConfigurationError
import java.util.ServiceLoader
import java.util.jar.Attributes
import java.util.jar.JarFile

/**
 * Shared [PluginLoader] base class handling local file and JAR validation, `META-INF/INDEX.LIST`
 * and `MANIFEST.MF` `Class-Path` rejection, `PluginApiFilteringClassLoader` isolation, explicit
 * [ServiceLoader] discovery, validation callbacks, and transactional reverse-order cleanup.
 *
 * Subclasses only provide [openClassLoader] for a single already-validated canonical local JAR
 * file. [load] is `final` so every subclass runs the same validation and cleanup pipeline.
 */
abstract class ClassLoaderPluginLoader : PluginLoader {
    /** Pairs a plugin [classLoader] with its deterministic [AutoCloseable] handle. */
    protected class IsolatedClassLoader(
        /** Child [ClassLoader] scoped to a single plugin JAR. */
        val classLoader: ClassLoader,
        private val closeable: AutoCloseable,
    ) : AutoCloseable by closeable

    /**
     * Creates an isolated loader backed by the validated canonical local [jarFile] (resolved via
     * [java.nio.file.Path.toRealPath]) and [parent].
     */
    protected abstract fun openClassLoader(
        jarFile: File,
        parent: ClassLoader,
    ): IsolatedClassLoader

    final override fun <T : Any> load(
        serviceClass: Class<T>,
        pluginJars: List<File>,
        apiPolicy: PluginApiPolicy,
        pluginKindDescription: String,
        validate: (plugin: T, sourceDescription: String) -> Unit,
    ): LoadedPlugins<T> {
        require(pluginKindDescription.isNotBlank()) { "pluginKindDescription must not be blank" }
        if (pluginJars.isEmpty()) return LoadedPlugins.empty()

        val hostLoader =
            requireNotNull(serviceClass.classLoader) {
                "Service class ${serviceClass.name} must not be loaded by the bootstrap ClassLoader"
            }
        val capitalizedKind = pluginKindDescription.replaceFirstChar { it.titlecase(Locale.ROOT) }
        val apiParent = PluginApiFilteringClassLoader(hostLoader, apiPolicy)
        val opened = mutableListOf<IsolatedClassLoader>()
        val loaded = mutableListOf<T>()

        try {
            for (jar in pluginJars) {
                val realFile = validatePluginJar(jar, pluginKindDescription, capitalizedKind)

                val isolated = openClassLoader(realFile, apiParent)
                opened.add(isolated)

                val discovered =
                    try {
                        ServiceLoader.load(serviceClass, isolated.classLoader).toList()
                    } catch (e: ServiceConfigurationError) {
                        throw MetalavaCliException(
                            stderr =
                                "Failed to load $pluginKindDescription from $jar: ${e.message}",
                            cause = e,
                        )
                    }

                if (discovered.isEmpty()) {
                    cliError(
                        "$capitalizedKind JAR $jar declares no " +
                            "META-INF/services/${serviceClass.name} providers."
                    )
                }

                for (plugin in discovered) {
                    validate(plugin, jar.toString())
                    loaded.add(plugin)
                }
            }
            return LoadedPlugins(loaded, opened)
        } catch (t: Throwable) {
            LoadedPlugins.closeAll(opened, initialError = t)
            throw t
        }
    }

    /**
     * Verifies that [jar] is a readable regular file (following symlinks so build-system runfiles
     * work), resolves its canonical file via [java.nio.file.Path.toRealPath], confirms it is a
     * valid JAR archive, and rejects `META-INF/INDEX.LIST` as well as any `MANIFEST.MF`
     * `Class-Path` attribute containing non-ASCII-whitespace characters (matching
     * `java.util.StringTokenizer` in `URLClassLoader`) that would silently pull in undeclared JARs.
     */
    private fun validatePluginJar(
        jar: File,
        pluginKindDescription: String,
        capitalizedKind: String,
    ): File {
        val path =
            try {
                jar.toPath()
            } catch (e: InvalidPathException) {
                throw MetalavaCliException(
                    stderr = "$capitalizedKind JAR does not exist or is not readable: $jar",
                    cause = e,
                )
            }
        if (!Files.isRegularFile(path) || !Files.isReadable(path)) {
            cliError("$capitalizedKind JAR does not exist or is not readable: $jar")
        }

        val (realFile, classPath) =
            try {
                val canonicalFile = path.toRealPath().toFile()
                val manifestClassPath =
                    JarFile(canonicalFile, /* verify= */ false).use { jarFile ->
                        if (jarFile.getJarEntry(JAR_INDEX_ENTRY) != null) {
                            cliError("$capitalizedKind JAR $jar must not contain $JAR_INDEX_ENTRY.")
                        }
                        jarFile.manifest?.mainAttributes?.getValue(Attributes.Name.CLASS_PATH)
                    }
                canonicalFile to manifestClassPath
            } catch (e: IOException) {
                throw MetalavaCliException(
                    stderr = "Invalid $pluginKindDescription JAR $jar: ${e.message}",
                    cause = e,
                )
            }

        // URLClassLoader tokenizes Class-Path with java.util.StringTokenizer, whose delimiter set
        // is strictly ASCII whitespace (" \t\n\r\f"). Reject any other character (including Unicode
        // whitespace such as U+2000 or U+00A0, which String.isBlank() would accept).
        if (classPath != null && classPath.any { it !in ASCII_CLASS_PATH_DELIMITERS }) {
            cliError(
                "$capitalizedKind JAR $jar must not declare a MANIFEST.MF Class-Path " +
                    "attribute: $classPath"
            )
        }
        return realFile
    }

    companion object {
        /** Exact delimiter set used by `java.util.StringTokenizer` in `URLClassLoader`. */
        private const val ASCII_CLASS_PATH_DELIMITERS = " \t\n\r\u000c"

        /** Legacy JAR index entry honored by `URLClassLoader` on JDK 17 runtimes. */
        private const val JAR_INDEX_ENTRY = "META-INF/INDEX.LIST"
    }
}
