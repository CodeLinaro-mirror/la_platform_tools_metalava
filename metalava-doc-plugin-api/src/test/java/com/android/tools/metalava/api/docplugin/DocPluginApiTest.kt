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

package com.android.tools.metalava.api.docplugin

import com.android.tools.metalava.api.model.ApiAnnotation
import com.android.tools.metalava.api.model.ApiClass
import com.android.tools.metalava.api.model.ApiField
import com.android.tools.metalava.api.model.ApiItem
import com.android.tools.metalava.api.model.ApiModifiers
import com.android.tools.metalava.api.model.ApiPackage
import com.android.tools.metalava.api.model.ApiType
import com.android.tools.metalava.api.model.ApiValue
import com.android.tools.metalava.api.reporter.ApiFileLocation
import com.android.tools.metalava.api.reporter.ApiIssue
import com.android.tools.metalava.api.reporter.ApiIssueCategory
import com.android.tools.metalava.api.reporter.ApiIssueSet
import com.android.tools.metalava.api.reporter.ApiSeverity
import com.google.common.truth.Truth.assertThat
import java.io.File
import java.lang.reflect.Proxy
import org.junit.Assert.assertThrows
import org.junit.Test

/** Unit tests verifying the `:metalava-doc-plugin-api` SPI contract and runtime isolation. */
class DocPluginApiTest {

    @Test
    fun `kotlin-reflect is absent from runtime classpath`() {
        assertThrows(ClassNotFoundException::class.java) {
            Class.forName("kotlin.reflect.full.KClasses")
        }
    }

    @Test
    fun `DocPluginSpi and plugin lifecycle`() {
        assertThat(DocPluginSpi.SPI_VERSION).isEqualTo(1)

        var closed = false
        val plugin =
            object : AnnotationDocPlugin {
                override val id: String = "test.plugin"
                override val spiVersion: Int = DocPluginSpi.SPI_VERSION
                override val supportedAnnotations: Set<String> = setOf("test.MyAnnotation")

                override fun createSession(context: DocPluginInitContext): AnnotationDocSession =
                    object : AnnotationDocSession {
                        override fun process(
                            annotation: ApiAnnotation,
                            target: ApiItem,
                            context: DocLookupContext,
                            sink: DocOutputSink,
                        ) {
                            sink.append("generated")
                        }

                        override fun close() {
                            closed = true
                        }
                    }
            }

        assertThat(plugin.spiVersion).isEqualTo(DocPluginSpi.SPI_VERSION)
        assertThat(plugin.issueProvider).isNull()

        val initContext = FakeInitContext()
        val session = plugin.createSession(initContext)
        val sink = RecordingSink()
        session.use { it.process(fakeAnnotation(), fakeItem(), RecordingLookupContext(), sink) }
        assertThat(closed).isTrue()
        assertThat(sink.appended).containsExactly("generated" to DocPlacement.MAIN)
    }

    @Test
    fun `AnnotationDocSession default close is a no-op`() {
        val session =
            object : AnnotationDocSession {
                override fun process(
                    annotation: ApiAnnotation,
                    target: ApiItem,
                    context: DocLookupContext,
                    sink: DocOutputSink,
                ) {}
            }
        session.close()
    }

    @Test
    fun `DocLookupContext default overloads and reified bind delegate cleanly`() {
        val context = RecordingLookupContext()
        val item = fakeItem()
        val field = fakeField()
        val annotation = fakeAnnotation()

        val bound: SampleProxy? = context.bind(annotation, item)
        assertThat(bound).isEqualTo(SampleProxy("bound"))
        assertThat(context.lastBoundClass).isEqualTo(SampleProxy::class.java)

        assertThat(context.linkToField(item, field) { "fallback" }).isEqualTo("field:null")
        assertThat(context.linkToField(item, field, "lbl") { "fallback" }).isEqualTo("field:lbl")

        assertThat(context.linkToClass(item, "test.Foo") { "fallback" })
            .isEqualTo("class:test.Foo:null")
        assertThat(context.linkToClass(item, "test.Foo", "Foo") { "fallback" })
            .isEqualTo("class:test.Foo:Foo")

        assertThat(context.linkToMethod(item, "test.Foo", "bar", listOf("int")) { "fallback" })
            .isEqualTo("method:test.Foo#bar(int):null")
        assertThat(
                context.linkToMethod(item, "test.Foo", "bar", listOf("int"), "bar") { "fallback" }
            )
            .isEqualTo("method:test.Foo#bar(int):bar")

        assertThat(context.ifFlag("pkg.Flags.FLAG_A", "yes"))
            .isEqualTo("ifFlag:pkg.Flags.FLAG_A:yes:null")
        assertThat(context.ifFlag("pkg.Flags.FLAG_A", "yes", "no"))
            .isEqualTo("ifFlag:pkg.Flags.FLAG_A:yes:no")

        assertThat(context.ifSurface("public", "pub")).isEqualTo("ifSurface:public:pub:null")
        assertThat(context.ifSurface("public", "pub", "other"))
            .isEqualTo("ifSurface:public:pub:other")

        assertThat(context.ifFlagBlock("pkg.Flags.FLAG_A", "@see Foo"))
            .isEqualTo("ifFlagBlock:pkg.Flags.FLAG_A:@see Foo:null")
        assertThat(context.ifFlagBlock("pkg.Flags.FLAG_A", "@see Foo", "@see Bar"))
            .isEqualTo("ifFlagBlock:pkg.Flags.FLAG_A:@see Foo:@see Bar")

        assertThat(context.apiVersionLabel("36.0")).isEqualTo("label:36.0")
        assertThat(context.unfinalizedApiVersionLabel()).isEqualTo("label:10000")
        assertThat(context.permissionProtectionLevel("test.perm.DANGEROUS")).isEqualTo("dangerous")
        assertThat(context.permissionProtectionLevel("test.perm.UNKNOWN")).isNull()

        val issues =
            object : ApiIssueSet() {
                val CUSTOM_DOC_ISSUE by
                    issue(
                        ApiSeverity.WARNING,
                        summary = "Custom plugin documentation issue",
                        category = ApiIssueCategory.DOCUMENTATION,
                    )
            }
        context.report(issues.CUSTOM_DOC_ISSUE, item, "custom problem")
        assertThat(context.reportedIssues)
            .containsExactly(Triple(issues.CUSTOM_DOC_ISSUE, item, "custom problem"))
    }

    @Test
    fun `DocOutputSink default overload appends to MAIN`() {
        val sink = RecordingSink()
        sink.append("main doc")
        sink.append("return doc", DocPlacement.RETURN)

        assertThat(sink.appended)
            .containsExactly(
                "main doc" to DocPlacement.MAIN,
                "return doc" to DocPlacement.RETURN,
            )
            .inOrder()
    }

    private data class SampleProxy(val value: String)

    private class FakeInitContext : DocPluginInitContext {
        override fun stringOption(key: String): String? = null

        override fun fileOption(key: String): File? = null

        override fun hasManifest(): Boolean = false

        override fun reportConfigError(message: String) {}
    }

    private class RecordingSink : DocOutputSink {
        val appended = mutableListOf<Pair<String, DocPlacement>>()

        override fun append(doc: String, placement: DocPlacement) {
            appended.add(doc to placement)
        }
    }

    private class RecordingLookupContext : DocLookupContext {
        var lastBoundClass: Class<*>? = null
        val reportedIssues = mutableListOf<Triple<ApiIssue, ApiItem, String>>()

        override fun findClass(qualifiedName: String): ApiClass? = null

        override fun resolveClass(erasedName: String): ApiClass? = null

        override fun resolveClass(type: ApiType): ApiClass? = null

        @Suppress("UNCHECKED_CAST")
        override fun <T : Any> bind(
            annotation: ApiAnnotation,
            target: ApiItem,
            clazz: Class<T>,
        ): T? {
            lastBoundClass = clazz
            return if (clazz == SampleProxy::class.java) SampleProxy("bound") as T else null
        }

        override fun linkToField(
            from: ApiItem,
            field: ApiField,
            label: String?,
            onHidden: () -> String,
        ): String = "field:$label"

        override fun linkToClass(
            from: ApiItem,
            qualifiedClassName: String,
            label: String?,
            onHidden: () -> String,
        ): String = "class:$qualifiedClassName:$label"

        override fun linkToMethod(
            from: ApiItem,
            qualifiedClassName: String,
            methodName: String,
            erasedParameterTypes: List<String>,
            label: String?,
            onHidden: () -> String,
        ): String =
            "method:$qualifiedClassName#$methodName(${erasedParameterTypes.joinToString(",")}):$label"

        override fun isFlagReverted(flagName: String): Boolean = false

        override fun permissionProtectionLevel(permissionName: String): String? =
            if (permissionName == "test.perm.DANGEROUS") "dangerous" else null

        override fun apiVersionLabel(apiVersion: String): String = "label:$apiVersion"

        override fun unfinalizedApiVersionLabel(): String = "label:10000"

        override fun ifFlag(flagFieldRef: String, thenDoc: String, elseDoc: String?): String =
            "ifFlag:$flagFieldRef:$thenDoc:$elseDoc"

        override fun ifSurface(surfaceName: String, thenDoc: String, elseDoc: String?): String =
            "ifSurface:$surfaceName:$thenDoc:$elseDoc"

        override fun ifFlagBlock(
            flagFieldRef: String,
            thenTags: String,
            elseTags: String?,
        ): String = "ifFlagBlock:$flagFieldRef:$thenTags:$elseTags"

        override fun report(issue: ApiIssue, target: ApiItem, message: String) {
            reportedIssues.add(Triple(issue, target, message))
        }

        override fun reportError(target: ApiItem, message: String) {}

        override fun reportWarning(target: ApiItem, message: String) {}
    }

    private fun fakeAnnotation(): ApiAnnotation =
        object : ApiAnnotation {
            override val qualifiedName: String = "test.MyAnnotation"
            override val explicitAttributes: Map<String, ApiValue> = emptyMap()

            override fun attributeValue(name: String): ApiValue? = null
        }

    private fun fakeItem(): ApiItem =
        object : ApiItem {
            override val modifiers: ApiModifiers =
                Proxy.newProxyInstance(
                    ApiModifiers::class.java.classLoader,
                    arrayOf(ApiModifiers::class.java),
                ) { _, _, _ ->
                    throw UnsupportedOperationException()
                } as ApiModifiers
            override val fileLocation: ApiFileLocation =
                object : ApiFileLocation {
                    override val filename: String? = null
                    override val line: Int = 0
                    override val characterPosition: Int = 0
                }
            override val parent: ApiItem? = null
            override val containingClass: ApiClass? = null
            override val containingPackage: ApiPackage? = null
            override val itemDescription: String = "item test.Foo"
        }

    private fun fakeField(): ApiField =
        Proxy.newProxyInstance(
            ApiField::class.java.classLoader,
            arrayOf(ApiField::class.java),
        ) { _, _, _ ->
            throw UnsupportedOperationException()
        } as ApiField
}
