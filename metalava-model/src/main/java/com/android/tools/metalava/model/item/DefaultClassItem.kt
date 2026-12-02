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

package com.android.tools.metalava.model.item

import com.android.tools.metalava.model.BaseModifierList
import com.android.tools.metalava.model.ClassItem
import com.android.tools.metalava.model.ClassKind
import com.android.tools.metalava.model.ClassOrigin
import com.android.tools.metalava.model.ClassTypeItem
import com.android.tools.metalava.model.ConstructorItem
import com.android.tools.metalava.model.FieldItem
import com.android.tools.metalava.model.Item
import com.android.tools.metalava.model.ItemDocumentationFactory
import com.android.tools.metalava.model.JAVA_LANG_OBJECT
import com.android.tools.metalava.model.MethodItem
import com.android.tools.metalava.model.MutableModifierList
import com.android.tools.metalava.model.PackageItem
import com.android.tools.metalava.model.PropertyItem
import com.android.tools.metalava.model.RecordComponentItemsFactory
import com.android.tools.metalava.model.RecordComponents
import com.android.tools.metalava.model.ReferencableCallableItem
import com.android.tools.metalava.model.ReferencableItem
import com.android.tools.metalava.model.ReferencableMethodSet
import com.android.tools.metalava.model.SkeletonClassItem
import com.android.tools.metalava.model.SourceFile
import com.android.tools.metalava.model.SourceLanguage
import com.android.tools.metalava.model.SourcePosition
import com.android.tools.metalava.model.TargetLanguage
import com.android.tools.metalava.model.TypeItem
import com.android.tools.metalava.model.TypeParameterList
import com.android.tools.metalava.model.VisibilityLevel
import com.android.tools.metalava.model.annotation.AnnotationClass
import com.android.tools.metalava.model.scope.NameClassification
import com.android.tools.metalava.model.scope.ReferencableNameScope
import com.android.tools.metalava.model.utils.extractSimpleName

internal class DefaultClassItem(
    codebase: DefaultCodebase,
    fileLocationSource: FileLocationSource,
    sourcePosition: SourcePosition,
    sourceLanguage: SourceLanguage,
    targetLanguages: Set<TargetLanguage>,
    modifiers: BaseModifierList,
    documentationFactory: ItemDocumentationFactory,
    private val source: SourceFile?,
    classKind: ClassKind,
    containingClass: ClassItem?,
    override val containingPackage: PackageItem,
    override val qualifiedName: String,
    override val typeParameterList: TypeParameterList,
    origin: ClassOrigin,
    superClassType: ClassTypeItem?,
    interfaceTypes: List<ClassTypeItem>,
    permitTypes: List<ClassTypeItem>,
    override val isFileFacade: Boolean,
    /**
     * If [classKind] is [ClassKind.TYPEALIAS], the [optionalAliasedType] must be specified.
     * Otherwise, it should be null.
     */
    optionalAliasedType: TypeItem?,
    override val isMultiFileClass: Boolean = false,
    recordComponentItemsFactory: RecordComponentItemsFactory? = null,
    /**
     * Optional initializer that lazily populates [constructors], [methods], [fields], and
     * [properties] on demand; cleared once all member kinds have been initialized.
     */
    private var memberInitializer: ClassMemberInitializer? = null,
) :
    DefaultSelectableItem(
        codebase = codebase,
        fileLocationSource = fileLocationSource,
        sourcePosition = sourcePosition,
        sourceLanguage = sourceLanguage,
        targetLanguages = targetLanguages,
        modifiers = modifiers,
        documentationFactory = documentationFactory,
    ),
    ClassItem,
    SkeletonClassItem {

    override var containingClass: ClassItem? = containingClass
        private set

    override var superClassType: ClassTypeItem? = superClassType
        private set

    override var interfaceTypes: List<ClassTypeItem> = interfaceTypes
        private set

    override val simpleName = qualifiedName.extractSimpleName()

    override var fullName: String
        private set

    /**
     * Whether this class has been added to its parent ([containingClass] if nested, or
     * [containingPackage] if top-level).
     */
    internal var addedToParent = false
        private set

    /**
     * The mutable list of nested [ClassItem] that backs [nestedClasses]. Declared before `init`
     * because [addToParentHierarchy] inspects it during construction.
     */
    private val mutableNestedClasses = mutableListOf<ClassItem>()

    /**
     * Return the outermost containing class of this class, or `this` if this is a top-level class.
     */
    private fun topLevelClass(): DefaultClassItem {
        var topClass = this
        while (topClass.containingClass != null) {
            topClass = topClass.containingClass as DefaultClassItem
        }
        return topClass
    }

    /**
     * Returns whether this class and every enclosing class up to its top-level class are attached
     * to their parents (i.e. this class is reachable from [PackageItem.allClasses]).
     */
    internal fun isAttachedToPackage(): Boolean {
        var current: DefaultClassItem? = this
        while (current != null) {
            if (!current.addedToParent) return false
            current = current.containingClass as? DefaultClassItem
        }
        return true
    }

    /**
     * Remove this class from its parent ([containingClass] or [containingPackage]) and clear
     * [addedToParent], returning its previous index in its parent's class list (or `-1` if it was
     * not present).
     */
    internal fun detachFromParent(): Int {
        val parent = containingClass as? DefaultClassItem
        if (!addedToParent) {
            parent?.removeUnattachedNestedClass(this)
            return -1
        }
        val index =
            if (parent != null) {
                parent.removeNestedClass(this)
            } else {
                (containingPackage as DefaultPackageItem).removeTopClass(this)
            }
        addedToParent = false
        return index
    }

    /** Ensure that no nested descendant of this class is frozen before reparenting. */
    internal fun ensureNestedClassesNotFrozen() {
        for (nested in mutableNestedClasses) {
            val defaultNested = nested as DefaultClassItem
            defaultNested.ensureNotFrozen()
            defaultNested.ensureNestedClassesNotFrozen()
        }
        unattachedNestedClasses?.forEach {
            it.ensureNotFrozen()
            it.ensureNestedClassesNotFrozen()
        }
    }

    /**
     * Preserve parent attachment and ordering when replacing a previously attached fabricated stub
     * class whose parent was [stubParentClass] (or [stubPackage] if top-level) at [parentIndex].
     */
    internal fun attachOrMoveInParent(
        parentIndex: Int,
        stubParentClass: DefaultClassItem?,
        stubPackage: DefaultPackageItem,
        stubWasAttachedToPackage: Boolean,
    ) {
        val sameParent = containingClass === stubParentClass && containingPackage === stubPackage
        if (sameParent && parentIndex >= 0) {
            if (addedToParent) {
                stubParentClass?.removeNestedClass(this) ?: stubPackage.removeTopClass(this)
            } else {
                // Replacement is a CLASS_PATH class replacing an already-attached stub (e.g. a
                // stub that contains COMMAND_LINE nested classes), so attach it at the stub's slot
                // to keep its nested classes reachable from the package.
                stubParentClass?.removeUnattachedNestedClass(this)
                addedToParent = true
            }
            stubParentClass?.insertNestedClass(parentIndex, this)
                ?: stubPackage.insertTopClass(parentIndex, this)
        } else if (stubWasAttachedToPackage && !addedToParent) {
            addToParentHierarchy()
        }
    }

    /**
     * Transfer all nested classes (both attached and unattached) from this fabricated stub class to
     * [replacement], reparenting each nested class to [replacement] and keeping attached nested
     * classes in [replacement]'s nested class list only when [stubWasAttachedToPackage] or
     * [replacement]'s enclosing top-level class is not attached to its package.
     */
    internal fun transferNestedClassesTo(
        replacement: DefaultClassItem,
        stubWasAttachedToPackage: Boolean,
    ) {
        val replacementTopLevelAttached = replacement.topLevelClass().addedToParent

        if (mutableNestedClasses.isNotEmpty()) {
            // If this stub was not attached to its package, all nested classes under it are
            // non-command-line (CLASS_PATH/SOURCE_PATH). When replacement's top-level class IS
            // attached to its package, move those non-command-line nested classes (and their
            // nested subtrees) to unattachedNestedClasses instead of replacement.nestedClasses()
            // (matching the invariant enforced during construction).
            val attachToReplacement = stubWasAttachedToPackage || !replacementTopLevelAttached
            val nestedToTransfer = mutableNestedClasses.toList()
            mutableNestedClasses.clear()
            for (nested in nestedToTransfer) {
                val defaultNested = nested as DefaultClassItem
                defaultNested.reparentTo(replacement)
                if (attachToReplacement) {
                    replacement.addNestedClass(defaultNested)
                } else {
                    defaultNested.addedToParent = false
                    defaultNested.moveNestedClassesToUnattached()
                    replacement.addUnattachedNestedClass(defaultNested)
                }
            }
        }

        val unattachedToTransfer = unattachedNestedClasses
        if (!unattachedToTransfer.isNullOrEmpty()) {
            unattachedNestedClasses = null
            for (defaultNested in unattachedToTransfer) {
                defaultNested.reparentTo(replacement)
                if (!replacementTopLevelAttached) {
                    defaultNested.addedToParent = true
                    replacement.addNestedClass(defaultNested)
                } else {
                    replacement.addUnattachedNestedClass(defaultNested)
                }
            }
        }
    }

    /**
     * Recursively move all entries from [mutableNestedClasses] into [unattachedNestedClasses] and
     * clear their [addedToParent] flag so that when a previously unattached `CLASS_PATH` /
     * `SOURCE_PATH` subtree becomes part of a package-attached top-level hierarchy, pre-existing
     * non-command-line nested classes remain tracked for reparenting without leaking into
     * [nestedClasses] or [PackageItem.allClasses].
     */
    private fun moveNestedClassesToUnattached() {
        if (frozen || mutableNestedClasses.isEmpty()) return
        val nestedToDetach = mutableNestedClasses.toList()
        mutableNestedClasses.clear()
        for (nested in nestedToDetach) {
            val defaultNested = nested as DefaultClassItem
            defaultNested.addedToParent = false
            addUnattachedNestedClass(defaultNested)
            defaultNested.moveNestedClassesToUnattached()
        }
    }

    /**
     * Update this nested class's [containingClass] to [newParent], invalidate cached [type] values
     * (and any constructor return types derived from it), and recompute [fullName] for this class
     * and its nested descendants.
     */
    private fun reparentTo(newParent: DefaultClassItem) {
        ensureNotFrozen()
        containingClass = newParent
        updateFullNameAndClearCachedType()
    }

    /**
     * Recompute [fullName] from [containingClass], clear [cachedType], refresh any constructor
     * return types derived from [type], and recurse into nested descendants.
     */
    private fun updateFullNameAndClearCachedType() {
        ensureNotFrozen()
        fullName = containingClass?.let { "${it.fullName()}.$simpleName" } ?: simpleName
        cachedType = null
        if (mutableConstructors.isNotEmpty()) {
            val updatedType = type()
            for (constructor in mutableConstructors) {
                constructor.setType(updatedType)
            }
        }
        for (nested in mutableNestedClasses) {
            (nested as DefaultClassItem).updateFullNameAndClearCachedType()
        }
        unattachedNestedClasses?.forEach { it.updateFullNameAndClearCachedType() }
    }

    /**
     * Add this class and any enclosing classes to their parent ([containingClass] if nested, or
     * [containingPackage] if top-level) if they have not already been added.
     *
     * Only classes with [ClassOrigin.COMMAND_LINE] (or outer stub/classpath classes that contain a
     * nested [ClassOrigin.COMMAND_LINE] class, e.g. in partial signature files) should appear in
     * [PackageItem.topLevelClasses] and [PackageItem.allClasses]. Classes resolved on demand from
     * the classpath ([ClassOrigin.CLASS_PATH]) or source path ([ClassOrigin.SOURCE_PATH]) are still
     * registered in [DefaultCodebase] for lookup by name, but are left off the package class list
     * and any command-line containing class's [ClassItem.nestedClasses] list so they are not
     * traversed by package visitors or mutated during traversal.
     */
    private fun addToParentHierarchy() {
        val topLevel = topLevelClass()
        if (!topLevel.addedToParent) {
            // Transitioning a previously unattached CLASS_PATH/SOURCE_PATH hierarchy to
            // package-attached: move pre-existing non-command-line nested classes to
            // unattachedNestedClasses before attaching only this class's ancestor chain.
            topLevel.moveNestedClassesToUnattached()
        }

        var current = this
        while (true) {
            val parent = current.containingClass as? DefaultClassItem
            if (parent != null) {
                if (!current.addedToParent) {
                    current.addedToParent = true
                    parent.removeUnattachedNestedClass(current)
                    parent.addNestedClass(current)
                }
                current = parent
            } else {
                if (!current.addedToParent) {
                    current.addedToParent = true
                    (containingPackage as DefaultPackageItem).addTopClass(current)
                }
                break
            }
        }
    }

    override var origin: ClassOrigin = origin
        set(value) {
            ensureNotFrozen()
            if (field != value) {
                field = value
                // A class initially resolved with ClassOrigin.CLASS_PATH (e.g. when merging an
                // --api-path signature file with a command-line signature file in ClassMerger) may
                // be promoted to ClassOrigin.COMMAND_LINE after creation; ensure it and its
                // enclosing classes are added to their parent class/package when promoted.
                if (value == ClassOrigin.COMMAND_LINE) {
                    addToParentHierarchy()
                }
            }
        }

    override var permitTypes: List<ClassTypeItem> = permitTypes
        set(value) {
            ensureNotFrozen()
            field = value
        }

    init {
        // Register the class first. Leaking `this` is ok as it only uses its qualified name and
        // fileLocation, both of which have been initialized. If registration succeeded then wire
        // the class into the containing package/containing class. If it failed, because it is a
        // duplicate, then do nothing.
        @Suppress("LeakingThis") val classItem = this
        if (codebase.registerClass(classItem)) {
            // Only emit classes that were specified on the command line.
            emit = emit && origin == ClassOrigin.COMMAND_LINE

            // If this class is emittable then make sure its package is too.
            if (emit) {
                containingPackage.emit = true
            }

            if (origin == ClassOrigin.COMMAND_LINE) {
                // Only add the top-level class to the package (and this class to its containing
                // class hierarchy) if this class came from the command line.
                addToParentHierarchy()
            } else if (containingClass != null) {
                val parent = containingClass as DefaultClassItem
                if (!topLevelClass().addedToParent) {
                    // For non-command-line classes (CLASS_PATH or SOURCE_PATH) whose top-level
                    // class is not in the package's topLevelClasses, still record nested classes on
                    // their containing class so that callers inspecting a resolved
                    // classpath/source-path class can see its nested classes. If the top-level
                    // class is already in the package's topLevelClasses, do not add
                    // non-command-line nested classes (such as stub classes fabricated on demand in
                    // TextCodebase) as that would include non-command-line classes in
                    // PackageItem.allClasses() and mutate nestedClasses() during package traversal.
                    addedToParent = true
                    parent.addNestedClass(classItem)
                } else if (!parent.frozen) {
                    // Track unattached nested classes while the parent is unfrozen so that if
                    // parent is a fabricated stub replaced later, these nested classes are
                    // reparented instead of left pointing at the detached stub.
                    parent.addUnattachedNestedClass(classItem)
                }
            }

            fullName = containingClass?.let { "${it.fullName()}.$simpleName" } ?: simpleName
        } else {
            // The fullName needs to be initialized to something so initializing it to something
            // invalid will ensure it is not accidentally used.
            fullName = "duplicate class"
        }
    }

    /** If [source] is not set and this is a nested class then try the containing class. */
    override fun sourceFile() = source ?: containingClass?.sourceFile()

    override fun containingPackage(): PackageItem = containingPackage

    override fun containingClass() = containingClass

    private lateinit var sealedClassSubclasses: List<ClassItem>

    override fun sealedClassDirectSubclasses(): List<ClassItem> {
        if (!isEffectivelySealed()) {
            error(
                "Computing subclasses is only available for effectively sealed classes and interfaces"
            )
        }
        if (!::sealedClassSubclasses.isInitialized) {
            sealedClassSubclasses =
                if (modifiers.isSealed()) {
                    // Use the permitTypes list for actual sealed classes.
                    permitTypes.mapNotNull { codebase.findClass(it.qualifiedName) }
                } else {
                    // For classes that are only effectively sealed find subclasses in their
                    // containing package.
                    containingPackage
                        .allClasses()
                        .filter { cls ->
                            cls.superClassType()?.qualifiedName == qualifiedName ||
                                cls.interfaceTypes().any { it.qualifiedName == qualifiedName }
                        }
                        .toList()
                }
        }
        return sealedClassSubclasses
    }

    override fun qualifiedName() = qualifiedName

    override fun simpleName() = simpleName

    override fun fullName() = fullName

    override fun hasTypeVariables(): Boolean = typeParameterList.isNotEmpty()

    /** Must only be used by [type] to cache its result. */
    private var cachedType: ClassTypeItem? = null

    override fun type(): ClassTypeItem =
        cachedType ?: TypeItem.createClassTypeForClassItem(this).also { cachedType = it }

    override var frozen = false
        private set

    override fun freeze() {
        if (frozen) return
        frozen = true
        superClass()?.freeze()
        for (interfaceType in interfaceTypes) {
            interfaceType.resolveClass(codebase)?.freeze()
        }
    }

    private fun ensureNotFrozen() {
        if (frozen) error("Cannot modify frozen $this")
    }

    override var classKind: ClassKind = classKind
        set(value) {
            ensureNotFrozen()
            field = value
        }

    override var optionalAliasedType: TypeItem? = optionalAliasedType
        set(value) {
            ensureNotFrozen()
            field = value
        }

    override fun mutateModifiers(mutator: MutableModifierList.() -> Unit) {
        ensureNotFrozen()
        super.mutateModifiers(mutator)
    }

    override fun superClassType(): ClassTypeItem? = superClassType

    override fun setSuperClassType(superClassType: ClassTypeItem?) {
        ensureNotFrozen()
        this.superClassType = superClassType
    }

    override fun interfaceTypes(): List<ClassTypeItem> = interfaceTypes

    override fun setInterfaceTypes(interfaceTypes: List<ClassTypeItem>) {
        ensureNotFrozen()
        this.interfaceTypes = interfaceTypes
    }

    /** Cache of the results of calling [cacheAllInterfaces]. */
    private var cacheAllInterfaces: List<ClassItem>? = null

    override fun allInterfaces(): Sequence<ClassItem> {
        if (cacheAllInterfaces == null) {
            cacheAllInterfaces = computeAllInterfaces()
        }

        return cacheAllInterfaces!!.asSequence()
    }

    /** Compute the value for [ClassItem.allInterfaces]. */
    private fun computeAllInterfaces() = buildList {
        // Add self as interface if applicable
        if (isInterface()) {
            add(this@DefaultClassItem)
        }

        // Add all the interfaces of super class
        superClass()?.let { superClass -> superClass.allInterfaces().forEach { add(it) } }

        // Add all the interfaces of direct interfaces
        interfaceTypes().forEach { interfaceType ->
            val itf = interfaceType.resolveClass(codebase)
            itf?.allInterfaces()?.forEach { add(it) }
        }
    }

    /** The mask of member kinds that have not yet been initialized on this class. */
    val uninitializedMembers: ClassMemberMask
        get() = memberInitializer?.uninitializedMembers ?: ClassMemberMask.NONE

    /**
     * Ensure that all member kinds in [kind] have been initialized if [memberInitializer] is
     * present, discarding [memberInitializer] once all member kinds have been initialized.
     */
    private fun ensureInitialized(kind: ClassMemberMask) {
        val initializer = memberInitializer ?: return
        // Temporarily unfreeze the class while initializing members so that a class frozen before
        // its members were accessed (e.g. when frozen as a supertype of a frozen subclass) can
        // still populate its members via addConstructor/addMethod/addField/addProperty.
        val wasFrozen = frozen
        frozen = false
        try {
            if (initializer.ensureInitialized(this, kind)) {
                // Clear the initializer reference once all member kinds have been initialized so
                // any state it captures can be garbage-collected.
                memberInitializer = null
            }
        } finally {
            frozen = wasFrozen
        }
    }

    /** The mutable list of [ConstructorItem] that backs [constructors]. */
    private val mutableConstructors = mutableListOf<ConstructorItem>()

    override fun constructors(): List<ConstructorItem> {
        ensureInitialized(ClassMemberMask.CONSTRUCTORS)
        return mutableConstructors
    }

    override fun addConstructor(constructor: ConstructorItem) {
        ensureNotFrozen()
        ensureInitialized(ClassMemberMask.CONSTRUCTORS)
        mutableConstructors += constructor
    }

    /**
     * If there is a version of [item] already in [mutableItems], replaces the existing version with
     * [item]. Otherwise, adds [item] to the end of [mutableItems].
     */
    private fun <I : Item> replaceOrAddItem(item: I, mutableItems: MutableList<I>) {
        val iterator = mutableItems.listIterator()
        while (iterator.hasNext()) {
            val existing = iterator.next()
            if (existing == item) {
                iterator.set(item)
                return
            }
        }
        mutableItems += item
    }

    override fun replaceOrAddConstructor(constructor: ConstructorItem) {
        ensureNotFrozen()
        ensureInitialized(ClassMemberMask.CONSTRUCTORS)
        replaceOrAddItem(constructor, mutableConstructors)
    }

    override fun createImplicitDefaultConstructor(visibility: VisibilityLevel): ConstructorItem {
        return DefaultConstructorItem.createImplicitDefaultConstructor(
            codebase = codebase,
            sourceLanguage = sourceLanguage,
            containingClass = this,
            visibility = visibility,
        )
    }

    /** The mutable list of [MethodItem] that backs [methods]. */
    private val mutableMethods = mutableListOf<MethodItem>()

    override fun methods(): List<MethodItem> {
        ensureInitialized(ClassMemberMask.METHODS)
        return mutableMethods
    }

    override fun addMethod(method: MethodItem) {
        ensureNotFrozen()
        ensureInitialized(ClassMemberMask.METHODS)
        mutableMethods += method
    }

    override fun replaceOrAddMethod(method: MethodItem) {
        ensureNotFrozen()
        ensureInitialized(ClassMemberMask.METHODS)
        replaceOrAddItem(method, mutableMethods)
    }

    /** The mutable list of [FieldItem] that backs [fields]. */
    private val mutableFields = mutableListOf<FieldItem>()

    override fun addField(field: FieldItem) {
        ensureNotFrozen()
        ensureInitialized(ClassMemberMask.FIELDS)
        mutableFields += field
    }

    override fun replaceOrAddField(field: FieldItem) {
        ensureNotFrozen()
        ensureInitialized(ClassMemberMask.FIELDS)
        replaceOrAddItem(field, mutableFields)
    }

    override fun fields(): List<FieldItem> {
        ensureInitialized(ClassMemberMask.FIELDS)
        return mutableFields
    }

    /** The mutable list of [PropertyItem] that backs [properties]. */
    private val mutableProperties = mutableListOf<PropertyItem>()

    override fun properties(): List<PropertyItem> {
        ensureInitialized(ClassMemberMask.PROPERTIES)
        return mutableProperties
    }

    override fun addProperty(property: PropertyItem) {
        ensureNotFrozen()
        ensureInitialized(ClassMemberMask.PROPERTIES)
        mutableProperties += property
    }

    override fun replaceOrAddProperty(property: PropertyItem) {
        ensureNotFrozen()
        ensureInitialized(ClassMemberMask.PROPERTIES)
        replaceOrAddItem(property, mutableProperties)
    }

    /**
     * Factory used to lazily initialize [cachedRecordComponents] on first access to
     * [recordComponents]; cleared once used.
     */
    private var recordComponentItemsFactory: RecordComponentItemsFactory? =
        if (classKind == ClassKind.RECORD) recordComponentItemsFactory else null

    /** Must only be used by [recordComponents] to cache its result. */
    private var cachedRecordComponents: RecordComponents = RecordComponents.EMPTY

    override val recordComponents: RecordComponents
        get() {
            recordComponentItemsFactory?.let { factory ->
                // Clear the factory reference so any state it captures can be garbage-collected.
                recordComponentItemsFactory = null
                cachedRecordComponents = RecordComponents.create(factory(this))
            }
            return cachedRecordComponents
        }

    override fun nestedClasses(): List<ClassItem> = mutableNestedClasses

    /** Add a nested class to this class. */
    private fun addNestedClass(classItem: ClassItem) {
        ensureNotFrozen()
        mutableNestedClasses.add(classItem)
    }

    /**
     * Remove [classItem] from [mutableNestedClasses], returning its previous index or `-1` if not
     * present.
     */
    private fun removeNestedClass(classItem: ClassItem): Int {
        ensureNotFrozen()
        val index = mutableNestedClasses.indexOf(classItem)
        if (index >= 0) {
            mutableNestedClasses.removeAt(index)
        }
        return index
    }

    /** Insert [classItem] into [mutableNestedClasses] at [index]. */
    private fun insertNestedClass(index: Int, classItem: ClassItem) {
        ensureNotFrozen()
        mutableNestedClasses.add(index.coerceAtMost(mutableNestedClasses.size), classItem)
    }

    /**
     * Nested [ClassOrigin.CLASS_PATH] / [ClassOrigin.SOURCE_PATH] classes whose [containingClass]
     * is this class, but which were not added to [mutableNestedClasses] because the enclosing
     * top-level class is already attached to its package. Tracked lazily so stub replacement can
     * reparent them instead of leaving them pointing at a detached stub.
     */
    private var unattachedNestedClasses: MutableList<DefaultClassItem>? = null

    /** Record an unattached nested [classItem] whose [containingClass] is this class. */
    private fun addUnattachedNestedClass(classItem: DefaultClassItem) {
        ensureNotFrozen()
        val list =
            unattachedNestedClasses
                ?: mutableListOf<DefaultClassItem>().also { unattachedNestedClasses = it }
        list.add(classItem)
    }

    /** Remove [classItem] from [unattachedNestedClasses] if present. */
    private fun removeUnattachedNestedClass(classItem: DefaultClassItem) {
        val list = unattachedNestedClasses ?: return
        ensureNotFrozen()
        if (list.remove(classItem) && list.isEmpty()) {
            unattachedNestedClasses = null
        }
    }

    override val containingScope: ReferencableNameScope?
        get() = containingClass() ?: sourceFile() ?: containingPackage()

    override fun resolveReferencableItemBySimpleName(
        simpleName: String,
        nameClassification: NameClassification,
        isFirstSimpleName: Boolean
    ): ReferencableItem? =
        // Implements https://docs.oracle.com/javase/specs/jls/se21/html/jls-6.html#jls-6.5.2
        // First, check to see if it matches this class and if it does then return it. Only do that
        // for the first simple name in a qualified name, otherwise it would treat something like
        // java.util.Map.Map.Map.Map as if it was `java.util.Map`.
        nameClassification.findClass {
            if (isFirstSimpleName && simpleName == simpleName()) this else null
        }
            // Then check type parameters, which are only in scope for unqualified names.
            ?: nameClassification.findTypeParameter {
                if (isFirstSimpleName) typeParameterList.find { it.name() == simpleName } else null
            }
            // Then, check to see if it is a field of this class.
            ?: nameClassification.findField { findField(simpleName) }
            // Then, check to see if this contains any callable with the same name. Constructors are
            // only matched when explicitly resolving a CALLABLE_SET (with parentheses).
            ?: nameClassification.findCallableSet {
                findCallableSet(
                    simpleName,
                    includeConstructors = nameClassification == NameClassification.CALLABLE_SET,
                )
            }
            // Then, check to see if it matches a nested class and if it does then return that.
            ?: nameClassification.findClass {
                mutableNestedClasses.find { it.simpleName() == simpleName }
            }
            // Finally, search inherited members in super classes and super interfaces, falling back
            // to implicit public instance methods of java.lang.Object when superClass() is null.
            ?: resolveInheritedMemberBySimpleName(simpleName, nameClassification)
            ?: nameClassification.findCallableSet { resolveImplicitObjectMethod(simpleName) }

    /**
     * Fall back to `java.lang.Object` methods when [superClass] is `null` (such as on interfaces
     * and annotation types, which have no superclass in the model).
     *
     * Excludes [isJavaLangObject] (whose own methods were already checked above),
     * [ClassKind.TYPEALIAS], and [isFileFacade] classes (which also have `superClass() == null` but
     * do not inherit from `java.lang.Object`). Per JLS 9.2, interfaces and annotation types only
     * implicitly declare `public` instance methods of `java.lang.Object`, not `protected` methods
     * like `clone()` or `finalize()` or `static` methods.
     */
    private fun resolveImplicitObjectMethod(simpleName: String): ReferencableMethodSet? {
        if (
            superClass() != null ||
                isJavaLangObject() ||
                classKind == ClassKind.TYPEALIAS ||
                isFileFacade
        ) {
            return null
        }
        val publicInstanceOnly = isInterface() || isAnnotationType()
        val objectClass = codebase.resolveClass(JAVA_LANG_OBJECT) ?: return null
        val matches =
            objectClass.methods().any { method ->
                method.name() == simpleName &&
                    (!publicInstanceOnly ||
                        (method.modifiers.isPublic() && !method.modifiers.isStatic()))
            }
        return if (matches) ReferencableMethodSet(objectClass, simpleName) else null
    }

    /** Cache value of [annotationClass]. */
    private lateinit var cachedAnnotationClass: AnnotationClass

    override val annotationClass: AnnotationClass
        get() {
            if (classKind != ClassKind.ANNOTATION_TYPE) {
                error(
                    "annotationClass can only be accessed on annotation classes but $qualifiedName is $classKind"
                )
            }

            if (!::cachedAnnotationClass.isInitialized) {
                cachedAnnotationClass = DefaultAnnotationClass(this)
            }

            return cachedAnnotationClass
        }

    override val aliasedType: TypeItem
        get() {
            if (classKind != ClassKind.TYPEALIAS) {
                error("aliasedType can only be accessed on typealiases")
            }
            return optionalAliasedType!!
        }
}

/**
 * Search supertypes of this [ClassItem] for an inherited field, method, or nested class matching
 * [simpleName] and [nameClassification].
 *
 * Unlike [DefaultClassItem.resolveReferencableItemBySimpleName], this excludes supertypes' own
 * simple class names, type parameters, and constructors as those are not inherited.
 */
private fun ClassItem.resolveInheritedMemberBySimpleName(
    simpleName: String,
    nameClassification: NameClassification,
): ReferencableItem? {
    superClass()?.resolveDirectOrInheritedMember(simpleName, nameClassification)?.let {
        return it
    }

    return interfaceTypes().firstNotNullOfOrNull {
        it.resolveClass(codebase)?.resolveDirectOrInheritedMember(simpleName, nameClassification)
    }
}

/**
 * Check [this] supertype's inheritable declarations (fields, non-constructor methods, and nested
 * classes), recursing into its supertypes via [resolveInheritedMemberBySimpleName] if not found.
 *
 * Excludes `static` methods on interfaces and annotation types as they are never inherited by
 * implementing classes or subinterfaces (JLS 8.4.8 / 9.4.1).
 */
private fun ClassItem.resolveDirectOrInheritedMember(
    simpleName: String,
    nameClassification: NameClassification,
): ReferencableItem? =
    nameClassification.findField { findField(simpleName) }
        ?: nameClassification.findCallableSet {
            findCallableSet(
                simpleName,
                includeConstructors = false,
                includeStatic = !isInterface() && !isAnnotationType(),
            )
        }
        ?: nameClassification.findClass { nestedClasses().find { it.simpleName() == simpleName } }
        ?: resolveInheritedMemberBySimpleName(simpleName, nameClassification)

/**
 * Check to see if [name] refers to a method or (when [includeConstructors] is `true`) a constructor
 * in this [ClassItem].
 *
 * If [includeConstructors] is `true` and [name] matches [ClassItem.simpleName] then it is assumed
 * to be a constructor. In that case if this [ClassItem] has any constructors then this [ClassItem]
 * is returned to represent the set of constructors, otherwise `null` is returned. [ClassItem] is
 * used to represent the constructors because that matches the specification. Constructors cannot
 * usually be referenced by name and instead the class is referenced which gives access to its
 * constructor.
 *
 * Else, [ClassItem.methods] is searched for a [MethodItem] that matches [name] (excluding `static`
 * methods when [includeStatic] is `false`). If at least one could be found then returns a
 * [ReferencableMethodSet] to represent the set of all [MethodItem]s called [name].
 *
 * Otherwise, `null` is returned.
 */
internal fun ClassItem.findCallableSet(
    name: String,
    includeConstructors: Boolean,
    includeStatic: Boolean = true,
): ReferencableCallableItem? =
    if (includeConstructors && name == simpleName()) {
        if (constructors().isEmpty()) {
            null
        } else {
            this
        }
    } else if (methods().any { it.name() == name && (includeStatic || !it.modifiers.isStatic()) }) {
        ReferencableMethodSet(this, name)
    } else {
        null
    }
