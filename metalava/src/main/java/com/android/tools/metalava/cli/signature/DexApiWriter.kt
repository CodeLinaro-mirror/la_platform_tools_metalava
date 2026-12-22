/*
 * Copyright (C) 2018 The Android Open Source Project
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

package com.android.tools.metalava.cli.signature

import com.android.tools.metalava.api.model.ApiCallable
import com.android.tools.metalava.api.model.ApiClass
import com.android.tools.metalava.api.model.ApiField
import com.android.tools.metalava.api.model.isConstructor
import java.io.Writer

/** Writes DEX-format class, constructor, method, and field signatures for streamed [ApiClass]es. */
internal class DexApiWriter(
    /** Destination character writer receiving newline-terminated DEX signature lines. */
    private val writer: Writer,
) {
    /** Emits DEX signatures for [cls] and all of its constructors, methods, and fields. */
    fun writeClass(cls: ApiClass) {
        val classDescriptor = "L${cls.jvmInternalName};"
        writer.write(classDescriptor)
        writer.write("\n")

        for (constructor in cls.constructors) {
            writeCallable(classDescriptor, constructor)
        }

        for (method in cls.methods) {
            writeCallable(classDescriptor, method)
        }

        for (field in cls.fields) {
            writeField(classDescriptor, field)
        }
    }

    /**
     * Emits a single DEX descriptor line for a constructor or method owned by [classDescriptor].
     */
    private fun writeCallable(classDescriptor: String, callable: ApiCallable) {
        writer.write(classDescriptor)
        writer.write("->")
        writer.write(if (callable.isConstructor) "<init>" else callable.name)
        writer.write("(")
        for (parameter in callable.parameters) {
            writer.write(parameter.type.jvmDescriptor)
        }
        writer.write(")")
        if (callable.isConstructor) {
            writer.write("V")
        } else {
            writer.write(callable.returnType.jvmDescriptor)
        }
        writer.write("\n")
    }

    /** Emits a single DEX descriptor line for a field or enum constant in [classDescriptor]. */
    private fun writeField(classDescriptor: String, field: ApiField) {
        writer.write(classDescriptor)
        writer.write("->")
        writer.write(field.name)
        writer.write(":")
        writer.write(field.type.jvmDescriptor)
        writer.write("\n")
    }
}
