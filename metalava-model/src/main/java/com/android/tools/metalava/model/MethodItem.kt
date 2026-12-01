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

import com.android.tools.metalava.api.model.ApiMethod
import com.android.tools.metalava.model.value.LegacyValueFormatter
import com.android.tools.metalava.model.value.StringValue
import com.android.tools.metalava.model.value.Value

@MetalavaApi
interface MethodItem : CallableItem, InheritableItem, PossiblyPropertyRelated, ApiMethod {
    override val hasTypeParameters: Boolean
        get() = typeParameterList.isNotEmpty()

    /**
     * The property this method is an accessor for; inverse of [PropertyItem.getter] and
     * [PropertyItem.setter]
     *
     * Overridden to provide more specific documentation.
     */
    override var property: PropertyItem?

    override val effectivelyDeprecated: Boolean
        get() =
            originallyDeprecated ||
                containingClass().effectivelyDeprecated ||
                // Accessors inherit deprecation from their properties. Uses originallyDeprecated to
                // prevent a cycle because effectivelyDeprecated on the property checks the getter.
                // Also prevents deprecation from propagating getter -> property -> setter.
                property?.originallyDeprecated == true

    @Deprecated(
        message =
            "There is no point in calling this method on MethodItem as it always returns false",
        ReplaceWith("")
    )
    override fun isConstructor() = false

    /** Returns true if this method is a Kotlin extension method */
    fun isExtensionMethod(): Boolean

    /** Returns the super methods that this method is overriding */
    fun superMethods(): List<MethodItem>

    override fun findCorrespondingItemIn(
        codebase: Codebase,
        superMethods: Boolean,
        duplicate: Boolean,
    ): MethodItem? {
        val correspondingClassItem = containingClass().findCorrespondingItemIn(codebase)
        val correspondingMethodItem =
            correspondingClassItem?.findMethod(
                this,
                includeSuperClasses = superMethods,
                includeInterfaces = superMethods,
            )
        return if (
            correspondingMethodItem != null &&
                duplicate &&
                correspondingMethodItem.containingClass() !== correspondingClassItem
        )
            correspondingMethodItem.duplicate(correspondingClassItem)
        else correspondingMethodItem
    }

    fun allSuperMethods(): Sequence<MethodItem> {
        val original = superMethods().firstOrNull() ?: return emptySequence()
        return generateSequence(original) { item ->
            val superMethods = item.superMethods()
            superMethods.firstOrNull()
        }
    }

    /**
     * If this method requires override in the child class to prevent error when compiling the stubs
     */
    @Deprecated("This property should not be accessed directly.") var _requiresOverride: Boolean?

    /**
     * If this method is inherited from a super class (typically via [duplicate]) this property
     * points to the original [MethodItem] it was duplicated from.
     */
    override val inheritedFromItem: MethodItem?

    /**
     * Duplicates this method item.
     *
     * Override to specialize the return type.
     */
    override fun duplicate(targetContainingClass: ClassItem): MethodItem

    /**
     * Find the first super method matching [predicate], guarding against supertype cycles without
     * allocating when a direct super method matches or there are no super methods.
     */
    fun findPredicateSuperMethod(predicate: FilterPredicate?): MethodItem? {
        val superMethods = superMethods()
        if (superMethods.isEmpty()) {
            return null
        }
        for (method in superMethods) {
            if (predicate.testOrTrue(method)) {
                return method
            }
        }

        val visited = hashSetOf(this)
        for (method in superMethods) {
            if (visited.add(method)) {
                val found = method.findPredicateSuperMethod(predicate, visited)
                if (found != null) {
                    return found
                }
            }
        }

        return null
    }

    /** Cycle-safe recursive helper for [findPredicateSuperMethod]. */
    private fun findPredicateSuperMethod(
        predicate: FilterPredicate?,
        visited: MutableSet<MethodItem>,
    ): MethodItem? {
        val superMethods = superMethods()
        for (method in superMethods) {
            if (method !in visited && predicate.testOrTrue(method)) {
                return method
            }
        }

        for (method in superMethods) {
            if (visited.add(method)) {
                val found = method.findPredicateSuperMethod(predicate, visited)
                if (found != null) {
                    return found
                }
            }
        }

        return null
    }

    /**
     * Returns the super methods that this method overrides in the effective (post-revert) supertype
     * hierarchy of its containing class.
     *
     * Unlike [superMethods], when this method's containing class or an ancestor class is being
     * reverted to a previously released [ClassItem] (`selectedApi.revertItem`), this follows that
     * previously released class's superclass and interfaces (resolved in [codebase]) rather than
     * supertypes introduced only by the reverted change.
     */
    fun effectiveSuperMethods(): List<MethodItem> {
        if (modifiers.isPrivate() || modifiers.isStatic()) {
            return emptyList()
        }

        // Only start from `inheritedFrom` when it remains reachable in `containingClass`'s
        // effective hierarchy; otherwise a supertype reversion on `containingClass` or an
        // intermediate ancestor detached `inheritedFrom`, so traverse from `containingClass`.
        val containingClass = containingClass()
        val inherited = inheritedFrom
        val startingClass =
            if (
                inherited != null &&
                    if (inherited.isInterface()) {
                        inherited in containingClass.effectiveAllInterfaces()
                    } else {
                        inherited in containingClass.effectiveAllSuperClasses()
                    }
            ) {
                inherited
            } else {
                containingClass
            }
        val visitedClasses = HashSet<ClassItem>()
        val visitedInterfaces =
            HashSet<ClassItem>().apply {
                add(startingClass)
                add(containingClass)
            }
        return buildSet {
                appendEffectiveSuperMethods(
                    this,
                    startingClass,
                    containingClass,
                    visitedClasses,
                    visitedInterfaces,
                )
            }
            .toList()
    }

    /**
     * Append the effective super methods of this method from [cls]'s post-revert hierarchy to
     * [methods].
     */
    private fun appendEffectiveSuperMethods(
        methods: MutableSet<MethodItem>,
        cls: ClassItem,
        containingClass: ClassItem,
        visitedClasses: MutableSet<ClassItem>,
        visitedInterfaces: MutableSet<ClassItem>,
    ) {
        if (!visitedClasses.add(cls)) return
        cls.effectiveSuperClass()?.let { superClass ->
            if (superClass in visitedClasses || superClass === containingClass) return@let
            val superMethod = findEffectiveMatchingMethod(superClass)
            if (superMethod == null) {
                appendEffectiveSuperMethods(
                    methods,
                    superClass,
                    containingClass,
                    visitedClasses,
                    visitedInterfaces,
                )
            } else if (!superMethod.modifiers.isPrivate() && !superMethod.modifiers.isStatic()) {
                methods.add(superMethod)
            }
        }
        appendEffectiveSuperMethodsFromInterfaces(methods, cls, visitedInterfaces)
    }

    /**
     * Append the effective super methods of this method from [cls]'s post-revert interface
     * hierarchy to [methods].
     */
    private fun appendEffectiveSuperMethodsFromInterfaces(
        methods: MutableSet<MethodItem>,
        cls: ClassItem,
        visitedInterfaces: MutableSet<ClassItem>,
    ) {
        for (itf in cls.effectiveInterfaceTypes()) {
            val itfClass = itf.resolveClass(codebase) ?: continue
            if (!visitedInterfaces.add(itfClass)) continue
            val superMethod = findEffectiveMatchingMethod(itfClass)
            if (superMethod != null) {
                if (!superMethod.modifiers.isPrivate() && !superMethod.modifiers.isStatic()) {
                    methods.add(superMethod)
                }
            } else {
                appendEffectiveSuperMethodsFromInterfaces(methods, itfClass, visitedInterfaces)
            }
        }
    }

    /**
     * Find a method directly declared on [cls] matching this method, resolving generic type
     * variable bindings along the effective (post-revert) hierarchy.
     */
    private fun findEffectiveMatchingMethod(cls: ClassItem): MethodItem? =
        cls.methods().firstOrNull { candidate -> matchesEffectiveCandidate(candidate) }

    /**
     * Check whether [candidate] declared on an effective supertype matches this method, using
     * [ClassItem.effectiveMapTypeVariables] for generic parameter substitution.
     */
    private fun matchesEffectiveCandidate(candidate: MethodItem): Boolean {
        if (candidate.name() != name()) return false
        if (candidate.targetLanguages.intersect(targetLanguages).isEmpty()) return false

        val parameters1 = candidate.parameters()
        val parameters2 = parameters()
        if (parameters1.size != parameters2.size) return false

        val equalComparator =
            when (candidate.targetLanguages) {
                TargetLanguageSet.KOTLIN_ONLY -> TypeComparator.NULLABILITY_AWARE
                else -> TypeComparator.IGNORE_NULLABILITY
            }
        var typeVariableMap: TypeParameterBindings? = null

        for (i in parameters1.indices) {
            val parameter1Type = parameters1[i].type()
            val parameter2Type = parameters2[i].type()
            if (equalComparator.compare(parameter1Type, parameter2Type)) continue
            if (TypeComparator.ERASED.compare(parameter1Type, parameter2Type)) {
                if (TargetLanguage.BYTECODE in candidate.targetLanguages) {
                    continue
                } else if (
                    TypeComparator.FLATTENED_WILDCARDS.compare(parameter1Type, parameter2Type)
                ) {
                    continue
                }
            }

            val map =
                typeVariableMap
                    ?: containingClass()
                        .effectiveMapTypeVariables(candidate.containingClass())
                        .also { typeVariableMap = it }
            val convertedType = parameter1Type.convertType(map)
            if (!equalComparator.compare(convertedType, parameter2Type)) return false
        }
        return true
    }

    /**
     * Like [findPredicateSuperMethod], but traverses [effectiveSuperMethods] so methods from
     * supertypes removed by `@FlaggedApi` reversion are ignored, guarding against cycles in
     * mixed-flag graphs.
     */
    fun findEffectivePredicateSuperMethod(predicate: FilterPredicate?): MethodItem? =
        findEffectivePredicateSuperMethod(predicate, HashSet())

    /** Recursive helper for [findEffectivePredicateSuperMethod] tracking [visited] methods. */
    private fun findEffectivePredicateSuperMethod(
        predicate: FilterPredicate?,
        visited: MutableSet<MethodItem>,
    ): MethodItem? {
        if (!visited.add(this)) return null
        val superMethods = effectiveSuperMethods()
        for (method in superMethods) {
            if (predicate.testOrTrue(method)) {
                return method
            }
        }

        for (method in superMethods) {
            val found = method.findEffectivePredicateSuperMethod(predicate, visited)
            if (found != null) {
                return found
            }
        }

        return null
    }

    override fun accept(visitor: ItemVisitor) {
        visitor.visit(this)
    }

    companion object {
        /**
         * Checks whether [method] overrides [superMethod] by checking whether their parameter
         * counts match and their erased parameter types match.
         */
        fun overridesMethod(
            method: MethodItem,
            superMethod: MethodItem,
        ): Boolean {
            val parameters1 = method.parameters()
            val parameters2 = superMethod.parameters()
            if (parameters1.size != parameters2.size) {
                return false
            }
            for (i in parameters1.indices) {
                val pt1 = parameters1[i].type().toErasedTypeString()
                val pt2 = parameters2[i].type().toErasedTypeString()
                if (pt1 != pt2) {
                    return false
                }
            }
            return true
        }

        /**
         * Compare two types to see if they are considered the same.
         *
         * Same means, functionally equivalent at both compile time and runtime.
         *
         * TODO: Compare annotations to see for example whether you've refined the nullness policy;
         *   if so, that should be included
         */
        private fun sameType(
            t1: TypeItem,
            t2: TypeItem,
            addAdditionalOverrides: Boolean,
        ): Boolean {
            // Compare the types in two ways.
            // 1. It should probably use `TypeComparator.STRICT` which includes everything that is
            //    present in the type (structure, nullability, and type-use annotations) apart from
            //    type parameter bounds. This is needed to preserve methods that change annotations,
            //    e.g. adding `@NonNull`, which are significant to the API. However, for legacy
            //    reasons it is using `TypeComparator.IGNORE_NULLABILITY` to preserve legacy
            //    behavior and reduce churn in API signature files.
            // 2. Comparing their erased types which takes into account type parameter bounds but
            //    ignores annotations and generic types. Comparing erased types will retain more
            //    methods overrides in the signature file so only do it when adding additional
            //    overrides.
            return TypeComparator.IGNORE_NULLABILITY.compare(t1, t2) &&
                (!addAdditionalOverrides || TypeComparator.ERASED.compare(t1, t2))
        }

        /**
         * Return `true` if [method] has an equivalent API signature to [superMethod] for override
         * elision purposes.
         *
         * @param method the overriding method to check.
         * @param superMethod the overridden ancestor method.
         * @param addAdditionalOverrides whether erased types are also compared so overrides needed
         *   for text stubs are retained.
         * @param superModifiers the modifier list to compare against [method]'s modifiers; defaults
         *   to [superMethod]'s own modifiers.
         */
        fun sameSignature(
            method: MethodItem,
            superMethod: MethodItem,
            addAdditionalOverrides: Boolean,
            superModifiers: BaseModifierList = superMethod.modifiers,
        ): Boolean {
            // If the return types differ, override it (e.g. parent implements clone(),
            // subclass overrides with more specific return type)
            if (
                !sameType(
                    method.returnType(),
                    superMethod.returnType(),
                    addAdditionalOverrides = addAdditionalOverrides
                )
            ) {
                return false
            }

            if (
                method.effectivelyDeprecated != superMethod.effectivelyDeprecated &&
                    !method.effectivelyDeprecated
            ) {
                return false
            }

            // Compare modifier lists; note that here we need to
            // skip modifiers that don't apply in compat mode if set
            if (!method.modifiers.equivalentTo(method, superModifiers)) {
                return false
            }

            val parameterList1 = method.parameters()
            val parameterList2 = superMethod.parameters()

            if (parameterList1.size != parameterList2.size) {
                return false
            }

            assert(parameterList1.size == parameterList2.size)
            for (i in parameterList1.indices) {
                val p1 = parameterList1[i]
                val p2 = parameterList2[i]
                val pt1 = p1.type()
                val pt2 = p2.type()

                if (!sameType(pt1, pt2, addAdditionalOverrides)) {
                    return false
                }
            }

            // Also compare throws lists
            val throwsList12 = method.throwsTypes()
            val throwsList2 = superMethod.throwsTypes()

            if (throwsList12.size != throwsList2.size) {
                return false
            }

            assert(throwsList12.size == throwsList2.size)
            for (i in throwsList12.indices) {
                val p1 = throwsList12[i]
                val p2 = throwsList2[i]
                val pt1 = p1.toTypeString()
                val pt2 = p2.toTypeString()
                if (pt1 != pt2) { // assumes throws lists are sorted!
                    return false
                }
            }

            return true
        }
    }

    /**
     * Check whether this method is a synthetic enum method.
     *
     * i.e. `getEntries()` from Kotlin and `values()` and `valueOf(String)` from both Java and
     * Kotlin.
     */
    fun isEnumSyntheticMethod(): Boolean {
        if (!containingClass().isEnum()) return false
        val parameters = parameters()
        return when (parameters.size) {
            0 -> name().let { name -> name == JAVA_ENUM_VALUES || name == "getEntries" }
            1 -> name() == JAVA_ENUM_VALUE_OF && parameters[0].type().isString()
            else -> false
        }
    }

    /**
     * If annotation method, returns the legacy default value as a source expression.
     *
     * This is called `legacy` because this an old, inconsistent representation of the default value
     * that exposes implementation details. It will be replaced by a properly modelled value
     * representation.
     */
    fun legacyDefaultValue() =
        defaultValue?.let { value ->
            LegacyValueFormatter.ATTRIBUTE_DEFAULT_FORMATTER.format(value, this)
        } ?: ""

    /**
     * The optional default value of the method.
     *
     * Replacement for [legacyDefaultValue].
     *
     * The [Value] will be suitable for use as an annotation attribute value as specified by JLS
     * 9.6.1 (what this model calls "attributes", the JSL calls "elements"). That includes constant
     * fields.
     */
    val defaultValue: Value?

    /**
     * Whether this method is a getter/setter for an underlying Kotlin property (val/var).
     *
     * This should be the same as `property != null` but this may be called before [property] has
     * been initialized.
     */
    val isKotlinProperty: Boolean

    /** Whether this method is a getter for a [RecordComponentItem]. */
    val isRecordComponentGetter: Boolean

    override val isRecordComponentRelated: Boolean
        get() = isRecordComponentGetter

    override val recordComponentRelationship: String?
        get() = if (isRecordComponentRelated) "record component getter" else null

    /**
     * Determines if the method is a method that needs to be overridden in any child classes that
     * extend this [MethodItem] in order to prevent errors when compiling the stubs or the reverse
     * dependencies of stubs.
     *
     * @return Boolean value indicating whether the method needs to be overridden in the child
     *   classes
     */
    @Suppress("DEPRECATION")
    private fun requiresOverride(
        visiting: MutableSet<MethodItem>? = null,
        hitCycle: BooleanArray? = null,
    ): Boolean {
        _requiresOverride?.let {
            return it
        }
        val active = visiting ?: hashSetOf()
        if (!active.add(this)) {
            hitCycle?.set(0, true)
            return false
        }

        val localHitCycle = BooleanArray(1)
        val result =
            try {
                computeRequiresOverride(active, localHitCycle)
            } finally {
                active.remove(this)
            }
        if (localHitCycle[0]) {
            hitCycle?.set(0, true)
        } else {
            _requiresOverride = result
        }
        return result
    }

    /**
     * Compute whether this method requires an override in subclasses, tracking active ancestors in
     * [visiting] and recording any cycle back-edge in [hitCycle] so acyclic diamond subtrees still
     * memoize `_requiresOverride` accurately.
     */
    private fun computeRequiresOverride(
        visiting: MutableSet<MethodItem>,
        hitCycle: BooleanArray,
    ): Boolean {
        val isVisible = selectedApi.itemApiVariants.isNotEmpty()

        // When the method is a concrete, non-default method, its overriding method is not required
        // to be shown in the signature file.
        return if (!modifiers.isAbstract() && !modifiers.isDefault()) {
            false
        } else if (superMethods().isEmpty()) {
            // If the method is abstract and is not overriding any parent methods,
            // it requires override in the child class if it is visible
            isVisible
        } else {
            // If the method is abstract and is overriding any visible parent methods:
            // it needs to be overridden if:
            // - it is visible or
            // - all super methods are either java.lang.Object method or requires override
            isVisible ||
                superMethods().all {
                    it.containingClass().isJavaLangObject() ||
                        it.requiresOverride(visiting, hitCycle)
                }
        }
    }

    /**
     * Filter [superInterfaceMethods] to the leaf interface method of each unique superinterface
     * hierarchy, falling back to [superInterfaceMethods] if every candidate participates in a
     * mutual superinterface cycle.
     */
    private fun getUniqueSuperInterfaceMethods(
        superInterfaceMethods: List<MethodItem>,
    ): List<MethodItem> {
        val visitCountMap = mutableMapOf<ClassItem, Int>()

        // Perform cycle-safe BFS on all super interfaces of each super interface method's
        // containing interface to determine the leaf interface of each unique hierarchy.
        superInterfaceMethods.forEach {
            val superInterface = it.containingClass()
            val visited = hashSetOf(superInterface)
            val queue = ArrayDeque<ClassItem>()
            queue.add(superInterface)
            while (queue.isNotEmpty()) {
                val s = queue.removeFirst()
                visitCountMap[s] = visitCountMap.getOrDefault(s, 0) + 1
                for (interfaceType in s.interfaceTypes()) {
                    val cls = interfaceType.resolveClass(codebase) ?: continue
                    if (visited.add(cls)) {
                        queue.add(cls)
                    }
                }
            }
        }

        // If visit count is greater than 1, it means the interface is within the hierarchy of
        // another method, thus filter out. Fall back to `superInterfaceMethods` if a mutual cycle
        // gives every candidate a visit count > 1.
        return superInterfaceMethods
            .filter { visitCountMap[it.containingClass()]!! == 1 }
            .ifEmpty { superInterfaceMethods }
    }

    /**
     * Determines if the method needs to be added to the signature file in order to prevent errors
     * when compiling the stubs or the reverse dependencies of the stubs.
     *
     * @return Boolean value indicating whether the method needs to be added to the signature file
     */
    fun isRequiredOverridingMethodForTextStub(): Boolean {
        return (containingClass().isClass() &&
            !modifiers.isAbstract() &&
            superMethods().isNotEmpty() &&
            superMethods().let {
                if (it.size == 1 && it.first().containingClass().isJavaLangObject()) {
                    // If the method is extending a java.lang.Object method,
                    // it only required override when it is directly (not transitively) overriding
                    // it and the signature differs (e.g. visibility or modifier
                    // changes)
                    !sameSignature(
                        this,
                        it.first(),
                        // This method is only called when add-additional-overrides=yes.
                        addAdditionalOverrides = true,
                    )
                } else {
                    // Since a class can extend a single class except Object,
                    // there is only one non-Object super class method at max.
                    val superClassMethods =
                        it.firstOrNull { superMethod ->
                            superMethod.containingClass().isClass() &&
                                !superMethod.containingClass().isJavaLangObject()
                        }

                    // Assume a class implements two interfaces A and B;
                    // A provides a default super method, and B provides an abstract super method.
                    // In such case, the child method is a required overriding method when:
                    // - A and B do not extend each other or
                    // - A is a super interface of B
                    // On the other hand, the child method is not a required overriding method when:
                    // - B is a super interface of A
                    // Given this, we should make decisions only based on the leaf interface of each
                    // unique hierarchy.
                    val uniqueSuperInterfaceMethods =
                        getUniqueSuperInterfaceMethods(
                            it.filter { superMethod -> superMethod.containingClass().isInterface() }
                        )

                    // If super method is non-null, whether this method is required
                    // is determined by whether the super method requires override.
                    // If super method is null, this method is required if there is a
                    // unique super interface that requires override.
                    superClassMethods?.requiresOverride()
                        ?: uniqueSuperInterfaceMethods.any { s -> s.requiresOverride() }
                }
            }) ||
            // To inherit methods with override-equivalent signatures
            // See https://docs.oracle.com/javase/specs/jls/se8/html/jls-9.html#jls-9.4.1.3
            (containingClass().isInterface() &&
                superMethods().count { it.modifiers.isAbstract() || it.modifiers.isDefault() } > 1)
    }

    /** If this method is annotated with [JvmName], returns the jvm name from the annotation. */
    fun findJvmNameFromAnnotation(): String? {
        val jvmNameAnnotation =
            modifiers.annotations().firstOrNull { it.qualifiedName == JVM_NAME } ?: return null
        return (jvmNameAnnotation.attributes.singleOrNull()?.value as? StringValue)?.underlyingValue
    }
}
