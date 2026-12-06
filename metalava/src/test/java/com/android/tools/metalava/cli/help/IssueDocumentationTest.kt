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
import com.android.tools.metalava.cli.common.stylingTerminal
import com.android.tools.metalava.compatibility.CompatibilityIssues
import com.android.tools.metalava.lint.ApiLintIssues
import com.android.tools.metalava.model.ModelIssues
import com.android.tools.metalava.model.source.SourceModelIssues
import com.android.tools.metalava.model.text.TextModelIssues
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
                .that(styled.replace(ANSI_ESCAPE_REGEX, ""))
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
    fun `Phase 1 seeded issues have summaries and bundled companion docs`() {
        val registry = IssueRegistry.default
        val seededIssues =
            listOf(
                Issues.IO_ERROR,
                TextModelIssues.SIGNATURE_FILE_ERROR,
                ModelIssues.INVALID_FLAG_NESTING,
                SourceModelIssues.HIDDEN_DOC_REFERENCE,
                CompatibilityIssues.REMOVED_CLASS,
                ApiLintIssues.MISSING_NULLABILITY,
            )

        for (issue in seededIssues) {
            assertWithMessage("Seeded issue ${issue.name} must have a non-empty summary")
                .that(issue.summary)
                .isNotEmpty()
            val doc = registry.loadDocumentation(issue)
            assertWithMessage("Seeded issue ${issue.name} must bundle companion Markdown")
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
     * future terminal Markdown renderers by rejecting raw HTML, g3doc-only attribute blocks, SSI
     * includes, and unclosed code fences outside inline code spans and fenced code blocks.
     */
    private fun validatePortableMarkdown(markdown: String): List<String> {
        val violations = mutableListOf<String>()
        val lines = markdown.replace("\r\n", "\n").replace("\r", "\n").lines()
        var fenceChar: Char? = null
        var fenceLen = 0
        var fenceOpenLine = 0

        for ((index, line) in lines.withIndex()) {
            val lineNum = index + 1
            if (fenceChar != null) {
                if (isClosingFence(line, fenceChar, fenceLen)) {
                    fenceChar = null
                    fenceLen = 0
                }
                continue
            }

            val fenceMatch = FENCE_OPEN_REGEX.matchEntire(line)
            if (fenceMatch != null) {
                val fence = fenceMatch.groupValues[1].ifEmpty { fenceMatch.groupValues[3] }
                val infoString =
                    (if (fenceMatch.groupValues[1].isNotEmpty()) {
                            fenceMatch.groupValues[2]
                        } else {
                            fenceMatch.groupValues[4]
                        })
                        .trim()
                if (G3DOC_ATTR_REGEX.containsMatchIn(infoString)) {
                    violations.add(
                        "Line $lineNum: g3doc-only attribute block in code fence '$infoString'"
                    )
                }
                fenceChar = fence[0]
                fenceLen = fence.length
                fenceOpenLine = lineNum
                continue
            }

            val stripped = stripInlineCodeSpans(line)
            if (G3DOC_ATTR_REGEX.containsMatchIn(stripped)) {
                violations.add(
                    "Line $lineNum: non-portable attribute block (e.g. '{.good}' / '{#id}')"
                )
            }
            if (SSI_INCLUDE_REGEX.containsMatchIn(stripped)) {
                violations.add("Line $lineNum: non-portable include or template directive")
            }
            for (goMatch in GO_LINK_REGEX.findAll(stripped)) {
                violations.add(
                    "Line $lineNum: internal shortlink '${goMatch.value}' is not allowed in public docs"
                )
            }
            for (htmlMatch in RAW_HTML_TAG_REGEX.findAll(stripped)) {
                violations.add(
                    "Line $lineNum: raw HTML '${htmlMatch.value}' is not portable across renderers"
                )
            }
        }

        if (fenceChar != null) {
            violations.add("Line $fenceOpenLine: unclosed fenced code block")
        }
        return violations
    }

    private fun isClosingFence(line: String, fenceChar: Char, minLength: Int): Boolean {
        val trimmedStart = line.dropWhile { it == ' ' }
        if (line.length - trimmedStart.length > 3) return false
        val trimmed = trimmedStart.trimEnd(' ', '\t')
        return trimmed.length >= minLength && trimmed.all { it == fenceChar }
    }

    private fun stripInlineCodeSpans(line: String): String {
        val sb = StringBuilder(line.length)
        var i = 0
        while (i < line.length) {
            if (line[i] == '`') {
                var endTicks = i
                while (endTicks < line.length && line[endTicks] == '`') endTicks++
                val tickLen = endTicks - i
                var j = endTicks
                var close = -1
                while (j < line.length) {
                    if (line[j] == '`') {
                        var runEnd = j
                        while (runEnd < line.length && line[runEnd] == '`') runEnd++
                        if (runEnd - j == tickLen) {
                            close = j
                            break
                        }
                        j = runEnd
                    } else {
                        j++
                    }
                }
                if (close != -1) {
                    i = close + tickLen
                } else {
                    sb.append(line, i, endTicks)
                    i = endTicks
                }
                continue
            }
            sb.append(line[i])
            i++
        }
        return sb.toString()
    }

    companion object {
        private val ANSI_ESCAPE_REGEX = Regex("\u001B\\[[0-9;]*m")

        // CommonMark §4.5: backtick fence info strings may not contain backticks.
        private val FENCE_OPEN_REGEX = Regex("""^ {0,3}(?:(`{3,})([^`\n]*)|(~{3,})([^\n]*))$""")
        private val G3DOC_ATTR_REGEX = Regex("""\{\s*[.#:]""")

        // Autolinks like <https://...> do not match because ':' is not whitespace, '/', or '>'.
        private val RAW_HTML_TAG_REGEX =
            Regex("""<!--.*?-->|<!--|-->|</?[A-Za-z][A-Za-z0-9-]*(?:\s[^>]*)?/?>""")
        private val SSI_INCLUDE_REGEX = Regex("""<<[^>]+>>|\{%.*?%}""")
        private val GO_LINK_REGEX =
            Regex("""(?<![A-Za-z0-9_./-])(?:https?://)?go/[A-Za-z0-9_/-]+""")
        private const val ISSUE_RESOURCES_REL_PATH = "src/main/resources/META-INF/metalava/issues"
        private const val ISSUE_PROVIDER_SERVICE_REL_PATH =
            "src/main/resources/META-INF/services/com.android.tools.metalava.reporter.IssueProvider"
    }
}
