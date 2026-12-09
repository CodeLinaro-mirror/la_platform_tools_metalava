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

package com.android.tools.metalava.model.text

import com.android.tools.metalava.api.model.InternalMetalavaModelApi
import com.android.tools.metalava.api.signature.SignatureInput
import com.android.tools.metalava.api.signature.SignatureParseOptions
import com.android.tools.metalava.model.Codebase
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotSame
import org.junit.Test

/**
 * Unit tests verifying per-parse state isolation and preconditions in
 * [TextSignatureReaderProvider].
 */
@OptIn(InternalMetalavaModelApi::class)
class TextSignatureReaderProviderTest {

    @Test
    fun `parse rejects empty inputs directly`() {
        val provider = TextSignatureReaderProvider()
        val ex =
            assertFailsWith<IllegalArgumentException> {
                provider.parse(emptyList(), SignatureParseOptions.DEFAULT)
            }
        assertEquals("inputs must not be empty", ex.message)
    }

    @Test
    fun `parse allocates distinct AnnotationManager per call with default options`() {
        val signatureText =
            """
                // Signature format: 2.0
                package test.pkg {
                  @test.pkg.MyAnno public class Foo {
                    ctor public Foo();
                  }
                }
            """
                .trimIndent()

        val provider = TextSignatureReaderProvider()
        val codebase1 =
            provider.parse(
                listOf(SignatureInput.fromText("a.txt", signatureText)),
                SignatureParseOptions.DEFAULT,
            ) as Codebase
        val codebase2 =
            provider.parse(
                listOf(SignatureInput.fromText("b.txt", signatureText)),
                SignatureParseOptions.DEFAULT,
            ) as Codebase

        assertNotSame(codebase1.annotationManager, codebase2.annotationManager)
    }

    @Test
    fun `ApiFile parseApi allocates distinct AnnotationManager per call with default config`() {
        val signatureText =
            """
                // Signature format: 2.0
                package test.pkg {
                  @test.pkg.MyAnno public class Foo {
                    ctor public Foo();
                  }
                }
            """
                .trimIndent()

        val codebase1 = ApiFile.parseApi(listOf(SignatureFile.fromText("a.txt", signatureText)))
        val codebase2 = ApiFile.parseApi(listOf(SignatureFile.fromText("b.txt", signatureText)))

        assertNotSame(codebase1.annotationManager, codebase2.annotationManager)
    }
}
