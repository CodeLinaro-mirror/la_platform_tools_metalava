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

import java.util.Collections
import java.util.Locale
import kotlin.properties.PropertyDelegateProvider
import kotlin.properties.ReadOnlyProperty

/**
 * Pattern that every [Issues.Issue.name] must match.
 *
 * Kept aligned with `IssueNameType` in `metalava/src/main/resources/schemas/config.xsd` so every
 * declared issue name is valid in XML `<issues>` configs, `:`-delimited baselines, `,`-delimited
 * CLI flags, and `@SuppressWarnings` annotations.
 */
val ISSUE_NAME_REGEX = Regex("([A-Z][a-z0-9]*)+")

/**
 * Base class for singleton objects declaring a cohesive set of [Issues.Issue] definitions using the
 * `val SOME_ISSUE by issue(...)` property-delegate syntax.
 *
 * Returning [PropertyDelegateProvider] ensures at compile time that properties use `by` rather than
 * `=`, and initializes [Issues.Issue.name] eagerly from the property name before registering it.
 */
abstract class IssueSet : IssueProvider {
    private val mutableIssues = mutableListOf<Issues.Issue>()
    private val seenNames = mutableSetOf<String>()
    private val ownedIssues = HashSet<Issues.Issue>()

    /**
     * Unmodifiable live view over all [Issues.Issue]s declared in this set.
     *
     * Exposed as a live view rather than a snapshot because subclass property delegates run after
     * this superclass initializer completes.
     */
    final override val issues: List<Issues.Issue> = Collections.unmodifiableList(mutableIssues)

    /**
     * Loads the optional companion CommonMark file at `META-INF/metalava/issues/<IssueName>.md`
     * from this [IssueSet]'s defining [ClassLoader], normalizing line endings to `\n` and trimming
     * surrounding whitespace. Returns `null` if [issue] is not declared by this set, if no resource
     * exists, or if the resource is blank.
     */
    override fun loadDocumentation(issue: Issues.Issue): String? {
        if (issue !in ownedIssues) return null
        val path = "$ISSUE_DOCUMENTATION_RESOURCE_PREFIX${issue.name}.md"
        val classLoader = javaClass.classLoader
        val stream =
            (if (classLoader != null) {
                classLoader.getResourceAsStream(path)
            } else {
                ClassLoader.getSystemResourceAsStream(path)
            }) ?: return null
        val content = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        val normalized = content.replace("\r\n", "\n").replace("\r", "\n").trim()
        return normalized.ifEmpty { null }
    }

    /**
     * Declares an [Issues.Issue] with an explicit [defaultLevel] (must not be [Severity.INHERIT]),
     * [category] (must not be [Issues.Category.COMPATIBILITY]), required one-line [summary], and
     * optional documentation metadata ([guidelineUrl], [suppression]).
     */
    protected fun issue(
        defaultLevel: Severity,
        category: Issues.Category = Issues.Category.UNKNOWN,
        summary: String,
        guidelineUrl: String? = null,
        suppression: SuppressionMode = SuppressionMode.STANDARD,
    ): PropertyDelegateProvider<IssueSet, ReadOnlyProperty<IssueSet, Issues.Issue>> =
        createDelegate(
            defaultLevel = defaultLevel,
            parent = null,
            category = category,
            summary = summary,
            guidelineUrl = guidelineUrl,
            suppression = suppression,
        )

    /**
     * Declares an [Issues.Issue] in [category] whose default severity is [Severity.INHERIT],
     * inheriting its effective default severity from [parent], with a required one-line [summary]
     * and optional documentation metadata ([guidelineUrl], [suppression]).
     */
    protected fun issue(
        parent: Issues.Issue,
        category: Issues.Category,
        summary: String,
        guidelineUrl: String? = null,
        suppression: SuppressionMode = SuppressionMode.STANDARD,
    ): PropertyDelegateProvider<IssueSet, ReadOnlyProperty<IssueSet, Issues.Issue>> =
        createDelegate(
            defaultLevel = Severity.INHERIT,
            parent = parent,
            category = category,
            summary = summary,
            guidelineUrl = guidelineUrl,
            suppression = suppression,
        )

    private fun createDelegate(
        defaultLevel: Severity,
        parent: Issues.Issue?,
        category: Issues.Category,
        summary: String,
        guidelineUrl: String?,
        suppression: SuppressionMode,
    ): PropertyDelegateProvider<IssueSet, ReadOnlyProperty<IssueSet, Issues.Issue>> =
        PropertyDelegateProvider { _, property ->
            val name = enumConstantToCamelCase(property.name)
            val created =
                Issues.Issue(
                    name = name,
                    defaultLevel = defaultLevel,
                    parent = parent,
                    category = category,
                    summary = summary,
                    guidelineUrl = guidelineUrl,
                    suppression = suppression,
                )
            register(created)
            ReadOnlyProperty { _, _ -> created }
        }

    private fun register(issue: Issues.Issue) {
        check(seenNames.add(issue.name)) {
            "Duplicate issue '${issue.name}' declared in ${javaClass.name}"
        }
        ownedIssues.add(issue)
        mutableIssues.add(issue)
    }

    companion object {
        /** Classpath directory prefix where companion `<IssueName>.md` files live. */
        const val ISSUE_DOCUMENTATION_RESOURCE_PREFIX = "META-INF/metalava/issues/"
    }
}

/**
 * Convert an `UPPER_SNAKE_CASE` constant name to PascalCase starting with an uppercase letter.
 *
 * e.g. `ALPHA_BETA` becomes `AlphaBeta`. Rejects empty segments around `_` (such as `_FOO`, `FOO_`,
 * or `FOO__BAR`) and non-`UPPER_SNAKE_CASE` characters (such as lowercase letters in `FooBar`) so
 * camel-cased property names are never silently mangled into unexpected issue IDs.
 */
internal fun enumConstantToCamelCase(name: String): String {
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
