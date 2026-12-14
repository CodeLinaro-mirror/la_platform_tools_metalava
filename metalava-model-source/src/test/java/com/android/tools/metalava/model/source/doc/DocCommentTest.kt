/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.tools.metalava.model.source.doc

import com.android.tools.metalava.model.api.flags.ApiFlagAction
import com.android.tools.metalava.model.api.flags.FlagState
import com.android.tools.metalava.model.doc.DocCommentOutputFormat
import com.android.tools.metalava.model.source.javadoc.ExtractorResult
import com.android.tools.metalava.model.source.javadoc.InvalidBlockUseVisitor
import com.android.tools.metalava.model.source.javadoc.JavadocContent
import com.android.tools.metalava.model.source.javadoc.JavadocText
import com.android.tools.metalava.model.source.javadoc.toOptionalJavadocContent
import java.io.PrintWriter
import java.io.StringWriter
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import org.junit.Test

class DocCommentTest : BaseDocCommentTest() {
    /** Add a block tag section for [tagTypeName] containing [text]. */
    private fun DocComment.addBlockTagSection(tagTypeName: String, text: String): DocComment {
        return addBlockTagSection(tagTypeName, text.toOptionalJavadocContent())
    }

    @Test
    fun `Test removeBlockTagSections`() {
        var (docComment, _) =
            createTestDocCommentAndContext(
                """
                    /**
                     * Some text.
                     * @singleLine single line tag.
                     * @multipleLine a block tag
                     * that is spread across multiple lines.
                     * @singleLine another single line tag.
                     */
                """
            )

        checkPrintOutput(
            docComment,
            expectedPrintOutput =
                """
                    /**
                     * Some text.
                     *
                     * @multipleLine a block tag
                     * that is spread across multiple lines.
                     * @singleLine single line tag.
                     * @singleLine another single line tag.
                     */
                """,
            message = "before mutations"
        )

        val countBeforeRemoval = docComment.blockTagSections.size
        assertEquals(3, countBeforeRemoval, message = "count before removal")

        // Try and remove a block tag that is not present. Verify that it does not change the size
        // of block tags.
        docComment = docComment.removeBlockTagSections { it.tagType.name == "unknown" }
        assertEquals(
            countBeforeRemoval,
            docComment.blockTagSections.size,
            message = "remove unknown"
        )

        // Remove all singleLine block tag sections. Verify that it removes 2 block tags.
        docComment = docComment.removeBlockTagSections { it.tagType.name == "singleLine" }
        assertEquals(
            countBeforeRemoval - 2,
            docComment.blockTagSections.size,
            message = "remove singleLine"
        )

        // Make sure that the removal is reflected in the printed output.
        checkPrintOutput(
            docComment,
            expectedPrintOutput =
                """
                    /**
                     * Some text.
                     *
                     * @multipleLine a block tag
                     * that is spread across multiple lines.
                     */
                """,
            message = "after remove @singleLine block tag sections"
        )

        // Remove all block tag sections. Verify that there are none left.
        docComment = docComment.removeBlockTagSections { true }
        assertEquals(0, docComment.blockTagSections.size, message = "remove all")

        // Make sure that the removal is reflected in the printed output.
        checkPrintOutput(
            docComment,
            expectedPrintOutput =
                """
                    /** Some text. */
                """,
            message = "after remove all block tag sections"
        )
    }

    @Test
    fun `Test addBlockTagSection`() {
        var (docComment, _) =
            createTestDocCommentAndContext(
                """
                    /**
                     * Some text.
                     */
                """
            )

        docComment = docComment.addBlockTagSection("custom", "a custom block tag")

        checkPrintOutput(
            docComment,
            expectedPrintOutput =
                """
                    /**
                     * Some text.
                     * @custom a custom block tag
                     */
                """,
            message = "after adding custom tag"
        )

        docComment = docComment.addBlockTagSection("custom", "another custom block tag")

        checkPrintOutput(
            docComment,
            expectedPrintOutput =
                """
                    /**
                     * Some text.
                     *
                     * @custom a custom block tag
                     * @custom another custom block tag
                     */
                """,
            message = "after adding another custom tag"
        )
    }

    @Test
    fun `Test @deprecated section mutations use deprecatedSectionFlagState`() {
        val depFlag = FlagState.additionFlag("Flags.DEP_FLAG", ApiFlagAction.KEEP)

        // Case 1: `appendBlockTagDescription("deprecated", ...)` when no `@deprecated` exists yet.
        var (docComment1, context1) = createTestDocCommentAndContext("/** Some text. */")
        context1.deprecatedFlagState = depFlag
        docComment1 =
            docComment1
                .appendBlockTagDescription("deprecated", "Use {@link AppendedDepRef}.")
                .appendBlockTagDescription("custom", "See {@link AppendedCustomRef}.")
        docComment1.blockTagSections.forEach { it.description }

        assertEquals(
            listOf(
                "resolved.AppendedDepRef" to depFlag,
                "resolved.AppendedCustomRef" to FlagState.NONE,
            ),
            context1.checkedReferences,
        )

        // Case 2: `addBlockTagSection("deprecated", ...)` followed by `appendBlockTagDescription`.
        var (docComment2, context2) = createTestDocCommentAndContext("/** Some text. */")
        context2.deprecatedFlagState = depFlag
        docComment2 =
            docComment2
                .addBlockTagSection("deprecated", "Deprecated.")
                .appendBlockTagDescription("deprecated", "Use {@link AddedThenAppendedDepRef}.")
        docComment2.blockTagSections.forEach { it.description }

        assertEquals(
            listOf(
                "resolved.AddedThenAppendedDepRef" to depFlag,
            ),
            context2.checkedReferences,
        )
    }

    @Test
    fun `Test DocCommentOutputFormat print plumbing`() {
        val (docComment, _) = createTestDocCommentAndContext("/** Simple Javadoc comment. */")

        fun render(format: DocCommentOutputFormat): String {
            val sw = StringWriter()
            PrintWriter(sw).use { writer -> docComment.print(writer, format) }
            return sw.toString().trim()
        }

        assertEquals("/** Simple Javadoc comment. */", render(DocCommentOutputFormat.HTML))
        assertEquals("/** Simple Javadoc comment. */", render(DocCommentOutputFormat.PRESERVE))
    }

    @Test
    fun `Test DefaultBlockTagSection uses PreExtractedContentSupplier without invoking content`() {
        val context = createDocContext("")
        var supplyCalls = 0
        val preExtracted =
            object : PreExtractedContentSupplier {
                override val content: JavadocContent
                    get() =
                        throw AssertionError(
                            "content should not be invoked for pre-extracted supplier"
                        )

                override val reporter: DocumentationIssueReporter
                    get() = context.reporter

                override fun supplyExtractedContent(tagType: TagType<*>): ExtractorResult {
                    supplyCalls++
                    assertEquals(TagTypes.PARAM, tagType)
                    return ExtractorResult(
                        tagData = ParamTagData("x", 0),
                        remainder = JavadocText("the parameter value"),
                    )
                }
            }

        val section = DefaultBlockTagSection(context, TagTypes.PARAM, preExtracted)
        assertEquals(ParamTagData("x", 0), section.tagData)
        assertEquals(JavadocText("the parameter value"), section.description)
        assertEquals(1, supplyCalls)

        val emptySupplier =
            object : PreExtractedContentSupplier {
                override val content: JavadocContent?
                    get() =
                        throw AssertionError(
                            "content should not be invoked for pre-extracted supplier"
                        )

                override val reporter: DocumentationIssueReporter
                    get() = context.reporter

                override fun supplyExtractedContent(tagType: TagType<*>): ExtractorResult? = null
            }
        val emptySection = DefaultBlockTagSection(context, TagTypes.PARAM, emptySupplier)
        assertEquals(null, emptySection.tagData)
        assertEquals(null, emptySection.description)
    }

    private fun createMarkdownDocComment(input: String): DocComment {
        val text = input.trimIndent()
        val context = createDocContext(text)
        val docComment =
            DocComment.createDocComment(
                context = context,
                text = text,
                reporter = context.reporter,
                format = DocCommentFormat.MARKDOWN,
            )
        docComment.description
        assertJavadocParserIssues("")
        return docComment
    }

    /** Render [docComment] in [outputFormat] with optional [JavaSummaryTruncationWorkaround]. */
    private fun printMarkdownDoc(
        docComment: DocComment,
        outputFormat: DocCommentOutputFormat,
        applyWorkaround: Boolean = false,
    ): String {
        val sw = StringWriter()
        val rewriter = if (applyWorkaround) JavaSummaryTruncationWorkaround.INSTANCE else null
        PrintWriter(sw).use { writer -> docComment.print(writer, outputFormat, rewriter) }
        return sw.toString().trimEnd('\n')
    }

    @Test
    fun `Test Markdown single paragraph with multi-line link or image title renders multi-line`() {
        val linkDoc =
            createMarkdownDocComment(
                """
                    /// [x](https://example.com "line1
                    /// line2")
                """
            )
        checkPrintOutput(
            linkDoc,
            expectedPrintOutput =
                """
                    /**
                     * <a href="https://example.com" title="line1
                     * line2">x</a>
                     */
                """,
            message = "multi-line link title",
        )

        val imageDoc =
            createMarkdownDocComment(
                """
                    /// ![alt](https://example.com/a.png "line1
                    /// line2")
                """
            )
        checkPrintOutput(
            imageDoc,
            expectedPrintOutput =
                """
                    /**
                     * <img src="https://example.com/a.png" alt="alt" title="line1
                     * line2" />
                     */
                """,
            message = "multi-line image title",
        )

        // Counterfactual: single-line title stays single-line, and `InvalidBlockUseVisitor` stays
        // scoped to visible text rather than link titles.
        val singleLineDoc =
            createMarkdownDocComment(
                """
                    /// [x](https://example.com "note @hide")
                """
            )
        checkPrintOutput(
            singleLineDoc,
            expectedPrintOutput =
                """/** <a href="https://example.com" title="note @hide">x</a> */""",
            message = "single-line link title",
        )
        assertFalse(singleLineDoc.check(InvalidBlockUseVisitor.INSTANCE))
    }

    @Test
    fun `Test JavaSummaryTruncationWorkaround skips PRESERVE patch when first e_g_ uses escape or entity`() {
        val escapedDot = createMarkdownDocComment("""/// See e\.g. foo and e.g. bar""")
        assertEquals(
            "/** See e.g.&nbsp;foo and e.g. bar */",
            printMarkdownDoc(escapedDot, DocCommentOutputFormat.HTML, applyWorkaround = true),
        )
        assertEquals(
            """/// See e\.g. foo and e.g. bar""",
            printMarkdownDoc(escapedDot, DocCommentOutputFormat.PRESERVE, applyWorkaround = true),
        )

        val entityDot = createMarkdownDocComment("/// See e&#46;g. foo and e.g. bar")
        assertEquals(
            "/** See e.g.&nbsp;foo and e.g. bar */",
            printMarkdownDoc(entityDot, DocCommentOutputFormat.HTML, applyWorkaround = true),
        )
        assertEquals(
            "/// See e&#46;g. foo and e.g. bar",
            printMarkdownDoc(entityDot, DocCommentOutputFormat.PRESERVE, applyWorkaround = true),
        )

        // Counterfactual: escapes or entities earlier in the same text node do not prevent patching
        // a verbatim first `e.g. `.
        val earlierEscape = createMarkdownDocComment("""/// See a \& b, e.g. foo""")
        assertEquals(
            "/** See a &amp; b, e.g.&nbsp;foo */",
            printMarkdownDoc(earlierEscape, DocCommentOutputFormat.HTML, applyWorkaround = true),
        )
        assertEquals(
            """/// See a \& b, e.g.&nbsp;foo""",
            printMarkdownDoc(
                earlierEscape,
                DocCommentOutputFormat.PRESERVE,
                applyWorkaround = true,
            ),
        )

        val earlierEntity = createMarkdownDocComment("/// See a &amp; b, e.g. foo")
        assertEquals(
            "/** See a &amp; b, e.g.&nbsp;foo */",
            printMarkdownDoc(earlierEntity, DocCommentOutputFormat.HTML, applyWorkaround = true),
        )
        assertEquals(
            "/// See a &amp; b, e.g.&nbsp;foo",
            printMarkdownDoc(
                earlierEntity,
                DocCommentOutputFormat.PRESERVE,
                applyWorkaround = true,
            ),
        )
    }

    @Test
    fun `Test Markdown append does not double period after labeled code reference link ending in period`() {
        val endsWithDot = createMarkdownDocComment("/// See [the docs.][Foo]")
        checkPrintOutput(
            endsWithDot.append("Requires permission."),
            expectedPrintOutput =
                """
                    /**
                     * See {@linkplain resolved.Foo the docs.}
                     * <br>
                     * Requires permission.
                     */
                """,
            message = "labeled ref ending in period",
        )

        val endsWithEmphasizedDot = createMarkdownDocComment("/// See [the *docs.*][Foo]")
        checkPrintOutput(
            endsWithEmphasizedDot.append("Requires permission."),
            expectedPrintOutput =
                """
                    /**
                     * See {@linkplain resolved.Foo the <em>docs.</em>}
                     * <br>
                     * Requires permission.
                     */
                """,
            message = "labeled ref ending in emphasized period",
        )

        // Counterfactual: labeled ref without trailing period and unlabeled ref still get a period.
        val noDot = createMarkdownDocComment("/// See [the docs][Foo]")
        checkPrintOutput(
            noDot.append("Requires permission."),
            expectedPrintOutput =
                """
                    /**
                     * See {@linkplain resolved.Foo the docs}.
                     * <br>
                     * Requires permission.
                     */
                """,
            message = "labeled ref without trailing period",
        )

        val unlabeled = createMarkdownDocComment("/// See [Foo]")
        checkPrintOutput(
            unlabeled.append("Requires permission."),
            expectedPrintOutput =
                """
                    /**
                     * See {@link resolved.Foo Foo}.
                     * <br>
                     * Requires permission.
                     */
                """,
            message = "unlabeled ref",
        )
    }
}
