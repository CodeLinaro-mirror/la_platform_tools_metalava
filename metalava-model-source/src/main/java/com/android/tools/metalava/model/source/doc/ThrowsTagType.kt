/*
 * Copyright (C) 2025 The Android Open Source Project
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

package com.android.tools.metalava.model.source.doc

import com.android.tools.metalava.model.ClassItem
import com.android.tools.metalava.model.ClassResolver
import com.android.tools.metalava.model.ClassTypeItem
import com.android.tools.metalava.model.ExternalReferencableItem
import com.android.tools.metalava.model.InvalidReferencableItem
import com.android.tools.metalava.model.JAVA_LANG_OBJECT
import com.android.tools.metalava.model.JAVA_LANG_THROWABLE
import com.android.tools.metalava.model.LambdaTypeItem
import com.android.tools.metalava.model.TypeParameterItem
import com.android.tools.metalava.model.VariableTypeItem
import com.android.tools.metalava.model.scope.NameClassification
import com.android.tools.metalava.model.source.SourceModelIssues
import com.android.tools.metalava.model.source.javadoc.JavadocContent
import com.android.tools.metalava.reporter.LocationSpecificReporter

/** [TagType] for `@throws` block tag. */
internal class ThrowsTagType() : TagType<ThrowsTagData>("throws", TagTypeForm.BLOCK) {
    override fun extractData(
        context: DocCommentContext,
        reporter: LocationSpecificReporter,
        text: CharSequence
    ): ExtractDataResult<ThrowsTagData>? {
        val throwsName = text.findLeadingIdentifier() ?: return null

        // Leave @throws and @exception names in Kotlin comments unresolved (matching
        // LabeledRefTagType), avoiding partial java.lang qualification and spurious UnresolvedLink
        // warnings on KDoc '[Exception]' or Kotlin-imported exception names.
        val throwableReference =
            if (context.isKotlin) {
                ClassReference(throwsName)
            } else {
                // Resolve the class name to a fully qualified class reference or type parameter,
                // including any `{@if (flag(...))}` scope covering the throwable identifier.
                val referenceContext = context.forTextRange(text, 0, throwsName.length)
                resolveThrowableType(referenceContext, reporter, throwsName)
                    ?: ClassReference(throwsName)
            }

        return ExtractDataResult(
            tagData =
                ThrowsTagData(
                    throwableReference,
                ),
            // The throwable name and any following whitespace must be removed from the content as
            // they are part of [ThrowsTagData].
            consumedContent = text.skipForwardsOverLeadingWhitespace(throwsName.length),
        )
    }

    /**
     * Resolve [typeName] (which may be a reference to a class or a type parameter) to a
     * [TypeReference], if possible.
     */
    private fun resolveThrowableType(
        context: DocCommentContext,
        reporter: LocationSpecificReporter,
        typeName: String
    ): TypeReference? {
        val resolved = context.resolveItemReference(typeName, NameClassification.TYPE)
        return when (resolved) {
            is ClassItem -> {
                if (!resolved.isThrowableOrUnknown()) {
                    reporter.report(
                        SourceModelIssues.INVALID_DOC_THROWS_TYPE,
                        "Invalid @throws type '$typeName': ${resolved.classKind.description} " +
                            "${resolved.qualifiedName} does not extend $JAVA_LANG_THROWABLE",
                    )
                    return null
                }
                resolved.toResolvedReference(
                    context,
                    reporter,
                    isDirectClassReference = false,
                )
            }

            // Type parameters cannot be hidden independently of their declaring item.
            is TypeParameterItem -> {
                val classResolver =
                    context.containingClassItem?.codebase ?: ClassResolver.RETURN_NULL
                if (!resolved.isThrowableOrUnknown(classResolver)) {
                    reporter.report(
                        SourceModelIssues.INVALID_DOC_THROWS_TYPE,
                        "Invalid @throws type '$typeName': type parameter '${resolved.toSource()}' " +
                            "does not extend $JAVA_LANG_THROWABLE",
                    )
                    return null
                }
                resolved.toResolvedReference()
            }
            is ExternalReferencableItem -> null
            is InvalidReferencableItem -> {
                resolved.reportIssue(reporter)
                null
            }

            // This should never happen as passing in NameClassification.TYPE above should limit the
            // returned types to ClassItem, TypeParameterItem, ExternalReferencableItem, or
            // InvalidReferencableItem.
            else -> error("type '$typeName' was resolved to an unknown type $resolved")
        }
    }

    /**
     * Returns `true` if this [ClassItem] is `java.lang.Throwable` or a subclass of it, or if its
     * superclass chain ends at an unresolved class (so throwability cannot be disproved on an
     * incomplete classpath). Returns `false` if this item is definitely not a `Throwable` (such as
     * an interface, enum, annotation, record, or a class whose hierarchy reaches
     * `java.lang.Object`).
     */
    private fun ClassItem.isThrowableOrUnknown(): Boolean {
        var current: ClassItem = this
        var visited: MutableSet<ClassItem>? = null
        var steps = 0
        while (true) {
            if (!current.isClass) return false
            if (current.qualifiedName == JAVA_LANG_THROWABLE) return true
            if (current.qualifiedName == JAVA_LANG_OBJECT) return false

            val superClassType = current.superClassType ?: return false
            if (superClassType.qualifiedName == JAVA_LANG_THROWABLE) return true
            if (superClassType.qualifiedName == JAVA_LANG_OBJECT) return false

            // If the explicit superclass cannot be resolved (incomplete classpath), treat
            // throwability as unknown to avoid false positives.
            val superClass = superClassType.resolveClass(current.codebase) ?: return true

            // Guard against supertype cycles (e.g. mixed-flag hierarchy inversions) without
            // allocating for typical acyclic hierarchies.
            if (++steps > 8) {
                val seen = visited ?: HashSet<ClassItem>().also { visited = it }
                if (!seen.add(superClass)) return false
            }
            current = superClass
        }
    }

    /**
     * Returns `true` if any bound of this [TypeParameterItem] is (or may be, on an incomplete
     * classpath) a subtype of `java.lang.Throwable`, traversing transitive type-parameter bounds.
     *
     * A resolved non-`Throwable` class/enum/record bound rules out `java.lang.Throwable` by single
     * inheritance regardless of other bounds. Per JLS 4.4, only the leading bound (`index == 0`) in
     * a Java intersection type bound can be a class, so unresolved additional (`&`) bounds do not
     * make throwability indeterminate.
     */
    private fun TypeParameterItem.isThrowableOrUnknown(
        classResolver: ClassResolver,
        visited: MutableSet<TypeParameterItem>? = null,
    ): Boolean {
        var hasUnresolvedLeadingBound = false
        for ((index, bound) in typeBounds.withIndex()) {
            when (bound) {
                is ClassTypeItem -> {
                    when (bound.qualifiedName) {
                        JAVA_LANG_THROWABLE -> return true
                        JAVA_LANG_OBJECT -> continue
                    }
                    val resolved = bound.resolveClass(classResolver)
                    if (resolved == null) {
                        // Per JLS 4.4, only the first bound in a Java intersection can be a class;
                        // additional bounds (`& ...`) are interfaces and cannot extend
                        // java.lang.Throwable.
                        if (index == 0) hasUnresolvedLeadingBound = true
                    } else if (resolved.isThrowableOrUnknown()) {
                        return true
                    } else if (!resolved.isInterface && !resolved.isAnnotationType) {
                        // A resolved non-Throwable class/enum/record bound rules out Throwable by
                        // single inheritance regardless of any other bounds.
                        return false
                    }
                }
                is LambdaTypeItem -> continue
                is VariableTypeItem -> {
                    val target = bound.asTypeParameter
                    val seen =
                        visited
                            ?: HashSet<TypeParameterItem>().apply { add(this@isThrowableOrUnknown) }
                    if (seen.add(target) && target.isThrowableOrUnknown(classResolver, seen)) {
                        return true
                    }
                }
            }
        }
        return hasUnresolvedLeadingBound
    }
}

/** Tag specific data for the `@throws` block tag. */
internal data class ThrowsTagData(
    /** The reference to the throwable type, could be a class or a type parameter. */
    val throwableType: TypeReference,
) : TagData {
    override fun compareTo(other: TagData): Int {
        other as ThrowsTagData
        return compareValues(throwableType, other.throwableType)
    }

    override fun printTagContents(contentPrinter: JavadocContentPrinter, content: JavadocContent?) {
        val writer = contentPrinter.writer
        writer.print(" ")
        writer.print(throwableType.fullyQualifiedForm)

        // Print the remaining content. Always preceded by a space as any leading whitespace has
        // been trimmed from it.
        content?.printWithLeadingSpaceTo(contentPrinter)
    }

    override fun textMatches(predicate: (String) -> Boolean) =
        predicate(throwableType.fullyQualifiedForm)
}
