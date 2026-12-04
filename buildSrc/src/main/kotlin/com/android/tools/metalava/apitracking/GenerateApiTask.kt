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
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Classpath
import org.gradle.api.tasks.IgnoreEmptyDirectories
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Nested
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.jvm.toolchain.JavaLauncher
import org.gradle.process.ExecOperations
import org.gradle.work.NormalizeLineEndings

/**
 * Generates a Metalava API signature file for a single tracked surface by invoking the locally
 * built Metalava CLI distribution in an isolated JVM.
 */
@CacheableTask
abstract class GenerateApiTask : DefaultTask() {

    /** Process execution service used to launch Metalava via `javaexec`. */
    @get:Inject abstract val execOperations: ExecOperations

    /** Runtime JARs from the locally installed Metalava CLI distribution `lib/` directory. */
    @get:Classpath abstract val metalavaClasspath: ConfigurableFileCollection

    /** Main Java and Kotlin source directories to parse for this surface. */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    @get:IgnoreEmptyDirectories
    @get:NormalizeLineEndings
    abstract val sourceDirectories: ConfigurableFileCollection

    /** Compile classpath entries needed to resolve types referenced by [sourceDirectories]. */
    @get:Classpath abstract val compileClasspath: ConfigurableFileCollection

    /** Shared Metalava XML config defining API surfaces (`config/api-surfaces.xml`). */
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    @get:NormalizeLineEndings
    abstract val apiSurfacesConfig: RegularFileProperty

    /** Shared Metalava XML config defining host-JVM issue severities (`config/issues.xml`). */
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    @get:NormalizeLineEndings
    abstract val issuesConfig: RegularFileProperty

    /** Name of the `<api-surface>` element in [apiSurfacesConfig] to generate. */
    @get:Input abstract val surfaceName: Property<String>

    /** Java source language level passed via `--java-source`. */
    @get:Input abstract val javaLanguageLevel: Property<String>

    /** Kotlin source language level passed via `--kotlin-source`. */
    @get:Input abstract val kotlinLanguageLevel: Property<String>

    /** Default Metalava signature format used when no existing API header is present. */
    @get:Input abstract val defaultFormat: Property<String>

    /**
     * Optional extracted format header file (from [ExtractApiFormatHeaderTask]) passed via
     * `--use-same-format-as` so routine updates preserve the existing format header without hashing
     * the full checked-in signature body.
     */
    @get:InputFile
    @get:Optional
    @get:PathSensitive(PathSensitivity.NONE)
    @get:NormalizeLineEndings
    abstract val formatHeaderFile: RegularFileProperty

    /**
     * Optional explicit format specifier override (via `-PmetalavaApiFormat=<specifier>`) for
     * intentional signature format migrations.
     */
    @get:Input @get:Optional abstract val formatOverride: Property<String>

    /** Whether `--api-lint` should be run during API generation. */
    @get:Input abstract val apiLintEnabled: Property<Boolean>

    /**
     * Optional checked-in API lint baseline file collection (evaluated at execution time and wired
     * only when [apiLintEnabled] is `true`).
     */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    @get:NormalizeLineEndings
    abstract val lintBaselineFiles: ConfigurableFileCollection

    /** Hint command displayed when API lint reports unbaselined issues. */
    @get:Input @get:Optional abstract val updateLintBaselineCommandHint: Property<String>

    /** Optional issue IDs hidden via `--hide` strictly for this surface. */
    @get:Input abstract val hiddenIssues: ListProperty<String>

    /** Java launcher used both to execute Metalava and to supply `--jdk-home`. */
    @get:Nested abstract val javaLauncher: Property<JavaLauncher>

    /** Generated API signature file under `build/api/`. */
    @get:OutputFile abstract val outputApiFile: RegularFileProperty

    /** Runs the Metalava CLI to generate [outputApiFile]. */
    @TaskAction
    fun generate() {
        val outputFile = outputApiFile.get().asFile
        outputFile.parentFile.mkdirs()

        val responseFile = temporaryDir.resolve("sources.rsp")
        val launcher = javaLauncher.get()

        val args = mutableListOf<String>()
        MetalavaCliRunner.addSourceParsingArgs(
            args = args,
            apiSurfacesConfig = apiSurfacesConfig.get().asFile,
            issuesConfig = issuesConfig.get().asFile,
            surfaceName = surfaceName.get(),
            javaLanguageLevel = javaLanguageLevel.get(),
            kotlinLanguageLevel = kotlinLanguageLevel.get(),
            javaLauncher = launcher,
            sourceDirectories = sourceDirectories,
            compileClasspath = compileClasspath,
            responseFile = responseFile,
        )

        args.add("--api")
        args.add(outputFile.absolutePath)

        for (issueId in hiddenIssues.get()) {
            args.add("--hide")
            args.add(issueId)
        }

        // Preserve the checked-in file's format header unless an explicit format override was
        // requested (for intentional format migrations).
        val overrideFormat = formatOverride.orNull?.takeIf { it.isNotBlank() }
        val headerFile = formatHeaderFile.orNull?.asFile?.takeIf { it.isFile && it.length() > 0L }
        if (overrideFormat != null) {
            args.add("--format")
            args.add(overrideFormat)
        } else {
            args.add("--format")
            args.add(defaultFormat.get())
            if (headerFile != null) {
                args.add("--use-same-format-as")
                args.add(headerFile.absolutePath)
            }
        }

        if (apiLintEnabled.get()) {
            args.add("--api-lint")
            lintBaselineFiles.singleOptionalFile("lintBaselineFiles")?.let { baseline ->
                args.add("--baseline:api-lint")
                args.add(baseline.absolutePath)
            }
            updateLintBaselineCommandHint.orNull
                ?.takeIf { it.isNotBlank() }
                ?.let { hint ->
                    args.add("--error-message:api-lint")
                    args.add(
                        "API lint errors detected. Fix them or run '$hint' to update the baseline."
                    )
                }
        }

        MetalavaCliRunner.runMetalava(
            execOperations = execOperations,
            metalavaClasspath = metalavaClasspath,
            javaLauncher = launcher,
            args = args,
            failureContext = "Failed to generate API signature for surface '${surfaceName.get()}'",
            logger = logger,
        )
    }
}
