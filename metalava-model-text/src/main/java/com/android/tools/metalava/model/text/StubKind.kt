/*
 * Copyright (C) 2024 The Android Open Source Project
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

package com.android.tools.metalava.model.text

import com.android.tools.metalava.model.ClassKind
import com.android.tools.metalava.model.JAVA_LANG_THROWABLE
import com.android.tools.metalava.model.WellKnownTypes.JAVA_LANG_ANNOTATION_NON_NULL_TYPE

/** The kind of the stub class that must be created. */
internal enum class StubKind(
    /** Make kind specific modifications to the [StubClassBuilder]. */
    val mutator: StubClassBuilder.() -> Unit,
) {
    ANNOTATION_TYPE({
        classKind = ClassKind.ANNOTATION_TYPE
        interfaceTypes = listOf(JAVA_LANG_ANNOTATION_NON_NULL_TYPE)
    }),
    CLASS({}),
    INTERFACE({ classKind = ClassKind.INTERFACE }),
    THROWABLE({
        // Throwables must extend `java.lang.Throwable`, unless they are `java.lang.Throwable`.
        if (qualifiedName != JAVA_LANG_THROWABLE) {
            superClassType = assembler.codebase.resolveClass(JAVA_LANG_THROWABLE)!!.type()
        }
    }),
    ;

    /**
     * Combines this [StubKind] with [other], returning the more specific compatible [StubKind], or
     * `null` if the two kinds conflict.
     *
     * [ANNOTATION_TYPE] is a specialization of [INTERFACE] because annotation types are interfaces
     * (and may appear in `implements` clauses as well as `@Annotation` usages). Similarly,
     * [THROWABLE] is a specialization of [CLASS].
     */
    fun combineWith(other: StubKind): StubKind? =
        when {
            this == other -> this
            this == INTERFACE && other == ANNOTATION_TYPE -> ANNOTATION_TYPE
            this == ANNOTATION_TYPE && other == INTERFACE -> ANNOTATION_TYPE
            this == CLASS && other == THROWABLE -> THROWABLE
            this == THROWABLE && other == CLASS -> THROWABLE
            else -> null
        }
}
