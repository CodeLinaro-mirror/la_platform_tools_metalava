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

import androidx.tracing.Tracer
import com.android.tools.metalava.testing.BaseTemporaryFolderOwner
import com.github.ajalt.clikt.core.CoreNoOpCliktCommand
import com.github.ajalt.clikt.core.context
import com.github.ajalt.clikt.core.subcommands
import com.github.ajalt.clikt.parameters.groups.OptionGroup
import com.github.ajalt.clikt.parameters.groups.provideDelegate
import org.junit.Assert
import org.junit.Test

/** Base class for tests of [OptionGroup] classes. */
abstract class BaseOptionGroupTest<O : OptionGroup>(
    private val expectedHelp: String,
) : BaseTemporaryFolderOwner() {

    protected abstract fun createOptions(): O

    /**
     * Run a test on the [OptionGroup] of type [O].
     *
     * Generally this will use the [OptionGroup] created by [createOptions] but that can be
     * overridden for a test by providing an [optionGroup] parameter directly.
     *
     * @param args the arguments to pass to Clikt to parse.
     * @param optionGroup the [OptionGroup] implementation to use, if `null` then this will use
     *   [createOptions] to create a new one.
     */
    protected fun runTest(
        vararg args: String,
        optionGroup: O? = null,
        test: Result<O>.() -> Unit,
    ) {
        val testFactory = { optionGroup ?: createOptions() }
        val command = MockCommand(testFactory)
        val (executionEnvironment, stdout, stderr) = ExecutionEnvironment.forTest()
        val rootCommand = MetalavaCommand(executionEnvironment, null, Tracer.getStubTracer())
        rootCommand.subcommands(command)
        rootCommand.process(arrayOf("mock") + args)
        val result =
            Result(
                options = command.options,
                stdout = removeBoilerplate(stdout.toString()),
                stderr = removeBoilerplate(stderr.toString()),
            )
        result.test()
    }

    /** Remove various different forms of boilerplate text. */
    private fun removeBoilerplate(out: String) =
        out.trim()
            .removePrefix("Aborting: ")
            .removePrefix("Usage: metalava mock [options]")
            .trim()
            .removePrefix("Error: ")

    data class Result<O : OptionGroup>(
        val options: O,
        val stdout: String,
        val stderr: String,
    )

    @Test
    fun `Test help`() {
        runTest("--help") {
            val trimmedOut =
                stdout.removePrefix(
                    """
                        Options:
                          --help                                     Show this message and exit


                    """
                        .trimIndent()
                )
            Assert.assertEquals(expectedHelp, trimmedOut)
        }
    }
}

/**
 * A [CoreNoOpCliktCommand] that is used to parse test arguments and initialize the [OptionGroup]
 * being tested.
 *
 * @param O the type of [OptionGroup] being tested.
 * @param factory a factory for creating the [OptionGroup] to be tested.
 */
private class MockCommand<O : OptionGroup>(factory: () -> O) : CoreNoOpCliktCommand() {
    val options by factory()

    init {
        context {
            localization = MetalavaLocalization()
            helpFormatter = { context ->
                MetalavaHelpFormatter(::plainTerminal, context.localization)
            }
            helpOptionNames = setOf("--help")
        }
    }
}
