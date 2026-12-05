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
import com.android.tools.metalava.model.source.doc.LabeledRefTagData
import com.android.tools.metalava.model.source.javadoc.JavadocInlineTag
import com.android.tools.metalava.model.source.javadoc.JavadocText
import java.io.PrintWriter
import org.commonmark.node.Node

/**
 * Prints JEP 467 `///` Markdown documentation comments in
 * [com.android.tools.metalava.model.doc.DocCommentOutputFormat.PRESERVE] mode.
 *
 * Performs lossless span-patching over [MarkdownContent.expandedSource] so author formatting
 * (headings, code fences, tables, emphasis, indentation, line wrapping) is preserved verbatim while
 * JEP 467 code reference links, native `{@...}` inline tags, and AST rewriter patches (such as
 * `JavaSummaryTruncationWorkaround`) are updated in place.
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
    fun renderMarkdown(markdown: MarkdownContent): String {
        val source = markdown.expandedSource
        if (source.isEmpty()) return ""

        val patches = ArrayList<MarkdownSourcePatch>()
        patches.addAll(markdown.sourcePatches)
        collectNodePatches(markdown.document, source, patches)
        if (patches.isEmpty()) return source

        // Sort by start offset ascending, preferring the wider span first so nested inner patches
        // inside a replaced outer span are skipped.
        patches.sortWith(
            compareBy<MarkdownSourcePatch> { it.range.first }.thenByDescending { it.range.last }
        )

        val sb = StringBuilder(source.length)
        var cursor = 0
        for (patch in patches) {
            if (patch.range.isEmpty()) continue
            if (patch.range.first < 0 || patch.range.last >= source.length) continue
            val start = patch.range.first
            val endExclusive = patch.range.last + 1
            if (start < cursor) continue
            sb.append(source, cursor, start)
            sb.append(patch.replacement)
            cursor = endExclusive
        }
        if (cursor < source.length) {
            sb.append(source, cursor, source.length)
        }
        return sb.toString()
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
                    if (tagData == null) {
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
                val labelText = (inlineTag.content as? JavadocText)?.contents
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
            val labelText = (inlineTag.content as? JavadocText)?.contents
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

        sb.append("{@").append(tagType.name)
        val content = inlineTag.content
        if (content is JavadocText && content.contents.isNotEmpty()) {
            if (!content.contents.startsWith('\n')) sb.append(' ')
            sb.append(escapeTablePipesIfNeeded(content.contents, inTableCell))
        }
        sb.append('}')
        return sb.toString()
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
    }
}
