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

import com.android.tools.metalava.model.source.SourceModelIssues
import com.android.tools.metalava.model.source.doc.DocCommentContext
import com.android.tools.metalava.model.source.doc.DocumentationIssueReporter
import com.android.tools.metalava.model.source.doc.LabeledRefTagData
import com.android.tools.metalava.model.source.doc.TagTypes
import com.android.tools.metalava.model.source.doc.findEndOfReference
import com.android.tools.metalava.model.source.doc.isAsciiLetter
import com.android.tools.metalava.model.source.doc.isHorizontalWhitespace
import com.android.tools.metalava.model.source.doc.skipForwardsOverLeadingWhitespace
import com.android.tools.metalava.model.source.javadoc.FlagStateSpan
import com.android.tools.metalava.model.source.javadoc.JavadocInlineTag
import com.android.tools.metalava.model.source.javadoc.JavadocText
import com.android.tools.metalava.model.source.javadoc.extractTagDataForTagType
import com.android.tools.metalava.reporter.Issues.Issue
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
import org.commonmark.parser.SourceLine
import org.commonmark.parser.beta.InlineContentParser
import org.commonmark.parser.beta.InlineContentParserFactory
import org.commonmark.parser.beta.InlineParserState
import org.commonmark.parser.beta.ParsedInline
import org.commonmark.parser.beta.Scanner

/**
 * Per-invocation mutable parsing state stored in [CommonMarkParser]'s [ThreadLocal] so a single
 * cached `org.commonmark` [Parser] instance can be reused across comments without rebuilding parser
 * tables on every comment.
 */
internal class CommonMarkParseState(
    /** Enclosing post-`{@if}` expanded Markdown document. */
    val expandedMarkdown: ExpandedMarkdown,

    /** Documentation context providing language mode, type parser, and reference resolution. */
    val context: DocCommentContext,

    /** Diagnostic reporter accepting character offsets in `expandedMarkdown.text` coordinates. */
    val expandedReporter: DocumentationIssueReporter,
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

    /** Expand [spans] into merged contiguous inclusive `start..end` runs in `expandedMarkdown`. */
    fun toExpandedRuns(spans: List<SourceSpan>): List<IntRange> {
        if (spans.isEmpty()) return emptyList()
        val textLen = expandedMarkdown.text.length
        if (textLen == 0) return emptyList()
        val maxIdx = textLen - 1
        val result = ArrayList<IntRange>(spans.size)
        for (span in spans) {
            if (span.length <= 0) continue
            val s = span.inputIndex
            if (s >= textLen) continue
            val e = (s + span.length - 1).coerceIn(s, maxIdx)
            val prev = result.lastOrNull()
            if (prev != null && prev.last + 1 == s) {
                result[result.lastIndex] = prev.first..e
            } else {
                result.add(s..e)
            }
        }
        return result
    }

    /**
     * Build a packed `[bodyOffset, expandedOffset, length]` offset map for the `\n`-joined content
     * of [lines].
     *
     * When no line carries a [SourceSpan], `\n` falls back to [fallbackExpandedOffset] rather than
     * document offset `0`.
     */
    fun buildLinesOffsetMap(lines: List<SourceLine>, fallbackExpandedOffset: Int): IntArray {
        val segs = IntArrayList(initialCapacity = 12)
        var bodyPos = 0
        var prevLineExpandedEnd = -1
        for (idx in lines.indices) {
            val line = lines[idx]
            val span = line.sourceSpan
            if (idx > 0) {
                // Map the `\n` separator to the offset right after the previous line.
                val nlExpanded =
                    if (prevLineExpandedEnd >= 0) {
                        prevLineExpandedEnd.coerceAtMost(expandedMarkdown.text.length)
                    } else if (idx == 1) {
                        fallbackExpandedOffset.coerceAtMost(expandedMarkdown.text.length)
                    } else if (span != null) {
                        (toExpandedOffset(span.inputIndex) - 1).coerceAtLeast(0)
                    } else {
                        fallbackExpandedOffset
                    }
                segs.add(bodyPos)
                segs.add(nlExpanded)
                segs.add(1)
                bodyPos++
            }
            val lineLen = line.content.length
            if (lineLen > 0 && span != null) {
                val lineRuns = toExpandedRuns(listOf(span))
                var runBodyPos = bodyPos
                for (run in lineRuns) {
                    val runLen = run.last - run.first + 1
                    segs.add(runBodyPos)
                    segs.add(run.first)
                    segs.add(runLen)
                    runBodyPos += runLen
                }
                prevLineExpandedEnd =
                    lineRuns.lastOrNull()?.let { it.last + 1 } ?: prevLineExpandedEnd
                bodyPos += lineLen
            } else {
                if (span != null) {
                    prevLineExpandedEnd = toExpandedOffset(span.inputIndex)
                }
                bodyPos += lineLen
            }
        }
        return segs.toIntArray()
    }

    /**
     * Project [ExpandedMarkdown.flagStateSpans] through packed [bodyOffsetMap] into 0-based
     * coordinates over a tag body of length [bodyLength], coalescing adjacent equal spans.
     */
    fun sliceFlagStateSpans(bodyOffsetMap: IntArray, bodyLength: Int): List<FlagStateSpan> {
        val spans = expandedMarkdown.flagStateSpans
        if (spans.isEmpty() || bodyLength <= 0 || bodyOffsetMap.isEmpty()) return emptyList()
        val result = ArrayList<FlagStateSpan>()
        val count = bodyOffsetMap.size / 3
        for (i in 0 until count) {
            val dstStart = bodyOffsetMap[i * 3]
            val srcStart = bodyOffsetMap[i * 3 + 1]
            val len = bodyOffsetMap[i * 3 + 2]
            val srcEnd = srcStart + len
            for (span in spans) {
                if (span.endExclusive <= srcStart) continue
                if (span.startInclusive >= srcEnd) break
                val s = dstStart + (span.startInclusive - srcStart).coerceAtLeast(0)
                val e = dstStart + (span.endExclusive - srcStart).coerceAtMost(len)
                if (e > s) {
                    val prev = result.lastOrNull()
                    if (
                        prev != null && prev.endExclusive == s && prev.flagState == span.flagState
                    ) {
                        result[result.lastIndex] =
                            FlagStateSpan(prev.startInclusive, e, prev.flagState)
                    } else {
                        result.add(FlagStateSpan(s, e, span.flagState))
                    }
                }
            }
        }
        return result
    }
}

/**
 * Stage 2 CommonMark parser backed by `org.commonmark:commonmark`, normalizing its [Document] in
 * place inside [MarkdownContent] using only public APIs.
 */
internal object CommonMarkParser {
    /** Per-thread active [CommonMarkParseState] consumed by custom CommonMark hooks. */
    private val activeState = ThreadLocal<CommonMarkParseState?>()

    /** Cached reusable full-document CommonMark parser configured with Metalava extensions. */
    private val documentParser: Parser =
        Parser.builder()
            .customInlineContentParserFactory(JavadocInlineTagParserFactory())
            .includeSourceSpans(IncludeSourceSpans.BLOCKS_AND_INLINES)
            .build()

    /**
     * Parse [expandedMarkdown] into a normalized [MarkdownContent] wrapping `org.commonmark`'s
     * [Document].
     */
    fun parseDocument(
        expandedMarkdown: ExpandedMarkdown,
        context: DocCommentContext,
        expandedReporter: DocumentationIssueReporter,
    ): MarkdownContent {
        val state =
            CommonMarkParseState(
                expandedMarkdown = expandedMarkdown,
                context = context,
                expandedReporter = expandedReporter,
            )
        val prevState = activeState.get()
        activeState.set(state)
        return try {
            val doc = documentParser.parse(expandedMarkdown.text) as Document
            normalizeBlocks(doc, state)
            MarkdownContent(
                document = doc,
                expandedSource = expandedMarkdown.text,
                flagStateSpans = expandedMarkdown.flagStateSpans,
            )
        } finally {
            if (prevState == null) {
                activeState.remove()
            } else {
                activeState.set(prevState)
            }
        }
    }

    /** [InlineContentParserFactory] triggered on `'{'` for native Javadoc `{@tag ...}` tags. */
    private class JavadocInlineTagParserFactory : InlineContentParserFactory {
        override fun getTriggerCharacters(): Set<Char> = TRIGGER_CHARS

        override fun create(): InlineContentParser = JavadocInlineTagParser()

        companion object {
            /** Trigger character set containing only `'{'`. */
            private val TRIGGER_CHARS = setOf('{')
        }
    }

    /** [InlineContentParser] parsing native Javadoc `{@tag ...}` inline tags. */
    private class JavadocInlineTagParser : InlineContentParser {
        override fun tryParse(inlineParserState: InlineParserState): ParsedInline? {
            val state = activeState.get() ?: return ParsedInline.none()
            val scanner = inlineParserState.scanner()
            val tagStart = scanner.position()
            if (!scanner.next('{') || !scanner.next('@')) return ParsedInline.none()

            val nameStart = scanner.position()
            var nameLen = 0
            while (true) {
                val ch = scanner.peek()
                if (ch == Scanner.END || !isAsciiLetter(ch)) break
                scanner.next()
                nameLen++
            }
            if (nameLen == 0) return ParsedInline.none()
            val nameEnd = scanner.position()

            val tagNameSource = scanner.getSource(nameStart, nameEnd)
            val tagName = tagNameSource.content
            val tagType = TagTypes.tagTypeOf(tagName)

            if (!tagType.form.supportsInlineTag) {
                val nameStartExpanded =
                    state.toExpandedOffset(tagNameSource.sourceSpans.firstOrNull()?.inputIndex ?: 0)
                state.expandedReporter.report(
                    SourceModelIssues.INVALID_TAG_FORM,
                    "Cannot use '$tagName' as an inline tag",
                    nameStartExpanded,
                )
            }

            // Consume horizontal whitespace immediately following the tag name.
            var skippedHorizontalSpaces = 0
            while (true) {
                val ch = scanner.peek()
                if (ch == Scanner.END || !isHorizontalWhitespace(ch)) break
                scanner.next()
                skippedHorizontalSpaces++
            }

            val bodyStart = scanner.position()
            var depth = 1
            var closed = false
            while (true) {
                val ch = scanner.peek()
                if (ch == Scanner.END) break
                when (ch) {
                    '{' -> {
                        depth++
                        scanner.next()
                    }
                    '}' -> {
                        depth--
                        if (depth == 0) {
                            closed = true
                            break
                        }
                        scanner.next()
                    }
                    else -> scanner.next()
                }
            }
            val bodyEnd = scanner.position()
            if (closed) {
                scanner.next()
            }
            val tagEnd = scanner.position()

            val tagSource = scanner.getSource(tagStart, tagEnd)
            val tagSourceRange = state.toExpandedRange(tagSource.sourceSpans, 0..0)

            if (!closed) {
                state.expandedReporter.report(
                    SourceModelIssues.UNCLOSED_INLINE_TAG,
                    "unclosed inline '@$tagName' tag",
                    tagSourceRange.first,
                )
            }

            val bodySource = scanner.getSource(bodyStart, bodyEnd)
            val bodyLines = bodySource.lines
            val bodyText = bodySource.content

            if (bodyText.isEmpty()) {
                val node =
                    JavadocInlineTagNode(
                        inlineTag = JavadocInlineTag(tagType, null, null),
                        tagSourceRange = tagSourceRange,
                        referenceSourceRange = null,
                    )
                return ParsedInline.of(node, tagEnd)
            }

            val tagBodyStartFallback =
                (tagSourceRange.first + tagName.length + 2).coerceAtMost(tagSourceRange.last)
            // When a newline immediately follows the tag name (and optional horizontal spaces),
            // line 0's empty slice lacks a SourceSpan; anchor that newline on line 1 instead of
            // stepping backward into line 2's stripped container prefix (e.g. `> `).
            val firstLineEndFallback =
                tagNameSource.sourceSpans.lastOrNull()?.let {
                    state.toExpandedOffset(it.inputIndex + it.length + skippedHorizontalSpaces)
                } ?: tagBodyStartFallback
            val bodyOffsetMap = state.buildLinesOffsetMap(bodyLines, firstLineEndFallback)
            val bodySpans = state.sliceFlagStateSpans(bodyOffsetMap, bodyText.length)

            if (tagType.containsTextOnly) {
                val javadocText = JavadocText(bodyText, bodySpans.ifEmpty { null })
                val fallbackBodyExpanded =
                    bodyLines
                        .firstOrNull { it.sourceSpan != null }
                        ?.sourceSpan
                        ?.let { state.toExpandedOffset(it.inputIndex) } ?: tagBodyStartFallback
                val tagReporter =
                    object : DocumentationIssueReporter {
                        override fun report(issue: Issue, message: String, charOffset: Int) {
                            val clamped = charOffset.coerceIn(0, bodyText.length)
                            val expandedOffset =
                                lookupPackedSegmentOffset(
                                    bodyOffsetMap,
                                    clamped,
                                    fallbackBodyExpanded,
                                )
                            state.expandedReporter.report(issue, message, expandedOffset)
                        }
                    }
                val extracted =
                    javadocText.extractTagDataForTagType(state.context, tagType, tagReporter)
                var referenceSourceRange: IntRange? = null
                if (extracted.tagData is LabeledRefTagData) {
                    val refStart = bodyText.skipForwardsOverLeadingWhitespace(0)
                    if (refStart < bodyText.length) {
                        val refEnd = bodyText.findEndOfReference(refStart)
                        if (refEnd > refStart) {
                            val srcStart =
                                lookupPackedSegmentOffset(
                                    bodyOffsetMap,
                                    refStart,
                                    fallbackBodyExpanded,
                                )
                            val srcEnd =
                                lookupPackedSegmentOffset(
                                    bodyOffsetMap,
                                    refEnd - 1,
                                    srcStart,
                                )
                            referenceSourceRange = srcStart..srcEnd
                        }
                    }
                }
                val node =
                    JavadocInlineTagNode(
                        inlineTag =
                            JavadocInlineTag(tagType, extracted.tagData, extracted.remainder),
                        tagSourceRange = tagSourceRange,
                        referenceSourceRange = referenceSourceRange,
                    )
                return ParsedInline.of(node, tagEnd)
            }

            // Recursive rich inline tag body parsing is added in the next commit.
            val richContent = JavadocText(bodyText, bodySpans.ifEmpty { null })
            val node =
                JavadocInlineTagNode(
                    inlineTag = JavadocInlineTag(tagType, null, richContent),
                    tagSourceRange = tagSourceRange,
                    referenceSourceRange = null,
                )
            return ParsedInline.of(node, tagEnd)
        }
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
                is JavadocInlineTagNode -> {
                    node.setExpandedSourceRange(node.tagSourceRange)
                    prevText = null
                    lastEnd = node.tagSourceRange.last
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
