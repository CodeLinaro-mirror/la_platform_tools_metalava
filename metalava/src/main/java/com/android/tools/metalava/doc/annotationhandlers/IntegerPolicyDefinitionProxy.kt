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

import com.android.tools.metalava.api.docplugin.DocLookupContext
import com.android.tools.metalava.api.model.ApiItem

/**
 * Proxy class bound to an instance of the `android.processor.devicepolicy.IntegerPolicyDefinition`
 * annotation class.
 */
data class IntegerPolicyDefinitionProxy(
    val base: PolicyDefinitionProxy,
    val validation: IntegerValidationProxy,
    val resolutionMechanism: IntegerResolutionMechanismProxy,
) : DevicePolicy {
    override fun generateDocRows(context: DevicePolicyContext): List<TableRow> = buildList {
        val lookup = context.lookup
        addAll(base.generateDocRows(lookup))
        val resolutionMechanismDoc = resolutionMechanism.generateDocs(lookup)
        if (resolutionMechanismDoc.isNotEmpty()) {
            add(TableRow("Conflict resolution mechanism", resolutionMechanismDoc))
        }
        val policyValueValidations = validation.getPolicyValueValidations()
        add(TableRow("Policy value", renderPolicyValue("Integer", policyValueValidations)))
    }

    override fun unwind(changes: List<PolicyChange>) = copy(base = base.unwind(changes))
}

/**
 * Proxy class bound to an instance of the `android.processor.devicepolicy.IntegerValidation`
 * annotation class.
 */
data class IntegerValidationProxy(val minValue: Int, val maxValue: Int) {
    fun getPolicyValueValidations(): List<String> = buildList {
        if (minValue != Integer.MIN_VALUE) add("Minimum value $minValue")
        if (maxValue != Integer.MAX_VALUE) add("Maximum value $maxValue")
    }
}

/**
 * Proxy class bound to an instance of the
 * `android.processor.devicepolicy.IntegerResolutionMechanism` annotation class.
 */
data class IntegerResolutionMechanismProxy(
    val item: ApiItem,
    val custom: Boolean,
    val notCoexistable: Boolean,
) {
    fun generateDocs(context: DocLookupContext) =
        if (custom) {
            ""
        } else if (notCoexistable) {
            "This policy can not be set by multiple admins at the same time. When multiple values are set, the resulting behavior is undefined and is monitored to avoid widespread usage."
        } else {
            context.reportError(
                item,
                "IntegerResolutionMechanism must have either 'custom' or 'notCoexistable' set to true.",
            )
            ""
        }
}
