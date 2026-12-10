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

package com.android.tools.metalava.model

import com.android.tools.metalava.model.api.ApiSurfaceSelector
import com.android.tools.metalava.model.api.flags.ApiFlag
import com.android.tools.metalava.model.api.flags.ApiFlags
import com.android.tools.metalava.model.api.flags.optionalFlagName

/** The type of lambda that can construct a cache key from an [AnnotationItem]. */
private typealias KeyFactory = (annotationItem: AnnotationItem) -> String

/**
 * Policy-free base implementation of [AnnotationManager] providing [AnnotationInfo] caching,
 * attribute-sensitive cache keying, API surface selection, `@FlaggedApi` flag resolution,
 * suppress-compatibility meta-annotation resolution, and retention-based target computation.
 *
 * Normalization methods ([normalizeInputName] and [normalizeOutputName]) default to identity;
 * subclasses such as `DefaultAnnotationManager` override them and [computeTargets] to apply
 * toolchain- or platform-specific annotation policies.
 */
open class BaseAnnotationManager(
    final override val apiSurfaceSelector: ApiSurfaceSelector = ApiSurfaceSelector(),

    /**
     * The set of available [ApiFlag]s.
     *
     * If this is `null` then no [ApiFlag]s have been provided, otherwise it contains an [ApiFlag]
     * for every provided flag and will use a default for any others.
     */
    protected val apiFlags: ApiFlags? = null,

    /**
     * Meta-annotations that suppress compatibility checks on annotated items (e.g.
     * `kotlin.RequiresOptIn`).
     */
    protected val suppressCompatibilityMetaAnnotations: Set<String> = emptySet(),
    final override val typedefMode: TypedefMode = TypedefMode.NONE,

    /**
     * Predicate used to determine whether an annotation class is part of the API surface.
     *
     * When computing annotation targets, if the resolved annotation class does not match this
     * predicate, the annotation is excluded (yielding [NO_ANNOTATION_TARGETS]) unless it is a
     * typedef annotation and [typedefMode] is not [TypedefMode.NONE].
     */
    protected val annotationClassPredicate: FilterPredicate = MatchAllPredicate,
) : AnnotationManager {

    /**
     * A map from the annotation key (returned by [getKeyForAnnotationItem]) to the corresponding
     * [AnnotationInfo] (returned by [computeAnnotationInfo]).
     */
    private val annotationKeyToInfo = mutableMapOf<String, AnnotationInfo>()

    /**
     * Map from annotation name to the [KeyFactory] to use to create a cache key when
     * [AnnotationInfo] depends on annotation attributes and not just its qualified name.
     *
     * See [getKeyForAnnotationItem] to see how this is used.
     */
    private val annotationNameToKeyFactory: Map<String, KeyFactory> = buildMap {
        // All annotation names matched by API surface selection rules can match on attribute values
        // as well as the annotation name.
        for (name in apiSurfaceSelector.annotationNames) {
            put(name, ::useSourceAsKey)
        }

        // ApiFlags have been provided so the flag name specified on an
        // `android.annotation.FlaggedApi` will affect the state of the associated AnnotationInfo,
        // so include the flag name in the cache key for `FlaggedApi` annotations.
        if (apiFlags != null) {
            put(ANDROID_FLAGGED_API, ::useSourceAsKey)
        }
    }

    final override fun getAnnotationInfo(annotation: AnnotationItem): AnnotationInfo {
        val key = getKeyForAnnotationItem(annotation)
        val existing = annotationKeyToInfo[key]
        if (existing != null) {
            return existing
        }
        val info = computeAnnotationInfo(annotation)
        annotationKeyToInfo[key] = info
        return info
    }

    /**
     * Construct a key that differentiates between all instances of the annotation class with the
     * same qualified name as [annotationItem] that have different [AnnotationInfo].
     *
     * e.g. if annotation `A()` and `A(value=2)` would both produce the same [AnnotationInfo]
     * (because the `value` attribute is ignored when computing it) then they should just use `A` as
     * the key. However, if they would produce different [AnnotationInfo] objects (because the
     * `value` attribute is used when computing it) then they should create a key that includes the
     * `value`.
     */
    protected open fun getKeyForAnnotationItem(annotationItem: AnnotationItem): String {
        val qualifiedName = annotationItem.qualifiedName

        // Check to see if this requires a special [KeyFactory] and use it if it does.
        val keyFactory = annotationNameToKeyFactory[qualifiedName]
        if (keyFactory != null) {
            return keyFactory(annotationItem)
        }

        // No special key factory is needed so just use the qualified name as the key.
        return qualifiedName
    }

    /**
     * Compute an [AnnotationInfo] from the [annotationItem].
     *
     * This should only use attributes of the [annotationItem] if they are included in the key
     * returned by [getKeyForAnnotationItem] for this [annotationItem].
     */
    protected open fun computeAnnotationInfo(annotationItem: AnnotationItem): AnnotationInfo =
        LazyAnnotationInfo(annotationItem)

    override fun normalizeInputName(qualifiedName: String): String? = qualifiedName

    override fun normalizeOutputName(qualifiedName: String, target: AnnotationTarget): String =
        qualifiedName

    override fun hasSuppressCompatibilityMetaAnnotations(modifiers: ModifierList): Boolean {
        if (suppressCompatibilityMetaAnnotations.isEmpty()) {
            return false
        }
        return modifiers.hasAnnotation(AnnotationItem::isSuppressCompatibilityAnnotation)
    }

    /**
     * Compute the applicable [AnnotationTarget]s for [annotation].
     *
     * Care must be taken to ensure that this only accesses [AnnotationItem.qualifiedName],
     * [AnnotationItem.apiFlag] (for [ANDROID_FLAGGED_API]), and [AnnotationItem.resolve]. In
     * particular, it must NOT access other attributes unless [getKeyForAnnotationItem] includes
     * them in the cache key.
     */
    protected open fun computeTargets(annotation: AnnotationItem): Set<AnnotationTarget> {
        if (annotation.qualifiedName == ANDROID_FLAGGED_API) {
            return annotation.apiFlag?.annotationTargets ?: ANNOTATION_IN_ALL_STUBS
        }

        // See if the annotation is pointing to an annotation class that is part of the API; if
        // not, skip it.
        val cls = annotation.resolve() ?: return NO_ANNOTATION_TARGETS
        if (!annotationClassPredicate.test(cls)) {
            if (typedefMode != TypedefMode.NONE) {
                if (cls.modifiers.hasAnnotation(AnnotationItem::isTypeDefAnnotation)) {
                    return ANNOTATION_SIGNATURE_ONLY
                }
            }

            return NO_ANNOTATION_TARGETS
        }

        if (cls.isAnnotationType) {
            val retention = cls.annotationClass.retention
            if (
                retention == AnnotationRetention.RUNTIME ||
                    retention == AnnotationRetention.CLASS ||
                    retention == AnnotationRetention.BINARY
            ) {
                return ANNOTATION_IN_ALL_STUBS
            }
        }

        return ANNOTATION_EXTERNAL
    }

    /**
     * Lazy [AnnotationInfo] implementation backed by this [BaseAnnotationManager].
     *
     * Properties are initialized lazily to avoid doing more work than necessary.
     */
    private inner class LazyAnnotationInfo(
        private val annotationItem: AnnotationItem,
    ) : AnnotationInfo {

        private val qualifiedName = annotationItem.qualifiedName

        override val targets by lazy(LazyThreadSafetyMode.NONE) { computeTargets(annotationItem) }

        override val typeNullability = computeTypeNullability(qualifiedName)

        /** Compute lazily to avoid doing any more work than strictly necessary. */
        override val surfaceData by
            lazy(LazyThreadSafetyMode.NONE) {
                apiSurfaceSelector.findSurfaceAnnotationData(annotationItem)
            }

        override val apiFlag by
            lazy(LazyThreadSafetyMode.NONE) { getFlagForAnnotation(annotationItem) }

        private fun getFlagForAnnotation(annotationItem: AnnotationItem): ApiFlag? {
            if (qualifiedName != ANDROID_FLAGGED_API) return null
            val flags = apiFlags ?: return ApiFlag.KEEP_ALL
            val flagName = annotationItem.optionalFlagName ?: return ApiFlag.KEEP_ALL
            return flags[flagName]
        }

        override val annotationClass
            get() = annotationClassItem?.annotationClass

        /** Resolve the [AnnotationItem] to a [ClassItem] lazily. */
        private val annotationClassItem by lazy(LazyThreadSafetyMode.NONE, annotationItem::resolve)

        /** Flag to detect whether [checkResolvedAnnotationClass] is in a cycle. */
        private var isCheckingResolvedAnnotationClass = false

        /**
         * Check to see whether the resolved annotation class matches the supplied predicate.
         *
         * If the annotation class could not be resolved or the annotation is part of a cycle, e.g.
         * `java.lang.annotation.Retention` is annotated with itself, then returns false, otherwise
         * it returns the result of applying the supplied predicate to the resolved class.
         */
        private fun checkResolvedAnnotationClass(test: (ClassItem) -> Boolean): Boolean {
            if (isCheckingResolvedAnnotationClass) {
                return false
            }

            try {
                isCheckingResolvedAnnotationClass = true

                val resolved = annotationClassItem ?: return false
                return test(resolved)
            } finally {
                isCheckingResolvedAnnotationClass = false
            }
        }

        private fun isDirectlyExperimental(qualifiedName: String): Boolean {
            return qualifiedName == SUPPRESS_COMPATIBILITY_ANNOTATION_QUALIFIED ||
                suppressCompatibilityMetaAnnotations.contains(qualifiedName)
        }

        /**
         * If true then this annotation will suppress compatibility checking on annotated items.
         *
         * This is true if this annotation is directly annotated with a suppress annotation, or is
         * annotated directly with an annotation that is annotated with a suppress annotation. It
         * won't check more than 1 level up (see b/460835117).
         */
        override val suppressCompatibility by
            lazy(LazyThreadSafetyMode.NONE) {
                isDirectlyExperimental(qualifiedName) ||
                    checkResolvedAnnotationClass {
                        it.modifiers.annotations.any { metaAnnotation ->
                            isDirectlyExperimental(metaAnnotation.qualifiedName)
                        }
                    }
            }
    }

    companion object {
        /** Use the complete source representation of [annotationItem] as its cache key. */
        private fun useSourceAsKey(annotationItem: AnnotationItem): String {
            val qualifiedName = annotationItem.qualifiedName
            val attributes = annotationItem.attributes
            if (attributes.isEmpty()) {
                return qualifiedName
            }
            return buildString {
                append(qualifiedName)
                append("(")
                attributes.forEachIndexed { index, attribute ->
                    if (index > 0) {
                        append(",")
                    }
                    append(attribute)
                }
                append(")")
            }
        }
    }
}
