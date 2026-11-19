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

package com.android.tools.metalava.api

import com.android.tools.metalava.DriverTest
import com.android.tools.metalava.model.provider.Capability
import com.android.tools.metalava.model.testing.RequiresCapabilities
import com.android.tools.metalava.model.text.FileFormat
import com.android.tools.metalava.testing.kotlin
import org.junit.Test

/** Tests for inheriting concrete methods from hidden superclasses in [HiddenAspectsInheritor]. */
class HiddenMethodInheritanceTest : DriverTest() {

    @RequiresCapabilities(Capability.KOTLIN)
    @Test
    fun `Inherit methods with Kotlin lambda types from hidden superclass`() {
        check(
            format = FileFormat.V5,
            extraArguments = hiddenIssues(ApiAnalysisIssues.HIDDEN_SUPERCLASS),
            sourceFiles =
                arrayOf(
                    kotlin(
                        """
                            package test.pkg

                            /** @hide */
                            class Hidden

                            /** @hide */
                            open class HiddenSuper {
                                fun publicLambda(action: (String) -> Int) {}
                                fun hiddenReceiver(action: Hidden.() -> Unit) {}
                                fun hiddenParam(action: (Hidden) -> Unit) {}
                                fun hiddenReturn(action: () -> Hidden) {}
                                fun <T : (Hidden) -> Unit> hiddenLambdaBound(action: T) {}
                            }

                            class PublicSub : HiddenSuper()
                        """
                    ),
                ),
            expectedApiSignature =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public final class PublicSub {
                        ctor public PublicSub();
                        method public final void publicLambda(kotlin.jvm.functions.Function1<? super java.lang.String,java.lang.Integer> action);
                      }
                    }
                """,
        )
    }
}
