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

import com.android.tools.metalava.model.doc.DocContent
import com.android.tools.metalava.model.source.javadoc.JavadocContent
import com.android.tools.metalava.model.source.javadoc.JavadocInlineTag
import com.android.tools.metalava.model.source.javadoc.JavadocText
import com.android.tools.metalava.model.source.javadoc.TextEndsWithVisitor
import com.android.tools.metalava.model.source.javadoc.concatJavadocContent
import java.util.Optional
import kotlin.jvm.optionals.getOrNull

/**
 * Base class for classes that own a [JavadocContent] description.
 *
 * @param context Contextual information that can affect the behavior of documentation.
 * @param descriptionSupplier Supplies a [JavadocContent] instance when requested. May produce it
 *   lazily.
 * @param noComment `true` if there was no comment in the sources.
 * @param initializedDescription Optional pre-initialized value for [_description].
 */
internal abstract class DescriptionOwner<out T : DescriptionOwner<T>>(
    val context: DocCommentContext,
    protected val descriptionSupplier: ContentSupplier,
    protected val noComment: Boolean,
    initializedDescription: Optional<JavadocContent>? = null,
) {
    /**
     * An optional [JavadocContent] that is initialized lazily from [descriptionSupplier] in
     * [initializeDescription], or from [initializedDescription] if provided.
     */
    private lateinit var _description: Optional<JavadocContent>

    init {
        if (initializedDescription != null) {
            _description = initializedDescription
        }
    }

    /**
     * The current value of [_description] if it has been initialized, or `null` otherwise.
     *
     * Used by subclasses when creating copies that preserve the lazy initialization state of
     * [_description] without forcing it to be initialized.
     */
    protected val initializedDescription: Optional<JavadocContent>?
        get() = if (::_description.isInitialized) _description else null

    /**
     * Provides access to the [JavadocContent] in [_description].
     *
     * If [_description] is not initialized then this will initialize it from the
     * [descriptionSupplier]. It may need to do a lot of work to produce the [JavadocContent] so
     * this must only be accessed when absolutely necessary and only when processing actual API
     * documentation.
     */
    val description: JavadocContent?
        get() {
            ensureDescriptionIsInitialized()
            return _description.getOrNull()
        }

    /**
     * Ensure that [_description] is initialized from [descriptionSupplier].
     *
     * This can be called by subclasses to ensure that [initializeDescription] has been called
     * without retrieving [description].
     */
    protected fun ensureDescriptionIsInitialized() {
        if (!::_description.isInitialized) {
            initializeFromSupplier()
        }
    }

    /**
     * Initialize [_description] from [descriptionSupplier].
     *
     * Subclasses may override this to support [PreExtractedContentSupplier] without first invoking
     * [ContentSupplier.content].
     */
    protected open fun initializeFromSupplier() {
        initializeDescription(descriptionSupplier.content)
    }

    /**
     * Initialize [_description] from [suppliedDescription].
     *
     * This can be overridden by subclasses to customize the initialization.
     */
    protected open fun initializeDescription(suppliedDescription: JavadocContent?) {
        _description = Optional.ofNullable(suppliedDescription)
    }

    /** Return a copy of this with [description] set to [newDescription]. */
    protected abstract fun withDescription(newDescription: JavadocContent?): T

    /**
     * Return a copy of this with [description] updated to [new], or `this` if [new] is the same as
     * [description].
     */
    private fun updateDescription(new: JavadocContent?): T =
        if (new !== description) {
            withDescription(new)
        } else {
            @Suppress("UNCHECKED_CAST")
            this as T
        }

    fun append(other: DocContent): T = append(other as JavadocContent)

    fun append(text: String): T {
        val supplier = LazyContentSupplier(context, DocumentationIssueReporter.THROWING, text)
        val content = supplier.content ?: run { @Suppress("UNCHECKED_CAST") return this as T }
        return append(content)
    }

    /** Check whether this needs to insert `{@inheritDoc}` tags when appending to [description]. */
    private fun requiresInheritDoc(): Boolean =
        noComment && description == null && context.isOverridingMethod()

    /**
     * Append `{@inheritDoc}` if needed.
     *
     * @return a copy of this with `{@inheritDoc}` set as the description if needed, or `this`
     *   otherwise.
     */
    protected fun appendInheritDocIfNeeded(): T =
        if (requiresInheritDoc()) {
            updateDescription(INHERIT_DOC_CONTENT)
        } else {
            @Suppress("UNCHECKED_CAST")
            this as T
        }

    /** Append [other] to [description]. */
    private fun append(other: JavadocContent): T {
        val result =
            if (requiresInheritDoc()) {
                // Prepend `{@inheritDoc}` before the content to add.
                concatJavadocContent {
                    add(INHERIT_DOC_CONTENT)
                    // TODO(b/454257440): This was only added to maintain consistency with the
                    //   appendDocumentation method. Investigate whether it can be removed without
                    //   affecting the HTML formatting.
                    add(BLANK_LINE)
                    add(other)
                }
            } else {
                description.append(other)
            }
        return updateDescription(result)
    }

    /**
     * Append [other] to [this] optional [JavadocContent] and return the result.
     *
     * If [this] is null then just returns [other], else joins [this], a [BR_SEPARATOR] and [other]
     * into a single [JavadocContent].
     */
    fun JavadocContent?.append(other: JavadocContent) =
        this?.let {
            concatJavadocContent {
                add(it)
                // Add a period after existing content, if needed.
                if (it.matches(NEEDS_PUNCTUATION)) {
                    add(PERIOD)
                }
                add(BR_SEPARATOR)
                add(other)
            }
        } ?: other

    companion object {
        /**
         * `{@inheritDoc}` inline tag to insert when modifying a comment that does not exist in the
         * sources and is attached to an overriding method.
         */
        private val INHERIT_DOC_CONTENT = JavadocInlineTag(TagTypes.INHERIT_DOC, null, null)

        /**
         * Blank line to add between [INHERIT_DOC_CONTENT] and the content being added to maintain
         * compatibility with the `appendDocumentation(...)` method.
         */
        internal val BLANK_LINE = JavadocText("\n\n ")

        /**
         * The `<br>` separator inserted between existing content and the appended content in
         * [append].
         *
         * It has this specific form to ensure that it appears on its own line with the correct
         * indentation and the appended text starts on the line after that also with the correct
         * indentation.
         */
        internal val BR_SEPARATOR = JavadocText("\n <br>\n ")

        /**
         * Predicate to check whether the existing content needs punctuation.
         *
         * It checks for the absence of `.` and `{@inheritDoc}`. The latter is included as it will
         * be replaced by content from the super method, and it is not known if that ends with a `.`
         * or not.
         *
         * TODO(b/454257440): Check content of super method.
         */
        private val NEEDS_PUNCTUATION = TextEndsWithVisitor {
            !it.endsWith(".") && !it.endsWith("{@inheritDoc}")
        }

        /** Period to insert at the end of the preceding sentence if it was not present. */
        private val PERIOD = JavadocText(".")
    }
}
