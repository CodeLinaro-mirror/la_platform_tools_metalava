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

package com.android.tools.metalava.model.source.markdown

import com.android.tools.metalava.model.source.doc.BaseDocCommentTest
import com.android.tools.metalava.model.source.doc.JavaSummaryTruncationWorkaround
import com.android.tools.metalava.model.source.doc.TestDocCommentContext
import java.io.PrintWriter
import java.io.StringWriter
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertSame
import org.junit.Test

/** Unit tests for [JavaSummaryTruncationWorkaround] rewriting [MarkdownContent]. */
class JavaSummaryTruncationWorkaroundMarkdownTest : BaseDocCommentTest() {
    private fun rewriteAndRender(rawMarkdown: String): Pair<String, String> {
        val raw = rawMarkdown.trimIndent()
        val norm = NormalizedMarkdownText.normalize(raw)
        val baseContext = createDocContext(raw)
        val context = TestDocCommentContext(reporter = baseContext.reporter)
        val normReporter = norm.wrapReporter(context.reporter)
        val content =
            CommonMarkParser.parseDocument(
                expandedMarkdown = ExpandedMarkdown.identity(norm.text, baseNormalizedOffset = 0),
                context = context,
                expandedReporter = normReporter,
            )
        val rewritten =
            assertIs<MarkdownContent>(JavaSummaryTruncationWorkaround.INSTANCE.rewrite(content))

        val htmlSw = StringWriter()
        PrintWriter(htmlSw).use { writer -> MarkdownHtmlPrinter(writer, context).print(rewritten) }

        val preserveSw = StringWriter()
        PrintWriter(preserveSw).use { writer ->
            MarkdownCommentPrinter(writer, context).printMarkdown(rewritten)
        }
        return htmlSw.toString() to preserveSw.toString().trimEnd('\n')
    }

    @Test
    fun `rewrites e_g_ in first prose sentence for HTML and PRESERVE without double escaping`() {
        val (html, preserve) = rewriteAndRender("/// Handles e.g. [Foo] values.")
        assertEquals("Handles e.g.&nbsp;{@link resolved.Foo Foo} values.", html)
        assertEquals("/// Handles e.g.&nbsp;[`Foo`][resolved.Foo] values.", preserve)
    }

    @Test
    fun `skips code spans, fenced code blocks, and sentences after the first period`() {
        val (html, preserve) = rewriteAndRender("/// See `e.g. a`. Then e.g. later.")
        assertEquals("See <code>e.g. a</code>. Then e.g. later.", html)
        assertEquals("/// See `e.g. a`. Then e.g. later.", preserve)

        val (blockHtml, blockPreserve) =
            rewriteAndRender(
                """
                    /// ```java
                    /// // e.g. inside code
                    /// ```
                """
            )
        assertEquals(
            "<pre><code class=\"language-java\">// e.g. inside code\n * </code></pre>",
            blockHtml,
        )
        assertEquals(
            """
                /// ```java
                /// // e.g. inside code
                /// ```
            """
                .trimIndent(),
            blockPreserve,
        )
    }

    @Test
    fun `skips PRESERVE patch when first e_g_ uses escape or entity while patching earlier escapes`() {
        val (escHtml, escPreserve) = rewriteAndRender("""/// See e\.g. foo and e.g. bar""")
        assertEquals("See e.g.&nbsp;foo and e.g. bar", escHtml)
        assertEquals("""/// See e\.g. foo and e.g. bar""", escPreserve)

        val (entHtml, entPreserve) = rewriteAndRender("/// See e&#46;g. foo and e.g. bar")
        assertEquals("See e.g.&nbsp;foo and e.g. bar", entHtml)
        assertEquals("/// See e&#46;g. foo and e.g. bar", entPreserve)

        // Counterfactual: earlier escape or entity in the same text node still patches verbatim
        // `e.g. `.
        val (earlierEscHtml, earlierEscPreserve) = rewriteAndRender("""/// See a \& b, e.g. foo""")
        assertEquals("See a &amp; b, e.g.&nbsp;foo", earlierEscHtml)
        assertEquals("""/// See a \& b, e.g.&nbsp;foo""", earlierEscPreserve)

        val (earlierEntHtml, earlierEntPreserve) = rewriteAndRender("/// See a &amp; b, e.g. foo")
        assertEquals("See a &amp; b, e.g.&nbsp;foo", earlierEntHtml)
        assertEquals("/// See a &amp; b, e.g.&nbsp;foo", earlierEntPreserve)
    }

    @Test
    fun `rewrite is idempotent and leaves original MarkdownContent unchanged when printed`() {
        val raw = "/// See e.g. today."
        val norm = NormalizedMarkdownText.normalize(raw)
        val context = TestDocCommentContext(reporter = createDocContext(raw).reporter)
        val original =
            CommonMarkParser.parseDocument(
                expandedMarkdown = ExpandedMarkdown.identity(norm.text, baseNormalizedOffset = 0),
                context = context,
                expandedReporter = norm.wrapReporter(context.reporter),
            )
        val rewritten =
            assertIs<MarkdownContent>(JavaSummaryTruncationWorkaround.INSTANCE.rewrite(original))
        val rewrittenAgain = JavaSummaryTruncationWorkaround.INSTANCE.rewrite(rewritten)
        assertSame(rewritten, rewrittenAgain)
        assertEquals(1, rewritten.sourcePatches.size)

        fun renderHtml(content: MarkdownContent): String =
            StringWriter()
                .also { sw ->
                    PrintWriter(sw).use { MarkdownHtmlPrinter(it, context).print(content) }
                }
                .toString()

        assertEquals("See e.g. today.", renderHtml(original))
        assertEquals("See e.g.&nbsp;today.", renderHtml(rewritten))
    }

    @Test
    fun `skips URI and email autolinks when locating the first period`() {
        val (uriHtml, uriPreserve) = rewriteAndRender("/// Visit <https://example.com> e.g. today.")
        assertEquals(
            "Visit <a href=\"https://example.com\">https://example.com</a> e.g.&nbsp;today.",
            uriHtml,
        )
        assertEquals("/// Visit <https://example.com> e.g.&nbsp;today.", uriPreserve)

        val (emailHtml, emailPreserve) =
            rewriteAndRender("/// Contact <user@example.com> e.g. today.")
        assertEquals(
            "Contact <a href=\"mailto:user@example.com\">user@example.com</a> e.g.&nbsp;today.",
            emailHtml,
        )
        assertEquals("/// Contact <user@example.com> e.g.&nbsp;today.", emailPreserve)
    }
}
