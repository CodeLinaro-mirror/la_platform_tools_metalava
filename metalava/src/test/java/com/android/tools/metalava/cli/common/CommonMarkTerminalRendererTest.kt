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

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** Unit tests for CommonMark-to-terminal rendering via [renderMarkdownToTerminal]. */
class CommonMarkTerminalRendererTest {

    @Test
    fun `renders headings, nested inline styles, and preserves inline code backticks`() {
        val markdown =
            """
                ## Why `fun` Matters

                Use **bold with `code` and *emphasis*** and multi-tick ``a `b` c``.

                ### Subheading
            """
                .trimIndent()

        val plain = renderMarkdownToTerminal(markdown, plainTerminal)
        val styled = renderMarkdownToTerminal(markdown, stylingTerminal)

        assertThat(plain)
            .isEqualTo(
                """
                    Why `fun` Matters

                    Use bold with `code` and emphasis and multi-tick ``a `b` c``.

                    Subheading
                """
                    .trimIndent()
            )
        assertThat(styled.stripAnsiEscapes()).isEqualTo(plain)
        assertThat(styled).contains("\u001B[33;1mWhy ")
        assertThat(styled).contains("\u001B[36;1m`fun`\u001b[0m\u001B[33;1m Matters")
        assertThat(styled).contains("\u001B[1;3memphasis\u001b[0m\u001B[1m")
        assertThat(styled).contains("\u001B[1mSubheading\u001b[0m")
    }

    @Test
    fun `wraps prose, clamps narrow widths, and supports soft and hard line breaks`() {
        val markdown =
            """
                Alpha beta
                gamma **delta\
                epsilon** zeta.

                Second paragraph wraps cleanly.
            """
                .trimIndent()

        val plain =
            renderMarkdownToTerminal(
                markdown = markdown,
                terminal = plainTerminal,
                width = 10,
                initialIndent = "  --opt  ",
                subsequentIndent = "         ",
            )
        val styled =
            renderMarkdownToTerminal(
                markdown = markdown,
                terminal = stylingTerminal,
                width = 10,
                initialIndent = "  --opt  ",
                subsequentIndent = "         ",
            )

        // Effective wrap width clamps to indent (9) + MIN_CONTENT_WIDTH (20) = 29 columns.
        assertThat(plain)
            .isEqualTo(
                """
                    |  --opt  Alpha beta gamma
                    |         delta
                    |         epsilon zeta.
                    |
                    |         Second paragraph
                    |         wraps cleanly.
                """
                    .trimMargin()
            )
        assertThat(styled.stripAnsiEscapes()).isEqualTo(plain)
        assertThat(styled).contains("\u001B[1mdelta\u001B[0m\n         \u001B[1mepsilon\u001b[0m")
    }

    @Test
    fun `preserves inline code spacing, backtick padding, and skips empty headings`() {
        val markdown =
            """
                ##

                Use `` `foo` `` and `  bar  ` and `a  b` here.

                ##

                After.

                ##
            """
                .trimIndent()

        val plain = renderMarkdownToTerminal(markdown, plainTerminal, width = 20)
        val styled = renderMarkdownToTerminal(markdown, stylingTerminal, width = 20)

        assertThat(plain)
            .isEqualTo(
                """
                    Use `` `foo` `` and
                    `  bar  ` and `a  b`
                    here.

                    After.
                """
                    .trimIndent()
            )
        assertThat(styled.stripAnsiEscapes()).isEqualTo(plain)
        assertThat(renderMarkdownToTerminal("", plainTerminal)).isEmpty()
        assertThat(renderMarkdownToTerminal("##", stylingTerminal)).isEmpty()
    }
}
