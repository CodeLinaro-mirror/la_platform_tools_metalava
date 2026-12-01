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

package com.android.tools.metalava.model.source

import androidx.tracing.Tracer
import com.android.tools.metalava.model.Codebase
import com.android.tools.metalava.model.ModelOptions
import com.android.tools.metalava.reporter.RecordingReporter
import com.android.tools.metalava.reporter.Reporter
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Test

class EnvironmentTest {
    private object DummyEnvironmentManager : EnvironmentManager {
        override fun createEnvironment(
            sourceSet: SourceSet,
            classPath: List<File>,
            projectDescription: File?,
            javaLanguageLevel: String,
            kotlinLanguageLevel: String,
            modelOptions: ModelOptions,
            jdkHome: File?,
            reporter: Reporter,
            tracer: Tracer,
        ): Environment = error("unused")

        override fun close() {}
    }

    private fun createEnvironment(javaLanguageLevel: String): Environment =
        object :
            AbstractEnvironment<DummyEnvironmentManager>(
                environmentManager = DummyEnvironmentManager,
                rawSourceSet = SourceSet.empty(),
                rawClassPath = emptyList(),
                projectDescription = null,
                javaLanguageLevel = javaLanguageLevel,
                kotlinLanguageLevel = DEFAULT_KOTLIN_LANGUAGE_LEVEL,
                jdkHome = null,
                reporter = RecordingReporter(),
                tracer = Tracer.getStubTracer(),
            ) {
            override fun createSourceParser(codebaseConfig: Codebase.Config): SourceParser =
                error("unused")
        }

    @Test
    fun `supportsMarkdownDocComments requires Java 23 or later`() {
        for (level in listOf("1.7", "1.8", "8", "17", "21", "22", "22-preview", "JDK_22")) {
            assertFalse(
                createEnvironment(level).supportsMarkdownDocComments,
                "Expected $level not to support Markdown doc comments",
            )
        }
        for (level in listOf("23", "23-preview", "JDK_23", "JDK_23_PREVIEW", "24", "25", "JDK_X")) {
            assertTrue(
                createEnvironment(level).supportsMarkdownDocComments,
                "Expected $level to support Markdown doc comments",
            )
        }
    }

    @Test
    fun `parseJavaFeatureVersion parses legacy and modern formats`() {
        assertEquals(7, parseJavaFeatureVersion("1.7"))
        assertEquals(8, parseJavaFeatureVersion("1.8"))
        assertEquals(8, parseJavaFeatureVersion("1.8.0_292"))
        assertEquals(8, parseJavaFeatureVersion("8"))
        assertEquals(8, parseJavaFeatureVersion("JDK_1_8"))
        assertEquals(9, parseJavaFeatureVersion("1.9"))
        assertEquals(11, parseJavaFeatureVersion("11"))
        assertEquals(17, parseJavaFeatureVersion("17"))
        assertEquals(17, parseJavaFeatureVersion("17.0"))
        assertEquals(21, parseJavaFeatureVersion("21"))
        assertEquals(21, parseJavaFeatureVersion("21.0.2"))
        assertEquals(22, parseJavaFeatureVersion("22"))
        assertEquals(22, parseJavaFeatureVersion("22-preview"))
        assertEquals(23, parseJavaFeatureVersion("23"))
        assertEquals(23, parseJavaFeatureVersion("23-preview"))
        assertEquals(23, parseJavaFeatureVersion("23-ea"))
        assertEquals(23, parseJavaFeatureVersion("23-internal"))
        assertEquals(23, parseJavaFeatureVersion("23.1"))
        assertEquals(23, parseJavaFeatureVersion("JDK_23"))
        assertEquals(23, parseJavaFeatureVersion("JDK_23_PREVIEW"))
        assertEquals(25, parseJavaFeatureVersion("25"))
        assertEquals(Int.MAX_VALUE, parseJavaFeatureVersion("JDK_X"))
        assertEquals(Int.MAX_VALUE, parseJavaFeatureVersion("X"))
    }

    @Test
    fun `parseJavaFeatureVersion rejects invalid language levels`() {
        for (invalid in
            listOf("", " ", "abc", "0", "-1", "+23", "1.", "1.0", "1.23", "23.x", "JDK_")) {
            val error = assertFailsWith<IllegalStateException> { parseJavaFeatureVersion(invalid) }
            assertEquals("$invalid is not a valid or supported Java language level", error.message)
        }
    }
}
