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

package com.android.tools.metalava.model.text

import com.android.tools.metalava.model.ClassItem
import com.android.tools.metalava.model.ClassOrigin
import com.android.tools.metalava.model.ClassPathResolver
import com.android.tools.metalava.model.ClassTypeItem
import com.android.tools.metalava.model.Codebase
import com.android.tools.metalava.model.Item
import com.android.tools.metalava.model.SkeletonClassItem
import com.android.tools.metalava.model.SourceLanguage
import com.android.tools.metalava.model.WellKnownTypes.JAVA_LANG_ANNOTATION_NON_NULL_TYPE
import com.android.tools.metalava.model.annotation.AnnotationDefaults
import com.android.tools.metalava.model.api.SelectedApi
import com.android.tools.metalava.model.bestGuessAtFullName
import com.android.tools.metalava.model.item.DefaultCodebase
import com.android.tools.metalava.model.item.DefaultCodebaseAssembler
import com.android.tools.metalava.model.item.DefaultCodebaseFactory
import com.android.tools.metalava.model.item.DefaultItemFactory
import com.android.tools.metalava.model.item.PackageInfo
import com.android.tools.metalava.model.utils.extractOptionalQualifierName
import com.android.tools.metalava.model.utils.extractPossiblyEmptyQualifierName
import java.io.File
import java.util.Collections
import java.util.IdentityHashMap

internal class TextCodebaseAssembler(
    codebaseFactory: DefaultCodebaseFactory,
    private val classPathResolver: ClassPathResolver?,
) : DefaultCodebaseAssembler() {

    override val codebase = codebaseFactory(this)

    /** Creates [Item] instances for this. */
    override val itemFactory =
        DefaultItemFactory(
            codebase = codebase,
            // Signature files do not contain information about whether an item was originally
            // created from Java or Kotlin.
            defaultSourceLanguage = SourceLanguage.UNKNOWN,
        )

    override fun createPackageFromUnderlyingModel(qualifiedName: String) =
        // Check on the class path, if any, for additional packages.
        classPathResolver?.resolvePackage(qualifiedName)

    override fun createClassFromUnderlyingModel(qualifiedName: String) =
        getOrCreateClass(qualifiedName)

    /**
     * The [StubKind] required for each class which could not be found, defaults to [StubKind.CLASS]
     * if not specified.
     *
     * Specific types, require a specific type of class, e.g. a type used in an `extends` clause of
     * a concrete class requires a concrete class, whereas a type used in an `implements` clause of
     * a concrete class, or an `extends` list of an interface requires an interface.
     *
     * Similarly, an annotation must be an annotation type and extends
     * `java.lang.annotation.Annotation` and a `throws` type that is not a type parameter must be a
     * concrete class that extends `java.lang.Throwable.`
     *
     * This contains information about the type use so that if a stub class is needed a class of the
     * appropriate structure can be fabricated to avoid spurious issues being reported.
     */
    private val requiredStubKindForClass = mutableMapOf<String, StubKind>()

    /**
     * Placeholder [SkeletonClassItem]s fabricated on demand by [StubClassBuilder] in
     * [getOrCreateClass]. Tracked separately from real [ClassOrigin.CLASS_PATH] classes (such as
     * those parsed from `--api-path` signature files) so only fabricated stubs are replaced if a
     * real declaration for the same class is parsed later. Backed by an identity set because
     * [ClassItem.equals] compares by `qualifiedName()` rather than object identity.
     */
    private val fabricatedStubs: MutableSet<SkeletonClassItem> =
        Collections.newSetFromMap(IdentityHashMap())

    /** Returns whether [classItem] is a placeholder stub fabricated by [StubClassBuilder]. */
    internal fun isFabricatedStub(classItem: SkeletonClassItem): Boolean =
        classItem in fabricatedStubs

    /**
     * Replace a previously fabricated [stubClass] with the real class produced by
     * [createReplacement].
     */
    internal fun replaceFabricatedStub(
        stubClass: SkeletonClassItem,
        createReplacement: () -> SkeletonClassItem,
    ): SkeletonClassItem {
        check(stubClass in fabricatedStubs) {
            "${stubClass.qualifiedName()} is not a fabricated stub"
        }
        return codebase.replaceStubClass(stubClass, createReplacement).also {
            fabricatedStubs.remove(stubClass)
        }
    }

    override fun newClassRegistered(classItem: ClassItem) {
        // A real class exists so a stub will not be created so the hint as to the kind of class
        // that the stubs should be is no longer needed.
        requiredStubKindForClass.remove(classItem.qualifiedName())
    }

    /** Override to return [PackageInfo.NO_COMMENT]. */
    override fun getPackageInfoFromUnderlyingModel(packageName: String) = PackageInfo.NO_COMMENT

    /**
     * Register that the class type requires a specific stub kind.
     *
     * If a concrete class already exists then this does nothing. Otherwise, this registers the
     * [StubKind] for the [ClassTypeItem.qualifiedName], making sure that it does not conflict with
     * any previous requirements.
     */
    fun requireStubKindFor(classTypeItem: ClassTypeItem, stubKind: StubKind) =
        requireStubKindFor(classTypeItem.qualifiedName, stubKind)

    /**
     * Register that [qualifiedName] requires [stubKind] if a stub class later needs to be
     * fabricated.
     */
    fun requireStubKindFor(qualifiedName: String, stubKind: StubKind) {
        // If a real class already exists then a stub will not need to be created.
        if (codebase.findClass(qualifiedName) != null) return

        val existing = requiredStubKindForClass[qualifiedName]
        val combined =
            if (existing == null) stubKind
            else
                existing.combineWith(stubKind)
                    ?: error(
                        "Mismatching required stub kinds for $qualifiedName, found $existing and $stubKind"
                    )
        requiredStubKindForClass[qualifiedName] = combined
    }

    /**
     * Gets an existing, or creates a new [ClassItem].
     *
     * Tries to find [qualifiedName] in [codebase]. If not found, then if a [classResolver] is
     * provided it will invoke that and return the [ClassItem] it returns if any. Otherwise, it will
     * create an empty stub class of the [StubKind] specified in [requiredStubKindForClass] or
     * [StubKind.CLASS] if no specific [StubKind] was required.
     *
     * Initializes outer classes and packages for the created class as needed.
     *
     * @param qualifiedName the fully qualified name of the class.
     * @param isOuterClassOfClassInThisCodebase if `true` then this is searching for an outer class
     *   of a class in this codebase, in which case this must only search classes in this codebase,
     *   otherwise it can search for external classes too.
     */
    internal fun getOrCreateClass(
        qualifiedName: String,
        isOuterClassOfClassInThisCodebase: Boolean = false,
    ): ClassItem {
        // Check this codebase first, if found then return it.
        codebase.findClass(qualifiedName)?.let {
            return it
        }

        // Only check for external classes if this is not searching for an outer class of a class in
        // this codebase and there is a class resolver that will populate the external classes.
        if (!isOuterClassOfClassInThisCodebase && classPathResolver != null) {
            // Try and resolve the class, returning it if it was found.
            classPathResolver.resolveClass(qualifiedName)?.let {
                return it
            }
        }

        val fullName = bestGuessAtFullName(qualifiedName)

        val outerClass =
            if (fullName.contains('.')) {
                // We created a new nested class stub. We need to fully initialize it with outer
                // classes, themselves possibly stubs
                val outerName = qualifiedName.extractOptionalQualifierName()!!
                val outerClass = getOrCreateClass(outerName, isOuterClassOfClassInThisCodebase)

                // As outerClass and stubClass are from the same codebase the outerClass must be a
                // DefaultClassItem so cast it to one so that the code below can use
                // DefaultClassItem methods.
                outerClass as SkeletonClassItem
            } else {
                null
            }

        // Find/create package
        val pkg =
            if (outerClass == null) {
                val pkgName = qualifiedName.extractPossiblyEmptyQualifierName()
                codebase.findOrCreatePackage(pkgName)
            } else {
                outerClass.containingPackage()
            }

        // Build a stub class of the required kind.
        val requiredStubKind = requiredStubKindForClass.remove(qualifiedName) ?: StubKind.CLASS

        return StubClassBuilder.build(
                assembler = this,
                qualifiedName = qualifiedName,
                containingClass = outerClass,
                containingPackage = pkg,
            ) {
                // Apply stub kind specific mutations to the stub class being built.
                requiredStubKind.mutator(this)
            }
            .also { fabricatedStubs.add(it) }
    }

    companion object {
        /** Create a [TextCodebaseAssembler]. */
        fun createAssembler(
            location: File,
            description: String,
            codebaseConfig: Codebase.Config,
            classPathResolver: ClassPathResolver?,
        ): TextCodebaseAssembler {
            val assembler =
                TextCodebaseAssembler(
                    codebaseFactory = { assembler ->
                        object :
                            DefaultCodebase(
                                location = location,
                                description = description,
                                preFiltered = true,
                                config = codebaseConfig,
                                trustedApi = true,
                                supportsDocumentation = false,
                                assembler = assembler,
                                // Create a [SelecteApi] instance that will be populated while
                                // parsing the signature files.
                                selectedApiFactory = SelectedApi.MUTABLE_FACTORY,
                            ) {
                            override fun annotationClassReferenced(originalName: String) {
                                (assembler as TextCodebaseAssembler).requireStubKindFor(
                                    originalName,
                                    StubKind.ANNOTATION_TYPE,
                                )
                            }

                            override fun defaultsForAnnotationClass(
                                qualifiedName: String,
                            ): AnnotationDefaults {
                                // Look up existing classes or classpath classes without
                                // fabricating an empty stub class and polluting packageTracker.
                                val classItem =
                                    findClass(qualifiedName)
                                        ?: classPathResolver?.resolveClass(qualifiedName)
                                return if (classItem?.isAnnotationType() == true) {
                                    classItem.annotationClass.defaults
                                } else {
                                    AnnotationDefaults.EMPTY
                                }
                            }
                        }
                    },
                    classPathResolver = classPathResolver,
                )

            // Make sure that if a stub class needs to be generated for the
            // `java.lang.annotation.Annotation` class, that it is marked as an interface.
            assembler.requireStubKindFor(JAVA_LANG_ANNOTATION_NON_NULL_TYPE, StubKind.INTERFACE)

            return assembler
        }
    }
}
