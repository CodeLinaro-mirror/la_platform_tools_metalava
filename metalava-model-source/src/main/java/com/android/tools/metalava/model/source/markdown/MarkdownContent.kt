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

import com.android.tools.metalava.model.source.doc.LabeledRefTagData
import com.android.tools.metalava.model.source.javadoc.FlagStateSpan
import com.android.tools.metalava.model.source.javadoc.JavadocContent
import com.android.tools.metalava.model.source.javadoc.JavadocContentVisitor
import com.android.tools.metalava.model.source.javadoc.JavadocInlineTag
import org.commonmark.node.CustomNode
import org.commonmark.node.Document
import org.commonmark.node.Node
import org.commonmark.node.Paragraph
import org.commonmark.node.SourceSpan
import org.commonmark.node.Text

/** A targeted verbatim replacement over [MarkdownContent.expandedSource] for `PRESERVE` mode. */
internal data class MarkdownSourcePatch(
    /** Inclusive character range to replace in the target `expandedSource`. */
    val range: IntRange,

    /** Verbatim Markdown text substituted for [range] in `PRESERVE` mode. */
    val replacement: String,
)

/**
 * Non-mutating HTML-rendering replacement for a single [Text] node (matched by identity) so
 * rewriters such as `JavaSummaryTruncationWorkaround` can share the underlying [Document].
 */
internal data class MarkdownTextHtmlReplacement(
    /**
     * Exact [Text] node instance within [MarkdownContent.document] to replace when printing HTML.
     */
    val target: Text,

    /** Plain-text prefix emitted HTML-escaped before [html]. */
    val prefix: String,

    /** Raw HTML snippet inserted between [prefix] and [suffix] (e.g. `"&nbsp;"`). */
    val html: String,

    /** Plain-text suffix emitted HTML-escaped after [html]. */
    val suffix: String,
)

/**
 * Parsed JEP 467 Markdown documentation section wrapping a normalized `org.commonmark` [Document].
 *
 * The wrapped [document] is treated as read-only once returned by [CommonMarkParser]: link
 * reference definitions have been unlinked, synthetic blank-line sentinel characters stripped,
 * adjacent `Text` siblings coalesced, and `SourceSpan` ranges translated to [expandedSource]
 * coordinates. Holds only value data and
 * [com.android.tools.metalava.model.source.doc.ResolvedReference] instances (never live
 * [com.android.tools.metalava.model.Item] references) so duplication and codebase snapshotting
 * remain safe.
 */
internal class MarkdownContent(
    /** Normalized CommonMark + GFM + JEP 467 AST parsed from [expandedSource]. */
    val document: Document,

    /** Post-`{@if}` expanded Markdown text (used for lossless span-patching in `PRESERVE` mode). */
    val expandedSource: String,

    /** Conditional [FlagStateSpan] intervals preserved from `{@if}` expansion. */
    val flagStateSpans: List<FlagStateSpan> = emptyList(),

    /** Optional targeted source patches applied for `PRESERVE` output. */
    val sourcePatches: List<MarkdownSourcePatch> = emptyList(),

    /**
     * `true` when this instance wraps the body of a rich Javadoc inline tag (such as `{@summary}`),
     * whose AST nodes retain enclosing-document `expandedSource` coordinates.
     */
    val isNestedInlineContent: Boolean = false,

    /** Optional non-mutating replacement applied to a single [Text] node during HTML rendering. */
    val textHtmlReplacement: MarkdownTextHtmlReplacement? = null,
) : JavadocContent {
    override fun <R> accept(visitor: JavadocContentVisitor<R>): R = visitor.visit(this)

    /** `true` when [document] contains no rendered blocks. */
    val isEmpty: Boolean
        get() = document.firstChild == null

    /** The sole top-level [Paragraph] in [document], or `null` otherwise. */
    val soleParagraph: Paragraph?
        get() = (document.firstChild as? Paragraph)?.takeIf { it.next == null }

    override fun toString(): String = "MarkdownContent(expandedSource=$expandedSource)"
}

/** Custom CommonMark [CustomNode] holding a parsed native Javadoc inline tag (`{@tag ...}`). */
internal class JavadocInlineTagNode(
    /** Parsed Javadoc inline tag payload (text-only, reference-bearing, or rich Markdown). */
    val inlineTag: JavadocInlineTag,

    /** Exact inclusive `expandedSource` range of the full `{@tag ...}` construct. */
    val tagSourceRange: IntRange,

    /**
     * Exact inclusive `expandedSource` range of the target reference for tags carrying
     * [LabeledRefTagData], or `null` otherwise.
     */
    val referenceSourceRange: IntRange?,
) : CustomNode()

/**
 * Custom CommonMark [CustomNode] holding a resolved JEP 467 program-element reference link
 * (`[List]`, `[List][]`, `[a *list*][List]`).
 *
 * For [ReferenceLinkForm.FULL], the parsed label inlines are attached directly as child nodes; for
 * [ReferenceLinkForm.SHORTCUT] and [ReferenceLinkForm.COLLAPSED], this node has no children.
 */
internal class CodeReferenceNode(
    /** Parsed and resolved target reference metadata for the linked program element. */
    val tagData: LabeledRefTagData,

    /** Syntactic form distinguishing `{@link}` from `{@linkplain}` rendering semantics. */
    val form: ReferenceLinkForm,

    /** Raw inclusive range of `[label]` in `expandedSource` for [ReferenceLinkForm.FULL]. */
    val labelSourceRange: IntRange?,
) : CustomNode()

/** Syntactic form of a JEP 467 program-element reference link. */
internal enum class ReferenceLinkForm {
    /** Shortcut reference link: `[Ref]` (`{@link}` semantics). */
    SHORTCUT,

    /** Collapsed reference link: `[Ref][]` (`{@link}` semantics). */
    COLLAPSED,

    /** Full reference link with custom label: `[label][Ref]` (`{@linkplain}` semantics). */
    FULL,
}

/** Iterate over direct children of this [Node] safely even if [action] unlinks the current node. */
internal inline fun Node.forEachChild(action: (Node) -> Unit) {
    var child = firstChild
    while (child != null) {
        val next = child.next
        action(child)
        child = next
    }
}

/** Return the inclusive `expandedSource` range stored on this normalized [Node]. */
internal fun Node.expandedSourceRange(): IntRange {
    val span = sourceSpans.firstOrNull() ?: return IntRange.EMPTY
    return if (span.length <= 0) {
        IntRange.EMPTY
    } else {
        span.inputIndex..(span.inputIndex + span.length - 1)
    }
}

/** Replace this [Node]'s source spans with a single span encoding inclusive [range]. */
internal fun Node.setExpandedSourceRange(range: IntRange) {
    if (range.isEmpty() || range.first < 0) {
        sourceSpans = emptyList()
    } else {
        sourceSpans = listOf(SourceSpan.of(0, 0, range.first, range.last - range.first + 1))
    }
}
