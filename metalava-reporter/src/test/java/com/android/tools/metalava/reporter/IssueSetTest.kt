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
                val SAMPLE_ERROR by issue(Severity.ERROR, Category.API_LINT)
                val DEFAULT_CATEGORY_WARNING by issue(Severity.WARNING)
                val ALPHA_2_BETA by issue(Severity.INFO, Category.DOCUMENTATION)
                val CHILD_ERROR by issue(SAMPLE_ERROR, Category.API_LINT)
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
    fun `rejects top-level Category COMPATIBILITY`() {
        val error =
            assertThrows(IllegalStateException::class.java) {
                object : IssueSet() {
                    val BAD_COMPAT by issue(Severity.ERROR, Category.COMPATIBILITY)
                }
            }
        assertThat(error).hasMessageThat().contains("sub-category of compatibility")
    }
}
