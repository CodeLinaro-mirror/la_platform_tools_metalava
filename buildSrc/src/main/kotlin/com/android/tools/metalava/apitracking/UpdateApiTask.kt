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
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.api.tasks.UntrackedTask

/** Copies a generated API signature file over its checked-in source tree counterpart. */
@UntrackedTask(because = "Updates checked-in API signature files in the workspace")
abstract class UpdateApiTask : DefaultTask() {

    /** Freshly generated API signature file produced by [GenerateApiTask]. */
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val generatedApiFile: RegularFileProperty

    /** Destination checked-in API signature file in the source tree. */
    @get:Internal abstract val checkedInApiFile: RegularFileProperty

    /** Copies [generatedApiFile] over [checkedInApiFile]. */
    @TaskAction
    fun update() {
        val target = checkedInApiFile.get().asFile
        target.parentFile.mkdirs()
        generatedApiFile.get().asFile.copyTo(target, overwrite = true)
        logger.lifecycle("Updated checked-in API file: ${target.absolutePath}")
    }
}
