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

package com.android.tools.metalava.model.psi

import com.android.tools.metalava.model.provider.InputFormat
import com.android.tools.metalava.model.source.doc.DocCommentFormat
import com.android.tools.metalava.model.testing.SupportedInputFormats
import com.android.tools.metalava.model.testsuite.BaseModelTest
import com.android.tools.metalava.testing.java
import com.android.tools.metalava.testing.kotlin
import com.intellij.psi.PsiJavaFile
import kotlin.test.assertEquals
import kotlin.test.assertIs
import org.jetbrains.uast.UClass
import org.jetbrains.uast.UastFacade
import org.junit.Test

class PsiSourceCommentTest : BaseModelTest() {
    @SupportedInputFormats(InputFormat.KOTLIN)
    @Test
    fun `trailing block doc comment does not overwrite Kotlin UElement leading KDoc`() {
        runSourceCodebaseTest(
            kotlin(
                """
                    /** Leading class doc. */
                    class Foo /** Trailing class comment. */ {
                        /** Leading method doc. */
                        fun bar() /** Trailing method comment. */ {}
                    }
                """
            )
        ) {
            val classItem = codebase.assertClass("Foo")
            classItem.assertPrintedDocumentation(expectedOutput = "/** Leading class doc. */")
            classItem
                .assertMethod("bar", emptyList())
                .assertPrintedDocumentation(expectedOutput = "/** Leading method doc. */")
        }
    }

    @SupportedInputFormats(InputFormat.JAVA)
    @Test
    fun `trailing block doc comment does not overwrite Java UElement leading doc comment`() {
        runSourceCodebaseTest(
            inputSet(
                java(
                    """
                        /** Leading Javadoc. */
                        public class Bar /** Trailing comment. */ {}
                    """
                ),
                java(
                    """
                        /// Leading Markdown doc.
                        public class Foo /** Trailing comment. */ {}
                    """
                ),
            ),
            testFixture = TestFixture(javaLanguageLevel = "23"),
        ) {
            val barItem = codebase.assertClass("Bar")
            val barFile = assertIs<PsiJavaFile>(assertIs<PsiSourceFile>(barItem.sourceFile).file)
            val barUClass =
                assertIs<UClass>(
                    UastFacade.convertElementWithParent(
                        barFile.classes.single(),
                        UClass::class.java
                    )
                )
            for (allow in listOf(true, false)) {
                val comment = PsiSourceComment(barUClass, allowMarkdownComments = allow)
                assertEquals(DocCommentFormat.JAVADOC, comment.format)
                assertEquals("/** Leading Javadoc. */", comment.text)
            }

            val fooItem = codebase.assertClass("Foo")
            val fooFile = assertIs<PsiJavaFile>(assertIs<PsiSourceFile>(fooItem.sourceFile).file)
            val fooUClass =
                assertIs<UClass>(
                    UastFacade.convertElementWithParent(
                        fooFile.classes.single(),
                        UClass::class.java
                    )
                )
            val comment = PsiSourceComment(fooUClass, allowMarkdownComments = true)
            assertEquals(DocCommentFormat.MARKDOWN, comment.format)
            assertEquals("/// Leading Markdown doc.", comment.text)

            val java21Comment = PsiSourceComment(fooUClass, allowMarkdownComments = false)
            assertEquals(DocCommentFormat.JAVADOC, java21Comment.format)
            assertEquals("", java21Comment.text)
        }
    }
}
