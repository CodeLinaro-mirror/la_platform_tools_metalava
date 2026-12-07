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

package com.android.tools.metalava.cli.help

import com.android.tools.metalava.cli.common.plainTerminal
import com.android.tools.metalava.cli.common.stripAnsiEscapes
import com.android.tools.metalava.cli.common.stylingTerminal
import com.android.tools.metalava.reporter.IssueRegistry
import com.android.tools.metalava.reporter.Issues
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile
import kotlin.io.path.readText
import org.commonmark.node.AbstractVisitor
import org.commonmark.node.FencedCodeBlock
import org.commonmark.node.Heading
import org.commonmark.node.HtmlBlock
import org.commonmark.node.HtmlInline
import org.commonmark.node.Image
import org.commonmark.node.Link
import org.commonmark.node.Node
import org.commonmark.node.Text
import org.commonmark.parser.IncludeSourceSpans
import org.commonmark.parser.Parser
import org.junit.Test

/**
 * End-to-end validation of Metalava's bundled companion issue documentation, CLI help output,
 * source-tree resource ownership, and checked-in `docs/issues/` freshness.
 */
class IssueDocumentationTest {

    private val issueDocsDir: Path by lazy {
        val envValue =
            System.getenv("METALAVA_ISSUE_DOCS_DIR")
                ?: error("Environment variable METALAVA_ISSUE_DOCS_DIR was not set")
        require(envValue.isNotBlank()) {
            "Invalid environment variable METALAVA_ISSUE_DOCS_DIR: '$envValue'"
        }
        val path = File(envValue).absoluteFile.toPath()
        require(path.isDirectory()) { "Issue docs directory not found: $path" }
        path
    }

    private val repoRootDir: Path by lazy {
        val envValue =
            System.getenv("METALAVA_REPO_ROOT_DIR")
                ?: error("Environment variable METALAVA_REPO_ROOT_DIR was not set")
        require(envValue.isNotBlank()) {
            "Invalid environment variable METALAVA_REPO_ROOT_DIR: '$envValue'"
        }
        val path = File(envValue).absoluteFile.toPath()
        require(path.isDirectory()) { "Repository root directory not found: $path" }
        path
    }

    @Test
    fun `All bundled issue docs are portable CommonMark and format cleanly`() {
        val registry = IssueRegistry.default
        for (issue in registry.all) {
            val doc = registry.loadDocumentation(issue)
            if (doc != null) {
                assertWithMessage("Portable Markdown violations in ${issue.name}.md")
                    .that(validatePortableMarkdown(doc))
                    .isEmpty()
            }

            val plain = formatIssueHelp(issue, doc, plainTerminal)
            val styled = formatIssueHelp(issue, doc, stylingTerminal)
            assertWithMessage("Plain vs ANSI-stripped help mismatch for ${issue.name}")
                .that(styled.stripAnsiEscapes())
                .isEqualTo(plain)
            assertWithMessage("Missing issue name in help output for ${issue.name}")
                .that(plain)
                .startsWith("${issue.name}\n")
        }
    }

    @Test
    fun `validatePortableMarkdown catches non-portable syntax while allowing code generics and autolinks`() {
        val clean =
            """
                ## Details

                Avoid exposing `List<String>` or `<T extends Object>` in raw Javadoc.
                ```inline``` starts with three backticks and is not a code fence.
                Unclosed ``double backticks before `<span>` leave code spans intact.
                Paths like `go/internal` and https://example.com/go/docs are allowed.
                See <https://source.android.com/docs/setup/contribute/api-guidelines> for guidance.

                ```java
                public <T> void accept(List<T> items) {}
                ```
            """
                .trimIndent()
        assertThat(validatePortableMarkdown(clean)).isEmpty()

        val invalid =
            """
                ## Heading {#custom-id}

                Inline <span>html</span> and <!-- comment --> are forbidden.
                <<g3doc/include.md>>
                See go/internal-only, http://go/another-link, and ${"https"}://go/secure-link.

                ```java {.good}
                public void unclosed() {}
            """
                .trimIndent()
        assertThat(validatePortableMarkdown(invalid))
            .containsExactly(
                "Line 1: non-portable attribute block (e.g. '{.good}' / '{#id}')",
                "Line 3: raw HTML '<span>' is not portable across renderers",
                "Line 3: raw HTML '</span>' is not portable across renderers",
                "Line 3: raw HTML '<!-- comment -->' is not portable across renderers",
                "Line 4: non-portable include or template directive",
                "Line 5: internal shortlink 'go/internal-only' is not allowed in public docs",
                "Line 5: internal shortlink 'http://go/another-link' is not allowed in public docs",
                "Line 5: internal shortlink '${"https"}://go/secure-link' is not allowed in public docs",
                "Line 7: g3doc-only attribute block in code fence 'java {.good}'",
                "Line 7: unclosed fenced code block",
            )
            .inOrder()
    }

    @Test
    fun `validatePortableMarkdown uses CommonMark AST for code spans, headings, and link targets`() {
        val clean =
            """
                ## Overview

                Multi-line inline code span with `<span>
                ignored</span>` and indented code block:

                    <div>also ignored</div>

                ### Details
            """
                .trimIndent()
        assertThat(validatePortableMarkdown(clean)).isEmpty()

        val invalid =
            """
                # Top Level Heading

                #### Skipped Heading

                See [internal doc](http://go/secret-doc), <http://go/autolink>,
                [go/label](https://example.com), and ![diagram](http://go/secret-diagram.png).

                <div>
                block html
                </div>
            """
                .trimIndent()
        assertThat(validatePortableMarkdown(invalid))
            .containsExactly(
                "Line 1: top-level '#' heading duplicates generated page title; use '##' or deeper",
                "Line 3: skipped heading level (h1 to h4)",
                "Line 5: internal shortlink 'http://go/secret-doc' is not allowed in public docs",
                "Line 5: internal shortlink 'http://go/autolink' is not allowed in public docs",
                "Line 6: internal shortlink 'go/label' is not allowed in public docs",
                "Line 6: internal shortlink 'http://go/secret-diagram' is not allowed in public docs",
                "Line 8: raw HTML '<div>' is not portable across renderers",
            )
            .inOrder()

        // Leading #### skips from the implicit ## Details wrapper (h2 to h4), whereas ### is valid.
        assertThat(validatePortableMarkdown("### Subsection\n\nBody.")).isEmpty()
        assertThat(validatePortableMarkdown("#### Too Deep\n\nBody."))
            .containsExactly("Line 1: skipped heading level (h2 to h4)")
    }

    @Test
    fun `Every registered issue has a non-empty summary and bundled companion Markdown doc`() {
        val registry = IssueRegistry.default
        assertThat(registry.all).isNotEmpty()

        for (issue in registry.all) {
            assertWithMessage("Issue ${issue.name} must have a non-empty summary")
                .that(issue.summary)
                .isNotEmpty()
            val doc = registry.loadDocumentation(issue)
            assertWithMessage(
                    "Issue ${issue.name} must bundle companion Markdown at " +
                        "META-INF/metalava/issues/${issue.name}.md"
                )
                .that(doc)
                .isNotNull()
        }
    }

    @Test
    fun `All companion issue docs live in owning module with flat layout`() {
        val registry = IssueRegistry.default
        val seenIssues = mutableMapOf<String, String>()

        val moduleDirs =
            Files.list(repoRootDir).use { stream ->
                stream
                    .filter { it.isDirectory() && it.fileName.toString().startsWith("metalava") }
                    .sorted()
                    .toList()
            }

        for (moduleDir in moduleDirs) {
            val moduleName = moduleDir.fileName.toString()
            val issuesResourceDir = moduleDir.resolve(ISSUE_RESOURCES_REL_PATH)
            if (!Files.exists(issuesResourceDir)) continue

            assertWithMessage("Expected directory at $issuesResourceDir")
                .that(issuesResourceDir.isDirectory())
                .isTrue()

            val expectedProviders = loadModuleProviderClassNames(moduleDir)
            val entries = Files.list(issuesResourceDir).use { it.sorted().toList() }

            for (entry in entries) {
                val relativePath = repoRootDir.relativize(entry).toString()
                assertWithMessage(
                        "Companion issue docs must use a flat layout (no subdirectories): $relativePath"
                    )
                    .that(entry.isRegularFile())
                    .isTrue()

                val fileName = entry.fileName.toString()
                assertWithMessage(
                        "Expected .md file under META-INF/metalava/issues/: $relativePath"
                    )
                    .that(fileName)
                    .endsWith(".md")

                val content = entry.readText(Charsets.UTF_8)
                assertWithMessage("Companion issue doc must not be blank: $relativePath")
                    .that(content.trim())
                    .isNotEmpty()
                assertWithMessage("Portable Markdown violations in $relativePath")
                    .that(validatePortableMarkdown(content))
                    .isEmpty()

                val issueName = fileName.removeSuffix(".md")
                val issue = registry.findIssueById(issueName)
                assertWithMessage(
                        "Orphan companion issue doc '$relativePath': no registered issue named '$issueName'"
                    )
                    .that(issue)
                    .isNotNull()

                val previousModule = seenIssues.put(issueName, moduleName)
                assertWithMessage(
                        "Duplicate companion issue doc for '$issueName' in both '$previousModule' " +
                            "and '$moduleName'"
                    )
                    .that(previousModule)
                    .isNull()

                val providerClassName = registry.providerFor(issue!!)!!.javaClass.name
                assertWithMessage(
                        "Misplaced companion issue doc '$relativePath': issue '$issueName' is " +
                            "provided by '$providerClassName', not by module '$moduleName' " +
                            "(expected providers: $expectedProviders)"
                    )
                    .that(expectedProviders)
                    .contains(providerClassName)
            }
        }

        assertThat(seenIssues).isNotEmpty()
    }

    @Test
    fun `Checked-in docs issues directory matches IssueDocGenerator output`() {
        val expectedPages = IssueDocGenerator.renderAll(IssueRegistry.default)

        val actualEntries = Files.list(issueDocsDir).use { it.sorted().toList() }
        val actualPages = linkedMapOf<String, String>()
        for (entry in actualEntries) {
            val fileName = entry.fileName.toString()
            assertWithMessage(
                    "Unexpected non-file entry '$fileName' in docs/issues/. " +
                        "Remove unexpected non-Markdown entries manually."
                )
                .that(entry.isRegularFile())
                .isTrue()
            assertWithMessage(
                    "Unexpected non-Markdown file '$fileName' in docs/issues/. " +
                        "Remove unexpected non-Markdown entries manually."
                )
                .that(fileName)
                .endsWith(".md")
            actualPages[fileName] = entry.readText(Charsets.UTF_8)
        }

        val missingFiles = (expectedPages.keys - actualPages.keys).sorted()
        val extraFiles = (actualPages.keys - expectedPages.keys).sorted()
        assertWithMessage(
                "Checked-in docs/issues/ file set is out of date " +
                    "(missing: $missingFiles, extra: $extraFiles). " +
                    "Run './gradlew generateIssueDocs' to regenerate."
            )
            .that(actualPages.keys)
            .isEqualTo(expectedPages.keys)

        for ((fileName, expectedContent) in expectedPages) {
            assertWithMessage(
                    "Checked-in docs/issues/$fileName is out of date. " +
                        "Run './gradlew generateIssueDocs' to regenerate."
                )
                .that(actualPages[fileName])
                .isEqualTo(expectedContent)
        }
    }

    private fun loadModuleProviderClassNames(moduleDir: Path): Set<String> {
        val providers = linkedSetOf<String>()
        if (moduleDir.fileName.toString() == "metalava-reporter") {
            providers.add(Issues::class.java.name)
        }
        val serviceFile = moduleDir.resolve(ISSUE_PROVIDER_SERVICE_REL_PATH)
        if (serviceFile.isRegularFile()) {
            for (rawLine in serviceFile.readText(Charsets.UTF_8).lineSequence()) {
                val line = rawLine.substringBefore('#').trim()
                if (line.isNotEmpty()) {
                    providers.add(line)
                }
            }
        }
        return providers
    }

    /**
     * Checks that companion Markdown stays portable across Gitiles, Google3 `g3doc`, DevSite, and
     * Metalava's terminal Markdown renderer using the CommonMark AST with source spans.
     */
    private fun validatePortableMarkdown(markdown: String): List<String> {
        val normalized = markdown.replace("\r\n", "\n").replace("\r", "\n")
        val document = SOURCE_SPAN_PARSER.parse(normalized)
        val violations = mutableListOf<Pair<Int, String>>()

        // IssueDocGenerator wraps docs without a leading H2 under `## Details`, so leading `###`
        // is valid (h2 -> h3) while leading `####` skips a heading level (h2 -> h4).
        var previousHeadingLevel = 2

        /** Returns the 1-based starting source line of this node, defaulting to line 1. */
        fun Node.lineNumber(): Int = (sourceSpans.firstOrNull()?.lineIndex ?: 0) + 1

        /** Flags non-portable g3doc attributes, SSI directives, and internal go/ links in prose. */
        fun checkProseText(lineNum: Int, text: String) {
            if (G3DOC_ATTR_REGEX.containsMatchIn(text)) {
                violations.add(
                    lineNum to
                        "Line $lineNum: non-portable attribute block (e.g. '{.good}' / '{#id}')"
                )
            }
            if (SSI_INCLUDE_REGEX.containsMatchIn(text)) {
                violations.add(
                    lineNum to "Line $lineNum: non-portable include or template directive"
                )
            }
            for (goMatch in GO_LINK_REGEX.findAll(text)) {
                violations.add(
                    lineNum to
                        "Line $lineNum: internal shortlink '${goMatch.value}' is not allowed in public docs"
                )
            }
        }

        document.accept(
            object : AbstractVisitor() {
                override fun visit(heading: Heading) {
                    val lineNum = heading.lineNumber()
                    if (heading.level == 1) {
                        violations.add(
                            lineNum to
                                "Line $lineNum: top-level '#' heading duplicates generated page title; use '##' or deeper"
                        )
                    }
                    if (heading.level > previousHeadingLevel + 1) {
                        violations.add(
                            lineNum to
                                "Line $lineNum: skipped heading level (h$previousHeadingLevel to h${heading.level})"
                        )
                    }
                    previousHeadingLevel = heading.level
                    visitChildren(heading)
                }

                override fun visit(fencedCodeBlock: FencedCodeBlock) {
                    val lineNum = fencedCodeBlock.lineNumber()
                    val infoString = fencedCodeBlock.info.orEmpty().trim()
                    if (G3DOC_ATTR_REGEX.containsMatchIn(infoString)) {
                        violations.add(
                            lineNum to
                                "Line $lineNum: g3doc-only attribute block in code fence '$infoString'"
                        )
                    }
                    if (fencedCodeBlock.closingFenceLength == null) {
                        violations.add(lineNum to "Line $lineNum: unclosed fenced code block")
                    }
                }

                override fun visit(htmlBlock: HtmlBlock) {
                    val lineNum = htmlBlock.lineNumber()
                    val firstLine =
                        htmlBlock.literal.orEmpty().lineSequence().firstOrNull().orEmpty().trim()
                    violations.add(
                        lineNum to
                            "Line $lineNum: raw HTML '$firstLine' is not portable across renderers"
                    )
                }

                override fun visit(htmlInline: HtmlInline) {
                    val lineNum = htmlInline.lineNumber()
                    violations.add(
                        lineNum to
                            "Line $lineNum: raw HTML '${htmlInline.literal}' is not portable across renderers"
                    )
                }

                override fun visit(link: Link) {
                    val lineNum = link.lineNumber()
                    val destination = link.destination.orEmpty()
                    for (goMatch in GO_LINK_REGEX.findAll(destination)) {
                        violations.add(
                            lineNum to
                                "Line $lineNum: internal shortlink '${goMatch.value}' is not allowed in public docs"
                        )
                    }

                    // Autolinks repeat their destination verbatim as a single Text child; avoid
                    // reporting the same internal shortlink twice.
                    val singleText = (link.firstChild as? Text)?.takeIf { it.next == null }?.literal
                    if (singleText != destination) {
                        visitChildren(link)
                    }
                }

                override fun visit(image: Image) {
                    val lineNum = image.lineNumber()
                    val destination = image.destination.orEmpty()
                    for (goMatch in GO_LINK_REGEX.findAll(destination)) {
                        violations.add(
                            lineNum to
                                "Line $lineNum: internal shortlink '${goMatch.value}' is not allowed in public docs"
                        )
                    }
                    visitChildren(image)
                }

                override fun visit(text: Text) {
                    checkProseText(text.lineNumber(), text.literal)
                }
            }
        )
        return violations.sortedBy { it.first }.map { it.second }
    }

    companion object {
        /** CommonMark parser recording block and inline source spans for violation line numbers. */
        private val SOURCE_SPAN_PARSER: Parser =
            Parser.builder().includeSourceSpans(IncludeSourceSpans.BLOCKS_AND_INLINES).build()
        private val G3DOC_ATTR_REGEX = Regex("""\{\s*[.#:]""")
        private val SSI_INCLUDE_REGEX = Regex("""<<[^>]+>>|\{%.*?%}""")
        private val GO_LINK_REGEX =
            Regex("""(?<![A-Za-z0-9_./-])(?:https?://)?go/[A-Za-z0-9_/-]+""")
        private const val ISSUE_RESOURCES_REL_PATH = "src/main/resources/META-INF/metalava/issues"
        private const val ISSUE_PROVIDER_SERVICE_REL_PATH =
            "src/main/resources/META-INF/services/com.android.tools.metalava.reporter.IssueProvider"
    }
}
