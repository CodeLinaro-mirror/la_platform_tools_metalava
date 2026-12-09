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
import com.google.common.truth.Truth.assertThat
import java.io.File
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
                    </manifest>
                """,
            )

        val reporter = RecordingReporter()
        val manifest = Manifest(file, reporter)

        assertThat(manifest.isEmpty()).isFalse()
        assertThat(manifest.getPermissionLevel("test.perm.NORMAL")).isEqualTo("normal")
        assertThat(manifest.getPermissionLevel("test.perm.PRIVILEGED"))
            .isEqualTo("signature|privileged")
        assertThat(manifest.getPermissionLevel("test.perm.OMITTED_LEVEL")).isEqualTo("")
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
}
