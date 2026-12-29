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

import com.android.tools.metalava.api.docplugin.AnnotationDocPlugin
import com.android.tools.metalava.api.docplugin.AnnotationDocSession
import com.android.tools.metalava.api.docplugin.DocLookupContext
import com.android.tools.metalava.api.docplugin.DocOutputSink
import com.android.tools.metalava.api.docplugin.DocPlacement
import com.android.tools.metalava.api.docplugin.DocPluginInitContext
import com.android.tools.metalava.api.docplugin.DocPluginSpi
import com.android.tools.metalava.api.docplugin.bind
import com.android.tools.metalava.api.model.ApiAnnotation
import com.android.tools.metalava.api.model.ApiFieldReferenceValue
import com.android.tools.metalava.api.model.ApiItem
import com.android.tools.metalava.api.model.ApiType
import com.android.tools.metalava.api.reporter.ApiIssueCategory
import com.android.tools.metalava.api.reporter.ApiIssueProvider
import com.android.tools.metalava.api.reporter.ApiIssueSet
import com.android.tools.metalava.api.reporter.ApiSeverity
import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Tests for [DocPluginTestFixture], exercising a realistic Car/DevicePolicy-style reference plugin
 * without any dependency on internal `:metalava-testing`.
 */
class DocPluginTestFixtureTest {

    @get:Rule val tempFolder = TemporaryFolder()

    data class PropertyConfigProxy(
        val target: ApiItem,
        val accessModes: List<ApiFieldReferenceValue>,
        val valueType: ApiType?,
        val flagName: String = "",
    )

    /** Reference plugin modeling Car `@VehicleProperty` + optional external metadata file. */
    private class ReferencePropertyDocPlugin : AnnotationDocPlugin {
        override val id: String = "android.example.property"
        override val spiVersion: Int = DocPluginSpi.SPI_VERSION
        override val supportedAnnotations: Set<String> = setOf("test.pkg.VehicleProperty")

        override fun createSession(context: DocPluginInitContext): AnnotationDocSession {
            val header = context.fileOption("headerFile")?.readText()?.trim() ?: "Property Config"
            return object : AnnotationDocSession {
                override fun process(
                    annotation: ApiAnnotation,
                    target: ApiItem,
                    context: DocLookupContext,
                    sink: DocOutputSink,
                ) {
                    val proxy = context.bind<PropertyConfigProxy>(annotation, target) ?: return
                    val links =
                        proxy.accessModes.map { ref ->
                            val field = ref.resolve()
                            if (field == null) {
                                context.reportError(target, "Unresolved ref ${ref.fieldName}")
                                ref.fieldName
                            } else {
                                context.linkToField(target, field) {
                                    context.reportError(
                                        target,
                                        "Hidden ref ${ref.fieldName} on ${target.itemDescription}",
                                    )
                                    ref.fieldName
                                }
                            }
                        }
                    val typeName =
                        proxy.valueType?.let { context.resolveClass(it)?.simpleName } ?: "unknown"
                    val flagNote =
                        if (proxy.flagName.isNotEmpty()) {
                            val state =
                                if (context.isFlagReverted(proxy.flagName)) "reverted"
                                else "enabled"
                            " (flag=$state)"
                        } else {
                            ""
                        }
                    val surfaceNote = context.ifSurface("system", " [System API]", " [Public API]")
                    sink.append(
                        "$header: modes=${links.joinToString(", ")}; type=$typeName$flagNote$surfaceNote",
                        DocPlacement.MAIN,
                    )
                }
            }
        }
    }

    @Test
    fun `metalava-testing is not required on runtime classpath`() {
        assertThrows(ClassNotFoundException::class.java) {
            Class.forName("com.android.tools.metalava.testing.TemporaryFolderOwner")
        }
    }

    @Test
    fun `reference plugin generates docs with fileOption, flags, and surface awareness`() {
        val headerFile =
            tempFolder.newFile("header.txt").apply { writeText("Vehicle Property Metadata") }

        val sources =
            listOf(
                DocPluginTestSource.java(
                    """
                        package test.pkg;

                        import android.annotation.Hide;

                        @Hide
                        public @interface VehicleProperty {
                            int[] accessModes();
                            Class<?> valueType();
                            String flagName() default "";
                        }
                    """,
                ),
                DocPluginTestSource.java(
                    """
                        package test.pkg;

                        import android.annotation.Hide;
                        import android.annotation.SystemApi;

                        public final class AccessModes {
                            public static final int READ = 1;

                            @Hide
                            @SystemApi
                            public static final int WRITE_SYSTEM = 2;
                        }
                    """,
                ),
                DocPluginTestSource.java(
                    """
                        package test.pkg;

                        public final class VehicleProperties {
                            @VehicleProperty(
                                accessModes = {AccessModes.READ, AccessModes.WRITE_SYSTEM},
                                valueType = Integer.class,
                                flagName = "test.pkg.new_prop"
                            )
                            public static final int SPEED = 100;
                        }
                    """,
                ),
            )

        // On PUBLIC surface with flag disabled: WRITE_SYSTEM is hidden -> error + fallback; flag is
        // reverted; surface is public.
        val publicResult =
            DocPluginTestFixture.run {
                plugin(ReferencePropertyDocPlugin())
                pluginOption("android.example.property", "headerFile", headerFile.path)
                surface(DocPluginTestSurface.PUBLIC)
                apiFlag("test.pkg.new_prop", enabled = false)
                sources(sources)
            }

        assertThat(publicResult.exitCode).isNotEqualTo(0)
        assertThat(publicResult.issues)
            .containsExactly(
                "src/test/pkg/VehicleProperties.java:9: error: [android.example.property] " +
                    "Hidden ref WRITE_SYSTEM on field test.pkg.VehicleProperties.SPEED [DocPluginError]"
            )
        assertThat(publicResult.stubFor("test.pkg.VehicleProperties"))
            .contains(
                "Vehicle Property Metadata: modes={@link test.pkg.AccessModes#READ}, " +
                    "WRITE_SYSTEM; type=Integer (flag=reverted) [Public API]"
            )

        // On SYSTEM surface with flag enabled: WRITE_SYSTEM is visible -> linked cleanly, zero
        // errors, flag is enabled, surface is system.
        val systemResult =
            DocPluginTestFixture.run {
                plugin(ReferencePropertyDocPlugin())
                pluginOption("android.example.property", "headerFile", headerFile.path)
                surface("system")
                apiFlag("test.pkg.new_prop", enabled = true)
                sources(sources)
            }

        assertThat(systemResult.exitCode).isEqualTo(0)
        assertThat(systemResult.issues).isEmpty()
        assertThat(systemResult.stubFor("test.pkg.VehicleProperties"))
            .contains(
                "Vehicle Property Metadata: modes={@link test.pkg.AccessModes#READ}, " +
                    "{@link test.pkg.AccessModes#WRITE_SYSTEM}; type=Integer (flag=enabled) [System API]"
            )
    }

    @Test
    fun `DocPluginTestSource ignores comments when inferring Java file path`() {
        val withJavadoc =
            DocPluginTestSource.java(
                """
                    // package fake.pkg;
                    package test.pkg;
                    /** Helper class for testing interface behavior. */
                    public class RealType {}
                """,
            )
        assertThat(withJavadoc.relativePath).isEqualTo("test/pkg/RealType.java")

        val annotationType =
            DocPluginTestSource.java(
                """
                    package test.pkg;
                    // class Bogus
                    /** @hide */
                    public @interface MyAnno {}
                """,
            )
        assertThat(annotationType.relativePath).isEqualTo("test/pkg/MyAnno.java")

        val inlineBlockComment =
            DocPluginTestSource.java(
                """
                    package test.pkg;
                    public/*comment*/class InlineCommentType {}
                """,
            )
        assertThat(inlineBlockComment.relativePath).isEqualTo("test/pkg/InlineCommentType.java")

        val sameLineAnnotation =
            DocPluginTestSource.java(
                """
                    package test.pkg;
                    @Deprecated public @SuppressWarnings("all") class AnnotatedType {}
                """,
            )
        assertThat(sameLineAnnotation.relativePath).isEqualTo("test/pkg/AnnotatedType.java")

        val kotlinWithBlockComment =
            DocPluginTestSource.kotlin(
                """
                    /*
                    package fake.pkg
                    class Fake
                    */
                    package test.pkg
                    class RealKotlin
                """,
            )
        assertThat(kotlinWithBlockComment.relativePath).isEqualTo("test/pkg/RealKotlin.kt")

        val kotlinSameLineValueClass =
            DocPluginTestSource.kotlin(
                """
                    package test.pkg
                    @JvmInline value class UserId(val raw: Int)
                """,
            )
        assertThat(kotlinSameLineValueClass.relativePath).isEqualTo("test/pkg/UserId.kt")

        val kotlinSameLineAnnotatedWithArgs =
            DocPluginTestSource.kotlin(
                """
                    package test.pkg
                    @Deprecated("use Replacement") public class LegacyApi
                """,
            )
        assertThat(kotlinSameLineAnnotatedWithArgs.relativePath).isEqualTo("test/pkg/LegacyApi.kt")
    }

    @Test
    fun `rejects duplicate source relativePath`() {
        val exception =
            assertThrows(IllegalArgumentException::class.java) {
                DocPluginTestFixture.run {
                    source(
                        DocPluginTestSource.kotlin(
                            """
                                package test.pkg
                                fun first(): Int = 1
                            """,
                        ),
                    )
                    source(
                        DocPluginTestSource.kotlin(
                            """
                                package test.pkg
                                fun second(): Int = 2
                            """,
                        ),
                    )
                }
            }
        assertThat(exception.message).contains("Duplicate source relativePath: 'test/pkg/Test.kt'")
    }

    @Test
    fun `supports Kotlin sources`() {
        val plugin =
            object : AnnotationDocPlugin {
                override val id: String = "test.kotlin"
                override val spiVersion: Int = DocPluginSpi.SPI_VERSION
                override val supportedAnnotations: Set<String> = setOf("test.pkg.KtTag")

                override fun createSession(context: DocPluginInitContext) =
                    object : AnnotationDocSession {
                        override fun process(
                            annotation: ApiAnnotation,
                            target: ApiItem,
                            context: DocLookupContext,
                            sink: DocOutputSink,
                        ) {
                            val label = annotation.attributeValue("label")?.asString() ?: ""
                            sink.append("Kotlin plugin doc: $label", DocPlacement.MAIN)
                        }
                    }
            }

        val result =
            DocPluginTestFixture.run {
                plugin(plugin)
                source(
                    DocPluginTestSource.kotlin(
                        """
                            package test.pkg

                            /** @hide */
                            annotation class KtTag(val label: String)
                        """,
                    ),
                )
                source(
                    DocPluginTestSource.kotlin(
                        """
                            package test.pkg

                            @KtTag("from-kt")
                            class KotlinApi {
                                fun greet(): String = "hi"
                            }
                        """,
                    ),
                )
            }

        assertThat(result.exitCode).isEqualTo(0)
        assertThat(result.issues).isEmpty()
        assertThat(result.stubFor("test.pkg.KotlinApi")).contains("Kotlin plugin doc: from-kt")
    }

    @Test
    fun `apiVersionLabel configures labels for released and unfinalized versions`() {
        val plugin =
            object : AnnotationDocPlugin {
                override val id: String = "test.versions"
                override val spiVersion: Int = DocPluginSpi.SPI_VERSION
                override val supportedAnnotations: Set<String> = setOf("test.pkg.Tag")

                override fun createSession(context: DocPluginInitContext) =
                    object : AnnotationDocSession {
                        override fun process(
                            annotation: ApiAnnotation,
                            target: ApiItem,
                            context: DocLookupContext,
                            sink: DocOutputSink,
                        ) {
                            val released = context.apiVersionLabel("36.0")
                            val next = context.unfinalizedApiVersionLabel()
                            sink.append("Released=$released, Next=$next.")
                        }
                    }
            }

        val sources =
            listOf(
                DocPluginTestSource.java(
                    """
                        package test.pkg;

                        /** @hide */
                        public @interface Tag {}
                    """,
                ),
                DocPluginTestSource.java(
                    """
                        package test.pkg;

                        @Tag
                        public class Api {}
                    """,
                ),
            )

        val defaultResult =
            DocPluginTestFixture.run {
                plugin(plugin)
                sources(sources)
            }
        assertThat(defaultResult.exitCode).isEqualTo(0)
        assertThat(defaultResult.issues).isEmpty()
        assertThat(defaultResult.stubFor("test.pkg.Api")).contains("Released=36.0, Next=10000.")

        val labeledResult =
            DocPluginTestFixture.run {
                plugin(plugin)
                sources(sources)
                apiVersionLabel("36.0", "Baklava")
                apiVersionLabel("10000", "CinnamonBun")
            }
        assertThat(labeledResult.exitCode).isEqualTo(0)
        assertThat(labeledResult.issues).isEmpty()
        assertThat(labeledResult.stubFor("test.pkg.Api"))
            .contains("Released=Baklava, Next=CinnamonBun.")
    }

    @Test
    fun `manifest configures inline and file manifests for permission lookups`() {
        val plugin =
            object : AnnotationDocPlugin {
                override val id: String = "test.manifest"
                override val spiVersion: Int = DocPluginSpi.SPI_VERSION
                override val supportedAnnotations: Set<String> = setOf("test.pkg.PermDoc")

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
                            sink.append("hasManifest=$hasManifest, level=$level.")
                        }
                    }
                }
            }

        val sources =
            listOf(
                DocPluginTestSource.java(
                    """
                        package test.pkg;

                        /** @hide */
                        public @interface PermDoc {
                            String value();
                        }
                    """,
                ),
                DocPluginTestSource.java(
                    """
                        package test.pkg;

                        public class Props {
                            @PermDoc("android.car.permission.CAR_INFO")
                            public static final int INFO = 1;

                            @PermDoc("android.permission.ACCESS_FINE_LOCATION")
                            public static final int LOCATION = 2;

                            @PermDoc("android.car.permission.CAR_SPEED")
                            public static final int SPEED = 3;
                        }
                    """,
                ),
            )

        val noManifestResult =
            DocPluginTestFixture.run {
                plugin(plugin)
                sources(sources)
            }
        assertThat(noManifestResult.exitCode).isEqualTo(0)
        assertThat(noManifestResult.issues).isEmpty()
        assertThat(noManifestResult.stubFor("test.pkg.Props"))
            .contains("hasManifest=false, level=null.")

        val externalManifest =
            tempFolder.newFile("platform-manifest.xml").apply {
                writeText(
                    """
                        <?xml version="1.0" encoding="UTF-8"?>
                        <manifest xmlns:android="http://schemas.android.com/apk/res/android">
                            <permission
                                android:name="android.permission.ACCESS_FINE_LOCATION"
                                android:protectionLevel="dangerous|instant" />
                        </manifest>
                    """
                        .trimIndent()
                )
            }

        val multiManifestResult =
            DocPluginTestFixture.run {
                plugin(plugin)
                sources(sources)
                manifest(
                    """
                        <?xml version="1.0" encoding="UTF-8"?>
                        <manifest xmlns:android="http://schemas.android.com/apk/res/android">
                            <permission
                                android:name="android.car.permission.CAR_INFO"
                                android:protectionLevel="normal" />
                        </manifest>
                    """,
                )
                manifest(externalManifest)
                manifest(
                    """
                        <?xml version="1.0" encoding="UTF-8"?>
                        <manifest xmlns:android="http://schemas.android.com/apk/res/android">
                            <permission
                                android:name="android.car.permission.CAR_SPEED"
                                android:protectionLevel="signature|privileged" />
                        </manifest>
                    """,
                )
            }
        assertThat(multiManifestResult.exitCode).isEqualTo(0)
        assertThat(multiManifestResult.issues).isEmpty()
        val stub = multiManifestResult.stubFor("test.pkg.Props")
        assertThat(stub).contains("hasManifest=true, level=normal.")
        assertThat(stub).contains("hasManifest=true, level=dangerous|instant.")
        assertThat(stub).contains("hasManifest=true, level=signature|privileged.")
    }

    @Test
    fun `captures structured ApiDiagnostic entries for plugin-registered issues`() {
        val pluginIssues =
            object : ApiIssueSet() {
                override val docUrlTemplate: String = "https://plugin.example.com/docs/{issue}"

                val MISSING_PROPERTY_DOC by
                    issue(
                        ApiSeverity.WARNING,
                        summary = "Property annotation is missing required description",
                        category = ApiIssueCategory.DOCUMENTATION,
                    )
            }
        val plugin =
            object : AnnotationDocPlugin {
                override val id: String = "test.structured.diag"
                override val spiVersion: Int = DocPluginSpi.SPI_VERSION
                override val supportedAnnotations: Set<String> = setOf("test.pkg.Check")
                override val issueProvider: ApiIssueProvider = pluginIssues

                override fun createSession(context: DocPluginInitContext): AnnotationDocSession =
                    object : AnnotationDocSession {
                        override fun process(
                            annotation: ApiAnnotation,
                            target: ApiItem,
                            context: DocLookupContext,
                            sink: DocOutputSink,
                        ) {
                            context.report(
                                pluginIssues.MISSING_PROPERTY_DOC,
                                target,
                                "missing description on ${target.itemDescription}",
                            )
                        }
                    }
            }

        val sources =
            listOf(
                DocPluginTestSource.java(
                    """
                        package test.pkg;

                        /** @hide */
                        public @interface Check {}
                    """,
                ),
                DocPluginTestSource.java(
                    """
                        package test.pkg;

                        public class Sample {
                            @Check
                            public void checkMe() {}

                            @SuppressWarnings("MissingPropertyDoc")
                            @Check
                            public void suppressed() {}
                        }
                    """,
                ),
            )

        val result =
            DocPluginTestFixture.run {
                plugin(plugin)
                sources(sources)
                extraArgs("--error", "MissingPropertyDoc")
            }

        assertThat(result.exitCode).isNotEqualTo(0)
        assertThat(result.diagnostics).hasSize(1)
        val diagnostic = result.diagnostics.single()
        assertThat(diagnostic.issue.name).isEqualTo("MissingPropertyDoc")
        assertThat(diagnostic.issue.defaultSeverity).isEqualTo(ApiSeverity.WARNING)
        assertThat(diagnostic.issue.category).isEqualTo(ApiIssueCategory.DOCUMENTATION)
        assertThat(diagnostic.issue.docUrl)
            .isEqualTo("https://plugin.example.com/docs/MissingPropertyDoc")
        assertThat(diagnostic.effectiveSeverity).isEqualTo(ApiSeverity.ERROR)
        assertThat(diagnostic.message)
            .isEqualTo("missing description on method test.pkg.Sample.checkMe()")
        assertThat(diagnostic.fileLocation.filename).isEqualTo("src/test/pkg/Sample.java")
        assertThat(diagnostic.fileLocation.line).isEqualTo(5)
        assertThat(diagnostic.formattedMessage)
            .isEqualTo(
                "src/test/pkg/Sample.java:5: error: missing description on method " +
                    "test.pkg.Sample.checkMe() [MissingPropertyDoc] " +
                    "(see https://plugin.example.com/docs/MissingPropertyDoc)"
            )
        assertThat(result.issues).containsExactly(diagnostic.formattedMessage)
    }
}
