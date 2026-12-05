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
import com.android.tools.metalava.model.source.markdown.GfmTableBlock.TableAlignment
import java.io.PrintWriter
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
 */
internal class MarkdownHtmlPrinter(
    /** The [PrintWriter] to which the rendered HTML is written. */
    private val writer: PrintWriter,

    /** Provides containing-class qualification and [DocCommentContext.headingLevelOffset]. */
    private val context: DocCommentContext,

    /** Heading IDs already emitted in the enclosing doc comment (shared for deduplication). */
    private val usedHeadingIds: MutableSet<String> = HashSet(),
) {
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
            )
        }
    }

    /** Render a single [block] into [sb]. */
    private fun renderBlock(
        block: Node,
        sb: StringBuilder,
        tight: Boolean,
        unwrapSingleParagraph: Boolean,
    ) {
        when (block) {
            is Paragraph -> {
                if (tight || unwrapSingleParagraph) {
                    renderInlines(block, sb)
                } else {
                    sb.append("<p>")
                    renderInlines(block, sb)
                    sb.append("</p>")
                }
            }
            is Heading -> {
                val htmlLevel = (block.level + context.headingLevelOffset).coerceIn(1, 6)
                val headingId = allocateHeadingId(block)
                sb.append("<h").append(htmlLevel)
                if (headingId != null) {
                    sb.append(" id=\"")
                    appendHtmlEscaped(headingId, sb)
                    sb.append('"')
                }
                sb.append('>')
                renderInlines(block, sb)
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
                    )
                    sb.append('\n')
                }
                sb.append("</blockquote>")
            }
            is BulletList -> {
                sb.append("<ul>\n")
                block.forEachChild { item ->
                    if (item is ListItem) {
                        renderListItem(item, block.isTight, sb)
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
                        renderListItem(item, block.isTight, sb)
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
                    appendHtmlEscaped(language, sb)
                    sb.append('"')
                }
                sb.append('>')
                appendHtmlEscaped(block.literal ?: "", sb)
                sb.append("</code></pre>")
            }
            is IndentedCodeBlock -> {
                sb.append("<pre><code>")
                appendHtmlEscaped(block.literal ?: "", sb)
                sb.append("</code></pre>")
            }
            is HtmlBlock -> {
                sb.append(block.literal ?: "")
            }
            is ThematicBreak -> {
                sb.append("<hr />")
            }
            is GfmTableBlock -> {
                renderTable(block, sb)
            }
        }
    }

    /** Render a single list [item] into [sb]. */
    private fun renderListItem(
        item: ListItem,
        tight: Boolean,
        sb: StringBuilder,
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
            )
            sb.append("\n</li>")
        }
    }

    /** Render a GFM pipe [table] into [sb]. */
    private fun renderTable(
        table: GfmTableBlock,
        sb: StringBuilder,
    ) {
        val headerRow = table.firstChild as? GfmTableRow ?: return
        sb.append("<table>\n<thead>\n")
        renderTableRow(headerRow, "th", table.alignments, sb)
        sb.append("</thead>")
        var bodyRow = headerRow.next
        if (bodyRow != null) {
            sb.append("\n<tbody>\n")
            while (bodyRow != null) {
                if (bodyRow is GfmTableRow) {
                    renderTableRow(bodyRow, "td", table.alignments, sb)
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
    ) {
        sb.append("<tr>\n")
        var col = 0
        row.forEachChild { cell ->
            sb.append('<').append(cellTag)
            appendTableAlignAttr(alignments.getOrElse(col) { TableAlignment.NONE }, sb)
            sb.append('>')
            renderInlines(cell, sb)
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
    ) {
        container.forEachChild { inline -> renderInline(inline, sb) }
    }

    /** Render a single [inline] node into [sb]. */
    private fun renderInline(
        inline: Node,
        sb: StringBuilder,
    ) {
        when (inline) {
            is Text -> {
                appendHtmlEscaped(inline.literal ?: "", sb)
            }
            is Code -> {
                sb.append("<code>")
                appendHtmlEscaped(inline.literal ?: "", sb)
                sb.append("</code>")
            }
            is Emphasis -> {
                sb.append("<em>")
                renderInlines(inline, sb)
                sb.append("</em>")
            }
            is StrongEmphasis -> {
                sb.append("<strong>")
                renderInlines(inline, sb)
                sb.append("</strong>")
            }
            is Link -> {
                sb.append("<a href=\"")
                appendHtmlEscaped(percentEncodeUrl(inline.destination ?: ""), sb)
                sb.append('"')
                if (inline.title != null) {
                    sb.append(" title=\"")
                    appendHtmlEscaped(inline.title, sb)
                    sb.append('"')
                }
                sb.append('>')
                renderInlines(inline, sb)
                sb.append("</a>")
            }
            is Image -> {
                sb.append("<img src=\"")
                appendHtmlEscaped(percentEncodeUrl(inline.destination ?: ""), sb)
                sb.append("\" alt=\"")
                appendHtmlEscaped(extractPlainText(inline), sb)
                sb.append('"')
                if (inline.title != null) {
                    sb.append(" title=\"")
                    appendHtmlEscaped(inline.title, sb)
                    sb.append('"')
                }
                sb.append(" />")
            }
            is HtmlInline -> {
                sb.append(inline.literal ?: "")
            }
            is SoftLineBreak -> {
                sb.append('\n')
            }
            is HardLineBreak -> {
                sb.append("<br />\n")
            }
            // Javadoc inline tags and JEP 467 code reference links are rendered in follow-up
            // commits.
            is CodeReferenceNode,
            is JavadocInlineTagNode -> Unit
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
                    is HtmlInline,
                    is CodeReferenceNode,
                    is JavadocInlineTagNode -> Unit
                    else -> appendPlainText(inline, sb)
                }
            }
        }

        /** HTML-escape `&`, `<`, `>`, and `"` per CommonMark 0.30. */
        internal fun appendHtmlEscaped(text: String, sb: StringBuilder) {
            for (c in text) {
                when (c) {
                    '&' -> sb.append("&amp;")
                    '<' -> sb.append("&lt;")
                    '>' -> sb.append("&gt;")
                    '"' -> sb.append("&quot;")
                    else -> sb.append(c)
                }
            }
        }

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
