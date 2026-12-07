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
import com.android.tools.metalava.model.ClassTypeItem
import com.android.tools.metalava.model.FieldItem
import com.android.tools.metalava.model.JAVA_LANG_THROWABLE
import com.android.tools.metalava.model.ReferencableItem
import com.android.tools.metalava.model.SelectableItem
import com.android.tools.metalava.model.TypeParameterScope
import com.android.tools.metalava.model.api.flags.ApiFlagAction
import com.android.tools.metalava.model.api.flags.FlagState
import com.android.tools.metalava.model.api.surface.ReferenceCheckResult
import com.android.tools.metalava.model.parser.LineMap
import com.android.tools.metalava.model.scope.NameClassification
import com.android.tools.metalava.model.source.javadoc.ExprContext
import com.android.tools.metalava.model.source.javadoc.TestTagTypes
import com.android.tools.metalava.model.value.Value
import com.android.tools.metalava.reporter.FileLocation
import com.android.tools.metalava.reporter.Issues.Issue
import com.android.tools.metalava.reporter.LocationSpecificReporter
import com.android.tools.metalava.reporter.RecordingReporter
import com.android.tools.metalava.reporter.Reportable
import com.android.tools.metalava.reporter.Reporter
import java.nio.file.Path
import kotlin.test.assertEquals
import org.junit.Before
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock

abstract class BaseDocCommentTest {
    internal val reporter =
        RecordingReporter(
            includeSeverity = false,
            sortIssues = true,
        )

    /** Verify that the reported issues matches [expectedIssues]. */
    internal fun assertJavadocParserIssues(expectedIssues: String) {
        assertEquals(
            expectedIssues.trimIndent(),
            reporter.removeIssues(),
            message = "javadoc parser issues"
        )
    }

    /**
     * Create a [TestDocCommentContext] using [reporter], the optional [flagToEnabledStatus] or
     * [flagActions] maps, and the optional [includedSurfaces] set of surface names.
     */
    internal fun createDocContext(
        text: String,
        flagToEnabledStatus: Map<String, Boolean> = emptyMap(),
        includedSurfaces: Set<String> = emptySet(),
        flagActions: Map<String, ApiFlagAction> = emptyMap(),
    ): TestDocCommentContext =
        TestDocCommentContext(
            TestDocumentationIssueReporter(reporter, LineMap.create(text)),
            flagToEnabledStatus,
            includedSurfaces,
            flagActions,
        )

    /**
     * Create a [DocComment] from [input] for testing, verifying that [expectedIssues] were found.
     */
    internal fun createTestDocCommentAndContext(
        input: String,
        expectedIssues: String = "",
        flagToEnabledStatus: Map<String, Boolean> = emptyMap(),
        includedSurfaces: Set<String> = emptySet(),
        flagActions: Map<String, ApiFlagAction> = emptyMap(),
    ): Pair<DocComment, TestDocCommentContext> {
        val text = input.trimIndent()
        val context = createDocContext(text, flagToEnabledStatus, includedSurfaces, flagActions)
        val docComment =
            DocCommentParser.parseText(
                context,
                text,
                context.reporter,
            )

        // Parse all the descriptions
        docComment.description
        docComment.blockTagSections.forEach { it.description }

        assertJavadocParserIssues(expectedIssues)
        return docComment to context
    }

    /**
     * Check the result of calling [DocComment.printAsJavadocComment] on [docComment] matches the
     * [expectedPrintOutput].
     */
    internal fun checkPrintOutput(
        docComment: DocComment,
        expectedPrintOutput: String,
        message: String? = null,
    ) {
        val actualPrintOutput = docComment.asJavadocCommentString().trim()
        assertEquals(expectedPrintOutput.trimIndent(), actualPrintOutput, message)
    }

    @Before
    @Suppress("UNUSED_EXPRESSION")
    fun initializeTestTagTypes() {
        // Make sure that the test tag types are registered.
        TestTagTypes
    }
}

/** A [DocumentationIssueReporter] that delegates any issues reported to [reporter]. */
internal class TestDocumentationIssueReporter(
    private val reporter: Reporter,
    private val lineMap: LineMap,
) : DocumentationIssueReporter {
    override fun report(issue: Issue, message: String, charOffset: Int) {
        val lineNumber = lineMap.lineNumber(charOffset)
        val charPosition = lineMap.characterPosition(charOffset)
        val reportable: Reportable? = null
        val fileLocation = FileLocation.createLocation(Path.of(""), lineNumber, charPosition)
        reporter.report(issue, reportable, message, fileLocation)
    }
}

/** A test [DocCommentContext] that provides basic implementations. */
internal class TestDocCommentContext(
    val reporter: DocumentationIssueReporter,

    /** A map from flag name to enabled status. */
    val flagToEnabledStatus: Map<String, Boolean> = emptyMap(),

    /** The set of surface names included in the current API surface. */
    val includedSurfaces: Set<String> = emptySet(),

    /** Optional map from flag name to [ApiFlagAction]. */
    val flagActions: Map<String, ApiFlagAction> = emptyMap(),

    /** Heading level offset for JEP 467 Markdown headings (1 for class/package, 3 for members). */
    override val headingLevelOffset: Int = 1,

    /** Optional map from qualified reference name to [ReferenceCheckResult.Invalid]. */
    val invalidReferences: Map<String, ReferenceCheckResult.Invalid> = emptyMap(),
) : DocCommentContext {

    /**
     * Pairs of `(qualifiedReferenceName, conditionFlagState)` observed by [checkReference] in call
     * order.
     */
    val checkedReferences = mutableListOf<Pair<String, FlagState>>()

    /** Mutable `@deprecated` section [FlagState] for testing lazy evaluation. */
    var deprecatedFlagState: FlagState = FlagState.NONE

    override val deprecatedSectionFlagState: FlagState
        get() = deprecatedFlagState

    /** Qualify [sourceReference], if needed. */
    private fun qualifySourceReference(sourceReference: String): String =
        if (sourceReference.contains(".") || sourceReference.startsWith("#")) sourceReference
        else "resolved.$sourceReference"

    override fun resolveItemReference(
        sourceReference: String,
        nameClassification: NameClassification
    ): ReferencableItem =
        when (nameClassification) {
            NameClassification.FIELD -> {
                mock<FieldItem>(stubOnly = true) {
                    on { constantValue } doReturn Value.createLiteralValue(null, sourceReference)
                }
            }
            NameClassification.TYPE -> {
                val qualifiedName = qualifySourceReference(sourceReference)
                val throwableSuperType =
                    mock<ClassTypeItem>(stubOnly = true) {
                        on { this.qualifiedName } doReturn JAVA_LANG_THROWABLE
                    }
                mock<ClassItem>(stubOnly = true) {
                    on { this.qualifiedName } doReturn qualifiedName
                    on { isClass } doReturn true
                    on { superClassType } doReturn throwableSuperType
                }
            }
            NameClassification.CLASS,
            NameClassification.AMBIGUOUS -> {
                val qualifiedName = qualifySourceReference(sourceReference)
                mock<ClassItem>(stubOnly = true) {
                    on { this.qualifiedName } doReturn qualifiedName
                }
            }
            else ->
                error(
                    "referencableItemResolver did not return an item for ${nameClassification.describeName(sourceReference)}"
                )
        }

    /**
     * Implements [DocCommentContext.checkReference], recording each call in [checkedReferences].
     */
    override fun checkReference(
        referencedItem: SelectableItem,
        reporter: LocationSpecificReporter,
        conditionFlagState: FlagState,
        isDirectClassReference: Boolean,
    ): ReferenceCheckResult {
        val name = (referencedItem as? ClassItem)?.qualifiedName ?: referencedItem.toString()
        checkedReferences += name to conditionFlagState
        return invalidReferences[name] ?: ReferenceCheckResult.Valid
    }

    /** Implements [ExprContext.isFlagEnabled]. */
    override fun isFlagEnabled(flagName: String) =
        flagActions[flagName]?.let { !it.revert } ?: flagToEnabledStatus[flagName] ?: false

    /** Implements [ExprContext.includesSurface]. */
    override fun includesSurface(surfaceName: String) = surfaceName in includedSurfaces

    /** Implements [ExprContext.additionFlagState]. */
    override fun additionFlagState(flagName: String): FlagState {
        val action =
            flagActions[flagName]
                ?: if (isFlagEnabled(flagName)) ApiFlagAction.KEEP else ApiFlagAction.REVERT
        return FlagState.additionFlag(flagName, action)
    }

    override fun ordinalInParamsList(name: String) = 0

    override fun isOverridingMethod() = false

    override val containingClassItem: ClassItem?
        get() = null

    override val docTypeParser: DocTypeParser =
        DocTypeParser.create(reporter, TypeParameterScope.empty)
}
