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

import com.android.tools.metalava.DriverTest
import com.android.tools.metalava.model.provider.Capability
import com.android.tools.metalava.model.testing.RequiresCapabilities
import com.android.tools.metalava.testing.kotlin
import org.junit.Test

class ContextParameterTest : DriverTest() {
    @RequiresCapabilities(Capability.KOTLIN)
    @Test
    fun `Context parameters on methods are flagged`() {
        check(
            apiLint = "",
            sourceFiles =
                arrayOf(
                    kotlin(
                        """
                        package test.pkg
                        context(c: Int) fun topLevelWithContext() = Unit
                        class Foo {
                            context(c: Int) fun withContext() = Unit
                            context(c: Int) fun withContextAndValue(v: Int) = Unit
                            context(c: Int) suspend fun suspendWithContext() = Unit
                        }
                        """
                    )
                ),
            expectedIssues =
                """
                src/test/pkg/Foo.kt:2: error: Method topLevelWithContext should not define context parameters [ContextParameterDefinition]
                src/test/pkg/Foo.kt:4: error: Method withContext should not define context parameters [ContextParameterDefinition]
                src/test/pkg/Foo.kt:5: error: Method withContextAndValue should not define context parameters [ContextParameterDefinition]
                src/test/pkg/Foo.kt:6: error: Method suspendWithContext should not define context parameters [ContextParameterDefinition]
                """
                    .trimIndent()
        )
    }

    @RequiresCapabilities(Capability.KOTLIN)
    @Test
    fun `Context parameters on properties are flagged`() {
        check(
            apiLint = "",
            sourceFiles =
                arrayOf(
                    kotlin(
                        """
                        package test.pkg
                        context(c: Int) val topLevelValWithContext = 0
                        class Foo {
                            context(c: Int) val valWithContext = 0
                            context(c: Int) var varWithContext = 0
                            context(c: Int) val String.extensionValWithContext = 0
                        }
                        """
                    )
                ),
            expectedIssues =
                """
                src/test/pkg/Foo.kt:2: error: Property topLevelValWithContext should not define context parameters [ContextParameterDefinition]
                src/test/pkg/Foo.kt:4: error: Property valWithContext should not define context parameters [ContextParameterDefinition]
                src/test/pkg/Foo.kt:5: error: Property varWithContext should not define context parameters [ContextParameterDefinition]
                src/test/pkg/Foo.kt:6: error: Property extensionValWithContext should not define context parameters [ContextParameterDefinition]
                """
                    .trimIndent()
        )
    }
}
