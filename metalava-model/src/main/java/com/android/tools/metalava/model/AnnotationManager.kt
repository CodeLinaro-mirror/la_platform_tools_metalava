/*
 * Copyright (C) 2023 The Android Open Source Project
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

import com.android.tools.metalava.model.annotation.AnnotationClass
import com.android.tools.metalava.model.api.ApiSurfaceSelector

/** Provides support for managing annotations within Metalava. */
interface AnnotationManager {
    /**
     * The [ApiSurfaceSelector] used by this [AnnotationManager] to match API surface annotations
     * and keep track of whether unannotated items are included in a surface.
     */
    val apiSurfaceSelector: ApiSurfaceSelector

    /** Get the [AnnotationInfo] for the specified [annotation]. */
    fun getAnnotationInfo(annotation: AnnotationItem): AnnotationInfo

    /**
     * Maps an annotation name to the name to be used internally.
     *
     * Annotations that should not be used internally are mapped to null.
     */
    fun normalizeInputName(qualifiedName: String): String?

    /**
     * Maps an annotation name to the name to be used in signatures/stubs/external annotation files.
     */
    fun normalizeOutputName(
        qualifiedName: String,
        target: AnnotationTarget = AnnotationTarget.SIGNATURE_FILE
    ): String

    /**
     * Checks to see if the modifiers contain any suppress compatibility annotations.
     *
     * Returns `true` if it does, `false` otherwise. If `true` then the owning item (and any
     * contents) will have their compatibility checks suppressed but they may still be written to
     * API files or stub JARs.
     *
     * "Suppress compatibility" meta-annotations allow Metalava to handle concepts like Jetpack
     * experimental APIs, where developers can use the [RequiresOptIn] meta-annotation to mark
     * feature sets with unstable APIs.
     */
    fun hasSuppressCompatibilityMetaAnnotations(modifiers: ModifierList): Boolean = false

    /** Determine how to handle typedef annotations, i.e. annotations like `@IntDef`. */
    val typedefMode: TypedefMode
}

/**
 * A no op implementation of [AnnotationManager] that is suitable for use by the deprecated,
 * external use only `ApiFile.parseApi(String,String,Boolean?)` and the for test only
 * `ApiFile.parseApi(String,String,ClassResolver?)` methods.
 *
 * This is used when loading an API signature from a text file and makes the following assumptions:
 * * The annotation names are correct and do not need mapping into another form.
 * * The annotations can be used in all stubs.
 */
internal class NoOpAnnotationManager : BaseAnnotationManager() {

    override fun computeAnnotationInfo(annotationItem: AnnotationItem) =
        NoOpAnnotationInfo(annotationItem)
}

/**
 * [AnnotationInfo] implementation used by [NoOpAnnotationManager].
 *
 * This class just sets the properties that can be determined simply by looking at the
 * [qualifiedName]. Any other properties are set to the default, usually `false`.
 */
internal class NoOpAnnotationInfo(
    /** The [AnnotationItem], needed for retrieving the [AnnotationClass]. */
    private val annotationItem: AnnotationItem,
) : AnnotationInfo {
    /** The fully qualified and normalized name of the annotation class. */
    private val qualifiedName: String = annotationItem.qualifiedName

    override val targets
        get() = ANNOTATION_IN_ALL_STUBS

    override val typeNullability = computeTypeNullability(qualifiedName)

    override val surfaceData
        get() = null

    override val apiFlag
        get() = null

    override val suppressCompatibility
        get() = qualifiedName == SUPPRESS_COMPATIBILITY_ANNOTATION_QUALIFIED

    override val annotationClass: AnnotationClass?
        get() = annotationItem.resolve()?.annotationClass
}

/**
 * Get a [NoOpAnnotationManager], creates a new one on each call as it caches information specific
 * to a [Codebase].
 */
val noOpAnnotationManager: AnnotationManager
    get() = NoOpAnnotationManager()
