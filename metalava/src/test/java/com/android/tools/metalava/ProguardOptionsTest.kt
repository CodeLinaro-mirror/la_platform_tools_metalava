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

val PROGUARD_OPTIONS_HELP =
    """
ProGuard:

  Options controlling the generation of ProGuard keep files.

  --proguard <file>                          Write a ProGuard keep file for the API.
    """
        .trimIndent()

class ProguardOptionsTest :
    BaseOptionGroupTest<ProguardOptions>(
        PROGUARD_OPTIONS_HELP,
    ) {
    override fun createOptions() = ProguardOptions()
}
