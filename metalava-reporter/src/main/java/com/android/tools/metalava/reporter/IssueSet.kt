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
 * Base class for singleton objects declaring a cohesive set of [Issues.Issue] definitions using the
 * `val SOME_ISSUE by issue(...)` property-delegate syntax.
 *
 * Returning [PropertyDelegateProvider] ensures at compile time that properties use `by` rather than
 * `=`, and initializes [Issues.Issue.name] eagerly from the property name before registering it.
 */
abstract class IssueSet {
    private val mutableIssues = mutableListOf<Issues.Issue>()

    /**
     * Unmodifiable live view over all [Issues.Issue]s declared in this set.
     *
     * Exposed as a live view rather than a snapshot because subclass property delegates run after
     * this superclass initializer completes.
     */
    val issues: List<Issues.Issue> = Collections.unmodifiableList(mutableIssues)

    /**
     * Declares an [Issues.Issue] with an explicit [defaultLevel] and [category] (must not be
     * [Issues.Category.COMPATIBILITY]).
     */
    protected fun issue(
        defaultLevel: Severity,
        category: Issues.Category = Issues.Category.UNKNOWN,
    ): PropertyDelegateProvider<IssueSet, ReadOnlyProperty<IssueSet, Issues.Issue>> =
        createDelegate(
            defaultLevel = defaultLevel,
            parent = null,
            category = category,
        )

    /**
     * Declares an [Issues.Issue] in [category] whose default severity is [Severity.INHERIT],
     * inheriting its effective default severity from [parent].
     */
    protected fun issue(
        parent: Issues.Issue,
        category: Issues.Category,
    ): PropertyDelegateProvider<IssueSet, ReadOnlyProperty<IssueSet, Issues.Issue>> =
        createDelegate(
            defaultLevel = Severity.INHERIT,
            parent = parent,
            category = category,
        )

    private fun createDelegate(
        defaultLevel: Severity,
        parent: Issues.Issue?,
        category: Issues.Category,
    ): PropertyDelegateProvider<IssueSet, ReadOnlyProperty<IssueSet, Issues.Issue>> =
        PropertyDelegateProvider { _, property ->
            val name = enumConstantToCamelCase(property.name)
            val created =
                Issues.Issue(
                    name = name,
                    defaultLevel = defaultLevel,
                    parent = parent,
                    category = category,
                )
            mutableIssues.add(created)
            ReadOnlyProperty { _, _ -> created }
        }
}

/**
 * Convert enum constant name to camel case starting with an upper case letter.
 *
 * e.g. `ALPHA_BETA` becomes `AlphaBeta`.
 */
internal fun enumConstantToCamelCase(name: String): String {
    return name
        .splitToSequence("_")
        .map { "${it[0]}${it.substring(1).lowercase(Locale.US)}" }
        .joinToString("")
}
