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
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.UntrackedTask

/**
 * Freezes a checked-in API signature file into an immutable released snapshot under
 * [releasedApiDir] and removes any temporary [compatBaselineFile] once absorbed.
 */
@UntrackedTask(because = "Creates immutable finalized API snapshots in the source tree")
abstract class FinalizeApiTask : DefaultTask() {

    /** Checked-in API signature file to copy into [releasedApiDir]. */
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val checkedInApiFile: RegularFileProperty

    /** Directory holding finalized snapshots (for example, `api-surfaces/released/`). */
    @get:Internal abstract val releasedApiDir: DirectoryProperty

    /** Target semantic API version to finalize (overridable via `-PapiVersion=<ver>`). */
    @get:Input abstract val apiVersion: Property<String>

    /** Optional compatibility baseline file deleted after the new snapshot is written. */
    @get:Internal abstract val compatBaselineFile: RegularFileProperty

    /** Validates immutability and monotonicity, writes the snapshot, and clears compat baseline. */
    @TaskAction
    fun finalizeApi() {
        val versionStr = apiVersion.get()
        val releasedDir = releasedApiDir.get().asFile
        try {
            ApiVersionSelector.validateForFinalization(releasedDir, versionStr)
        } catch (e: IllegalArgumentException) {
            throw GradleException(e.message ?: "Invalid API version '$versionStr'.", e)
        } catch (e: IllegalStateException) {
            throw GradleException(
                e.message ?: "Failed to inspect released API directory '${releasedDir.path}'.",
                e,
            )
        }

        val sourceApiFile = checkedInApiFile.get().asFile
        if (!sourceApiFile.isFile || sourceApiFile.length() == 0L) {
            throw GradleException(
                "Cannot finalize empty or missing checked-in API file " +
                    "'${sourceApiFile.absolutePath}'."
            )
        }

        releasedDir.mkdirs()
        val finalizedFile = releasedDir.resolve("$versionStr.txt")
        sourceApiFile.copyTo(finalizedFile, overwrite = false)

        val baseline = compatBaselineFile.orNull?.asFile
        if (baseline != null && baseline.isFile) {
            if (!baseline.delete()) {
                throw GradleException(
                    "Failed to delete absorbed compatibility baseline '${baseline.absolutePath}'."
                )
            }
            logger.lifecycle("Removed absorbed compatibility baseline: ${baseline.absolutePath}")
        }

        logger.lifecycle(
            "Finalized API snapshot '${finalizedFile.absolutePath}'. " +
                "Remember to bump apiVersion in build.gradle.kts before making further API changes."
        )
    }
}
