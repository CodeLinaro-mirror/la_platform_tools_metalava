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
 * Updates a checked-in API lint baseline (`--update-baseline:api-lint`) in place by running
 * `--api-lint` on [sourceDirectories], deleting the baseline file when empty.
 */
@UntrackedTask(because = "Updates checked-in Metalava API lint baseline files in the workspace")
abstract class UpdateApiLintBaselineTask : DefaultTask() {

    /** Process execution service used to launch Metalava via `javaexec`. */
    @get:Inject abstract val execOperations: ExecOperations

    /** Runtime JARs from the locally installed Metalava CLI distribution `lib/` directory. */
    @get:Classpath abstract val metalavaClasspath: ConfigurableFileCollection

    /** Shared Metalava XML config defining API surfaces (`config/api-surfaces.xml`). */
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val apiSurfacesConfig: RegularFileProperty

    /** Shared Metalava XML config defining host-JVM issue severities (`config/issues.xml`). */
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val issuesConfig: RegularFileProperty

    /** Name of the `<api-surface>` element in [apiSurfacesConfig] to lint. */
    @get:Input abstract val surfaceName: Property<String>

    /** Java source language level passed via `--java-source`. */
    @get:Input abstract val javaLanguageLevel: Property<String>

    /** Kotlin source language level passed via `--kotlin-source`. */
    @get:Input abstract val kotlinLanguageLevel: Property<String>

    /** Main Java and Kotlin source directories to parse for this surface. */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    @get:IgnoreEmptyDirectories
    abstract val sourceDirectories: ConfigurableFileCollection

    /** Compile classpath entries needed to resolve types referenced by [sourceDirectories]. */
    @get:Classpath abstract val compileClasspath: ConfigurableFileCollection

    /** Optional issue IDs hidden via `--hide` strictly for this surface. */
    @get:Input abstract val hiddenIssues: ListProperty<String>

    /** Java launcher used both to execute Metalava and to supply `--jdk-home`. */
    @get:Nested abstract val javaLauncher: Property<JavaLauncher>

    /** Destination checked-in API lint baseline file to create, overwrite, or delete. */
    @get:Internal abstract val baselineFile: RegularFileProperty

    /** Regenerates [baselineFile] by running `--api-lint` on [sourceDirectories]. */
    @TaskAction
    fun updateApiLintBaseline() {
        val targetBaseline = baselineFile.get().asFile
        val surface = surfaceName.get()
        val responseFile = temporaryDir.resolve("sources.rsp")
        val launcher = javaLauncher.get()

        val args = mutableListOf<String>()
        MetalavaCliRunner.addSourceParsingArgs(
            args = args,
            apiSurfacesConfig = apiSurfacesConfig.get().asFile,
            issuesConfig = issuesConfig.get().asFile,
            surfaceName = surface,
            javaLanguageLevel = javaLanguageLevel.get(),
            kotlinLanguageLevel = kotlinLanguageLevel.get(),
            javaLauncher = launcher,
            sourceDirectories = sourceDirectories,
            compileClasspath = compileClasspath,
            responseFile = responseFile,
        )

        args.add("--api-lint")
        args.add("--baseline:api-lint")
        args.add(targetBaseline.absolutePath)
        args.add("--update-baseline:api-lint")
        args.add(targetBaseline.absolutePath)
        args.add("--delete-empty-baselines")
        for (issueId in hiddenIssues.get()) {
            args.add("--hide")
            args.add(issueId)
        }

        MetalavaCliRunner.withSilentBaselinePlaceholder(targetBaseline) {
            MetalavaCliRunner.runMetalava(
                execOperations = execOperations,
                metalavaClasspath = metalavaClasspath,
                javaLauncher = launcher,
                args = args,
                failureContext = "Failed to update API lint baseline for surface '$surface'",
                logger = logger,
            )
        }
    }
}
