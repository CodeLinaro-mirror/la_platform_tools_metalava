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

package com.android.tools.metalava.apitracking

import com.android.tools.metalava.TestMetalavaWorkspace
import com.google.common.truth.Truth.assertThat
import com.google.gson.JsonParser
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Gradle TestKit functional tests verifying the `metalavaDistribution`, `apiTrackingSources`, and
 * `apiTrackingCompileClasspath` consumable variants exposed for self-hosted API tracking.
 */
class ApiTrackingConfigurationsTest {

    @get:Rule val tempFolder = TemporaryFolder()

    @Test
    fun `metalavaDistribution resolves installDist from leaf dependency without cycles`() {
        val workspace = TestMetalavaWorkspace.create(tempFolder)

        workspace.addSubproject(
            path = ":leaf",
            buildScript =
                """
                    import com.android.tools.metalava.apitracking.METALAVA_DISTRIBUTION_CATEGORY
                    import org.gradle.api.attributes.Category

                    plugins {
                        `java-library`
                        id("metalava-build-plugin")
                    }

                    val toolScope = configurations.dependencyScope("metalavaToolScope")
                    val toolDist =
                        configurations.resolvable("metalavaToolDist") {
                            extendsFrom(toolScope)
                            isTransitive = false
                            attributes {
                                attribute(
                                    Category.CATEGORY_ATTRIBUTE,
                                    objects.named(METALAVA_DISTRIBUTION_CATEGORY),
                                )
                            }
                        }

                    dependencies {
                        add(toolScope.name, project(":cli"))
                    }

                    tasks.register("inspectDist") {
                        val distDirs = toolDist.map { it.incoming.files }
                        inputs.files(distDirs)
                        doLast {
                            val dir = distDirs.get().singleFile
                            val libJars =
                                dir.resolve("lib").listFiles().orEmpty().map { it.name }.sorted()
                            println("DIST_DIR=${'$'}{dir.name}")
                            println("DIST_JARS=${'$'}{libJars.joinToString(",")}")
                        }
                    }
                """
                    .trimIndent(),
            sources =
                mapOf(
                    "src/main/java/leaf/LeafApi.java" to
                        """
                            package leaf;

                            public class LeafApi {
                                public static String value() {
                                    return "leaf";
                                }
                            }
                        """
                            .trimIndent(),
                ),
        )

        workspace.addSubproject(
            path = ":cli",
            buildScript =
                """
                    import com.android.tools.metalava.apitracking.METALAVA_DISTRIBUTION_CATEGORY
                    import com.android.tools.metalava.apitracking.METALAVA_DISTRIBUTION_CONFIGURATION
                    import org.gradle.api.attributes.Category

                    plugins {
                        application
                        id("metalava-build-plugin")
                    }

                    application {
                        mainClass.set("cli.Main")
                    }

                    dependencies {
                        implementation(project(":leaf"))
                    }

                    configurations.consumable(METALAVA_DISTRIBUTION_CONFIGURATION) {
                        attributes {
                            attribute(
                                Category.CATEGORY_ATTRIBUTE,
                                objects.named(METALAVA_DISTRIBUTION_CATEGORY),
                            )
                        }
                        outgoing.artifact(tasks.named("installDist"))
                    }
                """
                    .trimIndent(),
            sources =
                mapOf(
                    "src/main/java/cli/Main.java" to
                        """
                            package cli;

                            import leaf.LeafApi;

                            public class Main {
                                public static void main(String[] args) {
                                    System.out.println(LeafApi.value());
                                }
                            }
                        """
                            .trimIndent(),
                ),
        )

        val firstRun = workspace.run(":leaf:inspectDist", "--configuration-cache")
        assertThat(firstRun.output).contains("DIST_DIR=cli")
        assertThat(firstRun.output).contains("cli-${TestMetalavaWorkspace.TEST_VERSION}.jar")
        assertThat(firstRun.output).contains("leaf-${TestMetalavaWorkspace.TEST_VERSION}.jar")

        val secondRun = workspace.run(":leaf:inspectDist", "--configuration-cache")
        assertThat(secondRun.output).contains("Configuration cache entry reused")
    }

    @Test
    fun `apiTrackingSources exposes main java, kotlin, and generated sources only`() {
        val workspace =
            TestMetalavaWorkspace.create(
                tempFolder,
                rootBuildScript =
                    """
                        import com.android.tools.metalava.apitracking.METALAVA_API_SOURCES_CATEGORY
                        import org.gradle.api.attributes.Category

                        plugins {
                            id("metalava-build-plugin") apply false
                        }

                        val sourcesScope = configurations.dependencyScope("trackedSourcesScope")
                        val trackedSources =
                            configurations.resolvable("trackedSources") {
                                extendsFrom(sourcesScope)
                                isTransitive = false
                                attributes {
                                    attribute(
                                        Category.CATEGORY_ATTRIBUTE,
                                        objects.named(METALAVA_API_SOURCES_CATEGORY),
                                    )
                                }
                            }

                        dependencies {
                            add(sourcesScope.name, project(":lib"))
                        }

                        tasks.register("dumpTrackedSources") {
                            val sourceDirs =
                                objects.fileCollection().from(trackedSources.map { it.incoming.files })
                            inputs.files(sourceDirs)
                            doLast {
                                val names = sourceDirs.asFileTree.files.map { it.name }.sorted()
                                println("TRACKED_FILES=${'$'}{names.joinToString(",")}")
                            }
                        }
                    """
                        .trimIndent(),
            )

        workspace.addSubproject(
            path = ":lib",
            buildScript =
                """
                    plugins {
                        `java-library`
                        `java-test-fixtures`
                        id("org.jetbrains.kotlin.jvm")
                        id("metalava-build-plugin")
                    }

                    val generateExtraSources =
                        tasks.register("generateExtraSources") {
                            val outDir = layout.buildDirectory.dir("generated/extra-src")
                            outputs.dir(outDir)
                            doLast {
                                val file = outDir.get().asFile.resolve("pkg/GeneratedMain.java")
                                file.parentFile.mkdirs()
                                file.writeText("package pkg; public class GeneratedMain {}")
                            }
                        }

                    sourceSets.named("main") {
                        java.srcDir(generateExtraSources)
                    }
                """
                    .trimIndent(),
            sources =
                mapOf(
                    "src/main/java/pkg/JavaMain.java" to "package pkg; public class JavaMain {}",
                    "src/main/kotlin/pkg/KotlinMain.kt" to "package pkg\nclass KotlinMain\n",
                    "src/main/resources/ignored.txt" to "resource content",
                    "src/test/java/pkg/TestOnly.java" to "package pkg; public class TestOnly {}",
                    "src/testFixtures/java/pkg/FixtureOnly.java" to
                        "package pkg; public class FixtureOnly {}",
                ),
        )

        val result = workspace.run(":dumpTrackedSources", "--configuration-cache")
        assertThat(result.output)
            .contains("TRACKED_FILES=GeneratedMain.java,JavaMain.java,KotlinMain.kt")
        assertThat(result.output).doesNotContain("ignored.txt")
        assertThat(result.output).doesNotContain("TestOnly.java")
        assertThat(result.output).doesNotContain("FixtureOnly.java")

        val secondResult = workspace.run(":dumpTrackedSources", "--configuration-cache")
        assertThat(secondResult.output).contains("Configuration cache entry reused")
        assertThat(secondResult.output)
            .contains("TRACKED_FILES=GeneratedMain.java,JavaMain.java,KotlinMain.kt")
    }

    @Test
    fun `apiTrackingCompileClasspath resolves all compile scopes without leaking into publishing`() {
        val workspace =
            TestMetalavaWorkspace.create(
                tempFolder,
                rootBuildScript =
                    """
                        import com.android.tools.metalava.apitracking.METALAVA_API_COMPILE_CLASSPATH_CATEGORY
                        import com.android.tools.metalava.apitracking.configureApiTrackingAttributesSchema
                        import org.gradle.api.artifacts.component.ProjectComponentIdentifier
                        import org.gradle.api.attributes.Bundling
                        import org.gradle.api.attributes.Category
                        import org.gradle.api.attributes.LibraryElements
                        import org.gradle.api.attributes.Usage
                        import org.gradle.api.attributes.java.TargetJvmEnvironment
                        import org.gradle.api.attributes.java.TargetJvmVersion
                        import org.gradle.api.plugins.JvmEcosystemPlugin

                        plugins {
                            id("metalava-build-plugin") apply false
                        }

                        apply<JvmEcosystemPlugin>()
                        configureApiTrackingAttributesSchema(project)

                        val trackedPaths = setOf(":tracked-a", ":tracked-b")
                        val cpScope = configurations.dependencyScope("trackedCpScope")
                        val trackedCp =
                            configurations.resolvable("trackedCp") {
                                extendsFrom(cpScope)
                                attributes {
                                    attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_API))
                                    attribute(
                                        Category.CATEGORY_ATTRIBUTE,
                                        objects.named(METALAVA_API_COMPILE_CLASSPATH_CATEGORY),
                                    )
                                    attribute(
                                        Bundling.BUNDLING_ATTRIBUTE,
                                        objects.named(Bundling.EXTERNAL),
                                    )
                                    attribute(
                                        LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE,
                                        objects.named(LibraryElements.JAR),
                                    )
                                    attribute(
                                        TargetJvmEnvironment.TARGET_JVM_ENVIRONMENT_ATTRIBUTE,
                                        objects.named(TargetJvmEnvironment.STANDARD_JVM),
                                    )
                                    attribute(TargetJvmVersion.TARGET_JVM_VERSION_ATTRIBUTE, 17)
                                }
                            }

                        dependencies {
                            add(cpScope.name, project(":tracked-a"))
                            add(cpScope.name, project(":tracked-b"))
                        }

                        tasks.register("dumpTrackedClasspath") {
                            val filteredFiles =
                                trackedCp.map { config ->
                                    config.incoming
                                        .artifactView {
                                            componentFilter { id ->
                                                (id as? ProjectComponentIdentifier)?.projectPath !in
                                                    trackedPaths
                                            }
                                        }
                                        .files
                                }
                            inputs.files(filteredFiles)
                            doLast {
                                val jars = filteredFiles.get().files.map { it.name }.sorted()
                                println("CLASSPATH_JARS=${'$'}{jars.joinToString(",")}")
                            }
                        }
                    """
                        .trimIndent(),
            )

        workspace.publishExternalLibrary(
            group = "com.example",
            artifact = "api-dep",
            version = "1.0",
            packageName = "ext.api",
            className = "ApiDep",
            source = "package ext.api; public class ApiDep {}",
        )
        workspace.publishExternalLibrary(
            group = "com.example",
            artifact = "impl-dep",
            version = "1.0",
            packageName = "ext.impl",
            className = "ImplDep",
            source = "package ext.impl; public class ImplDep {}",
        )
        workspace.publishExternalLibrary(
            group = "com.example",
            artifact = "compile-only-dep",
            version = "1.0",
            packageName = "ext.co",
            className = "CompileOnlyDep",
            source = "package ext.co; public class CompileOnlyDep {}",
        )

        workspace.addSubproject(
            path = ":embedded-api",
            buildScript =
                """
                    plugins {
                        `java-library`
                        id("metalava-build-plugin")
                    }
                """
                    .trimIndent(),
            sources =
                mapOf(
                    "src/main/java/emb/EmbeddedType.java" to
                        "package emb; public interface EmbeddedType {}",
                ),
        )

        workspace.addSubproject(
            path = ":dep-lib",
            buildScript =
                """
                    plugins {
                        `java-library`
                        id("metalava-build-plugin")
                        `maven-publish`
                    }
                """
                    .trimIndent(),
            sources =
                mapOf(
                    "src/main/java/dep/DepLibType.java" to
                        "package dep; public class DepLibType {}",
                ),
        )

        workspace.addSubproject(
            path = ":tracked-a",
            buildScript =
                """
                    plugins {
                        `java-library`
                        id("metalava-build-plugin")
                        `maven-publish`
                    }

                    dependencies {
                        api("com.example:api-dep:1.0")
                        implementation(project(":dep-lib"))
                        compileOnly("com.example:compile-only-dep:1.0")
                        embedApi(project(":embedded-api"))
                    }
                """
                    .trimIndent(),
            sources =
                mapOf(
                    "src/main/java/a/TrackedA.java" to
                        """
                            package a;

                            import dep.DepLibType;
                            import emb.EmbeddedType;
                            import ext.api.ApiDep;
                            import ext.co.CompileOnlyDep;

                            public class TrackedA implements EmbeddedType {
                                public ApiDep apiDep() { return null; }
                                DepLibType depLib() { return null; }
                                CompileOnlyDep compileOnly() { return null; }
                            }
                        """
                            .trimIndent(),
                ),
        )

        workspace.addSubproject(
            path = ":tracked-b",
            buildScript =
                """
                    import com.android.tools.metalava.apitracking.configureApiTrackingAttributesSchema

                    plugins {
                        `java-library`
                        id("metalava-build-plugin")
                        `maven-publish`
                    }

                    // Register the API tracking schema on a JVM consumer project so
                    // :tracked-b:compileJava exercises the one-way Category compatibility rule
                    // and verifies normal JVM compilation still selects apiElements cleanly.
                    configureApiTrackingAttributesSchema(project)

                    dependencies {
                        implementation(project(":tracked-a"))
                        implementation("com.example:impl-dep:1.0")
                    }
                """
                    .trimIndent(),
            sources =
                mapOf(
                    "src/main/java/b/TrackedB.java" to
                        """
                            package b;

                            import a.TrackedA;
                            import ext.impl.ImplDep;

                            public class TrackedB {
                                TrackedA a() { return null; }
                                ImplDep impl() { return null; }
                            }
                        """
                            .trimIndent(),
                ),
        )

        val result =
            workspace.run(
                ":dumpTrackedClasspath",
                ":tracked-a:publish",
                ":tracked-b:compileJava",
                "--configuration-cache",
            )
        val classpathLine = result.output.lineSequence().first { it.startsWith("CLASSPATH_JARS=") }
        val jars = classpathLine.removePrefix("CLASSPATH_JARS=").split(",")
        assertThat(jars)
            .containsExactly(
                "api-dep-1.0.jar",
                "compile-only-dep-1.0.jar",
                "dep-lib-${TestMetalavaWorkspace.TEST_VERSION}.jar",
                "embedded-api-${TestMetalavaWorkspace.TEST_VERSION}.jar",
                "impl-dep-1.0.jar",
            )

        // Verify published Gradle Module Metadata does not expose API-tracking variants.
        val moduleFile =
            File(
                workspace.publishedArtifactDir("tracked-a"),
                "tracked-a-${TestMetalavaWorkspace.TEST_VERSION}.module",
            )
        val moduleJson = JsonParser.parseString(moduleFile.readText()).asJsonObject
        val variantNames =
            moduleJson.getAsJsonArray("variants").map { it.asJsonObject.get("name").asString }
        assertThat(variantNames).containsExactly("apiElements", "runtimeElements")

        // Verify Configuration Cache reuse on a second invocation with the same task list.
        val secondRun =
            workspace.run(
                ":dumpTrackedClasspath",
                ":tracked-a:publish",
                ":tracked-b:compileJava",
                "--configuration-cache",
            )
        assertThat(secondRun.output).contains("Configuration cache entry reused")
    }
}
