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

import static com.google.common.truth.Truth.assertThat;
import static org.junit.Assert.assertThrows;

import com.android.tools.metalava.api.model.ApiClass;
import com.android.tools.metalava.api.model.ApiClassKind;
import com.android.tools.metalava.api.model.ApiCodebase;
import com.android.tools.metalava.api.model.FakeApiClass;
import com.android.tools.metalava.api.model.FakeApiCodebase;
import com.android.tools.metalava.api.model.FakeApiModifiers;
import com.android.tools.metalava.api.model.FakeApiPackage;
import com.android.tools.metalava.api.reporter.ApiDiagnostic;
import com.android.tools.metalava.api.reporter.ApiFileLocation;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;
import org.junit.Test;

/**
 * Verifies idiomatic Java caller ergonomics for {@link ApiCodebase}, {@link SignatureReader}, and
 * {@link SignatureInput}.
 */
public class SignatureReaderJavaTest {

    @Test
    public void testJavaApiCodebaseAccessors() {
        FakeApiPackage pkg = new FakeApiPackage("test.java", new FakeApiModifiers());
        FakeApiClass cls =
                new FakeApiClass(
                        "test.java.Sample",
                        pkg,
                        ApiClassKind.CLASS,
                        new FakeApiModifiers(),
                        null,
                        null,
                        null,
                        Collections.emptyList(),
                        false);
        pkg.getClasses().add(cls);

        ApiCodebase codebase = new FakeApiCodebase(Collections.singletonList(pkg));
        assertThat(codebase.getAllPackages()).containsExactly(pkg);
        assertThat(codebase.getAllClasses()).containsExactly(cls);
        ApiClass found = codebase.findApiClass("test.java.Sample");
        assertThat(found).isSameInstanceAs(cls);
        assertThat(codebase.findApiClass("test.java.Missing")).isNull();
    }

    @Test
    public void testJavaSignatureReaderFactoriesAndCheckedException() {
        SignatureInput textInput = SignatureInput.fromText("api.txt", "// Signature format: 5.0");
        assertThat(textInput.getFilename()).isEqualTo("api.txt");

        SignatureInput streamInput =
                SignatureInput.fromStream(
                        "stream.txt",
                        new ByteArrayInputStream("".getBytes(StandardCharsets.UTF_8)));
        assertThat(streamInput.getFilename()).isEqualTo("stream.txt");

        assertThrows(
                IllegalStateException.class,
                () -> {
                    try {
                        SignatureReader.parse(textInput);
                    } catch (SignatureParseException e) {
                        throw new AssertionError("Unexpected parse exception", e);
                    }
                });
    }

    @Test
    public void testJavaSignatureParseOptionsAndOverloads() {
        SignatureParseOptions defaults = SignatureParseOptions.DEFAULT;
        assertThat(defaults.getLegacyFormatSpecifier()).isNull();
        assertThat(defaults.getDiagnosticHandler()).isNull();

        List<String> formatted = new ArrayList<>();
        Consumer<ApiDiagnostic> handler =
                diagnostic ->
                        formatted.add(
                                diagnostic.getIssue().getName()
                                        + ":"
                                        + diagnostic.getEffectiveSeverity().getName()
                                        + ":"
                                        + diagnostic.getFileLocation().getFilename()
                                        + ":"
                                        + diagnostic.getFileLocation().getLine()
                                        + ":"
                                        + diagnostic.getFileLocation().getCharacterPosition()
                                        + ":"
                                        + diagnostic.getMessage()
                                        + ":"
                                        + diagnostic.getFormattedMessage());
        SignatureParseOptions options =
                SignatureParseOptions.builder()
                        .setLegacyFormatSpecifier("2.0")
                        .setDiagnosticHandler(handler)
                        .build();
        assertThat(options.getLegacyFormatSpecifier()).isEqualTo("2.0");
        assertThat(options.getDiagnosticHandler()).isSameInstanceAs(handler);
        assertThat(options.toBuilder().build()).isEqualTo(options);
        assertThat(formatted).isEmpty();

        SignatureInput input = SignatureInput.fromText("legacy.txt", "package test {}");
        assertThrows(
                IllegalStateException.class,
                () -> {
                    try {
                        SignatureReader.parse(input, options);
                    } catch (SignatureParseException e) {
                        throw new AssertionError("Unexpected parse exception", e);
                    }
                });
        assertThrows(
                IllegalStateException.class,
                () -> {
                    try {
                        SignatureReader.parse(Collections.singletonList(input), options);
                    } catch (SignatureParseException e) {
                        throw new AssertionError("Unexpected parse exception", e);
                    }
                });
        assertThrows(
                IllegalStateException.class,
                () -> {
                    try {
                        SignatureReader.parseFiles(
                                Collections.singletonList(new File("legacy.txt")), options);
                    } catch (SignatureParseException e) {
                        throw new AssertionError("Unexpected parse exception", e);
                    }
                });
        ApiFileLocation location =
                new ApiFileLocation() {
                    @Override
                    public String getFilename() {
                        return "broken.txt";
                    }

                    @Override
                    public int getLine() {
                        return 4;
                    }

                    @Override
                    public int getCharacterPosition() {
                        return 2;
                    }
                };
        SignatureParseException located =
                new SignatureParseException("syntax error", null, location);
        assertThat(located.getFileLocation()).isSameInstanceAs(location);
        assertThat(new SignatureParseException("plain").getFileLocation()).isNull();
    }
}
