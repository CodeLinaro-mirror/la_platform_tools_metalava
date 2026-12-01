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

import com.android.tools.metalava.model.annotation.AnnotationDefaults
import com.android.tools.metalava.model.value.Value
import kotlin.test.assertEquals
import kotlin.test.assertNull
import org.junit.Test

/**
 * Tests for [com.android.tools.metalava.model.AnnotationContext.defaultsForAnnotationClass] on text
 * codebases.
 */
class AnnotationDefaultsTextTest : BaseTextCodebaseTest() {

    @Test
    fun `defaultsForAnnotationClass returns declared defaults for annotation in signature`() {
        runSignatureTest(
            signature(
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public @interface MyAnno {
                        method public abstract int count() default 7;
                        method public abstract String value();
                      }
                    }
                """
            )
        ) {
            val defaults = codebase.defaultsForAnnotationClass("test.pkg.MyAnno")
            assertEquals(Value.createLiteralValue(null, 7), defaults["count"])
            assertNull(defaults["value"])
            assertNull(defaults["missing"])
        }
    }

    @Test
    fun `defaultsForAnnotationClass on undeclared annotation`() {
        runSignatureTest(
            signature(
                """
                    // Signature format: 2.0
                    package test.pkg {
                      @android.annotation.FlaggedApi("test.flag") public class Foo {
                      }
                    }
                """
            )
        ) {
            val packagesBefore = codebase.getPackages().packages.map { it.qualifiedName() }

            val defaults = codebase.defaultsForAnnotationClass("android.annotation.FlaggedApi")
            assertEquals(AnnotationDefaults.EMPTY, defaults)
            assertEquals(
                packagesBefore,
                codebase.getPackages().packages.map { it.qualifiedName() },
            )
            assertNull(codebase.findClass("android.annotation.FlaggedApi"))
        }
    }

    @Test
    fun `defaultsForAnnotationClass on non-annotation class`() {
        runSignatureTest(
            signature(
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class NotAnAnnotation {
                      }
                    }
                """
            )
        ) {
            val defaults = codebase.defaultsForAnnotationClass("test.pkg.NotAnAnnotation")
            assertEquals(AnnotationDefaults.EMPTY, defaults)
        }
    }
}
