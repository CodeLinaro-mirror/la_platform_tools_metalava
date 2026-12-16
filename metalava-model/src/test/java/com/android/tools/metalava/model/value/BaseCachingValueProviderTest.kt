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

package com.android.tools.metalava.model.value

import com.android.tools.metalava.model.AnnotationAttribute
import com.android.tools.metalava.model.ClassKind
import com.android.tools.metalava.model.ClassOrigin
import com.android.tools.metalava.model.Codebase
import com.android.tools.metalava.model.ItemDocumentation
import com.android.tools.metalava.model.PrimitiveTypeItem
import com.android.tools.metalava.model.SourceLanguage
import com.android.tools.metalava.model.TypeItem
import com.android.tools.metalava.model.TypeModifiers
import com.android.tools.metalava.model.TypeParameterList
import com.android.tools.metalava.model.VisibilityLevel
import com.android.tools.metalava.model.api.SelectedApi
import com.android.tools.metalava.model.createImmutableModifiers
import com.android.tools.metalava.model.item.DefaultCodebase
import com.android.tools.metalava.model.item.DefaultCodebaseAssembler
import com.android.tools.metalava.model.item.DefaultItemFactory
import com.android.tools.metalava.model.item.PackageInfo
import java.io.File
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test

class BaseCachingValueProviderTest {

    class ValueProviderCounter(valueUseSite: ValueUseSite, private val provider: () -> Value?) :
        BaseCachingValueProvider(valueUseSite) {
        var provideValueCallCount = 0

        override fun provideValue(): Value? {
            provideValueCallCount += 1
            return provider()
        }
    }

    @Test
    fun `Test only calls provideValue once when it returns null`() {
        val counter =
            ValueProviderCounter(
                // Use field as it allows null and this test needs to test that it can cache nulls.
                valueUseSite = ValueUseSite.FIELD,
            ) {
                null
            }
        assertEquals(0, counter.provideValueCallCount, "before")
        assertNull(counter.optionalValue)
        assertEquals(1, counter.provideValueCallCount, "after first call")
        assertNull(counter.optionalValue)
        assertEquals(1, counter.provideValueCallCount, "after second call")
    }

    @Test
    fun `Test only calls provideValue once when it returns non-null`() {
        val stringValue = Value.createLiteralValue(null, "string")
        val counter =
            ValueProviderCounter(
                // Use annotation as it does not allow nulls.
                valueUseSite = ValueUseSite.ANNOTATION,
            ) {
                stringValue
            }
        assertEquals(0, counter.provideValueCallCount, "before")
        assertSame(stringValue, counter.optionalValue)
        assertEquals(1, counter.provideValueCallCount, "after first call")
        assertSame(stringValue, counter.optionalValue)
        assertEquals(1, counter.provideValueCallCount, "after second call")
    }

    @Test
    fun `Test value fails when provideValue returns null`() {
        val counter =
            ValueProviderCounter(
                // Use field as it allows null and this test needs to test that provider can return
                // nulls, but they are inaccessible via `value` property.
                valueUseSite = ValueUseSite.FIELD,
            ) {
                null
            }
        val exception = assertThrows(IllegalStateException::class.java) { counter.value }

        assertEquals("No value provided", exception.message)
    }

    @Test
    fun `Test optionalValue fails when provideValue returns null when it is not allowed`() {
        val counter =
            ValueProviderCounter(
                // Use annotation as it does not allow nulls.
                valueUseSite = ValueUseSite.ANNOTATION,
            ) {
                null
            }
        val exception = assertThrows(IllegalStateException::class.java) { counter.value }

        assertEquals(
            "Provider returned `null` but nulls are not allowed on annotation values",
            exception.message
        )
    }

    @Test
    fun `Test safely publishes cached value across concurrent readers`() {
        val threadCount = 16
        val executor = Executors.newFixedThreadPool(threadCount)
        try {
            repeat(50) { iteration ->
                val callCount = AtomicInteger(0)
                val createdValue = AtomicReference<Value>()
                val provider =
                    object : BaseCachingValueProvider(ValueUseSite.ANNOTATION) {
                        override fun provideValue(): Value {
                            callCount.incrementAndGet()
                            val value = Value.createLiteralValue(null, "cached-$iteration")
                            createdValue.set(value)
                            return value
                        }
                    }

                val barrier = CyclicBarrier(threadCount)
                val futures =
                    (0 until threadCount).map {
                        executor.submit {
                            barrier.await(10, TimeUnit.SECONDS)
                            val value = provider.value
                            val optionalValue = provider.optionalValue
                            val expected = createdValue.get()
                            assertSame(expected, value)
                            assertSame(expected, optionalValue)
                            assertEquals(Value.createLiteralValue(null, "cached-$iteration"), value)
                        }
                    }
                for (future in futures) {
                    future.get(30, TimeUnit.SECONDS)
                }
                assertEquals(1, callCount.get())
            }
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun `Test safely caches null field value once across concurrent readers`() {
        val threadCount = 16
        val executor = Executors.newFixedThreadPool(threadCount)
        try {
            repeat(50) {
                val callCount = AtomicInteger(0)
                val provider =
                    object : BaseCachingValueProvider(ValueUseSite.FIELD) {
                        override fun provideValue(): Value? {
                            callCount.incrementAndGet()
                            return null
                        }
                    }

                val barrier = CyclicBarrier(threadCount)
                val futures =
                    (0 until threadCount).map {
                        executor.submit {
                            barrier.await(10, TimeUnit.SECONDS)
                            assertNull(provider.optionalValue)
                        }
                    }
                for (future in futures) {
                    future.get(30, TimeUnit.SECONDS)
                }
                assertEquals(1, callCount.get())
            }
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun `Test cached reads use unlocked fast path after initialization`() {
        val expected = Value.createLiteralValue(null, "fast-path")
        val valueProvider =
            ValueProviderCounter(valueUseSite = ValueUseSite.ANNOTATION) { expected }
        val nullProvider = ValueProviderCounter(valueUseSite = ValueUseSite.FIELD) { null }

        // Prime both caches before holding their monitors on the test thread.
        assertSame(expected, valueProvider.value)
        assertNull(nullProvider.optionalValue)

        val executor = Executors.newSingleThreadExecutor()
        try {
            // Holding the providers' intrinsic monitors verifies that post-initialization reads
            // hit the volatile fast path without acquiring `synchronized(this)`.
            synchronized(valueProvider) {
                val readValue = executor.submit<Value> { valueProvider.value }
                val readOptional = executor.submit<Value?> { valueProvider.optionalValue }
                assertSame(expected, readValue.get(10, TimeUnit.SECONDS))
                assertSame(expected, readOptional.get(10, TimeUnit.SECONDS))
            }
            synchronized(nullProvider) {
                val readNull = executor.submit<Value?> { nullProvider.optionalValue }
                assertNull(readNull.get(10, TimeUnit.SECONDS))
            }
            assertEquals(1, valueProvider.provideValueCallCount)
            assertEquals(1, nullProvider.provideValueCallCount)
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun `Test rawValueText and ValueProviderException cause across value providers and items`() {
        val rootCause = IllegalArgumentException("unparseable expression")
        var factoryCalls = 0
        val failingStringFactory =
            object : ImplementationValueToModelFactory<String> {
                override fun implementationValueToModelValue(
                    optionalTypeItem: TypeItem?,
                    implementationValue: String,
                    valueUseSite: ValueUseSite,
                ): Value {
                    factoryCalls++
                    throw ValueProviderException("Failed to parse $implementationValue", rootCause)
                }
            }

        // CachingValueProvider backed by String exposes rawValueText without invoking the factory.
        val stringCachingProvider =
            CachingValueProvider(
                factory = failingStringFactory,
                optionalTypeItem = null,
                implementationValue = "bad + 1",
                valueUseSite = ValueUseSite.FIELD,
            )
        assertEquals("bad + 1", stringCachingProvider.rawValueText)
        assertEquals(0, factoryCalls)
        val thrown =
            assertThrows(ValueProviderException::class.java) { stringCachingProvider.value }
        assertSame(rootCause, thrown.cause)
        assertEquals("bad + 1", stringCachingProvider.rawValueText)
        assertEquals(1, factoryCalls)

        // Default ValueProviderException cause is null.
        assertNull(ValueProviderException("no cause").cause)

        // Non-String CachingValueProvider and FixedValueProvider return null rawValueText.
        val intFactory =
            object : ImplementationValueToModelFactory<Int> {
                override fun implementationValueToModelValue(
                    optionalTypeItem: TypeItem?,
                    implementationValue: Int,
                    valueUseSite: ValueUseSite,
                ): Value = Value.createLiteralValue(null, implementationValue)
            }
        val nonTextProvider =
            CachingValueProvider(
                factory = intFactory,
                optionalTypeItem = null,
                implementationValue = 7,
                valueUseSite = ValueUseSite.FIELD,
            )
        assertNull(nonTextProvider.rawValueText)
        assertNull(Value.createLiteralValue(null, 42).provider().rawValueText)
        assertNull((null as Value?).provider().rawValueText)

        // Deferred-type provider and LazyAnnotationAttribute forward rawValueText;
        // DefaultAnnotationAttribute returns null.
        val deferredStringProvider =
            object :
                BaseCachingDeferredTypeValueProvider<String>(
                    factory = failingStringFactory,
                    implementationValue = "a + b",
                    valueUseSite = ValueUseSite.ANNOTATION,
                ) {
                override fun optionalTypeItem(): TypeItem? = null
            }
        val deferredIntProvider =
            object :
                BaseCachingDeferredTypeValueProvider<Int>(
                    factory = intFactory,
                    implementationValue = 9,
                    valueUseSite = ValueUseSite.ANNOTATION,
                ) {
                override fun optionalTypeItem(): TypeItem? = null
            }
        assertEquals("a + b", deferredStringProvider.rawValueText)
        assertNull(deferredIntProvider.rawValueText)

        val lazyAttr = AnnotationAttribute.createLazyAttribute("value", deferredStringProvider)
        assertEquals("a + b", lazyAttr.rawValueText)
        assertEquals(1, factoryCalls)
        val fixedAttr =
            AnnotationAttribute.createAttribute("value", Value.createLiteralValue(null, "fixed"))
        assertNull(fixedAttr.rawValueText)

        // DefaultFieldItem.rawConstantValueText and DefaultMethodItem.rawDefaultValueText forward
        // raw text from caching providers and return null for fixed or missing providers.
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
        val pkg = assembler.codebase.findOrCreatePackage("test.pkg")
        val cls =
            assembler.itemFactory.createClassItem(
                modifiers = createImmutableModifiers(VisibilityLevel.PUBLIC),
                documentationFactory = ItemDocumentation.NONE_FACTORY,
                classKind = ClassKind.ANNOTATION_TYPE,
                containingClass = null,
                containingPackage = pkg,
                qualifiedName = "test.pkg.Sample",
                typeParameterList = TypeParameterList.NONE,
                origin = ClassOrigin.COMMAND_LINE,
                superClassType = null,
                interfaceTypes = emptyList(),
            )
        val intType =
            TypeItem.createPrimitiveType(
                TypeModifiers.emptyNonNullModifiers,
                PrimitiveTypeItem.Primitive.INT,
            )

        val lazyField =
            assembler.itemFactory.createFieldItem(
                modifiers = createImmutableModifiers(VisibilityLevel.PUBLIC),
                documentationFactory = ItemDocumentation.NONE_FACTORY,
                name = "BROKEN_CONST",
                containingClass = cls,
                type = intType,
                isEnumConstant = false,
                constantValueProvider = stringCachingProvider,
            )
        val fixedField =
            assembler.itemFactory.createFieldItem(
                modifiers = createImmutableModifiers(VisibilityLevel.PUBLIC),
                documentationFactory = ItemDocumentation.NONE_FACTORY,
                name = "FIXED_CONST",
                containingClass = cls,
                type = intType,
                isEnumConstant = false,
                constantValueProvider = Value.createLiteralValue(null, 1).provider(),
            )
        val nullField =
            assembler.itemFactory.createFieldItem(
                modifiers = createImmutableModifiers(VisibilityLevel.PUBLIC),
                documentationFactory = ItemDocumentation.NONE_FACTORY,
                name = "NO_CONST",
                containingClass = cls,
                type = intType,
                isEnumConstant = false,
                constantValueProvider = null,
            )
        assertEquals("bad + 1", lazyField.rawConstantValueText)
        assertNull(fixedField.rawConstantValueText)
        assertNull(nullField.rawConstantValueText)

        val lazyMethod =
            assembler.itemFactory.createMethodItem(
                modifiers = createImmutableModifiers(VisibilityLevel.PUBLIC),
                documentationFactory = ItemDocumentation.NONE_FACTORY,
                name = "brokenDefault",
                containingClass = cls,
                typeParameterList = TypeParameterList.NONE,
                returnType = intType,
                parameterItemsFactory = { emptyList() },
                throwsTypes = emptyList(),
                defaultValueProvider = stringCachingProvider,
                isExtensionMethod = false,
            )
        val fixedMethod =
            assembler.itemFactory.createMethodItem(
                modifiers = createImmutableModifiers(VisibilityLevel.PUBLIC),
                documentationFactory = ItemDocumentation.NONE_FACTORY,
                name = "fixedDefault",
                containingClass = cls,
                typeParameterList = TypeParameterList.NONE,
                returnType = intType,
                parameterItemsFactory = { emptyList() },
                throwsTypes = emptyList(),
                defaultValueProvider = Value.createLiteralValue(null, 2).provider(),
                isExtensionMethod = false,
            )
        val nullMethod =
            assembler.itemFactory.createMethodItem(
                modifiers = createImmutableModifiers(VisibilityLevel.PUBLIC),
                documentationFactory = ItemDocumentation.NONE_FACTORY,
                name = "noDefault",
                containingClass = cls,
                typeParameterList = TypeParameterList.NONE,
                returnType = intType,
                parameterItemsFactory = { emptyList() },
                throwsTypes = emptyList(),
                defaultValueProvider = null,
                isExtensionMethod = false,
            )
        assertEquals("bad + 1", lazyMethod.rawDefaultValueText)
        assertNull(fixedMethod.rawDefaultValueText)
        assertNull(nullMethod.rawDefaultValueText)
        assertEquals(1, factoryCalls)
    }
}
