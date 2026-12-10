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

import com.android.tools.metalava.model.AnnotationManager
import com.android.tools.metalava.model.ClassItem
import com.android.tools.metalava.model.ClassOrigin
import com.android.tools.metalava.model.Codebase
import com.android.tools.metalava.model.ModelIssues
import com.android.tools.metalava.model.PackageItem
import com.android.tools.metalava.model.SelectableItem
import com.android.tools.metalava.model.SkeletonClassItem
import com.android.tools.metalava.model.annotation.AnnotationDefaults
import com.android.tools.metalava.model.annotation.binding.AnnotationBindingCache
import com.android.tools.metalava.model.annotation.binding.AnnotationBindingFactory
import com.android.tools.metalava.model.api.SelectedApi
import com.android.tools.metalava.model.api.surface.ApiSurfaces
import com.android.tools.metalava.reporter.Reporter
import java.io.File
import java.util.HashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.reflect.KClass

private const val CLASS_ESTIMATE = 15000

/** Base class of [Codebase]s. */
open class DefaultCodebase(
    final override var location: File,
    description: String,
    override val preFiltered: Boolean,
    final override val config: Codebase.Config,
    final override val trustedApi: Boolean,
    final override val supportsDocumentation: Boolean,
    val assembler: CodebaseAssembler,
    /**
     * Provide a single factory for creating [SelectedApi]s for the whole [DefaultCodebase] to
     * ensure consistent behavior.
     */
    internal val selectedApiFactory: (SelectableItem) -> SelectedApi,
) : Codebase {

    final override val annotationManager: AnnotationManager = config.annotationManager

    final override val apiSurfaces: ApiSurfaces = config.apiSurfaces

    /** Per-codebase monotonically increasing counter for [DefaultItem.sortingRank]. */
    private val nextSortingRank = AtomicInteger()

    /** Returns the next unique [DefaultItem.sortingRank] within this [DefaultCodebase]. */
    internal fun nextSortingRank(): Int = nextSortingRank.getAndIncrement()

    final override var description: String = description
        private set

    final override fun toString() = description

    override fun dispose() {
        description += " [disposed]"
    }

    final override var containsRevertedItem: Boolean = false
        private set

    override fun markContainsRevertedItem() {
        containsRevertedItem = true
    }

    override val reporter: Reporter = config.reporter

    /** Tracks [PackageItem] use in this [Codebase]. */
    val packageTracker = PackageTracker(assembler)

    final override fun getPackages() = packageTracker.getPackages()

    final override val size: Int
        get() = packageTracker.size

    final override fun findPackage(pkgName: String) = packageTracker.findPackage(pkgName)

    fun findOrCreatePackage(packageName: String) = packageTracker.findOrCreatePackage(packageName)

    /**
     * Map from fully qualified name to [DefaultClassItem] for every class created by this.
     *
     * Classes are added via [registerClass] while initialising the codebase.
     */
    private val allClassesByName = HashMap<String, SkeletonClassItem>(CLASS_ESTIMATE)

    /** Find a class created by this [Codebase]. */
    fun findClassInCodebase(className: String) = allClassesByName[className]

    /**
     * A list of the top-level classes declared in the codebase's source (rather than on its
     * classpath).
     */
    private val mutableTopLevelClassesFromSource: MutableList<ClassItem> = ArrayList(CLASS_ESTIMATE)

    final override val topLevelClassesFromSource: List<ClassItem>
        get() = mutableTopLevelClassesFromSource

    fun addTopLevelClassFromSource(classItem: ClassItem) {
        mutableTopLevelClassesFromSource.add(classItem)
    }

    override fun freezeClasses() {
        for (classItem in mutableTopLevelClassesFromSource) {
            classItem.freeze()
        }
    }

    /**
     * Look for classes in this [Codebase].
     *
     * A class can be added to this [Codebase] in two ways:
     * * Created specifically for this [Codebase], i.e. its [ClassItem.codebase] is this. That can
     *   happen during initialization or because [CodebaseAssembler.createClassFromUnderlyingModel]
     *   creates a [ClassItem] in this [Codebase].
     * * Created by another [Codebase] and returned by
     *   [CodebaseAssembler.createClassFromUnderlyingModel], i.e. its [ClassItem.codebase] is NOT
     *   this.
     */
    final override fun findClass(className: String): ClassItem? =
        findClassInCodebase(className) ?: externalClassesByName[className]

    /**
     * Register the class by name, return `true` if the class was registered and `false` if it was
     * not, i.e. because it is a duplicate.
     */
    fun registerClass(classItem: SkeletonClassItem): Boolean {
        // Check for duplicates, ignore the class if it is a duplicate.
        val qualifiedName = classItem.qualifiedName
        val existing = allClassesByName[qualifiedName]
        if (existing != null) {
            reporter.report(
                ModelIssues.DUPLICATE_SOURCE_CLASS,
                classItem,
                "Attempted to register $qualifiedName twice; once from ${existing.fileLocation.path} and this one from ${classItem.fileLocation.path}"
            )
            // The class was not registered.
            return false
        }

        // Register it by name.
        allClassesByName[qualifiedName] = classItem

        // Perform any subclass specific processing on the newly registered class.
        assembler.newClassRegistered(classItem)

        // The class was registered.
        return true
    }

    /**
     * Replace a fabricated [ClassOrigin.CLASS_PATH] [stubClass] in this codebase with a real class
     * created by [createReplacement].
     *
     * Detaches [stubClass] from its parent and unregisters it from [allClassesByName], invokes
     * [createReplacement] to construct and register the real class, preserves [stubClass]'s parent
     * attachment and position if it was previously attached, and transfers any nested classes from
     * [stubClass] to the replacement.
     */
    fun replaceStubClass(
        stubClass: SkeletonClassItem,
        createReplacement: () -> SkeletonClassItem,
    ): SkeletonClassItem {
        val stub = stubClass as DefaultClassItem
        val qualifiedName = stub.qualifiedName
        require(allClassesByName[qualifiedName] === stub) {
            "Stub class $qualifiedName is not registered in this codebase"
        }
        require(stub.origin == ClassOrigin.CLASS_PATH) {
            "Cannot replace non-classpath class $qualifiedName (origin=${stub.origin})"
        }
        require(!stub.frozen) { "Cannot replace frozen stub class $qualifiedName" }
        require(
            stub.constructors.isEmpty() &&
                stub.methods.isEmpty() &&
                stub.fields.isEmpty() &&
                stub.properties.isEmpty()
        ) {
            "Cannot replace stub class $qualifiedName that already has members"
        }

        stub.ensureNestedClassesNotFrozen()

        // Capture the stub's parent hierarchy state before detaching and removing it.
        val stubWasAttachedToPackage = stub.isAttachedToPackage()
        val stubParentClass = stub.containingClass as? DefaultClassItem
        val stubPackage = stub.containingPackage as DefaultPackageItem
        val wasAddedToParent = stub.addedToParent
        val parentIndex = stub.detachFromParent()

        allClassesByName.remove(qualifiedName)

        val replacement = createReplacement() as DefaultClassItem
        check(replacement.qualifiedName == qualifiedName) {
            "Replacement class ${replacement.qualifiedName} does not match stub class $qualifiedName"
        }
        check(allClassesByName[qualifiedName] === replacement) {
            "Replacement class $qualifiedName was not registered in this codebase"
        }

        if (wasAddedToParent) {
            replacement.attachOrMoveInParent(
                parentIndex,
                stubParentClass,
                stubPackage,
                stubWasAttachedToPackage,
            )
        }
        stub.transferNestedClassesTo(replacement, stubWasAttachedToPackage)
        return replacement
    }

    /** Map from name to an external class that was registered using [] */
    private val externalClassesByName = mutableMapOf<String, ClassItem>()

    /**
     * Looks for an existing class in this [Codebase] and if that cannot be found then delegate to
     * the [assembler] to see if it can create a class from the underlying model.
     */
    final override fun resolveClass(erasedName: String): ClassItem? {
        findClass(erasedName)?.let {
            return it
        }
        val created = assembler.createClassFromUnderlyingModel(erasedName) ?: return null
        // If the returned class was not created as part of this Codebase then register it as an
        // external class so that findClass(...) will find it next time.
        if (created.codebase !== this) {
            // Register as an external class.
            externalClassesByName[erasedName] = created
        }
        return created
    }

    final override fun resolvePackage(pkgName: String): PackageItem? {
        findPackage(pkgName)?.let {
            return it
        }
        return assembler.createPackageFromUnderlyingModel(pkgName)
    }

    /** The cache of [AnnotationBindingFactory] instances. */
    private val bindingFactoryCache = AnnotationBindingCache()

    override fun <T : Any> bindingFactoryFor(kClass: KClass<T>, defaults: AnnotationDefaults?) =
        bindingFactoryCache.bindingFactoryFor(kClass, defaults)
}
