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

package com.android.tools.metalava.api.reporter

import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test

/** Unit tests for `:metalava-api-reporter` types and validation invariants. */
class ApiReporterTest {

    @Test
    fun `kotlin-reflect is not present on test runtime classpath`() {
        assertThrows(ClassNotFoundException::class.java) {
            Class.forName("kotlin.reflect.full.KClasses")
        }
    }

    @Test
    fun `ApiSeverity constants expose expected names`() {
        val expected =
            listOf(
                ApiSeverity.HIDDEN to "hidden",
                ApiSeverity.INFO to "info",
                ApiSeverity.WARNING to "warning",
                ApiSeverity.WARNING_ERROR_WHEN_NEW to "warning-error-when-new",
                ApiSeverity.ERROR to "error",
            )
        for ((severity, name) in expected) {
            assertThat(severity.name).isEqualTo(name)
            assertThat(severity.toString()).isEqualTo(name)
        }
        assertThat(expected.map { it.first }.distinct()).hasSize(5)
    }

    @Test
    fun `ApiIssueCategory constants expose expected ids and descriptions`() {
        val expected =
            listOf(
                Triple(ApiIssueCategory.DOCUMENTATION, "Documentation", "Documentation"),
                Triple(ApiIssueCategory.UNKNOWN, "Unknown", "Default"),
            )
        for ((category, id, description) in expected) {
            assertThat(category.id).isEqualTo(id)
            assertThat(category.description).isEqualTo(description)
            assertThat(category.toString()).isEqualTo(id)
        }
        assertThat(expected.map { it.first }.distinct()).hasSize(2)
    }

    @Test
    fun `ApiSuppressionMode constants expose expected names`() {
        assertThat(ApiSuppressionMode.STANDARD.name).isEqualTo("standard")
        assertThat(ApiSuppressionMode.STANDARD.toString()).isEqualTo("standard")
        assertThat(ApiSuppressionMode.BASELINE_AND_CLI.name).isEqualTo("baseline-and-cli")
        assertThat(ApiSuppressionMode.BASELINE_AND_CLI.toString()).isEqualTo("baseline-and-cli")
        assertThat(ApiSuppressionMode.STANDARD).isNotEqualTo(ApiSuppressionMode.BASELINE_AND_CLI)
    }
}
