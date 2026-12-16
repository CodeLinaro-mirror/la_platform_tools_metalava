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

plugins {
    `java-library`
    id("org.jetbrains.kotlin.jvm")
    id("metalava-build-plugin")
    id("metalava-api-tracking")
}

metalavaApiTracking {
    surface("public") {
        apiVersion.set("1.0")
        apiLintEnabled.set(true)
        checkCompatibility.set(true)
    }
}

dependencies {
    // Compile-only API dependencies: `:metalava-api-model` and `:metalava-api-reporter` are
    // embedded into `:metalava-model` / `:metalava-reporter` (and provided at runtime by Metalava),
    // matching `libs` in Android.bp and avoiding duplicate classes or cross-boundary unpublished
    // dependencies when `:metalava` embeds `:metalava-doc-plugin-api`.
    compileOnlyApi(project(":metalava-api-model"))
    compileOnlyApi(project(":metalava-api-reporter"))

    testImplementation(project(":metalava-api-model"))
    testImplementation(project(":metalava-api-reporter"))
    testImplementation(libs.junit4)
    testImplementation(libs.truth)
    testImplementation(libs.kotlinTest)
    testImplementation(libs.kotlinTestJUnit)
}

configurations {
    // Exclude kotlin-reflect from testRuntimeClasspath so unit tests catch any accidental
    // kotlin-reflect runtime dependency.
    testRuntimeClasspath { exclude(group = "org.jetbrains.kotlin", module = "kotlin-reflect") }
}
