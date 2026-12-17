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

import com.android.tools.metalava.cli.common.MetalavaOptionGroup
import com.android.tools.metalava.cli.common.enumOption
import com.android.tools.metalava.cli.common.newFile
import com.github.ajalt.clikt.parameters.options.option
import java.io.File

/** Used by Firebase, see b/116185431#comment15, not used by Android Platform or AndroidX */
const val ARG_PROGUARD = "--proguard"
const val ARG_PROGUARD_FORMAT = "--proguard-format"

/** The name of the group, can be used in help text to refer to the options in this group. */
const val PROGUARD_OPTIONS_GROUP = "ProGuard"

/** Supported ProGuard keep-file output formats. */
enum class ProguardFormat(
    /** The numeric CLI option value. */
    val optionValue: String,

    /** Help text describing this format version. */
    val help: String,

    /** Writer and filtering configuration for this format version. */
    val config: ProguardWriter.Config,
) {
    FORMAT_1(
        optionValue = "1",
        help = "Legacy ProGuard keep-file format.",
        config = ProguardWriter.Config.FORMAT_1,
    ),
    FORMAT_2(
        optionValue = "2",
        help = "Bytecode-accurate ProGuard keep-file format.",
        config = ProguardWriter.Config.FORMAT_2,
    ),
}

/** Options controlling the generation of ProGuard keep files. */
class ProguardOptions :
    MetalavaOptionGroup(
        PROGUARD_OPTIONS_GROUP,
        help = "Options controlling the generation of ProGuard keep files.",
    ) {
    /** ProGuard keep list file to write. */
    val proguardFile: File? by
        option(
                ARG_PROGUARD,
                metavar = "<file>",
                help = "Write a ProGuard keep file for the API.",
            )
            .newFile()

    /** The [ProguardFormat] controlling keep-rule generation behavior. */
    val proguardFormat: ProguardFormat by
        enumOption(
            ARG_PROGUARD_FORMAT,
            help = "The format version to use when writing a ProGuard keep file.",
            enumValueHelpGetter = { it.help },
            key = { it.optionValue },
            default = ProguardFormat.FORMAT_1,
        )
}
