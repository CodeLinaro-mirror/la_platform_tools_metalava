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
import com.android.tools.metalava.model.source.doc.JavadocContentPrinter
import com.android.tools.metalava.model.source.doc.LabeledRefTagData
import com.android.tools.metalava.model.source.doc.TagTypes
import com.android.tools.metalava.model.source.javadoc.JavadocContent
import com.android.tools.metalava.model.source.javadoc.JavadocContentList
import com.android.tools.metalava.model.source.javadoc.JavadocContentVisitor
import com.android.tools.metalava.model.source.javadoc.JavadocInlineTag
import com.android.tools.metalava.model.source.javadoc.JavadocText
import com.android.tools.metalava.model.source.markdown.GfmTableBlock.TableAlignment
import java.io.PrintWriter
import java.io.StringWriter
import java.util.Locale
import org.commonmark.node.BlockQuote
import org.commonmark.node.BulletList
import org.commonmark.node.Code
import org.commonmark.node.Emphasis
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.HardLineBreak
import org.commonmark.node.Heading
import org.commonmark.node.HtmlBlock
import org.commonmark.node.HtmlInline
import org.commonmark.node.Image
import org.commonmark.node.IndentedCodeBlock
import org.commonmark.node.Link
import org.commonmark.node.ListItem
import org.commonmark.node.Node
import org.commonmark.node.OrderedList
import org.commonmark.node.Paragraph
import org.commonmark.node.SoftLineBreak
import org.commonmark.node.StrongEmphasis
import org.commonmark.node.Text
import org.commonmark.node.ThematicBreak

/**
 * Renders a [MarkdownContent] AST into HTML for traditional `/** ... */` Javadoc output
 * ([com.android.tools.metalava.model.doc.DocCommentOutputFormat.HTML]).
 *
 * Implements [CommonMark 0.30](https://spec.commonmark.org/0.30/) + [GFM §4.10 pipe
 * tables](https://github.github.com/gfm/#tables-extension-) + [JEP 467](https://openjdk.org/jeps/467)
 * semantics:
 * - Single-paragraph unwrapping (a document with a single [Paragraph] omits `<p>...</p>`).
 * - JEP 467 heading level offsets (`(level + context.headingLevelOffset).coerceIn(1, 6)`, applied
 *   to both ATX `#` and Setext `===`/`---` headings) and deterministic per-comment deduplicated
 *   simple `slug` / `slug-N` heading `id="..."` attributes (intentionally omitting JDK 23
 *   `javadoc`'s `-heading` / `-headingN` suffix, and leaving raw HTML `<h1>`–`<h6>` untouched).
 * - GFM-style `align="left|center|right"` table cell attributes (intentionally emitted rather than
 *   JDK 23 `javadoc`'s `style="text-align:..."` for GFM/Doclava/Dackka compatibility).
 * - Qualified JEP 467 [CodeReferenceNode] emission as `{@link ...}`, `{@linkplain ...}`, or
 *   `ERROR[<reason>: ...]`, and native `{@...}` Javadoc inline tag rendering with balanced-brace
 *   escaping inside labels and URI fragments.
 */
internal class MarkdownHtmlPrinter(
    /** The [PrintWriter] to which the rendered HTML is written. */
    private val writer: PrintWriter,

    /** Provides containing-class qualification and [DocCommentContext.headingLevelOffset]. */
    private val context: DocCommentContext,

    /** Heading IDs already emitted in the enclosing doc comment (shared for deduplication). */
    private val usedHeadingIds: MutableSet<String> = HashSet(),
) {
    /** Resolved reference name of the enclosing class for formatting member links, or `null`. */
    private val containingClassName: String?
        get() = context.containingClassItem?.let { context.resolveClassReferenceName(it) }

    /**
     * Render [markdown] as HTML and write it to [writer] with Javadoc `" * "` / `" *"` margin
     * prefixes on every line break.
     */
    fun print(markdown: MarkdownContent) {
        if (markdown.isEmpty) return
        val html = renderHtml(markdown)
        writeWithJavadocMargin(html)
    }

    /** Render [markdown] into an HTML string without Javadoc `" * "` margin prefixes. */
    private fun renderHtml(markdown: MarkdownContent): String {
        val sb = StringBuilder()
        renderBlocks(
            container = markdown.document,
            sb = sb,
            tight = false,
            unwrapSingleParagraph = markdown.soleParagraph != null,
        )
        return sb.toString()
    }

    /** Render the direct block children of [container] separated by newlines into [sb]. */
    private fun renderBlocks(
        container: Node,
        sb: StringBuilder,
        tight: Boolean,
        unwrapSingleParagraph: Boolean,
        escapeBraces: Boolean = false,
    ) {
        var first = true
        container.forEachChild { block ->
            if (!first) sb.append('\n')
            first = false
            renderBlock(
                block = block,
                sb = sb,
                tight = tight,
                unwrapSingleParagraph = unwrapSingleParagraph,
                escapeBraces = escapeBraces,
            )
        }
    }

    /** Render a single [block] into [sb]. */
    private fun renderBlock(
        block: Node,
        sb: StringBuilder,
        tight: Boolean,
        unwrapSingleParagraph: Boolean,
        escapeBraces: Boolean,
    ) {
        when (block) {
            is Paragraph -> {
                if (tight || unwrapSingleParagraph) {
                    renderInlines(block, sb, escapeBraces)
                } else {
                    sb.append("<p>")
                    renderInlines(block, sb, escapeBraces)
                    sb.append("</p>")
                }
            }
            is Heading -> {
                val htmlLevel = (block.level + context.headingLevelOffset).coerceIn(1, 6)
                val headingId = allocateHeadingId(block)
                sb.append("<h").append(htmlLevel)
                if (headingId != null) {
                    sb.append(" id=\"")
                    appendHtmlEscaped(headingId, sb, escapeBraces = escapeBraces)
                    sb.append('"')
                }
                sb.append('>')
                renderInlines(block, sb, escapeBraces)
                sb.append("</h").append(htmlLevel).append('>')
            }
            is BlockQuote -> {
                sb.append("<blockquote>\n")
                if (block.firstChild != null) {
                    renderBlocks(
                        container = block,
                        sb = sb,
                        tight = false,
                        unwrapSingleParagraph = false,
                        escapeBraces = escapeBraces,
                    )
                    sb.append('\n')
                }
                sb.append("</blockquote>")
            }
            is BulletList -> {
                sb.append("<ul>\n")
                block.forEachChild { item ->
                    if (item is ListItem) {
                        renderListItem(item, block.isTight, sb, escapeBraces)
                        sb.append('\n')
                    }
                }
                sb.append("</ul>")
            }
            is OrderedList -> {
                val startNumber = block.markerStartNumber ?: 1
                if (startNumber == 1) {
                    sb.append("<ol>\n")
                } else {
                    sb.append("<ol start=\"").append(startNumber).append("\">\n")
                }
                block.forEachChild { item ->
                    if (item is ListItem) {
                        renderListItem(item, block.isTight, sb, escapeBraces)
                        sb.append('\n')
                    }
                }
                sb.append("</ol>")
            }
            is FencedCodeBlock -> {
                sb.append("<pre><code")
                val language = extractFirstWord(block.info ?: "")
                if (language != null) {
                    sb.append(" class=\"language-")
                    appendHtmlEscaped(language, sb, escapeBraces = escapeBraces)
                    sb.append('"')
                }
                sb.append('>')
                appendHtmlEscaped(block.literal ?: "", sb, escapeBraces = escapeBraces)
                sb.append("</code></pre>")
            }
            is IndentedCodeBlock -> {
                sb.append("<pre><code>")
                appendHtmlEscaped(block.literal ?: "", sb, escapeBraces = escapeBraces)
                sb.append("</code></pre>")
            }
            is HtmlBlock -> {
                appendRawHtml((block.literal ?: ""), sb, escapeBraces = escapeBraces)
            }
            is ThematicBreak -> {
                sb.append("<hr />")
            }
            is GfmTableBlock -> {
                renderTable(block, sb, escapeBraces)
            }
        }
    }

    /** Render a single list [item] into [sb]. */
    private fun renderListItem(
        item: ListItem,
        tight: Boolean,
        sb: StringBuilder,
        escapeBraces: Boolean,
    ) {
        if (item.firstChild == null) {
            sb.append("<li></li>")
            return
        }
        if (tight) {
            sb.append("<li>")
            if (item.firstChild !is Paragraph) {
                sb.append('\n')
            }
            renderBlocks(
                container = item,
                sb = sb,
                tight = true,
                unwrapSingleParagraph = false,
                escapeBraces = escapeBraces,
            )
            if (item.lastChild !is Paragraph) {
                sb.append('\n')
            }
            sb.append("</li>")
        } else {
            sb.append("<li>\n")
            renderBlocks(
                container = item,
                sb = sb,
                tight = false,
                unwrapSingleParagraph = false,
                escapeBraces = escapeBraces,
            )
            sb.append("\n</li>")
        }
    }

    /** Render a GFM pipe [table] into [sb]. */
    private fun renderTable(
        table: GfmTableBlock,
        sb: StringBuilder,
        escapeBraces: Boolean,
    ) {
        val headerRow = table.firstChild as? GfmTableRow ?: return
        sb.append("<table>\n<thead>\n")
        renderTableRow(headerRow, "th", table.alignments, sb, escapeBraces)
        sb.append("</thead>")
        var bodyRow = headerRow.next
        if (bodyRow != null) {
            sb.append("\n<tbody>\n")
            while (bodyRow != null) {
                if (bodyRow is GfmTableRow) {
                    renderTableRow(bodyRow, "td", table.alignments, sb, escapeBraces)
                }
                bodyRow = bodyRow.next
            }
            sb.append("</tbody>")
        }
        sb.append("\n</table>")
    }

    /** Render a single [row] of table cells wrapped in [cellTag] (`"th"` or `"td"`). */
    private fun renderTableRow(
        row: GfmTableRow,
        cellTag: String,
        alignments: List<TableAlignment>,
        sb: StringBuilder,
        escapeBraces: Boolean,
    ) {
        sb.append("<tr>\n")
        var col = 0
        row.forEachChild { cell ->
            sb.append('<').append(cellTag)
            appendTableAlignAttr(alignments.getOrElse(col) { TableAlignment.NONE }, sb)
            sb.append('>')
            renderInlines(cell, sb, escapeBraces)
            sb.append("</").append(cellTag).append(">\n")
            col++
        }
        sb.append("</tr>\n")
    }

    /**
     * Append a GFM-style `align="left|center|right"` attribute for [alignment]. Intentionally uses
     * `align` rather than JDK 23 `javadoc`'s `style="text-align:..."` for GFM/Doclava/Dackka
     * compatibility.
     */
    private fun appendTableAlignAttr(alignment: TableAlignment, sb: StringBuilder) {
        when (alignment) {
            TableAlignment.NONE -> Unit
            TableAlignment.LEFT -> sb.append(" align=\"left\"")
            TableAlignment.CENTER -> sb.append(" align=\"center\"")
            TableAlignment.RIGHT -> sb.append(" align=\"right\"")
        }
    }

    /** Render the direct inline children of [container] into [sb]. */
    private fun renderInlines(
        container: Node,
        sb: StringBuilder,
        escapeBraces: Boolean,
    ) {
        container.forEachChild { inline -> renderInline(inline, sb, escapeBraces) }
    }

    /** Render a single [inline] node into [sb]. */
    private fun renderInline(
        inline: Node,
        sb: StringBuilder,
        escapeBraces: Boolean,
    ) {
        when (inline) {
            is Text -> {
                appendHtmlEscaped(inline.literal ?: "", sb, escapeBraces = escapeBraces)
            }
            is Code -> {
                sb.append("<code>")
                appendHtmlEscaped(inline.literal ?: "", sb, escapeBraces = escapeBraces)
                sb.append("</code>")
            }
            is Emphasis -> {
                sb.append("<em>")
                renderInlines(inline, sb, escapeBraces)
                sb.append("</em>")
            }
            is StrongEmphasis -> {
                sb.append("<strong>")
                renderInlines(inline, sb, escapeBraces)
                sb.append("</strong>")
            }
            is Link -> {
                sb.append("<a href=\"")
                appendHtmlEscaped(
                    percentEncodeUrl(inline.destination ?: ""),
                    sb,
                    escapeBraces = escapeBraces,
                )
                sb.append('"')
                if (inline.title != null) {
                    sb.append(" title=\"")
                    appendHtmlEscaped(inline.title, sb, escapeBraces = escapeBraces)
                    sb.append('"')
                }
                sb.append('>')
                renderInlines(inline, sb, escapeBraces)
                sb.append("</a>")
            }
            is Image -> {
                sb.append("<img src=\"")
                appendHtmlEscaped(
                    percentEncodeUrl(inline.destination ?: ""),
                    sb,
                    escapeBraces = escapeBraces,
                )
                sb.append("\" alt=\"")
                appendHtmlEscaped(
                    extractPlainText(inline),
                    sb,
                    escapeBraces = escapeBraces,
                )
                sb.append('"')
                if (inline.title != null) {
                    sb.append(" title=\"")
                    appendHtmlEscaped(inline.title, sb, escapeBraces = escapeBraces)
                    sb.append('"')
                }
                sb.append(" />")
            }
            is HtmlInline -> {
                appendRawHtml((inline.literal ?: ""), sb, escapeBraces = escapeBraces)
            }
            is SoftLineBreak -> {
                sb.append('\n')
            }
            is HardLineBreak -> {
                sb.append("<br />\n")
            }
            is CodeReferenceNode -> {
                renderCodeReferenceLink(inline, sb, escapeBraces)
            }
            is JavadocInlineTagNode -> {
                renderInlineTag(inline.inlineTag, sb, escapeBraces)
            }
        }
    }

    /**
     * Render [tagData] either as `ERROR[<reason>: <ref><label>]` (when invalid) or as `{@<tagName>
     * <formattedRef><label>}` (falling back to the default label when [hasExplicitLabel] is
     * `false`).
     *
     * [appendLabel] receives `forError = true` inside `ERROR[...]` and `forError = false` inside
     * `{@...}` so callers can escape braces appropriately.
     */
    private inline fun renderLabeledRefTag(
        tagData: LabeledRefTagData,
        tagName: String,
        sb: StringBuilder,
        escapeBraces: Boolean,
        hasExplicitLabel: Boolean,
        appendLabel: (forError: Boolean) -> Unit,
    ) {
        val invalid = tagData.invalidCheckResult
        if (invalid != null) {
            sb.append("ERROR[").append(invalid.reasonLabel).append(": ")
            appendHtmlEscaped(tagData.effectiveSourceReference, sb, escapeBraces = escapeBraces)
            if (hasExplicitLabel) {
                appendLabel(true)
            }
            sb.append(']')
            return
        }

        val containingClass = containingClassName
        val formattedRef = sanitizeTargetReference(tagData.formatTargetReference(containingClass))
        sb.append("{@").append(tagName).append(' ').append(formattedRef)
        if (hasExplicitLabel) {
            appendLabel(false)
        } else {
            val defaultLabel = tagData.defaultLabelForReference(containingClass)
            if (defaultLabel != null) {
                sb.append(' ')
                appendJavadocTextBraces(
                    defaultLabel,
                    sb,
                    escapeBraces = true,
                )
            }
        }
        sb.append('}')
    }

    /** Render a JEP 467 [CodeReferenceNode] into [sb]. */
    private fun renderCodeReferenceLink(
        link: CodeReferenceNode,
        sb: StringBuilder,
        escapeBraces: Boolean,
    ) {
        val isFull = link.form == ReferenceLinkForm.FULL
        renderLabeledRefTag(
            tagData = link.tagData,
            tagName = if (isFull) "linkplain" else "link",
            sb = sb,
            escapeBraces = escapeBraces,
            hasExplicitLabel = isFull,
        ) { forError ->
            val startLen = sb.length
            renderInlines(link, sb, escapeBraces = if (forError) escapeBraces else true)
            if (sb.length > startLen && sb[startLen] != '\n' && sb[startLen] != '\r') {
                sb.insert(startLen, ' ')
            }
        }
    }

    /** Render a native Javadoc [inlineTag] into [sb]. */
    private fun renderInlineTag(
        inlineTag: JavadocInlineTag,
        sb: StringBuilder,
        escapeBraces: Boolean,
    ) {
        val tagType = inlineTag.tagType
        if (tagType == TagTypes.CODE || tagType == TagTypes.LITERAL) {
            val rawText = (inlineTag.content as? JavadocText)?.contents.orEmpty()
            if (escapeBraces && !hasBalancedBraces(rawText)) {
                // HTML entities are not decoded inside `{@code}` / `{@literal}`; downgrade to HTML
                // so unbalanced braces inside an enclosing `{@...}` tag can be safely escaped.
                if (tagType == TagTypes.CODE) {
                    sb.append("<code>")
                    appendHtmlEscaped(rawText, sb, escapeBraces = escapeBraces)
                    sb.append("</code>")
                } else {
                    appendHtmlEscaped(rawText, sb, escapeBraces = escapeBraces)
                }
                return
            }
            sb.append("{@").append(tagType.name)
            if (rawText.isNotEmpty()) {
                if (!rawText.startsWith('\n') && !rawText.startsWith('\r')) sb.append(' ')
                sb.append(rawText)
            }
            sb.append('}')
            return
        }

        val tagData = inlineTag.tagData
        if (tagData is LabeledRefTagData) {
            renderLabeledRefTag(
                tagData = tagData,
                tagName = tagType.name,
                sb = sb,
                escapeBraces = escapeBraces,
                hasExplicitLabel = inlineTag.content != null,
            ) { forError ->
                appendInlineTagContentWithSpace(
                    inlineTag.content,
                    sb,
                    escapeBraces = if (forError) escapeBraces else true,
                )
            }
            return
        }

        if (tagData != null) {
            val sw = StringWriter()
            val printer = JavadocContentPrinter(PrintWriter(sw), context)
            tagData.printTagContents(printer, inlineTag.content)
            val body = stripJavadocMarginPrefixes(sw.toString())
            sb.append("{@").append(tagType.name)
            appendJavadocTextBraces(body, sb, escapeBraces = true)
            sb.append('}')
            return
        }

        sb.append("{@").append(tagType.name)
        appendInlineTagContentWithSpace(inlineTag.content, sb, escapeBraces = true)
        sb.append('}')
    }

    /**
     * Append inline tag [content] to [sb], prefixing `' '` unless it begins with a line break.
     *
     * @param escapeBraces when `true`, escapes unmatched `'{'` and `'}'` in [JavadocText] and
     *   [JavadocContentList] output so balanced nested `{@...}` tags stay intact without
     *   unbalancing the enclosing tag.
     */
    private fun appendInlineTagContentWithSpace(
        content: JavadocContent?,
        sb: StringBuilder,
        escapeBraces: Boolean,
    ) {
        content ?: return
        val startLen = sb.length
        appendInlineTagContent(content, sb, escapeBraces = escapeBraces)
        if (sb.length > startLen && sb[startLen] != '\n' && sb[startLen] != '\r') {
            sb.insert(startLen, ' ')
        }
    }

    /** Append inline tag [content] recursively to [sb] without inserting a leading space. */
    private fun appendInlineTagContent(
        content: JavadocContent,
        sb: StringBuilder,
        escapeBraces: Boolean,
    ) {
        when (content) {
            is JavadocText -> {
                appendJavadocTextBraces(
                    content.contents,
                    sb,
                    escapeBraces = escapeBraces,
                )
            }
            is JavadocInlineTag -> {
                renderInlineTag(content, sb, escapeBraces = escapeBraces)
            }
            is JavadocContentList -> {
                for (child in content.contents) {
                    appendInlineTagContent(child, sb, escapeBraces = escapeBraces)
                }
            }
        }
    }

    /**
     * Allocate a unique simple `slug` / `slug-N` heading `id` from its plain text, returning `null`
     * if the heading contains no alphanumeric characters. Intentionally emits `slug` / `slug-N`
     * rather than JDK 23 `javadoc`'s `-heading` / `-headingN` suffix.
     */
    private fun allocateHeadingId(container: Node): String? {
        val plain = extractPlainText(container)
        val base = slugifyHeadingText(plain)
        if (base.isEmpty()) return null
        if (usedHeadingIds.add(base)) return base
        var suffix = 1
        while (true) {
            val candidate = "$base-$suffix"
            if (usedHeadingIds.add(candidate)) return candidate
            suffix++
        }
    }

    /**
     * Write [html] to [writer], prefixing every continuation line (after `\n`, `\r\n`, or `\r`)
     * with `" * "` (or `" *"` for blank lines).
     */
    private fun writeWithJavadocMargin(html: String) {
        val len = html.length
        var i = 0
        while (i < len) {
            val c = html[i]
            if (c == '\r' || c == '\n') {
                if (c == '\r' && i + 1 < len && html[i + 1] == '\n') {
                    writer.print("\r\n")
                    i += 2
                } else {
                    writer.print(c)
                    i++
                }
                if (i < len && html[i] != '\n' && html[i] != '\r') {
                    writer.print(" * ")
                } else {
                    writer.print(" *")
                }
                continue
            }
            writer.print(c)
            i++
        }
    }

    companion object {
        /**
         * Compute a simple lowercase hyphen-separated slug ID from heading plain text (without JDK
         * 23 `javadoc`'s `-heading` suffix).
         */
        private fun slugifyHeadingText(text: String): String {
            val sb = StringBuilder(text.length)
            var prevDash = false
            var i = 0
            while (i < text.length) {
                val cp = text.codePointAt(i)
                i += Character.charCount(cp)
                if (Character.isLetterOrDigit(cp)) {
                    val lower = String(Character.toChars(cp)).lowercase(Locale.ROOT)
                    sb.append(lower)
                    prevDash = false
                } else if (sb.isNotEmpty() && !prevDash) {
                    sb.append('-')
                    prevDash = true
                }
            }
            if (sb.isNotEmpty() && sb[sb.lastIndex] == '-') {
                sb.setLength(sb.length - 1)
            }
            return sb.toString()
        }

        /** Extract the first whitespace-delimited token of [info], or `null` if blank. */
        private fun extractFirstWord(info: String): String? {
            var start = 0
            while (start < info.length && isMarkdownWhitespace(info[start])) start++
            if (start >= info.length) return null
            var end = start
            while (end < info.length && !isMarkdownWhitespace(info[end])) end++
            return info.substring(start, end)
        }

        /** Extract plain text from [container] for image `alt` attributes and heading slug IDs. */
        internal fun extractPlainText(container: Node): String {
            val sb = StringBuilder()
            appendPlainText(container, sb)
            return sb.toString()
        }

        /** Append plain text extracted from direct and nested inline children of [container]. */
        private fun appendPlainText(container: Node, sb: StringBuilder) {
            container.forEachChild { inline ->
                when (inline) {
                    is Text -> sb.append(inline.literal ?: "")
                    is Code -> sb.append(inline.literal ?: "")
                    is SoftLineBreak,
                    is HardLineBreak -> sb.append(' ')
                    is HtmlInline -> Unit
                    is CodeReferenceNode -> {
                        if (inline.form == ReferenceLinkForm.FULL) {
                            appendPlainText(inline, sb)
                        } else {
                            sb.append(inline.tagData.effectiveSourceReference)
                        }
                    }
                    is JavadocInlineTagNode -> appendInlineTagPlainText(inline.inlineTag, sb)
                    else -> appendPlainText(inline, sb)
                }
            }
        }

        /** Append plain text extracted from [content] to [sb]. */
        private fun appendContentPlainText(content: JavadocContent, sb: StringBuilder) {
            content.accept(
                object : JavadocContentVisitor<Unit> {
                    override fun visit(list: JavadocContentList) {
                        for (child in list.contents) {
                            child.accept(this)
                        }
                    }

                    override fun visit(inlineTag: JavadocInlineTag) {
                        appendInlineTagPlainText(inlineTag, sb)
                    }

                    override fun visit(text: JavadocText) {
                        sb.append(text.contents)
                    }
                }
            )
        }

        /**
         * Append plain text extracted from [tag] to [sb], falling back to the raw reference text
         * for unlabeled [LabeledRefTagData] tags.
         */
        private fun appendInlineTagPlainText(tag: JavadocInlineTag, sb: StringBuilder) {
            val content = tag.content
            if (content != null) {
                appendContentPlainText(content, sb)
            } else {
                val tagData = tag.tagData
                if (tagData is LabeledRefTagData) {
                    sb.append(tagData.effectiveSourceReference)
                }
            }
        }

        /**
         * HTML-escape `&`, `<`, `>`, and `"` per CommonMark 0.30.
         *
         * When [escapeBraces] is `true`, also escapes every literal `'{'` and `'}'` as `&#123;` and
         * `&#125;` so they cannot unbalance an enclosing `{@...}` inline tag.
         */
        internal fun appendHtmlEscaped(
            text: String,
            sb: StringBuilder,
            escapeBraces: Boolean = false,
        ) {
            for (c in text) {
                when (c) {
                    '&' -> sb.append("&amp;")
                    '<' -> sb.append("&lt;")
                    '>' -> sb.append("&gt;")
                    '"' -> sb.append("&quot;")
                    '{' -> if (escapeBraces) sb.append("&#123;") else sb.append('{')
                    '}' -> if (escapeBraces) sb.append("&#125;") else sb.append('}')
                    else -> sb.append(c)
                }
            }
        }

        /**
         * Append raw [html] to [sb], escaping `'{'` and `'}'` as `&#123;` / `&#125;` when
         * [escapeBraces] is `true`.
         */
        private fun appendRawHtml(
            html: String,
            sb: StringBuilder,
            escapeBraces: Boolean = false,
        ) {
            if (!escapeBraces) {
                sb.append(html)
                return
            }
            for (c in html) {
                when (c) {
                    '{' -> sb.append("&#123;")
                    '}' -> sb.append("&#125;")
                    else -> sb.append(c)
                }
            }
        }

        /**
         * Append Javadoc-originated [text] to [sb], escaping unmatched `'{'` and `'}'` as `&#123;`
         * and `&#125;` when [escapeBraces] is `true` so balanced nested `{@...}` tags stay intact.
         */
        private fun appendJavadocTextBraces(
            text: String,
            sb: StringBuilder,
            escapeBraces: Boolean,
        ) {
            if (text.isEmpty()) return
            val unmatchedBraces = if (escapeBraces) findUnmatchedBraceIndices(text) else null
            if (unmatchedBraces == null) {
                sb.append(text)
                return
            }
            for (i in text.indices) {
                val c = text[i]
                if (unmatchedBraces[i]) {
                    sb.append(if (c == '{') "&#123;" else "&#125;")
                } else {
                    sb.append(c)
                }
            }
        }

        /**
         * Percent-encode `'{'` and `'}'` anywhere in a `{@link}` / `{@linkplain}` target reference
         * (including URI fragments after `"##"` and unresolved or malformed targets), because
         * `javadoc` does not decode HTML entities inside link targets.
         */
        private fun sanitizeTargetReference(reference: String): String {
            if ('{' !in reference && '}' !in reference) return reference
            val sb = StringBuilder(reference.length + 6)
            for (c in reference) {
                when (c) {
                    '{' -> sb.append("%7B")
                    '}' -> sb.append("%7D")
                    else -> sb.append(c)
                }
            }
            return sb.toString()
        }

        /** Return `true` if every `'{'` and `'}'` in [text] is properly nested and balanced. */
        private fun hasBalancedBraces(text: String): Boolean {
            var depth = 0
            for (c in text) {
                when (c) {
                    '{' -> depth++
                    '}' -> if (--depth < 0) return false
                }
            }
            return depth == 0
        }

        /**
         * Return a boolean mask marking unmatched `'{'` and `'}'` indices in [text], or `null` when
         * all braces are balanced.
         */
        private fun findUnmatchedBraceIndices(text: String): BooleanArray? {
            if ('{' !in text && '}' !in text) return null
            val unmatched = BooleanArray(text.length)
            val openStack = ArrayList<Int>()
            var hasUnmatched = false
            for (i in text.indices) {
                when (text[i]) {
                    '{' -> openStack.add(i)
                    '}' -> {
                        if (openStack.isNotEmpty()) {
                            openStack.removeAt(openStack.lastIndex)
                        } else {
                            unmatched[i] = true
                            hasUnmatched = true
                        }
                    }
                }
            }
            for (openIndex in openStack) {
                unmatched[openIndex] = true
                hasUnmatched = true
            }
            return if (hasUnmatched) unmatched else null
        }

        /**
         * Strip `" *"` margin prefixes inserted by [JavadocContentPrinter.visit] after `\n` line
         * breaks without dropping intentional leading spaces or standalone-`\r` literal text.
         */
        private fun stripJavadocMarginPrefixes(text: String): String =
            if ("\n *" in text) text.replace("\n *", "\n") else text

        /**
         * Percent-encode a decoded URL destination per CommonMark 0.30 (`cmark` / RFC 3986),
         * preserving valid `%XX` escape sequences and safe URI characters.
         */
        private fun percentEncodeUrl(url: String): String {
            val sb = StringBuilder(url.length)
            var i = 0
            val len = url.length
            while (i < len) {
                val c = url[i]
                if (
                    c == '%' &&
                        i + 2 < len &&
                        isAsciiHexDigit(url[i + 1]) &&
                        isAsciiHexDigit(url[i + 2])
                ) {
                    sb.append(c).append(url[i + 1]).append(url[i + 2])
                    i += 3
                    continue
                }
                if (c.code < 128 && isSafeUrlChar(c)) {
                    sb.append(c)
                    i++
                    continue
                }
                val cp = url.codePointAt(i)
                val charCount = Character.charCount(cp)
                val bytes = url.substring(i, i + charCount).toByteArray(Charsets.UTF_8)
                for (b in bytes) {
                    val v = b.toInt() and 0xFF
                    sb.append('%')
                    sb.append(HEX_DIGITS[v ushr 4])
                    sb.append(HEX_DIGITS[v and 0x0F])
                }
                i += charCount
            }
            return sb.toString()
        }

        /** Return `true` if [c] is an ASCII hexadecimal digit (`0-9`, `a-f`, or `A-F`). */
        private fun isAsciiHexDigit(c: Char): Boolean =
            c in '0'..'9' || c in 'a'..'f' || c in 'A'..'F'

        /**
         * Return `true` if ASCII [c] is an unreserved or reserved URI character passed through
         * without percent-encoding by CommonMark 0.30 (`cmark` / RFC 3986).
         */
        private fun isSafeUrlChar(c: Char): Boolean =
            c in 'A'..'Z' || c in 'a'..'z' || c in '0'..'9' || c in "-_.!~*'();/?:@&=+$,#"

        /** Uppercase hexadecimal digit lookup table used for `%XX` URL percent-encoding. */
        private val HEX_DIGITS = "0123456789ABCDEF"
    }
}
