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

package com.android.tools.metalava.lint

import com.android.tools.metalava.model.Assertions
import com.android.tools.metalava.model.Codebase
import com.android.tools.metalava.model.FilterPredicate
import com.android.tools.metalava.model.SelectableItem
import com.android.tools.metalava.model.text.ApiFile
import com.android.tools.metalava.model.text.SignatureFile
import com.android.tools.metalava.reporter.BaseReporter
import com.android.tools.metalava.reporter.FileLocation
import com.android.tools.metalava.reporter.Issues
import com.android.tools.metalava.reporter.Reportable
import com.android.tools.metalava.reporter.Severity
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Test

/** Unit tests for lazy resolution, caching, and severity filtering in [FilteringReporter]. */
class FilteringReporterTest : Assertions {
    /** Recorded report tuple capturing the effective `maximumSeverity` passed downstream. */
    private data class CapturedReport(
        val issue: Issues.Issue,
        val reportable: Reportable?,
        val maximumSeverity: Severity,
    )

    /** Lightweight delegate capturing forwarded reports and honoring [suppressedIssues]. */
    private class CapturingReporter(
        private val suppressedIssues: Set<Issues.Issue> = emptySet(),
    ) : BaseReporter() {
        val reports = mutableListOf<CapturedReport>()

        override fun report(
            id: Issues.Issue,
            reportable: Reportable?,
            message: String,
            location: FileLocation,
            maximumSeverity: Severity,
        ): Boolean {
            if (isSuppressed(id, reportable, message)) {
                return false
            }
            reports.add(CapturedReport(id, reportable, maximumSeverity))
            return true
        }

        override fun isSuppressed(
            id: Issues.Issue,
            reportable: Reportable?,
            message: String?,
        ): Boolean = id in suppressedIssues || super.isSuppressed(id, reportable, message)
    }

    /** Parse signature [text] into a [Codebase]. */
    private fun parseSignature(text: String): Codebase =
        ApiFile.parseApi(listOf(SignatureFile.fromText("api.txt", text.trimIndent())))

    @Test
    fun `oldCodebaseProvider is deferred until a report needs previous-API comparison`() {
        val codebase =
            parseSignature(
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Sample {
                        method public void active(String);
                        method @Deprecated public void deprecatedMethod();
                      }
                    }
                """
            )
        val cls = codebase.assertClass("test.pkg.Sample")
        val active = cls.assertMethod("active", listOf("java.lang.String"))
        val deprecated = cls.assertMethod("deprecatedMethod", emptyList())
        var loads = 0
        val delegate = CapturingReporter(suppressedIssues = setOf(ApiLintIssues.ENUM))
        val reporter =
            FilteringReporter(
                delegateReporter = delegate,
                oldCodebaseProvider = {
                    loads++
                    codebase
                },
                filterEmit =
                    object : FilterPredicate() {
                        override fun test(item: SelectableItem) = item !== active
                    },
            )

        reporter.withContext(cls) {}
        reporter.withContext(cls) {
            assertFalse(reporter.report(ApiLintIssues.ENUM, cls, "suppressed"))
        }
        reporter.withContext(active) {
            assertFalse(reporter.report(ApiLintIssues.MISSING_NULLABILITY, active, "filtered out"))
        }
        reporter.withContext(deprecated) {
            assertFalse(
                reporter.report(ApiLintIssues.MISSING_NULLABILITY, deprecated, "deprecated"),
            )
        }
        reporter.withContext(cls) {
            assertTrue(
                reporter.report(
                    ApiLintIssues.INVALID_SDK_EXTENSION_API,
                    cls,
                    "non-deprecated sdk ext",
                ),
            )
        }
        reporter.withContext(deprecated) {
            assertTrue(
                reporter.report(
                    ApiLintIssues.INVALID_SDK_EXTENSION_API,
                    deprecated,
                    "deprecated sdk ext",
                ),
            )
        }

        // TODO(b/594631220): FilteringReporter should defer invoking oldCodebaseProvider
        // until an unsuppressed, emitted item requires previous-API comparison.
        assertEquals(1, loads)
        assertEquals(
            listOf(
                CapturedReport(ApiLintIssues.INVALID_SDK_EXTENSION_API, cls, Severity.ERROR),
                CapturedReport(ApiLintIssues.INVALID_SDK_EXTENSION_API, deprecated, Severity.ERROR),
            ),
            delegate.reports,
        )
    }

    @Test
    fun `oldCodebaseProvider is invoked once and nested contexts restore outer state`() {
        val oldCodebase =
            parseSignature(
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Existing {
                        method public void oldMethod(String);
                      }
                    }
                """
            )
        val newCodebase =
            parseSignature(
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Existing {
                        method public void oldMethod(String);
                        method public void newMethod(String);
                      }
                    }
                """
            )
        val cls = newCodebase.assertClass("test.pkg.Existing")
        val oldMethod = cls.assertMethod("oldMethod", listOf("java.lang.String"))
        val newMethod = cls.assertMethod("newMethod", listOf("java.lang.String"))
        var loads = 0
        val delegate = CapturingReporter()
        val reporter =
            FilteringReporter(
                delegateReporter = delegate,
                oldCodebaseProvider = {
                    loads++
                    oldCodebase
                },
                filterEmit = null,
            )

        reporter.withContext(cls) {
            assertFalse(reporter.report(ApiLintIssues.MISSING_NULLABILITY, cls, "old class"))
            reporter.withContext(newMethod) {
                // Inside its own new-method context, findings retain UNLIMITED severity.
                assertTrue(
                    reporter.report(ApiLintIssues.MISSING_NULLABILITY, newMethod, "new method"),
                )
            }
            reporter.withContext(oldMethod) {
                assertFalse(
                    reporter.report(
                        ApiLintIssues.MISSING_NULLABILITY,
                        oldMethod.parameters.single(),
                        "old param",
                    ),
                )
            }

            // Outer previously released class context must still downgrade new child findings.
            assertTrue(
                reporter.report(ApiLintIssues.EQUALS_AND_HASH_CODE, newMethod, "child finding"),
            )
        }

        assertEquals(1, loads)
        assertEquals(
            listOf(
                CapturedReport(ApiLintIssues.MISSING_NULLABILITY, newMethod, Severity.UNLIMITED),
                CapturedReport(
                    ApiLintIssues.EQUALS_AND_HASH_CODE,
                    newMethod,
                    Severity.WARNING_ERROR_WHEN_NEW,
                ),
            ),
            delegate.reports,
        )
    }

    @Test
    fun `previous-API lookup distinguishes overloads, inherited methods, equalsAndHashCode inherit=false, and direct fields`() {
        val oldCodebase =
            parseSignature(
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public interface SharedInterface {
                        method public void fromInterface();
                      }
                      public class Base implements test.pkg.SharedInterface {
                        method public void fromBase();
                        method public int hashCode();
                        field public static final int BASE_FIELD = 1;
                      }
                      public class Sub extends test.pkg.Base implements test.pkg.SharedInterface {
                        method public void overloaded(int);
                        field public static final int DIRECT_FIELD = 2;
                      }
                    }
                """
            )
        val newCodebase =
            parseSignature(
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Sub {
                        method public void overloaded(int);
                        method public void overloaded(String);
                        method public void fromBase();
                        method public void fromInterface();
                        method public int hashCode();
                        field public static final int BASE_FIELD = 1;
                        field public static final int DIRECT_FIELD = 2;
                      }
                    }
                """
            )
        val sub = newCodebase.assertClass("test.pkg.Sub")
        val overloadedInt = sub.assertMethod("overloaded", listOf("int"))
        val overloadedString = sub.assertMethod("overloaded", listOf("java.lang.String"))
        val fromBase = sub.assertMethod("fromBase", emptyList())
        val fromInterface = sub.assertMethod("fromInterface", emptyList())
        val hashCode = sub.assertMethod("hashCode", emptyList())
        val baseField = sub.assertField("BASE_FIELD")
        val directField = sub.assertField("DIRECT_FIELD")
        val delegate = CapturingReporter()
        val reporter =
            FilteringReporter(
                delegateReporter = delegate,
                oldCodebaseProvider = { oldCodebase },
                filterEmit = null,
            )

        reporter.withContext(sub) {
            assertFalse(reporter.report(ApiLintIssues.KOTLIN_OPERATOR, overloadedInt, "old"))
            assertTrue(reporter.report(ApiLintIssues.KOTLIN_OPERATOR, overloadedString, "new"))
            assertFalse(reporter.report(ApiLintIssues.KOTLIN_OPERATOR, fromBase, "inherited base"))
            assertFalse(
                reporter.report(ApiLintIssues.KOTLIN_OPERATOR, fromInterface, "inherited iface"),
            )

            // EQUALS_AND_HASH_CODE sets inherit = false, so Base.hashCode() must not hide
            // Sub.hashCode().
            assertTrue(reporter.report(ApiLintIssues.EQUALS_AND_HASH_CODE, hashCode, "hashCode"))

            // FieldItem.findCorrespondingItemIn only checks direct fields of Sub.
            assertTrue(reporter.report(ApiLintIssues.ALL_UPPER, baseField, "copied from base"))
            assertFalse(reporter.report(ApiLintIssues.ALL_UPPER, directField, "direct field"))
        }

        assertEquals(
            listOf(
                CapturedReport(
                    ApiLintIssues.KOTLIN_OPERATOR,
                    overloadedString,
                    Severity.WARNING_ERROR_WHEN_NEW,
                ),
                CapturedReport(
                    ApiLintIssues.EQUALS_AND_HASH_CODE,
                    hashCode,
                    Severity.WARNING_ERROR_WHEN_NEW,
                ),
                CapturedReport(
                    ApiLintIssues.ALL_UPPER,
                    baseField,
                    Severity.WARNING_ERROR_WHEN_NEW,
                ),
            ),
            delegate.reports,
        )
    }

    @Test
    fun `invalidSdkExtensionApi reports at error even on deprecated and previously released items`() {
        val oldCodebase =
            parseSignature(
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Base {
                        method public void inherited();
                      }
                      @Deprecated public class DeprecatedSub extends test.pkg.Base {
                      }
                      public class ActiveSub extends test.pkg.Base {
                      }
                    }
                """
            )
        val newCodebase =
            parseSignature(
                """
                    // Signature format: 5.0
                    package test.pkg {
                      @Deprecated public class DeprecatedSub {
                        method @Deprecated public void inherited();
                      }
                      public class ActiveSub {
                        method @Deprecated public void inherited();
                      }
                    }
                """
            )
        val wasDeprecated =
            newCodebase.assertClass("test.pkg.DeprecatedSub").assertMethod("inherited", emptyList())
        val newlyDeprecated =
            newCodebase.assertClass("test.pkg.ActiveSub").assertMethod("inherited", emptyList())
        val delegate = CapturingReporter()
        val reporter =
            FilteringReporter(
                delegateReporter = delegate,
                oldCodebaseProvider = { oldCodebase },
                filterEmit = null,
            )

        reporter.withContext(wasDeprecated) {
            assertTrue(
                reporter.report(
                    ApiLintIssues.INVALID_SDK_EXTENSION_API,
                    wasDeprecated,
                    "already effectively deprecated via DeprecatedSub",
                ),
            )
        }
        reporter.withContext(newlyDeprecated) {
            assertTrue(
                reporter.report(
                    ApiLintIssues.INVALID_SDK_EXTENSION_API,
                    newlyDeprecated,
                    "newly deprecated on ActiveSub",
                ),
            )
        }

        assertEquals(
            listOf(
                CapturedReport(
                    ApiLintIssues.INVALID_SDK_EXTENSION_API,
                    wasDeprecated,
                    Severity.ERROR,
                ),
                CapturedReport(
                    ApiLintIssues.INVALID_SDK_EXTENSION_API,
                    newlyDeprecated,
                    Severity.ERROR,
                ),
            ),
            delegate.reports,
        )
    }

    @Test
    fun `null oldCodebase still suppresses deprecated items and clamps invalidSdkExtensionApi to error`() {
        val codebase =
            parseSignature(
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Sample {
                        method public void active();
                        method @Deprecated public void deprecatedMethod();
                      }
                    }
                """
            )
        val cls = codebase.assertClass("test.pkg.Sample")
        val active = cls.assertMethod("active", emptyList())
        val deprecated = cls.assertMethod("deprecatedMethod", emptyList())
        val delegate = CapturingReporter()
        val reporter =
            FilteringReporter(
                delegateReporter = delegate,
                oldCodebaseProvider = { null },
                filterEmit = null,
            )

        reporter.withContext(cls) {
            assertFalse(reporter.report(ApiLintIssues.KOTLIN_OPERATOR, deprecated, "deprecated"))
            assertTrue(reporter.report(ApiLintIssues.INVALID_SDK_EXTENSION_API, active, "sdk ext"))
        }

        assertEquals(
            listOf(
                CapturedReport(ApiLintIssues.INVALID_SDK_EXTENSION_API, active, Severity.ERROR),
            ),
            delegate.reports,
        )
    }

    @Test
    fun `deprecated child items honor context state, inherited subclass deprecation, and inherit flag`() {
        val oldCodebase =
            parseSignature(
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class ExistingContext {
                        method public void newlyDeprecated();
                      }
                      public class Base {
                        method public void inherited();
                      }
                      @Deprecated public class DeprecatedSub extends test.pkg.Base {
                      }
                      public class ActiveSub extends test.pkg.Base {
                      }
                    }
                """
            )
        val newCodebase =
            parseSignature(
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class ExistingContext {
                        method @Deprecated public void newlyDeprecated();
                        method @Deprecated public void brandNewDeprecated();
                      }
                      public class NewContext {
                      }
                      @Deprecated public class DeprecatedSub {
                        method @Deprecated public void inherited();
                      }
                      public class ActiveSub {
                        method @Deprecated public void inherited();
                        method @Deprecated public void brandNewDeprecated();
                      }
                    }
                """
            )
        val existingContext = newCodebase.assertClass("test.pkg.ExistingContext")
        val existingNewlyDeprecated = existingContext.assertMethod("newlyDeprecated", emptyList())
        val existingBrandNewDeprecated =
            existingContext.assertMethod("brandNewDeprecated", emptyList())
        val newContext = newCodebase.assertClass("test.pkg.NewContext")
        val wasDeprecatedViaSub =
            newCodebase.assertClass("test.pkg.DeprecatedSub").assertMethod("inherited", emptyList())
        val activeSub = newCodebase.assertClass("test.pkg.ActiveSub")
        val newlyDeprecatedInherited = activeSub.assertMethod("inherited", emptyList())
        val newContextBrandNewDeprecated = activeSub.assertMethod("brandNewDeprecated", emptyList())
        val delegate = CapturingReporter()
        val reporter =
            FilteringReporter(
                delegateReporter = delegate,
                oldCodebaseProvider = { oldCodebase },
                filterEmit = null,
            )

        // Within a previously released context, deprecated child items are always suppressed.
        reporter.withContext(existingContext) {
            assertFalse(
                reporter.report(
                    ApiLintIssues.KOTLIN_OPERATOR,
                    existingNewlyDeprecated,
                    "newly deprecated in existing context",
                ),
            )
            assertFalse(
                reporter.report(
                    ApiLintIssues.KOTLIN_OPERATOR,
                    existingBrandNewDeprecated,
                    "brand-new deprecated in existing context",
                ),
            )
        }

        // Within a new context, a deprecated child item is reported only when its previous
        // counterpart existed and was not effectively deprecated.
        reporter.withContext(newContext) {
            assertTrue(
                reporter.report(
                    ApiLintIssues.KOTLIN_OPERATOR,
                    newlyDeprecatedInherited,
                    "newly deprecated inherited method",
                ),
            )
            assertFalse(
                reporter.report(
                    ApiLintIssues.KOTLIN_OPERATOR,
                    wasDeprecatedViaSub,
                    "already effectively deprecated via DeprecatedSub",
                ),
            )
            assertFalse(
                reporter.report(
                    ApiLintIssues.KOTLIN_OPERATOR,
                    newContextBrandNewDeprecated,
                    "brand-new deprecated in new context",
                ),
            )

            // EQUALS_AND_HASH_CODE disables inheritance, so Base.inherited() is not matched.
            assertFalse(
                reporter.report(
                    ApiLintIssues.EQUALS_AND_HASH_CODE,
                    newlyDeprecatedInherited,
                    "inherit=false does not find Base.inherited",
                ),
            )
        }

        assertEquals(
            listOf(
                CapturedReport(
                    ApiLintIssues.KOTLIN_OPERATOR,
                    newlyDeprecatedInherited,
                    Severity.UNLIMITED,
                ),
            ),
            delegate.reports,
        )
    }
}
