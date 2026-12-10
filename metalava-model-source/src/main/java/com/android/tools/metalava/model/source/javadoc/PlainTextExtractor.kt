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

package com.android.tools.metalava.model.source.javadoc

import com.android.tools.metalava.model.doc.DocContent
import com.android.tools.metalava.model.source.doc.BlockTagSection
import com.android.tools.metalava.model.source.doc.DocCommentVisitor
import com.android.tools.metalava.model.source.markdown.CodeReferenceNode
import com.android.tools.metalava.model.source.markdown.GfmTableCell
import com.android.tools.metalava.model.source.markdown.JavadocInlineTagNode
import com.android.tools.metalava.model.source.markdown.MarkdownContent
import com.android.tools.metalava.model.source.markdown.forEachChild
import org.commonmark.node.Code
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.HardLineBreak
import org.commonmark.node.Heading
import org.commonmark.node.HtmlBlock
import org.commonmark.node.HtmlInline
import org.commonmark.node.IndentedCodeBlock
import org.commonmark.node.Node
import org.commonmark.node.Paragraph
import org.commonmark.node.SoftLineBreak
import org.commonmark.node.Text
import org.commonmark.node.ThematicBreak

/**
 * A visitor that extracts only the plain text contents from Javadoc content, completely ignoring
 * inline tags (like `{@code ...}`, `{@link ...}`) and block tag data.
 */
internal class PlainTextExtractor : DocCommentVisitor<Unit> {

    private val builder = StringBuilder()

    fun getResult(): String = builder.toString()

    override fun visit(list: JavadocContentList) {
        list.visitContents(this)
    }

    override fun visit(inlineTag: JavadocInlineTag) {
        // Completely ignore inline tags
    }

    override fun visit(text: JavadocText) {
        builder.append(text.contents)
    }

    override fun visit(markdown: MarkdownContent) {
        appendNode(markdown.document)
    }

    /**
     * Append plain text from [node] to [builder], separating paragraphs and headings with `'\n'`
     * and table cells with `' '`, while skipping code, inline tags, code-reference links, raw HTML,
     * and thematic breaks.
     */
    private fun appendNode(node: Node) {
        when (node) {
            is Paragraph,
            is Heading -> {
                if (builder.isNotEmpty() && builder[builder.lastIndex] != '\n') {
                    builder.append('\n')
                }
                node.forEachChild { appendNode(it) }
            }
            is GfmTableCell -> {
                if (
                    builder.isNotEmpty() &&
                        builder[builder.lastIndex] != ' ' &&
                        builder[builder.lastIndex] != '\n'
                ) {
                    builder.append(' ')
                }
                node.forEachChild { appendNode(it) }
            }
            is Text -> builder.append(node.literal ?: "")
            is SoftLineBreak,
            is HardLineBreak -> builder.append(' ')
            is FencedCodeBlock,
            is IndentedCodeBlock,
            is HtmlBlock,
            is ThematicBreak,
            is Code,
            is JavadocInlineTagNode,
            is CodeReferenceNode,
            is HtmlInline -> Unit
            else -> node.forEachChild { appendNode(it) }
        }
    }

    override fun visit(blockTagSection: BlockTagSection) {
        // Completely ignore block tag sections
    }
}

/**
 * Returns the Javadoc content as a single plain-text string, with all inline/block tags removed.
 * The returned string is trimmed.
 */
fun DocContent.asPlainText(): String {
    val javadocContent = this as? JavadocContent ?: return ""
    val extractor = PlainTextExtractor()
    javadocContent.accept(extractor)
    return extractor.getResult().trim()
}
