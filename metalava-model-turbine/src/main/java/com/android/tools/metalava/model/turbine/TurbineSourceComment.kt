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

package com.android.tools.metalava.model.turbine

import com.android.tools.metalava.model.SelectableItem
import com.android.tools.metalava.model.SourcePosition
import com.android.tools.metalava.model.source.LazySourceComment
import com.android.tools.metalava.model.source.doc.DocCommentFormat
import com.android.tools.metalava.reporter.FileLocation
import com.google.turbine.model.TurbineJavadoc

/** A Turbine implementation of [LazySourceComment]. */
internal class TurbineSourceComment(
    private val item: SelectableItem,
    private val turbineJavadoc: TurbineJavadoc,

    /**
     * Whether Java 23+ JEP 467 `///` Markdown doc comments are recognized; when `false`, they are
     * treated as empty Javadoc comments.
     */
    private val allowMarkdownComments: Boolean,
) : LazySourceComment() {

    /** Whether [turbineJavadoc] is a `///` Markdown comment ignored because Java < 23. */
    private val isIgnoredMarkdown: Boolean
        get() = !allowMarkdownComments && turbineJavadoc.kind() == TurbineJavadoc.Kind.MARKDOWN

    override fun obtainFormat(): DocCommentFormat =
        if (allowMarkdownComments && turbineJavadoc.kind() == TurbineJavadoc.Kind.MARKDOWN) {
            DocCommentFormat.MARKDOWN
        } else {
            DocCommentFormat.JAVADOC
        }

    override fun obtainFileLocation(): FileLocation {
        if (isIgnoredMarkdown) return FileLocation.UNKNOWN
        val sourceFile = item.sourceFile ?: return FileLocation.UNKNOWN
        return sourceFile.fileLocation(
            SourcePosition(turbineJavadoc.startPosition()),
            // Report character position for documentation locations as that is consistent
            // across models (because it is computed by Metalava not the underlying models).
            includeCharacterPosition = true,
        )
    }

    override fun obtainStartOffset(): Int =
        if (isIgnoredMarkdown) -1 else turbineJavadoc.startPosition()

    override fun obtainText(): String {
        if (turbineJavadoc.kind() == TurbineJavadoc.Kind.MARKDOWN) {
            if (!allowMarkdownComments) return ""

            // Older versions of Turbine (prior to upstream commit `a4e9b1b6`) included a single
            // trailing line terminator (`\r\n`, `\n`, or `\r`) in `turbineJavadoc.value()` after
            // the final `///` line; keep stripping it defensively until that merge lands so the raw
            // text matches PSI's `PsiDocComment.text` before and after the upgrade. Do NOT call
            // `turbineJavadoc.docComment()` because stripping `///`/indentation and normalizing
            // line endings would corrupt raw diagnostic offsets.
            val raw = turbineJavadoc.value()
            return when {
                raw.endsWith("\r\n") -> raw.substring(0, raw.length - 2)
                raw.endsWith("\n") || raw.endsWith("\r") -> raw.substring(0, raw.length - 1)
                else -> raw
            }
        }

        // Reconstruct the original comment.
        val javadoc = turbineJavadoc.value()
        val originalComment = "/**$javadoc*/"
        return originalComment
    }
}
