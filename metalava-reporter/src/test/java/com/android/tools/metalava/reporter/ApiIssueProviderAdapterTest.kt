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

package com.android.tools.metalava.reporter

import com.android.tools.metalava.api.reporter.ApiIssue
import com.android.tools.metalava.api.reporter.ApiIssueCategory
import com.android.tools.metalava.api.reporter.ApiIssueProvider
import com.android.tools.metalava.api.reporter.ApiIssueSet
import com.android.tools.metalava.api.reporter.ApiSeverity
import com.android.tools.metalava.api.reporter.ApiSuppressionMode
import com.google.common.truth.Truth.assertThat
import java.lang.reflect.Proxy
import org.junit.Assert.assertThrows
import org.junit.Test

class ApiIssueProviderAdapterTest {

    @Test
    fun `adapts ApiIssueProvider metadata and resolves docUrl precedence`() {
        val provider =
            object : ApiIssueSet() {
                override val docUrlTemplate: String = "https://plugin.example.com/issues/{issue}"

                val EXPLICIT_DOC by
                    issue(
                        ApiSeverity.ERROR,
                        summary = "Issue with explicit doc URL",
                        category = ApiIssueCategory.DOCUMENTATION,
                        guidelineUrl = "https://guidelines.example.com/docs",
                        docUrl = "https://override.example.com/custom-page",
                        suppression = ApiSuppressionMode.BASELINE_AND_CLI,
                    )
                val TEMPLATED_DOC by
                    issue(
                        ApiSeverity.WARNING_ERROR_WHEN_NEW,
                        summary = "Issue using provider template",
                    )
            }

        val adapter = ApiIssueProviderAdapter(pluginId = "example-plugin", provider)

        assertThat(adapter.pluginId).isEqualTo("example-plugin")
        assertThat(adapter.providerDescription).isEqualTo("plugin example-plugin")
        assertThat(adapter.issues).hasSize(2)
        assertThat(adapter.apiToInternal.keys)
            .containsExactly(provider.EXPLICIT_DOC, provider.TEMPLATED_DOC)
            .inOrder()

        val explicitInternal = adapter.apiToInternal.getValue(provider.EXPLICIT_DOC)
        assertThat(explicitInternal.name).isEqualTo("ExplicitDoc")
        assertThat(explicitInternal.defaultLevel).isEqualTo(Severity.ERROR)
        assertThat(explicitInternal.parent).isNull()
        assertThat(explicitInternal.category).isEqualTo(Issues.Category.DOCUMENTATION)
        assertThat(explicitInternal.summary).isEqualTo("Issue with explicit doc URL")
        assertThat(explicitInternal.guidelineUrl).isEqualTo("https://guidelines.example.com/docs")
        assertThat(explicitInternal.suppression).isEqualTo(SuppressionMode.BASELINE_AND_CLI)

        val templatedInternal = adapter.apiToInternal.getValue(provider.TEMPLATED_DOC)
        assertThat(templatedInternal.name).isEqualTo("TemplatedDoc")
        assertThat(templatedInternal.defaultLevel).isEqualTo(Severity.WARNING_ERROR_WHEN_NEW)
        assertThat(templatedInternal.category).isEqualTo(Issues.Category.UNKNOWN)
        assertThat(templatedInternal.suppression).isEqualTo(SuppressionMode.STANDARD)

        // Per-issue docUrl takes precedence over provider docUrlTemplate.
        assertThat(adapter.resolveDocUrl(explicitInternal, "http://go/metalava-issue/{issue}"))
            .isEqualTo("https://override.example.com/custom-page")
        assertThat(adapter.resolveDocUrl(templatedInternal, "http://go/metalava-issue/{issue}"))
            .isEqualTo("https://plugin.example.com/issues/TemplatedDoc")

        // Foreign issue with matching name does not match by identity.
        val foreignSameName =
            Issues.Issue(
                name = "ExplicitDoc",
                defaultLevel = Severity.ERROR,
                parent = null,
                category = Issues.Category.DOCUMENTATION,
                summary = "Foreign issue",
            )
        assertThat(adapter.resolveDocUrl(foreignSameName, "http://go/metalava-issue/{issue}"))
            .isNull()

        // External plugin providers do not supply bundled CommonMark documentation.
        assertThat(adapter.loadDocumentation(explicitInternal)).isNull()
        assertThat(adapter.loadDocumentation(templatedInternal)).isNull()

        // Exposed collections are unmodifiable.
        assertThrows(UnsupportedOperationException::class.java) {
            (adapter.issues as MutableList<Issues.Issue>).clear()
        }
        assertThrows(UnsupportedOperationException::class.java) {
            (adapter.apiToInternal as MutableMap<ApiIssue, Issues.Issue>).clear()
        }
    }

    @Test
    fun `ignores built-in defaultTemplate when plugin declares no docUrl or docUrlTemplate`() {
        val provider =
            object : ApiIssueSet() {
                val UNDOCUMENTED_PLUGIN_ISSUE by
                    issue(ApiSeverity.WARNING, summary = "Plugin issue without docs")
            }

        val adapter = ApiIssueProviderAdapter("no-docs-plugin", provider)
        val internalIssue = adapter.apiToInternal.getValue(provider.UNDOCUMENTED_PLUGIN_ISSUE)

        assertThat(adapter.resolveDocUrl(internalIssue, "http://go/metalava-issue/{issue}"))
            .isNull()

        val registry = IssueRegistry.of(Issues, adapter)
        val formatter =
            DefaultReportFormatter.forIssueDocUrlTemplate(
                issueDocUrlTemplate = "http://go/metalava-issue/{issue}",
                issueRegistry = registry,
            )

        assertThat(
                formatter.format(
                    Report(
                        severity = Severity.WARNING,
                        relativePath = "src/Test.java",
                        line = 12,
                        message = "Plugin warning",
                        issue = internalIssue,
                    )
                )
            )
            .isEqualTo("src/Test.java:12: warning: Plugin warning [UndocumentedPluginIssue]")
        assertThat(
                formatter.format(
                    Report(
                        severity = Severity.ERROR,
                        relativePath = "src/Test.java",
                        line = 14,
                        message = "Core error",
                        issue = Issues.IO_ERROR,
                    )
                )
            )
            .isEqualTo(
                "src/Test.java:14: error: Core error [IoError] " +
                    "(see http://go/metalava-issue/IoError)"
            )
    }

    @Test
    fun `rejects invalid docUrlTemplate with pluginId in message`() {
        val badProvider =
            object : ApiIssueProvider {
                override val issues: List<ApiIssue> = emptyList()
                override val docUrlTemplate: String = "https://plugin.example.com/missing-token"
            }

        val error =
            assertThrows(IllegalArgumentException::class.java) {
                ApiIssueProviderAdapter("broken-template-plugin", badProvider)
            }
        assertThat(error).hasMessageThat().contains("broken-template-plugin")
        assertThat(error).hasMessageThat().contains("{issue}")
    }

    @Test
    fun `rejects blank pluginId`() {
        val emptyProvider =
            object : ApiIssueProvider {
                override val issues: List<ApiIssue> = emptyList()
            }

        assertThrows(IllegalArgumentException::class.java) {
            ApiIssueProviderAdapter("   ", emptyProvider)
        }
    }

    @Test
    fun `rejects duplicate issue names within a single provider`() {
        val first = ApiIssue.builder("DuplicatePluginIssue", ApiSeverity.ERROR, "First").build()
        val second = ApiIssue.builder("DuplicatePluginIssue", ApiSeverity.WARNING, "Second").build()
        val duplicateProvider =
            object : ApiIssueProvider {
                override val issues: List<ApiIssue> = listOf(first, second)
            }

        val error =
            assertThrows(IllegalArgumentException::class.java) {
                ApiIssueProviderAdapter("dup-plugin", duplicateProvider)
            }
        assertThat(error).hasMessageThat().contains("dup-plugin")
        assertThat(error).hasMessageThat().contains("DuplicatePluginIssue")
    }

    @Test
    fun `IssueRegistry reports plugin IDs on cross-plugin duplicate issue names`() {
        val providerA =
            object : ApiIssueSet() {
                val COLLIDING_ISSUE by issue(ApiSeverity.ERROR, summary = "From plugin A")
            }
        val providerB =
            object : ApiIssueSet() {
                val COLLIDING_ISSUE by issue(ApiSeverity.WARNING, summary = "From plugin B")
            }

        val adapterA = ApiIssueProviderAdapter("plugin-alpha", providerA)
        val adapterB = ApiIssueProviderAdapter("plugin-beta", providerB)

        val error =
            assertThrows(IllegalStateException::class.java) {
                IssueRegistry.of(Issues).withAdditionalProviders(listOf(adapterA, adapterB))
            }
        assertThat(error).hasMessageThat().contains("Duplicate issue 'CollidingIssue'")
        assertThat(error).hasMessageThat().contains("'plugin plugin-alpha'")
        assertThat(error).hasMessageThat().contains("'plugin plugin-beta'")
    }

    @Test
    fun `rejects null list or null element from untyped Java ApiIssueProvider`() {
        val nullListProvider =
            Proxy.newProxyInstance(
                ApiIssueProvider::class.java.classLoader,
                arrayOf(ApiIssueProvider::class.java),
            ) { _, method, _ ->
                when (method.name) {
                    "getIssues" -> null
                    "getDocUrlTemplate" -> null
                    else -> null
                }
            } as ApiIssueProvider
        val nullListError =
            assertThrows(IllegalArgumentException::class.java) {
                ApiIssueProviderAdapter("null-list-plugin", nullListProvider)
            }
        assertThat(nullListError).hasMessageThat().contains("null-list-plugin")

        @Suppress("UNCHECKED_CAST")
        val nullElementProvider =
            object : ApiIssueProvider {
                override val issues: List<ApiIssue> = listOf<ApiIssue?>(null) as List<ApiIssue>
            }
        val nullElementError =
            assertThrows(IllegalArgumentException::class.java) {
                ApiIssueProviderAdapter("null-elem-plugin", nullElementProvider)
            }
        assertThat(nullElementError).hasMessageThat().contains("null-elem-plugin")
        assertThat(nullElementError).hasMessageThat().contains("index 0")
    }
}
