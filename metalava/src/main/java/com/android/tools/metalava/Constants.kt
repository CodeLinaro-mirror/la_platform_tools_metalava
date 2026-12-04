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

package com.android.tools.metalava

const val ORG_JETBRAINS_ANNOTATIONS_PREFIX = "org.jetbrains.annotations."
const val ORG_INTELLIJ_LANG_ANNOTATIONS_PREFIX = "org.intellij.lang.annotations."
const val ANDROID_SDK_CONSTANT = "android.annotation.SdkConstant"
const val ANDROIDX_REQUIRES_PERMISSION = "androidx.annotation.RequiresPermission"
const val ANDROIDX_REQUIRES_PERMISSION_READ = "androidx.annotation.RequiresPermission.Read"
const val ANDROIDX_REQUIRES_PERMISSION_WRITE = "androidx.annotation.RequiresPermission.Write"

const val ENV_VAR_METALAVA_PREPEND_ARGS = "METALAVA_PREPEND_ARGS"
const val ENV_VAR_METALAVA_APPEND_ARGS = "METALAVA_APPEND_ARGS"

const val JVM_DEFAULT_WITH_COMPATIBILITY = "kotlin.jvm.JvmDefaultWithCompatibility"

const val JAVA_LANG_ERROR = "java.lang.Error"
const val JAVA_LANG_RUNTIME_EXCEPTION = "java.lang.RuntimeException"

const val DOT_JAR = ".jar"
const val DOT_JAVA = ".java"
const val DOT_TXT = ".txt"
const val DOT_XML = ".xml"
const val DOT_ZIP = ".zip"

const val FN_FRAMEWORK_LIBRARY = "android.jar"

const val ATTR_NAME = "name"

/**
 * The `android.os.Build.VERSION_CODES.CUR_DEVELOPMENT` placeholder API level (`10000`) used by
 * Android and Metalava for unfinalized APIs targeting the next release.
 *
 * Used in:
 * - [com.android.tools.metalava.apilevels.GenerateApiHistoryConfig] as the fallback not-finalized
 *   SDK version for SDK extension history when neither `--api-version-for-sdk-extension` nor a
 *   current API version is supplied (b/454053322).
 * - [com.android.tools.metalava.doc.DocPluginRuntime] as the placeholder
 *   [com.android.tools.metalava.apilevels.ApiVersion] passed when resolving the display label for
 *   unfinalized APIs (matching the `"10000"` default documented on `DocLookupContext`).
 * - `@SdkExtensionApi` floor validation in [com.android.tools.metalava.lint.ApiLint] as the
 *   exclusive upper bound on valid major Android dessert SDK levels, rejecting
 *   `Build.VERSION_CODES.CUR_DEVELOPMENT` and `Build.VERSION_CODES_FULL.*` minor version
 *   constants.
 */
const val CUR_DEVELOPMENT_SDK = 10000
