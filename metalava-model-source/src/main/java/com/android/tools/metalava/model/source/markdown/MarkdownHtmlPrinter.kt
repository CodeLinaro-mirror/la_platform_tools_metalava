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
import com.android.tools.metalava.model.source.doc.isAsciiLetter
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
 *   as `"&#42;/"` (and `"* /"` inside raw HTML `<!-- ... -->` comments and other raw-text
 *   constructs), escapes literal `{@` as `"&#123;@"` (and `"{ @"` inside raw-text HTML constructs),
 *   escapes raw `'\r'` as `"&#13;"` in text, code, and attribute content (while raw HTML,
 *   [JavadocText], and preserved `{@code}` / `{@literal}` treat `'\r'` as a line break prefixed
 *   with `" * "`), escapes every eligible JLS §3.3 `\u` sequence as `"&#92;u"` (or `"\\ u"` inside
 *   raw-text HTML constructs, and `"%5C"` in link targets), escapes literal `{` / `}` as `"&#123;"`
 *   / `"&#125;"` inside `{@linkplain ...}` labels and rich inline tags (only unmatched braces in
 *   [JavadocText] / [JavadocContentList] so balanced nested inline tags stay intact, and `"%7B"` /
 *   `"%7D"` in link targets), downgrades `{@code ...}` / `{@literal ...}` containing star-slash,
 *   continuation-line-leading `@`, eligible `\u` escapes, or (when escaping braces) unbalanced
 *   braces, and escapes line-leading `[ \t\u000C]*@` as `"&#64;"`.
 */
internal class MarkdownHtmlPrinter(
    /** The [PrintWriter] to which the rendered comment-safe HTML is written. */
    private val writer: PrintWriter,

    /** Provides containing-class qualification and [DocCommentContext.headingLevelOffset]. */
    private val context: DocCommentContext,

    /** Heading IDs already emitted in the enclosing doc comment (shared for deduplication). */
    private val usedHeadingIds: MutableSet<String> = HashSet(),
) {
    /**
     * Active non-mutating [Text] replacement for the [MarkdownContent] currently being rendered.
     */
    private var activeTextReplacement: MarkdownTextHtmlReplacement? = null

    /** Run [action] with [activeTextReplacement] temporarily set to [replacement]. */
    private inline fun withTextReplacement(
        replacement: MarkdownTextHtmlReplacement?,
        action: () -> Unit,
    ) {
        val previous = activeTextReplacement
        activeTextReplacement = replacement
        try {
            action()
        } finally {
            activeTextReplacement = previous
        }
    }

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
        withTextReplacement(markdown.textHtmlReplacement) {
            renderBlocks(
                container = markdown.document,
                sb = sb,
                tight = false,
                unwrapSingleParagraph = markdown.soleParagraph != null,
            )
        }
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
                appendRawHtmlCommentSafe(block.literal ?: "", sb, escapeBraces = escapeBraces)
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
                val replacement = activeTextReplacement
                if (replacement != null && inline === replacement.target) {
                    appendHtmlEscaped(replacement.prefix, sb, escapeBraces = escapeBraces)
                    appendRawHtmlCommentSafe(replacement.html, sb, escapeBraces = escapeBraces)
                    if (replacement.suffix.isNotEmpty()) {
                        appendHtmlEscaped(replacement.suffix, sb, escapeBraces = escapeBraces)
                    }
                } else {
                    appendHtmlEscaped(inline.literal ?: "", sb, escapeBraces = escapeBraces)
                }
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
                appendRawHtmlCommentSafe(inline.literal ?: "", sb, escapeBraces = escapeBraces)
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
     *   `{@` openers in [JavadocText] so unparsed tags cannot become live.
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
            is MarkdownContent -> {
                if (!content.isEmpty) {
                    withTextReplacement(content.textHtmlReplacement) {
                        renderBlocks(
                            container = content.document,
                            sb = sb,
                            tight = false,
                            unwrapSingleParagraph = content.soleParagraph != null,
                            escapeBraces = escapeBraces,
                        )
                    }
                }
            }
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
            else -> error("Unsupported JavadocContent: ${content::class}")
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

        /** Append plain text extracted from block children of [container] to [sb]. */
        private fun appendBlockPlainText(container: Node, sb: StringBuilder) {
            val baseLen = sb.length
            container.forEachChild { block ->
                appendSeparatedPlainText(sb, baseLen) {
                    when (block) {
                        is Paragraph,
                        is Heading,
                        is GfmTableCell -> appendPlainText(block, sb)
                        is FencedCodeBlock -> sb.append(block.literal ?: "")
                        is IndentedCodeBlock -> sb.append(block.literal ?: "")
                        is HtmlBlock,
                        is ThematicBreak -> Unit
                        else -> appendBlockPlainText(block, sb)
                    }
                }
            }
        }

        /**
         * Invoke [append] to write plain text into [sb], inserting a single separating `' '` when
         * text was already appended after [baseLen] and [append] writes non-empty text, so empty
         * blocks, list items, or table cells never introduce leading, trailing, or double spaces.
         */
        private inline fun appendSeparatedPlainText(
            sb: StringBuilder,
            baseLen: Int,
            append: () -> Unit,
        ) {
            val startLen = sb.length
            val needsSpace = startLen > baseLen && sb[startLen - 1] != ' '
            append()
            if (needsSpace && sb.length > startLen && sb[startLen] != ' ') {
                sb.insert(startLen, ' ')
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

                    override fun visit(markdown: MarkdownContent) {
                        appendBlockPlainText(markdown.document, sb)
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
         * Append raw HTML while neutralizing comment-closing star-slash sequences, `{@` inline-tag
         * openers, and eligible JLS §3.3 `\u` escapes (including across the [sb] boundary).
         *
         * Escaping rules:
         * - Inside raw-text constructs where HTML entities are not decoded (`<!-- ... -->`
         *   comments, `<![CDATA[...]]>`, `<?...?>` processing instructions, `<!...>` declarations,
         *   and non-self-closing `<script>` / `<style>` bodies), breaks star-slash, `{@`, and
         *   eligible `\u` with an inserted space (`"* /"`, `"{ @"`, and `"\\ u"`). Handles
         *   abrupt-closing `<!-->` and `<!--->` comments and ignores `<!--` inside valid open tags
         *   (matched via [matchHtmlOpenOrCloseTag]) and other raw-text constructs.
         * - Outside raw-text constructs, escapes star-slash as `"&#42;/"`, `{@` as `"&#123;@"`, and
         *   eligible `\u` as `"&#92;u"`.
         * - When [escapeBraces] is `true`, also escapes `'{'` and `'}'` as `"&#123;"` and
         *   `"&#125;"` everywhere so raw HTML inside an enclosing `{@...}` inline tag cannot
         *   unbalance its braces.
         */
        internal fun appendRawHtmlCommentSafe(
            html: String,
            sb: StringBuilder,
            escapeBraces: Boolean = false,
        ) {
            escapeLeadingBoundary(html, sb)
            val len = html.length
            var i = 0
            while (i < len) {
                if (html[i] == '<') {
                    if (html.startsWith("<!--", i)) {
                        if (i + 4 < len && html[i + 4] == '>') {
                            sb.append("<!-->")
                            i += 5
                            continue
                        }
                        if (i + 5 < len && html[i + 4] == '-' && html[i + 5] == '>') {
                            sb.append("<!--->")
                            i += 6
                            continue
                        }
                        i =
                            appendDelimitedRawHtmlSegment(
                                html,
                                i,
                                openDelimiter = "<!--",
                                closeDelimiter = "-->",
                                sb = sb,
                                escapeBraces = escapeBraces,
                            )
                        continue
                    }
                    if (html.startsWith("<![CDATA[", i)) {
                        i =
                            appendDelimitedRawHtmlSegment(
                                html,
                                i,
                                openDelimiter = "<![CDATA[",
                                closeDelimiter = "]]>",
                                sb = sb,
                                escapeBraces = escapeBraces,
                            )
                        continue
                    }
                    if (html.startsWith("<?", i)) {
                        i =
                            appendDelimitedRawHtmlSegment(
                                html,
                                i,
                                openDelimiter = "<?",
                                closeDelimiter = "?>",
                                sb = sb,
                                escapeBraces = escapeBraces,
                            )
                        continue
                    }
                    if (html.startsWith("<!", i) && i + 2 < len && isAsciiLetter(html[i + 2])) {
                        i =
                            appendDelimitedRawHtmlSegment(
                                html,
                                i,
                                openDelimiter = "<!",
                                closeDelimiter = ">",
                                sb = sb,
                                escapeBraces = escapeBraces,
                            )
                        continue
                    }
                    val tagMatch = matchHtmlOpenOrCloseTag(html, i, len)
                    if (tagMatch != -1) {
                        val tagEnd = tagMatch ushr 1
                        val isSelfClosing = (tagMatch and 1) != 0
                        appendCommentSafeSegment(
                            html,
                            i,
                            tagEnd,
                            sb,
                            escapeBraces = escapeBraces,
                            useSpaceNeutralization = false,
                        )
                        val rawTextTagName =
                            if (html[i + 1] != '/' && !isSelfClosing) {
                                extractRawTextTagName(html, i + 1, tagEnd)
                            } else {
                                null
                            }
                        if (rawTextTagName != null) {
                            val closeStart =
                                findClosingRawTextTagStart(html, tagEnd, rawTextTagName)
                            val bodyEnd = if (closeStart != -1) closeStart else len
                            appendCommentSafeSegment(
                                html,
                                tagEnd,
                                bodyEnd,
                                sb,
                                escapeBraces = escapeBraces,
                                useSpaceNeutralization = true,
                            )
                            i = bodyEnd
                        } else {
                            i = tagEnd
                        }
                        continue
                    }
                }
                val nextTag = html.indexOf('<', i + 1).let { if (it == -1) len else it }
                appendCommentSafeSegment(
                    html,
                    i,
                    nextTag,
                    sb,
                    escapeBraces = escapeBraces,
                    useSpaceNeutralization = false,
                )
                i = nextTag
            }
        }

        /**
         * Append a raw-text HTML construct starting with [openDelimiter] at [start] through the
         * first [closeDelimiter] (or EOF if unclosed), applying space neutralization to its body,
         * and return the next scan offset.
         */
        private fun appendDelimitedRawHtmlSegment(
            html: String,
            start: Int,
            openDelimiter: String,
            closeDelimiter: String,
            sb: StringBuilder,
            escapeBraces: Boolean,
        ): Int {
            sb.append(openDelimiter)
            val bodyStart = start + openDelimiter.length
            val closeIdx = html.indexOf(closeDelimiter, bodyStart)
            if (closeIdx != -1) {
                appendCommentSafeSegment(
                    html,
                    bodyStart,
                    closeIdx,
                    sb,
                    escapeBraces = escapeBraces,
                    useSpaceNeutralization = true,
                )
                sb.append(closeDelimiter)
                return closeIdx + closeDelimiter.length
            }
            appendCommentSafeSegment(
                html,
                bodyStart,
                html.length,
                sb,
                escapeBraces = escapeBraces,
                useSpaceNeutralization = true,
            )
            return html.length
        }

        /**
         * Append `text[start until endExclusive]` to [sb], neutralizing star-slash, `{@`, eligible
         * JLS §3.3 `\u` escapes, and (when [escapeBraces] is `true`) `'{'` and `'}'`. Uses space
         * neutralization (`"* /"`, `"{ @"`, `"\\ u"`) when [useSpaceNeutralization] is `true`, and
         * numeric HTML character references (`"&#42;/"`, `"&#123;@"`, `"&#92;u"`) otherwise.
         */
        private fun appendCommentSafeSegment(
            text: String,
            start: Int,
            endExclusive: Int,
            sb: StringBuilder,
            escapeBraces: Boolean,
            useSpaceNeutralization: Boolean,
        ) {
            var i = start
            while (i < endExclusive) {
                val c = text[i]
                if (c == '*' && i + 1 < endExclusive && text[i + 1] == '/') {
                    sb.append(if (useSpaceNeutralization) "* /" else "&#42;/")
                    i += 2
                } else if (escapeBraces && (c == '{' || c == '}')) {
                    sb.append(if (c == '{') "&#123;" else "&#125;")
                    i++
                } else if (c == '{' && i + 1 < endExclusive && text[i + 1] == '@') {
                    sb.append(if (useSpaceNeutralization) "{ @" else "&#123;@")
                    i += 2
                } else if (
                    c == '\\' &&
                        i + 1 < endExclusive &&
                        text[i + 1] == 'u' &&
                        hasEvenTrailingBackslashes(sb)
                ) {
                    sb.append(if (useSpaceNeutralization) "\\ u" else "&#92;u")
                    i += 2
                } else {
                    sb.append(c)
                    i++
                }
            }
        }

        /**
         * Return `"script"` or `"style"` if the HTML open tag name starting at [nameStart] within
         * `[nameStart, tagEnd)` matches either raw-text element name case-insensitively, or `null`
         * otherwise.
         */
        private fun extractRawTextTagName(html: String, nameStart: Int, tagEnd: Int): String? {
            var nameEnd = nameStart
            while (nameEnd < tagEnd && isHtmlTagNameChar(html[nameEnd])) {
                nameEnd++
            }
            val nameLen = nameEnd - nameStart
            return when {
                nameLen == 6 && html.regionMatches(nameStart, "script", 0, 6, ignoreCase = true) ->
                    "script"
                nameLen == 5 && html.regionMatches(nameStart, "style", 0, 5, ignoreCase = true) ->
                    "style"
                else -> null
            }
        }

        /**
         * Return the start index of the first closing `</[tagName]>` tag (case-insensitive,
         * allowing optional ASCII whitespace before `>`) at or after [start], or `-1` if none
         * exists.
         */
        private fun findClosingRawTextTagStart(html: String, start: Int, tagName: String): Int {
            val len = html.length
            val nameLen = tagName.length
            var i = start
            while (i < len) {
                val candidate = html.indexOf("</", i)
                if (candidate == -1) return -1
                val afterName = candidate + 2 + nameLen
                if (
                    afterName < len &&
                        html.regionMatches(candidate + 2, tagName, 0, nameLen, ignoreCase = true)
                ) {
                    var p = afterName
                    while (p < len && isMarkdownWhitespace(html[p])) p++
                    if (p < len && html[p] == '>') {
                        return candidate
                    }
                }
                i = candidate + 2
            }
            return -1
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

/**
 * Match a CommonMark §6.6 HTML open tag or closing tag starting at [start] within `[start, limit)`.
 * Returns `(endOffset shl 1) or selfClosingBit`, or `-1` if not matched.
 */
private fun matchHtmlOpenOrCloseTag(
    s: String,
    start: Int,
    limit: Int,
): Int {
    if (start + 2 >= limit || s[start] != '<') return -1
    var pos = start + 1
    if (s[pos] == '/') {
        // Closing tag: `</tagName\s*>`
        pos++
        if (pos >= limit || !isAsciiLetter(s[pos])) return -1
        pos++
        while (pos < limit && isHtmlTagNameChar(s[pos])) pos++
        pos = skipHtmlWs(s, pos, limit)
        return if (pos < limit && s[pos] == '>') (pos + 1) shl 1 else -1
    }

    // Open tag: `<tagName (ws attr)* ws? /?>`
    if (!isAsciiLetter(s[pos])) return -1
    pos++
    while (pos < limit && isHtmlTagNameChar(s[pos])) pos++

    while (pos < limit) {
        val wsStart = pos
        pos = skipHtmlWs(s, pos, limit)
        val hadWs = pos > wsStart
        if (pos >= limit) return -1

        if (s[pos] == '>') return (pos + 1) shl 1
        if (s[pos] == '/' && pos + 1 < limit && s[pos + 1] == '>') return ((pos + 2) shl 1) or 1
        if (!hadWs) return -1

        // Attribute name: `[A-Za-z_:][A-Za-z0-9_.:-]*`
        if (!isHtmlAttrStart(s[pos])) return -1
        pos++
        while (pos < limit && isHtmlAttrChar(s[pos])) pos++

        // Optional `= value`
        val beforeEq = pos
        val afterAttrWs = skipHtmlWs(s, pos, limit)
        if (afterAttrWs < limit && s[afterAttrWs] == '=') {
            pos = skipHtmlWs(s, afterAttrWs + 1, limit)
            if (pos >= limit) return -1
            when (val q = s[pos]) {
                '\'',
                '"' -> {
                    pos++
                    while (pos < limit && s[pos] != q) {
                        pos++
                    }
                    if (pos >= limit) return -1
                    pos++ // closing quote
                }
                else -> {
                    val valStart = pos
                    while (pos < limit) {
                        val vc = s[pos]
                        if (
                            vc <= ' ' ||
                                vc == '"' ||
                                vc == '\'' ||
                                vc == '=' ||
                                vc == '<' ||
                                vc == '>' ||
                                vc == '`'
                        ) {
                            break
                        }
                        pos++
                    }
                    if (pos == valStart) return -1
                }
            }
        } else {
            pos = beforeEq
        }
    }
    return -1
}

/** Return `true` if [c] can start a CommonMark §6.6 HTML attribute name (`[A-Za-z_:]`). */
private fun isHtmlAttrStart(c: Char): Boolean = isAsciiLetter(c) || c == '_' || c == ':'

/** Return `true` if [c] can continue a CommonMark §6.6 HTML attribute name (`[A-Za-z0-9_.:-]`). */
private fun isHtmlAttrChar(c: Char): Boolean =
    isHtmlAttrStart(c) || c in '0'..'9' || c == '.' || c == '-'

/** Skip ASCII spaces/tabs and at most one line ending (`\r\n`, `\n`, or `\r`). */
private fun skipHtmlWs(s: String, start: Int, limit: Int): Int {
    var pos = start
    var seenNewline = false
    while (pos < limit) {
        val c = s[pos]
        if (isAsciiSpaceOrTab(c)) {
            pos++
        } else if (!seenNewline && (c == '\n' || c == '\r')) {
            seenNewline = true
            pos += if (c == '\r' && pos + 1 < limit && s[pos + 1] == '\n') 2 else 1
        } else {
            break
        }
    }
    return pos
}
