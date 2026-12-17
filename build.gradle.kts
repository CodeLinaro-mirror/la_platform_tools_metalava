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

setUpAggregateBuildInfoFileTask()

setUpVerifyPublishedArtifactsTask(
    expectedHelpIssues =
        listOf(
            "SignatureFileError",
            "TypeParseError",
            "InvalidJavadoc",
            "RemovedClass",
            "ArrayReturn",
            "ParseError",
            "HiddenSuperclass",
            "Todo",
            "ForbiddenTag",
            "DocPluginError",
            "AnnotationExtraction",
            "MultipleFlagging",
            "InconsistentApiHistory",
        ),
    expectedHelpIssueDetails =
        mapOf(
            "IoError" to "filesystem I/O error",
            "SignatureFileError" to "kotlin-style-nulls=yes",
            "InvalidFlagNesting" to "FLAG_DISABLED_OUTER",
            "HiddenDocReference" to "INTERNAL_MODE",
            "RemovedClass" to "NoClassDefFoundError",
            "MissingNullability" to "formatName(@NonNull String firstName)",
        ),
)
