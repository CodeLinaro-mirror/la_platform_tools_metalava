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

package com.android.tools.metalava.api.docplugin.testing;

import static com.google.common.truth.Truth.assertThat;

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
import com.android.tools.metalava.api.reporter.ApiDiagnostic;
import com.android.tools.metalava.api.reporter.ApiIssue;
import com.android.tools.metalava.api.reporter.ApiIssueCategory;
import com.android.tools.metalava.api.reporter.ApiIssueProvider;
import com.android.tools.metalava.api.reporter.ApiSeverity;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import org.junit.Test;

/** Verifies Java usability of {@link DocPluginTestFixture}. */
public class DocPluginTestFixtureJavaTest {

    private static final class SimpleJavaPlugin implements AnnotationDocPlugin {
        @Override
        public String getId() {
            return "test.java";
        }

        @Override
        public int getSpiVersion() {
            return DocPluginSpi.SPI_VERSION;
        }

        @Override
        public Set<String> getSupportedAnnotations() {
            return Collections.singleton("test.pkg.Note");
        }

        @Override
        public AnnotationDocSession createSession(DocPluginInitContext context) {
            final String prefix = context.stringOption("prefix");
            final boolean hasManifest = context.hasManifest();
            return new AnnotationDocSession() {
                @Override
                public void process(
                        ApiAnnotation annotation,
                        ApiItem target,
                        DocLookupContext lookup,
                        DocOutputSink sink) {
                    ApiValue value = annotation.attributeValue("value");
                    String text = value != null ? value.asString() : "";
                    String level = lookup.permissionProtectionLevel("test.perm.SAMPLE");
                    String suffix = hasManifest ? " [" + level + "]" : "";
                    sink.append((prefix != null ? prefix : "") + text + suffix, DocPlacement.MAIN);
                }
            };
        }
    }

    @Test
    public void javaBuilderRunsPluginAndReturnsStubs() {
        DocPluginTestResult result =
                DocPluginTestFixture.builder()
                        .plugin(new SimpleJavaPlugin())
                        .pluginOption("test.java", "prefix", "Note: ")
                        .sources(
                                DocPluginTestSource.java(
                                        "package test.pkg;\n"
                                                + "/** @hide */\n"
                                                + "public @interface Note { String value(); }\n"),
                                DocPluginTestSource.java(
                                        "package test.pkg;\n"
                                                + "@Note(\"from java test\")\n"
                                                + "public class Sample {}\n"))
                        .run();

        assertThat(result.getExitCode()).isEqualTo(0);
        assertThat(result.getIssues()).isEmpty();
        assertThat(result.stubFor("test.pkg.Sample")).contains("Note: from java test");
    }

    @Test
    public void javaBuilderSupportsManifestLookup() {
        DocPluginTestResult result =
                DocPluginTestFixture.builder()
                        .plugin(new SimpleJavaPlugin())
                        .manifest(
                                "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                                        + "<manifest"
                                        + " xmlns:android=\"http://schemas.android.com/apk/res/android\">\n"
                                        + "  <permission android:name=\"test.perm.SAMPLE\""
                                        + " android:protectionLevel=\"signature|privileged\" />\n"
                                        + "</manifest>\n")
                        .sources(
                                DocPluginTestSource.java(
                                        "package test.pkg;\n"
                                                + "/** @hide */\n"
                                                + "public @interface Note { String value(); }\n"),
                                DocPluginTestSource.java(
                                        "package test.pkg;\n"
                                                + "@Note(\"requires\")\n"
                                                + "public class Sample {}\n"))
                        .run();

        assertThat(result.getExitCode()).isEqualTo(0);
        assertThat(result.getIssues()).isEmpty();
        assertThat(result.getDiagnostics()).isEmpty();
        assertThat(result.stubFor("test.pkg.Sample"))
                .contains("requires [signature|privileged]");
    }

    @Test
    public void javaBuilderCapturesStructuredDiagnostics() {
        ApiIssue customIssue =
                ApiIssue.builder("JavaCustomDocIssue", ApiSeverity.WARNING, "Java custom issue")
                        .setCategory(ApiIssueCategory.DOCUMENTATION)
                        .setDocUrl("https://java-plugin.example.com/JavaCustomDocIssue")
                        .build();
        AnnotationDocPlugin plugin =
                new AnnotationDocPlugin() {
                    @Override
                    public String getId() {
                        return "test.java.diag";
                    }

                    @Override
                    public int getSpiVersion() {
                        return DocPluginSpi.SPI_VERSION;
                    }

                    @Override
                    public Set<String> getSupportedAnnotations() {
                        return Collections.singleton("test.pkg.Flag");
                    }

                    @Override
                    public ApiIssueProvider getIssueProvider() {
                        return new ApiIssueProvider() {
                            @Override
                            public List<ApiIssue> getIssues() {
                                return Collections.singletonList(customIssue);
                            }
                        };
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
                                lookup.report(customIssue, target, "java diagnostic body");
                            }
                        };
                    }
                };

        DocPluginTestResult result =
                DocPluginTestFixture.builder()
                        .plugin(plugin)
                        .sources(
                                DocPluginTestSource.java(
                                        "package test.pkg;\n"
                                                + "/** @hide */\n"
                                                + "public @interface Flag {}\n"),
                                DocPluginTestSource.java(
                                        "package test.pkg;\n"
                                                + "@Flag\n"
                                                + "public class Sample {}\n"))
                        .run();

        assertThat(result.getExitCode()).isEqualTo(0);
        assertThat(result.getDiagnostics()).hasSize(1);
        ApiDiagnostic diag = result.getDiagnostics().get(0);
        assertThat(diag.getIssue().getName()).isEqualTo("JavaCustomDocIssue");
        assertThat(diag.getIssue().getDocUrl())
                .isEqualTo("https://java-plugin.example.com/JavaCustomDocIssue");
        assertThat(diag.getEffectiveSeverity()).isEqualTo(ApiSeverity.WARNING);
        assertThat(diag.getMessage()).isEqualTo("java diagnostic body");
        assertThat(diag.getFileLocation().getLine()).isEqualTo(3);
    }
}
