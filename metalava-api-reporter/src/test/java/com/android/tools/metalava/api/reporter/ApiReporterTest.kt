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

/** Unit tests for `:metalava-api-reporter` types, validation invariants, and [ApiIssueSet]. */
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

    @Test
    fun `ApiIssue builder populates defaults, overrides, equality, and toBuilder`() {
        val minimal =
            ApiIssue.builder(
                    "SampleCheck",
                    ApiSeverity.WARNING,
                    "`Sample` annotation is missing required argument",
                )
                .build()
        assertThat(minimal.name).isEqualTo("SampleCheck")
        assertThat(minimal.defaultSeverity).isSameInstanceAs(ApiSeverity.WARNING)
        assertThat(minimal.category).isSameInstanceAs(ApiIssueCategory.UNKNOWN)
        assertThat(minimal.summary).isEqualTo("`Sample` annotation is missing required argument")
        assertThat(minimal.guidelineUrl).isNull()
        assertThat(minimal.docUrl).isNull()
        assertThat(minimal.suppression).isSameInstanceAs(ApiSuppressionMode.STANDARD)

        val full =
            minimal
                .toBuilder()
                .setDefaultSeverity(ApiSeverity.ERROR)
                .setCategory(ApiIssueCategory.DOCUMENTATION)
                .setSummary("Updated sample check summary")
                .setGuidelineUrl("https://developer.android.com/guide/sample")
                .setDocUrl("http://go/sample-issue/SampleCheck")
                .setSuppression(ApiSuppressionMode.BASELINE_AND_CLI)
                .build()
        assertThat(full.name).isEqualTo("SampleCheck")
        assertThat(full.defaultSeverity).isSameInstanceAs(ApiSeverity.ERROR)
        assertThat(full.category).isSameInstanceAs(ApiIssueCategory.DOCUMENTATION)
        assertThat(full.summary).isEqualTo("Updated sample check summary")
        assertThat(full.guidelineUrl).isEqualTo("https://developer.android.com/guide/sample")
        assertThat(full.docUrl).isEqualTo("http://go/sample-issue/SampleCheck")
        assertThat(full.suppression).isSameInstanceAs(ApiSuppressionMode.BASELINE_AND_CLI)

        val equalCopy = full.toBuilder().build()
        assertThat(equalCopy).isEqualTo(full)
        assertThat(equalCopy.hashCode()).isEqualTo(full.hashCode())
        assertThat(equalCopy).isNotEqualTo(minimal)
        assertThat(full.toString()).contains("SampleCheck")
        assertThat(full.toString()).contains("Documentation")

        val httpsDoc = full.toBuilder().setDocUrl("https://example.com/docs/SampleCheck").build()
        assertThat(httpsDoc.docUrl).isEqualTo("https://example.com/docs/SampleCheck")
    }

    @Test
    fun `ApiIssue builder rejects invalid issue names`() {
        val invalidNames =
            listOf(
                "",
                "lowercaseStart",
                "With_Underscore",
                "With-Hyphen",
                "With:Colon",
                "With Space",
                "123Numeric",
            )
        for (badName in invalidNames) {
            val ex =
                assertThrows(IllegalArgumentException::class.java) {
                    ApiIssue.builder(badName, ApiSeverity.ERROR, "Valid summary").build()
                }
            assertThat(ex.message).contains("Invalid issue name")
        }

        // Digits after an uppercase prefix are valid (matches ISSUE_NAME_REGEX).
        val withDigits = ApiIssue.builder("ApiV2Check", ApiSeverity.ERROR, "Valid summary").build()
        assertThat(withDigits.name).isEqualTo("ApiV2Check")
    }

    @Test
    fun `ApiIssue builder rejects invalid summaries`() {
        val invalidSummaries =
            listOf(
                "" to "must not be empty",
                "Line one\nLine two" to "must be a single line",
                "Line one\rLine two" to "must be a single line",
                " Leading space" to "leading or trailing whitespace",
                "Trailing space " to "leading or trailing whitespace",
                "lowercase start" to "must start with an uppercase letter or '`'",
                "1 starts with digit" to "must start with an uppercase letter or '`'",
                "Ends with a period." to "must not end with a period",
            )
        for ((badSummary, expectedFragment) in invalidSummaries) {
            val ex =
                assertThrows(IllegalArgumentException::class.java) {
                    ApiIssue.builder("ValidName", ApiSeverity.ERROR, badSummary).build()
                }
            assertThat(ex.message).contains(expectedFragment)

            val overrideEx =
                assertThrows(IllegalArgumentException::class.java) {
                    ApiIssue.builder("ValidName", ApiSeverity.ERROR, "Valid summary")
                        .setSummary(badSummary)
                        .build()
                }
            assertThat(overrideEx.message).contains(expectedFragment)
        }
    }

    @Test
    fun `ApiIssue builder rejects invalid guidelineUrl and docUrl`() {
        val invalidGuidelineUrls =
            listOf(
                "",
                "http://developer.android.com/guide",
                "https://",
                "https://example.com/has space",
                "ftp://example.com/guide",
            )
        for (badUrl in invalidGuidelineUrls) {
            val ex =
                assertThrows(IllegalArgumentException::class.java) {
                    ApiIssue.builder("ValidName", ApiSeverity.ERROR, "Valid summary")
                        .setGuidelineUrl(badUrl)
                        .build()
                }
            assertThat(ex.message).contains("Invalid guidelineUrl")
        }

        val invalidDocUrls =
            listOf(
                "",
                "http://",
                "https://",
                "http://go/has space",
                "https://example.com/has\ttab",
                "ftp://example.com/doc",
                "go/missing-scheme",
            )
        for (badUrl in invalidDocUrls) {
            val ex =
                assertThrows(IllegalArgumentException::class.java) {
                    ApiIssue.builder("ValidName", ApiSeverity.ERROR, "Valid summary")
                        .setDocUrl(badUrl)
                        .build()
                }
            assertThat(ex.message).contains("Invalid docUrl")
        }
    }

    @Test
    fun `ApiIssueProvider docUrlTemplate defaults to null`() {
        val issue = ApiIssue.builder("CustomCheck", ApiSeverity.INFO, "Check info").build()
        val provider =
            object : ApiIssueProvider {
                override val issues: List<ApiIssue> = listOf(issue)
            }
        assertThat(provider.issues).containsExactly(issue)
        assertThat(provider.docUrlTemplate).isNull()
    }

    @Test
    fun `ApiIssueSet delegates convert UPPER_SNAKE_CASE, enforce uniqueness, and return unmodifiable view`() {
        val set =
            object : ApiIssueSet() {
                override val docUrlTemplate: String = "https://example.com/issues/{issue}.md"

                val MISSING_COLUMN by
                    issue(
                        ApiSeverity.ERROR,
                        summary = "Column annotation references a missing column",
                        category = ApiIssueCategory.DOCUMENTATION,
                        guidelineUrl = "https://developer.android.com/guide/columns",
                        docUrl = "https://example.com/custom/MissingColumn",
                        suppression = ApiSuppressionMode.STANDARD,
                    )

                val API_V2_DEPRECATION by
                    issue(
                        ApiSeverity.WARNING_ERROR_WHEN_NEW,
                        summary = "Deprecated v2 API is still referenced",
                        suppression = ApiSuppressionMode.BASELINE_AND_CLI,
                    )

                val REGISTERED_EXPLICITLY =
                    register(
                        ApiIssue.builder(
                                "ExplicitIssue",
                                ApiSeverity.INFO,
                                "Explicitly registered issue",
                            )
                            .build()
                    )
            }

        assertThat(set.MISSING_COLUMN.name).isEqualTo("MissingColumn")
        assertThat(set.MISSING_COLUMN.defaultSeverity).isSameInstanceAs(ApiSeverity.ERROR)
        assertThat(set.MISSING_COLUMN.category).isSameInstanceAs(ApiIssueCategory.DOCUMENTATION)
        assertThat(set.MISSING_COLUMN.guidelineUrl)
            .isEqualTo("https://developer.android.com/guide/columns")
        assertThat(set.MISSING_COLUMN.docUrl).isEqualTo("https://example.com/custom/MissingColumn")

        assertThat(set.API_V2_DEPRECATION.name).isEqualTo("ApiV2Deprecation")
        assertThat(set.API_V2_DEPRECATION.defaultSeverity)
            .isSameInstanceAs(ApiSeverity.WARNING_ERROR_WHEN_NEW)
        assertThat(set.API_V2_DEPRECATION.category).isSameInstanceAs(ApiIssueCategory.UNKNOWN)
        assertThat(set.API_V2_DEPRECATION.suppression)
            .isSameInstanceAs(ApiSuppressionMode.BASELINE_AND_CLI)

        assertThat(set.REGISTERED_EXPLICITLY.name).isEqualTo("ExplicitIssue")
        assertThat(set.docUrlTemplate).isEqualTo("https://example.com/issues/{issue}.md")
        assertThat(set.issues)
            .containsExactly(
                set.MISSING_COLUMN,
                set.API_V2_DEPRECATION,
                set.REGISTERED_EXPLICITLY,
            )
            .inOrder()

        // The returned issues list must be unmodifiable.
        assertThrows(UnsupportedOperationException::class.java) {
            @Suppress("UNCHECKED_CAST") (set.issues as MutableList<ApiIssue>).clear()
        }
    }

    @Test
    fun `ApiIssueSet rejects invalid delegate property names and duplicate issue names`() {
        val camelCaseEx =
            assertThrows(IllegalArgumentException::class.java) {
                object : ApiIssueSet() {
                    val CamelCase by issue(ApiSeverity.ERROR, summary = "Bad casing")
                }
            }
        assertThat(camelCaseEx.message).contains("UPPER_SNAKE_CASE")

        val leadingUnderscoreEx =
            assertThrows(IllegalArgumentException::class.java) {
                object : ApiIssueSet() {
                    val _LEADING by issue(ApiSeverity.ERROR, summary = "Leading underscore")
                }
            }
        assertThat(leadingUnderscoreEx.message).contains("empty segment")

        val trailingUnderscoreEx =
            assertThrows(IllegalArgumentException::class.java) {
                object : ApiIssueSet() {
                    val TRAILING_ by issue(ApiSeverity.ERROR, summary = "Trailing underscore")
                }
            }
        assertThat(trailingUnderscoreEx.message).contains("empty segment")

        val doubleUnderscoreEx =
            assertThrows(IllegalArgumentException::class.java) {
                object : ApiIssueSet() {
                    val DOUBLE__UNDERSCORE by issue(ApiSeverity.ERROR, summary = "Double")
                }
            }
        assertThat(doubleUnderscoreEx.message).contains("empty segment")

        val duplicateEx =
            assertThrows(IllegalStateException::class.java) {
                object : ApiIssueSet() {
                    val DUPLICATE_NAME by issue(ApiSeverity.ERROR, summary = "First")
                    val SECOND =
                        register(
                            ApiIssue.builder("DuplicateName", ApiSeverity.WARNING, "Second").build()
                        )
                }
            }
        assertThat(duplicateEx.message).contains("Duplicate issue 'DuplicateName'")
    }
}
