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

package com.android.tools.metalava.api.diff

/** Summary counts for a changed class. */
interface ApiClassDiffStats {
    /** Total local members on the old class (including unchanged members). */
    val oldLocalMemberCount: Int

    /** Total local members on the new class (including unchanged members). */
    val newLocalMemberCount: Int

    /** Number of removed constructors. */
    val constructorsRemoved: Int

    /** Number of added constructors. */
    val constructorsAdded: Int

    /** Number of changed constructors. */
    val constructorsChanged: Int

    /** Number of removed methods. */
    val methodsRemoved: Int

    /** Number of added methods. */
    val methodsAdded: Int

    /** Number of changed methods. */
    val methodsChanged: Int

    /** Number of removed fields and enum constants. */
    val fieldsRemoved: Int

    /** Number of added fields and enum constants. */
    val fieldsAdded: Int

    /** Number of changed fields and enum constants. */
    val fieldsChanged: Int

    /** Sum of all removed, added, and changed member counts on this class. */
    val totalMemberChanges: Int
        get() =
            constructorsRemoved +
                constructorsAdded +
                constructorsChanged +
                methodsRemoved +
                methodsAdded +
                methodsChanged +
                fieldsRemoved +
                fieldsAdded +
                fieldsChanged
}

/** Summary counts for a changed package. */
interface ApiPackageDiffStats {
    /** Total classes in the old package (including unchanged classes). */
    val oldClassCount: Int

    /** Total classes in the new package (including unchanged classes). */
    val newClassCount: Int

    /** Number of removed classes in this package. */
    val classesRemoved: Int

    /** Number of added classes in this package. */
    val classesAdded: Int

    /** Number of changed classes in this package. */
    val classesChanged: Int
}

/** Summary delivered to [ApiDiffListener.onDiffEnd] at the end of a single [ApiDiffer.diff]. */
interface ApiDiffSummary {
    /** Display name of the baseline/old API. */
    val oldApiName: String

    /** Display name of the current/new API. */
    val newApiName: String
}
