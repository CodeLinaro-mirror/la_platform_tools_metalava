/*
 * Copyright (C) 2018 The Android Open Source Project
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

import com.android.tools.metalava.CREATE_ARCHIVE_TASK
import com.android.tools.metalava.VERIFY_PUBLISHED_ARTIFACTS_TASK
import com.android.tools.metalava.apitracking.CHECK_API_TASK
import com.android.tools.metalava.buildinfo.CREATE_BUILD_INFO_TASK
import com.android.tools.metalava.buildinfo.CreateAggregateLibraryBuildInfoFileTask.Companion.CREATE_AGGREGATE_BUILD_INFO_FILES_TASK
import com.android.tools.metalava.buildinfo.setUpAggregateBuildInfoFileTask
import com.android.tools.metalava.setUpVerifyPublishedArtifactsTask

plugins { id("metalava-api-tracking") }

defaultTasks =
    mutableListOf(
        "buildSrc:test",
        "buildSrc:validatePlugins",
        "installDist",
        "test",
        "publish",
        CREATE_ARCHIVE_TASK,
        CREATE_BUILD_INFO_TASK,
        CREATE_AGGREGATE_BUILD_INFO_FILES_TASK,
        VERIFY_PUBLISHED_ARTIFACTS_TASK,
        "lint",
        "ktCheck",
        CHECK_API_TASK,
    )

metalavaApiTracking {
    surface("metalava-api") {
        apiVersion.set("1.0")
        sourceProjects.addAll(":metalava-model", ":metalava-model-text", ":metalava-reporter")
        apiFileName.set("metalava-api.txt")
        apiLintEnabled.set(false)
        checkCompatibility.set(true)

        // Transitional @MetalavaApi interfaces in :metalava-model implement internal mixin
        // interfaces (such as Reportable, SelectableItem, and QualifiedNameScope) that are
        // intentionally excluded from api-surfaces/metalava-api.txt.
        hiddenIssues.add("HiddenSuperclass")
    }
}

setUpAggregateBuildInfoFileTask()

setUpVerifyPublishedArtifactsTask()
