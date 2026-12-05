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
import com.android.tools.metalava.model.source.doc.DocCommentTokenType
import com.android.tools.metalava.model.source.doc.DocumentationIssueReporter
import com.android.tools.metalava.reporter.Issues
import kotlin.test.assertEquals
import org.junit.Test

class MarkdownCommentLexerTest : BaseDocCommentTest() {
    private fun tokenize(
        rawMarkdown: String,
        issues: MutableList<String>? = null,
    ): List<Pair<String, String>> {
        val stripIndent = NormalizedMarkdownText.computeStripIndent(rawMarkdown)
        val rawReporter =
            object : DocumentationIssueReporter {
                override fun report(issue: Issues.Issue, message: String, charOffset: Int) {
                    val formatted = "$charOffset: $message [${issue.name}]"
                    if (issues != null) {
                        issues.add(formatted)
                    } else {
                        throw AssertionError("Unexpected diagnostic: $formatted")
                    }
                }
            }
        val lexer =
            MarkdownCommentLexer(
                text = rawMarkdown,
                startInclusive = 0,
                endExclusive = rawMarkdown.length,
                reporter = rawReporter,
                stripIndent = stripIndent,
            )
        val stream = lexer.tokenize()
        val result = mutableListOf<Pair<String, String>>()
        while (stream.peekType() != DocCommentTokenType.EOF) {
            val token = stream.consume()
            val text =
                if (token.type == DocCommentTokenType.DESCRIPTION) {
                    val startsAtLineStart =
                        token.startOffset == 0 ||
                            rawMarkdown[token.startOffset - 1] == '\n' ||
                            rawMarkdown[token.startOffset - 1] == '\r'
                    NormalizedMarkdownText.normalizeSlice(
                            rawText = rawMarkdown,
                            startInclusive = token.startOffset,
                            endExclusive = token.endOffset,
                            stripIndent = stripIndent,
                            firstLineHasPrefix = startsAtLineStart,
                        )
                        .text
                } else {
                    token.text(rawMarkdown)
                }
            result.add(token.type.toString() to text)
        }
        return result
    }

    @Test
    fun `handles raw offsets, bounded slices, line endings, and blank comments`() {
        for (empty in listOf("", "///\n///", "///   \r\n///\t")) {
            assertEquals(emptyList(), tokenize(empty), empty)
        }

        val crlf = "/// Intro\r\n/// @return ok\r"
        assertEquals(
            listOf(
                "DESCRIPTION" to "Intro",
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "return",
                "DESCRIPTION" to "ok",
            ),
            tokenize(crlf),
        )

        val padded = "PREFIX/// Hello\n/// @since 1.0SUFFIX"
        val start = "PREFIX".length
        val end = padded.length - "SUFFIX".length
        val lexer =
            MarkdownCommentLexer(
                text = padded,
                startInclusive = start,
                endExclusive = end,
                reporter =
                    object : DocumentationIssueReporter {
                        override fun report(issue: Issues.Issue, message: String, charOffset: Int) {
                            throw AssertionError("Unexpected diagnostic: $charOffset: $message")
                        }
                    },
                stripIndent = 1,
            )
        val stream = lexer.tokenize()
        val spans = mutableListOf<Triple<String, Int, Int>>()
        while (stream.peekType() != DocCommentTokenType.EOF) {
            val tok = stream.consume()
            spans.add(Triple(tok.type.toString(), tok.startOffset, tok.endOffset))
        }
        assertEquals(
            listOf(
                Triple("DESCRIPTION", start, padded.indexOf("\n")),
                Triple("BLOCK_TAG_START", padded.indexOf("@"), padded.indexOf("@") + 1),
                Triple("BLOCK_TAG_NAME", padded.indexOf("since"), padded.indexOf("since") + 5),
                Triple("DESCRIPTION", padded.indexOf("1.0"), end),
            ),
            spans,
        )
    }

    @Test
    fun `rewinds to raw line start after empty if block without double-stripping`() {
        val raw =
            """
                /// @if (flag) {
                /// }
                /// /// @Override
            """
                .trimIndent()
        assertEquals(
            listOf(
                "BLOCK_IF_TAG_START" to "@if",
                "PAREN_OPEN" to "(",
                "IDENTIFIER" to "flag",
                "PAREN_CLOSE" to ")",
                "BRACE_OPEN" to "{",
                "BRACE_CLOSE" to "}",
                "DESCRIPTION" to "/// @Override",
            ),
            tokenize(raw),
        )
    }

    @Test
    fun `recognizes fenced code block opening on block tag line`() {
        for (fence in listOf("```java" to "```", "~~~java" to "~~~")) {
            val raw =
                """
                    /// @return ${fence.first}
                    /// @Override
                    /// ${fence.second}
                    /// @since 1.0
                """
                    .trimIndent()
            assertEquals(
                listOf(
                    "BLOCK_TAG_START" to "@",
                    "BLOCK_TAG_NAME" to "return",
                    "DESCRIPTION" to "${fence.first}\n@Override\n${fence.second}",
                    "BLOCK_TAG_START" to "@",
                    "BLOCK_TAG_NAME" to "since",
                    "DESCRIPTION" to "1.0",
                ),
                tokenize(raw),
            )
        }
    }

    @Test
    fun `preserves indented code block immediately after empty if block`() {
        val raw =
            """
                /// @if (flag) {
                /// }
                ///     @Override
                /// @return ok
            """
                .trimIndent()
        assertEquals(
            listOf(
                "BLOCK_IF_TAG_START" to "@if",
                "PAREN_OPEN" to "(",
                "IDENTIFIER" to "flag",
                "PAREN_CLOSE" to ")",
                "BRACE_OPEN" to "{",
                "BRACE_CLOSE" to "}",
                "DESCRIPTION" to "    @Override",
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "return",
                "DESCRIPTION" to "ok",
            ),
            tokenize(raw),
        )
    }

    @Test
    fun `covers indented code blocks, paragraph continuation, backtick spans, and closing fences`() {
        // 4-space and tab indented lines after a blank line suppress block tags.
        assertEquals(
            listOf(
                "DESCRIPTION" to "Intro\n\n    @Override\n\t@Deprecated",
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "since",
                "DESCRIPTION" to "1.0",
            ),
            tokenize("/// Intro\n///\n///     @Override\n/// \t@Deprecated\n/// @since 1.0"),
        )

        // A 4-space indented line immediately continuing a paragraph still starts a block tag.
        assertEquals(
            listOf(
                "DESCRIPTION" to "Intro",
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "since",
                "DESCRIPTION" to "1.0",
            ),
            tokenize("/// Intro\n///     @since 1.0"),
        )

        // Multi-backtick span ignores shorter inner runs; escaped opening backtick does not open.
        assertEquals(
            listOf(
                "DESCRIPTION" to "``open `\n@Override ``",
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "return",
                "DESCRIPTION" to "ok",
            ),
            tokenize("/// ``open `\n/// @Override ``\n/// @return ok"),
        )
        assertEquals(
            listOf(
                "DESCRIPTION" to "\\`not code",
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "return",
                "DESCRIPTION" to "ok `",
            ),
            tokenize("/// \\`not code\n/// @return ok `"),
        )

        // Closing fence requires length >= opening, no info string, and indent <= 3.
        val fenceRaw =
            """
                /// ````
                /// ```
                /// ````info
                ///     ````
                /// @Override
                /// ````
                /// @since 1.0
            """
                .trimIndent()
        assertEquals(
            listOf(
                "DESCRIPTION" to "````\n```\n````info\n    ````\n@Override\n````",
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "since",
                "DESCRIPTION" to "1.0",
            ),
            tokenize(fenceRaw),
        )
    }

    @Test
    fun `recognizes ATX heading and thematic break opening on block tag line`() {
        for (opener in listOf("# Heading", "---")) {
            val raw = "/// @return $opener\n///     @Override\n/// @since 1.0"
            assertEquals(
                listOf(
                    "BLOCK_TAG_START" to "@",
                    "BLOCK_TAG_NAME" to "return",
                    "DESCRIPTION" to "$opener\n    @Override",
                    "BLOCK_TAG_START" to "@",
                    "BLOCK_TAG_NAME" to "since",
                    "DESCRIPTION" to "1.0",
                ),
                tokenize(raw),
            )
        }
        assertEquals(
            listOf(
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "return",
                "DESCRIPTION" to "# Heading with `",
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "since",
                "DESCRIPTION" to "1.0 `",
            ),
            tokenize("/// @return # Heading with `\n/// @since 1.0 `"),
        )
    }

    @Test
    fun `thematic breaks and ATX headings end paragraphs and bound backtick lookahead`() {
        for (leaf in listOf("---", "***", "_ _ _", "## Heading")) {
            val raw = "/// Intro\n/// $leaf\n///     @Override\n/// @return ok"
            assertEquals(
                listOf(
                    "DESCRIPTION" to "Intro\n$leaf\n    @Override",
                    "BLOCK_TAG_START" to "@",
                    "BLOCK_TAG_NAME" to "return",
                    "DESCRIPTION" to "ok",
                ),
                tokenize(raw),
                leaf,
            )
        }
        for (stopper in listOf("***", "===")) {
            val raw = "/// Stray ` tick\n/// $stopper\n/// @return ok `"
            assertEquals(
                listOf(
                    "DESCRIPTION" to "Stray ` tick\n$stopper",
                    "BLOCK_TAG_START" to "@",
                    "BLOCK_TAG_NAME" to "return",
                    "DESCRIPTION" to "ok `",
                ),
                tokenize(raw),
                stopper,
            )
        }
    }

    @Test
    fun `handles tag-line blockquote, nested blockquotes, and partial tab after marker`() {
        assertEquals(
            listOf(
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "return",
                "DESCRIPTION" to "> `open\n> mid\n@Override `",
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "since",
                "DESCRIPTION" to "1.0",
            ),
            tokenize("/// @return > `open\n/// > mid\n/// @Override `\n/// @since 1.0"),
        )
        assertEquals(
            listOf(
                "DESCRIPTION" to "> > @Override",
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "since",
                "DESCRIPTION" to "1.0",
            ),
            tokenize("/// > > @Override\n/// @since 1.0"),
        )
        // `>` at col 0 followed by `\t` expands to col 4; after 1 optional space, 2 virtual spaces
        // remain, so 2 extra spaces reach col 4 (indented code, suppressing `~~~` fence opening).
        assertEquals(
            listOf(
                "DESCRIPTION" to ">\t  ~~~\n> text",
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "since",
                "DESCRIPTION" to "1.0",
            ),
            tokenize("/// >\t  ~~~\n/// > text\n/// @since 1.0"),
        )
        // With only 2 virtual spaces remaining (indent 2 < 4), `~~~` opens a blockquote fence;
        // dropping `>` ends it cleanly before `@since`.
        assertEquals(
            listOf(
                "DESCRIPTION" to ">\t~~~\n> @Override",
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "since",
                "DESCRIPTION" to "1.0",
            ),
            tokenize("/// >\t~~~\n/// > @Override\n/// @since 1.0"),
        )
    }

    @Test
    fun `basic description and block tags`() {
        val raw =
            """
                /// Main summary.
                ///
                /// @param x the value
                ///   continued on next line
                /// @return the result
                /// @hide
            """
                .trimIndent()

        val tokens = tokenize(raw)
        assertEquals(
            listOf(
                "DESCRIPTION" to "Main summary.",
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "param",
                "DESCRIPTION" to "x the value\n  continued on next line",
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "return",
                "DESCRIPTION" to "the result",
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "hide",
            ),
            tokens,
        )
    }

    @Test
    fun `fenced code block suppresses block tags`() {
        val raw =
            """
                /// Example:
                ///
                /// ```java
                /// @Override
                /// @hide
                /// public void foo() {}
                /// ```
                ///
                /// @return value
            """
                .trimIndent()

        val tokens = tokenize(raw)
        assertEquals(
            listOf(
                "DESCRIPTION" to "Example:\n\n```java\n@Override\n@hide\npublic void foo() {}\n```",
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "return",
                "DESCRIPTION" to "value",
            ),
            tokens,
        )
    }

    @Test
    fun `tilde fences and fences nested inside blockquotes suppress block tags`() {
        assertEquals(
            listOf(
                "DESCRIPTION" to "~~~java\n@Deprecated\n~~~",
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "since",
                "DESCRIPTION" to "1.0",
            ),
            tokenize("/// ~~~java\n/// @Deprecated\n/// ~~~\n/// @since 1.0"),
        )
        // Dropping the blockquote marker tears down an unclosed nested fence immediately.
        assertEquals(
            listOf(
                "DESCRIPTION" to "> ~~~java\n> code",
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "since",
                "DESCRIPTION" to "1.0",
            ),
            tokenize("/// > ~~~java\n/// > code\n/// @since 1.0"),
        )
        // A top-level fence right after an unclosed blockquote fence opens fresh (does not close).
        assertEquals(
            listOf(
                "DESCRIPTION" to "> ~~~\n~~~\n@Override\n~~~",
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "since",
                "DESCRIPTION" to "1.0",
            ),
            tokenize("/// > ~~~\n/// ~~~\n/// @Override\n/// ~~~\n/// @since 1.0"),
        )
    }

    @Test
    fun `backslash escaped at-sign is not a block tag`() {
        val raw =
            """
                /// Line 1
                /// \@param not a tag
                /// @return real tag
            """
                .trimIndent()

        val tokens = tokenize(raw)
        assertEquals(
            listOf(
                "DESCRIPTION" to "Line 1\n\\@param not a tag",
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "return",
                "DESCRIPTION" to "real tag",
            ),
            tokens,
        )
    }

    @Test
    fun `multi-line inline code span suppresses block tag while unmatched backtick does not`() {
        val withClosedSpan =
            """
                /// Use `foo
                /// @param bar` here.
                /// @return ok
            """
                .trimIndent()
        assertEquals(
            listOf(
                "DESCRIPTION" to "Use `foo\n@param bar` here.",
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "return",
                "DESCRIPTION" to "ok",
            ),
            tokenize(withClosedSpan),
        )

        val withUnmatchedBacktick =
            """
                /// Stray ` backtick
                /// @return ok
            """
                .trimIndent()
        assertEquals(
            listOf(
                "DESCRIPTION" to "Stray ` backtick",
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "return",
                "DESCRIPTION" to "ok",
            ),
            tokenize(withUnmatchedBacktick),
        )
    }

    @Test
    fun `unmatched backtick does not cross paragraph-interrupting block constructs`() {
        val beforeFence =
            """
                /// Stray ` backtick
                /// ```
                /// `
                /// ```
                /// @return lost
            """
                .trimIndent()
        assertEquals(
            listOf(
                "DESCRIPTION" to "Stray ` backtick\n```\n`\n```",
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "return",
                "DESCRIPTION" to "lost",
            ),
            tokenize(beforeFence),
        )

        val beforeAtxHeading =
            """
                /// Stray ` backtick
                /// # Heading
                /// @param x a `quoted` value
            """
                .trimIndent()
        assertEquals(
            listOf(
                "DESCRIPTION" to "Stray ` backtick\n# Heading",
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "param",
                "DESCRIPTION" to "x a `quoted` value",
            ),
            tokenize(beforeAtxHeading),
        )

        val beforeNestedBlockquoteFence =
            """
                /// > Stray ` backtick
                /// > ```
                /// > code
                /// > ```
                /// @return ok `
            """
                .trimIndent()
        assertEquals(
            listOf(
                "DESCRIPTION" to "> Stray ` backtick\n> ```\n> code\n> ```",
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "return",
                "DESCRIPTION" to "ok `",
            ),
            tokenize(beforeNestedBlockquoteFence),
        )
    }

    @Test
    fun `setext heading underlines, ATX headings, and thematic breaks end paragraphs`() {
        for (underline in listOf("=======", "--", "-")) {
            val raw =
                """
                    /// Heading
                    /// $underline
                    ///     @Override
                    /// @return ok
                """
                    .trimIndent()
            assertEquals(
                listOf(
                    "DESCRIPTION" to "Heading\n$underline\n    @Override",
                    "BLOCK_TAG_START" to "@",
                    "BLOCK_TAG_NAME" to "return",
                    "DESCRIPTION" to "ok",
                ),
                tokenize(raw),
            )
        }

        // Lazy continuation of a blockquote is NOT a Setext heading underline (CommonMark §4.3).
        val lazySetext =
            """
                /// > Heading
                /// ===
                ///     @return ok
            """
                .trimIndent()
        assertEquals(
            listOf(
                "DESCRIPTION" to "> Heading\n===",
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "return",
                "DESCRIPTION" to "ok",
            ),
            tokenize(lazySetext),
        )
    }

    @Test
    fun `unmatched backtick inside ATX heading does not cross onto subsequent lines`() {
        val beforeBlockTag =
            """
                /// # Heading with `
                /// @param x a `quoted` value
            """
                .trimIndent()
        assertEquals(
            listOf(
                "DESCRIPTION" to "# Heading with `",
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "param",
                "DESCRIPTION" to "x a `quoted` value",
            ),
            tokenize(beforeBlockTag),
        )

        // Matched code span on the heading line still closes before a trailing unmatched backtick.
        val matchedThenUnmatched =
            """
                /// # Heading with `code` and `
                /// @return ok `
            """
                .trimIndent()
        assertEquals(
            listOf(
                "DESCRIPTION" to "# Heading with `code` and `",
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "return",
                "DESCRIPTION" to "ok `",
            ),
            tokenize(matchedThenUnmatched),
        )
    }

    @Test
    fun `lazy continuation lines preserve open containers until paragraph ends`() {
        // Opening the code span on the lazy line requires retaining BlockQuote until paragraph end.
        val backtickAcrossLazyBlockquote =
            """
                /// > foo
                /// lazy `open
                /// > mid
                /// @Override `
                /// @return ok
            """
                .trimIndent()
        assertEquals(
            listOf(
                "DESCRIPTION" to "> foo\nlazy `open\n> mid\n@Override `",
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "return",
                "DESCRIPTION" to "ok",
            ),
            tokenize(backtickAcrossLazyBlockquote),
        )

        // Block tags still close an unmatched blockquote immediately.
        val blockTagAfterQuote =
            """
                /// > foo
                /// @param x ok
            """
                .trimIndent()
        assertEquals(
            listOf(
                "DESCRIPTION" to "> foo",
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "param",
                "DESCRIPTION" to "x ok",
            ),
            tokenize(blockTagAfterQuote),
        )

        // Blank line closes the deferred container so a subsequent 4-space line is indented code.
        val blankClosesDeferredQuote =
            """
                /// > foo
                /// lazy
                ///
                ///     @Override
                /// @return ok
            """
                .trimIndent()
        assertEquals(
            listOf(
                "DESCRIPTION" to "> foo\nlazy\n\n    @Override",
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "return",
                "DESCRIPTION" to "ok",
            ),
            tokenize(blankClosesDeferredQuote),
        )
    }
}
