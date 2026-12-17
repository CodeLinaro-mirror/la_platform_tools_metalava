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

package com.android.tools.metalava.compatibility

import com.android.tools.metalava.reporter.Issues
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class CompatibilityIssuesTest {
    @Test
    fun `all CompatibilityIssues are discovered via ServiceLoader in default Issues registry`() {
        assertThat(CompatibilityIssues.issues).isNotEmpty()
        for (issue in CompatibilityIssues.issues) {
            assertThat(Issues.findIssueById(issue.name)).isSameInstanceAs(issue)
        }
        assertThat(Issues.all).containsAtLeastElementsIn(CompatibilityIssues.issues)
    }
}
