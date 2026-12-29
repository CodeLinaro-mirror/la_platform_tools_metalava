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

package com.android.tools.metalava.plugin

/**
 * Declarative allowlist of host packages and classes visible through
 * `PluginApiFilteringClassLoader`.
 *
 * Package filtering enforces API-surface and dependency isolation; it is NOT a security sandbox.
 * Loaded plugin bytecode executes with full JVM privileges.
 */
class PluginApiPolicy(
    exactPackages: Set<String> = emptySet(),
    packagePrefixes: Set<String> = emptySet(),
    exactClasses: Set<String> = emptySet(),
) {
    /** Exact package names exposed without their subpackages (e.g. `"com.example.api"`). */
    val exactPackages: Set<String> = java.util.Set.copyOf(exactPackages)

    /** Package prefixes exposed with all subpackages; every entry must end with `'.'`. */
    val packagePrefixes: Set<String> = java.util.Set.copyOf(packagePrefixes)

    /** Specific fully qualified binary class names exposed from the host loader. */
    val exactClasses: Set<String> = java.util.Set.copyOf(exactClasses)

    init {
        for (pkg in this.exactPackages) {
            require(
                pkg.isNotEmpty() &&
                    !pkg.startsWith(".") &&
                    !pkg.endsWith(".") &&
                    !pkg.contains("..") &&
                    pkg.none(Char::isWhitespace)
            ) {
                "exactPackages entry must be a non-empty package name without leading/trailing " +
                    "'.' or whitespace: '$pkg'"
            }
        }
        for (prefix in this.packagePrefixes) {
            require(
                prefix.length > 1 &&
                    !prefix.startsWith(".") &&
                    prefix.endsWith(".") &&
                    !prefix.contains("..") &&
                    prefix.none(Char::isWhitespace)
            ) {
                "packagePrefixes entry must be a non-empty package prefix ending with '.' and " +
                    "without whitespace: '$prefix'"
            }
        }
        for (className in this.exactClasses) {
            require(
                className.isNotEmpty() &&
                    !className.startsWith(".") &&
                    !className.endsWith(".") &&
                    !className.contains("..") &&
                    className.none(Char::isWhitespace)
            ) {
                "exactClasses entry must be a non-empty binary class name without " +
                    "leading/trailing '.' or whitespace: '$className'"
            }
        }
    }

    /** Returns `true` if the host class with JVM [binaryName] is exposed by this policy. */
    fun isAllowedHostClass(binaryName: String): Boolean {
        if (binaryName in exactClasses) return true
        val pkg = binaryName.substringBeforeLast('.', missingDelimiterValue = "")
        if (pkg in exactPackages) return true
        return packagePrefixes.any { binaryName.startsWith(it) }
    }

    companion object {
        /** Standard Kotlin/JetBrains runtime prefixes shared across Metalava plugin SPIs. */
        val KOTLIN_RUNTIME_PREFIXES: Set<String> =
            java.util.Set.of("kotlin.", "org.jetbrains.annotations.")
    }
}
