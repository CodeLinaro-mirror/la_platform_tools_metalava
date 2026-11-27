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
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Gradle TestKit functional tests verifying the consumable variants exposed for self-hosted API
 * tracking.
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
}
