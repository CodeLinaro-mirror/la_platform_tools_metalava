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
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.URLClassLoader
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.util.ServiceConfigurationError
import java.util.jar.Attributes
import java.util.jar.JarEntry
import java.util.jar.JarOutputStream
import java.util.jar.Manifest
import javax.tools.DiagnosticCollector
import javax.tools.JavaFileObject
import javax.tools.ToolProvider
import org.junit.Assert.assertThrows
import org.junit.AssumptionViolatedException
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Simple public SPI used solely by [PluginLoaderTest] to test [ClassLoaderPluginLoader]. */
interface TestPluginService {
    /** Identifier returned by a test plugin implementation. */
    fun name(): String

    /** Reads a resource using the plugin implementation's own [ClassLoader]. */
    fun readResource(path: String): String?
}

/**
 * Unit tests for [PluginApiPolicy], [PluginApiFilteringClassLoader], [LoadedPlugins],
 * [PluginLoader], and [ClassLoaderPluginLoader].
 *
 * Intentionally avoids referencing `UrlPluginLoader` directly so these tests still compile and run
 * in builds that exclude `UrlPluginLoader.kt`.
 */
class PluginLoaderTest {

    @get:Rule val tempFolder = TemporaryFolder()

    private val testServicePolicy =
        PluginApiPolicy(
            exactClasses = setOf(TestPluginService::class.java.name),
        )

    @Test
    fun `PluginApiPolicy matches exact packages, prefixes, and exact classes strictly`() {
        val exactPackages = mutableSetOf("com.example.api")
        val packagePrefixes = mutableSetOf("com.example.model.")
        val exactClasses = mutableSetOf("com.example.single.Allowed", "DefaultPkgAllowed")
        val policy =
            PluginApiPolicy(
                exactPackages = exactPackages,
                packagePrefixes = packagePrefixes,
                exactClasses = exactClasses,
            )

        // Mutating caller-owned sets after construction must not alter policy decisions.
        exactPackages.add("com.example.mutated")
        packagePrefixes.add("com.example.mutatedprefix.")
        exactClasses.add("com.example.mutated.Class")

        assertThat(policy.isAllowedHostClass("com.example.api.PublicType")).isTrue()
        assertThat(policy.isAllowedHostClass("com.example.api.PublicType\$Nested")).isTrue()
        assertThat(policy.isAllowedHostClass("com.example.api.internal.Hidden")).isFalse()
        assertThat(policy.isAllowedHostClass("com.example.api")).isFalse()

        assertThat(policy.isAllowedHostClass("com.example.model.Item")).isTrue()
        assertThat(policy.isAllowedHostClass("com.example.model.sub.SubItem")).isTrue()
        assertThat(policy.isAllowedHostClass("com.example.modelfake.Evil")).isFalse()

        assertThat(policy.isAllowedHostClass("com.example.single.Allowed")).isTrue()
        assertThat(policy.isAllowedHostClass("com.example.single.Other")).isFalse()
        assertThat(policy.isAllowedHostClass("DefaultPkgAllowed")).isTrue()
        assertThat(policy.isAllowedHostClass("DefaultPkgOther")).isFalse()
        assertThat(policy.isAllowedHostClass("")).isFalse()

        assertThat(policy.isAllowedHostClass("com.example.mutated.Class")).isFalse()
        assertThat(policy.isAllowedHostClass("com.example.mutatedprefix.Class")).isFalse()

        // Exposed sets are unmodifiable even via unchecked casts or Java callers.
        @Suppress("UNCHECKED_CAST")
        assertThrows(UnsupportedOperationException::class.java) {
            (policy.exactClasses as MutableSet<String>).add("com.example.Injected")
        }
        @Suppress("UNCHECKED_CAST")
        assertThrows(UnsupportedOperationException::class.java) {
            (PluginApiPolicy.KOTLIN_RUNTIME_PREFIXES as MutableSet<String>).add("evil.")
        }
    }

    @Test
    fun `PluginApiPolicy rejects malformed entries`() {
        for (badPkg in listOf("", "   ", "com.example.", ".com.example", "com..example", "a b")) {
            assertThrows(IllegalArgumentException::class.java) {
                PluginApiPolicy(exactPackages = setOf(badPkg))
            }
        }
        for (badPrefix in listOf("", ".", "..", "kotlin", ".kotlin.", "a..b.", "a b.")) {
            assertThrows(IllegalArgumentException::class.java) {
                PluginApiPolicy(packagePrefixes = setOf(badPrefix))
            }
        }
        for (badClass in listOf("", "   ", "com.Foo.", ".Foo", "com..Foo", "com.Foo Bar")) {
            assertThrows(IllegalArgumentException::class.java) {
                PluginApiPolicy(exactClasses = setOf(badClass))
            }
        }
    }

    @Test
    fun `PluginApiFilteringClassLoader enforces class, boot-module, and resource isolation`() {
        val hostLoader = PluginLoaderTest::class.java.classLoader
        val policy =
            PluginApiPolicy(
                exactClasses = setOf(TestPluginService::class.java.name),
                packagePrefixes = PluginApiPolicy.KOTLIN_RUNTIME_PREFIXES,
            )
        val filterLoader = PluginApiFilteringClassLoader(hostLoader, policy)

        // Allowed host and JDK bootstrap/platform classes load cleanly.
        assertThat(filterLoader.loadClass(TestPluginService::class.java.name))
            .isSameInstanceAs(TestPluginService::class.java)
        assertThat(filterLoader.loadClass("kotlin.Pair")).isSameInstanceAs(Pair::class.java)
        assertThat(filterLoader.loadClass("java.lang.String")).isSameInstanceAs(String::class.java)
        assertThat(filterLoader.loadClass("javax.xml.parsers.DocumentBuilderFactory")).isNotNull()

        // Exercise the PlatformClassLoader (loader === parent) branch, not only bootstrap classes.
        val platformDriver = Class.forName("java.sql.Driver", false, hostLoader)
        assertThat(platformDriver.classLoader)
            .isSameInstanceAs(ClassLoader.getPlatformClassLoader())
        assertThat(filterLoader.loadClass("java.sql.Driver")).isSameInstanceAs(platformDriver)

        // Disallowed host classes (including sibling classes in this package) are hidden.
        assertThat(Class.forName("com.google.gson.Gson", false, hostLoader)).isNotNull()
        assertThrows(ClassNotFoundException::class.java) {
            filterLoader.loadClass(PluginLoader::class.java.name)
        }
        assertThrows(ClassNotFoundException::class.java) {
            filterLoader.loadClass("com.google.gson.Gson")
        }

        // Verify named AppClassLoader boot-layer modules (e.g. jdk.compiler) do not leak through
        // PlatformClassLoader.
        val compilerTree = Class.forName("com.sun.source.tree.Tree", false, hostLoader)
        assertThat(compilerTree.classLoader).isNotNull()
        assertThat(compilerTree.classLoader)
            .isNotSameInstanceAs(ClassLoader.getPlatformClassLoader())
        assertThrows(ClassNotFoundException::class.java) {
            filterLoader.loadClass("com.sun.source.tree.Tree")
        }

        // Verify host resources actually exist on hostLoader so null assertions are meaningful.
        val hostToolProviderService = "META-INF/services/java.util.spi.ToolProvider"
        val hostPluginLoaderService = "META-INF/services/${PluginLoader::class.java.name}"
        assertThat(hostLoader.getResource("version.properties")).isNotNull()
        assertThat(hostLoader.getResource(hostToolProviderService)).isNotNull()

        assertThat(filterLoader.getResource("version.properties")).isNull()
        assertThat(filterLoader.getResources("version.properties").hasMoreElements()).isFalse()
        assertThat(filterLoader.getResource(hostToolProviderService)).isNull()
        assertThat(filterLoader.getResources(hostToolProviderService).hasMoreElements()).isFalse()
        assertThat(filterLoader.getResource(hostPluginLoaderService)).isNull()
        assertThat(filterLoader.getResources(hostPluginLoaderService).hasMoreElements()).isFalse()
    }

    @Test
    fun `LoadedPlugins closes resources in reverse order and preserves suppressed errors`() {
        val events = mutableListOf<String>()
        val firstFailure = IOException("close-3")
        val secondFailure = IOException("close-1")
        val closeables =
            mutableListOf(
                AutoCloseable {
                    events.add("c1")
                    throw secondFailure
                },
                AutoCloseable { events.add("c2") },
                AutoCloseable {
                    events.add("c3")
                    throw firstFailure
                },
            )
        val plugins = mutableListOf("p1", "p2")
        val loaded = LoadedPlugins(plugins, closeables)

        // Mutating input lists after construction must not affect LoadedPlugins.
        plugins.add("p3")
        closeables.clear()
        assertThat(loaded.plugins).containsExactly("p1", "p2").inOrder()
        @Suppress("UNCHECKED_CAST")
        assertThrows(UnsupportedOperationException::class.java) {
            (loaded.plugins as MutableList<String>).add("injected")
        }

        val thrown = assertThrows(IOException::class.java) { loaded.close() }
        assertThat(events).containsExactly("c3", "c2", "c1").inOrder()
        assertThat(thrown).isSameInstanceAs(firstFailure)
        assertThat(thrown.suppressed.toList()).containsExactly(secondFailure)
    }

    @Test
    fun `LoadedPlugins closeAll ignores self-suppression when same exception is rethrown`() {
        val shared = IOException("shared")
        val closeables =
            listOf(
                AutoCloseable { throw shared },
                AutoCloseable { throw shared },
            )
        val thrown = assertThrows(IOException::class.java) { LoadedPlugins.closeAll(closeables) }
        assertThat(thrown).isSameInstanceAs(shared)
        assertThat(thrown.suppressed).isEmpty()
    }

    @Test
    fun `resolveSingleLoader handles zero, one, and multiple providers`() {
        assertThat(PluginLoader.resolveSingleLoader(emptyList())).isNull()

        val first = NoOpPluginLoader()
        val second = NoOpPluginLoader()
        assertThat(PluginLoader.resolveSingleLoader(listOf(first))).isSameInstanceAs(first)

        val exception =
            assertThrows(IllegalStateException::class.java) {
                PluginLoader.resolveSingleLoader(listOf(first, second))
            }
        assertThat(exception.message).contains("Expected at most one PluginLoader implementation")
        assertThat(exception.message).contains(NoOpPluginLoader::class.java.name)
    }

    @Test
    fun `loadWith fails fast before filesystem access when no provider is present`() {
        // Empty JAR list succeeds without a provider.
        PluginLoader.loadWith(
                loader = null,
                serviceClass = TestPluginService::class.java,
                pluginJars = emptyList(),
                apiPolicy = testServicePolicy,
                pluginKindDescription = "sample plugin",
            ) { _, _ ->
            }
            .use { assertThat(it.plugins).isEmpty() }

        // Non-empty JAR list fails with the unsupported error even when the path does not exist.
        val missingJar = File(tempFolder.root, "never-checked.jar")
        val exception =
            assertThrows(MetalavaCliException::class.java) {
                PluginLoader.loadWith(
                    loader = null,
                    serviceClass = TestPluginService::class.java,
                    pluginJars = listOf(missingJar),
                    apiPolicy = testServicePolicy,
                    pluginKindDescription = "sample plugin",
                ) { _, _ ->
                }
            }
        assertThat(exception.stderr)
            .isEqualTo(
                "Loading external sample plugin JARs is not supported in this build of Metalava."
            )
    }

    @Test
    fun `loadWith rejects blank pluginKindDescription`() {
        assertThrows(IllegalArgumentException::class.java) {
            PluginLoader.loadWith(
                loader = null,
                serviceClass = TestPluginService::class.java,
                pluginJars = emptyList(),
                apiPolicy = testServicePolicy,
                pluginKindDescription = "   ",
            ) { _, _ ->
            }
        }
    }

    @Test
    fun `loadWith delegates non-empty JAR list to provided PluginLoader`() {
        val jar = File(tempFolder.root, "delegated.jar")
        val expected = LoadedPlugins(listOf("fake-plugin"), emptyList())
        var capturedJars: List<File>? = null
        var capturedKind: String? = null
        var capturedPolicy: PluginApiPolicy? = null
        val fakeLoader =
            object : PluginLoader {
                @Suppress("UNCHECKED_CAST")
                override fun <T : Any> load(
                    serviceClass: Class<T>,
                    pluginJars: List<File>,
                    apiPolicy: PluginApiPolicy,
                    pluginKindDescription: String,
                    validate: (plugin: T, sourceDescription: String) -> Unit,
                ): LoadedPlugins<T> {
                    capturedJars = pluginJars
                    capturedKind = pluginKindDescription
                    capturedPolicy = apiPolicy
                    return expected as LoadedPlugins<T>
                }
            }

        val actual =
            PluginLoader.loadWith(
                loader = fakeLoader,
                serviceClass = String::class.java,
                pluginJars = listOf(jar),
                apiPolicy = testServicePolicy,
                pluginKindDescription = "custom plugin",
            ) { _, _ ->
            }

        assertThat(actual).isSameInstanceAs(expected)
        assertThat(capturedJars).containsExactly(jar)
        assertThat(capturedKind).isEqualTo("custom plugin")
        assertThat(capturedPolicy).isSameInstanceAs(testServicePolicy)
    }

    @Test
    fun `ClassLoaderPluginLoader rejects missing, directory, corrupt, and bootstrap inputs`() {
        val loader = RecordingUrlPluginLoader()

        // Empty list returns immediately without opening anything.
        loader
            .load(
                serviceClass = TestPluginService::class.java,
                pluginJars = emptyList(),
                apiPolicy = testServicePolicy,
                pluginKindDescription = "sample plugin",
            ) { _, _ ->
            }
            .use { assertThat(it.plugins).isEmpty() }
        assertThat(loader.openedJars).isEmpty()

        // Bootstrap serviceClass is rejected before opening any JAR.
        val validJar = buildTestServiceJar("valid.jar", "ServiceA", "svc-a")
        assertThrows(IllegalArgumentException::class.java) {
            loader.load(
                serviceClass = Runnable::class.java,
                pluginJars = listOf(validJar),
                apiPolicy = testServicePolicy,
                pluginKindDescription = "sample plugin",
            ) { _, _ ->
            }
        }
        assertThat(loader.openedJars).isEmpty()

        // Missing file.
        val missing = File(tempFolder.root, "missing.jar")
        val missingEx =
            assertThrows(MetalavaCliException::class.java) {
                loader.load(
                    serviceClass = TestPluginService::class.java,
                    pluginJars = listOf(missing),
                    apiPolicy = testServicePolicy,
                    pluginKindDescription = "sample plugin",
                ) { _, _ ->
                }
            }
        assertThat(missingEx.stderr)
            .contains("Sample plugin JAR does not exist or is not readable: $missing")

        // Directory.
        val dir = tempFolder.newFolder("not-a-jar")
        val dirEx =
            assertThrows(MetalavaCliException::class.java) {
                loader.load(
                    serviceClass = TestPluginService::class.java,
                    pluginJars = listOf(dir),
                    apiPolicy = testServicePolicy,
                    pluginKindDescription = "sample plugin",
                ) { _, _ ->
                }
            }
        assertThat(dirEx.stderr)
            .contains("Sample plugin JAR does not exist or is not readable: $dir")

        // Corrupt / non-ZIP file.
        val corrupt = tempFolder.newFile("corrupt.jar").apply { writeText("not a zip archive") }
        val corruptEx =
            assertThrows(MetalavaCliException::class.java) {
                loader.load(
                    serviceClass = TestPluginService::class.java,
                    pluginJars = listOf(corrupt),
                    apiPolicy = testServicePolicy,
                    pluginKindDescription = "sample plugin",
                ) { _, _ ->
                }
            }
        assertThat(corruptEx.stderr).contains("Invalid sample plugin JAR $corrupt")
        assertThat(corruptEx.cause).isInstanceOf(IOException::class.java)

        // Dangling symlink.
        val danglingLink = tempFolder.root.toPath().resolve("dangling.jar")
        Files.createSymbolicLink(danglingLink, tempFolder.root.toPath().resolve("no-target.jar"))
        val danglingEx =
            assertThrows(MetalavaCliException::class.java) {
                loader.load(
                    serviceClass = TestPluginService::class.java,
                    pluginJars = listOf(danglingLink.toFile()),
                    apiPolicy = testServicePolicy,
                    pluginKindDescription = "sample plugin",
                ) { _, _ ->
                }
            }
        assertThat(danglingEx.stderr)
            .contains("Sample plugin JAR does not exist or is not readable")

        // Path containing a NUL byte wraps InvalidPathException into MetalavaCliException.
        val nulPathFile = File(tempFolder.root, "bad\u0000.jar")
        val nulEx =
            assertThrows(MetalavaCliException::class.java) {
                loader.load(
                    serviceClass = TestPluginService::class.java,
                    pluginJars = listOf(nulPathFile),
                    apiPolicy = testServicePolicy,
                    pluginKindDescription = "sample plugin",
                ) { _, _ ->
                }
            }
        assertThat(nulEx.stderr).contains("Sample plugin JAR does not exist or is not readable")
        assertThat(nulEx.cause).isInstanceOf(InvalidPathException::class.java)

        assertThat(loader.openedJars).isEmpty()
    }

    @Test
    fun `ClassLoaderPluginLoader rejects MANIFEST Class-Path, Unicode whitespace, INDEX LIST, and malformed manifests`() {
        val loader = RecordingUrlPluginLoader()
        val classPathJar =
            buildTestServiceJar(
                jarName = "with-classpath.jar",
                className = "WithClassPath",
                serviceName = "cp",
                manifestClassPath = "sibling.jar ../other.jar",
            )

        val cpEx =
            assertThrows(MetalavaCliException::class.java) {
                loader.load(
                    serviceClass = TestPluginService::class.java,
                    pluginJars = listOf(classPathJar),
                    apiPolicy = testServicePolicy,
                    pluginKindDescription = "sample plugin",
                ) { _, _ ->
                }
            }
        assertThat(cpEx.stderr)
            .contains(
                "must not declare a MANIFEST.MF Class-Path attribute: sibling.jar ../other.jar"
            )
        assertThat(loader.openedJars).isEmpty()

        // Unicode whitespace is treated as a filename token by URLClassLoader's StringTokenizer, so
        // it must be rejected even though Kotlin's String.isBlank() considers it blank.
        for ((label, value) in
            listOf("enquad" to "\u2000", "ideo" to "\u3000", "nbsp" to "\u00a0")) {
            val unicodeCpJar =
                buildTestServiceJar(
                    jarName = "unicode-cp-$label.jar",
                    className = "UnicodeCp$label",
                    serviceName = "ucp-$label",
                    manifestClassPath = value,
                )
            val unicodeEx =
                assertThrows(MetalavaCliException::class.java) {
                    loader.load(
                        serviceClass = TestPluginService::class.java,
                        pluginJars = listOf(unicodeCpJar),
                        apiPolicy = testServicePolicy,
                        pluginKindDescription = "sample plugin",
                    ) { _, _ ->
                    }
                }
            assertThat(unicodeEx.stderr).contains("must not declare a MANIFEST.MF Class-Path")
        }
        assertThat(loader.openedJars).isEmpty()

        // Legacy META-INF/INDEX.LIST entries can also pull in sibling JARs on JDK 17 runtimes.
        val indexedJar =
            buildTestServiceJar(
                jarName = "indexed.jar",
                className = "IndexedService",
                serviceName = "indexed",
                resources =
                    mapOf("META-INF/INDEX.LIST" to "JarIndex-Version: 1.0\n\nsibling.jar\n"),
            )
        val indexEx =
            assertThrows(MetalavaCliException::class.java) {
                loader.load(
                    serviceClass = TestPluginService::class.java,
                    pluginJars = listOf(indexedJar),
                    apiPolicy = testServicePolicy,
                    pluginKindDescription = "sample plugin",
                ) { _, _ ->
                }
            }
        assertThat(indexEx.stderr).contains("must not contain META-INF/INDEX.LIST")
        assertThat(loader.openedJars).isEmpty()

        // Malformed MANIFEST.MF fails fast as an invalid JAR without opening a ClassLoader.
        val badManifestJar = File(tempFolder.root, "bad-manifest.jar")
        JarOutputStream(FileOutputStream(badManifestJar)).use { jos ->
            jos.putNextEntry(JarEntry(java.util.jar.JarFile.MANIFEST_NAME))
            jos.write("not a valid manifest header without colon\n".toByteArray())
            jos.closeEntry()
        }
        val badManifestEx =
            assertThrows(MetalavaCliException::class.java) {
                loader.load(
                    serviceClass = TestPluginService::class.java,
                    pluginJars = listOf(badManifestJar),
                    apiPolicy = testServicePolicy,
                    pluginKindDescription = "sample plugin",
                ) { _, _ ->
                }
            }
        assertThat(badManifestEx.stderr).contains("Invalid sample plugin JAR $badManifestJar")
        assertThat(badManifestEx.cause).isInstanceOf(IOException::class.java)
        assertThat(loader.openedJars).isEmpty()

        // ASCII whitespace-only Class-Path header adds no StringTokenizer tokens and is permitted.
        val blankClassPathJar =
            buildTestServiceJar(
                jarName = "blank-classpath.jar",
                className = "BlankClassPath",
                serviceName = "blank-cp",
                manifestClassPath = "   \t\u000c",
            )
        loader
            .load(
                serviceClass = TestPluginService::class.java,
                pluginJars = listOf(blankClassPathJar),
                apiPolicy = testServicePolicy,
                pluginKindDescription = "sample plugin",
            ) { _, _ ->
            }
            .use { loaded ->
                assertThat(loaded.plugins.map { it.name() }).containsExactly("blank-cp")
            }
    }

    @Test
    fun `ClassLoaderPluginLoader loads via symlink and exposes plugin-bundled resources only`() {
        val loader = RecordingUrlPluginLoader()
        val realJar =
            buildTestServiceJar(
                jarName = "resource-plugin.jar",
                className = "ResourcePlugin",
                serviceName = "res",
                resources = mapOf("plugin/data.txt" to "bundled-payload"),
            )
        val symlinkPath = tempFolder.root.toPath().resolve("symlink-plugin.jar")
        Files.createSymbolicLink(symlinkPath, realJar.toPath())

        val seenSources = mutableListOf<String>()
        loader
            .load(
                serviceClass = TestPluginService::class.java,
                pluginJars = listOf(symlinkPath.toFile()),
                apiPolicy = testServicePolicy,
                pluginKindDescription = "sample plugin",
            ) { _, sourceDescription ->
                seenSources.add(sourceDescription)
            }
            .use { loaded ->
                val plugin = loaded.plugins.single()
                assertThat(plugin.name()).isEqualTo("res")
                assertThat(loader.openedFiles)
                    .containsExactly(realJar.toPath().toRealPath().toFile())
                assertThat(seenSources).containsExactly(symlinkPath.toString())
                assertThat(plugin.readResource("plugin/data.txt")).isEqualTo("bundled-payload")
                assertThat(plugin.readResource("version.properties")).isNull()
                assertThat(plugin.readResource("META-INF/services/java.util.spi.ToolProvider"))
                    .isNull()
            }
    }

    @Test
    fun `ClassLoaderPluginLoader closes earlier loaders when a later JAR fails validation`() {
        val jar1 = buildTestServiceJar("valid-first.jar", "ValidFirst", "first")
        val jar2 =
            buildTestServiceJar(
                jarName = "invalid-second.jar",
                className = "InvalidSecond",
                serviceName = "second",
                manifestClassPath = "sibling.jar",
            )
        val loader = RecordingUrlPluginLoader()

        assertThrows(MetalavaCliException::class.java) {
            loader.load(
                serviceClass = TestPluginService::class.java,
                pluginJars = listOf(jar1, jar2),
                apiPolicy = testServicePolicy,
                pluginKindDescription = "sample plugin",
            ) { _, _ ->
            }
        }

        assertThat(loader.openedJars).containsExactly("valid-first.jar")
        assertThat(loader.closedJars).containsExactly("valid-first.jar")
    }

    @Test
    fun `ClassLoaderPluginLoader loads multiple providers from a single JAR in declared order`() {
        val multiJar =
            buildTestServiceJar(
                jarName = "multi-provider.jar",
                className = "FirstProvider",
                serviceName = "first",
                extraServices = mapOf("SecondProvider" to "second"),
                serviceProviders =
                    listOf("test.plugin.SecondProvider", "test.plugin.FirstProvider"),
            )
        val loader = RecordingUrlPluginLoader()
        val validatedNames = mutableListOf<String>()

        loader
            .load(
                serviceClass = TestPluginService::class.java,
                pluginJars = listOf(multiJar),
                apiPolicy = testServicePolicy,
                pluginKindDescription = "sample plugin",
            ) { plugin, _ ->
                validatedNames.add(plugin.name())
            }
            .use { loaded ->
                assertThat(loaded.plugins.map { it.name() })
                    .containsExactly("second", "first")
                    .inOrder()
                assertThat(validatedNames).containsExactly("second", "first").inOrder()
                assertThat(loader.openedJars).containsExactly("multi-provider.jar")
            }
        assertThat(loader.closedJars).containsExactly("multi-provider.jar")
    }

    @Test
    fun `ClassLoaderPluginLoader closes opened loaders in reverse order on failure`() {
        val jar1 = buildTestServiceJar("first.jar", "FirstService", "first")
        val jar2 = buildTestServiceJar("second.jar", "SecondService", "second")
        val closeError1 = IOException("failed-closing-first")
        val closeError2 = IOException("failed-closing-second")
        val loader =
            RecordingUrlPluginLoader(
                closeErrorsByJarName =
                    mapOf(
                        "first.jar" to closeError1,
                        "second.jar" to closeError2,
                    ),
            )

        val validationError = IllegalStateException("rejected-second")
        val thrown =
            assertThrows(IllegalStateException::class.java) {
                loader.load(
                    serviceClass = TestPluginService::class.java,
                    pluginJars = listOf(jar1, jar2),
                    apiPolicy = testServicePolicy,
                    pluginKindDescription = "sample plugin",
                ) { plugin, _ ->
                    if (plugin.name() == "second") {
                        throw validationError
                    }
                }
            }

        assertThat(thrown).isSameInstanceAs(validationError)
        assertThat(loader.closedJars).containsExactly("second.jar", "first.jar").inOrder()
        assertThat(thrown.suppressed.toList()).containsExactly(closeError2, closeError1).inOrder()
    }

    @Test
    fun `ClassLoaderPluginLoader wraps ServiceConfigurationError and rejects empty provider JAR`() {
        val loader = RecordingUrlPluginLoader()
        val brokenJar =
            buildTestServiceJar(
                jarName = "broken-provider.jar",
                className = "Unused",
                serviceName = "unused",
                serviceProviders = listOf("test.plugin.MissingProvider"),
            )
        val brokenEx =
            assertThrows(MetalavaCliException::class.java) {
                loader.load(
                    serviceClass = TestPluginService::class.java,
                    pluginJars = listOf(brokenJar),
                    apiPolicy = testServicePolicy,
                    pluginKindDescription = "sample plugin",
                ) { _, _ ->
                }
            }
        assertThat(brokenEx.stderr).contains("Failed to load sample plugin from $brokenJar")
        assertThat(brokenEx.cause).isInstanceOf(ServiceConfigurationError::class.java)
        assertThat(loader.closedJars).containsExactly("broken-provider.jar")

        val noProviderJar =
            buildTestServiceJar(
                jarName = "no-provider.jar",
                className = "UnusedTwo",
                serviceName = "unused",
                serviceProviders = emptyList(),
            )
        val emptyEx =
            assertThrows(MetalavaCliException::class.java) {
                loader.load(
                    serviceClass = TestPluginService::class.java,
                    pluginJars = listOf(noProviderJar),
                    apiPolicy = testServicePolicy,
                    pluginKindDescription = "sample plugin",
                ) { _, _ ->
                }
            }
        assertThat(emptyEx.stderr)
            .contains(
                "Sample plugin JAR $noProviderJar declares no " +
                    "META-INF/services/${TestPluginService::class.java.name} providers."
            )
        assertThat(loader.closedJars).containsExactly("broken-provider.jar", "no-provider.jar")
    }

    @Test
    fun `default PluginLoader load returns empty immediately when JAR list is empty`() {
        PluginLoader.load(
                serviceClass = TestPluginService::class.java,
                pluginJars = emptyList(),
                apiPolicy = testServicePolicy,
                pluginKindDescription = "sample plugin",
            ) { _, _ ->
            }
            .use { loaded -> assertThat(loaded.plugins).isEmpty() }
    }

    @Test
    fun `default PluginLoader loads real JAR via symlink when supported`() {
        requirePluginLoadingSupported()

        val realJar = buildTestServiceJar("real-spi.jar", "RealSpiService", "real-spi")
        val symlinkPath = tempFolder.root.toPath().resolve("real-spi-link.jar")
        Files.createSymbolicLink(symlinkPath, realJar.toPath())

        val seenSources = mutableListOf<String>()
        PluginLoader.load(
                serviceClass = TestPluginService::class.java,
                pluginJars = listOf(symlinkPath.toFile()),
                apiPolicy = testServicePolicy,
                pluginKindDescription = "sample plugin",
            ) { plugin, sourceDescription ->
                seenSources.add("${plugin.name()}@$sourceDescription")
            }
            .use { loaded ->
                assertThat(loaded.plugins.map { it.name() }).containsExactly("real-spi")
                assertThat(seenSources).containsExactly("real-spi@$symlinkPath")
            }
    }

    @Test
    fun `checkPluginLoadingSupported fails closed unless allowMissing is explicitly true`() {
        checkPluginLoadingSupported(isSupported = true, allowMissing = false)
        checkPluginLoadingSupported(isSupported = true, allowMissing = true)

        assertThrows(AssumptionViolatedException::class.java) {
            checkPluginLoadingSupported(isSupported = false, allowMissing = true)
        }

        val failure =
            assertThrows(AssertionError::class.java) {
                checkPluginLoadingSupported(isSupported = false, allowMissing = false)
            }
        assertThat(failure.message).contains("META-INF/services/${PluginLoader::class.java.name}")
    }

    /** Stub [PluginLoader] used to exercise [PluginLoader.resolveSingleLoader] cardinality. */
    private class NoOpPluginLoader : PluginLoader {
        override fun <T : Any> load(
            serviceClass: Class<T>,
            pluginJars: List<File>,
            apiPolicy: PluginApiPolicy,
            pluginKindDescription: String,
            validate: (plugin: T, sourceDescription: String) -> Unit,
        ): LoadedPlugins<T> = LoadedPlugins.empty()
    }

    /**
     * Test [ClassLoaderPluginLoader] recording opened/closed JARs and injecting optional close
     * failures without referencing `UrlPluginLoader`.
     */
    private class RecordingUrlPluginLoader(
        private val closeErrorsByJarName: Map<String, Throwable> = emptyMap(),
    ) : ClassLoaderPluginLoader() {
        /** Canonical [File] instances passed to [openClassLoader], in call order. */
        val openedFiles = mutableListOf<File>()

        /** Basenames of JARs passed to [openClassLoader], in call order. */
        val openedJars = mutableListOf<String>()

        /** Basenames of JARs whose [IsolatedClassLoader] was closed, in close order. */
        val closedJars = mutableListOf<String>()

        override fun openClassLoader(jarFile: File, parent: ClassLoader): IsolatedClassLoader {
            openedFiles.add(jarFile)
            openedJars.add(jarFile.name)
            val urlLoader = URLClassLoader(arrayOf(jarFile.toURI().toURL()), parent)
            val closeable = AutoCloseable {
                closedJars.add(jarFile.name)
                try {
                    urlLoader.close()
                } finally {
                    closeErrorsByJarName[jarFile.name]?.let { throw it }
                }
            }
            return IsolatedClassLoader(urlLoader, closeable)
        }
    }

    /** Compiles a minimal [TestPluginService] JAR for testing [ClassLoaderPluginLoader]. */
    private fun buildTestServiceJar(
        jarName: String,
        className: String,
        serviceName: String,
        extraServices: Map<String, String> = emptyMap(),
        serviceProviders: List<String> = listOf("test.plugin.$className"),
        manifestClassPath: String? = null,
        resources: Map<String, String> = emptyMap(),
    ): File {
        val workDir = tempFolder.newFolder("work-${jarName.removeSuffix(".jar")}")
        val srcDir = File(workDir, "src").apply { mkdirs() }
        val classesDir = File(workDir, "classes").apply { mkdirs() }
        val allServices = linkedMapOf(className to serviceName).apply { putAll(extraServices) }
        val sourceFiles =
            allServices.map { (svcClassName, svcName) ->
                File(srcDir, "test/plugin/$svcClassName.java").apply {
                    parentFile.mkdirs()
                    writeText(
                        """
                            package test.plugin;

                            import ${TestPluginService::class.java.name};
                            import java.io.IOException;
                            import java.io.InputStream;
                            import java.nio.charset.StandardCharsets;

                            public final class $svcClassName implements TestPluginService {
                                @Override
                                public String name() {
                                    return "$svcName";
                                }

                                @Override
                                public String readResource(String path) {
                                    try (InputStream in = getClass().getClassLoader().getResourceAsStream(path)) {
                                        if (in == null) {
                                            return null;
                                        }
                                        return new String(in.readAllBytes(), StandardCharsets.UTF_8);
                                    } catch (IOException e) {
                                        throw new RuntimeException(e);
                                    }
                                }
                            }
                        """
                            .trimIndent()
                    )
                }
            }

        val classpath =
            File(TestPluginService::class.java.protectionDomain.codeSource.location.toURI())
                .absolutePath
        val compiler =
            checkNotNull(ToolProvider.getSystemJavaCompiler()) {
                "JDK javac compiler is required to compile test plugin JARs"
            }
        val diagnostics = DiagnosticCollector<JavaFileObject>()
        val fileManager =
            checkNotNull(compiler.getStandardFileManager(diagnostics, null, StandardCharsets.UTF_8))
        fileManager.use { fm ->
            val ok =
                compiler
                    .getTask(
                        null,
                        fm,
                        diagnostics,
                        listOf("-classpath", classpath, "-d", classesDir.absolutePath),
                        null,
                        fm.getJavaFileObjectsFromFiles(sourceFiles),
                    )
                    .call()
            assertWithMessage(
                    "javac failed for $jarName:\n" +
                        diagnostics.diagnostics.joinToString("\n") { it.toString() }
                )
                .that(ok)
                .isTrue()
        }

        val jarFile = File(workDir, jarName)
        val output =
            if (manifestClassPath != null) {
                val manifest = Manifest()
                manifest.mainAttributes[Attributes.Name.MANIFEST_VERSION] = "1.0"
                manifest.mainAttributes[Attributes.Name.CLASS_PATH] = manifestClassPath
                JarOutputStream(FileOutputStream(jarFile), manifest)
            } else {
                JarOutputStream(FileOutputStream(jarFile))
            }
        output.use { jos ->
            classesDir
                .walkTopDown()
                .filter { it.isFile }
                .forEach { file ->
                    jos.putNextEntry(JarEntry(file.relativeTo(classesDir).invariantSeparatorsPath))
                    jos.write(file.readBytes())
                    jos.closeEntry()
                }
            for ((path, content) in resources) {
                jos.putNextEntry(JarEntry(path))
                jos.write(content.toByteArray(StandardCharsets.UTF_8))
                jos.closeEntry()
            }
            if (serviceProviders.isNotEmpty()) {
                jos.putNextEntry(
                    JarEntry("META-INF/services/${TestPluginService::class.java.name}")
                )
                jos.write(
                    serviceProviders.joinToString(separator = "\n", postfix = "\n").toByteArray()
                )
                jos.closeEntry()
            }
        }
        return jarFile
    }
}
