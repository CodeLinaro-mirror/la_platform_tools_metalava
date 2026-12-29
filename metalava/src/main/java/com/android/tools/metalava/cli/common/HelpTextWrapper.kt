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

/** Internal sentinel inserted for CommonMark hard line breaks prior to paragraph word wrapping. */
internal const val HARD_LINE_BREAK = "\u0085"

/** Matches a contiguous non-whitespace word token or a standalone [HARD_LINE_BREAK] sentinel. */
private val WORD_OR_HARD_LINE_BREAK_REGEX = Regex("""[^\s$HARD_LINE_BREAK]+|$HARD_LINE_BREAK""")

/**
 * Wraps a single plain or ANSI-styled paragraph [text] to [width] visible columns and appends it to
 * [sb].
 *
 * Supports explicit hard line breaks marked with [HARD_LINE_BREAK], excludes ANSI CSI/OSC escape
 * sequences when measuring widths via [String.visibleLength], and closes and reopens active ANSI
 * styling and OSC 8 hyperlinks across wrapped line breaks. Requires the visible widths of
 * [initialIndent] and [subsequentIndent] to be strictly less than [width].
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
    )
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
    val words = WORD_OR_HARD_LINE_BREAK_REGEX.findAll(text).map { it.value }.toList()
    if (words.isEmpty()) return

    val ansiState = ActiveAnsiState()
    append(initialIndent)
    var currentWidth = initialIndentWidth
    var prevWasHardNewline = false
    for ((i, word) in words.withIndex()) {
        if (word == HARD_LINE_BREAK) {
            // Avoid leaving trailing indentation whitespace on blank lines (consecutive
            // HARD_LINE_BREAKs or a trailing HARD_LINE_BREAK at the end of a paragraph).
            if (i < words.lastIndex && words[i + 1] != HARD_LINE_BREAK) {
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
