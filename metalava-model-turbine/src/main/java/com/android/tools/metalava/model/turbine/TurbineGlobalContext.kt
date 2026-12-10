/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.tools.metalava.model.turbine

import com.android.tools.metalava.model.AnnotationItem
import com.android.tools.metalava.model.Item
import com.android.tools.metalava.model.TypeItem
import com.android.tools.metalava.model.item.DefaultCodebase
import com.android.tools.metalava.model.item.DefaultItemFactory
import com.android.tools.metalava.model.value.Value
import com.google.turbine.binder.bound.SourceTypeBoundClass
import com.google.turbine.binder.bound.TypeBoundClass
import com.google.turbine.binder.sym.ClassSymbol
import com.google.turbine.type.AnnoInfo

/** Global context that is shared between [TurbineCodebaseInitialiser] and [TurbineClassBuilder]. */
internal interface TurbineGlobalContext {
    /** The [DefaultCodebase] being built. */
    val codebase: DefaultCodebase

    /** Cache of [TurbineSourceFile]s. */
    val sourceFileCache: TurbineSourceFileCache

    /** Factory for creating [Item] implementations. */
    val itemFactory: DefaultItemFactory

    /** Factory for creating [AnnotationItem]s from [AnnoInfo] objects. */
    val annotationFactory: TurbineAnnotationFactory

    /** Factory for creating [Value]s from [TurbineValue]s. */
    val valueFactory: TurbineValueFactory

    /**
     * Provides support for creating [TypeItem]s.
     *
     * This cannot be used to create [TypeItem]s which may contain type variables.
     */
    val globalTypeItemFactory: TurbineTypeItemFactory

    /** True if comments should be read, false otherwise. */
    val allowReadingComments: Boolean
        get() = codebase.config.allowReadingComments

    /**
     * True if JEP 467 `///` Markdown documentation comments are enabled (`--java-source >= 23`).
     */
    val supportsMarkdownDocComments: Boolean

    /** Find the [TypeBoundClass] for the `ClassSymbol`. */
    fun typeBoundClassForSymbol(classSymbol: ClassSymbol): TypeBoundClass?

    /**
     * Get the qualified name, i.e. what would be used in an `import` statement, for [classSymbol].
     *
     * Uses [TypeBoundClass.owner] to distinguish nested class separators from literal `$`
     * characters in class identifiers, falling back to replacing `$` with `.` if a symbol cannot be
     * resolved in the environment.
     */
    fun qualifiedName(classSymbol: ClassSymbol): String {
        val binaryName = classSymbol.binaryName()
        if ('$' !in binaryName) {
            return binaryName.replace('/', '.')
        }
        val bound =
            typeBoundClassForSymbol(classSymbol)
                ?: return binaryName.replace('/', '.').replace('$', '.')
        val owner = bound.owner() ?: return binaryName.replace('/', '.')
        val ownerQualifiedName = qualifiedName(owner)
        val simpleName = binaryName.substring(owner.binaryName().length + 1)
        return "$ownerQualifiedName.$simpleName"
    }

    /**
     * Create a [FieldResolver] for resolving fields from within [classSymbol]/[typeBoundClass].
     *
     * Returns `null` if the [typeBoundClass] is not a [SourceTypeBoundClass]
     */
    fun createFieldResolver(
        classSymbol: ClassSymbol,
        typeBoundClass: TypeBoundClass,
    ): FieldResolver?
}
