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
}
