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

package com.android.tools.metalava.diff

import com.android.tools.metalava.api.diff.ApiDiffContext
import com.android.tools.metalava.api.diff.ApiDiffListener
import com.android.tools.metalava.api.diff.ApiDiffOptions
import com.android.tools.metalava.api.diff.ApiDiffSummary
import com.android.tools.metalava.api.diff.ApiDiffer
import com.android.tools.metalava.api.model.ApiClass
import com.android.tools.metalava.api.model.ApiCodebase
import com.android.tools.metalava.api.model.ApiPackage
import com.android.tools.metalava.api.signature.SignatureInput
import com.android.tools.metalava.api.signature.SignatureReader
import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test

/** End-to-end tests for [ApiDiffer] backed by [CodebaseApiDifferProvider]. */
class CodebaseApiDifferTest {
    private fun parse(signature: String, filename: String = "api.txt"): ApiCodebase =
        SignatureReader.parse(SignatureInput.fromText(filename, signature.trimIndent() + "\n"))

    private fun runDiff(
        oldSignature: String,
        newSignature: String,
        options: ApiDiffOptions = ApiDiffOptions.builder("1.0", "2.0").build(),
    ): RecordingListener {
        val listener = RecordingListener()
        ApiDiffer.diff(
            parse(oldSignature, "old.txt"),
            parse(newSignature, "new.txt"),
            options,
            listener,
        )
        return listener
    }

    @Test
    fun `removed packages skip typealiases and empty typealias-only packages`() {
        val oldApi =
            """
                // Signature format: 5.0
                package test.aliasOnly {
                  public typealias Only = java.lang.String;
                }
                package test.mixed {
                  public typealias Alias = java.lang.String;
                  public class KeptClass {
                    ctor public KeptClass();
                  }
                }
                package test.retained {
                  public class Retained {
                    ctor public Retained();
                  }
                }
            """
        val newApi =
            """
                // Signature format: 5.0
                package test.retained {
                  public class Retained {
                    ctor public Retained();
                  }
                }
            """
        val result = runDiff(oldApi, newApi)

        assertThat(result.events)
            .containsExactly(
                "start:1.0->2.0",
                "remPkgStart:test.mixed",
                "remClass:KeptClass",
                "remPkgEnd:test.mixed",
                "end",
            )
            .inOrder()
    }

    @Test
    fun `unchanged codebase emits only start and end`() {
        val api =
            """
                // Signature format: 5.0
                package test.pkg {
                  public class Foo {
                    ctor public Foo();
                    method public void bar();
                    field public static final int X = 1;
                  }
                }
            """
        val result = runDiff(api, api)

        assertThat(result.events).containsExactly("start:1.0->2.0", "end").inOrder()
        val summary = result.summary!!
        assertThat(summary.oldApiName).isEqualTo("1.0")
        assertThat(summary.newApiName).isEqualTo("2.0")
    }

    @Test
    fun `added and removed packages emit nested classes flat without member callbacks`() {
        val oldApi =
            """
                // Signature format: 5.0
                package test.removed {
                  public class Outer {
                    ctor public Outer();
                    method public void gone();
                  }
                  public static class Outer.Inner {
                    ctor public Outer.Inner();
                  }
                  public class Alpha {
                    ctor public Alpha();
                  }
                }
            """
        val newApi =
            """
                // Signature format: 5.0
                package test.added {
                  public class Zeta {
                    ctor public Zeta();
                  }
                  public class Beta {
                    ctor public Beta();
                    field public int value;
                  }
                  public static class Beta.Child {
                    ctor public Beta.Child();
                  }
                }
            """
        val result = runDiff(oldApi, newApi)

        assertThat(result.events)
            .containsExactly(
                "start:1.0->2.0",
                "addPkgStart:test.added",
                "addClass:Beta",
                "addClass:Beta.Child",
                "addClass:Zeta",
                "addPkgEnd:test.added",
                "remPkgStart:test.removed",
                "remClass:Alpha",
                "remClass:Outer",
                "remClass:Outer.Inner",
                "remPkgEnd:test.removed",
                "end",
            )
            .inOrder()
    }

    @Test
    fun `rejects foreign codebase implementations`() {
        val valid =
            parse(
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Foo {
                        ctor public Foo();
                      }
                    }
                """
            )
        val foreignCodebase =
            object : ApiCodebase {
                override val allPackages: List<ApiPackage> = emptyList()

                override fun findApiClass(className: String): ApiClass? = null
            }
        val options = ApiDiffOptions.builder("1.0", "2.0").build()
        val listener = object : ApiDiffListener {}

        assertThrows(IllegalArgumentException::class.java) {
            ApiDiffer.diff(foreignCodebase, valid, options, listener)
        }
        assertThrows(IllegalArgumentException::class.java) {
            ApiDiffer.diff(valid, foreignCodebase, options, listener)
        }
    }

    private class RecordingListener : ApiDiffListener {
        val events = mutableListOf<String>()
        var summary: ApiDiffSummary? = null

        override fun onDiffStart(context: ApiDiffContext) {
            events.add("start:${context.oldApiName}->${context.newApiName}")
        }

        override fun onRemovedPackageStart(oldPackage: ApiPackage) {
            events.add("remPkgStart:${oldPackage.qualifiedName}")
        }

        override fun onRemovedPackageEnd(oldPackage: ApiPackage) {
            events.add("remPkgEnd:${oldPackage.qualifiedName}")
        }

        override fun onAddedPackageStart(newPackage: ApiPackage) {
            events.add("addPkgStart:${newPackage.qualifiedName}")
        }

        override fun onAddedPackageEnd(newPackage: ApiPackage) {
            events.add("addPkgEnd:${newPackage.qualifiedName}")
        }

        override fun onRemovedClass(oldClass: ApiClass) {
            events.add("remClass:${oldClass.fullName}")
        }

        override fun onAddedClass(newClass: ApiClass) {
            events.add("addClass:${newClass.fullName}")
        }

        override fun onDiffEnd(summary: ApiDiffSummary) {
            events.add("end")
            this.summary = summary
        }
    }
}
