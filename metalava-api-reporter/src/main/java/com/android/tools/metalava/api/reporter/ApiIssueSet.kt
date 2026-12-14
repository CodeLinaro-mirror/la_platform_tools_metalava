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

import java.util.Collections
import java.util.Locale
import kotlin.properties.PropertyDelegateProvider
import kotlin.properties.ReadOnlyProperty

/**
 * Convenience base class implementing [ApiIssueProvider] for declaring a cohesive set of [ApiIssue]
 * definitions.
 *
 * Kotlin subclasses can declare issues with `val MY_ISSUE by issue(...)`, which derives the
 * PascalCase [ApiIssue.name] from the `UPPER_SNAKE_CASE` property name and registers it eagerly.
 * Java subclasses can register issues constructed via [ApiIssue.builder] using [register].
 */
abstract class ApiIssueSet : ApiIssueProvider {
    private val mutableIssues = mutableListOf<ApiIssue>()
    private val seenNames = mutableSetOf<String>()

    /**
     * Unmodifiable live view over all [ApiIssue] definitions registered in this set.
     *
     * Exposed as a live view rather than a snapshot because subclass initializers and property
     * delegates run after this superclass initializer completes.
     */
    final override val issues: List<ApiIssue> = Collections.unmodifiableList(mutableIssues)

    /**
     * Registers [issue] in this set and returns it.
     *
     * @throws IllegalStateException if an issue with the same [ApiIssue.name] has already been
     *   registered in this set.
     */
    // Must stay protected so callers holding an ApiIssueSet reference cannot mutate its issues.
    @Suppress("ProtectedMember")
    protected fun register(issue: ApiIssue): ApiIssue {
        check(seenNames.add(issue.name)) {
            "Duplicate issue '${issue.name}' declared in ${javaClass.name}"
        }
        mutableIssues.add(issue)
        return issue
    }

    /**
     * Declares and registers an [ApiIssue] whose PascalCase [ApiIssue.name] is derived from the
     * `UPPER_SNAKE_CASE` Kotlin property name.
     */
    // Protected to prevent external mutation; Kotlin-only delegate helper (Java callers use
    // register(ApiIssue.builder(...).build()) instead of PropertyDelegateProvider).
    @Suppress("ProtectedMember", "MissingJvmstatic")
    protected fun issue(
        defaultSeverity: ApiSeverity,
        summary: String,
        category: ApiIssueCategory = ApiIssueCategory.UNKNOWN,
        guidelineUrl: String? = null,
        docUrl: String? = null,
        suppression: ApiSuppressionMode = ApiSuppressionMode.STANDARD,
    ): PropertyDelegateProvider<ApiIssueSet, ReadOnlyProperty<ApiIssueSet, ApiIssue>> =
        PropertyDelegateProvider { _, property ->
            val name = upperSnakeToPascalCase(property.name)
            val created =
                ApiIssue.builder(name, defaultSeverity, summary)
                    .setCategory(category)
                    .setGuidelineUrl(guidelineUrl)
                    .setDocUrl(docUrl)
                    .setSuppression(suppression)
                    .build()
            register(created)
            ReadOnlyProperty { _, _ -> created }
        }

    private companion object {
        /**
         * Converts an `UPPER_SNAKE_CASE` constant name to PascalCase starting with an uppercase
         * letter (for example, `ALPHA_BETA` -> `AlphaBeta`), rejecting empty segments around `_`
         * and non-`UPPER_SNAKE_CASE` characters.
         */
        fun upperSnakeToPascalCase(name: String): String {
            require(name.isNotEmpty()) { "Invalid constant name: must not be empty" }
            return name
                .splitToSequence("_")
                .map { segment ->
                    require(segment.isNotEmpty()) {
                        "Invalid constant name '$name': contains empty segment around '_'"
                    }
                    require(segment.all { it in 'A'..'Z' || it in '0'..'9' }) {
                        "Invalid constant name '$name': must use UPPER_SNAKE_CASE"
                    }
                    "${segment[0]}${segment.substring(1).lowercase(Locale.US)}"
                }
                .joinToString("")
        }
    }
}
