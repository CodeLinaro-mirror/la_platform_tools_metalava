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

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class TerminalTableTest {

    @Test
    fun `formatKeyValueGrid aligns visible widths across CSI and OSC 8 labels`() {
        assertEquals("", formatKeyValueGrid(emptyList()))

        val linkTerminal = createTerminal(color = true, hyperlinks = true)
        val rows =
            listOf(
                linkTerminal.bold("Key:") to "value",
                linkTerminal.hyperlink("LongerKey:", "https://example.com") to "",
                "Mid:" to linkTerminal.colorize("ok", TerminalColor.CYAN),
            )
        val formatted = formatKeyValueGrid(rows, indent = "> ", gap = 2)
        assertEquals(
            """
                |> Key:        value
                |> LongerKey:
                |> Mid:        ok
            """
                .trimMargin(),
            formatted.stripAnsiEscapes(),
        )
    }

    @Test
    fun `formatKeyValueGrid rejects gap below 1 even when rows is empty`() {
        assertThrows(IllegalArgumentException::class.java) {
            formatKeyValueGrid(emptyList(), gap = 0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            formatKeyValueGrid(listOf("a" to "b"), gap = -1)
        }
    }

    @Test
    fun `formatTable omits side padding dashes for single-column tables`() {
        val output = formatTable(headers = listOf("Title"), rows = listOf(listOf("Row")))
        assertEquals(
            """
                Title
                -----
                Row
            """
                .trimIndent(),
            output,
        )
    }

    @Test
    fun `formatTable supports header-only tables and custom column padding`() {
        val output =
            formatTable(headers = listOf("Name", "Kind"), rows = emptyList(), columnPadding = 1)
        assertEquals(
            """
                Name | Kind
                -----+-----
            """
                .trimIndent(),
            output,
        )
    }

    @Test
    fun `formatTable aligns ANSI cells without trailing spaces and wraps rule in one SGR span`() {
        val linkTerminal = createTerminal(color = true, hyperlinks = true)
        val headerStyle = TerminalStyle(bold = true, foreground = TerminalColor.YELLOW)
        val borderStyle = TerminalStyle(dim = true)
        val styled =
            formatTable(
                headers = listOf("Issue", "Severity"),
                rows =
                    listOf(
                        listOf(
                            linkTerminal.hyperlink("FooBar", "https://example.com"),
                            linkTerminal.colorize("error", TerminalColor.RED),
                        ),
                        listOf("Baz", "info"),
                    ),
                terminal = linkTerminal,
                headerStyle = headerStyle,
                borderStyle = borderStyle,
            )
        val plain =
            formatTable(
                headers = listOf("Issue", "Severity"),
                rows = listOf(listOf("FooBar", "error"), listOf("Baz", "info")),
                terminal = plainTerminal,
                headerStyle = headerStyle,
                borderStyle = borderStyle,
            )

        val expectedPlain =
            """
                Issue   |  Severity
                --------+----------
                FooBar  |  error
                Baz     |  info
            """
                .trimIndent()
        assertEquals(expectedPlain, plain)
        assertEquals(expectedPlain, styled.stripAnsiEscapes())
        assertEquals(linkTerminal.style(borderStyle, "--------+----------"), styled.lines()[1])
        assertEquals(true, styled.lines().none { it.endsWith(" ") })
    }

    @Test
    fun `formatTable validates headers, columnPadding, and row widths`() {
        assertThrows(IllegalArgumentException::class.java) {
            formatTable(headers = emptyList(), rows = emptyList())
        }
        assertThrows(IllegalArgumentException::class.java) {
            formatTable(headers = listOf("A"), rows = emptyList(), columnPadding = 0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            formatTable(headers = listOf("A", "B"), rows = listOf(listOf("only-one")))
        }
    }
}
