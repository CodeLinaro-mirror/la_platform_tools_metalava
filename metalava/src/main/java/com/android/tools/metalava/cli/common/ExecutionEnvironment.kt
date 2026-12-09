/*
 * Copyright (C) 2024 The Android Open Source Project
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

import com.android.tools.metalava.model.source.SourceModelProvider
import com.android.tools.metalava.reporter.DefaultReporterEnvironment
import com.android.tools.metalava.reporter.ReporterEnvironment
import java.io.InputStream
import java.io.OutputStreamWriter
import java.io.PrintWriter
import java.io.StringWriter

/**
 * Encapsulates information provided by the execution environment.
 *
 * This supports three environments:
 * 1. The standard command line application.
 * 2. The [java.util.spi.ToolProvider] SPI.
 * 3. Tests.
 */
data class ExecutionEnvironment(
    val stdout: PrintWriter = PrintWriter(OutputStreamWriter(System.out)),
    val stderr: PrintWriter = PrintWriter(OutputStreamWriter(System.err)),
    val stdin: InputStream = System.`in`,
    val reporterEnvironment: ReporterEnvironment =
        DefaultReporterEnvironment(
            stdout = stdout,
            stderr = stderr,
        ),
    val testEnvironment: TestEnvironment? = null,
    private val underTest: Boolean = false,
) {
    /** Whether metalava is being invoked as part of an Android platform build */
    fun isBuildingAndroid() = System.getenv("ANDROID_BUILD_TOP") != null && !isUnderTest()

    /** Whether to suppress dumping of information to stderr by a [SourceModelProvider]. */
    fun disableStderrDumping(): Boolean {
        return !javaClass.desiredAssertionStatus() && !isUnderTest()
    }

    /** Whether metalava is running unit tests */
    fun isUnderTest() = underTest || testEnvironment != null

    companion object {
        /** Get an [ExecutionEnvironment] suitable for use by tests. */
        fun forTest(stdin: String = ""): Triple<ExecutionEnvironment, StringWriter, StringWriter> {
            val stdoutString = StringWriter()
            val stderrString = StringWriter()
            val stdout = PrintWriter(stdoutString)
            val stderr = PrintWriter(stderrString)
            return Triple(
                ExecutionEnvironment(
                    stdout = stdout,
                    stderr = stderr,
                    stdin = stdin.byteInputStream(),
                    underTest = true,
                ),
                stdoutString,
                stderrString,
            )
        }
    }
}
