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

package com.android.tools.metalava.cli.common

import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.core.CoreCliktCommand

// Temporary compatibility layer for incremental Clikt 3 -> Clikt 5 migration.
// TODO(b/593758618): Inline and remove once Metalava, Android, and Google3 are all on Clikt 5.

/**
 * Alias for Clikt's concrete command base class (`CliktCommand` in Clikt 3, `CoreCliktCommand` in
 * Clikt 5).
 */
typealias MetalavaCliktCommand = CoreCliktCommand

/**
 * Temporary base class bridging Clikt 3's `CliktCommand` constructor parameters to Clikt 5's
 * [CoreCliktCommand] overridable methods and properties.
 */
abstract class CompatCliktCommand(
    help: String = "",
    epilog: String = "",
    name: String? = null,
    override val invokeWithoutSubcommand: Boolean = false,
    override val printHelpOnEmptyArgs: Boolean = false,
    override val helpTags: Map<String, String> = emptyMap(),
    override val autoCompleteEnvvar: String? = "",
    override val allowMultipleSubcommands: Boolean = false,
    override val treatUnknownOptionsAsArgs: Boolean = false,
    override val hiddenFromHelp: Boolean = false,
) : CoreCliktCommand(name = name) {
    private val commandHelpText: String = help
    private val commandHelpEpilogText: String = epilog

    override fun help(context: Context): String = commandHelpText

    override fun helpEpilog(context: Context): String = commandHelpEpilogText
}
