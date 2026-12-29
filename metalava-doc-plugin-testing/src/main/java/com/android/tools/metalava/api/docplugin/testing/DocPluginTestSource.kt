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

package com.android.tools.metalava.api.docplugin.testing

/** A Java or Kotlin source file supplied to [DocPluginTestFixture]. */
data class DocPluginTestSource(
    /** Relative path under the test source root, e.g. `"test/pkg/Foo.java"`. */
    val relativePath: String,
    /** Source file contents. */
    val content: String,
) {
    companion object {
        private val COMMENT_REGEX = Regex("""/\*[\s\S]*?\*/|//[^\n]*""")
        private val PACKAGE_REGEX = Regex("""(?m)^\s*package\s+([\w.]+)\s*;?""")
        private val JAVA_TOP_LEVEL_TYPE_REGEX =
            Regex(
                """(?m)^\s*(?:(?:(?!@interface\b)@[A-Za-z_][A-Za-z0-9_.]*(?:\([^)]*\))?|public|protected|private|abstract|static|final|sealed|non-sealed|strictfp)\s+)*(?:@interface|class|interface|enum|record)\s+([A-Za-z_][A-Za-z0-9_]*)"""
            )
        private val KOTLIN_TOP_LEVEL_TYPE_REGEX =
            Regex(
                """(?m)^\s*(?:(?:@[A-Za-z_][A-Za-z0-9_.]*(?:\([^)]*\))?|public|internal|private|open|abstract|sealed|data|value|enum|annotation|final|fun)\s+)*(?:class|interface|object)\s+([A-Za-z_][A-Za-z0-9_]*)"""
            )

        /** Creates a Java source file at [relativePath] with [content]. */
        @JvmStatic
        fun java(relativePath: String, content: String): DocPluginTestSource =
            DocPluginTestSource(relativePath, content.trimIndent())

        /**
         * Creates a Java source file, inferring its relative path from its `package` declaration
         * and first top-level type name.
         */
        @JvmStatic
        fun java(content: String): DocPluginTestSource {
            val trimmed = content.trimIndent()
            val withoutComments = COMMENT_REGEX.replace(trimmed, " ")
            val pkg = PACKAGE_REGEX.find(withoutComments)?.groupValues?.get(1).orEmpty()
            val typeName =
                JAVA_TOP_LEVEL_TYPE_REGEX.find(withoutComments)?.groupValues?.get(1)
                    ?: error("Could not infer Java top-level type name; specify relativePath.")
            val dir = pkg.replace('.', '/')
            val path = if (dir.isEmpty()) "$typeName.java" else "$dir/$typeName.java"
            return DocPluginTestSource(path, trimmed)
        }

        /** Creates a Kotlin source file at [relativePath] with [content]. */
        @JvmStatic
        fun kotlin(relativePath: String, content: String): DocPluginTestSource =
            DocPluginTestSource(relativePath, content.trimIndent())

        /**
         * Creates a Kotlin source file, inferring its relative path from its `package` declaration
         * and first top-level type name (or `Test.kt` for top-level declarations).
         */
        @JvmStatic
        fun kotlin(content: String): DocPluginTestSource {
            val trimmed = content.trimIndent()
            val withoutComments = COMMENT_REGEX.replace(trimmed, " ")
            val pkg = PACKAGE_REGEX.find(withoutComments)?.groupValues?.get(1).orEmpty()
            val typeName =
                KOTLIN_TOP_LEVEL_TYPE_REGEX.find(withoutComments)?.groupValues?.get(1) ?: "Test"
            val dir = pkg.replace('.', '/')
            val path = if (dir.isEmpty()) "$typeName.kt" else "$dir/$typeName.kt"
            return DocPluginTestSource(path, trimmed)
        }
    }
}
