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
import com.android.tools.metalava.testing.kotlin
import kotlin.test.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test

/** Tests for inheriting concrete methods from hidden superclasses in [HiddenAspectsInheritor]. */
class HiddenMethodInheritanceTest : DriverTest() {

    @RequiresCapabilities(Capability.KOTLIN)
    @Test
    fun `Inherit methods with Kotlin lambda types from hidden superclass`() {
        // TODO(b/375636198): `TypeItem.hasHiddenType` does not handle `LambdaTypeItem` and throws
        //  `IllegalStateException`. It should inherit `publicLambda` while excluding methods whose
        //  lambda receiver, parameter, return, or bound type references a hidden class.
        val exception =
            assertThrows(IllegalStateException::class.java) {
                check(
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
                )
            }
        assertTrue(
            exception.message
                .orEmpty()
                .startsWith("Unrecognized type: kotlin.jvm.functions.Function1<"),
        )
    }
}
