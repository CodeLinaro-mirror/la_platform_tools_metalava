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

import com.android.tools.metalava.api.reporter.ApiFileLocation

/**
 * Read-only header metadata for a class, interface, enum, annotation, or record parsed before its
 * body.
 *
 * Passed to `shouldObserveBaseClass` in
 * [com.android.tools.metalava.api.signature.SignatureReader.streamEnrichedDelta] so callers can
 * decide whether an untouched base class needs its body parsed or can be fast-skipped at the token
 * level.
 */
interface ApiClassHeader {
    /** Source or signature file location of this class declaration. */
    val fileLocation: ApiFileLocation

    /**
     * Dot-separated enclosing package name (e.g. `"android.view"`), or `""` for the root package.
     */
    val packageName: String

    /**
     * Class name relative to [packageName], with `.` separating enclosing and nested classes (e.g.
     * `"WindowManager.LayoutParams"`).
     */
    val fullName: String

    /**
     * Fully qualified class name combining [packageName] and [fullName] (e.g.
     * `"android.view.WindowManager.LayoutParams"`).
     */
    val qualifiedName: String

    /** Kind of declaration (for example, [ApiClassKind.CLASS] or [ApiClassKind.INTERFACE]). */
    val kind: ApiClassKind

    /**
     * Immutable declaration modifiers with [ApiClassKind] implicit modifiers normalized (e.g.
     * `abstract` on interfaces and `final` on enums/records) plus annotations retained by the
     * active annotation mode.
     */
    val modifiers: ApiModifiers

    /**
     * Target languages in which this declaration is visible (defaults to all three
     * [ApiTargetLanguage] values when no target-language modifier is written).
     *
     * Named `supportedTargetLanguages` to avoid a JVM getter clash with internal
     * `Item.targetLanguages`.
     */
    val supportedTargetLanguages: Set<ApiTargetLanguage>

    /**
     * Whether this declaration carried Metalava's synthetic `@ForRemoval` marker (distinct from
     * Java's `@Deprecated(forRemoval = true)`).
     */
    val isForRemoval: Boolean

    /**
     * Binary internal name of this class as seen in JVM/DEX bytecode (e.g.
     * `"android/view/WindowManager$LayoutParams"`, without leading `L` or trailing `;`).
     */
    val jvmInternalName: String
        get() =
            if (packageName.isEmpty()) {
                fullName.replace('.', '$')
            } else {
                "${packageName.replace('.', '/')}/${fullName.replace('.', '$')}"
            }
}
