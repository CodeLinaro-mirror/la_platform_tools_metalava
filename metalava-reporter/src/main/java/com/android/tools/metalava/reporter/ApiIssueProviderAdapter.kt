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
import com.android.tools.metalava.api.reporter.ApiIssueProvider
import java.util.Collections
import java.util.IdentityHashMap

/**
 * Adapts a public [ApiIssueProvider] (such as one contributed by an external doc plugin) into an
 * internal [IssueProvider] suitable for registration with [IssueRegistry].
 *
 * Validates [ApiIssueProvider.docUrlTemplate] and intra-provider issue uniqueness fail-fast during
 * construction, throwing [IllegalArgumentException] with [pluginId] context on invalid metadata.
 */
class ApiIssueProviderAdapter(
    val pluginId: String,
    apiIssueProvider: ApiIssueProvider,
) : IssueProvider {

    override val providerDescription: String
        get() = "plugin $pluginId"

    override val issues: List<Issues.Issue>

    /** Immutable map from each declared [ApiIssue] to its registered internal [Issues.Issue]. */
    val apiToInternal: Map<ApiIssue, Issues.Issue>

    private val docUrlsByIssue: Map<Issues.Issue, String>

    init {
        require(pluginId.isNotBlank()) { "pluginId must not be blank" }

        val template = apiIssueProvider.docUrlTemplate
        if (template != null) {
            DefaultReportFormatter.validateIssueDocUrlTemplateError(template)?.let { error ->
                throw IllegalArgumentException(
                    "Plugin '$pluginId' returned invalid docUrlTemplate: $error"
                )
            }
        }

        // Guard against Java ApiIssueProvider implementations returning null lists or null
        // elements.
        @Suppress("USELESS_CAST")
        val rawIssues: List<*> =
            requireNotNull(apiIssueProvider.issues as List<*>?) {
                "Plugin '$pluginId' returned null from ApiIssueProvider.issues"
            }

        val seenNames = HashSet<String>(rawIssues.size)
        val internalList = ArrayList<Issues.Issue>(rawIssues.size)
        val mapping = LinkedHashMap<ApiIssue, Issues.Issue>(rawIssues.size)
        val docUrls = IdentityHashMap<Issues.Issue, String>()

        for ((index, element) in rawIssues.withIndex()) {
            val apiIssue =
                element as? ApiIssue
                    ?: throw IllegalArgumentException(
                        "Plugin '$pluginId' returned null or non-ApiIssue element at index $index " +
                            "in ApiIssueProvider.issues"
                    )
            if (!seenNames.add(apiIssue.name)) {
                throw IllegalArgumentException(
                    "Plugin '$pluginId' declared duplicate issue '${apiIssue.name}'"
                )
            }
            val internalIssue =
                Issues.Issue(
                    name = apiIssue.name,
                    defaultLevel = apiIssue.defaultSeverity.toInternalSeverity(),
                    parent = null,
                    category = apiIssue.category.toInternalCategory(),
                    summary = apiIssue.summary,
                    guidelineUrl = apiIssue.guidelineUrl,
                    suppression = apiIssue.suppression.toInternalSuppressionMode(),
                )
            internalList.add(internalIssue)
            mapping[apiIssue] = internalIssue

            val resolvedDocUrl =
                apiIssue.docUrl
                    ?: template?.replace(DefaultReportFormatter.ISSUE_PLACEHOLDER, apiIssue.name)
            if (resolvedDocUrl != null) {
                docUrls[internalIssue] = resolvedDocUrl
            }
        }

        issues = Collections.unmodifiableList(internalList)
        apiToInternal = Collections.unmodifiableMap(mapping)
        docUrlsByIssue = docUrls
    }

    /**
     * Returns the plugin-owned documentation URL for [issue] (explicit [ApiIssue.docUrl] taking
     * precedence over [ApiIssueProvider.docUrlTemplate]), or `null` if neither was declared.
     *
     * Deliberately ignores Metalava's built-in [defaultTemplate] so built-in URL templates do not
     * produce broken links for plugin issues.
     */
    override fun resolveDocUrl(issue: Issues.Issue, defaultTemplate: String?): String? =
        docUrlsByIssue[issue]

    override fun loadDocumentation(issue: Issues.Issue): String? = null
}
