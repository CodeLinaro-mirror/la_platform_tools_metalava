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

package com.android.tools.metalava.doc

import com.android.tools.metalava.ARG_DOC_PLUGIN_OPTION
import com.android.tools.metalava.CUR_DEVELOPMENT_SDK
import com.android.tools.metalava.api.docplugin.AnnotationDocPlugin
import com.android.tools.metalava.api.docplugin.AnnotationDocSession
import com.android.tools.metalava.api.docplugin.DocLookupContext
import com.android.tools.metalava.api.docplugin.DocOutputSink
import com.android.tools.metalava.api.docplugin.DocPlacement
import com.android.tools.metalava.api.docplugin.DocPluginInitContext
import com.android.tools.metalava.api.model.ApiAnnotation
import com.android.tools.metalava.api.model.ApiClass
import com.android.tools.metalava.api.model.ApiClassType
import com.android.tools.metalava.api.model.ApiField
import com.android.tools.metalava.api.model.ApiItem
import com.android.tools.metalava.api.model.ApiType
import com.android.tools.metalava.api.model.ApiTypeAlias
import com.android.tools.metalava.api.reporter.ApiIssue
import com.android.tools.metalava.apilevels.ApiVersion
import com.android.tools.metalava.cli.common.cliError
import com.android.tools.metalava.doc.linkToClass as docLinkToClass
import com.android.tools.metalava.doc.linkToField as docLinkToField
import com.android.tools.metalava.doc.linkToMethod as docLinkToMethod
import com.android.tools.metalava.manifest.Manifest
import com.android.tools.metalava.manifest.emptyManifest
import com.android.tools.metalava.model.AnnotationItem
import com.android.tools.metalava.model.ClassItem
import com.android.tools.metalava.model.ClassKind
import com.android.tools.metalava.model.ClassOrigin
import com.android.tools.metalava.model.ClassTypeItem
import com.android.tools.metalava.model.Codebase
import com.android.tools.metalava.model.FieldItem
import com.android.tools.metalava.model.Item
import com.android.tools.metalava.model.MethodItem
import com.android.tools.metalava.model.ParameterItem
import com.android.tools.metalava.model.RecordComponentItem
import com.android.tools.metalava.model.SelectableItem
import com.android.tools.metalava.model.annotation.binding.bindTo
import com.android.tools.metalava.model.asApiTypeAlias
import com.android.tools.metalava.model.unwrapClassItem
import com.android.tools.metalava.reporter.Issues
import com.android.tools.metalava.reporter.Reportable
import com.android.tools.metalava.reporter.Reporter
import java.io.File

/**
 * Manages the per-invocation lifecycle of all active [AnnotationDocPlugin]s and their
 * [AnnotationDocSession]s during a [DocAnalyzer] run.
 *
 * Closing this runtime deterministically closes every active session in reverse creation order
 * before closing any backing [ownedResource] (when the runtime itself loaded the plugins).
 */
internal class DocPluginRuntime
private constructor(
    private val ownedResource: AutoCloseable?,
    private val sessions: List<ActivePluginSession>,
    private val sessionsByAnnotation: Map<String, List<ActivePluginSession>>,
) : AutoCloseable {

    /** Active per-invocation plugin session paired with its scoped [DocLookupContextImpl]. */
    private class ActivePluginSession(
        val pluginId: String,
        val session: AnnotationDocSession,
        val lookupContext: DocLookupContextImpl,
    )

    /** Returns `true` if a documentation plugin with [pluginId] is active in this runtime. */
    fun hasPlugin(pluginId: String): Boolean = sessions.any { it.pluginId == pluginId }

    /** Returns `true` if any active documentation plugin handles [qualifiedName]. */
    fun handlesAnnotation(qualifiedName: String): Boolean = qualifiedName in sessionsByAnnotation

    /**
     * Dispatches [annotation] on [item] to all plugins registered for
     * [AnnotationItem.qualifiedName] in declared plugin order.
     */
    fun process(annotation: AnnotationItem, item: Item, reporter: Reporter) {
        val matching = sessionsByAnnotation[annotation.qualifiedName] ?: return
        val apiTarget: ApiItem =
            if (item is ClassItem && item.classKind == ClassKind.TYPEALIAS) {
                item.asApiTypeAlias()
            } else {
                item
            }
        for (active in matching) {
            val sink = DocOutputSinkImpl(item, active.pluginId, reporter)
            active.lookupContext.withCurrentTarget(item) {
                active.session.process(annotation, apiTarget, active.lookupContext, sink)
            }
        }
    }

    override fun close() {
        var firstError: Throwable? = null
        // Close sessions in reverse creation order before closing plugin ClassLoaders so session
        // cleanup can still load classes from its JAR if needed.
        for (active in sessions.asReversed()) {
            try {
                active.session.close()
            } catch (t: Throwable) {
                if (firstError == null) firstError = t else firstError.addSuppressed(t)
            }
        }
        if (ownedResource != null) {
            try {
                ownedResource.close()
            } catch (t: Throwable) {
                if (firstError == null) firstError = t else firstError.addSuppressed(t)
            }
        }
        if (firstError != null) {
            throw firstError
        }
    }

    companion object {
        private val EMPTY =
            DocPluginRuntime(
                ownedResource = null,
                sessions = emptyList(),
                sessionsByAnnotation = emptyMap(),
            )

        /**
         * Opens per-invocation sessions for already-loaded [loadedDocPlugins] without taking
         * ownership of [loadedDocPlugins]'s underlying class loaders (so [close] only closes the
         * opened [AnnotationDocSession]s).
         */
        fun openLoaded(
            codebase: Codebase,
            reporter: Reporter,
            loadedDocPlugins: LoadedDocPlugins,
            pluginOptions: Map<String, Map<String, String>>,
            cliOptionPluginIds: Set<String>,
            apiVersionLabelProvider: ApiVersionLabelProvider = ApiVersion::toString,
            manifest: Manifest = emptyManifest,
        ): DocPluginRuntime =
            openFromLoaded(
                codebase = codebase,
                reporter = reporter,
                loadedDocPlugins = loadedDocPlugins,
                ownedResource = null,
                pluginOptions = pluginOptions,
                cliOptionPluginIds = cliOptionPluginIds,
                apiVersionLabelProvider = apiVersionLabelProvider,
                manifest = manifest,
            )

        /**
         * Loads plugins from [pluginJars], validates them together with [extraPlugins] and
         * [cliOptionPluginIds], and opens per-invocation sessions with [pluginOptions].
         *
         * If any validation or initialization error occurs, any already-opened sessions and class
         * loaders are closed before throwing.
         */
        fun open(
            codebase: Codebase,
            reporter: Reporter,
            pluginJars: List<File>,
            extraPlugins: List<AnnotationDocPlugin>,
            pluginOptions: Map<String, Map<String, String>>,
            cliOptionPluginIds: Set<String>,
            apiVersionLabelProvider: ApiVersionLabelProvider = ApiVersion::toString,
            manifest: Manifest = emptyManifest,
        ): DocPluginRuntime {
            if (pluginJars.isEmpty() && extraPlugins.isEmpty() && cliOptionPluginIds.isEmpty()) {
                return EMPTY
            }

            val loadedDocPlugins = DocPluginLoader.loadAll(pluginJars, extraPlugins)
            return openFromLoaded(
                codebase = codebase,
                reporter = reporter,
                loadedDocPlugins = loadedDocPlugins,
                ownedResource = loadedDocPlugins,
                pluginOptions = pluginOptions,
                cliOptionPluginIds = cliOptionPluginIds,
                apiVersionLabelProvider = apiVersionLabelProvider,
                manifest = manifest,
            )
        }

        private fun openFromLoaded(
            codebase: Codebase,
            reporter: Reporter,
            loadedDocPlugins: LoadedDocPlugins,
            ownedResource: AutoCloseable?,
            pluginOptions: Map<String, Map<String, String>>,
            cliOptionPluginIds: Set<String>,
            apiVersionLabelProvider: ApiVersionLabelProvider,
            manifest: Manifest,
        ): DocPluginRuntime {
            if (loadedDocPlugins.plugins.isEmpty() && cliOptionPluginIds.isEmpty()) {
                ownedResource?.close()
                return EMPTY
            }

            val activeSessions = mutableListOf<ActivePluginSession>()

            try {
                val allPlugins = loadedDocPlugins.plugins
                val seenIds = allPlugins.mapTo(mutableSetOf()) { it.id }
                val unknownOptionIds = cliOptionPluginIds.filter { it !in seenIds }
                if (unknownOptionIds.isNotEmpty()) {
                    val unknownList = unknownOptionIds.joinToString(", ") { "'$it'" }
                    val loadedDescription =
                        if (seenIds.isEmpty()) {
                            "no documentation plugins were loaded"
                        } else {
                            "loaded plugins: ${seenIds.sorted().joinToString(", ") { "'$it'" }}"
                        }
                    cliError(
                        "Unknown documentation plugin id(s) in $ARG_DOC_PLUGIN_OPTION: " +
                            "$unknownList ($loadedDescription)."
                    )
                }

                val configErrors = mutableListOf<String>()
                val sessionsByAnnotation = linkedMapOf<String, MutableList<ActivePluginSession>>()

                for (plugin in allPlugins) {
                    val initContext =
                        DocPluginInitContextImpl(
                            pluginId = plugin.id,
                            options = pluginOptions[plugin.id].orEmpty(),
                            hasManifest = !manifest.isEmpty(),
                            configErrors = configErrors,
                        )
                    val session = plugin.createSession(initContext)
                    val active =
                        ActivePluginSession(
                            pluginId = plugin.id,
                            session = session,
                            lookupContext =
                                DocLookupContextImpl(
                                    pluginId = plugin.id,
                                    codebase = codebase,
                                    reporter = reporter,
                                    apiVersionLabelProvider = apiVersionLabelProvider,
                                    manifest = manifest,
                                    ownedIssues =
                                        loadedDocPlugins.issuesByPluginId[plugin.id].orEmpty(),
                                ),
                        )
                    activeSessions.add(active)
                    for (annotationName in plugin.supportedAnnotations) {
                        sessionsByAnnotation
                            .getOrPut(annotationName) { mutableListOf() }
                            .add(active)
                    }
                }

                if (configErrors.isNotEmpty()) {
                    cliError(
                        "Documentation plugin configuration error(s):\n" +
                            configErrors.joinToString("\n") { "    $it" }
                    )
                }

                return DocPluginRuntime(
                    ownedResource = ownedResource,
                    sessions = activeSessions,
                    sessionsByAnnotation = sessionsByAnnotation,
                )
            } catch (t: Throwable) {
                for (active in activeSessions.asReversed()) {
                    try {
                        active.session.close()
                    } catch (suppressed: Throwable) {
                        t.addSuppressed(suppressed)
                    }
                }
                if (ownedResource != null) {
                    try {
                        ownedResource.close()
                    } catch (suppressed: Throwable) {
                        t.addSuppressed(suppressed)
                    }
                }
                throw t
            }
        }
    }
}

/** Metalava implementation of [DocPluginInitContext] scoped to a single plugin ID. */
private class DocPluginInitContextImpl(
    private val pluginId: String,
    private val options: Map<String, String>,
    private val hasManifest: Boolean,
    private val configErrors: MutableList<String>,
) : DocPluginInitContext {
    override fun stringOption(key: String): String? = options[key]

    override fun fileOption(key: String): File? {
        val rawPath = options[key] ?: return null
        val file = File(rawPath)
        if (!file.isFile || !file.canRead()) {
            reportConfigError(
                "Option '$key' points to '$rawPath', which does not exist or is not a readable " +
                    "file."
            )
            return null
        }
        return file
    }

    override fun hasManifest(): Boolean = hasManifest

    override fun reportConfigError(message: String) {
        configErrors.add("[$pluginId] $message")
    }
}

/**
 * Metalava implementation of [DocLookupContext] scoped to a single [pluginId] and active
 * [codebase].
 */
private class DocLookupContextImpl(
    private val pluginId: String,
    private val codebase: Codebase,
    private val reporter: Reporter,
    private val apiVersionLabelProvider: ApiVersionLabelProvider,
    private val manifest: Manifest,
    private val ownedIssues: Map<ApiIssue, Issues.Issue>,
) : DocLookupContext {
    /**
     * Item currently being processed by [AnnotationDocSession.process], used to anchor diagnostics
     * from methods that do not take an explicit target item (such as [apiVersionLabel]).
     */
    private var currentTarget: Item? = null

    /** Executes [block] with [target] recorded as the active item for diagnostics. */
    inline fun withCurrentTarget(target: Item, block: () -> Unit) {
        val previous = currentTarget
        currentTarget = target
        try {
            block()
        } finally {
            currentTarget = previous
        }
    }

    /** Verifies [apiItem] is an internal [Item] belonging to the active [codebase]. */
    private fun requireActiveItem(apiItem: ApiItem): Item {
        val item =
            (apiItem as? Item)
                ?: (apiItem as? ApiTypeAlias)?.unwrapClassItem()
                ?: throw IllegalArgumentException("ApiItem was not produced by Metalava: $apiItem")
        require(item.codebase === codebase) {
            "ApiItem does not belong to the active Metalava codebase: $item"
        }
        return item
    }

    /** Verifies [apiField] is an internal [FieldItem] belonging to the active [codebase]. */
    private fun requireActiveField(apiField: ApiField): FieldItem {
        val item = requireActiveItem(apiField)
        return item as? FieldItem
            ?: throw IllegalArgumentException("ApiField was not produced by Metalava: $apiField")
    }

    /**
     * Verifies [apiAnnotation] is an internal [AnnotationItem] belonging to the active [codebase]
     * when its `annotationContext` is a [Codebase].
     */
    private fun requireActiveAnnotation(apiAnnotation: ApiAnnotation): AnnotationItem {
        val annotationItem =
            apiAnnotation as? AnnotationItem
                ?: throw IllegalArgumentException(
                    "ApiAnnotation was not produced by Metalava: $apiAnnotation"
                )
        if (annotationItem.annotationContext is Codebase) {
            require(annotationItem.annotationContext === codebase) {
                // Use qualifiedName rather than toString() so a stale PSI annotation from a
                // disposed invocation does not throw PsiInvalidElementAccessException.
                "ApiAnnotation does not belong to the active Metalava codebase: " +
                    "@${annotationItem.qualifiedName}"
            }
        }
        return annotationItem
    }

    override fun findClass(qualifiedName: String): ApiClass? =
        codebase.findClass(qualifiedName)?.takeIf {
            it.origin != ClassOrigin.CLASS_PATH && it.classKind != ClassKind.TYPEALIAS
        }

    override fun resolveClass(erasedName: String): ApiClass? =
        codebase.resolveClass(erasedName)?.takeIf { it.classKind != ClassKind.TYPEALIAS }

    override fun resolveClass(type: ApiType): ApiClass? =
        when (type) {
            is ClassTypeItem -> type.resolveClass(codebase)
            is ApiClassType -> codebase.resolveClass(type.qualifiedName)
            else -> null
        }?.takeIf { it.classKind != ClassKind.TYPEALIAS }

    override fun <T : Any> bind(
        annotation: ApiAnnotation,
        target: ApiItem,
        clazz: Class<T>,
    ): T? {
        val item = requireActiveItem(target)
        val annotationItem = requireActiveAnnotation(annotation)
        return annotationItem.bindTo(clazz.kotlin, item) { message -> reportError(target, message) }
    }

    override fun linkToField(
        from: ApiItem,
        field: ApiField,
        label: String?,
        onHidden: () -> String,
    ): String = docLinkToField(requireActiveItem(from), requireActiveField(field), label, onHidden)

    override fun linkToClass(
        from: ApiItem,
        qualifiedClassName: String,
        label: String?,
        onHidden: () -> String,
    ): String = docLinkToClass(requireActiveItem(from), qualifiedClassName, label, onHidden)

    override fun linkToMethod(
        from: ApiItem,
        qualifiedClassName: String,
        methodName: String,
        erasedParameterTypes: List<String>,
        label: String?,
        onHidden: () -> String,
    ): String =
        docLinkToMethod(
            from = requireActiveItem(from),
            qualifiedClassName = qualifiedClassName,
            methodName = methodName,
            parameters = erasedParameterTypes.joinToString(", "),
            label = label,
            alternate = onHidden,
        )

    override fun isFlagReverted(flagName: String): Boolean {
        val apiFlags = codebase.config.apiFlags ?: return false
        return apiFlags[flagName].action.revert
    }

    override fun permissionProtectionLevel(permissionName: String): String? =
        if (manifest.isEmpty()) null else manifest.getPermissionLevel(permissionName)

    override fun apiVersionLabel(apiVersion: String): String {
        val parsed =
            ApiVersion.fromStringOrNull(apiVersion)
                ?: run {
                    reporter.report(
                        DocPluginIssues.DOC_PLUGIN_ERROR,
                        currentTarget as Reportable?,
                        "[$pluginId] Invalid API version '$apiVersion'",
                    )
                    return apiVersion
                }
        return apiVersionLabelProvider(parsed)
    }

    override fun unfinalizedApiVersionLabel(): String =
        apiVersionLabelProvider(UNFINALIZED_API_VERSION)

    override fun ifFlag(flagFieldRef: String, thenDoc: String, elseDoc: String?): String =
        if (elseDoc == null) {
            "{@if (flag($flagFieldRef)) {$thenDoc}}"
        } else {
            "{@if (flag($flagFieldRef)) {$thenDoc} else {$elseDoc}}"
        }

    override fun ifSurface(surfaceName: String, thenDoc: String, elseDoc: String?): String =
        if (elseDoc == null) {
            "{@if (surface(\"$surfaceName\")) {$thenDoc}}"
        } else {
            "{@if (surface(\"$surfaceName\")) {$thenDoc} else {$elseDoc}}"
        }

    override fun ifFlagBlock(flagFieldRef: String, thenTags: String, elseTags: String?): String =
        buildString {
            append("@if (flag(")
            append(flagFieldRef)
            append(")) {\n")
            append(formatBlockTagsForIfBranch(thenTags))
            append("\n}")
            if (elseTags != null) {
                append(" else {\n")
                append(formatBlockTagsForIfBranch(elseTags))
                append("\n}")
            }
        }

    override fun report(issue: ApiIssue, target: ApiItem, message: String) {
        val item = requireActiveItem(target)
        val internalIssue = ownedIssues[issue]
        if (internalIssue == null) {
            reporter.report(
                DocPluginIssues.DOC_PLUGIN_ERROR,
                item,
                "[$pluginId] Attempted to report unregistered issue '${issue.name}': $message",
            )
            return
        }
        reporter.report(internalIssue, item, message)
    }

    override fun reportError(target: ApiItem, message: String) {
        reporter.report(
            DocPluginIssues.DOC_PLUGIN_ERROR,
            requireActiveItem(target),
            "[$pluginId] $message"
        )
    }

    override fun reportWarning(target: ApiItem, message: String) {
        reporter.report(
            DocPluginIssues.DOC_PLUGIN_WARNING,
            requireActiveItem(target),
            "[$pluginId] $message",
        )
    }

    companion object {
        /** Placeholder [ApiVersion] used by Metalava for unfinalized APIs. */
        private val UNFINALIZED_API_VERSION = ApiVersion.fromLevel(CUR_DEVELOPMENT_SDK)

        /**
         * Formats block tag lines for placement inside an `@if (...) { ... }` block, prefixing
         * line-starting `@<tag>` directives with `:` as required by Metalava's conditional block
         * Javadoc syntax.
         */
        private fun formatBlockTagsForIfBranch(tags: String): String =
            tags.lines().joinToString("\n") { line ->
                val trimmed = line.trimStart()
                when {
                    trimmed.isEmpty() -> ""
                    trimmed.startsWith("@") -> "    :$trimmed"
                    else -> "    $trimmed"
                }
            }
    }
}

/** Metalava implementation of [DocOutputSink] routing plugin output to [item]'s documentation. */
private class DocOutputSinkImpl(
    private val item: Item,
    private val pluginId: String,
    private val reporter: Reporter,
) : DocOutputSink {
    override fun append(doc: String, placement: DocPlacement) {
        when (placement) {
            DocPlacement.MAIN -> {
                when (item) {
                    is ParameterItem -> {
                        item.parent.requiredDocumentation.appendParamDoc(item.name, doc)
                    }
                    is RecordComponentItem -> {
                        item.containingClass.requiredDocumentation.appendParamDoc(item.name, doc)
                    }
                    is SelectableItem -> {
                        item.requiredDocumentation.appendDocComment(doc)
                    }
                    else -> {
                        reporter.report(
                            DocPluginIssues.DOC_PLUGIN_ERROR,
                            item,
                            "[$pluginId] Cannot append documentation to unsupported item: " +
                                item.describe(),
                        )
                    }
                }
            }
            DocPlacement.RETURN -> {
                if (item is MethodItem) {
                    item.requiredDocumentation.appendReturnDoc(doc)
                } else {
                    reporter.report(
                        DocPluginIssues.DOC_PLUGIN_ERROR,
                        item,
                        "[$pluginId] DocPlacement.RETURN can only be used on methods, not on " +
                            item.describe(),
                    )
                }
            }
        }
    }
}
