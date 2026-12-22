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

package com.android.tools.metalava.model.source.doc

import com.android.tools.metalava.model.parser.SharedTokenType
import com.android.tools.metalava.model.parser.Token
import com.android.tools.metalava.model.parser.TokenType
import com.android.tools.metalava.model.source.SourceModelIssues

/** Token types produced by [DocCommentLexer]. */
internal object DocCommentTokenType {
    /**
     * A span of description content (either the main description before any block tags or the
     * description body of a block tag), with trailing whitespace trimmed.
     */
    val DESCRIPTION = TokenType("DESCRIPTION")

    /**
     * The `@` character introducing a top-level block tag, or `:@` introducing a block tag
     * encapsulated within an `@if` clause.
     */
    val BLOCK_TAG_START = TokenType("BLOCK_TAG_START")

    /** The alphabetical name (`[a-zA-Z]+`) of a block tag immediately following `@` or `:@`. */
    val BLOCK_TAG_NAME = TokenType("BLOCK_TAG_NAME")

    /** The `@if` (top-level) or `:@if` (nested) prefix introducing a conditional block tag. */
    val BLOCK_IF_TAG_START = TokenType("BLOCK_IF_TAG_START")

    /** The `else` keyword in a conditional `@if` block tag. */
    val IF_TAG_ELSE = IF_TAG_ELSE_TOKEN

    /** An opening parenthesis `(`. */
    val PAREN_OPEN = SharedTokenType.PAREN_OPEN

    /** A closing parenthesis `)`. */
    val PAREN_CLOSE = SharedTokenType.PAREN_CLOSE

    /** An opening curly brace `{`. */
    val BRACE_OPEN = SharedTokenType.BRACE_OPEN

    /** A closing curly brace `}`. */
    val BRACE_CLOSE = SharedTokenType.BRACE_CLOSE

    /** An identifier in a conditional expression (e.g. function or flag name). */
    val IDENTIFIER = SharedTokenType.IDENTIFIER

    /** A string literal in a conditional expression (e.g. surface name). */
    val STRING_LITERAL = SharedTokenType.STRING_LITERAL

    /** A dot `.` separator in a qualified identifier. */
    val DOT = SharedTokenType.DOT

    /** A `&&` operator in a conditional expression (diagnosed in favor of `and`). */
    val DOUBLE_AMPERSAND = DOUBLE_AMPERSAND_TOKEN

    /** A `!` operator in a conditional expression (diagnosed in favor of `not`). */
    val EXCLAMATION = SharedTokenType.EXCLAMATION

    /** End of input marker. */
    val EOF = SharedTokenType.EOF
}

/**
 * Coarse-grained modal lexer that partitions the body of a documentation comment into description
 * spans, block tags, and conditional `@if` block tag structures without parsing inline content.
 *
 * Scanning only for line-starting block tags and `@if` structure allows [DocCommentParser] to wrap
 * each active description span in a [LazyContentSupplier], deferring fine-grained
 * [com.android.tools.metalava.model.source.javadoc.JavadocLexer] and
 * [com.android.tools.metalava.model.source.javadoc.JavadocParser] execution until a section's
 * content is actually requested.
 *
 * Within `@if { ... } else { ... }` clauses, inner block tags must be prefixed with `:` (e.g.
 * `:@see`, `:@deprecated`) so external tools such as `javac` and Error Prone do not interpret them
 * as standalone top-level block tags. Unprefixed block tags inside `@if`, `:`-prefixed block tags
 * outside `@if`, and block tags placed inside inline `{@...}` tags are reported via [reporter] as
 * [SourceModelIssues.INVALID_JAVADOC] and recovered.
 *
 * @param text the full documentation comment text.
 * @param startInclusive the start offset of the comment body (after `/**`, if present).
 * @param endExclusive the exclusive end offset of the comment body (before `*/`, if present).
 * @param reporter reporter used for lexical syntax diagnostics.
 */
internal class DocCommentLexer(
    text: String,
    startInclusive: Int = 0,
    endExclusive: Int = text.length,
    reporter: DocumentationIssueReporter = DocumentationIssueReporter.THROWING,
) :
    AbstractBlockTagLexer(
        text,
        startInclusive,
        endExclusive,
        reporter,
    ) {

    /**
     * Scans forward from [index] until the next line-starting block tag, a mid-line `:@<tag>` (or
     * `:@if`) preceded by horizontal whitespace when [ifDepth] > 0 and braces are balanced, the
     * closing `}` of an enclosing `@if` branch (when [ifDepth] > 0 and braces are balanced), or
     * [endExclusive].
     */
    override fun tokenizeDescription(): Token {
        val descStart = index
        var branchBraceDepth = 0
        var inlineTagBraceDepth = 0

        while (index < endExclusive) {
            if (atLineStart) {
                if (inlineTagBraceDepth > 0) {
                    val atOffset = findBlockTagStartAtLine(index)
                    val atIfClosingBrace =
                        atOffset < 0 &&
                            ifDepth > 0 &&
                            branchBraceDepth == inlineTagBraceDepth &&
                            findClosingBraceAtLine(index) >= 0
                    if (
                        (atOffset >= 0 || atIfClosingBrace) &&
                            !hasClosingInlineBrace(index, inlineTagBraceDepth, branchBraceDepth)
                    ) {
                        // The preceding `{@...` inline tag was never closed before a subsequent
                        // real block tag or enclosing `@if` branch `}`; reset inline tag depth so
                        // subsequent block tags (such as `@param` or `@hide`) and `@if` branch
                        // delimiters are still recognized, leaving `JavadocParser` to report
                        // `UnclosedInlineTag` on the truncated description.
                        if (ifDepth > 0) {
                            branchBraceDepth -= inlineTagBraceDepth
                        }
                        inlineTagBraceDepth = 0
                    } else {
                        // Inside a closed inline `{@...}` tag, line-starting block tags are
                        // invalid. Report each offending tag and keep scanning until the inline tag
                        // closes so the tag does not prematurely split the description or leak out
                        // as an unconditional top-level BlockTagSection.
                        if (atOffset >= 0) {
                            reportBlockTagInsideInlineTag(atOffset)
                        }
                        atLineStart = false
                    }
                }
                if (atLineStart) {
                    if (branchBraceDepth == 0) {
                        // Only recognize a line-starting block tag or closing `}` when
                        // `branchBraceDepth == 0` so `}` inside a multi-line `{ ... }` block does
                        // not prematurely close the enclosing `@if` branch.
                        if (ifDepth > 0) {
                            // End the preceding description at `index` (the start of this line) so
                            // the closing line's leading indentation and `*` are not included in
                            // the description span.
                            val braceOffset = findClosingBraceAtLine(index)
                            if (braceOffset >= 0) {
                                val trimmedEnd = trimTrailingWhitespace(descStart, index)
                                index = braceOffset
                                mode = BlockTagLexerMode.IF_BRANCH
                                return if (trimmedEnd > descStart) {
                                    createToken(
                                        DocCommentTokenType.DESCRIPTION,
                                        descStart,
                                        trimmedEnd,
                                    )
                                } else {
                                    tokenizeIfBranch()
                                }
                            }
                        }

                        // End the preceding description at `index` (the start of this line) rather
                        // than `atOffset` so leading indentation and `*` on the block tag's line
                        // are excluded from the preceding description span.
                        val atOffset = findBlockTagStartAtLine(index)
                        if (atOffset >= 0) {
                            val trimmedEnd = trimTrailingWhitespace(descStart, index)
                            index = atOffset
                            mode = BlockTagLexerMode.BLOCK_TAG_START
                            return if (trimmedEnd > descStart) {
                                createToken(
                                    DocCommentTokenType.DESCRIPTION,
                                    descStart,
                                    trimmedEnd,
                                )
                            } else {
                                tokenizeBlockTagStart()
                            }
                        }
                        atLineStart = false
                    } else {
                        atLineStart = false
                    }
                }
            }

            // Advance across the current line, tracking balanced braces for inline `{@...}` tags
            // and enclosing `@if` branches (when `ifDepth > 0`), while keeping bare `{` and `}` in
            // top-level prose unbalanced.
            val c = text[index]
            if (c == '\n') {
                index++
                atLineStart = true
            } else if (c == '\r') {
                if (index + 1 < endExclusive && text[index + 1] == '\n') {
                    index += 2
                } else {
                    index++
                }
                atLineStart = true
            } else if (c == '{') {
                if (ifDepth > 0) branchBraceDepth++
                if (inlineTagBraceDepth > 0) {
                    inlineTagBraceDepth++
                    index++
                } else if (isInlineTagStartAt(index)) {
                    inlineTagBraceDepth = 1
                    index += 2
                } else {
                    index++
                }
            } else if (c == '}') {
                if (inlineTagBraceDepth > 0) inlineTagBraceDepth--
                if (ifDepth > 0) {
                    if (branchBraceDepth > 0) {
                        branchBraceDepth--
                        index++
                    } else {
                        val trimmedEnd = trimTrailingWhitespace(descStart, index)
                        mode = BlockTagLexerMode.IF_BRANCH
                        return if (trimmedEnd > descStart) {
                            createToken(
                                DocCommentTokenType.DESCRIPTION,
                                descStart,
                                trimmedEnd,
                            )
                        } else {
                            tokenizeIfBranch()
                        }
                    }
                } else {
                    index++
                }
            } else if (
                c == ':' &&
                    ifDepth > 0 &&
                    inlineTagBraceDepth == 0 &&
                    branchBraceDepth == 0 &&
                    index > startInclusive &&
                    isHorizontalWhitespace(text[index - 1]) &&
                    isColonBlockTagAt(index)
            ) {
                // Recognize `:@<tag>` (and nested `:@if`) pulled mid-line inside an `@if` branch
                // (e.g. when `google-java-format` reflows block tags onto the same line). Requiring
                // the `:` prefix and preceding horizontal whitespace avoids splitting on bare `@`
                // annotations/emails or `user:@host` in prose.
                val trimmedEnd = trimTrailingWhitespace(descStart, index)
                mode = BlockTagLexerMode.BLOCK_TAG_START
                return if (trimmedEnd > descStart) {
                    createToken(
                        DocCommentTokenType.DESCRIPTION,
                        descStart,
                        trimmedEnd,
                    )
                } else {
                    tokenizeBlockTagStart()
                }
            } else {
                index++
            }
        }

        val trimmedEnd = trimTrailingWhitespace(descStart, endExclusive)
        if (ifDepth > 0) {
            mode = BlockTagLexerMode.IF_BRANCH
        }
        return if (trimmedEnd > descStart) {
            createToken(
                DocCommentTokenType.DESCRIPTION,
                descStart,
                trimmedEnd,
            )
        } else {
            Token.NONE
        }
    }

    /**
     * Checks whether the line starting at [lineStart] begins with `\h*\*?\h*:?@[a-zA-Z]`.
     *
     * @return the index of `:` or `@` if matched, or `-1` otherwise.
     */
    private fun findBlockTagStartAtLine(lineStart: Int): Int {
        val p = skipLinePrefix(lineStart)
        return if (isBlockTagAt(p)) p else -1
    }

    /**
     * Checks whether the line starting at [lineStart] begins with `\h*\*?\h*\}`.
     *
     * @return the index of `}` if matched, or `-1` otherwise.
     */
    private fun findClosingBraceAtLine(lineStart: Int): Int {
        val p = skipLinePrefix(lineStart)
        return if (p < endExclusive && text[p] == '}') p else -1
    }

    /** Skips `\h*\*?\h*` starting at [lineStart] and returns the resulting index. */
    private fun skipLinePrefix(lineStart: Int): Int {
        var p = lineStart
        while (p < endExclusive && isHorizontalWhitespace(text[p])) {
            p++
        }
        if (p < endExclusive && text[p] == '*') {
            p++
        }
        while (p < endExclusive && isHorizontalWhitespace(text[p])) {
            p++
        }
        return p
    }

    /**
     * Returns `true` if the currently open inline tag(s) at [fromIndex] have matching closing `}`
     * brace(s) before any enclosing `@if` branches close and before [endExclusive].
     */
    private fun hasClosingInlineBrace(
        fromIndex: Int,
        currentInlineDepth: Int,
        currentBranchDepth: Int,
    ): Boolean {
        var depth = if (ifDepth > 0) currentBranchDepth + ifDepth else currentInlineDepth
        var i = fromIndex
        while (i < endExclusive) {
            when (text[i]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return true
                }
            }
            i++
        }
        return false
    }
}
