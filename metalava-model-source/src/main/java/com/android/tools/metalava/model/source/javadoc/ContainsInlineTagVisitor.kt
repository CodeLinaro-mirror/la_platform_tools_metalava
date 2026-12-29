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

import com.android.tools.metalava.model.source.doc.BlockTagSection
import com.android.tools.metalava.model.source.doc.DocComment
import com.android.tools.metalava.model.source.doc.DocCommentPredicate
import com.android.tools.metalava.model.source.markdown.JavadocInlineTagNode
import com.android.tools.metalava.model.source.markdown.MarkdownContent
import org.commonmark.node.Node

/**
 * A [DocCommentPredicate] that will search [DocComment] for any [JavadocInlineTag] with the name
 * [tagTypeName].
 */
internal class ContainsInlineTagVisitor(private val tagTypeName: String) : DocCommentPredicate {
    override fun visit(list: JavadocContentList) = list.contents.any { it.accept(this) }

    override fun visit(inlineTag: JavadocInlineTag) =
        inlineTag.tagType.name == tagTypeName || inlineTag.content?.accept(this) == true

    override fun visit(text: JavadocText) = false

    override fun visit(markdown: MarkdownContent) = nodeContains(markdown.document)

    override fun visit(blockTagSection: BlockTagSection) =
        blockTagSection.description?.accept(this) == true

    /** Return `true` if [node] or any descendant is an inline tag named [tagTypeName]. */
    private fun nodeContains(node: Node): Boolean {
        if (node is JavadocInlineTagNode) return visit(node.inlineTag)
        var child = node.firstChild
        while (child != null) {
            if (nodeContains(child)) return true
            child = child.next
        }
        return false
    }
}
