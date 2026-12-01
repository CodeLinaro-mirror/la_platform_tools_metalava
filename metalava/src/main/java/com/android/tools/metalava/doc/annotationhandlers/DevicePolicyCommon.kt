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
import com.android.tools.metalava.api.model.ApiClass
import com.android.tools.metalava.api.model.ApiFieldReferenceValue
import com.android.tools.metalava.api.model.ApiItem

private const val ANDROIDX_INT_DEF = "androidx.annotation.IntDef"

/**
 * A single row in a policy details documentation table.
 *
 * See documentation of [DevicePolicyDocPlugin] for examples.
 */
data class TableRow(
    /** The label shown in the left column of the row. */
    val label: String,
    /** The HTML body shown in the right column of the row. */
    val body: String,
)

/**
 * A device policy definition capable of generating documentation rows and generating an older
 * version of the policy.
 */
interface DevicePolicy {
    /** Generates the documentation table rows describing this policy under [context]. */
    fun generateDocRows(context: DevicePolicyContext): List<TableRow>

    /** Returns a copy of this policy with [changes] reverted. */
    fun unwind(changes: List<PolicyChange>): DevicePolicy
}

/** Renders a list of table rows into an HTML table format. */
fun renderTable(tableEntries: List<TableRow>): String {
    return buildString {
        append("\n <table>\n")
        append("  <tr>\n")
        append("    <th colspan=\"2\">Policy details</th>\n")
        append("  </tr>\n")
        for ((label, body) in tableEntries) {
            append("  <tr>\n")
            append("    <td>$label</td>\n")
            if (body.contains('\n')) {
                append("    <td>\n")
                body.trimEnd('\n').split('\n').forEach { line ->
                    if (line.isNotEmpty()) {
                        append("      $line\n")
                    } else {
                        append("\n")
                    }
                }
                append("    </td>\n")
            } else {
                append("    <td>$body</td>\n")
            }
            append("  </tr>\n")
        }
        append(" </table>\n")
        append(
            " See also: {@link android.app.admin.DevicePolicyManager#setPolicy DevicePolicyManager.setPolicy}, {@link android.app.admin.DevicePolicyManager#getPolicy DevicePolicyManager.getPolicy}\n"
        )
    }
}

/** Renders the "Policy value" cell content, merging validations. */
fun renderPolicyValue(type: String, policyValueValidations: List<String>): String {
    if (policyValueValidations.isEmpty()) {
        return "<code>$type</code>"
    }
    return buildString {
        append("<code>$type</code> with the following restrictions:")
        append("\n<ul>\n")
        policyValueValidations.forEach { validation -> append("  <li>$validation</li>\n") }
        append("</ul>")
    }
}

/** Report missing required fields inside the annotation. */
fun DocLookupContext.reportOnMissingFields(fieldName: String, item: ApiItem) {
    reportError(item, "Missing required field '$fieldName' inside ${item.itemDescription}")
}

/**
 * Build a map from the enum integer values to the corresponding integer variable's code reference.
 * For example:
 * ```
 * class SomeClass {
 *   int ENUM_VALUE_1 = 1;
 *   int ENUM_VALUE_2 = 2;
 *   @IntDef({
 *     ENUM_VALUE_1,
 *     ENUM_VALUE_2,
 *   })
 *   public @interface SomeEnumValue {}
 * }
 * ```
 *
 * will be translated to:
 * ```
 * {
 *   1: "{@link SomeClass.SomeEnumValue#ENUM_VALUE_1}",
 *   2: "{@link SomeClass.SomeEnumValue#ENUM_VALUE_2}",
 * }
 * ```
 */
fun buildEnumValueToCodeReferenceMap(
    intDef: ApiClass?,
    item: ApiItem,
    context: DocLookupContext,
): Map<Int, String> {
    // Find the @IntDef annotation of the enum value class
    val intDefAnnotation = intDef?.modifiers?.findAnnotation(ANDROIDX_INT_DEF)

    val enumValueAttrs = intDefAnnotation?.attributeValue("value")?.asFlatList() ?: emptyList()

    val enumValueToName = linkedMapOf<Int, String>()

    for (enumValueAttr in enumValueAttrs) {
        if (enumValueAttr is ApiFieldReferenceValue) {
            val fieldName = enumValueAttr.fieldName
            val fieldItem = enumValueAttr.resolve()
            val fieldValue = fieldItem?.constantValue?.asInt()
            if (fieldItem == null || fieldValue == null) {
                context.reportError(item, "Failed to resolve the value of: $fieldName")
                continue
            }
            enumValueToName[fieldValue] =
                context.linkToField(item, fieldItem) {
                    context.reportError(
                        item,
                        "Cannot locate $fieldName required by ${item.itemDescription} (may be hidden or removed)",
                    )
                    fieldName
                }
        }
    }
    return enumValueToName
}

/**
 * Proxy class bound to an instance of the `android.processor.devicepolicy.ListResolutionMechanism`
 * annotation class.
 */
data class ListResolutionMechanismProxy(val custom: Boolean = false, val union: Boolean = false) {
    // TODO(b/492421367): Enrich the doc for resolution mechanism.
    fun generateDocs(item: ApiItem, context: DocLookupContext): String {
        if (custom) {
            return ""
        } else if (union) {
            return "If this policy is set by multiple admins, the union of all provided values takes effect."
        } else {
            context.reportError(
                item,
                "ListResolutionMechanism must have either 'custom' or 'union' set to true.",
            )
            return ""
        }
    }
}
