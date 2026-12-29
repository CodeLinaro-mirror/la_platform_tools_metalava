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

import javax.inject.Inject
import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.IgnoreEmptyDirectories
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.Nested
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.UntrackedTask
import org.gradle.jvm.toolchain.JavaLauncher
import org.gradle.process.ExecOperations

/**
 * Updates a checked-in compatibility baseline (`--update-baseline:compatibility:released`) in place
 * against the latest finalized API snapshot, deleting the baseline file when empty.
 */
@UntrackedTask(
    because = "Updates checked-in Metalava compatibility baseline files in the workspace"
)
abstract class UpdateApiCompatibilityBaselineTask : DefaultTask() {

    /** Process execution service used to launch Metalava via `javaexec`. */
    @get:Inject abstract val execOperations: ExecOperations

    /** Runtime JARs from the locally installed Metalava CLI distribution `lib/` directory. */
    @get:Classpath abstract val metalavaClasspath: ConfigurableFileCollection

    /** Shared Metalava XML config defining host-JVM issue severities (`config/issues.xml`). */
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val issuesConfig: RegularFileProperty

    /** Freshly generated API signature file produced by [GenerateApiTask]. */
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val generatedApiFile: RegularFileProperty

    /** Top-level `.txt` finalized snapshots under the surface's `releasedApiDir`. */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    @get:IgnoreEmptyDirectories
    abstract val releasedApiFiles: ConfigurableFileCollection

    /** Configured semantic API version for this surface. */
    @get:Input abstract val apiVersion: Property<String>

    /** Optional issue IDs hidden via `--hide` strictly for this surface. */
    @get:Input abstract val hiddenIssues: ListProperty<String>

    /** Java launcher used to execute Metalava. */
    @get:Nested abstract val javaLauncher: Property<JavaLauncher>

    /** Destination checked-in compatibility baseline file to create, overwrite, or delete. */
    @get:Internal abstract val baselineFile: RegularFileProperty

    /** Regenerates [baselineFile] against the latest finalized snapshot in [releasedApiFiles]. */
    @TaskAction
    fun updateCompatibilityBaseline() {
        val targetBaseline = baselineFile.get().asFile
        val versionStr = apiVersion.get()
        val latestReleased =
            try {
                ApiVersionSelector.selectLatest(releasedApiFiles.files, versionStr)
            } catch (e: IllegalArgumentException) {
                throw GradleException(e.message ?: "Invalid API version '$versionStr'.", e)
            }
                ?: throw GradleException(
                    "Cannot update compatibility baseline: no finalized API snapshot exists yet " +
                        "for version '$versionStr'."
                )
        val generated = generatedApiFile.get().asFile

        val args =
            mutableListOf(
                "main",
                "--config-file",
                issuesConfig.get().asFile.absolutePath,
                "--check-compatibility:api:released",
                latestReleased.absolutePath,
                "--baseline:compatibility:released",
                targetBaseline.absolutePath,
                "--update-baseline:compatibility:released",
                targetBaseline.absolutePath,
                "--delete-empty-baselines",
            )
        for (issueId in hiddenIssues.get()) {
            args.add("--hide")
            args.add(issueId)
        }

        // Pass the generated signature file positionally rather than via --source-files so paths
        // containing commas are never split.
        args.add(generated.absolutePath)

        MetalavaCliRunner.withSilentBaselinePlaceholder(targetBaseline) {
            MetalavaCliRunner.runMetalava(
                execOperations = execOperations,
                metalavaClasspath = metalavaClasspath,
                javaLauncher = javaLauncher.get(),
                args = args,
                failureContext =
                    "Failed to update compatibility baseline against '${latestReleased.name}'",
                logger = logger,
            )
        }
    }
}
