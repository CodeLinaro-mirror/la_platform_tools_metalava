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

package com.android.tools.metalava.model.source.doc

import com.android.tools.metalava.model.source.javadoc.JavadocContent
import com.android.tools.metalava.model.source.javadoc.JavadocContentList
import com.android.tools.metalava.model.source.javadoc.JavadocContentRewriter
import com.android.tools.metalava.model.source.javadoc.JavadocInlineTag
import com.android.tools.metalava.model.source.javadoc.JavadocText
import com.android.tools.metalava.model.source.markdown.CodeReferenceNode
import com.android.tools.metalava.model.source.markdown.JavadocInlineTagNode
import com.android.tools.metalava.model.source.markdown.MarkdownContent
import com.android.tools.metalava.model.source.markdown.MarkdownSourcePatch
import com.android.tools.metalava.model.source.markdown.MarkdownTextHtmlReplacement
import com.android.tools.metalava.model.source.markdown.expandedSourceRange
import kotlin.text.indexOf
import kotlin.text.regionMatches
import kotlin.text.substring
import org.commonmark.node.Code
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.HardLineBreak
import org.commonmark.node.HtmlBlock
import org.commonmark.node.HtmlInline
import org.commonmark.node.Image
import org.commonmark.node.IndentedCodeBlock
import org.commonmark.node.Link
import org.commonmark.node.Node
import org.commonmark.node.SoftLineBreak
import org.commonmark.node.Text
import org.commonmark.node.ThematicBreak

/**
 * Work around javadoc cutting off the summary line after "e.g. " by replacing the ` ` with
 * `&nbsp;`.
 */
internal class JavaSummaryTruncationWorkaround private constructor() : JavadocContentRewriter {

    /** Rewrite [content] to apply the workaround, if needed. */
    override fun rewrite(content: JavadocContent?) =
        // Apply this to the content, if it returns `null` then it means that the content is
        // unchanged so return the original content.
        content?.accept(this) ?: content

    override fun visit(list: JavadocContentList): JavadocContent? {
        val contents = list.contents
        for ((index, content) in contents.withIndex()) {
            // Visit the content. If it returns `null` then it means that the workaround was not
            // needed so return immediately.
            val rewritten = content.accept(this) ?: return null

            // If the content was rewritten then the workaround was applied so create a new
            // [JavadocContentList] with the rewritten content in place of the original content and
            // then return.
            if (rewritten !== content) {
                val newContents = contents.toMutableList()
                newContents[index] = rewritten
                return JavadocContentList(newContents)
            }
        }

        // No changes were made and no `.` was found at all so return the original unchanged.
        return list
    }

    override fun visit(text: JavadocText): JavadocContent? {
        var contents = text.contents

        val firstDot = contents.indexOf(".")
        return when {
            firstDot == -1 ->
                // No `.` was found so return [text] to indicate that it should continue looking.
                text
            firstDot > 0 && contents.regionMatches(firstDot - 1, "e.g. ", 0, 5, false) -> {
                // A '.' was found which did require fixing up so fix it and return the modified
                // [JavadocText] to indicate the that the work was done and a change was made.
                JavadocText(
                    contents.substring(0, firstDot) + ".g.&nbsp;" + contents.substring(firstDot + 4)
                )
            }
            else -> {
                // A `.` was found but did not require fixing up so return null to indicate that the
                // work is done but not change was needed.
                null
            }
        }
    }

    override fun visit(inlineTag: JavadocInlineTag) =
        // No changes were made and no `.` was found at all so return the original unchanged.
        inlineTag

    override fun visit(markdown: MarkdownContent): JavadocContent? {
        val target = findFirstDotText(markdown.document) ?: return markdown
        if (markdown.textHtmlReplacement?.target === target) return null
        val literal = target.literal ?: return markdown
        val firstDot = literal.indexOf('.')
        if (firstDot <= 0 || !literal.regionMatches(firstDot - 1, "e.g. ", 0, 5)) {
            return null
        }

        // Insert literal `&nbsp;` via a non-mutating replacement record so HTML escaping does not
        // turn `&nbsp;` into `&amp;nbsp;` and the wrapped `Document` remains safely shareable.
        val replacement =
            MarkdownTextHtmlReplacement(
                target = target,
                prefix = literal.substring(0, firstDot + 3),
                html = "&nbsp;",
                suffix = literal.substring(firstDot + 4),
            )
        val range = target.expandedSourceRange()
        val sourcePatch =
            if (
                !markdown.isNestedInlineContent &&
                    !range.isEmpty() &&
                    range.first >= 0 &&
                    range.last < markdown.expandedSource.length
            ) {
                val patchStart =
                    findLiteralEgPatchStart(
                        expandedSource = markdown.expandedSource,
                        sourceStart = range.first,
                        sourceEndInclusive = range.last,
                        literal = literal,
                        firstDot = firstDot,
                    )
                if (patchStart != -1) {
                    MarkdownSourcePatch(patchStart..(patchStart + 4), "e.g.&nbsp;")
                } else {
                    null
                }
            } else {
                null
            }
        return MarkdownContent(
            document = markdown.document,
            expandedSource = markdown.expandedSource,
            flagStateSpans = markdown.flagStateSpans,
            sourcePatches =
                if (sourcePatch != null) markdown.sourcePatches + sourcePatch
                else markdown.sourcePatches,
            isNestedInlineContent = markdown.isNestedInlineContent,
            textHtmlReplacement = replacement,
        )
    }

    /**
     * Find the first prose [Text] node containing `'.'` beneath [container], skipping code, raw
     * HTML, thematic breaks, images, autolinks, inline tags, and code-reference links.
     */
    private fun findFirstDotText(container: Node): Text? {
        var child = container.firstChild
        while (child != null) {
            val found =
                when (child) {
                    is Text -> if ((child.literal ?: "").indexOf('.') != -1) child else null
                    is Link -> {
                        val firstLiteral =
                            (child.firstChild as? Text)?.takeIf { it.next == null }?.literal
                        val isAutolink =
                            firstLiteral != null &&
                                (firstLiteral == child.destination ||
                                    child.destination == "mailto:$firstLiteral")
                        if (isAutolink) null else findFirstDotText(child)
                    }
                    is FencedCodeBlock,
                    is IndentedCodeBlock,
                    is HtmlBlock,
                    is ThematicBreak,
                    is Code,
                    is Image,
                    is HtmlInline,
                    is SoftLineBreak,
                    is HardLineBreak,
                    is JavadocInlineTagNode,
                    is CodeReferenceNode -> null
                    else -> findFirstDotText(child)
                }
            if (found != null) return found
            child = child.next
        }
        return null
    }

    /**
     * Find the start offset in [expandedSource] (within `[sourceStart, sourceEndInclusive]`) of the
     * literal `"e.g. "` matching [literal] at `firstDot - 1`, or `-1` if that occurrence used a
     * backslash escape or HTML entity (so `PRESERVE` mode must not patch a later `"e.g. "`).
     */
    private fun findLiteralEgPatchStart(
        expandedSource: String,
        sourceStart: Int,
        sourceEndInclusive: Int,
        literal: String,
        firstDot: Int,
    ): Int {
        // Fast path: the prefix through `"e.g. "` appears verbatim in `expandedSource`.
        if (
            sourceStart + firstDot + 3 <= sourceEndInclusive &&
                expandedSource.regionMatches(sourceStart, literal, 0, firstDot + 4)
        ) {
            return sourceStart + firstDot - 1
        }
        val patchStart = expandedSource.indexOf("e.g. ", sourceStart)
        if (patchStart == -1 || patchStart + 4 > sourceEndInclusive) return -1

        // Verify that no literal, backslash-escaped, or entity-decoded `.` precedes `patchStart`,
        // since `firstDot` is the first `.` in `literal`.
        var i = sourceStart
        while (i < patchStart) {
            val c = expandedSource[i]
            if (c == '.') return -1
            if (c == '\\' && i + 1 < patchStart) {
                if (expandedSource[i + 1] == '.') return -1
                i += 2
                continue
            }
            if (c == '&' && isPeriodHtmlEntityAt(expandedSource, i, patchStart)) {
                return -1
            }
            i++
        }
        return patchStart
    }

    /**
     * Return `true` if [text] at [start] (bounded by [limit]) is a CommonMark §2.5 HTML entity or
     * numeric character reference that decodes to `'.'` (`&period;`, decimal `&#46;` with up to 7
     * digits, or hex `&#x2e;` / `&#X2E;` with up to 6 hex digits).
     */
    private fun isPeriodHtmlEntityAt(text: String, start: Int, limit: Int): Boolean {
        if (start + 3 >= limit || text[start] != '&') return false
        if (start + 8 <= limit && text.regionMatches(start, "&period;", 0, 8)) return true
        if (text[start + 1] != '#') return false
        val isHex = text[start + 2] == 'x' || text[start + 2] == 'X'
        val digitsStart = if (isHex) start + 3 else start + 2
        val maxDigits = if (isHex) 6 else 7
        var p = digitsStart
        var value = 0
        while (p < limit && p - digitsStart < maxDigits) {
            val ch = text[p]
            val digit =
                when {
                    ch in '0'..'9' -> ch - '0'
                    isHex && ch in 'a'..'f' -> ch - 'a' + 10
                    isHex && ch in 'A'..'F' -> ch - 'A' + 10
                    else -> break
                }
            value = value * (if (isHex) 16 else 10) + digit
            p++
        }
        return p > digitsStart && p < limit && text[p] == ';' && value == '.'.code
    }

    companion object {
        val INSTANCE = JavaSummaryTruncationWorkaround()
    }
}
