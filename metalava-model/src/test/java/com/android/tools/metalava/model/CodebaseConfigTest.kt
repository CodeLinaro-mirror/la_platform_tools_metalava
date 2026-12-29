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

package com.android.tools.metalava.model

import kotlin.test.assertNotSame
import org.junit.Test

/** Unit tests for [Codebase.Config]. */
class CodebaseConfigTest {
    @Test
    fun `NOOP allocates fresh Config and AnnotationManager per access`() {
        val config1 = Codebase.Config.NOOP
        val config2 = Codebase.Config.NOOP

        assertNotSame(config1, config2)
        assertNotSame(config1.annotationManager, config2.annotationManager)
    }
}
