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

package com.android.tools.metalava.api.signature

import com.android.tools.metalava.api.model.ApiClass
import com.android.tools.metalava.api.model.ApiClassHeader
import com.android.tools.metalava.api.model.ApiCodebase
import com.android.tools.metalava.api.model.InternalMetalavaModelApi
import java.io.File
import java.util.ServiceLoader
import java.util.function.Consumer
import java.util.function.Predicate
import java.util.stream.Stream

/**
 * Entry point for parsing Metalava API signature files (`.txt`) eagerly into a read-only
 * [ApiCodebase] or streaming codebase-free [ApiClass] declarations incrementally.
 *
 * Backed at runtime by [SignatureReaderProvider] (for eager parsing) and [SignatureStreamProvider]
 * (for incremental streaming), discovered via [ServiceLoader] (provided by `:metalava-model-text`).
 *
 * ## Thread safety
 * - Independent calls to [parse], [parseFiles], [streamClasses], and [streamEnrichedDelta] are safe
 *   to invoke concurrently from multiple threads, provided each call supplies independent
 *   [SignatureInput] instances (for example, unshared [java.io.InputStream]s) and any shared
 *   callbacks ([SignatureParseOptions.diagnosticHandler], [AnnotationMode.filtered] predicates,
 *   `shouldObserveBaseClass`, `baseClassObserver`) are thread-safe.
 * - Returned [ApiCodebase], [Stream], and [ApiClass] instances are **not** thread-safe for
 *   concurrent multi-threaded reads because implementations use unsynchronized lazy initialization
 *   internally. Confine each instance to a single thread at a time (or synchronize externally), and
 *   publish it safely when transferring it to another thread.
 * - Distinct [ApiClass] instances consumed sequentially on one thread from [streamClasses] or
 *   [streamEnrichedDelta] may be processed independently on different worker threads after safe
 *   publication (for example, submitting each class to an `ExecutorService`), provided no single
 *   [ApiClass] instance is accessed concurrently by multiple threads.
 */
class SignatureReader private constructor() {
    companion object {
        /**
         * Parses one or more signature [files] into a single [ApiCodebase] using
         * [SignatureParseOptions.DEFAULT].
         *
         * @throws IllegalArgumentException if [files] is empty.
         * @throws SignatureParseException if any file cannot be read or contains invalid syntax.
         */
        @JvmStatic
        @Throws(SignatureParseException::class)
        fun parseFiles(files: List<File>): ApiCodebase =
            parseFiles(files, SignatureParseOptions.DEFAULT)

        /**
         * Parses one or more signature [files] into a single [ApiCodebase] using [options].
         *
         * @param files the signature files to parse and merge.
         * @param options controls legacy format fallback and recoverable diagnostic handling.
         * @throws IllegalArgumentException if [files] is empty.
         * @throws SignatureParseException if any file cannot be read, contains invalid syntax, or
         *   [SignatureParseOptions.legacyFormatSpecifier] is invalid.
         */
        @JvmStatic
        @Throws(SignatureParseException::class)
        fun parseFiles(
            files: List<File>,
            options: SignatureParseOptions,
        ): ApiCodebase {
            require(files.isNotEmpty()) { "files must not be empty" }
            return parse(files.map(SignatureInput::fromFile), options)
        }

        /**
         * Parses a single [SignatureInput] into an [ApiCodebase] using
         * [SignatureParseOptions.DEFAULT].
         *
         * @throws SignatureParseException if [input] cannot be read or contains invalid syntax.
         */
        @JvmStatic
        @Throws(SignatureParseException::class)
        fun parse(input: SignatureInput): ApiCodebase = parse(input, SignatureParseOptions.DEFAULT)

        /**
         * Parses a single [SignatureInput] into an [ApiCodebase] using [options].
         *
         * @param input the signature input to parse.
         * @param options controls legacy format fallback and recoverable diagnostic handling.
         * @throws SignatureParseException if [input] cannot be read, contains invalid syntax, or
         *   [SignatureParseOptions.legacyFormatSpecifier] is invalid.
         */
        @JvmStatic
        @Throws(SignatureParseException::class)
        fun parse(
            input: SignatureInput,
            options: SignatureParseOptions,
        ): ApiCodebase = parse(listOf(input), options)

        /**
         * Parses one or more [SignatureInput]s into a single [ApiCodebase] using
         * [SignatureParseOptions.DEFAULT].
         *
         * @throws IllegalArgumentException if [inputs] is empty.
         * @throws SignatureParseException if any input cannot be read or contains invalid syntax.
         */
        @JvmStatic
        @Throws(SignatureParseException::class)
        fun parse(inputs: List<SignatureInput>): ApiCodebase =
            parse(inputs, SignatureParseOptions.DEFAULT)

        /**
         * Parses one or more [SignatureInput]s into a single [ApiCodebase] using [options].
         *
         * @param inputs the signature inputs to parse and merge.
         * @param options controls legacy format fallback and recoverable diagnostic handling.
         * @throws IllegalArgumentException if [inputs] is empty.
         * @throws SignatureParseException if any input cannot be read, contains invalid syntax, or
         *   [SignatureParseOptions.legacyFormatSpecifier] is invalid.
         */
        @JvmStatic
        @Throws(SignatureParseException::class)
        fun parse(
            inputs: List<SignatureInput>,
            options: SignatureParseOptions,
        ): ApiCodebase {
            require(inputs.isNotEmpty()) { "inputs must not be empty" }
            return parseWithLoadedProvider(inputs, options)
        }

        /**
         * Streams all classes from one or more sorted [inputs] using
         * [SignatureStreamOptions.DEFAULT].
         *
         * See [streamClasses] accepting [SignatureStreamOptions] for lazy reading, stream-closing,
         * codebase-free [ApiClass], and checked [SignatureParseException] semantics.
         *
         * @param inputs the signature inputs to stream, ordered narrowest to widest.
         * @throws IllegalArgumentException if [inputs] is empty.
         * @throws SignatureParseException if any input has invalid syntax, cannot be read, or is
         *   not strictly sorted.
         */
        @JvmStatic
        @Throws(SignatureParseException::class)
        fun streamClasses(
            inputs: List<SignatureInput>,
        ): Stream<ApiClass> = streamClasses(inputs, SignatureStreamOptions.DEFAULT)

        /**
         * Streams all classes from one or more sorted [inputs], ordered from narrowest to widest
         * API surface, merging overlapping class definitions on the fly via K-way sorted merge.
         *
         * Reading and parsing [inputs] is lazy: inputs are read on first stream consumption, and
         * internal parser and cursor state is released automatically on EOF, on error, or when
         * [Stream.close] is called. Inputs created via [SignatureInput.fromFile] close their
         * underlying file reader once read; for [SignatureInput.fromStream], callers remain
         * responsible for closing the supplied [java.io.InputStream]. Always close the returned
         * [Stream] (for example, via try-with-resources or Kotlin `use`) so a future sliding-window
         * I/O backend remains drop-in compatible. Streamed [ApiClass] instances are codebase-free,
         * so [ApiClass.superClass], [ApiClass.containingClass],
         * [com.android.tools.metalava.api.model.ApiMethod.defaultValue],
         * [com.android.tools.metalava.api.model.ApiMethod.owningProperty],
         * [com.android.tools.metalava.api.model.ApiField.owningProperty],
         * [com.android.tools.metalava.api.model.ApiParameter.owningProperty], and
         * [com.android.tools.metalava.api.model.ApiFieldReferenceValue.resolve] return `null`,
         * [com.android.tools.metalava.api.model.ApiPackage.allClasses],
         * [com.android.tools.metalava.api.model.ApiPackage.allTypeAliases], and
         * [ApiClass.properties] are empty,
         * [com.android.tools.metalava.api.model.ApiType.nullability] reflects only syntactic `?` /
         * `!` suffixes and primitive/wildcard kinds (returning
         * [com.android.tools.metalava.api.model.ApiNullability.UNDEFINED] otherwise, except
         * synthesized default types such as implicit `superClassType` and wildcard `extendsBound`,
         * which report [com.android.tools.metalava.api.model.ApiNullability.NONNULL] or
         * [com.android.tools.metalava.api.model.ApiNullability.PLATFORM]), [ApiClass.permitTypes]
         * reflects explicit `permits` clauses only (without implicit sealed-subclass inference),
         * legacy synthetic enum methods (`values()`, `valueOf(String)`, and `getEntries()`) are
         * skipped, and Kotlin `typealias` and `property` declarations are omitted.
         *
         * Because [SignatureParseException] is a checked exception and iteration is lazy, an
         * invalid [SignatureStreamOptions.legacyFormatSpecifier] fails eagerly while I/O, syntax,
         * sort-order, and merge failures are thrown as [SignatureParseException] during terminal
         * stream operations (and future streaming backends may also report close failures from
         * [Stream.close]). Java callers should keep stream creation, consumption, and closing
         * inside the same `try` block to catch it.
         *
         * @param inputs the signature inputs to stream, ordered narrowest to widest.
         * @param options controls annotation parsing, legacy format fallback, and target-language
         *   filtering.
         * @throws IllegalArgumentException if [inputs] is empty.
         * @throws SignatureParseException if any input has invalid syntax, an invalid legacy format
         *   specifier, cannot be read, or is not strictly sorted.
         */
        @JvmStatic
        @Throws(SignatureParseException::class)
        fun streamClasses(
            inputs: List<SignatureInput>,
            options: SignatureStreamOptions,
        ): Stream<ApiClass> {
            require(inputs.isNotEmpty()) { "inputs must not be empty" }
            return streamClassesWithLoadedProvider(inputs, options)
        }

        /**
         * Streams only classes declared or modified in [deltaInputs], enriched with base
         * definitions merged from [baseInputs], skipping all untouched base class bodies at the
         * token level.
         *
         * Either [baseInputs] or [deltaInputs] may be empty; when [deltaInputs] is empty, an empty
         * stream is returned without reading [baseInputs]. See [streamClasses] accepting
         * [SignatureStreamOptions] for lazy reading, stream-closing, codebase-free [ApiClass], and
         * checked [SignatureParseException] semantics.
         *
         * @param baseInputs narrower base surface inputs (e.g. `current.txt`), ordered narrowest to
         *   widest. May be empty.
         * @param deltaInputs wider target delta inputs (e.g. `system-current.txt`,
         *   `system-removed.txt`), ordered narrowest to widest. May be empty.
         * @param options controls annotation parsing, legacy format fallback, and target-language
         *   filtering.
         * @throws SignatureParseException if any input has invalid syntax, an invalid legacy format
         *   specifier, cannot be read, or is not strictly sorted.
         */
        @JvmStatic
        @Throws(SignatureParseException::class)
        fun streamEnrichedDelta(
            baseInputs: List<SignatureInput>,
            deltaInputs: List<SignatureInput>,
            options: SignatureStreamOptions,
        ): Stream<ApiClass> {
            return streamEnrichedDeltaWithLoadedProvider(
                baseInputs,
                deltaInputs,
                shouldObserveBaseClass = null,
                baseClassObserver = null,
                options = options,
            )
        }

        /**
         * Streams only classes declared or modified in [deltaInputs], enriched with base
         * definitions (constructors, modifiers, annotations, supertypes, and members) merged from
         * [baseInputs], while delivering selected untouched base classes to [baseClassObserver].
         *
         * Either [baseInputs] or [deltaInputs] may be empty; when [deltaInputs] is empty, matching
         * classes from [baseInputs] are still delivered to [baseClassObserver] during consumption.
         * Untouched classes in [baseInputs] have their bodies fast-skipped at the token level
         * unless [shouldObserveBaseClass] returns `true` for their header, in which case the merged
         * base class is parsed and passed to [baseClassObserver].
         *
         * Both streamed and observed [ApiClass] instances follow the lazy reading, stream-closing,
         * codebase-free [ApiClass], and checked [SignatureParseException] semantics documented on
         * [streamClasses] accepting [SignatureStreamOptions].
         *
         * @param baseInputs narrower base surface inputs (e.g. `current.txt`), ordered narrowest to
         *   widest. May be empty.
         * @param deltaInputs wider target delta inputs (e.g. `system-current.txt`,
         *   `system-removed.txt`), ordered narrowest to widest. May be empty.
         * @param shouldObserveBaseClass predicate evaluated on untouched base class headers to
         *   decide whether their bodies must be parsed for [baseClassObserver].
         * @param baseClassObserver callback receiving untouched base classes that matched
         *   [shouldObserveBaseClass] (for example, public interfaces needed by CTS
         *   `InterfaceChecker`).
         * @param options controls annotation parsing, legacy format fallback, and target-language
         *   filtering.
         * @throws SignatureParseException if any input has invalid syntax, an invalid legacy format
         *   specifier, cannot be read, or is not strictly sorted.
         */
        @JvmStatic
        @Throws(SignatureParseException::class)
        fun streamEnrichedDelta(
            baseInputs: List<SignatureInput>,
            deltaInputs: List<SignatureInput>,
            shouldObserveBaseClass: Predicate<ApiClassHeader>,
            baseClassObserver: Consumer<ApiClass>,
            options: SignatureStreamOptions,
        ): Stream<ApiClass> {
            return streamEnrichedDeltaWithLoadedProvider(
                baseInputs,
                deltaInputs,
                shouldObserveBaseClass,
                baseClassObserver,
                options,
            )
        }

        @OptIn(InternalMetalavaModelApi::class)
        private fun parseWithLoadedProvider(
            inputs: List<SignatureInput>,
            options: SignatureParseOptions,
        ): ApiCodebase = loadReaderProvider().parse(inputs, options)

        @OptIn(InternalMetalavaModelApi::class)
        private fun streamClassesWithLoadedProvider(
            inputs: List<SignatureInput>,
            options: SignatureStreamOptions,
        ): Stream<ApiClass> = loadStreamProvider().streamClasses(inputs, options)

        @OptIn(InternalMetalavaModelApi::class)
        private fun streamEnrichedDeltaWithLoadedProvider(
            baseInputs: List<SignatureInput>,
            deltaInputs: List<SignatureInput>,
            shouldObserveBaseClass: Predicate<ApiClassHeader>?,
            baseClassObserver: Consumer<ApiClass>?,
            options: SignatureStreamOptions,
        ): Stream<ApiClass> =
            loadStreamProvider()
                .streamEnrichedDelta(
                    baseInputs,
                    deltaInputs,
                    shouldObserveBaseClass,
                    baseClassObserver,
                    options,
                )

        @OptIn(InternalMetalavaModelApi::class)
        private val cachedOwnLoaderReaderProvider: SignatureReaderProvider? by lazy {
            ServiceLoader.load(
                    SignatureReaderProvider::class.java,
                    SignatureReader::class.java.classLoader,
                )
                .firstOrNull()
        }

        @OptIn(InternalMetalavaModelApi::class)
        private val cachedOwnLoaderStreamProvider: SignatureStreamProvider? by lazy {
            ServiceLoader.load(
                    SignatureStreamProvider::class.java,
                    SignatureReader::class.java.classLoader,
                )
                .firstOrNull()
        }

        @OptIn(InternalMetalavaModelApi::class)
        private fun loadReaderProvider(): SignatureReaderProvider =
            loadProvider(SignatureReaderProvider::class.java, cachedOwnLoaderReaderProvider)

        @OptIn(InternalMetalavaModelApi::class)
        private fun loadStreamProvider(): SignatureStreamProvider =
            loadProvider(SignatureStreamProvider::class.java, cachedOwnLoaderStreamProvider)

        /**
         * Returns [cachedOwnLoaderProvider] when present on [SignatureReader]'s own classloader, or
         * falls back to an uncached [ServiceLoader] lookup on the thread context classloader so
         * isolated/plugin environments can supply or swap providers separately.
         */
        private fun <T : Any> loadProvider(
            serviceClass: Class<T>,
            cachedOwnLoaderProvider: T?,
        ): T {
            if (cachedOwnLoaderProvider != null) {
                return cachedOwnLoaderProvider
            }

            val ownLoader = SignatureReader::class.java.classLoader
            val contextLoader = Thread.currentThread().contextClassLoader
            if (contextLoader != null && contextLoader !== ownLoader) {
                val contextProvider = ServiceLoader.load(serviceClass, contextLoader).firstOrNull()
                if (contextProvider != null) {
                    return contextProvider
                }
            }

            throw IllegalStateException(
                "No ${serviceClass.simpleName} found on the classpath. Ensure the Metalava " +
                    "signature reader runtime (metalava-model-text) is available at runtime."
            )
        }
    }
}
