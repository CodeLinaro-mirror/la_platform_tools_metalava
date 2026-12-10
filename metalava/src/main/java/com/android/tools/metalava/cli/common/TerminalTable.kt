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

/**
 * Formats two-column label/value rows aligned to the widest visible label plus [gap] spaces.
 *
 * Callers may include ANSI CSI or OSC 8 escape sequences in either column.
 */
internal fun formatKeyValueGrid(
    rows: List<Pair<String, String>>,
    indent: String = "  ",
    gap: Int = 1,
): String {
    require(gap >= 1) { "gap must be >= 1, was $gap" }
    if (rows.isEmpty()) return ""
    val labelWidths = rows.map { it.first.visibleLength() }
    val maxLabelWidth = labelWidths.max()
    return buildString {
        for (i in rows.indices) {
            if (i > 0) append('\n')
            val (label, value) = rows[i]
            append(indent).append(label)
            if (value.isNotEmpty()) {
                append(" ".repeat(maxLabelWidth - labelWidths[i] + gap))
                append(value)
            }
        }
    }
}

/**
 * Formats a plain or ANSI-styled table with columns auto-sized using [String.visibleLength].
 *
 * Every row in [rows] must have the same number of cells as [headers]. Trailing padding is omitted
 * from the final column to avoid stray trailing whitespace.
 */
internal fun formatTable(
    headers: List<String>,
    rows: List<List<String>>,
    terminal: Terminal = plainTerminal,
    headerStyle: TerminalStyle = TerminalStyle.PLAIN,
    borderStyle: TerminalStyle = TerminalStyle.PLAIN,
    columnPadding: Int = 2,
): String {
    require(headers.isNotEmpty()) { "headers must not be empty" }
    require(columnPadding >= 1) { "columnPadding must be >= 1, was $columnPadding" }
    val columnCount = headers.size
    val widths = IntArray(columnCount) { headers[it].visibleLength() }
    for (row in rows) {
        require(row.size == columnCount) {
            "Expected $columnCount columns to match headers, got ${row.size}"
        }
        for (col in 0 until columnCount) {
            widths[col] = maxOf(widths[col], row[col].visibleLength())
        }
    }

    val pad = " ".repeat(columnPadding)
    val separator = "$pad${terminal.style(borderStyle, "|")}$pad"
    val rule =
        terminal.style(
            borderStyle,
            widths.indices.joinToString(separator = "+") { col ->
                val extra =
                    (if (col > 0) columnPadding else 0) +
                        (if (col < columnCount - 1) columnPadding else 0)
                "-".repeat(widths[col] + extra)
            },
        )

    fun StringBuilder.appendRow(cells: List<String>, style: TerminalStyle = TerminalStyle.PLAIN) {
        for (col in 0 until columnCount) {
            if (col > 0) append(separator)
            val cell = cells[col]
            append(if (style.isEmpty) cell else terminal.style(style, cell))
            if (col < columnCount - 1) {
                append(" ".repeat(widths[col] - cell.visibleLength()))
            }
        }
    }

    return buildString {
        appendRow(headers, headerStyle)
        append('\n')
        append(rule)
        for (row in rows) {
            append('\n')
            appendRow(row)
        }
    }
}
