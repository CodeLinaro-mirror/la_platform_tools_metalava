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

import com.android.tools.metalava.model.type.TypeString
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue
import org.junit.Test

/** Unit tests for [ErasedTypeDescriptorResolver]. */
class ErasedTypeDescriptorResolverTest {

    private val resolver = ErasedTypeDescriptorResolver()

    @Test
    fun `Primitive types`() {
        assertEquals("Z", resolver.resolveDescriptor("boolean"))
        assertEquals("B", resolver.resolveDescriptor("byte"))
        assertEquals("C", resolver.resolveDescriptor("char"))
        assertEquals("D", resolver.resolveDescriptor("double"))
        assertEquals("F", resolver.resolveDescriptor("float"))
        assertEquals("I", resolver.resolveDescriptor("int"))
        assertEquals("J", resolver.resolveDescriptor("long"))
        assertEquals("S", resolver.resolveDescriptor("short"))
        assertEquals("V", resolver.resolveDescriptor("void"))
    }

    @Test
    fun `Unqualified java_lang types`() {
        assertEquals("java/lang/Object", resolver.resolveInternalName("Object"))
        assertEquals("java/lang/String", resolver.resolveInternalName("String"))
        assertEquals("java/lang/Comparable", resolver.resolveInternalName("Comparable<String>"))
        assertEquals("java/lang/Thread\$State", resolver.resolveInternalName("Thread.State"))

        assertEquals("Ljava/lang/Object;", resolver.resolveDescriptor("Object"))
        assertEquals("Ljava/lang/String;", resolver.resolveDescriptor("String?"))
        assertEquals("Ljava/lang/Thread\$State;", resolver.resolveDescriptor("Thread.State!"))
    }

    @Test
    fun `Qualified classes and nested classes`() {
        assertEquals("test/pkg/Foo", resolver.resolveInternalName("test.pkg.Foo"))
        assertEquals("test/pkg/Outer\$Inner", resolver.resolveInternalName("test.pkg.Outer.Inner"))
        assertEquals(
            "test/pkg/Outer\$Middle\$Inner",
            resolver.resolveInternalName("test.pkg.Outer<String>.Middle<Integer>.Inner"),
        )
        assertEquals(
            "android/Manifest\$permission",
            resolver.resolveInternalName("android.Manifest.permission"),
        )
        assertEquals(
            "android/R\$style",
            resolver.resolveInternalName("android.R.style"),
        )

        assertEquals("Ltest/pkg/Foo;", resolver.resolveDescriptor("test.pkg.Foo"))
        assertEquals("Ltest/pkg/Outer\$Inner;", resolver.resolveDescriptor("test.pkg.Outer.Inner"))
        assertEquals(
            "Landroid/Manifest\$permission;",
            resolver.resolveDescriptor("android.Manifest.permission"),
        )
    }

    @Test
    fun `Annotations generics and nullability markers`() {
        assertEquals(
            "Ljava/util/List;",
            resolver.resolveDescriptor(
                "@androidx.annotation.NonNull java.util.List<@Nullable String?>?"
            ),
        )
        assertEquals(
            "Ltest/pkg/Outer\$Inner;",
            resolver.resolveDescriptor(
                "test.pkg.@test.pkg.Anno(value = \"a(b)<c>\") Outer<java.util.Map<String, int[]>>.@NonNull Inner!"
            ),
        )
        assertEquals(
            "java/util/Map\$Entry",
            resolver.resolveInternalName("java.util.Map<K, V>.@NonNull Entry<K, V>"),
        )
    }

    @Test
    fun `Arrays and varargs`() {
        assertEquals("[I", resolver.resolveDescriptor("int[]"))
        assertEquals("[[I", resolver.resolveDescriptor("int[][]"))
        assertEquals("[I", resolver.resolveDescriptor("int..."))
        assertEquals("[I", resolver.resolveDescriptor("int", isVarargs = true))
        assertEquals("[I", resolver.resolveDescriptor("int...", isVarargs = true))
        assertEquals("[[Ljava/lang/String;", resolver.resolveDescriptor("String?[]..."))
        assertEquals(
            "[[Ltest/pkg/Outer\$Inner;",
            resolver.resolveDescriptor("test.pkg.Outer<T>.Inner @NonNull [] @Nullable []"),
        )
    }

    @Test
    fun `Type parameter scopes and bounds`() {
        val outerScope =
            ErasedTypeScope.Empty.extend(
                listOf(
                    ParsedTypeParameter(name = "T", isReified = false, bounds = emptyList()),
                    ParsedTypeParameter(
                        name = "S",
                        isReified = false,
                        bounds =
                            listOf(
                                TypeString("CharSequence", 0),
                                TypeString("java.io.Serializable", 0),
                            ),
                    ),
                    ParsedTypeParameter(
                        name = "R",
                        isReified = false,
                        bounds = listOf(TypeString("Comparable<R>", 0)),
                    ),
                ),
                resolver,
            )

        assertEquals("Ljava/lang/Object;", resolver.resolveDescriptor("T", outerScope))
        assertEquals("[Ljava/lang/Object;", resolver.resolveDescriptor("T[]", outerScope))
        assertEquals("Ljava/lang/CharSequence;", resolver.resolveDescriptor("S", outerScope))
        assertEquals("[Ljava/lang/CharSequence;", resolver.resolveDescriptor("S...", outerScope))
        assertEquals("Ljava/lang/Comparable;", resolver.resolveDescriptor("R", outerScope))

        // Chained forward-referenced bounds (`<U extends V, V extends S>`) and shadowing (`<T
        // extends Number>`).
        val innerScope =
            outerScope.extend(
                listOf(
                    ParsedTypeParameter(
                        name = "U",
                        isReified = false,
                        bounds = listOf(TypeString("V", 0)),
                    ),
                    ParsedTypeParameter(
                        name = "V",
                        isReified = false,
                        bounds = listOf(TypeString("S", 0)),
                    ),
                    ParsedTypeParameter(
                        name = "T",
                        isReified = false,
                        bounds = listOf(TypeString("Number", 0)),
                    ),
                ),
                resolver,
            )

        assertEquals("Ljava/lang/CharSequence;", resolver.resolveDescriptor("U", innerScope))
        assertEquals("[Ljava/lang/CharSequence;", resolver.resolveDescriptor("U[]", innerScope))
        assertEquals("Ljava/lang/CharSequence;", resolver.resolveDescriptor("V", innerScope))
        assertEquals("Ljava/lang/Number;", resolver.resolveDescriptor("T", innerScope))
    }

    @Test
    fun `Source-style type formatting and qualified names`() {
        val scope =
            ErasedTypeScope.Empty.extend(
                listOf(ParsedTypeParameter(name = "T", isReified = false, bounds = emptyList())),
                resolver,
            )

        assertEquals("java.lang.Object", resolver.resolveQualifiedName("Object"))
        assertEquals(
            "test.pkg.Outer.Inner",
            resolver.resolveQualifiedName("test.pkg.Outer<String>.@NonNull Inner"),
        )
        assertEquals(
            "java.lang.Thread.State",
            resolver.resolveQualifiedName("Thread.State"),
        )

        fun formatSource(
            type: String,
            isVarargs: Boolean = false,
            spaceBetweenTypeArguments: Boolean = false,
        ): String = buildString {
            resolver.appendSourceType(
                this,
                type,
                scope = scope,
                isVarargs = isVarargs,
                spaceBetweenTypeArguments = spaceBetweenTypeArguments,
            )
        }

        assertEquals("int", formatSource("int"))
        assertEquals("java.lang.String", formatSource("String?"))
        assertEquals("T", formatSource("@Nullable T?"))
        assertEquals("java.lang.String...", formatSource("String?", isVarargs = true))
        assertEquals("java.lang.String[][]", formatSource("String? @NonNull [] @Nullable []"))
        assertEquals(
            "java.util.Map<java.lang.String,? extends T>",
            formatSource("java.util.Map<String?, ? extends T>"),
        )
        assertEquals(
            "java.util.Map<java.lang.String, ? extends T>",
            formatSource("java.util.Map<String?, ? extends T>", spaceBetweenTypeArguments = true),
        )
        assertEquals(
            "java.util.List<?>",
            formatSource("java.util.List<? extends Object>"),
        )
        assertEquals(
            "java.util.List<? super java.lang.String>",
            formatSource("java.util.List<? super String>"),
        )
    }

    @Test
    fun `Erased and simple type strings match TypeItem conventions`() {
        val scope =
            ErasedTypeScope.Empty.extend(
                listOf(
                    ParsedTypeParameter(name = "T", isReified = false, bounds = emptyList()),
                    ParsedTypeParameter(
                        name = "S",
                        isReified = false,
                        bounds = listOf(TypeString("CharSequence", 0)),
                    ),
                ),
                resolver,
            )

        assertEquals("int", resolver.resolveErasedTypeString("int", scope))
        assertEquals("int[][]", resolver.resolveErasedTypeString("int[][]", scope))
        assertEquals("java.lang.String[]", resolver.resolveErasedTypeString("String[]", scope))
        assertEquals("java.lang.String[]", resolver.resolveErasedTypeString("String...", scope))
        assertEquals(
            "java.lang.String[]",
            resolver.resolveErasedTypeString("String", scope, isVarargs = true),
        )
        assertEquals(
            "java.lang.String[][]",
            resolver.resolveErasedTypeString("String[]", scope, isVarargs = true),
        )
        assertEquals("java.lang.Object", resolver.resolveErasedTypeString("T", scope))
        assertEquals("java.lang.Object[]", resolver.resolveErasedTypeString("T[]", scope))
        assertEquals("java.lang.CharSequence[]", resolver.resolveErasedTypeString("S...", scope))
        assertEquals(
            "java.util.Map",
            resolver.resolveErasedTypeString("java.util.Map<T, S>", scope),
        )
        assertEquals(
            "test.pkg.Outer.Inner",
            resolver.resolveErasedTypeString("test.pkg.Outer<String>.Inner", scope),
        )
        assertEquals(
            "java.lang.Thread.State",
            resolver.resolveErasedTypeString("Thread.State", scope),
        )
        assertEquals("?", resolver.resolveErasedTypeString("?", scope))
        assertEquals("?", resolver.resolveErasedTypeString("? extends Object", scope))
        assertEquals(
            "? extends java.lang.Object",
            resolver.resolveErasedTypeString("? extends T", scope),
        )
        assertEquals(
            "? extends java.lang.Object[]",
            resolver.resolveErasedTypeString("? extends T[]", scope),
        )
        val objectBoundedScope =
            scope.extend(
                listOf(
                    ParsedTypeParameter(
                        name = "U",
                        isReified = false,
                        bounds = listOf(TypeString("Object", 0)),
                    ),
                ),
                resolver,
            )
        assertEquals(
            "? extends java.lang.Object",
            resolver.resolveErasedTypeString("? extends U", objectBoundedScope),
        )
        assertEquals(
            "? extends java.util.List",
            resolver.resolveErasedTypeString("? extends java.util.List<String>", scope),
        )
        assertEquals(
            "? super java.util.List",
            resolver.resolveErasedTypeString("? super java.util.List<String>", scope),
        )

        assertEquals("String", resolver.resolveSimpleTypeString("String", scope))
        assertEquals("String[]", resolver.resolveSimpleTypeString("String[]", scope))
        assertEquals("java.lang.String...", resolver.resolveSimpleTypeString("String...", scope))
        assertEquals(
            "java.lang.String...",
            resolver.resolveSimpleTypeString("String", scope, isVarargs = true),
        )
        assertEquals(
            "java.lang.String[]...",
            resolver.resolveSimpleTypeString("String[]...", scope),
        )
        assertEquals("Class<?>...", resolver.resolveSimpleTypeString("Class<?>...", scope))
        assertEquals("Class<?>[]...", resolver.resolveSimpleTypeString("Class<?>[]...", scope))
        assertEquals(
            "Comparable<java.lang.String>",
            resolver.resolveSimpleTypeString("Comparable<String>", scope),
        )
        assertEquals(
            "java.lang.Thread.State",
            resolver.resolveSimpleTypeString("Thread.State", scope),
        )
        assertEquals(
            "java.lang.Outer<java.lang.String>.Inner",
            resolver.resolveSimpleTypeString("java.lang.Outer<String>.Inner", scope),
        )
        assertEquals(
            "java.lang.Outer<java.lang.String>.Inner[]",
            resolver.resolveSimpleTypeString("java.lang.Outer<String>.Inner[]", scope),
        )
        assertEquals(
            "Outer<java.lang.String>.Inner...",
            resolver.resolveSimpleTypeString("java.lang.Outer<String>.Inner...", scope),
        )
        assertEquals(
            "java.lang.reflect.Method",
            resolver.resolveSimpleTypeString("java.lang.reflect.Method", scope),
        )
        assertEquals(
            "java.util.List<java.lang.String>",
            resolver.resolveSimpleTypeString("java.util.List<String>", scope),
        )
    }

    @Test
    fun `ErasedTypeScope contains checks local and parent scopes`() {
        assertFalse(ErasedTypeScope.Empty.contains("T"))

        val parent =
            ErasedTypeScope.Empty.extend(
                listOf(
                    ParsedTypeParameter(
                        name = "Parent",
                        isReified = false,
                        bounds = listOf(TypeString("CharSequence", 0)),
                    ),
                ),
                resolver,
            )
        val child =
            parent.extend(
                listOf(
                    ParsedTypeParameter(name = "Local", isReified = false, bounds = emptyList())
                ),
                resolver,
            )

        assertTrue(child.contains("Local"))
        assertTrue(child.contains("Parent"))
        assertFalse(child.contains("Missing"))
    }

    @Test
    fun `ErasedTypeScope contains avoids eager bound resolution`() {
        // A wildcard bound throws if resolved eagerly; `contains` must avoid bound resolution.
        val parent =
            ErasedTypeScope.Empty.extend(
                listOf(
                    ParsedTypeParameter(
                        name = "Bad",
                        isReified = false,
                        bounds = listOf(TypeString("? extends String", 0)),
                    ),
                ),
                resolver,
            )
        val child =
            parent.extend(
                listOf(
                    ParsedTypeParameter(name = "Local", isReified = false, bounds = emptyList())
                ),
                resolver,
            )

        assertTrue(child.contains("Bad"))
        assertEquals("Bad", resolver.resolveSourceType("Bad", child))
        assertFailsWith<IllegalStateException> { child.findDescriptor("Bad") }
    }

    @Test
    fun `resolveSourceType preserves nullability when requested and supports hyphenated names`() {
        val scope =
            ErasedTypeScope.Empty.extend(
                listOf(ParsedTypeParameter(name = "T", isReified = false, bounds = emptyList())),
                resolver,
            )

        assertEquals("java.lang.String", resolver.resolveSourceType("String?", scope))
        assertEquals(
            "java.lang.String?",
            resolver.resolveSourceType("String?", scope, includeNullability = true),
        )
        assertEquals(
            "java.lang.String?...",
            resolver.resolveSourceType(
                "String?",
                scope,
                isVarargs = true,
                includeNullability = true,
            ),
        )
        assertEquals(
            "java.lang.String?[]?[]!",
            resolver.resolveSourceType("String?[]?[]!", scope, includeNullability = true),
        )
        assertEquals(
            "java.util.Map<java.lang.String?, ? extends java.lang.Object?>?",
            resolver.resolveSourceType(
                "java.util.Map<String?, ? extends Object?>?",
                scope,
                spaceBetweenTypeArguments = true,
                includeNullability = true,
            ),
        )
        assertEquals(
            "test.pkg.Outer<java.lang.String?>.Inner<T!>?",
            resolver.resolveSourceType(
                "test.pkg.Outer<String?>.Inner<T!>?",
                scope,
                includeNullability = true,
            ),
        )
        assertEquals(
            "test.pkg.-Foo-Bar[]",
            resolver.resolveSourceType("test.pkg.-Foo-Bar[]", scope),
        )
        assertEquals(
            "[Ltest/pkg/-Foo-Bar;",
            resolver.resolveDescriptor("test.pkg.-Foo-Bar[]", scope),
        )
    }

    @Test
    fun `Wildcard types are rejected for descriptor, internal name, and qualified name`() {
        for (wildcard in listOf("?", "? extends String", "@Nullable ? extends String")) {
            val descError =
                assertFailsWith<IllegalStateException> { resolver.resolveDescriptor(wildcard) }
            assertEquals("Cannot get internal name of wildcard type $wildcard", descError.message)

            val internalError =
                assertFailsWith<IllegalStateException> { resolver.resolveInternalName(wildcard) }
            assertEquals(
                "Cannot get internal name of wildcard type $wildcard",
                internalError.message,
            )

            val qualifiedError =
                assertFailsWith<IllegalStateException> { resolver.resolveQualifiedName(wildcard) }
            assertEquals(
                "Cannot get qualified name of wildcard type $wildcard",
                qualifiedError.message,
            )
        }
    }

    @Test
    fun `ErasedTypeScope concurrent resolution never observes transient Object fallback`() {
        val threadCount = 16
        val executor = Executors.newFixedThreadPool(threadCount)
        try {
            repeat(50) {
                val outerScope =
                    ErasedTypeScope.Empty.extend(
                        listOf(
                            ParsedTypeParameter(
                                name = "T",
                                isReified = false,
                                bounds = listOf(TypeString("U", 0)),
                            ),
                            ParsedTypeParameter(
                                name = "U",
                                isReified = false,
                                bounds = listOf(TypeString("CharSequence", 0)),
                            ),
                            ParsedTypeParameter(
                                name = "C1",
                                isReified = false,
                                bounds = listOf(TypeString("C2", 0)),
                            ),
                            ParsedTypeParameter(
                                name = "C2",
                                isReified = false,
                                bounds = listOf(TypeString("C1", 0)),
                            ),
                            ParsedTypeParameter(
                                name = "R",
                                isReified = false,
                                bounds = listOf(TypeString("Comparable<R>", 0)),
                            ),
                        ),
                        resolver,
                    )
                val innerScope =
                    outerScope.extend(
                        listOf(
                            ParsedTypeParameter(
                                name = "V",
                                isReified = false,
                                bounds = listOf(TypeString("T", 0)),
                            ),
                        ),
                        resolver,
                    )

                val barrier = CyclicBarrier(threadCount)
                val cachedT = AtomicReference<String>()
                val futures =
                    (0 until threadCount).map { idx ->
                        executor.submit {
                            barrier.await(10, TimeUnit.SECONDS)
                            val resolvedT: String?
                            if (idx % 2 == 0) {
                                assertEquals(
                                    "Ljava/lang/CharSequence;",
                                    innerScope.findDescriptor("V")
                                )
                                resolvedT = outerScope.findDescriptor("T")
                                assertEquals("Ljava/lang/CharSequence;", resolvedT)
                                assertEquals(
                                    "Ljava/lang/CharSequence;",
                                    outerScope.findDescriptor("U")
                                )
                            } else {
                                resolvedT = outerScope.findDescriptor("T")
                                assertEquals("Ljava/lang/CharSequence;", resolvedT)
                                assertEquals(
                                    "Ljava/lang/CharSequence;",
                                    innerScope.findDescriptor("V")
                                )
                                assertEquals(
                                    "Ljava/lang/CharSequence;",
                                    outerScope.findDescriptor("U")
                                )
                            }
                            cachedT.compareAndSet(null, resolvedT)
                            assertSame(cachedT.get(), resolvedT)
                            assertEquals("Ljava/lang/Object;", outerScope.findDescriptor("C1"))
                            assertEquals("Ljava/lang/Object;", outerScope.findDescriptor("C2"))
                            assertEquals("Ljava/lang/Comparable;", outerScope.findDescriptor("R"))
                        }
                    }
                for (future in futures) {
                    future.get(30, TimeUnit.SECONDS)
                }
            }
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun `ErasedTypeScope caches resolved bound descriptors across lookups`() {
        val scope =
            ErasedTypeScope.Empty.extend(
                listOf(
                    ParsedTypeParameter(
                        name = "S",
                        isReified = false,
                        bounds = listOf(TypeString("CharSequence", 0)),
                    ),
                ),
                resolver,
            )

        // Bound resolution constructs a fresh String via StringBuilder, so identical references on
        // repeated lookups confirm the descriptor is cached in `resolved`.
        val first = scope.findDescriptor("S")
        assertEquals("Ljava/lang/CharSequence;", first)
        assertSame(first, scope.findDescriptor("S"))
    }

    @Test
    fun `ErasedTypeScope failed bound resolution does not cache fallback descriptor`() {
        val scope =
            ErasedTypeScope.Empty.extend(
                listOf(
                    ParsedTypeParameter(
                        name = "Bad",
                        isReified = false,
                        bounds = listOf(TypeString("? extends String", 0)),
                    ),
                ),
                resolver,
            )

        assertFailsWith<IllegalStateException> { scope.findDescriptor("Bad") }
        assertFailsWith<IllegalStateException> { scope.findDescriptor("Bad") }
    }
}
