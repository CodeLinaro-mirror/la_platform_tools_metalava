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
import java.util.ServiceConfigurationError
import java.util.ServiceLoader

/**
 * Immutable, validated lookup registry of [Issues.Issue] definitions assembled from core issues,
 * classpath [IssueProvider] implementations, and any explicit per-invocation additions.
 *
 * Kept separate from [Issues] so [default] initializes lazily without running [ServiceLoader]
 * inside `Issues`'s static initializer (which could deadlock or expose uninitialized fields if a
 * discovered provider references [Issues.Category] or a parent issue on [Issues]).
 */
class IssueRegistry
private constructor(
    /** Unmodifiable list of all registered issues, sorted deterministically by name. */
    val all: List<Issues.Issue>,
    private val nameToIssue: Map<String, Issues.Issue>,
    private val providersByIssueName: Map<String, IssueProvider>,
) {
    /** Returns the [Issues.Issue] registered under [id], or `null` if none is registered. */
    fun findIssueById(id: String?): Issues.Issue? = if (id == null) null else nameToIssue[id]

    /** Returns the [Issues.Category] whose [Issues.Category.id] matches [id], or throws. */
    fun findCategoryById(id: String?): Issues.Category =
        Issues.Category.entries.find { it.id == id }
            ?: error(
                "Unknown category: '$id', expected one of " +
                    Issues.Category.entries.joinToString { it.id }
            )

    /** Returns all registered issues in [category] or any of its subcategories, sorted by name. */
    fun findIssuesByCategory(category: Issues.Category?): List<Issues.Issue> =
        if (category == null) {
            emptyList()
        } else {
            all.filter { it.category.isSameOrSubCategory(category) }
        }

    /**
     * Loads the optional portable CommonMark documentation body for [issue] from its registering
     * [IssueProvider], normalizing line endings to `\n` and trimming surrounding whitespace, or
     * returns `null` if none is bundled or the content is blank.
     *
     * Throws [IllegalArgumentException] if [issue] is not the registered instance in this registry.
     */
    fun loadDocumentation(issue: Issues.Issue): String? {
        require(nameToIssue[issue.name] === issue) {
            "Issue '${issue.name}' is not registered in this IssueRegistry"
        }
        val raw = providersByIssueName.getValue(issue.name).loadDocumentation(issue) ?: return null
        return raw.replace("\r\n", "\n").replace("\r", "\n").trim().ifEmpty { null }
    }

    /**
     * Returns the [IssueProvider] that registered [issue], or `null` if [issue] is not the
     * registered instance in this registry.
     */
    fun providerFor(issue: Issues.Issue): IssueProvider? =
        if (nameToIssue[issue.name] === issue) providersByIssueName[issue.name] else null

    /**
     * Resolves the documentation URL for [issue] via its registering [IssueProvider], falling back
     * to substituting [DefaultReportFormatter.ISSUE_PLACEHOLDER] in [defaultTemplate] when [issue]
     * is not registered in this registry.
     */
    fun resolveDocUrl(issue: Issues.Issue, defaultTemplate: String?): String? {
        val provider =
            providerFor(issue)
                ?: return defaultTemplate?.replace(
                    DefaultReportFormatter.ISSUE_PLACEHOLDER,
                    issue.name,
                )
        return provider.resolveDocUrl(issue, defaultTemplate)
    }

    /**
     * Returns a new [IssueRegistry] containing all issues from this registry plus [extraProviders],
     * validating uniqueness and parent references across the combined set. Returns `this` if
     * [extraProviders] is empty.
     */
    fun withAdditionalProviders(extraProviders: Iterable<IssueProvider>): IssueRegistry {
        val extras = extraProviders.toList()
        if (extras.isEmpty()) return this
        return buildFromEntries(
            existing = nameToIssue,
            existingProviders = providersByIssueName,
            newProviders = extras,
        )
    }

    companion object {
        /**
         * Process-wide default registry combining [Issues] (core issues) with all classpath
         * [IssueProvider] implementations discovered lazily on first access.
         */
        val default: IssueRegistry by lazy { load() }

        /**
         * Creates a registry containing strictly the issues from [providers] without invoking
         * [ServiceLoader].
         */
        fun of(vararg providers: IssueProvider): IssueRegistry = of(providers.asList())

        /**
         * Creates a registry containing strictly the issues from [providers] without invoking
         * [ServiceLoader].
         */
        fun of(providers: Iterable<IssueProvider>): IssueRegistry =
            buildFromEntries(
                existing = emptyMap(),
                existingProviders = emptyMap(),
                newProviders = providers,
            )

        /**
         * Loads [IssueProvider] implementations via [ServiceLoader] and combines them with
         * [coreProvider] (defaulting to [Issues]). Call [withAdditionalProviders] on the returned
         * registry to append per-invocation providers.
         *
         * When [classLoader] is explicitly provided, only that loader is queried (never falling
         * back to the thread context class loader) so isolated callers and tests do not pick up
         * host providers. When [classLoader] is `null`, [IssueProvider]'s defining loader is
         * queried first, followed by the thread context class loader if distinct, deduplicating
         * providers by class so parent-delegated entries are registered only once.
         */
        fun load(
            classLoader: ClassLoader? = null,
            coreProvider: IssueProvider = Issues,
        ): IssueRegistry {
            val discovered = mutableListOf<IssueProvider>()
            val seenClasses = mutableSetOf<Class<*>>()

            fun loadFrom(loader: ClassLoader?) {
                // Use iterator() rather than ServiceLoader.stream() because :metalava-reporter
                // builds against Android sdk_version: "current", which omits ServiceLoader.stream.
                val iterator = ServiceLoader.load(IssueProvider::class.java, loader).iterator()
                while (true) {
                    val provider =
                        try {
                            if (!iterator.hasNext()) break
                            iterator.next()
                        } catch (e: ServiceConfigurationError) {
                            throw IllegalStateException(
                                "Failed to load ${IssueProvider::class.java.name} via " +
                                    "ServiceLoader: ${e.message}",
                                e,
                            )
                        }
                    if (seenClasses.add(provider.javaClass)) {
                        discovered.add(provider)
                    }
                }
            }

            if (classLoader != null) {
                loadFrom(classLoader)
            } else {
                val ownLoader = IssueProvider::class.java.classLoader
                loadFrom(ownLoader)
                val contextLoader = Thread.currentThread().contextClassLoader
                if (contextLoader != null && contextLoader !== ownLoader) {
                    loadFrom(contextLoader)
                }
            }

            return of(listOf(coreProvider) + discovered)
        }

        private fun buildFromEntries(
            existing: Map<String, Issues.Issue>,
            existingProviders: Map<String, IssueProvider>,
            newProviders: Iterable<IssueProvider>,
        ): IssueRegistry {
            val nameToIssue = LinkedHashMap(existing)
            val providersByIssueName = LinkedHashMap(existingProviders)

            for (provider in newProviders) {
                for (issue in provider.issues) {
                    val existingProvider = providersByIssueName.putIfAbsent(issue.name, provider)
                    check(existingProvider == null) {
                        val existingName =
                            existingProvider?.providerDescription
                                ?: existingProvider?.javaClass?.name
                        val newName = provider.providerDescription ?: provider.javaClass.name
                        "Duplicate issue '${issue.name}' registered by both " +
                            "'$existingName' and '$newName'"
                    }
                    nameToIssue[issue.name] = issue
                }
            }

            // Validate that every parent link resolves to the exact registered Issue instance.
            // Issues.Issue.parent is an immutable val, so parent-chain cycles cannot be
            // constructed.
            for (issue in nameToIssue.values) {
                val parent = issue.parent ?: continue
                val registeredParent = nameToIssue[parent.name]
                check(registeredParent === parent) {
                    if (registeredParent == null) {
                        "Issue '${issue.name}' references unregistered parent issue " +
                            "'${parent.name}'"
                    } else {
                        "Issue '${issue.name}' references parent issue '${parent.name}' that is " +
                            "not the registered instance"
                    }
                }
            }

            val sortedAll = Collections.unmodifiableList(nameToIssue.values.sortedBy { it.name })
            return IssueRegistry(
                all = sortedAll,
                nameToIssue = nameToIssue,
                providersByIssueName = providersByIssueName,
            )
        }
    }
}
