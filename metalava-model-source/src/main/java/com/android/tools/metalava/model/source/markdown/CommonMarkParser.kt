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

import com.android.tools.metalava.model.api.flags.AdditionFlagState
import com.android.tools.metalava.model.api.flags.FlagState
import com.android.tools.metalava.model.source.SourceModelIssues
import com.android.tools.metalava.model.source.doc.DocCommentContext
import com.android.tools.metalava.model.source.doc.DocumentationIssueReporter
import com.android.tools.metalava.model.source.doc.LabeledRefTagData
import com.android.tools.metalava.model.source.doc.LabeledRefTagType
import com.android.tools.metalava.model.source.doc.TagTypes
import com.android.tools.metalava.model.source.doc.collapseSpaces
import com.android.tools.metalava.model.source.doc.findEndOfReference
import com.android.tools.metalava.model.source.doc.isAsciiLetter
import com.android.tools.metalava.model.source.doc.isHorizontalWhitespace
import com.android.tools.metalava.model.source.doc.skipForwardsOverLeadingWhitespace
import com.android.tools.metalava.model.source.javadoc.FlagStateSpan
import com.android.tools.metalava.model.source.javadoc.JavadocContent
import com.android.tools.metalava.model.source.javadoc.JavadocInlineTag
import com.android.tools.metalava.model.source.javadoc.JavadocText
import com.android.tools.metalava.model.source.javadoc.extractTagDataForTagType
import com.android.tools.metalava.reporter.Issues.Issue
import com.android.tools.metalava.reporter.LocationSpecificReporter
import java.util.Arrays
import java.util.Locale
import org.commonmark.node.Block
import org.commonmark.node.BlockQuote
import org.commonmark.node.BulletList
import org.commonmark.node.Code
import org.commonmark.node.CustomBlock
import org.commonmark.node.CustomNode
import org.commonmark.node.Document
import org.commonmark.node.Emphasis
import org.commonmark.node.HardLineBreak
import org.commonmark.node.Heading
import org.commonmark.node.HtmlInline
import org.commonmark.node.Image
import org.commonmark.node.Link
import org.commonmark.node.LinkReferenceDefinition
import org.commonmark.node.ListItem
import org.commonmark.node.Node
import org.commonmark.node.OrderedList
import org.commonmark.node.Paragraph
import org.commonmark.node.SoftLineBreak
import org.commonmark.node.SourceSpan
import org.commonmark.node.StrongEmphasis
import org.commonmark.node.Text
import org.commonmark.parser.IncludeSourceSpans
import org.commonmark.parser.InlineParser
import org.commonmark.parser.InlineParserContext
import org.commonmark.parser.Parser
import org.commonmark.parser.SourceLine
import org.commonmark.parser.SourceLines
import org.commonmark.parser.beta.InlineContentParser
import org.commonmark.parser.beta.InlineContentParserFactory
import org.commonmark.parser.beta.InlineParserState
import org.commonmark.parser.beta.LinkInfo
import org.commonmark.parser.beta.LinkProcessor
import org.commonmark.parser.beta.LinkResult
import org.commonmark.parser.beta.ParsedInline
import org.commonmark.parser.beta.Position
import org.commonmark.parser.beta.Scanner
import org.commonmark.parser.block.AbstractBlockParser
import org.commonmark.parser.block.AbstractBlockParserFactory
import org.commonmark.parser.block.BlockContinue
import org.commonmark.parser.block.BlockStart
import org.commonmark.parser.block.MatchedBlockParser
import org.commonmark.parser.block.ParserState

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

    /** Optional factory converting parsed rich inline tag bodies into [JavadocContent]. */
    val richInlineTagContentFactory: ((Document, String, List<FlagStateSpan>) -> JavadocContent?)?,

    /**
     * Optional document-level packed `[maskedOffset, expandedOffset, length]` offset map when blank
     * lines inside multi-line `{@tag ...}` spans were masked before parsing, or `null` when
     * `documentParser` input is identical to `expandedMarkdown.text`.
     */
    val documentOffsetMap: IntArray? = null,

    /**
     * Sorted `documentParser` input offsets of synthetic blank-line sentinel characters inserted to
     * preserve blank lines inside multi-line `{@tag ...}` spans.
     */
    val syntheticBlankOffsets: IntArray = EMPTY_INT_ARRAY,

    /** Private-use sentinel character absent from `expandedMarkdown.text` used for masking. */
    val blankLineMaskChar: Char = '\uE000',
) {
    /**
     * Active packed `[localOffset, targetOffset, length]` offset map when parsing a GFM table cell
     * containing `\|` or a nested rich inline tag body, or `null` for document coordinates.
     */
    var activeOffsetMap: IntArray? = null
        private set

    /**
     * Whether [activeOffsetMap] maps into `documentParser` coordinates (requiring composition
     * through [documentOffsetMap]) rather than directly into `expandedMarkdown.text`.
     */
    var activeOffsetMapMapsToDoc: Boolean = false
        private set

    /**
     * Additive offset applied to `parseOffset` before looking up [activeOffsetMap] (for example,
     * `-1` inside `inlineOnlyParser`'s 1-char trigger prefix).
     */
    var activeInputOffsetDelta: Int = 0
        private set

    /** Nesting depth of recursive rich inline tag body parses (`> 0` inside `{@summary}`, etc.). */
    var richInlineTagDepth: Int = 0

    /**
     * Lazily populated enclosing document's CommonMark §4.7 link reference definitions (keyed by
     * normalized label), populated only if a rich inline tag body contains `'['` and the document
     * contains `"]:"` so nested reference links honor outer definitions without extra parsing cost.
     */
    var outerLinkDefinitions: Map<String, LinkReferenceDefinition>? = null

    /**
     * Raw titles of [LinkReferenceDefinition]s whose source spans overlapped
     * [syntheticBlankOffsets], so reference links copying those titles have [blankLineMaskChar]
     * stripped without altering unrelated decoded character references.
     */
    var maskedLinkDefTitles: Set<String> = emptySet()

    /**
     * Execute [block] with [offsetMap] installed as [activeOffsetMap], restoring previous state.
     */
    inline fun <R> withOffsetMap(
        offsetMap: IntArray?,
        mapsToDoc: Boolean = true,
        inputOffsetDelta: Int = 0,
        block: () -> R,
    ): R {
        val prevMap = activeOffsetMap
        val prevMapsToDoc = activeOffsetMapMapsToDoc
        val prevDelta = activeInputOffsetDelta
        activeOffsetMap = offsetMap
        activeOffsetMapMapsToDoc = mapsToDoc
        activeInputOffsetDelta = inputOffsetDelta
        return try {
            block()
        } finally {
            activeOffsetMap = prevMap
            activeOffsetMapMapsToDoc = prevMapsToDoc
            activeInputOffsetDelta = prevDelta
        }
    }

    /** Return `true` if [line] is a synthetic blank-line sentinel in document coordinates. */
    fun isSyntheticBlankLine(line: SourceLine): Boolean {
        if (activeOffsetMap != null || syntheticBlankOffsets.isEmpty()) return false
        val span = line.sourceSpan ?: return false
        return line.content.length == 1 &&
            line.content[0] == blankLineMaskChar &&
            span.length == 1 &&
            Arrays.binarySearch(syntheticBlankOffsets, span.inputIndex) >= 0
    }

    /** Return `true` if any span in [spans] covers an entry of [syntheticBlankOffsets]. */
    fun hasSyntheticBlankOverlap(spans: List<SourceSpan>): Boolean {
        for (span in spans) {
            val start = span.inputIndex
            val end = start + span.length
            val idx = Arrays.binarySearch(syntheticBlankOffsets, start)
            val pos = if (idx >= 0) idx else -(idx + 1)
            if (pos < syntheticBlankOffsets.size && syntheticBlankOffsets[pos] < end) {
                return true
            }
        }
        return false
    }

    /** Strip every occurrence of [blankLineMaskChar] from [literal]. */
    private fun stripMaskChar(literal: String): String {
        val sb = StringBuilder(literal.length)
        for (ch in literal) {
            if (ch != blankLineMaskChar) sb.append(ch)
        }
        return sb.toString()
    }

    /**
     * Strip any synthetic [blankLineMaskChar] characters introduced by blank-line masking from
     * [literal] when [spans] overlaps [syntheticBlankOffsets].
     */
    fun stripSyntheticBlankChars(literal: String, spans: List<SourceSpan>): String {
        if (
            activeOffsetMap != null ||
                syntheticBlankOffsets.isEmpty() ||
                blankLineMaskChar !in literal ||
                !hasSyntheticBlankOverlap(spans)
        ) {
            return literal
        }
        return stripMaskChar(literal)
    }

    /**
     * Strip synthetic [blankLineMaskChar] characters from a [Link] or [Image] [title] when either
     * the inline node's own [spans] overlaps [syntheticBlankOffsets] or [title] came from a
     * [LinkReferenceDefinition] listed in [maskedLinkDefTitles].
     */
    fun stripSyntheticBlankTitle(title: String?, spans: List<SourceSpan>): String? {
        if (title == null || syntheticBlankOffsets.isEmpty() || blankLineMaskChar !in title) {
            return title
        }
        val fromInlineSpan = activeOffsetMap == null && hasSyntheticBlankOverlap(spans)
        return if (fromInlineSpan || title in maskedLinkDefTitles) stripMaskChar(title) else title
    }

    /** Map a 0-based `parseOffset` into `expandedMarkdown.text` coordinates. */
    fun toExpandedOffset(parseOffset: Int): Int {
        val textLen = expandedMarkdown.text.length
        val adjusted = parseOffset + activeInputOffsetDelta
        val map = activeOffsetMap
        if (map != null) {
            val mapped = lookupPackedSegmentOffset(map, adjusted, 0)
            val docMap = if (activeOffsetMapMapsToDoc) documentOffsetMap else null
            val expanded =
                if (docMap != null) lookupPackedSegmentOffset(docMap, mapped, 0) else mapped
            return expanded.coerceIn(0, textLen)
        }
        val docMap = documentOffsetMap ?: return adjusted.coerceIn(0, textLen)
        return lookupPackedSegmentOffset(docMap, adjusted, 0).coerceIn(0, textLen)
    }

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

    /**
     * Expand [spans] into merged contiguous inclusive `start..end` runs in `expandedMarkdown.text`
     * coordinates, splitting wherever [activeOffsetMap] or [documentOffsetMap] jumps over stripped
     * prefixes, masked blank lines, or `\|`.
     */
    fun toExpandedRuns(spans: List<SourceSpan>): List<IntRange> {
        if (spans.isEmpty()) return emptyList()
        val textLen = expandedMarkdown.text.length
        if (textLen == 0) return emptyList()
        val maxIdx = textLen - 1
        val needsPiecewise =
            activeOffsetMap != null || documentOffsetMap != null || activeInputOffsetDelta != 0
        val result = ArrayList<IntRange>(spans.size)

        fun addRun(start: Int, end: Int) {
            val s = start.coerceIn(0, maxIdx)
            val e = end.coerceIn(s, maxIdx)
            val prev = result.lastOrNull()
            if (prev != null && prev.last + 1 == s) {
                result[result.lastIndex] = prev.first..e
            } else {
                result.add(s..e)
            }
        }

        for (span in spans) {
            if (span.length <= 0) continue
            if (!needsPiecewise) {
                val s = span.inputIndex
                val e = span.inputIndex + span.length - 1
                if (s < textLen) addRun(s, e)
            } else {
                val startOffset = span.inputIndex
                val endOffset = startOffset + span.length
                var i = startOffset
                while (i < endOffset) {
                    val srcStart = toExpandedOffset(i)
                    var runEnd = i + 1
                    while (
                        runEnd < endOffset && toExpandedOffset(runEnd) == srcStart + (runEnd - i)
                    ) {
                        runEnd++
                    }
                    if (srcStart < textLen) {
                        addRun(srcStart, srcStart + (runEnd - i) - 1)
                    }
                    i = runEnd
                }
            }
        }
        return result
    }

    /**
     * Trim leading and trailing whitespace characters from [runs] against `expandedMarkdown.text`.
     */
    fun trimWhitespaceRuns(runs: List<IntRange>): List<IntRange> {
        if (runs.isEmpty()) return emptyList()
        val src = expandedMarkdown.text
        val trimmed = runs.toMutableList()

        while (trimmed.isNotEmpty()) {
            val first = trimmed[0]
            var s = first.first
            while (s <= first.last && src[s].isWhitespace()) s++
            if (s > first.last) {
                trimmed.removeAt(0)
            } else {
                trimmed[0] = s..first.last
                break
            }
        }

        while (trimmed.isNotEmpty()) {
            val lastIdx = trimmed.lastIndex
            val last = trimmed[lastIdx]
            var e = last.last
            while (e >= last.first && src[e].isWhitespace()) e--
            if (e < last.first) {
                trimmed.removeAt(lastIdx)
            } else {
                trimmed[lastIdx] = last.first..e
                break
            }
        }
        return trimmed
    }

    /**
     * Return the [FlagState] guarding every character across [runs] by intersecting
     * [ExpandedMarkdown.flagStateForRange] over each contiguous run.
     */
    fun flagStateForRuns(runs: List<IntRange>): FlagState {
        if (expandedMarkdown.flagStateSpans.isEmpty() || runs.isEmpty()) return FlagState.NONE
        var result: FlagState? = null
        var commonFlags: Set<String>? = null
        for (run in runs) {
            val runState = expandedMarkdown.flagStateForRange(run.first, run.last + 1)
            if (runState === FlagState.NONE) return FlagState.NONE
            val current = result
            if (current == null) {
                result = runState
            } else if (current != runState) {
                val prevFlags =
                    commonFlags
                        ?: (current.addition as? AdditionFlagState.Flagged)?.flags
                        ?: return FlagState.NONE
                val nextFlags =
                    (runState.addition as? AdditionFlagState.Flagged)?.flags
                        ?: return FlagState.NONE
                val intersected = prevFlags.intersect(nextFlags)
                if (intersected.isEmpty()) return FlagState.NONE
                commonFlags = intersected
                result = FlagState(addition = AdditionFlagState.Flagged(intersected))
            }
        }
        return result ?: FlagState.NONE
    }

    /**
     * Build a packed `[bodyOffset, expandedOffset, length]` offset map for the `\n`-joined content
     * of [lines] (resolving through [activeOffsetMap] / [documentOffsetMap] if active).
     *
     * Any synthetic blank-line sentinel lines (where [isSyntheticBlankLine] is `true`) are mapped
     * as empty lines whose `\n` corresponds to the original blank line's newline in
     * `expandedMarkdown.text`. When no line carries a [SourceSpan], `\n` falls back to
     * [fallbackExpandedOffset] rather than document offset `0`.
     */
    fun buildLinesOffsetMap(lines: List<SourceLine>, fallbackExpandedOffset: Int): IntArray {
        val segs = IntArrayList(initialCapacity = 12)
        var bodyPos = 0
        var prevLineExpandedEnd = -1
        for (idx in lines.indices) {
            val line = lines[idx]
            val span = line.sourceSpan
            val isSyntheticBlank = isSyntheticBlankLine(line)
            if (idx > 0) {
                // Map the `\n` separator to the offset right after the previous line.
                val nlExpanded =
                    if (prevLineExpandedEnd >= 0) {
                        prevLineExpandedEnd.coerceAtMost(expandedMarkdown.text.length)
                    } else if (idx == 1 || isSyntheticBlank) {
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
            if (isSyntheticBlank && span != null) {
                prevLineExpandedEnd = toExpandedOffset(span.inputIndex + 1)
                continue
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

    companion object {
        /** Shared empty [IntArray] used when no blank lines were masked. */
        val EMPTY_INT_ARRAY = IntArray(0)
    }
}

/**
 * Stage 2 CommonMark + GFM + JEP 467 parser backed by `org.commonmark:commonmark`, normalizing its
 * [Document] in place inside [MarkdownContent].
 *
 * Uses only public `org.commonmark` APIs:
 * - [GfmTableBlockParser] (`AbstractBlockParser` / `BlockParserFactory`) for GFM §4.10 pipe tables
 *   with exact `\|` offset preservation and `{@code a|b}` support,
 * - [JavadocInlineTagParserFactory] (`InlineContentParserFactory` triggered on `'{'`) for native
 *   Javadoc `{@tag ...}` inline tags,
 * - [Jep467LinkProcessor] (`LinkProcessor`) for JEP 467 `[Ref]`, `[Ref][]`, and `[label][Ref]`
 *   program-element reference links, and
 * - `IncludeSourceSpans.BLOCKS_AND_INLINES` for exact raw `line:col` diagnostic mapping and
 *   lossless `PRESERVE`-mode span-patching.
 */
internal object CommonMarkParser {
    /** Non-letter trigger prefix ensuring [RawInlineBlockParser] claims line 0 of inline parses. */
    private const val RAW_INLINE_PREFIX = '\u0001'

    /** Maximum recursive nesting depth for rich inline tag bodies (DoS / stack-overflow bound). */
    private const val MAX_RICH_INLINE_TAG_DEPTH = 32

    /** Per-thread active [CommonMarkParseState] consumed by custom CommonMark hooks. */
    private val activeState = ThreadLocal<CommonMarkParseState?>()

    /** Cached reusable full-document CommonMark parser configured with Metalava extensions. */
    private val documentParser: Parser =
        Parser.builder()
            .customBlockParserFactory(GfmTableBlockParser.Factory { activeState.get() })
            .customInlineContentParserFactory(JavadocInlineTagParserFactory())
            .linkProcessor(Jep467LinkProcessor())
            .includeSourceSpans(IncludeSourceSpans.BLOCKS_AND_INLINES)
            .build()

    /**
     * Cached reusable inline-only CommonMark parser used to recursively parse rich Javadoc inline
     * tag bodies (`{@summary ...}`, `{@return ...}`, `{@index ...}`). Uses [RawInlineBlockParser]
     * so `ParagraphParser` and `LinkReferenceDefinitionParser` never consume `[Foo]: bar` text as
     * block-level link reference definitions.
     */
    private val inlineOnlyParser: Parser =
        Parser.builder()
            .enabledBlockTypes(emptySet())
            .customBlockParserFactory(RawInlineBlockParser.Factory())
            .customInlineContentParserFactory(JavadocInlineTagParserFactory())
            .linkProcessor(Jep467LinkProcessor())
            .includeSourceSpans(IncludeSourceSpans.BLOCKS_AND_INLINES)
            .build()

    /**
     * Side-effect-free probe parser invoked only when a comment contains `{@`, a blank line, and a
     * later `}` to detect paragraphs split inside multi-line `{@tag ...}` spans while honoring full
     * CommonMark block/inline precedence (fenced/indented code, HTML blocks, link defs, code
     * spans).
     */
    private val unclosedTagProbeParser: Parser =
        Parser.builder()
            .customBlockParserFactory(GfmTableBlockParser.Factory { null })
            .customInlineContentParserFactory(UnclosedInlineTagProbeFactory())
            .includeSourceSpans(IncludeSourceSpans.BLOCKS_AND_INLINES)
            .build()

    /**
     * Cached reusable block-only CommonMark parser (with a no-op [InlineParser]) used lazily only
     * when a rich inline tag body contains `'['` and the document contains `"]:"` so nested links
     * honor outer CommonMark §4.7 link reference definitions while preserving left-to-right order.
     */
    private val blockOnlyDefParser: Parser =
        Parser.builder().inlineParserFactory { InlineParser { _, _ -> } }.build()

    /**
     * Parse [expandedMarkdown] into a normalized [MarkdownContent] wrapping `org.commonmark`'s
     * [Document].
     *
     * When non-null, [richInlineTagContentFactory] receives `(bodyDoc, bodyText, flagSpans)` for
     * each rich inline tag body, where `bodyDoc` retains enclosing-document `expandedSource`
     * coordinates while `bodyText` and `flagSpans` are 0-based over the tag body.
     */
    fun parseDocument(
        expandedMarkdown: ExpandedMarkdown,
        context: DocCommentContext,
        expandedReporter: DocumentationIssueReporter,
        richInlineTagContentFactory: ((Document, String, List<FlagStateSpan>) -> JavadocContent?)? =
            null,
    ): MarkdownContent {
        val masked =
            if (hasPotentialMultiLineInlineTagWithBlankLine(expandedMarkdown.text)) {
                maskInlineTagBlankLines(expandedMarkdown.text)
            } else {
                null
            }
        val parseText = masked?.text ?: expandedMarkdown.text
        val state =
            CommonMarkParseState(
                expandedMarkdown = expandedMarkdown,
                context = context,
                expandedReporter = expandedReporter,
                richInlineTagContentFactory = richInlineTagContentFactory,
                documentOffsetMap = masked?.offsetMap,
                syntheticBlankOffsets =
                    masked?.syntheticBlankOffsets ?: CommonMarkParseState.EMPTY_INT_ARRAY,
                blankLineMaskChar = masked?.maskChar ?: '\uE000',
            )
        val prevState = activeState.get()
        activeState.set(state)
        return try {
            val doc = documentParser.parse(parseText) as Document
            if (state.syntheticBlankOffsets.isNotEmpty()) {
                state.maskedLinkDefTitles = collectMaskedLinkDefTitles(doc, state)
            }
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
            val bodyText =
                if (
                    state.syntheticBlankOffsets.isNotEmpty() &&
                        bodyLines.any { state.isSyntheticBlankLine(it) }
                ) {
                    buildString {
                        for (i in bodyLines.indices) {
                            if (i > 0) append('\n')
                            val line = bodyLines[i]
                            if (!state.isSyntheticBlankLine(line)) {
                                append(line.content)
                            }
                        }
                    }
                } else {
                    bodySource.content
                }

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
                        .firstOrNull { it.sourceSpan != null && !state.isSyntheticBlankLine(it) }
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

            // Rich inline tag (`{@summary ...}`, `{@return ...}`, `{@index ...}`): parse eagerly in
            // document order so reference checks and diagnostics follow source order.
            val bodySourceRange =
                if (bodyOffsetMap.isNotEmpty()) {
                    val firstStart = bodyOffsetMap[1]
                    val lastBase = bodyOffsetMap.size - 3
                    val lastEnd =
                        (bodyOffsetMap[lastBase + 1] + bodyOffsetMap[lastBase + 2] - 1)
                            .coerceAtLeast(firstStart)
                    firstStart..lastEnd
                } else {
                    tagSourceRange
                }
            val richContent =
                if (state.richInlineTagDepth < MAX_RICH_INLINE_TAG_DEPTH) {
                    if (
                        state.outerLinkDefinitions == null &&
                            '[' in bodyText &&
                            "]:" in state.expandedMarkdown.text
                    ) {
                        val defDoc =
                            blockOnlyDefParser.parse(state.expandedMarkdown.text) as Document
                        state.outerLinkDefinitions = collectLinkReferenceDefinitions(defDoc)
                    }
                    val bodyDoc =
                        parseRichInlineTagBody(bodyText, bodyOffsetMap, bodySourceRange, state)
                    state.richInlineTagContentFactory?.invoke(bodyDoc, bodyText, bodySpans)
                        ?: JavadocText(bodyText, bodySpans.ifEmpty { null })
                } else {
                    JavadocText(bodyText, bodySpans.ifEmpty { null })
                }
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
     * [LinkProcessor] resolving JEP 467 program-element reference links (`[Ref]`, `[Ref][]`, and
     * `[label][Ref]`) while respecting CommonMark link reference definition precedence (including
     * outer-document definitions for both links and `![alt][img]` images inside rich inline tags).
     */
    private class Jep467LinkProcessor : LinkProcessor {
        override fun process(
            linkInfo: LinkInfo,
            scanner: Scanner,
            context: InlineParserContext,
        ): LinkResult? {
            val state = activeState.get() ?: return LinkResult.none()

            // Inline links (`[text](dest)`) and inline images (`![alt](dest)`) use core handling.
            if (linkInfo.destination() != null) {
                return LinkResult.none()
            }

            val marker = linkInfo.marker()
            val isImage = marker?.literal == "!"
            if (marker != null && !isImage) {
                return LinkResult.none()
            }

            val label = linkInfo.label()
            // Per CommonMark §4.7 / §6.5, a second bracket pair containing only whitespace
            // (`[Foo][   ]` or `![alt][   ]`) is not a valid link label, so fall back to shortcut
            // form leaving `[   ]` unconsumed.
            val isWhitespaceOnlySecondBracket =
                label != null &&
                    label.isNotEmpty() &&
                    label.all { isMarkdownWhitespace(it) || it == '\u000B' }
            val effectiveLabel = if (isWhitespaceOnlySecondBracket) null else label
            val defLookupKey =
                if (!effectiveLabel.isNullOrEmpty()) effectiveLabel else linkInfo.text(scanner)

            fun wrapDefinition(def: LinkReferenceDefinition, resumePos: Position): LinkResult {
                val node: Node =
                    if (isImage) {
                        Image(def.destination, def.title)
                    } else {
                        Link(def.destination, def.title)
                    }
                val result = LinkResult.wrapTextIn(node, resumePos)
                return if (isImage) result.includeMarker() else result
            }

            // Explicit CommonMark link reference definitions always take precedence over JEP 467.
            val explicitDef =
                context.getDefinition(LinkReferenceDefinition::class.java, defLookupKey)
            if (explicitDef != null) {
                if (isWhitespaceOnlySecondBracket) {
                    return wrapDefinition(explicitDef, linkInfo.afterTextBracket())
                }
                return LinkResult.none()
            }

            // When recursively parsing a rich inline tag body, also honor enclosing document defs.
            if (state.richInlineTagDepth > 0) {
                val outerDefs = state.outerLinkDefinitions
                if (!outerDefs.isNullOrEmpty()) {
                    val outerDef = outerDefs[normalizeLinkLabel(defLookupKey)]
                    if (outerDef != null) {
                        val resumePos =
                            if (isWhitespaceOnlySecondBracket) {
                                linkInfo.afterTextBracket()
                            } else {
                                scanner.position()
                            }
                        return wrapDefinition(outerDef, resumePos)
                    }
                }
            }

            // Images (`![alt][Ref]`) never trigger JEP 467 program-element links.
            if (isImage) {
                return LinkResult.none()
            }

            val refForm: ReferenceLinkForm
            val rawRefLabel: String
            when {
                effectiveLabel == null -> {
                    refForm = ReferenceLinkForm.SHORTCUT
                    rawRefLabel = linkInfo.text(scanner)
                }
                effectiveLabel.isEmpty() -> {
                    refForm = ReferenceLinkForm.COLLAPSED
                    rawRefLabel = linkInfo.text(scanner)
                }
                else -> {
                    refForm = ReferenceLinkForm.FULL
                    rawRefLabel = effectiveLabel
                }
            }

            // CommonMark's parser skips the opener.bracketAfter rejection when a non-empty second
            // bracket pair is present; re-enforce no unescaped brackets on the shortcut fallback.
            if (isWhitespaceOnlySecondBracket && containsUnescapedBracket(rawRefLabel)) {
                return LinkResult.none()
            }

            val unescapedRef = unescapeReferenceBrackets(rawRefLabel).trim().collapseSpaces()
            if (unescapedRef.isEmpty()) return LinkResult.none()
            if ('(' in unescapedRef && !hasValidReferenceParameterList(unescapedRef)) {
                return LinkResult.none()
            }

            val parsedRef =
                LabeledRefTagType.parseReference(unescapedRef, state.context.docTypeParser)
                    ?: return LinkResult.none()

            val endPos =
                if (isWhitespaceOnlySecondBracket) {
                    linkInfo.afterTextBracket()
                } else {
                    scanner.position()
                }
            val refRuns: List<IntRange>
            val labelSourceRange: IntRange?
            if (refForm == ReferenceLinkForm.FULL) {
                val targetBracketSource = scanner.getSource(linkInfo.afterTextBracket(), endPos)
                val targetSpans = stripOuterBracketSpans(targetBracketSource.lines)
                refRuns = state.trimWhitespaceRuns(state.toExpandedRuns(targetSpans))

                val openSpan = linkInfo.openingBracket().sourceSpans.firstOrNull()
                val targetStartSpan = targetBracketSource.sourceSpans.firstOrNull()
                labelSourceRange =
                    if (openSpan != null && targetStartSpan != null) {
                        val lStart = state.toExpandedOffset(openSpan.inputIndex)
                        val lEnd =
                            state
                                .toExpandedOffset(targetStartSpan.inputIndex - 1)
                                .coerceAtLeast(lStart)
                        lStart..lEnd
                    } else {
                        null
                    }
            } else {
                val childSpans = collectSiblingSourceSpans(linkInfo.openingBracket().next)
                refRuns = state.trimWhitespaceRuns(state.toExpandedRuns(childSpans))
                labelSourceRange = null
            }

            val refSourceStart =
                refRuns.firstOrNull()?.first
                    ?: state.toExpandedOffset(
                        linkInfo.openingBracket().sourceSpans.firstOrNull()?.inputIndex ?: 0
                    )
            val activeFlagState = state.flagStateForRuns(refRuns)
            val refContext = state.context.withConditionFlagState(activeFlagState)
            val locReporter =
                object : LocationSpecificReporter {
                    override fun report(issue: Issue, message: String) {
                        state.expandedReporter.report(issue, message, refSourceStart)
                    }
                }

            val tagName = if (refForm == ReferenceLinkForm.FULL) "linkplain" else "link"
            val tagData =
                LabeledRefTagType.resolveCodeReference(
                    context = refContext,
                    reporter = locReporter,
                    parsedReference = parsedRef,
                    rawSourceReference = unescapedRef,
                    tagName = tagName,
                )

            if (
                refForm != ReferenceLinkForm.FULL ||
                    !hasNonBlankCommonMarkChildren(linkInfo.openingBracket().next)
            ) {
                tagData.checkExtractedContent(locReporter, remainder = null)
            }

            val codeRefNode = CodeReferenceNode(tagData, refForm, labelSourceRange)
            return if (refForm == ReferenceLinkForm.FULL) {
                LinkResult.wrapTextIn(codeRefNode, endPos)
            } else {
                LinkResult.replaceWith(codeRefNode, endPos)
            }
        }
    }

    /**
     * Normalize block children of [container] in place: unlink link reference definitions,
     * translate source spans to `expandedSource` coordinates, and normalize inline descendants
     * (applying each [GfmTableCell.cellOffsetMap] where present).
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
                is GfmTableBlock -> {
                    val fallbackRange = state.toExpandedRange(node.sourceSpans, 0..0)
                    node.setExpandedSourceRange(fallbackRange)
                    node.forEachChild { row ->
                        row.forEachChild { cell ->
                            if (cell is GfmTableCell) {
                                state.withOffsetMap(cell.cellOffsetMap) {
                                    normalizeInlines(cell, state, fallbackRange)
                                }
                            }
                        }
                    }
                }
                else -> node.setExpandedSourceRange(state.toExpandedRange(node.sourceSpans, 0..0))
            }
        }
    }

    /**
     * Normalize inline children of [container] in place: strip synthetic blank-line sentinel chars,
     * translate source spans to `expandedSource` coordinates, and coalesce adjacent [Text] nodes.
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
                    val literal =
                        state.stripSyntheticBlankChars(node.literal ?: "", node.sourceSpans)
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
                    node.literal =
                        state.stripSyntheticBlankChars(node.literal ?: "", node.sourceSpans)
                    node.setExpandedSourceRange(range)
                    prevText = null
                    lastEnd = range.last
                }
                is JavadocInlineTagNode -> {
                    node.setExpandedSourceRange(node.tagSourceRange)
                    prevText = null
                    lastEnd = node.tagSourceRange.last
                }
                is CodeReferenceNode -> {
                    val range = state.toExpandedRange(node.sourceSpans, fallbackRange)
                    node.setExpandedSourceRange(range)
                    if (node.form == ReferenceLinkForm.FULL) {
                        normalizeInlines(node, state, node.labelSourceRange ?: range)
                    }
                    prevText = null
                    lastEnd = range.last
                }
                is HtmlInline -> {
                    val range = state.toExpandedRange(node.sourceSpans, fallbackRange)
                    node.literal =
                        state.stripSyntheticBlankChars(node.literal ?: "", node.sourceSpans)
                    node.setExpandedSourceRange(range)
                    prevText = null
                    lastEnd = range.last
                }
                is Emphasis,
                is StrongEmphasis,
                is Link,
                is Image -> {
                    val range = state.toExpandedRange(node.sourceSpans, fallbackRange)
                    if (node is Link) {
                        node.title = state.stripSyntheticBlankTitle(node.title, node.sourceSpans)
                    } else if (node is Image) {
                        node.title = state.stripSyntheticBlankTitle(node.title, node.sourceSpans)
                    }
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

    /**
     * Parse the inline content of a rich Javadoc inline tag body (`{@summary ...}`, `{@return
     * ...}`, `{@index ...}`) into a single-paragraph [Document] using [RawInlineBlockParser] so
     * block constructs and CommonMark §4.7 link reference definitions (`[Foo]: bar`) are never
     * parsed inside the tag body.
     */
    private fun parseRichInlineTagBody(
        bodyText: String,
        bodyOffsetMap: IntArray,
        bodySourceRange: IntRange,
        state: CommonMarkParseState,
    ): Document {
        val doc = Document()
        val paragraph = Paragraph()
        paragraph.setExpandedSourceRange(bodySourceRange)
        doc.appendChild(paragraph)
        if (bodyText.isBlank()) {
            for (i in bodyText.indices) {
                if (bodyText[i] == '\n') {
                    val nlExpanded =
                        lookupPackedSegmentOffset(bodyOffsetMap, i, bodySourceRange.first)
                            .coerceIn(0, state.expandedMarkdown.text.length)
                    paragraph.appendChild(
                        SoftLineBreak().apply { setExpandedSourceRange(nlExpanded..nlExpanded) }
                    )
                }
            }
            return doc
        }

        state.richInlineTagDepth++
        try {
            state.withOffsetMap(bodyOffsetMap, mapsToDoc = false, inputOffsetDelta = -1) {
                val subDoc = inlineOnlyParser.parse(RAW_INLINE_PREFIX + bodyText) as Document
                val rawBlock = subDoc.firstChild as? RawInlineBlock ?: return@withOffsetMap
                rawBlock.forEachChild { child -> paragraph.appendChild(child) }
                normalizeInlines(paragraph, state, bodySourceRange)
            }
        } finally {
            state.richInlineTagDepth--
        }
        return doc
    }

    /** Custom CommonMark [CustomBlock] holding raw inline-only lines for rich inline tag bodies. */
    private class RawInlineBlock : CustomBlock()

    /**
     * [AbstractBlockParser] claiming every line of a rich inline tag body verbatim so
     * `ParagraphParser` and `LinkReferenceDefinitionParser` never run on inline-only tag bodies.
     */
    private class RawInlineBlockParser : AbstractBlockParser() {
        private val block = RawInlineBlock()
        private val lines = SourceLines.empty()

        override fun getBlock(): Block = block

        override fun tryContinue(state: ParserState): BlockContinue = BlockContinue.atIndex(0)

        override fun addLine(line: SourceLine) {
            lines.addLine(line)
        }

        override fun parseInlines(inlineParser: InlineParser) {
            inlineParser.parse(lines, block)
        }

        /** [AbstractBlockParserFactory] triggering on [RAW_INLINE_PREFIX] at document line 0. */
        class Factory : AbstractBlockParserFactory() {
            override fun tryStart(
                state: ParserState,
                matchedBlockParser: MatchedBlockParser,
            ): BlockStart? {
                if (matchedBlockParser.matchedBlockParser.block !is Document) {
                    return BlockStart.none()
                }
                val content = state.line.content
                if (state.index != 0 || content.isEmpty() || content[0] != RAW_INLINE_PREFIX) {
                    return BlockStart.none()
                }
                return BlockStart.of(RawInlineBlockParser()).atIndex(1)
            }
        }
    }

    /** Probe node recorded by [UnclosedInlineTagProbeFactory] for `{@tag` spans in paragraphs. */
    private class InlineTagProbeNode(
        /** Exact `inputIndex` of `'{'` starting `{@tag`. */
        val tagStartOffset: Int,

        /**
         * Remaining unclosed brace depth at `Scanner.END` (`0` when closed inside the paragraph).
         */
        val openDepth: Int,
    ) : CustomNode()

    /** Side-effect-free [InlineContentParserFactory] detecting unclosed `{@tag` spans in blocks. */
    private class UnclosedInlineTagProbeFactory : InlineContentParserFactory {
        override fun getTriggerCharacters(): Set<Char> = TRIGGER_CHARS

        override fun create(): InlineContentParser = InlineContentParser { inlineParserState ->
            val scanner = inlineParserState.scanner()
            val tagStart = scanner.position()
            if (!scanner.next('{') || !scanner.next('@'))
                return@InlineContentParser ParsedInline.none()
            var nameLen = 0
            while (true) {
                val ch = scanner.peek()
                if (ch == Scanner.END || !isAsciiLetter(ch)) break
                scanner.next()
                nameLen++
            }
            if (nameLen == 0) return@InlineContentParser ParsedInline.none()

            var depth = 1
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
                        scanner.next()
                        if (depth == 0) break
                    }
                    else -> scanner.next()
                }
            }
            val tagEnd = scanner.position()
            val startOffset =
                scanner.getSource(tagStart, tagEnd).sourceSpans.firstOrNull()?.inputIndex ?: 0
            ParsedInline.of(InlineTagProbeNode(startOffset, depth), tagEnd)
        }

        companion object {
            private val TRIGGER_CHARS = setOf('{')
        }
    }

    /**
     * Result of masking blank lines inside multi-line `{@tag ...}` spans before CommonMark parse.
     */
    private class MaskedBlankLines(
        val text: String,
        val offsetMap: IntArray,
        val syntheticBlankOffsets: IntArray,
        val maskChar: Char,
    )

    /** Enclosing container spec recorded while walking the probe AST to match blank lines. */
    private sealed interface ContainerSpec {
        /** A `>` blockquote marker (matching 0–3 spaces, `>`, and 1 optional space). */
        data object BlockQuote : ContainerSpec

        /** A list item requiring [requiredIndent] additional columns past the outer container. */
        data class ListItem(val requiredIndent: Int) : ContainerSpec
    }

    /** Candidate unclosed `{@tag` paragraph recorded by [unclosedTagProbeParser]. */
    private class UnclosedTagParagraph(
        val tagStartOffset: Int,
        val lastLineIndex: Int,
        val containers: List<ContainerSpec>,
    )

    /** A single blank line replacement keeping an open multi-line `{@tag ...}` in one paragraph. */
    private class BlankLineMask(
        val lineEnd: Int,
        val prefixEndOffset: Int,
        val spacesNeeded: Int,
    )

    /**
     * Fast `O(N)` pre-check returning `true` only when [text] contains `{@`, a later `}`, and at
     * least one blank-or-blockquote-blank line between them so the probe never runs on ordinary
     * comments.
     */
    private fun hasPotentialMultiLineInlineTagWithBlankLine(text: String): Boolean {
        val firstTag = text.indexOf("{@")
        if (firstTag < 0) return false
        val lastBrace = text.lastIndexOf('}')
        if (lastBrace <= firstTag + 2) return false
        var lineStart = text.indexOf('\n', firstTag)
        if (lineStart < 0 || lineStart >= lastBrace) return false
        lineStart++
        while (lineStart < lastBrace) {
            val nl = text.indexOf('\n', lineStart)
            val lineEnd = if (nl < 0) text.length else nl
            var blankOrQuoteBlank = true
            for (i in lineStart until lineEnd) {
                val c = text[i]
                if (c != ' ' && c != '\t' && c != '>') {
                    blankOrQuoteBlank = false
                    break
                }
            }
            if (blankOrQuoteBlank && lineEnd < lastBrace) return true
            if (nl < 0) break
            lineStart = nl + 1
        }
        return false
    }

    /**
     * Choose a Unicode Private Use Area character not appearing anywhere in [text] so synthetic
     * blank-line markers never collide with literal characters in the source comment.
     */
    private fun chooseBlankLineMaskChar(text: String): Char? {
        if ('\uE000' !in text) return '\uE000'
        val base = 0xE000
        val used = BooleanArray(0xF900 - base)
        for (i in 0 until text.length) {
            val code = text[i].code
            if (code in base..0xF8FF) {
                used[code - base] = true
            }
        }
        for (i in used.indices) {
            if (!used[i]) return (base + i).toChar()
        }
        return null
    }

    /**
     * Run [unclosedTagProbeParser] on [text] and mask blank lines inside multi-line `{@tag ...}`
     * paragraphs that have a matching `}` later within the same container, returning `null` if no
     * blank lines need masking.
     */
    private fun maskInlineTagBlankLines(text: String): MaskedBlankLines? {
        val probeDoc = unclosedTagProbeParser.parse(text) as Document

        // Build line start/end table once for O(1) line lookup.
        val lineStarts = ArrayList<Int>()
        val lineEnds = ArrayList<Int>()
        var pos = 0
        while (true) {
            val nl = text.indexOf('\n', pos)
            if (nl < 0) {
                lineStarts.add(pos)
                lineEnds.add(text.length)
                break
            }
            lineStarts.add(pos)
            lineEnds.add(nl)
            pos = nl + 1
            if (pos == text.length) break
        }

        val unclosedParagraphs = ArrayList<UnclosedTagParagraph>()
        val containers = ArrayList<ContainerSpec>()

        fun walkProbe(node: Node) {
            var child = node.firstChild
            while (child != null) {
                when (child) {
                    is Paragraph -> {
                        val lastInline = child.lastChild
                        if (lastInline is InlineTagProbeNode && lastInline.openDepth > 0) {
                            val lastLine = child.sourceSpans.lastOrNull()?.lineIndex
                            if (lastLine != null) {
                                unclosedParagraphs.add(
                                    UnclosedTagParagraph(
                                        tagStartOffset = lastInline.tagStartOffset,
                                        lastLineIndex = lastLine,
                                        containers = containers.toList(),
                                    )
                                )
                            }
                        }
                    }
                    is BlockQuote -> {
                        containers.add(ContainerSpec.BlockQuote)
                        walkProbe(child)
                        containers.removeAt(containers.lastIndex)
                    }
                    is ListItem -> {
                        containers.add(ContainerSpec.ListItem(child.contentIndent ?: 2))
                        walkProbe(child)
                        containers.removeAt(containers.lastIndex)
                    }
                    is BulletList,
                    is OrderedList -> walkProbe(child)
                }
                child = child.next
            }
        }
        walkProbe(probeDoc)

        if (unclosedParagraphs.isEmpty()) return null

        // Single O(N) raw-brace stack pass matching every `{` to its closing `}` offset.
        val targetStarts = HashMap<Int, Int>(unclosedParagraphs.size * 2)
        for (p in unclosedParagraphs) {
            targetStarts[p.tagStartOffset] = -1
        }
        val firstScanOffset = unclosedParagraphs.minOf { it.tagStartOffset }
        val braceStack = IntArray(64)
        var stackRef = braceStack
        var stackTop = 0
        for (i in firstScanOffset until text.length) {
            when (text[i]) {
                '{' -> {
                    if (stackTop == stackRef.size) {
                        stackRef = stackRef.copyOf(stackRef.size * 2)
                    }
                    stackRef[stackTop++] = i
                }
                '}' -> {
                    if (stackTop > 0) {
                        val openPos = stackRef[--stackTop]
                        if (targetStarts.containsKey(openPos)) {
                            targetStarts[openPos] = i
                        }
                    }
                }
            }
        }

        val committedMasks = ArrayList<BlankLineMask>()
        val pendingMasks = ArrayList<BlankLineMask>()
        val cursor = LineCursor(text)
        var skipUntilLine = -1
        var lastFailContainers: List<ContainerSpec>? = null
        var lastFailLine = -1

        fun recordContextIndependentFailure(
            containers: List<ContainerSpec>,
            candidateLastLine: Int,
            failLine: Int,
        ) {
            if (
                containers != lastFailContainers ||
                    failLine > lastFailLine ||
                    candidateLastLine >= lastFailLine
            ) {
                lastFailContainers = containers
                lastFailLine = failLine
            }
        }

        for (candidate in unclosedParagraphs) {
            if (candidate.lastLineIndex < skipUntilLine) continue
            val closeOffset = targetStarts[candidate.tagStartOffset] ?: -1
            if (closeOffset < 0) continue

            val closeLine = findLineIndex(lineStarts, closeOffset)
            if (closeLine <= candidate.lastLineIndex) continue
            if (
                candidate.lastLineIndex < lastFailLine &&
                    closeLine >= lastFailLine &&
                    candidate.containers == lastFailContainers
            ) {
                continue
            }

            pendingMasks.clear()
            var canReachClose = true
            var prevNonBlankStart = -1
            var prevNonBlankEnd = -1
            for (lineIdx in (candidate.lastLineIndex + 1)..closeLine) {
                val lStart = lineStarts[lineIdx]
                val lEnd = lineEnds[lineIdx]
                cursor.reset(lStart, lEnd)

                var matchedAllContainers = true
                var lastQuoteMissingSpace = false
                var pendingListIndent = 0
                for (cIdx in candidate.containers.indices) {
                    when (val spec = candidate.containers[cIdx]) {
                        ContainerSpec.BlockQuote -> {
                            val nonSpace = cursor.nextNonSpaceOffset()
                            if (
                                nonSpace < lEnd &&
                                    text[nonSpace] == '>' &&
                                    cursor.indentToNextNonSpace() <= 3
                            ) {
                                cursor.advanceToNextNonSpace()
                                cursor.advanceOneChar()
                                val offsetAfterQuote = cursor.offset
                                cursor.advanceSpacesUpTo(1)
                                lastQuoteMissingSpace = cursor.offset == offsetAfterQuote
                                pendingListIndent = 0
                            } else {
                                matchedAllContainers = false
                                break
                            }
                        }
                        is ContainerSpec.ListItem -> {
                            if (cursor.isBlankFromHere()) {
                                pendingListIndent += spec.requiredIndent
                            } else if (cursor.indentToNextNonSpace() >= spec.requiredIndent) {
                                cursor.advanceSpacesUpTo(spec.requiredIndent)
                                lastQuoteMissingSpace = false
                            } else {
                                matchedAllContainers = false
                                break
                            }
                        }
                    }
                }

                if (cursor.isBlankFromHere()) {
                    if (!matchedAllContainers) {
                        recordContextIndependentFailure(
                            candidate.containers,
                            candidate.lastLineIndex,
                            lineIdx,
                        )
                        canReachClose = false
                        break
                    }
                    val spacesNeeded =
                        if (pendingListIndent > 0 && lastQuoteMissingSpace) {
                            pendingListIndent + 1
                        } else {
                            pendingListIndent
                        }
                    pendingMasks.add(
                        BlankLineMask(
                            lineEnd = lEnd,
                            prefixEndOffset = cursor.offset,
                            spacesNeeded = spacesNeeded,
                        )
                    )
                    prevNonBlankStart = -1
                    prevNonBlankEnd = -1
                } else {
                    val indent = cursor.indentToNextNonSpace()
                    val nonSpace = cursor.nextNonSpaceOffset()
                    val interruptsUnconditionally =
                        indent < 4 &&
                            GfmTableBlockParser.startsInterruptingBlock(
                                text,
                                nonSpace,
                                lEnd,
                                interruptingParagraph = matchedAllContainers,
                            )
                    if (interruptsUnconditionally) {
                        recordContextIndependentFailure(
                            candidate.containers,
                            candidate.lastLineIndex,
                            lineIdx,
                        )
                        canReachClose = false
                        break
                    }
                    if (
                        indent < 4 &&
                            matchedAllContainers &&
                            isSetextOrTableStart(
                                cursor,
                                text,
                                nonSpace,
                                lEnd,
                                prevNonBlankStart,
                                prevNonBlankEnd,
                            )
                    ) {
                        canReachClose = false
                        break
                    }
                    prevNonBlankStart = nonSpace
                    prevNonBlankEnd = lEnd
                }
            }

            if (canReachClose && pendingMasks.isNotEmpty()) {
                committedMasks.addAll(pendingMasks)
                skipUntilLine = closeLine
            }
        }

        if (committedMasks.isEmpty()) return null

        val maskChar = chooseBlankLineMaskChar(text) ?: return null
        val sb = StringBuilder(text.length + committedMasks.size * 4)
        val segs = IntArray((committedMasks.size + 1) * 6)
        var segSize = 0
        val synthOffsets = IntArray(committedMasks.size)
        var synthCount = 0
        var prevSrc = 0

        fun addSegment(dstStart: Int, srcStart: Int, len: Int) {
            if (len <= 0) return
            segs[segSize++] = dstStart
            segs[segSize++] = srcStart
            segs[segSize++] = len
        }

        for (mask in committedMasks) {
            addSegment(sb.length, prevSrc, mask.prefixEndOffset - prevSrc)
            sb.append(text, prevSrc, mask.prefixEndOffset)
            repeat(mask.spacesNeeded) { sb.append(' ') }
            synthOffsets[synthCount++] = sb.length
            sb.append(maskChar)
            prevSrc = mask.lineEnd
        }
        addSegment(sb.length, prevSrc, text.length - prevSrc)
        sb.append(text, prevSrc, text.length)

        return MaskedBlankLines(
            text = sb.toString(),
            offsetMap = segs.copyOf(segSize),
            syntheticBlankOffsets = synthOffsets.copyOf(synthCount),
            maskChar = maskChar,
        )
    }

    /** Return `true` if [cursor]'s line is a Setext underline or closes a GFM table header. */
    private fun isSetextOrTableStart(
        cursor: LineCursor,
        text: String,
        nonSpace: Int,
        lineEnd: Int,
        prevNonBlankStart: Int,
        prevNonBlankEnd: Int,
    ): Boolean {
        cursor.advanceToNextNonSpace()
        if (matchSetextUnderline(cursor) != 0) return true
        return prevNonBlankStart >= 0 &&
            GfmTableBlockParser.matchesTableStart(
                text.substring(prevNonBlankStart, prevNonBlankEnd),
                text,
                nonSpace,
                lineEnd,
            )
    }

    /** Binary-search the 0-based line index containing character [offset]. */
    private fun findLineIndex(lineStarts: List<Int>, offset: Int): Int {
        var lo = 0
        var hi = lineStarts.lastIndex
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (lineStarts[mid] <= offset) {
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return (lo - 1).coerceAtLeast(0)
    }

    /**
     * Collect raw titles of [LinkReferenceDefinition]s under [root] whose spans overlap
     * [CommonMarkParseState.syntheticBlankOffsets] and contain its mask sentinel.
     */
    private fun collectMaskedLinkDefTitles(root: Node, state: CommonMarkParseState): Set<String> {
        var titles: MutableSet<String>? = null
        fun walk(container: Node) {
            container.forEachChild { child ->
                when (child) {
                    is LinkReferenceDefinition -> {
                        val title = child.title
                        if (
                            title != null &&
                                state.blankLineMaskChar in title &&
                                state.hasSyntheticBlankOverlap(child.sourceSpans)
                        ) {
                            if (titles == null) titles = HashSet()
                            titles!!.add(title)
                        }
                    }
                    is BlockQuote,
                    is BulletList,
                    is OrderedList,
                    is ListItem -> walk(child)
                }
            }
        }
        walk(root)
        return titles ?: emptySet()
    }

    /** Collect all [LinkReferenceDefinition]s in [root] (first definition wins per CommonMark). */
    private fun collectLinkReferenceDefinitions(
        root: Node,
    ): Map<String, LinkReferenceDefinition> {
        var map: MutableMap<String, LinkReferenceDefinition>? = null
        fun walk(node: Node) {
            var child = node.firstChild
            while (child != null) {
                if (child is LinkReferenceDefinition) {
                    val key = normalizeLinkLabel(child.label ?: "")
                    if (key.isNotEmpty()) {
                        if (map == null) map = HashMap()
                        map!!.putIfAbsent(key, child)
                    }
                } else if (child.firstChild != null) {
                    walk(child)
                }
                child = child.next
            }
        }
        walk(root)
        return map ?: emptyMap()
    }

    /** Normalize a CommonMark §4.7 link label (trim, collapse whitespace, Unicode case-fold). */
    private fun normalizeLinkLabel(raw: String): String {
        val sb = StringBuilder(raw.length)
        var inWs = false
        for (i in raw.indices) {
            val c = raw[i]
            if (isMarkdownWhitespace(c)) {
                if (sb.isNotEmpty()) inWs = true
            } else {
                if (inWs) {
                    sb.append(' ')
                    inWs = false
                }
                sb.append(c)
            }
        }
        if (sb.isEmpty()) return ""
        return sb.toString().lowercase(Locale.ROOT).uppercase(Locale.ROOT)
    }

    /** Strip the leading `[` and trailing `]` from a full-reference target's [SourceLine] list. */
    private fun stripOuterBracketSpans(lines: List<SourceLine>): List<SourceSpan> {
        if (lines.isEmpty()) return emptyList()
        val result = ArrayList<SourceSpan>(lines.size)
        for (i in lines.indices) {
            val line = lines[i]
            val content = line.content
            var start = 0
            var end = content.length
            if (i == 0 && start < end && content[start] == '[') start++
            if (i == lines.lastIndex && end > start && content[end - 1] == ']') end--
            if (end > start) {
                line.substring(start, end).sourceSpan?.let { result.add(it) }
            }
        }
        return result
    }

    /** Collect [SourceSpan]s from a sibling chain starting at [firstSibling] (skipping breaks). */
    private fun collectSiblingSourceSpans(firstSibling: Node?): List<SourceSpan> {
        val spans = ArrayList<SourceSpan>()
        var cur = firstSibling
        while (cur != null) {
            spans.addAll(cur.sourceSpans)
            cur = cur.next
        }
        return spans
    }

    /** Return `true` if any sibling node starting at [firstSibling] has visible non-blank text. */
    private fun hasNonBlankCommonMarkChildren(firstSibling: Node?): Boolean {
        var cur = firstSibling
        while (cur != null) {
            val nonBlank =
                when (cur) {
                    is Text -> (cur.literal ?: "").isNotBlank()
                    is SoftLineBreak,
                    is HardLineBreak -> false
                    is Emphasis,
                    is StrongEmphasis,
                    is Link -> hasNonBlankCommonMarkChildren(cur.firstChild)
                    else -> true
                }
            if (nonBlank) return true
            cur = cur.next
        }
        return false
    }

    /**
     * Unescape `\[` and `\]` inside a JEP 467 reference target while leaving all other backslash
     * sequences intact.
     */
    private fun containsUnescapedBracket(raw: String): Boolean {
        var i = 0
        while (i < raw.length) {
            val ch = raw[i]
            if (ch == '\\' && i + 1 < raw.length && isAsciiPunctuation(raw[i + 1])) {
                i += 2
                continue
            }
            if (ch == '[' || ch == ']') return true
            i++
        }
        return false
    }

    /**
     * Inverse of `MarkdownCommentPrinter.escapeReferenceBrackets(escapeTrailingBackslash = true)`
     * so escaped brackets and backslash runs preceding `[`, `]`, or the closing delimiter
     * round-trip idempotently.
     */
    private fun unescapeReferenceBrackets(raw: String): String {
        if ('\\' !in raw) return raw
        val len = raw.length
        val sb = StringBuilder(len)
        var i = 0
        while (i < len) {
            if (raw[i] == '\\') {
                val runStart = i
                while (i < len && raw[i] == '\\') i++
                val count = i - runStart
                if (i < len && (raw[i] == '[' || raw[i] == ']')) {
                    repeat(count / 2) { sb.append('\\') }
                    sb.append(raw[i])
                    i++
                } else if (i == len) {
                    repeat(count / 2) { sb.append('\\') }
                } else {
                    sb.append(raw, runStart, i)
                }
            } else {
                sb.append(raw[i])
                i++
            }
        }
        return sb.toString()
    }

    /** Java primitive type keywords allowed as standalone or array parameter types. */
    private val PRIMITIVE_TYPE_NAMES =
        setOf("boolean", "byte", "short", "int", "long", "char", "float", "double")

    /**
     * Non-primitive JLS §3.9 reserved keywords and boolean/null literals rejected as Java type
     * names, qualified type segments, or parameter names.
     */
    private val INVALID_TYPE_NAMES =
        setOf(
            "abstract",
            "assert",
            "break",
            "case",
            "catch",
            "class",
            "const",
            "continue",
            "default",
            "do",
            "else",
            "enum",
            "extends",
            "false",
            "final",
            "finally",
            "for",
            "goto",
            "if",
            "implements",
            "import",
            "instanceof",
            "interface",
            "native",
            "new",
            "null",
            "package",
            "private",
            "protected",
            "public",
            "return",
            "static",
            "strictfp",
            "super",
            "switch",
            "synchronized",
            "this",
            "throw",
            "throws",
            "transient",
            "true",
            "try",
            "void",
            "volatile",
            "while",
        )

    /** Maximum nested `<...>` depth accepted by [ReferenceParameterListValidator]. */
    private const val MAX_TYPE_ARGUMENT_DEPTH = 32

    /** Result of `parseType` indicating no trailing array or varargs suffix. */
    private const val DIMS_NONE = 0

    /** Result of `parseType` indicating one or more trailing `[]` dimensions. */
    private const val DIMS_ARRAY = 1

    /** Result of `parseType` indicating a trailing `...` varargs suffix. */
    private const val DIMS_VARARGS = 2

    /**
     * Return `true` if [ref] either has no parameter list (including when `(` only appears inside a
     * `##fragment` URI fragment) or has a parenthesized parameter list matching Java doc-reference
     * type syntax accepted without exceptions or diagnostics by `DocTypeParser`.
     */
    internal fun hasValidReferenceParameterList(ref: String): Boolean {
        val openParen = ref.indexOf('(')
        if (openParen < 0) return true

        // Ignore `(` inside a `##fragment` URI fragment (never passed to `DocTypeParser`).
        val uriFragment = ref.indexOf("##")
        if (uriFragment in 0 until openParen) return true
        if (openParen == 0) return false
        return ReferenceParameterListValidator(ref, openParen + 1).validate()
    }

    /**
     * Zero-exception, side-effect-free recursive-descent validator for the `(<params>)` suffix of a
     * candidate JEP 467 Java doc reference.
     */
    private class ReferenceParameterListValidator(
        /** Unescaped, whitespace-collapsed JEP 467 candidate reference string. */
        private val ref: String,

        /** Current read offset in [ref], initialized immediately after the opening `(`. */
        private var pos: Int,
    ) {
        /** Cached length of [ref]. */
        private val len = ref.length

        /** Validate from just after `(` through the closing `)` at the end of [ref]. */
        fun validate(): Boolean {
            skipSpaces()
            if (pos < len && ref[pos] == ')') {
                return pos + 1 == len
            }
            while (true) {
                val dims =
                    parseType(
                        allowPrimitive = true,
                        allowWildcard = false,
                        allowVarargs = true,
                        depth = 0,
                    )
                if (dims < 0) return false

                // Optional parameter name (e.g. `int count`, `String... args`).
                val paramName = readIdentifier()
                if (paramName != null) {
                    if (paramName in INVALID_TYPE_NAMES || paramName in PRIMITIVE_TYPE_NAMES) {
                        return false
                    }
                    skipSpaces()
                }

                // Varargs must be the final parameter.
                if (dims == DIMS_VARARGS) break
                if (pos < len && ref[pos] == ',') {
                    pos++
                    skipSpaces()
                } else {
                    break
                }
            }
            return pos < len && ref[pos] == ')' && pos + 1 == len
        }

        /**
         * Parse one Java type (or wildcard when [allowWildcard] is `true`).
         *
         * Returns `-1` if invalid, [DIMS_NONE] if no trailing array/varargs dimensions,
         * [DIMS_ARRAY] if ending in `[]`, or [DIMS_VARARGS] if ending in `...`.
         */
        private fun parseType(
            allowPrimitive: Boolean,
            allowWildcard: Boolean,
            allowVarargs: Boolean,
            depth: Int,
        ): Int {
            if (depth > MAX_TYPE_ARGUMENT_DEPTH || pos >= len) return -1
            if (ref[pos] == '?') {
                if (!allowWildcard) return -1
                pos++
                skipSpaces()
                if (pos < len && Character.isJavaIdentifierStart(ref[pos])) {
                    val boundKeyword = readIdentifier()
                    if (boundKeyword != "extends" && boundKeyword != "super") return -1
                    skipSpaces()
                    val boundDims =
                        parseType(
                            allowPrimitive = false,
                            allowWildcard = false,
                            allowVarargs = false,
                            depth = depth + 1,
                        )
                    if (boundDims < 0) return -1
                }
                return DIMS_NONE
            }

            val firstIdent = readIdentifier() ?: return -1
            if (firstIdent in INVALID_TYPE_NAMES) return -1
            skipSpaces()

            if (firstIdent in PRIMITIVE_TYPE_NAMES) {
                val dims = parseArrayDimensions(allowVarargs)
                if (dims < 0) return -1
                if (!allowPrimitive && dims == DIMS_NONE) return -1
                return dims
            }

            if (pos < len && ref[pos] == '<') {
                if (!parseTypeArguments(depth + 1)) return -1
            }
            while (pos < len && ref[pos] == '.' && !isEllipsis()) {
                pos++
                skipSpaces()
                val segment = readIdentifier() ?: return -1
                if (segment in INVALID_TYPE_NAMES || segment in PRIMITIVE_TYPE_NAMES) {
                    return -1
                }
                skipSpaces()
                if (pos < len && ref[pos] == '<') {
                    if (!parseTypeArguments(depth + 1)) return -1
                }
            }
            return parseArrayDimensions(allowVarargs)
        }

        /** Parse a non-empty `<typeArg (, typeArg)*>` list. */
        private fun parseTypeArguments(depth: Int): Boolean {
            if (depth > MAX_TYPE_ARGUMENT_DEPTH) return false
            pos++ // consume '<'
            skipSpaces()
            while (true) {
                if (
                    parseType(
                        allowPrimitive = false,
                        allowWildcard = true,
                        allowVarargs = false,
                        depth = depth,
                    ) < 0
                ) {
                    return false
                }
                if (pos < len && ref[pos] == ',') {
                    pos++
                    skipSpaces()
                } else {
                    break
                }
            }
            if (pos >= len || ref[pos] != '>') return false
            pos++ // consume '>'
            skipSpaces()
            return true
        }

        /** Parse zero or more `[]` dimensions plus optional trailing `...`. */
        private fun parseArrayDimensions(allowVarargs: Boolean): Int {
            var result = DIMS_NONE
            while (pos < len) {
                if (ref[pos] == '[') {
                    pos++
                    skipSpaces()
                    if (pos >= len || ref[pos] != ']') return -1
                    pos++
                    skipSpaces()
                    result = DIMS_ARRAY
                } else if (isEllipsis()) {
                    if (!allowVarargs) return -1
                    pos += 3
                    skipSpaces()
                    return DIMS_VARARGS
                } else {
                    break
                }
            }
            return result
        }

        /** Skip ASCII whitespace characters recognized by `SharedLexer`. */
        private fun skipSpaces() {
            while (pos < len) {
                val c = ref[pos]
                if (c == ' ' || c == '\t' || c == '\n' || c == '\r') pos++ else break
            }
        }

        /** Return `true` if [ref] starts with `...` at [pos]. */
        private fun isEllipsis(): Boolean =
            pos + 2 < len && ref[pos] == '.' && ref[pos + 1] == '.' && ref[pos + 2] == '.'

        /** Read a Java identifier at [pos], or return `null` if none starts here. */
        private fun readIdentifier(): String? {
            if (pos >= len || !Character.isJavaIdentifierStart(ref[pos])) return null
            val start = pos
            pos++
            while (pos < len && Character.isJavaIdentifierPart(ref[pos])) pos++
            return ref.substring(start, pos)
        }
    }
}
