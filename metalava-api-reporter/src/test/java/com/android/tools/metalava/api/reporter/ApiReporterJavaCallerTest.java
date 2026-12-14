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

package com.android.tools.metalava.api.reporter;

import static com.google.common.truth.Truth.assertThat;

import org.junit.Test;

/** Verifies Java caller ergonomics for {@code com.android.tools.metalava.api.reporter}. */
public class ApiReporterJavaCallerTest {
    @Test
    public void testApiFileLocationJavaAccessors() {
        ApiFileLocation location =
                new ApiFileLocation() {
                    @Override
                    public String getFilename() {
                        return "api/current.txt";
                    }

                    @Override
                    public int getLine() {
                        return 42;
                    }

                    @Override
                    public int getCharacterPosition() {
                        return 7;
                    }
                };

        assertThat(location.getFilename()).isEqualTo("api/current.txt");
        assertThat(location.getLine()).isEqualTo(42);
        assertThat(location.getCharacterPosition()).isEqualTo(7);
    }

    @Test
    public void testConstantClassesFromJava() {
        assertThat(ApiSeverity.HIDDEN.getName()).isEqualTo("hidden");
        assertThat(ApiSeverity.INFO.getName()).isEqualTo("info");
        assertThat(ApiSeverity.WARNING.getName()).isEqualTo("warning");
        assertThat(ApiSeverity.WARNING_ERROR_WHEN_NEW.getName())
                .isEqualTo("warning-error-when-new");
        assertThat(ApiSeverity.ERROR.getName()).isEqualTo("error");

        assertThat(ApiIssueCategory.DOCUMENTATION.getId()).isEqualTo("Documentation");
        assertThat(ApiIssueCategory.DOCUMENTATION.getDescription()).isEqualTo("Documentation");
        assertThat(ApiIssueCategory.UNKNOWN.getId()).isEqualTo("Unknown");
        assertThat(ApiIssueCategory.UNKNOWN.getDescription()).isEqualTo("Default");

        assertThat(ApiSuppressionMode.STANDARD.getName()).isEqualTo("standard");
        assertThat(ApiSuppressionMode.BASELINE_AND_CLI.getName()).isEqualTo("baseline-and-cli");
    }
}
