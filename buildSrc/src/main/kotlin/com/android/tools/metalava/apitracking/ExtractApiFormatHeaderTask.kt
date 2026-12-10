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

package com.android.tools.metalava.apitracking

import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault
import org.gradle.work.NormalizeLineEndings

/**
 * Extracts only the leading Metalava signature format header (`// Signature format: ...` plus any
 * `// - <property>=<value>` lines) from an optional checked-in API file.
 *
 * Feeding this compact header file into [GenerateApiTask] instead of the full checked-in signature
 * file ensures that routine `./gradlew updateApi` runs do not invalidate `generate*Api` on
 * subsequent runs when the signature format header has not changed.
 */
@DisableCachingByDefault(because = "Local header extraction is faster than build cache pack/unpack")
abstract class ExtractApiFormatHeaderTask : DefaultTask() {

    /** Optional checked-in API signature file (empty or non-existent before initial generation). */
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    @get:NormalizeLineEndings
    abstract val checkedInApiFiles: ConfigurableFileCollection

    /** Extracted format header file (empty if the checked-in file is absent or blank). */
    @get:OutputFile abstract val formatHeaderFile: RegularFileProperty

    /** Extracts the leading format header from [checkedInApiFiles] into [formatHeaderFile]. */
    @TaskAction
    fun extract() {
        val outputFile = formatHeaderFile.get().asFile
        outputFile.parentFile.mkdirs()

        val checkedIn = checkedInApiFiles.singleOptionalFile("checkedInApiFiles")
        val header =
            if (checkedIn == null) {
                ""
            } else {
                checkedIn.bufferedReader(Charsets.UTF_8).useLines { extractHeader(it) }
            }
        outputFile.writeText(header, Charsets.UTF_8)
    }

    companion object {
        /** Leading prefix of a Metalava signature format header line. */
        private const val SIGNATURE_FORMAT_PREFIX = "// Signature format: "

        /** Leading prefix of a Metalava format property line within the header block. */
        private const val PROPERTY_LINE_PREFIX = "// - "

        /**
         * Extracts the header lines consumed by Metalava's `FileFormat.parseHeader` from [lines].
         *
         * Preserves the first non-blank line (including a leading newline if line 1 was blank) when
         * the file does not start with [SIGNATURE_FORMAT_PREFIX] so corrupted headers still fail
         * fast when passed to `--use-same-format-as`.
         */
        internal fun extractHeader(lines: Sequence<String>): String {
            val iterator = lines.iterator()
            if (!iterator.hasNext()) {
                return ""
            }
            val firstLine = iterator.next()
            if (firstLine.startsWith(SIGNATURE_FORMAT_PREFIX)) {
                val headerLines = mutableListOf(firstLine)
                while (iterator.hasNext()) {
                    val next = iterator.next()
                    if (next.startsWith(PROPERTY_LINE_PREFIX)) {
                        headerLines.add(next)
                    } else {
                        break
                    }
                }
                return headerLines.joinToString(separator = "\n", postfix = "\n")
            }
            if (firstLine.isNotBlank()) {
                return "$firstLine\n"
            }
            while (iterator.hasNext()) {
                val next = iterator.next()
                if (next.isNotBlank()) {
                    // Preserve a leading blank line so FileFormat.parseHeader still fails fast
                    // even when the first non-blank line starts with "// Signature format: ".
                    return "\n$next\n"
                }
            }
            return ""
        }
    }
}
