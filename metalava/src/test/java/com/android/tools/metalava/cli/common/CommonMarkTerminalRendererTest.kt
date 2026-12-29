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

    @Test
    fun `renders fenced code blocks with two-space indent and optional dim language label`() {
        val markdown =
            """
                Example:

                ```kotlin
                fun greet(name: String) {
                    println(name)

                }
                ```

                ```
                plain snippet
                ```
            """
                .trimIndent()

        val plain = renderMarkdownToTerminal(markdown, plainTerminal)
        val styled = renderMarkdownToTerminal(markdown, stylingTerminal)

        assertThat(plain)
            .isEqualTo(
                """
                    Example:

                      kotlin
                      fun greet(name: String) {
                          println(name)

                      }

                      plain snippet
                """
                    .trimIndent()
            )
        assertThat(styled.stripAnsiEscapes()).isEqualTo(plain)
        assertThat(styled).contains("  \u001B[2mkotlin\u001b[0m\n")
        assertThat(styled).contains("  \u001B[36mfun greet(name: String) {\u001b[0m")
    }

    @Test
    fun `renders indented code blocks, multi-token info strings, and empty code fences`() {
        val markdown =
            "Before\n\n" +
                "    indented line   \n" +
                "    second line\n\n" +
                "```kotlin\tlinenos title=\"ex\"\n" +
                "val x = 1   \n" +
                "```\n\n" +
                "```java\n```\n\n" +
                "```\n```\n\n" +
                "After"

        val plain = renderMarkdownToTerminal(markdown, plainTerminal)
        val styled = renderMarkdownToTerminal(markdown, stylingTerminal)

        assertThat(plain)
            .isEqualTo(
                """
                    Before

                      indented line
                      second line

                      kotlin
                      val x = 1

                      java

                    After
                """
                    .trimIndent()
            )
        assertThat(styled.stripAnsiEscapes()).isEqualTo(plain)
        assertThat(styled).contains("  \u001B[2mkotlin\u001b[0m\n")
        assertThat(styled).contains("  \u001B[2mjava\u001b[0m\n")
    }

    @Test
    fun `renders tight, loose, nested, and ordered lists with hanging indentation`() {
        val markdown =
            """
                - First item that wraps cleanly across narrow widths
                  - Nested bullet
                - Second item

                1. Step one
                2. Step two
            """
                .trimIndent()

        val plain = renderMarkdownToTerminal(markdown, plainTerminal, width = 34)
        assertThat(plain)
            .isEqualTo(
                """
                    - First item that wraps cleanly
                      across narrow widths
                      - Nested bullet
                    - Second item

                    1. Step one
                    2. Step two
                """
                    .trimIndent()
            )
    }

    @Test
    fun `renders loose lists, aligned ordered markers, empty items, and code starting with blank line`() {
        val markdown =
            "9) Ninth item\n\n" +
                "   Continuation paragraph.\n\n" +
                "10) Tenth item\n\n" +
                "-\n" +
                "- ```\n" +
                "  \n" +
                "  code line\n" +
                "  ```"

        val plain = renderMarkdownToTerminal(markdown, plainTerminal, width = 40)
        assertThat(plain)
            .isEqualTo(
                """
                    9)  Ninth item

                        Continuation paragraph.

                    10) Tenth item

                    -
                    -
                        code line
                """
                    .trimIndent()
            )
    }

    @Test
    fun `renders autolinks and labeled links with and without OSC 8 hyperlinks`() {
        val markdown =
            "See <https://example.com/auto> and [the guide](https://example.com/guide) now."

        val plain = renderMarkdownToTerminal(markdown, plainTerminal)
        val styledNoLinks = renderMarkdownToTerminal(markdown, stylingTerminal)
        val linkTerminal = createTerminal(color = true, hyperlinks = true)
        val styledLinks = renderMarkdownToTerminal(markdown, linkTerminal)

        assertThat(plain)
            .isEqualTo(
                "See https://example.com/auto and the guide (https://example.com/guide) now."
            )
        assertThat(styledNoLinks.stripAnsiEscapes()).isEqualTo(plain)
        assertThat(styledLinks.stripAnsiEscapes())
            .isEqualTo("See https://example.com/auto and the guide now.")
        assertThat(styledLinks)
            .contains("\u001B]8;;https://example.com/guide\u001B\\the guide\u001B]8;;\u001B\\")
    }

    @Test
    fun `renders empty link labels, email autolinks, and images`() {
        val markdown =
            "Empty [](https://example.com/e), mail <user@example.com>, " +
                "[Contact](mailto:user@example.com), " +
                "images ![*alt* `code`](https://example.com/a.png), ![only alt](), and ![](https://example.com/b.png)."

        val plain = renderMarkdownToTerminal(markdown, plainTerminal, width = 200)
        val styled = renderMarkdownToTerminal(markdown, stylingTerminal, width = 200)
        val linkTerminal = createTerminal(color = true, hyperlinks = true)
        val linked = renderMarkdownToTerminal(markdown, linkTerminal, width = 200)

        assertThat(plain)
            .isEqualTo(
                "Empty https://example.com/e, mail user@example.com, " +
                    "Contact (mailto:user@example.com), " +
                    "images alt code (https://example.com/a.png), only alt, and https://example.com/b.png."
            )
        assertThat(styled.stripAnsiEscapes()).isEqualTo(plain)
        assertThat(styled).contains("(\u001B[2mhttps://example.com/a.png\u001b[0m)")
        assertThat(linked.stripAnsiEscapes())
            .isEqualTo(
                "Empty https://example.com/e, mail user@example.com, Contact, " +
                    "images alt code (https://example.com/a.png), only alt, and https://example.com/b.png."
            )
        assertThat(linked)
            .contains(
                "\u001B]8;;https://example.com/e\u001B\\https://example.com/e\u001B]8;;\u001B\\"
            )
    }

    @Test
    fun `renders blockquotes, thematic breaks, and keeps raw HTML placeholders verbatim`() {
        val markdown =
            """
                > Quoted line one.
                >
                > Quoted line two.

                ---

                Pass <api-surface> in config.
            """
                .trimIndent()

        val plain = renderMarkdownToTerminal(markdown, plainTerminal, width = 30)
        val styled = renderMarkdownToTerminal(markdown, stylingTerminal, width = 30)

        assertThat(plain)
            .isEqualTo(
                """
                    > Quoted line one.
                    >
                    > Quoted line two.

                    ------------------------------

                    Pass <api-surface> in config.
                """
                    .trimIndent()
            )
        assertThat(styled.stripAnsiEscapes()).isEqualTo(plain)
    }

    @Test
    fun `renders nested and empty blockquotes, html blocks, html in links, and clamped rules`() {
        val markdown =
            """
                - > One
                  >
                  > Two

                > - > Inner one
                >   >
                >   > Inner two

                Before

                >

                > >

                After

                <div>
                raw block
                </div>

                See [tag <api-surface>](https://example.com) and ![icon <id>](https://example.com/i.png).

                ---
            """
                .trimIndent()

        val plain = renderMarkdownToTerminal(markdown, plainTerminal, width = 120)
        val styled = renderMarkdownToTerminal(markdown, stylingTerminal, width = 120)

        assertThat(plain)
            .isEqualTo(
                """
                    - > One
                      >
                      > Two

                    > - > Inner one
                    >   >
                    >   > Inner two

                    Before

                    >

                    > >

                    After

                    <div>
                    raw block
                    </div>

                    See tag <api-surface> (https://example.com) and icon <id> (https://example.com/i.png).

                    ${"-".repeat(80)}
                """
                    .trimIndent()
            )
        assertThat(styled.stripAnsiEscapes()).isEqualTo(plain)

        // Very narrow widths still emit at least 3 dashes.
        assertThat(
                renderMarkdownToTerminal(
                    "---",
                    plainTerminal,
                    width = 4,
                    initialIndent = "    ",
                )
            )
            .isEqualTo("    ---")
    }

    @Test
    fun `supports distinct initialIndent and subsequentIndent across multiple blocks`() {
        val markdown =
            """
                First paragraph line.

                - Bullet item
            """
                .trimIndent()

        val plain =
            renderMarkdownToTerminal(
                markdown = markdown,
                terminal = plainTerminal,
                width = 40,
                initialIndent = "  --opt  ",
                subsequentIndent = "         ",
            )
        assertThat(plain)
            .isEqualTo("  --opt  First paragraph line.\n" + "\n" + "         - Bullet item")
    }
}
