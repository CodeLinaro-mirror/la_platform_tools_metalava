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

import com.android.tools.metalava.reporter.Issues.Category
import com.google.common.truth.Truth.assertThat
import java.io.File
import java.net.URLClassLoader
import java.util.ServiceConfigurationError
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.jar.JarEntry
import java.util.jar.JarOutputStream
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class IssueRegistryTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    @Test
    fun `of isolates registry from core Issues and sorts deterministically`() {
        val providerZ =
            object : IssueSet() {
                val ZEBRA_ISSUE by
                    issue(Severity.WARNING, Category.DOCUMENTATION, summary = "Zebra issue")
                val MIDDLE_COMPAT by
                    issue(
                        Severity.ERROR,
                        Category.BINARY_COMPATIBILITY_ONLY,
                        summary = "Middle compat",
                    )
            }
        val providerA =
            object : IssueSet() {
                val ALPHA_ISSUE by issue(Severity.ERROR, Category.API_LINT, summary = "Alpha issue")
                val BETA_COMPAT by
                    issue(
                        Severity.ERROR,
                        Category.SOURCE_COMPATIBILITY_ONLY,
                        summary = "Beta compat",
                    )
            }

        val forward = IssueRegistry.of(providerZ, providerA)
        val reversed = IssueRegistry.of(providerA, providerZ)

        assertThat(forward.all)
            .containsExactly(
                providerA.ALPHA_ISSUE,
                providerA.BETA_COMPAT,
                providerZ.MIDDLE_COMPAT,
                providerZ.ZEBRA_ISSUE,
            )
            .inOrder()
        assertThat(reversed.all).containsExactlyElementsIn(forward.all).inOrder()

        assertThat(forward.findIssueById("AlphaIssue")).isSameInstanceAs(providerA.ALPHA_ISSUE)
        assertThat(forward.findIssueById(Issues.IO_ERROR.name)).isNull()
        assertThat(forward.findIssueById(null)).isNull()

        assertThat(forward.findCategoryById("Compatibility")).isEqualTo(Category.COMPATIBILITY)
        assertThrows(IllegalStateException::class.java) {
            forward.findCategoryById("compatibility")
        }

        assertThat(forward.findIssuesByCategory(null)).isEmpty()
        assertThat(forward.findIssuesByCategory(Category.COMPATIBILITY))
            .containsExactly(providerA.BETA_COMPAT, providerZ.MIDDLE_COMPAT)
            .inOrder()
        assertThat(forward.findIssuesByCategory(Category.API_LINT))
            .containsExactly(providerA.ALPHA_ISSUE)

        assertThrows(UnsupportedOperationException::class.java) {
            (forward.all as MutableList<Issues.Issue>).clear()
        }
    }

    @Test
    fun `rejects duplicate issue name across distinct providers with different instances`() {
        val error =
            assertThrows(IllegalStateException::class.java) {
                IssueRegistry.of(DuplicateProviderOne(), DuplicateProviderTwo())
            }
        assertThat(error).hasMessageThat().contains("Duplicate issue 'SharedName'")
        assertThat(error).hasMessageThat().contains(DuplicateProviderOne::class.java.name)
        assertThat(error).hasMessageThat().contains(DuplicateProviderTwo::class.java.name)
    }

    @Test
    fun `rejects duplicate issue when two providers return the same instance`() {
        val error =
            assertThrows(IllegalStateException::class.java) {
                IssueRegistry.of(SameInstanceProviderOne(), SameInstanceProviderTwo())
            }
        assertThat(error).hasMessageThat().contains("Duplicate issue 'SharedInstance'")
        assertThat(error).hasMessageThat().contains(SameInstanceProviderOne::class.java.name)
        assertThat(error).hasMessageThat().contains(SameInstanceProviderTwo::class.java.name)
    }

    @Test
    fun `rejects duplicate issue within a single raw IssueProvider`() {
        val singleIssue =
            Issues.Issue(
                name = "RepeatedIssue",
                defaultLevel = Severity.ERROR,
                parent = null,
                category = Category.UNKNOWN,
                summary = "Repeated issue",
            )
        val badProvider =
            object : IssueProvider {
                override val issues: List<Issues.Issue> = listOf(singleIssue, singleIssue)
            }
        val error =
            assertThrows(IllegalStateException::class.java) { IssueRegistry.of(badProvider) }
        assertThat(error).hasMessageThat().contains("Duplicate issue 'RepeatedIssue'")
    }

    @Test
    fun `rejects dangling unregistered parent issue`() {
        val parentSet =
            object : IssueSet() {
                val MISSING_PARENT by
                    issue(Severity.ERROR, Category.API_LINT, summary = "Missing parent")
            }
        val childSet =
            object : IssueSet() {
                val ORPHAN_CHILD by
                    issue(parentSet.MISSING_PARENT, Category.API_LINT, summary = "Orphan child")
            }

        val error = assertThrows(IllegalStateException::class.java) { IssueRegistry.of(childSet) }
        assertThat(error).hasMessageThat().contains("OrphanChild")
        assertThat(error).hasMessageThat().contains("unregistered parent issue 'MissingParent'")
    }

    @Test
    fun `rejects parent issue with matching name but different instance`() {
        val registeredParentSet =
            object : IssueSet() {
                val BASE_ISSUE by issue(Severity.ERROR, Category.API_LINT, summary = "Base issue")
            }
        val unregisteredParentSet =
            object : IssueSet() {
                val BASE_ISSUE by
                    issue(Severity.ERROR, Category.API_LINT, summary = "Unregistered base issue")
            }
        val childSet =
            object : IssueSet() {
                val CHILD_ISSUE by
                    issue(
                        unregisteredParentSet.BASE_ISSUE,
                        Category.API_LINT,
                        summary = "Child issue",
                    )
            }

        val error =
            assertThrows(IllegalStateException::class.java) {
                IssueRegistry.of(registeredParentSet, childSet)
            }
        assertThat(error).hasMessageThat().contains("ChildIssue")
        assertThat(error).hasMessageThat().contains("not the registered instance")
    }

    @Test
    fun `withAdditionalProviders preserves original registry and supports cross-provider parent`() {
        val baseSet =
            object : IssueSet() {
                val GRANDPARENT_ISSUE by
                    issue(Severity.ERROR, Category.API_LINT, summary = "Grandparent issue")
                val PARENT_ISSUE by
                    issue(GRANDPARENT_ISSUE, Category.API_LINT, summary = "Parent issue")
            }
        val extraSet =
            object : IssueSet() {
                val CHILD_ISSUE by
                    issue(baseSet.PARENT_ISSUE, Category.API_LINT, summary = "Child issue")
            }

        val baseRegistry = IssueRegistry.of(baseSet)
        assertThat(baseRegistry.withAdditionalProviders(emptyList())).isSameInstanceAs(baseRegistry)

        val extended = baseRegistry.withAdditionalProviders(listOf(extraSet))
        assertThat(baseRegistry.findIssueById("ChildIssue")).isNull()
        assertThat(extended.findIssueById("ChildIssue")).isSameInstanceAs(extraSet.CHILD_ISSUE)
        assertThat(extended.all)
            .containsExactly(
                extraSet.CHILD_ISSUE,
                baseSet.GRANDPARENT_ISSUE,
                baseSet.PARENT_ISSUE,
            )
            .inOrder()
    }

    @Test
    fun `load discovers provider from explicit ClassLoader without leaking context ClassLoader`() {
        val jarA = createServiceJar("provider-a.jar", JarTestIssueProvider::class.java.name)
        val jarB =
            createServiceJar("provider-b.jar", SecondaryJarTestIssueProvider::class.java.name)
        val parentLoader = IssueProvider::class.java.classLoader
        val emptyCore = EmptyIssueProvider()

        URLClassLoader(arrayOf(jarA.toURI().toURL()), parentLoader).use { loaderA ->
            URLClassLoader(arrayOf(jarB.toURI().toURL()), parentLoader).use { loaderB ->
                val registryA = IssueRegistry.load(classLoader = loaderA, coreProvider = emptyCore)
                assertThat(registryA.findIssueById("JarProvidedIssue"))
                    .isSameInstanceAs(JarTestIssues.JAR_PROVIDED_ISSUE)
                assertThat(registryA.findIssueById("SecondaryJarIssue")).isNull()

                // Point TCCL at loaderA and verify explicit loaderB remains isolated from it.
                val previousTccl = Thread.currentThread().contextClassLoader
                Thread.currentThread().contextClassLoader = loaderA
                try {
                    val registryB =
                        IssueRegistry.load(classLoader = loaderB, coreProvider = emptyCore)
                    assertThat(registryB.findIssueById("SecondaryJarIssue"))
                        .isSameInstanceAs(SecondaryJarTestIssues.SECONDARY_JAR_ISSUE)
                    assertThat(registryB.findIssueById("JarProvidedIssue")).isNull()

                    // Default load (classLoader = null) picks up TCCL providers.
                    val defaultWithTccl = IssueRegistry.load(coreProvider = emptyCore)
                    assertThat(defaultWithTccl.findIssueById("JarProvidedIssue"))
                        .isSameInstanceAs(JarTestIssues.JAR_PROVIDED_ISSUE)
                } finally {
                    Thread.currentThread().contextClassLoader = previousTccl
                }
            }
        }
    }

    @Test
    fun `load wraps ServiceConfigurationError when Kotlin object is registered directly`() {
        val badJar =
            createServiceJar(
                "kotlin-object-provider.jar",
                UninstantiableObjectIssues::class.java.name
            )
        val parentLoader = IssueProvider::class.java.classLoader

        URLClassLoader(arrayOf(badJar.toURI().toURL()), parentLoader).use { loader ->
            val error =
                assertThrows(IllegalStateException::class.java) {
                    IssueRegistry.load(classLoader = loader, coreProvider = EmptyIssueProvider())
                }
            assertThat(error).hasMessageThat().contains(IssueProvider::class.java.name)
            assertThat(error).hasCauseThat().isInstanceOf(ServiceConfigurationError::class.java)
        }
    }

    @Test
    fun `concurrent access to Issues and custom IssueSet does not deadlock`() {
        val startLatch = CountDownLatch(1)
        val executor = Executors.newFixedThreadPool(2)
        try {
            val registryFuture =
                executor.submit<List<Issues.Issue>> {
                    startLatch.await()
                    Issues.all
                }
            val customSetFuture =
                executor.submit<Issues.Issue> {
                    startLatch.await()
                    val dynamicSet =
                        object : IssueSet() {
                            val CONCURRENT_CHILD by
                                issue(
                                    Issues.IO_ERROR,
                                    Category.UNKNOWN,
                                    summary = "Concurrent child issue",
                                )
                        }
                    dynamicSet.CONCURRENT_CHILD
                }
            startLatch.countDown()

            assertThat(registryFuture.get(10, TimeUnit.SECONDS))
                .containsAtLeastElementsIn(Issues.issues)
            assertThat(customSetFuture.get(10, TimeUnit.SECONDS).parent)
                .isSameInstanceAs(Issues.IO_ERROR)
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun `loadDocumentation delegates through delegating IssueProvider and rejects unregistered`() {
        val delegatingProvider = DelegatingDocumentedProvider()
        val customDocProvider =
            object : IssueProvider {
                private val delegate =
                    object : IssueSet() {
                        val CUSTOM_DOC_ISSUE by issue(Severity.WARNING, summary = "Custom doc")
                    }
                val customIssue = delegate.CUSTOM_DOC_ISSUE
                override val issues: List<Issues.Issue> = delegate.issues

                override fun loadDocumentation(issue: Issues.Issue): String? =
                    if (issue === customIssue) "\r\n  Custom provider doc\r\nLine two  \r" else null
            }

        val baseRegistry = IssueRegistry.of(delegatingProvider)
        val registry = baseRegistry.withAdditionalProviders(listOf(customDocProvider))

        assertThat(registry.loadDocumentation(DocumentedTestIssues.TEST_DOCUMENTED_ISSUE))
            .isEqualTo(
                "First paragraph explaining `TestDocumentedIssue`.\n\n" +
                    "Second paragraph with details."
            )
        assertThat(registry.loadDocumentation(DocumentedTestIssues.UNDOCUMENTED_TEST_ISSUE))
            .isNull()
        assertThat(registry.loadDocumentation(customDocProvider.customIssue))
            .isEqualTo("Custom provider doc\nLine two")

        assertThat(registry.providerFor(DocumentedTestIssues.TEST_DOCUMENTED_ISSUE))
            .isSameInstanceAs(delegatingProvider)
        assertThat(registry.providerFor(customDocProvider.customIssue))
            .isSameInstanceAs(customDocProvider)

        val unregisteredSameName =
            Issues.Issue(
                name = DocumentedTestIssues.TEST_DOCUMENTED_ISSUE.name,
                defaultLevel = Severity.WARNING,
                parent = null,
                category = Category.UNKNOWN,
                summary = "Unregistered test issue",
            )
        assertThat(registry.providerFor(unregisteredSameName)).isNull()
        assertThrows(IllegalArgumentException::class.java) {
            registry.loadDocumentation(unregisteredSameName)
        }
    }

    private fun createServiceJar(fileName: String, vararg providerClassNames: String): File {
        val jarFile = temporaryFolder.newFile(fileName)
        JarOutputStream(jarFile.outputStream()).use { jar ->
            jar.putNextEntry(JarEntry("META-INF/services/${IssueProvider::class.java.name}"))
            val content = providerClassNames.joinToString("\n", postfix = "\n")
            jar.write(content.toByteArray(Charsets.UTF_8))
            jar.closeEntry()
        }
        return jarFile
    }

    private class EmptyIssueProvider : IssueProvider {
        override val issues: List<Issues.Issue> = emptyList()
    }

    private object DuplicateIssuesOne : IssueSet() {
        val SHARED_NAME by issue(Severity.ERROR, summary = "Shared name one")
    }

    private object DuplicateIssuesTwo : IssueSet() {
        val SHARED_NAME by issue(Severity.WARNING, summary = "Shared name two")
    }

    private class DuplicateProviderOne : IssueProvider by DuplicateIssuesOne

    private class DuplicateProviderTwo : IssueProvider by DuplicateIssuesTwo

    private object SharedInstanceIssues : IssueSet() {
        val SHARED_INSTANCE by issue(Severity.ERROR, summary = "Shared instance")
    }

    private class SameInstanceProviderOne : IssueProvider by SharedInstanceIssues

    private class SameInstanceProviderTwo : IssueProvider by SharedInstanceIssues

    internal object JarTestIssues : IssueSet() {
        val JAR_PROVIDED_ISSUE by
            issue(Severity.WARNING, Category.DOCUMENTATION, summary = "JAR provided issue")
    }

    internal class JarTestIssueProvider : IssueProvider by JarTestIssues

    internal object SecondaryJarTestIssues : IssueSet() {
        val SECONDARY_JAR_ISSUE by
            issue(Severity.INFO, Category.API_LINT, summary = "Secondary JAR issue")
    }

    internal class SecondaryJarTestIssueProvider : IssueProvider by SecondaryJarTestIssues

    internal object UninstantiableObjectIssues : IssueSet() {
        val NEVER_LOADED by issue(Severity.ERROR, summary = "Never loaded")
    }

    private object DocumentedTestIssues : IssueSet() {
        val TEST_DOCUMENTED_ISSUE by issue(Severity.WARNING, summary = "Test documented issue")
        val UNDOCUMENTED_TEST_ISSUE by issue(Severity.WARNING, summary = "Undocumented test issue")
    }

    private class DelegatingDocumentedProvider : IssueProvider by DocumentedTestIssues
}
