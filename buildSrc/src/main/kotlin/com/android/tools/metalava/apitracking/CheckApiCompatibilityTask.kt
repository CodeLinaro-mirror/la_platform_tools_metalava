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
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.IgnoreEmptyDirectories
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Nested
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.jvm.toolchain.JavaLauncher
import org.gradle.process.ExecOperations
import org.gradle.work.NormalizeLineEndings

/**
 * Checks binary and source compatibility of the generated API signature file against the latest
 * finalized snapshot in [releasedApiFiles] using fast signature-to-signature Metalava invocation.
 */
@CacheableTask
abstract class CheckApiCompatibilityTask : DefaultTask() {

    /** Process execution service used to launch Metalava via `javaexec`. */
    @get:Inject abstract val execOperations: ExecOperations

    /** Runtime JARs from the locally installed Metalava CLI distribution `lib/` directory. */
    @get:Classpath abstract val metalavaClasspath: ConfigurableFileCollection

    /** Freshly generated API signature file produced by [GenerateApiTask]. */
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    @get:NormalizeLineEndings
    abstract val generatedApiFile: RegularFileProperty

    /**
     * Top-level `.txt` finalized snapshots under the surface's `releasedApiDir` (matched via
     * non-recursive `*.txt` so `NAME_ONLY` path sensitivity is exact and subdirectories belonging
     * to other surfaces never affect this task's cache key).
     */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NAME_ONLY)
    @get:IgnoreEmptyDirectories
    @get:NormalizeLineEndings
    abstract val releasedApiFiles: ConfigurableFileCollection

    /** Configured semantic API version for this surface. */
    @get:Input abstract val apiVersion: Property<String>

    /** Shared Metalava XML config defining host-JVM issue severities (`config/issues.xml`). */
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    @get:NormalizeLineEndings
    abstract val issuesConfig: RegularFileProperty

    /**
     * Optional compatibility baseline file collection suppressing approved pre-release breaks
     * (evaluated at execution time so combined baseline-update and check invocations work cleanly).
     */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    @get:NormalizeLineEndings
    abstract val compatBaselineFiles: ConfigurableFileCollection

    /** Exact Gradle command to update the compatibility baseline when a break is intentional. */
    @get:Input abstract val updateBaselineCommandHint: Property<String>

    /** Optional issue IDs hidden via `--hide` strictly for this surface. */
    @get:Input abstract val hiddenIssues: ListProperty<String>

    /** Java launcher used to execute Metalava. */
    @get:Nested abstract val javaLauncher: Property<JavaLauncher>

    /** Sentinel output file written on success so this task participates in Gradle caching. */
    @get:OutputFile abstract val verificationStampFile: RegularFileProperty

    /** Selects the latest released snapshot at execution time and verifies compatibility. */
    @TaskAction
    fun checkCompatibility() {
        val versionStr = apiVersion.get()
        val latestReleased =
            try {
                ApiVersionSelector.selectLatest(releasedApiFiles.files, versionStr)
            } catch (e: IllegalArgumentException) {
                throw GradleException(e.message ?: "Invalid API version '$versionStr'.", e)
            }

        val stamp = verificationStampFile.get().asFile
        stamp.parentFile.mkdirs()

        if (latestReleased == null) {
            logger.info(
                "No finalized API snapshots found for version '$versionStr'; skipping " +
                    "compatibility check."
            )
            stamp.writeText("NO_RELEASED_API\n", Charsets.UTF_8)
            return
        }

        val args =
            mutableListOf(
                "main",
                "--config-file",
                issuesConfig.get().asFile.absolutePath,
                "--check-compatibility:api:released",
                latestReleased.absolutePath,
                "--error-message:compatibility:released",
                "Incompatible API changes detected against ${latestReleased.name}. " +
                    "If intentional, run '${updateBaselineCommandHint.get()}'.",
            )

        for (issueId in hiddenIssues.get()) {
            args.add("--hide")
            args.add(issueId)
        }

        compatBaselineFiles.singleOptionalFile("compatBaselineFiles")?.let { baseline ->
            args.add("--baseline:compatibility:released")
            args.add(baseline.absolutePath)
        }

        // Pass the generated signature file as a positional argument rather than --source-files
        // because --source-files splits on ',' while positional arguments accept paths containing
        // commas verbatim.
        args.add(generatedApiFile.get().asFile.absolutePath)

        MetalavaCliRunner.runMetalava(
            execOperations = execOperations,
            metalavaClasspath = metalavaClasspath,
            javaLauncher = javaLauncher.get(),
            args = args,
            failureContext = "API compatibility check failed against '${latestReleased.name}'",
            logger = logger,
        )

        stamp.writeText("OK:${latestReleased.name}\n", Charsets.UTF_8)
    }
}
