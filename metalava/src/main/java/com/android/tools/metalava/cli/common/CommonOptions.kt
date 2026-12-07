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

import com.github.ajalt.clikt.core.Context
import com.github.ajalt.clikt.parameters.options.deprecated
import com.github.ajalt.clikt.parameters.options.flag
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.options.switch
import com.github.ajalt.clikt.parameters.options.transformAll

const val ARG_COLOR = "--color"
const val ARG_NO_COLOR = "--no-color"
const val ARG_NO_BANNER = "--no-banner"

const val ARG_REPEAT_ERRORS_MAX = "--repeat-errors-max"

/**
 * Options that are common to all metalava sub-commands.
 *
 * This extends [EarlyOptions] for a couple of reasons:
 * 1. [EarlyOptions] does not consume any arguments when parsing so, they need to be parsed again.
 * 2. The options in [EarlyOptions] need to be added to the help just as if they were part of this
 *    class.
 *
 * Extending [EarlyOptions] solves both of those issues.
 */
class CommonOptions(
    private val isUnderTest: Boolean = false,
) : EarlyOptions() {

    /**
     * Per-parse cache for [unsafeTerminal], keyed by [Context] identity so eager `--color` /
     * `--no-color` results survive Clikt 5's `OptionGroup.finalize` without leaking across nested
     * contexts (which share `Context.data`).
     */
    private var eagerTerminal: Pair<Context, Terminal>? = null

    /**
     * Whether output should use terminal capabilities.
     *
     * This is unsafe to use when generating the help as the help may be being generated in response
     * to a failure to parse these options in which case these options will not be set.
     *
     * This is only accessible for testing purposes, do not use this otherwise. Use [terminal]
     * instead.
     */
    internal val unsafeTerminal by
        option(
                "terminal",
                help =
                    """
                        Determine whether to use terminal capabilities to colorize and otherwise
                        style the output. (default: auto-detected for interactive terminals; honors
                        ${"$"}NO_COLOR and ${"$"}FORCE_COLOR)
                    """
                        .trimIndent(),

                // Mark eager so root `--color` / `--no-color` is finalized before a subcommand's
                // eager `--help` formats its help output.
                eager = true,
            )
            .switch(
                ARG_COLOR to stylingTerminal,
                ARG_NO_COLOR to plainTerminal,
            )
            .transformAll { values ->
                // Clikt 5's OptionGroup.finalize re-finalizes eager options with an empty
                // invocation list during finalizeCommand after finalizeEagerOptions already
                // processed them. Cache the eager result keyed by Context identity on this
                // CommonOptions instance so it is preserved within the same parse and cleared on
                // the next parse's fresh Context.
                val resolved = values.lastOrNull()
                if (resolved != null) {
                    eagerTerminal = context to resolved
                    resolved
                } else {
                    eagerTerminal?.takeIf { it.first === context }?.second
                }
            }

    /** A safe property for accessing the terminal. */
    val terminal by lazy {
        val configuredTerminal =
            try {
                unsafeTerminal
            } catch (e: IllegalStateException) {
                null
            }

        val colorOverride = configuredTerminal?.supportsStyling
        val env: (String) -> String? = if (isUnderTest) ({ null }) else System::getenv
        val interactive = !isUnderTest && System.console() != null
        detectTerminal(env = env, isInteractive = interactive, colorOverride = colorOverride)
    }

    @Suppress("unused")
    val noBanner by
        option(ARG_NO_BANNER, help = "A banner is never output so this has no effect")
            .flag(default = true)
            .deprecated(
                "WARNING: option `$ARG_NO_BANNER` is deprecated; it has no effect please remove",
                tagValue = "please remove"
            )
}
