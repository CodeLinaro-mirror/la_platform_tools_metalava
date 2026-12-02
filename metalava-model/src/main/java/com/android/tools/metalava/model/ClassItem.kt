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

import com.android.tools.metalava.api.model.ApiClass
import com.android.tools.metalava.api.model.ApiClassKind
import com.android.tools.metalava.api.model.ApiTargetLanguage
import com.android.tools.metalava.model.annotation.AnnotationClass
import com.android.tools.metalava.model.scope.QualifiedNameScope

/**
 * Represents a {@link https://docs.oracle.com/javase/8/docs/api/java/lang/Class.html Class}
 *
 * If you need to model array dimensions or resolved type parameters, see {@link
 * com.android.tools.metalava.model.TypeItem} instead
 */
@MetalavaApi
interface ClassItem :
    ClassContentItem,
    SelectableItem,
    TypeParameterListOwner,
    ReferencableItem,
    // This is implemented because constructors cannot usually be referenced directly, e.g. in
    // imports of `new` expressions. Instead, the class is referenced giving access to its
    // constructors. Having ClassItem extend ReferencableCallableItem models that behavior.
    ReferencableCallableItem,
    QualifiedNameScope,
    ApiClass {
    override val qualifiedName: String
        get() = qualifiedName()

    override val simpleName: String
        get() = simpleName()

    override val fullName: String
        get() = fullName()

    override val kind: ApiClassKind
        get() = classKind.apiClassKind

    override val supportedTargetLanguages: Set<ApiTargetLanguage>
        get() = targetLanguages.toApiTargetLanguages()

    override val superClassType: ClassTypeItem?
        get() = superClassType()

    override val superClass: ClassItem?
        get() = superClass()

    override val interfaceTypes: List<ClassTypeItem>
        get() = interfaceTypes()

    override val constructors: List<ConstructorItem>
        get() = constructors()

    override val methods: List<MethodItem>
        get() = methods()

    override val fields: List<FieldItem>
        get() = fields()

    override val hasTypeParameters: Boolean
        get() = typeParameterList.isNotEmpty()

    override val containingPackage: PackageItem
        get() = containingPackage()

    override fun findField(fieldName: String): FieldItem? =
        findField(fieldName, includeSuperClasses = false, includeInterfaces = false)

    /**
     * The qualified name of a class. In class foo.bar.Outer.Inner, the qualified name is the whole
     * thing.
     */
    @MetalavaApi fun qualifiedName(): String

    /** The simple name of a class. In class foo.bar.Outer.Inner, the simple name is "Inner" */
    @MetalavaApi fun simpleName(): String

    /** The full name of a class. In class foo.bar.Outer.Inner, the full name is "Outer.Inner" */
    @MetalavaApi fun fullName(): String

    /** Is this a nested class? */
    @MetalavaApi fun isNestedClass() = containingClass() != null

    /** Is this a top level class? */
    fun isTopLevelClass(): Boolean = containingClass() == null

    /** This [ClassItem] and all of its nested classes, recursively */
    fun allClasses(): Sequence<ClassItem> {
        return sequenceOf(this).plus(nestedClasses().asSequence().flatMap { it.allClasses() })
    }

    override fun parent(): SelectableItem? = containingClass() ?: containingPackage()

    override val effectivelyDeprecated: Boolean
        get() = originallyDeprecated || containingClass()?.effectivelyDeprecated == true

    /**
     * Check if this [ClassItem] is accessible as part of an API.
     *
     * A class has API visibility if its own [modifiers] have [BaseModifierList.hasApiVisibility]
     * and any [containingClass] also has API visibility.
     */
    fun hasApiVisibility(): Boolean =
        modifiers.hasApiVisibility() && containingClass()?.hasApiVisibility() != false

    /** Returns the internal name of the class, as seen in bytecode */
    fun internalName(): String {
        var curr: ClassItem? = this
        while (curr?.containingClass() != null) {
            curr = curr.containingClass()
        }

        if (curr == null) {
            return fullName().replace('.', '$')
        }

        return curr.containingPackage().qualifiedName().replace('.', '/') +
            "/" +
            fullName().replace('.', '$')
    }

    /**
     * The super class of this class, if any.
     *
     * Interfaces always return `null` for this.
     */
    @MetalavaApi fun superClass() = superClassType()?.resolveClass(codebase)

    /** All super classes, if any, guarding against supertype cycles. */
    fun allSuperClasses(): Sequence<ClassItem> = sequence {
        var current = superClass() ?: return@sequence
        val visited = hashSetOf(this@ClassItem)
        while (visited.add(current)) {
            yield(current)
            current = current.superClass() ?: break
        }
    }

    /**
     * The super class type of this class, if any. The difference between this and [superClass] is
     * that the type reference can include type arguments; e.g. in "class MyList extends
     * List<String>" the super class is java.util.List and the super class type is
     * java.util.List<java.lang.String>.
     */
    @MetalavaApi fun superClassType(): ClassTypeItem?

    /**
     * A class is effectively sealed if it is either explicitly marked sealed, or is a class with no
     * publicly accessible constructors. For more information, see b/220960090
     */
    fun isEffectivelySealed(): Boolean {
        return modifiers.isSealed() ||
            (isClass() && constructors().none { it.selectedApi.itemApiVariants.isNotEmpty() })
    }

    /**
     * This stores only the direct classes that inherit from this class, and not any indirect
     * classes. This stores subclasses for only sealed classes and interfaces (for interfaces, it
     * stores all the classes that implement that interface)
     */
    fun sealedClassDirectSubclasses(): List<ClassItem>

    /** Returns true if this class extends the given class (includes self) */
    fun extends(qualifiedName: String): Boolean {
        var current: ClassItem = this
        var visited: MutableSet<ClassItem>? = null
        var steps = 0
        while (true) {
            if (current.qualifiedName() == qualifiedName) {
                return true
            }

            val superClass = current.superClass()
            if (superClass == null) {
                return when {
                    current.isEnum() -> qualifiedName == JAVA_LANG_ENUM
                    current.isAnnotationType() -> qualifiedName == JAVA_LANG_ANNOTATION
                    else -> qualifiedName == JAVA_LANG_OBJECT
                }
            }

            // Guard against supertype cycles (e.g. mixed-flag hierarchy inversions in reverted
            // snapshots) without allocating for typical acyclic hierarchies.
            if (++steps > 8) {
                val seen = visited ?: HashSet<ClassItem>().also { visited = it }
                if (!seen.add(superClass)) {
                    return false
                }
            }
            current = superClass
        }
    }

    /** Returns true if this class implements the given interface (includes self) */
    fun implements(qualifiedName: String): Boolean {
        if (qualifiedName() == qualifiedName) {
            return true
        }

        val visited = HashSet<ClassItem>()
        val queue = ArrayDeque<ClassItem>()
        visited.add(this)
        queue.add(this)
        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            for (itfType in current.interfaceTypes()) {
                val cls = itfType.resolveClass(current.codebase) ?: continue
                if (cls.qualifiedName() == qualifiedName) {
                    return true
                }
                if (visited.add(cls)) {
                    queue.add(cls)
                }
            }

            // Might be implementing via superclass
            current.superClass()?.let { superCls ->
                if (superCls.qualifiedName() == qualifiedName) {
                    return true
                }
                if (visited.add(superCls)) {
                    queue.add(superCls)
                }
            }
        }

        return false
    }

    /** Returns true if this class extends or implements the given class or interface */
    fun extendsOrImplements(qualifiedName: String): Boolean =
        extends(qualifiedName) || implements(qualifiedName)

    /** Any interfaces implemented by this class */
    @MetalavaApi fun interfaceTypes(): List<ClassTypeItem>

    /** The list of subclasses/subinterfaces permitted to extend this class. */
    val permitTypes: List<ClassTypeItem>

    /**
     * All classes and interfaces implemented (by this class and its super classes and the
     * interfaces themselves)
     */
    fun allInterfaces(): Sequence<ClassItem>

    /**
     * The effective super class type of this class after accounting for any `@FlaggedApi`
     * reversion.
     *
     * If this class is being reverted to a previously released [ClassItem]
     * (`selectedApi.revertItem`), returns that previously released class's [superClassType];
     * otherwise returns this class's [superClassType].
     */
    fun effectiveSuperClassType(): ClassTypeItem? {
        val oldClass = selectedApi.revertItem as? ClassItem
        return if (oldClass != null) oldClass.superClassType() else superClassType()
    }

    /**
     * The effective super class of this class in [codebase] after accounting for any `@FlaggedApi`
     * reversion.
     */
    fun effectiveSuperClass(): ClassItem? = effectiveSuperClassType()?.resolveClass(codebase)

    /**
     * All effective super classes of this class in [codebase] after accounting for any
     * `@FlaggedApi` reversion on this class or its ancestors.
     *
     * Guards against cycles that can arise when a hierarchy inversion spans mixed flag states.
     */
    fun effectiveAllSuperClasses(): Sequence<ClassItem> = sequence {
        val visited = HashSet<ClassItem>()
        visited.add(this@ClassItem)
        var superClass = effectiveSuperClass()
        while (superClass != null && visited.add(superClass)) {
            yield(superClass)
            superClass = superClass.effectiveSuperClass()
        }
    }

    /**
     * The effective direct interface types implemented by this class after accounting for any
     * `@FlaggedApi` reversion.
     */
    fun effectiveInterfaceTypes(): List<ClassTypeItem> {
        val oldClass = selectedApi.revertItem as? ClassItem
        return if (oldClass != null) oldClass.interfaceTypes() else interfaceTypes()
    }

    /**
     * All classes and interfaces implemented by this class and its effective supertypes in
     * [codebase] after accounting for any `@FlaggedApi` reversion.
     *
     * Deduplicates visited classes and guards against cycles in mixed-flag hierarchies.
     */
    fun effectiveAllInterfaces(): Sequence<ClassItem> = sequence {
        val visited = HashSet<ClassItem>()

        suspend fun SequenceScope<ClassItem>.visit(cls: ClassItem) {
            if (!visited.add(cls)) return
            if (cls.isInterface()) {
                yield(cls)
            }
            cls.effectiveSuperClass()?.let { superClass -> visit(superClass) }
            for (interfaceType in cls.effectiveInterfaceTypes()) {
                val itf = interfaceType.resolveClass(codebase) ?: continue
                visit(itf)
            }
        }

        visit(this@ClassItem)
    }

    /**
     * Any classes nested in this class, that includes inner classes which are just non-static
     * nested classes.
     */
    fun nestedClasses(): List<ClassItem>

    /** The constructors in this class */
    @MetalavaApi fun constructors(): List<ConstructorItem>

    /** The non-constructor methods in this class */
    @MetalavaApi fun methods(): List<MethodItem>

    /** The properties in this class */
    fun properties(): List<PropertyItem>

    /** The fields in this class */
    @MetalavaApi fun fields(): List<FieldItem>

    /** The members in this class: constructors, methods, properties, fields/enum constants */
    fun members(): Sequence<MemberItem> {
        return constructors()
            .asSequence()
            .plus(methods().asSequence())
            .plus(properties().asSequence())
            .plus(fields().asSequence())
    }

    val classKind: ClassKind

    /** Whether this class is an interface */
    fun isInterface() = classKind == ClassKind.INTERFACE

    /** Whether this class is an annotation type */
    fun isAnnotationType() = classKind == ClassKind.ANNOTATION_TYPE

    /** Whether this class is an enum */
    @MetalavaApi fun isEnum() = classKind == ClassKind.ENUM

    /** Whether this class is a regular class (not an interface, not an enum, etc) */
    fun isClass() = classKind == ClassKind.CLASS

    /**
     * Whether this class is a File Facade class, i.e. a `*Kt` class that contains declarations
     * which do not belong to a Kotlin class, e.g. top-level functions, properties, etc.
     */
    val isFileFacade: Boolean

    /**
     * Whether this class is a multi-file facade class, generated from Kotlin files annotated with
     * [JvmMultifileClass]. This can only be true when [isFileFacade] is true.
     */
    val isMultiFileClass: Boolean

    /**
     * The [RecordComponents] for this [ClassItem].
     *
     * A record class with no components and a non-record class will both have an empty
     * [RecordComponents] instance. If it is necessary to differentiate between them then the caller
     * must check whether [classKind] is [ClassKind.RECORD], or not.
     *
     * This is initialized on demand and must only be accessed after the [RecordComponentItem]s from
     * which it is constructed have been added to the class.
     */
    val recordComponents: RecordComponents

    override fun describe(capitalize: Boolean): String {
        val descriptor =
            if (classKind == ClassKind.TYPEALIAS) {
                if (capitalize) {
                    "Typealias"
                } else {
                    "typealias"
                }
            } else {
                if (capitalize) {
                    "Class"
                } else {
                    "class"
                }
            }
        return "$descriptor ${qualifiedName()}"
    }

    /** The containing class, for nested classes */
    @MetalavaApi override fun containingClass(): ClassItem?

    /** The containing package */
    override fun containingPackage(): PackageItem

    /** Gets the type for this class */
    override fun type(): ClassTypeItem

    override fun setType(type: TypeItem) =
        error("Cannot call setType(TypeItem) on PackageItem: $this")

    /** True if [freeze] has been called on this, false otherwise. */
    val frozen: Boolean

    /**
     * Freeze this [ClassItem] so it cannot be mutated.
     *
     * A frozen [ClassItem] cannot have new members (including nested classes) added or its
     * modifiers mutated.
     *
     * Freezing a [ClassItem] will also freeze its super types.
     */
    fun freeze()

    override fun findCorrespondingItemIn(
        codebase: Codebase,
        superMethods: Boolean,
        duplicate: Boolean,
    ) = codebase.findClass(qualifiedName())

    /** Returns true if this class has type parameters */
    fun hasTypeVariables(): Boolean

    /**
     * Returns true if this class or any non-static enclosing class whose type parameters are in
     * scope within this class has type parameters.
     */
    fun hasTypeVariablesInScope(): Boolean {
        var current: ClassItem? = this
        while (current != null) {
            if (current.hasTypeVariables()) return true
            current =
                if (current.isClass() && !current.modifiers.isStatic()) {
                    current.containingClass()
                } else {
                    null
                }
        }
        return false
    }

    fun isJavaLangObject(): Boolean {
        return qualifiedName() == JAVA_LANG_OBJECT
    }

    // Mutation APIs: Used to "fix up" the API hierarchy to only expose visible parts of the API.

    // This replaces the interface types implemented by this class
    fun setInterfaceTypes(interfaceTypes: List<ClassTypeItem>)

    override fun baselineElementId() = qualifiedName()

    override fun accept(visitor: ItemVisitor) {
        visitor.visit(this)
    }

    override fun equalsToItem(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ClassItem) return false

        return qualifiedName() == other.qualifiedName()
    }

    override fun hashCodeForItem(): Int {
        return qualifiedName().hashCode()
    }

    companion object {
        // Same as doclava1 (modulo the new handling when class names match)
        val comparator: Comparator<in ClassItem> = Comparator { o1, o2 ->
            val delta = o1.fullName().compareTo(o2.fullName())
            if (delta == 0) {
                o1.qualifiedName().compareTo(o2.qualifiedName())
            } else {
                delta
            }
        }

        /** A total ordering over [ClassItem] comparing [ClassItem.qualifiedName]. */
        private val qualifiedComparator: Comparator<ClassItem> =
            Comparator.comparing { it.qualifiedName() }

        /**
         * A comparator that orders [ClassItem]s by [ClassItem.qualifiedName], placing all
         * [ClassKind.TYPEALIAS] items after all non-typealias classes.
         */
        fun classNameSorterTypeAliasesLast(): Comparator<in ClassItem> =
            Comparator.comparing<ClassItem, Boolean> { it.classKind == ClassKind.TYPEALIAS }
                .thenComparing(qualifiedComparator)

        /**
         * The name used for a fake class which is a container for top level functions and
         * properties in a non-JVM API surface.
         */
        const val TOP_LEVEL_DECLARATION_FACADE_NAME = "\$TopLevelDeclarations"
    }

    /**
     * Searches for a method matching [template] in this class, optionally searching superclasses
     * and interfaces (guarding against supertype cycles).
     */
    fun findMethod(
        template: MethodItem,
        includeSuperClasses: Boolean = false,
        includeInterfaces: Boolean = false,
    ): MethodItem? {
        methods()
            .asSequence()
            .filter { it.matches(template) }
            .forEach {
                return it
            }

        if (!includeSuperClasses && !includeInterfaces) {
            return null
        }

        return findMethodInSupertypes(
            template = template,
            includeSuperClasses = includeSuperClasses,
            includeInterfaces = includeInterfaces,
            visited = hashSetOf(this),
        )
    }

    /** Cycle-safe recursive helper for [findMethod]. */
    private fun findMethodInSupertypes(
        template: MethodItem,
        includeSuperClasses: Boolean,
        includeInterfaces: Boolean,
        visited: MutableSet<ClassItem>,
    ): MethodItem? {
        if (includeSuperClasses) {
            superClass()?.let { superCls ->
                if (visited.add(superCls)) {
                    superCls
                        .methods()
                        .firstOrNull { it.matches(template) }
                        ?.let {
                            return it
                        }
                    superCls
                        .findMethodInSupertypes(template, true, includeInterfaces, visited)
                        ?.let {
                            return it
                        }
                }
            }
        }

        if (includeInterfaces) {
            for (itf in interfaceTypes()) {
                val cls = itf.resolveClass(codebase) ?: continue
                if (!visited.add(cls)) continue
                cls.methods()
                    .firstOrNull { it.matches(template) }
                    ?.let {
                        return it
                    }
                cls.findMethodInSupertypes(template, includeSuperClasses, true, visited)?.let {
                    return it
                }
            }
        }
        return null
    }

    /**
     * Finds a method matching the given method that satisfies the given predicate, considering all
     * methods defined on this class and its super classes
     */
    fun findPredicateMethodWithSuper(template: MethodItem, filter: FilterPredicate?): MethodItem? {
        val method = findMethod(template, true, true)
        if (method == null) {
            return null
        }
        if (filter == null || filter.test(method)) {
            return method
        }
        return method.findPredicateSuperMethod(filter)
    }

    fun findConstructor(template: ConstructorItem): ConstructorItem? {
        constructors()
            .asSequence()
            .filter { it.matches(template) }
            .forEach {
                return it
            }
        return null
    }

    /**
     * Searches for a field named [fieldName] in this class, optionally searching superclasses and
     * interfaces (guarding against supertype cycles).
     */
    fun findField(
        fieldName: String,
        includeSuperClasses: Boolean = false,
        includeInterfaces: Boolean = false,
    ): FieldItem? {
        val field = fields().firstOrNull { it.name() == fieldName }
        if (field != null) {
            return field
        }

        if (!includeSuperClasses && !includeInterfaces) {
            return null
        }

        return findFieldInSupertypes(
            fieldName = fieldName,
            includeSuperClasses = includeSuperClasses,
            includeInterfaces = includeInterfaces,
            visited = hashSetOf(this),
        )
    }

    /** Cycle-safe recursive helper for [findField]. */
    private fun findFieldInSupertypes(
        fieldName: String,
        includeSuperClasses: Boolean,
        includeInterfaces: Boolean,
        visited: MutableSet<ClassItem>,
    ): FieldItem? {
        if (includeSuperClasses) {
            superClass()?.let { superCls ->
                if (visited.add(superCls)) {
                    superCls
                        .fields()
                        .firstOrNull { it.name() == fieldName }
                        ?.let {
                            return it
                        }
                    superCls
                        .findFieldInSupertypes(fieldName, true, includeInterfaces, visited)
                        ?.let {
                            return it
                        }
                }
            }
        }

        if (includeInterfaces) {
            for (itf in interfaceTypes()) {
                val cls = itf.resolveClass(codebase) ?: continue
                if (!visited.add(cls)) continue
                cls.fields()
                    .firstOrNull { it.name() == fieldName }
                    ?.let {
                        return it
                    }
                cls.findFieldInSupertypes(fieldName, includeSuperClasses, true, visited)?.let {
                    return it
                }
            }
        }
        return null
    }

    /**
     * Searches for a property with the [template]'s name, receiver, and context parameters in the
     * class, including searching super classes and interfaces if specified (guarding against
     * supertype cycles).
     */
    fun findProperty(
        template: PropertyItem,
        includeSuperClasses: Boolean = false,
        includeInterfaces: Boolean = false,
    ): PropertyItem? {
        findDirectProperty(template)?.let {
            return it
        }

        if (!includeSuperClasses && !includeInterfaces) {
            return null
        }

        return findPropertyInSupertypes(
            template = template,
            includeSuperClasses = includeSuperClasses,
            includeInterfaces = includeInterfaces,
            visited = hashSetOf(this),
        )
    }

    /** Find a property declared directly on this class matching [template]. */
    private fun findDirectProperty(template: PropertyItem): PropertyItem? =
        properties().firstOrNull {
            it.name() == template.name() &&
                PropertyItem.equalReceivers(template.receiver, it.receiver) &&
                PropertyItem.equalContextParameters(
                    template.contextParameters,
                    it.contextParameters
                )
        }

    /** Cycle-safe recursive helper for [findProperty]. */
    private fun findPropertyInSupertypes(
        template: PropertyItem,
        includeSuperClasses: Boolean,
        includeInterfaces: Boolean,
        visited: MutableSet<ClassItem>,
    ): PropertyItem? {
        if (includeSuperClasses) {
            superClass()?.let { superCls ->
                if (visited.add(superCls)) {
                    superCls.findDirectProperty(template)?.let {
                        return it
                    }
                    superCls
                        .findPropertyInSupertypes(template, true, includeInterfaces, visited)
                        ?.let {
                            return it
                        }
                }
            }
        }

        if (includeInterfaces) {
            for (itf in interfaceTypes()) {
                val cls = itf.resolveClass(codebase) ?: continue
                if (!visited.add(cls)) continue
                cls.findDirectProperty(template)?.let {
                    return it
                }
                cls.findPropertyInSupertypes(template, includeSuperClasses, true, visited)?.let {
                    return it
                }
            }
        }
        return null
    }

    /**
     * Find the [MethodItem] in this.
     *
     * It will look for [MethodItem]s whose [MethodItem.name] is equal to [methodName].
     *
     * Out of those matching items it will select the first [MethodItem] which has bytecode as a
     * target language whose parameters match the supplied parameters string. Parameters are matched
     * against a candidate [MethodItem] as follows:
     * * The [parameters] string is split on `,` and trimmed and then each item in the list is
     *   matched with the corresponding [ParameterItem] in `candidate.parameters()` as follows:
     * * Everything after `<` is removed.
     * * The result is compared to the result of calling [TypeItem.toErasedTypeString]`(candidate)`
     *   on the [ParameterItem.type].
     *
     * If every parameter matches then the matched [MethodItem] is returned. If no `candidate`
     * matches then it returns 'null`.
     *
     * @param methodName the name of the method or [simpleName] if looking for constructors.
     * @param parameters the comma separated erased types of the parameters.
     */
    fun findBytecodeMethod(methodName: String, parameters: String) =
        methods().firstOrNull {
            it.name() == methodName &&
                TargetLanguage.BYTECODE in it.targetLanguages &&
                parametersMatch(it, parameters)
        }

    /**
     * Find the [ConstructorItem] in this.
     *
     * Out of those matching items it will select the first [ConstructorItem] which has bytecode as
     * a target language whose parameters match the supplied parameters string. Parameters are
     * matched against a candidate [ConstructorItem] as follows:
     * * The [parameters] string is split on `,` and trimmed and then each item in the list is
     *   matched with the corresponding [ParameterItem] in `candidate.parameters()` as follows:
     * * Everything after `<` is removed.
     * * The result is compared to the result of calling [TypeItem.toErasedTypeString]`(candidate)`
     *   on the [ParameterItem.type].
     *
     * If every parameter matches then the matched [ConstructorItem] is returned. If no `candidate`
     * matches then it returns 'null`.
     *
     * @param parameters the comma separated erased types of the parameters.
     */
    fun findBytecodeConstructor(parameters: String) =
        constructors().firstOrNull {
            TargetLanguage.BYTECODE in it.targetLanguages && parametersMatch(it, parameters)
        }

    private fun parametersMatch(callable: CallableItem, description: String): Boolean {
        val parameterStrings =
            description.splitToSequence(",").map(String::trim).filter(String::isNotEmpty).toList()
        val parameters = callable.parameters()
        if (parameters.size != parameterStrings.size) {
            return false
        }
        for (i in parameters.indices) {
            var parameterString = parameterStrings[i]
            val index = parameterString.indexOf('<')
            if (index != -1) {
                parameterString = parameterString.substring(0, index)
            }
            val parameter = parameters[i].type().toErasedTypeString()
            if (parameter != parameterString) {
                return false
            }
        }

        return true
    }

    /** Returns the corresponding source file, if any */
    override fun sourceFile(): SourceFile?

    /**
     * Get the [AnnotationClass] for this class.
     *
     * This must only be called when [ClassItem.classKind] is [ClassKind.ANNOTATION_TYPE].
     */
    val annotationClass: AnnotationClass

    /**
     * For a typealias, the underlying type for which this typealias is an alternative name. Null if
     * this is not a typealias.
     */
    val optionalAliasedType: TypeItem?

    /**
     * For a typealias, the underlying type for which this typealias is an alternative name
     *
     * This must only be called when [classKind] is [ClassKind.TYPEALIAS], and will throw an error
     * otherwise.
     */
    val aliasedType: TypeItem

    /**
     * Return superclass matching the given predicate. When a superclass doesn't match, we'll keep
     * crawling up the tree until we find someone who matches.
     */
    fun filteredSuperclass(predicate: FilterPredicate?): ClassItem? {
        val superClass = superClass() ?: return null
        return if (predicate.testOrTrue(superClass)) {
            superClass
        } else {
            superClass.filteredSuperclass(predicate)
        }
    }

    fun filteredSuperClassType(predicate: FilterPredicate?): ClassTypeItem? {
        var superClassType: ClassTypeItem? = superClassType() ?: return null
        var prev: ClassItem? = null
        while (superClassType != null) {
            val superClass = superClassType.resolveClass(codebase) ?: return null
            if (predicate.testOrTrue(superClass)) {
                if (prev == null || superClass == superClass()) {
                    // Direct reference; no need to map type variables
                    return superClassType
                }
                if (!superClassType.hasTypeArguments()) {
                    // No type variables - also no need for mapping
                    return superClassType
                }

                return superClassType.convertType(this, prev) as ClassTypeItem
            }

            prev = superClass
            superClassType = superClass.superClassType()
        }

        return null
    }

    /**
     * Return methods matching the given predicate. Forcibly includes local methods that override a
     * matching method in an ancestor class.
     */
    fun filteredMethods(
        predicate: FilterPredicate?,
        includeSuperClassMethods: Boolean = false
    ): Collection<MethodItem> {
        if (predicate == null && !includeSuperClassMethods) return methods()

        val methods = LinkedHashSet<MethodItem>()
        val visited = if (includeSuperClassMethods) hashSetOf(this) else null
        var current: ClassItem? = this
        while (current != null) {
            for (method in current.methods()) {
                if (
                    predicate.testOrTrue(method) ||
                        method.findPredicateSuperMethod(predicate) != null
                ) {
                    methods.remove(method)
                    methods.add(method)
                }
            }
            if (!includeSuperClassMethods) break
            val next = current.superClass()
            current = if (next != null && visited!!.add(next)) next else null
        }
        return methods
    }

    /**
     * Apply [predicate] to filter this [Sequence].
     *
     * If [predicate] is `null` then this method just returns this [Sequence], otherwise it passes
     * [predicate] to [Sequence.filter].
     */
    private fun <T : SelectableItem> Sequence<T>.selectableItemFilter(predicate: FilterPredicate?) =
        if (predicate == null) this else filter { predicate.test(it) }

    /** Returns the constructors that match the given predicate */
    fun filteredConstructors(predicate: FilterPredicate?) =
        constructors().asSequence().selectableItemFilter(predicate)

    /**
     * Return fields matching the given predicate. Also clones fields from ancestors that would
     * match had they been defined in this class.
     */
    fun filteredFields(predicate: FilterPredicate?) =
        fields().asSequence().selectableItemFilter(predicate)

    fun filteredInterfaceTypes(predicate: FilterPredicate?) =
        filteredInterfaceTypes(
            predicate,
            LinkedHashSet(),
            includeSelf = false,
            includeParents = false,
            target = this
        )

    fun allInterfaceTypes(predicate: FilterPredicate) =
        filteredInterfaceTypes(
            predicate,
            LinkedHashSet(),
            includeSelf = false,
            includeParents = true,
            target = this
        )

    /**
     * Collect interface types reachable from this class that match [predicate] into [types],
     * walking past filtered superclasses and superinterfaces while guarding against supertype
     * cycles via [visited].
     */
    private fun filteredInterfaceTypes(
        predicate: FilterPredicate?,
        types: LinkedHashSet<ClassTypeItem>,
        includeSelf: Boolean,
        includeParents: Boolean,
        target: ClassItem,
        visited: MutableSet<ClassItem> = HashSet(),
    ): Set<ClassTypeItem> {
        if (!visited.add(this)) return types
        if (predicate != null) {
            superClass()?.let { superClass ->
                if (!predicate.test(superClass)) {
                    superClass.filteredInterfaceTypes(
                        predicate,
                        types,
                        true,
                        includeParents,
                        target,
                        visited,
                    )
                }
            }
        }
        for (type in interfaceTypes()) {
            val cls = type.resolveClass(codebase) ?: continue
            if (predicate.testOrTrue(cls)) {
                if (hasTypeVariables() && type.hasTypeArguments()) {
                    val replacementMap = target.mapTypeVariables(this)
                    if (replacementMap.isNotEmpty()) {
                        val mapped = type.convertType(replacementMap)
                        types.add(mapped)
                        continue
                    }
                }
                types.add(type)
                if (includeParents) {
                    cls.filteredInterfaceTypes(
                        predicate,
                        types,
                        true,
                        includeParents,
                        target,
                        visited,
                    )
                }
            } else {
                cls.filteredInterfaceTypes(predicate, types, true, includeParents, target, visited)
            }
        }
        return types
    }

    /**
     * Creates a map of type parameters of the target class to the type variables substituted for
     * those parameters by this class.
     *
     * If this class is declared as `class A<X,Y> extends B<X,Y>`, and target class `B` is declared
     * as `class B<M,N>`, this method returns the map `{M->X, N->Y}`.
     *
     * There could be multiple intermediate classes between this class and the target class, and in
     * some cases we could be substituting in a concrete class, e.g. if this class is declared as
     * `class MyClass extends Parent<String,Number>` and target class `Parent` is declared as `class
     * Parent<M,N>` would return the map `{M->java.lang.String, N>java.lang.Number}`.
     *
     * The target class can be an interface. If the interface can be found through multiple paths in
     * the class hierarchy, this method returns the mapping from the first path found in terms of
     * declaration order. For instance, given declarations `class C<X, Y> implements I1<X>, I2<Y>`,
     * `interface I1<T1> implements Root<T1>`, `interface I2<T2> implements Root<T2>`, and
     * `interface Root<T>`, this method will return `{T->X}` as the mapping from `C` to `Root`, not
     * `{T->Y}`.
     *
     * For raw supertypes (direct or intermediate), each affected type parameter is mapped to its
     * erased bound ([TypeParameterItem.asErasedType]) per JLS 4.8. For non-static inner supertypes,
     * captured enclosing outer class type parameters are included in the mapping, preserving
     * implicitly captured enclosing type parameters for unqualified inner supertype references.
     */
    fun mapTypeVariables(target: ClassItem): TypeParameterBindings {
        // Optimize trying to map variables from a class to its self.
        if (this === target) return emptyMap()
        return mapTypeVariablesWithRaw(target, mutableSetOf()).first
    }

    /**
     * Cycle-safe helper for [mapTypeVariables] returning `(bindings, isRaw)`, where `isRaw` is
     * `true` when any supertype step along the resolved path from `this` to [target] is a raw type
     * per JLS 4.8.
     */
    private fun mapTypeVariablesWithRaw(
        target: ClassItem,
        visited: MutableSet<ClassItem>,
    ): Pair<TypeParameterBindings, Boolean> {
        if (this === target || !visited.add(this)) return Pair(emptyMap(), false)

        // Gather the supertypes to check for [target]. It is only possible for [target] to be found
        // in the class hierarchy through this class's interfaces if [target] is an interface.
        val candidates =
            if (target.isInterface()) {
                interfaceTypes() + superClassType()
            } else {
                listOf(superClassType())
            }

        for (superClassType in candidates.filterNotNull()) {
            // Get the class from the class type so that its type parameters can be accessed.
            val declaringClass = superClassType.resolveClass(codebase) ?: continue

            if (declaringClass.qualifiedName() == target.qualifiedName()) {
                // The target has been found, return the map directly.
                return mapTypeVariablesWithRaw(target, superClassType)
            } else {
                // This superClassType isn't target, but maybe it has target as a superclass.
                val (nextLevelMap, nextLevelRaw) =
                    declaringClass.mapTypeVariablesWithRaw(target, visited)
                if (nextLevelMap.isNotEmpty()) {
                    val (thisLevelMap, isRaw) =
                        mapTypeVariablesWithRaw(declaringClass, superClassType)
                    val linkedMap =
                        if (isRaw) {
                            // JLS 4.8: the supertypes of a raw type are the erasures of the
                            // supertypes of any parameterization of that generic type.
                            nextLevelMap.keys.associateWith { it.asErasedType() }
                        } else {
                            // Link the two maps by substituting intermediate type variables.
                            nextLevelMap.mapValues { (_, value) -> value.convertType(thisLevelMap) }
                        }
                    return Pair(linkedMap, isRaw || nextLevelRaw)
                }
            }
        }
        return Pair(emptyMap(), false)
    }

    /**
     * Like [mapTypeVariables], but traverses the effective (post-revert) supertype hierarchy via
     * [effectiveSuperClassType] and [effectiveInterfaceTypes], guarding against cycles in
     * mixed-flag graphs.
     */
    fun effectiveMapTypeVariables(target: ClassItem): TypeParameterBindings {
        if (this === target) return emptyMap()
        return effectiveMapTypeVariablesWithRaw(target, HashSet()).first
    }

    /**
     * Maps type parameters of [oldClass] (and any captured non-static enclosing outer classes,
     * walked in tandem with [currentClass]) to the corresponding [TypeParameterItem]s on
     * [currentClass], matching by name first and falling back to positional index.
     */
    private fun mapOldToCurrentTypeParameters(
        oldClass: ClassItem,
        currentClass: ClassItem,
    ): Map<TypeParameterItem, TypeParameterItem> = buildMap {
        var oldCls: ClassItem? = oldClass
        var curCls: ClassItem? = currentClass
        while (oldCls != null && curCls != null) {
            val oldParams = oldCls.typeParameterList
            val curParams = curCls.typeParameterList
            if (oldParams.isNotEmpty() && curParams.isNotEmpty()) {
                val currentByName = curParams.associateBy { it.name() }
                for ((index, oldParam) in oldParams.withIndex()) {
                    val currentParam = currentByName[oldParam.name()] ?: curParams.getOrNull(index)
                    if (currentParam != null) {
                        put(oldParam, currentParam)
                    }
                }
            }
            oldCls =
                if (oldCls.isClass() && !oldCls.modifiers.isStatic()) {
                    oldCls.containingClass()
                } else {
                    null
                }
            curCls =
                if (curCls.isClass() && !curCls.modifiers.isStatic()) {
                    curCls.containingClass()
                } else {
                    null
                }
        }
    }

    /**
     * Recursive helper for [effectiveMapTypeVariables] tracking [visited] classes to guard against
     * cycles and returning `(bindings, isRaw)` so JLS 4.8 raw supertype erasure applies across
     * reverted hierarchies.
     */
    private fun effectiveMapTypeVariablesWithRaw(
        target: ClassItem,
        visited: MutableSet<ClassItem>,
    ): Pair<TypeParameterBindings, Boolean> {
        if (this === target || !visited.add(this)) return Pair(emptyMap(), false)

        // When this class reverts to a previously released declaration, any type arguments on its
        // reverted supertype references use the previously released class's (and its captured
        // enclosing outer classes') type parameters; rebind them to this class's type parameters so
        // multi-level mapping links across codebases.
        val oldClass = selectedApi.revertItem as? ClassItem
        val oldToCurrentTypeParams: TypeParameterBindings =
            if (oldClass != null) {
                mapOldToCurrentTypeParameters(oldClass, this).mapValues { it.value.type() }
            } else {
                emptyMap()
            }

        fun mapStep(
            declaringClass: ClassItem,
            superClassType: ClassTypeItem,
            includeOldKeys: Boolean,
        ): Pair<TypeParameterBindings, Boolean> {
            val oldDeclaring =
                if (oldClass != null) {
                    (declaringClass.selectedApi.revertItem as? ClassItem)
                        ?: superClassType.resolveClass(oldClass.codebase)
                } else {
                    null
                }
            if (oldDeclaring == null) {
                return mapTypeVariablesWithRaw(
                    declaringClass,
                    superClassType,
                    useEffectiveHierarchy = true,
                )
            }
            val (rawBindings, isRaw) =
                mapTypeVariablesWithRaw(
                    oldDeclaring,
                    superClassType,
                    useEffectiveHierarchy = true,
                )
            val declaringParamMap = mapOldToCurrentTypeParameters(oldDeclaring, declaringClass)
            val mappedBindings = buildMap {
                for ((oldParam, value) in rawBindings) {
                    val convertedValue =
                        if (oldToCurrentTypeParams.isNotEmpty()) {
                            value.convertType(oldToCurrentTypeParams)
                        } else {
                            value
                        }
                    val currentParam = declaringParamMap[oldParam]
                    if (includeOldKeys) {
                        put(oldParam, convertedValue)
                        if (currentParam != null) {
                            put(currentParam, convertedValue)
                        }
                    } else {
                        put(currentParam ?: oldParam, convertedValue)
                    }
                }
            }
            return Pair(mappedBindings, isRaw)
        }

        val candidates =
            if (target.isInterface()) {
                effectiveInterfaceTypes() + effectiveSuperClassType()
            } else {
                listOf(effectiveSuperClassType())
            }

        for (rawSuperType in candidates.filterNotNull()) {
            val superClassType =
                if (oldToCurrentTypeParams.isNotEmpty()) {
                    rawSuperType.convertType(oldToCurrentTypeParams)
                } else {
                    rawSuperType
                }
            val declaringClass = superClassType.resolveClass(codebase) ?: continue

            if (declaringClass.qualifiedName() == target.qualifiedName()) {
                return mapStep(target, superClassType, includeOldKeys = false)
            } else {
                val (nextLevelMap, nextLevelRaw) =
                    declaringClass.effectiveMapTypeVariablesWithRaw(target, visited)
                if (nextLevelMap.isNotEmpty()) {
                    val (thisLevelMap, isRaw) =
                        mapStep(declaringClass, superClassType, includeOldKeys = true)
                    val linkedMap =
                        if (isRaw) {
                            // JLS 4.8: the supertypes of a raw type are the erasures of the
                            // supertypes of any parameterization of that generic type.
                            nextLevelMap.keys.associateWith { it.asErasedType() }
                        } else {
                            nextLevelMap.mapValues { (_, value) -> value.convertType(thisLevelMap) }
                        }
                    return Pair(linkedMap, isRaw || nextLevelRaw)
                }
            }
        }
        return Pair(emptyMap(), false)
    }

    /**
     * Creates a map between the type parameters of [declaringClass] (and any enclosing outer
     * classes captured by a non-static inner [declaringClass]) and the arguments of
     * [classTypeItem], together with whether [classTypeItem] is a raw type per JLS 4.8.
     *
     * When an enclosing outer class type has empty arguments on a non-raw inner supertype, checks
     * whether that enclosing class is captured by `this`'s non-static enclosing class chain
     * (unqualified inner supertype reference) before treating it as raw, traversing either the
     * effective post-revert hierarchy (when [useEffectiveHierarchy] is `true`) or the source
     * hierarchy.
     */
    private fun mapTypeVariablesWithRaw(
        declaringClass: ClassItem,
        classTypeItem: ClassTypeItem,
        useEffectiveHierarchy: Boolean = false,
    ): Pair<TypeParameterBindings, Boolean> {
        val bindings = mutableMapOf<TypeParameterItem, TypeArgumentTypeItem>()
        var isRaw = false

        fun addBindingsForLevel(cls: ClassItem, type: ClassTypeItem?) {
            val typeParameters = cls.typeParameterList
            val typeArguments = type?.arguments.orEmpty()

            if (cls !== declaringClass && !isRaw && typeArguments.isEmpty()) {
                // An unqualified inner supertype reference (e.g. `class Derived extends Base<S>`
                // inside `class Outer<T>`) leaves `outerClassType.arguments` empty even though
                // `Outer` is implicitly parameterized by `this`'s captured enclosing class.
                var enclosing =
                    if (this@ClassItem.isClass() && !this@ClassItem.modifiers.isStatic()) {
                        this@ClassItem.containingClass()
                    } else {
                        null
                    }
                while (enclosing != null) {
                    if (enclosing.qualifiedName() == cls.qualifiedName()) {
                        var currentTarget: ClassItem? = cls
                        var currentEnclosing: ClassItem? = enclosing
                        while (currentTarget != null) {
                            val enclosingParams =
                                if (
                                    currentEnclosing?.qualifiedName() ==
                                        currentTarget.qualifiedName()
                                ) {
                                    currentEnclosing.typeParameterList
                                } else {
                                    emptyList()
                                }
                            val enclosingParamsByName = enclosingParams.associateBy { it.name() }
                            for ((index, typeParam) in
                                currentTarget.typeParameterList.withIndex()) {
                                val mappedParam =
                                    enclosingParamsByName[typeParam.name()]
                                        ?: enclosingParams.getOrNull(index)
                                        ?: typeParam
                                bindings[typeParam] = mappedParam.type()
                            }
                            currentTarget =
                                if (
                                    currentTarget.isClass() && !currentTarget.modifiers.isStatic()
                                ) {
                                    currentTarget.containingClass()
                                } else {
                                    null
                                }
                            currentEnclosing =
                                if (
                                    currentEnclosing != null &&
                                        currentEnclosing.isClass() &&
                                        !currentEnclosing.modifiers.isStatic()
                                ) {
                                    currentEnclosing.containingClass()
                                } else {
                                    null
                                }
                        }
                        return
                    }
                    val (inheritedBindings, inheritedRaw) =
                        if (useEffectiveHierarchy) {
                            enclosing.effectiveMapTypeVariablesWithRaw(
                                cls,
                                mutableSetOf(this@ClassItem),
                            )
                        } else {
                            enclosing.mapTypeVariablesWithRaw(cls, mutableSetOf(this@ClassItem))
                        }
                    if (inheritedBindings.isNotEmpty() || inheritedRaw) {
                        bindings.putAll(inheritedBindings)
                        if (inheritedRaw) {
                            isRaw = true
                        }
                        return
                    }
                    enclosing =
                        if (enclosing.isClass() && !enclosing.modifiers.isStatic()) {
                            enclosing.containingClass()
                        } else {
                            null
                        }
                }
            }

            if (typeParameters.isNotEmpty()) {
                if (isRaw || typeArguments.isEmpty()) {
                    // Raw type (JLS 4.8): erase each type parameter to its erased bound.
                    isRaw = true
                    for (typeParam in typeParameters) {
                        bindings[typeParam] = typeParam.asErasedType()
                    }
                } else {
                    // Don't include arguments of class types, for consistency with the old psi
                    // implementation. i.e. if the mapping is from `T -> List<String>` then just
                    // use `T -> List`.
                    // TODO (b/319300404): remove this section
                    for ((typeParam, arg) in typeParameters.zip(typeArguments)) {
                        bindings[typeParam] =
                            if (arg is ClassTypeItem && arg.arguments.isNotEmpty()) {
                                arg.substitute(arguments = emptyList())
                            } else {
                                arg
                            }
                    }
                }
            }

            // A non-static inner class captures its enclosing class's type parameters.
            if (cls.isClass() && !cls.modifiers.isStatic()) {
                val containingClass = cls.containingClass() ?: return
                addBindingsForLevel(containingClass, type?.outerClassType)
            }
        }

        addBindingsForLevel(declaringClass, classTypeItem)
        return if (isRaw) {
            // An outer level may have turned raw after inner bindings were already recorded; erase
            // all recorded bindings per JLS 4.8.
            Pair(bindings.keys.associateWith { it.asErasedType() }, true)
        } else {
            Pair(bindings, false)
        }
    }

    /**
     * Creates an implicit default constructor in this class.
     *
     * Default constructors that are added by Java have the same visibility as their class which is
     * the default behavior of this method if no [visibility] is provided. However, this is also
     * used to create default constructors in order for stub classes to compile and as they do not
     * appear in the API they need to be marked as package private so this method allows the
     * [visibility] to be explicitly specified by the caller.
     *
     * @param visibility the visibility of the constructor, defaults to the same as this class.
     */
    fun createImplicitDefaultConstructor(
        visibility: VisibilityLevel = modifiers.getVisibilityLevel()
    ): ConstructorItem

    /** Add a method to this class. */
    fun addMethod(method: MethodItem)

    /**
     * Return true if a [ClassItem] could be subclassed, i.e. is not final or sealed and has at
     * least one accessible constructor.
     */
    fun isExtensible() =
        !modifiers.isFinal() &&
            !modifiers.isSealed() &&
            // There are no constructors for an interface but that doesn't mean that it's not
            // extensible. If the interface is public or protected it is extensible.
            (isInterface() && (isPublic || isProtected) ||
                constructors().any { it.isPublic || it.isProtected })
}
