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

import com.android.tools.metalava.api.model.ApiClass
import com.android.tools.metalava.api.model.ApiCodebase
import com.android.tools.metalava.api.model.ApiPackage
import com.google.common.truth.Truth.assertThat
import kotlin.test.assertFailsWith
import org.junit.Test

/** Unit tests for the standalone `:metalava-api-diff` public API contract. */
class ApiDiffApiTest {

    @Test
    fun `ApiDiffOptions defaults, toBuilder, and equality`() {
        val defaults = ApiDiffOptions.builder("35", "36").build()
        assertThat(defaults.oldApiName).isEqualTo("35")
        assertThat(defaults.newApiName).isEqualTo("36")
        assertThat(defaults.shouldTrackAnnotations).isTrue()
        assertThat(defaults.shouldTrackImplementationModifiers).isFalse()
        assertThat(defaults.shouldMergeSingleSignatureChanges).isTrue()
        assertThat(defaults.shouldTrackPackageAnnotations).isTrue()

        val custom =
            defaults
                .toBuilder()
                .setOldApiName("old")
                .setNewApiName("new")
                .setShouldTrackAnnotations(false)
                .setShouldTrackImplementationModifiers(true)
                .setShouldMergeSingleSignatureChanges(false)
                .setShouldTrackPackageAnnotations(false)
                .build()
        assertThat(custom).isNotEqualTo(defaults)
        assertThat(custom.toBuilder().build()).isEqualTo(custom)
        assertThat(custom.toBuilder().build().hashCode()).isEqualTo(custom.hashCode())
        assertThat(custom.toString()).contains("oldApiName=old")
    }

    @Test
    fun `ApiDiffer fails clearly when no ApiDifferProvider is on classpath`() {
        val emptyCodebase =
            object : ApiCodebase {
                override val allPackages: List<ApiPackage> = emptyList()

                override fun findApiClass(className: String): ApiClass? = null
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
