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

package com.android.tools.metalava.model.source

import com.android.tools.metalava.model.ANDROIDX_INT_DEF
import com.android.tools.metalava.model.ANDROIDX_LONG_DEF
import com.android.tools.metalava.model.ANDROIDX_STRING_DEF
import com.android.tools.metalava.model.ANDROID_FLAGGED_API
import com.android.tools.metalava.model.ANDROID_HIDE
import com.android.tools.metalava.model.ANDROID_INT_DEF
import com.android.tools.metalava.model.ANDROID_LONG_DEF
import com.android.tools.metalava.model.ANDROID_STRING_DEF
import com.android.tools.metalava.model.AnnotationItem
import com.android.tools.metalava.model.BaseAnnotationManager
import com.android.tools.metalava.model.ClassItem
import com.android.tools.metalava.model.ClassKind
import com.android.tools.metalava.model.ClassOrigin
import com.android.tools.metalava.model.Codebase
import com.android.tools.metalava.model.FieldItem
import com.android.tools.metalava.model.ItemDocumentationFactory
import com.android.tools.metalava.model.MethodItem
import com.android.tools.metalava.model.PackageItem
import com.android.tools.metalava.model.SelectableItem
import com.android.tools.metalava.model.SkeletonClassItem
import com.android.tools.metalava.model.SourceLanguage
import com.android.tools.metalava.model.TypeParameterList
import com.android.tools.metalava.model.VisibilityLevel
import com.android.tools.metalava.model.api.ApiSurfaceSelector
import com.android.tools.metalava.model.api.SelectedApi
import com.android.tools.metalava.model.api.flags.ApiFlag
import com.android.tools.metalava.model.api.flags.ApiFlagAction
import com.android.tools.metalava.model.api.flags.ApiFlags
import com.android.tools.metalava.model.api.flags.FlagState
import com.android.tools.metalava.model.createImmutableModifiers
import com.android.tools.metalava.model.item.DefaultCodebase
import com.android.tools.metalava.model.item.DefaultCodebaseAssembler
import com.android.tools.metalava.model.item.DefaultItemFactory
import com.android.tools.metalava.model.item.PackageInfo
import com.android.tools.metalava.model.source.doc.DocCommentContext
import com.android.tools.metalava.model.source.doc.DocCommentFormat
import com.android.tools.metalava.model.testing.surfaces.TestableApiSurfaces
import com.android.tools.metalava.model.value.OptionalValueProvider
import com.android.tools.metalava.model.value.Value
import com.android.tools.metalava.reporter.FileLocation
import com.android.tools.metalava.reporter.Issues
import com.android.tools.metalava.reporter.LocationSpecificReporter
import com.android.tools.metalava.reporter.RecordingReporter
import com.android.tools.metalava.reporter.Reportable
import com.android.tools.metalava.reporter.Reporter
import com.android.tools.metalava.reporter.Severity
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue
import org.junit.Test

/** Unit tests for [AbstractItemDocumentation], including [DocCommentContext.checkReference]. */
class AbstractItemDocumentationTest {

    /**
     * Lightweight test context backed by a [DefaultCodebase], [BaseAnnotationManager], and
     * [SelectedApi.sourceFactory] so [AbstractItemDocumentation] can be exercised directly.
     */
    private class TestContext(
        packageDocs: Map<String, String> = emptyMap(),
        apiFlags: ApiFlags? = null,
        annotationNameMappings: Map<String, String> = emptyMap(),
    ) {
        private val apiSurfaceRules = TestableApiSurfaces.publicStandaloneRules
        private val codebaseReporter =
            RecordingReporter(excludedIssues = setOf(SourceModelIssues.DEPRECATED_SURFACE_DOC_TAG))
        val reportedReportables = mutableListOf<Reportable?>()
        private val capturingReporter: Reporter =
            object : Reporter by codebaseReporter {
                override fun report(
                    id: Issues.Issue,
                    reportable: Reportable?,
                    message: String,
                    location: FileLocation,
                    maximumSeverity: Severity,
                ): Boolean {
                    val reported =
                        codebaseReporter.report(id, reportable, message, location, maximumSeverity)
                    if (reported) {
                        reportedReportables.add(reportable)
                    }
                    return reported
                }
            }
        private val codebaseConfig =
            Codebase.Config(
                annotationManager =
                    object :
                        BaseAnnotationManager(
                            apiSurfaceSelector = ApiSurfaceSelector(apiSurfaceRules),
                            apiFlags = apiFlags,
                        ) {
                        override fun normalizeInputName(qualifiedName: String): String =
                            annotationNameMappings[qualifiedName] ?: qualifiedName
                    },
                apiFlags = apiFlags,
                apiSurfaces = apiSurfaceRules.apiSurfaces,
                reporter = capturingReporter,
            )

        private val assembler =
            object : DefaultCodebaseAssembler() {
                override val codebase: DefaultCodebase =
                    DefaultCodebase(
                        location = File("test"),
                        description = "Test codebase",
                        preFiltered = false,
                        config = codebaseConfig,
                        trustedApi = false,
                        supportsDocumentation = true,
                        assembler = this,
                        selectedApiFactory = SelectedApi.sourceFactory(codebaseConfig),
                    )

                override val itemFactory: DefaultItemFactory =
                    DefaultItemFactory(codebase, SourceLanguage.JAVA)

                override fun createClassFromUnderlyingModel(qualifiedName: String) = null

                override fun isValidPackage(packageName: String) = false

                override fun getPackageInfoFromUnderlyingModel(packageName: String): PackageInfo {
                    val doc = packageDocs[packageName]
                    val commentFactory =
                        doc?.toItemDocumentationFactory() ?: NO_SOURCE_COMMENT_FACTORY
                    return PackageInfo(commentFactory = commentFactory)
                }
            }

        val codebase: DefaultCodebase
            get() = assembler.codebase

        private fun docFactory(doc: String): ItemDocumentationFactory =
            if (doc.isEmpty()) NO_SOURCE_COMMENT_FACTORY else doc.toItemDocumentationFactory()

        private fun createAnnotations(
            annotationNames: List<String>,
            flagName: String? = null,
        ): List<AnnotationItem> = buildList {
            for (name in annotationNames) {
                add(AnnotationItem.createMarkerAnnotation(codebase, name)!!)
            }
            if (flagName != null) {
                add(
                    AnnotationItem.createSingleElementAnnotation(
                        codebase,
                        ANDROID_FLAGGED_API,
                        Value.createLiteralValue(null, flagName),
                    )!!
                )
            }
        }

        fun findOrCreatePackage(name: String): PackageItem = codebase.findOrCreatePackage(name)

        fun createClass(
            qualifiedName: String,
            visibility: VisibilityLevel = VisibilityLevel.PUBLIC,
            classKind: ClassKind = ClassKind.CLASS,
            doc: String = "",
            annotationNames: List<String> = emptyList(),
            flagName: String? = null,
            containingClass: ClassItem? = null,
            documentationFactory: ItemDocumentationFactory? = null,
        ): SkeletonClassItem {
            val packageName =
                containingClass?.containingPackage?.qualifiedName
                    ?: qualifiedName.substringBeforeLast('.')
            val pkg = codebase.findOrCreatePackage(packageName)
            return assembler.itemFactory.createClassItem(
                modifiers =
                    createImmutableModifiers(
                        visibility,
                        createAnnotations(annotationNames, flagName),
                    ),
                documentationFactory = documentationFactory ?: docFactory(doc),
                classKind = classKind,
                containingClass = containingClass,
                containingPackage = pkg,
                qualifiedName = qualifiedName,
                typeParameterList = TypeParameterList.NONE,
                origin = ClassOrigin.COMMAND_LINE,
                superClassType = null,
                interfaceTypes = emptyList(),
            )
        }

        fun createField(
            containingClass: SkeletonClassItem,
            name: String,
            visibility: VisibilityLevel = VisibilityLevel.PUBLIC,
            doc: String = "",
            annotationNames: List<String> = emptyList(),
            constantValue: Any? = null,
        ): FieldItem {
            val field =
                assembler.itemFactory.createFieldItem(
                    modifiers =
                        createImmutableModifiers(visibility, createAnnotations(annotationNames)),
                    documentationFactory = docFactory(doc),
                    name = name,
                    containingClass = containingClass,
                    type = containingClass.type,
                    isEnumConstant = false,
                    constantValueProvider =
                        constantValue?.let { value ->
                            object : OptionalValueProvider {
                                override val optionalValue: Value =
                                    Value.createLiteralValue(null, value)
                            }
                        },
                )
            containingClass.addField(field)
            return field
        }

        fun createMethod(
            containingClass: SkeletonClassItem,
            name: String,
            visibility: VisibilityLevel = VisibilityLevel.PUBLIC,
            doc: String = "",
            annotationNames: List<String> = emptyList(),
        ): MethodItem {
            val method =
                assembler.itemFactory.createMethodItem(
                    modifiers =
                        createImmutableModifiers(visibility, createAnnotations(annotationNames)),
                    documentationFactory = docFactory(doc),
                    name = name,
                    containingClass = containingClass,
                    typeParameterList = TypeParameterList.NONE,
                    returnType = containingClass.type,
                    parameterItemsFactory = { emptyList() },
                    throwsTypes = emptyList(),
                    defaultValueProvider = null,
                    isExtensionMethod = false,
                )
            containingClass.addMethod(method)
            return method
        }

        /**
         * Invoke [DocCommentContext.checkReference] on [docContext] (defaulting to [from]'s
         * documentation) targeting [to], verify its [ReferenceCheckResult.isValid] matches whether
         * an issue was reported, and return any reported issue messages.
         */
        fun checkReference(
            from: SelectableItem,
            to: SelectableItem,
            conditionFlagState: FlagState = FlagState.NONE,
            docContext: DocCommentContext = from.requiredDocumentation as DocCommentContext,
            isDirectClassReference: Boolean = false,
        ): String {
            val reporter = RecordingReporter()
            val locationReporter =
                object : LocationSpecificReporter {
                    override fun report(issue: Issues.Issue, message: String) {
                        reporter.report(issue, null, message, FileLocation.UNKNOWN)
                    }
                }
            val result =
                docContext.checkReference(
                    to,
                    locationReporter,
                    conditionFlagState,
                    isDirectClassReference,
                )
            val issues = reporter.removeIssues()
            assertEquals(
                issues.isEmpty(),
                result.isValid,
                "checkReference return value for $from -> $to"
            )
            return issues
        }

        /** Prints [item]'s documentation comment to a [String]. */
        fun printDoc(item: SelectableItem): String {
            val writer = StringWriter()
            PrintWriter(writer).use { item.requiredDocumentation.print(it) }
            return writer.toString()
        }

        /** Removes and returns any issues reported to [codebaseReporter]. */
        fun removeReportedIssues(): String = codebaseReporter.removeIssues()
    }

    @Test
    fun `Test checkReference on packages, classes, and fields`() {
        val context = TestContext(packageDocs = mapOf("hidden.pkg" to "/** @hide */"))
        val publicPkg = context.findOrCreatePackage("test.pkg")
        val hiddenPkg = context.findOrCreatePackage("hidden.pkg")

        val referencer = context.createClass("test.pkg.Referencer")
        val publicClass = context.createClass("test.pkg.PublicClass")
        val publicField = context.createField(publicClass, "publicField")
        val hiddenField = context.createField(publicClass, "hiddenField", doc = "/** @hide */")
        val packagePrivateField =
            context.createField(
                publicClass,
                "packagePrivateField",
                visibility = VisibilityLevel.PACKAGE_PRIVATE,
            )

        val docOnlyClass =
            context.createClass(
                "test.pkg.DocOnlyClass",
                annotationNames = listOf(TestableApiSurfaces.DOC_ONLY.qualifiedName),
            )
        val packagePrivateClass =
            context.createClass(
                "test.pkg.PackagePrivateClass",
                visibility = VisibilityLevel.PACKAGE_PRIVATE,
            )
        val hiddenClass = context.createClass("test.pkg.HiddenClass", doc = "/** @hide */")
        val fieldInHiddenClass = context.createField(hiddenClass, "field")
        val inHiddenPackage = context.createClass("hidden.pkg.InHiddenPackage")

        assertEquals("", context.checkReference(referencer, publicPkg))
        assertEquals("", context.checkReference(referencer, publicClass))
        assertEquals("", context.checkReference(referencer, publicField))
        assertEquals("", context.checkReference(referencer, docOnlyClass))

        assertEquals(
            "warning: Package hidden.pkg is hidden (ErrorWhenNew) [HiddenDocReference]",
            context.checkReference(referencer, hiddenPkg),
        )
        assertEquals(
            "warning: Class hidden.pkg.InHiddenPackage is hidden (ErrorWhenNew) [HiddenDocReference]",
            context.checkReference(referencer, inHiddenPackage),
        )
        assertEquals(
            "warning: Class test.pkg.PackagePrivateClass is not public (ErrorWhenNew) [HiddenDocReference]",
            context.checkReference(referencer, packagePrivateClass),
        )
        assertEquals(
            "warning: Class test.pkg.HiddenClass is hidden (ErrorWhenNew) [HiddenDocReference]",
            context.checkReference(referencer, hiddenClass),
        )
        assertEquals(
            "warning: Field test.pkg.HiddenClass.field is hidden (ErrorWhenNew) [HiddenDocReference]",
            context.checkReference(referencer, fieldInHiddenClass),
        )
        assertEquals(
            "warning: Field test.pkg.PublicClass.hiddenField is hidden (ErrorWhenNew) [HiddenDocReference]",
            context.checkReference(referencer, hiddenField),
        )
        assertEquals(
            "warning: Field test.pkg.PublicClass.packagePrivateField is not public (ErrorWhenNew) [HiddenDocReference]",
            context.checkReference(referencer, packagePrivateField),
        )
    }

    @Test
    fun `Test checkReference on mapped annotations`() {
        val context =
            TestContext(
                annotationNameMappings =
                    mapOf(
                        "android.annotation.Nullable" to "androidx.annotation.Nullable",
                        "android.annotation.IntDef" to "androidx.annotation.IntDef",
                        "android.annotation.NonNull" to "androidx.annotation.NonNull",
                        "android.annotation.IntRange" to "androidx.annotation.IntRange",
                    ),
            )
        val referencer = context.createClass("test.pkg.Referencer")

        // `@hide` annotation mapped to external `androidx.annotation.Nullable` (not in codebase).
        val androidNullable =
            context.createClass(
                "android.annotation.Nullable",
                classKind = ClassKind.ANNOTATION_TYPE,
                doc = "/** @hide */",
            )

        // `@hide` annotation mapped to external `androidx.annotation.IntDef` (not in codebase)
        // with unhidden, `@hide` doc-tagged, and `@Hide` surface-annotated fields.
        val androidIntDef =
            context.createClass(
                "android.annotation.IntDef",
                classKind = ClassKind.ANNOTATION_TYPE,
                doc = "/** @hide */",
            )
        val intDefDefaultFlag = context.createField(androidIntDef, "DEFAULT_FLAG")
        val intDefDocHiddenFlag =
            context.createField(androidIntDef, "DOC_HIDDEN_FLAG", doc = "/** @hide */")
        val intDefAnnotationHiddenFlag =
            context.createField(
                androidIntDef,
                "ANNOTATION_HIDDEN_FLAG",
                annotationNames = listOf(TestableApiSurfaces.HIDE.qualifiedName),
            )

        // `@hide` annotation mapped to public `androidx.annotation.NonNull` present in codebase.
        val androidNonNull =
            context.createClass(
                "android.annotation.NonNull",
                classKind = ClassKind.ANNOTATION_TYPE,
                doc = "/** @hide */",
            )
        val androidNonNullPublicField = context.createField(androidNonNull, "PUBLIC_FIELD")
        val androidNonNullHiddenField = context.createField(androidNonNull, "HIDDEN_FIELD")
        val androidNonNullUnmappedField = context.createField(androidNonNull, "UNMAPPED_FIELD")

        val androidxNonNull =
            context.createClass(
                "androidx.annotation.NonNull",
                classKind = ClassKind.ANNOTATION_TYPE,
            )
        context.createField(androidxNonNull, "PUBLIC_FIELD")
        context.createField(androidxNonNull, "HIDDEN_FIELD", doc = "/** @hide */")

        // `@hide` annotation mapped to `@hide androidx.annotation.IntRange` present in codebase.
        val androidIntRange =
            context.createClass(
                "android.annotation.IntRange",
                classKind = ClassKind.ANNOTATION_TYPE,
                doc = "/** @hide */",
            )
        context.createClass(
            "androidx.annotation.IntRange",
            classKind = ClassKind.ANNOTATION_TYPE,
            doc = "/** @hide */",
        )

        // Unmapped `@hide` annotation.
        val androidHide =
            context.createClass(
                ANDROID_HIDE,
                classKind = ClassKind.ANNOTATION_TYPE,
                doc = "/** @hide */",
            )

        assertEquals("", context.checkReference(referencer, androidNullable))
        assertEquals("", context.checkReference(referencer, intDefDefaultFlag))
        assertEquals(
            "warning: Field android.annotation.IntDef.DOC_HIDDEN_FLAG is hidden (ErrorWhenNew) [HiddenDocReference]",
            context.checkReference(referencer, intDefDocHiddenFlag),
        )
        assertEquals(
            "warning: Field android.annotation.IntDef.ANNOTATION_HIDDEN_FLAG is hidden (ErrorWhenNew) [HiddenDocReference]",
            context.checkReference(referencer, intDefAnnotationHiddenFlag),
        )
        assertEquals("", context.checkReference(referencer, androidNonNull))
        assertEquals("", context.checkReference(referencer, androidNonNullPublicField))
        assertEquals(
            "warning: Field androidx.annotation.NonNull.HIDDEN_FIELD is hidden (ErrorWhenNew) [HiddenDocReference]",
            context.checkReference(referencer, androidNonNullHiddenField),
        )
        assertEquals(
            "warning: Field android.annotation.NonNull.UNMAPPED_FIELD is hidden (ErrorWhenNew) [HiddenDocReference]",
            context.checkReference(referencer, androidNonNullUnmappedField),
        )
        assertEquals(
            "warning: Class androidx.annotation.IntRange is hidden (ErrorWhenNew) [HiddenDocReference]",
            context.checkReference(referencer, androidIntRange),
        )
        assertEquals(
            "warning: Class android.annotation.Hide is hidden (ErrorWhenNew) [HiddenDocReference]",
            context.checkReference(referencer, androidHide),
        )
    }

    @Test
    fun `Test checkReference from non-documented items`() {
        val context = TestContext()
        val hiddenTarget = context.createClass("test.pkg.HiddenTarget", doc = "/** @hide */")

        val hiddenClass = context.createClass("test.pkg.HiddenClass", doc = "/** @hide */")
        val fieldInHiddenClass = context.createField(hiddenClass, "field")
        val publicClass = context.createClass("test.pkg.PublicClass")
        val hiddenField = context.createField(publicClass, "hiddenField", doc = "/** @hide */")
        val removedClass = context.createClass("test.pkg.RemovedClass", doc = "/** @removed */")
        val removedAnnotatedClass =
            context.createClass(
                "test.pkg.RemovedAnnotatedClass",
                annotationNames = listOf(TestableApiSurfaces.REMOVED_FROM_API.qualifiedName),
            )
        val printedHiddenClass =
            context.createClass(
                "test.pkg.PrintedHiddenClass",
                doc = "/**\n * Summary.\n * @hide\n */",
            )
        val docOnlyClass =
            context.createClass(
                "test.pkg.DocOnlyClass",
                annotationNames = listOf(TestableApiSurfaces.DOC_ONLY.qualifiedName),
            )

        assertEquals("", context.checkReference(hiddenClass, hiddenTarget))
        assertEquals("", context.checkReference(fieldInHiddenClass, hiddenTarget))
        assertEquals("", context.checkReference(hiddenField, hiddenTarget))
        assertEquals("", context.checkReference(removedClass, hiddenTarget))
        assertEquals("", context.checkReference(removedAnnotatedClass, hiddenTarget))

        // Printing strips `@hide`, so `selectedApi` must be initialized beforehand.
        val printedDoc =
            StringWriter()
                .also { printedHiddenClass.requiredDocumentation.print(PrintWriter(it)) }
                .toString()
        assertEquals("/** Summary. */", printedDoc.trim())
        assertEquals("", context.checkReference(printedHiddenClass, hiddenTarget))

        // `@DocOnly` items are still documented, so references from them to hidden targets report.
        assertEquals(
            "warning: Class test.pkg.HiddenTarget is hidden (ErrorWhenNew) [HiddenDocReference]",
            context.checkReference(docOnlyClass, hiddenTarget),
        )
    }

    @Test
    fun `Test checkReference with conditionFlagState and withConditionFlagState`() {
        val context =
            TestContext(
                apiFlags =
                    ApiFlags(
                        listOf(
                            ApiFlag("test.pkg.add_flag", ApiFlagAction.KEEP),
                            ApiFlag("test.pkg.finalized_flag", ApiFlagAction.FINALIZE),
                            ApiFlag("test.pkg.remove_flag", ApiFlagAction.KEEP),
                        )
                    )
            )
        val referencer = context.createClass("test.pkg.Referencer")
        val flaggedTarget =
            context.createClass("test.pkg.FlaggedTarget", flagName = "test.pkg.add_flag")
        val removalTarget =
            context.createClass(
                "test.pkg.RemovalTarget",
                annotationNames = listOf(TestableApiSurfaces.REMOVED_FROM_API.qualifiedName),
                flagName = "test.pkg.remove_flag",
            )

        val keptAddState = FlagState.additionFlag("test.pkg.add_flag", ApiFlagAction.KEEP)
        val finalizedAddState =
            FlagState.additionFlag("test.pkg.finalized_flag", ApiFlagAction.FINALIZE)
        val keptRemovalState = FlagState.removalFlag("test.pkg.remove_flag", ApiFlagAction.KEEP)

        // Unguarded or finalized-flag references from an unflagged item to a kept `@FlaggedApi`
        // item report `HiddenDocReference`.
        assertEquals(
            "warning: Class test.pkg.FlaggedTarget is guarded by @FlaggedApi(test.pkg.add_flag) (ErrorWhenNew) [HiddenDocReference]",
            context.checkReference(referencer, flaggedTarget),
        )
        assertEquals(
            "warning: Class test.pkg.FlaggedTarget is guarded by @FlaggedApi(test.pkg.add_flag) (ErrorWhenNew) [HiddenDocReference]",
            context.checkReference(
                referencer,
                flaggedTarget,
                conditionFlagState = finalizedAddState
            ),
        )

        // Passing a kept addition `conditionFlagState` guards `flaggedTarget`, while still
        // reporting references to scheduled-removal items (`Retained > FlaggedForRemoval`).
        assertEquals(
            "",
            context.checkReference(referencer, flaggedTarget, conditionFlagState = keptAddState),
        )
        assertEquals(
            "warning: Class test.pkg.RemovalTarget is scheduled for removal by @FlaggedApi(test.pkg.remove_flag) (ErrorWhenNew) [HiddenDocReference]",
            context.checkReference(referencer, removalTarget, conditionFlagState = keptAddState),
        )

        // `withConditionFlagState(FlagState.NONE)` returns the receiver unchanged, and chaining
        // `withConditionFlagState` combines nested flag guards across dimensions.
        val baseDocContext = referencer.requiredDocumentation as DocCommentContext
        assertSame(baseDocContext, baseDocContext.withConditionFlagState(FlagState.NONE))

        val scopedAdd = baseDocContext.withConditionFlagState(keptAddState)
        assertSame(scopedAdd, scopedAdd.withConditionFlagState(FlagState.NONE))
        assertSame(scopedAdd, scopedAdd.withConditionFlagState(keptAddState))
        assertEquals("", context.checkReference(referencer, flaggedTarget, docContext = scopedAdd))
        assertEquals(
            "warning: Class test.pkg.RemovalTarget is scheduled for removal by @FlaggedApi(test.pkg.remove_flag) (ErrorWhenNew) [HiddenDocReference]",
            context.checkReference(referencer, removalTarget, docContext = scopedAdd),
        )

        val scopedBoth = scopedAdd.withConditionFlagState(keptRemovalState)
        assertEquals("", context.checkReference(referencer, flaggedTarget, docContext = scopedBoth))
        assertEquals("", context.checkReference(referencer, removalTarget, docContext = scopedBoth))
    }

    @Test
    fun `Test checkReference on mapped annotation methods`() {
        val context =
            TestContext(
                annotationNameMappings =
                    mapOf(
                        "android.annotation.IntDef" to "androidx.annotation.IntDef",
                        "android.annotation.NonNull" to "androidx.annotation.NonNull",
                    ),
            )
        val referencer = context.createClass("test.pkg.Referencer")

        // `@hide` annotation mapped to external `androidx.annotation.IntDef` (not in codebase)
        // with unhidden, `@hide` doc-tagged, and `@Hide` surface-annotated methods.
        val androidIntDef =
            context.createClass(
                "android.annotation.IntDef",
                classKind = ClassKind.ANNOTATION_TYPE,
                doc = "/** @hide */",
            )
        val intDefFlagMethod = context.createMethod(androidIntDef, "flag")
        val intDefDocHiddenMethod =
            context.createMethod(androidIntDef, "docHiddenMethod", doc = "/** @hide */")
        val intDefAnnotationHiddenMethod =
            context.createMethod(
                androidIntDef,
                "annotationHiddenMethod",
                annotationNames = listOf(TestableApiSurfaces.HIDE.qualifiedName),
            )

        // `@hide` annotation mapped to public `androidx.annotation.NonNull` present in codebase.
        val androidNonNull =
            context.createClass(
                "android.annotation.NonNull",
                classKind = ClassKind.ANNOTATION_TYPE,
                doc = "/** @hide */",
            )
        val androidNonNullPublicMethod = context.createMethod(androidNonNull, "publicMethod")
        val androidNonNullHiddenMethod = context.createMethod(androidNonNull, "hiddenMethod")
        val androidNonNullUnmappedMethod = context.createMethod(androidNonNull, "unmappedMethod")

        val androidxNonNull =
            context.createClass(
                "androidx.annotation.NonNull",
                classKind = ClassKind.ANNOTATION_TYPE,
            )
        context.createMethod(androidxNonNull, "publicMethod")
        context.createMethod(androidxNonNull, "hiddenMethod", doc = "/** @hide */")

        assertEquals("", context.checkReference(referencer, intDefFlagMethod))
        assertEquals(
            "warning: Method android.annotation.IntDef.docHiddenMethod() is hidden (ErrorWhenNew) [HiddenDocReference]",
            context.checkReference(referencer, intDefDocHiddenMethod),
        )
        assertEquals(
            "warning: Method android.annotation.IntDef.annotationHiddenMethod() is hidden (ErrorWhenNew) [HiddenDocReference]",
            context.checkReference(referencer, intDefAnnotationHiddenMethod),
        )
        assertEquals("", context.checkReference(referencer, androidNonNullPublicMethod))
        assertEquals(
            "warning: Method androidx.annotation.NonNull.hiddenMethod() is hidden (ErrorWhenNew) [HiddenDocReference]",
            context.checkReference(referencer, androidNonNullHiddenMethod),
        )
        assertEquals(
            "warning: Method android.annotation.NonNull.unmappedMethod() is hidden (ErrorWhenNew) [HiddenDocReference]",
            context.checkReference(referencer, androidNonNullUnmappedMethod),
        )
    }

    @Test
    fun `Test appendDocComment evaluates inline and block conditionals`() {
        val apiFlags =
            ApiFlags(
                listOf(
                    ApiFlag("test.pkg.flag_on", ApiFlagAction.FINALIZE, isExported = false),
                    ApiFlag("test.pkg.flag_off", ApiFlagAction.REVERT, isExported = false),
                )
            )
        val context = TestContext(apiFlags = apiFlags)
        val flags = context.createClass("test.pkg.Flags", doc = "/** @hide */")
        context.createField(flags, "FLAG_ON", constantValue = "test.pkg.flag_on")
        context.createField(flags, "FLAG_OFF", constantValue = "test.pkg.flag_off")
        context.createClass("test.pkg.OnTarget")
        context.createClass("test.pkg.OffTarget")
        context.createClass("test.pkg.FallbackTarget")

        val subject = context.createClass("test.pkg.Subject", doc = "/** Existing summary. */")
        subject.requiredDocumentation.appendDocComment(
            """
                Added {@if (flag(test.pkg.Flags.FLAG_ON)) {on-text} else {off-text}}.
                @if (flag(test.pkg.Flags.FLAG_ON)) {
                    :@see test.pkg.OnTarget
                } else {
                    :@see test.pkg.FallbackTarget
                }
                @if (flag(test.pkg.Flags.FLAG_OFF)) {
                    :@see test.pkg.OffTarget
                } else {
                    :@see test.pkg.FallbackTarget
                }
            """
                .trimIndent(),
        )

        assertEquals(
            """
                /**
                 * Existing summary.
                 * <br>
                 * Added on-text.
                 *
                 * @see test.pkg.OnTarget
                 * @see test.pkg.FallbackTarget
                 */
            """
                .trimIndent() + "\n",
            context.printDoc(subject),
        )
        assertEquals("", context.removeReportedIssues())
    }

    @Test
    fun `Test appendDocComment reports hidden links via codebase reporter`() {
        val context = TestContext()
        context.createClass("test.pkg.HiddenTarget", doc = "/** @hide */")
        val subject = context.createClass("test.pkg.Subject")

        subject.requiredDocumentation.appendDocComment("See {@link test.pkg.HiddenTarget}.")

        assertEquals(
            "/** See ERROR[hidden: test.pkg.HiddenTarget]. */\n",
            context.printDoc(subject),
        )
        assertEquals(
            "warning: Class test.pkg.HiddenTarget is hidden (ErrorWhenNew) [HiddenDocReference]",
            context.removeReportedIssues(),
        )
    }

    @Test
    fun `Test appendDocComment with inactive conditional leaves empty doc untouched`() {
        val apiFlags =
            ApiFlags(
                listOf(ApiFlag("test.pkg.flag_off", ApiFlagAction.REVERT, isExported = false)),
            )
        val context = TestContext(apiFlags = apiFlags)
        val flags = context.createClass("test.pkg.Flags", doc = "/** @hide */")
        context.createField(flags, "FLAG_OFF", constantValue = "test.pkg.flag_off")
        context.createClass("test.pkg.Target")
        val subject = context.createClass("test.pkg.Subject")

        subject.requiredDocumentation.appendDocComment(
            """
                @if (flag(test.pkg.Flags.FLAG_OFF)) {
                    :@see test.pkg.Target
                }
            """
                .trimIndent(),
        )

        assertEquals(false, subject.requiredDocumentation.requiresSourceComment())
        assertEquals("", context.printDoc(subject))
        assertEquals("", context.removeReportedIssues())
    }

    @Test
    fun `Test appendReturnDoc and appendParamDoc validate links via codebase reporter`() {
        val context = TestContext()
        context.createClass("test.pkg.VisibleTarget")
        context.createClass("test.pkg.HiddenTarget", doc = "/** @hide */")
        val owner = context.createClass("test.pkg.Owner")
        val method = context.createMethod(owner, "compute")

        method.requiredDocumentation.appendParamDoc("input", "uses {@link test.pkg.VisibleTarget}")
        method.requiredDocumentation.appendReturnDoc("returns {@link test.pkg.HiddenTarget}")

        assertEquals(
            """
                /**
                 * @param input uses {@link test.pkg.VisibleTarget}
                 * @return returns ERROR[hidden: test.pkg.HiddenTarget]
                 */
            """
                .trimIndent() + "\n",
            context.printDoc(method),
        )
        assertEquals(
            "warning: Class test.pkg.HiddenTarget is hidden (ErrorWhenNew) [HiddenDocReference]",
            context.removeReportedIssues(),
        )
    }

    @Test
    fun `Test synthetic doc helpers anchor docTypeParser diagnostics to item`() {
        val context = TestContext()
        val target = context.createClass("test.pkg.Target")
        context.createMethod(target, "foo")
        val linkWithMalformedType = "See {@link test.pkg.Target#foo(test.pkg.Target<? bogus>)}."

        val undocumented = context.createClass("test.pkg.Undocumented")
        undocumented.requiredDocumentation.appendDocComment(linkWithMalformedType)
        context.printDoc(undocumented)
        assertEquals(
            true,
            context.removeReportedIssues().contains("doesn't appear to be wildcard"),
        )
        assertEquals(true, context.reportedReportables.isNotEmpty())
        assertEquals(true, context.reportedReportables.all { it === undocumented })
        context.reportedReportables.clear()

        val documented = context.createClass("test.pkg.Documented", doc = "/** Existing. */")
        documented.requiredDocumentation.appendDocComment("@deprecated $linkWithMalformedType")
        context.printDoc(documented)
        assertEquals(
            true,
            context.removeReportedIssues().contains("doesn't appear to be wildcard"),
        )
        assertEquals(true, context.reportedReportables.isNotEmpty())
        assertEquals(true, context.reportedReportables.all { it === documented })
        context.reportedReportables.clear()

        val method = context.createMethod(documented, "compute")
        method.requiredDocumentation.appendReturnDoc(linkWithMalformedType)
        context.printDoc(method)
        assertEquals(
            true,
            context.removeReportedIssues().contains("doesn't appear to be wildcard"),
        )
        assertEquals(true, context.reportedReportables.isNotEmpty())
        assertEquals(true, context.reportedReportables.all { it === method })
    }

    @Test
    fun `Test Markdown documentation short-circuits surface and deprecated queries without reading text`() {
        val context = TestContext()

        // Custom Markdown SourceComment whose `text` property fails if accessed, proving that
        // API-selection queries never materialize or parse Markdown comment text.
        val nonReadableMarkdownComment =
            object : SourceComment {
                override val fileLocation: FileLocation
                    get() = FileLocation.UNKNOWN

                override val startOffset: Int
                    get() = -1

                override val format: DocCommentFormat
                    get() = DocCommentFormat.MARKDOWN

                override val text: String
                    get() =
                        error("SourceComment.text must not be read for Markdown surface queries")
            }

        val markdownClass =
            context.createClass(
                "test.pkg.MarkdownClass",
                documentationFactory = { item ->
                    createSourceItemDocumentation(item, nonReadableMarkdownComment)
                },
            )

        // Initializing `selectedApi` checks `isHidden`, `isRemoved`, `hasBlockTagOfType("hide")`,
        // and `isDeprecated`; none of them may access `SourceComment.text`.
        markdownClass.selectedApi
        assertFalse(markdownClass.originallyDeprecated)

        val doc = markdownClass.documentation!!
        for (instance in listOf(doc, doc.duplicate(markdownClass), doc.snapshot(markdownClass))) {
            assertFalse(instance.isHidden)
            assertFalse(instance.isRemoved)
            assertFalse(instance.isDeprecated)
            assertFalse(instance.hasBlockTagOfType("hide"))
            assertFalse(instance.hasBlockTagOfType("removed"))
            assertFalse(instance.hasBlockTagOfType("doconly"))
        }

        // Counterfactual: traditional `/** ... */` comments still honor `@hide` and `@deprecated`.
        val hiddenJavadoc = context.createClass("test.pkg.HiddenJavadoc", doc = "/** @hide */")
        assertTrue(hiddenJavadoc.documentation!!.isHidden)
        assertTrue(hiddenJavadoc.documentation!!.hasBlockTagOfType("hide"))

        val deprecatedJavadoc =
            context.createClass("test.pkg.DeprecatedJavadoc", doc = "/** @deprecated use other */")
        deprecatedJavadoc.selectedApi
        assertTrue(deprecatedJavadoc.documentation!!.isDeprecated)
        assertTrue(deprecatedJavadoc.originallyDeprecated)
    }

    @Test
    fun `Test Markdown documentation checks and strips dangling deprecated tag when printing`() {
        val context = TestContext()

        fun markdownComment(commentText: String) =
            object : SourceComment {
                override val fileLocation: FileLocation
                    get() = FileLocation.UNKNOWN

                override val startOffset: Int
                    get() = -1

                override val format: DocCommentFormat
                    get() = DocCommentFormat.MARKDOWN

                override val text: String
                    get() = commentText
            }

        val commentWithDeprecated = "/// Summary.\n/// @deprecated use other"

        // Un-annotated item with a Markdown `@deprecated` tag: reports DeprecationMismatch and
        // strips `@deprecated` before printing so converted `/** ... */` stubs match `javac` 23+.
        val unannotatedClass =
            context.createClass(
                "test.pkg.UnannotatedMarkdown",
                documentationFactory = { item ->
                    createSourceItemDocumentation(item, markdownComment(commentWithDeprecated))
                },
            )
        assertEquals("/** Summary. */\n", context.printDoc(unannotatedClass))
        assertEquals(
            "error: Class test.pkg.UnannotatedMarkdown: @Deprecated annotation (not present) and @deprecated doc tag (present) do not match [DeprecationMismatch]",
            context.removeReportedIssues(),
        )

        // Counterfactual: when `@Deprecated` is present (`originallyDeprecated == true`), printing
        // preserves `@deprecated` with no issue.
        val annotatedClass =
            context.createClass(
                "test.pkg.AnnotatedMarkdown",
                documentationFactory = { item ->
                    createSourceItemDocumentation(item, markdownComment(commentWithDeprecated))
                },
            )
        annotatedClass.mutateModifiers { setDeprecated(true) }
        assertEquals(
            """
                /**
                 * Summary.
                 * @deprecated use other
                 */
            """
                .trimIndent() + "\n",
            context.printDoc(annotatedClass),
        )
        assertEquals("", context.removeReportedIssues())

        // Un-annotated member inside a `@Deprecated` class (`effectivelyDeprecated == true`,
        // `originallyDeprecated == false`) still reports DeprecationMismatch and strips the tag,
        // matching `javac` 23+.
        val nestedInDeprecated =
            context.createClass(
                "test.pkg.AnnotatedMarkdown.Nested",
                containingClass = annotatedClass,
                documentationFactory = { item ->
                    createSourceItemDocumentation(item, markdownComment(commentWithDeprecated))
                },
            )
        assertTrue(nestedInDeprecated.effectivelyDeprecated)
        assertFalse(nestedInDeprecated.originallyDeprecated)
        assertEquals("/** Summary. */\n", context.printDoc(nestedInDeprecated))
        assertEquals(
            "error: Class test.pkg.AnnotatedMarkdown.Nested: @Deprecated annotation (not present) and @deprecated doc tag (present) do not match [DeprecationMismatch]",
            context.removeReportedIssues(),
        )
    }

    /**
     * Verify how documentation references to hidden, non-public, removed, and flagged typedef
     * annotations behave across direct links, scoped conditional/deprecated contexts, synthetic doc
     * appends, and non-direct references (`@throws`, member qualifiers, non-typedef annotations).
     */
    @Test
    fun `Test hidden typedef annotation doc references`() {
        val context =
            TestContext(
                apiFlags =
                    ApiFlags(
                        listOf(
                            ApiFlag("test.pkg.add_flag", ApiFlagAction.KEEP),
                            ApiFlag("test.pkg.unrelated_flag", ApiFlagAction.KEEP),
                        )
                    ),
            )

        val flags = context.createClass("test.pkg.Flags", doc = "/** @hide */")
        context.createField(
            flags,
            "FLAG_UNRELATED",
            constantValue = "test.pkg.unrelated_flag",
        )

        val hiddenAndroidIntDef =
            context.createClass(
                "test.pkg.HiddenAndroidIntDef",
                classKind = ClassKind.ANNOTATION_TYPE,
                doc = "/** @hide */",
                annotationNames = listOf(ANDROID_INT_DEF),
            )
        context.createMethod(hiddenAndroidIntDef, "value")
        context.createClass(
            "test.pkg.PackagePrivateAndroidLongDef",
            visibility = VisibilityLevel.PACKAGE_PRIVATE,
            classKind = ClassKind.ANNOTATION_TYPE,
            annotationNames = listOf(ANDROID_LONG_DEF),
        )
        context.createClass(
            "test.pkg.RemovedAndroidStringDef",
            classKind = ClassKind.ANNOTATION_TYPE,
            doc = "/** @removed */",
            annotationNames = listOf(ANDROID_STRING_DEF),
        )
        context.createClass(
            "test.pkg.FlaggedAndroidxIntDef",
            classKind = ClassKind.ANNOTATION_TYPE,
            annotationNames = listOf(ANDROIDX_INT_DEF),
            flagName = "test.pkg.add_flag",
        )
        context.createClass(
            "test.pkg.HiddenAndroidxLongDef",
            classKind = ClassKind.ANNOTATION_TYPE,
            doc = "/** @hide */",
            annotationNames = listOf(ANDROIDX_LONG_DEF),
        )
        context.createClass(
            "test.pkg.HiddenAndroidxStringDef",
            classKind = ClassKind.ANNOTATION_TYPE,
            doc = "/** @hide */",
            annotationNames = listOf(ANDROIDX_STRING_DEF),
        )
        context.createClass(
            "test.pkg.PublicIntDef",
            classKind = ClassKind.ANNOTATION_TYPE,
            annotationNames = listOf(ANDROID_INT_DEF),
        )
        context.createClass(
            "test.pkg.RegularHiddenAnnotation",
            classKind = ClassKind.ANNOTATION_TYPE,
            doc = "/** @hide */",
        )
        context.createClass(
            "test.pkg.NonAnnotationWithIntDef",
            classKind = ClassKind.CLASS,
            doc = "/** @hide */",
            annotationNames = listOf(ANDROID_INT_DEF),
        )

        val referencer =
            context.createClass(
                "test.pkg.Referencer",
                doc =
                    """
                        /**
                         * {@link test.pkg.HiddenAndroidIntDef}
                         * {@linkplain test.pkg.PackagePrivateAndroidLongDef}
                         * {@link test.pkg.RemovedAndroidStringDef}
                         * {@link test.pkg.FlaggedAndroidxIntDef}
                         * {@link test.pkg.HiddenAndroidxLongDef}
                         * {@link test.pkg.HiddenAndroidxStringDef}
                         * {@link test.pkg.PublicIntDef}
                         * {@if (flag(test.pkg.Flags.FLAG_UNRELATED)) {{@link test.pkg.HiddenAndroidIntDef}}}
                         * {@link test.pkg.RegularHiddenAnnotation}
                         * {@link test.pkg.NonAnnotationWithIntDef}
                         * {@link test.pkg.HiddenAndroidIntDef#value()}
                         * @see test.pkg.HiddenAndroidIntDef
                         * @throws test.pkg.HiddenAndroidIntDef
                         * @deprecated Use {@link test.pkg.HiddenAndroidIntDef}
                         */
                    """
                        .trimIndent(),
            )
        referencer.mutateModifiers { setDeprecated(true) }

        val printed = context.printDoc(referencer)
        assertEquals(
            """
                /**
                 * ERROR[hidden: test.pkg.HiddenAndroidIntDef]
                 * ERROR[not public: test.pkg.PackagePrivateAndroidLongDef]
                 * ERROR[removed: test.pkg.RemovedAndroidStringDef]
                 * ERROR[guarded by @FlaggedApi(test.pkg.add_flag): test.pkg.FlaggedAndroidxIntDef]
                 * ERROR[hidden: test.pkg.HiddenAndroidxLongDef]
                 * ERROR[hidden: test.pkg.HiddenAndroidxStringDef]
                 * {@link test.pkg.PublicIntDef}
                 * ERROR[hidden: test.pkg.HiddenAndroidIntDef]
                 * ERROR[hidden: test.pkg.RegularHiddenAnnotation]
                 * ERROR[hidden: test.pkg.NonAnnotationWithIntDef]
                 * ERROR[hidden: test.pkg.HiddenAndroidIntDef#value()]
                 *
                 * @throws test.pkg.HiddenAndroidIntDef
                 * @see "ERROR[hidden: test.pkg.HiddenAndroidIntDef]"
                 * @deprecated Use ERROR[hidden: test.pkg.HiddenAndroidIntDef]
                 */
            """
                .trimIndent() + "\n",
            printed,
        )

        // Direct class references to hidden, non-public, removed, or flagged typedef annotations
        // (including inside `@if` and `@deprecated` scoped contexts) report
        // `HiddenTypedefDocReference`, while non-typedef annotations, non-annotation classes, and
        // member-qualified references continue reporting `HiddenDocReference` (and `@throws`
        // reports `InvalidDocThrowsType`).
        assertEquals(
            """
                warning: Class test.pkg.HiddenAndroidIntDef is hidden (ErrorWhenNew) [HiddenTypedefDocReference]
                warning: Class test.pkg.PackagePrivateAndroidLongDef is not public (ErrorWhenNew) [HiddenTypedefDocReference]
                warning: Class test.pkg.RemovedAndroidStringDef is removed (ErrorWhenNew) [HiddenTypedefDocReference]
                warning: Class test.pkg.FlaggedAndroidxIntDef is guarded by @FlaggedApi(test.pkg.add_flag) (ErrorWhenNew) [HiddenTypedefDocReference]
                warning: Class test.pkg.HiddenAndroidxLongDef is hidden (ErrorWhenNew) [HiddenTypedefDocReference]
                warning: Class test.pkg.HiddenAndroidxStringDef is hidden (ErrorWhenNew) [HiddenTypedefDocReference]
                warning: Class test.pkg.HiddenAndroidIntDef is hidden (ErrorWhenNew) [HiddenTypedefDocReference]
                warning: Class test.pkg.RegularHiddenAnnotation is hidden (ErrorWhenNew) [HiddenDocReference]
                warning: Class test.pkg.NonAnnotationWithIntDef is hidden (ErrorWhenNew) [HiddenDocReference]
                warning: Class test.pkg.HiddenAndroidIntDef is hidden (ErrorWhenNew) [HiddenDocReference]
                warning: Class test.pkg.HiddenAndroidIntDef is hidden (ErrorWhenNew) [HiddenTypedefDocReference]
                error: Invalid @throws type 'test.pkg.HiddenAndroidIntDef': annotation class test.pkg.HiddenAndroidIntDef does not extend java.lang.Throwable [InvalidDocThrowsType]
                warning: Class test.pkg.HiddenAndroidIntDef is hidden (ErrorWhenNew) [HiddenTypedefDocReference]
            """
                .trimIndent(),
            context.removeReportedIssues(),
        )

        // Verify `checkReference` directly for `isDirectClassReference = true` vs default `false`.
        assertEquals(
            "warning: Class test.pkg.HiddenAndroidIntDef is hidden (ErrorWhenNew) [HiddenTypedefDocReference]",
            context.checkReference(referencer, hiddenAndroidIntDef, isDirectClassReference = true),
        )
        assertEquals(
            "warning: Class test.pkg.HiddenAndroidIntDef is hidden (ErrorWhenNew) [HiddenDocReference]",
            context.checkReference(referencer, hiddenAndroidIntDef),
        )

        // Also verify synthetic appended documentation routes direct typedef references
        // identically.
        val syntheticTarget = context.createClass("test.pkg.SyntheticReferencer")
        syntheticTarget.requiredDocumentation.appendDocComment(
            "See {@link test.pkg.HiddenAndroidIntDef}."
        )
        assertEquals(
            "/** See ERROR[hidden: test.pkg.HiddenAndroidIntDef]. */\n",
            context.printDoc(syntheticTarget),
        )
        assertEquals(
            "warning: Class test.pkg.HiddenAndroidIntDef is hidden (ErrorWhenNew) [HiddenTypedefDocReference]",
            context.removeReportedIssues(),
        )
    }

    @Test
    fun `Test Markdown printing reports DeprecationMismatch and UnsupportedDocTag`() {
        val context = TestContext()

        // `/// @deprecated` without `@Deprecated`: not deprecated, reports DeprecationMismatch on
        // print(), and strips the dangling `@deprecated` tag from the printed stub.
        val missingAnno =
            context.createClass(
                "test.pkg.MissingAnno",
                doc =
                    """
                        /// Summary.
                        /// @deprecated Use other.
                    """
                        .trimIndent(),
            )
        missingAnno.selectedApi
        assertFalse(missingAnno.originallyDeprecated)
        assertEquals("", context.removeReportedIssues())
        assertEquals("/** Summary. */\n", context.printDoc(missingAnno))
        assertEquals(
            "error: Class test.pkg.MissingAnno: @Deprecated annotation (not present) and @deprecated doc tag (present) do not match [DeprecationMismatch]",
            context.removeReportedIssues(),
        )

        // Counterfactual: `@Deprecated` + `/// @deprecated` reports no error and keeps the tag.
        val withAnno =
            context.createClass(
                "test.pkg.WithAnno",
                doc =
                    """
                        /// Summary.
                        /// @deprecated Use other.
                    """
                        .trimIndent(),
            )
        withAnno.mutateModifiers { setDeprecated(true) }
        withAnno.selectedApi
        assertTrue(withAnno.originallyDeprecated)
        assertEquals(
            """
                /**
                 * Summary.
                 * @deprecated Use other.
                 */
            """
                .trimIndent() + "\n",
            context.printDoc(withAnno),
        )
        assertEquals("", context.removeReportedIssues())

        // `/// @hide`, `/// @removed`, `/// @doconly`: report UnsupportedDocTag when printed and
        // are stripped so downstream tools do not act on them.
        val surfaceTags =
            context.createClass(
                "test.pkg.SurfaceTags",
                doc =
                    """
                        /// Summary.
                        /// @hide
                        /// @removed
                        /// @doconly
                    """
                        .trimIndent(),
            )
        surfaceTags.selectedApi
        assertEquals("", context.removeReportedIssues())
        assertEquals("/** Summary. */\n", context.printDoc(surfaceTags))
        assertEquals(
            """
                error: Use of '@hide' is not supported in Markdown documentation comments [UnsupportedDocTag]
                error: Use of '@removed' is not supported in Markdown documentation comments [UnsupportedDocTag]
                error: Use of '@doconly' is no longer supported, use an <api-surfaces>/<doc-only> configured annotation [UnsupportedDocTag]
            """
                .trimIndent(),
            context.removeReportedIssues(),
        )
    }

    @Test
    fun `Test headingLevelOffset for package, class, and member items`() {
        val context = TestContext()
        val pkg = context.findOrCreatePackage("test.pkg")
        val cls = context.createClass("test.pkg.Sample")
        val field = context.createField(cls, "VALUE")
        val method = context.createMethod(cls, "compute")

        assertEquals(1, (pkg.documentation as DocCommentContext).headingLevelOffset)
        assertEquals(1, (cls.documentation as DocCommentContext).headingLevelOffset)
        assertEquals(3, (field.documentation as DocCommentContext).headingLevelOffset)
        assertEquals(3, (method.documentation as DocCommentContext).headingLevelOffset)
    }
}
