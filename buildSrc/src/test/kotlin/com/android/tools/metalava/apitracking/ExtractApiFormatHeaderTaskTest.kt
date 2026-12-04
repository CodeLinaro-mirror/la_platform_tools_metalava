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

package com.android.tools.metalava.apitracking

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** Unit tests for [ExtractApiFormatHeaderTask.extractHeader]. */
class ExtractApiFormatHeaderTaskTest {

    @Test
    fun `extractHeader returns empty string for empty or blank inputs`() {
        assertThat(ExtractApiFormatHeaderTask.extractHeader(emptySequence())).isEqualTo("")
        assertThat(ExtractApiFormatHeaderTask.extractHeader(sequenceOf("", "   ", "\t")))
            .isEqualTo("")
    }

    @Test
    fun `extractHeader captures signature format line and property lines only`() {
        val v1 =
            sequenceOf(
                "// Signature format: 6.0",
                "// - kotlin-name-type-order=yes",
                "// - include-default-parameter-values=yes",
                "package pkg {",
                "  public class Foo {",
                "  }",
                "}",
            )
        val v2 =
            sequenceOf(
                "// Signature format: 6.0",
                "// - kotlin-name-type-order=yes",
                "// - include-default-parameter-values=yes",
                "package pkg {",
                "  public class Bar {",
                "    method public void added();",
                "  }",
                "}",
            )

        val expected =
            "// Signature format: 6.0\n" +
                "// - kotlin-name-type-order=yes\n" +
                "// - include-default-parameter-values=yes\n"
        assertThat(ExtractApiFormatHeaderTask.extractHeader(v1)).isEqualTo(expected)
        assertThat(ExtractApiFormatHeaderTask.extractHeader(v2)).isEqualTo(expected)
    }

    @Test
    fun `extractHeader preserves corrupted headers including leading blank lines before a header`() {
        assertThat(ExtractApiFormatHeaderTask.extractHeader(sequenceOf("corrupted header", "rest")))
            .isEqualTo("corrupted header\n")
        assertThat(
                ExtractApiFormatHeaderTask.extractHeader(
                    sequenceOf("", "   ", "package legacy {", "}")
                )
            )
            .isEqualTo("\npackage legacy {\n")

        val blankBeforeHeader =
            ExtractApiFormatHeaderTask.extractHeader(
                sequenceOf("", "// Signature format: 6.0", "// - kotlin-name-type-order=yes")
            )
        assertThat(blankBeforeHeader).isEqualTo("\n// Signature format: 6.0\n")
    }
}
