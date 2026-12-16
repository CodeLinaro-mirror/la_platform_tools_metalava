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

package com.android.tools.metalava.api.model;

import static com.google.common.truth.Truth.assertThat;

import com.android.tools.metalava.api.reporter.ApiFileLocation;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.Test;

/** Verifies idiomatic Java caller ergonomics for core `com.android.tools.metalava.api.model`. */
public class ApiModelJavaCallerTest {

    @Test
    public void testJavaModelAccessors() {
        FakeApiPackage pkg = new FakeApiPackage("test.java", new FakeApiModifiers());
        Set<ApiModifier> classMods = new HashSet<>();
        classMods.add(ApiModifier.STATIC);
        FakeApiClass enumCls =
                new FakeApiClass(
                        "test.java.Mode",
                        pkg,
                        ApiClassKind.ENUM,
                        new FakeApiModifiers(
                                ApiVisibility.PUBLIC, classMods, Collections.emptyList()),
                        null,
                        null,
                        null,
                        Collections.emptyList(),
                        false);
        FakeApiField field =
                new FakeApiField(
                        "FAST",
                        enumCls,
                        new FakeApiClassType("test.java.Mode", Collections.emptyList()),
                        new FakeApiLiteralValue("fast"),
                        true,
                        new FakeApiModifiers());
        enumCls.getFieldList().add(field);
        pkg.getClasses().add(enumCls);

        ApiPackage apiPkg = pkg;
        assertThat(apiPkg.getAllClasses()).containsExactly(enumCls);
        ApiClass cdef = apiPkg.getAllClasses().get(0);
        ApiClassHeader header = cdef;
        ApiFileLocation classLocation = header.getFileLocation();
        assertThat(classLocation).isSameInstanceAs(cdef.getFileLocation());
        assertThat(classLocation.getFilename()).isNull();
        assertThat(classLocation.getLine()).isEqualTo(0);
        assertThat(classLocation.getCharacterPosition()).isEqualTo(0);
        assertThat(header.isForRemoval()).isFalse();
        assertThat(cdef.isForRemoval()).isFalse();
        assertThat(cdef.isFileFacade()).isFalse();
        assertThat(cdef.getKind()).isEqualTo(ApiClassKind.ENUM);
        assertThat(cdef.getPermitTypes()).isEmpty();
        assertThat(cdef.getModifiers().getVisibility()).isEqualTo(ApiVisibility.PUBLIC);
        assertThat(cdef.getModifiers().hasModifier(ApiModifier.STATIC)).isTrue();
        assertThat(cdef.getModifiers().hasModifier(ApiModifier.SEALED)).isFalse();
        assertThat(cdef.getModifiers().hasModifier(ApiModifier.NON_SEALED)).isFalse();
        assertThat(ApiModifier.SEALED.getName()).isEqualTo("sealed");
        assertThat(ApiModifier.NON_SEALED.getName()).isEqualTo("non-sealed");
        assertThat(ApiModifier.CONST.getName()).isEqualTo("const");
        assertThat(ApiModifier.INFIX.getName()).isEqualTo("infix");
        assertThat(ApiModifier.OPERATOR.getName()).isEqualTo("operator");
        assertThat(ApiModifier.INLINE.getName()).isEqualTo("inline");
        assertThat(ApiModifier.SUSPEND.getName()).isEqualTo("suspend");
        assertThat(ApiModifier.VALUE.getName()).isEqualTo("value");
        assertThat(ApiModifier.DATA.getName()).isEqualTo("data");
        assertThat(ApiModifier.FUN.getName()).isEqualTo("fun");
        assertThat(ApiModifier.COMPANION.getName()).isEqualTo("companion");
        assertThat(ApiModifier.EXHAUSTIVE.getName()).isEqualTo("exhaustive");
        assertThat(ApiModifier.EXPECT.getName()).isEqualTo("expect");
        assertThat(ApiModifier.ACTUAL.getName()).isEqualTo("actual");
        assertThat(cdef.getModifiers().hasModifier(ApiModifier.DATA)).isFalse();
        ApiTypeParameterOwner typeParamOwner = cdef;
        assertThat(typeParamOwner.getTypeParameters()).isEmpty();
        ApiTypeParameter typeParam =
                new ApiTypeParameter() {
                    @Override
                    public String getName() {
                        return "T";
                    }

                    @Override
                    public ApiModifiers getModifiers() {
                        return new FakeApiModifiers();
                    }

                    @Override
                    public List<ApiType> getTypeBounds() {
                        return Collections.singletonList(
                                new FakeApiClassType("java.lang.Number", Collections.emptyList()));
                    }

                    @Override
                    public boolean isReified() {
                        return true;
                    }
                };
        assertThat(typeParam.getName()).isEqualTo("T");
        assertThat(typeParam.getModifiers().getVisibility()).isEqualTo(ApiVisibility.PUBLIC);
        assertThat(typeParam.getTypeBounds()).hasSize(1);
        assertThat(typeParam.getTypeBounds().get(0).toSimpleTypeString()).isEqualTo("Number");
        assertThat(typeParam.isReified()).isTrue();

        ApiField found = cdef.findField("FAST");
        assertThat(found).isNotNull();
        ApiMember member = found;
        assertThat(member.getSupportedTargetLanguages())
                .containsExactly(
                        ApiTargetLanguage.KOTLIN,
                        ApiTargetLanguage.JAVA,
                        ApiTargetLanguage.BYTECODE);
        assertThat(member.isForRemoval()).isFalse();
        assertThat(found.isEnumConstant()).isTrue();
        assertThat(found.getConstantValue().asString()).isEqualTo("fast");
        assertThat(found.getConstantValue().toValueString()).isEqualTo("\"fast\"");
        assertThat(found.getConstantValue().asLiteralValue()).isNotNull();
        assertThat(found.getConstantValue().asFlatList()).containsExactly(found.getConstantValue());
        assertThat(found.getType().toTypeString()).isEqualTo("test.java.Mode");
        assertThat(found.getType().toTypeString(true, true)).isEqualTo("test.java.Mode");
        assertThat(found.getType().getAnnotations()).isEmpty();
        assertThat(found.getType().toErasedTypeString()).isEqualTo("test.java.Mode");
        assertThat(found.getType().toSimpleTypeString()).isEqualTo("test.java.Mode");
        assertThat(found.getType().getNullability()).isEqualTo(ApiNullability.UNDEFINED);
        assertThat(ApiNullability.NONNULL.getName()).isEqualTo("nonnull");
        assertThat(ApiNullability.NULLABLE.getName()).isEqualTo("nullable");
        assertThat(ApiNullability.PLATFORM.getName()).isEqualTo("platform");
        assertThat(ApiNullability.UNDEFINED.getName()).isEqualTo("undefined");
        assertThat(
                        new FakeApiClassType("java.lang.String", Collections.emptyList())
                                .toSimpleTypeString())
                .isEqualTo("String");

        ApiClassType outerType = new FakeApiClassType("java.util.Map", Collections.emptyList());
        ApiClassType entryType =
                new FakeApiClassType("java.util.Map.Entry", Collections.emptyList(), outerType);
        assertThat(entryType.getPackageName()).isEqualTo("java.util");
        assertThat(entryType.getClassName()).isEqualTo("Entry");
        assertThat(entryType.getOuterClassType()).isSameInstanceAs(outerType);
        assertThat(outerType.getPackageName()).isEqualTo("java.util");
        assertThat(outerType.getClassName()).isEqualTo("Map");
        assertThat(outerType.getOuterClassType()).isNull();

        ApiFieldReferenceValue fieldRef =
                new FakeApiFieldReferenceValue("test.java.Mode", "FAST", found);
        assertThat(fieldRef.resolve()).isSameInstanceAs(found);

        ApiMethod method =
                new FakeApiMethod(
                        "label",
                        enumCls,
                        new FakeApiClassType("java.lang.String", Collections.emptyList()),
                        Collections.emptyList(),
                        Collections.emptyList(),
                        false,
                        new FakeApiModifiers());
        assertThat(method.getDefaultValue()).isNull();

        FakeApiTypeAlias alias =
                new FakeApiTypeAlias(
                        "test.java.StringList",
                        pkg,
                        new FakeApiClassType("java.util.List", Collections.emptyList()),
                        new FakeApiModifiers(),
                        null,
                        true,
                        Collections.singleton(ApiTargetLanguage.KOTLIN));
        pkg.getTypeAliases().add(alias);
        assertThat(apiPkg.getAllTypeAliases()).containsExactly(alias);
        ApiTypeAlias apiAlias = apiPkg.getAllTypeAliases().get(0);
        assertThat(apiAlias.getQualifiedName()).isEqualTo("test.java.StringList");
        assertThat(apiAlias.getSimpleName()).isEqualTo("StringList");
        assertThat(apiAlias.getFullName()).isEqualTo("StringList");
        assertThat(apiAlias.getAliasedType().toErasedTypeString()).isEqualTo("java.util.List");
        assertThat(apiAlias.getHasTypeParameters()).isTrue();
        assertThat(apiAlias.getSupportedTargetLanguages())
                .containsExactly(ApiTargetLanguage.KOTLIN);
        assertThat(apiAlias.isForRemoval()).isFalse();
        assertThat(apiAlias.getContainingPackage()).isSameInstanceAs(apiPkg);

        ApiCodebase codebase = new FakeApiCodebase(Collections.singletonList(pkg));
        assertThat(codebase.getAllTypeAliases()).containsExactly(alias);
        assertThat(codebase.findApiTypeAlias("test.java.StringList")).isSameInstanceAs(alias);
        assertThat(codebase.findApiTypeAlias("test.java.Missing")).isNull();

        FakeApiProperty prop =
                new FakeApiProperty(
                        "label",
                        enumCls,
                        new FakeApiClassType("java.lang.String", Collections.emptyList()),
                        method,
                        null,
                        found,
                        null,
                        null,
                        Collections.emptyList(),
                        ApiVisibility.PROTECTED,
                        new FakeApiModifiers());
        enumCls.getPropertyList().add(prop);
        assertThat(cdef.getProperties()).containsExactly(prop);
        ApiProperty apiProp = cdef.getProperties().get(0);
        assertThat(apiProp.getName()).isEqualTo("label");
        assertThat(apiProp.getType().toSimpleTypeString()).isEqualTo("String");
        assertThat(apiProp.getGetter()).isSameInstanceAs(method);
        assertThat(apiProp.getSetter()).isNull();
        assertThat(apiProp.getBackingField()).isSameInstanceAs(found);
        assertThat(apiProp.getConstructorParameter()).isNull();
        assertThat(apiProp.getReceiver()).isNull();
        assertThat(apiProp.getContextParameters()).isEmpty();
        assertThat(apiProp.getPropertySetterVisibility()).isEqualTo(ApiVisibility.PROTECTED);
        assertThat(apiProp.getTypeParameters()).isEmpty();
        assertThat(apiProp.getSupportedTargetLanguages())
                .containsExactly(ApiTargetLanguage.KOTLIN);

        FakeApiParameter param =
                new FakeApiParameter(
                        "label",
                        new FakeApiClassType("java.lang.String", Collections.emptyList()),
                        method,
                        new FakeApiModifiers());
        ApiParameter apiParam = param;
        assertThat(apiParam.getPublicName()).isNull();
        assertThat(apiParam.getHasDefaultValue()).isFalse();
        assertThat(apiParam.getParameterKind()).isEqualTo(ApiParameterKind.VALUE);
        assertThat(ApiParameterKind.VALUE.getName()).isEqualTo("value");
        assertThat(ApiParameterKind.RECEIVER.getName()).isEqualTo("receiver");
        assertThat(ApiParameterKind.CONTEXT.getName()).isEqualTo("context");
        assertThat(ApiParameterKind.CONTINUATION.getName()).isEqualTo("continuation");
        assertThat(found.getOwningProperty()).isNull();
        assertThat(method.getOwningProperty()).isNull();
        assertThat(apiParam.getOwningProperty()).isNull();
        field.setOwningProperty(prop);
        ((FakeApiMethod) method).setOwningProperty(prop);
        param.setOwningProperty(prop);
        assertThat(found.getOwningProperty()).isSameInstanceAs(prop);
        assertThat(method.getOwningProperty()).isSameInstanceAs(prop);
        assertThat(apiParam.getOwningProperty()).isSameInstanceAs(prop);
    }
}
