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

package com.android.tools.metalava.snapshot

import com.android.tools.metalava.DriverTest
import com.android.tools.metalava.cli.common.CheckerContext
import com.android.tools.metalava.model.ClassItem
import com.android.tools.metalava.model.Codebase
import com.android.tools.metalava.model.DelegatedVisitor
import com.android.tools.metalava.model.FilterPredicate
import com.android.tools.metalava.model.ItemVisitor
import com.android.tools.metalava.model.SelectableItem
import com.android.tools.metalava.model.api.surface.ApiSurfacePredicate
import com.android.tools.metalava.model.provider.Capability
import com.android.tools.metalava.model.snapshot.CodebaseSnapshotTaker
import com.android.tools.metalava.model.testing.RequiresCapabilities
import com.android.tools.metalava.model.visitors.ApiFilters
import com.android.tools.metalava.model.visitors.ApiType
import com.android.tools.metalava.model.visitors.FilteringApiVisitor
import com.android.tools.metalava.testing.KnownSourceFiles
import com.android.tools.metalava.testing.java
import com.android.tools.metalava.testing.kotlin
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import org.junit.Test

/** Test [CodebaseSnapshotTaker] use within the main metalava code. */
class SnapshotTest : DriverTest() {
    private fun CheckerContext.takeSnapshotOfPublicApi(): Codebase {
        val apiFilters = ApiSurfacePredicate.apiFilters(ApiType.CORE, codebase!!.apiSurfaces.main)
        val factory: (DelegatedVisitor) -> ItemVisitor = {
            FilteringApiVisitor(
                delegate = it,
                apiFilters = apiFilters,
            )
        }

        val snapshot =
            CodebaseSnapshotTaker.takeSnapshot(
                codebase!!,
                definitionVisitorFactory = factory,
                referenceVisitorFactory = factory,
                includeDocumentation = true,
            )
        return snapshot
    }

    @Test
    fun `Test reference to hidden class`() {
        check(
            sourceFiles =
                arrayOf(
                    KnownSourceFiles.sdkConstantSource,
                    java(
                        """
                            package test.pkg;
                            import android.annotation.SdkConstant;
                            import android.annotation.SdkConstant.SdkConstantType;
                            public class Foo {
                                /**
                                 * Using SdkConstant in this comment will keep the import if it is
                                 * not filtered out.
                                 */
                                @SdkConstant(SdkConstantType.SERVICE_ACTION)
                                public static final String CONSTANT = "something";
                            }
                        """
                    ),
                ),
            expectedApiSignature =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Foo {
                        ctor public Foo();
                        field public static final String CONSTANT = "something";
                      }
                    }
                """,
            expectedStubFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            @SuppressWarnings({"unchecked", "deprecation", "all"})
                            public class Foo {
                            public Foo() { throw new RuntimeException("Stub!"); }
                            /**
                             * Using SdkConstant in this comment will keep the import if it is
                             * not filtered out.
                             */
                            @android.annotation.SdkConstant(android.annotation.SdkConstant.SdkConstantType.SERVICE_ACTION) public static final java.lang.String CONSTANT = "something";
                            }
                        """
                    )
                ),
        ) {
            // Take a snapshot of the public API.
            val snapshot = takeSnapshotOfPublicApi()

            // Attempt to resolve a class which was in the original codebase but is not in the
            // snapshot because it is hidden. It should succeed but return null.
            val resolved = snapshot.resolveClass("android.annotation.SdkConstant.SdkConstantType")
            assertNull(resolved)
        }
    }

    @RequiresCapabilities(Capability.KOTLIN)
    @Test
    fun `Test Kotlin property accessors in filtered snapshot`() {
        check(
            sourceFiles =
                arrayOf(
                    kotlin(
                        """
                            package test.pkg

                            open class Holder(val label: String) {
                                var count: Int = 0
                                    protected set
                                var secretSetter: Int = 0
                                    private set
                                @JvmField var tag: String = ""
                                @get:Deprecated("use label")
                                val deprecatedGetter: String
                                    get() = label

                                companion object {
                                    @JvmField val COMP_TAG: String = "c"
                                }
                            }
                        """
                    ),
                ),
        ) {
            val snapshot = takeSnapshotOfPublicApi()
            val holder = assertNotNull(snapshot.findClass("test.pkg.Holder"))
            val companion = assertNotNull(snapshot.findClass("test.pkg.Holder.Companion"))
            val byName = holder.properties.associateBy { it.name }

            val label = byName.getValue("label")
            val labelGetter = holder.methods.single { it.name == "getLabel" }
            val labelCtorParam = holder.constructors.single().parameters.single()
            assertSame(snapshot, labelGetter.codebase)
            assertSame(labelGetter, label.getter)
            assertSame(label, labelGetter.property)
            assertSame(label, labelGetter.owningProperty)
            assertSame(labelCtorParam, label.constructorParameter)
            assertSame(label, labelCtorParam.property)
            assertSame(label, labelCtorParam.owningProperty)

            val count = byName.getValue("count")
            val countGetter = holder.methods.single { it.name == "getCount" }
            val countSetter = holder.methods.single { it.name == "setCount" }
            assertSame(countGetter, count.getter)
            assertSame(count, countGetter.property)
            assertSame(count, countGetter.owningProperty)
            assertSame(countSetter, count.setter)
            assertSame(count, countSetter.property)
            assertSame(count, countSetter.owningProperty)
            assertNull(countSetter.parameters.single().owningProperty)

            val secretSetter = byName.getValue("secretSetter")
            val secretGetter = holder.methods.single { it.name == "getSecretSetter" }
            assertSame(secretGetter, secretSetter.getter)
            assertSame(secretSetter, secretGetter.property)
            assertSame(secretSetter, secretGetter.owningProperty)
            // Private setter was filtered out of the public snapshot and must not leak from source.
            assertNull(secretSetter.setter)

            val tag = byName.getValue("tag")
            val tagField = holder.fields.single { it.name == "tag" }
            assertSame(tagField, tag.backingField)
            assertSame(tag, tagField.property)
            assertSame(tag, tagField.owningProperty)

            val deprecatedProp = byName.getValue("deprecatedGetter")
            val deprecatedPropGetter = holder.methods.single { it.name == "getDeprecatedGetter" }
            assertSame(deprecatedPropGetter, deprecatedProp.getter)
            assertTrue(deprecatedProp.effectivelyDeprecated)

            val compProp = companion.properties.single { it.name == "COMP_TAG" }
            val compField = holder.fields.single { it.name == "COMP_TAG" }
            assertSame(compField, compProp.backingField)
            assertSame(compProp, compField.property)
            assertSame(compProp, compField.owningProperty)
        }
    }

    @RequiresCapabilities(Capability.KOTLIN)
    @Test
    fun `Test on-demand companion snapshot links backing field on already-snapshotted outer class`() {
        check(
            sourceFiles =
                arrayOf(
                    kotlin(
                        """
                            package test.pkg

                            class Holder {
                                companion object {
                                    @JvmField val COMP_TAG: String = "c"
                                }
                            }
                        """
                    ),
                ),
        ) {
            val publicFilters =
                ApiSurfacePredicate.apiFilters(ApiType.CORE, codebase!!.apiSurfaces.main)
            val excludeCompanion =
                object : FilterPredicate() {
                    override fun test(t: SelectableItem): Boolean =
                        t !is ClassItem || t.qualifiedName != "test.pkg.Holder.Companion"
                }
            val definitionFilters =
                ApiFilters(
                    reference = publicFilters.reference.and(excludeCompanion),
                    emit = publicFilters.emit.and(excludeCompanion),
                )
            val snapshot =
                CodebaseSnapshotTaker.takeSnapshot(
                    codebase!!,
                    definitionVisitorFactory = {
                        FilteringApiVisitor(delegate = it, apiFilters = definitionFilters)
                    },
                    referenceVisitorFactory = {
                        FilteringApiVisitor(delegate = it, apiFilters = publicFilters)
                    },
                    includeDocumentation = true,
                )

            // Outer Holder (with @JvmField COMP_TAG) was snapshotted in the definition pass while
            // Companion was excluded.
            val holder = assertNotNull(snapshot.findClass("test.pkg.Holder"))
            val compField = holder.fields.single { it.name == "COMP_TAG" }
            assertNull(snapshot.findClass("test.pkg.Holder.Companion"))

            // Resolving Companion on demand after definitionPassComplete must still wire its
            // property to the already-snapshotted backing field on Holder.
            val companion = assertNotNull(snapshot.resolveClass("test.pkg.Holder.Companion"))
            val compProp = companion.properties.single { it.name == "COMP_TAG" }
            assertSame(compField, compProp.backingField)
            assertSame(compProp, compField.property)
        }
    }
}
