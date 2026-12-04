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
import com.android.tools.metalava.TestMetalavaWorkspace.Companion.writeFile
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.io.File
import org.gradle.testkit.runner.TaskOutcome
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * End-to-end Gradle TestKit functional tests for the `metalava-api-tracking` convention plugin.
 *
 * Uses a self-contained synthetic `:metalava` CLI subproject implementing the exact Metalava CLI
 * contract so tests execute fast, offline, and without circular build ordering while exercising the
 * real `metalavaDistribution` variant, `ExecOperations.javaexec`, Configuration Cache, and Build
 * Cache paths.
 */
class MetalavaApiTrackingPluginTest {

    @get:Rule val tempFolder = TemporaryFolder()

    @Test
    fun `single-module updateApi generates signature, preserves format, supports override, and reuses caches`() {
        val workspace = createTrackingWorkspace()
        addTrackedSingleModule(workspace, version = "1.0", apiLintEnabled = false)

        val updateResult = workspace.run(":lib:updateApi", "--configuration-cache", "--build-cache")
        assertThat(updateResult.task(":lib:updatePublicApi")?.outcome)
            .isEqualTo(TaskOutcome.SUCCESS)
        val currentApiFile = File(workspace.projectDir, "lib/api-surfaces/current.txt")
        assertThat(currentApiFile.isFile).isTrue()
        assertThat(currentApiFile.readText()).contains("// Signature format: 6.0")
        assertThat(currentApiFile.readText()).contains("API_SYMBOL:LibApi.hello")

        // Preserves existing multi-line format header on routine updates unless -PmetalavaApiFormat
        // overrides it.
        currentApiFile.writeText(
            currentApiFile
                .readText()
                .replace(
                    "// Signature format: 6.0",
                    "// Signature format: 5.0\n// - kotlin-name-type-order=yes"
                )
        )
        writeFile(
            workspace.projectDir,
            "lib/src/main/java/lib/LibApi.java",
            """
                package lib;

                // API_SYMBOL:LibApi.hello
                // API_SYMBOL:LibApi.added
                public class LibApi {}
            """
                .trimIndent(),
        )
        workspace.run(":lib:updateApi", "--configuration-cache")
        assertThat(currentApiFile.readText()).contains("// Signature format: 5.0")
        assertThat(currentApiFile.readText()).contains("// - kotlin-name-type-order=yes")
        assertThat(currentApiFile.readText()).contains("API_SYMBOL:LibApi.added")

        // Running generatePublicApi immediately after a routine updateApi leaves it UP-TO-DATE
        // because ExtractApiFormatHeaderTask isolates GenerateApiTask from body-only edits.
        val upToDateGen = workspace.run(":lib:generatePublicApi", "--configuration-cache")
        assertThat(upToDateGen.task(":lib:generatePublicApi")?.outcome)
            .isEqualTo(TaskOutcome.UP_TO_DATE)

        workspace.run(":lib:updateApi", "-PmetalavaApiFormat=6.0", "--configuration-cache")
        assertThat(currentApiFile.readText()).contains("// Signature format: 6.0")
        assertThat(currentApiFile.readText()).doesNotContain("kotlin-name-type-order=yes")

        // Verify Build Cache (FROM-CACHE) and Configuration Cache reuse on generatePublicApi.
        workspace.run(":lib:generatePublicApi", "--configuration-cache", "--build-cache")
        File(workspace.outDir, "metalava/lib/build/api").deleteRecursively()
        val cachedRun =
            workspace.run(":lib:generatePublicApi", "--configuration-cache", "--build-cache")
        assertThat(cachedRun.output).contains("Configuration cache entry reused")
        assertThat(cachedRun.task(":lib:generatePublicApi")?.outcome)
            .isEqualTo(TaskOutcome.FROM_CACHE)
    }

    @Test
    fun `checkApiCurrent detects missing and stale files, supports combined updateApi checkApi, and reuses caches`() {
        val workspace = createTrackingWorkspace()
        addTrackedSingleModule(workspace, version = "1.0", apiLintEnabled = false)

        // Missing checked-in file fails with an actionable updateApi command hint.
        val missingResult = workspace.runAndFail(":lib:checkApi", "--configuration-cache")
        assertThat(missingResult.output)
            .contains("Checked-in API file 'api-surfaces/current.txt' does not exist")
        assertThat(missingResult.output).contains("./gradlew :lib:updateApi")

        // Combined updateApi + checkApi succeeds in one invocation even before
        // api-surfaces/current.txt
        // exists and with Configuration Cache enabled.
        val combinedCreate =
            workspace.run(":lib:updateApi", ":lib:checkApi", "--configuration-cache")
        assertThat(combinedCreate.task(":lib:updatePublicApi")?.outcome)
            .isEqualTo(TaskOutcome.SUCCESS)
        assertThat(combinedCreate.task(":lib:checkPublicApiCurrent")?.outcome)
            .isEqualTo(TaskOutcome.SUCCESS)

        // :lib:check executes checkApi and passes cleanly.
        val cleanCheck =
            workspace.run(":lib:check", "-x", ":lib:lint", "--configuration-cache", "--build-cache")
        assertThat(cleanCheck.task(":lib:checkApi")?.outcome)
            .isAnyOf(TaskOutcome.SUCCESS, TaskOutcome.UP_TO_DATE)

        // Editing source without running updateApi fails with a unified diff and update hint.
        writeFile(
            workspace.projectDir,
            "lib/src/main/java/lib/LibApi.java",
            """
                package lib;

                // API_SYMBOL:LibApi.hello
                // API_SYMBOL:LibApi.added
                public class LibApi {}
            """
                .trimIndent(),
        )
        val diffFailure = workspace.runAndFail(":lib:checkApi", "--configuration-cache")
        assertThat(diffFailure.output).contains("--- api-surfaces/current.txt")
        assertThat(diffFailure.output).contains("+API_SYMBOL:LibApi.added")
        assertThat(diffFailure.output).contains("./gradlew :lib:updateApi")

        // Combined updateApi + checkApi succeeds on a stale file as well (ordered via
        // mustRunAfter).
        val combinedUpdate =
            workspace.run(":lib:updateApi", ":lib:checkApi", "--configuration-cache")
        assertThat(combinedUpdate.task(":lib:checkPublicApiCurrent")?.outcome)
            .isEqualTo(TaskOutcome.SUCCESS)

        // Follow-up checkApi after a routine updateApi keeps generatePublicApi UP-TO-DATE.
        writeFile(
            workspace.projectDir,
            "lib/src/main/java/lib/LibApi.java",
            """
                package lib;

                // API_SYMBOL:LibApi.hello
                // API_SYMBOL:LibApi.added
                // API_SYMBOL:LibApi.extra
                public class LibApi {}
            """
                .trimIndent(),
        )
        workspace.run(":lib:updateApi", "--configuration-cache", "--build-cache")
        val incrementalCheck =
            workspace.run(":lib:checkApi", "--configuration-cache", "--build-cache")
        assertThat(incrementalCheck.task(":lib:generatePublicApi")?.outcome)
            .isEqualTo(TaskOutcome.UP_TO_DATE)
        assertThat(incrementalCheck.task(":lib:checkPublicApiCurrent")?.outcome)
            .isEqualTo(TaskOutcome.SUCCESS)

        // Cleaning build/api verifies FROM-CACHE on generatePublicApi, fast local re-check on
        // checkPublicApiCurrent, Configuration Cache reuse, and UP-TO-DATE on a repeat run.
        File(workspace.outDir, "metalava/lib/build/api").deleteRecursively()
        val cachedCheck = workspace.run(":lib:checkApi", "--configuration-cache", "--build-cache")
        assertThat(cachedCheck.output).contains("Configuration cache entry reused")
        assertThat(cachedCheck.task(":lib:generatePublicApi")?.outcome)
            .isEqualTo(TaskOutcome.FROM_CACHE)
        assertThat(cachedCheck.task(":lib:checkPublicApiCurrent")?.outcome)
            .isEqualTo(TaskOutcome.SUCCESS)

        val repeatCheck = workspace.run(":lib:checkApi", "--configuration-cache", "--build-cache")
        assertThat(repeatCheck.output).contains("Configuration cache entry reused")
        assertThat(repeatCheck.task(":lib:checkPublicApiCurrent")?.outcome)
            .isEqualTo(TaskOutcome.UP_TO_DATE)
    }

    @Test
    fun `checkApiCompatibility validates released snapshots, isolates subdirectories, supports disabling, and reuses caches`() {
        val workspace = createTrackingWorkspace()
        addTrackedSingleModule(workspace, version = "1.0", apiLintEnabled = false)

        // With no released snapshot yet, compatibility check succeeds cleanly.
        workspace.run(":lib:updateApi", "--configuration-cache")
        val noReleasedCheck =
            workspace.run(":lib:checkApi", "--configuration-cache", "--build-cache")
        assertThat(noReleasedCheck.task(":lib:checkPublicApiCompatibility")?.outcome)
            .isEqualTo(TaskOutcome.SUCCESS)

        // Copy current.txt as released 1.0.txt and verify compatibility check passes.
        val currentApiFile = File(workspace.projectDir, "lib/api-surfaces/current.txt")
        val released10 = File(workspace.projectDir, "lib/api-surfaces/released/1.0.txt")
        writeFile(
            workspace.projectDir,
            "lib/api-surfaces/released/1.0.txt",
            currentApiFile.readText()
        )
        val compatibleCheck =
            workspace.run(":lib:checkApi", "--configuration-cache", "--build-cache")
        assertThat(compatibleCheck.task(":lib:checkPublicApiCompatibility")?.outcome)
            .isEqualTo(TaskOutcome.SUCCESS)
        val compatStamp = File(workspace.outDir, "metalava/lib/build/api/public/check-compat.ok")
        assertThat(compatStamp.readText().trim()).isEqualTo("OK:1.0.txt")

        // Adding a snapshot in a nested subdirectory (e.g., another surface's released/<stem>/)
        // must not invalidate this surface's compatibility task.
        writeFile(
            workspace.projectDir,
            "lib/api-surfaces/released/other-surface/9.9.txt",
            currentApiFile.readText(),
        )
        val subdirIgnoredCheck =
            workspace.run(":lib:checkApi", "--configuration-cache", "--build-cache")
        assertThat(subdirIgnoredCheck.task(":lib:checkPublicApiCompatibility")?.outcome)
            .isEqualTo(TaskOutcome.UP_TO_DATE)

        // Build Cache + Configuration Cache reuse for checkPublicApiCompatibility.
        File(workspace.outDir, "metalava/lib/build/api").deleteRecursively()
        val cachedCheck = workspace.run(":lib:checkApi", "--configuration-cache", "--build-cache")
        assertThat(cachedCheck.output).contains("Configuration cache entry reused")
        assertThat(cachedCheck.task(":lib:checkPublicApiCompatibility")?.outcome)
            .isEqualTo(TaskOutcome.FROM_CACHE)

        // Moving 1.0.txt out of released/ into a subdirectory must not falsely keep the OK:1.0.txt
        // result under NAME_ONLY; because @IgnoreEmptyDirectories ignores the subdirectory, Gradle
        // restores the earlier cached NO_RELEASED_API result from the build cache.
        val movedSnapshot =
            File(workspace.projectDir, "lib/api-surfaces/released/other-surface/1.0.txt")
        released10.copyTo(movedSnapshot, overwrite = true)
        assertThat(released10.delete()).isTrue()
        val afterMoveCheck =
            workspace.run(":lib:checkApi", "--configuration-cache", "--build-cache")
        assertThat(afterMoveCheck.task(":lib:checkPublicApiCompatibility")?.outcome)
            .isEqualTo(TaskOutcome.FROM_CACHE)
        assertThat(compatStamp.readText().trim()).isEqualTo("NO_RELEASED_API")

        // Restore 1.0.txt and introduce a breaking removal -> checkApiCompatibility fails.
        movedSnapshot.copyTo(released10, overwrite = true)
        writeFile(
            workspace.projectDir,
            "lib/src/main/java/lib/LibApi.java",
            """
                package lib;

                public class LibApi {}
            """
                .trimIndent(),
        )
        workspace.run(":lib:updateApi", "--configuration-cache")
        val compatFailure = workspace.runAndFail(":lib:checkApi", "--configuration-cache")
        assertThat(compatFailure.output).contains("RemovedMethod: API_SYMBOL:LibApi.hello")

        // Disabling checkCompatibility omits the compatibility task so checkApi passes.
        val disabledWorkspace = createTrackingWorkspace()
        addTrackedSingleModule(
            disabledWorkspace,
            version = "1.0",
            apiLintEnabled = false,
            checkCompatibility = false,
        )
        disabledWorkspace.run(":lib:updateApi", "--configuration-cache")
        writeFile(
            disabledWorkspace.projectDir,
            "lib/api-surfaces/released/1.0.txt",
            "// Signature format: 6.0\nSURFACE=public\nAPI_SYMBOL:LibApi.removed\n",
        )
        val disabledRun = disabledWorkspace.run(":lib:checkApi", "--configuration-cache")
        assertThat(disabledRun.task(":lib:checkPublicApiCompatibility")).isNull()
        assertThat(disabledRun.task(":lib:checkApi")?.outcome).isEqualTo(TaskOutcome.SUCCESS)
    }

    @Test
    fun `updateApiCompatibilityBaseline creates, supports combined checkApi, deletes empty baselines, and fails without release`() {
        val workspace = createTrackingWorkspace()
        addTrackedSingleModule(workspace, version = "1.0", apiLintEnabled = false)

        // Fails fast without creating an empty api-surfaces/ directory or placeholder baseline file
        // when no
        // released snapshot exists yet.
        val noReleaseFailure =
            workspace.runAndFail(":lib:updateApiCompatibilityBaseline", "--configuration-cache")
        assertThat(noReleaseFailure.output).contains("no finalized API snapshot exists yet")
        assertThat(File(workspace.projectDir, "lib/api-surfaces").exists()).isFalse()

        workspace.run(":lib:updateApi", "--configuration-cache")
        val currentApiFile = File(workspace.projectDir, "lib/api-surfaces/current.txt")
        writeFile(
            workspace.projectDir,
            "lib/api-surfaces/released/1.0.txt",
            currentApiFile.readText()
        )

        // Breaking removal fails with the exact baseline update command hint.
        writeFile(
            workspace.projectDir,
            "lib/src/main/java/lib/LibApi.java",
            "package lib;\npublic class LibApi {}\n",
        )
        workspace.run(":lib:updateApi", "--configuration-cache")
        val compatFailure = workspace.runAndFail(":lib:checkApi", "--configuration-cache")
        assertThat(compatFailure.output).contains("RemovedMethod: API_SYMBOL:LibApi.hello")
        assertThat(compatFailure.output).contains("./gradlew :lib:updateApiCompatibilityBaseline")

        // Combined updateApiCompatibilityBaseline + checkApi succeeds in one invocation even before
        // compat-baseline.txt exists and with Configuration Cache enabled.
        val combinedCompat =
            workspace.run(
                ":lib:updateApiCompatibilityBaseline",
                ":lib:checkApi",
                "--configuration-cache",
            )
        val compatBaseline = File(workspace.projectDir, "lib/api-surfaces/compat-baseline.txt")
        assertThat(compatBaseline.isFile).isTrue()
        assertThat(compatBaseline.readText()).contains("API_SYMBOL:LibApi.hello")
        assertThat(combinedCompat.task(":lib:checkPublicApiCompatibility")?.outcome)
            .isEqualTo(TaskOutcome.SUCCESS)

        // Restoring the symbol and re-running updateApiCompatibilityBaseline deletes the empty
        // file.
        writeFile(
            workspace.projectDir,
            "lib/src/main/java/lib/LibApi.java",
            "package lib;\n// API_SYMBOL:LibApi.hello\npublic class LibApi {}\n",
        )
        workspace.run(":lib:updateApi", "--configuration-cache")
        workspace.run(":lib:updateApiCompatibilityBaseline", "--configuration-cache")
        assertThat(compatBaseline.exists()).isFalse()
    }

    @Test
    fun `apiLint failures and updateApiLintBaseline work end-to-end including combined invocation`() {
        val workspace = createTrackingWorkspace()
        addTrackedSingleModule(workspace, version = "1.0", apiLintEnabled = true)

        writeFile(
            workspace.projectDir,
            "lib/src/main/java/lib/LibApi.java",
            """
                package lib;

                // API_SYMBOL:LibApi.hello
                // LINT_ISSUE:BadNaming
                public class LibApi {}
            """
                .trimIndent(),
        )

        val lintFailure = workspace.runAndFail(":lib:updateApi", "--configuration-cache")
        assertThat(lintFailure.output).contains("LINT_ISSUE:BadNaming")
        assertThat(lintFailure.output).contains("./gradlew :lib:updateApiLintBaseline")

        // Combined updateApiLintBaseline + updateApi succeeds in one invocation even before
        // lint-baseline.txt exists and with Configuration Cache enabled.
        val combinedLint =
            workspace.run(":lib:updateApiLintBaseline", ":lib:updateApi", "--configuration-cache")
        val lintBaseline = File(workspace.projectDir, "lib/api-surfaces/lint-baseline.txt")
        assertThat(lintBaseline.isFile).isTrue()
        assertThat(lintBaseline.readText()).contains("LINT_ISSUE:BadNaming")
        assertThat(combinedLint.task(":lib:updatePublicApi")?.outcome)
            .isEqualTo(TaskOutcome.SUCCESS)

        val checkPassed = workspace.run(":lib:checkApi", "--configuration-cache")
        assertThat(checkPassed.task(":lib:checkPublicApiCurrent")?.outcome)
            .isEqualTo(TaskOutcome.SUCCESS)

        // Fixing the lint issue and re-running updateApiLintBaseline deletes the empty baseline.
        writeFile(
            workspace.projectDir,
            "lib/src/main/java/lib/LibApi.java",
            """
                package lib;

                // API_SYMBOL:LibApi.hello
                public class LibApi {}
            """
                .trimIndent(),
        )
        workspace.run(":lib:updateApiLintBaseline", "--configuration-cache")
        assertThat(lintBaseline.exists()).isFalse()
    }

    @Test
    fun `finalizeApi enforces guardrails, supports combined updateApi finalizeApi, overrides, and clears compat baseline`() {
        val workspace = createTrackingWorkspace()
        addTrackedSingleModule(workspace, version = "1.0", apiLintEnabled = false)

        // Refuses to finalize when api-surfaces/current.txt does not yet exist.
        val missingCurrent = workspace.runAndFail(":lib:finalizeApi", "--configuration-cache")
        assertThat(missingCurrent.output)
            .contains("Checked-in API file 'api-surfaces/current.txt' does not exist")

        // Combined updateApi + finalizeApi succeeds from scratch even with Configuration Cache.
        workspace.run(":lib:updateApi", ":lib:finalizeApi", "--configuration-cache")
        val currentApiFile = File(workspace.projectDir, "lib/api-surfaces/current.txt")
        val released10 = File(workspace.projectDir, "lib/api-surfaces/released/1.0.txt")
        assertThat(released10.isFile).isTrue()
        assertThat(released10.readText()).isEqualTo(currentApiFile.readText())

        // Running finalizeApi again for 1.0 fails the immutability check.
        val duplicateFinalize = workspace.runAndFail(":lib:finalizeApi", "--configuration-cache")
        assertThat(duplicateFinalize.output).contains("immutable")

        // Attempting to finalize an older version via -PapiVersion fails strict monotonicity.
        val olderFinalize =
            workspace.runAndFail(":lib:finalizeApi", "-PapiVersion=0.9", "--configuration-cache")
        assertThat(olderFinalize.output).contains("strictly greater")

        // Refuses to finalize when api-surfaces/current.txt is stale relative to sources.
        writeFile(
            workspace.projectDir,
            "lib/src/main/java/lib/LibApi.java",
            "package lib;\npublic class LibApi {}\n",
        )
        val staleFinalize =
            workspace.runAndFail(":lib:finalizeApi", "-PapiVersion=1.1", "--configuration-cache")
        assertThat(staleFinalize.output).contains("does not match the current API")

        // Refuses to finalize when an unbaselined breaking compatibility change exists.
        workspace.run(":lib:updateApi", "--configuration-cache")
        val breakingFinalize =
            workspace.runAndFail(":lib:finalizeApi", "-PapiVersion=1.1", "--configuration-cache")
        assertThat(breakingFinalize.output).contains("RemovedMethod: API_SYMBOL:LibApi.hello")

        // Once the breaking change is baselined, finalizeApi -PapiVersion=1.1 writes 1.1.txt and
        // deletes the absorbed compat-baseline.txt.
        workspace.run(":lib:updateApiCompatibilityBaseline", "--configuration-cache")
        val compatBaseline = File(workspace.projectDir, "lib/api-surfaces/compat-baseline.txt")
        assertThat(compatBaseline.isFile).isTrue()

        workspace.run(":lib:finalizeApi", "-PapiVersion=1.1", "--configuration-cache")
        val released11 = File(workspace.projectDir, "lib/api-surfaces/released/1.1.txt")
        assertThat(released11.isFile).isTrue()
        assertThat(released11.readText()).isEqualTo(currentApiFile.readText())
        assertThat(compatBaseline.exists()).isFalse()
    }

    @Test
    fun `root aggregated surface tracks multiple sourceProjects including relative paths, forwards hiddenIssues, and filters classpath`() {
        val workspace =
            createTrackingWorkspace(
                rootBuildScript =
                    """
                        plugins {
                            id("metalava-build-plugin") apply false
                            id("metalava-api-tracking")
                        }

                        metalavaApiTracking {
                            surface("metalava-api") {
                                apiVersion.set("1.0")

                                // Mix relative and absolute project paths to verify canonical
                                // path normalization in classpath component filtering.
                                sourceProjects.addAll("mod-a", ":mod-b")
                                apiFileName.set("metalava-api.txt")
                                apiLintEnabled.set(false)
                                hiddenIssues.add("HiddenSuperclass")
                            }
                        }
                    """
                        .trimIndent()
            )
        addAggregatedModules(workspace)

        workspace.run(":updateApi", "--configuration-cache")
        val apiFile = File(workspace.projectDir, "api-surfaces/metalava-api.txt")
        assertThat(apiFile.isFile).isTrue()
        val content = apiFile.readText()
        assertThat(content).contains("SURFACE=metalava-api")
        assertThat(content).contains("HIDDEN_ISSUE:HiddenSuperclass")
        assertThat(content).contains("METALAVA_API:ModA.foo")
        assertThat(content).contains("METALAVA_API:ModB.bar")
        assertThat(content).contains("CLASSPATH_HAS:dep-")
        assertThat(content).doesNotContain("CLASSPATH_HAS:mod-a-")
        assertThat(content).doesNotContain("CLASSPATH_HAS:mod-b-")

        workspace.run(":finalizeApi", "--configuration-cache")
        val finalized = File(workspace.projectDir, "api-surfaces/released/metalava-api/1.0.txt")
        assertThat(finalized.isFile).isTrue()
        assertThat(finalized.readText()).isEqualTo(content)

        // Running :check executes :checkApi (including compatibility against 1.0.txt) cleanly
        // with Configuration Cache.
        val checkRun = workspace.run(":check", "--configuration-cache")
        assertThat(checkRun.task(":checkMetalavaApiCompatibility")?.outcome)
            .isEqualTo(TaskOutcome.SUCCESS)
        assertThat(checkRun.task(":checkApi")?.outcome).isEqualTo(TaskOutcome.SUCCESS)
    }

    @Test
    fun `plugin fails fast on invalid or colliding surface configurations`() {
        val invalidCases =
            listOf(
                Triple(
                    "invalid apiVersion",
                    """
                        surface("metalava-api") {
                            apiVersion.set("not-a-version")
                            sourceProjects.add(":mod-a")
                        }
                    """,
                    "Invalid apiVersion 'not-a-version'",
                ),
                Triple(
                    "surface name colliding with lifecycle tasks",
                    """
                        surface("api") {
                            apiVersion.set("1.0")
                            sourceProjects.add(":mod-a")
                        }
                    """,
                    "collide with lifecycle tasks",
                ),
                Triple(
                    "surface name violating Metalava identifier pattern",
                    """
                        surface("../escape") {
                            apiVersion.set("1.0")
                            sourceProjects.add(":mod-a")
                        }
                    """,
                    "Invalid surface name '../escape'",
                ),
                Triple(
                    "apiFileName with path separator",
                    """
                        surface("metalava-api") {
                            apiVersion.set("1.0")
                            apiFileName.set("../escape.txt")
                            sourceProjects.add(":mod-a")
                        }
                    """,
                    "Invalid apiFileName '../escape.txt'",
                ),
                Triple(
                    "apiFileName with empty stem",
                    """
                        surface("metalava-api") {
                            apiVersion.set("1.0")
                            apiFileName.set(".txt")
                            sourceProjects.add(":mod-a")
                        }
                    """,
                    "Invalid apiFileName '.txt'",
                ),
                Triple(
                    "apiFileName with dot stem",
                    """
                        surface("metalava-api") {
                            apiVersion.set("1.0")
                            apiFileName.set("..txt")
                            sourceProjects.add(":mod-a")
                        }
                    """,
                    "Invalid apiFileName '..txt'",
                ),
                Triple(
                    "apiFileName with parent-dir stem",
                    """
                        surface("metalava-api") {
                            apiVersion.set("1.0")
                            apiFileName.set("...txt")
                            sourceProjects.add(":mod-a")
                        }
                    """,
                    "Invalid apiFileName '...txt'",
                ),
                Triple(
                    "apiFileName with whitespace stem",
                    """
                        surface("metalava-api") {
                            apiVersion.set("1.0")
                            apiFileName.set("   .txt")
                            sourceProjects.add(":mod-a")
                        }
                    """,
                    "Invalid apiFileName '   .txt'",
                ),
                Triple(
                    "apiFileName missing .txt extension",
                    """
                        surface("metalava-api") {
                            apiVersion.set("1.0")
                            apiFileName.set("public.api")
                            sourceProjects.add(":mod-a")
                        }
                    """,
                    "Invalid apiFileName 'public.api'",
                ),
                Triple(
                    "duplicate task suffix across surfaces",
                    """
                        surface("metalava") {
                            apiVersion.set("1.0")
                            apiFileName.set("metalava.txt")
                            sourceProjects.add(":mod-a")
                        }
                        surface("metalava-api") {
                            apiVersion.set("1.0")
                            apiFileName.set("metalava-api.txt")
                            sourceProjects.add(":mod-a")
                        }
                    """,
                    "colliding task suffix 'MetalavaApi'",
                ),
                Triple(
                    "duplicate checked-in api file across surfaces",
                    """
                        surface("public") {
                            apiVersion.set("1.0")
                            sourceProjects.add(":mod-a")
                        }
                        surface("system") {
                            apiVersion.set("1.0")
                            sourceProjects.add(":mod-a")
                        }
                    """,
                    "map to the same checked-in API file",
                ),
                Triple(
                    "duplicate releasedApiDir across surfaces",
                    """
                        surface("public") {
                            apiVersion.set("1.0")
                            apiFileName.set("public.txt")
                            releasedApiDir.set(layout.projectDirectory.dir("api-surfaces/shared-released"))
                            sourceProjects.add(":mod-a")
                        }
                        surface("system") {
                            apiVersion.set("1.0")
                            apiFileName.set("system.txt")
                            releasedApiDir.set(layout.projectDirectory.dir("api-surfaces/shared-released"))
                            sourceProjects.add(":mod-a")
                        }
                    """,
                    "map to the same releasedApiDir",
                ),
                Triple(
                    "lint and compat baseline overlap on same surface",
                    """
                        surface("public") {
                            apiVersion.set("1.0")
                            lintBaselineFile.set(layout.projectDirectory.file("api-surfaces/shared-baseline.txt"))
                            compatBaselineFile.set(layout.projectDirectory.file("api-surfaces/shared-baseline.txt"))
                            sourceProjects.add(":mod-a")
                        }
                    """,
                    "map to the same baseline file",
                ),
                Triple(
                    "duplicate baseline file across surfaces",
                    """
                        surface("public") {
                            apiVersion.set("1.0")
                            apiFileName.set("public.txt")
                            compatBaselineFile.set(layout.projectDirectory.file("api-surfaces/shared-compat.txt"))
                            sourceProjects.add(":mod-a")
                        }
                        surface("system") {
                            apiVersion.set("1.0")
                            apiFileName.set("system.txt")
                            compatBaselineFile.set(layout.projectDirectory.file("api-surfaces/shared-compat.txt"))
                            sourceProjects.add(":mod-a")
                        }
                    """,
                    "map to the same baseline file",
                ),
                Triple(
                    "baseline file collides with another surface's checked-in API file",
                    """
                        surface("public") {
                            apiVersion.set("1.0")
                            apiFileName.set("public.txt")
                            lintBaselineFile.set(layout.projectDirectory.file("api-surfaces/system.txt"))
                            sourceProjects.add(":mod-a")
                        }
                        surface("system") {
                            apiVersion.set("1.0")
                            apiFileName.set("system.txt")
                            sourceProjects.add(":mod-a")
                        }
                    """,
                    "collides with checked-in API file of surface 'system'",
                ),
                Triple(
                    "non-Java project with empty sourceProjects",
                    """
                        surface("public") {
                            apiVersion.set("1.0")
                        }
                    """,
                    "does not apply the Java plugin",
                ),
            )

        for ((label, surfaceBlock, expectedError) in invalidCases) {
            val workspace =
                createTrackingWorkspace(
                    rootBuildScript =
                        """
                            plugins {
                                id("metalava-build-plugin") apply false
                                id("metalava-api-tracking")
                            }

                            metalavaApiTracking {
                                ${surfaceBlock.trimIndent()}
                            }
                        """
                            .trimIndent()
                )
            val result = workspace.runAndFail(":updateApi")
            assertWithMessage(label).that(result.output).contains(expectedError)
        }
    }

    @Test
    fun `surface DSL tolerates eager tasks all hooks and repeated surface blocks`() {
        val workspace = createTrackingWorkspace()
        workspace.addSubproject(
            path = ":lib",
            buildScript =
                """
                    plugins {
                        `java-library`
                        id("metalava-build-plugin")
                        id("metalava-api-tracking")
                    }

                    // Force immediate task realization to verify surfaces.create runs the DSL
                    // action before surfaces.configureEach notifies task registration.
                    tasks.all {}

                    metalavaApiTracking {
                        surface("public") {
                            apiVersion.set("1.0")
                        }
                        surface("public") {
                            hiddenIssues.add("HiddenSuperclass")
                        }
                    }
                """
                    .trimIndent(),
            sources =
                mapOf(
                    "src/main/java/lib/LibApi.java" to
                        """
                            package lib;

                            // API_SYMBOL:LibApi.hello
                            public class LibApi {}
                        """
                            .trimIndent()
                ),
        )

        workspace.run(":lib:updateApi", "--configuration-cache")
        val content = File(workspace.projectDir, "lib/api-surfaces/current.txt").readText()
        assertThat(content).contains("API_SYMBOL:LibApi.hello")
        assertThat(content).contains("HIDDEN_ISSUE:HiddenSuperclass")
    }

    @Test
    fun `runMetalava forwards non-empty stdout at info and stderr at warn on success`() {
        val workspace = createTrackingWorkspace()
        addTrackedSingleModule(workspace, version = "1.0", apiLintEnabled = false)
        writeFile(
            workspace.projectDir,
            "lib/src/main/java/lib/LibApi.java",
            """
                package lib;

                // API_SYMBOL:LibApi.hello
                // STDOUT_DIAG:non-fatal info notice
                // STDERR_DIAG:non-fatal warning notice
                public class LibApi {}
            """
                .trimIndent(),
        )

        val infoRun = workspace.run(":lib:generatePublicApi", "--info")
        assertThat(infoRun.output).contains("Metalava stdout:")
        assertThat(infoRun.output).contains("non-fatal info notice")
        assertThat(infoRun.output).contains("Metalava stderr:")
        assertThat(infoRun.output).contains("non-fatal warning notice")

        val lifecycleRun = workspace.run(":lib:generatePublicApi", "--rerun")
        assertThat(lifecycleRun.output).contains("Metalava stderr:")
        assertThat(lifecycleRun.output).contains("non-fatal warning notice")
        assertThat(lifecycleRun.output).doesNotContain("non-fatal info notice")
    }

    /**
     * Creates a workspace with `config/api-surfaces.xml`, `config/issues.xml`, and fake
     * `:metalava`.
     */
    private fun createTrackingWorkspace(
        rootBuildScript: String =
            """
                plugins {
                    id("metalava-build-plugin") apply false
                }
            """
                .trimIndent(),
    ): TestMetalavaWorkspace {
        val workspace = TestMetalavaWorkspace.create(tempFolder, rootBuildScript = rootBuildScript)

        writeFile(workspace.projectDir, "config/api-surfaces.xml", "<config/>\n")
        writeFile(workspace.projectDir, "config/issues.xml", "<config/>\n")

        // Synthetic :metalava CLI subproject exposing metalavaDistribution backed by installDist.
        workspace.addSubproject(
            path = ":metalava",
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
                        mainClass.set("com.android.tools.metalava.Driver")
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
                    "src/main/java/com/android/tools/metalava/Driver.java" to FAKE_METALAVA_DRIVER
                ),
        )
        return workspace
    }

    /** Adds a tracked single-module `:lib` subproject configured on the `public` surface. */
    private fun addTrackedSingleModule(
        workspace: TestMetalavaWorkspace,
        version: String,
        apiLintEnabled: Boolean,
        checkCompatibility: Boolean = true,
    ) {
        workspace.addSubproject(
            path = ":lib",
            buildScript =
                """
                    plugins {
                        `java-library`
                        id("metalava-build-plugin")
                        id("metalava-api-tracking")
                    }

                    metalavaApiTracking {
                        surface("public") {
                            apiVersion.set("$version")
                            apiLintEnabled.set($apiLintEnabled)
                            checkCompatibility.set($checkCompatibility)
                        }
                    }
                """
                    .trimIndent(),
            sources =
                mapOf(
                    "src/main/java/lib/LibApi.java" to
                        """
                            package lib;

                            // API_SYMBOL:LibApi.hello
                            public class LibApi {}
                        """
                            .trimIndent(),
                ),
        )
    }

    /** Adds `:dep`, `:mod-a`, and `:mod-b` subprojects for aggregated root tracking tests. */
    private fun addAggregatedModules(workspace: TestMetalavaWorkspace) {
        workspace.addSubproject(
            path = ":dep",
            buildScript =
                """
                    plugins {
                        `java-library`
                        id("metalava-build-plugin")
                    }
                """
                    .trimIndent(),
            sources = mapOf("src/main/java/dep/Dep.java" to "package dep; public class Dep {}"),
        )
        workspace.addSubproject(
            path = ":mod-a",
            buildScript =
                """
                    plugins {
                        `java-library`
                        id("metalava-build-plugin")
                    }
                    dependencies { implementation(project(":dep")) }
                """
                    .trimIndent(),
            sources =
                mapOf(
                    "src/main/java/a/ModA.java" to
                        """
                            package a;
                            // METALAVA_API:ModA.foo
                            public class ModA {}
                        """
                            .trimIndent(),
                ),
        )
        workspace.addSubproject(
            path = ":mod-b",
            buildScript =
                """
                    plugins {
                        `java-library`
                        id("metalava-build-plugin")
                    }
                    dependencies { implementation(project(":mod-a")) }
                """
                    .trimIndent(),
            sources =
                mapOf(
                    "src/main/java/b/ModB.java" to
                        """
                            package b;
                            // METALAVA_API:ModB.bar
                            public class ModB {}
                        """
                            .trimIndent(),
                ),
        )
    }

    companion object {
        /**
         * Minimal deterministic fake `com.android.tools.metalava.Driver` enforcing the Metalava and
         * Clikt 3.5.3 CLI contracts exercised by the API-tracking tasks (including Clikt `@file`
         * quoting/comment rules and failing fast on unrecognized `-` options).
         */
        private val FAKE_METALAVA_DRIVER =
            """
                package com.android.tools.metalava;

                import java.io.File;
                import java.nio.charset.StandardCharsets;
                import java.nio.file.Files;
                import java.util.ArrayList;
                import java.util.Collections;
                import java.util.LinkedHashSet;
                import java.util.List;
                import java.util.Set;

                public class Driver {
                    public static void main(String[] args) throws Exception {
                        List<String> expanded = new ArrayList<>();
                        for (String arg : args) {
                            if (arg.startsWith("@")) {
                                expandArgFile(new File(arg.substring(1)), expanded);
                            } else {
                                expanded.add(arg);
                            }
                        }

                        String surface = "public";
                        String format = "6.0";
                        File useSameFormatAs = null;
                        File apiOutput = null;
                        File compatReleased = null;
                        File compatBaseline = null;
                        File updateCompatBaseline = null;
                        String compatErrorMessage = null;
                        File lintBaseline = null;
                        File updateLintBaseline = null;
                        String lintErrorMessage = null;
                        String classpath = "";
                        boolean apiLint = false;
                        boolean deleteEmptyBaselines = false;
                        List<String> hiddenIssues = new ArrayList<>();
                        List<File> sourceFiles = new ArrayList<>();

                        for (int i = 0; i < expanded.size(); i++) {
                            String a = expanded.get(i);
                            switch (a) {
                                case "main":
                                    break;
                                case "--api-surface":
                                    surface = expanded.get(++i);
                                    break;
                                case "--format":
                                    format = expanded.get(++i);
                                    break;
                                case "--use-same-format-as":
                                    useSameFormatAs = requireExistingFile(a, expanded.get(++i));
                                    break;
                                case "--api":
                                    apiOutput = new File(expanded.get(++i));
                                    break;
                                case "--classpath":
                                    classpath = expanded.get(++i);
                                    break;
                                case "--check-compatibility:api:released":
                                    compatReleased = requireExistingFile(a, expanded.get(++i));
                                    break;
                                case "--baseline:compatibility:released":
                                    compatBaseline = requireExistingFile(a, expanded.get(++i));
                                    break;
                                case "--update-baseline:compatibility:released":
                                    updateCompatBaseline = new File(expanded.get(++i));
                                    break;
                                case "--error-message:compatibility:released":
                                    compatErrorMessage = expanded.get(++i);
                                    break;
                                case "--api-lint":
                                    apiLint = true;
                                    break;
                                case "--baseline:api-lint":
                                    lintBaseline = requireExistingFile(a, expanded.get(++i));
                                    break;
                                case "--update-baseline:api-lint":
                                    updateLintBaseline = new File(expanded.get(++i));
                                    break;
                                case "--error-message:api-lint":
                                    lintErrorMessage = expanded.get(++i);
                                    break;
                                case "--delete-empty-baselines":
                                    deleteEmptyBaselines = true;
                                    break;
                                case "--hide":
                                    hiddenIssues.add(expanded.get(++i));
                                    break;
                                case "--config-file":
                                case "--jdk-home":
                                case "--java-source":
                                case "--kotlin-source":
                                case "--source-path":
                                    ++i;
                                    break;
                                default:
                                    if (a.startsWith("-")) {
                                        System.err.println("Unknown option: " + a);
                                        System.exit(2);
                                    }
                                    sourceFiles.add(new File(a));
                                    break;
                            }
                        }

                        if (compatReleased != null) {
                            runCompatCheck(
                                sourceFiles.get(0),
                                compatReleased,
                                compatBaseline,
                                updateCompatBaseline,
                                deleteEmptyBaselines,
                                compatErrorMessage);
                            return;
                        }

                        List<String> formatPropertyLines = new ArrayList<>();
                        if (useSameFormatAs != null && useSameFormatAs.isFile() && useSameFormatAs.length() > 0) {
                            List<String> headerLines = Files.readAllLines(useSameFormatAs.toPath(), StandardCharsets.UTF_8);
                            if (!headerLines.isEmpty() && headerLines.get(0).startsWith("// Signature format: ")) {
                                format = headerLines.get(0).substring("// Signature format: ".length()).trim();
                                for (int idx = 1; idx < headerLines.size(); idx++) {
                                    if (headerLines.get(idx).startsWith("// - ")) {
                                        formatPropertyLines.add(headerLines.get(idx));
                                    } else {
                                        break;
                                    }
                                }
                            } else {
                                System.err.println("Signature format error in " + useSameFormatAs);
                                System.exit(1);
                            }
                        }

                        String marker = surface.equals("metalava-api") ? "// METALAVA_API:" : "// API_SYMBOL:";
                        List<String> symbols = new ArrayList<>();
                        List<String> lintIssues = new ArrayList<>();
                        for (File src : sourceFiles) {
                            for (String line : Files.readAllLines(src.toPath(), StandardCharsets.UTF_8)) {
                                String trimmed = line.trim();
                                if (trimmed.startsWith(marker)) {
                                    symbols.add(trimmed.substring("// ".length()));
                                } else if (trimmed.startsWith("// LINT_ISSUE:")) {
                                    lintIssues.add(trimmed.substring("// ".length()));
                                }
                            }
                        }
                        Collections.sort(symbols);
                        Collections.sort(lintIssues);

                        if (apiLint) {
                            boolean silentUpdate =
                                updateLintBaseline != null
                                    && lintBaseline != null
                                    && updateLintBaseline.getAbsolutePath().equals(lintBaseline.getAbsolutePath());
                            Set<String> existingBaseline =
                                (!silentUpdate && lintBaseline != null)
                                    ? new LinkedHashSet<>(Files.readAllLines(lintBaseline.toPath(), StandardCharsets.UTF_8))
                                    : Collections.emptySet();

                            if (updateLintBaseline != null) {
                                if (lintIssues.isEmpty() && deleteEmptyBaselines) {
                                    updateLintBaseline.delete();
                                } else {
                                    Files.write(updateLintBaseline.toPath(), lintIssues, StandardCharsets.UTF_8);
                                }
                            }
                            if (!silentUpdate) {
                                List<String> unbaselined = new ArrayList<>();
                                for (String issue : lintIssues) {
                                    if (!existingBaseline.contains(issue)) {
                                        unbaselined.add(issue);
                                    }
                                }
                                if (!unbaselined.isEmpty()) {
                                    System.err.println("API lint errors: " + String.join(", ", unbaselined));
                                    if (lintErrorMessage != null) {
                                        System.err.println(lintErrorMessage);
                                    }
                                    System.exit(1);
                                }
                            }
                        }

                        if (apiOutput != null) {
                            List<String> outLines = new ArrayList<>();
                            outLines.add("// Signature format: " + format);
                            outLines.addAll(formatPropertyLines);
                            outLines.add("SURFACE=" + surface);
                            Collections.sort(hiddenIssues);
                            for (String hidden : hiddenIssues) {
                                outLines.add("HIDDEN_ISSUE:" + hidden);
                            }
                            if (!classpath.isEmpty()) {
                                List<String> jarNames = new ArrayList<>();
                                for (String entry : classpath.split(File.pathSeparator)) {
                                    jarNames.add(new File(entry).getName());
                                }
                                Collections.sort(jarNames);
                                for (String jarName : jarNames) {
                                    outLines.add("CLASSPATH_HAS:" + jarName);
                                }
                            }
                            outLines.addAll(symbols);
                            apiOutput.getParentFile().mkdirs();
                            Files.write(apiOutput.toPath(), outLines, StandardCharsets.UTF_8);
                            for (File src : sourceFiles) {
                                for (String line : Files.readAllLines(src.toPath(), StandardCharsets.UTF_8)) {
                                    String trimmed = line.trim();
                                    if (trimmed.startsWith("// STDOUT_DIAG:")) {
                                        System.out.println(
                                            trimmed.substring("// STDOUT_DIAG:".length()).trim());
                                    } else if (trimmed.startsWith("// STDERR_DIAG:")) {
                                        System.err.println(
                                            trimmed.substring("// STDERR_DIAG:".length()).trim());
                                    }
                                }
                            }
                        }
                    }

                    /** Mirrors Metalava CLI .existingFile() validation for file-valued flags. */
                    private static File requireExistingFile(String flag, String path) {
                        File file = new File(path);
                        if (!file.isFile()) {
                            System.err.println("Error: " + flag + " file does not exist: " + path);
                            System.exit(1);
                        }
                        return file;
                    }

                    private static void runCompatCheck(
                            File currentSig,
                            File releasedSig,
                            File baseline,
                            File updateBaseline,
                            boolean deleteEmptyBaselines,
                            String errorMessage)
                            throws Exception {
                        Set<String> currentLines =
                            new LinkedHashSet<>(Files.readAllLines(currentSig.toPath(), StandardCharsets.UTF_8));
                        List<String> releasedLines =
                            Files.readAllLines(releasedSig.toPath(), StandardCharsets.UTF_8);

                        List<String> removed = new ArrayList<>();
                        for (String line : releasedLines) {
                            if ((line.startsWith("API_SYMBOL:") || line.startsWith("METALAVA_API:"))
                                    && !currentLines.contains(line)) {
                                removed.add("RemovedMethod: " + line);
                            }
                        }
                        Collections.sort(removed);

                        boolean silentUpdate =
                            updateBaseline != null
                                && baseline != null
                                && updateBaseline.getAbsolutePath().equals(baseline.getAbsolutePath());
                        Set<String> existingBaseline =
                            (!silentUpdate && baseline != null)
                                ? new LinkedHashSet<>(Files.readAllLines(baseline.toPath(), StandardCharsets.UTF_8))
                                : Collections.emptySet();

                        if (updateBaseline != null) {
                            if (removed.isEmpty() && deleteEmptyBaselines) {
                                updateBaseline.delete();
                            } else {
                                Files.write(updateBaseline.toPath(), removed, StandardCharsets.UTF_8);
                            }
                        }
                        if (!silentUpdate) {
                            List<String> unbaselined = new ArrayList<>();
                            for (String err : removed) {
                                if (!existingBaseline.contains(err)) {
                                    unbaselined.add(err);
                                }
                            }
                            if (!unbaselined.isEmpty()) {
                                System.err.println(String.join("\n", unbaselined));
                                if (errorMessage != null) {
                                    System.err.println(errorMessage);
                                }
                                System.exit(1);
                            }
                        }
                    }

                    /** Mirrors Clikt 3.5.3 loadArgFile quoting and '#' comment rules. */
                    private static void expandArgFile(File rsp, List<String> out) throws Exception {
                        String text = new String(Files.readAllBytes(rsp.toPath()), StandardCharsets.UTF_8);
                        StringBuilder current = new StringBuilder();
                        Character inQuote = null;
                        for (int i = 0; i < text.length(); i++) {
                            char c = text.charAt(i);
                            if (c == '#' && inQuote == null) {
                                int nl = text.indexOf('\n', i);
                                if (nl < 0) break;
                                i = nl;
                                if (current.length() > 0) {
                                    out.add(current.toString());
                                    current.setLength(0);
                                }
                            } else if (c == '\\' && inQuote != null && i + 1 < text.length()) {
                                current.append(text.charAt(++i));
                            } else if ((c == '"' || c == '\'') && inQuote == null) {
                                inQuote = c;
                            } else if (inQuote != null && c == inQuote) {
                                inQuote = null;
                            } else if (Character.isWhitespace(c) && inQuote == null) {
                                if (current.length() > 0) {
                                    out.add(current.toString());
                                    current.setLength(0);
                                }
                            } else {
                                current.append(c);
                            }
                        }
                        if (current.length() > 0) {
                            out.add(current.toString());
                        }
                    }
                }
            """
                .trimIndent()
    }
}
