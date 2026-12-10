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

/** Read-only view of a constant field or annotation attribute value. */
interface ApiValue {
    /**
     * Returns this value as an [ApiLiteralValue], resolving constant field references when
     * possible, or `null` if this value does not represent a primitive or [String] literal.
     */
    fun asLiteralValue(): ApiLiteralValue? = null

    /**
     * Returns a flattened list view of this value: [ApiArrayValue.elements] for array values, or a
     * singleton list containing `this` for non-array values.
     */
    fun asFlatList(): List<ApiValue> = listOf(this)

    /** Returns a source-style string representation of this value. */
    fun toValueString(): String

    /**
     * Returns the underlying [String] value if this value resolves to a string literal, or `null`.
     */
    fun asString(): String? = asLiteralValue()?.underlyingValue as? String

    /**
     * Returns the underlying [Int] value if this value resolves to an integer literal, or `null`.
     */
    @Suppress("AutoBoxing") fun asInt(): Int? = asLiteralValue()?.underlyingValue as? Int

    /** Returns the underlying [Long] value if this value resolves to a long literal, or `null`. */
    @Suppress("AutoBoxing") fun asLong(): Long? = asLiteralValue()?.underlyingValue as? Long

    /**
     * Returns the underlying [Boolean] value if this value resolves to a boolean literal, or
     * `null`.
     */
    @Suppress("AutoBoxing")
    fun asBoolean(): Boolean? = asLiteralValue()?.underlyingValue as? Boolean
}

/** Read-only view of a primitive or [String] literal [ApiValue]. */
interface ApiLiteralValue : ApiValue {
    /**
     * Underlying boxed primitive (`Boolean`, `Byte`, `Char`, `Short`, `Int`, `Long`, `Float`,
     * `Double`) or [String].
     */
    val underlyingValue: Any

    override fun asLiteralValue(): ApiLiteralValue = this
}

/** Read-only view of an [ApiValue] referencing a field or enum constant. */
interface ApiFieldReferenceValue : ApiValue {
    /** Fully qualified name of the referenced field's containing class (empty if unqualified). */
    val qualifiedClassName: String

    /** Simple name of the referenced field or enum constant. */
    val fieldName: String

    /** Resolves this reference to an [ApiField], or returns `null` if it cannot be resolved. */
    fun resolve(): ApiField?
}

/** Read-only view of an [ApiValue] representing a class literal (`Foo.class` / `Foo::class`). */
interface ApiClassObjectValue : ApiValue {
    /** Type referenced by this class literal. */
    val type: ApiType
}

/** Read-only view of an [ApiValue] wrapping a nested [ApiAnnotation]. */
interface ApiAnnotationValue : ApiValue {
    /** The nested annotation instance. */
    val annotation: ApiAnnotation
}

/** Read-only view of an array [ApiValue] containing zero or more element values. */
interface ApiArrayValue : ApiValue {
    /** Ordered elements of this array value. */
    val elements: List<ApiValue>

    override fun asFlatList(): List<ApiValue> = elements
}
