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

import com.android.tools.metalava.api.reporter.ApiDiagnostic
import java.util.Objects
import java.util.function.Consumer

/**
 * Immutable configuration options controlling how [SignatureReader] eagerly parses signature
 * inputs.
 *
 * Construct instances via [builder] or [toBuilder], or reuse [DEFAULT]. Instances may be reused
 * concurrently across threads provided any configured [diagnosticHandler] is thread-safe.
 */
class SignatureParseOptions
private constructor(
    /**
     * Optional Metalava format specifier string (for example, `"2.0"`) assumed for legacy v1.0
     * signature files that omit a `// Signature format:` header, or `null` to require a header.
     */
    val legacyFormatSpecifier: String?,

    /**
     * Optional callback receiving recoverable [ApiDiagnostic]s reported while parsing.
     *
     * When `null` (the default), recoverable issues are silently ignored rather than throwing. Must
     * be thread-safe if this [SignatureParseOptions] instance is shared concurrently across
     * threads.
     */
    val diagnosticHandler: Consumer<ApiDiagnostic>?,
) {
    /** Returns a [Builder] pre-populated with this instance's option values. */
    fun toBuilder(): Builder =
        Builder()
            .setLegacyFormatSpecifier(legacyFormatSpecifier)
            .setDiagnosticHandler(diagnosticHandler)

    override fun equals(other: Any?): Boolean =
        this === other ||
            (other is SignatureParseOptions &&
                legacyFormatSpecifier == other.legacyFormatSpecifier &&
                diagnosticHandler == other.diagnosticHandler)

    override fun hashCode(): Int = Objects.hash(legacyFormatSpecifier, diagnosticHandler)

    override fun toString(): String =
        "SignatureParseOptions(" +
            "legacyFormatSpecifier=$legacyFormatSpecifier, " +
            "diagnosticHandler=$diagnosticHandler)"

    /** Mutable builder for constructing [SignatureParseOptions] from Java or Kotlin. */
    class Builder internal constructor() {
        private var legacyFormatSpecifier: String? = null
        private var diagnosticHandler: Consumer<ApiDiagnostic>? = null

        /**
         * Sets the fallback format specifier string (for example, `"2.0"`) assumed for headerless
         * legacy v1.0 signature files, or `null` to require a header (default: `null`).
         */
        fun setLegacyFormatSpecifier(legacyFormatSpecifier: String?): Builder = apply {
            this.legacyFormatSpecifier = legacyFormatSpecifier
        }

        /**
         * Sets the callback receiving recoverable [ApiDiagnostic]s reported while parsing, or
         * `null` to ignore recoverable issues silently (default: `null`).
         */
        fun setDiagnosticHandler(diagnosticHandler: Consumer<ApiDiagnostic>?): Builder = apply {
            this.diagnosticHandler = diagnosticHandler
        }

        /** Builds an immutable [SignatureParseOptions] from the configured values. */
        fun build(): SignatureParseOptions =
            SignatureParseOptions(
                legacyFormatSpecifier = legacyFormatSpecifier,
                diagnosticHandler = diagnosticHandler,
            )
    }

    companion object {
        /**
         * Default options requiring a `// Signature format:` header and silently ignoring
         * recoverable diagnostics.
         */
        @JvmField val DEFAULT: SignatureParseOptions = Builder().build()

        /** Creates a new [Builder] initialized with default option values. */
        @JvmStatic fun builder(): Builder = Builder()
    }
}
