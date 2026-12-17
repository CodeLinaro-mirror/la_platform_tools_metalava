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
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.android.tools.metalava.api.model.ApiClass;
import com.android.tools.metalava.api.model.ApiClassKind;
import com.android.tools.metalava.api.model.ApiModifier;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.Test;

/**
 * Verifies Java interoperability of {@link SignatureReader#streamClasses} and {@link
 * SignatureReader#streamEnrichedDelta}, including checked {@link SignatureParseException} handling
 * inside try-with-resources.
 */
public class SignatureStreamJavaTest {

    @Test
    public void streamClassesAndEnrichedDeltaFromJava() throws SignatureParseException {
        SignatureInput base =
                SignatureInput.fromText(
                        "current.txt",
                        "// Signature format: 2.0\n"
                                + "package android.example {\n"
                                + "  public interface BaseInterface {\n"
                                + "    method public void call();\n"
                                + "  }\n"
                                + "  @Deprecated public class Foo {\n"
                                + "    ctor public Foo();\n"
                                + "    method public void publicMethod();\n"
                                + "  }\n"
                                + "  public class Untouched {\n"
                                + "    method public void ignored();\n"
                                + "  }\n"
                                + "}\n");
        SignatureInput delta =
                SignatureInput.fromText(
                        "system-current.txt",
                        "// Signature format: 2.0\n"
                                + "package android.example {\n"
                                + "  @Deprecated public class Foo {\n"
                                + "    method public void systemMethod();\n"
                                + "  }\n"
                                + "}\n");

        SignatureStreamOptions options =
                SignatureStreamOptions.builder().setAnnotationMode(AnnotationMode.NONE).build();

        try (Stream<ApiClass> stream = SignatureReader.streamClasses(List.of(base, delta), options)) {
            List<String> names =
                    stream.map(ApiClass::getQualifiedName).collect(Collectors.toList());
            assertEquals(
                    List.of(
                            "android.example.BaseInterface",
                            "android.example.Foo",
                            "android.example.Untouched"),
                    names);
        }

        List<String> observedInterfaces = new ArrayList<>();
        try (Stream<ApiClass> stream =
                SignatureReader.streamEnrichedDelta(
                        List.of(base),
                        List.of(delta),
                        header -> {
                            assertTrue(header.getFileLocation().getLine() > 0);
                            return header.getKind() == ApiClassKind.INTERFACE;
                        },
                        cls -> observedInterfaces.add(cls.getQualifiedName()),
                        options)) {
            List<ApiClass> classes = stream.collect(Collectors.toList());
            assertEquals(1, classes.size());
            ApiClass foo = classes.get(0);
            assertEquals("android.example.Foo", foo.getQualifiedName());
            assertEquals("android/example/Foo", foo.getJvmInternalName());
            assertEquals(6, foo.getFileLocation().getLine());
            assertTrue(foo.getModifiers().hasModifier(ApiModifier.DEPRECATED));
            assertEquals(2, foo.getMethods().size());
        }
        assertEquals(List.of("android.example.BaseInterface"), observedInterfaces);
    }

    @Test
    public void catchSignatureParseExceptionDuringLazyStreamIteration() {
        SignatureInput malformed =
                SignatureInput.fromText(
                        "bad.txt",
                        "// Signature format: 2.0\n"
                                + "package android.bad {\n"
                                + "  public class Broken {\n"
                                + "    invalid_member x();\n"
                                + "  }\n"
                                + "}\n");

        try (Stream<ApiClass> stream = SignatureReader.streamClasses(List.of(malformed))) {
            stream.collect(Collectors.toList());
            fail("Expected SignatureParseException");
        } catch (SignatureParseException expected) {
            assertTrue(expected.getMessage().contains("bad.txt"));
        }
    }
}
