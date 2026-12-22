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

package com.android.tools.metalava

import com.android.tools.metalava.model.ANDROID_SDK_EXTENSION_API
import com.android.tools.metalava.model.Item
import com.android.tools.metalava.model.SDK_EXTENSION_API_FLAG_GUARDED
import com.android.tools.metalava.model.SelectableItem
import com.android.tools.metalava.model.findAnnotation

/**
 * The minimum valid `@SdkExtensionApi` floor for a dessert release based SDK extension, i.e.
 * `android.os.Build.VERSION_CODES.R`, the first release with SDK extensions.
 */
internal const val MIN_DESSERT_SDK = 30

/**
 * The `android.os.Build.VERSION_CODES.S_V2` SDK version, i.e. Android 12L, which is not a valid
 * `@SdkExtensionApi` floor as it does not have its own SDK extension.
 */
internal const val S_V2_SDK = 32

/**
 * The `android.os.ext.SdkExtensions.AD_SERVICES` SDK extension id, which is independent of the
 * dessert releases and so cannot be mixed with dessert release floors on enclosing classes.
 */
internal const val AD_SERVICES_EXTENSION_ID = 1000000

/**
 * Check whether [floor] is a valid `@SdkExtensionApi` floor, i.e. a major Android SDK level at
 * least [MIN_DESSERT_SDK] and less than [CUR_DEVELOPMENT_SDK] (excluding [S_V2_SDK], i.e. API 32 /
 * Android 12L, which does not have its own SDK extension), [AD_SERVICES_EXTENSION_ID], or
 * [SDK_EXTENSION_API_FLAG_GUARDED].
 *
 * The exclusive upper bound [CUR_DEVELOPMENT_SDK] rejects `Build.VERSION_CODES.CUR_DEVELOPMENT` and
 * `Build.VERSION_CODES_FULL.*` minor version constants, which are not valid SDK extension
 * identifiers.
 */
internal fun isValidSdkExtensionFloor(floor: Int): Boolean =
    (floor >= MIN_DESSERT_SDK && floor < CUR_DEVELOPMENT_SDK && floor != S_V2_SDK) ||
        floor == AD_SERVICES_EXTENSION_ID ||
        floor == SDK_EXTENSION_API_FLAG_GUARDED

/** Format a `@SdkExtensionApi` [floor] for display in diagnostic messages. */
internal fun formatSdkExtensionFloor(floor: Int): String =
    if (floor == SDK_EXTENSION_API_FLAG_GUARDED) {
        "SdkExtensionApi.FLAG_GUARDED"
    } else {
        floor.toString()
    }

/**
 * Get the floor from the `@SdkExtensionApi` annotation directly on this [Item], or `null` if it is
 * not annotated or its `value` is not an `int`.
 *
 * This does not take into account any `@SdkExtensionApi` annotation on enclosing classes.
 */
internal fun Item.sdkExtensionFloor(): Int? {
    // Find the @SdkExtensionApi annotation, if any.
    val annotation = modifiers.findAnnotation(ANDROID_SDK_EXTENSION_API) ?: return null
    // Resolve its `value` attribute to an int, e.g. resolving a constant field reference.
    return annotation.findAttribute("value")?.value?.asInt()
}

/**
 * Find the [Item] supplying the effective `@SdkExtensionApi` floor of this [Item], i.e. this [Item]
 * itself if it carries `@SdkExtensionApi`, or the closest enclosing class that does. Returns `null`
 * if neither this nor any enclosing class is annotated.
 */
internal fun Item.effectiveSdkExtensionFloorOwner(): Item? {
    // Use this item if it carries its own annotation.
    if (sdkExtensionFloor() != null) return this

    // Otherwise, walk outwards to the closest annotated enclosing class.
    var cls = containingClass
    while (cls != null) {
        if (cls.sdkExtensionFloor() != null) return cls
        cls = cls.containingClass
    }
    return null
}

/**
 * Get the effective `@SdkExtensionApi` floor of this [Item], i.e. the floor from its own
 * `@SdkExtensionApi` annotation, or, if it does not have one, from the closest enclosing class that
 * does. Returns `null` if neither this nor any enclosing class is annotated.
 */
internal fun Item.effectiveSdkExtensionFloor(): Int? =
    effectiveSdkExtensionFloorOwner()?.sdkExtensionFloor()

/**
 * Check whether this [Item] is guarded by a non-removal `@FlaggedApi` annotation, either directly
 * on this [Item] or inherited from a compatible visible enclosing class.
 */
internal fun Item.hasEffectiveFlaggedApi(): Boolean =
    this is SelectableItem && selectedApi.findEffectiveAdditionFlaggedApi(this) != null
