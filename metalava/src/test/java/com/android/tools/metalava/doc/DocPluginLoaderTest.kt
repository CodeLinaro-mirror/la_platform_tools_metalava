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
import com.android.tools.metalava.api.docplugin.DocPluginInitContext
import com.android.tools.metalava.cli.common.MetalavaCliException
import com.android.tools.metalava.plugin.requirePluginLoadingSupported
import com.google.common.truth.Truth.assertThat
import java.io.File
import java.util.ServiceConfigurationError
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Tests for [DocPluginLoader], verifying JAR discovery, ordering, ClassLoader isolation, bundled
 * dependency separation, and fail-fast validation.
 */
class DocPluginLoaderTest {

    @get:Rule val tempFolder = TemporaryFolder()

    @Test
    fun `empty jar list returns empty LoadedPlugins`() {
        DocPluginLoader.load(emptyList()).use { loaded -> assertThat(loaded.plugins).isEmpty() }
    }

    @Test
    fun `loads multiple plugin JARs in declared order`() {
        requirePluginLoadingSupported()
        val jarA =
            compilePluginJar(
                jarName = "plugin-a.jar",
                sources =
                    mapOf(
                        "test/plugin/PluginA.java" to
                            simplePluginSource(
                                className = "PluginA",
                                id = "test.a",
                                annotation = "test.AnnA",
                            ),
                    ),
                serviceProviders = listOf("test.plugin.PluginA"),
            )
        val jarB =
            compilePluginJar(
                jarName = "plugin-b.jar",
                sources =
                    mapOf(
                        "test/plugin/PluginB.java" to
                            simplePluginSource(
                                className = "PluginB",
                                id = "test.b",
                                annotation = "test.AnnB",
                            ),
                    ),
                serviceProviders = listOf("test.plugin.PluginB"),
            )

        DocPluginLoader.load(listOf(jarB, jarA)).use { loaded ->
            assertThat(loaded.plugins.map { it.id }).containsExactly("test.b", "test.a").inOrder()
            assertThat(loaded.plugins.map { it.supportedAnnotations })
                .containsExactly(setOf("test.AnnB"), setOf("test.AnnA"))
                .inOrder()
        }
    }

    @Test
    fun `loads multiple service providers from a single JAR in declared order`() {
        requirePluginLoadingSupported()
        val multiJar =
            compilePluginJar(
                jarName = "multi-provider.jar",
                sources =
                    mapOf(
                        "test/plugin/FirstProvider.java" to
                            simplePluginSource(
                                className = "FirstProvider",
                                id = "test.first",
                                annotation = "test.AnnFirst",
                            ),
                        "test/plugin/SecondProvider.java" to
                            simplePluginSource(
                                className = "SecondProvider",
                                id = "test.second",
                                annotation = "test.AnnSecond",
                            ),
                    ),
                serviceProviders =
                    listOf(
                        "test.plugin.SecondProvider",
                        "test.plugin.FirstProvider",
                    ),
            )

        DocPluginLoader.load(listOf(multiJar)).use { loaded ->
            assertThat(loaded.plugins.map { it.id })
                .containsExactly("test.second", "test.first")
                .inOrder()
            assertThat(loaded.plugins.map { it.supportedAnnotations })
                .containsExactly(setOf("test.AnnSecond"), setOf("test.AnnFirst"))
                .inOrder()
        }
    }

    @Test
    fun `isolates plugins from internal Metalava classes and host third-party dependencies`() {
        requirePluginLoadingSupported()
        val isolationPluginJar =
            compilePluginJar(
                jarName = "isolation-plugin.jar",
                sources =
                    mapOf(
                        "test/plugin/IsolationPlugin.java" to
                            """
                                package test.plugin;

                                import com.android.tools.metalava.api.docplugin.AnnotationDocPlugin;
                                import com.android.tools.metalava.api.docplugin.AnnotationDocSession;
                                import com.android.tools.metalava.api.docplugin.DocLookupContext;
                                import com.android.tools.metalava.api.docplugin.DocOutputSink;
                                import com.android.tools.metalava.api.docplugin.DocPluginInitContext;
                                import com.android.tools.metalava.api.docplugin.DocPluginSpi;
                                import com.android.tools.metalava.api.model.ApiAnnotation;
                                import com.android.tools.metalava.api.model.ApiItem;
                                import com.android.tools.metalava.api.reporter.ApiIssue;
                                import com.android.tools.metalava.api.reporter.ApiIssueCategory;
                                import com.android.tools.metalava.api.reporter.ApiSeverity;
                                import java.util.Collections;
                                import java.util.Set;

                                public final class IsolationPlugin implements AnnotationDocPlugin {
                                    @Override
                                    public String getId() {
                                        return "test.isolation";
                                    }

                                    @Override
                                    public int getSpiVersion() {
                                        return DocPluginSpi.SPI_VERSION;
                                    }

                                    @Override
                                    public Set<String> getSupportedAnnotations() {
                                        return Collections.singleton("test.Check");
                                    }

                                    @Override
                                    public AnnotationDocSession createSession(DocPluginInitContext context) {
                                        // Verify allowed host/JDK packages resolve cleanly.
                                        requireLoadable("com.android.tools.metalava.api.docplugin.AnnotationDocPlugin");
                                        requireLoadable("com.android.tools.metalava.api.model.ApiItem");
                                        requireLoadable("com.android.tools.metalava.api.reporter.ApiFileLocation");
                                        requireLoadable("com.android.tools.metalava.api.reporter.ApiDiagnostic");
                                        requireLoadable("com.android.tools.metalava.api.reporter.ApiIssue");
                                        requireLoadable("com.android.tools.metalava.api.reporter.ApiSeverity");
                                        requireLoadable("com.android.tools.metalava.api.reporter.ApiIssueCategory");
                                        requireLoadable("com.android.tools.metalava.api.reporter.ApiSuppressionMode");
                                        requireLoadable("com.android.tools.metalava.api.reporter.ApiIssueProvider");
                                        requireLoadable("com.android.tools.metalava.api.reporter.ApiIssueSet");

                                        // Exercise constructing an ApiIssue inside the isolated plugin ClassLoader.
                                        ApiIssue issue =
                                                ApiIssue.builder(
                                                                "IsolationCheck",
                                                                ApiSeverity.WARNING,
                                                                "Isolation smoke test")
                                                        .setCategory(ApiIssueCategory.DOCUMENTATION)
                                                        .build();
                                        if (!"IsolationCheck".equals(issue.getName())) {
                                            throw new AssertionError("Unexpected issue name: " + issue.getName());
                                        }
                                        requireLoadable("kotlin.Pair");
                                        requireLoadable("javax.xml.parsers.DocumentBuilderFactory");

                                        // Verify internal Metalava, docplugin subpackages, and host third-party classes are hidden.
                                        requireHidden("com.android.tools.metalava.model.Codebase");
                                        requireHidden("com.android.tools.metalava.reporter.FileLocation");
                                        requireHidden("com.android.tools.metalava.reporter.Issues");
                                        requireHidden("com.android.tools.metalava.doc.DocAnalyzer");
                                        requireHidden("com.android.tools.metalava.api.docplugin.internal.HiddenDocPluginSubpackageClass");
                                        requireHidden("com.google.gson.Gson");

                                        return new AnnotationDocSession() {
                                            @Override
                                            public void process(
                                                    ApiAnnotation annotation,
                                                    ApiItem target,
                                                    DocLookupContext lookup,
                                                    DocOutputSink sink) {}
                                        };
                                    }

                                    private void requireLoadable(String className) {
                                        try {
                                            Class.forName(className, false, getClass().getClassLoader());
                                        } catch (ClassNotFoundException e) {
                                            throw new AssertionError("Expected loadable: " + className, e);
                                        }
                                    }

                                    private void requireHidden(String className) {
                                        try {
                                            Class.forName(className, false, getClass().getClassLoader());
                                            throw new AssertionError("Expected ClassNotFoundException for: " + className);
                                        } catch (ClassNotFoundException expected) {
                                            // Expected.
                                        }
                                    }
                                }
                            """
                                .trimIndent(),
                    ),
                serviceProviders = listOf("test.plugin.IsolationPlugin"),
            )

        DocPluginLoader.load(listOf(isolationPluginJar)).use { loaded ->
            val plugin = loaded.plugins.single()
            plugin.createSession(noOpInitContext()).close()
        }
    }

    @Test
    fun `isolates bundled dependencies between separate plugin JARs`() {
        requirePluginLoadingSupported()
        val jar1 =
            compilePluginJar(
                jarName = "bundled-v1.jar",
                sources =
                    mapOf(
                        "test/shared/BundledDep.java" to
                            """
                                package test.shared;

                                public final class BundledDep {
                                    public static String version() {
                                        return "v1";
                                    }
                                }
                            """
                                .trimIndent(),
                        "test/plugin/PluginOne.java" to
                            bundledDepPluginSource(className = "PluginOne", id = "test.one"),
                    ),
                serviceProviders = listOf("test.plugin.PluginOne"),
            )

        val jar2 =
            compilePluginJar(
                jarName = "bundled-v2.jar",
                sources =
                    mapOf(
                        "test/shared/BundledDep.java" to
                            """
                                package test.shared;

                                public final class BundledDep {
                                    public static String version() {
                                        return "v2";
                                    }
                                }
                            """
                                .trimIndent(),
                        "test/plugin/PluginTwo.java" to
                            bundledDepPluginSource(className = "PluginTwo", id = "test.two"),
                    ),
                serviceProviders = listOf("test.plugin.PluginTwo"),
            )

        DocPluginLoader.load(listOf(jar1, jar2)).use { loaded ->
            val reportedVersions = mutableListOf<String>()
            for (plugin in loaded.plugins) {
                plugin
                    .createSession(
                        object : DocPluginInitContext {
                            override fun stringOption(key: String): String? = null

                            override fun fileOption(key: String): File? = null

                            override fun hasManifest(): Boolean = false

                            override fun reportConfigError(message: String) {
                                reportedVersions.add(message)
                            }
                        }
                    )
                    .close()
            }
            assertThat(reportedVersions).containsExactly("v1", "v2").inOrder()
        }
    }

    @Test
    fun `fails fast on missing JAR`() {
        requirePluginLoadingSupported()
        val missingJar = File(tempFolder.root, "does-not-exist.jar")
        val exception =
            assertThrows(MetalavaCliException::class.java) {
                DocPluginLoader.load(listOf(missingJar))
            }
        assertThat(exception.stderr).contains("Doc plugin JAR does not exist or is not readable")
    }

    @Test
    fun `fails fast when JAR declares no service providers`() {
        requirePluginLoadingSupported()
        val emptyJar =
            compilePluginJar(
                jarName = "no-service.jar",
                sources =
                    mapOf(
                        "test/plugin/Unused.java" to
                            """
                                package test.plugin;

                                public final class Unused {}
                            """
                                .trimIndent(),
                    ),
                serviceProviders = emptyList(),
            )
        val exception =
            assertThrows(MetalavaCliException::class.java) {
                DocPluginLoader.load(listOf(emptyJar))
            }
        assertThat(exception.stderr)
            .contains("declares no META-INF/services/${AnnotationDocPlugin::class.java.name}")
    }

    @Test
    fun `fails fast on duplicate plugin ID`() {
        requirePluginLoadingSupported()
        val jar1 =
            compilePluginJar(
                jarName = "dup1.jar",
                sources =
                    mapOf(
                        "test/plugin/Dup1.java" to
                            simplePluginSource(
                                className = "Dup1",
                                id = "test.dup",
                                annotation = "test.Ann1",
                            ),
                    ),
                serviceProviders = listOf("test.plugin.Dup1"),
            )
        val jar2 =
            compilePluginJar(
                jarName = "dup2.jar",
                sources =
                    mapOf(
                        "test/plugin/Dup2.java" to
                            simplePluginSource(
                                className = "Dup2",
                                id = "test.dup",
                                annotation = "test.Ann2",
                            ),
                    ),
                serviceProviders = listOf("test.plugin.Dup2"),
            )

        val exception =
            assertThrows(MetalavaCliException::class.java) {
                DocPluginLoader.load(listOf(jar1, jar2))
            }
        assertThat(exception.stderr).contains("Duplicate doc plugin id 'test.dup'")
    }

    @Test
    fun `fails fast on invalid plugin ID`() {
        requirePluginLoadingSupported()
        val badIdJar =
            compilePluginJar(
                jarName = "bad-id.jar",
                sources =
                    mapOf(
                        "test/plugin/BadIdPlugin.java" to
                            simplePluginSource(
                                className = "BadIdPlugin",
                                id = "bad:id",
                                annotation = "test.Ann",
                            ),
                    ),
                serviceProviders = listOf("test.plugin.BadIdPlugin"),
            )

        val exception =
            assertThrows(MetalavaCliException::class.java) {
                DocPluginLoader.load(listOf(badIdJar))
            }
        assertThat(exception.stderr).contains("Invalid doc plugin id 'bad:id'")
    }

    @Test
    fun `fails fast on incompatible SPI version`() {
        requirePluginLoadingSupported()
        val futureSpiJar =
            compilePluginJar(
                jarName = "future-spi.jar",
                sources =
                    mapOf(
                        "test/plugin/FutureSpiPlugin.java" to
                            """
                                package test.plugin;

                                import com.android.tools.metalava.api.docplugin.AnnotationDocPlugin;
                                import com.android.tools.metalava.api.docplugin.AnnotationDocSession;
                                import com.android.tools.metalava.api.docplugin.DocLookupContext;
                                import com.android.tools.metalava.api.docplugin.DocOutputSink;
                                import com.android.tools.metalava.api.docplugin.DocPluginInitContext;
                                import com.android.tools.metalava.api.model.ApiAnnotation;
                                import com.android.tools.metalava.api.model.ApiItem;
                                import java.util.Collections;
                                import java.util.Set;

                                public final class FutureSpiPlugin implements AnnotationDocPlugin {
                                    @Override
                                    public String getId() {
                                        return "test.future";
                                    }

                                    @Override
                                    public int getSpiVersion() {
                                        return 99;
                                    }

                                    @Override
                                    public Set<String> getSupportedAnnotations() {
                                        return Collections.singleton("test.Ann");
                                    }

                                    @Override
                                    public AnnotationDocSession createSession(DocPluginInitContext context) {
                                        return new AnnotationDocSession() {
                                            @Override
                                            public void process(
                                                    ApiAnnotation annotation,
                                                    ApiItem target,
                                                    DocLookupContext lookup,
                                                    DocOutputSink sink) {}
                                        };
                                    }
                                }
                            """
                                .trimIndent(),
                    ),
                serviceProviders = listOf("test.plugin.FutureSpiPlugin"),
            )

        val exception =
            assertThrows(MetalavaCliException::class.java) {
                DocPluginLoader.load(listOf(futureSpiJar))
            }
        assertThat(exception.stderr)
            .contains("targets SPI version 99, but Metalava requires SPI version 1")
    }

    @Test
    fun `fails fast on broken META-INF services entry`() {
        requirePluginLoadingSupported()
        val brokenJar =
            compilePluginJar(
                jarName = "broken-service.jar",
                sources =
                    mapOf(
                        "test/plugin/Placeholder.java" to
                            "package test.plugin; public final class Placeholder {}",
                    ),
                serviceProviders = listOf("test.plugin.DoesNotExist"),
            )

        val exception =
            assertThrows(MetalavaCliException::class.java) {
                DocPluginLoader.load(listOf(brokenJar))
            }
        assertThat(exception.stderr).contains("Failed to load doc plugin from $brokenJar")
        assertThat(exception.cause).isInstanceOf(ServiceConfigurationError::class.java)
    }

    @Test
    fun `fails fast when Java plugin returns null id`() {
        requirePluginLoadingSupported()
        val nullIdJar =
            compilePluginJar(
                jarName = "null-id.jar",
                sources =
                    mapOf(
                        "test/plugin/NullIdPlugin.java" to
                            """
                                package test.plugin;

                                import com.android.tools.metalava.api.docplugin.AnnotationDocPlugin;
                                import com.android.tools.metalava.api.docplugin.AnnotationDocSession;
                                import com.android.tools.metalava.api.docplugin.DocLookupContext;
                                import com.android.tools.metalava.api.docplugin.DocOutputSink;
                                import com.android.tools.metalava.api.docplugin.DocPluginInitContext;
                                import com.android.tools.metalava.api.docplugin.DocPluginSpi;
                                import com.android.tools.metalava.api.model.ApiAnnotation;
                                import com.android.tools.metalava.api.model.ApiItem;
                                import java.util.Collections;
                                import java.util.Set;

                                public final class NullIdPlugin implements AnnotationDocPlugin {
                                    @Override
                                    public String getId() {
                                        return null;
                                    }

                                    @Override
                                    public int getSpiVersion() {
                                        return DocPluginSpi.SPI_VERSION;
                                    }

                                    @Override
                                    public Set<String> getSupportedAnnotations() {
                                        return Collections.singleton("test.Ann");
                                    }

                                    @Override
                                    public AnnotationDocSession createSession(DocPluginInitContext context) {
                                        return new AnnotationDocSession() {
                                            @Override
                                            public void process(
                                                    ApiAnnotation annotation,
                                                    ApiItem target,
                                                    DocLookupContext lookup,
                                                    DocOutputSink sink) {}
                                        };
                                    }
                                }
                            """
                                .trimIndent(),
                    ),
                serviceProviders = listOf("test.plugin.NullIdPlugin"),
            )

        val exception =
            assertThrows(MetalavaCliException::class.java) {
                DocPluginLoader.load(listOf(nullIdJar))
            }
        assertThat(exception.stderr).contains("Invalid doc plugin id 'null' loaded from $nullIdJar")
    }

    private fun noOpInitContext(): DocPluginInitContext =
        object : DocPluginInitContext {
            override fun stringOption(key: String): String? = null

            override fun fileOption(key: String): File? = null

            override fun hasManifest(): Boolean = false

            override fun reportConfigError(message: String) {}
        }

    private fun simplePluginSource(
        className: String,
        id: String,
        annotation: String,
    ): String =
        """
            package test.plugin;

            import com.android.tools.metalava.api.docplugin.AnnotationDocPlugin;
            import com.android.tools.metalava.api.docplugin.AnnotationDocSession;
            import com.android.tools.metalava.api.docplugin.DocLookupContext;
            import com.android.tools.metalava.api.docplugin.DocOutputSink;
            import com.android.tools.metalava.api.docplugin.DocPluginInitContext;
            import com.android.tools.metalava.api.docplugin.DocPluginSpi;
            import com.android.tools.metalava.api.model.ApiAnnotation;
            import com.android.tools.metalava.api.model.ApiItem;
            import java.util.Collections;
            import java.util.Set;

            public final class $className implements AnnotationDocPlugin {
                @Override
                public String getId() {
                    return "$id";
                }

                @Override
                public int getSpiVersion() {
                    return DocPluginSpi.SPI_VERSION;
                }

                @Override
                public Set<String> getSupportedAnnotations() {
                    return Collections.singleton("$annotation");
                }

                @Override
                public AnnotationDocSession createSession(DocPluginInitContext context) {
                    return new AnnotationDocSession() {
                        @Override
                        public void process(
                                ApiAnnotation annotation,
                                ApiItem target,
                                DocLookupContext lookup,
                                DocOutputSink sink) {}
                    };
                }
            }
        """
            .trimIndent()

    private fun bundledDepPluginSource(
        className: String,
        id: String,
    ): String =
        """
            package test.plugin;

            import com.android.tools.metalava.api.docplugin.AnnotationDocPlugin;
            import com.android.tools.metalava.api.docplugin.AnnotationDocSession;
            import com.android.tools.metalava.api.docplugin.DocLookupContext;
            import com.android.tools.metalava.api.docplugin.DocOutputSink;
            import com.android.tools.metalava.api.docplugin.DocPluginInitContext;
            import com.android.tools.metalava.api.docplugin.DocPluginSpi;
            import com.android.tools.metalava.api.model.ApiAnnotation;
            import com.android.tools.metalava.api.model.ApiItem;
            import java.util.Collections;
            import java.util.Set;
            import test.shared.BundledDep;

            public final class $className implements AnnotationDocPlugin {
                @Override
                public String getId() {
                    return "$id";
                }

                @Override
                public int getSpiVersion() {
                    return DocPluginSpi.SPI_VERSION;
                }

                @Override
                public Set<String> getSupportedAnnotations() {
                    return Collections.singleton("test.Ann");
                }

                @Override
                public AnnotationDocSession createSession(DocPluginInitContext context) {
                    context.reportConfigError(BundledDep.version());
                    return new AnnotationDocSession() {
                        @Override
                        public void process(
                                ApiAnnotation annotation,
                                ApiItem target,
                                DocLookupContext lookup,
                                DocOutputSink sink) {}
                    };
                }
            }
        """
            .trimIndent()

    /** Compiles [sources] into a real test plugin JAR under [tempFolder]. */
    private fun compilePluginJar(
        jarName: String,
        sources: Map<String, String>,
        serviceProviders: List<String>,
    ): File =
        compileDocPluginJar(
            workDir = tempFolder.newFolder("work-${jarName.removeSuffix(".jar")}"),
            jarName = jarName,
            sources = sources,
            serviceProviders = serviceProviders,
        )
}
