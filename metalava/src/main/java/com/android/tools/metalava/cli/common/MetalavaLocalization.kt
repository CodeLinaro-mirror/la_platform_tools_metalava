/*
 * Copyright (C) 2023 The Android Open Source Project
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

package com.android.tools.metalava.cli.common

import com.github.ajalt.clikt.output.Localization

/**
 * Metalava specific localizations of various help and error messages.
 *
 * Also preserves the legacy Clikt 3 error message wording, capitalization, quoting, section titles,
 * and metavars across the Clikt 5 upgrade so CLI diagnostics and help output remain stable.
 */
open class MetalavaLocalization : Localization {

    override fun badParameter(): String = "Invalid value"

    override fun badParameterWithMessage(message: String): String = "Invalid value: $message"

    override fun badParameterWithParam(paramName: String): String =
        "Invalid value for \"$paramName\""

    override fun badParameterWithMessageAndParam(paramName: String, message: String): String =
        "Invalid value for \"$paramName\": $message"

    override fun missingOption(paramName: String): String = "Missing option \"$paramName\""

    override fun missingArgument(paramName: String): String = "Missing argument \"$paramName\""

    override fun noSuchSubcommand(name: String, possibilities: List<String>): String =
        "no such subcommand: \"$name\"" +
            when (possibilities.size) {
                0 -> ""
                1 -> ". Did you mean \"${possibilities[0]}\"?"
                else ->
                    possibilities.joinToString(prefix = ". (Possible subcommands: ", postfix = ")")
            }

    override fun noSuchOption(name: String, possibilities: List<String>): String =
        "no such option: \"$name\"" +
            when (possibilities.size) {
                0 -> ""
                1 -> ". Did you mean \"${possibilities[0]}\"?"
                else -> possibilities.joinToString(prefix = ". (Possible options: ", postfix = ")")
            }

    override fun noSuchOptionWithSubCommandPossibility(name: String, subcommand: String): String =
        "no such option: \"$name\". hint: \"$subcommand\" has an option \"$name\""

    override fun extraArgumentOne(name: String): String = "Got unexpected extra argument $name"

    override fun extraArgumentMany(name: String, count: Int): String =
        "Got unexpected extra arguments $name"

    override fun invalidFlagValueInFile(name: String): String =
        "Invalid flag value in file for option $name"

    override fun requiredMutexOption(options: String): String = "Must provide one of $options"

    override fun pathTypeFile(): String = "File"

    override fun pathTypeDirectory(): String = "Directory"

    override fun pathTypeOther(): String = "Path"

    override fun defaultMetavar(): String = "VALUE"

    override fun stringMetavar(): String = "TEXT"

    override fun floatMetavar(): String = "FLOAT"

    override fun intMetavar(): String = "INT"

    override fun pathMetavar(): String {
        return "<file>"
    }

    override fun fileMetavar(): String = "FILE"

    override fun optionsTitle(): String = "Options:"

    override fun argumentsTitle(): String = "Arguments:"

    override fun commandsTitle(): String {
        return "Sub-commands:"
    }

    override fun optionsMetavar(): String {
        return "[options]"
    }

    override fun commandMetavar(): String {
        return "<sub-command>? ..."
    }
}
