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

import com.android.tools.metalava.model.source.doc.DocCommentContext
import com.android.tools.metalava.model.source.doc.DocumentationFragmentIssueReporter
import com.android.tools.metalava.model.source.doc.DocumentationIssueReporter
import com.android.tools.metalava.model.source.doc.PreExtractedContentSupplier
import com.android.tools.metalava.model.source.doc.TagType
import com.android.tools.metalava.model.source.doc.skipBackwardsOverTrailingWhitespace
import com.android.tools.metalava.model.source.doc.skipForwardsOverLeadingWhitespace
import com.android.tools.metalava.model.source.javadoc.ExtractorResult
import com.android.tools.metalava.model.source.javadoc.JavadocContent
import com.android.tools.metalava.model.source.javadoc.JavadocText
import com.android.tools.metalava.reporter.Issues.Issue
import com.android.tools.metalava.reporter.LocationSpecificReporter
import java.util.Optional
import kotlin.jvm.optionals.getOrNull

/**
 * Lazy [PreExtractedContentSupplier] for a JEP 467 Markdown documentation section (either the main
 * description or a block-tag description slice of raw `///` comment [rawText]).
 *
 * Retains only raw-text bounds and the precomputed [stripIndent] — zero extra `String` copies or
 * offset tables — matching `LazyContentSupplier`. Defers all Stage 2 work (lazy slice
 * normalization, `{@if}` evaluation, block-tag `TagData` extraction, CommonMark block parsing, and
 * inline/reference resolution) until the section's description or `TagData` is actually accessed.
 */
internal class MarkdownContentSupplier(
    /** Documentation context for resolving references, flags, and heading offsets. */
    private val context: DocCommentContext,

    /** Issue reporter accepting raw character offsets relative to [rawText]. */
    rawReporter: DocumentationIssueReporter,

    /** Unnormalized full raw `///` comment text containing this section slice. */
    private val rawText: String,

    /** Inclusive start character offset of this section within [rawText]. */
    private val startInclusive: Int,

    /** Exclusive end character offset of this section within [rawText]. */
    private val endExclusive: Int,

    /** Precomputed JEP 467 incidental leading whitespace count for [rawText]. */
    private val stripIndent: Int,

    /**
     * Extra leading columns to strip from continuation lines (for example, block tags nested inside
     * indented `@if` blocks).
     */
    private val continuationDedentColumns: Int = 0,
) : PreExtractedContentSupplier, DocumentationFragmentIssueReporter(rawReporter) {
    /** Cached result of lazily parsing [content]; `Optional.empty()` caches a `null` result. */
    private lateinit var _content: Optional<JavadocContent>

    override val content: JavadocContent?
        get() {
            if (!::_content.isInitialized) {
                val evaluated = evaluateIf()
                val parsed =
                    if (evaluated == null || evaluated.first.text.isBlank()) {
                        null
                    } else {
                        parseExpandedMarkdown(
                            stripLeadingBlankLines(evaluated.first),
                            evaluated.second,
                        )
                    }
                _content = Optional.ofNullable(parsed)
            }
            return _content.getOrNull()
        }

    override val reporter: DocumentationIssueReporter
        get() = this

    override val charOffsetFromContainer: Int
        get() = startInclusive

    /**
     * Stage 2 pipeline for a block tag section:
     * 1. Lazily normalize the raw slice and evaluate conditional `{@if}` tags
     *    ([MarkdownIfEvaluator]).
     * 2. Extract structured [com.android.tools.metalava.model.source.doc.TagData] (e.g. `@param
     *    <T>`, `@throws IOException`, `@see Foo`) BEFORE CommonMark parsing so angle brackets and
     *    signatures are never corrupted by Markdown syntax.
     * 3. Parse the unconsumed remainder with CommonMark + GFM + JEP 467 inline/link parsing.
     * 4. Validate the extracted `TagData` against the parsed remainder.
     */
    override fun supplyExtractedContent(tagType: TagType<*>): ExtractorResult? {
        val (expanded, sliceReporter) = evaluateIf() ?: return null
        if (expanded.text.isBlank()) return null

        val firstNonWs = expanded.text.skipForwardsOverLeadingWhitespace(0)
        val trimmedForExtraction = expanded.slice(firstNonWs)
        val javadocText =
            JavadocText(
                trimmedForExtraction.text,
                trimmedForExtraction.flagStateSpans.ifEmpty { null },
            )
        val extractionReporter =
            createLocationSpecificReporter(
                trimmedForExtraction.offsetMap.wrapReporter(sliceReporter)
            )

        val extracted = tagType.extractData(context, extractionReporter, javadocText)
        if (extracted != null) {
            val consumed = extracted.consumedContent

            // If whitespace consumed after the extracted token crossed a newline (e.g.
            // `@param x\n  - item 1\n  - item 2`), keep the indentation on the first remainder line
            // so sibling list items align with subsequent lines. Scan backwards only over
            // non-newline whitespace so we do not back up into a multi-line consumed token such as
            // `@see Foo#bar(\n    int a,\n    int b)`.
            var i = consumed.coerceAtMost(trimmedForExtraction.text.length) - 1
            while (
                i >= 0 &&
                    trimmedForExtraction.text[i] != '\n' &&
                    trimmedForExtraction.text[i].isWhitespace()
            ) {
                i--
            }
            val sliceStart = if (i >= 0 && trimmedForExtraction.text[i] == '\n') i + 1 else consumed
            val remainderExpanded = trimmedForExtraction.slice(sliceStart)
            val remainder =
                if (remainderExpanded.text.isBlank()) {
                    null
                } else {
                    parseExpandedMarkdown(
                        stripLeadingBlankLines(remainderExpanded),
                        sliceReporter,
                    )
                }
            extracted.tagData.checkExtractedContent(extractionReporter, remainder)
            return ExtractorResult(extracted.tagData, remainder)
        }

        val parsed = parseExpandedMarkdown(stripLeadingBlankLines(expanded), sliceReporter)
        return ExtractorResult(tagData = null, remainder = parsed)
    }

    /**
     * Phase 2a: Trim trailing whitespace, lazily normalize `[startInclusive, endExclusive)` of
     * [rawText] (using a zero-table single-line fast path when no line break occurs in the slice),
     * and expand `{@if}` tags.
     *
     * Returns the expanded Markdown paired with the transient reporter mapping offsets back to
     * exact raw offsets in [rawText] so any multi-line offset tables become immediately GC-eligible
     * once Stage 2 finishes.
     */
    private fun evaluateIf(): Pair<ExpandedMarkdown, DocumentationIssueReporter>? {
        if (endExclusive <= startInclusive) return null
        val trimmedEnd = rawText.skipBackwardsOverTrailingWhitespace(endExclusive - 1) + 1
        if (trimmedEnd <= startInclusive) return null

        val startsAtLineStart =
            startInclusive == 0 ||
                rawText[startInclusive - 1] == '\n' ||
                rawText[startInclusive - 1] == '\r'

        // Single-line fast path: no `\n` or `\r` in `[startInclusive, trimmedEnd)` — avoid
        // StringBuilder and IntArray offset-table allocations entirely.
        if (
            !containsLineBreak(rawText, startInclusive, trimmedEnd) &&
                (!startsAtLineStart || continuationDedentColumns == 0)
        ) {
            val contentStart =
                if (startsAtLineStart) {
                    findRawLineContentStart(rawText, startInclusive, trimmedEnd, stripIndent)
                } else {
                    startInclusive
                }
            if (contentStart >= trimmedEnd) return null
            val expanded =
                MarkdownIfEvaluator.evaluate(
                    context = context,
                    text = rawText,
                    startInclusive = contentStart,
                    endExclusive = trimmedEnd,
                    normalizedReporter = container,
                )
            return expanded to container
        }

        // Multi-line path: normalize only this section's slice using precomputed [stripIndent].
        val normalizedSlice =
            NormalizedMarkdownText.normalizeSlice(
                rawText = rawText,
                startInclusive = startInclusive,
                endExclusive = trimmedEnd,
                stripIndent = stripIndent,
                firstLineHasPrefix = startsAtLineStart,
                continuationDedentColumns = continuationDedentColumns,
            )
        if (normalizedSlice.text.isEmpty()) return null
        val sliceReporter = normalizedSlice.wrapReporter(container)
        val expanded =
            MarkdownIfEvaluator.evaluate(
                context = context,
                text = normalizedSlice.text,
                startInclusive = 0,
                endExclusive = normalizedSlice.text.length,
                normalizedReporter = sliceReporter,
            )
        return expanded to sliceReporter
    }

    /** Phase 2c/2d: Parse [expanded] into a [MarkdownContent] AST. */
    private fun parseExpandedMarkdown(
        expanded: ExpandedMarkdown,
        sliceReporter: DocumentationIssueReporter,
    ): MarkdownContent? {
        if (expanded.text.isBlank()) return null
        val expandedReporter = expanded.offsetMap.wrapReporter(sliceReporter)
        val parsed =
            CommonMarkParser.parseDocument(
                expandedMarkdown = expanded,
                context = context,
                expandedReporter = expandedReporter,
            )
        return if (parsed.isEmpty) null else parsed
    }

    override fun toString() = buildString {
        append("<<")
        val end =
            if (endExclusive > startInclusive) {
                rawText.skipBackwardsOverTrailingWhitespace(endExclusive - 1) + 1
            } else {
                startInclusive
            }
        for (i in startInclusive until end) {
            val c = rawText[i]
            if (c == '\n') append("\\n") else append(c)
        }
        append(">>")
    }

    companion object {
        /** Return `true` if `[startInclusive, endExclusive)` of [text] contains `\n` or `\r`. */
        private fun containsLineBreak(
            text: String,
            startInclusive: Int,
            endExclusive: Int,
        ): Boolean = findLineEnd(text, startInclusive, endExclusive) < endExclusive

        /**
         * Strip leading blank lines from [expanded] while preserving the leading indentation on the
         * first non-blank line.
         */
        private fun stripLeadingBlankLines(expanded: ExpandedMarkdown): ExpandedMarkdown {
            val text = expanded.text
            var lineStart = 0
            while (lineStart < text.length) {
                val lineEnd = findLineEnd(text, lineStart)
                if (
                    lineEnd < text.length &&
                        text[lineEnd] == '\n' &&
                        isBlankAsciiRange(text, lineStart, lineEnd)
                ) {
                    lineStart = lineEnd + 1
                } else {
                    break
                }
            }
            return if (lineStart > 0) expanded.slice(lineStart) else expanded
        }

        /** Adapt [reporter] to a [LocationSpecificReporter] reporting at slice offset `0`. */
        private fun createLocationSpecificReporter(
            reporter: DocumentationIssueReporter,
        ): LocationSpecificReporter =
            object : LocationSpecificReporter {
                override fun report(issue: Issue, message: String) {
                    reporter.report(issue, message, 0)
                }
            }
    }
}
