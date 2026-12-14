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

package com.android.tools.metalava.api.docplugin.testing

import com.android.tools.metalava.ARG_API_SURFACE
import com.android.tools.metalava.ARG_API_VERSION_LABEL
import com.android.tools.metalava.ARG_CONFIG_FILE
import com.android.tools.metalava.ARG_DOC_PLUGIN
import com.android.tools.metalava.ARG_DOC_PLUGIN_OPTION
import com.android.tools.metalava.ARG_DOC_STUBS
import com.android.tools.metalava.ARG_MANIFEST
import com.android.tools.metalava.Driver
import com.android.tools.metalava.api.docplugin.AnnotationDocPlugin
import com.android.tools.metalava.api.reporter.ApiDiagnostic
import com.android.tools.metalava.cli.common.ARG_CLASS_PATH
import com.android.tools.metalava.cli.common.ARG_JDK_HOME
import com.android.tools.metalava.cli.common.ARG_SOURCE_PATH
import com.android.tools.metalava.cli.common.ExecutionEnvironment
import com.android.tools.metalava.cli.common.TestEnvironment
import com.android.tools.metalava.cli.compatibility.ARG_CHECK_COMPATIBILITY_API_RELEASED
import com.android.tools.metalava.model.ModelOptions
import com.android.tools.metalava.model.source.SourceModelProvider
import com.android.tools.metalava.reporter.Report
import com.android.tools.metalava.reporter.ReporterEnvironment
import com.android.tools.metalava.reporter.Severity
import com.android.tools.metalava.reporter.toApiDiagnostic
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.nio.file.Files
import java.nio.file.Path

/**
 * Hermetic test fixture for [AnnotationDocPlugin] authors.
 *
 * Executes Metalava's real `DocAnalyzer`, conditional Javadoc evaluation, link validation, and doc
 * stub writer against Java and Kotlin sources without requiring any dependency on Metalava's
 * internal `:metalava-testing` module.
 */
class DocPluginTestFixture private constructor() {

    /** An `AndroidManifest.xml` input provided either inline or from an existing [File]. */
    private sealed interface ManifestInput {
        data class Content(val xml: String) : ManifestInput

        data class ExistingFile(val file: File) : ManifestInput
    }

    /** Fluent builder configuring a single hermetic Metalava doc-stubs test run. */
    class Builder {
        private val plugins = mutableListOf<AnnotationDocPlugin>()
        private val pluginJars = mutableListOf<File>()
        private val sources = mutableListOf<DocPluginTestSource>()
        private val pluginOptions = linkedMapOf<String, MutableMap<String, String>>()
        private val apiFlags = linkedMapOf<String, Boolean>()
        private val apiVersionLabels = linkedMapOf<String, String>()
        private val manifests = mutableListOf<ManifestInput>()
        private var surface: DocPluginTestSurface? = null
        private val classpath = mutableListOf<File>()
        private val extraArgs = mutableListOf<String>()

        /** Registers an in-process [AnnotationDocPlugin] to run during doc enhancement. */
        fun plugin(plugin: AnnotationDocPlugin): Builder = apply { plugins.add(plugin) }

        /** Registers multiple in-process [AnnotationDocPlugin]s in declared execution order. */
        fun plugins(plugins: List<AnnotationDocPlugin>): Builder = apply {
            this.plugins.addAll(plugins)
        }

        /** Registers a compiled plugin JAR to load via `--doc-plugin`. */
        fun pluginJar(jar: File): Builder = apply { pluginJars.add(jar) }

        /** Adds a Java or Kotlin source file to analyze. */
        fun source(source: DocPluginTestSource): Builder = apply { sources.add(source) }

        /** Adds Java or Kotlin source files to analyze. */
        fun sources(vararg sources: DocPluginTestSource): Builder = apply {
            this.sources.addAll(sources)
        }

        /** Adds Java or Kotlin source files to analyze. */
        fun sources(sources: List<DocPluginTestSource>): Builder = apply {
            this.sources.addAll(sources)
        }

        /** Configures a `--doc-plugin-option <pluginId>:<key>=<value>` option. */
        fun pluginOption(pluginId: String, key: String, value: String): Builder = apply {
            pluginOptions.getOrPut(pluginId) { linkedMapOf() }[key] = value
        }

        /** Configures multiple `--doc-plugin-option` entries for [pluginId]. */
        fun pluginOptions(pluginId: String, options: Map<String, String>): Builder = apply {
            pluginOptions.getOrPut(pluginId) { linkedMapOf() }.putAll(options)
        }

        /**
         * Configures a feature flag's enabled state (`true` -> finalized/enabled, `false` ->
         * reverted/disabled).
         *
         * @param qualifiedFlagName dot-separated flag name, e.g. `"test.pkg.my_flag"`.
         * @param enabled `true` if the flag is enabled/finalized, `false` if reverted/disabled.
         */
        fun apiFlag(qualifiedFlagName: String, enabled: Boolean): Builder = apply {
            apiFlags[qualifiedFlagName] = enabled
        }

        /** Configures multiple feature flags (`qualifiedFlagName -> enabled`). */
        fun apiFlags(flags: Map<String, Boolean>): Builder = apply { apiFlags.putAll(flags) }

        /**
         * Configures a `--api-version-label <version>:<label>` mapping (for example,
         * `apiVersionLabel("36.0", "Baklava")` or `apiVersionLabel("10000", "CinnamonBun")`).
         */
        fun apiVersionLabel(version: String, label: String): Builder = apply {
            apiVersionLabels[version] = label
        }

        /** Configures multiple `--api-version-label` mappings (`version -> label`). */
        fun apiVersionLabels(labels: Map<String, String>): Builder = apply {
            apiVersionLabels.putAll(labels)
        }

        /**
         * Configures an `AndroidManifest.xml` file with inline XML [content] via `--manifest`.
         *
         * Can be called multiple times (and interleaved with `manifest(File)`) to supply multiple
         * manifests in declaration order.
         */
        fun manifest(content: String): Builder = apply {
            manifests.add(ManifestInput.Content(content))
        }

        /**
         * Configures an existing `AndroidManifest.xml` [file] via `--manifest`.
         *
         * Can be called multiple times (and interleaved with `manifest(String)`) to supply multiple
         * manifests in declaration order.
         */
        fun manifest(file: File): Builder = apply {
            manifests.add(ManifestInput.ExistingFile(file))
        }

        /** Selects an API surface preset (`PUBLIC` or `SYSTEM`). */
        fun surface(surface: DocPluginTestSurface): Builder = apply { this.surface = surface }

        /**
         * Selects an API surface preset by name (`"public"` or `"system"`).
         *
         * @throws IllegalArgumentException if [surfaceName] is not a supported surface preset.
         */
        fun surface(surfaceName: String): Builder = apply {
            surface =
                DocPluginTestSurface.entries.firstOrNull { it.surfaceName == surfaceName }
                    ?: throw IllegalArgumentException(
                        "Unsupported surface '$surfaceName'; expected one of " +
                            DocPluginTestSurface.entries.joinToString(", ") {
                                "'${it.surfaceName}'"
                            }
                    )
        }

        /** Adds JARs or class directories to Metalava's `--classpath`. */
        fun classpath(vararg entries: File): Builder = apply { classpath.addAll(entries) }

        /** Adds JARs or class directories to Metalava's `--classpath`. */
        fun classpath(entries: List<File>): Builder = apply { classpath.addAll(entries) }

        /** Appends raw CLI arguments to the Metalava invocation. */
        fun extraArgs(vararg args: String): Builder = apply { extraArgs.addAll(args) }

        /** Executes Metalava and returns the generated doc stubs, diagnostics, and output. */
        fun run(): DocPluginTestResult {
            val workDir = Files.createTempDirectory("metalava-doc-plugin-test-").toFile()
            try {
                return executeIn(workDir)
            } finally {
                workDir.deleteRecursively()
            }
        }

        private fun executeIn(workDir: File): DocPluginTestResult {
            val srcDir = File(workDir, "src").apply { mkdirs() }
            val supportSrcDir = File(workDir, "support-src").apply { mkdirs() }
            val stubsDir = File(workDir, "stubs").apply { mkdirs() }

            val writtenSourceFiles = mutableListOf<File>()
            val existingRelativePaths = mutableSetOf<String>()
            for (source in sources) {
                require(existingRelativePaths.add(source.relativePath)) {
                    "Duplicate source relativePath: '${source.relativePath}'"
                }
                val target = File(srcDir, source.relativePath)
                target.parentFile.mkdirs()
                target.writeText(source.content)
                writtenSourceFiles.add(target)
            }

            val args = mutableListOf<String>()
            args.add(ARG_JDK_HOME)
            args.add(System.getProperty("java.home"))

            val hasSupportSources =
                writeSupportAnnotations(
                    supportSrcDir = supportSrcDir,
                    existingRelativePaths = existingRelativePaths,
                )

            args.add(ARG_SOURCE_PATH)
            args.add(
                if (hasSupportSources) {
                    "${srcDir.path}${File.pathSeparator}${supportSrcDir.path}"
                } else {
                    srcDir.path
                }
            )

            if (classpath.isNotEmpty()) {
                args.add(ARG_CLASS_PATH)
                args.add(classpath.joinToString(File.pathSeparator) { it.path })
            }

            val configXml = buildConfigXml()
            if (configXml != null) {
                val configFile = File(workDir, "config.xml").apply { writeText(configXml) }
                args.add(ARG_CONFIG_FILE)
                args.add(configFile.path)
            }

            surface?.let { selectedSurface ->
                args.add(ARG_API_SURFACE)
                args.add(selectedSurface.surfaceName)
            }

            // Provide an empty previously-released API file when flags are configured so reverted
            // `@FlaggedApi` items revert cleanly without emitting `NoPreviouslyReleasedApi`.
            if (apiFlags.isNotEmpty()) {
                val emptyReleased =
                    File(workDir, "released-api.txt").apply {
                        writeText("// Signature format: 5.0\n")
                    }
                args.add(ARG_CHECK_COMPATIBILITY_API_RELEASED)
                args.add(emptyReleased.path)
            }

            for (jar in pluginJars) {
                args.add(ARG_DOC_PLUGIN)
                args.add(jar.path)
            }

            for ((pluginId, options) in pluginOptions) {
                for ((key, value) in options) {
                    args.add(ARG_DOC_PLUGIN_OPTION)
                    args.add("$pluginId:$key=$value")
                }
            }

            for ((version, label) in apiVersionLabels) {
                args.add(ARG_API_VERSION_LABEL)
                args.add("$version:$label")
            }

            var inlineManifestCount = 0
            for (manifestInput in manifests) {
                val manifestFile =
                    when (manifestInput) {
                        is ManifestInput.Content -> {
                            inlineManifestCount++
                            val fileName =
                                if (inlineManifestCount == 1) "manifest.xml"
                                else "manifest-$inlineManifestCount.xml"
                            File(workDir, fileName).apply {
                                writeText(manifestInput.xml.trimIndent())
                            }
                        }
                        is ManifestInput.ExistingFile -> manifestInput.file
                    }
                args.add(ARG_MANIFEST)
                args.add(manifestFile.path)
            }

            args.add(ARG_DOC_STUBS)
            args.add(stubsDir.path)

            args.addAll(extraArgs)
            for (sourceFile in writtenSourceFiles) {
                args.add(sourceFile.path)
            }

            val stdoutBuffer = StringWriter()
            val stderrBuffer = StringWriter()
            val recordedIssues = mutableListOf<String>()
            val recordedDiagnostics = mutableListOf<ApiDiagnostic>()
            val rootPath = workDir.toPath().toAbsolutePath().normalize()

            val reporterEnvironment =
                object : ReporterEnvironment {
                    override val rootFolder: Path = rootPath

                    override fun printReport(message: String, severity: Severity) {
                        recordedIssues.add(message.trim())
                    }

                    override fun printReport(
                        report: Report,
                        formattedMessage: String,
                        docUrl: String?,
                    ) {
                        val trimmed = formattedMessage.trim()
                        recordedIssues.add(trimmed)
                        if (report.issue != null) {
                            recordedDiagnostics.add(report.toApiDiagnostic(trimmed, docUrl))
                        }
                    }
                }

            val sourceModelProvider = SourceModelProvider.getImplementation("psi")
            val executionEnvironment =
                ExecutionEnvironment(
                    stdout = PrintWriter(stdoutBuffer),
                    stderr = PrintWriter(stderrBuffer),
                    reporterEnvironment = reporterEnvironment,
                    testEnvironment =
                        TestEnvironment(
                            skipEmitPackages = DEFAULT_SKIP_EMIT_PACKAGES,
                            sourceModelProvider = sourceModelProvider,
                            modelOptions = ModelOptions.empty,
                            docPlugins = plugins.toList(),
                        ),
                )

            val exitCode = Driver.run(executionEnvironment, args.toTypedArray())

            val generatedStubs = linkedMapOf<String, String>()
            if (stubsDir.isDirectory) {
                stubsDir
                    .walkTopDown()
                    .filter { it.isFile }
                    .sortedBy { it.relativeTo(stubsDir).invariantSeparatorsPath }
                    .forEach { file ->
                        val relPath = file.relativeTo(stubsDir).invariantSeparatorsPath
                        generatedStubs[relPath] = file.readText()
                    }
            }

            return DocPluginTestResult(
                stubs = generatedStubs,
                issues = recordedIssues.toList(),
                stdout = stdoutBuffer.toString(),
                stderr = stderrBuffer.toString(),
                exitCode = exitCode,
                diagnostics = recordedDiagnostics.toList(),
            )
        }

        /**
         * Writes minimal definitions of Android surface/flag annotations into [supportSrcDir] on
         * the source path when needed by [surface] or [apiFlags] and not already provided in
         * [sources].
         */
        private fun writeSupportAnnotations(
            supportSrcDir: File,
            existingRelativePaths: Set<String>,
        ): Boolean {
            var wroteAny = false

            fun writeIfMissing(relativePath: String, content: String) {
                if (relativePath in existingRelativePaths) return
                val file = File(supportSrcDir, relativePath)
                file.parentFile.mkdirs()
                file.writeText(content.trimIndent())
                wroteAny = true
            }

            if (surface != null) {
                writeIfMissing(
                    "android/annotation/Hide.java",
                    """
                        package android.annotation;

                        public @interface Hide {}
                    """,
                )
                writeIfMissing(
                    "android/annotation/SystemApi.java",
                    """
                        package android.annotation;

                        public @interface SystemApi {
                            enum Client {
                                PRIVILEGED_APPS,
                                MODULE_LIBRARIES,
                                SYSTEM_SERVER,
                            }
                            Client client() default Client.PRIVILEGED_APPS;
                        }
                    """,
                )
            }

            if (apiFlags.isNotEmpty()) {
                writeIfMissing(
                    "android/annotation/FlaggedApi.java",
                    """
                        package android.annotation;

                        public @interface FlaggedApi {
                            String value();
                        }
                    """,
                )
            }

            return wroteAny
        }

        /** Builds the optional Metalava XML config for [surface] and [apiFlags]. */
        private fun buildConfigXml(): String? {
            if (surface == null && apiFlags.isEmpty()) return null

            return buildString {
                appendLine("""<config xmlns="http://www.google.com/tools/metalava/config">""")
                if (surface != null) {
                    appendLine("  <api-surfaces>")
                    appendLine("""    <api-surface name="public">""")
                    appendLine("""      <selection-criteria unannotated="show">""")
                    appendLine(
                        """        <annotation-rule pattern="android.annotation.Hide" effect="hide"/>"""
                    )
                    appendLine("      </selection-criteria>")
                    appendLine("    </api-surface>")
                    appendLine("""    <api-surface name="system" extends="public">""")
                    appendLine("      <selection-criteria>")
                    appendLine(
                        """        <annotation-rule pattern="android.annotation.SystemApi(client=android.annotation.SystemApi.Client.PRIVILEGED_APPS)"/>"""
                    )
                    appendLine("      </selection-criteria>")
                    appendLine("    </api-surface>")
                    appendLine("  </api-surfaces>")
                }
                if (apiFlags.isNotEmpty()) {
                    appendLine("  <api-flags>")
                    for ((qualifiedName, enabled) in apiFlags) {
                        val lastDot = qualifiedName.lastIndexOf('.')
                        require(lastDot > 0 && lastDot < qualifiedName.lastIndex) {
                            "API flag name must be '<package>.<flag_name>', got '$qualifiedName'"
                        }
                        val pkg = qualifiedName.substring(0, lastDot)
                        val name = qualifiedName.substring(lastDot + 1)
                        val status = if (enabled) "enabled" else "disabled"
                        appendLine(
                            """    <api-flag package="$pkg" name="$name" mutability="immutable" status="$status"/>"""
                        )
                    }
                    appendLine("  </api-flags>")
                }
                appendLine("</config>")
            }
        }
    }

    companion object {
        private val DEFAULT_SKIP_EMIT_PACKAGES =
            listOf(
                "java.lang.",
                "java.util.",
                "java.io.",
                "kotlin.",
            )

        /** Creates a new [Builder] for configuring and executing a doc plugin test. */
        @JvmStatic fun builder(): Builder = Builder()

        /** Kotlin DSL entry point for configuring and executing a doc plugin test. */
        inline fun run(configure: Builder.() -> Unit): DocPluginTestResult =
            Builder().apply(configure).run()
    }
}
