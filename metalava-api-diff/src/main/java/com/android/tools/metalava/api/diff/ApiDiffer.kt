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

package com.android.tools.metalava.api.diff

import com.android.tools.metalava.api.model.ApiCodebase
import java.util.ServiceLoader

/**
 * Entry point for computing structured, callback-driven API diffs between two [ApiCodebase]
 * instances.
 *
 * Backed at runtime by an [ApiDifferProvider] discovered via [ServiceLoader] (provided by
 * `:metalava-api-diff-impl`).
 */
class ApiDiffer private constructor() {
    companion object {
        /**
         * Diffs [oldCodebase] against [newCodebase] according to [options] and delivers strictly
         * bracketed, sorted, diff-only callbacks to [listener].
         *
         * @throws IllegalArgumentException if either codebase was not produced by Metalava.
         * @throws IllegalStateException if no [ApiDifferProvider] is available on the runtime
         *   classpath.
         */
        @JvmStatic
        @Suppress("ExecutorRegistration")
        fun diff(
            oldCodebase: ApiCodebase,
            newCodebase: ApiCodebase,
            options: ApiDiffOptions,
            listener: ApiDiffListener,
        ) {
            loadProvider().diff(oldCodebase, newCodebase, options, listener)
        }

        /**
         * Discovers an [ApiDifferProvider] via [ServiceLoader], preferring [ApiDiffer]'s own
         * classloader and falling back to the thread context classloader.
         */
        private fun loadProvider(): ApiDifferProvider {
            val ownLoader = ApiDiffer::class.java.classLoader
            val ownProvider =
                ServiceLoader.load(ApiDifferProvider::class.java, ownLoader).firstOrNull()
            if (ownProvider != null) {
                return ownProvider
            }

            // Fall back to the thread context classloader so isolated/plugin environments can
            // supply the runtime implementation separately from the API module's classloader.
            val contextLoader = Thread.currentThread().contextClassLoader
            if (contextLoader != null && contextLoader !== ownLoader) {
                val contextProvider =
                    ServiceLoader.load(ApiDifferProvider::class.java, contextLoader).firstOrNull()
                if (contextProvider != null) {
                    return contextProvider
                }
            }

            throw IllegalStateException(
                "No ApiDifferProvider found on the classpath. Ensure the Metalava diff runtime " +
                    "is available at runtime."
            )
        }
    }
}
