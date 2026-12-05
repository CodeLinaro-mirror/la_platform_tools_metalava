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

package com.android.tools.metalava.api.diff;

import static com.google.common.truth.Truth.assertThat;

import com.android.tools.metalava.api.model.ApiField;
import com.android.tools.metalava.api.model.ApiPackage;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

/** Verifies Java caller ergonomics and JVM default listener methods for `:metalava-api-diff`. */
public class ApiDiffJavaCallerTest {

    @Test
    public void builderAndDefaultListenerMethodsWorkFromJava() {
        ApiDiffOptions options =
                ApiDiffOptions.builder("35", "36")
                        .setAnnotationFilter(ApiDiffOptions.DEFAULT_ANNOTATION_FILTER)
                        .setShouldTrackAnnotations(true)
                        .setShouldTrackImplementationModifiers(true)
                        .setShouldMergeSingleSignatureChanges(false)
                        .setShouldTrackPackageAnnotations(false)
                        .build();

        assertThat(options.getOldApiName()).isEqualTo("35");
        assertThat(options.getNewApiName()).isEqualTo("36");
        assertThat(options.getAnnotationFilter())
                .isSameInstanceAs(ApiDiffOptions.DEFAULT_ANNOTATION_FILTER);
        assertThat(options.shouldTrackAnnotations()).isTrue();
        assertThat(options.shouldTrackImplementationModifiers()).isTrue();
        assertThat(options.shouldMergeSingleSignatureChanges()).isFalse();
        assertThat(options.shouldTrackPackageAnnotations()).isFalse();

        List<String> events = new ArrayList<>();
        ApiDiffListener listener =
                new ApiDiffListener() {
                    private ApiDiffContext diffContext;

                    @Override
                    public void onDiffStart(ApiDiffContext context) {
                        this.diffContext = context;
                        context.getOldApiName();
                        context.getNewApiName();
                    }

                    @Override
                    public void onAddedPackageStart(ApiPackage newPackage) {
                        events.add(newPackage.getQualifiedName());
                        if (diffContext != null) {
                            ApiDocumentation doc = diffContext.documentationFor(newPackage);
                            if (doc != null) {
                                doc.getText();
                            }
                        }
                    }

                    @Override
                    public void onChangedField(
                            ApiField oldField, ApiField newField, ApiFieldChange changes) {
                        changes.hasTypeChanged();
                        changes.hasConstantValueChanged();
                        changes.hasEnumConstantChanged();
                        changes.getModifierChanges();
                    }
                };
        assertThat(listener).isNotNull();
        assertThat(events).isEmpty();
    }
}
