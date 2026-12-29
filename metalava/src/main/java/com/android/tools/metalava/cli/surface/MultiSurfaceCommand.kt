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

package com.android.tools.metalava.cli.surface

import com.android.tools.metalava.ConfigFileOptions
import com.android.tools.metalava.cli.common.MetalavaSubCommand
import com.android.tools.metalava.cli.common.SourceOptions
import com.android.tools.metalava.cli.common.executionEnvironment
import com.android.tools.metalava.cli.common.stdout
import com.android.tools.metalava.model.source.Environment
import com.android.tools.metalava.model.source.EnvironmentManager
import com.github.ajalt.clikt.core.findOrSetObject
import com.github.ajalt.clikt.core.registerJvmCloseable
import com.github.ajalt.clikt.parameters.groups.provideDelegate

/**
 * Command which is run before one or more [SingleSurfaceCommand]s in order to set up shared state
 * for processing multiple API surfaces.
 */
class MultiSurfaceCommand :
    MetalavaSubCommand(
        help =
            """
            Command that sets up state to run operations for multiple API surfaces.

            Should be run with one or more `single-surface` subcommands to process the API surfaces.
            """
                .trimIndent(),
        allowMultipleSubcommands = true,
    ) {
    private val configFileOptions by ConfigFileOptions()

    private val sourceOptions: SourceOptions by SourceOptions()

    /** Adds shared state to the context to be reused by [SingleSurfaceCommand]. */
    private val sharedOptions by findOrSetObject {
        SharedOptions(
            configFileOptions = configFileOptions,
            sourceOptions = sourceOptions,
            disableStderrDumping = executionEnvironment.disableStderrDumping(),
        )
    }

    override fun run() {
        stdout.println("The multi-surface command is currently experimental")

        // Ensure sharedOptions is registered in the context for SingleSurfaceCommands and close
        // its EnvironmentManager after all commands have run if it was initialized.
        currentContext.registerJvmCloseable(sharedOptions)
    }

    /** Holds state created by [MultiSurfaceCommand] which is reused by [SingleSurfaceCommand]. */
    internal class SharedOptions(
        val configFileOptions: ConfigFileOptions,
        val sourceOptions: SourceOptions,
        private val disableStderrDumping: Boolean,
    ) : AutoCloseable {
        /**
         * Lazily initialized [EnvironmentManager] to be used by [SingleSurfaceCommand]s.
         *
         * Created on first use via [getOrCreateEnvironment] so invocations that never execute a
         * [SingleSurfaceCommand] (such as sub-command parse or validation failures) do not resolve
         * a `SourceModelProvider` or allocate an [EnvironmentManager].
         */
        private var environmentManager: EnvironmentManager? = null

        private var environment: Environment? = null

        /**
         * Returns the cached [Environment], or creates and caches one using [factory] if not yet
         * initialized, lazily creating [environmentManager] first if needed.
         */
        fun getOrCreateEnvironment(factory: (EnvironmentManager) -> Environment): Environment {
            check(!isClosed) { "SharedOptions has already been closed" }
            val manager =
                environmentManager
                    ?: sourceOptions.sourceModelProvider
                        .createEnvironmentManager(disableStderrDumping = disableStderrDumping)
                        .also { environmentManager = it }
            return environment ?: factory(manager).also { environment = it }
        }

        /** Whether [close] has been called on this [SharedOptions]. */
        internal var isClosed: Boolean = false
            private set

        /** Closes [environmentManager] if it was initialized. */
        override fun close() {
            try {
                environmentManager?.close()
            } finally {
                environmentManager = null
                environment = null
                isClosed = true
            }
        }
    }
}
