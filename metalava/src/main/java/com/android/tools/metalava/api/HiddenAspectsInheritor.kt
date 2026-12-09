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

package com.android.tools.metalava.api

import com.android.tools.metalava.model.ArrayTypeItem
import com.android.tools.metalava.model.CallableItem
import com.android.tools.metalava.model.ClassItem
import com.android.tools.metalava.model.ClassTypeItem
import com.android.tools.metalava.model.Codebase
import com.android.tools.metalava.model.FieldItem
import com.android.tools.metalava.model.FilterPredicate
import com.android.tools.metalava.model.LambdaTypeItem
import com.android.tools.metalava.model.MethodItem
import com.android.tools.metalava.model.PrimitiveTypeItem
import com.android.tools.metalava.model.SelectableItem
import com.android.tools.metalava.model.SkeletonClassItem
import com.android.tools.metalava.model.TypeItem
import com.android.tools.metalava.model.TypeParameterBindings
import com.android.tools.metalava.model.TypeParameterItem
import com.android.tools.metalava.model.VariableTypeItem
import com.android.tools.metalava.model.WildcardTypeItem
import java.util.IdentityHashMap

/**
 * Inherit aspects of the API that would otherwise be hidden.
 *
 * Includes:
 * * Concrete methods from a public class' hidden super classes that are implementing methods in
 *   public interfaces.
 * * Public interfaces that are implemented by hidden super classes of public classes.
 *
 * @param codebase the [Codebase] on which this will operate.
 * @param filterEmit determines which [SelectableItem] are part of the target API surface.
 * @param filterReference determines which [SelectableItem]s are part of the target API surface or
 *   any API surface it extends.
 */
class HiddenAspectsInheritor(
    private val codebase: Codebase,
    private val filterEmit: FilterPredicate,
    private val filterReference: FilterPredicate,
) {
    private val reporter = codebase.reporter

    private val packages = codebase.getPackages()

    /** Inherit hidden aspects of the API. */
    fun inheritHiddenAspects() {
        val allClasses = packages.allClasses()

        inheritHiddenInterfacesAndConcreteClasses(allClasses)

        inheritHiddenConstants(allClasses)
    }

    /**
     * For each [ClassItem] in [allClasses], inherit hidden interfaces and concrete methods that
     * implement public interface methods from any of their hidden super types.
     */
    private fun inheritHiddenInterfacesAndConcreteClasses(allClasses: Sequence<ClassItem>) {
        // Visit all the concrete classes checking to see whether it should inherit any hidden
        // methods or interfaces.
        val visited = UniqueClassItemSet()
        for (classItem in allClasses) {
            // If it is not a class, i.e. an interface, etc., then ignore it.
            if (!classItem.isClass) continue

            inheritHiddenInterfacesAndConcreteMethods(classItem, visited)
        }
    }

    /**
     * For [ClassItem], inherit hidden interfaces and concrete methods that implement public
     * interface methods from any of its hidden super types.
     */
    private fun inheritHiddenInterfacesAndConcreteMethods(
        cls: ClassItem,
        visited: UniqueClassItemSet,
    ) {
        // If already visited this class then ignore it. Otherwise, remember that this was visited.
        if (cls in visited) return
        visited.add(cls)

        // If it has no super class then ignore it.
        val superClass =
            effectiveSuperClassForHiddenAspects(cls, allowHiddenForReverted = true) ?: return

        // If the class is not going to be emitted then do not inherit any methods into it.
        if (!filterEmit.test(cls)) return

        // Make sure that the super class has inherited the methods and interfaces.
        inheritHiddenInterfacesAndConcreteMethods(superClass, visited)

        val allSuperClasses = effectiveAllSuperClassesForHiddenAspects(cls)
        val hiddenSuperClasses =
            allSuperClasses.filter {
                !filterReference.test(it) && !it.selectedApi.revert && !it.isJavaLangObject()
            }

        if (hiddenSuperClasses.none()) { // not missing any implementation methods
            return
        }

        inheritConcreteMethodsFromHiddenClasses(
            cls,
            hiddenSuperClasses,
            allSuperClasses,
        )
        if (cls.selectedApi.revertItem == null) {
            inheritInterfacesFromHiddenSuperClasses(cls, hiddenSuperClasses)
        }
    }

    /**
     * Add any interfaces in the API (as determined by [filterReference]) from [hiddenSuperClasses]
     * to [cls].
     *
     * e.g. if `PublicClass` class extends `HiddenClass` and `HiddenClass` implements
     * `PublicInterface` then it will make `PublicClass` implement `PublicInterface`.
     */
    private fun inheritInterfacesFromHiddenSuperClasses(
        cls: ClassItem,
        hiddenSuperClasses: List<ClassItem>,
    ) {
        // Keep track of the interface types. If any new interfaces are added then this will be
        // stored in [cls].
        var interfaceTypes: MutableSet<ClassTypeItem>? = null

        // Iterate over all the hidden super classes.
        for (hiddenSuperClass in hiddenSuperClasses) {
            // For each hidden super class iterate over its interfaces.
            for (interfaceType in hiddenSuperClass.effectiveInterfaceTypes()) {
                // For each interface type resolve it, ignoring it if it cannot be resolved.
                val interfaceClass = interfaceType.resolveClass(codebase) ?: continue

                // Ignore interfaces that are not part of the API.
                if (!filterReference.test(interfaceClass)) continue

                // Initialize the collections of interface types.
                if (interfaceTypes == null) {
                    interfaceTypes = cls.interfaceTypes.toMutableSet()
                }

                // If necessary rewrite a generic interface type to use the correct type parameters.
                // e.g. given:
                //     public class StringContainer extends HiddenContainer<String> { ... }
                //     @Hide public interface HiddenContainer<T> implements Container<T> { ... }
                //     public interface Container<T> { ... }
                //
                // Then this will result in:
                //     public class StringContainer
                //         extends HiddenContainer<String>
                //         implements Container>String> { ... }
                //
                if (interfaceClass.hasTypeParameters) {
                    val mapping = cls.effectiveMapTypeVariables(hiddenSuperClass)
                    if (mapping.isNotEmpty()) {
                        val mappedType = interfaceType.convertType(mapping)
                        interfaceTypes.add(mappedType)
                        continue
                    }
                }

                // Add the interface type to the set owned by the class.
                interfaceTypes.add(interfaceType)
            }
        }

        if (interfaceTypes != null) {
            // Store the mutable list of interface types in the class.
            cls.setInterfaceTypes(interfaceTypes.toList())
        }
    }

    /**
     * Inherit concrete method implementations of public interface methods that are implemented in
     * hidden classes and so will not otherwise be included in the API.
     */
    private fun inheritConcreteMethodsFromHiddenClasses(
        cls: ClassItem,
        hiddenSuperClasses: List<ClassItem>,
        superClasses: List<ClassItem>,
    ) {
        // Also generate stubs for any methods we would have inherited from abstract parents
        // All methods from super classes that (1) aren't overridden in this class already, and
        // (2) are overriding some method that is in a public interface accessible from this class.
        // Note that we can't just call method.superMethods() to and see whether any of their
        // containing classes are among our target APIs because it's possible that the super class
        // doesn't actually implement the interface, but still provides a matching signature for the
        // interface. Instead, we'll look through all of our interface methods and look for
        // potential overrides.
        val inheritableMethods = MethodItemSet()
        for (interfaceClass in effectiveVisibleInterfaces(cls)) {
            for (method in interfaceClass.methods) {
                inheritableMethods.add(method)
            }
        }

        // Also add in any abstract methods from public super classes
        val publicSuperClasses =
            superClasses.filter { filterEmit.test(it) && !it.isJavaLangObject() }
        for (superClass in publicSuperClasses) {
            val effectiveSuperClass =
                (superClass.selectedApi.revertItem as? ClassItem) ?: superClass
            for (method in effectiveSuperClass.methods) {
                if (!method.modifiers.isAbstract || !method.modifiers.isPublicOrProtected) {
                    continue
                }
                inheritableMethods.add(method)
            }
        }

        // Also add in any concrete public methods from hidden super classes
        for (superClass in hiddenSuperClasses) {
            // Determine if there is a non-hidden class between the superClass and this class.
            // If non-hidden classes are found, don't include the methods for this hiddenSuperClass,
            // as it will already have been included in a previous super class
            val includeHiddenSuperClassMethods =
                !superClasses
                    // Search from this class up to, but not including the superClass.
                    .takeWhile { currentClass -> currentClass != superClass }
                    // Find any class that is not hidden.
                    .any { currentClass -> !hiddenSuperClasses.contains(currentClass) }

            if (!includeHiddenSuperClassMethods) {
                continue
            }

            // Match DefaultMethodItem.duplicate(cls) so hidden-type checks evaluate the same
            // substituted types (respecting @FlaggedApi reversion) that will actually be emitted.
            val typeVariableMap =
                if (!superClass.hasTypeVariablesInScope()) {
                    emptyMap()
                } else if (codebase.containsRevertedItem) {
                    cls.effectiveMapTypeVariables(superClass).ifEmpty {
                        cls.mapTypeVariables(superClass)
                    }
                } else {
                    cls.mapTypeVariables(superClass)
                }
            for (method in superClass.methods) {
                if (method.modifiers.isAbstract || !method.modifiers.isPublic) {
                    continue
                }

                if (method.hasHiddenType(typeVariableMap)) {
                    continue
                }

                inheritableMethods.add(method)
            }
        }

        // Find all methods that are inherited from these classes into our class (making sure that
        // we don't have duplicates, e.g. a method defined by one inherited class and then
        // overridden by another closer one). map from method name to super methods overriding our
        // interfaces
        val inheritedMethods = MethodItemSet()

        for (superClass in hiddenSuperClasses) {
            for (method in superClass.methods) {
                val modifiers = method.modifiers
                if (!modifiers.isPrivate && !modifiers.isAbstract) {
                    if (inheritableMethods.containsMatchingMethod(method)) {
                        inheritedMethods.add(method)
                    }
                }
            }
        }

        // Remove any methods that are overriding any of our existing methods
        for (method in cls.methods) {
            inheritedMethods.removeMatchingMethods(method)
        }

        // Next remove any overrides among the remaining super methods (e.g. one method from a
        // hidden parent is overriding another method from a more distant hidden parent).
        inheritedMethods.values.forEach { methods ->
            if (methods.size >= 2) {
                for (candidate in ArrayList(methods)) {
                    for (superMethod in candidate.allSuperMethods()) {
                        methods.remove(superMethod)
                    }
                }
            }
        }

        // Add all the existing methods in the class to the set of existing methods.
        val existingMethods = MethodItemSet()
        for (method in cls.methods) {
            existingMethods.add(method)
        }

        // We're now left with concrete methods in hidden parents that are implementing methods in
        // public interfaces that are listed in this class. Create stubs for them:
        inheritedMethods.values.flatten().forEach {
            // Copy the method from the hidden class that is not part of the API into the class that
            // is part of the API.
            val method = it.duplicate(cls)
            /* Insert comment marker: This is useful for debugging purposes but doesn't
               belong in the stub
            method.documentation = "// Inlined stub from hidden parent class ${it.containingClass().qualifiedName()}\n" +
                    method.documentation
             */

            // If we already have an override of this method, do not add it to the methods list
            if (existingMethods.containsMatchingMethod(method)) {
                return@forEach
            }

            // Skip duplicated methods excluded by reversion: whenever `method` itself is reverted
            // (either by inheriting reversion from `cls` — such as methods from a newly added
            // hidden superclass introduced under a reverted flag — or via `@FlaggedApi` on the
            // hidden superclass method of an unannotated subclass), skip it if it is hidden by
            // reversion or if its `revertItem` was synthesized from an ancestor (e.g., an inherited
            // `default` or `abstract` interface method not directly declared on the previously
            // released class). Non-reverted `@RemovedFromApi` methods on a direct non-reverted
            // hidden superclass have `method.selectedApi.revert == false` and are preserved.
            val skipBecauseReverted =
                method.selectedApi.revert &&
                    (!filterReference.test(method) ||
                        (method.selectedApi.revertItem as? MethodItem)?.inheritedFrom != null)
            if (skipBecauseReverted) {
                return@forEach
            }

            val runtimeDesc = it.internalDesc()
            val stubDesc = method.internalDesc()
            if (filterEmit.test(method) && runtimeDesc != stubDesc) {
                // This is problematic primarily for the platform where we use stubs, and the
                // generated method in the android.jar won't actually exist at runtime.
                // While we don't use stubs in AndroidX, this can still cause compat issues because
                // the current.txt (which will show the equivalent of stubDesc) won't actually match
                // the ABI of the library (because call sites will reference runtimeDesc).
                reporter.report(
                    ApiAnalysisIssues.INHERIT_CHANGES_SIGNATURE,
                    it,
                    "Explicitly override $it in $cls, or hide it in ${it.containingClass};" +
                        " it cannot be implicitly inherited as API from the hidden super class" +
                        " because that would change its erased signature from $runtimeDesc to" +
                        " $stubDesc, and cause failures at runtime.",
                )
            }

            cls.addMethod(method)

            // Make sure that the same method is not added from multiple super classes.
            existingMethods.add(method)
        }
    }

    /**
     * Returns whether this callable has any types in its signature (after applying
     * [typeVariableMap]) that do not match [filterReference].
     */
    private fun CallableItem.hasHiddenType(typeVariableMap: TypeParameterBindings): Boolean {
        val visited = mutableSetOf<TypeParameterItem>()

        for (parameter in parameters) {
            if (parameter.type.hasHiddenType(typeVariableMap, visited)) return true
        }

        if (returnType.hasHiddenType(typeVariableMap, visited)) return true

        for (typeParameter in typeParameterList) {
            if (typeParameter.hasHiddenBounds(typeVariableMap, visited)) return true
        }

        for (throwsType in throwsTypes) {
            if (throwsType.hasHiddenType(typeVariableMap, visited)) return true
        }

        return false
    }

    /**
     * Checks if any bound of this [TypeParameterItem] references a hidden class, tracking [visited]
     * type parameters to avoid infinite recursion on cyclic (F-bounded) type bounds.
     */
    private fun TypeParameterItem.hasHiddenBounds(
        typeVariableMap: TypeParameterBindings,
        visited: MutableSet<TypeParameterItem>,
    ): Boolean {
        if (!visited.add(this)) return false
        return typeBounds.any { it.hasHiddenType(typeVariableMap, visited) }
    }

    /** Checks if there is a reference to a hidden class anywhere in the type. */
    private fun TypeItem.hasHiddenType(
        typeVariableMap: TypeParameterBindings,
        visited: MutableSet<TypeParameterItem>,
    ): Boolean {
        return when (this) {
            is PrimitiveTypeItem -> false
            is ArrayTypeItem -> componentType.hasHiddenType(typeVariableMap, visited)
            is ClassTypeItem ->
                resolveClass(codebase)?.let { !filterReference.test(it) } == true ||
                    outerClassType?.hasHiddenType(typeVariableMap, visited) == true ||
                    arguments.any { it.hasHiddenType(typeVariableMap, visited) }
            is LambdaTypeItem ->
                receiverType?.hasHiddenType(typeVariableMap, visited) == true ||
                    parameterTypes.any { it.hasHiddenType(typeVariableMap, visited) } ||
                    returnType.hasHiddenType(typeVariableMap, visited)
            is VariableTypeItem -> {
                val mappedType = typeVariableMap[asTypeParameter]
                if (mappedType != null) {
                    mappedType.hasHiddenType(emptyMap(), visited)
                } else {
                    asTypeParameter.hasHiddenBounds(typeVariableMap, visited)
                }
            }
            is WildcardTypeItem ->
                extendsBound?.hasHiddenType(typeVariableMap, visited) == true ||
                    superBound?.hasHiddenType(typeVariableMap, visited) == true
            else -> throw IllegalStateException("Unrecognized type: $this")
        }
    }

    /**
     * For each [ClassItem] in [allClasses], inherit hidden interfaces and concrete methods that
     * implement public interface methods from any of their hidden super types.
     */
    private fun inheritHiddenConstants(allClasses: Sequence<ClassItem>) {
        // Visit all the concrete classes checking to see whether it should inherit any hidden
        // methods or interfaces.
        for (classItem in allClasses) {
            // If it is not a class, i.e. an interface, etc., then ignore it.
            if (!classItem.isClass) continue

            inheritHiddenConstants(classItem)
        }
    }

    /** Return true if this is a public constant. */
    private fun FieldItem.isPublicConstant() =
        modifiers.isStatic && modifiers.isFinal && modifiers.isPublic

    /** Add inherited hidden constants, if any, from [superTypeClass] to [targetClassItem]. */
    private fun FieldItemSet.addInheritedHiddenConstantsFromSuperType(
        targetClassItem: ClassItem,
        superTypeClass: ClassItem,
    ) {
        // Do not inherit fields from classes that are in the API or were hidden by @FlaggedApi
        // reversion (whose unreleased constants must not be inlined as if the type were @hide).
        if (filterReference.test(superTypeClass) || superTypeClass.selectedApi.revert) return

        for (fieldItem in superTypeClass.fields) {
            // If the field is a public constant then try and inherit it into this class.
            if (fieldItem.isPublicConstant()) {
                // Create a duplicate of the field in this class.
                val duplicate = fieldItem.duplicate(targetClassItem)

                // Only add it if it is going to be part of the API. This will prevent any fields
                // which are explicitly hidden from being included in the API.
                if (filterReference.test(duplicate)) {
                    add(duplicate)
                }
            }
        }
    }

    /** Inherit hidden constants into [cls], if necessary. */
    private fun inheritHiddenConstants(cls: ClassItem) {
        // Do not inherit fields into classes that are not in the API or `java.lang.Object`.
        if (!filterReference.test(cls) || cls.isJavaLangObject()) return

        // Find the first super class of this class which is not hidden. This class should not
        // add any fields that will be added to that class. May be `null` if the effective
        // superclass walk stops early at a completely reverted intermediate superclass.
        val closestNonHiddenAncestor =
            effectiveAllSuperClassesForHiddenAspects(cls).firstOrNull { filterReference.test(it) }

        // Compute the set of fields to be inherited.
        val inheritedFields =
            FieldItemSet()
                .apply {
                    // Compute the set of interfaces from which this class could inherit constants.
                    // That is all the interfaces this class implements (directly, or indirectly)
                    // minus those implemented (directly or indirectly) by its closest, non-hidden
                    // ancestor (if any).
                    val ancestorInterfaces =
                        if (closestNonHiddenAncestor != null) {
                            effectiveAllInterfacesForHiddenAspects(
                                closestNonHiddenAncestor,
                                allowHiddenForReverted = false,
                            )
                        } else {
                            emptySet()
                        }
                    val extraInterfaces =
                        effectiveAllInterfacesForHiddenAspects(
                            cls,
                            allowHiddenForReverted = true,
                        ) - ancestorInterfaces

                    // Add fields from the interfaces first so they can be overridden by those from
                    // the super class if necessary.
                    for (interfaceClass in extraInterfaces) {
                        addInheritedHiddenConstantsFromSuperType(cls, interfaceClass)
                    }

                    // Super class fields override interface fields.
                    effectiveSuperClassForHiddenAspects(cls, allowHiddenForReverted = true)?.let {
                        superClass ->
                        addInheritedHiddenConstantsFromSuperType(cls, superClass)
                    }

                    // Remove any fields that conflict with the current class fields.
                    for (fieldItem in cls.fields) {
                        remove(fieldItem)
                    }
                }
                .values

        // Add the inherited fields to this class.
        for (fieldItem in inheritedFields) {
            (cls as SkeletonClassItem).addField(fieldItem)
        }
    }

    /**
     * Return the direct superclass of [cls] for hidden-aspects inheritance.
     *
     * When [cls] reverts to a previously released declaration (`selectedApi.revertItem != null`),
     * [ClassItem.effectiveSuperClass] returns the previously released superclass from a signature
     * file, which omits `@hide` and package-private intermediate superclasses. When
     * [allowHiddenForReverted] is `true` and [cls] directly extends a non-reverted hidden
     * superclass whose first visible ancestor still matches the reverted superclass, preserve that
     * hidden superclass so previously released members from `@hide` bases are still inlined onto
     * [cls] before annotation extraction and doc analysis. For ancestors above the starting class
     * (`allowHiddenForReverted == false`), always use the reverted superclass so subclasses of a
     * reverted class cannot reach into hidden superclasses introduced under a reverted flag.
     */
    private fun effectiveSuperClassForHiddenAspects(
        cls: ClassItem,
        allowHiddenForReverted: Boolean,
    ): ClassItem? {
        if (cls.selectedApi.revert && cls.selectedApi.revertItem == null) {
            return null
        }
        val oldClass = cls.selectedApi.revertItem as? ClassItem ?: return cls.superClass
        val oldSuperClass = oldClass.superClassType?.resolveClass(codebase)
        if (!allowHiddenForReverted) {
            return oldSuperClass
        }
        val sourceSuperClass = cls.superClass ?: return oldSuperClass
        if (
            filterReference.test(sourceSuperClass) ||
                sourceSuperClass.isJavaLangObject() ||
                sourceSuperClass.selectedApi.revert
        ) {
            return oldSuperClass
        }

        // Walk past genuine hidden superclasses to find the closest visible or reverted ancestor in
        // source.
        var ancestor: ClassItem? = sourceSuperClass
        while (
            ancestor != null && !filterReference.test(ancestor) && !ancestor.isJavaLangObject()
        ) {
            if (ancestor.selectedApi.revert) {
                return oldSuperClass
            }
            ancestor = ancestor.superClass
        }
        val sameVisibleSuper =
            ((ancestor == null || ancestor.isJavaLangObject()) &&
                (oldSuperClass == null || oldSuperClass.isJavaLangObject())) ||
                ancestor?.qualifiedName == oldSuperClass?.qualifiedName
        return if (sameVisibleSuper) sourceSuperClass else oldSuperClass
    }

    /**
     * Return all effective superclasses of [cls] for hidden-aspects inheritance, preserving a
     * direct non-reverted hidden superclass chain on [cls] itself while using reverted supertypes
     * for reverted ancestors, guarded against mixed-flag supertype inversion cycles.
     */
    private fun effectiveAllSuperClassesForHiddenAspects(cls: ClassItem): List<ClassItem> {
        val result = mutableListOf<ClassItem>()
        val visited = UniqueClassItemSet()
        visited.add(cls)
        var current = effectiveSuperClassForHiddenAspects(cls, allowHiddenForReverted = true)
        while (current != null && current !in visited) {
            visited.add(current)
            result.add(current)
            current = effectiveSuperClassForHiddenAspects(current, allowHiddenForReverted = false)
        }
        return result
    }

    /**
     * Collect all API-visible interfaces reachable from [cls] without climbing past the first
     * visible superclass (matching [ClassItem.allInterfaceTypes]), while respecting `@FlaggedApi`
     * reversion on [cls] and its supertypes.
     */
    private fun effectiveVisibleInterfaces(cls: ClassItem): Set<ClassItem> {
        val interfaces = LinkedHashSet<ClassItem>()
        val visited = UniqueClassItemSet()

        fun collect(current: ClassItem) {
            if (current in visited) return
            visited.add(current)

            // For a reverted class, `effectiveInterfaceTypes()` already contains the exact set of
            // previously released visible interfaces (including any flattened from `@hide`
            // superclasses), so do not climb into hidden source superclasses that may have been
            // added under the reverted flag.
            if (current.selectedApi.revertItem == null) {
                val superClass = current.superClass
                if (
                    superClass != null &&
                        !filterReference.test(superClass) &&
                        !superClass.selectedApi.revert &&
                        !superClass.isJavaLangObject()
                ) {
                    collect(superClass)
                }
            }

            for (interfaceType in current.effectiveInterfaceTypes()) {
                val itf = interfaceType.resolveClass(codebase) ?: continue
                if (filterReference.test(itf)) {
                    if (itf.isInterface) {
                        interfaces.add(itf)
                    }
                    collect(itf)
                } else if (!itf.selectedApi.revert) {
                    collect(itf)
                }
            }
        }

        collect(cls)
        return interfaces
    }

    /**
     * Collect all effective interfaces reachable from [cls] (including hidden interfaces for
     * constant inheritance), skipping types completely hidden by `@FlaggedApi` reversion.
     */
    private fun effectiveAllInterfacesForHiddenAspects(
        cls: ClassItem,
        allowHiddenForReverted: Boolean,
    ): Set<ClassItem> {
        val interfaces = LinkedHashSet<ClassItem>()
        val visited = UniqueClassItemSet()

        fun collect(current: ClassItem, allowHidden: Boolean) {
            if (current in visited) return
            visited.add(current)

            if (current.isInterface) {
                interfaces.add(current)
            }

            effectiveSuperClassForHiddenAspects(current, allowHiddenForReverted = allowHidden)
                ?.let { superClass ->
                    if (filterReference.test(superClass) || !superClass.selectedApi.revert) {
                        collect(superClass, allowHidden = false)
                    }
                }

            for (interfaceType in current.effectiveInterfaceTypes()) {
                val itf = interfaceType.resolveClass(codebase) ?: continue
                if (filterReference.test(itf) || !itf.selectedApi.revert) {
                    collect(itf, allowHidden = false)
                }
            }

            // When `current` reverts to a previously released declaration, its
            // `effectiveInterfaceTypes()` come from the signature file and omit non-reverted
            // `@hide` or package-private interfaces. Traverse those hidden interfaces from source
            // when `allowHidden` is `true` so previously released constants are still inherited.
            if (allowHidden && current.selectedApi.revertItem != null) {
                for (interfaceType in current.interfaceTypes) {
                    val itf = interfaceType.resolveClass(codebase) ?: continue
                    if (!filterReference.test(itf) && !itf.selectedApi.revert) {
                        collect(itf, allowHidden = false)
                    }
                }
            }
        }

        collect(cls, allowHidden = allowHiddenForReverted)
        return interfaces
    }
}

/**
 * A set of [MethodItem]s.
 *
 * This is implemented as a [MutableMap] from the [MethodItem.name] to the list of [MethodItem]s
 * with that name.
 */
private typealias MethodItemSet = HashMap<String, MutableList<MethodItem>>

/**
 * Add a method to the set.
 *
 * This does not check to see if the [MethodItem] exists already so it is possible that it will
 * contain duplicate methods.
 */
private fun MethodItemSet.add(method: MethodItem) {
    val name = method.name
    val list = computeIfAbsent(name) { mutableListOf() }
    list.add(method)
}

/**
 * Check to see whether the set contains a method that matches [method] as determined by
 * [MethodItem.matches].
 */
private fun MethodItemSet.containsMatchingMethod(method: MethodItem): Boolean {
    val name = method.name
    val list = this[name] ?: return false
    for (existing in list) {
        if (method.matches(existing)) {
            return true
        }
    }
    return false
}

/** Remove any method that matches [method] as determined by [MethodItem.matches]. */
private fun MethodItemSet.removeMatchingMethods(method: MethodItem) {
    val name = method.name
    val list = this[name] ?: return
    val iterator = list.listIterator()
    while (iterator.hasNext()) {
        val existing = iterator.next()
        if (method.matches(existing)) {
            iterator.remove()
        }
    }
}

/**
 * A set of [FieldItem]s.
 *
 * This is implemented as a [MutableMap] from the [FieldItem.name] to the [FieldItem] with that
 * name.
 */
private typealias FieldItemSet = HashMap<String, FieldItem>

/**
 * Add a field to the set.
 *
 * This does not check to see if the [FieldItem] exists already so it is possible that it will
 * replace an existing field.
 */
private fun FieldItemSet.add(field: FieldItem) {
    this[field.name] = field
}

/** Remove a field from the set. */
private fun FieldItemSet.remove(field: FieldItem) {
    remove(field.name)
}

/** A set of unique [ClassItem]s matched by their identity. */
private typealias UniqueClassItemSet = IdentityHashMap<ClassItem, Unit>

/** Check to see if this [UniqueClassItemSet] contains [element]. */
private operator fun UniqueClassItemSet.contains(element: ClassItem): Boolean = containsKey(element)

/** Add [element] to this [UniqueClassItemSet]. */
private fun UniqueClassItemSet.add(element: ClassItem) {
    put(element, Unit)
}
