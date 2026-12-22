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

package com.android.tools.metalava.apitracking

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** Unit tests for [CheckApiCurrentTask.unifiedDiff]. */
class CheckApiCurrentTaskTest {

    @Test
    fun `unifiedDiff trims distant unchanged lines to three context lines around a single edit`() {
        val oldLines = (1..20).map { "line-$it" }
        val newLines = oldLines.toMutableList().apply { this[9] = "line-10-changed" }

        val diff =
            CheckApiCurrentTask.unifiedDiff(
                oldLabel = "api-surfaces/current.txt",
                newLabel = "api-surfaces/current.txt (generated)",
                oldLines = oldLines,
                newLines = newLines,
            )
        assertThat(diff).contains("--- api-surfaces/current.txt")
        assertThat(diff).contains("+++ api-surfaces/current.txt (generated)")
        assertThat(diff).contains("@@ -7,7 +7,7 @@")
        assertThat(diff).contains(" line-7")
        assertThat(diff).contains("-line-10")
        assertThat(diff).contains("+line-10-changed")
        assertThat(diff).contains(" line-13")
        assertThat(diff).doesNotContain(" line-6\n")
        assertThat(diff).doesNotContain(" line-14")
    }

    @Test
    fun `unifiedDiff splits distant edits into separate hunks without hiding later edits`() {
        val oldLines = (1..264).map { "line-$it" }
        val newLines =
            oldLines.toMutableList().apply {
                this[4] = "line-5-edited"

                // Insert an extra line in Hunk 1 so Hunk 2 verifies divergent old/new line offsets.
                add(5, "line-5-inserted")
                this[260] = "line-260-edited"
            }

        val diff =
            CheckApiCurrentTask.unifiedDiff(
                oldLabel = "api-surfaces/metalava-api.txt",
                newLabel = "api-surfaces/metalava-api.txt (generated)",
                oldLines = oldLines,
                newLines = newLines,
            )
        assertThat(diff).contains("@@ -2,7 +2,8 @@")
        assertThat(diff).contains("-line-5")
        assertThat(diff).contains("+line-5-edited")
        assertThat(diff).contains("+line-5-inserted")
        assertThat(diff).contains("@@ -257,7 +258,7 @@")
        assertThat(diff).contains("-line-260")
        assertThat(diff).contains("+line-260-edited")
        assertThat(diff).doesNotContain(" line-100")
        assertThat(diff).doesNotContain("omitted")
    }

    @Test
    fun `unifiedDiff reports trailing newline or line-ending-only differences`() {
        val diff =
            CheckApiCurrentTask.unifiedDiff(
                oldLabel = "a",
                newLabel = "b",
                oldLines = listOf("line1"),
                newLines = listOf("line1"),
            )
        assertThat(diff).contains("line endings or trailing newline differ")
    }

    @Test
    fun `unifiedDiff uses standard zero-count hunk headers for pure additions and deletions`() {
        val added =
            CheckApiCurrentTask.unifiedDiff(
                oldLabel = "old",
                newLabel = "new",
                oldLines = emptyList(),
                newLines = listOf("a", "b"),
            )
        assertThat(added).contains("@@ -0,0 +1,2 @@")
        assertThat(added).contains("+a\n+b")

        val deleted =
            CheckApiCurrentTask.unifiedDiff(
                oldLabel = "old",
                newLabel = "new",
                oldLines = listOf("a", "b"),
                newLines = emptyList(),
            )
        assertThat(deleted).contains("@@ -1,2 +0,0 @@")
        assertThat(deleted).contains("-a\n-b")
    }

    @Test
    fun `unifiedDiff truncates output exceeding maximum diff lines and handles LCS window fallback`() {
        val count = CheckApiCurrentTask.MAX_DIFF_OUTPUT_LINES + 50
        val oldLines = (1..count).map { "old-$it" }
        val newLines = (1..count).map { "new-$it" }

        val diff =
            CheckApiCurrentTask.unifiedDiff(
                oldLabel = "old",
                newLabel = "new",
                oldLines = oldLines,
                newLines = newLines,
            )
        assertThat(diff).contains("more diff lines omitted")

        // Exceed MAX_LCS_WINDOW to exercise the non-LCS fallback path without quadratic memory.
        val largeCount = CheckApiCurrentTask.MAX_LCS_WINDOW + 10
        val largeOld = (1..largeCount).map { "old-$it" }
        val largeNew = (1..largeCount).map { "new-$it" }
        val largeDiff =
            CheckApiCurrentTask.unifiedDiff(
                oldLabel = "old",
                newLabel = "new",
                oldLines = largeOld,
                newLines = largeNew,
            )
        assertThat(largeDiff).contains("-old-1")
        assertThat(largeDiff).contains("more diff lines omitted")
    }
}
