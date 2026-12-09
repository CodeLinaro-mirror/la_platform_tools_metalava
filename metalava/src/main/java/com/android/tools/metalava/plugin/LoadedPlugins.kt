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

package com.android.tools.metalava.plugin

/**
 * Set of loaded plugin instances of type [T] together with the [AutoCloseable] resources that own
 * their backing loaders.
 *
 * Call [close] deterministically after all plugin sessions have been closed so underlying resources
 * (such as JAR file handles) are released in reverse acquisition order. [close] invokes each
 * backing [AutoCloseable] on every call, so idempotency depends on those resources; callers must
 * not use [plugins] after [close] returns.
 */
class LoadedPlugins<T : Any>(
    plugins: List<T>,
    closeables: List<AutoCloseable>,
) : AutoCloseable {
    /** Discovered plugins in declared load order. */
    val plugins: List<T> = java.util.List.copyOf(plugins)

    private val closeables: List<AutoCloseable> = java.util.List.copyOf(closeables)

    override fun close() {
        closeAll(closeables)
    }

    companion object {
        private val EMPTY = LoadedPlugins<Any>(emptyList(), emptyList())

        /** Returns a shared empty [LoadedPlugins] instance with no resources to close. */
        @Suppress("UNCHECKED_CAST")
        fun <T : Any> empty(): LoadedPlugins<T> = EMPTY as LoadedPlugins<T>

        /**
         * Closes every resource in [closeables] in reverse order, attaching subsequent failures via
         * [Throwable.addSuppressed].
         *
         * When [initialError] is provided, all close failures are attached to it and this method
         * returns without throwing so the caller can rethrow [initialError] directly. Otherwise,
         * the first close failure is thrown after attempting to close every remaining resource.
         */
        internal fun closeAll(
            closeables: List<AutoCloseable>,
            initialError: Throwable? = null,
        ) {
            var firstError = initialError
            for (closeable in closeables.asReversed()) {
                try {
                    closeable.close()
                } catch (t: Throwable) {
                    if (firstError == null) {
                        firstError = t
                    } else if (t !== firstError) {
                        firstError.addSuppressed(t)
                    }
                }
            }
            if (initialError == null && firstError != null) {
                throw firstError
            }
        }
    }
}
