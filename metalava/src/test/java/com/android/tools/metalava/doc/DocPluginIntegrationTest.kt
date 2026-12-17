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

import com.android.tools.metalava.ARG_API_VERSION_LABEL
import com.android.tools.metalava.ARG_DOC_PLUGIN
import com.android.tools.metalava.ARG_DOC_PLUGIN_OPTION
import com.android.tools.metalava.ARG_ENHANCE_DOCUMENTATION
import com.android.tools.metalava.DriverTest
import com.android.tools.metalava.KnownApiSurface
import com.android.tools.metalava.api.docplugin.AnnotationDocPlugin
import com.android.tools.metalava.api.docplugin.AnnotationDocSession
import com.android.tools.metalava.api.docplugin.DocLookupContext
import com.android.tools.metalava.api.docplugin.DocOutputSink
import com.android.tools.metalava.api.docplugin.DocPlacement
import com.android.tools.metalava.api.docplugin.DocPluginInitContext
import com.android.tools.metalava.api.docplugin.DocPluginSpi
import com.android.tools.metalava.api.docplugin.bind
import com.android.tools.metalava.api.model.ApiAnnotation
import com.android.tools.metalava.api.model.ApiClass
import com.android.tools.metalava.api.model.ApiClassObjectValue
import com.android.tools.metalava.api.model.ApiClassType
import com.android.tools.metalava.api.model.ApiField
import com.android.tools.metalava.api.model.ApiFieldReferenceValue
import com.android.tools.metalava.api.model.ApiItem
import com.android.tools.metalava.api.model.ApiModifiers
import com.android.tools.metalava.api.model.ApiPackage
import com.android.tools.metalava.api.model.ApiType
import com.android.tools.metalava.api.model.ApiTypeAlias
import com.android.tools.metalava.api.model.ApiValue
import com.android.tools.metalava.api.reporter.ApiIssue
import com.android.tools.metalava.api.reporter.ApiIssueCategory
import com.android.tools.metalava.api.reporter.ApiIssueProvider
import com.android.tools.metalava.api.reporter.ApiIssueSet
import com.android.tools.metalava.api.reporter.ApiSeverity
import com.android.tools.metalava.cli.common.ARG_ERROR
import com.android.tools.metalava.cli.common.ARG_ERROR_CATEGORY
import com.android.tools.metalava.cli.common.ARG_HIDE
import com.android.tools.metalava.cli.common.ARG_ISSUE_DOC_URL_TEMPLATE
import com.android.tools.metalava.cli.common.ARG_WARNING
import com.android.tools.metalava.columnSource
import com.android.tools.metalava.model.provider.Capability
import com.android.tools.metalava.model.source.SourceModelIssues
import com.android.tools.metalava.model.testing.RequiresCapabilities
import com.android.tools.metalava.model.text.ApiFile
import com.android.tools.metalava.model.text.SignatureFile
import com.android.tools.metalava.plugin.PluginLoader
import com.android.tools.metalava.plugin.requirePluginLoadingSupported
import com.android.tools.metalava.reporter.RecordingReporter
import com.android.tools.metalava.reporter.ThrowingReporter
import com.android.tools.metalava.testing.java
import com.android.tools.metalava.testing.kotlin
import com.android.tools.metalava.testing.xml
import com.google.common.truth.Truth.assertThat
import java.io.File
import java.lang.reflect.Proxy
import org.junit.Assert.assertThrows
import org.junit.Assume.assumeFalse
import org.junit.Test

/**
 * End-to-end integration tests for [DocPluginRuntime] and [DocAnalyzer] plugin dispatch across
 * compiled plugin JARs and in-process plugins.
 */
class DocPluginIntegrationTest : DriverTest() {

    @Test
    fun `compiled JAR plugin runs via --doc-plugin with XML and CLI option merge`() {
        requirePluginLoadingSupported()
        val dataFile =
            temporaryFolder.newFile("plugin-data.txt").apply { writeText("from-data-file") }
        val pluginJar =
            compilePluginJar(
                jarName = "sample-doc-plugin.jar",
                sources =
                    mapOf(
                        "test/plugin/SampleDocPlugin.java" to
                            """
                                package test.plugin;

                                import com.android.tools.metalava.api.docplugin.AnnotationDocPlugin;
                                import com.android.tools.metalava.api.docplugin.AnnotationDocSession;
                                import com.android.tools.metalava.api.docplugin.DocLookupContext;
                                import com.android.tools.metalava.api.docplugin.DocOutputSink;
                                import com.android.tools.metalava.api.docplugin.DocPlacement;
                                import com.android.tools.metalava.api.docplugin.DocPluginInitContext;
                                import com.android.tools.metalava.api.docplugin.DocPluginSpi;
                                import com.android.tools.metalava.api.model.ApiAnnotation;
                                import com.android.tools.metalava.api.model.ApiItem;
                                import com.android.tools.metalava.api.model.ApiValue;
                                import java.io.File;
                                import java.io.IOException;
                                import java.nio.file.Files;
                                import java.util.Collections;
                                import java.util.Set;

                                public final class SampleDocPlugin implements AnnotationDocPlugin {
                                    @Override
                                    public String getId() {
                                        return "test.sample";
                                    }

                                    @Override
                                    public int getSpiVersion() {
                                        return DocPluginSpi.SPI_VERSION;
                                    }

                                    @Override
                                    public Set<String> getSupportedAnnotations() {
                                        return Collections.singleton("test.pkg.DocTag");
                                    }

                                    @Override
                                    public AnnotationDocSession createSession(DocPluginInitContext context) {
                                        String label = context.stringOption("label");
                                        String xmlOnly = context.stringOption("xmlOnly");
                                        File dataFile = context.fileOption("data");
                                        String data = "";
                                        if (dataFile != null) {
                                            try {
                                                data = Files.readString(dataFile.toPath()).trim();
                                            } catch (IOException e) {
                                                context.reportConfigError("Cannot read data: " + e.getMessage());
                                            }
                                        }
                                        final String prefix = label + "/" + xmlOnly + "/" + data + ": ";
                                        return new AnnotationDocSession() {
                                            @Override
                                            public void process(
                                                    ApiAnnotation annotation,
                                                    ApiItem target,
                                                    DocLookupContext lookup,
                                                    DocOutputSink sink) {
                                                ApiValue val = annotation.attributeValue("value");
                                                String text = val != null ? val.asString() : "";
                                                sink.append(prefix + text, DocPlacement.MAIN);
                                            }
                                        };
                                    }
                                }
                            """
                                .trimIndent(),
                    ),
                serviceProviders = listOf("test.plugin.SampleDocPlugin"),
            )

        check(
            docStubs = true,
            configFiles =
                arrayOf(
                    xml(
                        "config.xml",
                        """
                            <config xmlns="http://www.google.com/tools/metalava/config">
                              <documentation>
                                <plugin id="test.sample">
                                  <option name="label" value="xml-label"/>
                                  <option name="xmlOnly" value="kept-from-xml"/>
                                </plugin>
                              </documentation>
                            </config>
                        """,
                    ),
                ),
            extraArguments =
                arrayOf(
                    ARG_DOC_PLUGIN,
                    pluginJar.path,
                    ARG_DOC_PLUGIN_OPTION,
                    "test.sample:label=cli-label",
                    ARG_DOC_PLUGIN_OPTION,
                    "test.sample:data=${dataFile.path}",
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            /** @hide */
                            public @interface DocTag {
                                String value() default "default-val";
                            }
                        """,
                    ),
                    java(
                        """
                            package test.pkg;

                            /** Existing doc. */
                            @DocTag
                            public class Foo {
                                @DocTag("custom")
                                public void bar() {}
                            }
                        """,
                    ),
                ),
            expectedStubFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            /**
                             * Existing doc.
                             * <br>
                             * cli-label/kept-from-xml/from-data-file: default-val
                             */
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class Foo {
                            public Foo() { throw new RuntimeException("Stub!"); }
                            /** cli-label/kept-from-xml/from-data-file: custom */
                            public void bar() { throw new RuntimeException("Stub!"); }
                            }
                        """,
                    ),
                ),
        )
    }

    @Test
    fun `fails fast when --doc-plugin is passed without a PluginLoader provider`() {
        assumeFalse(
            "External plugin loading is enabled in this build",
            PluginLoader.isSupported,
        )

        // Use an existing empty file so CLI option parsing (.existingFile()) succeeds and
        // DocPluginLoader fails fast before attempting to open the file as a JAR.
        val dummyJar = temporaryFolder.newFile("unused-plugin.jar")
        check(
            docStubs = true,

            // Required because DriverTest.check omits --doc-stubs when expectedStubFiles is empty.
            extraArguments =
                arrayOf(
                    ARG_ENHANCE_DOCUMENTATION,
                    ARG_DOC_PLUGIN,
                    dummyJar.path,
                ),
            expectedFail =
                "Aborting: Loading external doc plugin JARs is not supported in this build of " +
                    "Metalava.",
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            public class Foo {}
                        """,
                    ),
                ),
        )
    }

    @Test
    fun `findClass and resolveClass look up source, classpath, and ApiType declarations`() {
        val plugin =
            object : AnnotationDocPlugin {
                override val id: String = "test.lookup"
                override val spiVersion: Int = DocPluginSpi.SPI_VERSION
                override val supportedAnnotations: Set<String> = setOf("test.pkg.Lookup")

                override fun createSession(context: DocPluginInitContext) =
                    object : AnnotationDocSession {
                        override fun process(
                            annotation: ApiAnnotation,
                            target: ApiItem,
                            context: DocLookupContext,
                            sink: DocOutputSink,
                        ) {
                            val foundSrc = context.findClass("test.pkg.Foo")?.simpleName
                            val foundNested = context.findClass("test.pkg.Foo.Inner")?.qualifiedName
                            val foundMissing = context.findClass("test.pkg.DoesNotExist")
                            val foundCpBefore = context.findClass("java.lang.String")
                            val resolvedCp = context.resolveClass("java.lang.String")?.qualifiedName
                            val foundCpAfter = context.findClass("java.lang.String")
                            val resolvedNested =
                                context.resolveClass("test.pkg.Foo.Inner")?.qualifiedName
                            val resolvedMissing = context.resolveClass("test.pkg.DoesNotExist")
                            val classType =
                                (annotation.attributeValue("type") as? ApiClassObjectValue)?.type
                            val resolvedType =
                                classType?.let { context.resolveClass(it)?.qualifiedName }
                            val primType =
                                (annotation.attributeValue("primitiveType") as? ApiClassObjectValue)
                                    ?.type
                            val resolvedPrim = primType?.let { context.resolveClass(it) }
                            sink.append(
                                "foundSrc=$foundSrc; foundNested=$foundNested; " +
                                    "foundMissing=$foundMissing; foundCpBefore=$foundCpBefore; " +
                                    "resolvedCp=$resolvedCp; foundCpAfter=$foundCpAfter; " +
                                    "resolvedNested=$resolvedNested; missing=$resolvedMissing; " +
                                    "resolvedType=$resolvedType; resolvedPrim=$resolvedPrim",
                                DocPlacement.MAIN,
                            )
                        }
                    }
            }

        check(
            docStubs = true,
            docPlugins = listOf(plugin),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            /** @hide */
                            public @interface Lookup {
                                Class<?> type();
                                Class<?> primitiveType();
                            }
                        """,
                    ),
                    java(
                        """
                            package test.pkg;

                            @Lookup(type = java.lang.String.class, primitiveType = int.class)
                            public class Foo {
                                public static class Inner {}
                            }
                        """,
                    ),
                ),
            expectedStubFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            /** foundSrc=Foo; foundNested=test.pkg.Foo.Inner; foundMissing=null; foundCpBefore=null; resolvedCp=java.lang.String; foundCpAfter=null; resolvedNested=test.pkg.Foo.Inner; missing=null; resolvedType=java.lang.String; resolvedPrim=null */
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class Foo {
                            public Foo() { throw new RuntimeException("Stub!"); }
                            public static class Inner {
                            public Inner() { throw new RuntimeException("Stub!"); }
                            }
                            }
                        """,
                    ),
                ),
        )
    }

    @Test
    fun `reportError and reportWarning report prefixed DocPlugin diagnostics`() {
        val plugin =
            object : AnnotationDocPlugin {
                override val id: String = "test.diag"
                override val spiVersion: Int = DocPluginSpi.SPI_VERSION
                override val supportedAnnotations: Set<String> = setOf("test.pkg.Checked")

                override fun createSession(context: DocPluginInitContext) =
                    object : AnnotationDocSession {
                        override fun process(
                            annotation: ApiAnnotation,
                            target: ApiItem,
                            context: DocLookupContext,
                            sink: DocOutputSink,
                        ) {
                            context.reportWarning(target, "heads up")
                            context.reportError(target, "bad annotation")
                        }
                    }
            }

        check(
            docStubs = true,
            docPlugins = listOf(plugin),
            extraArguments = arrayOf(ARG_ENHANCE_DOCUMENTATION),
            expectedIssues =
                """
                    src/test/pkg/Foo.java:5: warning: [test.diag] heads up [DocPluginWarning]
                    src/test/pkg/Foo.java:5: error: [test.diag] bad annotation [DocPluginError]
                """,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            /** @hide */
                            public @interface Checked {}
                        """,
                    ),
                    java(
                        """
                            package test.pkg;

                            public class Foo {
                                @Checked
                                public void bad() {}
                            }
                        """,
                    ),
                ),
        )
    }

    data class NestedConfigProxy(
        val note: String = "kotlin-fallback",
    )

    data class BoundPolicyProxy(
        val target: ApiItem,
        val valuesType: ApiClass?,
        val valueRef: ApiFieldReferenceValue?,
        val nested: NestedConfigProxy,
        val rawType: ApiType?,
    )

    @Test
    fun `bind resolves nested proxies, defaults, ApiClass, ApiType, and IntDef fields`() {
        val plugin =
            object : AnnotationDocPlugin {
                override val id: String = "test.binder"
                override val spiVersion: Int = DocPluginSpi.SPI_VERSION
                override val supportedAnnotations: Set<String> = setOf("test.pkg.Policy")

                override fun createSession(context: DocPluginInitContext) =
                    object : AnnotationDocSession {
                        override fun process(
                            annotation: ApiAnnotation,
                            target: ApiItem,
                            context: DocLookupContext,
                            sink: DocOutputSink,
                        ) {
                            val proxy = context.bind<BoundPolicyProxy>(annotation, target) ?: return
                            val resolvedFromType =
                                proxy.rawType?.let { context.resolveClass(it)?.qualifiedName }
                            val resolvedField = proxy.valueRef?.resolve()
                            val fieldLink =
                                if (resolvedField != null) {
                                    context.linkToField(target, resolvedField) { "HIDDEN" }
                                } else {
                                    "NONE"
                                }
                            val intDefValues =
                                proxy.valuesType
                                    ?.modifiers
                                    ?.findAnnotation("test.pkg.MyIntDef")
                                    ?.attributeValue("value")
                                    ?.asFlatList()
                                    .orEmpty()
                                    .mapNotNull { (it as? ApiFieldReferenceValue)?.resolve() }
                                    .map { field ->
                                        val num = field.constantValue?.asInt()
                                        "$num=" + context.linkToField(target, field) { "HIDDEN" }
                                    }
                            val foundClass = context.findClass("test.pkg.Foo")?.simpleName
                            sink.append(
                                "found=$foundClass; type=$resolvedFromType; " +
                                    "ref=$fieldLink; note=${proxy.nested.note}; " +
                                    "vals=${intDefValues.joinToString(",")}",
                                DocPlacement.MAIN,
                            )
                        }
                    }
            }

        check(
            docStubs = true,
            docPlugins = listOf(plugin),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            /** @hide */
                            public @interface MyIntDef {
                                int[] value();
                            }
                        """,
                    ),
                    java(
                        """
                            package test.pkg;

                            /** @hide */
                            public @interface NestedConfig {
                                String note() default "default-note";
                            }
                        """,
                    ),
                    java(
                        """
                            package test.pkg;

                            /** @hide */
                            public @interface Policy {
                                Class<?> valuesType();
                                int valueRef();
                                NestedConfig nested() default @NestedConfig;
                                Class<?> rawType() default String.class;
                            }
                        """,
                    ),
                    java(
                        """
                            package test.pkg;

                            public class Foo {
                                public static final int MODE_A = 1;
                                public static final int MODE_B = 2;

                                /** @hide */
                                @MyIntDef({MODE_A, MODE_B})
                                public @interface Mode {}

                                @Policy(
                                    valuesType = Mode.class,
                                    valueRef = MODE_A,
                                    rawType = java.lang.String.class
                                )
                                public void apply() {}
                            }
                        """,
                    ),
                ),
            expectedStubFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class Foo {
                            public Foo() { throw new RuntimeException("Stub!"); }
                            /** found=Foo; type=java.lang.String; ref={@link #MODE_A}; note=default-note; vals=1={@link #MODE_A},2={@link #MODE_B} */
                            public void apply() { throw new RuntimeException("Stub!"); }
                            public static final int MODE_A = 1;
                            public static final int MODE_B = 2;
                            }
                        """,
                    ),
                ),
        )
    }

    data class RequiredIntProxy(val count: Int)

    @Test
    fun `binding error and reportWarning report prefixed DocPlugin diagnostics`() {
        val plugin =
            object : AnnotationDocPlugin {
                override val id: String = "test.diag"
                override val spiVersion: Int = DocPluginSpi.SPI_VERSION
                override val supportedAnnotations: Set<String> = setOf("test.pkg.Checked")

                override fun createSession(context: DocPluginInitContext) =
                    object : AnnotationDocSession {
                        override fun process(
                            annotation: ApiAnnotation,
                            target: ApiItem,
                            context: DocLookupContext,
                            sink: DocOutputSink,
                        ) {
                            context.reportWarning(target, "heads up")
                            context.bind<RequiredIntProxy>(annotation, target)
                        }
                    }
            }

        check(
            docStubs = true,
            docPlugins = listOf(plugin),
            extraArguments = arrayOf(ARG_ENHANCE_DOCUMENTATION),
            expectedIssues =
                """
                    src/test/pkg/Foo.java:5: warning: [test.diag] heads up [DocPluginWarning]
                    src/test/pkg/Foo.java:5: error: [test.diag] Required attribute 'count' is missing on @test.pkg.Checked [DocPluginError]
                """,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            /** @hide */
                            public @interface Checked {}
                        """,
                    ),
                    java(
                        """
                            package test.pkg;

                            public class Foo {
                                @Checked
                                public void bad() {}
                            }
                        """,
                    ),
                ),
        )
    }

    @Test
    fun `linkToClass, linkToField, linkToMethod validate visibility and raw hidden link is caught`() {
        val plugin =
            object : AnnotationDocPlugin {
                override val id: String = "test.links"
                override val spiVersion: Int = DocPluginSpi.SPI_VERSION
                override val supportedAnnotations: Set<String> =
                    setOf("test.pkg.LinkCheck", "test.pkg.RawHiddenLink")

                override fun createSession(context: DocPluginInitContext) =
                    object : AnnotationDocSession {
                        override fun process(
                            annotation: ApiAnnotation,
                            target: ApiItem,
                            context: DocLookupContext,
                            sink: DocOutputSink,
                        ) {
                            if (annotation.qualifiedName == "test.pkg.RawHiddenLink") {
                                sink.append("Raw {@link test.pkg.HiddenHelper}.", DocPlacement.MAIN)
                                return
                            }
                            val visibleCls =
                                context.linkToClass(target, "test.pkg.VisibleHelper", "Helper") {
                                    "HIDDEN_CLS"
                                }
                            val hiddenCls =
                                context.linkToClass(target, "test.pkg.HiddenHelper") {
                                    "FALLBACK_HIDDEN_CLS"
                                }
                            val visibleMethod =
                                context.linkToMethod(
                                    target,
                                    "test.pkg.VisibleHelper",
                                    "compute",
                                    listOf("int", "java.lang.String"),
                                    "computeIt",
                                ) {
                                    "HIDDEN_METHOD"
                                }
                            val hiddenMethod =
                                context.linkToMethod(
                                    target,
                                    "test.pkg.VisibleHelper",
                                    "secret",
                                    emptyList(),
                                ) {
                                    "FALLBACK_HIDDEN_METHOD"
                                }
                            val hiddenField =
                                context.findClass("test.pkg.VisibleHelper")?.findField("SECRET")!!
                            val hiddenFieldLink =
                                context.linkToField(target, hiddenField) { "FALLBACK_HIDDEN_FIELD" }
                            sink.append(
                                "$visibleCls | $hiddenCls | $visibleMethod | $hiddenMethod | $hiddenFieldLink",
                                DocPlacement.MAIN,
                            )
                        }
                    }
            }

        check(
            docStubs = true,
            docPlugins = listOf(plugin),
            extraArguments = arrayOf("--warning", SourceModelIssues.HIDDEN_DOC_REFERENCE.name),
            expectedIssues =
                """
                    src/test/pkg/Foo.java:8: warning: Class test.pkg.HiddenHelper is hidden [HiddenDocReference]
                """,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            /** @hide */
                            public @interface LinkCheck {}
                        """,
                    ),
                    java(
                        """
                            package test.pkg;

                            /** @hide */
                            public @interface RawHiddenLink {}
                        """,
                    ),
                    java(
                        """
                            package test.pkg;

                            /** @hide */
                            public class HiddenHelper {}
                        """,
                    ),
                    java(
                        """
                            package test.pkg;

                            public class VisibleHelper {
                                /** @hide */
                                public static final int SECRET = 1;
                                public void compute(int count, String name) {}
                                /** @hide */
                                public void secret() {}
                            }
                        """,
                    ),
                    java(
                        """
                            package test.pkg;

                            public class Foo {
                                @LinkCheck
                                public void ok() {}

                                @RawHiddenLink
                                public void rawHidden() {}
                            }
                        """,
                    ),
                ),
            expectedStubFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class Foo {
                            public Foo() { throw new RuntimeException("Stub!"); }
                            /** {@link test.pkg.VisibleHelper Helper} | FALLBACK_HIDDEN_CLS | {@link test.pkg.VisibleHelper#compute(int,java.lang.String) computeIt} | FALLBACK_HIDDEN_METHOD | FALLBACK_HIDDEN_FIELD */
                            public void ok() { throw new RuntimeException("Stub!"); }
                            /** Raw ERROR[hidden: test.pkg.HiddenHelper]. */
                            public void rawHidden() { throw new RuntimeException("Stub!"); }
                            }
                        """,
                    ),
                ),
        )
    }

    @Test
    fun `isFlagReverted, ifFlag, ifSurface, and ifFlagBlock evaluate against flags and surfaces`() {
        val plugin =
            object : AnnotationDocPlugin {
                override val id: String = "test.cond"
                override val spiVersion: Int = DocPluginSpi.SPI_VERSION
                override val supportedAnnotations: Set<String> = setOf("test.pkg.CondDoc")

                override fun createSession(context: DocPluginInitContext) =
                    object : AnnotationDocSession {
                        override fun process(
                            annotation: ApiAnnotation,
                            target: ApiItem,
                            context: DocLookupContext,
                            sink: DocOutputSink,
                        ) {
                            val enabledReverted = context.isFlagReverted("test.pkg.flag_on")
                            val disabledReverted = context.isFlagReverted("test.pkg.flag_off")
                            val unknownReverted = context.isFlagReverted("test.pkg.flag_unknown")
                            val body = buildString {
                                append(
                                    "reverted=$enabledReverted/$disabledReverted/$unknownReverted. "
                                )
                                append(
                                    context.ifFlag(
                                        "test.pkg.Flags.FLAG_ON",
                                        "See {@link test.pkg.FlaggedTarget}.",
                                        "Fallback on.",
                                    )
                                )
                                append(" ")
                                append(
                                    context.ifFlag(
                                        "test.pkg.Flags.FLAG_OFF",
                                        "Hidden {@link test.pkg.RevertedTarget}.",
                                        "Off branch.",
                                    )
                                )
                                append(" ")
                                append(
                                    context.ifSurface(
                                        "system",
                                        "System surface.",
                                        "Non-system surface.",
                                    )
                                )
                                append("\n")
                                append(
                                    context.ifFlagBlock(
                                        "test.pkg.Flags.FLAG_ON",
                                        "@see test.pkg.FlaggedTarget",
                                        "@see test.pkg.FallbackTarget",
                                    )
                                )
                                append("\n")
                                append(
                                    context.ifFlagBlock(
                                        "test.pkg.Flags.FLAG_OFF",
                                        "@see test.pkg.RevertedTarget",
                                        "@see test.pkg.FallbackTarget",
                                    )
                                )
                            }
                            sink.append(body, DocPlacement.MAIN)
                        }
                    }
            }

        val flagsConfig =
            xml(
                "flags.xml",
                """
                    <config xmlns="http://www.google.com/tools/metalava/config">
                      <api-flags>
                        <api-flag package="test.pkg" name="flag_on" mutability="immutable" status="enabled"/>
                        <api-flag package="test.pkg" name="flag_off" mutability="immutable" status="disabled"/>
                      </api-flags>
                    </config>
                """,
            )

        val sharedSources =
            arrayOf(
                java(
                    """
                        package android.annotation;

                        public @interface FlaggedApi {
                            String value();
                        }
                    """,
                ),
                java(
                    """
                        package test.pkg;

                        import android.annotation.Hide;

                        @Hide
                        public final class Flags {
                            public static final String FLAG_ON = "test.pkg.flag_on";
                            public static final String FLAG_OFF = "test.pkg.flag_off";
                        }
                    """,
                ),
                java(
                    """
                        package test.pkg;

                        import android.annotation.Hide;

                        @Hide
                        public @interface CondDoc {}
                    """,
                ),
                java(
                    """
                        package test.pkg;

                        @android.annotation.FlaggedApi(Flags.FLAG_ON)
                        public class FlaggedTarget {}
                    """,
                ),
                java(
                    """
                        package test.pkg;

                        @android.annotation.FlaggedApi(Flags.FLAG_OFF)
                        public class RevertedTarget {}
                    """,
                ),
                java(
                    """
                        package test.pkg;

                        public class FallbackTarget {}
                    """,
                ),
                java(
                    """
                        package test.pkg;

                        @CondDoc
                        public class Subject {}
                    """,
                ),
            )

        // Check on public surface: `system` condition takes the else branch.
        check(
            docStubs = true,
            docPlugins = listOf(plugin),
            apiSurface = KnownApiSurface.PUBLIC,
            checkCompatibilityApiReleased = "// Signature format: 5.0\n",
            configFiles = arrayOf(flagsConfig),
            sourceFiles = sharedSources,
            expectedStubFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            /**
                             * reverted=false/true/true. See {@link test.pkg.FlaggedTarget}. Off branch. Non-system surface.
                             *
                             * @see test.pkg.FlaggedTarget
                             * @see test.pkg.FallbackTarget
                             */
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class Subject {
                            public Subject() { throw new RuntimeException("Stub!"); }
                            }
                        """,
                    ),
                ),
        )

        // Check on system surface: `system` condition takes the then branch.
        check(
            docStubs = true,
            docPlugins = listOf(plugin),
            apiSurface = KnownApiSurface.SYSTEM,
            checkCompatibilityApiReleased = "// Signature format: 5.0\n",
            configFiles = arrayOf(flagsConfig),
            sourceFiles = sharedSources,
            expectedStubFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            /**
                             * reverted=false/true/true. See {@link test.pkg.FlaggedTarget}. Off branch. System surface.
                             *
                             * @see test.pkg.FlaggedTarget
                             * @see test.pkg.FallbackTarget
                             */
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class Subject {
                            public Subject() { throw new RuntimeException("Stub!"); }
                            }
                        """,
                    ),
                ),
        )
    }

    @Test
    fun `isFlagReverted and ifFlag both treat flags as enabled without api-flags config`() {
        val plugin =
            object : AnnotationDocPlugin {
                override val id: String = "test.noflags"
                override val spiVersion: Int = DocPluginSpi.SPI_VERSION
                override val supportedAnnotations: Set<String> = setOf("test.pkg.CondDoc")

                override fun createSession(context: DocPluginInitContext) =
                    object : AnnotationDocSession {
                        override fun process(
                            annotation: ApiAnnotation,
                            target: ApiItem,
                            context: DocLookupContext,
                            sink: DocOutputSink,
                        ) {
                            val reverted = context.isFlagReverted("test.pkg.my_flag")
                            val conditional =
                                context.ifFlag("test.pkg.Flags.MY_FLAG", "enabled", "disabled")
                            sink.append("reverted=$reverted; $conditional", DocPlacement.MAIN)
                        }
                    }
            }

        check(
            docStubs = true,
            docPlugins = listOf(plugin),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            /** @hide */
                            public @interface CondDoc {}
                        """,
                    ),
                    java(
                        """
                            package test.pkg;

                            /** @hide */
                            public final class Flags {
                                public static final String MY_FLAG = "test.pkg.my_flag";
                            }
                        """,
                    ),
                    java(
                        """
                            package test.pkg;

                            public class Foo {
                                @CondDoc
                                public void checkFlag() {}
                            }
                        """,
                    ),
                ),
            expectedStubFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class Foo {
                            public Foo() { throw new RuntimeException("Stub!"); }
                            /** reverted=false; enabled */
                            public void checkFlag() { throw new RuntimeException("Stub!"); }
                            }
                        """,
                    ),
                ),
        )
    }

    @Test
    fun `DocPlacement MAIN on parameter and RETURN on method vs field`() {
        val plugin =
            object : AnnotationDocPlugin {
                override val id: String = "test.place"
                override val spiVersion: Int = DocPluginSpi.SPI_VERSION
                override val supportedAnnotations: Set<String> =
                    setOf("test.pkg.ParamDoc", "test.pkg.ReturnDoc")

                override fun createSession(context: DocPluginInitContext) =
                    object : AnnotationDocSession {
                        override fun process(
                            annotation: ApiAnnotation,
                            target: ApiItem,
                            context: DocLookupContext,
                            sink: DocOutputSink,
                        ) {
                            when (annotation.qualifiedName) {
                                "test.pkg.ParamDoc" ->
                                    sink.append("must be positive", DocPlacement.MAIN)
                                "test.pkg.ReturnDoc" ->
                                    sink.append("never negative", DocPlacement.RETURN)
                            }
                        }
                    }
            }

        check(
            docStubs = true,
            docPlugins = listOf(plugin),
            expectedIssues =
                """
                    src/test/pkg/Foo.java:5: error: [test.place] DocPlacement.RETURN can only be used on methods, not on field test.pkg.Foo.BAD_FIELD [DocPluginError]
                """,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            /** @hide */
                            public @interface ParamDoc {}
                        """,
                    ),
                    java(
                        """
                            package test.pkg;

                            /** @hide */
                            public @interface ReturnDoc {}
                        """,
                    ),
                    java(
                        """
                            package test.pkg;

                            public class Foo {
                                @ReturnDoc
                                public static final int BAD_FIELD = 0;

                                @ReturnDoc
                                public int compute(@ParamDoc int count) {
                                    return count;
                                }
                            }
                        """,
                    ),
                ),
            expectedStubFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class Foo {
                            public Foo() { throw new RuntimeException("Stub!"); }
                            /**
                             * @param count must be positive
                             * @return never negative
                             */
                            public int compute(int count) { throw new RuntimeException("Stub!"); }
                            public static final int BAD_FIELD = 0;
                            }
                        """,
                    ),
                ),
        )
    }

    @Test
    fun `multiple plugins run in declared order after built-in handlers and close deterministically`() {
        val events = mutableListOf<String>()

        fun makePlugin(id: String, text: String) =
            object : AnnotationDocPlugin {
                override val id: String = id
                override val spiVersion: Int = DocPluginSpi.SPI_VERSION
                override val supportedAnnotations: Set<String> =
                    setOf("androidx.annotation.IntRange")

                override fun createSession(context: DocPluginInitContext) =
                    object : AnnotationDocSession {
                        override fun process(
                            annotation: ApiAnnotation,
                            target: ApiItem,
                            context: DocLookupContext,
                            sink: DocOutputSink,
                        ) {
                            events.add("process:$id")
                            sink.append(text, DocPlacement.MAIN)
                        }

                        override fun close() {
                            events.add("close:$id")
                        }
                    }
            }

        check(
            docStubs = true,
            docPlugins =
                listOf(
                    makePlugin("test.first", "First plugin."),
                    makePlugin("test.second", "Second plugin."),
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package androidx.annotation;

                            public @interface IntRange {
                                long from() default Long.MIN_VALUE;
                                long to() default Long.MAX_VALUE;
                            }
                        """,
                    ),
                    java(
                        """
                            package test.pkg;

                            public class Foo {
                                @androidx.annotation.IntRange(from = 0)
                                public static final int VALUE = 1;
                            }
                        """,
                    ),
                ),
            expectedStubFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class Foo {
                            public Foo() { throw new RuntimeException("Stub!"); }
                            /**
                             * Value is 0 or greater.
                             * <br>
                             * First plugin.
                             * <br>
                             * Second plugin.
                             */
                            public static final int VALUE = 1;
                            }
                        """,
                    ),
                ),
        )

        assertThat(events)
            .containsExactly(
                "process:test.first",
                "process:test.second",
                "close:test.second",
                "close:test.first",
            )
            .inOrder()
    }

    @Test
    fun `forged ApiItem passed to DocLookupContext is rejected`() {
        val fakeItem =
            object : ApiItem {
                override val modifiers: ApiModifiers =
                    Proxy.newProxyInstance(
                        ApiModifiers::class.java.classLoader,
                        arrayOf(ApiModifiers::class.java),
                    ) { _, _, _ ->
                        throw UnsupportedOperationException()
                    } as ApiModifiers
                override val fileLocation = com.android.tools.metalava.reporter.FileLocation.UNKNOWN
                override val parent: ApiItem? = null
                override val containingClass: ApiClass? = null
                override val containingPackage: ApiPackage? = null
                override val itemDescription: String = "fake item"
            }

        var closed = false
        val plugin =
            object : AnnotationDocPlugin {
                override val id: String = "test.forged"
                override val spiVersion: Int = DocPluginSpi.SPI_VERSION
                override val supportedAnnotations: Set<String> = setOf("test.pkg.Trigger")

                override fun createSession(context: DocPluginInitContext) =
                    object : AnnotationDocSession {
                        override fun process(
                            annotation: ApiAnnotation,
                            target: ApiItem,
                            context: DocLookupContext,
                            sink: DocOutputSink,
                        ) {
                            context.reportError(fakeItem, "should fail")
                        }

                        override fun close() {
                            closed = true
                        }
                    }
            }

        val exception =
            assertThrows(IllegalArgumentException::class.java) {
                check(
                    docStubs = true,
                    docPlugins = listOf(plugin),
                    extraArguments = arrayOf(ARG_ENHANCE_DOCUMENTATION),
                    sourceFiles =
                        arrayOf(
                            java(
                                """
                                    package test.pkg;

                                    /** @hide */
                                    public @interface Trigger {}
                                """,
                            ),
                            java(
                                """
                                    package test.pkg;

                                    @Trigger
                                    public class Foo {}
                                """,
                            ),
                        ),
                )
            }
        assertThat(exception.message).contains("ApiItem was not produced by Metalava")
        assertThat(closed).isTrue()
    }

    @Test
    fun `bind rejects stale ApiAnnotation from another invocation`() {
        var capturedAnnotation: ApiAnnotation? = null
        val capturePlugin =
            object : AnnotationDocPlugin {
                override val id: String = "test.capture"
                override val spiVersion: Int = DocPluginSpi.SPI_VERSION
                override val supportedAnnotations: Set<String> = setOf("test.pkg.NestedConfig")

                override fun createSession(context: DocPluginInitContext) =
                    object : AnnotationDocSession {
                        override fun process(
                            annotation: ApiAnnotation,
                            target: ApiItem,
                            context: DocLookupContext,
                            sink: DocOutputSink,
                        ) {
                            capturedAnnotation = annotation
                        }
                    }
            }

        val sources =
            arrayOf(
                java(
                    """
                        package test.pkg;

                        /** @hide */
                        public @interface NestedConfig {
                            String note() default "default-note";
                        }
                    """,
                ),
                java(
                    """
                        package test.pkg;

                        @NestedConfig
                        public class Foo {}
                    """,
                ),
            )

        check(
            docStubs = true,
            docPlugins = listOf(capturePlugin),
            extraArguments = arrayOf(ARG_ENHANCE_DOCUMENTATION),
            sourceFiles = sources,
        )
        val staleAnnotation = checkNotNull(capturedAnnotation)

        val reusePlugin =
            object : AnnotationDocPlugin {
                override val id: String = "test.reuse"
                override val spiVersion: Int = DocPluginSpi.SPI_VERSION
                override val supportedAnnotations: Set<String> = setOf("test.pkg.NestedConfig")

                override fun createSession(context: DocPluginInitContext) =
                    object : AnnotationDocSession {
                        override fun process(
                            annotation: ApiAnnotation,
                            target: ApiItem,
                            context: DocLookupContext,
                            sink: DocOutputSink,
                        ) {
                            context.bind<NestedConfigProxy>(staleAnnotation, target)
                        }
                    }
            }

        val exception =
            assertThrows(IllegalArgumentException::class.java) {
                check(
                    docStubs = true,
                    docPlugins = listOf(reusePlugin),
                    extraArguments = arrayOf(ARG_ENHANCE_DOCUMENTATION),
                    sourceFiles = sources,
                )
            }
        assertThat(exception.message)
            .contains("ApiAnnotation does not belong to the active Metalava codebase")
    }

    @Test
    fun `unknown --doc-plugin-option plugin id fails fast`() {
        check(
            docStubs = true,
            extraArguments =
                arrayOf(
                    ARG_ENHANCE_DOCUMENTATION,
                    ARG_DOC_PLUGIN_OPTION,
                    "unknown.plugin:key=val",
                ),
            expectedFail =
                "Aborting: Unknown documentation plugin id(s) in --doc-plugin-option: " +
                    "'unknown.plugin' (no documentation plugins were loaded).",
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            public class Foo {}
                        """,
                    ),
                ),
        )
    }

    @Test
    fun `unreadable fileOption and reportConfigError fail fast and close already-opened sessions`() {
        var firstClosed = false
        val firstPlugin =
            object : AnnotationDocPlugin {
                override val id: String = "test.ok"
                override val spiVersion: Int = DocPluginSpi.SPI_VERSION
                override val supportedAnnotations: Set<String> = setOf("test.pkg.Unused")

                override fun createSession(context: DocPluginInitContext) =
                    object : AnnotationDocSession {
                        override fun process(
                            annotation: ApiAnnotation,
                            target: ApiItem,
                            context: DocLookupContext,
                            sink: DocOutputSink,
                        ) {}

                        override fun close() {
                            firstClosed = true
                        }
                    }
            }
        val failingPlugin =
            object : AnnotationDocPlugin {
                override val id: String = "test.badconfig"
                override val spiVersion: Int = DocPluginSpi.SPI_VERSION
                override val supportedAnnotations: Set<String> = setOf("test.pkg.Unused")

                override fun createSession(context: DocPluginInitContext): AnnotationDocSession {
                    assertThat(context.fileOption("missing")).isNull()
                    context.reportConfigError("required option 'mode' was not provided")
                    return object : AnnotationDocSession {
                        override fun process(
                            annotation: ApiAnnotation,
                            target: ApiItem,
                            context: DocLookupContext,
                            sink: DocOutputSink,
                        ) {}
                    }
                }
            }

        val missingFile = File(temporaryFolder.root, "no-such-file.xml")
        check(
            docStubs = true,
            docPlugins = listOf(firstPlugin, failingPlugin),
            extraArguments =
                arrayOf(
                    ARG_ENHANCE_DOCUMENTATION,
                    ARG_DOC_PLUGIN_OPTION,
                    "test.badconfig:missing=${missingFile.path}",
                ),
            expectedFail =
                """
                    Aborting: Documentation plugin configuration error(s):
                        [test.badconfig] Option 'missing' points to 'TESTROOT/no-such-file.xml', which does not exist or is not a readable file.
                        [test.badconfig] required option 'mode' was not provided
                """
                    .trimIndent(),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            public class Foo {}
                        """,
                    ),
                ),
        )
        assertThat(firstClosed).isTrue()
    }

    @Test
    fun `apiVersionLabel and unfinalizedApiVersionLabel resolve configured labels and defaults`() {
        val plugin =
            object : AnnotationDocPlugin {
                override val id: String = "test.versions"
                override val spiVersion: Int = DocPluginSpi.SPI_VERSION
                override val supportedAnnotations: Set<String> = setOf("test.pkg.Versioned")

                override fun createSession(context: DocPluginInitContext) =
                    object : AnnotationDocSession {
                        override fun process(
                            annotation: ApiAnnotation,
                            target: ApiItem,
                            context: DocLookupContext,
                            sink: DocOutputSink,
                        ) {
                            val v36 = context.apiVersionLabel("36.0")
                            val v35Normalized = context.apiVersionLabel("035.0")
                            val v34 = context.apiVersionLabel("34")
                            val next = context.unfinalizedApiVersionLabel()
                            sink.append("Versions: $v36, $v35Normalized, $v34, next=$next.")
                        }
                    }
            }

        val sources =
            arrayOf(
                java(
                    """
                        package test.pkg;

                        /** @hide */
                        public @interface Versioned {}
                    """,
                ),
                java(
                    """
                        package test.pkg;

                        public class Foo {
                            @Versioned
                            public void bar() {}
                        }
                    """,
                ),
            )

        // Default behavior without --api-version-label uses normalized numeric versions and 10000.
        check(
            docStubs = true,
            docPlugins = listOf(plugin),
            extraArguments = arrayOf(ARG_ENHANCE_DOCUMENTATION),
            sourceFiles = sources,
            expectedStubFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class Foo {
                            public Foo() { throw new RuntimeException("Stub!"); }
                            /** Versions: 36.0, 35.0, 34, next=10000. */
                            public void bar() { throw new RuntimeException("Stub!"); }
                            }
                        """,
                    ),
                ),
        )

        // Configured --api-version-label mappings override matching released and unfinalized
        // labels.
        check(
            docStubs = true,
            docPlugins = listOf(plugin),
            extraArguments =
                arrayOf(
                    ARG_ENHANCE_DOCUMENTATION,
                    ARG_API_VERSION_LABEL,
                    "36.0:Baklava",
                    ARG_API_VERSION_LABEL,
                    "10000:CinnamonBun",
                ),
            sourceFiles = sources,
            expectedStubFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class Foo {
                            public Foo() { throw new RuntimeException("Stub!"); }
                            /** Versions: Baklava, 35.0, 34, next=CinnamonBun. */
                            public void bar() { throw new RuntimeException("Stub!"); }
                            }
                        """,
                    ),
                ),
        )
    }

    @Test
    fun `apiVersionLabel reports DocPluginError and returns input unchanged on invalid version`() {
        val plugin =
            object : AnnotationDocPlugin {
                override val id: String = "test.versions"
                override val spiVersion: Int = DocPluginSpi.SPI_VERSION
                override val supportedAnnotations: Set<String> = setOf("test.pkg.BadVersion")

                override fun createSession(context: DocPluginInitContext) =
                    object : AnnotationDocSession {
                        override fun process(
                            annotation: ApiAnnotation,
                            target: ApiItem,
                            context: DocLookupContext,
                            sink: DocOutputSink,
                        ) {
                            val badWord = context.apiVersionLabel("not-a-version")
                            val empty = context.apiVersionLabel("")
                            val overflow = context.apiVersionLabel("99999999999999999999")
                            sink.append("Fallback: [$badWord] [$empty] [$overflow].")
                        }
                    }
            }

        check(
            docStubs = true,
            docPlugins = listOf(plugin),
            extraArguments = arrayOf(ARG_ENHANCE_DOCUMENTATION),
            expectedIssues =
                """
                    src/test/pkg/Foo.java:5: error: [test.versions] Invalid API version '' [DocPluginError]
                    src/test/pkg/Foo.java:5: error: [test.versions] Invalid API version '99999999999999999999' [DocPluginError]
                    src/test/pkg/Foo.java:5: error: [test.versions] Invalid API version 'not-a-version' [DocPluginError]
                """,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            /** @hide */
                            public @interface BadVersion {}
                        """,
                    ),
                    java(
                        """
                            package test.pkg;

                            public class Foo {
                                @BadVersion
                                public void bar() {}
                            }
                        """,
                    ),
                ),
            expectedStubFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class Foo {
                            public Foo() { throw new RuntimeException("Stub!"); }
                            /** Fallback: [not-a-version] [] [99999999999999999999]. */
                            public void bar() { throw new RuntimeException("Stub!"); }
                            }
                        """,
                    ),
                ),
        )
    }

    @Test
    fun `compiled JAR plugin binds proxy with ApiBindingConstructor, loads resource, and links cross-class`() {
        requirePluginLoadingSupported()
        val pluginJar =
            compilePluginJar(
                jarName = "external-bind-plugin.jar",
                sources =
                    mapOf(
                        "test/plugin/ExternalProxy.java" to
                            """
                                package test.plugin;

                                import com.android.tools.metalava.api.model.ApiFieldReferenceValue;
                                import com.android.tools.metalava.api.model.ApiItem;
                                import com.android.tools.metalava.api.model.binding.ApiBindingConstructor;

                                public final class ExternalProxy {
                                    public final ApiItem target;
                                    public final String title;
                                    public final ApiFieldReferenceValue constant;

                                    public ExternalProxy(String title) {
                                        throw new AssertionError("Unannotated constructor must not be selected");
                                    }

                                    @ApiBindingConstructor
                                    public ExternalProxy(
                                            ApiItem target,
                                            String title,
                                            ApiFieldReferenceValue constant) {
                                        this.target = target;
                                        this.title = title;
                                        this.constant = constant;
                                    }
                                }
                            """
                                .trimIndent(),
                        "test/plugin/ExternalBindPlugin.java" to
                            """
                                package test.plugin;

                                import com.android.tools.metalava.api.docplugin.AnnotationDocPlugin;
                                import com.android.tools.metalava.api.docplugin.AnnotationDocSession;
                                import com.android.tools.metalava.api.docplugin.DocLookupContext;
                                import com.android.tools.metalava.api.docplugin.DocOutputSink;
                                import com.android.tools.metalava.api.docplugin.DocPlacement;
                                import com.android.tools.metalava.api.docplugin.DocPluginInitContext;
                                import com.android.tools.metalava.api.docplugin.DocPluginSpi;
                                import com.android.tools.metalava.api.model.ApiAnnotation;
                                import com.android.tools.metalava.api.model.ApiField;
                                import com.android.tools.metalava.api.model.ApiItem;
                                import java.io.IOException;
                                import java.io.InputStream;
                                import java.nio.charset.StandardCharsets;
                                import java.util.Collections;
                                import java.util.Set;

                                public final class ExternalBindPlugin implements AnnotationDocPlugin {
                                    @Override
                                    public String getId() {
                                        return "test.externalbind";
                                    }

                                    @Override
                                    public int getSpiVersion() {
                                        return DocPluginSpi.SPI_VERSION;
                                    }

                                    @Override
                                    public Set<String> getSupportedAnnotations() {
                                        return Collections.singleton("test.pkg.ExternalDoc");
                                    }

                                    @Override
                                    public AnnotationDocSession createSession(DocPluginInitContext context) {
                                        if (context.fileOption("optional") != null) {
                                            context.reportConfigError("Expected omitted fileOption to be null");
                                        }
                                        if (context.stringOption("missing") != null) {
                                            context.reportConfigError("Expected omitted stringOption to be null");
                                        }
                                        final String resourcePrefix;
                                        try (InputStream stream =
                                                getClass().getResourceAsStream("/schemas/prefix.txt")) {
                                            if (stream == null) {
                                                throw new AssertionError("Missing bundled resource");
                                            }
                                            resourcePrefix =
                                                    new String(
                                                            stream.readAllBytes(),
                                                            StandardCharsets.UTF_8)
                                                            .trim();
                                        } catch (IOException e) {
                                            throw new RuntimeException(e);
                                        }
                                        return new AnnotationDocSession() {
                                            @Override
                                            public void process(
                                                    ApiAnnotation annotation,
                                                    ApiItem target,
                                                    DocLookupContext lookup,
                                                    DocOutputSink sink) {
                                                ExternalProxy proxy =
                                                        lookup.bind(
                                                                annotation,
                                                                target,
                                                                ExternalProxy.class);
                                                if (proxy == null) {
                                                    return;
                                                }
                                                ApiField field = proxy.constant.resolve();
                                                String labeledField =
                                                        lookup.linkToField(
                                                                target,
                                                                field,
                                                                "customLabel",
                                                                () -> "HIDDEN_FIELD");
                                                String classLink =
                                                        lookup.linkToClass(
                                                                target,
                                                                "test.other.Constants",
                                                                () -> "HIDDEN_CLASS");
                                                String methodLink =
                                                        lookup.linkToMethod(
                                                                target,
                                                                "test.other.Constants",
                                                                "helper",
                                                                Collections.emptyList(),
                                                                () -> "HIDDEN_METHOD");
                                                sink.append(
                                                        resourcePrefix
                                                                + ": "
                                                                + proxy.title
                                                                + " | "
                                                                + proxy.target.getItemDescription()
                                                                + " | "
                                                                + labeledField
                                                                + " | "
                                                                + classLink
                                                                + " | "
                                                                + methodLink,
                                                        DocPlacement.MAIN);
                                            }
                                        };
                                    }
                                }
                            """
                                .trimIndent(),
                    ),
                serviceProviders = listOf("test.plugin.ExternalBindPlugin"),
                resources = mapOf("schemas/prefix.txt" to "BundledPrefix\n"),
            )

        check(
            docStubs = true,
            checkCompilation = true,
            extraArguments = arrayOf(ARG_DOC_PLUGIN, pluginJar.path),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            /** @hide */
                            public @interface ExternalDoc {
                                String title();
                                int constant();
                            }
                        """,
                    ),
                    java(
                        """
                            package test.other;

                            public final class Constants {
                                public static final int FLAG_VALUE = 7;

                                public static void helper() {}
                            }
                        """,
                    ),
                    java(
                        """
                            package test.pkg;

                            import test.other.Constants;

                            public class Subject {
                                @ExternalDoc(title = "Details", constant = Constants.FLAG_VALUE)
                                public void run() {}
                            }
                        """,
                    ),
                ),
            expectedStubFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class Subject {
                            public Subject() { throw new RuntimeException("Stub!"); }
                            /** BundledPrefix: Details | method test.pkg.Subject.run() | {@link test.other.Constants#FLAG_VALUE customLabel} | {@link test.other.Constants} | {@link test.other.Constants#helper} */
                            public void run() { throw new RuntimeException("Stub!"); }
                            }
                        """,
                    ),
                ),
        )
    }

    @Test
    fun `two-argument ifFlag, ifSurface, and ifFlagBlock omit else branch and format multiline blocks`() {
        val plugin =
            object : AnnotationDocPlugin {
                override val id: String = "test.cond2"
                override val spiVersion: Int = DocPluginSpi.SPI_VERSION
                override val supportedAnnotations: Set<String> = setOf("test.pkg.CondDoc2")

                override fun createSession(context: DocPluginInitContext) =
                    object : AnnotationDocSession {
                        override fun process(
                            annotation: ApiAnnotation,
                            target: ApiItem,
                            context: DocLookupContext,
                            sink: DocOutputSink,
                        ) {
                            val body = buildString {
                                append("Base.")
                                append(context.ifFlag("test.pkg.Flags.FLAG_ON", " OnOnly."))
                                append(context.ifFlag("test.pkg.Flags.FLAG_OFF", " OffOnly."))
                                append(context.ifSurface("system", " SystemOnly."))
                                append("\n")
                                append(
                                    context.ifFlagBlock(
                                        "test.pkg.Flags.FLAG_ON",
                                        "@see test.pkg.FlaggedTarget\n\n    continuation line",
                                    )
                                )
                                append("\n")
                                append(
                                    context.ifFlagBlock(
                                        "test.pkg.Flags.FLAG_OFF",
                                        "@see test.pkg.RevertedTarget",
                                    )
                                )
                            }
                            sink.append(body, DocPlacement.MAIN)
                        }
                    }
            }

        val flagsConfig =
            xml(
                "flags.xml",
                """
                    <config xmlns="http://www.google.com/tools/metalava/config">
                      <api-flags>
                        <api-flag package="test.pkg" name="flag_on" mutability="immutable" status="enabled"/>
                        <api-flag package="test.pkg" name="flag_off" mutability="immutable" status="disabled"/>
                      </api-flags>
                    </config>
                """,
            )

        val sharedSources =
            arrayOf(
                java(
                    """
                        package android.annotation;

                        public @interface FlaggedApi {
                            String value();
                        }
                    """,
                ),
                java(
                    """
                        package test.pkg;

                        import android.annotation.Hide;

                        @Hide
                        public final class Flags {
                            public static final String FLAG_ON = "test.pkg.flag_on";
                            public static final String FLAG_OFF = "test.pkg.flag_off";
                        }
                    """,
                ),
                java(
                    """
                        package test.pkg;

                        import android.annotation.Hide;

                        @Hide
                        public @interface CondDoc2 {}
                    """,
                ),
                java(
                    """
                        package test.pkg;

                        @android.annotation.FlaggedApi(Flags.FLAG_ON)
                        public class FlaggedTarget {}
                    """,
                ),
                java(
                    """
                        package test.pkg;

                        @android.annotation.FlaggedApi(Flags.FLAG_OFF)
                        public class RevertedTarget {}
                    """,
                ),
                java(
                    """
                        package test.pkg;

                        @CondDoc2
                        public class Subject {}
                    """,
                ),
            )

        check(
            docStubs = true,
            docPlugins = listOf(plugin),
            apiSurface = KnownApiSurface.PUBLIC,
            checkCompatibilityApiReleased = "// Signature format: 5.0\n",
            configFiles = arrayOf(flagsConfig),
            sourceFiles = sharedSources,
            expectedStubFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            /**
                             * Base. OnOnly.
                             * @see test.pkg.FlaggedTarget continuation line
                             */
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class Subject {
                            public Subject() { throw new RuntimeException("Stub!"); }
                            }
                        """,
                    ),
                ),
        )

        check(
            docStubs = true,
            docPlugins = listOf(plugin),
            apiSurface = KnownApiSurface.SYSTEM,
            checkCompatibilityApiReleased = "// Signature format: 5.0\n",
            configFiles = arrayOf(flagsConfig),
            sourceFiles = sharedSources,
            expectedStubFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            /**
                             * Base. OnOnly. SystemOnly.
                             * @see test.pkg.FlaggedTarget continuation line
                             */
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class Subject {
                            public Subject() { throw new RuntimeException("Stub!"); }
                            }
                        """,
                    ),
                ),
        )
    }

    @Test
    fun `meta-annotation triggers plugin dispatch on annotated target`() {
        val plugin =
            object : AnnotationDocPlugin {
                override val id: String = "test.meta"
                override val spiVersion: Int = DocPluginSpi.SPI_VERSION
                override val supportedAnnotations: Set<String> = setOf("test.pkg.MetaLeaf")

                override fun createSession(context: DocPluginInitContext) =
                    object : AnnotationDocSession {
                        override fun process(
                            annotation: ApiAnnotation,
                            target: ApiItem,
                            context: DocLookupContext,
                            sink: DocOutputSink,
                        ) {
                            val label = annotation.attributeValue("value")?.asString() ?: ""
                            sink.append("Meta: $label.", DocPlacement.MAIN)
                        }
                    }
            }

        check(
            docStubs = true,
            docPlugins = listOf(plugin),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            /** @hide */
                            public @interface MetaLeaf {
                                String value();
                            }
                        """,
                    ),
                    java(
                        """
                            package test.pkg;

                            /** @hide */
                            @MetaLeaf("inherited-tag")
                            public @interface MetaWrapper {}
                        """,
                    ),
                    java(
                        """
                            package test.pkg;

                            public class Entry {
                                @MetaWrapper
                                public void action() {}
                            }
                        """,
                    ),
                ),
            expectedStubFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class Entry {
                            public Entry() { throw new RuntimeException("Stub!"); }
                            /** Meta: inherited-tag. */
                            public void action() { throw new RuntimeException("Stub!"); }
                            }
                        """,
                    ),
                ),
        )
    }

    @Test
    fun `unknown --doc-plugin-option lists loaded plugins in sorted order`() {
        fun noopPlugin(id: String) =
            object : AnnotationDocPlugin {
                override val id: String = id
                override val spiVersion: Int = DocPluginSpi.SPI_VERSION
                override val supportedAnnotations: Set<String> = setOf("test.pkg.Unused")

                override fun createSession(context: DocPluginInitContext) =
                    object : AnnotationDocSession {
                        override fun process(
                            annotation: ApiAnnotation,
                            target: ApiItem,
                            context: DocLookupContext,
                            sink: DocOutputSink,
                        ) {}
                    }
            }

        check(
            docStubs = true,
            docPlugins = listOf(noopPlugin("test.zeta"), noopPlugin("test.alpha")),
            extraArguments =
                arrayOf(
                    ARG_ENHANCE_DOCUMENTATION,
                    ARG_DOC_PLUGIN_OPTION,
                    "test.typo:key=val",
                ),
            expectedFail =
                "Aborting: Unknown documentation plugin id(s) in --doc-plugin-option: " +
                    "'test.typo' (loaded plugins: 'test.alpha', 'test.zeta').",
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            public class Foo {}
                        """,
                    ),
                ),
        )
    }

    @Test
    fun `stale ApiItem and forged ApiAnnotation are rejected`() {
        var capturedItem: ApiItem? = null
        val capturePlugin =
            object : AnnotationDocPlugin {
                override val id: String = "test.captureitem"
                override val spiVersion: Int = DocPluginSpi.SPI_VERSION
                override val supportedAnnotations: Set<String> = setOf("test.pkg.NestedConfig")

                override fun createSession(context: DocPluginInitContext) =
                    object : AnnotationDocSession {
                        override fun process(
                            annotation: ApiAnnotation,
                            target: ApiItem,
                            context: DocLookupContext,
                            sink: DocOutputSink,
                        ) {
                            capturedItem = target
                        }
                    }
            }

        val sources =
            arrayOf(
                java(
                    """
                        package test.pkg;

                        /** @hide */
                        public @interface NestedConfig {
                            String note() default "default-note";
                        }
                    """,
                ),
                java(
                    """
                        package test.pkg;

                        @NestedConfig
                        public class Foo {}
                    """,
                ),
            )

        check(
            docStubs = true,
            docPlugins = listOf(capturePlugin),
            extraArguments = arrayOf(ARG_ENHANCE_DOCUMENTATION),
            sourceFiles = sources,
        )
        val staleItem = checkNotNull(capturedItem)

        val staleItemPlugin =
            object : AnnotationDocPlugin {
                override val id: String = "test.staleitem"
                override val spiVersion: Int = DocPluginSpi.SPI_VERSION
                override val supportedAnnotations: Set<String> = setOf("test.pkg.NestedConfig")

                override fun createSession(context: DocPluginInitContext) =
                    object : AnnotationDocSession {
                        override fun process(
                            annotation: ApiAnnotation,
                            target: ApiItem,
                            context: DocLookupContext,
                            sink: DocOutputSink,
                        ) {
                            context.reportError(staleItem, "should fail")
                        }
                    }
            }

        val staleException =
            assertThrows(IllegalArgumentException::class.java) {
                check(
                    docStubs = true,
                    docPlugins = listOf(staleItemPlugin),
                    extraArguments = arrayOf(ARG_ENHANCE_DOCUMENTATION),
                    sourceFiles = sources,
                )
            }
        assertThat(staleException.message)
            .contains("ApiItem does not belong to the active Metalava codebase")

        val fakeAnnotation =
            object : ApiAnnotation {
                override val qualifiedName: String = "test.pkg.NestedConfig"
                override val explicitAttributes: Map<String, ApiValue> = emptyMap()

                override fun attributeValue(name: String): ApiValue? = null
            }

        val forgedAnnotationPlugin =
            object : AnnotationDocPlugin {
                override val id: String = "test.forgedann"
                override val spiVersion: Int = DocPluginSpi.SPI_VERSION
                override val supportedAnnotations: Set<String> = setOf("test.pkg.NestedConfig")

                override fun createSession(context: DocPluginInitContext) =
                    object : AnnotationDocSession {
                        override fun process(
                            annotation: ApiAnnotation,
                            target: ApiItem,
                            context: DocLookupContext,
                            sink: DocOutputSink,
                        ) {
                            context.bind<NestedConfigProxy>(fakeAnnotation, target)
                        }
                    }
            }

        val forgedException =
            assertThrows(IllegalArgumentException::class.java) {
                check(
                    docStubs = true,
                    docPlugins = listOf(forgedAnnotationPlugin),
                    extraArguments = arrayOf(ARG_ENHANCE_DOCUMENTATION),
                    sourceFiles = sources,
                )
            }
        assertThat(forgedException.message).contains("ApiAnnotation was not produced by Metalava")
    }

    @Test
    fun `close closes earlier sessions and attaches suppressed exceptions`() {
        val closeOrder = mutableListOf<String>()

        fun failingClosePlugin(id: String) =
            object : AnnotationDocPlugin {
                override val id: String = id
                override val spiVersion: Int = DocPluginSpi.SPI_VERSION
                override val supportedAnnotations: Set<String> = setOf("test.pkg.Unused")

                override fun createSession(context: DocPluginInitContext) =
                    object : AnnotationDocSession {
                        override fun process(
                            annotation: ApiAnnotation,
                            target: ApiItem,
                            context: DocLookupContext,
                            sink: DocOutputSink,
                        ) {}

                        override fun close() {
                            closeOrder.add(id)
                            throw IllegalStateException("close failed: $id")
                        }
                    }
            }

        val exception =
            assertThrows(IllegalStateException::class.java) {
                check(
                    docStubs = true,
                    docPlugins =
                        listOf(
                            failingClosePlugin("test.first"),
                            failingClosePlugin("test.second"),
                        ),
                    extraArguments = arrayOf(ARG_ENHANCE_DOCUMENTATION),
                    sourceFiles =
                        arrayOf(
                            java(
                                """
                                    package test.pkg;

                                    public class Foo {}
                                """,
                            ),
                        ),
                )
            }

        assertThat(closeOrder).containsExactly("test.second", "test.first").inOrder()
        assertThat(exception.message).isEqualTo("close failed: test.second")
        assertThat(exception.suppressed.map { it.message })
            .containsExactly("close failed: test.first")
    }

    @Test
    fun `plugin queries permissionProtectionLevel and hasManifest across multiple manifests`() {
        val plugin =
            object : AnnotationDocPlugin {
                override val id: String = "test.manifest"
                override val spiVersion: Int = DocPluginSpi.SPI_VERSION
                override val supportedAnnotations: Set<String> = setOf("test.pkg.DocPerm")

                override fun createSession(context: DocPluginInitContext): AnnotationDocSession {
                    val hasManifest = context.hasManifest()
                    return object : AnnotationDocSession {
                        override fun process(
                            annotation: ApiAnnotation,
                            target: ApiItem,
                            context: DocLookupContext,
                            sink: DocOutputSink,
                        ) {
                            val perm = annotation.attributeValue("value")?.asString() ?: return
                            val level = context.permissionProtectionLevel(perm)
                            val renderedLevel =
                                when {
                                    level == null -> "<null>"
                                    level.isEmpty() -> "<empty>"
                                    else -> level
                                }
                            sink.append("hasManifest=$hasManifest, $perm=$renderedLevel.")
                        }
                    }
                }
            }

        val sources =
            arrayOf(
                java(
                    """
                        package test.pkg;

                        /** @hide */
                        public @interface DocPerm {
                            String value();
                        }
                    """,
                ),
                java(
                    """
                        package test.pkg;

                        public class CarProps {
                            @DocPerm("android.car.permission.CAR_ENERGY")
                            public static final int ENERGY = 1;

                            @DocPerm("android.permission.ACCESS_FINE_LOCATION")
                            public static final int LOCATION = 2;

                            @DocPerm("android.car.permission.UNSPECIFIED_LEVEL")
                            public static final int UNSPECIFIED = 3;

                            @DocPerm("android.car.permission.UNKNOWN")
                            public static final int UNKNOWN = 4;
                        }
                    """,
                ),
            )

        // Without --manifest, hasManifest() is false and permissionProtectionLevel() returns null.
        check(
            docStubs = true,
            docPlugins = listOf(plugin),
            sourceFiles = sources,
            expectedStubFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class CarProps {
                            public CarProps() { throw new RuntimeException("Stub!"); }
                            /** hasManifest=false, android.car.permission.CAR_ENERGY=<null>. */
                            public static final int ENERGY = 1;
                            /** hasManifest=false, android.permission.ACCESS_FINE_LOCATION=<null>. */
                            public static final int LOCATION = 2;
                            /** hasManifest=false, android.car.permission.UNKNOWN=<null>. */
                            public static final int UNKNOWN = 4;
                            /** hasManifest=false, android.car.permission.UNSPECIFIED_LEVEL=<null>. */
                            public static final int UNSPECIFIED = 3;
                            }
                        """,
                    ),
                ),
        )

        // With multiple --manifest files, permissions from every manifest are resolved.
        check(
            docStubs = true,
            docPlugins = listOf(plugin),
            sourceFiles = sources,
            manifests =
                listOf(
                    """
                        <?xml version="1.0" encoding="UTF-8"?>
                        <manifest xmlns:android="http://schemas.android.com/apk/res/android">
                            <permission
                                android:name="android.car.permission.CAR_ENERGY"
                                android:protectionLevel="dangerous" />
                            <permission
                                android:name="android.car.permission.UNSPECIFIED_LEVEL" />
                        </manifest>
                    """,
                    """
                        <?xml version="1.0" encoding="UTF-8"?>
                        <manifest xmlns:android="http://schemas.android.com/apk/res/android">
                            <permission
                                android:name="android.permission.ACCESS_FINE_LOCATION"
                                android:protectionLevel="dangerous|instant" />
                        </manifest>
                    """,
                ),
            expectedStubFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class CarProps {
                            public CarProps() { throw new RuntimeException("Stub!"); }
                            /** hasManifest=true, android.car.permission.CAR_ENERGY=dangerous. */
                            public static final int ENERGY = 1;
                            /** hasManifest=true, android.permission.ACCESS_FINE_LOCATION=dangerous|instant. */
                            public static final int LOCATION = 2;
                            /** hasManifest=true, android.car.permission.UNKNOWN=<null>. */
                            public static final int UNKNOWN = 4;
                            /** hasManifest=true, android.car.permission.UNSPECIFIED_LEVEL=<empty>. */
                            public static final int UNSPECIFIED = 3;
                            }
                        """,
                    ),
                ),
        )
    }

    @Test
    fun `plugin requiring manifest can fail fast via hasManifest in createSession`() {
        val plugin =
            object : AnnotationDocPlugin {
                override val id: String = "test.requiremanifest"
                override val spiVersion: Int = DocPluginSpi.SPI_VERSION
                override val supportedAnnotations: Set<String> = setOf("test.pkg.DocPerm")

                override fun createSession(context: DocPluginInitContext): AnnotationDocSession {
                    if (!context.hasManifest()) {
                        context.reportConfigError("At least one --manifest file is required.")
                    }
                    return object : AnnotationDocSession {
                        override fun process(
                            annotation: ApiAnnotation,
                            target: ApiItem,
                            context: DocLookupContext,
                            sink: DocOutputSink,
                        ) {}
                    }
                }
            }

        check(
            docStubs = true,
            docPlugins = listOf(plugin),
            extraArguments = arrayOf(ARG_ENHANCE_DOCUMENTATION),
            expectedFail =
                "Aborting: Documentation plugin configuration error(s):\n" +
                    "    [test.requiremanifest] At least one --manifest file is required.",
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            public class Api {}
                        """,
                    ),
                ),
        )
    }

    @Test
    fun `JAR-loaded plugin accesses manifest permission protection levels`() {
        requirePluginLoadingSupported()
        val pluginJar =
            compilePluginJar(
                jarName = "manifest-plugin.jar",
                sources =
                    mapOf(
                        "test/plugin/ManifestJarPlugin.java" to
                            """
                                package test.plugin;

                                import com.android.tools.metalava.api.docplugin.AnnotationDocPlugin;
                                import com.android.tools.metalava.api.docplugin.AnnotationDocSession;
                                import com.android.tools.metalava.api.docplugin.DocLookupContext;
                                import com.android.tools.metalava.api.docplugin.DocOutputSink;
                                import com.android.tools.metalava.api.docplugin.DocPlacement;
                                import com.android.tools.metalava.api.docplugin.DocPluginInitContext;
                                import com.android.tools.metalava.api.docplugin.DocPluginSpi;
                                import com.android.tools.metalava.api.model.ApiAnnotation;
                                import com.android.tools.metalava.api.model.ApiItem;
                                import java.util.Collections;
                                import java.util.Set;

                                public final class ManifestJarPlugin implements AnnotationDocPlugin {
                                    @Override
                                    public String getId() {
                                        return "test.jarmanifest";
                                    }

                                    @Override
                                    public int getSpiVersion() {
                                        return DocPluginSpi.SPI_VERSION;
                                    }

                                    @Override
                                    public Set<String> getSupportedAnnotations() {
                                        return Collections.singleton("test.pkg.DocPerm");
                                    }

                                    @Override
                                    public AnnotationDocSession createSession(
                                            DocPluginInitContext context) {
                                        final boolean hasManifest = context.hasManifest();
                                        return new AnnotationDocSession() {
                                            @Override
                                            public void process(
                                                    ApiAnnotation annotation,
                                                    ApiItem target,
                                                    DocLookupContext lookup,
                                                    DocOutputSink sink) {
                                                String perm =
                                                        annotation.attributeValue("value")
                                                                .asString();
                                                String level =
                                                        lookup.permissionProtectionLevel(perm);
                                                sink.append(
                                                        "JAR(" + hasManifest + "): " + level + ".",
                                                        DocPlacement.MAIN);
                                            }
                                        };
                                    }
                                }
                            """
                                .trimIndent(),
                    ),
                serviceProviders = listOf("test.plugin.ManifestJarPlugin"),
            )

        check(
            docStubs = true,
            extraArguments = arrayOf(ARG_DOC_PLUGIN, pluginJar.path),
            manifest =
                """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <manifest xmlns:android="http://schemas.android.com/apk/res/android">
                        <permission
                            android:name="android.car.permission.CAR_SPEED"
                            android:protectionLevel="signature|privileged" />
                    </manifest>
                """,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            /** @hide */
                            public @interface DocPerm {
                                String value();
                            }
                        """,
                    ),
                    java(
                        """
                            package test.pkg;

                            public class Props {
                                @DocPerm("android.car.permission.CAR_SPEED")
                                public static final int SPEED = 1;
                            }
                        """,
                    ),
                ),
            expectedStubFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class Props {
                            public Props() { throw new RuntimeException("Stub!"); }
                            /** JAR(true): signature|privileged. */
                            public static final int SPEED = 1;
                            }
                        """,
                    ),
                ),
        )
    }

    @RequiresCapabilities(Capability.KOTLIN)
    @Test
    fun `typealiases are excluded from DocLookupContext ApiClass lookups`() {
        val seenTargets = mutableListOf<String>()
        val aliasType =
            Proxy.newProxyInstance(
                ApiClassType::class.java.classLoader,
                arrayOf(ApiClassType::class.java),
            ) { _, method, _ ->
                when (method.name) {
                    "getQualifiedName" -> "test.pkg.MyAlias"
                    else -> throw UnsupportedOperationException(method.name)
                }
            } as ApiClassType
        val classType =
            Proxy.newProxyInstance(
                ApiClassType::class.java.classLoader,
                arrayOf(ApiClassType::class.java),
            ) { _, method, _ ->
                when (method.name) {
                    "getQualifiedName" -> "test.pkg.Foo"
                    else -> throw UnsupportedOperationException(method.name)
                }
            } as ApiClassType

        val plugin =
            object : AnnotationDocPlugin {
                override val id: String = "test.typealias"
                override val spiVersion: Int = DocPluginSpi.SPI_VERSION
                override val supportedAnnotations: Set<String> = setOf("test.pkg.Trigger")

                override fun createSession(context: DocPluginInitContext) =
                    object : AnnotationDocSession {
                        override fun process(
                            annotation: ApiAnnotation,
                            target: ApiItem,
                            context: DocLookupContext,
                            sink: DocOutputSink,
                        ) {
                            assertThat(target).isInstanceOf(ApiClass::class.java)
                            assertThat(context.findClass("test.pkg.MyAlias")).isNull()
                            assertThat(context.resolveClass("test.pkg.MyAlias")).isNull()
                            assertThat(context.resolveClass(aliasType)).isNull()
                            assertThat(context.findClass("test.pkg.Foo")).isNotNull()
                            assertThat(context.resolveClass("test.pkg.Foo")).isNotNull()
                            assertThat(context.resolveClass(classType)).isNotNull()
                            seenTargets.add("class:${(target as ApiClass).qualifiedName}")
                        }

                        override fun close() = Unit
                    }
            }

        check(
            docStubs = true,
            docPlugins = listOf(plugin),
            extraArguments = arrayOf(ARG_ENHANCE_DOCUMENTATION),
            sourceFiles =
                arrayOf(
                    kotlin(
                        """
                            package test.pkg

                            /** @hide */
                            annotation class Trigger

                            typealias MyAlias = String

                            @Trigger
                            class Foo
                        """,
                    ),
                ),
        )

        assertThat(seenTargets).containsExactly("class:test.pkg.Foo")
    }

    @Test
    fun `DocPluginRuntime wraps typealias targets as ApiTypeAlias and filters ClassTypeItem`() {
        val codebase =
            ApiFile.parseApi(
                listOf(
                    SignatureFile.fromText(
                        "api.txt",
                        """
                            // Signature format: 5.0
                            package test.pkg {
                              public class Foo {
                              }
                              @test.pkg.Trigger public typealias MyAlias = String;
                            }
                        """,
                    ),
                ),
            )
        val aliasItem = codebase.assertClass("test.pkg.MyAlias")
        val fooItem = codebase.assertClass("test.pkg.Foo")
        val annotation = aliasItem.modifiers.annotations.single()
        val seenTargets = mutableListOf<String>()

        val plugin =
            object : AnnotationDocPlugin {
                override val id: String = "test.typealias.dispatch"
                override val spiVersion: Int = DocPluginSpi.SPI_VERSION
                override val supportedAnnotations: Set<String> = setOf("test.pkg.Trigger")

                override fun createSession(context: DocPluginInitContext) =
                    object : AnnotationDocSession {
                        override fun process(
                            annotation: ApiAnnotation,
                            target: ApiItem,
                            context: DocLookupContext,
                            sink: DocOutputSink,
                        ) {
                            assertThat(target).isInstanceOf(ApiTypeAlias::class.java)
                            assertThat(target).isNotInstanceOf(ApiClass::class.java)
                            assertThat(context.resolveClass(aliasItem.type)).isNull()
                            assertThat(context.resolveClass(fooItem.type)).isNotNull()

                            // Verify requireActiveItem unwraps the ApiTypeAlias adapter.
                            assertThat(context.linkToClass(target, "test.pkg.Foo") { "hidden" })
                                .contains("Foo")
                            seenTargets.add((target as ApiTypeAlias).qualifiedName)
                        }

                        override fun close() = Unit
                    }
            }

        DocPluginRuntime.open(
                codebase = codebase,
                reporter = ThrowingReporter.INSTANCE,
                pluginJars = emptyList(),
                extraPlugins = listOf(plugin),
                pluginOptions = emptyMap(),
                cliOptionPluginIds = emptySet(),
            )
            .use { runtime -> runtime.process(annotation, aliasItem, ThrowingReporter.INSTANCE) }

        assertThat(seenTargets).containsExactly("test.pkg.MyAlias")
    }

    private class TypeAliasTargetBindProxy(
        val alias: ApiTypeAlias,
        val item: ApiItem,
        val field: ApiField?,
        val validCls: ApiClass?,
    )

    private class TypeAliasApiClassAttrProxy(
        val cls: ApiClass?,
    )

    @Test
    fun `DocPluginRuntime bind adapts typealias target to ApiTypeAlias and filters ApiClass attrs`() {
        val codebase =
            ApiFile.parseApi(
                listOf(
                    SignatureFile.fromText(
                        "api.txt",
                        """
                            // Signature format: 5.0
                            package test.pkg {
                              public class Foo {
                              }
                              @test.pkg.Trigger(cls = test.pkg.MyAlias.class, validCls = test.pkg.Foo.class) public typealias MyAlias = String;
                            }
                        """,
                    ),
                ),
            )
        val aliasItem = codebase.assertClass("test.pkg.MyAlias")
        val annotation = aliasItem.modifiers.annotations.single()
        val boundNames = mutableListOf<String>()

        val plugin =
            object : AnnotationDocPlugin {
                override val id: String = "test.typealias.bind"
                override val spiVersion: Int = DocPluginSpi.SPI_VERSION
                override val supportedAnnotations: Set<String> = setOf("test.pkg.Trigger")

                override fun createSession(context: DocPluginInitContext) =
                    object : AnnotationDocSession {
                        override fun process(
                            annotation: ApiAnnotation,
                            target: ApiItem,
                            context: DocLookupContext,
                            sink: DocOutputSink,
                        ) {
                            val bound =
                                context.bind(
                                    annotation,
                                    target,
                                    TypeAliasTargetBindProxy::class.java
                                )
                            assertThat(bound).isNotNull()
                            assertThat(bound!!.alias.qualifiedName).isEqualTo("test.pkg.MyAlias")
                            assertThat(bound.item).isInstanceOf(ApiTypeAlias::class.java)
                            assertThat(bound.item).isNotInstanceOf(ApiClass::class.java)
                            assertThat(bound.field).isNull()
                            assertThat(bound.validCls?.qualifiedName).isEqualTo("test.pkg.Foo")
                            boundNames.add(bound.alias.qualifiedName)

                            // A class-literal attribute referencing a typealias must not bind as
                            // ApiClass.
                            val attrBound =
                                context.bind(
                                    annotation,
                                    target,
                                    TypeAliasApiClassAttrProxy::class.java,
                                )
                            assertThat(attrBound).isNull()
                        }

                        override fun close() = Unit
                    }
            }

        val recordingReporter = RecordingReporter()

        DocPluginRuntime.open(
                codebase = codebase,
                reporter = recordingReporter,
                pluginJars = emptyList(),
                extraPlugins = listOf(plugin),
                pluginOptions = emptyMap(),
                cliOptionPluginIds = emptySet(),
            )
            .use { runtime -> runtime.process(annotation, aliasItem, recordingReporter) }

        assertThat(boundNames).containsExactly("test.pkg.MyAlias")
        assertThat(recordingReporter.issues).contains("Attribute 'cls' is invalid")
    }

    @Test
    fun `compiled JAR plugin can read ApiItem fileLocation through isolated ClassLoader`() {
        requirePluginLoadingSupported()
        val pluginJar =
            compilePluginJar(
                jarName = "location-doc-plugin.jar",
                sources =
                    mapOf(
                        "test/plugin/LocationDocPlugin.java" to
                            """
                                package test.plugin;

                                import com.android.tools.metalava.api.docplugin.AnnotationDocPlugin;
                                import com.android.tools.metalava.api.docplugin.AnnotationDocSession;
                                import com.android.tools.metalava.api.docplugin.DocLookupContext;
                                import com.android.tools.metalava.api.docplugin.DocOutputSink;
                                import com.android.tools.metalava.api.docplugin.DocPlacement;
                                import com.android.tools.metalava.api.docplugin.DocPluginInitContext;
                                import com.android.tools.metalava.api.docplugin.DocPluginSpi;
                                import com.android.tools.metalava.api.model.ApiAnnotation;
                                import com.android.tools.metalava.api.model.ApiItem;
                                import com.android.tools.metalava.api.reporter.ApiFileLocation;
                                import java.util.Collections;
                                import java.util.Set;

                                public final class LocationDocPlugin implements AnnotationDocPlugin {
                                    @Override
                                    public String getId() {
                                        return "test.location";
                                    }

                                    @Override
                                    public int getSpiVersion() {
                                        return DocPluginSpi.SPI_VERSION;
                                    }

                                    @Override
                                    public Set<String> getSupportedAnnotations() {
                                        return Collections.singleton("test.pkg.Locate");
                                    }

                                    @Override
                                    public AnnotationDocSession createSession(DocPluginInitContext context) {
                                        return new AnnotationDocSession() {
                                            @Override
                                            public void process(
                                                    ApiAnnotation annotation,
                                                    ApiItem target,
                                                    DocLookupContext lookup,
                                                    DocOutputSink sink) {
                                                ApiFileLocation loc = target.getFileLocation();
                                                String file = loc.getFilename();
                                                String base =
                                                        file == null
                                                                ? "unknown"
                                                                : file.substring(file.lastIndexOf('/') + 1);
                                                sink.append(
                                                        "Declared at " + base + ":" + loc.getLine(),
                                                        DocPlacement.MAIN);
                                            }
                                        };
                                    }
                                }
                            """
                                .trimIndent(),
                    ),
                serviceProviders = listOf("test.plugin.LocationDocPlugin"),
            )

        check(
            extraArguments = arrayOf(ARG_DOC_PLUGIN, pluginJar.path),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            /** @hide */
                            public @interface Locate {}
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            @Locate
                            public class Sample {
                                @Locate
                                public void action() {}
                            }
                        """
                    ),
                ),
            docStubs = true,
            expectedStubFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            /** Declared at Sample.java:4 */
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class Sample {
                            public Sample() { throw new RuntimeException("Stub!"); }
                            /** Declared at Sample.java:6 */
                            public void action() { throw new RuntimeException("Stub!"); }
                            }
                        """
                    ),
                ),
        )
    }

    @Test
    fun `plugin-registered issues resolve docUrl precedence and omit built-in template fallback`() {
        val issuesWithTemplate =
            object : ApiIssueSet() {
                override val docUrlTemplate: String = "https://plugin.example.com/issues/{issue}"

                val EXPLICIT_URL_ISSUE by
                    issue(
                        ApiSeverity.WARNING,
                        summary = "Plugin issue with explicit docUrl",
                        category = ApiIssueCategory.DOCUMENTATION,
                        docUrl = "https://override.example.com/custom-doc",
                    )
                val TEMPLATED_URL_ISSUE by
                    issue(
                        ApiSeverity.WARNING,
                        summary = "Plugin issue using provider docUrlTemplate",
                        category = ApiIssueCategory.DOCUMENTATION,
                    )
            }
        val issuesWithoutUrls =
            object : ApiIssueSet() {
                val NO_URL_PLUGIN_ISSUE by
                    issue(
                        ApiSeverity.WARNING,
                        summary = "Plugin issue with no URL metadata",
                        category = ApiIssueCategory.DOCUMENTATION,
                    )
            }

        val templatedPlugin =
            object : AnnotationDocPlugin {
                override val id: String = "test.templated"
                override val spiVersion: Int = DocPluginSpi.SPI_VERSION
                override val supportedAnnotations: Set<String> = setOf("test.pkg.Trigger")
                override val issueProvider: ApiIssueProvider = issuesWithTemplate

                override fun createSession(context: DocPluginInitContext): AnnotationDocSession =
                    object : AnnotationDocSession {
                        override fun process(
                            annotation: ApiAnnotation,
                            target: ApiItem,
                            context: DocLookupContext,
                            sink: DocOutputSink,
                        ) {
                            context.report(
                                issuesWithTemplate.EXPLICIT_URL_ISSUE,
                                target,
                                "explicit doc message",
                            )
                            context.report(
                                issuesWithTemplate.TEMPLATED_URL_ISSUE,
                                target,
                                "templated doc message",
                            )
                        }
                    }
            }
        val plainPlugin =
            object : AnnotationDocPlugin {
                override val id: String = "test.plain"
                override val spiVersion: Int = DocPluginSpi.SPI_VERSION
                override val supportedAnnotations: Set<String> = setOf("test.pkg.Trigger")
                override val issueProvider: ApiIssueProvider = issuesWithoutUrls

                override fun createSession(context: DocPluginInitContext): AnnotationDocSession =
                    object : AnnotationDocSession {
                        override fun process(
                            annotation: ApiAnnotation,
                            target: ApiItem,
                            context: DocLookupContext,
                            sink: DocOutputSink,
                        ) {
                            context.report(
                                issuesWithoutUrls.NO_URL_PLUGIN_ISSUE,
                                target,
                                "no-url doc message",
                            )
                        }
                    }
            }

        check(
            docStubs = true,
            docPlugins = listOf(templatedPlugin, plainPlugin),
            extraArguments =
                arrayOf(
                    ARG_ENHANCE_DOCUMENTATION,
                    ARG_ISSUE_DOC_URL_TEMPLATE,
                    "https://metalava.example.com/builtin/{issue}",
                ),
            expectedIssues =
                """
                    src/test/pkg/Foo.java:5: warning: explicit doc message [ExplicitUrlIssue] (see https://override.example.com/custom-doc)
                    src/test/pkg/Foo.java:5: warning: no-url doc message [NoUrlPluginIssue]
                    src/test/pkg/Foo.java:5: warning: templated doc message [TemplatedUrlIssue] (see https://plugin.example.com/issues/TemplatedUrlIssue)
                """,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            /** @hide */
                            public @interface Trigger {}
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public class Foo {
                                @Trigger
                                public void action() {}
                            }
                        """
                    ),
                ),
        )
    }

    @Test
    fun `plugin-registered issues honor CLI flags, XML config, baselines, and suppression`() {
        val pluginIssues =
            object : ApiIssueSet() {
                val STANDARD_ISSUE by
                    issue(
                        ApiSeverity.WARNING,
                        summary = "Standard suppressible plugin issue",
                        category = ApiIssueCategory.DOCUMENTATION,
                    )
                val BASELINED_ISSUE by
                    issue(
                        ApiSeverity.WARNING,
                        summary = "Plugin issue suppressed via baseline",
                        category = ApiIssueCategory.DOCUMENTATION,
                    )
                val XML_ONLY_ERROR by
                    issue(
                        ApiSeverity.WARNING,
                        summary = "Plugin issue promoted to error via XML config",
                    )
                val CONFIG_OVERRIDDEN_ISSUE by
                    issue(
                        ApiSeverity.WARNING,
                        summary = "Issue configured via XML and overridden via CLI",
                        category = ApiIssueCategory.DOCUMENTATION,
                    )
                val HIDDEN_BY_CLI by
                    issue(
                        ApiSeverity.ERROR,
                        summary = "Issue hidden via CLI flag",
                        category = ApiIssueCategory.DOCUMENTATION,
                    )
            }

        val plugin =
            object : AnnotationDocPlugin {
                override val id: String = "test.severity"
                override val spiVersion: Int = DocPluginSpi.SPI_VERSION
                override val supportedAnnotations: Set<String> = setOf("test.pkg.CheckDoc")
                override val issueProvider: ApiIssueProvider = pluginIssues

                override fun createSession(context: DocPluginInitContext): AnnotationDocSession =
                    object : AnnotationDocSession {
                        override fun process(
                            annotation: ApiAnnotation,
                            target: ApiItem,
                            context: DocLookupContext,
                            sink: DocOutputSink,
                        ) {
                            context.report(pluginIssues.STANDARD_ISSUE, target, "std problem")
                            context.report(pluginIssues.BASELINED_ISSUE, target, "baseline problem")
                            context.report(pluginIssues.XML_ONLY_ERROR, target, "xml error problem")
                            context.report(
                                pluginIssues.CONFIG_OVERRIDDEN_ISSUE,
                                target,
                                "config problem",
                            )
                            context.report(pluginIssues.HIDDEN_BY_CLI, target, "hidden problem")
                        }
                    }
            }

        check(
            docStubs = true,
            docPlugins = listOf(plugin),
            configFiles =
                arrayOf(
                    xml(
                        "config.xml",
                        """
                            <config xmlns="http://www.google.com/tools/metalava/config">
                              <issues>
                                <issue name="XmlOnlyError" severity="error"/>
                                <issue name="ConfigOverriddenIssue" severity="error"/>
                              </issues>
                            </config>
                        """,
                    ),
                ),
            extraArguments =
                arrayOf(
                    ARG_ENHANCE_DOCUMENTATION,
                    ARG_ERROR_CATEGORY,
                    "Documentation",
                    ARG_HIDE,
                    "HiddenByCli",
                    ARG_WARNING,
                    "BaselinedIssue",
                    ARG_WARNING,
                    "ConfigOverriddenIssue",
                ),
            baselineTestInfo =
                BaselineTestInfo(
                    inputContents =
                        """
                            // Baseline format: 1.0
                            BaselinedIssue: test.pkg.Foo#baselinedMethod():
                                baseline problem
                        """,
                ),
            expectedIssues =
                """
                    src/test/pkg/Foo.java:6: error: xml error problem [XmlOnlyError]
                    src/test/pkg/Foo.java:9: error: xml error problem [XmlOnlyError]
                    src/test/pkg/Foo.java:6: warning: baseline problem [BaselinedIssue]
                    src/test/pkg/Foo.java:6: warning: config problem [ConfigOverriddenIssue]
                    src/test/pkg/Foo.java:9: warning: config problem [ConfigOverriddenIssue]
                    src/test/pkg/Foo.java:9: error: std problem [StandardIssue]
                """,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            /** @hide */
                            public @interface CheckDoc {}
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public class Foo {
                                @SuppressWarnings("StandardIssue")
                                @CheckDoc
                                public void annotatedSuppress() {}

                                @CheckDoc
                                public void baselinedMethod() {}
                            }
                        """
                    ),
                ),
        )
    }

    @Test
    fun `reporting unregistered or foreign plugin issue reports DocPluginError`() {
        val foreignIssues =
            object : ApiIssueSet() {
                val FOREIGN_ISSUE by issue(ApiSeverity.WARNING, summary = "Owned by another plugin")
            }
        val unregisteredIssue =
            ApiIssue.builder("NeverRegistered", ApiSeverity.WARNING, "Never registered anywhere")
                .build()

        val callerIssues =
            object : ApiIssueSet() {
                val OWNED_ISSUE by issue(ApiSeverity.WARNING, summary = "Owned by caller plugin")
            }
        val forgedSameNameIssue =
            callerIssues.OWNED_ISSUE.toBuilder().setDefaultSeverity(ApiSeverity.ERROR).build()

        val foreignPlugin =
            object : AnnotationDocPlugin {
                override val id: String = "test.owner"
                override val spiVersion: Int = DocPluginSpi.SPI_VERSION
                override val supportedAnnotations: Set<String> = emptySet()
                override val issueProvider: ApiIssueProvider = foreignIssues

                override fun createSession(context: DocPluginInitContext): AnnotationDocSession =
                    object : AnnotationDocSession {
                        override fun process(
                            annotation: ApiAnnotation,
                            target: ApiItem,
                            context: DocLookupContext,
                            sink: DocOutputSink,
                        ) {}
                    }
            }
        val misbehavingPlugin =
            object : AnnotationDocPlugin {
                override val id: String = "test.caller"
                override val spiVersion: Int = DocPluginSpi.SPI_VERSION
                override val supportedAnnotations: Set<String> = setOf("test.pkg.Trigger")
                override val issueProvider: ApiIssueProvider = callerIssues

                override fun createSession(context: DocPluginInitContext): AnnotationDocSession =
                    object : AnnotationDocSession {
                        override fun process(
                            annotation: ApiAnnotation,
                            target: ApiItem,
                            context: DocLookupContext,
                            sink: DocOutputSink,
                        ) {
                            context.report(unregisteredIssue, target, "unregistered msg")
                            context.report(foreignIssues.FOREIGN_ISSUE, target, "foreign msg")
                            context.report(forgedSameNameIssue, target, "forged msg")
                        }
                    }
            }

        check(
            docStubs = true,
            docPlugins = listOf(foreignPlugin, misbehavingPlugin),
            extraArguments = arrayOf(ARG_ENHANCE_DOCUMENTATION),
            expectedIssues =
                """
                    src/test/pkg/Foo.java:5: error: [test.caller] Attempted to report unregistered issue 'ForeignIssue': foreign msg [DocPluginError]
                    src/test/pkg/Foo.java:5: error: [test.caller] Attempted to report unregistered issue 'NeverRegistered': unregistered msg [DocPluginError]
                    src/test/pkg/Foo.java:5: error: [test.caller] Attempted to report unregistered issue 'OwnedIssue': forged msg [DocPluginError]
                """,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            /** @hide */
                            public @interface Trigger {}
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public class Foo {
                                @Trigger
                                public void action() {}
                            }
                        """
                    ),
                ),
        )
    }

    @Test
    fun `fails fast on duplicate plugin issue name or invalid docUrlTemplate`() {
        val collidingWithBuiltin =
            object : AnnotationDocPlugin {
                override val id: String = "test.collide"
                override val spiVersion: Int = DocPluginSpi.SPI_VERSION
                override val supportedAnnotations: Set<String> = emptySet()
                override val issueProvider: ApiIssueProvider =
                    object : ApiIssueSet() {
                        val IO_ERROR by issue(ApiSeverity.ERROR, summary = "Collides with core")
                    }

                override fun createSession(context: DocPluginInitContext): AnnotationDocSession =
                    object : AnnotationDocSession {
                        override fun process(
                            annotation: ApiAnnotation,
                            target: ApiItem,
                            context: DocLookupContext,
                            sink: DocOutputSink,
                        ) {}
                    }
            }

        check(
            docPlugins = listOf(collidingWithBuiltin),
            expectedFail =
                "Aborting: Duplicate issue 'IoError' registered by both " +
                    "'com.android.tools.metalava.reporter.Issues' and 'plugin test.collide'",
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            public class Foo {}
                        """
                    ),
                ),
        )

        val badTemplatePlugin =
            object : AnnotationDocPlugin {
                override val id: String = "test.bad.template"
                override val spiVersion: Int = DocPluginSpi.SPI_VERSION
                override val supportedAnnotations: Set<String> = emptySet()
                override val issueProvider: ApiIssueProvider =
                    object : ApiIssueProvider {
                        override val issues: List<ApiIssue> = emptyList()
                        override val docUrlTemplate: String = "https://example.com/no-placeholder"
                    }

                override fun createSession(context: DocPluginInitContext): AnnotationDocSession =
                    object : AnnotationDocSession {
                        override fun process(
                            annotation: ApiAnnotation,
                            target: ApiItem,
                            context: DocLookupContext,
                            sink: DocOutputSink,
                        ) {}
                    }
            }

        check(
            docPlugins = listOf(badTemplatePlugin),
            expectedFail =
                "Aborting: Plugin 'test.bad.template' returned invalid docUrlTemplate: " +
                    "Issue documentation URL template must contain '{issue}': " +
                    "'https://example.com/no-placeholder'",
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            public class Foo {}
                        """
                    ),
                ),
        )
    }

    @Test
    fun `non-doc invocation recognizes plugin issue names in CLI severity flags`() {
        val pluginIssues =
            object : ApiIssueSet() {
                val EARLY_REGISTERED_ISSUE by
                    issue(
                        ApiSeverity.ERROR,
                        summary = "Registered before doc enhancement",
                        category = ApiIssueCategory.DOCUMENTATION,
                    )
            }
        val plugin =
            object : AnnotationDocPlugin {
                override val id: String = "test.early"
                override val spiVersion: Int = DocPluginSpi.SPI_VERSION
                override val supportedAnnotations: Set<String> = emptySet()
                override val issueProvider: ApiIssueProvider = pluginIssues

                override fun createSession(context: DocPluginInitContext): AnnotationDocSession =
                    throw AssertionError("createSession should not run when doc enhancement is off")
            }

        check(
            docStubs = false,
            docPlugins = listOf(plugin),
            extraArguments = arrayOf(ARG_HIDE, "EarlyRegisteredIssue"),
            expectedApiSignature =
                """
                    package test.pkg {
                      public class Foo {
                        ctor public Foo();
                      }
                    }
                """,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            public class Foo {}
                        """
                    ),
                ),
        )
    }

    @Test
    fun `compiled JAR plugin registers and reports custom ApiIssue through isolated ClassLoader`() {
        requirePluginLoadingSupported()
        val pluginJar =
            compilePluginJar(
                jarName = "custom-issue-doc-plugin.jar",
                sources =
                    mapOf(
                        "test/plugin/CustomIssueDocPlugin.java" to
                            """
                                package test.plugin;

                                import com.android.tools.metalava.api.docplugin.AnnotationDocPlugin;
                                import com.android.tools.metalava.api.docplugin.AnnotationDocSession;
                                import com.android.tools.metalava.api.docplugin.DocLookupContext;
                                import com.android.tools.metalava.api.docplugin.DocOutputSink;
                                import com.android.tools.metalava.api.docplugin.DocPluginInitContext;
                                import com.android.tools.metalava.api.docplugin.DocPluginSpi;
                                import com.android.tools.metalava.api.model.ApiAnnotation;
                                import com.android.tools.metalava.api.model.ApiItem;
                                import com.android.tools.metalava.api.reporter.ApiIssue;
                                import com.android.tools.metalava.api.reporter.ApiIssueCategory;
                                import com.android.tools.metalava.api.reporter.ApiIssueProvider;
                                import com.android.tools.metalava.api.reporter.ApiSeverity;
                                import java.util.Collections;
                                import java.util.List;
                                import java.util.Set;

                                public final class CustomIssueDocPlugin implements AnnotationDocPlugin {
                                    private static final ApiIssue JAR_CUSTOM_ISSUE =
                                            ApiIssue.builder(
                                                            "JarCustomDocIssue",
                                                            ApiSeverity.WARNING,
                                                            "Custom diagnostic from JAR plugin")
                                                    .setCategory(ApiIssueCategory.DOCUMENTATION)
                                                    .build();

                                    private static final ApiIssueProvider PROVIDER =
                                            new ApiIssueProvider() {
                                                @Override
                                                public List<ApiIssue> getIssues() {
                                                    return Collections.singletonList(JAR_CUSTOM_ISSUE);
                                                }

                                                @Override
                                                public String getDocUrlTemplate() {
                                                    return "https://jar-plugin.example.com/{issue}";
                                                }
                                            };

                                    @Override
                                    public String getId() {
                                        return "test.jar.issues";
                                    }

                                    @Override
                                    public int getSpiVersion() {
                                        return DocPluginSpi.SPI_VERSION;
                                    }

                                    @Override
                                    public Set<String> getSupportedAnnotations() {
                                        return Collections.singleton("test.pkg.TriggerJar");
                                    }

                                    @Override
                                    public ApiIssueProvider getIssueProvider() {
                                        return PROVIDER;
                                    }

                                    @Override
                                    public AnnotationDocSession createSession(DocPluginInitContext context) {
                                        return new AnnotationDocSession() {
                                            @Override
                                            public void process(
                                                    ApiAnnotation annotation,
                                                    ApiItem target,
                                                    DocLookupContext lookup,
                                                    DocOutputSink sink) {
                                                lookup.report(
                                                        JAR_CUSTOM_ISSUE,
                                                        target,
                                                        "reported from isolated JAR");
                                            }
                                        };
                                    }
                                }
                            """
                                .trimIndent(),
                    ),
                serviceProviders = listOf("test.plugin.CustomIssueDocPlugin"),
            )

        check(
            docStubs = true,
            extraArguments =
                arrayOf(
                    ARG_ENHANCE_DOCUMENTATION,
                    ARG_DOC_PLUGIN,
                    pluginJar.path,
                    ARG_ERROR,
                    "JarCustomDocIssue",
                ),
            expectedIssues =
                """
                    src/test/pkg/Sample.java:5: error: reported from isolated JAR [JarCustomDocIssue] (see https://jar-plugin.example.com/JarCustomDocIssue)
                """,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            /** @hide */
                            public @interface TriggerJar {}
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public class Sample {
                                @TriggerJar
                                public void action() {}
                            }
                        """
                    ),
                ),
        )
    }

    @Test
    fun `external plugin handling android provider Column defers built-in handler`() {
        val issues =
            object : ApiIssueSet() {
                val TEST_MISSING_COLUMN by
                    issue(
                        defaultSeverity = ApiSeverity.ERROR,
                        summary = "Unresolvable @Column reference in test plugin",
                        category = ApiIssueCategory.DOCUMENTATION,
                    )
            }
        val plugin =
            object : AnnotationDocPlugin {
                // Intentionally uses an arbitrary plugin id to verify built-in deferral is keyed
                // by handled annotation name rather than a hardcoded plugin identifier.
                override val id: String = "test.column"
                override val spiVersion: Int = DocPluginSpi.SPI_VERSION
                override val supportedAnnotations: Set<String> = setOf("android.provider.Column")
                override val issueProvider: ApiIssueProvider = issues

                override fun createSession(context: DocPluginInitContext): AnnotationDocSession =
                    object : AnnotationDocSession {
                        override fun process(
                            annotation: ApiAnnotation,
                            target: ApiItem,
                            context: DocLookupContext,
                            sink: DocOutputSink,
                        ) {
                            val value = annotation.attributeValue("value") ?: return
                            val field = (value as? ApiFieldReferenceValue)?.resolve()
                            if (field == null) {
                                context.report(
                                    issues.TEST_MISSING_COLUMN,
                                    target,
                                    "Plugin missing column for ${value.toValueString()}",
                                )
                                return
                            }
                            sink.append("Plugin column doc for ${field.name}.", DocPlacement.MAIN)
                        }
                    }
            }

        // TODO(b/598111271): Built-in handleColumn currently runs alongside external plugins that
        //  handle android.provider.Column, producing duplicate documentation and [MissingColumn].
        check(
            includeAndroidJar = true,
            docStubs = true,
            checkCompilation = false,
            docPlugins = listOf(plugin),
            expectedIssues =
                """
                    src/test/pkg/ColumnTest.java:9: warning: Cannot find feature field for Cursor.NONEXISTENT required by field test.pkg.ColumnTest.BOGUS (may be hidden or removed) [MissingColumn]
                    src/test/pkg/ColumnTest.java:9: error: Plugin missing column for Cursor.NONEXISTENT [TestMissingColumn]
                """,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            import android.database.Cursor;
                            import android.provider.Column;
                            public class ColumnTest {
                                @Column(Cursor.FIELD_TYPE_STRING)
                                public static final String DATA = "_data";

                                @Column(Cursor.NONEXISTENT)
                                public static final String BOGUS = "bogus";
                            }
                        """,
                    ),
                    java(
                        """
                            package android.database;
                            public interface Cursor {
                                int FIELD_TYPE_STRING = 3;
                            }
                        """,
                    ),
                    columnSource,
                ),
            expectedStubFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class ColumnTest {
                            public ColumnTest() { throw new RuntimeException("Stub!"); }
                            @android.provider.Column(Cursor.NONEXISTENT) public static final java.lang.String BOGUS = "bogus";
                            /**
                             * This constant represents a column name that can be used with a {@link android.content.ContentProvider} through a {@link android.content.ContentValues} or {@link android.database.Cursor} object. The values stored in this column are {@link android.database.Cursor#FIELD_TYPE_STRING Cursor#FIELD_TYPE_STRING} .
                             * <br>
                             * Plugin column doc for FIELD_TYPE_STRING.
                             */
                            @android.provider.Column(android.database.Cursor.FIELD_TYPE_STRING) public static final java.lang.String DATA = "_data";
                            }
                        """,
                    ),
                ),
        )
    }

    @Test
    fun `unrelated external plugin does not suppress built-in Column handler`() {
        val plugin =
            object : AnnotationDocPlugin {
                override val id: String = "test.unrelated"
                override val spiVersion: Int = DocPluginSpi.SPI_VERSION
                override val supportedAnnotations: Set<String> = setOf("test.pkg.Other")

                override fun createSession(context: DocPluginInitContext): AnnotationDocSession =
                    object : AnnotationDocSession {
                        override fun process(
                            annotation: ApiAnnotation,
                            target: ApiItem,
                            context: DocLookupContext,
                            sink: DocOutputSink,
                        ) {
                            sink.append("Unrelated plugin doc.", DocPlacement.MAIN)
                        }
                    }
            }

        check(
            includeAndroidJar = true,
            docStubs = true,
            docPlugins = listOf(plugin),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            /** @hide */
                            public @interface Other {}
                        """,
                    ),
                    java(
                        """
                            package test.pkg;
                            import android.database.Cursor;
                            import android.provider.Column;
                            public class ColumnTest {
                                @Column(Cursor.FIELD_TYPE_STRING)
                                public static final String DATA = "_data";

                                @Other
                                public void action() {}
                            }
                        """,
                    ),
                    java(
                        """
                            package android.database;
                            public interface Cursor {
                                int FIELD_TYPE_STRING = 3;
                            }
                        """,
                    ),
                    columnSource,
                ),
            expectedStubFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class ColumnTest {
                            public ColumnTest() { throw new RuntimeException("Stub!"); }
                            /** Unrelated plugin doc. */
                            public void action() { throw new RuntimeException("Stub!"); }
                            /** This constant represents a column name that can be used with a {@link android.content.ContentProvider} through a {@link android.content.ContentValues} or {@link android.database.Cursor} object. The values stored in this column are {@link android.database.Cursor#FIELD_TYPE_STRING Cursor#FIELD_TYPE_STRING} . */
                            @android.provider.Column(android.database.Cursor.FIELD_TYPE_STRING) public static final java.lang.String DATA = "_data";
                            }
                        """,
                    ),
                ),
        )
    }

    /** Compiles [sources] into a real test plugin JAR under [temporaryFolder]. */
    private fun compilePluginJar(
        jarName: String,
        sources: Map<String, String>,
        serviceProviders: List<String>,
        resources: Map<String, String> = emptyMap(),
    ): File =
        compileDocPluginJar(
            workDir = temporaryFolder.newFolder("jar-${jarName.removeSuffix(".jar")}"),
            jarName = jarName,
            sources = sources,
            serviceProviders = serviceProviders,
            resources = resources,
        )
}
