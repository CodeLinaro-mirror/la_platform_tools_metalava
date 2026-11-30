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

import com.android.tools.metalava.configureJvmResolutionAttributes
import java.io.File
import java.util.Locale
import org.gradle.api.GradleException
import org.gradle.api.JavaVersion
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.artifacts.component.ProjectComponentIdentifier
import org.gradle.api.attributes.Category
import org.gradle.api.attributes.Usage
import org.gradle.api.file.RegularFile
import org.gradle.api.plugins.JavaBasePlugin
import org.gradle.api.plugins.JavaPlugin
import org.gradle.api.provider.Provider
import org.gradle.jvm.toolchain.JavaLanguageVersion
import org.gradle.jvm.toolchain.JavaToolchainService
import org.gradle.kotlin.dsl.named

/** Name of the lifecycle task that checks all tracked API surfaces on a project. */
const val CHECK_API_TASK = "checkApi"

/** Name of the lifecycle task that updates all checked-in API signature files on a project. */
private const val UPDATE_API_TASK = "updateApi"

/** Name of the lifecycle task that updates compatibility baselines on a project. */
private const val UPDATE_API_COMPATIBILITY_BASELINE_TASK = "updateApiCompatibilityBaseline"

/** Name of the lifecycle task that updates API lint baselines on a project. */
private const val UPDATE_API_LINT_BASELINE_TASK = "updateApiLintBaseline"

/** Name of the lifecycle task that finalizes released API snapshots on a project. */
private const val FINALIZE_API_TASK = "finalizeApi"

/**
 * Internal Gradle convention plugin (`id("metalava-api-tracking")`) enabling self-hosted API
 * signature generation, diff checking, API lint, compatibility verification, baseline updates, and
 * version finalization using the locally built Metalava CLI distribution.
 */
class MetalavaApiTrackingPlugin : Plugin<Project> {

    override fun apply(project: Project) {
        // Apply JavaBasePlugin so both the root project and JVM subprojects have
        // LifecycleBasePlugin (`check`), JvmEcosystemPlugin attribute rules, and
        // JavaToolchainService without creating Java source sets or compile/jar tasks on root.
        project.plugins.apply(JavaBasePlugin::class.java)
        configureApiTrackingAttributesSchema(project)

        val extension =
            project.extensions.create(
                "metalavaApiTracking",
                MetalavaApiTrackingExtension::class.java,
            )

        val rootDir = project.isolated.rootProject.projectDirectory
        extension.metalavaProjectPath.convention(":metalava")
        extension.apiSurfacesConfig.convention(rootDir.file("config/api-surfaces.xml"))
        extension.issuesConfig.convention(rootDir.file("config/issues.xml"))
        extension.javaLanguageLevel.convention("17")
        extension.kotlinLanguageLevel.convention("2.2")

        // Resolve the locally built Metalava CLI distribution non-transitively so even leaf
        // libraries depended on by :metalava have zero configuration/project-graph cycles.
        val metalavaToolScope =
            project.configurations.dependencyScope("metalavaApiTrackingToolScope") { config ->
                config.dependencies.addLater(
                    extension.metalavaProjectPath.map { project.dependencies.project(it) }
                )
            }
        val metalavaToolDist =
            project.configurations.resolvable("metalavaApiTrackingToolDist") { config ->
                config.extendsFrom(metalavaToolScope)
                config.isTransitive = false
                config.attributes { attrs ->
                    attrs.attribute(
                        Category.CATEGORY_ATTRIBUTE,
                        project.objects.named(METALAVA_DISTRIBUTION_CATEGORY),
                    )
                }
            }
        val projectLayout = project.layout
        val metalavaClasspath =
            metalavaToolDist.map { config ->
                config.incoming.files.asFileTree.matching { pattern ->
                    pattern.include("lib/*.jar")
                }
            }

        // Use the running JVM toolchain so offline builds never attempt a toolchain download while
        // keeping @Nested JavaLauncher cache keys relocatable across checkouts.
        val javaToolchainService = project.extensions.getByType(JavaToolchainService::class.java)
        val javaLauncherProvider =
            javaToolchainService.launcherFor { spec ->
                spec.languageVersion.set(JavaLanguageVersion.of(JavaVersion.current().majorVersion))
            }

        val checkApiTask =
            project.tasks.register(CHECK_API_TASK) { task ->
                task.group = "verification"
                task.description = "Verifies all tracked API signature files and compatibility."
            }
        val updateApiTask =
            project.tasks.register(UPDATE_API_TASK) { task ->
                task.group = "verification"
                task.description = "Updates all checked-in API signature files on this project."
            }
        val updateCompatBaselineTask =
            project.tasks.register(UPDATE_API_COMPATIBILITY_BASELINE_TASK) { task ->
                task.group = "verification"
                task.description = "Updates compatibility baselines for all tracked surfaces."
            }
        val updateLintBaselineTask =
            project.tasks.register(UPDATE_API_LINT_BASELINE_TASK) { task ->
                task.group = "verification"
                task.description = "Updates API lint baselines for lint-enabled tracked surfaces."
            }
        val finalizeApiTask =
            project.tasks.register(FINALIZE_API_TASK) { task ->
                task.group = "verification"
                task.description = "Finalizes released API snapshots for all tracked surfaces."
            }

        project.tasks.named(JavaBasePlugin.CHECK_TASK_NAME).configure { check ->
            check.dependsOn(checkApiTask)
        }

        // Register single-module source directory tracking at top level (never nested inside
        // plugins.withType) so surfaces with empty sourceProjects stay completely lazy.
        val singleModuleSourceDirs = project.mainJavaAndKotlinSourceDirectories()
        val formatOverrideProvider = project.providers.gradleProperty("metalavaApiFormat")
        val apiVersionOverrideProvider = project.providers.gradleProperty("apiVersion")
        val seenTaskSuffixes = mutableMapOf<String, String>()

        /**
         * Validates all configured surfaces once any API-tracking task is realized, ensuring
         * invalid versions, filenames, missing Java plugins, or cross-surface collisions fail fast
         * without forcing eager evaluation during unrelated builds.
         */
        fun validateAllSurfaces() {
            val seenApiFiles = mutableMapOf<File, String>()
            val seenReleasedDirs = mutableMapOf<File, String>()
            for (surfaceSpec in extension.surfaces) {
                val slug = surfaceSpec.name
                val configuredVersion =
                    surfaceSpec.apiVersion.orNull?.takeIf { it.isNotBlank() }
                        ?: throw GradleException(
                            "metalavaApiTracking.surface(\"$slug\") in '${project.path}' must " +
                                "configure apiVersion."
                        )
                try {
                    ApiVersion.parse(configuredVersion)
                } catch (e: IllegalArgumentException) {
                    throw GradleException(
                        "Invalid apiVersion '$configuredVersion' on surface '$slug' in " +
                            "'${project.path}': ${e.message}",
                        e,
                    )
                }

                val configuredFileName = surfaceSpec.apiFileName.get()
                validateApiFileName(configuredFileName, slug, project.path)

                val normalizedCheckedInFile =
                    surfaceSpec.apiDir
                        .file(configuredFileName)
                        .get()
                        .asFile
                        .absoluteFile
                        .normalize()
                val previousFileSurface = seenApiFiles.put(normalizedCheckedInFile, slug)
                if (previousFileSurface != null) {
                    throw GradleException(
                        "Surfaces '$previousFileSurface' and '$slug' in '${project.path}' map to " +
                            "the same checked-in API file '${normalizedCheckedInFile.path}'. " +
                            "Configure distinct apiFileName or apiDir values."
                    )
                }

                val normalizedReleasedDir =
                    surfaceSpec.releasedApiDir.get().asFile.absoluteFile.normalize()
                val previousReleasedSurface = seenReleasedDirs.put(normalizedReleasedDir, slug)
                if (previousReleasedSurface != null) {
                    throw GradleException(
                        "Surfaces '$previousReleasedSurface' and '$slug' in '${project.path}' " +
                            "map to the same releasedApiDir '${normalizedReleasedDir.path}'. " +
                            "Configure distinct releasedApiDir values."
                    )
                }

                if (surfaceSpec.sourceProjects.get().isEmpty()) {
                    validateSingleModuleJavaPlugin(project, slug)
                }
            }

            // Validate baseline files in a second pass after seenApiFiles is populated so
            // collisions with checked-in API files are caught regardless of surface ordering,
            // preventing parallel @UntrackedTask baseline runs from racing on the same path.
            val seenBaselineFiles = mutableMapOf<File, Pair<String, String>>()
            for (surfaceSpec in extension.surfaces) {
                val slug = surfaceSpec.name
                val baselines =
                    listOf(
                        "lintBaselineFile" to surfaceSpec.lintBaselineFile,
                        "compatBaselineFile" to surfaceSpec.compatBaselineFile,
                    )
                for ((propertyName, property) in baselines) {
                    val normalizedBaseline = property.get().asFile.absoluteFile.normalize()
                    val apiCollisionSurface = seenApiFiles[normalizedBaseline]
                    if (apiCollisionSurface != null) {
                        throw GradleException(
                            "Surface '$slug' $propertyName in '${project.path}' collides with " +
                                "checked-in API file of surface '$apiCollisionSurface' at " +
                                "'${normalizedBaseline.path}'. Configure distinct file paths."
                        )
                    }
                    val previousBaseline =
                        seenBaselineFiles.put(normalizedBaseline, slug to propertyName)
                    if (previousBaseline != null) {
                        val (prevSlug, prevProperty) = previousBaseline
                        throw GradleException(
                            "Surface '$slug' $propertyName and surface '$prevSlug' " +
                                "$prevProperty in '${project.path}' map to the same baseline " +
                                "file '${normalizedBaseline.path}'. Configure distinct baseline " +
                                "file paths."
                        )
                    }
                }
            }
        }

        // Defer cross-surface validation until task-graph construction (after the build script
        // finishes configuring every surface), so eager task hooks like tasks.all {} do not
        // trigger validation mid-DSL before apiVersion and other properties are set, while
        // unrelated builds never evaluate validation at all.
        var surfacesValidated = false
        val validatedSurfaces: Provider<Boolean> =
            project.providers.provider {
                if (!surfacesValidated) {
                    validateAllSurfaces()
                    surfacesValidated = true
                }
                true
            }
        val validatedSurfaceCheck: Provider<List<Any>> = validatedSurfaces.map { emptyList() }
        updateApiTask.configure { it.dependsOn(validatedSurfaceCheck) }
        checkApiTask.configure { it.dependsOn(validatedSurfaceCheck) }
        updateCompatBaselineTask.configure { it.dependsOn(validatedSurfaceCheck) }
        updateLintBaselineTask.configure { it.dependsOn(validatedSurfaceCheck) }
        finalizeApiTask.configure { it.dependsOn(validatedSurfaceCheck) }

        // Configure per-surface conventions and register lazy configurations and tasks reactively
        // without afterEvaluate.
        extension.surfaces.configureEach { spec ->
            val surfaceSlug = spec.name
            if (!SURFACE_NAME_REGEX.matches(surfaceSlug)) {
                throw GradleException(
                    "Invalid surface name '$surfaceSlug' in '${project.path}': must match " +
                        "Metalava's lowercase hyphenated identifier pattern '[a-z]+(-[a-z]+)*'."
                )
            }

            val taskSuffix = surfaceTaskSuffix(surfaceSlug)
            if (taskSuffix == "Api") {
                throw GradleException(
                    "Invalid surface name '$surfaceSlug' in '${project.path}': surface tasks " +
                        "would collide with lifecycle tasks (such as '$UPDATE_API_TASK')."
                )
            }
            val previousSuffixSurface = seenTaskSuffixes.put(taskSuffix, surfaceSlug)
            if (previousSuffixSurface != null) {
                throw GradleException(
                    "Surfaces '$previousSuffixSurface' and '$surfaceSlug' in '${project.path}' " +
                        "produce colliding task suffix '$taskSuffix'."
                )
            }

            spec.apiFileName.convention("current.txt")

            // Default to "api-surfaces/" rather than "api/" so checked-in Metalava .txt signature
            // files do not trigger Android Gerrit's All-Projects API-Review submit requirement
            // (which matches `(^|/)api/.*\.txt$`) on Metalava changes or merges into Android.
            spec.apiDir.convention(projectLayout.projectDirectory.dir("api-surfaces"))
            spec.apiLintEnabled.convention(false)
            spec.checkCompatibility.convention(true)
            spec.defaultFormat.convention("6.0")

            val filePrefixProvider =
                spec.apiFileName.map { fileName ->
                    if (fileName == "current.txt") "" else "${fileName.removeSuffix(".txt")}-"
                }
            spec.releasedApiDir.convention(
                spec.apiDir.dir(
                    spec.apiFileName.map { fileName ->
                        if (fileName == "current.txt") {
                            "released"
                        } else {
                            "released/${fileName.removeSuffix(".txt")}"
                        }
                    }
                )
            )
            spec.lintBaselineFile.convention(
                spec.apiDir.file(filePrefixProvider.map { "${it}lint-baseline.txt" })
            )
            spec.compatBaselineFile.convention(
                spec.apiDir.file(filePrefixProvider.map { "${it}compat-baseline.txt" })
            )

            val checkedInApiFileProvider: Provider<RegularFile> = spec.apiDir.file(spec.apiFileName)
            val validatedSourceProjects: Provider<List<String>> =
                validatedSurfaces.flatMap { spec.sourceProjects }
            val generatedApiFileProvider: Provider<RegularFile> =
                projectLayout.buildDirectory.file(spec.apiFileName.map { "api/$surfaceSlug/$it" })

            // Register aggregated multi-module configurations lazily; they remain unrealized on
            // single-module surfaces (where sourceProjects is empty) and on unrelated builds.
            val sourcesScope =
                project.configurations.dependencyScope("apiTracking${taskSuffix}SourcesScope") {
                    config ->
                    config.dependencies.addAllLater(
                        validatedSourceProjects.map { paths ->
                            paths.map { project.dependencies.project(it) }
                        }
                    )
                }
            val trackedSources =
                project.configurations.resolvable("apiTracking${taskSuffix}Sources") { config ->
                    config.extendsFrom(sourcesScope)
                    config.isTransitive = false
                    config.attributes { attrs ->
                        attrs.attribute(
                            Category.CATEGORY_ATTRIBUTE,
                            project.objects.named(METALAVA_API_SOURCES_CATEGORY),
                        )
                    }
                }

            val classpathScope =
                project.configurations.dependencyScope("apiTracking${taskSuffix}ClasspathScope") {
                    config ->
                    config.dependencies.addAllLater(
                        validatedSourceProjects.map { paths ->
                            paths.map { project.dependencies.project(it) }
                        }
                    )
                }
            val trackedClasspath =
                project.configurations.resolvable("apiTracking${taskSuffix}Classpath") { config ->
                    config.extendsFrom(classpathScope)
                    val targetJvmVersion =
                        JavaVersion.toVersion(extension.javaLanguageLevel.get())
                            .majorVersion
                            .toInt()
                    configureJvmResolutionAttributes(
                        project = project,
                        config = config,
                        usageName = Usage.JAVA_API,
                        targetJvmVersion = targetJvmVersion,
                    )
                    config.attributes { attrs ->
                        attrs.attribute(
                            Category.CATEGORY_ATTRIBUTE,
                            project.objects.named(METALAVA_API_COMPILE_CLASSPATH_CATEGORY),
                        )
                    }
                }

            val sourceDirsCollection = project.objects.fileCollection()
            sourceDirsCollection.from(
                validatedSourceProjects.map { paths ->
                    if (paths.isEmpty()) {
                        validateSingleModuleJavaPlugin(project, surfaceSlug)
                        singleModuleSourceDirs
                    } else {
                        trackedSources.get().incoming.files
                    }
                }
            )

            val compileClasspathCollection = project.objects.fileCollection()
            compileClasspathCollection.from(
                validatedSourceProjects.map { paths ->
                    if (paths.isEmpty()) {
                        validateSingleModuleJavaPlugin(project, surfaceSlug)
                        project.configurations.named("compileClasspath").get()
                    } else {
                        // Record canonical absolute project paths so relative paths such as
                        // "metalava-model" match ProjectComponentIdentifier.projectPath.
                        val excludedPaths =
                            paths.map { project.dependencies.project(it).path }.toSet()
                        trackedClasspath
                            .get()
                            .incoming
                            .artifactView { view ->
                                // Exclude the tracked source projects themselves from --classpath
                                // because their sources are passed directly via @sources.rsp.
                                view.componentFilter { id ->
                                    (id as? ProjectComponentIdentifier)?.projectPath !in
                                        excludedPaths
                                }
                            }
                            .files
                    }
                }
            )

            val extractFormatHeaderTask =
                project.tasks.register(
                    "extract${taskSuffix}FormatHeader",
                    ExtractApiFormatHeaderTask::class.java,
                ) { task ->
                    task.group = "verification"
                    task.description =
                        "Extracts the signature format header for the '$surfaceSlug' surface."
                    task.dependsOn(validatedSurfaceCheck)
                    task.checkedInApiFiles.from(checkedInApiFileProvider)
                    task.formatHeaderFile.set(
                        projectLayout.buildDirectory.file("api/$surfaceSlug/meta/format-header.txt")
                    )
                }

            val projectDir = projectLayout.projectDirectory.asFile
            val expectedRelativePath =
                checkedInApiFileProvider.map { rf ->
                    rf.asFile.relativeTo(projectDir).invariantSeparatorsPath
                }
            val taskPathPrefix = if (project.path == ":") ":" else "${project.path}:"
            val updateHint = "./gradlew ${taskPathPrefix}$UPDATE_API_TASK"
            val updateCompatBaselineHint =
                "./gradlew ${taskPathPrefix}$UPDATE_API_COMPATIBILITY_BASELINE_TASK"
            val updateLintBaselineHint = "./gradlew ${taskPathPrefix}$UPDATE_API_LINT_BASELINE_TASK"

            val updateSurfaceLintBaselineTask =
                project.tasks.register(
                    "update${taskSuffix}LintBaseline",
                    UpdateApiLintBaselineTask::class.java,
                ) { task ->
                    task.group = "verification"
                    task.description = "Updates the '$surfaceSlug' API lint baseline file."
                    task.dependsOn(validatedSurfaceCheck)
                    task.onlyIf { spec.apiLintEnabled.get() }
                    task.metalavaClasspath.from(metalavaClasspath)
                    task.apiSurfacesConfig.set(extension.apiSurfacesConfig)
                    task.issuesConfig.set(extension.issuesConfig)
                    task.surfaceName.set(surfaceSlug)
                    task.javaLanguageLevel.set(extension.javaLanguageLevel)
                    task.kotlinLanguageLevel.set(extension.kotlinLanguageLevel)
                    task.sourceDirectories.from(sourceDirsCollection)
                    task.compileClasspath.from(compileClasspathCollection)
                    task.hiddenIssues.set(spec.hiddenIssues)
                    task.javaLauncher.set(javaLauncherProvider)
                    task.baselineFile.set(spec.lintBaselineFile)
                }
            updateLintBaselineTask.configure { task ->
                task.dependsOn(
                    spec.apiLintEnabled.map { enabled ->
                        if (enabled) listOf(updateSurfaceLintBaselineTask) else emptyList()
                    }
                )
            }

            val generateTask =
                project.tasks.register("generate$taskSuffix", GenerateApiTask::class.java) { task ->
                    task.group = "verification"
                    task.description = "Generates the '$surfaceSlug' API signature file."
                    task.dependsOn(validatedSurfaceCheck)
                    task.mustRunAfter(updateSurfaceLintBaselineTask)
                    task.lintBaselineFiles.from(
                        spec.apiLintEnabled.map { enabled ->
                            if (enabled) listOf(spec.lintBaselineFile) else emptyList()
                        }
                    )
                    task.updateLintBaselineCommandHint.set(
                        spec.apiLintEnabled.map { enabled ->
                            if (enabled) updateLintBaselineHint else ""
                        }
                    )
                    task.metalavaClasspath.from(metalavaClasspath)
                    task.sourceDirectories.from(sourceDirsCollection)
                    task.compileClasspath.from(compileClasspathCollection)
                    task.apiSurfacesConfig.set(extension.apiSurfacesConfig)
                    task.issuesConfig.set(extension.issuesConfig)
                    task.surfaceName.set(surfaceSlug)
                    task.javaLanguageLevel.set(extension.javaLanguageLevel)
                    task.kotlinLanguageLevel.set(extension.kotlinLanguageLevel)
                    task.defaultFormat.set(spec.defaultFormat)
                    task.formatHeaderFile.set(
                        extractFormatHeaderTask.flatMap { it.formatHeaderFile }
                    )
                    task.formatOverride.set(formatOverrideProvider)
                    task.apiLintEnabled.set(spec.apiLintEnabled)
                    task.hiddenIssues.set(spec.hiddenIssues)
                    task.javaLauncher.set(javaLauncherProvider)
                    task.outputApiFile.set(generatedApiFileProvider)
                }

            val updateSurfaceTask =
                project.tasks.register("update$taskSuffix", UpdateApiTask::class.java) { task ->
                    task.group = "verification"
                    task.description = "Updates the checked-in '$surfaceSlug' API signature file."
                    task.dependsOn(validatedSurfaceCheck)
                    task.generatedApiFile.set(generateTask.flatMap { it.outputApiFile })
                    task.checkedInApiFile.set(checkedInApiFileProvider)
                }
            updateApiTask.configure { it.dependsOn(updateSurfaceTask) }

            val checkCurrentTask =
                project.tasks.register(
                    "check${taskSuffix}Current",
                    CheckApiCurrentTask::class.java,
                ) { task ->
                    task.group = "verification"
                    task.description =
                        "Checks the '$surfaceSlug' API signature matches the checked-in file."
                    task.dependsOn(validatedSurfaceCheck)
                    task.mustRunAfter(updateSurfaceTask)
                    task.generatedApiFile.set(generateTask.flatMap { it.outputApiFile })
                    task.checkedInApiFiles.from(checkedInApiFileProvider)
                    task.expectedCheckedInPath.set(expectedRelativePath)
                    task.updateCommandHint.set(updateHint)
                    task.verificationStampFile.set(
                        projectLayout.buildDirectory.file("api/$surfaceSlug/check-current.ok")
                    )
                }
            checkApiTask.configure { it.dependsOn(checkCurrentTask) }

            val releasedApiFiles =
                project.objects.fileTree().from(spec.releasedApiDir).matching { pattern ->
                    pattern.include("*.txt")
                }

            val updateSurfaceCompatBaselineTask =
                project.tasks.register(
                    "update${taskSuffix}CompatibilityBaseline",
                    UpdateApiCompatibilityBaselineTask::class.java,
                ) { task ->
                    task.group = "verification"
                    task.description = "Updates the '$surfaceSlug' compatibility baseline file."
                    task.dependsOn(validatedSurfaceCheck)
                    task.onlyIf { spec.checkCompatibility.get() }
                    task.metalavaClasspath.from(metalavaClasspath)
                    task.issuesConfig.set(extension.issuesConfig)
                    task.generatedApiFile.set(generateTask.flatMap { it.outputApiFile })
                    task.releasedApiFiles.from(releasedApiFiles)
                    task.apiVersion.set(spec.apiVersion)
                    task.hiddenIssues.set(spec.hiddenIssues)
                    task.javaLauncher.set(javaLauncherProvider)
                    task.baselineFile.set(spec.compatBaselineFile)
                }
            updateCompatBaselineTask.configure { task ->
                task.dependsOn(
                    spec.checkCompatibility.map { enabled ->
                        if (enabled) listOf(updateSurfaceCompatBaselineTask) else emptyList()
                    }
                )
            }

            val checkCompatTask =
                project.tasks.register(
                    "check${taskSuffix}Compatibility",
                    CheckApiCompatibilityTask::class.java,
                ) { task ->
                    task.group = "verification"
                    task.description =
                        "Checks '$surfaceSlug' API compatibility against latest release."
                    task.dependsOn(validatedSurfaceCheck)
                    task.onlyIf { spec.checkCompatibility.get() }
                    task.mustRunAfter(updateSurfaceCompatBaselineTask)
                    task.metalavaClasspath.from(metalavaClasspath)
                    task.generatedApiFile.set(generateTask.flatMap { it.outputApiFile })
                    task.releasedApiFiles.from(releasedApiFiles)
                    task.apiVersion.set(spec.apiVersion)
                    task.issuesConfig.set(extension.issuesConfig)
                    task.compatBaselineFiles.from(spec.compatBaselineFile)
                    task.updateBaselineCommandHint.set(updateCompatBaselineHint)
                    task.hiddenIssues.set(spec.hiddenIssues)
                    task.javaLauncher.set(javaLauncherProvider)
                    task.verificationStampFile.set(
                        projectLayout.buildDirectory.file("api/$surfaceSlug/check-compat.ok")
                    )
                }
            checkApiTask.configure { task ->
                task.dependsOn(
                    spec.checkCompatibility.map { enabled ->
                        if (enabled) listOf(checkCompatTask) else emptyList()
                    }
                )
            }

            val finalizeSurfaceTask =
                project.tasks.register("finalize$taskSuffix", FinalizeApiTask::class.java) { task ->
                    task.group = "verification"
                    task.description =
                        "Freezes the '$surfaceSlug' checked-in API into an immutable release."
                    task.dependsOn(validatedSurfaceCheck)
                    task.mustRunAfter(updateSurfaceTask)
                    task.dependsOn(checkCurrentTask)
                    task.dependsOn(
                        spec.checkCompatibility.map { enabled ->
                            if (enabled) listOf(checkCompatTask) else emptyList()
                        }
                    )
                    task.checkedInApiFile.set(checkedInApiFileProvider)
                    task.releasedApiDir.set(spec.releasedApiDir)
                    task.apiVersion.set(apiVersionOverrideProvider.orElse(spec.apiVersion))
                    task.compatBaselineFile.set(spec.compatBaselineFile)
                }
            finalizeApiTask.configure { it.dependsOn(finalizeSurfaceTask) }
        }
    }

    companion object {
        /** Valid lowercase hyphenated surface name pattern matching Metalava's `config.xsd`. */
        private val SURFACE_NAME_REGEX = Regex("^[a-z]+(-[a-z]+)*$")

        /** Fails fast when a single-module surface is configured on a non-Java project. */
        private fun validateSingleModuleJavaPlugin(project: Project, surfaceSlug: String) {
            if (!project.plugins.hasPlugin(JavaPlugin::class.java)) {
                throw GradleException(
                    "metalavaApiTracking.surface(\"$surfaceSlug\") in '${project.path}' has no " +
                        "sourceProjects configured, but '${project.path}' does not apply the " +
                        "Java plugin."
                )
            }
        }

        /**
         * Validates that [fileName] is a plain `.txt` filename without path separators or an empty
         * stem (Metalava uses the `.txt` extension to recognize signature file inputs).
         */
        private fun validateApiFileName(
            fileName: String,
            surfaceName: String,
            projectPath: String,
        ) {
            val stem = fileName.removeSuffix(".txt")
            val isPlainTxt =
                fileName.endsWith(".txt") &&
                    stem.isNotBlank() &&
                    stem.trim() == stem &&
                    stem != "." &&
                    stem != ".." &&
                    !fileName.contains('/') &&
                    !fileName.contains('\\')
            if (!isPlainTxt) {
                throw GradleException(
                    "Invalid apiFileName '$fileName' on surface '$surfaceName' in '$projectPath': " +
                        "must be a plain '<name>.txt' filename without path separators."
                )
            }
        }

        /**
         * Converts a hyphenated API surface name into a clean PascalCase task suffix ending with
         * `Api` (for example, `"public"` -> `"PublicApi"`, `"metalava-api"` -> `"MetalavaApi"`).
         */
        internal fun surfaceTaskSuffix(surfaceName: String): String {
            val pascal =
                surfaceName
                    .split('-')
                    .filter { it.isNotEmpty() }
                    .joinToString("") { part -> part.replaceFirstChar { it.titlecase(Locale.US) } }
            return if (pascal.endsWith("Api")) pascal else "${pascal}Api"
        }
    }
}
