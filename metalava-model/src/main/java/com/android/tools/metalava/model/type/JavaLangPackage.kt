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

package com.android.tools.metalava.model.type

import com.android.tools.metalava.model.ClassResolver
import com.android.tools.metalava.model.JAVA_LANG_PACKAGE
import com.android.tools.metalava.model.JAVA_LANG_PREFIX
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Encapsulates information about the contents of the `java.lang` package obtained from a number of
 * different sources, e.g. a [ClassResolver] or Metalava's own classpath, depending on what is
 * available.
 *
 * @param maxNegativeCacheSize maximum number of negative (`false`) lookup results to cache so
 *   repeated lookups of arbitrary non-`java.lang` names cannot grow the cache without bound.
 */
abstract class JavaLangPackage(
    private val maxNegativeCacheSize: Int = DEFAULT_MAX_NEGATIVE_CACHE_SIZE,
) {
    init {
        require(maxNegativeCacheSize >= 0) {
            "maxNegativeCacheSize must be non-negative, was $maxNegativeCacheSize"
        }
    }

    /**
     * Thread-safe cache for positive (`true`) and bounded negative (`false`) results of [check].
     */
    private val nameToBoolean = ConcurrentHashMap<String, Boolean>()

    /** Number of negative (`false`) entries currently stored in [nameToBoolean]. */
    private val negativeCacheSize = AtomicInteger()

    /**
     * Check to see if [name] exists.
     *
     * @param name the qualified name of a class in `java.lang` package and not its sub-packages.
     */
    fun containsQualified(name: String): Boolean {
        require(name.startsWith(JAVA_LANG_PREFIX)) { "'$name' must start with '$JAVA_LANG_PREFIX'" }
        require(name.lastIndexOf('.') == JAVA_LANG_PACKAGE.length) {
            "'$name' must not be in a sub-package of '$JAVA_LANG_PACKAGE'"
        }
        nameToBoolean[name]?.let {
            return it
        }
        val exists = check(name)
        if (exists) {
            nameToBoolean[name] = true
        } else if (reserveNegativeSlot()) {
            if (nameToBoolean.putIfAbsent(name, false) != null) {
                // Another thread already cached this name; release the reserved slot.
                negativeCacheSize.decrementAndGet()
            }
        }
        return exists
    }

    /**
     * Attempts to reserve one slot for caching a negative lookup result without exceeding
     * [maxNegativeCacheSize].
     */
    private fun reserveNegativeSlot(): Boolean {
        while (true) {
            val current = negativeCacheSize.get()
            if (current >= maxNegativeCacheSize) {
                return false
            }
            if (negativeCacheSize.compareAndSet(current, current + 1)) {
                return true
            }
        }
    }

    protected abstract fun check(name: String): Boolean

    companion object {
        /** Default maximum number of negative lookup results cached by a [JavaLangPackage]. */
        private const val DEFAULT_MAX_NEGATIVE_CACHE_SIZE = 1024

        /**
         * A [JavaLangPackage] implementation that uses reflection to check the running process's
         * `java.lang` package.
         *
         * This may not be exactly the same as the `java.lang` package that is usable from the API
         * being read, but it is better than just assuming every unqualified type is part of
         * `java.lang`.
         */
        val DEFAULT: JavaLangPackage = JavaLangPackageViaReflection()
    }

    private class JavaLangPackageViaReflection : JavaLangPackage() {
        override fun check(name: String) =
            try {
                // Load via the bootstrap classloader without running class initializers so this
                // works on both desktop JVMs and Android ART (which lacks
                // ClassLoader.getPlatformClassLoader()).
                Class.forName(name, false, null)
                true
            } catch (_: ClassNotFoundException) {
                // The class could not be found so it does not exist.
                false
            }
    }
}
