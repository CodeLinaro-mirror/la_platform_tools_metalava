/*
 * Copyright (C) 2018 The Android Open Source Project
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

import com.android.tools.metalava.apitracking.METALAVA_DISTRIBUTION_CATEGORY
import com.android.tools.metalava.apitracking.METALAVA_DISTRIBUTION_CONFIGURATION
import org.gradle.api.attributes.Category
import org.gradle.process.CommandLineArgumentProvider

plugins {
    id("application")
    id("org.jetbrains.kotlin.jvm")
    id("maven-publish")
    id("metalava-build-plugin")
}

application {
    mainClass.set("com.android.tools.metalava.Driver")
    applicationDefaultJvmArgs = listOf("-ea", "-Xms2g", "-Xmx4g")
}

dependencies {
    embedImplementation(project(":metalava-doc-plugin-api"))
    embedImplementation(project(":metalava-model-comparison"))
    implementation(project(":metalava-model"))
    implementation(project(":metalava-model-source"))
    implementation(project(":metalava-model-text"))
    implementation(project(":metalava-reporter"))
    implementation(libs.clikt) {
        // Exclude Clikt 5's transitive kotlin-stdlib:2.3.0 so Metalava stays on Kotlin 2.2.x.
        exclude(group = "org.jetbrains.kotlin", module = "kotlin-stdlib")
    }
    implementation(libs.commonmark)
    implementation(libs.gson)
    implementation(libs.tracingWire)

    runtimeOnly(project(":metalava-model-psi"))

    testImplementation(project(":metalava-testing"))
    testImplementation(testFixtures(project(":metalava-model")))
    testImplementation(testFixtures(project(":metalava-model-text")))
    testImplementation(libs.androidLint)
    testImplementation(libs.androidLintChecks)
    testImplementation(libs.androidLintTests)
    testImplementation(libs.junit4)
    testImplementation(libs.truth)
    testImplementation(libs.kotlinTest)
    testImplementation(libs.kotlinTestJUnit)

    // Include :metalava-model-turbine in tests when available (it is only included in
    // settings.gradle.kts when ../../external/turbine is present in the checkout).
    if (findProject(":metalava-model-turbine") != null) {
        testRuntimeOnly(project(":metalava-model-turbine"))
    }
}

val testDataDir = layout.projectDirectory.dir("src/testdata")
val repoRootDir = isolated.rootProject.projectDirectory
val stubAnnotationsSrcDir = repoRootDir.dir("stub-annotations/src/main/java")
val issueDocsDir = repoRootDir.dir("docs/issues")
val issueResourceDocFiles =
    fileTree(repoRootDir) {
        include("metalava*/src/main/resources/META-INF/metalava/issues/**")
        include(
            "metalava*/src/main/resources/META-INF/services/com.android.tools.metalava.reporter.IssueProvider"
        )
    }

val generateIssueDocs =
    tasks.register<JavaExec>("generateIssueDocs") {
        group = "documentation"
        description = "Generates checked-in Markdown issue documentation under docs/issues/."
        classpath = sourceSets.getByName("main").runtimeClasspath
        mainClass.set("com.android.tools.metalava.cli.help.IssueDocGenerator")
        outputs.dir(issueDocsDir)
        outputs.cacheIf { false }
        val outputDir = issueDocsDir.asFile
        argumentProviders.add(CommandLineArgumentProvider { listOf(outputDir.absolutePath) })
    }

tasks.named<Test>("test").configure {
    // Add some additional environment variables to pass in some directories needed by the test.
    environment.putAll(
        mapOf(
            "METALAVA_TESTDATA_DIR" to testDataDir.asFile.absolutePath,
        )
    )

    // Track repository directories with relative path sensitivity and pass absolute paths at
    // execution time so they are not baked into the build cache key.
    inputs
        .dir(stubAnnotationsSrcDir)
        .withPropertyName("stubAnnotationsSrcDir")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    inputs
        .dir(issueDocsDir)
        .withPropertyName("issueDocsDir")
        .withPathSensitivity(PathSensitivity.RELATIVE)
    inputs
        .files(issueResourceDocFiles)
        .withPropertyName("issueResourceDocFiles")
        .withPathSensitivity(PathSensitivity.RELATIVE)

    val stubAnnotationsSrcDirPath = stubAnnotationsSrcDir.asFile.absolutePath
    val issueDocsDirPath = issueDocsDir.asFile.absolutePath
    val repoRootDirPath = repoRootDir.asFile.absolutePath
    doFirst {
        environment["METALAVA_STUB_ANNOTATIONS_SRC_DIR"] = stubAnnotationsSrcDirPath
        environment["METALAVA_ISSUE_DOCS_DIR"] = issueDocsDirPath
        environment["METALAVA_REPO_ROOT_DIR"] = repoRootDirPath
    }

    // Do not auto-run generateIssueDocs during test (checked-in docs must already be fresh),
    // but if both are requested in the same invocation, generate first so Gradle's task-graph
    // validation sees the explicit ordering.
    mustRunAfter(generateIssueDocs)
}

// Copy the version.properties from the root project into its own directory.
val copyVersion =
    tasks.register("copyVersion", Copy::class.java) {
        from("${rootProject.projectDir}/version.properties")
        into(project.layout.buildDirectory.dir("version"))
    }

// Add the version directory to the directories from which the jar is built.
sourceSets.getByName("main").output.dir(copyVersion)

// Expose the installed CLI distribution with zero outgoing transitive dependencies so tracked
// projects (including leaf libraries depended on by :metalava) can invoke Metalava without cycles.
configurations.consumable(METALAVA_DISTRIBUTION_CONFIGURATION) {
    attributes {
        attribute(Category.CATEGORY_ATTRIBUTE, objects.named(METALAVA_DISTRIBUTION_CATEGORY))
    }
    outgoing.artifact(tasks.named("installDist"))
}
