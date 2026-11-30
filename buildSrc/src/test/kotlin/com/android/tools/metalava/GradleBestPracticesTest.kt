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

package com.android.tools.metalava

import com.google.common.truth.Truth.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Functional tests verifying that Metalava's `buildSrc` plugins and build setup helpers comply with
 * Gradle 9 best practices without emitting deprecation warnings.
 */
class GradleBestPracticesTest {

    @get:Rule val tempFolder = TemporaryFolder()

    @Test
    fun `metalava-build-plugin and aggregate build info emit no Gradle deprecation warnings`() {
        val workspace = TestMetalavaWorkspace.create(tempFolder)
        workspace.addSubproject(
            path = ":sample-lib",
            buildScript =
                """
                    plugins {
                        `java-library`
                        `maven-publish`
                        id("metalava-build-plugin")
                    }
                """
                    .trimIndent(),
            sources =
                mapOf(
                    "src/main/java/sample/Sample.java" to "package sample; public class Sample {}"
                ),
        )

        // TODO(b/591133410): Expect run(...) to succeed once MetalavaBuildPlugin and
        //  setUpAggregateBuildInfoFileTask stop passing Project objects as dependency notations.
        val result =
            workspace.runAndFail(
                ":createAggregateBuildInfoFiles",
                "--dry-run",
                "--warning-mode=fail",
                "--no-configuration-cache",
            )
        assertThat(result.output)
            .contains("Using a Project object as a dependency notation has been deprecated.")
    }

    @Test
    fun `metalava-model-provider-plugin emits no Gradle deprecation warnings`() {
        val workspace = TestMetalavaWorkspace.create(tempFolder)
        for (path in listOf(":metalava-model", ":metalava-reporter", ":metalava-model-testsuite")) {
            workspace.addSubproject(
                path = path,
                buildScript =
                    """
                        plugins {
                            `java-library`
                            id("metalava-build-plugin")
                        }
                    """
                        .trimIndent(),
            )
        }
        workspace.addSubproject(
            path = ":metalava-model-sample",
            buildScript =
                """
                    plugins {
                        `java-library`
                        id("metalava-build-plugin")
                        id("metalava-model-provider-plugin")
                    }
                """
                    .trimIndent(),
        )

        // TODO(b/591133410): Expect run(...) to succeed once MetalavaModelProviderPlugin stops
        //  passing Project objects as dependency notations.
        val result =
            workspace.runAndFail(
                ":metalava-model-sample:test",
                "--dry-run",
                "--warning-mode=fail",
                "--no-configuration-cache",
            )
        assertThat(result.output)
            .contains("Using a Project object as a dependency notation has been deprecated.")
    }
}
