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

import com.android.tools.metalava.EMBED_API_CONFIGURATION
import com.android.tools.metalava.EMBED_IMPLEMENTATION_CONFIGURATION
import com.android.tools.metalava.configureJvmResolutionAttributes
import org.gradle.api.Project
import org.gradle.api.attributes.AttributeCompatibilityRule
import org.gradle.api.attributes.AttributeDisambiguationRule
import org.gradle.api.attributes.Category
import org.gradle.api.attributes.CompatibilityCheckDetails
import org.gradle.api.attributes.MultipleCandidatesDetails
import org.gradle.api.attributes.Usage
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.plugins.JavaLibraryPlugin
import org.gradle.api.plugins.JavaPlugin
import org.gradle.api.tasks.SourceSetContainer
import org.gradle.kotlin.dsl.named
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension

/** Consumable configuration on `:metalava` exposing the `installDist` distribution directory. */
const val METALAVA_DISTRIBUTION_CONFIGURATION = "metalavaDistribution"

/** Gradle [Category] attribute value identifying the Metalava CLI distribution variant. */
const val METALAVA_DISTRIBUTION_CATEGORY = "metalava-distribution"

/** Consumable configuration on JVM subprojects exposing main Java and Kotlin source directories. */
private const val API_TRACKING_SOURCES_CONFIGURATION = "apiTrackingSources"

/** Gradle [Category] attribute value identifying main source directories for API tracking. */
const val METALAVA_API_SOURCES_CATEGORY = "metalava-api-sources"

/** Consumable configuration on JVM subprojects exposing compile classpath elements for tracking. */
private const val API_TRACKING_COMPILE_CLASSPATH_CONFIGURATION = "apiTrackingCompileClasspath"

/** Gradle [Category] attribute value identifying compile classpath variants for API tracking. */
const val METALAVA_API_COMPILE_CLASSPATH_CATEGORY = "metalava-api-compile-classpath"

/**
 * Exposes Project-Isolation-safe consumable variants (`apiTrackingSources` and
 * `apiTrackingCompileClasspath`) on every JVM [project] applying `metalava-build-plugin`.
 *
 * Neither configuration is attached to `components["java"]`, so neither affects normal compilation,
 * runtime resolution, or Maven publishing.
 */
internal fun configureApiTrackingVariants(project: Project) {
    val mainSourceDirs = project.mainJavaAndKotlinSourceDirectories()

    project.plugins.withType(JavaPlugin::class.java) {
        project.configurations.consumable(API_TRACKING_SOURCES_CONFIGURATION) { config ->
            config.attributes { attrs ->
                attrs.attribute(
                    Category.CATEGORY_ATTRIBUTE,
                    project.objects.named(METALAVA_API_SOURCES_CATEGORY),
                )
            }
            // Use a plain Provider<Set<File>> (not mainSourceDirs.elements) so Gradle can discover
            // generated source root directories during task-graph resolution before generator tasks
            // execute, while builtBy(mainSourceDirs) preserves those generator task dependencies.
            config.outgoing.artifacts(project.provider { mainSourceDirs.files }) { artifact ->
                artifact.builtBy(mainSourceDirs)
            }
        }

        val implScope = project.configurations.named("implementation")
        val compileOnlyScope = project.configurations.named("compileOnly")
        val embedImplScope = project.configurations.named(EMBED_IMPLEMENTATION_CONFIGURATION)

        project.configurations.consumable(API_TRACKING_COMPILE_CLASSPATH_CONFIGURATION) { config ->
            config.extendsFrom(implScope, compileOnlyScope, embedImplScope)
            configureJvmResolutionAttributes(
                project = project,
                config = config,
                usageName = Usage.JAVA_API,
            )
            config.attributes { attrs ->
                // Override the standard LIBRARY category so normal JVM compilation and runtime
                // consumers never see this variant as a candidate alongside apiElements.
                attrs.attribute(
                    Category.CATEGORY_ATTRIBUTE,
                    project.objects.named(METALAVA_API_COMPILE_CLASSPATH_CATEGORY),
                )
            }

            // Expose this project's JAR so non-tracked project dependencies contribute compiled
            // classes on the Metalava classpath, while tracked source projects are filtered out by
            // consumers.
            config.outgoing.artifact(project.tasks.named("jar"))
        }
    }

    // JavaLibraryPlugin always applies JavaPlugin first (and configureEmbedding runs before
    // configureApiTrackingVariants), so api, compileOnlyApi, embedApi, and
    // apiTrackingCompileClasspath are already registered when this callback runs.
    project.plugins.withType(JavaLibraryPlugin::class.java) {
        val apiScope = project.configurations.named("api")
        val compileOnlyApiScope = project.configurations.named("compileOnlyApi")
        val embedApiScope = project.configurations.named(EMBED_API_CONFIGURATION)
        project.configurations.named(API_TRACKING_COMPILE_CLASSPATH_CONFIGURATION).configure {
            config ->
            config.extendsFrom(apiScope, compileOnlyApiScope, embedApiScope)
        }
    }
}

/**
 * Returns a live [ConfigurableFileCollection] of this JVM [Project]'s main Java and Kotlin source
 * root directories (preserving any `builtBy` task dependencies without snapshotting `srcDirs`
 * eagerly at configuration time).
 *
 * Excludes `resources`, `test`, and `testFixtures` source sets so resource edits and test sources
 * never affect API generation.
 */
internal fun Project.mainJavaAndKotlinSourceDirectories(): ConfigurableFileCollection {
    val sourceDirs = objects.fileCollection()
    plugins.withType(JavaPlugin::class.java) {
        val mainSourceSet = extensions.getByType(SourceSetContainer::class.java).named("main")
        sourceDirs.from(mainSourceSet.map { it.java.sourceDirectories })
    }
    plugins.withId("org.jetbrains.kotlin.jvm") {
        val kotlinMain =
            extensions.getByType(KotlinJvmProjectExtension::class.java).sourceSets.named("main")
        sourceDirs.from(kotlinMain.map { it.kotlin.sourceDirectories })
    }
    return sourceDirs
}

/**
 * Registers [Category] compatibility and disambiguation rules on [project] so resolvable
 * configurations requesting [METALAVA_API_COMPILE_CLASSPATH_CATEGORY] select
 * `apiTrackingCompileClasspath` on Metalava subprojects while falling back to standard
 * [Category.LIBRARY] variants on external modules and plain Java projects.
 */
fun configureApiTrackingAttributesSchema(project: Project) {
    project.dependencies.attributesSchema.attribute(Category.CATEGORY_ATTRIBUTE) { strategy ->
        strategy.compatibilityRules.add(
            ApiTrackingCompileClasspathCategoryCompatibilityRule::class.java
        )
        strategy.disambiguationRules.add(
            ApiTrackingCompileClasspathCategoryDisambiguationRule::class.java
        )
    }
}

/**
 * Allows a consumer requesting [METALAVA_API_COMPILE_CLASSPATH_CATEGORY] to match producers
 * advertising [Category.LIBRARY] (such as external Maven artifacts and non-Metalava projects).
 *
 * Compatibility is strictly one-way so normal [Category.LIBRARY] consumers never match
 * [METALAVA_API_COMPILE_CLASSPATH_CATEGORY] variants.
 */
internal open class ApiTrackingCompileClasspathCategoryCompatibilityRule :
    AttributeCompatibilityRule<Category> {
    override fun execute(details: CompatibilityCheckDetails<Category>) {
        if (
            details.consumerValue?.name == METALAVA_API_COMPILE_CLASSPATH_CATEGORY &&
                details.producerValue?.name == Category.LIBRARY
        ) {
            details.compatible()
        }
    }
}

/**
 * Prefers [METALAVA_API_COMPILE_CLASSPATH_CATEGORY] over [Category.LIBRARY] when both variants are
 * available for a consumer requesting [METALAVA_API_COMPILE_CLASSPATH_CATEGORY].
 */
internal open class ApiTrackingCompileClasspathCategoryDisambiguationRule :
    AttributeDisambiguationRule<Category> {
    override fun execute(details: MultipleCandidatesDetails<Category>) {
        if (details.consumerValue?.name == METALAVA_API_COMPILE_CLASSPATH_CATEGORY) {
            val preferred =
                details.candidateValues.firstOrNull {
                    it.name == METALAVA_API_COMPILE_CLASSPATH_CATEGORY
                } ?: details.candidateValues.firstOrNull { it.name == Category.LIBRARY }
            if (preferred != null) {
                details.closestMatch(preferred)
            }
        }
    }
}
