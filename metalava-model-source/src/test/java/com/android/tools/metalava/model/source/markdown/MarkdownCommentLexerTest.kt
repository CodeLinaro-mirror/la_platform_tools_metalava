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
import com.android.tools.metalava.model.source.doc.DocCommentFormat
import com.android.tools.metalava.model.source.doc.DocCommentParser
import com.android.tools.metalava.model.source.doc.DocCommentTokenType
import com.android.tools.metalava.model.source.doc.DocumentationIssueReporter
import com.android.tools.metalava.reporter.Issues
import kotlin.test.assertEquals
import kotlin.test.assertFalse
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
    fun `conditional block @if with indented colon-prefixed tags and code fence`() {
        val raw =
            """
                /// Main doc.
                /// @if (flag(test.pkg.foo)) {
                ///     :@param x the value
                ///     ```java
                ///     @Override
                ///     void f() {}
                ///     ```
                ///     :@hide
                /// } else {
                ///     :@removed
                /// }
            """
                .trimIndent()

        val issues = mutableListOf<String>()
        val tokens = tokenize(raw, issues)
        assertEquals(emptyList(), issues)
        assertTrue(tokens.any { it == ("BLOCK_IF_TAG_START" to "@if") })
        assertTrue(tokens.any { it == ("BLOCK_TAG_NAME" to "param") })
        assertTrue(tokens.any { it == ("BLOCK_TAG_NAME" to "hide") })
        assertTrue(tokens.any { it == ("IF_TAG_ELSE" to "else") })
        assertTrue(tokens.any { it == ("BLOCK_TAG_NAME" to "removed") })
        assertFalse(tokens.any { it == ("BLOCK_TAG_NAME" to "Override") })
    }

    @Test
    fun `DocCommentParser dispatches Markdown format and reports raw source line and column`() {
        val raw =
            "/// Main doc\n" +
                "    /// @if (flag(test.pkg.enabled)) {\n" +
                "    ///     @hide\n" +
                "    /// }"

        val context =
            createDocContext(
                text = raw,
                flagToEnabledStatus = mapOf("test.pkg.enabled" to true),
            )
        val docComment =
            DocCommentParser.parseText(
                context = context,
                text = raw,
                reporter = context.reporter,
                format = DocCommentFormat.MARKDOWN,
            )

        assertTrue(docComment.hasBlockTagOfType("hide"))

        // Line 3 is "    ///     @hide": `@` is at 1-based column 13, `hide` starts at column 14.
        assertJavadocParserIssues(
            """
                3:13: block tag '@hide' inside '@if' must be prefixed with ':' [InvalidJavadoc]
                3:14: Use of '@hide' is not supported in Markdown documentation comments [UnsupportedDocTag]
            """
        )
    }

    @Test
    fun `zero-copy lexer handles CRLF, stripIndent, blank lines, and multi-line @if expressions`() {
        // 4 spaces after `///` on line 2, but only 1 space on line 7 -> stripIndent = 1,
        // so line 2 has effective indent 3 (NOT an indented code block!) and `@if` is recognized.
        val raw =
            "    ///\r\n" +
                "    ///    @if (flag(\r\n" +
                "    ///        test.pkg.foo)) {\r\n" +
                "    ///        :@param x first\r\n" +
                "    ///          second\r\n" +
                "    ///    }\r\n" +
                "    /// @return done"

        val issues = mutableListOf<String>()
        val tokens = tokenize(raw, issues)
        assertEquals(emptyList(), issues)
        assertEquals(
            listOf(
                "BLOCK_IF_TAG_START" to "@if",
                "PAREN_OPEN" to "(",
                "IDENTIFIER" to "flag",
                "PAREN_OPEN" to "(",
                "IDENTIFIER" to "test",
                "DOT" to ".",
                "IDENTIFIER" to "pkg",
                "DOT" to ".",
                "IDENTIFIER" to "foo",
                "PAREN_CLOSE" to ")",
                "PAREN_CLOSE" to ")",
                "BRACE_OPEN" to "{",
                "BLOCK_TAG_START" to ":@",
                "BLOCK_TAG_NAME" to "param",
                "DESCRIPTION" to "x first\n         second",
                "BRACE_CLOSE" to "}",
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "return",
                "DESCRIPTION" to "done",
            ),
            tokens,
        )
    }

    @Test
    fun `indented @if block tag keeps sectionBaseIndent for post-container indented code check`() {
        val raw =
            """
                /// @if (flag(test.pkg.foo)) {
                ///     :@return
                ///     {@code
                ///     foo
                ///     }
                /// }
            """
                .trimIndent()

        val issues = mutableListOf<String>()
        val tokens = tokenize(raw, issues)
        assertEquals(emptyList(), issues)
        assertEquals("BLOCK_TAG_NAME" to "return", tokens[tokens.size - 3])
        assertEquals("DESCRIPTION" to "\n    {@code\n    foo\n    }", tokens[tokens.size - 2])
        assertEquals("BRACE_CLOSE" to "}", tokens.last())

        // Counterfactual: a line indented 4+ columns past `sectionBaseIndent` (8 spaces) after an
        // empty `:@return` IS an indented code block, so its `}` does not close `@if`.
        val withIndentedCode =
            """
                /// @if (flag(test.pkg.foo)) {
                ///     :@return
                ///         }
                ///     :@hide
                /// }
            """
                .trimIndent()
        val indentedIssues = mutableListOf<String>()
        val indentedTokens = tokenize(withIndentedCode, indentedIssues)
        assertEquals(emptyList(), indentedIssues)
        assertTrue(indentedTokens.any { it == ("BLOCK_TAG_NAME" to "hide") })
        assertEquals("BRACE_CLOSE" to "}", indentedTokens.last())
    }

    @Test
    fun `indented blockquote inside @if preserves sectionBaseIndent across continuation lines`() {
        val raw =
            """
                /// @if (flag(test.pkg.foo)) {
                ///     :@param x
                ///     > ```java
                ///     > {
                ///     > ```
                ///     :@hide
                /// }
            """
                .trimIndent()

        val issues = mutableListOf<String>()
        val tokens = tokenize(raw, issues)
        assertEquals(emptyList(), issues)
        assertTrue(tokens.any { it == ("BLOCK_TAG_NAME" to "param") })
        assertTrue(tokens.any { it == ("BLOCK_TAG_NAME" to "hide") })
        assertEquals("BRACE_CLOSE" to "}", tokens.last())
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

        val withEscapedBraceInCode =
            """
                /// @if (flag(a)) { :@return {@code \}}
                /// @return fallback
            """
                .trimIndent()
        val escapeIssues = mutableListOf<String>()
        val escapeTokens = tokenize(withEscapedBraceInCode, escapeIssues)
        assertEquals(emptyList(), escapeIssues)
        assertTrue(escapeTokens.any { it == ("DESCRIPTION" to "{@code \\}") })
        assertEquals(
            listOf(
                "BRACE_CLOSE" to "}",
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "return",
                "DESCRIPTION" to "fallback",
            ),
            escapeTokens.takeLast(4),
        )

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
    fun `inline @if branch bodies preserve block constructs without false-positive errors`() {
        val withUnindentedFence =
            """
                /// {@if (flag(a)) {
                /// ```java
                /// int x = 1;
                ///
                /// @Override
                /// void foo() {}
                /// ```
                /// }}
                /// @return ok
            """
                .trimIndent()
        val unindentedIssues = mutableListOf<String>()
        val unindentedTokens = tokenize(withUnindentedFence, unindentedIssues)
        assertEquals(emptyList(), unindentedIssues)
        assertFalse(unindentedTokens.any { it == ("BLOCK_TAG_NAME" to "Override") })
        assertEquals("BLOCK_TAG_NAME" to "return", unindentedTokens[unindentedTokens.size - 2])

        val withIndentedAndNestedBlocks =
            """
                /// {@if (flag(a)) {
                ///     ```java
                ///     @Override
                ///     void f() {}
                ///     ```
                ///     {@if (flag(b)) {
                ///         - item
                ///
                ///           @Override
                ///     }}
                /// } else {
                ///     Intro:
                ///
                ///         @Override
                ///         void bar() {}
                /// }}
                /// @return done
            """
                .trimIndent()
        val nestedIssues = mutableListOf<String>()
        val nestedTokens = tokenize(withIndentedAndNestedBlocks, nestedIssues)
        assertEquals(emptyList(), nestedIssues)
        assertFalse(nestedTokens.any { it == ("BLOCK_TAG_NAME" to "Override") })
        assertEquals("BLOCK_TAG_NAME" to "return", nestedTokens[nestedTokens.size - 2])

        val insideBlockIfAndBlockquote =
            """
                /// @if (flag(outer)) {
                ///     :@param x
                ///     {@if (flag(inner)) {
                ///     > ```java
                ///     > @Override
                ///     > ```
                ///     }}
                ///     :@hide
                /// }
            """
                .trimIndent()
        val quotedIssues = mutableListOf<String>()
        val quotedTokens = tokenize(insideBlockIfAndBlockquote, quotedIssues)
        assertEquals(emptyList(), quotedIssues)
        assertTrue(quotedTokens.any { it == ("BLOCK_TAG_NAME" to "hide") })
        assertEquals("BRACE_CLOSE" to "}", quotedTokens.last())

        // Counterfactual: a real line-starting block tag directly inside an inline `@if` branch
        // still reports `INVALID_JAVADOC`.
        val withStrayBlockTag =
            """
                /// {@if (flag(a)) {
                ///     Some text
                ///     @param x bad
                /// }}
            """
                .trimIndent()
        val strayIssues = mutableListOf<String>()
        tokenize(withStrayBlockTag, strayIssues)
        assertEquals(1, strayIssues.size)
        assertTrue(
            strayIssues[0].contains("block tag '@param' cannot be used inside an inline tag")
        )
    }

    @Test
    fun `setext heading underlines and HTML block Types 1 to 5 end paragraphs and suppress inner tags`() {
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
    fun `same-line @if colon-prefixed tag uses line leading indentation for sectionBaseIndent`() {
        val raw =
            """
                /// @if (flag(a)) { :@param x first line
                ///
                ///     @Override
                /// }
            """
                .trimIndent()

        val issues = mutableListOf<String>()
        val tokens = tokenize(raw, issues)
        assertEquals(emptyList(), issues)
        assertFalse(tokens.any { it == ("BLOCK_TAG_NAME" to "Override") })
        assertEquals(
            listOf(
                "BLOCK_TAG_START" to ":@",
                "BLOCK_TAG_NAME" to "param",
                "DESCRIPTION" to "x first line\n\n    @Override",
                "BRACE_CLOSE" to "}",
            ),
            tokens.takeLast(4),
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

        val beforeIndentedCodeInIf =
            """
                /// @if (flag(a)) {
                ///     :@param x
                ///     # Heading with `
                ///         ` }
                ///     :@hide
                /// }
            """
                .trimIndent()
        val ifIssues = mutableListOf<String>()
        val ifTokens = tokenize(beforeIndentedCodeInIf, ifIssues)
        assertEquals(emptyList(), ifIssues)
        assertTrue(ifTokens.any { it == ("BLOCK_TAG_NAME" to "hide") })
        assertEquals("BRACE_CLOSE" to "}", ifTokens.last())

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
    fun `closing inline @if refreshes root base indent for subsequent constructs on same line`() {
        val adjacentInlineIfs =
            """
                /// {@if (flag(a)) {
                ///     text
                /// }} {@if (flag(b)) {
                /// Intro:
                ///
                ///     @Override
                /// }}
                /// @return ok
            """
                .trimIndent()
        val adjacentIssues = mutableListOf<String>()
        val adjacentTokens = tokenize(adjacentInlineIfs, adjacentIssues)
        assertEquals(emptyList(), adjacentIssues)
        assertFalse(adjacentTokens.any { it == ("BLOCK_TAG_NAME" to "Override") })
        assertEquals("BLOCK_TAG_NAME" to "return", adjacentTokens[adjacentTokens.size - 2])

        val backtickAfterInlineIf =
            """
                /// {@if (flag(a)) {
                ///     text
                /// }} `foo
                ///     ```
                /// @Override `
                /// @return ok
            """
                .trimIndent()
        val backtickIssues = mutableListOf<String>()
        val backtickTokens = tokenize(backtickAfterInlineIf, backtickIssues)
        assertEquals(emptyList(), backtickIssues)
        assertFalse(backtickTokens.any { it == ("BLOCK_TAG_NAME" to "Override") })
        assertEquals("BLOCK_TAG_NAME" to "return", backtickTokens[backtickTokens.size - 2])
    }

    @Test
    fun `closing inline @if branch unwinds containers opened inside that branch`() {
        val listClosedAtElse =
            """
                /// {@if (flag(a)) {
                /// - item } else {
                ///   @param x bad
                /// }}
            """
                .trimIndent()
        val elseIssues = mutableListOf<String>()
        tokenize(listClosedAtElse, elseIssues)
        assertEquals(1, elseIssues.size)
        assertTrue(elseIssues[0].contains("block tag '@param' cannot be used inside an inline tag"))

        val listClosedAtTagEnd =
            """
                /// {@if (flag(a)) {
                /// - item }}
                ///   @param x ok
            """
                .trimIndent()
        val endIssues = mutableListOf<String>()
        assertEquals(
            listOf(
                "DESCRIPTION" to "{@if (flag(a)) {\n- item }}",
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "param",
                "DESCRIPTION" to "x ok",
            ),
            tokenize(listClosedAtTagEnd, endIssues),
        )
        assertEquals(emptyList(), endIssues)

        // Counterfactual: a container enclosing the inline `@if` stays open after `}}`.
        val outerListPreserved =
            """
                /// - outer
                ///   {@if (flag(a)) {
                ///   - inner }}
                ///   @Override
                /// @return ok
            """
                .trimIndent()
        val outerIssues = mutableListOf<String>()
        val outerTokens = tokenize(outerListPreserved, outerIssues)
        assertEquals(emptyList(), outerIssues)
        assertFalse(outerTokens.any { it == ("BLOCK_TAG_NAME" to "Override") })
        assertEquals("BLOCK_TAG_NAME" to "return", outerTokens[outerTokens.size - 2])
    }

    @Test
    fun `inline @if condition skips double-quoted string literals across single and multiple lines`() {
        val validCases =
            listOf(
                """
                    /// @if (flag(a)) {
                    ///     :@return {@if (surface("}")) { text }}
                    ///     :@hide
                    /// }
                """
                    .trimIndent(),
                """
                    /// @if (flag(a)) {
                    ///     :@return {@if (surface("{") && surface("`")) { text }}
                    ///     :@hide
                    /// }
                """
                    .trimIndent(),
                """
                    /// @if (flag(a)) {
                    ///     :@return {@if (surface("\"}") && surface("\\")) { text }}
                    ///     :@hide
                    /// }
                """
                    .trimIndent(),
                """
                    /// @if (flag(a)) {
                    ///     :@return {@if (flag(b) &&
                    ///         surface("}")) { text }}
                    ///     :@hide
                    /// }
                """
                    .trimIndent(),
                """
                    /// @if (flag(a)) {
                    ///     :@return {@if (surface("unclosed
                    ///         ) { text }}
                    ///     :@hide
                    /// }
                """
                    .trimIndent(),
                """
                    /// @if (flag(outer)) {
                    ///     :@return {@link Foo
                    ///     } {@if (surface("{")) { text }}
                    ///     :@hide
                    /// }
                """
                    .trimIndent(),
                """
                    /// @if (flag(a)) {
                    ///     :@return {@summary {@if (surface("}")) { text }}}
                    ///     :@hide
                    /// }
                """
                    .trimIndent(),
            )
        for (raw in validCases) {
            val issues = mutableListOf<String>()
            val tokens = tokenize(raw, issues)
            assertEquals(emptyList(), issues, "Unexpected issues for:\n$raw")
            assertTrue(tokens.any { it == ("BLOCK_TAG_NAME" to "hide") }, "Missing @hide in:\n$raw")
            assertEquals("BRACE_CLOSE" to "}", tokens.last(), "Missing closing brace in:\n$raw")
        }

        // Unclosed multi-line condition before a real block tag recovers instead of treating `}`
        // inside the quoted string as closing the `{@if`.
        val unclosedMultiLineCondition =
            """
                /// Broken {@if (flag(a) &&
                /// @param x surface("}")
            """
                .trimIndent()
        val unclosedIssues = mutableListOf<String>()
        assertEquals(
            listOf(
                "DESCRIPTION" to "Broken {@if (flag(a) &&",
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "param",
                "DESCRIPTION" to "x surface(\"}\")",
            ),
            tokenize(unclosedMultiLineCondition, unclosedIssues),
        )
        assertEquals(emptyList(), unclosedIssues)
    }

    @Test
    fun `inline @if branch starting with indented code block resolves minimum interior indent`() {
        val leadingIndentedAnnotation =
            """
                /// {@if (flag(a)) {
                ///         @Override
                ///         void foo() {}
                ///
                ///     Some prose.
                /// }}
                /// @return ok
            """
                .trimIndent()
        val annotationIssues = mutableListOf<String>()
        val annotationTokens = tokenize(leadingIndentedAnnotation, annotationIssues)
        assertEquals(emptyList(), annotationIssues)
        assertFalse(annotationTokens.any { it == ("BLOCK_TAG_NAME" to "Override") })
        assertEquals("BLOCK_TAG_NAME" to "return", annotationTokens[annotationTokens.size - 2])

        val leadingIndentedClosingBrace =
            """
                /// @if (flag(outer)) {
                ///     :@return {@if (flag(inner)) {
                ///             void f() {}
                ///             @Override
                ///
                ///         Text after indented code block.
                ///     }}
                ///     :@hide
                /// }
            """
                .trimIndent()
        val braceIssues = mutableListOf<String>()
        val braceTokens = tokenize(leadingIndentedClosingBrace, braceIssues)
        assertEquals(emptyList(), braceIssues)
        assertFalse(braceTokens.any { it == ("BLOCK_TAG_NAME" to "Override") })
        assertTrue(braceTokens.any { it == ("BLOCK_TAG_NAME" to "hide") })
        assertEquals("BRACE_CLOSE" to "}", braceTokens.last())

        val indentedBeforeShallowerLineThenBrace =
            """
                /// @if (flag(outer)) {
                ///     :@return {@if (flag(inner)) {
                ///             first
                ///         second
                ///
                ///             void f() {}
                ///             @Override
                ///     }}
                ///     :@hide
                /// }
            """
                .trimIndent()
        val stepDownIssues = mutableListOf<String>()
        val stepDownTokens = tokenize(indentedBeforeShallowerLineThenBrace, stepDownIssues)
        assertEquals(emptyList(), stepDownIssues)
        assertFalse(stepDownTokens.any { it == ("BLOCK_TAG_NAME" to "Override") })
        assertTrue(stepDownTokens.any { it == ("BLOCK_TAG_NAME" to "hide") })
        assertEquals("BRACE_CLOSE" to "}", stepDownTokens.last())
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

        // Resuming a blockquote after a lazy line keeps paragraph state active so a 4-space
        // indented line inside `>` is not misclassified as an indented code block.
        val resumedQuoteAfterLazy =
            """
                /// @if (flag(a)) {
                ///     :@return
                ///     > foo
                ///     lazy
                ///     >     {@code
                ///     > }
                ///     :@hide
                /// }
            """
                .trimIndent()
        val resumedQuoteIssues = mutableListOf<String>()
        val resumedQuoteTokens = tokenize(resumedQuoteAfterLazy, resumedQuoteIssues)
        assertEquals(emptyList(), resumedQuoteIssues)
        assertTrue(resumedQuoteTokens.any { it == ("BLOCK_TAG_NAME" to "hide") })
        assertEquals("BRACE_CLOSE" to "}", resumedQuoteTokens.last())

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

        // Block tags and `@if` closing `}` still close an unmatched blockquote immediately.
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

        val closeIfAfterQuote =
            """
                /// @if (flag(a)) {
                ///     :@param x
                ///     > foo
                /// }
            """
                .trimIndent()
        val closeIfIssues = mutableListOf<String>()
        val closeIfTokens = tokenize(closeIfAfterQuote, closeIfIssues)
        assertEquals(emptyList(), closeIfIssues)
        assertEquals("BRACE_CLOSE" to "}", closeIfTokens.last())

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

    @Test
    fun `whitespace between inline tag prefix and if is not treated as inline @if`() {
        // Use a tilde fence so an inline triple-backtick code span cannot mask the check.
        val raw =
            """
                /// {@ if (flag(a)) {
                ///     ~~~java
                ///     @Override
                ///     ~~~
                /// }}
            """
                .trimIndent()
        val issues = mutableListOf<String>()
        val tokens = tokenize(raw, issues)
        assertEquals(emptyList(), issues)
        assertTrue(tokens.any { it == ("BLOCK_TAG_NAME" to "Override") })
    }

    @Test
    fun `inline @if branch with balanced braces in leading indented code and fence`() {
        val raw =
            """
                /// {@if (flag(a)) {
                ///         void f() {}
                ///         @Override
                ///
                ///     ```java
                ///     @SuppressWarnings("all")
                ///     void g() {}
                ///     ```
                ///
                ///     Prose.
                /// }}
                /// @return result
            """
                .trimIndent()
        val issues = mutableListOf<String>()
        val tokens = tokenize(raw, issues)
        assertEquals(emptyList(), issues)
        assertFalse(tokens.any { it == ("BLOCK_TAG_NAME" to "Override") })
        assertFalse(tokens.any { it == ("BLOCK_TAG_NAME" to "SuppressWarnings") })
        assertEquals("BLOCK_TAG_NAME" to "return", tokens[tokens.size - 2])
    }

    @Test
    fun `block and inline @if conditions tokenize and, not, parentheses, and rejected operators`() {
        val blockCompound =
            """
                /// @if (not (flag(a.B) and surface("public"))) {
                ///     :@see Foo
                /// }
            """
                .trimIndent()
        val compoundIssues = mutableListOf<String>()
        assertEquals(
            listOf(
                "BLOCK_IF_TAG_START" to "@if",
                "PAREN_OPEN" to "(",
                "IDENTIFIER" to "not",
                "PAREN_OPEN" to "(",
                "IDENTIFIER" to "flag",
                "PAREN_OPEN" to "(",
                "IDENTIFIER" to "a",
                "DOT" to ".",
                "IDENTIFIER" to "B",
                "PAREN_CLOSE" to ")",
                "IDENTIFIER" to "and",
                "IDENTIFIER" to "surface",
                "PAREN_OPEN" to "(",
                "STRING_LITERAL" to "\"public\"",
                "PAREN_CLOSE" to ")",
                "PAREN_CLOSE" to ")",
                "PAREN_CLOSE" to ")",
                "BRACE_OPEN" to "{",
                "BLOCK_TAG_START" to ":@",
                "BLOCK_TAG_NAME" to "see",
                "DESCRIPTION" to "Foo",
                "BRACE_CLOSE" to "}",
            ),
            tokenize(blockCompound, compoundIssues),
        )
        assertEquals(emptyList(), compoundIssues)

        // `&&` and `!` are emitted as dedicated tokens so ExprBuilder reports targeted diagnostics.
        val blockRejectedOps =
            """
                /// @if (!flag(a) && flag(b)) {
                ///     :@see Foo
                /// }
            """
                .trimIndent()
        val rejectedIssues = mutableListOf<String>()
        assertEquals(
            listOf(
                "BLOCK_IF_TAG_START" to "@if",
                "PAREN_OPEN" to "(",
                "EXCLAMATION" to "!",
                "IDENTIFIER" to "flag",
                "PAREN_OPEN" to "(",
                "IDENTIFIER" to "a",
                "PAREN_CLOSE" to ")",
                "DOUBLE_AMPERSAND" to "&&",
                "IDENTIFIER" to "flag",
                "PAREN_OPEN" to "(",
                "IDENTIFIER" to "b",
                "PAREN_CLOSE" to ")",
                "PAREN_CLOSE" to ")",
                "BRACE_OPEN" to "{",
                "BLOCK_TAG_START" to ":@",
                "BLOCK_TAG_NAME" to "see",
                "DESCRIPTION" to "Foo",
                "BRACE_CLOSE" to "}",
            ),
            tokenize(blockRejectedOps, rejectedIssues),
        )
        assertEquals(emptyList(), rejectedIssues)

        // Multi-line inline `{@if}` with nested parens, `not`, and `and` keeps fence scanning.
        val inlineCompound =
            """
                /// {@if (not (flag(a)
                ///     and surface("public"))) {
                ///     ```java
                ///     // } @see NotATag
                ///     ```
                /// }}
                /// @return value
            """
                .trimIndent()
        val inlineIssues = mutableListOf<String>()
        val inlineTokens = tokenize(inlineCompound, inlineIssues)
        assertEquals(emptyList(), inlineIssues)
        assertEquals(
            listOf("DESCRIPTION", "BLOCK_TAG_START", "BLOCK_TAG_NAME", "DESCRIPTION"),
            inlineTokens.map { it.first },
        )
        assertEquals("return", inlineTokens[2].second)
    }

    @Test
    fun `mid-line colon block tags and nested @if inside @if match DocCommentLexer`() {
        val raw =
            """
                /// @if (flag(pkg.Flags.MY_FLAG)) { :@throws IllegalArgumentException
                ///     first reason. :@throws IllegalStateException
                ///     second via {@link
                ///     #helper(String)}. :@hide :@deprecated :@if (flag(pkg.Flags.INNER)) { :@see A :@see B } } else { :@see C :@see D }
            """
                .trimIndent()
        val issues = mutableListOf<String>()
        assertEquals(
            listOf(
                "BLOCK_IF_TAG_START" to "@if",
                "PAREN_OPEN" to "(",
                "IDENTIFIER" to "flag",
                "PAREN_OPEN" to "(",
                "IDENTIFIER" to "pkg",
                "DOT" to ".",
                "IDENTIFIER" to "Flags",
                "DOT" to ".",
                "IDENTIFIER" to "MY_FLAG",
                "PAREN_CLOSE" to ")",
                "PAREN_CLOSE" to ")",
                "BRACE_OPEN" to "{",
                "BLOCK_TAG_START" to ":@",
                "BLOCK_TAG_NAME" to "throws",
                "DESCRIPTION" to "IllegalArgumentException\n    first reason.",
                "BLOCK_TAG_START" to ":@",
                "BLOCK_TAG_NAME" to "throws",
                "DESCRIPTION" to
                    "IllegalStateException\n    second via {@link\n    #helper(String)}.",
                "BLOCK_TAG_START" to ":@",
                "BLOCK_TAG_NAME" to "hide",
                "BLOCK_TAG_START" to ":@",
                "BLOCK_TAG_NAME" to "deprecated",
                "BLOCK_IF_TAG_START" to ":@if",
                "PAREN_OPEN" to "(",
                "IDENTIFIER" to "flag",
                "PAREN_OPEN" to "(",
                "IDENTIFIER" to "pkg",
                "DOT" to ".",
                "IDENTIFIER" to "Flags",
                "DOT" to ".",
                "IDENTIFIER" to "INNER",
                "PAREN_CLOSE" to ")",
                "PAREN_CLOSE" to ")",
                "BRACE_OPEN" to "{",
                "BLOCK_TAG_START" to ":@",
                "BLOCK_TAG_NAME" to "see",
                "DESCRIPTION" to "A",
                "BLOCK_TAG_START" to ":@",
                "BLOCK_TAG_NAME" to "see",
                "DESCRIPTION" to "B",
                "BRACE_CLOSE" to "}",
                "BRACE_CLOSE" to "}",
                "IF_TAG_ELSE" to "else",
                "BRACE_OPEN" to "{",
                "BLOCK_TAG_START" to ":@",
                "BLOCK_TAG_NAME" to "see",
                "DESCRIPTION" to "C",
                "BLOCK_TAG_START" to ":@",
                "BLOCK_TAG_NAME" to "see",
                "DESCRIPTION" to "D",
                "BRACE_CLOSE" to "}",
            ),
            tokenize(raw, issues),
        )
        assertEquals(emptyList(), issues)

        // Multi-line indented `:@throws` with empty opening line matches mid-line `:@see` on the
        // following 4-space continuation line (same indent as `sectionBaseIndent`).
        val indentedEmptyOpening =
            """
                /// @if (flag(pkg.Flags.MY_FLAG)) {
                ///     :@throws
                ///     IllegalArgumentException reason. :@see Next
                /// }
            """
                .trimIndent()
        val indentedIssues = mutableListOf<String>()
        assertEquals(
            listOf(
                "BLOCK_IF_TAG_START" to "@if",
                "PAREN_OPEN" to "(",
                "IDENTIFIER" to "flag",
                "PAREN_OPEN" to "(",
                "IDENTIFIER" to "pkg",
                "DOT" to ".",
                "IDENTIFIER" to "Flags",
                "DOT" to ".",
                "IDENTIFIER" to "MY_FLAG",
                "PAREN_CLOSE" to ")",
                "PAREN_CLOSE" to ")",
                "BRACE_OPEN" to "{",
                "BLOCK_TAG_START" to ":@",
                "BLOCK_TAG_NAME" to "throws",
                "DESCRIPTION" to "\n    IllegalArgumentException reason.",
                "BLOCK_TAG_START" to ":@",
                "BLOCK_TAG_NAME" to "see",
                "DESCRIPTION" to "Next",
                "BRACE_CLOSE" to "}",
            ),
            tokenize(indentedEmptyOpening, indentedIssues),
        )
        assertEquals(emptyList(), indentedIssues)

        // Counterfactuals: `user:@host`, bare `@Nullable`, `:@123`, backtick code spans,
        // backslash-escaped `\:@see`, `{@code :@see}`, bare `{ :@see }`, and top-level ` :@see`
        // must NOT split as mid-line block tags.
        val nonMatching =
            """
                /// Top level :@see ignored.
                ///
                /// @if (flag(pkg.Flags.A)) {
                ///     :@return user:@host @Nullable :@123 `:@see code` \:@see esc {@code :@see tag} { :@see brace } :@
                /// }
            """
                .trimIndent()
        val nonMatchingIssues = mutableListOf<String>()
        val nonMatchingTokens = tokenize(nonMatching, nonMatchingIssues)
        assertEquals(emptyList(), nonMatchingIssues)
        assertEquals(
            listOf(
                "DESCRIPTION" to "Top level :@see ignored.",
                "BLOCK_IF_TAG_START" to "@if",
                "PAREN_OPEN" to "(",
                "IDENTIFIER" to "flag",
                "PAREN_OPEN" to "(",
                "IDENTIFIER" to "pkg",
                "DOT" to ".",
                "IDENTIFIER" to "Flags",
                "DOT" to ".",
                "IDENTIFIER" to "A",
                "PAREN_CLOSE" to ")",
                "PAREN_CLOSE" to ")",
                "BRACE_OPEN" to "{",
                "BLOCK_TAG_START" to ":@",
                "BLOCK_TAG_NAME" to "return",
                "DESCRIPTION" to
                    "user:@host @Nullable :@123 `:@see code` \\:@see esc {@code :@see tag} { :@see brace } :@",
                "BRACE_CLOSE" to "}",
            ),
            nonMatchingTokens,
        )

        // Counterfactuals inside open Markdown containers: continued blockquote, newly opened
        // blockquote, continued list item, and lazy blockquote continuation must keep `:@see`
        // inside `DESCRIPTION`, while line-start `:@see` or mid-line `:@see` after a blank line
        // still splits.
        val containerCases =
            listOf(
                """
                    /// @if (surface("a")) {
                    ///     :@return
                    ///     > line 1
                    ///     > :@see NotATag
                    /// }
                """
                    .trimIndent() to "\n    > line 1\n    > :@see NotATag",
                """
                    /// @if (surface("a")) {
                    ///     :@return
                    ///     > :@see NotATag
                    /// }
                """
                    .trimIndent() to "\n    > :@see NotATag",
                """
                    /// @if (surface("a")) {
                    ///     :@return
                    ///     - item 1
                    ///       :@see NotATag
                    /// }
                """
                    .trimIndent() to "\n    - item 1\n      :@see NotATag",
            )
        for ((containerRaw, expectedDescription) in containerCases) {
            val containerIssues = mutableListOf<String>()
            assertEquals(
                listOf(
                    "BLOCK_IF_TAG_START" to "@if",
                    "PAREN_OPEN" to "(",
                    "IDENTIFIER" to "surface",
                    "PAREN_OPEN" to "(",
                    "STRING_LITERAL" to "\"a\"",
                    "PAREN_CLOSE" to ")",
                    "PAREN_CLOSE" to ")",
                    "BRACE_OPEN" to "{",
                    "BLOCK_TAG_START" to ":@",
                    "BLOCK_TAG_NAME" to "return",
                    "DESCRIPTION" to expectedDescription,
                    "BRACE_CLOSE" to "}",
                ),
                tokenize(containerRaw, containerIssues),
            )
            assertEquals(emptyList(), containerIssues)
        }

        val lazyAndAfterBlank =
            """
                /// @if (surface("a")) {
                ///     :@return
                ///     > line 1
                ///     lazy :@see NotATag
                ///
                ///     after :@see RealTag
                /// }
            """
                .trimIndent()
        val lazyIssues = mutableListOf<String>()
        assertEquals(
            listOf(
                "BLOCK_IF_TAG_START" to "@if",
                "PAREN_OPEN" to "(",
                "IDENTIFIER" to "surface",
                "PAREN_OPEN" to "(",
                "STRING_LITERAL" to "\"a\"",
                "PAREN_CLOSE" to ")",
                "PAREN_CLOSE" to ")",
                "BRACE_OPEN" to "{",
                "BLOCK_TAG_START" to ":@",
                "BLOCK_TAG_NAME" to "return",
                "DESCRIPTION" to "\n    > line 1\n    lazy :@see NotATag\n\n    after",
                "BLOCK_TAG_START" to ":@",
                "BLOCK_TAG_NAME" to "see",
                "DESCRIPTION" to "RealTag",
                "BRACE_CLOSE" to "}",
            ),
            tokenize(lazyAndAfterBlank, lazyIssues),
        )
        assertEquals(emptyList(), lazyIssues)

        val lineStartAfterQuote =
            """
                /// @if (surface("a")) {
                ///     :@return
                ///     > line 1
                ///     :@see RealTag
                /// }
            """
                .trimIndent()
        val lineStartAfterQuoteIssues = mutableListOf<String>()
        assertEquals(
            listOf(
                "BLOCK_IF_TAG_START" to "@if",
                "PAREN_OPEN" to "(",
                "IDENTIFIER" to "surface",
                "PAREN_OPEN" to "(",
                "STRING_LITERAL" to "\"a\"",
                "PAREN_CLOSE" to ")",
                "PAREN_CLOSE" to ")",
                "BRACE_OPEN" to "{",
                "BLOCK_TAG_START" to ":@",
                "BLOCK_TAG_NAME" to "return",
                "DESCRIPTION" to "\n    > line 1",
                "BLOCK_TAG_START" to ":@",
                "BLOCK_TAG_NAME" to "see",
                "DESCRIPTION" to "RealTag",
                "BRACE_CLOSE" to "}",
            ),
            tokenize(lineStartAfterQuote, lineStartAfterQuoteIssues),
        )
        assertEquals(emptyList(), lineStartAfterQuoteIssues)

        // Unclosed `{@link` before a line containing a mid-line `:@if` whose condition string
        // holds `}` must not count the quoted `}` as closing `{@link`.
        val unclosedInlineBeforeMidLineIf =
            """
                /// @if (surface("a")) {
                ///     :@param x Broken {@link Foo
                ///     :@param y ok :@if (surface("}")) { :@see A }
                /// }
            """
                .trimIndent()
        val unclosedInlineIssues = mutableListOf<String>()
        assertEquals(
            listOf(
                "BLOCK_IF_TAG_START" to "@if",
                "PAREN_OPEN" to "(",
                "IDENTIFIER" to "surface",
                "PAREN_OPEN" to "(",
                "STRING_LITERAL" to "\"a\"",
                "PAREN_CLOSE" to ")",
                "PAREN_CLOSE" to ")",
                "BRACE_OPEN" to "{",
                "BLOCK_TAG_START" to ":@",
                "BLOCK_TAG_NAME" to "param",
                "DESCRIPTION" to "x Broken {@link Foo",
                "BLOCK_TAG_START" to ":@",
                "BLOCK_TAG_NAME" to "param",
                "DESCRIPTION" to "y ok",
                "BLOCK_IF_TAG_START" to ":@if",
                "PAREN_OPEN" to "(",
                "IDENTIFIER" to "surface",
                "PAREN_OPEN" to "(",
                "STRING_LITERAL" to "\"}\"",
                "PAREN_CLOSE" to ")",
                "PAREN_CLOSE" to ")",
                "BRACE_OPEN" to "{",
                "BLOCK_TAG_START" to ":@",
                "BLOCK_TAG_NAME" to "see",
                "DESCRIPTION" to "A",
                "BRACE_CLOSE" to "}",
                "BRACE_CLOSE" to "}",
            ),
            tokenize(unclosedInlineBeforeMidLineIf, unclosedInlineIssues),
        )
        assertEquals(emptyList(), unclosedInlineIssues)
    }

    @Test
    fun `unclosed top-level inline tag skips mid-line colon @if conditions inside block @if`() {
        val expectedNestedTokens =
            listOf(
                "DESCRIPTION" to "Broken {@link Foo",
                "BLOCK_IF_TAG_START" to "@if",
                "PAREN_OPEN" to "(",
                "IDENTIFIER" to "surface",
                "PAREN_OPEN" to "(",
                "STRING_LITERAL" to "\"a\"",
                "PAREN_CLOSE" to ")",
                "PAREN_CLOSE" to ")",
                "BRACE_OPEN" to "{",
                "BLOCK_TAG_START" to ":@",
                "BLOCK_TAG_NAME" to "param",
                "DESCRIPTION" to "y ok",
                "BLOCK_IF_TAG_START" to ":@if",
                "PAREN_OPEN" to "(",
                "IDENTIFIER" to "surface",
                "PAREN_OPEN" to "(",
                "STRING_LITERAL" to "\"}\"",
                "PAREN_CLOSE" to ")",
                "PAREN_CLOSE" to ")",
                "BRACE_OPEN" to "{",
                "BLOCK_TAG_START" to ":@",
                "BLOCK_TAG_NAME" to "see",
                "DESCRIPTION" to "A",
                "BRACE_CLOSE" to "}",
                "BRACE_CLOSE" to "}",
            )

        val singleLineNestedIf =
            """
                /// Broken {@link Foo
                /// @if (surface("a")) {
                ///     :@param y ok :@if (surface("}")) { :@see A }
                /// }
            """
                .trimIndent()

        val multiLineNestedIf =
            """
                /// Broken {@link Foo
                /// @if (surface("a")) {
                ///     :@param y ok :@if (surface("}")) {
                ///         :@see A
                ///     }
                /// }
            """
                .trimIndent()

        val singleLineOuterIf =
            """
                /// Broken {@link Foo
                /// @if (surface("a")) { :@param y ok :@if (surface("}")) { :@see A } }
            """
                .trimIndent()

        for (raw in listOf(singleLineNestedIf, multiLineNestedIf, singleLineOuterIf)) {
            val issues = mutableListOf<String>()
            assertEquals(expectedNestedTokens, tokenize(raw, issues))
            assertEquals(emptyList(), issues)
        }

        // `else` branch following a closed top-level `@if` true branch must re-enter block-`@if`
        // tracking so mid-line `:@if` conditions inside `else` are also skipped.
        val elseBranchNestedIf =
            """
                /// Broken {@link Foo
                /// @if (surface("a")) {
                ///     :@see B
                /// } else {
                ///     :@param y ok :@if (surface("}")) { :@see A }
                /// }
            """
                .trimIndent()
        val elseIssues = mutableListOf<String>()
        assertEquals(
            listOf(
                "DESCRIPTION" to "Broken {@link Foo",
                "BLOCK_IF_TAG_START" to "@if",
                "PAREN_OPEN" to "(",
                "IDENTIFIER" to "surface",
                "PAREN_OPEN" to "(",
                "STRING_LITERAL" to "\"a\"",
                "PAREN_CLOSE" to ")",
                "PAREN_CLOSE" to ")",
                "BRACE_OPEN" to "{",
                "BLOCK_TAG_START" to ":@",
                "BLOCK_TAG_NAME" to "see",
                "DESCRIPTION" to "B",
                "BRACE_CLOSE" to "}",
                "IF_TAG_ELSE" to "else",
                "BRACE_OPEN" to "{",
                "BLOCK_TAG_START" to ":@",
                "BLOCK_TAG_NAME" to "param",
                "DESCRIPTION" to "y ok",
                "BLOCK_IF_TAG_START" to ":@if",
                "PAREN_OPEN" to "(",
                "IDENTIFIER" to "surface",
                "PAREN_OPEN" to "(",
                "STRING_LITERAL" to "\"}\"",
                "PAREN_CLOSE" to ")",
                "PAREN_CLOSE" to ")",
                "BRACE_OPEN" to "{",
                "BLOCK_TAG_START" to ":@",
                "BLOCK_TAG_NAME" to "see",
                "DESCRIPTION" to "A",
                "BRACE_CLOSE" to "}",
                "BRACE_CLOSE" to "}",
            ),
            tokenize(elseBranchNestedIf, elseIssues),
        )
        assertEquals(emptyList(), elseIssues)

        // Two-level nested `:@if` inside a top-level `@if`: closing the inner `:@if` must leave the
        // outer `@if` active for a subsequent mid-line `:@if`.
        val twoLevelsDeepNestedIf =
            """
                /// Broken {@link Foo
                /// @if (surface("a")) {
                ///     :@if (surface("b")) {
                ///         :@see B
                ///     }
                ///     :@param y ok :@if (surface("}")) { :@see A }
                /// }
            """
                .trimIndent()
        val nestedIssues = mutableListOf<String>()
        assertEquals(
            listOf(
                "DESCRIPTION" to "Broken {@link Foo",
                "BLOCK_IF_TAG_START" to "@if",
                "PAREN_OPEN" to "(",
                "IDENTIFIER" to "surface",
                "PAREN_OPEN" to "(",
                "STRING_LITERAL" to "\"a\"",
                "PAREN_CLOSE" to ")",
                "PAREN_CLOSE" to ")",
                "BRACE_OPEN" to "{",
                "BLOCK_IF_TAG_START" to ":@if",
                "PAREN_OPEN" to "(",
                "IDENTIFIER" to "surface",
                "PAREN_OPEN" to "(",
                "STRING_LITERAL" to "\"b\"",
                "PAREN_CLOSE" to ")",
                "PAREN_CLOSE" to ")",
                "BRACE_OPEN" to "{",
                "BLOCK_TAG_START" to ":@",
                "BLOCK_TAG_NAME" to "see",
                "DESCRIPTION" to "B",
                "BRACE_CLOSE" to "}",
                "BLOCK_TAG_START" to ":@",
                "BLOCK_TAG_NAME" to "param",
                "DESCRIPTION" to "y ok",
                "BLOCK_IF_TAG_START" to ":@if",
                "PAREN_OPEN" to "(",
                "IDENTIFIER" to "surface",
                "PAREN_OPEN" to "(",
                "STRING_LITERAL" to "\"}\"",
                "PAREN_CLOSE" to ")",
                "PAREN_CLOSE" to ")",
                "BRACE_OPEN" to "{",
                "BLOCK_TAG_START" to ":@",
                "BLOCK_TAG_NAME" to "see",
                "DESCRIPTION" to "A",
                "BRACE_CLOSE" to "}",
                "BRACE_CLOSE" to "}",
            ),
            tokenize(twoLevelsDeepNestedIf, nestedIssues),
        )
        assertEquals(emptyList(), nestedIssues)
    }

    @Test
    fun `list-item-nested multi-line inline @if strips list indent when computing branch base indent`() {
        val insideBlockIf =
            """
                /// @if (flag(outer)) { :@return
                /// - outer
                ///   {@if (flag(inner)) {
                ///       text1
                ///       text2}}
                ///
                /// after :@see RealTag
                /// }
            """
                .trimIndent()
        val blockIfIssues = mutableListOf<String>()
        val blockIfTokens = tokenize(insideBlockIf, blockIfIssues)
        assertEquals(emptyList(), blockIfIssues)
        assertEquals(
            listOf(
                "BLOCK_TAG_START" to ":@",
                "BLOCK_TAG_NAME" to "see",
                "DESCRIPTION" to "RealTag",
                "BRACE_CLOSE" to "}",
            ),
            blockIfTokens.takeLast(4),
        )

        val topLevel =
            """
                /// - outer
                ///   {@if (flag(a)) {
                ///       text1
                ///       text2}}
                /// @param x closes } and }
            """
                .trimIndent()
        val topLevelIssues = mutableListOf<String>()
        assertEquals(
            listOf(
                "DESCRIPTION" to "- outer\n  {@if (flag(a)) {\n      text1\n      text2}}",
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "param",
                "DESCRIPTION" to "x closes } and }",
            ),
            tokenize(topLevel, topLevelIssues),
        )
        assertEquals(emptyList(), topLevelIssues)

        // Closing `}}` at column 0 (exiting the list item) is excluded from `minIndent`, while a
        // non-blank interior line exiting the list item resets `minIndent` to `0` so the leading
        // 4-space-indented annotation remains an indented code block.
        val exitingInteriorLine =
            """
                /// - outer
                ///   {@if (flag(a)) {
                ///       `code
                ///  @param x bad
                ///  `
                /// }}
                /// @return ok
            """
                .trimIndent()
        val exitingIssues = mutableListOf<String>()
        val exitingTokens = tokenize(exitingInteriorLine, exitingIssues)
        assertEquals(1, exitingIssues.size)
        assertTrue(
            exitingIssues[0].contains("block tag '@param' cannot be used inside an inline tag")
        )
        assertEquals(
            listOf(
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "return",
                "DESCRIPTION" to "ok",
            ),
            exitingTokens.takeLast(3),
        )
    }

    @Test
    fun `mid-line bare @if does not skip condition when checking for closing inline brace`() {
        val raw =
            """
                /// {@link Foo
                /// @param x see @if ("}")
                /// @return ok
            """
                .trimIndent()
        val issues = mutableListOf<String>()
        assertEquals(
            listOf(
                "DESCRIPTION" to "{@link Foo\n@param x see @if (\"}\")",
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "return",
                "DESCRIPTION" to "ok",
            ),
            tokenize(raw, issues),
        )
        assertEquals(1, issues.size)
        assertTrue(issues[0].contains("block tag '@param' cannot be used inside an inline tag"))
    }

    @Test
    fun `unbalanced closing brace inside blockquote or list item does not close block @if`() {
        for (marker in listOf(">", "-")) {
            val raw =
                """
                    /// @if (flag(a)) {
                    ///     :@return
                    ///     $marker }
                    ///     :@hide
                    /// }
                """
                    .trimIndent()
            val issues = mutableListOf<String>()
            val tokens = tokenize(raw, issues)
            assertEquals(emptyList(), issues, "marker=$marker")
            assertTrue(tokens.any { it == ("BLOCK_TAG_NAME" to "hide") }, "marker=$marker")
            assertEquals("BRACE_CLOSE" to "}", tokens.last(), "marker=$marker")
        }
    }

    @Test
    fun `top-level colon @if does not skip condition when checking for closing inline brace`() {
        val raw =
            """
                /// {@link Foo
                /// @param x see :@if (surface("}"))
                /// @return ok
            """
                .trimIndent()
        val issues = mutableListOf<String>()
        assertEquals(
            listOf(
                "DESCRIPTION" to "{@link Foo\n@param x see :@if (surface(\"}\"))",
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "return",
                "DESCRIPTION" to "ok",
            ),
            tokenize(raw, issues),
        )
        assertEquals(1, issues.size)
        assertTrue(issues[0].contains("block tag '@param' cannot be used inside an inline tag"))
    }

    @Test
    fun `closing container enclosing inline @if clamps unwindContainerDepth and containerDepth`() {
        val leakedContainer =
            """
                /// - outer
                ///   {@if (flag(a)) {
                ///   text
                ///
                /// - newItem }}
                ///   @return realReturnTag
            """
                .trimIndent()
        val leakedIssues = mutableListOf<String>()
        val leakedTokens = tokenize(leakedContainer, leakedIssues)
        assertEquals(emptyList(), leakedIssues)
        assertEquals(
            listOf(
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "return",
                "DESCRIPTION" to "realReturnTag",
            ),
            leakedTokens.takeLast(3),
        )

        val rebindElse =
            """
                /// @if (flag(outer)) {
                ///     :@return
                ///     > {@if (flag(inner)) {
                ///     > text
                ///
                ///     } else {
                ///     - item
                ///
                ///           x }
                ///     }}
                ///     :@hide
                /// }
            """
                .trimIndent()
        val rebindIssues = mutableListOf<String>()
        val rebindTokens = tokenize(rebindElse, rebindIssues)
        assertEquals(emptyList(), rebindIssues)
        assertTrue(rebindTokens.any { it == ("BLOCK_TAG_NAME" to "hide") })
        assertEquals("BRACE_CLOSE" to "}", rebindTokens.last())
    }

    @Test
    fun `bare opening brace on ATX heading inside inline @if stays balanced across lines`() {
        val raw =
            """
                /// {@if (flag(a)) {
                ///     # Heading {
                ///     body }
                ///     ```java
                ///     @Override
                ///     ```
                /// }}
                /// @return ok
            """
                .trimIndent()
        val issues = mutableListOf<String>()
        val tokens = tokenize(raw, issues)
        assertEquals(emptyList(), issues)
        assertEquals(
            listOf(
                "BLOCK_TAG_START" to "@",
                "BLOCK_TAG_NAME" to "return",
                "DESCRIPTION" to "ok",
            ),
            tokens.takeLast(3),
        )
    }

    @Test
    fun `inline @if condition inside @code agrees between scan and closing-brace lookahead`() {
        val unclosed =
            """
                /// {@code
                /// @param x {@if (surface("}"))
                /// @return ok
            """
                .trimIndent()
        val unclosedIssues = mutableListOf<String>()
        val unclosedTokens = tokenize(unclosed, unclosedIssues)
        assertEquals(emptyList(), unclosedIssues)
        assertTrue(unclosedTokens.any { it == ("BLOCK_TAG_NAME" to "param") })
        assertTrue(unclosedTokens.any { it == ("BLOCK_TAG_NAME" to "return") })

        val closed =
            """
                /// {@code
                /// @param x {@if (surface("{"))} }
                /// @return ok
            """
                .trimIndent()
        val closedIssues = mutableListOf<String>()
        tokenize(closed, closedIssues)
        assertEquals(1, closedIssues.size)
        assertTrue(
            closedIssues[0].contains("block tag '@param' cannot be used inside an inline tag")
        )
    }
}
