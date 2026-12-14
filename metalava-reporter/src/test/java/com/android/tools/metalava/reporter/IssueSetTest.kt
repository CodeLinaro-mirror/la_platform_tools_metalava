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
import org.junit.Assert.assertThrows
import org.junit.Test

class IssueSetTest {
    @Test
    fun `declares issues with PascalCase names, parent inheritance, and unmodifiable view`() {
        val set =
            object : IssueSet() {
                val SAMPLE_ERROR by
                    issue(Severity.ERROR, Category.API_LINT, summary = "Sample error")
                val DEFAULT_CATEGORY_WARNING by
                    issue(Severity.WARNING, summary = "Default category warning")
                val ALPHA_2_BETA by
                    issue(Severity.INFO, Category.DOCUMENTATION, summary = "Alpha 2 beta")
                val CHILD_ERROR by issue(SAMPLE_ERROR, Category.API_LINT, summary = "Child error")
            }

        assertThat(set.SAMPLE_ERROR.name).isEqualTo("SampleError")
        assertThat(set.SAMPLE_ERROR.defaultLevel).isEqualTo(Severity.ERROR)
        assertThat(set.SAMPLE_ERROR.parent).isNull()
        assertThat(set.SAMPLE_ERROR.category).isEqualTo(Category.API_LINT)
        assertThat(set.SAMPLE_ERROR.toString()).isEqualTo("Issue SampleError")

        assertThat(set.DEFAULT_CATEGORY_WARNING.name).isEqualTo("DefaultCategoryWarning")
        assertThat(set.DEFAULT_CATEGORY_WARNING.category).isEqualTo(Category.UNKNOWN)

        assertThat(set.ALPHA_2_BETA.name).isEqualTo("Alpha2Beta")

        assertThat(set.CHILD_ERROR.name).isEqualTo("ChildError")
        assertThat(set.CHILD_ERROR.defaultLevel).isEqualTo(Severity.INHERIT)
        assertThat(set.CHILD_ERROR.parent).isSameInstanceAs(set.SAMPLE_ERROR)

        assertThat(set.issues)
            .containsExactly(
                set.SAMPLE_ERROR,
                set.DEFAULT_CATEGORY_WARNING,
                set.ALPHA_2_BETA,
                set.CHILD_ERROR,
            )
            .inOrder()

        assertThrows(UnsupportedOperationException::class.java) {
            (set.issues as MutableList<Issues.Issue>).clear()
        }
    }

    @Test
    fun `rejects invalid property names`() {
        val doubleUnderscore =
            assertThrows(IllegalArgumentException::class.java) {
                object : IssueSet() {
                    val FOO__BAR by issue(Severity.ERROR, summary = "Invalid name")
                }
            }
        assertThat(doubleUnderscore).hasMessageThat().contains("empty segment")

        val leadingUnderscore =
            assertThrows(IllegalArgumentException::class.java) {
                object : IssueSet() {
                    val _FOO by issue(Severity.ERROR, summary = "Invalid name")
                }
            }
        assertThat(leadingUnderscore).hasMessageThat().contains("empty segment")

        val trailingUnderscore =
            assertThrows(IllegalArgumentException::class.java) {
                object : IssueSet() {
                    val FOO_ by issue(Severity.ERROR, summary = "Invalid name")
                }
            }
        assertThat(trailingUnderscore).hasMessageThat().contains("empty segment")

        val lowercaseStart =
            assertThrows(IllegalArgumentException::class.java) {
                object : IssueSet() {
                    val fooBar by issue(Severity.ERROR, summary = "Invalid name")
                }
            }
        assertThat(lowercaseStart).hasMessageThat().contains("must use UPPER_SNAKE_CASE")

        val pascalCase =
            assertThrows(IllegalArgumentException::class.java) {
                object : IssueSet() {
                    val FooBar by issue(Severity.ERROR, summary = "Invalid name")
                }
            }
        assertThat(pascalCase).hasMessageThat().contains("must use UPPER_SNAKE_CASE")

        val mixedCase =
            assertThrows(IllegalArgumentException::class.java) {
                object : IssueSet() {
                    val FOO_bar by issue(Severity.ERROR, summary = "Invalid name")
                }
            }
        assertThat(mixedCase).hasMessageThat().contains("must use UPPER_SNAKE_CASE")
    }

    @Test
    fun `rejects non-ASCII and punctuation in issue names`() {
        for (badName in listOf("", "foo", "Foo_Bar", "Foo-Bar", "Foo.Bar", "Foo Bar", "Érror")) {
            val error =
                assertThrows(IllegalArgumentException::class.java) {
                    Issues.Issue(
                        name = badName,
                        defaultLevel = Severity.ERROR,
                        parent = null,
                        category = Category.UNKNOWN,
                        summary = "Bad name test",
                    )
                }
            assertThat(error).hasMessageThat().contains("Invalid issue name '$badName'")
        }
    }

    @Test
    fun `rejects duplicate derived names in the same IssueSet`() {
        val error =
            assertThrows(IllegalStateException::class.java) {
                object : IssueSet() {
                    val FOO2 by issue(Severity.ERROR, summary = "First foo 2")
                    val FOO_2 by issue(Severity.WARNING, summary = "Second foo 2")
                }
            }
        assertThat(error).hasMessageThat().contains("Duplicate issue 'Foo2'")
    }

    @Test
    fun `rejects top-level Category COMPATIBILITY`() {
        val error =
            assertThrows(IllegalArgumentException::class.java) {
                object : IssueSet() {
                    val BAD_COMPAT by
                        issue(
                            Severity.ERROR,
                            Category.COMPATIBILITY,
                            summary = "Bad compatibility category",
                        )
                }
            }
        assertThat(error).hasMessageThat().contains("sub-category of compatibility")
    }

    @Test
    fun `rejects Severity INHERIT without parent`() {
        val error =
            assertThrows(IllegalArgumentException::class.java) {
                object : IssueSet() {
                    val ORPHAN_INHERIT by
                        issue(Severity.INHERIT, Category.API_LINT, summary = "Orphan inherit")
                }
            }
        assertThat(error).hasMessageThat().contains("Severity.INHERIT must specify a parent issue")
    }

    @Test
    fun `rejects explicit non-INHERIT severity with parent`() {
        val parent =
            Issues.Issue(
                name = "ParentIssue",
                defaultLevel = Severity.ERROR,
                parent = null,
                category = Category.API_LINT,
                summary = "Parent issue",
            )
        val error =
            assertThrows(IllegalArgumentException::class.java) {
                Issues.Issue(
                    name = "ChildIssue",
                    defaultLevel = Severity.WARNING,
                    parent = parent,
                    category = Category.API_LINT,
                    summary = "Child issue",
                )
            }
        assertThat(error).hasMessageThat().contains("must use Severity.INHERIT")
    }

    @Test
    fun `enumConstantToCamelCase rejects empty string`() {
        assertThrows(IllegalArgumentException::class.java) { enumConstantToCamelCase("") }
    }

    @Test
    fun `preserves summary, guidelineUrl, and suppression metadata`() {
        val set =
            object : IssueSet() {
                val DEFAULT_META by
                    issue(
                        Severity.WARNING,
                        Category.DOCUMENTATION,
                        summary = "Default metadata summary",
                    )
                val FULL_META by
                    issue(
                        defaultLevel = Severity.ERROR,
                        category = Category.API_LINT,
                        summary = "Method parameter lacks nullability annotation",
                        guidelineUrl =
                            "https://source.android.com/docs/setup/contribute/api-guidelines#missing-nullability",
                        suppression = SuppressionMode.STANDARD,
                    )
                val BACKTICK_SUMMARY by
                    issue(
                        defaultLevel = Severity.ERROR,
                        category = Category.OTHER_COMPATIBILITY,
                        summary = "`@FlaggedApi` usage is incompatible",
                        suppression = SuppressionMode.BASELINE_AND_CLI,
                    )
                val INHERITED_META by
                    issue(
                        parent = FULL_META,
                        category = Category.API_LINT,
                        summary = "Inherited child issue summary",
                        guidelineUrl =
                            "https://source.android.com/docs/setup/contribute/api-guidelines#child",
                        suppression = SuppressionMode.BASELINE_AND_CLI,
                    )
            }

        assertThat(set.DEFAULT_META.summary).isEqualTo("Default metadata summary")
        assertThat(set.DEFAULT_META.guidelineUrl).isNull()
        assertThat(set.DEFAULT_META.suppression).isEqualTo(SuppressionMode.STANDARD)

        assertThat(set.FULL_META.summary).isEqualTo("Method parameter lacks nullability annotation")
        assertThat(set.FULL_META.guidelineUrl)
            .isEqualTo(
                "https://source.android.com/docs/setup/contribute/api-guidelines#missing-nullability"
            )
        assertThat(set.FULL_META.suppression).isEqualTo(SuppressionMode.STANDARD)

        assertThat(set.BACKTICK_SUMMARY.summary).isEqualTo("`@FlaggedApi` usage is incompatible")
        assertThat(set.BACKTICK_SUMMARY.suppression).isEqualTo(SuppressionMode.BASELINE_AND_CLI)

        assertThat(set.INHERITED_META.summary).isEqualTo("Inherited child issue summary")
        assertThat(set.INHERITED_META.guidelineUrl)
            .isEqualTo("https://source.android.com/docs/setup/contribute/api-guidelines#child")
        assertThat(set.INHERITED_META.suppression).isEqualTo(SuppressionMode.BASELINE_AND_CLI)
    }

    @Test
    fun `rejects malformed summary and guidelineUrl metadata`() {
        val empty =
            assertThrows(IllegalArgumentException::class.java) {
                object : IssueSet() {
                    val BAD_EMPTY by issue(Severity.ERROR, summary = "")
                }
            }
        assertThat(empty).hasMessageThat().contains("must not be empty")

        val multiline =
            assertThrows(IllegalArgumentException::class.java) {
                object : IssueSet() {
                    val BAD_MULTILINE by issue(Severity.ERROR, summary = "Line one\nLine two")
                }
            }
        assertThat(multiline).hasMessageThat().contains("single line")

        val padded =
            assertThrows(IllegalArgumentException::class.java) {
                object : IssueSet() {
                    val BAD_PADDED by issue(Severity.ERROR, summary = " Leading space")
                }
            }
        assertThat(padded).hasMessageThat().contains("leading or trailing whitespace")

        val lowercase =
            assertThrows(IllegalArgumentException::class.java) {
                object : IssueSet() {
                    val BAD_LOWER by issue(Severity.ERROR, summary = "starts with lowercase")
                }
            }
        assertThat(lowercase).hasMessageThat().contains("uppercase letter")

        val trailingPeriod =
            assertThrows(IllegalArgumentException::class.java) {
                object : IssueSet() {
                    val BAD_PERIOD by issue(Severity.ERROR, summary = "Ends with period.")
                }
            }
        assertThat(trailingPeriod).hasMessageThat().contains("must not end with a period")

        for (badUrl in listOf("", "http://example.com", "https://", "https://example.com/a b")) {
            val error =
                assertThrows(IllegalArgumentException::class.java) {
                    Issues.Issue(
                        name = "BadUrlIssue",
                        defaultLevel = Severity.ERROR,
                        parent = null,
                        category = Category.UNKNOWN,
                        summary = "Bad URL issue",
                        guidelineUrl = badUrl,
                    )
                }
            assertThat(error).hasMessageThat().contains("Invalid guidelineUrl")
        }
    }

    @Test
    fun `loadDocumentation reads companion resource only for owned issues`() {
        val owner =
            object : IssueSet() {
                val TEST_DOCUMENTED_ISSUE by
                    issue(Severity.WARNING, summary = "Test documented issue")
                val UNDOCUMENTED_ISSUE by issue(Severity.WARNING, summary = "Undocumented issue")
            }
        val unrelated =
            object : IssueSet() {
                val OTHER_ISSUE by issue(Severity.WARNING, summary = "Other issue")
            }

        assertThat(owner.loadDocumentation(owner.TEST_DOCUMENTED_ISSUE))
            .isEqualTo(
                "First paragraph explaining `TestDocumentedIssue`.\n\n" +
                    "Second paragraph with details."
            )
        assertThat(owner.loadDocumentation(owner.UNDOCUMENTED_ISSUE)).isNull()

        // Must not load documentation for an issue declared by a different IssueSet.
        assertThat(unrelated.loadDocumentation(owner.TEST_DOCUMENTED_ISSUE)).isNull()
    }

    @Test
    fun `loadDocumentation does not leak system classpath resource for isolated ClassLoader`() {
        val targetClassName = IsolatedUndocumentedIssueSet::class.java.name
        val classResourcePath = "${targetClassName.replace('.', '/')}.class"
        val classBytes =
            requireNotNull(
                    IssueSetTest::class.java.classLoader.getResourceAsStream(classResourcePath)
                )
                .use { it.readBytes() }

        // Confirm the resource does exist on the system/test classpath so the test catches leaks.
        val docPath = "${IssueSet.ISSUE_DOCUMENTATION_RESOURCE_PREFIX}TestDocumentedIssue.md"
        assertThat(ClassLoader.getSystemResourceAsStream(docPath)?.use { it.readBytes() })
            .isNotNull()

        val isolatedLoader =
            object : ClassLoader(IssueSet::class.java.classLoader) {
                fun loadIsolated(): Class<*> =
                    defineClass(targetClassName, classBytes, 0, classBytes.size)

                override fun getResourceAsStream(name: String): java.io.InputStream? =
                    if (name.startsWith(IssueSet.ISSUE_DOCUMENTATION_RESOURCE_PREFIX)) {
                        null
                    } else {
                        super.getResourceAsStream(name)
                    }
            }

        val isolatedSet =
            isolatedLoader.loadIsolated().getDeclaredConstructor().newInstance() as IssueSet
        assertThat(isolatedSet.javaClass.classLoader).isSameInstanceAs(isolatedLoader)
        assertThat(isolatedSet.loadDocumentation(isolatedSet.issues.single())).isNull()
    }

    @Test
    fun `loadDocumentation returns null for empty and whitespace-only companion resources`() {
        val targetClassName = IsolatedUndocumentedIssueSet::class.java.name
        val classResourcePath = "${targetClassName.replace('.', '/')}.class"
        val classBytes =
            requireNotNull(
                    IssueSetTest::class.java.classLoader.getResourceAsStream(classResourcePath)
                )
                .use { it.readBytes() }
        val docPath = "${IssueSet.ISSUE_DOCUMENTATION_RESOURCE_PREFIX}TestDocumentedIssue.md"

        for (blankContent in listOf("", "   \n\t\n  \n")) {
            val loader =
                object : ClassLoader(IssueSet::class.java.classLoader) {
                    fun loadIsolated(): Class<*> =
                        defineClass(targetClassName, classBytes, 0, classBytes.size)

                    override fun getResourceAsStream(name: String): java.io.InputStream? =
                        if (name == docPath) {
                            blankContent.toByteArray(Charsets.UTF_8).inputStream()
                        } else {
                            super.getResourceAsStream(name)
                        }
                }
            val isolatedSet =
                loader.loadIsolated().getDeclaredConstructor().newInstance() as IssueSet
            assertThat(isolatedSet.loadDocumentation(isolatedSet.issues.single())).isNull()
        }
    }
}

internal class IsolatedUndocumentedIssueSet : IssueSet() {
    val TEST_DOCUMENTED_ISSUE by issue(Severity.WARNING, summary = "Isolated test issue")
}
