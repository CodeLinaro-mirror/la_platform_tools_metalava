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

package com.android.tools.metalava.api.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

/** Unit tests for [ApiCodebase] default behavior. */
class ApiCodebaseTest {
    @Test
    fun `ApiCodebase allClasses flattens allPackages in order`() {
        val pkg1 = FakeApiPackage("test.pkg1")
        val cls1 = FakeApiClass("test.pkg1.Alpha", pkg1)
        val cls2 = FakeApiClass("test.pkg1.Beta", pkg1)
        pkg1.classes.addAll(listOf(cls1, cls2))

        val pkg2 = FakeApiPackage("test.pkg2")
        val cls3 = FakeApiClass("test.pkg2.Gamma", pkg2)
        pkg2.classes.add(cls3)

        val codebase = FakeApiCodebase(listOf(pkg1, pkg2))
        assertThat(codebase.allClasses).containsExactly(cls1, cls2, cls3).inOrder()
        assertThat(codebase.findApiClass("test.pkg1.Beta")).isSameInstanceAs(cls2)
        assertThat(codebase.findApiClass("test.pkg2.Missing")).isNull()
    }

    @Test
    fun `ApiCodebase allTypeAliases flattens allPackages in order`() {
        val stringType = FakeApiClassType("java.lang.String")
        val pkg1 = FakeApiPackage("test.pkg1")
        val alias1 = FakeApiTypeAlias("test.pkg1.AlphaAlias", pkg1, stringType)
        val alias2 = FakeApiTypeAlias("test.pkg1.BetaAlias", pkg1, stringType)
        pkg1.typeAliases.addAll(listOf(alias1, alias2))

        val pkg2 = FakeApiPackage("test.pkg2")
        val alias3 = FakeApiTypeAlias("test.pkg2.GammaAlias", pkg2, stringType)
        pkg2.typeAliases.add(alias3)

        val codebase = FakeApiCodebase(listOf(pkg1, pkg2))
        assertThat(codebase.allTypeAliases).containsExactly(alias1, alias2, alias3).inOrder()
        assertThat(codebase.findApiTypeAlias("test.pkg1.BetaAlias")).isSameInstanceAs(alias2)
        assertThat(codebase.findApiTypeAlias("test.pkg2.Missing")).isNull()
    }
}

internal class FakeApiCodebase(
    override val allPackages: List<ApiPackage>,
) : ApiCodebase {
    override fun findApiClass(className: String): ApiClass? =
        allClasses.firstOrNull { it.qualifiedName == className }

    override fun findApiTypeAlias(typeAliasName: String): ApiTypeAlias? =
        allTypeAliases.firstOrNull { it.qualifiedName == typeAliasName }
}
