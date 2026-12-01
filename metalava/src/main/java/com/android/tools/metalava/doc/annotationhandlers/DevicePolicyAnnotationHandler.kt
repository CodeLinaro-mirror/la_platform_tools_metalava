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

package com.android.tools.metalava.doc.annotationhandlers

import com.android.tools.metalava.model.AnnotationItem
import com.android.tools.metalava.model.FieldItem
import com.android.tools.metalava.model.Item
import com.android.tools.metalava.model.annotation.binding.bindTo

/**
 * Handles Android device policy definition annotations (`android.processor.devicepolicy.*`) and
 * generates their HTML documentation tables.
 */
class DevicePolicyAnnotationHandler(private val context: DevicePolicyContext) {

    /**
     * Processes a device policy [annotation] applied to [item] and returns the generated
     * documentation string, or `null` if [annotation] is not a supported policy definition or fails
     * to bind.
     */
    fun processPolicyAnnotation(annotation: AnnotationItem, item: Item): String? {
        val currentVersion: DevicePolicy =
            when (annotation.qualifiedName) {
                ENUM_POLICY_DEFINITION -> annotation.bindTo<EnumPolicyDefinitionProxy>(item)
                STRING_POLICY_DEFINITION -> annotation.bindTo<StringPolicyDefinitionProxy>(item)
                INTEGER_POLICY_DEFINITION -> annotation.bindTo<IntegerPolicyDefinitionProxy>(item)
                LONG_POLICY_DEFINITION -> annotation.bindTo<LongPolicyDefinitionProxy>(item)
                LIST_OF_STRING_POLICY_DEFINITION ->
                    annotation.bindTo<ListOfStringPolicyDefinitionProxy>(item)
                LIST_OF_PACKAGE_POLICY_DEFINITION ->
                    annotation.bindTo<ListOfPackagePolicyDefinitionProxy>(item)
                LIST_OF_ENUM_POLICY_DEFINITION ->
                    annotation.bindTo<ListOfEnumPolicyDefinitionProxy>(item)
                PACKAGE_POLICY_DEFINITION -> annotation.bindTo<PackagePolicyDefinitionProxy>(item)
                else -> null
            } ?: return null

        return generateDocs(currentVersion, item)
    }

    /**
     * Generates the documentation for a policy, including historic entries if the policy was
     * modified.
     *
     * Example output (rendered - the output is in HTML):
     *
     *        Policy details            |
     *   -------------------------------+--------------------------------------
     *    Settable by (since 37.0)      | This policy can be set with scope User by anyone X, or the following DPC types:
     *                                  |    * Device Owner
     *                                  |    * Managed Profile Owner (Of Organization Owned Device)
     *   -------------------------------+--------------------------------------
     *    Settable by (before 37.0)     | This policy can be set with scope User by anyone X, or the following DPC types:
     *                                  |    * Device Owner
     *   -------------------------------+--------------------------------------
     *    Resources affected            | This policy only takes effect on the user on which it is set.
     *   -------------------------------+--------------------------------------
     *    Conflict resolution mechanism | If this policy is set by multiple admins,
     *                                  | the most restrictive value applies.
     *   -------------------------------+--------------------------------------
     *    Policy value                  | Integer, value is one of the following:
     *                                  |   * CAMERA_ACCESS_USER_CHOICE (default)
     *                                  |   * CAMERA_ACCESS_ENABLED
     *                                  |   * CAMERA_ACCESS_DISABLED
     */
    private fun generateDocs(currentVersion: DevicePolicy, item: Item): String {
        val policyVersions = getPolicyVersions(currentVersion, item)

        // Undo flag disabled changes.
        if (isRevertedFlagged(policyVersions[0], item)) {
            policyVersions.removeAt(0)
        }
        if (policyVersions.size == 1) {
            return renderTable(policyVersions[0].policy.generateDocRows(context))
        }

        // This contains the full documentation for each policy version.
        val versionDocs =
            policyVersions.map { PolicyVersionDocs(it.since, it.policy.generateDocRows(context)) }

        // This contains the final combined documentation.
        val combinedDocs = mergeVersionedDocs(versionDocs)
        return renderTable(combinedDocs)
    }

    // Create a [PolicyVersion] for each version in which the policy changed.
    private fun getPolicyVersions(
        currentVersion: DevicePolicy,
        item: Item,
    ): MutableList<PolicyVersion> {
        val policyId = (item as? FieldItem)?.name()
        val history =
            policyId?.let { context.policyHistory?.getPolicyHistory(policyId) }
                ?: return mutableListOf(PolicyVersion(currentVersion))

        val versions = mutableListOf<PolicyVersion>()
        var policy = currentVersion

        history.flaggedDelta?.let { flagged ->
            versions.add(
                PolicyVersion(
                    policy = policy,
                    since = context.getApiVersionLabel(),
                    flag = flagged.flag,
                )
            )
            policy = policy.unwind(flagged.changes)
        }

        for (released in history.releasedDeltas) {
            versions.add(
                PolicyVersion(policy = policy, since = context.getApiVersionLabel(released.since))
            )
            policy = policy.unwind(released.changes)
        }

        versions.add(PolicyVersion(policy))
        return versions
    }

    private fun isRevertedFlagged(version: PolicyVersion, item: Item): Boolean =
        version.flag != null && context.isFlagReverted(version.flag, item)

    private fun mergeVersionedDocs(versionDocs: List<PolicyVersionDocs>): List<TableRow> {
        val labels = versionDocs.flatMap { it.rows.map(TableRow::label) }.distinct()
        return labels.flatMap { mergeVersionedRows(it, versionDocs) }
    }

    private fun mergeVersionedRows(
        label: String,
        versionDocs: List<PolicyVersionDocs>,
    ): List<TableRow> {
        // As input this gets a list of full documentation of each policy version.
        // We don't want to output this all, since there will be many unchanged entries
        // (for example the `Resources affected` row should never change).

        // Find each version in which the row with label [label] changed.
        val spans = mutableListOf<Pair<String?, String?>>()
        for (docs in versionDocs) {
            val body = docs.bodyFor(label)
            if (spans.isNotEmpty() && spans.last().second == body) {
                spans[spans.lastIndex] = docs.since to body
            } else {
                spans.add(docs.since to body)
            }
        }

        if (spans.size == 1) {
            return spans[0].second?.let { listOf(TableRow(label, it)) } ?: emptyList()
        }

        // Output all different entries with (since XYZ) or (before XYZ) added to their label.
        return spans.mapIndexedNotNull { i, (since, body) ->
            body ?: return@mapIndexedNotNull null
            val suffix = if (i == 0) "since $since" else "before ${spans[i - 1].first}"
            TableRow("$label ($suffix)", body)
        }
    }

    private data class PolicyVersion(
        val policy: DevicePolicy,
        val since: String? = null,
        val flag: String? = null,
    )

    // The full documentation for a given policy version.
    private data class PolicyVersionDocs(val since: String?, val rows: List<TableRow>) {
        fun bodyFor(label: String): String? = rows.firstOrNull { it.label == label }?.body
    }

    companion object {
        internal const val ENUM_POLICY_DEFINITION =
            "android.processor.devicepolicy.EnumPolicyDefinition"
        internal const val STRING_POLICY_DEFINITION =
            "android.processor.devicepolicy.StringPolicyDefinition"
        internal const val INTEGER_POLICY_DEFINITION =
            "android.processor.devicepolicy.IntegerPolicyDefinition"
        internal const val LONG_POLICY_DEFINITION =
            "android.processor.devicepolicy.LongPolicyDefinition"
        internal const val LIST_OF_STRING_POLICY_DEFINITION =
            "android.processor.devicepolicy.ListOfStringPolicyDefinition"
        internal const val LIST_OF_PACKAGE_POLICY_DEFINITION =
            "android.processor.devicepolicy.ListOfPackagePolicyDefinition"
        internal const val LIST_OF_ENUM_POLICY_DEFINITION =
            "android.processor.devicepolicy.ListOfEnumPolicyDefinition"
        internal const val PACKAGE_POLICY_DEFINITION =
            "android.processor.devicepolicy.PackagePolicyDefinition"

        /** Fully qualified names of all supported device policy definition annotations. */
        val SUPPORTED_ANNOTATIONS =
            setOf(
                ENUM_POLICY_DEFINITION,
                STRING_POLICY_DEFINITION,
                INTEGER_POLICY_DEFINITION,
                LONG_POLICY_DEFINITION,
                LIST_OF_STRING_POLICY_DEFINITION,
                LIST_OF_PACKAGE_POLICY_DEFINITION,
                LIST_OF_ENUM_POLICY_DEFINITION,
                PACKAGE_POLICY_DEFINITION,
            )
    }
}
