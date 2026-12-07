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
 * Renders a [MarkdownContent] AST into comment-safe HTML for traditional `/** ... */` Javadoc
 * output ([com.android.tools.metalava.model.doc.DocCommentOutputFormat.HTML]).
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
 *   `ERROR[<reason>: ...]`.
 * - Comment-safety guarantees on every emitted line: escapes comment-closing star-slash sequences
 *   as `"&#42;/"`, escapes literal `{@` as `"&#123;@"`, escapes raw `'\r'` as `"&#13;"` in text,
 *   code, and attribute content (while raw HTML, [JavadocText], and preserved `{@code}` /
 *   `{@literal}` treat `'\r'` as a line break prefixed with `" * "`), escapes every eligible JLS
 *   §3.3 `\u` sequence as `"&#92;u"` (and `"%5C"` in link targets), escapes literal `{` / `}` as
 *   `"&#123;"` / `"&#125;"` inside `{@linkplain ...}` labels and rich inline tags (only unmatched
 *   braces in [JavadocText] / [JavadocContentList] so balanced nested inline tags stay intact, and
 *   `"%7B"` / `"%7D"` in link targets), downgrades `{@code ...}` / `{@literal ...}` containing
 *   star-slash, continuation-line-leading `@`, eligible `\u` escapes, or (when escaping braces)
 *   unbalanced braces, and escapes line-leading `[ \t\u000C]*@` as `"&#64;"`.
 */
internal class MarkdownHtmlPrinter(
    /** The [PrintWriter] to which the rendered comment-safe HTML is written. */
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
     * Render [markdown] as comment-safe HTML and write it to [writer] with Javadoc `" * "` / `" *"`
     * margin prefixes on every line break.
     */
    fun print(markdown: MarkdownContent) {
        if (markdown.isEmpty) return
        val html = renderHtml(markdown)
        writeWithJavadocMargin(html)
    }

    /**
     * Render [markdown] into a comment-safe HTML string without Javadoc `" * "` margin prefixes.
     */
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
                appendRawHtml(block.literal ?: "", sb, escapeBraces = escapeBraces)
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
                appendRawHtml(inline.literal ?: "", sb, escapeBraces = escapeBraces)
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
     * `{@...}` so callers can escape braces and inline tag openers appropriately.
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
                appendJavadocTextSafe(
                    defaultLabel,
                    sb,
                    escapeBraces = true,
                    escapeInlineTagOpeners = true,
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
            appendWithLeadingSpace(sb) {
                renderInlines(link, sb, escapeBraces = if (forError) escapeBraces else true)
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
            if (
                rawText.contains("*/") ||
                    containsLineLeadingAt(rawText) ||
                    containsEligibleUnicodeEscape(rawText) ||
                    (escapeBraces && !hasBalancedBraces(rawText))
            ) {
                // HTML entities are not decoded inside `{@code}` / `{@literal}`; downgrade to HTML
                // so `*/`, line-leading `@`, eligible `\u` escapes, and unbalanced braces can be
                // safely escaped.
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
                    escapeInlineTagOpeners = forError,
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
            appendJavadocTextSafe(body, sb, escapeBraces = true, escapeInlineTagOpeners = false)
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
     *   [JavadocContentList] output (or all braces when [escapeInlineTagOpeners] is also `true`) so
     *   balanced nested `{@...}` tags stay intact without unbalancing the enclosing tag.
     * @param escapeInlineTagOpeners when `true` (used for invalid `ERROR[...]` labels), escapes
     *   `{@` openers in [JavadocText] and fallback output so unparsed tags cannot become live.
     */
    private fun appendInlineTagContentWithSpace(
        content: JavadocContent?,
        sb: StringBuilder,
        escapeBraces: Boolean,
        escapeInlineTagOpeners: Boolean = false,
    ) {
        content ?: return
        appendWithLeadingSpace(sb) {
            appendInlineTagContent(
                content,
                sb,
                escapeBraces = escapeBraces,
                escapeInlineTagOpeners = escapeInlineTagOpeners,
            )
        }
    }

    /**
     * Reserve a separating `' '` in [sb] before invoking [append] (so boundary escaping in [append]
     * never retroactively rewrites the preceding token's trailing character across the boundary),
     * deleting it if [append] writes nothing or starts with a line break.
     */
    private inline fun appendWithLeadingSpace(sb: StringBuilder, append: () -> Unit) {
        val spaceIndex = sb.length
        sb.append(' ')
        append()
        if (
            sb.length == spaceIndex + 1 || sb[spaceIndex + 1] == '\n' || sb[spaceIndex + 1] == '\r'
        ) {
            sb.deleteCharAt(spaceIndex)
        }
    }

    /** Append inline tag [content] recursively to [sb] without inserting a leading space. */
    private fun appendInlineTagContent(
        content: JavadocContent,
        sb: StringBuilder,
        escapeBraces: Boolean,
        escapeInlineTagOpeners: Boolean,
    ) {
        when (content) {
            is JavadocText -> {
                appendJavadocTextSafe(
                    content.contents,
                    sb,
                    escapeBraces = escapeBraces,
                    escapeInlineTagOpeners = escapeInlineTagOpeners,
                )
            }
            is JavadocInlineTag -> {
                renderInlineTag(content, sb, escapeBraces = escapeBraces)
            }
            is JavadocContentList -> {
                for (child in content.contents) {
                    appendInlineTagContent(
                        child,
                        sb,
                        escapeBraces = escapeBraces,
                        escapeInlineTagOpeners = escapeInlineTagOpeners,
                    )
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
     * with `" * "` (or `" *"` for blank lines) and enforcing final `/** ... */` comment safety
     * (escaping star-slash as `"&#42;/"` and line-leading `[ \t\u000C]*@` -> `[ \t\u000C]*&#64;`).
     */
    private fun writeWithJavadocMargin(html: String) {
        val len = html.length
        var i = 0
        var atLineStart = true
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
                atLineStart = true
                continue
            }

            if (atLineStart) {
                if (c == ' ' || c == '\t' || c == '\u000C') {
                    writer.print(c)
                    i++
                    continue
                }
                if (c == '@') {
                    writer.print("&#64;")
                    atLineStart = false
                    i++
                    continue
                }
            }

            if (c == '*' && i + 1 < len && html[i + 1] == '/') {
                writer.print("&#42;/")
                atLineStart = false
                i += 2
                continue
            }

            writer.print(c)
            atLineStart = false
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
         * HTML-escape `&`, `<`, `>`, and `"` per CommonMark 0.30, and apply `/** ... */` comment
         * safety by escaping literal `{@` (including a leading `'@'` immediately after a trailing
         * `'{'` in [sb]) as `&#123;@`, raw `'\r'` as `&#13;`, and every eligible JLS §3.3 `\u`
         * sequence (a `'\\'` preceded by an even number of contiguous backslashes and immediately
         * followed by `'u'`, including across the [sb] boundary) as `&#92;u`.
         *
         * When [escapeBraces] is `true`, escapes every literal `'{'` and `'}'` as `&#123;` and
         * `&#125;` so they cannot unbalance an enclosing `{@...}` inline tag.
         */
        internal fun appendHtmlEscaped(
            text: String,
            sb: StringBuilder,
            escapeBraces: Boolean = false,
        ) {
            val len = text.length
            escapeLeadingBoundary(text, sb)
            for (i in 0 until len) {
                when (val c = text[i]) {
                    '&' -> sb.append("&amp;")
                    '<' -> sb.append("&lt;")
                    '>' -> sb.append("&gt;")
                    '"' -> sb.append("&quot;")
                    '{' ->
                        if (escapeBraces || (i + 1 < len && text[i + 1] == '@')) {
                            sb.append("&#123;")
                        } else {
                            sb.append('{')
                        }
                    '}' -> if (escapeBraces) sb.append("&#125;") else sb.append('}')
                    '\r' -> sb.append("&#13;")
                    '\\' ->
                        if (i + 1 < len && text[i + 1] == 'u' && hasEvenTrailingBackslashes(sb)) {
                            sb.append("&#92;")
                        } else {
                            sb.append('\\')
                        }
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
         * Retroactively escape a trailing `'{'` (when [escapeInlineTagOpeners] is `true`) or
         * eligible `'\\'` in [sb] when [text] starts with `'@'` or `'u'`, preventing cross-node
         * `{@` inline-tag openers and JLS §3.3 `\u` escapes.
         */
        private fun escapeLeadingBoundary(
            text: String,
            sb: StringBuilder,
            escapeInlineTagOpeners: Boolean = true,
        ) {
            if (text.isEmpty() || sb.isEmpty()) return
            if (escapeInlineTagOpeners && text[0] == '@' && sb[sb.lastIndex] == '{') {
                sb.setLength(sb.length - 1)
                sb.append("&#123;")
            } else if (text[0] == 'u' && !hasEvenTrailingBackslashes(sb)) {
                sb.setLength(sb.length - 1)
                sb.append("&#92;")
            }
        }

        /**
         * Append Javadoc-originated [text] (such as a [JavadocText] label, synthesized default link
         * label, or stripped [JavadocContentPrinter] output) to [sb] while preserving intentional
         * inline HTML markup and balanced nested inline tags unless [escapeInlineTagOpeners] is
         * `true`:
         * - Escapes eligible JLS §3.3 `\u` sequences (including across the [sb] boundary) as
         *   `&#92;u`.
         * - When [escapeInlineTagOpeners] is `true`, escapes `{@` (including across the [sb]
         *   boundary) as `&#123;@`, and escapes all `'{'` and `'}'` when [escapeBraces] is also
         *   `true` so neutralizing `{@` never leaves its closing `'}'` unmatched.
         * - When [escapeBraces] is `true` and [escapeInlineTagOpeners] is `false`, escapes only
         *   unmatched `'{'` and `'}'` as `&#123;` and `&#125;` so balanced nested `{@...}` tags
         *   stay intact.
         */
        private fun appendJavadocTextSafe(
            text: String,
            sb: StringBuilder,
            escapeBraces: Boolean,
            escapeInlineTagOpeners: Boolean,
        ) {
            if (text.isEmpty()) return
            escapeLeadingBoundary(text, sb, escapeInlineTagOpeners = escapeInlineTagOpeners)
            val escapeAllBraces = escapeBraces && escapeInlineTagOpeners
            val unmatchedBraces =
                if (escapeBraces && !escapeAllBraces) findUnmatchedBraceIndices(text) else null
            val len = text.length
            for (i in 0 until len) {
                val c = text[i]
                when {
                    escapeAllBraces && c == '{' -> sb.append("&#123;")
                    escapeAllBraces && c == '}' -> sb.append("&#125;")
                    unmatchedBraces != null && unmatchedBraces[i] ->
                        sb.append(if (c == '{') "&#123;" else "&#125;")
                    escapeInlineTagOpeners && c == '{' && i + 1 < len && text[i + 1] == '@' ->
                        sb.append("&#123;")
                    c == '\\' &&
                        i + 1 < len &&
                        text[i + 1] == 'u' &&
                        hasEvenTrailingBackslashes(sb) -> sb.append("&#92;")
                    else -> sb.append(c)
                }
            }
        }

        /**
         * Percent-encode `'{'`, `'}'`, `'*'` before `'/'`, and eligible JLS §3.3 `'\\'` characters
         * before `'u'` anywhere in a `{@link}` / `{@linkplain}` target reference (including
         * unresolved/malformed targets and URI fragments after `"##"`), because `javadoc` does not
         * decode HTML entities inside link targets.
         */
        private fun sanitizeTargetReference(reference: String): String {
            val needsEncoding =
                '{' in reference ||
                    '}' in reference ||
                    "*/" in reference ||
                    containsEligibleUnicodeEscape(reference)
            if (!needsEncoding) return reference
            val len = reference.length
            val sb = StringBuilder(len + 6)
            for (i in 0 until len) {
                val c = reference[i]
                when {
                    c == '{' -> sb.append("%7B")
                    c == '}' -> sb.append("%7D")
                    c == '*' && i + 1 < len && reference[i + 1] == '/' -> sb.append("%2A")
                    c == '\\' &&
                        i + 1 < len &&
                        reference[i + 1] == 'u' &&
                        hasEvenTrailingBackslashes(sb) -> sb.append("%5C")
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
         * Return `true` if [text] (starting at [startIndex]) contains an eligible JLS §3.3 `\u`
         * sequence (a `'\\'` preceded by an even number of contiguous backslashes and immediately
         * followed by `'u'`).
         */
        private fun containsEligibleUnicodeEscape(text: String, startIndex: Int = 0): Boolean {
            var consecutiveBackslashes = 0
            for (i in startIndex until text.length) {
                val c = text[i]
                if (c == '\\') {
                    consecutiveBackslashes++
                } else {
                    if (c == 'u' && consecutiveBackslashes % 2 == 1) return true
                    consecutiveBackslashes = 0
                }
            }
            return false
        }

        /**
         * Return `true` if [sb] ends with an even number of contiguous `'\\'` characters, making a
         * following `'\\'` eligible to start a JLS §3.3 Unicode escape.
         */
        private fun hasEvenTrailingBackslashes(sb: StringBuilder): Boolean {
            var count = 0
            var index = sb.length - 1
            while (index >= 0 && sb[index] == '\\') {
                count++
                index--
            }
            return count % 2 == 0
        }

        /**
         * Return `true` if any continuation line (after `\n` or `\r`) in [text] starts with
         * optional horizontal whitespace (`' '`, `'\t'`, or `'\u000C'`) followed by `@`. Line 0 is
         * not checked because inline tags always emit `{@code ` / `{@literal ` before [text].
         */
        private fun containsLineLeadingAt(text: String): Boolean {
            var i = 0
            val len = text.length
            var atLineStart = false
            while (i < len) {
                val c = text[i]
                if (c == '\n' || c == '\r') {
                    atLineStart = true
                } else if (atLineStart) {
                    if (c == '@') return true
                    if (c != ' ' && c != '\t' && c != '\u000C') atLineStart = false
                }
                i++
            }
            return false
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
