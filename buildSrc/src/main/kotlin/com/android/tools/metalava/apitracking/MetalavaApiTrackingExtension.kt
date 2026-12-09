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

import org.gradle.api.Action
import org.gradle.api.Named
import org.gradle.api.NamedDomainObjectContainer
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property

/**
 * Gradle DSL extension configuring self-hosted Metalava API tracking for one or more API surfaces
 * on the applying project.
 */
abstract class MetalavaApiTrackingExtension {

    /**
     * Gradle project path exposing the `metalavaDistribution` variant (defaults to `:metalava`).
     */
    abstract val metalavaProjectPath: Property<String>

    /** Path to the shared Metalava API surface XML config (`config/api-surfaces.xml`). */
    abstract val apiSurfacesConfig: RegularFileProperty

    /** Path to the shared Metalava issue severity XML config (`config/issues.xml`). */
    abstract val issuesConfig: RegularFileProperty

    /** Java source language level passed to Metalava (`--java-source`). */
    abstract val javaLanguageLevel: Property<String>

    /** Kotlin source language level passed to Metalava (`--kotlin-source`). */
    abstract val kotlinLanguageLevel: Property<String>

    /** Configured API surfaces tracked by this project. */
    abstract val surfaces: NamedDomainObjectContainer<ApiSurfaceTrackingSpec>

    /** Configures an API surface matching `<api-surface name="[name]">` in `api-surfaces.xml`. */
    fun surface(name: String, action: Action<ApiSurfaceTrackingSpec>) {
        // Run action before notifying surfaces.configureEach on new surfaces so eager task hooks
        // (such as tasks.all) see configured properties like apiVersion immediately.
        val existing = surfaces.findByName(name)
        if (existing != null) {
            action.execute(existing)
        } else {
            surfaces.create(name, action)
        }
    }
}

/** Configuration for a single tracked API surface (for example, `metalava-api` or `public`). */
abstract class ApiSurfaceTrackingSpec : Named {

    /**
     * Current semantic API version for this surface (for example, `"1.0"` or `"1.1-alpha01"`).
     *
     * Required; independent of `metalavaVersion` in `version.properties`.
     */
    abstract val apiVersion: Property<String>

    /**
     * Optional list of Gradle project paths whose main sources and compile classpaths are
     * aggregated into this surface. When empty, tracks the applying project's own main sources.
     */
    abstract val sourceProjects: ListProperty<String>

    /** Filename of the checked-in signature file under [apiDir] (defaults to `"current.txt"`). */
    abstract val apiFileName: Property<String>

    /**
     * Directory containing checked-in API signature files and baselines (defaults to
     * `api-surfaces/`, avoiding Android Gerrit's `API-Review` trigger on `.txt` files under
     * `api/`).
     */
    abstract val apiDir: DirectoryProperty

    /**
     * Directory containing immutable finalized snapshots for this surface.
     *
     * Defaults to `<apiDir>/released` when [apiFileName] is `"current.txt"`, or
     * `<apiDir>/released/<stem>` otherwise (for example, `api-surfaces/released/metalava-api`).
     */
    abstract val releasedApiDir: DirectoryProperty

    /**
     * Checked-in API lint baseline file.
     *
     * Defaults to `<apiDir>/lint-baseline.txt` when [apiFileName] is `"current.txt"`, or
     * `<apiDir>/<stem>-lint-baseline.txt` otherwise.
     */
    abstract val lintBaselineFile: RegularFileProperty

    /**
     * Checked-in compatibility baseline file.
     *
     * Defaults to `<apiDir>/compat-baseline.txt` when [apiFileName] is `"current.txt"`, or
     * `<apiDir>/<stem>-compat-baseline.txt` otherwise.
     */
    abstract val compatBaselineFile: RegularFileProperty

    /** Whether to run `--api-lint` during API generation (defaults to `false`). */
    abstract val apiLintEnabled: Property<Boolean>

    /** Whether to check compatibility against the latest released snapshot (defaults to `true`). */
    abstract val checkCompatibility: Property<Boolean>

    /**
     * Default Metalava signature format when creating a new signature file (defaults to `"6.0"`).
     */
    abstract val defaultFormat: Property<String>

    /**
     * Optional Metalava issue IDs to hide (`--hide <id>`) strictly for this surface, overriding
     * [MetalavaApiTrackingExtension.issuesConfig].
     */
    abstract val hiddenIssues: ListProperty<String>
}
