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

package com.android.tools.metalava.model.turbine

import androidx.tracing.Tracer
import com.android.tools.metalava.model.ClassItem
import com.android.tools.metalava.model.Codebase
import com.android.tools.metalava.model.ModelOptions
import com.android.tools.metalava.model.source.SourceSet
import com.android.tools.metalava.model.source.doc.DocCommentFormat
import com.android.tools.metalava.reporter.FileLocation
import com.android.tools.metalava.reporter.RecordingReporter
import com.android.tools.metalava.testing.BaseTemporaryFolderOwner
import com.android.tools.metalava.testing.java
import com.google.turbine.diag.SourceFile
import com.google.turbine.model.TurbineJavadoc
import com.google.turbine.parse.Parser
import com.google.turbine.tree.Tree
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import org.junit.Test

class TurbineSourceCommentTest : BaseTemporaryFolderOwner() {
    private fun parseClass(
        sourceText: String,
        qualifiedName: String = "Foo",
        javaLanguageLevel: String = "23",
    ): ClassItem {
        val srcDir = temporaryFolder.newFolder()
        val file = java(sourceText).createFile(srcDir)
        val env =
            TurbineEnvironmentManager()
                .createEnvironment(
                    sourceSet = SourceSet(listOf(file), listOf(srcDir)),
                    classPath = emptyList(),
                    projectDescription = null,
                    javaLanguageLevel = javaLanguageLevel,
                    kotlinLanguageLevel = "2.0",
                    modelOptions = ModelOptions.empty,
                    jdkHome = null,
                    reporter = RecordingReporter(),
                    tracer = Tracer.getStubTracer(),
                )
        val codebase =
            assertNotNull(env.createSourceParser(Codebase.Config.NOOP).parseSources("test"))
        return assertNotNull(codebase.findClass(qualifiedName))
    }

    @Test
    fun `markdown comment format and text respect allowMarkdownComments`() {
        val sourceText =
            """
                /// Line 1.
                /// Line 2.
                public class Foo {}
            """
                .trimIndent()
        val classItem = parseClass(sourceText)
        val unit = Parser.parse(SourceFile("Foo.java", sourceText))
        val tyDecl = unit.decls().single() as Tree.TyDecl
        val turbineJavadoc = assertNotNull(tyDecl.javadoc())
        assertEquals(TurbineJavadoc.Kind.MARKDOWN, turbineJavadoc.kind())

        val enabled = TurbineSourceComment(classItem, turbineJavadoc, allowMarkdownComments = true)
        assertEquals(DocCommentFormat.MARKDOWN, enabled.format)
        assertEquals("/// Line 1.\n/// Line 2.", enabled.text)
        assertEquals(1, enabled.fileLocation.line)
        assertEquals(0, enabled.startOffset)

        val disabled =
            TurbineSourceComment(classItem, turbineJavadoc, allowMarkdownComments = false)
        assertEquals(DocCommentFormat.JAVADOC, disabled.format)
        assertEquals("", disabled.text)
        assertEquals(FileLocation.UNKNOWN, disabled.fileLocation)
        assertEquals(-1, disabled.startOffset)

        // End-to-end check: `TurbineUtils.itemDocumentationFactoryForDecl` treats ignored `///`
        // comments on Java < 23 as absent (`FileLocation.UNKNOWN`).
        val java21Class = parseClass(sourceText, javaLanguageLevel = "21")
        val java21Doc = assertNotNull(java21Class.documentation)
        assertNull(java21Doc.mainDescription)
        assertEquals(FileLocation.UNKNOWN, java21Doc.fileLocation)
    }

    @Test
    fun `traditional javadoc comment is unaffected by allowMarkdownComments`() {
        val sourceText =
            """
                /** Traditional doc. */
                public class Foo {}
            """
                .trimIndent()
        val classItem = parseClass(sourceText)
        val unit = Parser.parse(SourceFile("Foo.java", sourceText))
        val tyDecl = unit.decls().single() as Tree.TyDecl
        val turbineJavadoc = assertNotNull(tyDecl.javadoc())
        assertEquals(TurbineJavadoc.Kind.TRADITIONAL, turbineJavadoc.kind())

        for (allow in listOf(true, false)) {
            val comment =
                TurbineSourceComment(classItem, turbineJavadoc, allowMarkdownComments = allow)
            assertEquals(DocCommentFormat.JAVADOC, comment.format)
            assertEquals("/** Traditional doc. */", comment.text)
        }
    }

    @Test
    fun `markdown comment strips at most one trailing line terminator`() {
        val classItem = parseClass("public class Foo {}")
        val cases =
            listOf(
                "/// A\r\n/// B\r\n" to "/// A\r\n/// B",
                "/// A\n/// B\n" to "/// A\n/// B",
                "/// A\r/// B\r" to "/// A\r/// B",
                "/// A\n/// B" to "/// A\n/// B",
            )
        for ((raw, expected) in cases) {
            val turbineJavadoc = TurbineJavadoc.markdown(0, raw.length, SourceFile("Foo.java", raw))
            val enabled =
                TurbineSourceComment(classItem, turbineJavadoc, allowMarkdownComments = true)
            assertEquals(DocCommentFormat.MARKDOWN, enabled.format)
            assertEquals(expected, enabled.text)

            val disabled =
                TurbineSourceComment(classItem, turbineJavadoc, allowMarkdownComments = false)
            assertEquals(DocCommentFormat.JAVADOC, disabled.format)
            assertEquals("", disabled.text)
        }
    }
}
