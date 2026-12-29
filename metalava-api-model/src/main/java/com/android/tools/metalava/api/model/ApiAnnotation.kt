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

/** Read-only view of an annotation usage applied to an [ApiItem] or nested in another value. */
interface ApiAnnotation {
    /** Fully qualified name of the annotation class. */
    val qualifiedName: String

    /** Attributes explicitly written on this annotation usage, keyed by attribute name. */
    val explicitAttributes: Map<String, ApiValue>

    /**
     * Returns the value of attribute [name], falling back to the annotation class's declared
     * default value when available, or `null` if neither an explicit value nor a default exists.
     */
    fun attributeValue(name: String): ApiValue?

    /** Returns the explicitly specified value of attribute [name], or `null` if omitted. */
    fun explicitAttributeValue(name: String): ApiValue? = explicitAttributes[name]
}
