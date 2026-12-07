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

package com.android.tools.metalava.cli.help

import com.android.tools.metalava.cli.common.MetalavaHelpFormatter
import com.android.tools.metalava.cli.common.renderMarkdownToTerminal
import com.android.tools.metalava.cli.common.stdout
import com.android.tools.metalava.cli.common.terminal
import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.core.CoreCliktCommand
import com.github.ajalt.clikt.core.context

/**
 * A help sub-command whose CommonMark help text is computed lazily from its [Context] when
 * rendered.
 *
 * @param name the sub-command name.
 * @param helpProvider returns the CommonMark help text for the given [Context].
 */
class SimpleHelpCommand(
    name: String,
    private val helpProvider: (Context) -> String,
) : CoreCliktCommand(name = name) {

    /** Creates a [SimpleHelpCommand] with static CommonMark [help] text. */
    constructor(name: String, help: String) : this(name = name, helpProvider = { help })

    override fun help(context: Context): String = helpProvider(context)

    init {
        context {
            helpFormatter = { context ->
                object :
                    MetalavaHelpFormatter(
                        terminalSupplier = this@SimpleHelpCommand::terminal,
                        localization = context.localization,
                    ) {
                    override fun StringBuilder.addProlog(prolog: String) {
                        if (prolog.isNotEmpty()) {
                            append("\n\n")
                            append(
                                renderMarkdownToTerminal(
                                    markdown = prolog,
                                    terminal = terminal,
                                    width = lineWidth,
                                    initialIndent = "  ",
                                    subsequentIndent = "  ",
                                )
                            )
                        }
                    }
                }
            }

            // Help options make no sense on a help command.
            helpOptionNames = emptySet()
        }
    }

    override fun run() {
        stdout.println(getFormattedHelp().orEmpty())
    }
}
