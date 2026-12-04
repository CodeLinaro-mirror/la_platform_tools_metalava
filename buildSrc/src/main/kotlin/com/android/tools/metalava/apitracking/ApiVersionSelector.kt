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

import java.io.File
import java.nio.file.Files

/**
 * Parsed semantic API version supporting `<major>.<minor>[.<patch>][-(alpha|beta|rc)<N>]`.
 *
 * Ordering compares `(major, minor, patch)` numerically, with final releases (`stage == null`)
 * sorting higher than any prerelease stage (`alpha < beta < rc`), and numeric comparison of the
 * prerelease suffix (`alpha9 < alpha10`).
 */
data class ApiVersion(
    val major: Int,
    val minor: Int,
    val patch: Int,
    val stage: Stage?,
    val stageNum: Int?,
) : Comparable<ApiVersion> {

    init {
        require(major >= 0 && minor >= 0 && patch >= 0) {
            "API version components must be non-negative: $major.$minor.$patch"
        }
        require((stage == null) == (stageNum == null)) {
            "API version stage ($stage) and stageNum ($stageNum) must both be null or non-null."
        }
        require(stageNum == null || stageNum >= 0) {
            "API version prerelease number must be non-negative: $stageNum"
        }
    }

    /** Ordered prerelease stage identifiers (`ALPHA < BETA < RC`). */
    enum class Stage {
        ALPHA,
        BETA,
        RC,
    }

    override fun compareTo(other: ApiVersion): Int =
        compareValuesBy(
            this,
            other,
            { it.major },
            { it.minor },
            { it.patch },

            // Final releases (stage == null) sort higher than any prerelease stage.
            { it.stage?.ordinal ?: Int.MAX_VALUE },
            { it.stageNum ?: Int.MAX_VALUE },
        )

    companion object {
        /** Grammar for `<major>.<minor>[.<patch>][-(alpha|beta|rc)<N>]` version strings. */
        private val REGEX =
            Regex(
                """^(?<major>\d+)\.(?<minor>\d+)(?:\.(?<patch>\d+))?(?:-(?<stage>alpha|beta|rc)(?<num>\d+))?$"""
            )

        /**
         * Parses [raw] into an [ApiVersion], throwing [IllegalArgumentException] if it does not
         * match `<major>.<minor>[.<patch>][-(alpha|beta|rc)<N>]` or overflows `Int`.
         */
        fun parse(raw: String): ApiVersion {
            val match = REGEX.matchEntire(raw) ?: invalidVersion(raw)
            val major = match.groups["major"]!!.value.toIntOrNull() ?: invalidVersion(raw)
            val minor = match.groups["minor"]!!.value.toIntOrNull() ?: invalidVersion(raw)
            val patch =
                match.groups["patch"]?.let { it.value.toIntOrNull() ?: invalidVersion(raw) } ?: 0
            val stageStr = match.groups["stage"]?.value
            val stageNum =
                match.groups["num"]?.let { it.value.toIntOrNull() ?: invalidVersion(raw) }
            return ApiVersion(
                major = major,
                minor = minor,
                patch = patch,
                stage = stageStr?.let { Stage.valueOf(it.uppercase()) },
                stageNum = stageNum,
            )
        }

        /** Throws an [IllegalArgumentException] describing the expected version grammar. */
        private fun invalidVersion(raw: String): Nothing =
            throw IllegalArgumentException(
                "Invalid API version '$raw'. Expected " +
                    "'<major>.<minor>[.<patch>][-(alpha|beta|rc)<N>]'."
            )
    }
}

/**
 * Deterministically selects and validates finalized API snapshot files under a `released/`
 * directory using [ApiVersion] semantics.
 */
object ApiVersionSelector {

    /**
     * Parses every `.txt` snapshot in [snapshotFiles], failing fast on invalid filenames or
     * ambiguous normalizations (such as `1.0.txt` alongside `1.0.0.txt` or `1.0-alpha1.txt`
     * alongside `1.0-alpha01.txt`).
     */
    private fun parseReleasedSnapshots(snapshotFiles: Iterable<File>): Map<ApiVersion, File> {
        val txtFiles =
            snapshotFiles.filter { it.isFile && it.name.endsWith(".txt") }.sortedBy { it.name }
        if (txtFiles.isEmpty()) {
            return emptyMap()
        }

        val parsed = linkedMapOf<ApiVersion, File>()
        for (file in txtFiles) {
            val version = ApiVersion.parse(file.name.removeSuffix(".txt"))
            val existing = parsed.put(version, file)
            require(existing == null) {
                "Ambiguous released API files normalizing to same version: " +
                    "${existing!!.name} and ${file.name}"
            }
        }
        return parsed
    }

    /**
     * Returns all direct child files in [releasedDir], or an empty list if [releasedDir] does not
     * exist.
     *
     * Fails fast if [releasedDir] exists as a non-directory (including a dangling symlink) or
     * cannot be listed.
     */
    private fun directFilesIn(releasedDir: File): List<File> {
        if (!releasedDir.exists() && !Files.isSymbolicLink(releasedDir.toPath())) {
            return emptyList()
        }
        require(releasedDir.isDirectory) {
            "Released API path '${releasedDir.path}' exists and is not a directory."
        }
        val files =
            releasedDir.listFiles { f -> f.isFile }
                ?: throw IllegalStateException(
                    "Failed to list released API directory '${releasedDir.path}'."
                )
        return files.toList()
    }

    /**
     * Returns the latest released snapshot in [releasedFiles] whose version is `<=`
     * [currentVersionStr], or `null` if [releasedFiles] contains no `.txt` files.
     *
     * Always validates [currentVersionStr] and every `.txt` filename in [releasedFiles], failing
     * fast if any snapshot is newer than [currentVersionStr] or if two filenames normalize to the
     * same [ApiVersion].
     */
    fun selectLatest(releasedFiles: Iterable<File>, currentVersionStr: String): File? {
        val currentVersion = ApiVersion.parse(currentVersionStr)
        val parsed = parseReleasedSnapshots(releasedFiles)
        if (parsed.isEmpty()) {
            return null
        }

        for ((version, file) in parsed) {
            require(version <= currentVersion) {
                "Released API snapshot ${file.name} is newer than configured apiVersion " +
                    "'$currentVersionStr'. Bump apiVersion in build.gradle.kts."
            }
        }
        return parsed.entries.maxBy { it.key }.value
    }

    /**
     * Validates that [targetVersionStr] can be finalized into [releasedDir]: it must match the
     * [ApiVersion] grammar, must not match any existing finalized snapshot (immutability), and must
     * be strictly greater than every existing finalized snapshot (monotonicity).
     */
    fun validateForFinalization(releasedDir: File, targetVersionStr: String): ApiVersion {
        val targetVersion = ApiVersion.parse(targetVersionStr)
        val parsed = parseReleasedSnapshots(directFilesIn(releasedDir))
        if (parsed.isEmpty()) {
            return targetVersion
        }

        val existingDuplicate = parsed[targetVersion]
        require(existingDuplicate == null) {
            "Cannot finalize API version '$targetVersionStr': finalized snapshot " +
                "'${existingDuplicate!!.name}' already exists (finalized snapshots are immutable)."
        }

        val latestExisting = parsed.entries.maxBy { it.key }
        require(targetVersion > latestExisting.key) {
            "Cannot finalize API version '$targetVersionStr': it must be strictly greater than " +
                "the latest finalized snapshot '${latestExisting.value.name}'."
        }
        return targetVersion
    }
}
