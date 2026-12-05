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
import kotlin.test.assertTrue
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
    fun `list item inside blockquote tracks indent relative to blockquote marker`() {
        // Shifting `>` right increases its ending column; sibling `2.` must still not satisfy the
        // nested list item's relative indent and therefore interrupts item `1.`.
        val shiftedRight =
            """
                /// > 1. foo `open
                ///    > 2. bar
                /// @return emitted `
            """
                .trimIndent()
        assertEquals(
            listOf(
                "DESCRIPTION" to "> 1. foo `open\n   > 2. bar",
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "return",
                "DESCRIPTION" to "emitted `",
            ),
            tokenize(shiftedRight),
        )

        // Shifting `>` right must also not promote a lazy `===` line into a Setext underline.
        val shiftedRightSetext =
            """
                /// > 1. foo `open
                ///    > ===
                /// @return swallowed `
                /// @since 1.0
            """
                .trimIndent()
        assertEquals(
            listOf(
                "DESCRIPTION" to "> 1. foo `open\n   > ===\n@return swallowed `",
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "since",
                "DESCRIPTION" to "1.0",
            ),
            tokenize(shiftedRightSetext),
        )

        // Shifting `>` left decreases its ending column; 3 spaces after `> ` still continue item
        // `1.` (relative indent 3), so `2. bar` stays plain paragraph text inside the code span.
        val shiftedLeft =
            """
                ///    > 1. foo `open
                /// >    2. bar
                /// @return swallowed `
                /// @since 1.0
            """
                .trimIndent()
        assertEquals(
            listOf(
                "DESCRIPTION" to "   > 1. foo `open\n>    2. bar\n@return swallowed `",
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "since",
                "DESCRIPTION" to "1.0",
            ),
            tokenize(shiftedLeft),
        )

        // Tight `>1. ` requires relative indent 3 after `>`. On line 2, `> ` consumes the optional
        // space leaving 2 spaces (< 3), so `2.` interrupts item `1.`.
        val tightMarkerTwoSpaces =
            """
                /// >1. foo `open
                /// >   2. bar
                /// @return emitted `
            """
                .trimIndent()
        assertEquals(
            listOf(
                "DESCRIPTION" to ">1. foo `open\n>   2. bar",
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "return",
                "DESCRIPTION" to "emitted `",
            ),
            tokenize(tightMarkerTwoSpaces),
        )

        // Counterfactual: 4 spaces after `>` leave 3 spaces after the optional space (== 3),
        // continuing item `1.` so `2. bar` does not interrupt the code span.
        val tightMarkerThreeSpaces =
            """
                /// >1. foo `open
                /// >    2. bar
                /// @return swallowed `
                /// @since 1.0
            """
                .trimIndent()
        assertEquals(
            listOf(
                "DESCRIPTION" to ">1. foo `open\n>    2. bar\n@return swallowed `",
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "since",
                "DESCRIPTION" to "1.0",
            ),
            tokenize(tightMarkerThreeSpaces),
        )
    }

    @Test
    fun `inline tags use raw balanced braces regardless of backticks or backslash escapes`() {
        val escapedBraceInCode =
            """
                /// Returns {@code \}} and {@literal \}}.
                /// @param x ok
            """
                .trimIndent()
        assertEquals(
            listOf(
                "DESCRIPTION" to "Returns {@code \\}} and {@literal \\}}.",
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "param",
                "DESCRIPTION" to "x ok",
            ),
            tokenize(escapedBraceInCode),
        )

        val snippetWithBacktick =
            """
                /// {@snippet :
                ///   // note: `
                /// }
                /// @param x uses `code`
            """
                .trimIndent()
        assertEquals(
            listOf(
                "DESCRIPTION" to "{@snippet :\n  // note: `\n}",
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "param",
                "DESCRIPTION" to "x uses `code`",
            ),
            tokenize(snippetWithBacktick),
        )

        val linkWithBacktick =
            """
                /// {@link Foo label with `}
                /// @param x uses `code`
            """
                .trimIndent()
        assertEquals(
            listOf(
                "DESCRIPTION" to "{@link Foo label with `}",
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "param",
                "DESCRIPTION" to "x uses `code`",
            ),
            tokenize(linkWithBacktick),
        )

        val linkWithEscapedClosingBrace =
            """
                /// {@link Foo
                /// @param x desc
                /// \}
                /// @param y desc
            """
                .trimIndent()
        val issues = mutableListOf<String>()
        assertEquals(
            listOf(
                "DESCRIPTION" to "{@link Foo\n@param x desc\n\\}",
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "param",
                "DESCRIPTION" to "y desc",
            ),
            tokenize(linkWithEscapedClosingBrace, issues),
        )
        assertEquals(1, issues.size)
        assertTrue(issues[0].contains("block tag '@param' cannot be used inside an inline tag"))
    }

    @Test
    fun `unclosed inline tag recovery preserves post-blank indented and fenced code blocks`() {
        val indentedAfterUnclosed =
            """
                /// Broken {@link Foo
                ///
                ///     @Override
                ///     void bar() {}
                ///
                /// @return ok
            """
                .trimIndent()
        assertEquals(
            listOf(
                "DESCRIPTION" to "Broken {@link Foo\n\n    @Override\n    void bar() {}",
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "return",
                "DESCRIPTION" to "ok",
            ),
            tokenize(indentedAfterUnclosed),
        )

        val fencedAfterUnclosed =
            """
                /// Broken {@link Foo
                ///
                /// ```java
                /// @Override
                /// ```
                /// @return ok
            """
                .trimIndent()
        assertEquals(
            listOf(
                "DESCRIPTION" to "Broken {@link Foo\n\n```java\n@Override\n```",
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "return",
                "DESCRIPTION" to "ok",
            ),
            tokenize(fencedAfterUnclosed),
        )
    }

    @Test
    fun `unclosed inline tag in ATX heading does not leak onto following lines`() {
        val raw =
            """
                /// # Heading {@link Foo
                /// @param x desc
                /// }
            """
                .trimIndent()
        assertEquals(
            listOf(
                "DESCRIPTION" to "# Heading {@link Foo",
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "param",
                "DESCRIPTION" to "x desc\n}",
            ),
            tokenize(raw),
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
    fun `indented code block suppresses block tags including inside list items`() {
        val raw =
            """
                /// Summary:
                ///
                ///     @Override
                ///     void foo() {}
                ///
                /// - Item:
                ///
                ///       @SuppressWarnings("all")
                ///       void bar() {}
                ///
                /// @param x the arg
            """
                .trimIndent()

        val tokens = tokenize(raw)
        assertEquals(
            listOf(
                "DESCRIPTION" to
                    "Summary:\n\n    @Override\n    void foo() {}\n\n- Item:\n\n      @SuppressWarnings(\"all\")\n      void bar() {}",
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "param",
                "DESCRIPTION" to "x the arg",
            ),
            tokens,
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
    fun `opaque inline code and literal tags ignore backticks and backslash escapes`() {
        val withBacktickInCode =
            """
                /// Returns {@code `} for a backtick.
                /// @param x a `quoted` value
            """
                .trimIndent()
        val backtickIssues = mutableListOf<String>()
        assertEquals(
            listOf(
                "DESCRIPTION" to "Returns {@code `} for a backtick.",
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "param",
                "DESCRIPTION" to "x a `quoted` value",
            ),
            tokenize(withBacktickInCode, backtickIssues),
        )
        assertEquals(emptyList(), backtickIssues)

        val nestedLiteralInSummary =
            """
                /// {@summary Returns {@literal `} for a backtick.}
                /// @param x a `quoted` value
            """
                .trimIndent()
        assertEquals(
            listOf(
                "DESCRIPTION" to "{@summary Returns {@literal `} for a backtick.}",
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "param",
                "DESCRIPTION" to "x a `quoted` value",
            ),
            tokenize(nestedLiteralInSummary),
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

        val htmlBlocks =
            """
                /// <!-- single line -->
                ///     @Override
                /// <!--
                /// @Override
                /// -->
                /// <pre>
                /// @Override
                /// </pre>
                /// <?xml
                /// @Override
                /// ?>
                /// <!doctype html
                /// @Override
                /// >
                ///     @Deprecated
                /// <![CDATA[
                /// @Override
                /// ]]>
                /// @param x ok
            """
                .trimIndent()
        val expectedHtmlDesc =
            htmlBlocks.lines().dropLast(1).joinToString("\n") { it.removePrefix("/// ") }
        assertEquals(
            listOf(
                "DESCRIPTION" to expectedHtmlDesc,
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "param",
                "DESCRIPTION" to "x ok",
            ),
            tokenize(htmlBlocks),
        )

        // Counterfactual: HTML block Types 6-7 do not swallow a following block tag without a blank
        // line.
        val afterParagraphTag =
            """
                /// <p>Summary</p>
                /// @param x ok
            """
                .trimIndent()
        assertEquals(
            listOf(
                "DESCRIPTION" to "<p>Summary</p>",
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "param",
                "DESCRIPTION" to "x ok",
            ),
            tokenize(afterParagraphTag),
        )

        val afterSpan =
            """
                /// <span>
                /// @param x ok
            """
                .trimIndent()
        assertEquals(
            listOf(
                "DESCRIPTION" to "<span>",
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "param",
                "DESCRIPTION" to "x ok",
            ),
            tokenize(afterSpan),
        )
    }

    @Test
    fun `unclosed inline tag recovery uses balanced braces`() {
        val unclosed =
            """
                /// Broken {@link Foo
                /// @param x description
            """
                .trimIndent()
        val unclosedIssues = mutableListOf<String>()
        assertEquals(
            listOf(
                "DESCRIPTION" to "Broken {@link Foo",
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "param",
                "DESCRIPTION" to "x description",
            ),
            tokenize(unclosed, unclosedIssues),
        )
        assertEquals(emptyList(), unclosedIssues)

        // With balanced-`{}` lookahead (matching `DocCommentLexer`), a later unmatched `}` closes
        // the open `{@link` and diagnoses the enclosed `@param`.
        val closedLater =
            """
                /// Broken {@link Foo
                /// @param x use } here
            """
                .trimIndent()
        val closedIssues = mutableListOf<String>()
        assertEquals(
            listOf("DESCRIPTION" to "Broken {@link Foo\n@param x use } here"),
            tokenize(closedLater, closedIssues),
        )
        assertEquals(1, closedIssues.size)
        assertTrue(
            closedIssues[0].contains("block tag '@param' cannot be used inside an inline tag")
        )
    }

    @Test
    fun `closing multi-line inline tag after blank line resumes paragraph state`() {
        val raw =
            """
                /// See {@link
                ///
                /// Foo}
                ///     @return bar
            """
                .trimIndent()

        assertEquals(
            listOf(
                "DESCRIPTION" to "See {@link\n\nFoo}",
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "return",
                "DESCRIPTION" to "bar",
            ),
            tokenize(raw),
        )
    }

    @Test
    fun `empty list item closes after a second blank line`() {
        val emptyClosed =
            """
                /// -
                ///
                ///   @param x the arg
            """
                .trimIndent()
        assertEquals(
            listOf(
                "DESCRIPTION" to "-",
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "param",
                "DESCRIPTION" to "x the arg",
            ),
            tokenize(emptyClosed),
        )

        // Counterfactual: once content appears on the line immediately after `-`, a subsequent
        // blank line leaves the list item open.
        val nonEmptyStaysOpen =
            """
                /// -
                ///   foo
                ///
                ///   @param x the arg
            """
                .trimIndent()
        assertEquals(
            listOf("DESCRIPTION" to "-\n  foo\n\n  @param x the arg"),
            tokenize(nonEmptyStaysOpen),
        )
    }

    @Test
    fun `leading-zero ordered list interrupts paragraph`() {
        val leadingZeroOne =
            """
                /// Para
                /// 01. item
                ///     @Override
                /// @return ok
            """
                .trimIndent()
        assertEquals(
            listOf(
                "DESCRIPTION" to "Para\n01. item\n    @Override",
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "return",
                "DESCRIPTION" to "ok",
            ),
            tokenize(leadingZeroOne),
        )

        // Counterfactual: `02.` cannot interrupt a paragraph.
        val leadingZeroTwo =
            """
                /// Para
                /// 02. item
                ///     @return ok
            """
                .trimIndent()
        assertEquals(
            listOf(
                "DESCRIPTION" to "Para\n02. item",
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "return",
                "DESCRIPTION" to "ok",
            ),
            tokenize(leadingZeroTwo),
        )
    }

    @Test
    fun `trimTrailingRawLines respects startInclusive`() {
        // Leading blank `///` line at a non-zero `startInclusive` is trimmed instead of emitted as
        // a spurious `DESCRIPTION` token.
        val prefix = "prefix"
        val raw = "$prefix///   \n/// @return ok"
        val lexer =
            MarkdownCommentLexer(
                text = raw,
                startInclusive = prefix.length,
                endExclusive = raw.length,
            )
        val stream = lexer.tokenize()
        val tokenPairs = mutableListOf<Pair<String, String>>()
        while (stream.peekType() != DocCommentTokenType.EOF) {
            val token = stream.consume()
            tokenPairs.add(token.type.toString() to token.text(raw))
        }
        assertEquals(
            listOf(
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "return",
                "DESCRIPTION" to "ok",
            ),
            tokenPairs,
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

        // Inside an inline tag, scanning uses raw balanced `{}` so a stray backtick on a later
        // line neither hides the closing `}` during lookahead nor leaks past `}` onto `@return`.
        val headingInBraceLookahead =
            """
                /// {@link Foo
                /// @param x
                /// # Heading with `
                /// }
                /// Unrelated `
                /// @return ok
            """
                .trimIndent()
        val lookaheadIssues = mutableListOf<String>()
        assertEquals(
            listOf(
                "DESCRIPTION" to "{@link Foo\n@param x\n# Heading with `\n}\nUnrelated `",
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "return",
                "DESCRIPTION" to "ok",
            ),
            tokenize(headingInBraceLookahead, lookaheadIssues),
        )
        assertEquals(1, lookaheadIssues.size)
        assertTrue(
            lookaheadIssues[0].contains("block tag '@param' cannot be used inside an inline tag")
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
    fun `sibling ordered and empty list items interrupt matching lists but not unrelated paragraphs`() {
        val siblingOrderedFence =
            """
                /// 1. foo
                /// 2. ~~~java
                ///    @Override
                ///    ~~~
                /// @return ok
            """
                .trimIndent()
        assertEquals(
            listOf(
                "DESCRIPTION" to "1. foo\n2. ~~~java\n   @Override\n   ~~~",
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "return",
                "DESCRIPTION" to "ok",
            ),
            tokenize(siblingOrderedFence),
        )

        val siblingOrderedIndentedCode =
            """
                /// 1. foo
                /// 2.     @Override
                /// @return ok
            """
                .trimIndent()
        assertEquals(
            listOf(
                "DESCRIPTION" to "1. foo\n2.     @Override",
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "return",
                "DESCRIPTION" to "ok",
            ),
            tokenize(siblingOrderedIndentedCode),
        )

        val siblingEmptyBullet =
            """
                /// - a
                /// -
                ///       @Override
                /// @return ok
            """
                .trimIndent()
        assertEquals(
            listOf(
                "DESCRIPTION" to "- a\n-\n      @Override",
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "return",
                "DESCRIPTION" to "ok",
            ),
            tokenize(siblingEmptyBullet),
        )

        // Backtick lookahead stops at matching sibling `2.` and empty `-` list items.
        val backtickBeforeSiblingOrdered =
            """
                /// 1. foo `open
                /// 2. bar
                /// @return emitted `
            """
                .trimIndent()
        assertEquals(
            listOf(
                "DESCRIPTION" to "1. foo `open\n2. bar",
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "return",
                "DESCRIPTION" to "emitted `",
            ),
            tokenize(backtickBeforeSiblingOrdered),
        )

        val backtickBeforeSiblingEmptyBullet =
            """
                /// - foo `open
                /// -
                /// @return emitted `
            """
                .trimIndent()
        assertEquals(
            listOf(
                "DESCRIPTION" to "- foo `open\n-",
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "return",
                "DESCRIPTION" to "emitted `",
            ),
            tokenize(backtickBeforeSiblingEmptyBullet),
        )

        // Counterfactuals: mismatched list delimiters, nested `2.`, and lazy `2.` after `>` cannot
        // interrupt the open paragraph, so the multi-line backtick code span stays open.
        val nonInterruptingCases =
            listOf(
                """
                    /// 1. foo `open
                    /// 2) bar
                    /// @return swallowed `
                    /// @since 1.0
                """
                    .trimIndent(),
                """
                    /// - foo `open
                    /// *
                    /// @return swallowed `
                    /// @since 1.0
                """
                    .trimIndent(),
                """
                    /// 1. foo `open
                    ///    2. bar
                    /// @return swallowed `
                    /// @since 1.0
                """
                    .trimIndent(),
                """
                    /// > foo `open
                    /// 2. bar
                    /// @return swallowed `
                    /// @since 1.0
                """
                    .trimIndent(),
            )
        for (raw in nonInterruptingCases) {
            val expectedDescription =
                raw.lines().dropLast(1).joinToString("\n") {
                    it.removePrefix("///").removePrefix(" ")
                }
            assertEquals(
                listOf(
                    "DESCRIPTION" to expectedDescription,
                    "BLOCK_TAG_START" to "@",
                    "BLOCK_TAG_NAME" to "since",
                    "DESCRIPTION" to "1.0",
                ),
                tokenize(raw),
                "Expected @return inside code span for:\n$raw",
            )
        }
    }

    @Test
    fun `lazy continuation lines preserve open containers until paragraph ends`() {
        val nestedListFenceAfterLazy =
            """
                /// - outer
                ///   - inner
                /// lazy
                ///     ~~~java
                ///     @Override
                ///     ~~~
                /// @return ok
            """
                .trimIndent()
        assertEquals(
            listOf(
                "DESCRIPTION" to "- outer\n  - inner\nlazy\n    ~~~java\n    @Override\n    ~~~",
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "return",
                "DESCRIPTION" to "ok",
            ),
            tokenize(nestedListFenceAfterLazy),
        )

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

        val siblingOrderedFenceAfterLazy =
            """
                /// 1. foo
                /// lazy
                /// 2. ~~~java
                ///    @Override
                ///    ~~~
                /// @return ok
            """
                .trimIndent()
        assertEquals(
            listOf(
                "DESCRIPTION" to "1. foo\nlazy\n2. ~~~java\n   @Override\n   ~~~",
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "return",
                "DESCRIPTION" to "ok",
            ),
            tokenize(siblingOrderedFenceAfterLazy),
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

    @Test
    fun `whitespace after inline tag opener does not start an inline tag`() {
        for (opener in listOf("{@ foo", "{@\tcode")) {
            val raw = "/// $opener\n/// @param x desc\n/// }"
            val issues = mutableListOf<String>()
            val tokens = tokenize(raw, issues)
            assertEquals(emptyList(), issues, "opener=$opener")
            assertEquals(
                1,
                tokens.count { it == ("BLOCK_TAG_NAME" to "param") },
                "opener=$opener",
            )
        }
    }
}
