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

package com.android.tools.metalava.apitracking

import java.io.ByteArrayOutputStream
import java.io.File
import org.gradle.api.GradleException
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.FileCollection
import org.gradle.api.logging.Logger
import org.gradle.jvm.toolchain.JavaLauncher
import org.gradle.process.ExecOperations

/**
 * Returns the single existing regular file in this collection, or `null` if the collection is empty
 * or its single entry does not exist as a regular file.
 *
 * Fails fast with a [GradleException] if more than one file was configured on [propertyName].
 */
internal fun ConfigurableFileCollection.singleOptionalFile(propertyName: String): File? {
    val entries = files
    if (entries.size > 1) {
        throw GradleException(
            "Expected at most one file for '$propertyName', but found ${entries.size}: " +
                entries
                    .sortedBy { it.invariantSeparatorsPath }
                    .joinToString(", ") { it.absolutePath }
        )
    }
    return entries.singleOrNull()?.takeIf { it.isFile }
}

/**
 * Shared helper for invoking the locally built Metalava CLI (`com.android.tools.metalava.Driver`)
 * via [ExecOperations.javaexec] from API-tracking tasks.
 */
internal object MetalavaCliRunner {

    /** Fully qualified main class of the Metalava CLI driver. */
    private const val DRIVER_MAIN_CLASS = "com.android.tools.metalava.Driver"

    /** Maximum number of stdout/stderr lines embedded directly in a thrown [GradleException]. */
    internal const val MAX_EXCEPTION_OUTPUT_LINES = 200

    /**
     * Collects all `.java` and `.kt` source files under [sourceDirectories] in deterministic order
     * and writes them to [responseFile] as a Clikt `@file` response file.
     *
     * Returns the non-empty list of existing source root directories (for `--source-path`).
     */
    fun writeSourcesResponseFile(
        sourceDirectories: FileCollection,
        responseFile: File,
    ): List<File> {
        val normalizedDirs =
            sourceDirectories.files
                .map { it.absoluteFile.normalize() }
                .distinct()
                .sortedBy { it.invariantSeparatorsPath }
        val existingDirs = normalizedDirs.filter { it.isDirectory }

        val sourceFiles =
            existingDirs
                .flatMap { dir ->
                    dir.walkTopDown()
                        .filter { file ->
                            file.isFile &&
                                (file.name.endsWith(".java") || file.name.endsWith(".kt"))
                        }
                        .map { it.absoluteFile.normalize() }
                        .toList()
                }
                .distinct()
                .sortedBy { it.invariantSeparatorsPath }

        if (sourceFiles.isEmpty()) {
            val searchedDirs = existingDirs.ifEmpty { normalizedDirs }
            throw GradleException(
                "No .java or .kt source files found for API tracking in: " +
                    searchedDirs.joinToString(", ") { it.absolutePath }
            )
        }

        responseFile.parentFile.mkdirs()
        responseFile.writeText(
            sourceFiles.joinToString(separator = "\n", postfix = "\n") { file ->
                quoteArgFileEntry(file.absolutePath)
            },
            Charsets.UTF_8,
        )
        return existingDirs
    }

    /**
     * Quotes a path for a Clikt `@file` response file so paths containing whitespace, quotes, `#`
     * (which Clikt treats as a comment delimiter when unquoted), or backslashes remain single
     * tokens.
     */
    internal fun quoteArgFileEntry(path: String): String {
        val needsQuoting =
            path.any { it.isWhitespace() || it == '"' || it == '\'' || it == '\\' || it == '#' }
        if (!needsQuoting) {
            return path
        }
        val escaped = path.replace("\\", "\\\\").replace("\"", "\\\"")
        return "\"$escaped\""
    }

    /**
     * Resolves all JARs from [metalavaClasspath] and executes `com.android.tools.metalava.Driver`
     * with [args] in an isolated JVM using [javaLauncher].
     *
     * Logs non-empty stdout at info level and non-empty stderr at warn level on success, and throws
     * a [GradleException] containing bounded stdout/stderr if the CLI exits non-zero (logging full
     * output to [logger] if output had to be truncated).
     */
    fun runMetalava(
        execOperations: ExecOperations,
        metalavaClasspath: FileCollection,
        javaLauncher: JavaLauncher,
        args: List<String>,
        failureContext: String,
        logger: Logger,
    ) {
        val distJars =
            metalavaClasspath.files
                .filter { it.isFile && it.name.endsWith(".jar") }
                .sortedBy { it.name }
        if (distJars.isEmpty()) {
            throw GradleException(
                "Metalava runtime classpath contains no JARs: " +
                    metalavaClasspath.files.joinToString(", ") { it.absolutePath }
            )
        }

        val stdoutBuffer = ByteArrayOutputStream()
        val stderrBuffer = ByteArrayOutputStream()
        val result =
            execOperations.javaexec { spec ->
                spec.executable = javaLauncher.executablePath.asFile.absolutePath
                spec.classpath(distJars)
                spec.mainClass.set(DRIVER_MAIN_CLASS)
                spec.maxHeapSize = "2g"
                spec.args(args)
                spec.isIgnoreExitValue = true
                spec.standardOutput = stdoutBuffer
                spec.errorOutput = stderrBuffer
            }

        if (result.exitValue != 0) {
            val stdoutText = stdoutBuffer.toString(Charsets.UTF_8).trim()
            val stderrText = stderrBuffer.toString(Charsets.UTF_8).trim()
            val (boundedStdout, stdoutTruncated) = boundLines(stdoutText)
            val (boundedStderr, stderrTruncated) = boundLines(stderrText)
            if (stdoutTruncated) {
                logger.error("Full Metalava stdout:\n$stdoutText")
            }
            if (stderrTruncated) {
                logger.error("Full Metalava stderr:\n$stderrText")
            }
            val details = buildString {
                append("$failureContext (Metalava exited with code ${result.exitValue}).")
                if (boundedStdout.isNotEmpty()) {
                    append("\n--- stdout ---\n")
                    append(boundedStdout)
                }
                if (boundedStderr.isNotEmpty()) {
                    append("\n--- stderr ---\n")
                    append(boundedStderr)
                }
            }
            throw GradleException(details)
        } else {
            val stdoutText = stdoutBuffer.toString(Charsets.UTF_8).trim()
            val stderrText = stderrBuffer.toString(Charsets.UTF_8).trim()
            if (stdoutText.isNotEmpty()) {
                logger.info("Metalava stdout:\n{}", stdoutText)
            }
            if (stderrText.isNotEmpty()) {
                logger.warn("Metalava stderr:\n{}", stderrText)
            }
        }
    }

    /**
     * Appends common source-parsing arguments (`--config-file`, `--api-surface`, `--jdk-home`,
     * `--java-source`, `--kotlin-source`, `--source-path`, `--classpath`, and `@sources.rsp`) to
     * [args].
     */
    fun addSourceParsingArgs(
        args: MutableList<String>,
        apiSurfacesConfig: File,
        issuesConfig: File,
        surfaceName: String,
        javaLanguageLevel: String,
        kotlinLanguageLevel: String,
        javaLauncher: JavaLauncher,
        sourceDirectories: FileCollection,
        compileClasspath: FileCollection,
        responseFile: File,
    ) {
        val existingSourceDirs = writeSourcesResponseFile(sourceDirectories, responseFile)
        val classpathEntries =
            compileClasspath.files
                .map { it.absoluteFile.normalize() }
                .filter { it.exists() }
                .distinct()
                .sortedBy { it.invariantSeparatorsPath }

        args.add("main")
        args.add("--config-file")
        args.add(apiSurfacesConfig.absolutePath)
        args.add("--config-file")
        args.add(issuesConfig.absolutePath)
        args.add("--api-surface")
        args.add(surfaceName)
        args.add("--jdk-home")
        args.add(javaLauncher.metadata.installationPath.asFile.absolutePath)
        args.add("--java-source")
        args.add(javaLanguageLevel)
        args.add("--kotlin-source")
        args.add(kotlinLanguageLevel)
        args.add("--source-path")
        args.add(existingSourceDirs.joinToString(File.pathSeparator) { it.absolutePath })
        if (classpathEntries.isNotEmpty()) {
            args.add("--classpath")
            args.add(classpathEntries.joinToString(File.pathSeparator) { it.absolutePath })
        }
        args.add("@${responseFile.absolutePath}")
    }

    /**
     * Truncates [text] to at most [MAX_EXCEPTION_OUTPUT_LINES] lines for inclusion in an exception
     * message, returning the bounded text and whether truncation occurred.
     */
    internal fun boundLines(text: String): Pair<String, Boolean> {
        if (text.isEmpty()) {
            return "" to false
        }
        val lines = text.lines()
        if (lines.size <= MAX_EXCEPTION_OUTPUT_LINES) {
            return text to false
        }
        val omitted = lines.size - MAX_EXCEPTION_OUTPUT_LINES
        val truncated =
            (lines.take(MAX_EXCEPTION_OUTPUT_LINES) + "... ($omitted more lines omitted)")
                .joinToString("\n")
        return truncated to true
    }

    /**
     * Ensures [targetBaseline] exists before invoking Metalava so `Baseline.silentUpdate` records
     * issues in place without exiting non-zero, cleaning up an empty placeholder if [block] throws.
     */
    fun withSilentBaselinePlaceholder(targetBaseline: File, block: () -> Unit) {
        targetBaseline.parentFile?.mkdirs()
        val createdPlaceholder = !targetBaseline.exists()
        if (createdPlaceholder) {
            targetBaseline.createNewFile()
        }
        try {
            block()
        } catch (e: Throwable) {
            if (createdPlaceholder && targetBaseline.exists() && targetBaseline.length() == 0L) {
                targetBaseline.delete()
            }
            throw e
        }
    }
}
