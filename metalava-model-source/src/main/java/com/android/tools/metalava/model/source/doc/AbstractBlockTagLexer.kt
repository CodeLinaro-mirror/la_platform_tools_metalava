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

import com.android.tools.metalava.model.parser.Token
import com.android.tools.metalava.model.source.SourceModelIssues

/**
 * Shared base class for coarse-grained modal block-tag documentation lexers such as
 * [DocCommentLexer].
 *
 * Provides the shared state machine and helper methods for tokenizing block tag prefixes (`@` /
 * `:@`), block tag names, and conditional `@if (<expr>) { ... } else { ... }` block tag structures,
 * leaving description-span scanning to subclasses via [tokenizeDescription].
 *
 * @param text the full documentation comment text.
 * @param startInclusive the inclusive start offset of the comment body in [text].
 * @param endExclusive the exclusive end offset of the comment body in [text].
 * @param reporter reporter used for lexical syntax diagnostics.
 */
internal abstract class AbstractBlockTagLexer(
    text: String,
    startInclusive: Int = 0,
    endExclusive: Int = text.length,
    reporter: DocumentationIssueReporter = DocumentationIssueReporter.THROWING,
) :
    AbstractDocLexer(
        text,
        startInclusive,
        endExclusive,
        reporter,
    ) {

    /** Lexical modes shared by coarse block-tag documentation lexers. */
    protected enum class BlockTagLexerMode {
        /**
         * Scanning description text until a line-starting block tag, a mid-line `:@<tag>` / `:@if`
         * or closing `}` inside `@if`, or EOF.
         */
        DESCRIPTION,

        /** Positioned at `@` or `:@` of a matched block tag or `@if` tag. */
        BLOCK_TAG_START,

        /** Positioned at the tag name immediately following `@` or `:@`. */
        BLOCK_TAG_NAME,

        /** Inside `@if` before the true branch `{`, expecting `(<expr>)` and `{`. */
        IF_TAG,

        /** Inside the parenthesized condition expression of `@if (<expr>)`. */
        EXPR,

        /** Inside `{ ... }` of an `@if` or `else` branch, expecting `:@<tag>`, `:@if`, or `}`. */
        IF_BRANCH,

        /**
         * Immediately after `}` of an `@if` true branch, checking for an optional `else` keyword.
         */
        IF_AFTER_TRUE_BRANCH,

        /** Immediately after `else` in an `@if` block tag, expecting `{`. */
        IF_ELSE_TAG,
    }

    /** Current lexical mode. */
    protected var mode: BlockTagLexerMode = BlockTagLexerMode.DESCRIPTION

    /**
     * Whether the lexer is logically at the start of a new line (either [startInclusive] or after
     * crossing a `\n`, `\r\n`, or `\r` line break). Note that [tokenizeIfAfterTrueBranch] may set
     * this to `true` after [skipWhitespaceAndNewlines] has already consumed the new line's leading
     * margin and horizontal whitespace, so subclasses requiring raw column offsets must rewind
     * [index] to the preceding line break.
     */
    protected var atLineStart: Boolean = true

    /** Nesting depth of enclosing `@if { ... }` or `else { ... }` branch bodies. */
    protected var ifDepth: Int = 0
        private set

    /**
     * Bitmask recording whether each active `@if` nesting level `d` (`0 <= d < ifDepth`) is inside
     * an `else` branch (`1L shl d`) rather than a `true` branch (`0L`).
     */
    private var inElseBranchMask: Long = 0L

    override fun exitExpr() {
        mode = BlockTagLexerMode.IF_TAG
    }

    override fun nextToken(): Token {
        while (index < endExclusive) {
            val token =
                when (mode) {
                    BlockTagLexerMode.DESCRIPTION -> tokenizeDescription()
                    BlockTagLexerMode.BLOCK_TAG_START -> tokenizeBlockTagStart()
                    BlockTagLexerMode.BLOCK_TAG_NAME -> tokenizeBlockTagName()
                    BlockTagLexerMode.IF_TAG -> tokenizeIfTag()
                    BlockTagLexerMode.EXPR -> tokenizeExpr()
                    BlockTagLexerMode.IF_BRANCH -> tokenizeIfBranch()
                    BlockTagLexerMode.IF_AFTER_TRUE_BRANCH -> tokenizeIfAfterTrueBranch()
                    BlockTagLexerMode.IF_ELSE_TAG -> tokenizeIfElseTag()
                }
            if (token != Token.NONE) {
                return token
            }
        }

        return createToken(
            DocCommentTokenType.EOF,
            endExclusive,
            endExclusive,
        )
    }

    /**
     * Scans forward from [index] in [BlockTagLexerMode.DESCRIPTION] until the next block tag, an
     * enclosing `@if` branch closing `}`, or [endExclusive].
     */
    protected abstract fun tokenizeDescription(): Token

    /**
     * Invoked when [tokenizeBlockTagStart] matches a non-`@if` block tag starting at
     * [tagStartOffset] (pointing to `:` or `@`), before advancing [index] to the tag name.
     */
    protected open fun onBlockTagStarted(tagStartOffset: Int) {}

    /**
     * Invoked when leaving an `@if` lexer mode back to [BlockTagLexerMode.DESCRIPTION] at top level
     * ([ifDepth] == `0`), right before updating [atLineStart] and [mode].
     */
    protected open fun onIfTransitionToDescription() {}

    /**
     * Transitions from an `@if` lexer mode back to [BlockTagLexerMode.DESCRIPTION] at top level,
     * invoking [onIfTransitionToDescription] before updating [atLineStart] and [mode].
     */
    private fun transitionFromIfToDescription(crossedNewline: Boolean) {
        onIfTransitionToDescription()
        atLineStart = crossedNewline
        mode = BlockTagLexerMode.DESCRIPTION
    }

    /**
     * Emits [DocCommentTokenType.BLOCK_IF_TAG_START] (for `@if` / `:@if`) or
     * [DocCommentTokenType.BLOCK_TAG_START] (for `@` / `:@`), validating the `:` prefix rule
     * against [ifDepth].
     */
    protected fun tokenizeBlockTagStart(): Token {
        val start = index
        val hasColonPrefix = text[start] == ':'
        val nameStart = if (hasColonPrefix) start + 2 else start + 1

        var nameEnd = nameStart
        while (nameEnd < endExclusive && isAsciiLetter(text[nameEnd])) {
            nameEnd++
        }

        // Enforce that block tags inside `@if` use the `:` prefix (hiding them from `javac` and
        // other external tools) while top-level block tags outside `@if` do not, then continue
        // tokenizing the tag normally to recover.
        if (ifDepth > 0 && !hasColonPrefix) {
            val tagName = text.substring(nameStart, nameEnd)
            reportIssue(
                SourceModelIssues.INVALID_JAVADOC,
                "block tag '@$tagName' inside '@if' must be prefixed with ':'",
                start,
            )
        } else if (ifDepth == 0 && hasColonPrefix) {
            val tagName = text.substring(nameStart, nameEnd)
            reportIssue(
                SourceModelIssues.INVALID_JAVADOC,
                "block tag '@$tagName' outside '@if' must not be prefixed with ':'",
                start,
            )
        }

        // Check `!isJavaIdentifierPart()` on the character after `if` so tags with longer names or
        // trailing digits (such as `@ifdef` or `@if0`) are treated as ordinary block tags.
        val isIfTag =
            nameEnd - nameStart == 2 &&
                text[nameStart] == 'i' &&
                text[nameStart + 1] == 'f' &&
                (nameEnd == endExclusive || !text[nameEnd].isJavaIdentifierPart())

        return if (isIfTag) {
            index = nameEnd
            mode = BlockTagLexerMode.IF_TAG
            createToken(
                DocCommentTokenType.BLOCK_IF_TAG_START,
                start,
                index,
            )
        } else {
            onBlockTagStarted(start)
            index = nameStart
            mode = BlockTagLexerMode.BLOCK_TAG_NAME
            createToken(
                DocCommentTokenType.BLOCK_TAG_START,
                start,
                index,
            )
        }
    }

    /**
     * Emits [DocCommentTokenType.BLOCK_TAG_NAME] for `[a-zA-Z]+`, skips trailing horizontal
     * whitespace on the same line, and returns to [BlockTagLexerMode.DESCRIPTION] mode.
     */
    private fun tokenizeBlockTagName(): Token {
        val start = index
        while (index < endExclusive && isAsciiLetter(text[index])) {
            index++
        }
        val end = index

        // Skip horizontal whitespace immediately after the tag name so the description starts at
        // the first argument/content character (or at the newline if the line has no content).
        while (index < endExclusive && isHorizontalWhitespace(text[index])) {
            index++
        }

        // Remaining characters on the same line are description content, not a new line start.
        atLineStart = false
        mode = BlockTagLexerMode.DESCRIPTION

        return createToken(
            DocCommentTokenType.BLOCK_TAG_NAME,
            start,
            end,
        )
    }

    /** Tokenizes `(` and `{` following `@if` or `:@if` in [BlockTagLexerMode.IF_TAG]. */
    private fun tokenizeIfTag(): Token {
        skipWhitespaceAndNewlines()
        if (index >= endExclusive) return Token.NONE

        val start = index
        val c = text[start]
        return when {
            c == '(' -> {
                index++
                enterExpr()
                mode = BlockTagLexerMode.EXPR
                createToken(
                    DocCommentTokenType.PAREN_OPEN,
                    start,
                    index,
                )
            }
            c == '{' -> {
                index++
                inElseBranchMask = inElseBranchMask and (1L shl ifDepth).inv()
                ifDepth++
                mode = BlockTagLexerMode.IF_BRANCH
                createToken(
                    DocCommentTokenType.BRACE_OPEN,
                    start,
                    index,
                )
            }
            c == '}' -> {
                if (ifDepth > 0) {
                    // Leave `}` unconsumed so the enclosing `IF_BRANCH` can close cleanly.
                    mode = BlockTagLexerMode.IF_BRANCH
                    Token.NONE
                } else {
                    index++
                    transitionFromIfToDescription(crossedNewline = false)
                    createToken(
                        DocCommentTokenType.BRACE_CLOSE,
                        start,
                        index,
                    )
                }
            }
            isBlockTagAt(start) -> {
                // Unclosed `@if` header before the next block tag: recover without consuming it.
                mode = BlockTagLexerMode.BLOCK_TAG_START
                Token.NONE
            }
            else -> {
                recordUnexpected("in '@if' tag")
                Token.NONE
            }
        }
    }

    /**
     * Tokenizes the start of an element inside an `@if` or `else` branch body (`{ ... }`),
     * expecting `:@<tag>`, `:@if`, or `}`.
     */
    protected fun tokenizeIfBranch(): Token {
        skipWhitespaceAndNewlines()
        if (index >= endExclusive) return Token.NONE

        val start = index
        val c = text[start]
        return when {
            c == '}' -> {
                index++
                ifDepth--

                // Closing a `true` branch transitions to `IF_AFTER_TRUE_BRANCH` to check for an
                // optional `else` keyword, whereas closing an `else` branch finishes the entire
                // `@if` construct at this nesting depth.
                val wasElse = (inElseBranchMask and (1L shl ifDepth)) != 0L
                if (wasElse) {
                    if (ifDepth > 0) {
                        mode = BlockTagLexerMode.IF_BRANCH
                    } else {
                        transitionFromIfToDescription(crossedNewline = false)
                    }
                } else {
                    mode = BlockTagLexerMode.IF_AFTER_TRUE_BRANCH
                }
                createToken(
                    DocCommentTokenType.BRACE_CLOSE,
                    start,
                    index,
                )
            }
            isBlockTagAt(start) -> {
                mode = BlockTagLexerMode.BLOCK_TAG_START
                tokenizeBlockTagStart()
            }
            else -> {
                // Unexpected non-tag text inside `@if { ... }`: consume up to the end of the line
                // or `}` and report a single diagnostic.
                while (index < endExclusive) {
                    val ch = text[index]
                    if (ch == '\n' || ch == '\r' || ch == '}') break
                    index++
                }
                val trimmedEnd = trimTrailingWhitespace(start, index)
                val chunk = text.substring(start, trimmedEnd)
                reportIssue(
                    SourceModelIssues.INVALID_JAVADOC,
                    "unexpected '$chunk' in '@if' block, expected block tag prefixed with ':' or '}'",
                    start,
                )
                Token.NONE
            }
        }
    }

    /**
     * Checks for an optional `else` keyword immediately following the closing `}` of an `@if` true
     * branch.
     */
    private fun tokenizeIfAfterTrueBranch(): Token {
        val crossedNewline = skipWhitespaceAndNewlines()
        if (isElseKeywordAtCurrentIndex()) {
            val start = index
            index += 4
            mode = BlockTagLexerMode.IF_ELSE_TAG
            return createToken(
                DocCommentTokenType.IF_TAG_ELSE,
                start,
                index,
            )
        }

        if (ifDepth > 0) {
            mode = BlockTagLexerMode.IF_BRANCH
        } else {
            // If lookahead crossed a newline (skipping the new line's leading margin), preserve
            // `atLineStart = true` so a top-level block tag on that line is still recognized.
            transitionFromIfToDescription(crossedNewline)
        }
        return Token.NONE
    }

    /** Tokenizes `{` immediately following `else` in an `@if` block tag. */
    private fun tokenizeIfElseTag(): Token {
        skipWhitespaceAndNewlines()
        if (index >= endExclusive) return Token.NONE

        val start = index
        val c = text[start]
        return when {
            c == '{' -> {
                index++
                inElseBranchMask = inElseBranchMask or (1L shl ifDepth)
                ifDepth++
                mode = BlockTagLexerMode.IF_BRANCH
                createToken(
                    DocCommentTokenType.BRACE_OPEN,
                    start,
                    index,
                )
            }
            c == '}' -> {
                if (ifDepth > 0) {
                    mode = BlockTagLexerMode.IF_BRANCH
                    Token.NONE
                } else {
                    index++
                    transitionFromIfToDescription(crossedNewline = false)
                    createToken(
                        DocCommentTokenType.BRACE_CLOSE,
                        start,
                        index,
                    )
                }
            }
            isBlockTagAt(start) -> {
                mode = BlockTagLexerMode.BLOCK_TAG_START
                Token.NONE
            }
            else -> {
                recordUnexpected("after 'else' in '@if' tag")
                Token.NONE
            }
        }
    }

    /** Returns `true` if [offset] starts a colon-prefixed block tag (`:@[a-zA-Z]`). */
    protected fun isColonBlockTagAt(offset: Int): Boolean =
        offset + 2 < endExclusive &&
            text[offset] == ':' &&
            text[offset + 1] == '@' &&
            isAsciiLetter(text[offset + 2])

    /** Returns `true` if [offset] starts `@[a-zA-Z]` or `:@[a-zA-Z]`. */
    protected fun isBlockTagAt(offset: Int): Boolean =
        (offset + 1 < endExclusive && text[offset] == '@' && isAsciiLetter(text[offset + 1])) ||
            isColonBlockTagAt(offset)

    /**
     * Returns `true` if [offset] starts an inline `{@...}` tag (`{@` followed by optional
     * horizontal whitespace and an ASCII letter).
     */
    protected fun isInlineTagStartAt(offset: Int): Boolean {
        if (offset + 2 >= endExclusive || text[offset] != '{' || text[offset + 1] != '@') {
            return false
        }
        var p = offset + 2
        while (p < endExclusive && isHorizontalWhitespace(text[p])) {
            p++
        }
        return p < endExclusive && isAsciiLetter(text[p])
    }

    /**
     * Reports [SourceModelIssues.INVALID_JAVADOC] for a block tag starting at [atOffset] (`@<name>`
     * or `:@<name>`) inside an inline `{@...}` tag.
     */
    protected fun reportBlockTagInsideInlineTag(atOffset: Int) {
        val nameStart = if (text[atOffset] == ':') atOffset + 2 else atOffset + 1
        var nameEnd = nameStart
        while (nameEnd < endExclusive && isAsciiLetter(text[nameEnd])) {
            nameEnd++
        }
        val rawTag = text.substring(atOffset, nameEnd)
        reportIssue(
            SourceModelIssues.INVALID_JAVADOC,
            "block tag '$rawTag' cannot be used inside an inline tag",
            atOffset,
        )
    }

    /**
     * Returns the exclusive end index of `[startInclusive, endExclusive)` after stripping trailing
     * whitespace characters.
     */
    protected fun trimTrailingWhitespace(startInclusive: Int, endExclusive: Int): Int {
        var end = endExclusive
        while (end > startInclusive && text[end - 1].isWhitespace()) {
            end--
        }
        return end
    }
}
