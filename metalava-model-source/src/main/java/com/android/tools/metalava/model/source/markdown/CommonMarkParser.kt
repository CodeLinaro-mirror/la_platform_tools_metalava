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

import org.commonmark.node.BlockQuote
import org.commonmark.node.BulletList
import org.commonmark.node.Code
import org.commonmark.node.Document
import org.commonmark.node.Emphasis
import org.commonmark.node.Heading
import org.commonmark.node.Image
import org.commonmark.node.Link
import org.commonmark.node.LinkReferenceDefinition
import org.commonmark.node.ListItem
import org.commonmark.node.Node
import org.commonmark.node.OrderedList
import org.commonmark.node.Paragraph
import org.commonmark.node.SourceSpan
import org.commonmark.node.StrongEmphasis
import org.commonmark.node.Text
import org.commonmark.parser.IncludeSourceSpans
import org.commonmark.parser.Parser

/** Per-invocation parsing state used while normalizing a `org.commonmark` [Document]. */
internal class CommonMarkParseState(
    /** Enclosing post-`{@if}` expanded Markdown document. */
    val expandedMarkdown: ExpandedMarkdown,
) {
    /** Map a 0-based `parseOffset` into `expandedMarkdown.text` coordinates. */
    fun toExpandedOffset(parseOffset: Int): Int =
        parseOffset.coerceIn(0, expandedMarkdown.text.length)

    /** Map a [Node]'s [SourceSpan] list into an inclusive [IntRange] in `expandedMarkdown.text`. */
    fun toExpandedRange(spans: List<SourceSpan>, fallback: IntRange): IntRange {
        if (spans.isEmpty()) return fallback
        val maxIdx = (expandedMarkdown.text.length - 1).coerceAtLeast(0)
        val first = spans[0]
        val last = spans[spans.lastIndex]
        val rawStart = first.inputIndex
        val rawEndInclusive = (last.inputIndex + last.length - 1).coerceAtLeast(rawStart)
        val start = toExpandedOffset(rawStart).coerceIn(0, maxIdx)
        val end = toExpandedOffset(rawEndInclusive).coerceIn(start, maxIdx)
        return start..end
    }
}

/**
 * Stage 2 CommonMark parser backed by `org.commonmark:commonmark`, normalizing its [Document] in
 * place inside [MarkdownContent] using only public APIs.
 */
internal object CommonMarkParser {
    /** Cached reusable full-document CommonMark parser with block and inline source spans. */
    private val documentParser: Parser =
        Parser.builder().includeSourceSpans(IncludeSourceSpans.BLOCKS_AND_INLINES).build()

    /**
     * Parse [expandedMarkdown] into a normalized [MarkdownContent] wrapping `org.commonmark`'s
     * [Document].
     */
    fun parseDocument(expandedMarkdown: ExpandedMarkdown): MarkdownContent {
        val state = CommonMarkParseState(expandedMarkdown = expandedMarkdown)
        val doc = documentParser.parse(expandedMarkdown.text) as Document
        normalizeBlocks(doc, state)
        return MarkdownContent(
            document = doc,
            expandedSource = expandedMarkdown.text,
            flagStateSpans = expandedMarkdown.flagStateSpans,
        )
    }

    /**
     * Normalize block children of [container] in place: unlink link reference definitions,
     * translate source spans to `expandedSource` coordinates, and normalize inline descendants.
     */
    private fun normalizeBlocks(container: Node, state: CommonMarkParseState) {
        container.forEachChild { node ->
            when (node) {
                is LinkReferenceDefinition -> node.unlink()
                is Paragraph,
                is Heading -> {
                    val range = state.toExpandedRange(node.sourceSpans, 0..0)
                    node.setExpandedSourceRange(range)
                    normalizeInlines(node, state, range)
                }
                is BlockQuote,
                is BulletList,
                is OrderedList,
                is ListItem -> {
                    node.setExpandedSourceRange(state.toExpandedRange(node.sourceSpans, 0..0))
                    normalizeBlocks(node, state)
                }
                else -> node.setExpandedSourceRange(state.toExpandedRange(node.sourceSpans, 0..0))
            }
        }
    }

    /**
     * Normalize inline children of [container] in place: translate source spans to `expandedSource`
     * coordinates and coalesce adjacent [Text] nodes.
     */
    private fun normalizeInlines(
        container: Node,
        state: CommonMarkParseState,
        parentRange: IntRange,
    ) {
        val maxIdx = (state.expandedMarkdown.text.length - 1).coerceAtLeast(0)
        var prevText: Text? = null
        var lastEnd: Int? = null
        container.forEachChild { node ->
            val fallbackPos =
                if (lastEnd != null) (lastEnd!! + 1).coerceAtMost(maxIdx) else parentRange.first
            val fallbackRange = fallbackPos..fallbackPos
            when (node) {
                is Text -> {
                    val range = state.toExpandedRange(node.sourceSpans, fallbackRange)
                    val literal = node.literal ?: ""
                    if (literal.isEmpty()) {
                        node.unlink()
                    } else if (prevText != null) {
                        val prevRange = prevText!!.expandedSourceRange()
                        val mergedRange =
                            if (prevRange.isEmpty()) {
                                range
                            } else {
                                prevRange.first..maxOf(prevRange.last, range.last)
                            }
                        prevText!!.literal += literal
                        prevText!!.setExpandedSourceRange(mergedRange)
                        lastEnd = mergedRange.last
                        node.unlink()
                    } else {
                        node.literal = literal
                        node.setExpandedSourceRange(range)
                        prevText = node
                        lastEnd = range.last
                    }
                }
                is Code -> {
                    val range = state.toExpandedRange(node.sourceSpans, fallbackRange)
                    node.setExpandedSourceRange(range)
                    prevText = null
                    lastEnd = range.last
                }
                is Emphasis,
                is StrongEmphasis,
                is Link,
                is Image -> {
                    val range = state.toExpandedRange(node.sourceSpans, fallbackRange)
                    node.setExpandedSourceRange(range)
                    normalizeInlines(node, state, range)
                    prevText = null
                    lastEnd = range.last
                }
                else -> {
                    val range = state.toExpandedRange(node.sourceSpans, fallbackRange)
                    node.setExpandedSourceRange(range)
                    prevText = null
                    lastEnd = range.last
                }
            }
        }
    }
}
