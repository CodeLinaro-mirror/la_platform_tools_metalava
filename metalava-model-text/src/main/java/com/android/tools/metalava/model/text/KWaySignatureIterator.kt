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

import com.android.tools.metalava.api.model.ApiClass
import com.android.tools.metalava.api.model.ApiClassHeader
import com.android.tools.metalava.api.model.InternalMetalavaModelApi
import com.android.tools.metalava.api.signature.SignatureInput
import com.android.tools.metalava.api.signature.SignatureParseException
import com.android.tools.metalava.api.signature.SignatureStreamOptions
import com.android.tools.metalava.model.AnnotationItem
import com.android.tools.metalava.model.MutableModifierList
import com.android.tools.metalava.model.parser.LineMap
import com.android.tools.metalava.model.parser.ParseException
import com.android.tools.metalava.model.text.CustomizableProperty.Companion.KOTLIN_NAME_TYPE_ORDER
import com.android.tools.metalava.model.value.ValueProviderException
import com.android.tools.metalava.reporter.FileLocation
import java.io.File
import java.io.IOException
import java.io.StringReader
import java.util.function.Consumer
import java.util.function.Predicate

/**
 * Pull-driven K-way sorted merge iterator over one or more [SignatureInput] streams.
 *
 * Supports two modes:
 * - **Full streaming (`isEnrichedDelta = false`):** merges overlapping classes across [deltaInputs]
 *   ordered from narrowest to widest API surface and yields every matching class.
 * - **Enriched delta streaming (`isEnrichedDelta = true`):** yields only classes declared or
 *   modified in [deltaInputs], enriched with definitions merged from [baseInputs]. Untouched base
 *   classes have their bodies fast-skipped at the token level unless [shouldObserveBaseClass]
 *   returns `true` for their header, in which case the merged base class is parsed and delivered to
 *   [baseClassObserver]. When [baseClassObserver] is `null`, iteration closes all cursors and
 *   terminates immediately once all [deltaInputs] reach EOF.
 *
 * Underlying inputs are read lazily on the first [nextOrNull] call so closing an unconsumed stream
 * performs zero I/O. All parsing and I/O failures are wrapped in [SignatureParseException].
 */
@OptIn(InternalMetalavaModelApi::class)
internal class KWaySignatureIterator(
    /** Narrower base-surface inputs used only in enriched delta mode. */
    private val baseInputs: List<SignatureInput>,

    /** Primary inputs (in full mode) or wider delta inputs (in enriched delta mode). */
    private val deltaInputs: List<SignatureInput>,

    /** Whether to emit only classes declared in [deltaInputs], enriched from [baseInputs]. */
    private val isEnrichedDelta: Boolean,

    /**
     * Optional predicate selecting untouched base class headers to parse for [baseClassObserver].
     */
    private val shouldObserveBaseClass: Predicate<ApiClassHeader>?,

    /**
     * Optional observer invoked with merged untouched base classes matching
     * [shouldObserveBaseClass].
     */
    private val baseClassObserver: Consumer<ApiClass>?,

    /** Streaming options controlling annotations, filtering, and modifier merging. */
    private val options: SignatureStreamOptions,

    /** Optional fallback [FileFormat] for headerless legacy signature files. */
    private val legacyFormat: FileFormat?,
) : AutoCloseable {
    /** Merger combining overlapping class definitions across narrower and wider surfaces. */
    private val merger = ParsedClassMerger(options.shouldAllowClassModifierChanges)

    /** Whether [primeCursors] has already run. */
    private var primed: Boolean = false

    /** Whether [close] has already been invoked. */
    private var closed: Boolean = false

    /** Open cursors corresponding to [baseInputs]. */
    private val baseCursors = mutableListOf<SignatureFileCursor>()

    /** Open cursors corresponding to [deltaInputs]. */
    private val deltaCursors = mutableListOf<SignatureFileCursor>()

    /** Qualified name of the currently active package, or `null` before the first class. */
    private var activePackageName: String? = null

    /** Shared [ParsedPackageStub] reused across all classes emitted for [activePackageName]. */
    private var activePackageStub: ParsedPackageStub? = null

    /**
     * First-seen annotation list per package name across all cursors, catching contradictions in
     * empty and `typealias`-only packages as well as across inputs.
     */
    private val seenPackageAnnotations = mutableMapOf<String, List<AnnotationItem>>()

    /**
     * Enclosing class metadata for [activePackageName], keyed by package-relative `fullName`.
     *
     * Cleared whenever iteration moves to a new package so memory stays bounded to a single
     * package's enclosing headers.
     */
    private val enclosingClasses = mutableMapOf<String, EnclosingClassInfo>()

    /**
     * Advances the merge and returns the next [ApiClass], or `null` once iteration is complete.
     *
     * @throws SignatureParseException if opening, reading, parsing, sort validation, or merging any
     *   input fails.
     */
    @Throws(SignatureParseException::class)
    fun nextOrNull(): ApiClass? {
        if (closed) {
            return null
        }
        return try {
            if (!primed) {
                primeCursors()
            }
            val next =
                if (isEnrichedDelta) {
                    nextEnrichedDelta()
                } else {
                    nextMergedClass()
                }
            if (next == null) {
                close()
            }
            next
        } catch (t: Throwable) {
            close()
            throw t
        }
    }

    /** Closes all open cursors idempotently and releases internal parser state. */
    override fun close() {
        if (closed) {
            return
        }
        closed = true
        enclosingClasses.clear()
        seenPackageAnnotations.clear()
        activePackageStub = null

        baseCursors.forEach(SignatureFileCursor::close)
        deltaCursors.forEach(SignatureFileCursor::close)
        baseCursors.clear()
        deltaCursors.clear()
    }

    /** Lazily opens all configured input cursors and primes each to its first class header. */
    private fun primeCursors() {
        primed = true

        // In enriched delta mode without an observer, an empty delta list yields zero classes so
        // base inputs do not need to be opened at all.
        if (isEnrichedDelta && deltaInputs.isEmpty() && baseClassObserver == null) {
            return
        }

        try {
            for (input in baseInputs) {
                val cursor = SignatureFileCursor(input, options, legacyFormat)
                baseCursors.add(cursor)
                cursor.openAndPrime()
                validateCompletedPackages(cursor)
            }
            for (input in deltaInputs) {
                val cursor = SignatureFileCursor(input, options, legacyFormat)
                deltaCursors.add(cursor)
                cursor.openAndPrime()
                validateCompletedPackages(cursor)
            }
        } catch (t: Throwable) {
            close()
            throw t
        }
    }

    /** Advances full-stream mode to the next target-matching merged class, or `null` at EOF. */
    private fun nextMergedClass(): ApiClass? {
        while (true) {
            val minKey = findMinKey(deltaCursors) ?: return null

            val matchingCursors = collectCursorsAt(deltaCursors, minKey)
            val stub = activatePackageAndValidate(matchingCursors)
            val enclosingScope = enclosingTypeScopeFor(minKey.fullName)

            val parsedClasses = mutableListOf<ParsedClass>()
            for (cursor in matchingCursors) {
                val header = cursor.requireHeader()
                val selfTypeString = recordEnclosingClass(header, enclosingScope)
                if (cursor.matchesCurrentTargetLanguage()) {
                    parsedClasses.add(cursor.parseBody(stub, enclosingScope, selfTypeString))
                } else {
                    cursor.skipBody()
                }
            }
            advanceAll(matchingCursors)

            if (parsedClasses.isNotEmpty()) {
                val merged = mergeParsedClasses(parsedClasses)
                updateEnclosingClass(merged.header, merged.typeScope)
                return merged
            }
        }
    }

    /**
     * Advances enriched-delta mode to the next delta class merged with any matching base
     * definitions, skipping or observing untouched base classes along the way.
     */
    private fun nextEnrichedDelta(): ApiClass? {
        while (true) {
            val minDeltaKey = findMinKey(deltaCursors)
            if (minDeltaKey == null) {
                val observer = baseClassObserver
                val predicate = shouldObserveBaseClass
                if (observer == null || predicate == null) {
                    close()
                    return null
                }
                drainRemainingBaseCursors(predicate, observer)
                return null
            }

            val minBaseKey = findMinKey(baseCursors)
            if (minBaseKey != null && minBaseKey < minDeltaKey) {
                val baseAtKey = collectCursorsAt(baseCursors, minBaseKey)
                processUntouchedBaseGroup(minBaseKey, baseAtKey)
                advanceAll(baseAtKey)
                continue
            }

            val baseAtKey =
                if (minBaseKey == minDeltaKey) {
                    collectCursorsAt(baseCursors, minDeltaKey)
                } else {
                    emptyList()
                }
            val deltaAtKey = collectCursorsAt(deltaCursors, minDeltaKey)

            val anyMatchingDelta = deltaAtKey.any { it.matchesCurrentTargetLanguage() }
            if (!anyMatchingDelta) {
                // Validate both base and delta package annotations before notifying any base
                // observer so contradicting delta packages fail fast.
                activatePackageAndValidate(baseAtKey, deltaAtKey)

                // None of the delta declarations target the required language, so treat any base
                // declarations at the same key as untouched base classes.
                if (baseAtKey.isNotEmpty()) {
                    processUntouchedBaseGroup(minDeltaKey, baseAtKey)
                }
                val enclosingScope = enclosingTypeScopeFor(minDeltaKey.fullName)
                for (cursor in deltaAtKey) {
                    recordEnclosingClass(cursor.requireHeader(), enclosingScope)
                    cursor.skipBody()
                }
                advanceAll(baseAtKey)
                advanceAll(deltaAtKey)
                continue
            }

            val stub = activatePackageAndValidate(baseAtKey, deltaAtKey)
            val enclosingScope = enclosingTypeScopeFor(minDeltaKey.fullName)

            val parsedClasses = mutableListOf<ParsedClass>()
            for (cursor in baseAtKey) {
                val header = cursor.requireHeader()
                val selfTypeString = recordEnclosingClass(header, enclosingScope)
                if (cursor.matchesCurrentTargetLanguage()) {
                    parsedClasses.add(cursor.parseBody(stub, enclosingScope, selfTypeString))
                } else {
                    cursor.skipBody()
                }
            }
            for (cursor in deltaAtKey) {
                val header = cursor.requireHeader()
                val selfTypeString = recordEnclosingClass(header, enclosingScope)
                if (cursor.matchesCurrentTargetLanguage()) {
                    parsedClasses.add(cursor.parseBody(stub, enclosingScope, selfTypeString))
                } else {
                    cursor.skipBody()
                }
            }

            advanceAll(baseAtKey)
            advanceAll(deltaAtKey)

            val merged = mergeParsedClasses(parsedClasses)
            updateEnclosingClass(merged.header, merged.typeScope)
            return merged
        }
    }

    /** Processes all remaining untouched base classes once every delta cursor has reached EOF. */
    private fun drainRemainingBaseCursors(
        predicate: Predicate<ApiClassHeader>,
        observer: Consumer<ApiClass>,
    ) {
        while (true) {
            val minBaseKey = findMinKey(baseCursors) ?: return
            val baseAtKey = collectCursorsAt(baseCursors, minBaseKey)
            processUntouchedBaseGroup(minBaseKey, baseAtKey, predicate, observer)
            advanceAll(baseAtKey)
        }
    }

    /**
     * Handles an untouched base class group at [key], recording its enclosing scope and either
     * parsing/merging it for [observer] when [predicate] matches or fast-skipping its body.
     */
    private fun processUntouchedBaseGroup(
        key: DeclarationKey,
        baseAtKey: List<SignatureFileCursor>,
        predicate: Predicate<ApiClassHeader>? = shouldObserveBaseClass,
        observer: Consumer<ApiClass>? = baseClassObserver,
    ) {
        val stub = activatePackageAndValidate(baseAtKey)
        val enclosingScope = enclosingTypeScopeFor(key.fullName)

        val targetMatching = mutableListOf<Pair<SignatureFileCursor, String>>()
        for (cursor in baseAtKey) {
            val header = cursor.requireHeader()
            val selfTypeString = recordEnclosingClass(header, enclosingScope)
            if (cursor.matchesCurrentTargetLanguage()) {
                targetMatching.add(cursor to selfTypeString)
            } else {
                cursor.skipBody()
            }
        }

        if (targetMatching.isEmpty()) {
            return
        }

        if (predicate != null && observer != null) {
            val headerForPredicate =
                buildObservationHeader(targetMatching.map { it.first }, enclosingScope)
            if (predicate.test(headerForPredicate)) {
                val parsedBase =
                    targetMatching.map { (cursor, selfTypeString) ->
                        cursor.parseBody(stub, enclosingScope, selfTypeString)
                    }
                val merged = mergeParsedClasses(parsedBase)
                updateEnclosingClass(merged.header, merged.typeScope)
                observer.accept(merged)
                return
            }
        }

        if (
            (targetMatching.size > 1 && options.shouldAllowClassModifierChanges) ||
                targetMatching.size < baseAtKey.size
        ) {
            val (selectedCursor, selectedSelfType) =
                if (options.shouldAllowClassModifierChanges) {
                    targetMatching.last()
                } else {
                    targetMatching.first()
                }
            val selectedHeader = selectedCursor.requireHeader()
            updateEnclosingClass(
                selectedHeader.copy(selfTypeString = selectedSelfType),
                enclosingScope.extend(selectedHeader.typeParameters, STREAMING_TYPE_RESOLVER),
            )
        }

        for ((cursor, _) in targetMatching) {
            cursor.skipBody()
        }
    }

    /**
     * Builds the merged [ParsedClassHeader] passed to [shouldObserveBaseClass] before body parsing.
     */
    private fun buildObservationHeader(
        cursors: List<SignatureFileCursor>,
        enclosingScope: ErasedTypeScope,
    ): ParsedClassHeader {
        if (cursors.size == 1) {
            return cursors[0].requireHeader()
        }
        return wrapMergeExceptions {
            var merged = cursors[0].requireHeader()
            val mergedScope = enclosingScope.extend(merged.typeParameters, STREAMING_TYPE_RESOLVER)
            for (i in 1 until cursors.size) {
                val next = cursors[i].requireHeader()
                val nextScope = enclosingScope.extend(next.typeParameters, STREAMING_TYPE_RESOLVER)
                merged = merger.mergeHeaders(merged, mergedScope, next, nextScope)
            }
            merged
        }
    }

    /** Folds [parsedClasses] from narrowest to widest surface using [merger]. */
    private fun mergeParsedClasses(parsedClasses: List<ParsedClass>): ParsedClass {
        if (parsedClasses.size == 1) {
            return parsedClasses[0]
        }
        return wrapMergeExceptions {
            var merged = parsedClasses[0]
            for (i in 1 until parsedClasses.size) {
                merged = merger.merge(merged, parsedClasses[i])
            }
            merged
        }
    }

    /**
     * Executes [block] and translates any internal [ParseException] or [ValueProviderException]
     * (including lazy annotation attribute failures) into [SignatureParseException].
     */
    private inline fun <T> wrapMergeExceptions(block: () -> T): T =
        try {
            block()
        } catch (e: SignatureParseException) {
            throw e
        } catch (e: ParseException) {
            throw SignatureParseException(
                e.message,
                e,
                e.location?.takeIf { it != FileLocation.UNKNOWN }?.detached(),
            )
        } catch (e: ValueProviderException) {
            throw SignatureParseException(e.message ?: "Failed to merge signature inputs", e)
        }

    /** Validates package annotations for all cursors in [firstGroup] and [secondGroup]. */
    private fun activatePackageAndValidate(
        firstGroup: List<SignatureFileCursor>,
        secondGroup: List<SignatureFileCursor> = emptyList(),
    ): ParsedPackageStub {
        for (cursor in firstGroup) {
            validateOrSwitchPackage(cursor)
        }
        for (cursor in secondGroup) {
            validateOrSwitchPackage(cursor)
        }
        return checkNotNull(activePackageStub)
    }

    /** Validates any completed empty or `typealias`-only packages buffered by [cursor]. */
    private fun validateCompletedPackages(cursor: SignatureFileCursor) {
        for (seen in cursor.consumeCompletedPackages()) {
            validatePackageAnnotations(seen.name, seen.modifiers, seen.location)
        }
    }

    /**
     * Switches [activePackageName] and [enclosingClasses] when [cursor] enters a different package,
     * and checks that its package annotations match any earlier declaration of the same package.
     */
    private fun validateOrSwitchPackage(cursor: SignatureFileCursor) {
        val pkgName = cursor.packageName
        val pkgModifiers = cursor.packageModifiers
        if (activePackageName != pkgName) {
            enclosingClasses.clear()
            activePackageName = pkgName
            validatePackageAnnotations(pkgName, pkgModifiers, cursor.packageLocation)
            activePackageStub =
                ParsedPackageStub(pkgName, pkgModifiers.toImmutable(), cursor.packageLocation)
            cursor.validatedPackageModifiers = pkgModifiers
            return
        }
        if (cursor.validatedPackageModifiers === pkgModifiers) {
            return
        }
        validatePackageAnnotations(pkgName, pkgModifiers, cursor.packageLocation)
        cursor.validatedPackageModifiers = pkgModifiers
    }

    /**
     * Records [pkgModifiers]' annotations for [pkgName] on first sight, or throws
     * [SignatureParseException] if they contradict a previously validated declaration.
     */
    private fun validatePackageAnnotations(
        pkgName: String,
        pkgModifiers: MutableModifierList,
        pkgLocation: FileLocation,
    ) {
        wrapMergeExceptions {
            val annotations = pkgModifiers.annotations
            val existingAnnotations = seenPackageAnnotations[pkgName]
            if (existingAnnotations == null) {
                seenPackageAnnotations[pkgName] = annotations
            } else if (annotations !== existingAnnotations && annotations != existingAnnotations) {
                val parseException =
                    ApiParseException(
                        "Contradicting declaration of package $pkgName." +
                            " Previously seen with annotations \"$existingAnnotations\"," +
                            " but now with \"$annotations\"",
                        pkgLocation,
                    )
                throw SignatureParseException(
                    parseException.message,
                    parseException,
                    parseException.location?.takeIf { it != FileLocation.UNKNOWN }?.detached(),
                )
            }
        }
    }

    /** Returns the innermost recorded enclosing [ErasedTypeScope] for a class named [fullName]. */
    private fun enclosingTypeScopeFor(fullName: String): ErasedTypeScope {
        var dotIndex = fullName.lastIndexOf('.')
        while (dotIndex > 0) {
            val prefix = fullName.substring(0, dotIndex)
            enclosingClasses[prefix]?.let {
                return it.typeScope
            }
            dotIndex = fullName.lastIndexOf('.', dotIndex - 1)
        }
        return ErasedTypeScope.Empty
    }

    /**
     * Computes [header]'s qualified self type string and caches [EnclosingClassInfo] when this
     * class or an enclosing ancestor introduces type parameters.
     */
    private fun recordEnclosingClass(
        header: ParsedClassHeader,
        enclosingTypeScope: ErasedTypeScope,
    ): String {
        val selfTypeString = computeSelfTypeString(header)
        val existing = enclosingClasses[header.fullName]
        if (
            existing == null &&
                enclosingTypeScope === ErasedTypeScope.Empty &&
                header.typeParameters.isEmpty()
        ) {
            return selfTypeString
        }
        val isStatic = header.modifiers.isStatic
        if (
            existing != null &&
                existing.isStatic == isStatic &&
                existing.typeParameters.isNotEmpty()
        ) {
            return existing.selfTypeString
        }
        if (
            existing == null ||
                (existing.isStatic == isStatic && header.typeParameters.isNotEmpty())
        ) {
            val classScope =
                enclosingTypeScope.extend(header.typeParameters, STREAMING_TYPE_RESOLVER)
            enclosingClasses[header.fullName] =
                EnclosingClassInfo(
                    isStatic = isStatic,
                    typeParameters = header.typeParameters,
                    typeScope = classScope,
                    selfTypeString = selfTypeString,
                )
        }
        return selfTypeString
    }

    /**
     * Updates [enclosingClasses] with the final merged [header] and [classScope] so nested
     * descendants reflect `static` modifier changes produced under
     * [SignatureStreamOptions.shouldAllowClassModifierChanges].
     */
    private fun updateEnclosingClass(header: ParsedClassHeader, classScope: ErasedTypeScope) {
        val selfTypeString = header.selfTypeString ?: computeSelfTypeString(header)
        if (
            header.fullName !in enclosingClasses &&
                classScope === ErasedTypeScope.Empty &&
                header.typeParameters.isEmpty()
        ) {
            return
        }
        enclosingClasses[header.fullName] =
            EnclosingClassInfo(
                isStatic = header.modifiers.isStatic,
                typeParameters = header.typeParameters,
                typeScope = classScope,
                selfTypeString = selfTypeString,
            )
    }

    /** Computes the qualified source type string for [header], including generic outer prefixes. */
    private fun computeSelfTypeString(header: ParsedClassHeader): String {
        val dotIndex = header.fullName.lastIndexOf('.')
        val baseName =
            if (dotIndex > 0 && !header.modifiers.isStatic) {
                val outerFullName = header.fullName.substring(0, dotIndex)
                val simpleName = header.fullName.substring(dotIndex + 1)
                val outer = enclosingClasses[outerFullName]
                if (outer != null) "${outer.selfTypeString}.$simpleName" else header.qualifiedName
            } else {
                header.qualifiedName
            }
        return if (header.typeParameters.isEmpty()) {
            baseName
        } else {
            header.typeParameters.joinToString(prefix = "$baseName<", postfix = ">") { it.name }
        }
    }

    /**
     * Returns the smallest pending [DeclarationKey] among [cursors], or `null` if all are at EOF.
     */
    private fun findMinKey(cursors: List<SignatureFileCursor>): DeclarationKey? {
        var min: DeclarationKey? = null
        for (cursor in cursors) {
            val key = cursor.currentKey ?: continue
            if (min == null || key < min) {
                min = key
            }
        }
        return min
    }

    /** Returns all cursors in [cursors] whose pending key equals [key], preserving input order. */
    private fun collectCursorsAt(
        cursors: List<SignatureFileCursor>,
        key: DeclarationKey,
    ): List<SignatureFileCursor> {
        var single: SignatureFileCursor? = null
        var list: MutableList<SignatureFileCursor>? = null
        for (cursor in cursors) {
            if (cursor.currentKey == key) {
                if (single == null) {
                    single = cursor
                } else {
                    if (list == null) {
                        list = mutableListOf(single)
                    }
                    list.add(cursor)
                }
            }
        }
        return when {
            list != null -> list
            single != null -> listOf(single)
            else -> emptyList()
        }
    }

    /**
     * Advances every cursor in [cursors] to its next class header and validates finished packages.
     */
    private fun advanceAll(cursors: List<SignatureFileCursor>) {
        for (cursor in cursors) {
            cursor.advanceHeader()
            validateCompletedPackages(cursor)
        }
    }

    /** Per-input pull cursor owning a single parser and collector. */
    private class SignatureFileCursor(
        /** Public [SignatureInput] opened lazily by [openAndPrime]. */
        private val input: SignatureInput,

        /** Streaming options forwarded to [SingleClassCollector] and sort validation. */
        private val options: SignatureStreamOptions,

        /** Optional fallback [FileFormat] for headerless legacy signature files. */
        private val legacyFormat: FileFormat?,
    ) : AutoCloseable {
        /** Pull collector receiving callbacks for the currently open file. */
        private var collector: SingleClassCollector? = null

        /** Pull parser advancing across declarations in the currently open file. */
        private var parser: SingleSignatureFileParser? = null

        /** Previously observed [DeclarationKey] used for strict ascending sort validation. */
        private var previousKey: DeclarationKey? = null

        /** Whether this cursor has already been closed. */
        private var closed: Boolean = false

        /**
         * Completed `package` headers buffered while advancing past empty or `typealias`-only
         * blocks.
         */
        private val completedPackages = mutableListOf<SingleClassCollector.SeenPackage>()

        /** Peeked [DeclarationKey] of the current pending class header, or `null` at EOF. */
        var currentKey: DeclarationKey? = null
            private set

        /** Identity token of the last package modifier list validated against the active stub. */
        var validatedPackageModifiers: MutableModifierList? = null

        /** Qualified name of the `package` block enclosing the current pending header. */
        val packageName: String
            get() = checkNotNull(collector).currentPackageName

        /**
         * Modifier list (including annotations) of the `package` block enclosing the current
         * header.
         */
        val packageModifiers: MutableModifierList
            get() = checkNotNull(collector).currentPackageModifiers

        /** Detached source location of the `package` block enclosing the current header. */
        val packageLocation: FileLocation
            get() = checkNotNull(collector).currentPackageLocation

        /** Returns and clears any completed `package` headers buffered since the last check. */
        fun consumeCompletedPackages(): List<SingleClassCollector.SeenPackage> {
            if (completedPackages.isEmpty()) {
                return emptyList()
            }
            val result = completedPackages.toList()
            completedPackages.clear()
            return result
        }

        /** Reads [input], parses its format header, and advances to the first class header. */
        fun openAndPrime() {
            wrapInputExceptions {
                val path = (input.getFile() ?: File(input.filename)).toPath()
                val apiText = input.readContents()

                val format = FileFormat.parseHeader(path, StringReader(apiText), legacyFormat)
                if (format == null) {
                    // Empty or whitespace-only file (e.g. an empty removed.txt): close immediately.
                    close()
                    return
                }

                val lineMap = LineMap.create(apiText)
                val fileCollector = SingleClassCollector(path, lineMap, options)
                val fileParser =
                    SingleSignatureFileParser(
                        consumer = fileCollector,
                        path = path,
                        apiText = apiText,
                        lineMap = lineMap,
                        kotlinNameTypeOrder = format[KOTLIN_NAME_TYPE_ORDER],
                    )
                collector = fileCollector
                parser = fileParser
                advanceHeaderUnwrapped()
            }
        }

        /** Returns the pending [ParsedClassHeader] at [currentKey]. */
        fun requireHeader(): ParsedClassHeader =
            checkNotNull(collector?.currentHeader) {
                "No pending class header for '${input.filename}'"
            }

        /** Returns `true` if the pending class header matches the configured target language. */
        fun matchesCurrentTargetLanguage(): Boolean =
            checkNotNull(collector).matchesTargetLanguage(requireHeader().targetLanguages)

        /** Parses the pending class body using [packageStub] and [enclosingScope]. */
        fun parseBody(
            packageStub: ParsedPackageStub,
            enclosingScope: ErasedTypeScope,
            selfTypeString: String? = null,
        ): ParsedClass = wrapInputExceptions {
            val activeCollector = checkNotNull(collector)
            val activeParser = checkNotNull(parser)
            activeCollector.prepareForBody(packageStub, enclosingScope, selfTypeString)
            activeParser.parseClassBody()
            checkNotNull(activeCollector.completedClass) {
                "Parser did not produce a class for '${input.filename}'"
            }
        }

        /** Fast-skips the pending class body at the token level without allocating members. */
        fun skipBody() {
            wrapInputExceptions {
                checkNotNull(parser).skipClassBody()
                checkNotNull(collector).clearPendingClass()
            }
        }

        /**
         * Advances to the next class header, skipping `typealias` declarations and closing at EOF.
         */
        fun advanceHeader() {
            wrapInputExceptions { advanceHeaderUnwrapped() }
        }

        /** Pulls the next class header, validating sort order and buffering finished packages. */
        private fun advanceHeaderUnwrapped() {
            val activeParser = parser ?: return
            val activeCollector = checkNotNull(collector)
            while (true) {
                val nextKey = activeParser.parseNextHeader()
                if (nextKey == null) {
                    completedPackages.addAll(
                        activeCollector.drainPendingPackages(includeLast = true)
                    )
                    close()
                    return
                }
                val prev = previousKey
                if (prev != null && nextKey <= prev) {
                    val location =
                        activeCollector.currentHeader?.fileLocation
                            ?: activeCollector.currentTypeAliasLocation
                    throw ApiParseException(
                        "Signature file is not sorted: '$nextKey' appeared after '$prev'",
                        location,
                    )
                }
                previousKey = nextKey
                if (!nextKey.isTypeAlias) {
                    completedPackages.addAll(
                        activeCollector.drainPendingPackages(includeLast = false)
                    )
                    currentKey = nextKey
                    return
                }
            }
        }

        override fun close() {
            if (closed) {
                return
            }
            closed = true
            currentKey = null
            validatedPackageModifiers = null
            parser = null
            collector = null
        }

        /**
         * Executes [block] and wraps any parse, value, or I/O error in [SignatureParseException].
         */
        private inline fun <T> wrapInputExceptions(block: () -> T): T =
            try {
                block()
            } catch (e: SignatureParseException) {
                throw e
            } catch (e: ApiParseException) {
                throw SignatureParseException(
                    e.message,
                    e,
                    e.location?.takeIf { it != FileLocation.UNKNOWN }?.detached(),
                )
            } catch (e: ParseException) {
                throw SignatureParseException(
                    "Failed to parse '${input.filename}': ${e.message}",
                    e,
                    e.location?.takeIf { it != FileLocation.UNKNOWN }?.detached(),
                )
            } catch (e: ValueProviderException) {
                throw SignatureParseException(
                    "Failed to parse '${input.filename}': ${e.message ?: e}",
                    e,
                )
            } catch (e: IOException) {
                throw SignatureParseException(
                    "Failed to read '${input.filename}': ${e.message ?: e}",
                    e,
                )
            }
    }
}
