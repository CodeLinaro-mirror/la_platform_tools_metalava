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

package com.android.tools.metalava.cli.common

private val TEXT_START_REGEX = Regex("\\S")
private val PREFORMATTED_END_REGEX = Regex("""```[ \t]*(?:\n\s*|[ \t]*$)""")
private val PLAIN_PARAGRAPH_END_REGEX =
    Regex("""[ \t]*\n(?:\s*```|[ \t]*\n\s*)|$HARD_NEWLINE?\s*$""")
private val LINE_BREAK_REGEX = Regex("\r?\n")
private val WORD_OR_HARD_NEWLINE_REGEX = Regex("""[^\s$HARD_NEWLINE]+|$HARD_NEWLINE""")
private val PREFORMATTED_CONTENTS_REGEX = Regex("""```([\s\S]*?)```""")

/**
 * Wraps [text] to [width] visible columns and appends the formatted paragraphs to [sb].
 *
 * Supports:
 * - Paragraph breaks separated by blank lines (`\n\n`).
 * - Preformatted fenced code blocks delimited by triple backticks (` ``` `), preserving internal
 *   line breaks and relative indentation.
 * - Explicit hard line breaks marked with [HARD_NEWLINE] (`\u0085`).
 * - ANSI CSI escape sequences, whose non-printing characters are excluded from line-width
 *   measurements via [String.visibleLength].
 */
internal fun wrapHelpText(
    text: String,
    sb: StringBuilder,
    width: Int = 78,
    initialIndent: String = "",
    subsequentIndent: String = "",
) {
    val initialIndentWidth = initialIndent.visibleLength()
    val subsequentIndentWidth = subsequentIndent.visibleLength()
    require(initialIndentWidth < width) {
        "initialIndent visible width >= width: $initialIndentWidth >= $width"
    }
    require(subsequentIndentWidth < width) {
        "subsequentIndent visible width >= width: $subsequentIndentWidth >= $width"
    }

    for ((i, paragraph) in splitHelpParagraphs(text).withIndex()) {
        if (i > 0) sb.append("\n\n")
        sb.wrapHelpParagraph(
            text = paragraph,
            width = width,
            initialIndent = if (i == 0) initialIndent else subsequentIndent,
            initialIndentWidth = if (i == 0) initialIndentWidth else subsequentIndentWidth,
            subsequentIndent = subsequentIndent,
            subsequentIndentWidth = subsequentIndentWidth,
        )
    }
}

/**
 * Splits [text] into paragraphs separated by blank lines or fenced preformatted block boundaries.
 */
internal fun splitHelpParagraphs(text: String): List<String> {
    val paragraphs = mutableListOf<String>()
    var i = TEXT_START_REGEX.find(text)?.range?.first ?: return emptyList()
    while (i < text.length) {
        val (end, nextStart) =
            if (text.startsWith("```", startIndex = i)) {
                PREFORMATTED_END_REGEX.find(text, i + 3)?.let {
                    (it.range.first + 3) to (it.range.last + 1)
                }
            } else {
                PLAIN_PARAGRAPH_END_REGEX.find(text, i)?.let {
                    when {
                        // Preserve a trailing HARD_NEWLINE while consuming all trailing whitespace
                        // so subsequent blank characters do not emit an extra empty paragraph.
                        it.value.startsWith(HARD_NEWLINE) ->
                            (it.range.first + 1) to (it.range.last + 1)
                        it.value.endsWith("```") -> it.range.first to (it.range.last - 2)
                        else -> it.range.first to (it.range.last + 1)
                    }
                }
            } ?: (text.length to text.length)
        paragraphs += text.substring(i, end)
        i = nextStart
    }
    return paragraphs
}

/**
 * Appends [text] as a preformatted block if it is enclosed in triple-backtick fences, returning
 * `true` if handled.
 */
private fun StringBuilder.tryAppendPreformatted(
    text: String,
    initialIndent: String,
    subsequentIndent: String,
): Boolean {
    val value = PREFORMATTED_CONTENTS_REGEX.matchEntire(text)?.groups?.get(1)?.value
    val preformatted =
        value?.replaceIndent(subsequentIndent)?.removePrefix(subsequentIndent) ?: return false

    for ((i, line) in preformatted.split(LINE_BREAK_REGEX).withIndex()) {
        if (i == 0) append(initialIndent) else append("\n")
        append(line.trimEnd())
    }
    return true
}

/** Wraps a single paragraph [text] to [width] visible columns and appends it to this builder. */
private fun StringBuilder.wrapHelpParagraph(
    text: String,
    width: Int,
    initialIndent: String,
    initialIndentWidth: Int,
    subsequentIndent: String,
    subsequentIndentWidth: Int,
) {
    if (tryAppendPreformatted(text, initialIndent, subsequentIndent)) return

    val words = WORD_OR_HARD_NEWLINE_REGEX.findAll(text).map { it.value }.toList()
    if (words.isEmpty()) return

    val breakLine = "\n$subsequentIndent"
    append(initialIndent)
    var currentWidth = initialIndentWidth
    var prevWasHardNewline = false
    for ((i, word) in words.withIndex()) {
        if (word == HARD_NEWLINE) {
            // Avoid leaving trailing indentation whitespace on blank lines (consecutive
            // HARD_NEWLINEs or a trailing HARD_NEWLINE at the end of a paragraph).
            if (i < words.lastIndex && words[i + 1] != HARD_NEWLINE) {
                append(breakLine)
                currentWidth = subsequentIndentWidth
            } else {
                append("\n")
                currentWidth = 0
            }
            prevWasHardNewline = true
            continue
        }

        val wordWidth = word.visibleLength()
        if (i > 0 && !prevWasHardNewline) {
            if (currentWidth + wordWidth + 1 > width) {
                append(breakLine)
                currentWidth = subsequentIndentWidth
            } else {
                append(" ")
                currentWidth += 1
            }
        }

        prevWasHardNewline = false
        append(word)
        currentWidth += wordWidth
    }
}
