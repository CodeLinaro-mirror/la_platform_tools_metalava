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

package com.android.tools.metalava.model.type

import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.Test

/** Unit tests for [JavaLangPackage.DEFAULT]. */
class JavaLangPackageTest {
    @Test
    fun `DEFAULT resolves bootstrap java lang classes and rejects missing ones`() {
        assertTrue(JavaLangPackage.DEFAULT.containsQualified("java.lang.Object"))
        assertTrue(JavaLangPackage.DEFAULT.containsQualified("java.lang.String"))
        assertTrue(JavaLangPackage.DEFAULT.containsQualified("java.lang.AutoCloseable"))
        assertFalse(JavaLangPackage.DEFAULT.containsQualified("java.lang.DoesNotExistInBootstrap"))
    }

    @Test
    fun `DEFAULT rejects names outside direct java lang package`() {
        assertFailsWith<IllegalArgumentException> {
            JavaLangPackage.DEFAULT.containsQualified("java.util.List")
        }
        assertFailsWith<IllegalArgumentException> {
            JavaLangPackage.DEFAULT.containsQualified("java.lang.reflect.Method")
        }
    }
}
