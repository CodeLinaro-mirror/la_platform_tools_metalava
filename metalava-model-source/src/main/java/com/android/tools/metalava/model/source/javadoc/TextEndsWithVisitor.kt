/*
 * Copyright (C) 2025 The Android Open Source Project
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

import com.android.tools.metalava.model.source.doc.TagTypes
import com.android.tools.metalava.model.source.markdown.CodeReferenceNode
import com.android.tools.metalava.model.source.markdown.JavadocInlineTagNode
import com.android.tools.metalava.model.source.markdown.MarkdownContent
import com.android.tools.metalava.model.source.markdown.ReferenceLinkForm
import org.commonmark.node.Code
import org.commonmark.node.Emphasis
import org.commonmark.node.Link
import org.commonmark.node.Node
import org.commonmark.node.StrongEmphasis
import org.commonmark.node.Text

internal class TextEndsWithVisitor(private val predicate: (String) -> Boolean) :
    JavadocContentPredicate {
    override fun visit(list: JavadocContentList) = list.contents.last().accept(this)

    override fun visit(inlineTag: JavadocInlineTag) = false

    override fun visit(text: JavadocText) = predicate(text.contents)

    override fun visit(markdown: MarkdownContent): Boolean {
        // Multi-block or non-paragraph Markdown ends with a block-level closing tag (e.g. `</p>`,
        // `</ul>`, `</code></pre>`, `</table>`) and must never have trailing punctuation appended.
        val paragraph = markdown.soleParagraph ?: return false
        return matchesLastInline(paragraph.lastChild)
    }

    /** Return `true` if the trailing text of [inline] satisfies [predicate]. */
    private fun matchesLastInline(inline: Node?): Boolean =
        when (inline) {
            null -> false
            is Text -> predicate(inline.literal ?: "")
            is Emphasis,
            is StrongEmphasis,
            is Link -> matchesLastInline(inline.lastChild)
            is Code -> predicate("")
            is CodeReferenceNode ->
                if (inline.form == ReferenceLinkForm.FULL) {
                    matchesLastInline(inline.lastChild)
                } else {
                    predicate("")
                }
            is JavadocInlineTagNode ->
                if (inline.inlineTag.tagType == TagTypes.INHERIT_DOC) {
                    predicate("{@inheritDoc}")
                } else {
                    visit(inline.inlineTag)
                }
            else -> false
        }
}
