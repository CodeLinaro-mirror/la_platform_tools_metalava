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

/**
 * Service provider interface discovered via [java.util.ServiceLoader] to register module-owned
 * [Issues.Issue] definitions with [IssueRegistry].
 *
 * Implementations registered in
 * `META-INF/services/com.android.tools.metalava.reporter.IssueProvider` must be concrete classes
 * with a public (or Kotlin `internal`, which compiles to JVM `public`) zero-argument constructor.
 * Do **not** register a Kotlin `object` directly, because its constructor is private and classpath
 * [java.util.ServiceLoader] does not invoke `public static provider()`. Instead, declare a
 * singleton [IssueSet] object and register a thin delegating class:
 * ```kotlin
 * object ExampleIssues : IssueSet() {
 *     val EXAMPLE_ERROR by issue(Severity.ERROR, summary = "Example diagnostic error")
 * }
 *
 * internal class ExampleIssueProvider : IssueProvider by ExampleIssues
 * ```
 */
interface IssueProvider {
    /**
     * Optional human-readable description of this provider used in registration error messages.
     * When `null` (the default), [IssueRegistry] falls back to the provider's runtime class name.
     */
    val providerDescription: String?
        get() = null

    /**
     * All [Issues.Issue] definitions contributed by this provider.
     *
     * Every issue must have a unique [Issues.Issue.name] across all active providers. Accessing
     * this property must be cheap and side-effect-free.
     */
    val issues: List<Issues.Issue>

    /**
     * Loads the optional portable CommonMark documentation body for [issue], or returns `null` if
     * this provider does not bundle companion documentation for [issue].
     */
    fun loadDocumentation(issue: Issues.Issue): String? = null

    /**
     * Resolves the documentation URL to display for [issue], given Metalava's optional
     * [defaultTemplate] (configured via `--issue-doc-url-template`).
     *
     * Built-in Metalava providers inherit the default implementation, which substitutes
     * [DefaultReportFormatter.ISSUE_PLACEHOLDER] in [defaultTemplate]. External plugin providers
     * override this method to return plugin-owned documentation URLs and ignore [defaultTemplate]
     * so built-in URL templates do not produce broken links for plugin issues.
     */
    fun resolveDocUrl(issue: Issues.Issue, defaultTemplate: String?): String? =
        defaultTemplate?.replace(DefaultReportFormatter.ISSUE_PLACEHOLDER, issue.name)
}
