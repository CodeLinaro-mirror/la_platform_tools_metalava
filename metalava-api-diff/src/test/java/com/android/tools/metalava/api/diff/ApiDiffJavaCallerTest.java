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

import com.android.tools.metalava.api.model.ApiClass;
import com.android.tools.metalava.api.model.ApiConstructor;
import com.android.tools.metalava.api.model.ApiField;
import com.android.tools.metalava.api.model.ApiMethod;
import com.android.tools.metalava.api.model.ApiPackage;
import com.android.tools.metalava.api.model.ApiProperty;
import com.android.tools.metalava.api.model.ApiTargetLanguage;
import com.android.tools.metalava.api.model.ApiTypeAlias;
import com.android.tools.metalava.api.reporter.ApiDiagnostic;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Predicate;
import org.junit.Test;

/** Verifies Java caller ergonomics and JVM default listener methods for `:metalava-api-diff`. */
public class ApiDiffJavaCallerTest {

    @Test
    public void builderAndDefaultListenerMethodsWorkFromJava() {
        Predicate<String> pkgFilter = pkg -> pkg.startsWith("android.");
        Predicate<String> clsFilter = cls -> !cls.endsWith("Internal");
        Consumer<ApiDiagnostic> diagHandler = diagnostic -> {};
        ApiDiffOptions options =
                ApiDiffOptions.builder("35", "36")
                        .setAnnotationFilter(ApiDiffOptions.DEFAULT_ANNOTATION_FILTER)
                        .setPackageFilter(pkgFilter)
                        .setClassFilter(clsFilter)
                        .setRequiredTargetLanguage(ApiTargetLanguage.JAVA)
                        .setShouldTrackAnnotations(true)
                        .setShouldTrackNullability(false)
                        .setShouldTrackImplementationModifiers(true)
                        .setShouldMergeSingleSignatureChanges(false)
                        .setShouldTrackPackageAnnotations(false)
                        .setShouldTrackDocChanges(true)
                        .setShouldTrackInheritedMembers(false)
                        .setShouldTrackParameterNames(true)
                        .setDiagnosticHandler(diagHandler)
                        .build();

        assertThat(options.getOldApiName()).isEqualTo("35");
        assertThat(options.getNewApiName()).isEqualTo("36");
        assertThat(options.getAnnotationFilter())
                .isSameInstanceAs(ApiDiffOptions.DEFAULT_ANNOTATION_FILTER);
        assertThat(options.getPackageFilter()).isSameInstanceAs(pkgFilter);
        assertThat(options.getClassFilter()).isSameInstanceAs(clsFilter);
        assertThat(options.getRequiredTargetLanguage()).isEqualTo(ApiTargetLanguage.JAVA);
        assertThat(options.shouldTrackAnnotations()).isTrue();
        assertThat(options.shouldTrackNullability()).isFalse();
        assertThat(options.shouldTrackImplementationModifiers()).isTrue();
        assertThat(options.shouldMergeSingleSignatureChanges()).isFalse();
        assertThat(options.shouldTrackPackageAnnotations()).isFalse();
        assertThat(options.shouldTrackDocChanges()).isTrue();
        assertThat(options.shouldTrackInheritedMembers()).isFalse();
        assertThat(options.shouldTrackParameterNames()).isTrue();
        assertThat(options.getDiagnosticHandler()).isSameInstanceAs(diagHandler);
        assertThat(options.toBuilder().build()).isEqualTo(options);
        assertThat(ApiInheritanceChangeKind.LOCAL_TO_INHERITED.getName())
                .isEqualTo("local_to_inherited");
        assertThat(ApiInheritanceChangeKind.INHERITED_TO_LOCAL.getName())
                .isEqualTo("inherited_to_local");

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
                    public void onChangedPackageStart(
                            ApiPackage oldPackage,
                            ApiPackage newPackage,
                            ApiPackageChange changes) {
                        changes.hasDeclarationChanges();
                        changes.getModifierChanges();
                        changes.getAnnotationChanges().getAdded();
                        changes.getAnnotationChanges().getRemoved();
                        changes.getAnnotationChanges().getChanged();
                        changes.getAnnotationChanges().isEmpty();
                        ApiDocChange docChange = changes.getDocChange();
                        if (docChange != null) {
                            ApiDocumentation oldDoc = docChange.getOldDocumentation();
                            if (oldDoc != null) {
                                oldDoc.getText();
                            }
                            docChange.getNewDocumentation();
                        }
                    }

                    @Override
                    public void onChangedClassStart(
                            ApiClass oldClass, ApiClass newClass, ApiClassChange changes) {
                        changes.hasKindChanged();
                        changes.hasTypeParametersChanged();
                        changes.hasSuperClassChanged();
                        changes.getRemovedInterfaces();
                        changes.getAddedInterfaces();
                        changes.getRemovedPermitTypes();
                        changes.getAddedPermitTypes();
                        changes.getModifierChanges().getAddedModifiers();
                        changes.getModifierChanges().getRemovedModifiers();
                        changes.getModifierChanges().hasVisibilityChanged();
                        changes.getModifierChanges().getOldVisibility();
                        changes.getModifierChanges().getNewVisibility();
                        changes.getModifierChanges().hasDeprecatedForRemovalChanged();
                        changes.getModifierChanges().isOldDeprecatedForRemoval();
                        changes.getModifierChanges().isNewDeprecatedForRemoval();
                        changes.getModifierChanges().isEmpty();
                        changes.isNewlyDeprecated();
                        changes.hasForRemovalChanged();
                        changes.isOldForRemoval();
                        changes.isNewForRemoval();
                        changes.getDocChange();
                        changes.hasDeclarationChanges();
                    }

                    @Override
                    public void onChangedConstructor(
                            ApiConstructor oldConstructor,
                            ApiConstructor newConstructor,
                            ApiConstructorChange changes) {
                        changes.hasTypeParametersChanged();
                        changes.hasParameterTypesChanged();
                        for (ApiParameterChange param : changes.getParameterChanges()) {
                            param.getIndex();
                            param.getOldParameter();
                            param.getNewParameter();
                            param.hasTypeChanged();
                            param.hasNullabilityChanged();
                            param.hasNameChanged();
                            param.hasDefaultValueChanged();
                            param.hasKindChanged();
                            param.hasVarargsChanged();
                            param.getModifierChanges();
                            param.getAnnotationChanges();
                        }
                        changes.getRemovedThrowsTypes();
                        changes.getAddedThrowsTypes();
                        changes.getModifierChanges();
                        changes.getAnnotationChanges();
                        changes.getDocChange();
                        changes.hasForRemovalChanged();
                        changes.isOldForRemoval();
                        changes.isNewForRemoval();
                    }

                    @Override
                    public void onChangedMethod(
                            ApiMethod oldMethod, ApiMethod newMethod, ApiMethodChange changes) {
                        changes.hasTypeParametersChanged();
                        changes.hasReturnTypeChanged();
                        changes.hasReturnNullabilityChanged();
                        changes.hasParameterTypesChanged();
                        changes.getParameterChanges();
                        changes.getRemovedThrowsTypes();
                        changes.getAddedThrowsTypes();
                        changes.hasDefaultValueChanged();
                        changes.getModifierChanges();
                        changes.getAnnotationChanges();
                        changes.getDocChange();
                        if (changes.getInheritanceChange() != null) {
                            changes.getInheritanceChange().getKind();
                            changes.getInheritanceChange().getOldInheritedFrom();
                            changes.getInheritanceChange().getNewInheritedFrom();
                        }
                        changes.hasForRemovalChanged();
                        changes.isOldForRemoval();
                        changes.isNewForRemoval();
                    }

                    @Override
                    public void onRemovedProperty(ApiProperty oldProperty) {}

                    @Override
                    public void onAddedProperty(ApiProperty newProperty) {}

                    @Override
                    public void onChangedProperty(
                            ApiProperty oldProperty,
                            ApiProperty newProperty,
                            ApiPropertyChange changes) {
                        changes.hasTypeChanged();
                        changes.hasNullabilityChanged();
                        changes.hasReceiverTypeChanged();
                        changes.hasReceiverNullabilityChanged();
                        changes.getContextParameterChanges();
                        changes.hasTypeParametersChanged();
                        changes.hasMutabilityChanged();
                        changes.hasSetterVisibilityChanged();
                        changes.getOldSetterVisibility();
                        changes.getNewSetterVisibility();
                        changes.getGetterChanges();
                        changes.getSetterChanges();
                        changes.getBackingFieldChanges();
                        changes.getModifierChanges();
                        changes.getAnnotationChanges();
                        changes.getDocChange();
                        changes.getInheritanceChange();
                        changes.hasForRemovalChanged();
                        changes.isOldForRemoval();
                        changes.isNewForRemoval();
                    }

                    @Override
                    public void onChangedField(
                            ApiField oldField, ApiField newField, ApiFieldChange changes) {
                        changes.hasTypeChanged();
                        changes.hasNullabilityChanged();
                        changes.hasConstantValueChanged();
                        changes.hasEnumConstantChanged();
                        changes.getModifierChanges();
                        changes.getAnnotationChanges();
                        changes.getDocChange();
                        changes.getInheritanceChange();
                        changes.hasForRemovalChanged();
                        changes.isOldForRemoval();
                        changes.isNewForRemoval();
                    }

                    @Override
                    public void onChangedClassEnd(
                            ApiClass oldClass, ApiClass newClass, ApiClassDiffStats stats) {
                        stats.getPercentDifference();
                        stats.getOldLocalMemberCount();
                        stats.getNewLocalMemberCount();
                        stats.getConstructorsRemoved();
                        stats.getConstructorsAdded();
                        stats.getConstructorsChanged();
                        stats.getMethodsRemoved();
                        stats.getMethodsAdded();
                        stats.getMethodsChanged();
                        stats.getPropertiesRemoved();
                        stats.getPropertiesAdded();
                        stats.getPropertiesChanged();
                        stats.getFieldsRemoved();
                        stats.getFieldsAdded();
                        stats.getFieldsChanged();
                        stats.getTotalMemberChanges();
                    }

                    @Override
                    public void onRemovedTypeAlias(ApiTypeAlias oldTypeAlias) {}

                    @Override
                    public void onAddedTypeAlias(ApiTypeAlias newTypeAlias) {}

                    @Override
                    public void onChangedTypeAlias(
                            ApiTypeAlias oldTypeAlias,
                            ApiTypeAlias newTypeAlias,
                            ApiTypeAliasChange changes) {
                        changes.hasAliasedTypeChanged();
                        changes.hasAliasedTypeNullabilityChanged();
                        changes.hasTypeParametersChanged();
                        changes.getModifierChanges();
                        changes.getAnnotationChanges();
                        changes.getDocChange();
                        changes.isNewlyDeprecated();
                        changes.hasForRemovalChanged();
                        changes.isOldForRemoval();
                        changes.isNewForRemoval();
                    }

                    @Override
                    public void onChangedPackageEnd(
                            ApiPackage oldPackage,
                            ApiPackage newPackage,
                            ApiPackageDiffStats stats) {
                        stats.getPercentDifference();
                        stats.getOldClassCount();
                        stats.getNewClassCount();
                        stats.getOldTypeAliasCount();
                        stats.getNewTypeAliasCount();
                        stats.getClassesRemoved();
                        stats.getClassesAdded();
                        stats.getClassesChanged();
                        stats.getTypeAliasesRemoved();
                        stats.getTypeAliasesAdded();
                        stats.getTypeAliasesChanged();
                    }

                    @Override
                    public void onDiffEnd(ApiDiffSummary summary) {
                        summary.getOldApiName();
                        summary.getNewApiName();
                        summary.getPercentDifference();
                        summary.getOldPackageCount();
                        summary.getNewPackageCount();
                        summary.getPackagesRemoved();
                        summary.getPackagesAdded();
                        summary.getPackagesChanged();
                        summary.getClassesRemoved();
                        summary.getClassesAdded();
                        summary.getClassesChanged();
                        summary.getTypeAliasesRemoved();
                        summary.getTypeAliasesAdded();
                        summary.getTypeAliasesChanged();
                        summary.getConstructorsRemoved();
                        summary.getConstructorsAdded();
                        summary.getConstructorsChanged();
                        summary.getMethodsRemoved();
                        summary.getMethodsAdded();
                        summary.getMethodsChanged();
                        summary.getPropertiesRemoved();
                        summary.getPropertiesAdded();
                        summary.getPropertiesChanged();
                        summary.getFieldsRemoved();
                        summary.getFieldsAdded();
                        summary.getFieldsChanged();
                    }
                };
        assertThat(listener).isNotNull();
        assertThat(events).isEmpty();
    }
}
