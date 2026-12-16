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

package com.android.tools.metalava.api.docplugin;

import static com.google.common.truth.Truth.assertThat;

import com.android.tools.metalava.api.model.ApiAnnotation;
import com.android.tools.metalava.api.model.ApiClass;
import com.android.tools.metalava.api.model.ApiField;
import com.android.tools.metalava.api.model.ApiItem;
import com.android.tools.metalava.api.model.ApiType;
import com.android.tools.metalava.api.reporter.ApiIssue;
import com.android.tools.metalava.api.reporter.ApiIssueProvider;
import com.android.tools.metalava.api.reporter.ApiSeverity;
import java.io.File;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import kotlin.jvm.functions.Function0;
import org.junit.Test;

/** Verifies Java interoperability of the `:metalava-doc-plugin-api` SPI interfaces. */
public class DocPluginApiJavaTest {

    /**
     * Minimal Java plugin providing an explicit {@code getSpiVersion} and relying on the JVM
     * default method for {@code close}.
     */
    private static class JavaExamplePlugin implements AnnotationDocPlugin {
        @Override
        public String getId() {
            return "java.example";
        }

        @Override
        public int getSpiVersion() {
            return DocPluginSpi.SPI_VERSION;
        }

        @Override
        public Set<String> getSupportedAnnotations() {
            return Collections.singleton("test.JavaAnnotation");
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
                    String link =
                            lookup.linkToClass(target, "test.Foo", () -> "fallback");
                    String version = lookup.apiVersionLabel("36.0");
                    String next = lookup.unfinalizedApiVersionLabel();
                    String permLevel = lookup.permissionProtectionLevel("test.perm.ACCESS");
                    sink.append(
                            (prefix != null ? prefix : "")
                                    + link
                                    + " ("
                                    + version
                                    + "->"
                                    + next
                                    + ", manifest="
                                    + hasManifest
                                    + ", level="
                                    + permLevel
                                    + ")");
                    sink.append("returns value", DocPlacement.RETURN);
                }
            };
        }
    }

    @Test
    public void javaPluginUsesExplicitSpiVersionAndDefaultClose() {
        AnnotationDocPlugin plugin = new JavaExamplePlugin();
        assertThat(plugin.getSpiVersion()).isEqualTo(DocPluginSpi.SPI_VERSION);
        assertThat(plugin.getIssueProvider()).isNull();

        DocPluginInitContext initContext =
                new DocPluginInitContext() {
                    @Override
                    public String stringOption(String key) {
                        return "prefix".equals(key) ? "See: " : null;
                    }

                    @Override
                    public File fileOption(String key) {
                        return null;
                    }

                    @Override
                    public boolean hasManifest() {
                        return true;
                    }

                    @Override
                    public void reportConfigError(String message) {}
                };

        List<String> emitted = new ArrayList<>();
        DocOutputSink sink =
                new DocOutputSink() {
                    @Override
                    public void append(String doc, DocPlacement placement) {
                        emitted.add(placement + ":" + doc);
                    }
                };

        DocLookupContext lookup =
                new DocLookupContext() {
                    @Override
                    public ApiClass findClass(String qualifiedName) {
                        return null;
                    }

                    @Override
                    public ApiClass resolveClass(String erasedName) {
                        return null;
                    }

                    @Override
                    public ApiClass resolveClass(ApiType type) {
                        return null;
                    }

                    @Override
                    public <T> T bind(ApiAnnotation annotation, ApiItem target, Class<T> clazz) {
                        return null;
                    }

                    @Override
                    public String linkToField(
                            ApiItem from,
                            ApiField field,
                            String label,
                            Function0<String> onHidden) {
                        return onHidden.invoke();
                    }

                    @Override
                    public String linkToClass(
                            ApiItem from,
                            String qualifiedClassName,
                            String label,
                            Function0<String> onHidden) {
                        return "{@link " + qualifiedClassName + "}";
                    }

                    @Override
                    public String linkToMethod(
                            ApiItem from,
                            String qualifiedClassName,
                            String methodName,
                            List<String> erasedParameterTypes,
                            String label,
                            Function0<String> onHidden) {
                        return onHidden.invoke();
                    }

                    @Override
                    public boolean isFlagReverted(String flagName) {
                        return false;
                    }

                    @Override
                    public String permissionProtectionLevel(String permissionName) {
                        return "test.perm.ACCESS".equals(permissionName) ? "dangerous" : null;
                    }

                    @Override
                    public String apiVersionLabel(String apiVersion) {
                        return "36.0".equals(apiVersion) ? "Baklava" : apiVersion;
                    }

                    @Override
                    public String unfinalizedApiVersionLabel() {
                        return "CinnamonBun";
                    }

                    @Override
                    public String ifFlag(String flagFieldRef, String thenDoc, String elseDoc) {
                        return thenDoc;
                    }

                    @Override
                    public String ifSurface(String surfaceName, String thenDoc, String elseDoc) {
                        return thenDoc;
                    }

                    @Override
                    public String ifFlagBlock(
                            String flagFieldRef, String thenTags, String elseTags) {
                        return thenTags;
                    }

                    @Override
                    public void report(ApiIssue issue, ApiItem target, String message) {}

                    @Override
                    public void reportError(ApiItem target, String message) {}

                    @Override
                    public void reportWarning(ApiItem target, String message) {}
                };

        ApiAnnotation annotation =
                (ApiAnnotation)
                        Proxy.newProxyInstance(
                                ApiAnnotation.class.getClassLoader(),
                                new Class<?>[] {ApiAnnotation.class},
                                (proxy, method, args) -> null);
        ApiItem item =
                (ApiItem)
                        Proxy.newProxyInstance(
                                ApiItem.class.getClassLoader(),
                                new Class<?>[] {ApiItem.class},
                                (proxy, method, args) -> null);

        AnnotationDocSession session = plugin.createSession(initContext);
        try {
            session.process(annotation, item, lookup, sink);
        } finally {
            session.close();
        }

        assertThat(emitted)
                .containsExactly(
                        "MAIN:See: {@link test.Foo} (Baklava->CinnamonBun, manifest=true,"
                                + " level=dangerous)",
                        "RETURN:returns value");
    }

    @Test
    public void javaPluginCanProvideCustomApiIssueProvider() {
        ApiIssue customIssue =
                ApiIssue.builder("JavaPluginIssue", ApiSeverity.ERROR, "Java plugin diagnostic")
                        .build();
        ApiIssueProvider provider =
                new ApiIssueProvider() {
                    @Override
                    public List<ApiIssue> getIssues() {
                        return Collections.singletonList(customIssue);
                    }
                };
        AnnotationDocPlugin plugin =
                new JavaExamplePlugin() {
                    @Override
                    public ApiIssueProvider getIssueProvider() {
                        return provider;
                    }
                };

        assertThat(plugin.getIssueProvider()).isSameInstanceAs(provider);
        assertThat(plugin.getIssueProvider().getIssues()).containsExactly(customIssue);
        assertThat(plugin.getIssueProvider().getDocUrlTemplate()).isNull();
    }
}
