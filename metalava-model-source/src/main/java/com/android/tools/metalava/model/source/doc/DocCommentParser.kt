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

import com.android.tools.metalava.model.api.flags.FlagState
import com.android.tools.metalava.model.parser.TokenStream
import com.android.tools.metalava.model.source.SourceModelIssues
import com.android.tools.metalava.model.source.javadoc.ExprBuilder
import com.android.tools.metalava.model.source.javadoc.TokenIssueReporter
import com.android.tools.metalava.model.source.markdown.MarkdownCommentLexer
import com.android.tools.metalava.model.source.markdown.MarkdownContentSupplier
import com.android.tools.metalava.model.source.markdown.NormalizedMarkdownText
import com.android.tools.metalava.model.source.markdown.computeRawLineLeadingIndent
import kotlin.text.isWhitespace

/**
 * Parse a [String] as if it was a document comment (could be either Javadoc or KDoc).
 *
 * A document comment is of the form:
 * ```
 *     <description>
 *     (
 *         @<block-tag-type> <description>
 *       | @if (<expr>) { (:@<block-tag-type> <description>)* } (else { (:@<block-tag-type> <description>)* })?
 *     )*
 * ```
 */
internal class DocCommentParser
private constructor(
    /** Context for resolving references and evaluating conditions within the comment. */
    private val context: DocCommentContext,

    /** Full source text containing the documentation comment. */
    private val text: String,

    /**
     * Coarse token stream produced by [DocCommentLexer] or [MarkdownCommentLexer] for the comment
     * body.
     */
    private val tokenStream: TokenStream,

    /** Reporter for documentation issues found while parsing block tags and descriptions. */
    private val reporter: DocumentationIssueReporter,

    /** Format of the documentation comment being parsed (traditional Javadoc or Markdown). */
    private val format: DocCommentFormat = DocCommentFormat.JAVADOC,

    /** Precomputed JEP 467 incidental leading whitespace count when [format] is `MARKDOWN`. */
    private val markdownStripIndent: Int = 0,
) {
    /**
     * Active [DocCommentContext] at the current parse position, updated inside active `@if`
     * branches via [withScopedContext].
     */
    private var currentContext: DocCommentContext = context

    /** Nesting depth of enclosing conditional `@if { ... }` / `else { ... }` branches. */
    private var blockIfDepth: Int = 0

    /** Backing field for [tokenIssueReporter], allocated only if an `@if` tag or error occurs. */
    private var _tokenIssueReporter: TokenIssueReporter? = null

    /** Lazily initialized [TokenIssueReporter] for reporting issues on tokens. */
    private val tokenIssueReporter: TokenIssueReporter
        get() =
            _tokenIssueReporter ?: TokenIssueReporter(reporter).also { _tokenIssueReporter = it }

    /** Backing field for [exprBuilder], allocated only when parsing an `@if` block tag. */
    private var _exprBuilder: ExprBuilder? = null

    /** Lazily initialized [ExprBuilder] for parsing `@if` conditional expressions. */
    private val exprBuilder: ExprBuilder
        get() =
            _exprBuilder
                ?: ExprBuilder(text, context, tokenIssueReporter).also { _exprBuilder = it }

    /**
     * Execute [body] with [currentContext] temporarily updated via
     * [DocCommentContext.withConditionFlagState] for [branchFlagState].
     */
    private inline fun <T> withScopedContext(branchFlagState: FlagState, body: () -> T): T {
        if (branchFlagState === FlagState.NONE) return body()
        val previous = currentContext
        currentContext = previous.withConditionFlagState(branchFlagState)
        return try {
            body()
        } finally {
            currentContext = previous
        }
    }

    /** Parse [tokenStream] into a [DocComment]. */
    private fun parse(): DocComment {
        val description = consumeDescriptionSupplier(context)

        val blockTagSections = mutableListOf<BlockTagSection>()
        while (tokenStream.peekType() != DocCommentTokenType.EOF) {
            parseBlockTagElement(blockTagSections, active = true)
        }

        return DefaultDocComment(
            context,
            description,
            blockTagSections.toList(),
            noComment = false,
            format = format,
        )
    }

    /**
     * Parse a single block-level element (a `@<tag>` section or an `@if` conditional block) and
     * append any active [BlockTagSection]s to [blockTagSections].
     */
    private fun parseBlockTagElement(
        blockTagSections: MutableList<BlockTagSection>,
        active: Boolean,
    ) {
        when (tokenStream.peekType()) {
            DocCommentTokenType.BLOCK_TAG_START -> parseBlockTagSection(blockTagSections, active)
            DocCommentTokenType.BLOCK_IF_TAG_START -> parseBlockIfTag(blockTagSections, active)
            else -> {
                val token = tokenStream.consume()
                tokenIssueReporter.report(
                    token,
                    SourceModelIssues.INVALID_JAVADOC,
                    "unexpected '${token.text(text)}' in block tag section",
                )
            }
        }
    }

    /**
     * Parse a single `@<tag>` (or `:@<tag>` inside `@if`) block tag section, appending it to
     * [blockTagSections] when [active] is `true`.
     */
    private fun parseBlockTagSection(
        blockTagSections: MutableList<BlockTagSection>,
        active: Boolean,
    ) {
        // Skip BLOCK_TAG_START ('@' or ':@'); the lexer always pairs it with an immediately
        // following BLOCK_TAG_NAME token.
        val startToken = tokenStream.consume()

        val nameToken = tokenStream.consume()
        val tagTypeName = nameToken.text(text)

        // Validate the block tag type even inside inactive `@if` branches so invalid tag forms
        // (such as `@code` used as a block tag) are always diagnosed.
        val blockTagType = resolveBlockTagType(tagTypeName, nameToken.startOffset)

        // Only emit the BlockTagSection and wrap its description when the enclosing `@if` branch is
        // active; skipping inactive branches prevents their references from being checked and
        // prevents inactive `:@deprecated` tags from marking the item as deprecated.
        if (active) {
            val sectionContext =
                if (blockTagType == TagTypes.DEPRECATED) {
                    currentContext.forDeprecatedSection()
                } else {
                    currentContext
                }
            val blockTagStartOffset = if (blockIfDepth > 0) startToken.startOffset else -1
            val blockTagDescription =
                consumeDescriptionSupplier(sectionContext, blockTagStartOffset)
            addBlockTagSection(
                blockTagSections,
                sectionContext,
                blockTagType,
                blockTagDescription,
            )
        } else {
            tokenStream.match(DocCommentTokenType.DESCRIPTION)
        }
    }

    /**
     * Parse a conditional `@if (<expr>) { ... } (else { ... })?` block tag, appending any
     * [BlockTagSection]s from the active branch to [blockTagSections].
     */
    private fun parseBlockIfTag(
        blockTagSections: MutableList<BlockTagSection>,
        active: Boolean,
    ) {
        val ifStartToken = tokenStream.consume()

        if (tokenStream.peekType() != DocCommentTokenType.PAREN_OPEN) {
            tokenIssueReporter.report(
                ifStartToken,
                SourceModelIssues.INVALID_IF_TAG,
                "missing <expr>"
            )
            val token = tokenStream.peek()
            tokenIssueReporter.report(
                token,
                SourceModelIssues.INVALID_JAVADOC,
                "expected '(', found '${token.text(text)}'",
            )

            // Error recovery: validate and skip any following `{ ... }` / `else { ... }` branches.
            if (tokenStream.match(DocCommentTokenType.BRACE_OPEN)) {
                parseIfBranch(blockTagSections, active = false)
                if (tokenStream.match(DocCommentTokenType.IF_TAG_ELSE)) {
                    if (tokenStream.match(DocCommentTokenType.BRACE_OPEN)) {
                        parseIfBranch(blockTagSections, active = false)
                    }
                }
            }
            return
        }

        tokenStream.consume()

        // Always parse the condition expression so invalid syntax or flag references in nested
        // inactive `@if` blocks are still reported, but only evaluate it when `active` is true.
        val expr = exprBuilder.parseExpr(tokenStream)

        if (tokenStream.peekType() == DocCommentTokenType.PAREN_CLOSE) {
            tokenStream.consume()
        } else {
            val token = tokenStream.peek()
            tokenIssueReporter.report(
                token,
                SourceModelIssues.INVALID_JAVADOC,
                "expected ')', found '${token.text(text)}'",
            )
        }

        val result = if (active) (expr?.evaluate(currentContext) ?: false) else false

        if (tokenStream.peekType() != DocCommentTokenType.BRACE_OPEN) {
            val token = tokenStream.peek()
            tokenIssueReporter.report(
                token,
                SourceModelIssues.INVALID_JAVADOC,
                "expected '{', found '${token.text(text)}'",
            )
            if (tokenStream.peekType() == DocCommentTokenType.BRACE_CLOSE) {
                tokenStream.consume()
            }
            return
        }

        tokenStream.consume()
        val trueBranchActive = active && result
        val trueBranchFlagState =
            if (trueBranchActive) expr?.branchFlagState(currentContext, true) ?: FlagState.NONE
            else FlagState.NONE
        withScopedContext(trueBranchFlagState) {
            parseIfBranch(blockTagSections, active = trueBranchActive)
        }

        if (tokenStream.match(DocCommentTokenType.IF_TAG_ELSE)) {
            if (tokenStream.peekType() != DocCommentTokenType.BRACE_OPEN) {
                val token = tokenStream.peek()
                tokenIssueReporter.report(
                    token,
                    SourceModelIssues.INVALID_JAVADOC,
                    "expected '{' after 'else', found '${token.text(text)}'",
                )
                if (tokenStream.peekType() == DocCommentTokenType.BRACE_CLOSE) {
                    tokenStream.consume()
                }
                return
            }

            tokenStream.consume()
            val elseBranchActive = active && !result
            val elseBranchFlagState =
                if (elseBranchActive) expr?.branchFlagState(currentContext, false) ?: FlagState.NONE
                else FlagState.NONE
            withScopedContext(elseBranchFlagState) {
                parseIfBranch(blockTagSections, active = elseBranchActive)
            }
        }
    }

    /**
     * Parse the contents of an `@if` or `else` branch body up to and including its closing `}`,
     * appending [BlockTagSection]s to [blockTagSections] only when [active] is `true`.
     */
    private fun parseIfBranch(
        blockTagSections: MutableList<BlockTagSection>,
        active: Boolean,
    ) {
        blockIfDepth++
        try {
            while (
                tokenStream.peekType() != DocCommentTokenType.EOF &&
                    tokenStream.peekType() != DocCommentTokenType.BRACE_CLOSE
            ) {
                parseBlockTagElement(blockTagSections, active)
            }
        } finally {
            blockIfDepth--
        }
        tokenIssueReporter.expect(
            tokenStream,
            DocCommentTokenType.BRACE_CLOSE,
            "expected '}' to close '@if' branch",
        )
    }

    /**
     * Resolve [tagTypeName] at [position] to its [TagType], reporting any block tag form or
     * deprecation issues to [reporter].
     */
    private fun resolveBlockTagType(
        tagTypeName: String,
        position: Int,
    ): TagType<*> {
        val blockTagType = TagTypes.tagTypeOf(tagTypeName)
        if (!blockTagType.form.supportsBlockTag) {
            reporter.report(
                SourceModelIssues.INVALID_TAG_FORM,
                "Cannot use '$tagTypeName' as a block tag",
                position,
            )
        }

        if (
            format == DocCommentFormat.MARKDOWN &&
                (tagTypeName == "hide" || tagTypeName == "removed")
        ) {
            reporter.report(
                SourceModelIssues.UNSUPPORTED_DOC_TAG,
                "Use of '@$tagTypeName' is not supported in Markdown documentation comments",
                position,
            )
        } else {
            blockTagType.errorProvider?.let { errorProvider ->
                errorProvider(tagTypeName).let { error ->
                    reporter.report(
                        error.issue,
                        error.message,
                        position,
                    )
                }
            }
        }

        return blockTagType
    }

    /** Create a [DefaultBlockTagSection] and append it to [blockTagSections]. */
    private fun addBlockTagSection(
        blockTagSections: MutableList<BlockTagSection>,
        sectionContext: DocCommentContext,
        blockTagType: TagType<*>,
        description: ContentSupplier,
    ) {
        blockTagSections.add(
            DefaultBlockTagSection(
                sectionContext,
                blockTagType,
                description,
            ),
        )
    }

    /**
     * If the next token is [DocCommentTokenType.DESCRIPTION], consumes it and wraps its slice via
     * [createDescriptionSupplier]; otherwise returns [ContentSupplier.NULL].
     */
    private fun consumeDescriptionSupplier(
        sectionContext: DocCommentContext,
        blockTagStartOffset: Int = -1,
    ): ContentSupplier {
        if (tokenStream.peekType() != DocCommentTokenType.DESCRIPTION) {
            return ContentSupplier.NULL
        }
        val token = tokenStream.consume()
        return createDescriptionSupplier(
            sectionContext,
            token.startOffset,
            token.endOffset,
            blockTagStartOffset,
        )
    }

    /**
     * Wrap `[startInclusive, endExclusive)` of [text] in a format-appropriate [ContentSupplier].
     * When [blockTagStartOffset] is non-negative (a block tag inside an `@if` block), Markdown
     * continuation lines are dedented by that tag line's normalized leading visual indentation to
     * match Stage 1 lexing.
     */
    private fun createDescriptionSupplier(
        sectionContext: DocCommentContext,
        startInclusive: Int,
        endExclusive: Int,
        blockTagStartOffset: Int = -1,
    ): ContentSupplier =
        if (format == DocCommentFormat.MARKDOWN) {
            val continuationDedentColumns =
                if (blockTagStartOffset >= 0) {
                    computeRawLineLeadingIndent(text, blockTagStartOffset, markdownStripIndent)
                } else {
                    0
                }
            MarkdownContentSupplier(
                context = sectionContext,
                rawReporter = reporter,
                rawText = text,
                startInclusive = startInclusive,
                endExclusive = endExclusive,
                stripIndent = markdownStripIndent,
                continuationDedentColumns = continuationDedentColumns,
            )
        } else {
            LazyContentSupplier(
                sectionContext,
                reporter,
                text,
                startInclusive,
                endExclusive,
            )
        }

    /** Entry point for [DocCommentParser]. */
    companion object {
        /** Parse [text] into a [DocComment] within [context], reporting issues to [reporter]. */
        fun parseText(
            context: DocCommentContext,
            text: String,
            reporter: DocumentationIssueReporter,
            format: DocCommentFormat = DocCommentFormat.JAVADOC,
        ): DocComment {
            if (format == DocCommentFormat.MARKDOWN) {
                if (text.isBlank()) {
                    return DefaultDocComment(
                        context,
                        ContentSupplier.NULL,
                        emptyList(),
                        noComment = true,
                        format = DocCommentFormat.MARKDOWN,
                    )
                }
                val stripIndent = NormalizedMarkdownText.computeStripIndent(text)
                val lexer =
                    MarkdownCommentLexer(
                        text = text,
                        startInclusive = 0,
                        endExclusive = text.length,
                        reporter = reporter,
                        stripIndent = stripIndent,
                    )
                return DocCommentParser(
                        context = context,
                        text = text,
                        tokenStream = lexer.tokenize(),
                        reporter = reporter,
                        format = DocCommentFormat.MARKDOWN,
                        markdownStripIndent = stripIndent,
                    )
                    .parse()
            }

            val length = text.length

            // Trim any whitespace from the start as well as the start token `/**` (if any).
            val commentBodyStartInclusive = skipDocCommentStartToken(text)

            // The comment does not exist if skipping forwards over whitespace reaches the end of
            // the text. An empty comment (e.g. `/** */`) would stop at the end token.
            if (commentBodyStartInclusive == length) {
                // There was no comment so return an empty DocComment immediately to save time.
                return DefaultDocComment(
                    context,
                    ContentSupplier.NULL,
                    emptyList(),
                    noComment = true,
                    format = format,
                )
            }

            // Trim the end token (`*/`) as well as any whitespace that precedes or follows it.
            val commentBodyEndExclusive =
                skipDocCommentEndTokens(text).coerceAtLeast(commentBodyStartInclusive)

            val lexer =
                DocCommentLexer(
                    text,
                    commentBodyStartInclusive,
                    commentBodyEndExclusive,
                    reporter,
                )
            return DocCommentParser(
                    context,
                    text,
                    lexer.tokenize(),
                    reporter,
                    format,
                )
                .parse()
        }
    }
}

/**
 * Skip past start Javadoc tokens from [text] returning the position of the character after the
 * token.
 */
internal fun skipDocCommentStartToken(text: String): Int {
    val length = text.length

    // Skip forwards over any leading whitespaces.
    var start = text.skipForwardsOverLeadingWhitespace(0)

    // Skip forwards over a leading /** token if it is present, otherwise just use the text from
    // this point onwards.
    if (
        start + 2 < length && text[start] == '/' && text[start + 1] == '*' && text[start + 2] == '*'
    ) {
        start += 3
    }

    return start
}

/**
 * Skip past end Javadoc tokens from [text] returning the position of the first character of the
 * token.
 */
internal fun skipDocCommentEndTokens(text: String): Int {
    val length = text.length

    // Skip backwards over any trailing whitespace.
    var end = text.skipBackwardsOverTrailingWhitespace(length - 1)

    // Skip backwards over a trailing */ token.
    if (end - 1 > 0 && text[end] == '/' && text[end - 1] == '*') end -= 2

    return end + 1
}

/**
 * Compute the line number offset from the beginning of this for [index].
 *
 * e.g. If [index] is `0` then the line number offset will also be `0` as [index] is on the first
 * line. If [index] was `100` and it was on line number `10` then the line number offset would be
 * `9`.
 */
fun String.lineOffsetFor(index: Int): Int {
    var count = 0
    // Handle the case when index is out of bounds by finding the offset for the final index.
    val target = index.coerceAtMost(length)
    for (i in 0 until target) {
        val c = this[i]
        if (c == '\n') count += 1
    }
    return count
}

/**
 * Compute the character offset from the beginning of the containing line for [index].
 *
 * e.g. If [index] is `0` then the character offset will also be `0` as [index] is the first
 * character on the first line. If [index] was `100` and it was on line number `10` and character
 * position `7` then the character offset would be `6`.
 */
fun String.characterOffsetFor(index: Int): Int {
    var count = 0
    for (i in index - 1 downTo 0) {
        val c = this[i]
        if (c == '\n') break
        count += 1
    }
    return count
}

/**
 * Starting with the character at position [startInclusive] and searching forwards up to
 * [endExclusive], return the position of the first non-whitespace character.
 */
internal fun CharSequence.skipForwardsOverLeadingWhitespace(
    startInclusive: Int,
    endExclusive: Int = this.length,
): Int {
    var index = startInclusive
    while (index < endExclusive && this[index].isWhitespace()) {
        index += 1
    }
    return index
}

/**
 * Starting with the character at position [endInclusive] and searching backwards, return the
 * position of the first non-whitespace character.
 */
internal fun CharSequence.skipBackwardsOverTrailingWhitespace(endInclusive: Int): Int {
    // Skip backwards over any trailing whitespace.
    var end = endInclusive
    while (end >= 0 && this[end].isWhitespace()) {
        end -= 1
    }
    return end
}
