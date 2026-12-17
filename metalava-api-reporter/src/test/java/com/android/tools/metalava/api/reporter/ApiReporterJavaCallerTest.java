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

import java.util.Collections;
import java.util.List;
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
    public void testApiDiagnosticJavaAccessors() {
        ApiIssue issue =
                ApiIssue.builder(
                                "UnqualifiedTypeError",
                                ApiSeverity.HIDDEN,
                                "Unqualified type appeared in signature file")
                        .setCategory(ApiIssueCategory.UNKNOWN)
                        .build();
        ApiFileLocation location =
                new ApiFileLocation() {
                    @Override
                    public String getFilename() {
                        return "unqualified.txt";
                    }

                    @Override
                    public int getLine() {
                        return 4;
                    }

                    @Override
                    public int getCharacterPosition() {
                        return 12;
                    }
                };
        ApiDiagnostic diagnostic =
                new ApiDiagnostic() {
                    @Override
                    public ApiIssue getIssue() {
                        return issue;
                    }

                    @Override
                    public ApiSeverity getEffectiveSeverity() {
                        return ApiSeverity.WARNING;
                    }

                    @Override
                    public String getMessage() {
                        return "Unqualified type 'Foo'";
                    }

                    @Override
                    public ApiFileLocation getFileLocation() {
                        return location;
                    }

                    @Override
                    public String getFormattedMessage() {
                        return "unqualified.txt:4:12: warning: Unqualified type 'Foo' "
                                + "[UnqualifiedTypeError]";
                    }
                };

        assertThat(diagnostic.getIssue()).isSameInstanceAs(issue);
        assertThat(diagnostic.getIssue().getName()).isEqualTo("UnqualifiedTypeError");
        assertThat(diagnostic.getEffectiveSeverity()).isSameInstanceAs(ApiSeverity.WARNING);
        assertThat(diagnostic.getMessage()).isEqualTo("Unqualified type 'Foo'");
        assertThat(diagnostic.getFileLocation()).isSameInstanceAs(location);
        assertThat(diagnostic.getFileLocation().getFilename()).isEqualTo("unqualified.txt");
        assertThat(diagnostic.getFileLocation().getLine()).isEqualTo(4);
        assertThat(diagnostic.getFileLocation().getCharacterPosition()).isEqualTo(12);
        assertThat(diagnostic.getFormattedMessage()).contains("[UnqualifiedTypeError]");
    }

    @Test
    public void testApiIssueBuilderAndConstantsFromJava() {
        ApiIssue issue =
                ApiIssue.builder(
                                "MediaProviderMissingColumn",
                                ApiSeverity.ERROR,
                                "Column annotation references a missing column")
                        .setCategory(ApiIssueCategory.DOCUMENTATION)
                        .setGuidelineUrl("https://developer.android.com/guide/columns")
                        .setDocUrl("http://go/media-provider/MediaProviderMissingColumn")
                        .setSuppression(ApiSuppressionMode.STANDARD)
                        .build();

        assertThat(issue.getName()).isEqualTo("MediaProviderMissingColumn");
        assertThat(issue.getDefaultSeverity()).isSameInstanceAs(ApiSeverity.ERROR);
        assertThat(issue.getCategory()).isSameInstanceAs(ApiIssueCategory.DOCUMENTATION);
        assertThat(issue.getCategory().getId()).isEqualTo("Documentation");
        assertThat(issue.getCategory().getDescription()).isEqualTo("Documentation");
        assertThat(issue.getSummary()).isEqualTo("Column annotation references a missing column");
        assertThat(issue.getGuidelineUrl()).isEqualTo("https://developer.android.com/guide/columns");
        assertThat(issue.getDocUrl())
                .isEqualTo("http://go/media-provider/MediaProviderMissingColumn");
        assertThat(issue.getSuppression()).isSameInstanceAs(ApiSuppressionMode.STANDARD);

        ApiIssue updated =
                issue.toBuilder()
                        .setDefaultSeverity(ApiSeverity.WARNING)
                        .setSummary("Updated column summary")
                        .setSuppression(ApiSuppressionMode.BASELINE_AND_CLI)
                        .build();
        assertThat(updated.getDefaultSeverity()).isSameInstanceAs(ApiSeverity.WARNING);
        assertThat(updated.getSummary()).isEqualTo("Updated column summary");
        assertThat(updated.getSuppression()).isSameInstanceAs(ApiSuppressionMode.BASELINE_AND_CLI);
        assertThat(updated).isNotEqualTo(issue);

        assertThat(ApiSeverity.HIDDEN.getName()).isEqualTo("hidden");
        assertThat(ApiSeverity.INFO.getName()).isEqualTo("info");
        assertThat(ApiSeverity.WARNING.getName()).isEqualTo("warning");
        assertThat(ApiSeverity.WARNING_ERROR_WHEN_NEW.getName())
                .isEqualTo("warning-error-when-new");
        assertThat(ApiSeverity.ERROR.getName()).isEqualTo("error");

        assertThat(ApiIssueCategory.UNKNOWN.getId()).isEqualTo("Unknown");
        assertThat(ApiIssueCategory.UNKNOWN.getDescription()).isEqualTo("Default");

        assertThat(ApiSuppressionMode.STANDARD.getName()).isEqualTo("standard");
        assertThat(ApiSuppressionMode.BASELINE_AND_CLI.getName()).isEqualTo("baseline-and-cli");
    }

    @Test
    public void testApiIssueSetAndProviderFromJava() {
        JavaPluginIssues issueSet = new JavaPluginIssues();
        assertThat(issueSet.getIssues()).containsExactly(issueSet.MISSING_COLUMN);
        assertThat(issueSet.getDocUrlTemplate())
                .isEqualTo("https://example.com/docs/issues/{issue}.md");

        ApiIssueProvider defaultTemplateProvider =
                new ApiIssueProvider() {
                    @Override
                    public List<ApiIssue> getIssues() {
                        return Collections.singletonList(issueSet.MISSING_COLUMN);
                    }
                };
        assertThat(defaultTemplateProvider.getDocUrlTemplate()).isNull();
        assertThat(defaultTemplateProvider.getIssues()).containsExactly(issueSet.MISSING_COLUMN);
    }

    private static final class JavaPluginIssues extends ApiIssueSet {
        final ApiIssue MISSING_COLUMN =
                register(
                        ApiIssue.builder(
                                        "JavaMissingColumn",
                                        ApiSeverity.WARNING,
                                        "Column annotation references a missing column")
                                .setCategory(ApiIssueCategory.DOCUMENTATION)
                                .build());

        @Override
        public String getDocUrlTemplate() {
            return "https://example.com/docs/issues/{issue}.md";
        }
    }
}
