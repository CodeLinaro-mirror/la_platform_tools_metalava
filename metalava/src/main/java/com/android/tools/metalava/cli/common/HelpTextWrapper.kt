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

    val ansiState = ActiveAnsiState()
    for ((i, paragraph) in splitHelpParagraphs(text).withIndex()) {
        if (i > 0) {
            ansiState.ensureClosed(sb)
            sb.append("\n\n")
        }
        sb.wrapHelpParagraph(
            text = paragraph,
            width = width,
            initialIndent = if (i == 0) initialIndent else subsequentIndent,
            initialIndentWidth = if (i == 0) initialIndentWidth else subsequentIndentWidth,
            subsequentIndent = subsequentIndent,
            subsequentIndentWidth = subsequentIndentWidth,
            ansiState = ansiState,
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
    ansiState: ActiveAnsiState,
): Boolean {
    val value = PREFORMATTED_CONTENTS_REGEX.matchEntire(text)?.groups?.get(1)?.value
    val preformatted =
        value?.replaceIndent(subsequentIndent)?.removePrefix(subsequentIndent) ?: return false

    for ((i, line) in preformatted.split(LINE_BREAK_REGEX).withIndex()) {
        if (i > 0) {
            ansiState.ensureClosed(this)
            append("\n")
        }
        val trimmed = line.trimEnd()
        val indent =
            when {
                i == 0 -> initialIndent
                trimmed.startsWith(subsequentIndent) -> subsequentIndent
                else -> ""
            }
        val body = if (i == 0) trimmed else trimmed.removePrefix(indent)
        append(indent)
        if (body.isNotEmpty()) {
            ansiState.ensureOpen(this)
            append(body)
            ansiState.consume(body)
        }
    }
    return true
}

/**
 * Wraps a single plain or ANSI-styled paragraph [text] to [width] visible columns and appends it to
 * [sb], skipping paragraph splitting and legacy fenced-block detection.
 *
 * Excludes ANSI CSI/OSC escape sequences when measuring widths via [String.visibleLength] and
 * preserves active styling and OSC 8 hyperlinks across wrapped line breaks. Requires the visible
 * widths of [initialIndent] and [subsequentIndent] to be strictly less than [width].
 */
internal fun wrapHelpParagraphLine(
    text: String,
    sb: StringBuilder,
    width: Int,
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

    sb.wrapHelpParagraph(
        text = text,
        width = width,
        initialIndent = initialIndent,
        initialIndentWidth = initialIndentWidth,
        subsequentIndent = subsequentIndent,
        subsequentIndentWidth = subsequentIndentWidth,
        ansiState = ActiveAnsiState(),
        handlePreformatted = false,
    )
}

/**
 * Wraps a single paragraph [text] to [width] visible columns and appends it to this builder.
 *
 * @param handlePreformatted when `true`, delegates triple-backtick blocks to
 *   [tryAppendPreformatted]; callers that already perform block-level parsing pass `false`.
 */
private fun StringBuilder.wrapHelpParagraph(
    text: String,
    width: Int,
    initialIndent: String,
    initialIndentWidth: Int,
    subsequentIndent: String,
    subsequentIndentWidth: Int,
    ansiState: ActiveAnsiState,
    handlePreformatted: Boolean = true,
) {
    if (
        handlePreformatted &&
            tryAppendPreformatted(text, initialIndent, subsequentIndent, ansiState)
    ) {
        return
    }

    val words = WORD_OR_HARD_NEWLINE_REGEX.findAll(text).map { it.value }.toList()
    if (words.isEmpty()) return

    append(initialIndent)
    var currentWidth = initialIndentWidth
    var prevWasHardNewline = false
    for ((i, word) in words.withIndex()) {
        if (word == HARD_NEWLINE) {
            // Avoid leaving trailing indentation whitespace on blank lines (consecutive
            // HARD_NEWLINEs or a trailing HARD_NEWLINE at the end of a paragraph).
            if (i < words.lastIndex && words[i + 1] != HARD_NEWLINE) {
                ansiState.ensureClosed(this)
                append("\n").append(subsequentIndent)
                currentWidth = subsequentIndentWidth
            } else {
                ansiState.ensureClosed(this)
                append("\n")
                currentWidth = 0
            }
            prevWasHardNewline = true
            continue
        }

        val wordWidth = word.visibleLength()
        if (i > 0 && !prevWasHardNewline) {
            if (currentWidth + wordWidth + 1 > width) {
                ansiState.ensureClosed(this)
                append("\n").append(subsequentIndent)
                currentWidth = subsequentIndentWidth
            } else {
                append(" ")
                currentWidth += 1
            }
        }

        prevWasHardNewline = false
        ansiState.ensureOpen(this)
        append(word)
        ansiState.consume(word)
        currentWidth += wordWidth
    }
}

/** Tracks open ANSI SGR sequences and OSC 8 hyperlinks so line breaks keep indentation clean. */
private class ActiveAnsiState {
    private val activeSgr = mutableListOf<String>()
    private var activeHyperlink: String? = null
    private var isOpen: Boolean = false

    val hasActiveState: Boolean
        get() = activeSgr.isNotEmpty() || activeHyperlink != null

    fun consume(text: String) {
        if ('\u001B' !in text) return
        for (match in ANSI_ESCAPE_REGEX.findAll(text)) {
            val seq = match.value
            when {
                seq.startsWith("\u001B]8;") -> {
                    val terminatorLen = if (seq.endsWith("\u001B\\")) 2 else 1
                    val secondSemi = seq.indexOf(';', startIndex = 4)
                    val url = seq.substring(secondSemi + 1, seq.length - terminatorLen)
                    activeHyperlink = url.ifEmpty { null }
                }
                seq.endsWith("m") -> {
                    if (seq == "\u001B[0m" || seq == "\u001B[m") {
                        activeSgr.clear()
                    } else {
                        activeSgr.add(seq)
                    }
                }
            }
        }
        isOpen = hasActiveState
    }

    fun ensureClosed(sb: StringBuilder) {
        if (!isOpen || !hasActiveState) return
        if (activeHyperlink != null) sb.append(osc8Sequence(""))
        if (activeSgr.isNotEmpty()) sb.append("\u001B[0m")
        isOpen = false
    }

    fun ensureOpen(sb: StringBuilder) {
        if (isOpen || !hasActiveState) return
        for (sgr in activeSgr) sb.append(sgr)
        activeHyperlink?.let { sb.append(osc8Sequence(it)) }
        isOpen = true
    }
}
