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

import com.android.tools.metalava.model.ClassKind
import com.android.tools.metalava.model.ClassOrigin
import com.android.tools.metalava.model.Codebase
import com.android.tools.metalava.model.ItemDocumentation
import com.android.tools.metalava.model.PackageItem
import com.android.tools.metalava.model.SkeletonClassItem
import com.android.tools.metalava.model.SourceLanguage
import com.android.tools.metalava.model.TypeParameterList
import com.android.tools.metalava.model.VisibilityLevel
import com.android.tools.metalava.model.WellKnownTypes
import com.android.tools.metalava.model.api.SelectedApi
import com.android.tools.metalava.model.createImmutableModifiers
import java.io.File
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame
import kotlin.test.assertTrue
import org.junit.Test

/** Unit tests for [DefaultCodebase.replaceStubClass]. */
class DefaultCodebaseStubReplacementTest {

    /** Creates an isolated [DefaultCodebase] paired with its [DefaultItemFactory]. */
    private fun createTestCodebaseAndFactory(): Pair<DefaultCodebase, DefaultItemFactory> {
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
        return assembler.codebase to assembler.itemFactory
    }

    /** Creates a minimal public class in [pkg] with [qualifiedName] and [origin]. */
    private fun createClass(
        itemFactory: DefaultItemFactory,
        pkg: PackageItem,
        qualifiedName: String,
        origin: ClassOrigin = ClassOrigin.CLASS_PATH,
        containingClass: SkeletonClassItem? = null,
    ): SkeletonClassItem =
        itemFactory.createClassItem(
            modifiers = createImmutableModifiers(VisibilityLevel.PUBLIC),
            classKind = ClassKind.CLASS,
            containingClass = containingClass,
            containingPackage = pkg,
            qualifiedName = qualifiedName,
            typeParameterList = TypeParameterList.NONE,
            origin = origin,
            superClassType = null,
            interfaceTypes = emptyList(),
        )

    @Test
    fun `Test replaceStubClass rejects unregistered stub`() {
        val (codebase1, _) = createTestCodebaseAndFactory()
        val (codebase2, factory2) = createTestCodebaseAndFactory()
        val pkg2 = codebase2.findOrCreatePackage("test.pkg")
        val foreignStub = createClass(factory2, pkg2, "test.pkg.Foo")

        val exception =
            assertFailsWith<IllegalArgumentException> {
                codebase1.replaceStubClass(foreignStub) { foreignStub }
            }
        assertContains(exception.message.orEmpty(), "is not registered in this codebase")
    }

    @Test
    fun `Test replaceStubClass rejects non-CLASS_PATH class`() {
        val (codebase, itemFactory) = createTestCodebaseAndFactory()
        val pkg = codebase.findOrCreatePackage("test.pkg")
        val commandLineClass =
            createClass(itemFactory, pkg, "test.pkg.Foo", origin = ClassOrigin.COMMAND_LINE)

        val exception =
            assertFailsWith<IllegalArgumentException> {
                codebase.replaceStubClass(commandLineClass) { commandLineClass }
            }
        assertContains(exception.message.orEmpty(), "Cannot replace non-classpath class")
    }

    @Test
    fun `Test replaceStubClass rejects frozen stub`() {
        val (codebase, itemFactory) = createTestCodebaseAndFactory()
        val pkg = codebase.findOrCreatePackage("test.pkg")
        val stub = createClass(itemFactory, pkg, "test.pkg.Foo")
        stub.freeze()

        val exception =
            assertFailsWith<IllegalArgumentException> { codebase.replaceStubClass(stub) { stub } }
        assertContains(exception.message.orEmpty(), "Cannot replace frozen stub class")
    }

    @Test
    fun `Test replaceStubClass rejects stub with existing members`() {
        val (codebase, itemFactory) = createTestCodebaseAndFactory()
        val pkg = codebase.findOrCreatePackage("test.pkg")

        val stubWithCtor = createClass(itemFactory, pkg, "test.pkg.WithCtor")
        stubWithCtor.addConstructor(
            stubWithCtor.createImplicitDefaultConstructor(VisibilityLevel.PUBLIC)
        )
        assertContains(
            assertFailsWith<IllegalArgumentException> {
                    codebase.replaceStubClass(stubWithCtor) { stubWithCtor }
                }
                .message
                .orEmpty(),
            "already has members",
        )

        val stubWithMethod = createClass(itemFactory, pkg, "test.pkg.WithMethod")
        stubWithMethod.addMethod(
            itemFactory.createMethodItem(
                modifiers = createImmutableModifiers(VisibilityLevel.PUBLIC),
                documentationFactory = ItemDocumentation.NONE_FACTORY,
                name = "foo",
                containingClass = stubWithMethod,
                typeParameterList = TypeParameterList.NONE,
                returnType = WellKnownTypes.JAVA_LANG_OBJECT_NON_NULL_TYPE,
                parameterItemsFactory = { emptyList() },
                throwsTypes = emptyList(),
                defaultValueProvider = null,
                isExtensionMethod = false,
            )
        )
        assertContains(
            assertFailsWith<IllegalArgumentException> {
                    codebase.replaceStubClass(stubWithMethod) { stubWithMethod }
                }
                .message
                .orEmpty(),
            "already has members",
        )

        val stubWithField = createClass(itemFactory, pkg, "test.pkg.WithField")
        stubWithField.addField(
            itemFactory.createFieldItem(
                modifiers = createImmutableModifiers(VisibilityLevel.PUBLIC),
                documentationFactory = ItemDocumentation.NONE_FACTORY,
                name = "f",
                containingClass = stubWithField,
                type = WellKnownTypes.JAVA_LANG_OBJECT_NON_NULL_TYPE,
                isEnumConstant = false,
                constantValueProvider = null,
            )
        )
        assertContains(
            assertFailsWith<IllegalArgumentException> {
                    codebase.replaceStubClass(stubWithField) { stubWithField }
                }
                .message
                .orEmpty(),
            "already has members",
        )

        val stubWithProperty = createClass(itemFactory, pkg, "test.pkg.WithProperty")
        stubWithProperty.addProperty(
            itemFactory.createPropertyItem(
                modifiers = createImmutableModifiers(VisibilityLevel.PUBLIC),
                name = "p",
                containingClass = stubWithProperty,
                type = WellKnownTypes.JAVA_LANG_OBJECT_NON_NULL_TYPE,
                receiver = null,
                typeParameterList = TypeParameterList.NONE,
                setterVisibility = null,
                contextParameterFactory = { emptyList() },
            )
        )
        assertContains(
            assertFailsWith<IllegalArgumentException> {
                    codebase.replaceStubClass(stubWithProperty) { stubWithProperty }
                }
                .message
                .orEmpty(),
            "already has members",
        )
    }

    @Test
    fun `Test replaceStubClass rejects replacement with mismatched qualified name`() {
        val (codebase, itemFactory) = createTestCodebaseAndFactory()
        val pkg = codebase.findOrCreatePackage("test.pkg")
        val stub = createClass(itemFactory, pkg, "test.pkg.Foo")

        val exception =
            assertFailsWith<IllegalStateException> {
                codebase.replaceStubClass(stub) {
                    createClass(itemFactory, pkg, "test.pkg.Bar", origin = ClassOrigin.COMMAND_LINE)
                }
            }
        assertContains(exception.message.orEmpty(), "does not match stub class")
    }

    @Test
    fun `Test replaceStubClass rejects unregistered replacement`() {
        val (codebase, itemFactory) = createTestCodebaseAndFactory()
        val pkg = codebase.findOrCreatePackage("test.pkg")
        val stub = createClass(itemFactory, pkg, "test.pkg.Foo")

        val exception =
            assertFailsWith<IllegalStateException> { codebase.replaceStubClass(stub) { stub } }
        assertContains(exception.message.orEmpty(), "was not registered in this codebase")
    }

    @Test
    fun `Test replaceStubClass replaces top-level and nested stubs`() {
        val (codebase, itemFactory) = createTestCodebaseAndFactory()
        val pkg = codebase.findOrCreatePackage("test.pkg")
        val topStub = createClass(itemFactory, pkg, "test.pkg.Outer")
        val nestedStub =
            createClass(itemFactory, pkg, "test.pkg.Outer.Nested", containingClass = topStub)

        var createdTop: SkeletonClassItem? = null
        val replacedTop =
            codebase.replaceStubClass(topStub) {
                createClass(itemFactory, pkg, "test.pkg.Outer", origin = ClassOrigin.COMMAND_LINE)
                    .also { createdTop = it }
            }
        assertSame(createdTop, replacedTop)
        assertSame(replacedTop, codebase.findClassInCodebase("test.pkg.Outer"))
        assertEquals(listOf(replacedTop), pkg.topLevelClasses())

        var createdNested: SkeletonClassItem? = null
        val replacedNested =
            codebase.replaceStubClass(nestedStub) {
                createClass(
                        itemFactory,
                        pkg,
                        "test.pkg.Outer.Nested",
                        origin = ClassOrigin.COMMAND_LINE,
                        containingClass = replacedTop,
                    )
                    .also { createdNested = it }
            }
        assertSame(createdNested, replacedNested)
        assertSame(replacedNested, codebase.findClassInCodebase("test.pkg.Outer.Nested"))
        assertEquals(listOf(replacedNested), replacedTop.nestedClasses())
        assertSame(replacedTop, replacedNested.containingClass())
    }

    @Test
    fun `Test replaceStubClass preserves attachment for CLASS_PATH replacement`() {
        val (codebase, itemFactory) = createTestCodebaseAndFactory()
        val pkg = codebase.findOrCreatePackage("test.pkg")
        val topStub = createClass(itemFactory, pkg, "test.pkg.Outer")
        val cmdNested =
            createClass(
                itemFactory,
                pkg,
                "test.pkg.Outer.Nested",
                origin = ClassOrigin.COMMAND_LINE,
                containingClass = topStub,
            )
        assertEquals(listOf(topStub), pkg.topLevelClasses())

        val replacement =
            codebase.replaceStubClass(topStub) {
                createClass(itemFactory, pkg, "test.pkg.Outer", origin = ClassOrigin.CLASS_PATH)
            }
        assertSame(replacement, codebase.findClassInCodebase("test.pkg.Outer"))
        assertTrue((replacement as DefaultClassItem).addedToParent)
        assertEquals(listOf(replacement), pkg.topLevelClasses())
        assertEquals(listOf(cmdNested), replacement.nestedClasses())
        assertSame(replacement, cmdNested.containingClass())
    }

    @Test
    fun `Test replaceStubClass transfers multi-level nested classes`() {
        val (codebase, itemFactory) = createTestCodebaseAndFactory()
        val pkg = codebase.findOrCreatePackage("test.pkg")
        val stubOuter = createClass(itemFactory, pkg, "test.pkg.Outer")
        val middle =
            createClass(
                itemFactory,
                pkg,
                "test.pkg.Outer.Middle",
                origin = ClassOrigin.COMMAND_LINE,
                containingClass = stubOuter,
            )
        val inner =
            createClass(
                itemFactory,
                pkg,
                "test.pkg.Outer.Middle.Inner",
                origin = ClassOrigin.COMMAND_LINE,
                containingClass = middle,
            )

        val replacement =
            codebase.replaceStubClass(stubOuter) {
                createClass(itemFactory, pkg, "test.pkg.Outer", origin = ClassOrigin.COMMAND_LINE)
            }
        assertSame(replacement, codebase.findClassInCodebase("test.pkg.Outer"))
        assertTrue(stubOuter.nestedClasses().isEmpty())
        assertEquals(listOf(middle), replacement.nestedClasses())
        assertEquals(listOf(inner), middle.nestedClasses())
        assertSame(replacement, middle.containingClass())
        assertSame(middle, inner.containingClass())
        assertEquals("Outer.Middle", middle.fullName())
        assertEquals("Outer.Middle.Inner", inner.fullName())
    }

    @Test
    fun `Test replaceStubClass leaves stub intact when parent class is frozen`() {
        val (codebase, itemFactory) = createTestCodebaseAndFactory()
        val pkg = codebase.findOrCreatePackage("test.pkg")
        val parent =
            createClass(itemFactory, pkg, "test.pkg.Outer", origin = ClassOrigin.COMMAND_LINE)
        val nestedStub =
            createClass(itemFactory, pkg, "test.pkg.Outer.Nested", containingClass = parent)
        val leaf =
            createClass(
                itemFactory,
                pkg,
                "test.pkg.Outer.Nested.Leaf",
                origin = ClassOrigin.COMMAND_LINE,
                containingClass = nestedStub,
            )
        parent.freeze()

        var factoryCalled = false
        val exception =
            assertFailsWith<IllegalStateException> {
                codebase.replaceStubClass(nestedStub) {
                    factoryCalled = true
                    nestedStub
                }
            }
        assertContains(exception.message.orEmpty(), "Cannot modify frozen")
        assertTrue(!factoryCalled)
        assertTrue((nestedStub as DefaultClassItem).addedToParent)
        assertSame(nestedStub, codebase.findClassInCodebase("test.pkg.Outer.Nested"))
        assertEquals(listOf(nestedStub), parent.nestedClasses())
        assertSame(nestedStub, leaf.containingClass())
    }

    @Test
    fun `Test replaceStubClass rejects frozen nested descendant`() {
        val (codebase, itemFactory) = createTestCodebaseAndFactory()
        val pkg = codebase.findOrCreatePackage("test.pkg")
        val stubOuter = createClass(itemFactory, pkg, "test.pkg.Outer")
        val stubMiddle =
            createClass(itemFactory, pkg, "test.pkg.Outer.Middle", containingClass = stubOuter)
        val frozenInner =
            createClass(
                itemFactory,
                pkg,
                "test.pkg.Outer.Middle.Inner",
                origin = ClassOrigin.COMMAND_LINE,
                containingClass = stubMiddle,
            )
        frozenInner.freeze()

        var factoryCalled = false
        val exception =
            assertFailsWith<IllegalStateException> {
                codebase.replaceStubClass(stubOuter) {
                    factoryCalled = true
                    createClass(
                        itemFactory,
                        pkg,
                        "test.pkg.Outer",
                        origin = ClassOrigin.COMMAND_LINE,
                    )
                }
            }
        assertContains(exception.message.orEmpty(), "Cannot modify frozen")
        assertTrue(!factoryCalled)
        assertTrue((stubOuter as DefaultClassItem).addedToParent)
        assertSame(stubOuter, codebase.findClassInCodebase("test.pkg.Outer"))
        assertEquals(listOf(stubOuter), pkg.topLevelClasses())
        assertEquals(listOf(stubMiddle), stubOuter.nestedClasses())
        assertSame(stubOuter, stubMiddle.containingClass())
        assertEquals(listOf(frozenInner), stubMiddle.nestedClasses())
        assertSame(stubMiddle, frozenInner.containingClass())
    }

    @Test
    fun `Test replaceStubClass rejects frozen unattached nested descendant`() {
        val (codebase, itemFactory) = createTestCodebaseAndFactory()
        val pkg = codebase.findOrCreatePackage("test.pkg")
        val stubOuter = createClass(itemFactory, pkg, "test.pkg.Outer")
        val cmdNested =
            createClass(
                itemFactory,
                pkg,
                "test.pkg.Outer.CmdNested",
                origin = ClassOrigin.COMMAND_LINE,
                containingClass = stubOuter,
            )
        val frozenUnattached =
            createClass(
                itemFactory,
                pkg,
                "test.pkg.Outer.UnattachedNested",
                origin = ClassOrigin.CLASS_PATH,
                containingClass = stubOuter,
            )
        frozenUnattached.freeze()

        var factoryCalled = false
        val exception =
            assertFailsWith<IllegalStateException> {
                codebase.replaceStubClass(stubOuter) {
                    factoryCalled = true
                    createClass(
                        itemFactory,
                        pkg,
                        "test.pkg.Outer",
                        origin = ClassOrigin.COMMAND_LINE,
                    )
                }
            }
        assertContains(exception.message.orEmpty(), "Cannot modify frozen")
        assertTrue(!factoryCalled)
        assertSame(stubOuter, codebase.findClassInCodebase("test.pkg.Outer"))
        assertEquals(listOf(stubOuter), pkg.topLevelClasses())
        assertEquals(listOf(cmdNested), stubOuter.nestedClasses())
        assertSame(stubOuter, cmdNested.containingClass())
        assertSame(stubOuter, frozenUnattached.containingClass())
    }
}
