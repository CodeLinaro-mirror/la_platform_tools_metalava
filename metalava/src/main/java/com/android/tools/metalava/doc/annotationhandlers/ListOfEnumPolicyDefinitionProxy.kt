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

import com.android.tools.metalava.api.model.ApiClass
import com.android.tools.metalava.api.model.ApiItem

/**
 * Proxy class bound to an instance of the
 * `android.processor.devicepolicy.ListOfEnumPolicyDefinition` annotation class.
 */
data class ListOfEnumPolicyDefinitionProxy(
    val item: ApiItem,
    val base: PolicyDefinitionProxy,
    val intDef: ApiClass?,
    val emptyListAllowed: Boolean,
    val resolutionMechanism: ListResolutionMechanismProxy,
    val maxListLength: Int,
    /** Enum values to exclude from documentation when unwinding flagged changes. */
    val excludedEnumValues: Set<Int> = emptySet(),
) : DevicePolicy {
    override fun generateDocRows(context: DevicePolicyContext): List<TableRow> = buildList {
        val lookup = context.lookup
        addAll(base.generateDocRows(lookup))

        val resolutionMechanismDocs = resolutionMechanism.generateDocs(base.item, lookup)
        if (resolutionMechanismDocs.isNotEmpty()) {
            add(TableRow("Conflict resolution mechanism", resolutionMechanismDocs))
        }

        add(
            TableRow(
                "Policy value",
                renderPolicyValue("List<Integer>", getValueValidation(context)),
            )
        )
    }

    private fun getValueValidation(context: DevicePolicyContext): List<String> = buildList {
        val enumValueToCodeReference =
            buildEnumValueToCodeReferenceMap(intDef, item, context.lookup).filterKeys {
                it !in excludedEnumValues
            }

        if (maxListLength != Int.MAX_VALUE) add("Length max $maxListLength items")
        if (!emptyListAllowed) add("No empty list allowed")
        if (enumValueToCodeReference.isNotEmpty()) {
            val valuesDoc = buildString {
                append("Each element is one of the following:\n")
                append("    <ul>\n")
                enumValueToCodeReference.values.forEach { codeRef ->
                    append("      <li>$codeRef</li>\n")
                }
                append("    </ul>")
            }
            add(valuesDoc)
        }
    }

    /**
     * Unwinds the specified changes, returning a new proxy reflecting the state before the changes.
     */
    override fun unwind(changes: List<PolicyChange>): ListOfEnumPolicyDefinitionProxy {
        val unwoundBase = base.unwind(changes)
        val newlyExcluded = changes.filterIsInstance<PolicyChange.EnumValue>().map { it.value }
        return copy(base = unwoundBase, excludedEnumValues = excludedEnumValues + newlyExcluded)
    }
}
