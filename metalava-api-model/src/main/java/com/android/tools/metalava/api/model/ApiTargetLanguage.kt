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

package com.android.tools.metalava.api.model

/**
 * Target language or runtime representation from which an API declaration can be referenced.
 *
 * Uses an extensible constant class rather than an `enum class` so future targets remain binary-
 * and source-compatible across Kotlin `when` expressions and Java `switch` statements.
 */
class ApiTargetLanguage
private constructor(
    /** Lowercase canonical identifier matching Metalava's target-language name. */
    val name: String,
) {
    override fun toString(): String = name

    companion object {
        /** Declarations referenceable from Kotlin source code. */
        @JvmField val KOTLIN: ApiTargetLanguage = ApiTargetLanguage("kotlin")

        /** Declarations referenceable from Java source code. */
        @JvmField val JAVA: ApiTargetLanguage = ApiTargetLanguage("java")

        /** Declarations referenceable from compiled JVM/DEX bytecode. */
        @JvmField val BYTECODE: ApiTargetLanguage = ApiTargetLanguage("bytecode")
    }
}
