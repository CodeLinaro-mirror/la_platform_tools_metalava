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

package com.android.tools.metalava.model.snapshot

import com.android.tools.metalava.model.ArrayTypeItem
import com.android.tools.metalava.model.ClassItem
import com.android.tools.metalava.model.ClassTypeItem
import com.android.tools.metalava.model.Codebase
import com.android.tools.metalava.model.LambdaTypeItem
import com.android.tools.metalava.model.PrimitiveTypeItem
import com.android.tools.metalava.model.TypeItem
import com.android.tools.metalava.model.TypeModifiers
import com.android.tools.metalava.model.TypeParameterScope
import com.android.tools.metalava.model.TypeTransformer
import com.android.tools.metalava.model.VariableTypeItem
import com.android.tools.metalava.model.WildcardTypeItem
import com.android.tools.metalava.model.type.ContextNullability
import com.android.tools.metalava.model.type.DefaultTypeItemFactory

/**
 * A [DefaultTypeItemFactory] whose underlying type is another model's [TypeItem] that this will
 * snapshot.
 *
 * TODO: Optimize by reusing them where possible as they are immutable.
 */
internal class SnapshotTypeItemFactory(
    private val codebase: Codebase,
    private val sourceCodebase: Codebase,
    typeParameterScope: TypeParameterScope = TypeParameterScope.empty,
    private val enclosingNonStaticClassNames: Set<String> = emptySet(),
) : DefaultTypeItemFactory<TypeItem, SnapshotTypeItemFactory>(typeParameterScope), TypeTransformer {

    /**
     * Construct a [SnapshotTypeItemFactory] suitable for creating types within [classItem].
     *
     * When [isStaticContext] is `false`, records the qualified names of [classItem] and any
     * non-static enclosing classes whose type parameters are implicitly in scope so
     * [transformOuterClassType] only aligns implicit outer type arguments on those enclosing
     * classes. When [isStaticContext] is `true` (e.g. for `static` members or `static` nested
     * classes), no enclosing class is considered an implicit outer-type-argument owner.
     *
     * [sourceCodebase] is the [Codebase] that owns the item being snapshotted (either the original
     * source codebase or a previously released codebase for reverted/restored items), so
     * [transformOuterClassType] compares outer class types against their originating outer class
     * declaration.
     */
    fun from(
        classItem: ClassItem?,
        isStaticContext: Boolean = false,
        sourceCodebase: Codebase = this.sourceCodebase,
    ): SnapshotTypeItemFactory {
        val scope = TypeParameterScope.from(classItem)
        val enclosingNames =
            if (isStaticContext || classItem == null) {
                emptySet()
            } else {
                buildSet {
                    var current: ClassItem? = classItem
                    while (current != null) {
                        add(current.qualifiedName())
                        current =
                            if (current.isClass() && !current.modifiers.isStatic()) {
                                current.containingClass()
                            } else {
                                null
                            }
                    }
                }
            }
        return if (
            scope.isEmpty() && enclosingNames.isEmpty() && sourceCodebase === this.sourceCodebase
        ) {
            this
        } else {
            SnapshotTypeItemFactory(codebase, sourceCodebase, scope, enclosingNames)
        }
    }

    override fun self() = this

    override fun createNestedFactory(scope: TypeParameterScope) =
        SnapshotTypeItemFactory(codebase, sourceCodebase, scope, enclosingNonStaticClassNames)

    override fun getType(
        underlyingType: TypeItem,
        contextNullability: ContextNullability,
        isVarArg: Boolean
    ) = underlyingType.transform(this)

    /**
     * Take a snapshot of the [TypeModifiers].
     *
     * Only the [TypeModifiers.annotations] is model and [Codebase] dependent. All the other parts
     * are model independent with no connection to a specific [Codebase]. So, this is reused as is
     * if there are no [TypeModifiers.annotations].
     */
    private fun TypeModifiers.snapshot() =
        if (annotations.isEmpty()) {
            this
        } else {
            TypeModifiers.create(
                annotations.map { it.snapshot(codebase) },
                nullability,
            )
        }

    override fun transform(typeItem: ArrayTypeItem) =
        TypeItem.createArrayType(
            typeItem.modifiers.snapshot(),
            typeItem.componentType.transform(this),
            typeItem.isVarargs,
        )

    override fun transform(typeItem: ClassTypeItem) =
        TypeItem.createClassType(
            typeItem.modifiers.snapshot(),
            typeItem.qualifiedName,
            typeItem.arguments.map { it.transform(this) },
            typeItem.outerClassType?.let { outer ->
                transformOuterClassType(
                    outer,
                    childIsNonStaticInner = isNonStaticInnerClassOf(typeItem, outer),
                )
            },
        )

    /**
     * Return `true` if [child] resolves to a non-static inner class directly enclosed by [outer] in
     * either [codebase] (snapshot) or [sourceCodebase].
     */
    private fun isNonStaticInnerClassOf(child: ClassTypeItem, outer: ClassTypeItem): Boolean {
        val childClass =
            codebase.findClass(child.qualifiedName)
                ?: sourceCodebase.findClass(child.qualifiedName)
                ?: return false
        return childClass.isClass() &&
            !childClass.modifiers.isStatic() &&
            childClass.containingClass()?.qualifiedName() == outer.qualifiedName
    }

    /**
     * Transform an enclosing [ClassTypeItem] of a nested class type.
     *
     * When a previously released outer class reverts or keeps changed type parameters relative to
     * [sourceCodebase] (e.g. `Box<T>` -> `Box`, `Box<T, U>` -> `Box<T>`, `Box<T>` -> kept `Box<T,
     * U>`, `Box<X>` -> kept `Box<T>`, or `Box` -> kept `Box<T>`), non-static inner classes and
     * their members may still carry an implicit `outerClassType` matching the outer class's
     * declaration in [sourceCodebase]. When [outer]'s arguments match `sourceOuterClass`'s own type
     * parameters (including empty arguments `0 -> N` only when [childIsNonStaticInner] is `true`)
     * and `snapshotOuterClass` has a different type parameter list, align the outer type arguments
     * with `snapshotOuterClass.typeParameterList` while still transforming explicit type arguments
     * normally.
     */
    private fun transformOuterClassType(
        outer: ClassTypeItem,
        childIsNonStaticInner: Boolean,
    ): ClassTypeItem {
        val arguments =
            if (
                outer.qualifiedName in enclosingNonStaticClassNames &&
                    (outer.arguments.isNotEmpty() || childIsNonStaticInner)
            ) {
                val sourceOuterClass = sourceCodebase.findClass(outer.qualifiedName)
                val snapshotOuterClass = codebase.findClass(outer.qualifiedName)
                if (
                    sourceOuterClass != null &&
                        snapshotOuterClass != null &&
                        outer.arguments.size == sourceOuterClass.typeParameterList.size &&
                        outer.arguments.withIndex().all { (index, arg) ->
                            val sourceTp = sourceOuterClass.typeParameterList[index]

                            // Match by name because both PSI (`PsiTypeItemFactory`) and Turbine
                            // resolve `VariableTypeItem` against the innermost
                            // `TypeParameterScope`, which can bind a shadowed `<T>` on a non-static
                            // member inside `Box<T>.Inner` to the member's own `T` rather than
                            // `Box`'s `T`; static and unrelated contexts are already excluded by
                            // `enclosingNonStaticClassNames`. Also accept exact identity with
                            // `snapshotOuterClass`'s type parameter when restored member types
                            // have already been remapped via `renamedClassTypeParameterMapping`.
                            // Known limitation: an explicit shadowed qualification such as
                            // `<T> void f(Box<T>.Inner x)` is also treated as implicit until
                            // type-parameter owner identity is preserved in the underlying models.
                            arg is VariableTypeItem &&
                                (arg.name == sourceTp.name() ||
                                    (index < snapshotOuterClass.typeParameterList.size &&
                                        arg.asTypeParameter ===
                                            snapshotOuterClass.typeParameterList[index]))
                        } &&
                        (snapshotOuterClass.typeParameterList.size !=
                            sourceOuterClass.typeParameterList.size ||
                            snapshotOuterClass.typeParameterList
                                .zip(sourceOuterClass.typeParameterList)
                                .any { (snapTp, sourceTp) -> snapTp.name() != sourceTp.name() })
                ) {
                    val origArgsByName =
                        outer.arguments.associateBy { (it as VariableTypeItem).name }
                    snapshotOuterClass.typeParameterList.map { snapTp ->
                        val origArg = origArgsByName[snapTp.name()]
                        if (origArg != null) {
                            TypeItem.createVariableType(origArg.modifiers.snapshot(), snapTp)
                        } else {
                            snapTp.type()
                        }
                    }
                } else {
                    outer.arguments.map { it.transform(this) }
                }
            } else if (outer.arguments.isNotEmpty()) {
                outer.arguments.map { it.transform(this) }
            } else {
                emptyList()
            }
        return TypeItem.createClassType(
            outer.modifiers.snapshot(),
            outer.qualifiedName,
            arguments,
            outer.outerClassType?.let { grandOuter ->
                transformOuterClassType(
                    grandOuter,
                    childIsNonStaticInner = isNonStaticInnerClassOf(outer, grandOuter),
                )
            },
        )
    }

    override fun transform(typeItem: LambdaTypeItem): LambdaTypeItem {
        val jvmClassType = typeItem.asJvmClassType()
        return TypeItem.createLambdaType(
            typeItem.modifiers.snapshot(),
            jvmClassType.qualifiedName,
            jvmClassType.arguments.map { it.transform(this) },
            jvmClassType.outerClassType?.transform(this),
            typeItem.isSuspend,
            typeItem.receiverType?.transform(this),
            typeItem.parameterTypes.map { it.transform(this) },
            typeItem.returnType.transform(this),
        )
    }

    override fun transform(typeItem: PrimitiveTypeItem) =
        TypeItem.createPrimitiveType(typeItem.modifiers.snapshot(), typeItem.kind)

    override fun transform(typeItem: VariableTypeItem) =
        TypeItem.createVariableType(
            typeItem.modifiers.snapshot(),
            typeParameterScope.getTypeParameter(typeItem.name),
        )

    override fun transform(typeItem: WildcardTypeItem) =
        TypeItem.createWildcardType(
            typeItem.modifiers.snapshot(),
            typeItem.extendsBound?.transform(this),
            typeItem.superBound?.transform(this),
        )
}
