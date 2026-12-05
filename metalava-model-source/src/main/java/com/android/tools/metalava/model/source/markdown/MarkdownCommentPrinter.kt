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

import com.android.tools.metalava.model.source.doc.BlockTagSection
import com.android.tools.metalava.model.source.doc.DescriptionOwner
import com.android.tools.metalava.model.source.doc.DocCommentContext
import com.android.tools.metalava.model.source.doc.JavadocContentPrinter
import com.android.tools.metalava.model.source.doc.LabeledRefTagData
import com.android.tools.metalava.model.source.doc.ParamTagData
import com.android.tools.metalava.model.source.doc.TagTypes
import com.android.tools.metalava.model.source.doc.ThrowsTagData
import com.android.tools.metalava.model.source.javadoc.JavadocContent
import com.android.tools.metalava.model.source.javadoc.JavadocContentList
import com.android.tools.metalava.model.source.javadoc.JavadocInlineTag
import com.android.tools.metalava.model.source.javadoc.JavadocText
import java.io.PrintWriter
import java.io.StringWriter
import java.util.Locale
import org.commonmark.node.Node
import org.commonmark.node.Paragraph

/**
 * Prints JEP 467 `///` Markdown documentation comments in
 * [com.android.tools.metalava.model.doc.DocCommentOutputFormat.PRESERVE] mode.
 *
 * Performs lossless span-patching over [MarkdownContent.expandedSource] so author formatting
 * (headings, code fences, tables, emphasis, indentation, line wrapping) is preserved verbatim while
 * JEP 467 code reference links, native `{@...}` inline tags, and AST rewriter patches (such as
 * `JavaSummaryTruncationWorkaround`) are updated in place.
 *
 * Appended traditional [JavadocContent] fragments (for example, HTML added by `DocAnalyzer` such as
 * permission notices, typedef lists, or Device Policy tables) are converted to Markdown-safe lines
 * with leading indentation clamped to `<= 3` spaces so CommonMark never misinterprets HTML lines as
 * indented code blocks.
 */
internal class MarkdownCommentPrinter(
    /** The [PrintWriter] to which `///` comment lines are written. */
    private val writer: PrintWriter,

    /** Provides containing-class qualification context. */
    private val context: DocCommentContext,
) {
    /** Resolved reference name of the enclosing class for formatting member links, or `null`. */
    private val containingClassName: String?
        get() = context.containingClassItem?.let { context.resolveClassReferenceName(it) }

    /**
     * Print a complete JEP 467 `///` doc comment composed of [mainDescription] and
     * [blockTagSections].
     */
    fun printComment(
        mainDescription: JavadocContent?,
        blockTagSections: List<BlockTagSection>,
        noComment: Boolean,
    ) {
        val mainText = mainDescription?.let { renderContent(it) }?.takeIf { it.isNotEmpty() }
        if (mainText == null && blockTagSections.isEmpty()) {
            if (!noComment) {
                writer.println("///")
            }
            return
        }

        if (mainText != null) {
            writePrefixedLines(mainText)
        }

        if (blockTagSections.isNotEmpty()) {
            val sortedSections = blockTagSections.sortedWith(BlockTagSection.comparator)
            val renderedSections = sortedSections.map { renderBlockTagSection(it) }
            val needsBlankSeparator =
                mainText != null &&
                    (renderedSections.size > 1 ||
                        mainText.contains('\n') ||
                        mainText.contains('\r') ||
                        renderedSections.any { it.contains('\n') || it.contains('\r') })
            if (needsBlankSeparator) {
                writer.println("///")
            }
            for (sectionText in renderedSections) {
                writePrefixedLines(sectionText)
            }
        }
    }

    /** Print a single [MarkdownContent] as `///`-prefixed lines. */
    fun printMarkdown(markdown: MarkdownContent) {
        val rendered = renderMarkdown(markdown)
        if (rendered.isNotEmpty()) {
            writePrefixedLines(rendered)
        }
    }

    /**
     * Losslessly span-patch [markdown] over [MarkdownContent.expandedSource], applying
     * [MarkdownContent.sourcePatches] and replacing qualified [CodeReferenceNode]s and
     * [JavadocInlineTagNode]s.
     */
    fun renderMarkdown(markdown: MarkdownContent): String =
        renderMarkdownWithOptionalPeriod(markdown)

    /**
     * Losslessly span-patch [markdown] over [MarkdownContent.expandedSource], optionally replacing
     * [periodRange] (an empty range `pos..(pos - 1)` inserts at `pos` without removing text; a
     * non-empty range replaces trailing spaces/tabs before trailing link reference definitions)
     * with a single `'.'` when appending `DescriptionOwner.PERIOD`.
     */
    private fun renderMarkdownWithOptionalPeriod(
        markdown: MarkdownContent,
        periodRange: IntRange? = null,
    ): String {
        val source = markdown.expandedSource
        if (source.isEmpty()) return ""

        // Nested rich inline tag bodies retain enclosing-document coordinates on their AST nodes,
        // so return the raw body text untouched when rendered standalone.
        if (markdown.isNestedInlineContent) return source

        val patches = ArrayList<MarkdownSourcePatch>()
        patches.addAll(markdown.sourcePatches)
        collectNodePatches(markdown.document, source, patches)

        val periodPatch =
            if (periodRange != null && periodRange.first in 0..source.length) {
                MarkdownSourcePatch(periodRange, ".")
            } else {
                null
            }
        if (periodPatch != null) {
            patches.add(periodPatch)
        }
        if (patches.isEmpty()) return source

        // Sort by start offset ascending; place [periodPatch] before any patch starting at the same
        // offset, and otherwise prefer the wider span first so nested inner patches inside a
        // replaced outer span are skipped.
        patches.sortWith(
            compareBy<MarkdownSourcePatch> { it.range.first }
                .thenBy { if (it === periodPatch) 0 else 1 }
                .thenByDescending { it.range.last }
        )

        val sb = StringBuilder(source.length + if (periodPatch != null) 1 else 0)
        var cursor = 0
        for (patch in patches) {
            val isPeriod = patch === periodPatch
            if (!isPeriod && patch.range.isEmpty()) continue
            if (patch.range.first < 0 || patch.range.last >= source.length) continue
            val start = patch.range.first
            val endExclusive = patch.range.last + 1
            if (isPeriod) {
                if (start > cursor) {
                    sb.append(source, cursor, start)
                }
                sb.append('.')
                cursor = maxOf(cursor, endExclusive)
            } else {
                if (start < cursor) continue
                sb.append(source, cursor, start)
                sb.append(patch.replacement)
                cursor = endExclusive
            }
        }
        if (cursor < source.length) {
            sb.append(source, cursor, source.length)
        }
        return sb.toString()
    }

    /**
     * Render any [JavadocContent] into Markdown-safe text suitable for `///` prefixing.
     *
     * Handles mixed compositions (such as `MarkdownContent` combined with `DocAnalyzer` appended
     * `JavadocText` / `JavadocInlineTag` nodes).
     */
    internal fun renderContent(content: JavadocContent): String =
        when (content) {
            is MarkdownContent -> renderMarkdown(content)
            is JavadocContentList -> renderContentList(content)
            is JavadocInlineTag -> renderInlineTag(content)
            is JavadocText -> renderJavadocTextForMarkdown(content.contents)
            else -> renderViaJavadocPrinter { it.print(content) }
        }

    /**
     * Render a mixed [JavadocContentList] into Markdown-safe text, injecting trailing periods right
     * after a single paragraph when trailing content (such as link reference definitions) follows,
     * converting separator nodes into blank lines, and carrying `<pre>` state across [JavadocText]
     * fragments.
     */
    private fun renderContentList(list: JavadocContentList): String {
        val sb = StringBuilder()
        var previousEndedWithBlockBreak = false
        var inPre = false
        val items = list.contents
        var index = 0
        while (index < items.size) {
            val item = items[index]
            index++
            if (
                item is JavadocText &&
                    (isBrSeparator(item.contents) || isBlankLineSeparator(item.contents))
            ) {
                // Convert DescriptionOwner's `\n <br>\n ` and canonical `\n\n ` separators into a
                // clean Markdown blank line so paragraphs and appended HTML blocks separate
                // cleanly.
                trimTrailingNewlines(sb)
                if (sb.isNotEmpty()) {
                    sb.append("\n\n")
                }
                previousEndedWithBlockBreak = true
                inPre = false
                continue
            }
            val wasInPre = inPre
            val piece =
                when (item) {
                    is MarkdownContent -> {
                        inPre = false
                        val next = items.getOrNull(index)
                        val periodRange =
                            if (next is JavadocText && next.contents == ".") {
                                trailingPeriodRange(item)
                            } else {
                                null
                            }
                        if (periodRange != null) {
                            index++
                            renderMarkdownWithOptionalPeriod(item, periodRange)
                        } else {
                            renderMarkdown(item)
                        }
                    }
                    is JavadocText -> {
                        val rendered =
                            renderJavadocTextForMarkdown(item.contents, initialInPre = inPre)
                        inPre = updateInPreState(rendered, inPre)
                        rendered
                    }
                    else -> renderContent(item)
                }
            if (piece.isEmpty()) continue
            if (previousEndedWithBlockBreak) {
                val trimmedStart = piece.trimStart('\n')
                sb.append(trimmedStart)
                previousEndedWithBlockBreak = false
            } else if (
                !wasInPre &&
                    sb.isNotEmpty() &&
                    startsWithBlockHtmlLine(piece) &&
                    !sb.endsWith("\n\n")
            ) {
                // Insert a blank `///` separator before appended block HTML so CommonMark parses
                // it as an HTML block rather than continuing the preceding paragraph.
                trimTrailingNewlines(sb)
                sb.append("\n\n")
                sb.append(piece.trimStart('\n'))
            } else {
                sb.append(piece)
            }
        }
        trimTrailingNewlines(sb)
        return sb.toString()
    }

    /**
     * Return the inclusive slice `(trimmedEnd + 1)..range.last` of trailing spaces/tabs to replace
     * with `'.'` at the end of the sole paragraph of [markdown] when trailing source (such as link
     * reference definitions) follows it, or `null` otherwise. An empty range (`first == last + 1`)
     * indicates inserting `'.'` at [IntRange.first] with no trailing whitespace to drop.
     */
    private fun trailingPeriodRange(markdown: MarkdownContent): IntRange? {
        if (markdown.isNestedInlineContent) return null
        val paragraph = markdown.soleParagraph ?: return null
        val source = markdown.expandedSource
        val range = paragraph.expandedSourceRange()
        if (range.isEmpty() || range.first < 0 || range.last >= source.lastIndex) {
            return null
        }
        var trimmedEnd = range.last
        while (trimmedEnd >= range.first && isAsciiSpaceOrTab(source[trimmedEnd])) {
            trimmedEnd--
        }
        if (trimmedEnd < range.first) return null
        return (trimmedEnd + 1)..range.last
    }

    /** Render a single block tag [section] without `///` line prefixes. */
    private fun renderBlockTagSection(section: BlockTagSection): String {
        val sb = StringBuilder()
        sb.append('@').append(section.tagType.name)
        val descText = section.description?.let { renderContent(it) }?.takeIf { it.isNotEmpty() }
        when (val tagData = section.tagData) {
            is ParamTagData -> {
                sb.append(' ').append(tagData.name)
                appendTagDescription(sb, descText, section.description)
            }
            is ThrowsTagData -> {
                sb.append(' ').append(tagData.throwableType.fullyQualifiedForm)
                appendTagDescription(sb, descText, section.description)
            }
            is LabeledRefTagData -> {
                val invalid = tagData.invalidCheckResult
                if (invalid != null) {
                    sb.append(" \"ERROR[").append(invalid.reasonLabel).append(": ")
                    sb.append(tagData.effectiveSourceReference)
                    if (descText != null) {
                        if (!descText.startsWith('\n') && !descText.startsWith('\r')) {
                            sb.append(' ')
                        }
                        sb.append(descText)
                    }
                    sb.append("]\"")
                } else {
                    val formattedRef = tagData.formatTargetReference(containingClassName)
                    sb.append(' ').append(formattedRef)
                    if (descText != null) {
                        appendTagDescription(sb, descText, section.description)
                    } else {
                        val defaultLabel = tagData.defaultLabelForReference(containingClassName)
                        if (defaultLabel != null) {
                            sb.append(' ').append(defaultLabel)
                        }
                    }
                }
            }
            null -> {
                appendTagDescription(sb, descText, section.description)
            }
            else -> {
                sb.append(
                    renderViaJavadocPrinter { tagData.printTagContents(it, section.description) }
                )
            }
        }
        return sb.toString()
    }

    /** Append rendered block-tag [descText] to [sb], starting on a new line when required. */
    private fun appendTagDescription(
        sb: StringBuilder,
        descText: String?,
        description: JavadocContent?,
    ) {
        if (descText.isNullOrEmpty()) return
        when {
            descText.startsWith('\n') -> sb.append(descText)
            descText.startsWith(' ') ||
                descText.startsWith('\t') ||
                startsWithNonParagraphMarkdownBlock(description) -> {

                // Indented continuation or block-level Markdown (e.g. `@param x\n  - item 1` or
                // `@return\n```java`): start on a new line so indentation and block syntax remain
                // valid on round-trip.
                sb.append('\n').append(descText)
            }
            else -> sb.append(' ').append(descText)
        }
    }

    /**
     * Return `true` if [content] begins with a [MarkdownContent] whose first block is not a
     * [Paragraph].
     */
    private fun startsWithNonParagraphMarkdownBlock(content: JavadocContent?): Boolean {
        val firstMarkdown =
            when (content) {
                is MarkdownContent -> content
                is JavadocContentList -> content.contents.firstOrNull() as? MarkdownContent
                else -> null
            } ?: return false
        val firstBlock = firstMarkdown.document.firstChild ?: return false
        return firstBlock !is Paragraph
    }

    /**
     * Recursively collect in-place [source] patches for links and inline tags under [container] and
     * append them to [patches].
     */
    private fun collectNodePatches(
        container: Node,
        source: String,
        patches: MutableList<MarkdownSourcePatch>,
        inTableCell: Boolean = false,
    ) {
        container.forEachChild { node ->
            when (node) {
                is CodeReferenceNode ->
                    collectCodeReferenceLinkPatch(node, source, patches, inTableCell)
                is JavadocInlineTagNode -> {
                    val tagRange = node.tagSourceRange
                    val tagData = node.inlineTag.tagData
                    val richContent = node.inlineTag.content as? MarkdownContent
                    if (tagData == null && richContent != null) {
                        // Rich inline tag body shares the enclosing `expandedSource` coordinate
                        // space via `CommonMarkParser`'s `bodyOffsetMap`; forward its source
                        // patches and patch nested links/tags directly in place.
                        patches.addAll(richContent.sourcePatches)
                        collectNodePatches(richContent.document, source, patches, inTableCell)
                    } else if (tagData == null) {
                        // Leave non-rich inline tags without `tagData` (such as `{@code ...}`,
                        // `{@literal ...}`, and `{@inheritDoc}`) verbatim so table `\|` escapes,
                        // blockquote `> ` prefixes, and spacing stay intact.
                        Unit
                    } else if (
                        tagData is LabeledRefTagData &&
                            node.referenceSourceRange != null &&
                            !node.referenceSourceRange.isEmpty() &&
                            tagRange.first >= 0 &&
                            node.referenceSourceRange.first >= tagRange.first &&
                            node.referenceSourceRange.last < tagRange.last &&
                            node.referenceSourceRange.last < source.length
                    ) {
                        val refRange = node.referenceSourceRange
                        val invalid = tagData.invalidCheckResult
                        if (invalid != null) {
                            if (
                                node.inlineTag.content != null &&
                                    tagRange.last < source.length &&
                                    source[tagRange.last] == '}'
                            ) {
                                val escapedRef =
                                    escapeTablePipesIfNeeded(
                                        escapeReferenceBrackets(
                                            tagData.effectiveSourceReference,
                                            escapeTrailingBackslash = false,
                                        ),
                                        inTableCell,
                                    )

                                // Patch only the opening `{@tag ref` prefix and closing `}` so the
                                // author's label (including `\|` and `> ` prefixes) stays verbatim,
                                // doubling any trailing backslashes before `}` so they cannot pair
                                // with the injected `\]`.
                                var closeStart = tagRange.last
                                while (
                                    closeStart - 1 > refRange.last && source[closeStart - 1] == '\\'
                                ) {
                                    closeStart--
                                }
                                val trailingSlashes = tagRange.last - closeStart
                                patches.add(
                                    MarkdownSourcePatch(
                                        tagRange.first..refRange.last,
                                        "ERROR\\[${invalid.reasonLabel}: $escapedRef",
                                    )
                                )
                                patches.add(
                                    MarkdownSourcePatch(
                                        closeStart..tagRange.last,
                                        "\\".repeat(trailingSlashes * 2) + "\\]",
                                    )
                                )
                            } else {
                                patches.add(
                                    MarkdownSourcePatch(
                                        tagRange,
                                        renderInlineTag(node.inlineTag, inTableCell),
                                    )
                                )
                            }
                        } else {
                            val formattedRef = tagData.formatTargetReference(containingClassName)
                            val replacement =
                                if (node.inlineTag.content != null) {
                                    formattedRef
                                } else {
                                    val defaultLabel =
                                        tagData.defaultLabelForReference(containingClassName)
                                    if (defaultLabel != null) {
                                        "$formattedRef $defaultLabel"
                                    } else {
                                        formattedRef
                                    }
                                }
                            val originalRef = source.substring(refRange)

                            // Skip no-op patches (including unchanged or malformed GFM table refs
                            // such as `{@link a\|b}` whose only difference is unescaping `\|` to
                            // `|`), while still applying qualification and mapped-annotation
                            // rewrites.
                            val tableSafeReplacement =
                                escapeTablePipesIfNeeded(replacement, inTableCell)
                            if (
                                tableSafeReplacement != originalRef &&
                                    !(replacement == tagData.effectiveSourceReference &&
                                        replacement == originalRef.replace("\\|", "|"))
                            ) {
                                patches.add(MarkdownSourcePatch(refRange, tableSafeReplacement))
                            }
                        }
                    } else {
                        val rendered = renderInlineTag(node.inlineTag, inTableCell)
                        patches.add(MarkdownSourcePatch(tagRange, rendered))
                    }
                }
                else ->
                    collectNodePatches(node, source, patches, inTableCell || node is GfmTableCell)
            }
        }
    }

    /** Collect span patches for a JEP 467 [CodeReferenceNode]. */
    private fun collectCodeReferenceLinkPatch(
        link: CodeReferenceNode,
        source: String,
        patches: MutableList<MarkdownSourcePatch>,
        inTableCell: Boolean,
    ) {
        val sourceRange = link.expandedSourceRange()
        val tagData = link.tagData
        val invalid = tagData.invalidCheckResult
        if (invalid != null) {
            val labelRange = link.labelSourceRange
            if (
                link.form == ReferenceLinkForm.FULL &&
                    labelRange != null &&
                    link.firstChild != null &&
                    labelRange.first == sourceRange.first &&
                    labelRange.first >= 0 &&
                    labelRange.last - labelRange.first >= 2 &&
                    labelRange.last < sourceRange.last &&
                    sourceRange.last < source.length
            ) {
                val escapedRef =
                    escapeTablePipesIfNeeded(
                        escapeReferenceBrackets(
                            tagData.effectiveSourceReference,
                            escapeTrailingBackslash = false,
                        ),
                        inTableCell,
                    )

                // Patch only the outer delimiters so nested inline tags and source patches inside
                // the label are still rewritten in place.
                patches.add(
                    MarkdownSourcePatch(
                        labelRange.first..labelRange.first,
                        "ERROR\\[${invalid.reasonLabel}: $escapedRef ",
                    )
                )
                patches.add(
                    MarkdownSourcePatch(
                        labelRange.last..sourceRange.last,
                        "\\]",
                    )
                )
                collectNodePatches(link, source, patches, inTableCell)
            } else {
                val escapedRef =
                    escapeTablePipesIfNeeded(
                        escapeReferenceBrackets(
                            tagData.effectiveSourceReference,
                            escapeTrailingBackslash = true,
                        ),
                        inTableCell,
                    )
                patches.add(
                    MarkdownSourcePatch(
                        sourceRange,
                        "ERROR\\[${invalid.reasonLabel}: $escapedRef\\]",
                    )
                )
            }
            return
        }

        val formattedRef = tagData.formatTargetReference(containingClassName)
        val escapedTarget =
            escapeTablePipesIfNeeded(
                escapeReferenceBrackets(formattedRef, escapeTrailingBackslash = true),
                inTableCell,
            )
        when (link.form) {
            ReferenceLinkForm.SHORTCUT,
            ReferenceLinkForm.COLLAPSED -> {
                val defaultLabel = tagData.defaultLabelForReference(containingClassName)
                val replacement =
                    when {
                        defaultLabel != null -> {
                            val codeLabel =
                                escapeTablePipesIfNeeded(wrapInCodeSpan(defaultLabel), inTableCell)
                            "[$codeLabel][$escapedTarget]"
                        }
                        link.form == ReferenceLinkForm.COLLAPSED -> "[$escapedTarget][]"
                        else -> "[$escapedTarget]"
                    }
                if (source.substring(sourceRange) != replacement) {
                    patches.add(MarkdownSourcePatch(sourceRange, replacement))
                }
            }
            ReferenceLinkForm.FULL -> {
                // Preserve the original `[label]` span verbatim (allowing nested inline tags or
                // source patches inside the label to apply cleanly) and patch only `[target]`.
                val labelRange = link.labelSourceRange
                val newTarget = "[$escapedTarget]"
                if (labelRange != null && labelRange.last < sourceRange.last) {
                    val targetRange = (labelRange.last + 1)..sourceRange.last
                    if (source.substring(targetRange) != newTarget) {
                        patches.add(MarkdownSourcePatch(targetRange, newTarget))
                    }
                    collectNodePatches(link, source, patches, inTableCell)
                } else if (source.substring(sourceRange) != newTarget) {
                    patches.add(MarkdownSourcePatch(sourceRange, newTarget))
                }
            }
        }
    }

    /** Render a standalone native Javadoc [inlineTag] into Markdown-safe text. */
    private fun renderInlineTag(inlineTag: JavadocInlineTag, inTableCell: Boolean = false): String {
        val sb = StringBuilder()
        val tagType = inlineTag.tagType
        val tagData = inlineTag.tagData

        if (tagData is LabeledRefTagData) {
            val invalid = tagData.invalidCheckResult
            if (invalid != null) {
                val labelText = inlineTag.content?.let { renderContent(it) }
                val hasLabel = !labelText.isNullOrEmpty()
                sb.append("ERROR\\[").append(invalid.reasonLabel).append(": ")
                sb.append(
                    escapeTablePipesIfNeeded(
                        escapeReferenceBrackets(
                            tagData.effectiveSourceReference,
                            escapeTrailingBackslash = !hasLabel,
                        ),
                        inTableCell,
                    )
                )
                if (hasLabel) {
                    val text = escapeTablePipesIfNeeded(labelText!!, inTableCell)
                    if (!text.startsWith('\n') && !text.startsWith('\r')) sb.append(' ')
                    appendWithDoubledTrailingBackslashes(sb, text)
                }
                sb.append("\\]")
                return sb.toString()
            }

            val formattedRef =
                escapeTablePipesIfNeeded(
                    tagData.formatTargetReference(containingClassName),
                    inTableCell,
                )
            sb.append("{@").append(tagType.name).append(' ').append(formattedRef)
            val labelText = inlineTag.content?.let { renderContent(it) }
            if (!labelText.isNullOrEmpty()) {
                if (!labelText.startsWith('\n')) sb.append(' ')
                sb.append(escapeTablePipesIfNeeded(labelText, inTableCell))
            } else {
                val defaultLabel = tagData.defaultLabelForReference(containingClassName)
                if (defaultLabel != null) {
                    sb.append(' ').append(escapeTablePipesIfNeeded(defaultLabel, inTableCell))
                }
            }
            sb.append('}')
            return sb.toString()
        }

        if (tagData != null) {
            return escapeTablePipesIfNeeded(
                renderViaJavadocPrinter { tagData.printInlineTag(inlineTag, it) },
                inTableCell,
            )
        }

        sb.append("{@").append(tagType.name)
        val content = inlineTag.content
        if (content != null) {
            val body =
                if (tagType == TagTypes.CODE || tagType == TagTypes.LITERAL) {
                    (content as? JavadocText)?.contents ?: renderContent(content)
                } else {
                    renderContent(content)
                }
            if (body.isNotEmpty()) {
                if (!body.startsWith('\n') && !body.startsWith('\r')) sb.append(' ')
                sb.append(escapeTablePipesIfNeeded(body, inTableCell))
            }
        }
        sb.append('}')
        return sb.toString()
    }

    /**
     * Render content through a temporary [JavadocContentPrinter], strip its `"\n *"` margin
     * prefixes (leaving the single continuation space for [renderJavadocTextForMarkdown] to strip
     * once), and normalize the result for `///` Markdown output.
     */
    private fun renderViaJavadocPrinter(block: (JavadocContentPrinter) -> Unit): String {
        val sw = StringWriter()
        block(JavadocContentPrinter(PrintWriter(sw), context))
        return renderJavadocTextForMarkdown(sw.toString().replace("\n *", "\n"))
    }

    /**
     * Write [text] to [writer] (splitting on `\r\n`, `\n`, and standalone `\r`), prefixing
     * non-blank lines with `"/// "` and blank lines with `"///"`.
     */
    internal fun writePrefixedLines(text: String) {
        for (line in text.lines()) {
            if (isBlankAsciiRange(line, 0, line.length)) {
                writer.println("///")
            } else {
                writer.print("/// ")
                writer.println(line)
            }
        }
    }

    companion object {
        /** Append [text] to [sb], doubling any contiguous trailing `'\\'` run. */
        private fun appendWithDoubledTrailingBackslashes(sb: StringBuilder, text: String) {
            var end = text.length
            while (end > 0 && text[end - 1] == '\\') end--
            sb.append(text, 0, end)
            repeat((text.length - end) * 2) { sb.append('\\') }
        }

        /**
         * Ensure every `'|'` in [text] is preceded by an odd number of backslashes when emitting
         * patched link text inside a GFM table cell (matching `GfmTableBlockParser`).
         */
        private fun escapeTablePipesIfNeeded(text: String, inTableCell: Boolean): String {
            if (!inTableCell || '|' !in text) return text
            val sb = StringBuilder(text.length + 2)
            var backslashes = 0
            for (c in text) {
                when (c) {
                    '\\' -> {
                        backslashes++
                        sb.append(c)
                    }
                    '|' -> {
                        if (backslashes % 2 == 0) sb.append('\\')
                        backslashes = 0
                        sb.append('|')
                    }
                    else -> {
                        backslashes = 0
                        sb.append(c)
                    }
                }
            }
            return sb.toString()
        }

        /** Wrap [text] in a CommonMark §6.1 backtick code span safely avoiding embedded runs. */
        private fun wrapInCodeSpan(text: String): String {
            var maxRun = 0
            var currentRun = 0
            for (c in text) {
                if (c == '`') {
                    currentRun++
                    if (currentRun > maxRun) maxRun = currentRun
                } else {
                    currentRun = 0
                }
            }
            val fence = "`".repeat(maxRun + 1)
            val needsPadding =
                text.startsWith('`') ||
                    text.endsWith('`') ||
                    (text.length >= 2 &&
                        text.startsWith(' ') &&
                        text.endsWith(' ') &&
                        text.any { it != ' ' })
            return if (needsPadding) "$fence $text $fence" else "$fence$text$fence"
        }

        /**
         * Escape `[` and `]` inside JEP 467 reference link targets and `ERROR\[...\]` output (e.g.
         * `char[]` -> `char\[\]`). Any contiguous run of `\` immediately preceding `[` or `]` is
         * doubled before inserting the bracket escape (e.g. `a\[0\]` -> `a\\\[0\\\]`) so CommonMark
         * parses the preceding backslashes as literal and the bracket itself remains escaped. When
         * [escapeTrailingBackslash] is `true` (for call sites immediately followed by `]` or `\]`),
         * a trailing run of `\` is also doubled so it cannot escape the closing delimiter (or pair
         * with the `\` in `\]`).
         */
        internal fun escapeReferenceBrackets(
            reference: String,
            escapeTrailingBackslash: Boolean = false,
        ): String {
            if (
                '[' !in reference &&
                    ']' !in reference &&
                    (!escapeTrailingBackslash || !reference.endsWith('\\'))
            ) {
                return reference
            }
            val sb = StringBuilder(reference.length + 4)
            var i = 0
            val len = reference.length
            while (i < len) {
                val c = reference[i]
                if (c == '\\') {
                    val runStart = i
                    while (i < len && reference[i] == '\\') i++
                    val count = i - runStart
                    if (i < len && (reference[i] == '[' || reference[i] == ']')) {
                        repeat(count * 2 + 1) { sb.append('\\') }
                        sb.append(reference[i])
                        i++
                    } else if (escapeTrailingBackslash && i == len) {
                        repeat(count * 2) { sb.append('\\') }
                    } else {
                        sb.append(reference, runStart, i)
                    }
                } else {
                    if (c == '[' || c == ']') sb.append('\\')
                    sb.append(c)
                    i++
                }
            }
            return sb.toString()
        }

        /**
         * Normalize appended traditional Javadoc text (from `DocAnalyzer`, etc.) for inclusion in a
         * `///` Markdown comment:
         * - Split on `\r\n`, `\n`, and standalone `\r` (normalizing line breaks to `\n`) and strip
         *   the single Javadoc continuation space after each break (from traditional ` * `
         *   margins).
         * - Clamp leading horizontal indentation (counting `'\t'` with 4-column CommonMark tab
         *   stops) on continuation/block HTML lines outside `<pre>...</pre>` to `<= 3` spaces so
         *   CommonMark never parses indented HTML (such as 6-space Device Policy `<table>` content)
         *   as an indented code block.
         */
        internal fun renderJavadocTextForMarkdown(
            text: String,
            initialInPre: Boolean = false,
        ): String {
            if ('\n' !in text && '\r' !in text) {
                return if (initialInPre) text else clampLeadingIndentIfBlockHtml(text)
            }
            val lines = text.lines()
            val sb = StringBuilder(text.length)
            var inPre = initialInPre
            for (i in lines.indices) {
                if (i > 0) sb.append('\n')
                var line = lines[i]

                // Strip one Javadoc continuation margin space on lines after `\n` (when not blank).
                if (i > 0 && line.startsWith(' ')) {
                    line = line.substring(1)
                }
                if (isBlankAsciiRange(line, 0, line.length)) {
                    continue
                }
                if (!inPre) {
                    line = clampLeadingSpaces(line, maxSpaces = 3)
                }
                sb.append(line)
                inPre = updateInPreState(line, inPre)
            }
            return sb.toString()
        }

        /** Clamp leading indentation of a single-line HTML fragment to `<= 3` columns. */
        private fun clampLeadingIndentIfBlockHtml(line: String): String {
            val trimmed = line.trimStart(' ', '\t')
            return if (trimmed.startsWith('<')) clampLeadingSpaces(line, maxSpaces = 3) else line
        }

        /**
         * Clamp leading spaces and tabs (using 4-column CommonMark §2.2 tab stops) to at most
         * [maxSpaces] spaces.
         */
        private fun clampLeadingSpaces(line: String, maxSpaces: Int): String {
            var index = 0
            var columns = 0
            while (index < line.length) {
                when (line[index]) {
                    ' ' -> columns++
                    '\t' -> columns += LineCursor.tabWidthAt(columns)
                    else -> break
                }
                index++
            }
            return if (columns > maxSpaces) {
                " ".repeat(maxSpaces) + line.substring(index)
            } else {
                line
            }
        }

        /** Return `true` if [text] is `DescriptionOwner`'s canonical `\n <br>\n ` separator. */
        private fun isBrSeparator(text: String): Boolean =
            text == DescriptionOwner.BR_SEPARATOR.contents

        /**
         * Return `true` if [text] is a canonical blank-line Javadoc separator (`\n\n `) between
         * appended content fragments.
         */
        private fun isBlankLineSeparator(text: String): Boolean =
            text == DescriptionOwner.BLANK_LINE.contents

        /** Return `true` if [text] starts with a recognized block-level HTML open tag name. */
        private fun startsWithBlockHtmlLine(text: String): Boolean {
            val trimmed = text.trimStart('\n', ' ', '\t')
            if (!trimmed.startsWith('<')) return false
            var nameEnd = 1
            while (nameEnd < trimmed.length && isHtmlTagNameChar(trimmed[nameEnd])) {
                nameEnd++
            }
            if (nameEnd == 1) return false
            val tagName = trimmed.substring(1, nameEnd).lowercase(Locale.ROOT)
            val isPre = tagName == "pre"
            if (!isPre && tagName !in HTML_TYPE_6_TAGS) return false
            if (nameEnd == trimmed.length) return true
            val c = trimmed[nameEnd]
            return c == '>' ||
                isMarkdownWhitespace(c) ||
                (!isPre && c == '/' && nameEnd + 1 < trimmed.length && trimmed[nameEnd + 1] == '>')
        }

        /**
         * Return the updated `<pre>` state after processing [text], inspecting the last
         * tag-boundary-delimited `<pre` or `</pre` occurrence so `<prefix>`, `<pre/foo>`, and
         * self-closing `<pre/>` are ignored and same-line `</pre> ... <pre>` leaves `<pre>` open.
         */
        private fun updateInPreState(text: String, currentlyInPre: Boolean): Boolean {
            val lastMatch = PRE_TAG_REGEX.findAll(text).lastOrNull() ?: return currentlyInPre
            return lastMatch.value[1] != '/'
        }

        /** Remove all trailing `'\n'` characters from [sb] in place. */
        private fun trimTrailingNewlines(sb: StringBuilder) {
            while (sb.isNotEmpty() && sb[sb.lastIndex] == '\n') {
                sb.setLength(sb.length - 1)
            }
        }

        /**
         * Matches opening `<pre` and closing `</pre` tags followed by a CommonMark §4.6 Type 1
         * tag-name boundary (ASCII whitespace, `'>'`, or end of string — excluding `'/>'`).
         */
        private val PRE_TAG_REGEX = Regex("</?pre(?=[ \t\n\r\u000C>]|$)", RegexOption.IGNORE_CASE)
    }
}
