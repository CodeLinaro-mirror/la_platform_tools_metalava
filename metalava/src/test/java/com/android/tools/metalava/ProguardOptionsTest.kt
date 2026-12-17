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

package com.android.tools.metalava

import com.android.tools.metalava.cli.common.BaseOptionGroupTest
import com.google.common.truth.Truth.assertThat
import org.junit.Test

val PROGUARD_OPTIONS_HELP =
    """
ProGuard:

  Options controlling the generation of ProGuard keep files.

  --proguard <file>                          Write a ProGuard keep file for the API.
  --proguard-format [1|2]                    The format version to use when writing a ProGuard keep file.

                                             1 (default) - Legacy ProGuard keep-file format.

                                             2 - Bytecode-accurate ProGuard keep-file format.
    """
        .trimIndent()

class ProguardOptionsTest :
    BaseOptionGroupTest<ProguardOptions>(
        PROGUARD_OPTIONS_HELP,
    ) {
    override fun createOptions() = ProguardOptions()

    @Test
    fun `Test default --proguard-format`() {
        runTest { assertThat(options.proguardFormat).isEqualTo(ProguardFormat.FORMAT_1) }
    }

    @Test
    fun `Test --proguard-format 1`() {
        runTest(ARG_PROGUARD_FORMAT, "1") {
            assertThat(options.proguardFormat).isEqualTo(ProguardFormat.FORMAT_1)
        }
    }

    @Test
    fun `Test --proguard-format 2`() {
        runTest(ARG_PROGUARD_FORMAT, "2") {
            assertThat(options.proguardFormat).isEqualTo(ProguardFormat.FORMAT_2)
        }
    }

    @Test
    fun `Test invalid --proguard-format`() {
        runTest(ARG_PROGUARD_FORMAT, "3") {
            assertThat(stderr)
                .isEqualTo(
                    """
                        Invalid value for "--proguard-format": invalid choice: 3. (choose from 1, 2)
                    """
                        .trimIndent()
                )
        }
    }
}
