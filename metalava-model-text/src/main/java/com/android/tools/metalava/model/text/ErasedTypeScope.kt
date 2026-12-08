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

package com.android.tools.metalava.model.text

import java.util.concurrent.atomic.AtomicReferenceArray

/**
 * Lexical scope mapping in-scope type parameter names (such as `T` in `<T extends CharSequence>`)
 * to their erased JVM type descriptors (such as `Ljava/lang/CharSequence;` or
 * `Ljava/lang/Object;`).
 *
 * Scopes can be nested (outer class -> inner class -> method/constructor) via [extend] and are safe
 * for concurrent read/resolution across threads (for example, when distinct streamed nested classes
 * share an enclosing class scope).
 */
sealed class ErasedTypeScope {

    /**
     * Looks up the erased JVM descriptor (e.g. `Ljava/lang/Object;`) for the type parameter named
     * [name], or returns `null` if [name] is not a type parameter in this scope or any enclosing
     * scope.
     */
    fun findDescriptor(name: String): String? = findDescriptor(name, resolving = null)

    /**
     * Internal lookup carrying the call-stack [resolving] chain to break cyclic bounds without
     * publishing temporary sentinel values into shared caches.
     */
    internal abstract fun findDescriptor(name: String, resolving: ResolvingEntry?): String?

    /**
     * Returns `true` if [name] refers to a type parameter declared in this scope or a parent
     * without triggering bound resolution.
     */
    abstract fun contains(name: String): Boolean

    /**
     * Returns a new [ErasedTypeScope] extending this scope with [typeParameters], or returns `this`
     * if [typeParameters] is empty.
     *
     * @param typeParameters the parsed type parameters declared by the class or callable.
     * @param resolver the [ErasedTypeDescriptorResolver] used to resolve explicit type parameter
     *   bounds.
     */
    fun extend(
        typeParameters: List<ParsedTypeParameter>,
        resolver: ErasedTypeDescriptorResolver,
    ): ErasedTypeScope {
        if (typeParameters.isEmpty()) {
            return this
        }
        return PopulatedScope(this, typeParameters, resolver)
    }

    /** Immutable stack node tracking an in-progress type parameter resolution on the call stack. */
    internal class ResolvingEntry(
        val scope: PopulatedScope,
        val index: Int,
        val next: ResolvingEntry?,
    ) {
        /** Returns `true` if ([scope], [index]) is already active on this resolution stack. */
        fun contains(scope: PopulatedScope, index: Int): Boolean {
            var current: ResolvingEntry? = this
            while (current != null) {
                if (current.scope === scope && current.index == index) {
                    return true
                }
                current = current.next
            }
            return false
        }
    }

    /** The root empty [ErasedTypeScope] with no type parameters in scope. */
    data object Empty : ErasedTypeScope() {
        override fun findDescriptor(name: String, resolving: ResolvingEntry?): String? = null

        override fun contains(name: String): Boolean = false
    }

    /**
     * Thread-confined wrapper passed into [ErasedTypeDescriptorResolver.resolveDescriptor] while
     * resolving a bound so recursive lookups carry the active [resolving] cycle-detection stack.
     */
    private class CycleDetectingScope(
        private val root: PopulatedScope,
        private val resolving: ResolvingEntry,
    ) : ErasedTypeScope() {
        override fun findDescriptor(name: String, resolving: ResolvingEntry?): String? =
            root.findDescriptor(name, resolving ?: this.resolving)

        override fun contains(name: String): Boolean = root.contains(name)
    }

    /**
     * An [ErasedTypeScope] containing one or more [typeParameters] on top of a [parent] scope.
     *
     * Bounds are resolved lazily on first lookup so forward-referenced type parameter bounds within
     * the same declaration (e.g. `<T extends U, U extends CharSequence>`) and self-referential
     * bounds (e.g. `<T extends Comparable<T>>`) are handled cleanly.
     */
    internal class PopulatedScope(
        private val parent: ErasedTypeScope,
        private val typeParameters: List<ParsedTypeParameter>,
        private val resolver: ErasedTypeDescriptorResolver,
    ) : ErasedTypeScope() {

        /**
         * Thread-safe cache of resolved erased descriptors indexed by position in [typeParameters].
         *
         * Entries remain `null` until their final descriptor has been computed so concurrent
         * readers never observe a transient cycle-breaker fallback.
         */
        private val resolved = AtomicReferenceArray<String>(typeParameters.size)

        override fun contains(name: String): Boolean =
            typeParameters.any { it.name == name } || parent.contains(name)

        override fun findDescriptor(name: String, resolving: ResolvingEntry?): String? {
            // Search backwards in case of duplicate type parameter names, matching innermost/last
            // declaration semantics.
            for (i in typeParameters.indices.reversed()) {
                val typeParameter = typeParameters[i]
                if (typeParameter.name == name) {
                    resolved.get(i)?.let {
                        return it
                    }
                    // Break cyclic bounds (e.g. `<T extends U, U extends T>`) using stack-local
                    // state rather than temporarily publishing a fallback into `resolved`.
                    if (resolving?.contains(this, i) == true) {
                        return JAVA_LANG_OBJECT_DESCRIPTOR
                    }
                    val firstBound = typeParameter.bounds.firstOrNull()
                    val descriptor =
                        if (firstBound == null) {
                            JAVA_LANG_OBJECT_DESCRIPTOR
                        } else {
                            val nextResolving = ResolvingEntry(this, i, resolving)
                            resolver.resolveDescriptor(
                                firstBound.type,
                                scope = CycleDetectingScope(this, nextResolving),
                            )
                        }
                    resolved.compareAndSet(i, null, descriptor)
                    return resolved.get(i) ?: descriptor
                }
            }
            return parent.findDescriptor(name, resolving)
        }
    }

    companion object {
        private const val JAVA_LANG_OBJECT_DESCRIPTOR = "Ljava/lang/Object;"
    }
}
