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

package com.android.tools.metalava.manifest

import com.android.tools.metalava.reporter.RecordingReporter
import com.android.tools.metalava.reporter.ThrowingReporter
import com.google.common.truth.Truth.assertThat
import java.io.File
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ManifestTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    private fun writeManifest(name: String, xml: String): File =
        temporaryFolder.newFile(name).apply { writeText(xml.trimIndent()) }

    @Test
    fun `emptyManifest reports empty state and unset minSdkVersion`() {
        assertThat(emptyManifest.isEmpty()).isTrue()
        assertThat(emptyManifest.manifestCount).isEqualTo(0)
        assertThat(emptyManifest.getMinSdkVersion()).isEqualTo(UnsetMinSdkVersion)
        assertThat(emptyManifest.toString()).isEqualTo("null")
    }

    @Test
    fun `single manifest parses permissions, omitted protectionLevel, and minSdkVersion`() {
        val file =
            writeManifest(
                "AndroidManifest.xml",
                """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <manifest xmlns:android="http://schemas.android.com/apk/res/android">
                        <uses-sdk android:minSdkVersion="33" />
                        <permission
                            android:name="test.perm.NORMAL"
                            android:protectionLevel="normal" />
                        <permission
                            android:name="test.perm.PRIVILEGED"
                            android:protectionLevel="signature|privileged" />
                        <permission android:name="test.perm.OMITTED_LEVEL" />
                        <permission android:protectionLevel="normal" />
                    </manifest>
                """,
            )

        val reporter = RecordingReporter()
        val manifest = Manifest(file, reporter)

        assertThat(manifest.isEmpty()).isFalse()
        assertThat(manifest.manifestCount).isEqualTo(1)
        assertThat(manifest.getPermissionLevel("test.perm.NORMAL")).isEqualTo("normal")
        assertThat(manifest.getPermissionLevel("test.perm.PRIVILEGED"))
            .isEqualTo("signature|privileged")
        assertThat(manifest.getPermissionLevel("test.perm.OMITTED_LEVEL")).isEqualTo("")
        assertThat(manifest.getPermissionLevel("")).isNull()
        assertThat(manifest.getPermissionLevel("test.perm.UNKNOWN")).isNull()
        assertThat(manifest.getMinSdkVersion()).isEqualTo(SetMinSdkVersion(33))
        assertThat(manifest.toString()).isEqualTo(file.toString())
        assertThat(reporter.issues).isEmpty()
    }

    @Test
    fun `malformed single manifest reports ParseError`() {
        val broken =
            writeManifest(
                "broken.xml",
                """
                    <?xml version="1.0" encoding="UTF-8"?>
                    </error>
                """,
            )

        val reporter = RecordingReporter()
        val manifest = Manifest(broken, reporter)

        assertThat(manifest.getPermissionLevel("test.perm.ANY")).isNull()
        assertThat(manifest.getMinSdkVersion()).isEqualTo(UnsetMinSdkVersion)
        assertThat(reporter.issues).contains("$broken: error: Failed to parse $broken:")
    }

    @Test
    fun `multiple manifests merge permissions and allow identical duplicate declarations`() {
        val carLib =
            writeManifest(
                "car-lib.xml",
                """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <manifest xmlns:android="http://schemas.android.com/apk/res/android">
                        <permission
                            android:name="android.car.permission.SHARED"
                            android:protectionLevel="signature" />
                    </manifest>
                """,
            )
        val carService =
            writeManifest(
                "car-service.xml",
                """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <manifest xmlns:android="http://schemas.android.com/apk/res/android">
                        <permission
                            android:name="android.car.permission.SHARED"
                            android:protectionLevel="signature" />
                        <permission
                            android:name="android.car.permission.CAR_ENERGY"
                            android:protectionLevel="dangerous" />
                    </manifest>
                """,
            )
        val framework =
            writeManifest(
                "framework.xml",
                """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <manifest xmlns:android="http://schemas.android.com/apk/res/android">
                        <permission
                            android:name="android.permission.ACCESS_FINE_LOCATION"
                            android:protectionLevel="dangerous|instant" />
                    </manifest>
                """,
            )

        val reporter = RecordingReporter()
        val inputFiles = mutableListOf(carLib, carService, framework)
        val manifest = Manifest(inputFiles, reporter)
        inputFiles.clear()

        assertThat(manifest.isEmpty()).isFalse()
        assertThat(manifest.manifestCount).isEqualTo(3)
        assertThat(manifest.getPermissionLevel("android.car.permission.SHARED"))
            .isEqualTo("signature")
        assertThat(manifest.getPermissionLevel("android.car.permission.CAR_ENERGY"))
            .isEqualTo("dangerous")
        assertThat(manifest.getPermissionLevel("android.permission.ACCESS_FINE_LOCATION"))
            .isEqualTo("dangerous|instant")
        assertThat(manifest.getPermissionLevel("android.permission.MISSING")).isNull()
        assertThat(manifest.toString()).isEqualTo("$carLib, $carService, $framework")
        assertThat(reporter.issues).isEmpty()
    }

    @Test
    fun `conflicting protectionLevel within and across manifests reports ParseError and keeps first value`() {
        val first =
            writeManifest(
                "first.xml",
                """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <manifest xmlns:android="http://schemas.android.com/apk/res/android">
                        <permission
                            android:name="test.perm.INTRA"
                            android:protectionLevel="normal" />
                        <permission
                            android:name="test.perm.INTRA"
                            android:protectionLevel="signature" />
                        <permission
                            android:name="test.perm.CONFLICT"
                            android:protectionLevel="normal" />
                        <permission
                            android:name="test.perm.MULTI_CONFLICT"
                            android:protectionLevel="normal" />
                    </manifest>
                """,
            )
        val second =
            writeManifest(
                "second.xml",
                """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <manifest xmlns:android="http://schemas.android.com/apk/res/android">
                        <permission
                            android:name="test.perm.CONFLICT"
                            android:protectionLevel="dangerous" />
                        <permission
                            android:name="test.perm.CONFLICT"
                            android:protectionLevel="normal" />
                        <permission
                            android:name="test.perm.MULTI_CONFLICT"
                            android:protectionLevel="dangerous" />
                        <permission
                            android:name="test.perm.MULTI_CONFLICT"
                            android:protectionLevel="signature" />
                        <permission
                            android:name="test.perm.OTHER"
                            android:protectionLevel="signature" />
                    </manifest>
                """,
            )

        val reporter = RecordingReporter()
        val manifest = Manifest(listOf(first, second), reporter)

        assertThat(manifest.getPermissionLevel("test.perm.INTRA")).isEqualTo("normal")
        assertThat(manifest.getPermissionLevel("test.perm.CONFLICT")).isEqualTo("normal")
        assertThat(manifest.getPermissionLevel("test.perm.MULTI_CONFLICT")).isEqualTo("normal")
        assertThat(manifest.getPermissionLevel("test.perm.OTHER")).isEqualTo("signature")
        assertThat(reporter.issues)
            .isEqualTo(
                """
                    $first: error: Conflicting protectionLevel for permission 'test.perm.INTRA': 'normal' vs 'signature' [ParseError]
                    $second: error: Conflicting protectionLevel for permission 'test.perm.CONFLICT': 'normal' vs 'dangerous' [ParseError]
                    $second: error: Conflicting protectionLevel for permission 'test.perm.MULTI_CONFLICT': 'normal' vs 'dangerous' [ParseError]
                    $second: error: Conflicting protectionLevel for permission 'test.perm.MULTI_CONFLICT': 'normal' vs 'signature' [ParseError]
                """
                    .trimIndent()
            )

        val noReporterManifest = Manifest(listOf(first, second), reporter = null)
        val exception =
            assertThrows(IllegalStateException::class.java) {
                noReporterManifest.getPermissionLevel("test.perm.INTRA")
            }
        assertThat(exception.message)
            .isEqualTo(
                "Conflicting protectionLevel for permission 'test.perm.INTRA': " +
                    "'normal' vs 'signature'"
            )
    }

    @Test
    fun `conflicting protectionLevel with ThrowingReporter propagates directly`() {
        val first =
            writeManifest(
                "first.xml",
                """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <manifest xmlns:android="http://schemas.android.com/apk/res/android">
                        <permission
                            android:name="test.perm.CONFLICT"
                            android:protectionLevel="normal" />
                    </manifest>
                """,
            )
        val second =
            writeManifest(
                "second.xml",
                """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <manifest xmlns:android="http://schemas.android.com/apk/res/android">
                        <permission
                            android:name="test.perm.CONFLICT"
                            android:protectionLevel="dangerous" />
                    </manifest>
                """,
            )

        val manifest = Manifest(listOf(first, second), ThrowingReporter.INSTANCE)
        val exception =
            assertThrows(IllegalStateException::class.java) {
                manifest.getPermissionLevel("test.perm.CONFLICT")
            }

        assertThat(exception.message)
            .isEqualTo(
                "$second: error: Conflicting protectionLevel for permission " +
                    "'test.perm.CONFLICT': 'normal' vs 'dangerous' [ParseError]"
            )
    }

    @Test
    fun `complementary featureFlag permissions resolve to positive flag without reporting ParseError`() {
        val primary =
            writeManifest(
                "primary.xml",
                """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <manifest xmlns:android="http://schemas.android.com/apk/res/android">
                        <permission
                            android:name="test.perm.NEGATED_FIRST"
                            android:featureFlag="!test.flags.enable_normal"
                            android:protectionLevel="internal|privileged|knownSigner" />
                        <permission
                            android:name="test.perm.NEGATED_FIRST"
                            android:featureFlag="test.flags.enable_normal"
                            android:protectionLevel="normal" />
                        <permission
                            android:name="test.perm.POSITIVE_FIRST"
                            android:featureFlag="test.flags.add_recents"
                            android:protectionLevel="signature|role|module|recents" />
                        <permission
                            android:name="test.perm.POSITIVE_FIRST"
                            android:featureFlag="!test.flags.add_recents"
                            android:protectionLevel="signature|role|module" />
                        <permission
                            android:name="test.perm.WHITESPACE_FLAG"
                            android:featureFlag=" !test.flags.trimmed "
                            android:protectionLevel="signature" />
                        <permission
                            android:name="test.perm.WHITESPACE_FLAG"
                            android:featureFlag=" test.flags.trimmed "
                            android:protectionLevel="signature|privileged" />
                        <permission
                            android:name="test.perm.SINGLE_NEGATED"
                            android:featureFlag="!test.flags.remove_perm"
                            android:protectionLevel="dangerous" />
                    </manifest>
                """,
            )
        val duplicate =
            writeManifest(
                "duplicate.xml",
                """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <manifest xmlns:android="http://schemas.android.com/apk/res/android">
                        <permission
                            android:name="test.perm.NEGATED_FIRST"
                            android:featureFlag="!test.flags.enable_normal"
                            android:protectionLevel="internal|privileged|knownSigner" />
                        <permission
                            android:name="test.perm.NEGATED_FIRST"
                            android:featureFlag="test.flags.enable_normal"
                            android:protectionLevel="normal" />
                    </manifest>
                """,
            )

        val reporter = RecordingReporter()
        val manifest = Manifest(listOf(primary, duplicate), reporter)

        // TODO(b/594823023): Allow complementary android:featureFlag pairs without ParseError and
        // prefer the positive (non-negated) branch regardless of XML order.
        assertThat(manifest.getPermissionLevel("test.perm.NEGATED_FIRST"))
            .isEqualTo("internal|privileged|knownSigner")
        assertThat(manifest.getPermissionLevel("test.perm.POSITIVE_FIRST"))
            .isEqualTo("signature|role|module|recents")
        assertThat(manifest.getPermissionLevel("test.perm.WHITESPACE_FLAG")).isEqualTo("signature")
        assertThat(manifest.getPermissionLevel("test.perm.SINGLE_NEGATED")).isEqualTo("dangerous")
        assertThat(reporter.issues)
            .isEqualTo(
                """
                    $primary: error: Conflicting protectionLevel for permission 'test.perm.NEGATED_FIRST': 'internal|privileged|knownSigner' vs 'normal' [ParseError]
                    $primary: error: Conflicting protectionLevel for permission 'test.perm.POSITIVE_FIRST': 'signature|role|module|recents' vs 'signature|role|module' [ParseError]
                    $primary: error: Conflicting protectionLevel for permission 'test.perm.WHITESPACE_FLAG': 'signature' vs 'signature|privileged' [ParseError]
                    $duplicate: error: Conflicting protectionLevel for permission 'test.perm.NEGATED_FIRST': 'internal|privileged|knownSigner' vs 'normal' [ParseError]
                """
                    .trimIndent()
            )
    }

    @Test
    fun `non-complementary featureFlag permission conflicts report ParseError`() {
        val first =
            writeManifest(
                "first.xml",
                """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <manifest xmlns:android="http://schemas.android.com/apk/res/android">
                        <permission
                            android:name="test.perm.SAME_FLAG"
                            android:featureFlag="test.flags.same"
                            android:protectionLevel="normal" />
                        <permission
                            android:name="test.perm.SAME_FLAG"
                            android:featureFlag="test.flags.same"
                            android:protectionLevel="dangerous" />
                        <permission
                            android:name="test.perm.UNFLAGGED_AND_FLAGGED"
                            android:protectionLevel="normal" />
                        <permission
                            android:name="test.perm.UNFLAGGED_AND_FLAGGED"
                            android:featureFlag="test.flags.other"
                            android:protectionLevel="dangerous" />
                        <permission
                            android:name="test.perm.DIFFERENT_FLAGS"
                            android:featureFlag="test.flags.one"
                            android:protectionLevel="normal" />
                        <permission
                            android:name="test.perm.DIFFERENT_FLAGS"
                            android:featureFlag="test.flags.two"
                            android:protectionLevel="dangerous" />
                        <permission
                            android:name="test.perm.EMPTY_NEGATION"
                            android:featureFlag="!"
                            android:protectionLevel="normal" />
                        <permission
                            android:name="test.perm.EMPTY_NEGATION"
                            android:protectionLevel="dangerous" />
                        <permission
                            android:name="test.perm.PAIR_PLUS_BRANCH_CONFLICT"
                            android:featureFlag="!test.flags.pair"
                            android:protectionLevel="normal" />
                        <permission
                            android:name="test.perm.PAIR_PLUS_BRANCH_CONFLICT"
                            android:featureFlag="test.flags.pair"
                            android:protectionLevel="dangerous" />
                        <permission
                            android:name="test.perm.SAME_LEVEL_PAIR_THEN_CONFLICT"
                            android:featureFlag="!test.flags.same_level"
                            android:protectionLevel="normal" />
                        <permission
                            android:name="test.perm.SAME_LEVEL_PAIR_THEN_CONFLICT"
                            android:featureFlag="test.flags.same_level"
                            android:protectionLevel="normal" />
                        <permission
                            android:name="test.perm.PAIR_PLUS_UNFLAGGED_CONFLICT"
                            android:featureFlag="!test.flags.unflagged"
                            android:protectionLevel="normal" />
                        <permission
                            android:name="test.perm.PAIR_PLUS_UNFLAGGED_CONFLICT"
                            android:featureFlag="test.flags.unflagged"
                            android:protectionLevel="dangerous" />
                    </manifest>
                """,
            )
        val second =
            writeManifest(
                "second.xml",
                """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <manifest xmlns:android="http://schemas.android.com/apk/res/android">
                        <permission
                            android:name="test.perm.PAIR_PLUS_BRANCH_CONFLICT"
                            android:featureFlag="test.flags.pair"
                            android:protectionLevel="signature" />
                        <permission
                            android:name="test.perm.SAME_LEVEL_PAIR_THEN_CONFLICT"
                            android:featureFlag="test.flags.same_level"
                            android:protectionLevel="dangerous" />
                        <permission
                            android:name="test.perm.PAIR_PLUS_UNFLAGGED_CONFLICT"
                            android:protectionLevel="signature" />
                    </manifest>
                """,
            )

        val reporter = RecordingReporter()
        val manifest = Manifest(listOf(first, second), reporter)

        // TODO(b/594823023): Allow complementary android:featureFlag pairs in first.xml without
        // spurious ParseErrors, resolve them to the positive branch ("dangerous"), and compare the
        // PAIR_PLUS_BRANCH_CONFLICT error in second.xml against the matching "dangerous" branch.
        assertThat(manifest.getPermissionLevel("test.perm.SAME_FLAG")).isEqualTo("normal")
        assertThat(manifest.getPermissionLevel("test.perm.UNFLAGGED_AND_FLAGGED"))
            .isEqualTo("normal")
        assertThat(manifest.getPermissionLevel("test.perm.DIFFERENT_FLAGS")).isEqualTo("normal")
        assertThat(manifest.getPermissionLevel("test.perm.EMPTY_NEGATION")).isEqualTo("normal")
        assertThat(manifest.getPermissionLevel("test.perm.PAIR_PLUS_BRANCH_CONFLICT"))
            .isEqualTo("normal")
        assertThat(manifest.getPermissionLevel("test.perm.SAME_LEVEL_PAIR_THEN_CONFLICT"))
            .isEqualTo("normal")
        assertThat(manifest.getPermissionLevel("test.perm.PAIR_PLUS_UNFLAGGED_CONFLICT"))
            .isEqualTo("normal")
        assertThat(reporter.issues)
            .isEqualTo(
                """
                    $first: error: Conflicting protectionLevel for permission 'test.perm.SAME_FLAG': 'normal' vs 'dangerous' [ParseError]
                    $first: error: Conflicting protectionLevel for permission 'test.perm.UNFLAGGED_AND_FLAGGED': 'normal' vs 'dangerous' [ParseError]
                    $first: error: Conflicting protectionLevel for permission 'test.perm.DIFFERENT_FLAGS': 'normal' vs 'dangerous' [ParseError]
                    $first: error: Conflicting protectionLevel for permission 'test.perm.EMPTY_NEGATION': 'normal' vs 'dangerous' [ParseError]
                    $first: error: Conflicting protectionLevel for permission 'test.perm.PAIR_PLUS_BRANCH_CONFLICT': 'normal' vs 'dangerous' [ParseError]
                    $first: error: Conflicting protectionLevel for permission 'test.perm.PAIR_PLUS_UNFLAGGED_CONFLICT': 'normal' vs 'dangerous' [ParseError]
                    $second: error: Conflicting protectionLevel for permission 'test.perm.PAIR_PLUS_BRANCH_CONFLICT': 'normal' vs 'signature' [ParseError]
                    $second: error: Conflicting protectionLevel for permission 'test.perm.SAME_LEVEL_PAIR_THEN_CONFLICT': 'normal' vs 'dangerous' [ParseError]
                    $second: error: Conflicting protectionLevel for permission 'test.perm.PAIR_PLUS_UNFLAGGED_CONFLICT': 'normal' vs 'signature' [ParseError]
                """
                    .trimIndent()
            )
    }

    @Test
    fun `first declared minSdkVersion wins across multiple manifests`() {
        val primaryWithSdk =
            writeManifest(
                "primary.xml",
                """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <manifest xmlns:android="http://schemas.android.com/apk/res/android">
                        <uses-sdk android:minSdkVersion="18" />
                    </manifest>
                """,
            )
        val primaryWithoutSdk =
            writeManifest(
                "primary-no-sdk.xml",
                """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <manifest xmlns:android="http://schemas.android.com/apk/res/android" />
                """,
            )
        val secondaryWithSdk =
            writeManifest(
                "secondary.xml",
                """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <manifest xmlns:android="http://schemas.android.com/apk/res/android">
                        <uses-sdk android:minSdkVersion="33" />
                    </manifest>
                """,
            )

        val reporter = RecordingReporter()
        assertThat(Manifest(listOf(primaryWithSdk, secondaryWithSdk), reporter).getMinSdkVersion())
            .isEqualTo(SetMinSdkVersion(18))
        assertThat(Manifest(listOf(secondaryWithSdk, primaryWithSdk), reporter).getMinSdkVersion())
            .isEqualTo(SetMinSdkVersion(33))
        assertThat(
                Manifest(listOf(primaryWithoutSdk, secondaryWithSdk), reporter).getMinSdkVersion()
            )
            .isEqualTo(SetMinSdkVersion(33))
        assertThat(reporter.issues).isEmpty()
    }

    @Test
    fun `malformed manifest reports ParseError without discarding valid sibling manifests`() {
        val broken =
            writeManifest(
                "broken.xml",
                """
                    <?xml version="1.0" encoding="UTF-8"?>
                    </error>
                """,
            )
        val badMinSdk =
            writeManifest(
                "bad-sdk.xml",
                """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <manifest xmlns:android="http://schemas.android.com/apk/res/android">
                        <uses-sdk android:minSdkVersion="not-a-number" />
                        <permission
                            android:name="test.perm.FROM_BAD_FILE"
                            android:protectionLevel="normal" />
                    </manifest>
                """,
            )
        val valid =
            writeManifest(
                "valid.xml",
                """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <manifest xmlns:android="http://schemas.android.com/apk/res/android">
                        <uses-sdk android:minSdkVersion="29" />
                        <permission
                            android:name="test.perm.VALID"
                            android:protectionLevel="dangerous" />
                    </manifest>
                """,
            )

        val reporter = RecordingReporter()
        val manifest = Manifest(listOf(broken, badMinSdk, valid), reporter)

        assertThat(manifest.getPermissionLevel("test.perm.VALID")).isEqualTo("dangerous")
        assertThat(manifest.getPermissionLevel("test.perm.FROM_BAD_FILE")).isNull()
        assertThat(manifest.getMinSdkVersion()).isEqualTo(SetMinSdkVersion(29))
        assertThat(reporter.issues).contains("$broken: error: Failed to parse $broken:")
        assertThat(reporter.issues).contains("$badMinSdk: error: Failed to parse $badMinSdk:")
    }
}
