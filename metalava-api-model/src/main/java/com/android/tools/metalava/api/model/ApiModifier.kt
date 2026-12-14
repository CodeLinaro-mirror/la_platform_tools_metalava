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

/**
 * Extensible constant class representing non-visibility declaration modifiers on an [ApiModifiers].
 *
 * Modeled as a closed-constructor constant class rather than an `enum class` so additional
 * modifiers (such as `suspend`, `inline`, or `value`) can be added without breaking callers.
 */
class ApiModifier
private constructor(
    /** Source keyword for this modifier (for example, `"static"` or `"abstract"`). */
    val name: String,
) {
    override fun toString(): String = name

    companion object {
        /** The `static` modifier. */
        @JvmField val STATIC = ApiModifier("static")

        /** The `abstract` modifier. */
        @JvmField val ABSTRACT = ApiModifier("abstract")

        /** The `final` modifier. */
        @JvmField val FINAL = ApiModifier("final")

        /** The `synchronized` modifier. */
        @JvmField val SYNCHRONIZED = ApiModifier("synchronized")

        /** The `native` modifier. */
        @JvmField val NATIVE = ApiModifier("native")

        /** The `transient` modifier. */
        @JvmField val TRANSIENT = ApiModifier("transient")

        /** The `volatile` modifier. */
        @JvmField val VOLATILE = ApiModifier("volatile")

        /** The `strictfp` modifier. */
        @JvmField val STRICTFP = ApiModifier("strictfp")

        /** The `default` modifier on interface methods. */
        @JvmField val DEFAULT = ApiModifier("default")

        /** The `vararg` modifier on parameters. */
        @JvmField val VARARG = ApiModifier("vararg")

        /** The `deprecated` modifier (also set when `@Deprecated` is present). */
        @JvmField val DEPRECATED = ApiModifier("deprecated")

        /** The `sealed` modifier on Java or Kotlin classes and interfaces. */
        @JvmField val SEALED = ApiModifier("sealed")

        /** The `non-sealed` modifier on Java classes and interfaces. */
        @JvmField val NON_SEALED = ApiModifier("non-sealed")

        /** The `const` modifier on Kotlin compile-time constant properties. */
        @JvmField val CONST = ApiModifier("const")

        /** The `infix` modifier on Kotlin functions. */
        @JvmField val INFIX = ApiModifier("infix")

        /** The `operator` modifier on Kotlin functions. */
        @JvmField val OPERATOR = ApiModifier("operator")

        /** The `inline` modifier on Kotlin functions, properties, or classes. */
        @JvmField val INLINE = ApiModifier("inline")

        /** The `suspend` modifier on Kotlin functions. */
        @JvmField val SUSPEND = ApiModifier("suspend")

        /** The `value` modifier on Kotlin value classes. */
        @JvmField val VALUE = ApiModifier("value")

        /** The `data` modifier on Kotlin data classes or objects. */
        @JvmField val DATA = ApiModifier("data")

        /** The `fun` modifier on Kotlin functional interfaces. */
        @JvmField val FUN = ApiModifier("fun")

        /** The `companion` modifier on Kotlin companion objects. */
        @JvmField val COMPANION = ApiModifier("companion")

        /** The `exhaustive` modifier on sealed classes and interfaces. */
        @JvmField val EXHAUSTIVE = ApiModifier("exhaustive")

        /** The `expect` modifier on Kotlin Multiplatform declarations. */
        @JvmField val EXPECT = ApiModifier("expect")

        /** The `actual` modifier on Kotlin Multiplatform declarations. */
        @JvmField val ACTUAL = ApiModifier("actual")
    }
}
