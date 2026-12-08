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

package com.android.tools.metalava.model.item

import com.android.tools.metalava.model.CallableItem
import com.android.tools.metalava.model.Codebase
import com.android.tools.metalava.model.ParameterItem
import com.android.tools.metalava.model.SourceLanguage
import com.android.tools.metalava.model.api.SelectedApi
import java.io.File
import java.lang.reflect.Proxy
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Test

/** Unit tests for per-codebase [DefaultItem.sortingRank] allocation and rank comparison. */
class DefaultItemSortingRankTest {

    /** Creates an isolated [DefaultCodebase] for verifying independent rank assignment. */
    private fun createTestCodebase(): DefaultCodebase {
        val assembler =
            object : DefaultCodebaseAssembler() {
                override val codebase: DefaultCodebase =
                    DefaultCodebase(
                        location = File("test"),
                        description = "Test codebase",
                        preFiltered = false,
                        config = Codebase.Config.NOOP,
                        trustedApi = false,
                        supportsDocumentation = false,
                        assembler = this,
                        selectedApiFactory = SelectedApi.MUTABLE_FACTORY,
                    )
                override val itemFactory: DefaultItemFactory =
                    DefaultItemFactory(codebase, SourceLanguage.JAVA)

                override fun createClassFromUnderlyingModel(qualifiedName: String) = null

                override fun getPackageInfoFromUnderlyingModel(packageName: String) =
                    PackageInfo.NO_COMMENT
            }
        return assembler.codebase
    }

    /** Creates a minimal [CallableItem] proxy with the given [name] and [sortingRank]. */
    private fun fakeCallable(name: String, sortingRank: Int): CallableItem =
        Proxy.newProxyInstance(
            CallableItem::class.java.classLoader,
            arrayOf(CallableItem::class.java),
        ) { _, method, _ ->
            when (method.name) {
                "getName" -> name
                "getSortingRank" -> sortingRank
                "getParameters" -> emptyList<ParameterItem>()
                else -> error("Unexpected call to ${method.name}")
            }
        } as CallableItem

    @Test
    fun `DefaultCodebase assigns sortingRank independently per codebase`() {
        val codebase1 = createTestCodebase()
        val codebase2 = createTestCodebase()

        val pkg1a = codebase1.findOrCreatePackage("test.a")
        val pkg1b = codebase1.findOrCreatePackage("test.b")
        val pkg2a = codebase2.findOrCreatePackage("test.a")
        val pkg2b = codebase2.findOrCreatePackage("test.b")

        assertEquals(pkg1a.sortingRank, pkg2a.sortingRank)
        assertTrue(pkg1a.sortingRank < pkg1b.sortingRank)
        assertTrue(pkg2a.sortingRank < pkg2b.sortingRank)
    }

    @Test
    fun `CallableItem source order comparator does not overflow across Int bounds`() {
        val negativeRank = fakeCallable("overloaded", Int.MIN_VALUE)
        val zeroRank = fakeCallable("overloaded", 0)
        val maxRank = fakeCallable("overloaded", Int.MAX_VALUE)

        val comparator = CallableItem.sourceOrderForOverloadedMethodsComparator
        assertTrue(comparator.compare(negativeRank, maxRank) < 0)
        assertTrue(comparator.compare(maxRank, negativeRank) > 0)
        assertTrue(comparator.compare(negativeRank, zeroRank) < 0)
        assertTrue(comparator.compare(zeroRank, maxRank) < 0)
    }
}
