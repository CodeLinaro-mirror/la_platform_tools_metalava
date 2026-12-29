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

import com.android.tools.metalava.api.model.ApiModifier
import com.android.tools.metalava.api.model.ApiModifiers
import com.android.tools.metalava.api.model.ApiVisibility

interface BaseModifierList : ApiModifiers {
    /**
     * List of [ModifierList]s contained within this.
     *
     * Created on demand, useful for testing.
     */
    val keywordList: List<ModifierKeyword>

    override val annotations: List<AnnotationItem>

    /** The visibility level of this modifier list. */
    val visibilityLevel: VisibilityLevel

    override val visibility: ApiVisibility
        get() = visibilityLevel.toApiVisibility()

    override val modifiers: Set<ApiModifier>
        get() = buildSet {
            if (isStatic) add(ApiModifier.STATIC)
            if (isAbstract) add(ApiModifier.ABSTRACT)
            if (isFinal) add(ApiModifier.FINAL)
            if (isSynchronized) add(ApiModifier.SYNCHRONIZED)
            if (isNative) add(ApiModifier.NATIVE)
            if (isTransient) add(ApiModifier.TRANSIENT)
            if (isVolatile) add(ApiModifier.VOLATILE)
            if (isStrictFp) add(ApiModifier.STRICTFP)
            if (isDefault) add(ApiModifier.DEFAULT)
            if (isVarArg) add(ApiModifier.VARARG)
            if (isDeprecated) add(ApiModifier.DEPRECATED)
            if (isSealed) add(ApiModifier.SEALED)
            if (isNonSealed) add(ApiModifier.NON_SEALED)
            if (isConst) add(ApiModifier.CONST)
            if (isInfix) add(ApiModifier.INFIX)
            if (isOperator) add(ApiModifier.OPERATOR)
            if (isInline) add(ApiModifier.INLINE)
            if (isSuspend) add(ApiModifier.SUSPEND)
            if (isValue) add(ApiModifier.VALUE)
            if (isData) add(ApiModifier.DATA)
            if (isFunctional) add(ApiModifier.FUN)
            if (isCompanion) add(ApiModifier.COMPANION)
            if (isExhaustive) add(ApiModifier.EXHAUSTIVE)
            if (isExpect) add(ApiModifier.EXPECT)
            if (isActual) add(ApiModifier.ACTUAL)
        }

    override fun hasModifier(modifier: ApiModifier): Boolean =
        when (modifier) {
            ApiModifier.STATIC -> isStatic
            ApiModifier.ABSTRACT -> isAbstract
            ApiModifier.FINAL -> isFinal
            ApiModifier.SYNCHRONIZED -> isSynchronized
            ApiModifier.NATIVE -> isNative
            ApiModifier.TRANSIENT -> isTransient
            ApiModifier.VOLATILE -> isVolatile
            ApiModifier.STRICTFP -> isStrictFp
            ApiModifier.DEFAULT -> isDefault
            ApiModifier.VARARG -> isVarArg
            ApiModifier.DEPRECATED -> isDeprecated
            ApiModifier.SEALED -> isSealed
            ApiModifier.NON_SEALED -> isNonSealed
            ApiModifier.CONST -> isConst
            ApiModifier.INFIX -> isInfix
            ApiModifier.OPERATOR -> isOperator
            ApiModifier.INLINE -> isInline
            ApiModifier.SUSPEND -> isSuspend
            ApiModifier.VALUE -> isValue
            ApiModifier.DATA -> isData
            ApiModifier.FUN -> isFunctional
            ApiModifier.COMPANION -> isCompanion
            ApiModifier.EXHAUSTIVE -> isExhaustive
            ApiModifier.EXPECT -> isExpect
            ApiModifier.ACTUAL -> isActual
            else -> false
        }

    val isPublic: Boolean

    val isProtected: Boolean

    val isInternal: Boolean

    /** Whether the modifiers have internal visibility and the [PublishedApi] annotation. */
    fun isPublishedApi(): Boolean

    val isPrivate: Boolean

    val isPackagePrivate: Boolean

    val isPublicOrProtected: Boolean
        get() = isPublic || isProtected

    /**
     * Check if the [BaseModifierList] is accessible as part of an API.
     *
     * If this has [VisibilityLevel.INTERNAL] then it is only accessible if it is annotated with the
     * [PublishedApi] annotation.
     */
    fun hasApiVisibility(): Boolean

    val isStatic: Boolean

    val isAbstract: Boolean

    val isFinal: Boolean

    val isNative: Boolean

    val isSynchronized: Boolean

    val isStrictFp: Boolean

    val isTransient: Boolean

    val isVolatile: Boolean

    val isDefault: Boolean

    val isDeprecated: Boolean

    // Modifier in Kotlin, separate syntax (...) in Java but modeled as modifier here
    val isVarArg: Boolean

    // Kotlin and Java
    val isSealed: Boolean

    // Java only
    val isNonSealed: Boolean

    /**
     * A sealed class is exhaustive if all classes that inherit from it are publicly accessible, and
     * a client can do an exhaustive match on an instance of that sealed class without the need for
     * an else branch. This is being tracked because adding a new subclass to an exhaustive class
     * can create breaking changes for clients, so we want to raise a compatibility issue if that is
     * detected. For more information see b/447143803
     */
    val isExhaustive: Boolean

    val isFunctional: Boolean

    val isCompanion: Boolean

    val isInfix: Boolean

    val isConst: Boolean

    val isSuspend: Boolean

    val isOperator: Boolean

    val isInline: Boolean

    val isValue: Boolean

    val isData: Boolean

    val isExpect: Boolean

    val isActual: Boolean

    /**
     * Check whether this [ModifierList]'s modifiers are equivalent to the [other] [ModifierList]'s
     * modifiers.
     *
     * Modifier meaning does depend on the [Item] to which they belong, e.g. just because `final`
     * and `deprecated` are `false` does not mean that the [Item] is not final or deprecated as the
     * containing class may be final or deprecated.
     *
     * It is used for:
     * * Checking method overrides.
     * * Checking consistent of classes whose definition is split across multiple signature files.
     * * Testing the [InheritableItem.duplicate] works correctly.
     *
     * @param owner the optional [Item] that owns this [ModifierList] and which is used to tweak the
     *   check to make it take into account the content within which they are being used. If it is
     *   not provided then this will just compare modifiers like for like.
     *
     * TODO(b/356548977): Currently, [owner] only has an effect if it is a [MethodItem]. That is due
     *   to it historically only being used for method overrides. However, as the previous list
     *   shows that is no longer true so it will need to be updated to correctly handle the other
     *   cases.
     */
    fun equivalentTo(owner: Item?, other: BaseModifierList): Boolean

    /** Returns true if this modifier list contains the `@JvmSynthetic` annotation */
    fun hasJvmSyntheticAnnotation(): Boolean = hasAnnotation(AnnotationItem::isJvmSynthetic)

    /** Returns true if this modifier list contains the given annotation */
    fun isAnnotatedWith(qualifiedName: String): Boolean {
        return findAnnotation(qualifiedName) != null
    }

    /**
     * Returns the annotation of the given qualified name (or equivalent) if found in this modifier
     * list
     */
    override fun findAnnotation(qualifiedName: String): AnnotationItem? {
        return findAnnotation { qualifiedName == it.qualifiedName }
    }

    /**
     * Returns true if the visibility modifiers in this modifier list is as least as visible as the
     * ones in the given [other] modifier list
     */
    fun asAccessibleAs(other: BaseModifierList): Boolean {
        val otherLevel = other.visibilityLevel
        val thisLevel = visibilityLevel
        // Generally the access level enum order determines relative visibility. However, there is
        // an exception because
        // package private and internal are not directly comparable.
        val result = thisLevel >= otherLevel
        return when (otherLevel) {
            VisibilityLevel.PACKAGE_PRIVATE -> result && thisLevel != VisibilityLevel.INTERNAL
            VisibilityLevel.INTERNAL -> result && thisLevel != VisibilityLevel.PACKAGE_PRIVATE
            else -> result
        }
    }

    /** User visible description of the visibility in this modifier list */
    fun getVisibilityString(): String {
        return visibilityLevel.userVisibleDescription
    }

    /**
     * Like [getVisibilityString], but package private has no modifiers; this typically corresponds
     * to the source code for the visibility modifiers in the modifier list
     */
    fun getVisibilityModifiers(): String {
        return visibilityLevel.javaSourceCodeModifier
    }

    /**
     * Determines whether a class/interface with these modifiers could be a subtype of a sealed java
     * type.
     *
     * Returns `true` if any of [isFinal], [isSealed] or [isNonSealed] return true.
     */
    fun mayBeSubtypeOfJavaSealedType(): Boolean

    /**
     * Get a [MutableModifierList] from this.
     *
     * This will return the object on which it is called if that is already mutable, otherwise it
     * will create a separate mutable copy of this.
     */
    fun toMutable(): MutableModifierList

    /**
     * Get an immutable [ModifierList] from this.
     *
     * This will return the object on which it is called if that is already immutable, otherwise it
     * will create a separate immutable copy of this.
     */
    fun toImmutable(): ModifierList
}

/**
 * Returns the first annotation in the modifier list that matches the supplied predicate, or null
 * otherwise.
 */
inline fun BaseModifierList.findAnnotation(
    predicate: (AnnotationItem) -> Boolean
): AnnotationItem? {
    return annotations.firstOrNull(predicate)
}

/**
 * Returns true iff the modifier list contains any annotation that matches the supplied predicate.
 */
inline fun BaseModifierList.hasAnnotation(predicate: (AnnotationItem) -> Boolean): Boolean {
    return annotations.any(predicate)
}

interface ModifierList : BaseModifierList {
    /**
     * Take a snapshot of this for use in [targetCodebase].
     *
     * Creates a deep snapshot, including snapshots of each annotation for use in [targetCodebase].
     *
     * If [revertFromModifiers] is provided then any annotations on it that are not included in
     * signature files (such as `@SdkConstant` or `@ExportedProperty`) are also snapshotted and
     * merged into the returned [ModifierList].
     *
     * @param targetCodebase The [Codebase] of which the snapshot will be part.
     * @param revertFromModifiers The [ModifierList] of the item being reverted to the item owning
     *   this [ModifierList], or `null` if the item is not being reverted.
     */
    fun snapshot(
        targetCodebase: Codebase,
        revertFromModifiers: ModifierList? = null,
    ): ModifierList
}

/**
 * Context within which modifiers will be processed.
 *
 * This ensures consistent creation of [ModifierList] instances across the different [ItemKind]s.
 */
class ModifierContext
private constructor(
    private val itemKind: ItemKind,
    private val classKind: ClassKind?,
) {
    /**
     * Normalize [flags] to make them suitable for this [ModifierContext].
     *
     * Where [flags] is a bit set containing values from [ModifierFlags].
     *
     * This ensures consistent handling of [flags] across the different [ItemKind]s.
     */
    fun normalizeFlags(flags: Int, sourceLanguage: SourceLanguage): Int {
        // Remove any flags that are not appropriate for itemKind.
        var normalizedFlags =
            when (sourceLanguage) {
                SourceLanguage.JAVA -> {
                    flags and itemKind.javaModifierMask
                }
                else -> {
                    flags
                }
            }

        // Apply any ClassKind specific restrictions if appropriate.
        if (itemKind == ItemKind.CLASS && classKind != null) {
            normalizedFlags = normalizedFlags and classKind.javaModifierMask
        }

        return normalizedFlags
    }

    companion object {
        /** List of [ModifierContext]s indexed by [ItemKind.ordinal]. */
        private val modifierContextForItemKind =
            ItemKind.entries.map { ModifierContext(it, classKind = null) }

        /** List of [ModifierContext]s indexed by [ClassKind.ordinal]. */
        private val modifierContextForClassKind =
            ClassKind.entries.map { ModifierContext(ItemKind.CLASS, it) }

        /** Get a [ModifierContext] instance for [itemKind]. */
        fun forItemKind(itemKind: ItemKind) = modifierContextForItemKind[itemKind.ordinal]

        /** Get a [ModifierContext] instance for [classKind]. */
        fun forClassKind(classKind: ClassKind) = modifierContextForClassKind[classKind.ordinal]
    }
}
