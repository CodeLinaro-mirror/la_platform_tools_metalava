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

import com.android.tools.metalava.api.model.ApiAnnotation
import com.android.tools.metalava.api.model.ApiClass
import com.android.tools.metalava.api.model.ApiCodebase
import com.android.tools.metalava.api.model.ApiPackage
import com.android.tools.metalava.api.model.ApiTargetLanguage
import com.android.tools.metalava.api.model.ApiTypeAlias
import com.android.tools.metalava.api.model.ApiValue
import com.android.tools.metalava.api.reporter.ApiDiagnostic
import com.google.common.truth.Truth.assertThat
import java.util.function.Consumer
import java.util.function.Predicate
import kotlin.test.assertFailsWith
import org.junit.Test

/** Unit tests for the standalone `:metalava-api-diff` public API contract. */
class ApiDiffApiTest {

    @Test
    fun `ApiDiffOptions defaults, toBuilder, and equality`() {
        val defaults = ApiDiffOptions.builder("35", "36").build()
        assertThat(defaults.oldApiName).isEqualTo("35")
        assertThat(defaults.newApiName).isEqualTo("36")
        assertThat(defaults.annotationFilter)
            .isSameInstanceAs(ApiDiffOptions.DEFAULT_ANNOTATION_FILTER)
        assertThat(defaults.packageFilter).isNull()
        assertThat(defaults.classFilter).isNull()
        assertThat(defaults.requiredTargetLanguage).isNull()
        assertThat(defaults.shouldTrackAnnotations).isTrue()
        assertThat(defaults.shouldTrackNullability).isTrue()
        assertThat(defaults.shouldTrackImplementationModifiers).isFalse()
        assertThat(defaults.shouldMergeSingleSignatureChanges).isTrue()
        assertThat(defaults.shouldTrackPackageAnnotations).isTrue()
        assertThat(defaults.shouldTrackDocChanges).isFalse()
        assertThat(defaults.shouldTrackInheritedMembers).isTrue()
        assertThat(defaults.shouldTrackParameterNames).isFalse()
        assertThat(defaults.diagnosticHandler).isNull()

        val annFilter = Predicate<ApiAnnotation> { it.qualifiedName.startsWith("android.") }
        val pkgFilter = Predicate<String> { it.startsWith("android.") }
        val clsFilter = Predicate<String> { !it.endsWith("Internal") }
        val diagHandler = Consumer<ApiDiagnostic> {}
        val custom =
            defaults
                .toBuilder()
                .setOldApiName("old")
                .setNewApiName("new")
                .setAnnotationFilter(annFilter)
                .setPackageFilter(pkgFilter)
                .setClassFilter(clsFilter)
                .setRequiredTargetLanguage(ApiTargetLanguage.JAVA)
                .setShouldTrackAnnotations(false)
                .setShouldTrackNullability(false)
                .setShouldTrackImplementationModifiers(true)
                .setShouldMergeSingleSignatureChanges(false)
                .setShouldTrackPackageAnnotations(false)
                .setShouldTrackDocChanges(true)
                .setShouldTrackInheritedMembers(false)
                .setShouldTrackParameterNames(true)
                .setDiagnosticHandler(diagHandler)
                .build()
        assertThat(custom).isNotEqualTo(defaults)
        assertThat(custom.shouldTrackParameterNames).isTrue()
        assertThat(custom.diagnosticHandler).isSameInstanceAs(diagHandler)
        assertThat(custom.annotationFilter).isSameInstanceAs(annFilter)
        assertThat(custom.toBuilder().build()).isEqualTo(custom)
        assertThat(custom.toBuilder().build().hashCode()).isEqualTo(custom.hashCode())
        assertThat(custom.toString()).contains("oldApiName=old")
    }

    @Test
    fun `DEFAULT_ANNOTATION_FILTER excludes nullability and bare or forRemoval-only Java Deprecated`() {
        val filter = ApiDiffOptions.DEFAULT_ANNOTATION_FILTER
        assertThat(filter.test(fakeAnnotation("java.lang.Deprecated"))).isFalse()
        assertThat(filter.test(fakeAnnotation("java.lang.Deprecated", "forRemoval" to "true")))
            .isFalse()
        assertThat(filter.test(fakeAnnotation("java.lang.Deprecated", "since" to "\"35\"")))
            .isTrue()
        assertThat(
                filter.test(
                    fakeAnnotation(
                        "java.lang.Deprecated",
                        "since" to "\"35\"",
                        "forRemoval" to "true",
                    )
                )
            )
            .isTrue()
        assertThat(filter.test(fakeAnnotation("kotlin.Deprecated", "message" to "\"old\"")))
            .isTrue()
        assertThat(filter.test(fakeAnnotation("androidx.annotation.Nullable"))).isFalse()
        assertThat(filter.test(fakeAnnotation("androidx.annotation.NonNull"))).isFalse()
        assertThat(filter.test(fakeAnnotation("androidx.annotation.RecentlyNullable"))).isFalse()
        assertThat(filter.test(fakeAnnotation("androidx.annotation.RecentlyNonNull"))).isFalse()
        assertThat(filter.test(fakeAnnotation("android.annotation.FlaggedApi"))).isTrue()
    }

    private fun fakeAnnotation(
        qualifiedName: String,
        vararg attrs: Pair<String, String>,
    ): ApiAnnotation =
        object : ApiAnnotation {
            override val qualifiedName: String = qualifiedName
            override val explicitAttributes: Map<String, ApiValue> =
                attrs.associate { (k, v) ->
                    k to
                        object : ApiValue {
                            override fun toValueString(): String = v
                        }
                }

            override fun attributeValue(name: String): ApiValue? = explicitAttributes[name]
        }

    @Test
    fun `ApiDiffer fails clearly when no ApiDifferProvider is on classpath`() {
        val emptyCodebase =
            object : ApiCodebase {
                override val allPackages: List<ApiPackage> = emptyList()

                override fun findApiClass(className: String): ApiClass? = null

                override fun findApiTypeAlias(typeAliasName: String): ApiTypeAlias? = null
            }
        val ex =
            assertFailsWith<IllegalStateException> {
                ApiDiffer.diff(
                    emptyCodebase,
                    emptyCodebase,
                    ApiDiffOptions.builder("old", "new").build(),
                    object : ApiDiffListener {},
                )
            }
        assertThat(ex.message).contains("ApiDifferProvider")
    }
}
