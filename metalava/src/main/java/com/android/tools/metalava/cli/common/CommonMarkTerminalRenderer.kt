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

package com.android.tools.metalava.cli.common

import org.commonmark.node.AbstractVisitor
import org.commonmark.node.Code
import org.commonmark.node.Document
import org.commonmark.node.Emphasis
import org.commonmark.node.HardLineBreak
import org.commonmark.node.Heading
import org.commonmark.node.Node
import org.commonmark.node.Paragraph
import org.commonmark.node.SoftLineBreak
import org.commonmark.node.StrongEmphasis
import org.commonmark.node.Text
import org.commonmark.parser.Parser

/** Shared stateless CommonMark parser instance (thread-safe per [Parser]'s contract). */
private val COMMONMARK_PARSER: Parser = Parser.builder().build()

/** Terminal style applied to level-1 and level-2 headings. */
private val HEADING_MAJOR_STYLE = TerminalStyle(bold = true, foreground = TerminalColor.YELLOW)

/** Terminal style applied to level-3 and deeper headings. */
private val HEADING_MINOR_STYLE = TerminalStyle(bold = true)

/** Terminal style applied to inline code spans and code block bodies. */
private val CODE_STYLE = TerminalStyle(foreground = TerminalColor.CYAN)

/** Terminal style applied to emphasized inline spans. */
private val EMPHASIS_STYLE = TerminalStyle(italic = true)

/** Terminal style applied to strongly emphasized inline spans. */
private val STRONG_STYLE = TerminalStyle(bold = true)

/** Matches contiguous backtick runs in inline code literals when sizing enclosing fences. */
private val BACKTICK_RUN_REGEX = Regex("`+")

/**
 * Temporary placeholder substituted for spaces inside inline code spans during word wrapping so
 * consecutive spaces are preserved and padded backtick fences stay attached to their content.
 */
private const val CODE_SPACE_SENTINEL = '\uE000'

/** Minimum prose wrap width preserved even when terminal width minus indentation is narrower. */
private const val MIN_CONTENT_WIDTH = 20

/** Parses [markdown] using the shared thread-safe CommonMark parser. */
internal fun parseCommonMark(markdown: String): Node = COMMONMARK_PARSER.parse(markdown)

/**
 * Renders CommonMark [markdown] for display on [terminal], wrapping prose to [width] columns.
 *
 * Inline code retains its backtick delimiters so plain output matches ANSI-stripped styled output.
 *
 * @param markdown CommonMark source text to format.
 * @param terminal target terminal controlling ANSI styling, OSC 8 hyperlinks, and default width.
 * @param width target maximum column width for wrapped prose; defaults to [Terminal.width].
 * @param initialIndent outer prefix applied only to the very first emitted line (for example, an
 *   option label column placed beside its description).
 * @param subsequentIndent outer prefix applied to every emitted line after the first.
 */
internal fun renderMarkdownToTerminal(
    markdown: String,
    terminal: Terminal,
    width: Int = terminal.width,
    initialIndent: String = "",
    subsequentIndent: String = "",
): String {
    val document = parseCommonMark(markdown)
    return buildString {
        BlockRenderer(
                sb = this,
                terminal = terminal,
                width = width,
                initialIndent = initialIndent,
                subsequentIndent = subsequentIndent,
            )
            .render(document)
    }
}

/**
 * Walks block-level CommonMark nodes and appends terminal-formatted text to [sb].
 *
 * Keeps container-supplied structural prefixes (`firstPrefix`, `restPrefix`, `blankLinePrefix`)
 * separate from the caller's outer [initialIndent] and [subsequentIndent] so the first emitted line
 * receives [initialIndent] regardless of nesting depth.
 */
private class BlockRenderer(
    private val sb: StringBuilder,
    private val terminal: Terminal,
    private val width: Int,
    private val initialIndent: String,
    private val subsequentIndent: String,
) {
    /**
     * Whether any output has been written to [sb], controlling [initialIndent] vs.
     * [subsequentIndent].
     */
    private var hasOutput = false

    /** Renders [document]'s top-level block children separated by blank lines. */
    fun render(document: Node) {
        renderChildren(
            parent = document,
            firstPrefix = "",
            restPrefix = "",
            blankLineBetween = true,
            blankLinePrefix = "",
        )
    }

    /** Combines the outer indent for the next emitted line with container [prefix]. */
    private fun nextLineIndent(prefix: String): String =
        (if (!hasOutput) initialIndent else subsequentIndent) + prefix

    /** Combines [subsequentIndent] with container [prefix] for wrapped continuation lines. */
    private fun continuationIndent(prefix: String): String = subsequentIndent + prefix

    /**
     * Separates sibling blocks with a newline, adding a blank line carrying any visible
     * [blankLinePrefix] when [blankLine] is `true`.
     */
    private fun appendSeparator(blankLine: Boolean, blankLinePrefix: String) {
        if (!hasOutput) return
        if (blankLine) {
            sb.append('\n')

            // Strip trailing spaces so blank separators inside indented containers stay clean.
            val trimmedPrefix = blankLinePrefix.trimEnd()
            if (trimmedPrefix.isNotEmpty()) {
                sb.append(subsequentIndent).append(trimmedPrefix)
            }
            sb.append('\n')
        } else {
            sb.append('\n')
        }
    }

    /**
     * Renders [parent]'s direct block children in order, passing [firstPrefix] only to the first
     * child and [restPrefix] to remaining siblings.
     */
    private fun renderChildren(
        parent: Node,
        firstPrefix: String,
        restPrefix: String,
        blankLineBetween: Boolean,
        blankLinePrefix: String,
    ) {
        var child = parent.firstChild
        var isFirst = true
        while (child != null) {
            val childFirstPrefix = if (isFirst) firstPrefix else restPrefix
            val beforeSeparator = sb.length
            val hadOutput = hasOutput
            if (!isFirst) {
                appendSeparator(blankLineBetween, blankLinePrefix)
            }
            val afterSeparator = sb.length
            renderBlock(child, childFirstPrefix, restPrefix, blankLinePrefix)

            // Roll back any eagerly emitted separator if the child wrote no output (for example,
            // an empty heading or empty unlabeled code block).
            if (sb.length == afterSeparator) {
                sb.setLength(beforeSeparator)
                hasOutput = hadOutput
            } else {
                isFirst = false
            }
            child = child.next
        }
    }

    /**
     * Renders a single block [node], descending into its children for unhandled container nodes.
     */
    private fun renderBlock(
        node: Node,
        firstPrefix: String,
        restPrefix: String,
        blankLinePrefix: String,
    ) {
        when (node) {
            is Document ->
                renderChildren(
                    node,
                    firstPrefix,
                    restPrefix,
                    blankLineBetween = true,
                    blankLinePrefix
                )
            is Heading -> {
                val style = if (node.level <= 2) HEADING_MAJOR_STYLE else HEADING_MINOR_STYLE
                val text =
                    TerminalStyleBuilder(terminal)
                        .withStyle(style) { renderInlines(node, this) }
                        .build()
                appendWrapped(text, firstPrefix, restPrefix)
            }
            is Paragraph -> {
                val text = TerminalStyleBuilder(terminal).also { renderInlines(node, it) }.build()
                appendWrapped(text, firstPrefix, restPrefix)
            }
            else -> {
                renderChildren(
                    node,
                    firstPrefix,
                    restPrefix,
                    blankLineBetween = true,
                    blankLinePrefix
                )
            }
        }
    }

    /**
     * Wraps pre-styled inline [text] into [sb] while guaranteeing at least [MIN_CONTENT_WIDTH]
     * columns of content width.
     */
    private fun appendWrapped(text: String, firstPrefix: String, restPrefix: String) {
        // Skip blocks with no visible content (for example, an empty `##` heading whose styled
        // representation contains only ANSI open/reset escapes) so plain and styled output match.
        if (text.visibleLength() == 0) return

        val lead = nextLineIndent(firstPrefix)
        val cont = continuationIndent(restPrefix)

        // Clamp upward so deep nesting or narrow terminals keep prose readable and satisfy
        // wrapHelpParagraphLine()'s requirement that visible indents stay narrower than width.
        val effectiveWidth =
            maxOf(
                width,
                lead.visibleLength() + MIN_CONTENT_WIDTH,
                cont.visibleLength() + MIN_CONTENT_WIDTH,
            )
        val startLength = sb.length
        wrapHelpParagraphLine(
            text = text,
            sb = sb,
            width = effectiveWidth,
            initialIndent = lead,
            subsequentIndent = cont,
        )

        // Restore protected inline code-span spaces now that word wrapping has completed.
        for (i in startLength until sb.length) {
            if (sb[i] == CODE_SPACE_SENTINEL) {
                sb[i] = ' '
            }
        }

        // Only flip hasOutput when text was emitted so empty blocks do not consume initialIndent.
        if (sb.length > startLength) {
            hasOutput = true
        }
    }
}

/**
 * Walks [parent]'s inline children and writes styled text into [builder], encoding hard line breaks
 * with [HARD_NEWLINE].
 */
private fun renderInlines(parent: Node, builder: TerminalStyleBuilder) {
    val visitor =
        object : AbstractVisitor() {
            override fun visit(text: Text) {
                builder.append(text.literal)
            }

            override fun visit(code: Code) {
                val protected = formatInlineCodeSpan(code.literal).replace(' ', CODE_SPACE_SENTINEL)
                builder.withStyle(CODE_STYLE) { append(protected) }
            }

            override fun visit(emphasis: Emphasis) {
                builder.withStyle(EMPHASIS_STYLE) { visitChildren(emphasis) }
            }

            override fun visit(strongEmphasis: StrongEmphasis) {
                builder.withStyle(STRONG_STYLE) { visitChildren(strongEmphasis) }
            }

            override fun visit(softLineBreak: SoftLineBreak) {
                builder.append(' ')
            }

            override fun visit(hardLineBreak: HardLineBreak) {
                builder.append(HARD_NEWLINE)
            }
        }
    var child = parent.firstChild
    while (child != null) {
        child.accept(visitor)
        child = child.next
    }
}

/**
 * Re-wraps inline code [literal] in the shortest backtick fence longer than any internal backtick
 * run, adding single-space padding when [literal] starts or ends with a backtick or starts and ends
 * with spaces around non-space content (CommonMark §6.1).
 */
private fun formatInlineCodeSpan(literal: String): String {
    val maxRun = BACKTICK_RUN_REGEX.findAll(literal).maxOfOrNull { it.value.length } ?: 0
    val fence = "`".repeat(maxRun + 1)
    val needsPadding =
        literal.startsWith('`') ||
            literal.endsWith('`') ||
            (literal.startsWith(' ') && literal.endsWith(' ') && literal.any { it != ' ' })
    return if (needsPadding) "$fence $literal $fence" else "$fence$literal$fence"
}
