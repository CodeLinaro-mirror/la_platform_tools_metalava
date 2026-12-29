/*
 * Copyright (C) 2023 The Android Open Source Project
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

import com.android.tools.metalava.ATTR_NAME
import com.android.tools.metalava.reporter.Reporter
import com.android.tools.metalava.xml.getFirstSubTagByName
import com.android.tools.metalava.xml.getNextTagByName
import com.android.tools.metalava.xml.parseDocument
import java.io.File

private const val ANDROID_URI = "http://schemas.android.com/apk/res/android"
private const val TAG_PERMISSION = "permission"
private const val TAG_USES_SDK = "uses-sdk"
private const val ATTR_MIN_SDK_VERSION = "minSdkVersion"
private const val ATTR_PROTECTION_LEVEL = "protectionLevel"
private const val ATTR_FEATURE_FLAG = "featureFlag"

/**
 * An empty manifest. This is safe to share as while it is not strictly immutable it only mutates
 * the object when lazily initializing [Manifest.info].
 */
val emptyManifest: Manifest by lazy { Manifest(emptyList(), null) }

/**
 * Parsed `android:featureFlag` attribute (`"pkg.flag"` or `"!pkg.flag"`), matching `aapt2`'s
 * `FeatureFlagsFilter` syntax.
 */
private data class FeatureFlag(val name: String, val negated: Boolean) {
    /** Returns `true` if [other] is the boolean negation of the same flag. */
    fun isComplementOf(other: FeatureFlag): Boolean = name == other.name && negated != other.negated

    companion object {
        /**
         * Parses [rawValue], returning `null` when absent, blank, or missing a flag name after `!`.
         */
        fun parse(rawValue: String): FeatureFlag? {
            val trimmed = rawValue.trim()
            if (trimmed.isEmpty()) return null
            val negated = trimmed.startsWith('!')
            val name = if (negated) trimmed.substring(1) else trimmed
            if (name.isEmpty()) return null
            return FeatureFlag(name = name, negated = negated)
        }
    }
}

/** A single `<permission>` declaration extracted from a manifest. */
private data class PermissionDeclaration(
    val protectionLevel: String,
    val featureFlag: FeatureFlag?,
) {
    /**
     * Returns `true` if this declaration can be active at the same time as [other] with a different
     * [protectionLevel].
     *
     * Declarations guarded by complementary `android:featureFlag` attributes (`flag` and `!flag`)
     * are mutually exclusive and never conflict.
     */
    fun conflictsWith(other: PermissionDeclaration): Boolean {
        if (protectionLevel == other.protectionLevel) return false
        val flag = featureFlag
        val otherFlag = other.featureFlag
        return flag == null || otherFlag == null || !flag.isComplementOf(otherFlag)
    }
}

private data class ManifestInfo(
    val permissions: Map<String, String>,
    val minSdkVersion: MinSdkVersion,
)

private val defaultInfo = ManifestInfo(emptyMap(), UnsetMinSdkVersion)

/**
 * Provides access to information from one or more `AndroidManifest.xml` files.
 *
 * When multiple manifests are supplied, permissions are merged in list order, the first declared
 * `<uses-sdk android:minSdkVersion>` wins, and malformed files fail atomically without discarding
 * valid sibling manifests. Identical duplicates and mutually exclusive `android:featureFlag` pairs
 * (`flag` and `!flag`, resolving to the non-negated branch) are allowed; other conflicting
 * `android:protectionLevel` values within or across manifests report [ManifestIssues.PARSE_ERROR]
 * and retain the first declared value.
 */
class Manifest(manifests: List<File>, private val reporter: Reporter?) {
    private val manifests: List<File> = manifests.toList()

    /** Creates a [Manifest] backed by an optional single [manifest] file. */
    constructor(manifest: File?, reporter: Reporter?) : this(listOfNotNull(manifest), reporter)

    private val info: ManifestInfo by lazy { readManifestInfo() }

    /** Number of `AndroidManifest.xml` files backing this [Manifest]. */
    val manifestCount: Int
        get() = manifests.size

    private fun readManifestInfo(): ManifestInfo {
        if (manifests.isEmpty()) {
            return defaultInfo
        }

        val declarationsByName = HashMap<String, MutableList<PermissionDeclaration>>(600)
        var minSdkVersion: MinSdkVersion = UnsetMinSdkVersion

        for (manifest in manifests) {
            val (doc, fileMinSdkVersion) =
                try {
                    val doc = parseDocument(manifest.readText(Charsets.UTF_8), true)

                    // Parse minSdkVersion before mutating shared state so a malformed attribute
                    // fails this file atomically without partially merging its permissions.
                    val fileMinSdkVersion: MinSdkVersion = run {
                        val usesSdk = getFirstSubTagByName(doc.documentElement, TAG_USES_SDK)
                        if (usesSdk == null) {
                            UnsetMinSdkVersion
                        } else {
                            val value = usesSdk.getAttributeNS(ANDROID_URI, ATTR_MIN_SDK_VERSION)
                            if (value.isEmpty()) UnsetMinSdkVersion
                            else SetMinSdkVersion(value.toInt())
                        }
                    }

                    doc to fileMinSdkVersion
                } catch (error: Throwable) {
                    reporter?.report(
                        ManifestIssues.PARSE_ERROR,
                        manifest,
                        "Failed to parse $manifest: ${error.message}",
                    ) ?: throw error
                    continue
                }

            // Merge permissions outside the parse try/catch so exceptions thrown by a throwing
            // Reporter (such as ThrowingReporter) propagate directly without being re-wrapped as a
            // parse failure.
            var current = getFirstSubTagByName(doc.documentElement, TAG_PERMISSION)
            while (current != null) {
                val permissionName = current.getAttributeNS(ANDROID_URI, ATTR_NAME)
                val protectionLevel = current.getAttributeNS(ANDROID_URI, ATTR_PROTECTION_LEVEL)
                val featureFlag =
                    FeatureFlag.parse(current.getAttributeNS(ANDROID_URI, ATTR_FEATURE_FLAG))
                if (permissionName.isNotEmpty()) {
                    val declaration = PermissionDeclaration(protectionLevel, featureFlag)
                    val existingDeclarations = declarationsByName[permissionName]
                    if (existingDeclarations == null) {
                        declarationsByName[permissionName] = mutableListOf(declaration)
                    } else {
                        val conflicting =
                            existingDeclarations.firstOrNull { it.conflictsWith(declaration) }
                        if (conflicting != null) {
                            reportConflictingProtectionLevel(
                                manifest,
                                permissionName,
                                conflicting.protectionLevel,
                                protectionLevel,
                            )
                        } else if (declaration !in existingDeclarations) {
                            existingDeclarations.add(declaration)
                        }
                    }
                }
                current = getNextTagByName(current, TAG_PERMISSION)
            }

            // Keep the first declared minSdkVersion so supplementary manifests do not override the
            // primary manifest's SDK level.
            if (minSdkVersion is UnsetMinSdkVersion && fileMinSdkVersion is SetMinSdkVersion) {
                minSdkVersion = fileMinSdkVersion
            }
        }

        val permissions = HashMap<String, String>(declarationsByName.size)
        for ((name, declarations) in declarationsByName) {
            // For complementary `android:featureFlag` pairs (`!flag` and `flag`), prefer the
            // positive (enabled-flag) declaration so resolution is independent of XML order and
            // reflects the forward-looking protection level.
            val resolved =
                declarations.firstOrNull { it.featureFlag?.negated != true } ?: declarations.first()
            permissions[name] = resolved.protectionLevel
        }

        return ManifestInfo(permissions, minSdkVersion)
    }

    /**
     * Reports a conflicting `android:protectionLevel` for [permissionName] discovered in
     * [manifest], throwing when no [reporter] is configured.
     */
    private fun reportConflictingProtectionLevel(
        manifest: File,
        permissionName: String,
        existingLevel: String,
        newLevel: String,
    ) {
        val message =
            "Conflicting protectionLevel for permission '$permissionName': " +
                "'$existingLevel' vs '$newLevel'"
        reporter?.report(ManifestIssues.PARSE_ERROR, manifest, message)
            ?: throw IllegalStateException(message)
    }

    /** Check whether the manifest is empty or not. */
    fun isEmpty(): Boolean {
        return manifests.isEmpty()
    }

    /**
     * Returns the permission level of the named permission, if specified in the manifest. This
     * method should only be called if the codebase has been configured with a manifest.
     */
    fun getPermissionLevel(name: String): String? {
        assert(manifests.isNotEmpty()) {
            "This method should only be called when a manifest has been configured on the codebase"
        }

        return info.permissions[name]
    }

    fun getMinSdkVersion(): MinSdkVersion {
        return info.minSdkVersion
    }

    override fun toString(): String {
        return when (manifests.size) {
            0 -> "null"
            1 -> manifests.single().toString()
            else -> manifests.joinToString(", ")
        }
    }
}

sealed class MinSdkVersion

data class SetMinSdkVersion(val value: Int) : MinSdkVersion()

object UnsetMinSdkVersion : MinSdkVersion()
