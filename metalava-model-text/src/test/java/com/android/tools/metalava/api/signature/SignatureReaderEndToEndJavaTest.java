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

package com.android.tools.metalava.api.signature;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import com.android.tools.metalava.api.model.ApiAnnotation;
import com.android.tools.metalava.api.model.ApiCallable;
import com.android.tools.metalava.api.model.ApiClass;
import com.android.tools.metalava.api.model.ApiClassKind;
import com.android.tools.metalava.api.model.ApiCodebase;
import com.android.tools.metalava.api.model.ApiConstructor;
import com.android.tools.metalava.api.model.ApiField;
import com.android.tools.metalava.api.model.ApiMethod;
import com.android.tools.metalava.api.model.ApiModifier;
import com.android.tools.metalava.api.model.ApiPackage;
import com.android.tools.metalava.api.model.ApiVisibility;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.Test;

/**
 * End-to-end Java caller tests for {@link SignatureReader} and {@code :metalava-api-model},
 * mirroring GTS {@code ApprovedApis.java} with zero {@code com.android.tools.metalava.model.*}
 * imports.
 */
public class SignatureReaderEndToEndJavaTest {

    @Test
    public void parseFromStreamAndInspectFromJava() throws SignatureParseException {
        String signature =
                "// Signature format: 2.0\n"
                        + "package android.sample {\n"
                        + "  public enum Status {\n"
                        + "    enum_constant public static final android.sample.Status OK;\n"
                        + "  }\n"
                        + "  @android.annotation.FlaggedApi(\"sample.flag\") public class Service {\n"
                        + "    ctor public Service(int timeout);\n"
                        + "    method public static java.util.List<String> listItems(String prefix);\n"
                        + "    field public static final String ACTION = \"android.sample.ACTION\";\n"
                        + "  }\n"
                        + "}\n";

        ByteArrayInputStream stream =
                new ByteArrayInputStream(signature.getBytes(StandardCharsets.UTF_8));
        ApiCodebase codebase =
                SignatureReader.parse(SignatureInput.fromStream("current.txt", stream));

        List<ApiPackage> packages = codebase.getAllPackages();
        assertEquals(1, packages.size());
        assertEquals("android.sample", packages.get(0).getQualifiedName());

        ApiClass status = codebase.findApiClass("android.sample.Status");
        assertNotNull(status);
        assertSame(ApiClassKind.ENUM, status.getKind());
        ApiField okField = status.findField("OK");
        assertNotNull(okField);
        assertTrue(okField.isEnumConstant());

        ApiClass service = codebase.findApiClass("android.sample.Service");
        assertNotNull(service);
        assertSame(ApiClassKind.CLASS, service.getKind());
        assertEquals(ApiVisibility.PUBLIC, service.getModifiers().getVisibility());

        ApiCallable ctor = service.getConstructors().get(0);
        assertTrue(ctor instanceof ApiConstructor);
        assertEquals("int", ctor.getParameters().get(0).getType().toErasedTypeString());

        ApiMethod listMethod = service.getMethods().get(0);
        assertFalse(listMethod instanceof ApiConstructor);
        assertTrue(listMethod.getModifiers().hasModifier(ApiModifier.STATIC));
        assertEquals("java.util.List", listMethod.getReturnType().toErasedTypeString());
        assertEquals("java.lang.String", listMethod.getParameters().get(0).getType().toErasedTypeString());
        assertEquals("String", listMethod.getParameters().get(0).getType().toSimpleTypeString());

        ApiField actionField = service.findField("ACTION");
        assertNotNull(actionField);
        assertFalse(actionField.isEnumConstant());
        assertEquals("android.sample.ACTION", actionField.getConstantValue().asString());

        ApiAnnotation flagged =
                service.getModifiers().findAnnotation("android.annotation.FlaggedApi");
        assertNotNull(flagged);
        assertEquals("sample.flag", flagged.attributeValue("value").asString());
    }

    @Test
    public void parseThrowsCheckedSignatureParseExceptionFromJava() {
        SignatureInput badInput =
                SignatureInput.fromText("invalid.txt", "// Signature format: 2.0\npackage ??? {}\n");
        assertThrows(SignatureParseException.class, () -> SignatureReader.parse(badInput));
    }
}
