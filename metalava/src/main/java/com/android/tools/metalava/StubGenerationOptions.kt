/*
 * Copyright (C) 2023 The Android Open Source Project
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

package com.android.tools.metalava

import com.android.tools.metalava.apilevels.ApiVersion
import com.android.tools.metalava.cli.common.MetalavaCliException
import com.android.tools.metalava.cli.common.MetalavaOptionGroup
import com.android.tools.metalava.cli.common.PreviouslyReleasedApi
import com.android.tools.metalava.cli.common.existingFile
import com.android.tools.metalava.cli.common.map
import com.android.tools.metalava.cli.common.newDir
import com.android.tools.metalava.doc.LoadedDocPlugins
import com.android.tools.metalava.manifest.Manifest
import com.android.tools.metalava.manifest.emptyManifest
import com.android.tools.metalava.model.Codebase
import com.android.tools.metalava.model.source.PackageFilter
import com.android.tools.metalava.model.text.SignatureFile
import com.android.tools.metalava.stub.StubGenerator
import com.android.tools.metalava.stub.StubWriterConfig
import com.github.ajalt.clikt.parameters.options.OptionWithValues
import com.github.ajalt.clikt.parameters.options.convert
import com.github.ajalt.clikt.parameters.options.flag
import com.github.ajalt.clikt.parameters.options.multiple
import com.github.ajalt.clikt.parameters.options.option
import com.github.ajalt.clikt.parameters.options.toMap
import com.github.ajalt.clikt.parameters.types.file
import java.io.File

private const val STUB_GENERATION_GROUP = "Stub Generation"

const val ARG_INCLUDE_ANNOTATIONS = "--include-annotations"
const val ARG_EXCLUDE_ALL_ANNOTATIONS = "--exclude-all-annotations"
const val ARG_STUBS = "--stubs"
const val ARG_DOC_STUBS = "--doc-stubs"
const val ARG_FORCE_CONVERT_TO_WARNING_NULLABILITY_ANNOTATIONS =
    "--force-convert-to-warning-nullability-annotations"
const val ARG_EXCLUDE_DOCUMENTATION_FROM_STUBS = "--exclude-documentation-from-stubs"
const val ARG_ENHANCE_DOCUMENTATION = "--enhance-documentation"
const val ARG_MIGRATE_NULLNESS = "--migrate-nullness"

const val ARG_APPLY_API_LEVELS = "--apply-api-levels"
const val ARG_API_VERSION_LABEL = "--api-version-label"
const val ARG_DOC_PLUGIN = "--doc-plugin"
const val ARG_DOC_PLUGIN_OPTION = "--doc-plugin-option"

class StubGenerationOptions :
    MetalavaOptionGroup(
        name = STUB_GENERATION_GROUP,
        help = "Options controlling the generation of stub files.",
    ) {
    private val stubsDir by
        option(
                ARG_STUBS,
                metavar = "<dir>",
                help =
                    """
                        Base directory to output the generated stub source files for the API, if
                        specified.

                        At most one of this and $ARG_DOC_STUBS can be provided.
                    """
                        .trimIndent(),
            )
            .newDir()

    /**
     * If set, a directory to write documentation stub files to. Corresponds to the --doc-stubs
     * flag.
     */
    private val docStubsDir by
        option(
                ARG_DOC_STUBS,
                metavar = "<dir>",
                help =
                    """
                        Generate documentation stub source files for the API. Documentation stub
                        files are similar to regular stub files, but there are some differences. For
                        example, in the stub files, we'll use special annotations like
                        @RecentlyNonNull instead of @NonNull to indicate that an element is recently
                        marked as non null, whereas in the documentation stubs we'll just list this
                        as @NonNull. Another difference is that items annotated with a
                        `<api-surfaces>/<doc-only>` configured annotation are included in
                        documentation stubs, but not regular stubs, etc.

                        At most one of this and $ARG_STUBS can be provided.
                    """
                        .trimIndent(),
            )
            .newDir()

    private val includeAnnotations by
        option(
                ARG_INCLUDE_ANNOTATIONS,
                help = "Include/exclude annotations such as @Nullable in/from the stub files.",
            )
            .flag(
                ARG_EXCLUDE_ALL_ANNOTATIONS,
                default = false,
                defaultForHelp = "exclude",
            )

    /**
     * Whether to exclude element documentation (javadoc and KDoc) from the generated stubs.
     * (Copyright notices are not affected by this, they are always included. Documentation stubs
     * (--doc-stubs) are not affected.)
     */
    private val excludeDocumentationFromStubs by
        option(
                ARG_EXCLUDE_DOCUMENTATION_FROM_STUBS,
                help =
                    """
                        Exclude element documentation (javadoc and kdoc) from the generated stubs.
                        Copyright notices are not affected by this, they are always included.
                        Documentation stubs ($ARG_DOC_STUBS) are not affected either.
                    """
                        .trimIndent(),
            )
            .flag(
                default = false,
                defaultForHelp = "exclude",
            )

    /**
     * Enhance documentation in various ways, for example auto-generating documentation based on
     * source annotations present in the code. This is implied by `--doc-stubs`.
     */
    private val enhanceDocumentation by
        option(
                ARG_ENHANCE_DOCUMENTATION,
                help =
                    """
                        Enhance documentation in various ways, for example auto-generating
                        documentation based on source annotations present in the code. This is
                        implied by $ARG_DOC_STUBS.
                    """
                        .trimIndent(),
            )
            .flag(
                default = false,
                defaultForHelp = "do not enhance unless $ARG_DOC_STUBS is specified",
            )

    /**
     * A [PreviouslyReleasedApi] used to determine whether to convert nullability annotations to a
     * special.
     */
    private val nullabilityConversionPreviouslyReleasedApi by
        option(
                ARG_MIGRATE_NULLNESS,
                metavar = "<api-file>",
                help =
                    """
                        Compare nullness information with the previous stable API
                        and mark newly annotated APIs as recently added. That replaces the
                        annotations with a special form of annotation that will cause the Kotlin
                        compiler to treat nullability issues as warnings not errors. The intent is
                        that this will make it possible to fix existing app code incrementally after
                        a release rather than having to fix it all at once.
                    """
                        .trimIndent()
            )
            .existingFile()
            .multiple()
            .map {
                PreviouslyReleasedApi.optionalPreviouslyReleasedApi(
                    ARG_MIGRATE_NULLNESS,
                    it,
                    onlyUseLastForMainApiSurface = false
                )
            }

    private val forceConvertToWarningNullabilityAnnotations by
        option(
                ARG_FORCE_CONVERT_TO_WARNING_NULLABILITY_ANNOTATIONS,
                metavar = "<package1:-package2:...>",
                help =
                    """
                        On every API declared in a class referenced by the given filter, makes
                        nullability issues appear to callers as warnings rather than errors by
                        replacing @Nullable/@NonNull in these APIs with
                        @RecentlyNullable/@RecentlyNonNull.

                        See `metalava help package-filters` for more information.
                    """
                        .trimIndent()
            )
            .convert { PackageFilter.parse(it) }

    private val applyApiLevelsXmlFile: File? by
        option(
                ARG_APPLY_API_LEVELS,
                metavar = "<api-versions.xml>",
                help =
                    """
                        Reads an XML file containing API level descriptions and merges the
                        information into the documentation.
                    """
                        .trimIndent()
            )
            // Existence cannot be verified at this time as it may reference a file that this
            // invocation of Metalava will create. Instead, it must be verified when it is used.
            .file(canBeDir = false)

    /** External documentation plugin JARs loaded early and run during documentation enhancement. */
    internal val docPluginJars: List<File> by
        option(
                ARG_DOC_PLUGIN,
                metavar = "<jar>",
                help =
                    """
                        JAR file providing one or more `AnnotationDocPlugin` implementations via
                        `META-INF/services/com.android.tools.metalava.api.docplugin.AnnotationDocPlugin`.
                        Can be specified multiple times; plugins run in declared order during
                        documentation enhancement.
                    """
                        .trimIndent(),
            )
            .existingFile()
            .multiple()

    /** Parsed `--doc-plugin-option` entries supplied on the command line. */
    private val docPluginCliOptions: List<DocPluginOptionArg> by
        option(
                ARG_DOC_PLUGIN_OPTION,
                metavar = "<plugin-id>:<key>=<value>",
                help =
                    """
                        Passes a key-value option to the documentation plugin identified by
                        `<plugin-id>`. Can be specified multiple times. Overrides any option with
                        the same `<plugin-id>` and `<key>` from XML `<documentation><plugin>`
                        configuration.
                    """
                        .trimIndent(),
            )
            .docPluginOption()
            .multiple()

    /** Parsed `<plugin-id>:<key>=<value>` CLI option argument. */
    private data class DocPluginOptionArg(
        val pluginId: String,
        val key: String,
        val value: String,
    )

    /** Parse a `<plugin-id>:<key>=<value>` option value into a [DocPluginOptionArg]. */
    private fun OptionWithValues<String?, String, String>.docPluginOption() = convert { text ->
        val colonIndex = text.indexOf(':')
        if (colonIndex <= 0) {
            fail("Must be of the form <plugin-id>:<key>=<value> but found '$text'")
        }
        val pluginId = text.substring(0, colonIndex)
        val remainder = text.substring(colonIndex + 1)
        val equalsIndex = remainder.indexOf('=')
        if (equalsIndex <= 0) {
            fail("Must be of the form <plugin-id>:<key>=<value> but found '$text'")
        }
        val key = remainder.substring(0, equalsIndex)
        val value = remainder.substring(equalsIndex + 1)
        if (pluginId.any { it.isWhitespace() || it == '=' }) {
            fail("Invalid plugin id '$pluginId' in '$text'")
        }
        if (key.any { it.isWhitespace() }) {
            fail("Invalid option key '$key' in '$text'")
        }
        DocPluginOptionArg(pluginId, key, value)
    }

    /** A map from [ApiVersion] to a [String] label. */
    private val apiVersionToLabel by
        option(
                ARG_API_VERSION_LABEL,
                metavar = "<api-version>:<label>",
                help =
                    """
                        Specifies a label to use in place of the `<api-version>` when augmenting the
                        Javadoc to include information about the history of an API item, e.g. in
                        `@apiSince` and `@deprecatedSince` doc tags. This can be specified multiple
                        times to provide labels for multiple different versions.

                        See $ARG_API_VERSION_FOR_SOURCES for acceptable `<api-version>`s.

                        This only has an effect when generating doc stubs, or enhancing the javadoc
                        of normal stubs. It has no effect on the generation of the API history.
                    """
                        .trimIndent(),
            )
            .apiVersionToLabel()
            .multiple()
            .toMap()

    /** Convert an option value to a [Pair] of [ApiVersion] and [String]. */
    private fun OptionWithValues<String?, String, String>.apiVersionToLabel() = convert { text ->
        // Split the value at the first `:` only.
        val parts = text.split(':', limit = 2)
        if (parts.size != 2) {
            error("Must be of the form <version>:<label> but found '$text'")
        }
        val (version, label) = parts
        ApiVersion.fromString(version) to label
    }

    /**
     * Get label for [version].
     *
     * Checks the [apiVersionToLabel] map first and if a label was found for [version] then returns
     * it. Otherwise, use [version]'s [ApiVersion.toString] value.
     */
    internal fun getApiVersionLabel(version: ApiVersion): String =
        apiVersionToLabel[version] ?: version.toString()

    /**
     * Construct a [StubGenerator.Config] based on these options.
     *
     * @param signatureFileLoader Function used to load the [PreviouslyReleasedApi] signature files
     *   configured via [ARG_MIGRATE_NULLNESS].
     * @param javaRecordClasses Whether the target language level supports Java `record` classes.
     * @param javaSealedClasses Whether the target language level supports Java `sealed` classes.
     * @param docPluginConfigOptions Documentation plugin options loaded from XML
     *   `<documentation><plugin>` configuration files, overridden by any matching
     *   [ARG_DOC_PLUGIN_OPTION] CLI flags.
     * @param manifest Parsed `AndroidManifest.xml` file(s) supplied via `--manifest`, exposed to
     *   documentation plugins for permission metadata lookups.
     * @param loadedDocPlugins Pre-loaded documentation plugins from
     *   [com.android.tools.metalava.cli.common.DriverCommand], or `null` to load on demand inside
     *   [com.android.tools.metalava.doc.DocAnalyzer].
     */
    internal fun generatorConfig(
        signatureFileLoader: (List<SignatureFile>) -> Codebase = {
            error("unsupported signature file loading")
        },
        javaRecordClasses: Boolean = false,
        javaSealedClasses: Boolean = false,
        docPluginConfigOptions: Map<String, Map<String, String>> = emptyMap(),
        manifest: Manifest = emptyManifest,
        loadedDocPlugins: LoadedDocPlugins? = null,
    ): StubGenerator.Config {
        // Always include documentations in the doc stubs and include documentation in the normal
        // stubs unless explicitly excluded.
        val includeDocumentationInStubs = !excludeDocumentationFromStubs || docStubsDir != null

        val stubsDir =
            when {
                stubsDir == null -> docStubsDir
                docStubsDir == null -> stubsDir
                else -> {
                    throw MetalavaCliException(
                        "Cannot use $ARG_STUBS and $ARG_DOC_STUBS, they are mutually exclusive"
                    )
                }
            }

        // Check to make sure that the ARG_APPLY_API_LEVELS file exists before it is used.
        val apiVersionsXmlFile =
            applyApiLevelsXmlFile?.also { file ->
                if (!file.exists() || !file.canRead())
                    throw MetalavaCliException(
                        "$ARG_APPLY_API_LEVELS file '$file' does not exist or is not readable"
                    )
            }

        val mergedDocPluginOptions = linkedMapOf<String, MutableMap<String, String>>()
        for ((pluginId, options) in docPluginConfigOptions) {
            mergedDocPluginOptions.getOrPut(pluginId) { linkedMapOf() }.putAll(options)
        }
        val cliPluginIds = linkedSetOf<String>()
        for ((pluginId, key, value) in docPluginCliOptions) {
            cliPluginIds.add(pluginId)
            mergedDocPluginOptions.getOrPut(pluginId) { linkedMapOf() }[key] = value
        }

        return StubGenerator.Config(
            // Create configuration for StubWriter.
            stubWriterConfig =
                StubWriterConfig(
                    includeDocumentationInStubs = includeDocumentationInStubs,
                    javaRecordClasses = javaRecordClasses,
                    javaSealedClasses = javaSealedClasses,
                ),

            // Enhance the documentation if explicitly requested of generating the doc stubs.
            enhanceDocumentation = enhanceDocumentation || docStubsDir != null,

            // Documentation stubs are only written when ARG_DOC_STUBS is specified.
            isDocStubs = docStubsDir != null,

            // Specify the stubs directory, may be null.
            stubsDir = stubsDir,

            // Specify whether annotations should be included.
            generateAnnotations = includeAnnotations,

            // Provide config needed to migrate nullability information.
            nullabilityConversionPreviouslyReleasedCodebase =
                nullabilityConversionPreviouslyReleasedApi?.let { previouslyReleasedApi ->
                    { previouslyReleasedApi.load(signatureFileLoader) }
                },
            nullabilityConversionPackageFilter = forceConvertToWarningNullabilityAnnotations,

            // Provide config needed to apply API versions to the documentation.
            apiVersionsXmlFile = apiVersionsXmlFile,

            // Provide access to any custom labels that have been defined.
            apiVersionLabelProvider = ::getApiVersionLabel,
            docPluginJars = docPluginJars,
            loadedDocPlugins = loadedDocPlugins,
            docPluginOptions = mergedDocPluginOptions.mapValues { (_, options) -> options.toMap() },
            docPluginCliOptionIds = cliPluginIds,
            manifest = manifest,
        )
    }
}
