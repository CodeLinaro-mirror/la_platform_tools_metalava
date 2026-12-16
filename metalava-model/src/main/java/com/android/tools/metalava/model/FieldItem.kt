/*
 * Copyright (C) 2017 The Android Open Source Project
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

package com.android.tools.metalava.model

import com.android.tools.metalava.api.model.ApiField
import com.android.tools.metalava.api.model.ApiProperty
import com.android.tools.metalava.model.parser.unescapeJavaString
import com.android.tools.metalava.model.value.ConstantValue
import com.android.tools.metalava.model.value.asAny
import java.io.PrintWriter

interface FieldItem :
    MemberItem, InheritableItem, ReferencableItem, PossiblyPropertyRelated, ApiField {
    /**
     * The property this field backs; inverse of [PropertyItem.backingField].
     *
     * Overridden to provide more specific documentation.
     */
    override var property: PropertyItem?

    override val owningProperty: ApiProperty?
        get() = property

    override fun describe(capitalize: Boolean) =
        if (isEnumConstant) {
            "${if (capitalize) "Enum" else "enum"} constant ${containingClass.qualifiedName}.${name}"
        } else {
            "${if (capitalize) "Field" else "field"} ${containingClass.qualifiedName}.${name}"
        }

    /** The type of this field */
    override val type: TypeItem

    override fun findCorrespondingItemIn(
        codebase: Codebase,
        superMethods: Boolean,
        duplicate: Boolean,
    ) = containingClass.findCorrespondingItemIn(codebase)?.findField(name)

    /**
     * The optional constant value of the field.
     *
     * This is the [constantValue] provided in the source or in the jar and will be part of the API
     * if the [FieldItem] is.
     *
     * The [ConstantValue] is the result of a constant expression as defined by JLS 15.28, i.e. a
     * value of a primitive or [String] type (see [ConstantValue]) on a field which is `static` and
     * `final`.
     */
    override val constantValue: ConstantValue?

    /**
     * Raw unparsed source text of this field's initializer when backed by a text value provider, or
     * `null` when unavailable.
     */
    val rawConstantValueText: String?
        get() = null

    /**
     * An enum can contain both enum constants and fields; this property provides a way to
     * distinguish between them.
     */
    override val isEnumConstant: Boolean

    /**
     * If this field is inherited from a super class (typically via [duplicate]) this property
     * points to the original [FieldItem] it was duplicated from.
     */
    override val inheritedFromItem: FieldItem?

    /**
     * Duplicates this field item.
     *
     * Override to specialize the return type.
     */
    override fun duplicate(targetContainingClass: ClassItem): FieldItem

    override fun baselineElementId() = containingClass.qualifiedName + "#" + name

    override fun accept(visitor: ItemVisitor) {
        visitor.visit(this)
    }

    override fun equalsToItem(other: Any?): Boolean {
        if (this === other) return true
        if (other !is FieldItem) return false

        return name == other.name && containingClass == other.containingClass
    }

    override fun hashCodeForItem(): Int {
        return name.hashCode()
    }

    companion object {
        val comparator: java.util.Comparator<FieldItem> = Comparator { a, b ->
            a.name.compareTo(b.name)
        }
    }

    /**
     * If this field has no initial value, it just writes ";", otherwise it writes " = value;" with
     * the correct Java syntax for the initial value.
     *
     * @param writer the [PrintWriter] to which this will write the field value.
     */
    fun writeValueWithSemicolon(writer: PrintWriter) {
        // Use [constantValue] which is only non-null on static final fields.
        when (val value = constantValue?.asAny()) {
            is Int -> {
                writer.print(" = ")
                writer.print(value)
                writer.print("; // 0x")
                writer.print(Integer.toHexString(value))
            }
            is String -> {
                writer.print(" = ")
                writer.print('"')
                writer.print(javaEscapeString(value))
                writer.print('"')
                writer.print(";")
            }
            is Long -> {
                writer.print(" = ")
                writer.print(value)
                writer.print(String.format("L; // 0x%xL", value))
            }
            is Boolean -> {
                writer.print(" = ")
                writer.print(value)
                writer.print(";")
            }
            is Byte -> {
                writer.print(" = ")
                writer.print(value)
                writer.print("; // 0x")
                writer.print(Integer.toHexString(value.toInt()))
            }
            is Short -> {
                writer.print(" = ")
                writer.print(value)
                writer.print("; // 0x")
                writer.print(Integer.toHexString(value.toInt()))
            }
            is Float -> {
                writer.print(" = ")
                when {
                    value == Float.POSITIVE_INFINITY -> writer.print("(1.0f/0.0f);")
                    value == Float.NEGATIVE_INFINITY -> writer.print("(-1.0f/0.0f);")
                    java.lang.Float.isNaN(value) -> writer.print("(0.0f/0.0f);")
                    // Force MIN_NORMAL to use the String representation created by
                    // java.lang.Float.toString() before the bug fix in JDK 19  - see
                    // https://inside.java/2022/09/23/quality-heads-up/ for details.
                    value == java.lang.Float.MIN_NORMAL -> writer.format("1.17549435E-38f;", value)
                    else -> {
                        writer.print(value.toString())
                        writer.print("f;")
                    }
                }
            }
            is Double -> {
                writer.print(" = ")
                when {
                    value == Double.POSITIVE_INFINITY -> writer.print("(1.0/0.0);")
                    value == Double.NEGATIVE_INFINITY -> writer.print("(-1.0/0.0);")
                    java.lang.Double.isNaN(value) -> writer.print("(0.0/0.0);")
                    else -> {
                        writer.print(value.toString())
                        writer.print(";")
                    }
                }
            }
            is Char -> {
                writer.print(" = ")
                val intValue = value.code
                writer.print(intValue)
                writer.print("; // ")
                writer.print(
                    String.format("0x%04x '%s'", intValue, javaEscapeString(value.toString()))
                )
            }
            else -> {
                writer.print(';')
            }
        }
    }
}

fun javaEscapeString(str: String): String {
    var result = ""
    val n = str.length
    for (i in 0 until n) {
        val c = str[i]
        result +=
            when (c) {
                '\\' -> "\\\\"
                '\t' -> "\\t"
                '\b' -> "\\b"
                '\r' -> "\\r"
                '\n' -> "\\n"
                '\'' -> "\\'"
                '\"' -> "\\\""
                in ' '..'~' -> c
                else -> String.format("\\u%04x", c.code)
            }
    }
    return result
}

/**
 * Unescapes Java escape sequences in [str], throwing [IllegalArgumentException] if [str] contains
 * an invalid or incomplete escape sequence.
 */
fun javaUnescapeString(str: String): String =
    unescapeJavaString(str) { throw IllegalArgumentException(it) }!!
