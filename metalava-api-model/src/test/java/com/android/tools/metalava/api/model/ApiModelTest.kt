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

import com.android.tools.metalava.api.reporter.ApiFileLocation
import com.google.common.truth.Truth.assertThat
import org.junit.Assert.assertThrows
import org.junit.Test

/** Unit tests for `:metalava-api-model` interfaces, constants, defaults, and extension helpers. */
class ApiModelTest {
    @Test
    fun `kotlin-reflect is not present on test runtime classpath`() {
        assertThrows(ClassNotFoundException::class.java) {
            Class.forName("kotlin.reflect.full.KClasses")
        }
    }

    @Test
    fun `ApiClassKind constants and extension properties match`() {
        val pkg = FakeApiPackage("test.pkg")
        val kinds =
            listOf(
                ApiClassKind.CLASS to "class",
                ApiClassKind.INTERFACE to "interface",
                ApiClassKind.ENUM to "enum",
                ApiClassKind.ANNOTATION_TYPE to "@interface",
                ApiClassKind.RECORD to "record",
            )
        for ((kind, expectedName) in kinds) {
            assertThat(kind.name).isEqualTo(expectedName)
            assertThat(kind.toString()).isEqualTo(expectedName)
            val cls = FakeApiClass("test.pkg.Sample", pkg, kind = kind)
            assertThat(cls.isClass).isEqualTo(kind == ApiClassKind.CLASS)
            assertThat(cls.isInterface).isEqualTo(kind == ApiClassKind.INTERFACE)
            assertThat(cls.isEnum).isEqualTo(kind == ApiClassKind.ENUM)
            assertThat(cls.isAnnotationType).isEqualTo(kind == ApiClassKind.ANNOTATION_TYPE)
            assertThat(cls.isRecord).isEqualTo(kind == ApiClassKind.RECORD)
        }
    }

    @Test
    fun `ApiNullability constants expose expected names`() {
        val expected =
            listOf(
                ApiNullability.NONNULL to "nonnull",
                ApiNullability.NULLABLE to "nullable",
                ApiNullability.PLATFORM to "platform",
                ApiNullability.UNDEFINED to "undefined",
            )
        for ((nullability, name) in expected) {
            assertThat(nullability.name).isEqualTo(name)
            assertThat(nullability.toString()).isEqualTo(name)
        }
    }

    @Test
    fun `ApiModifier Kotlin and sealed constants expose expected names`() {
        val expected =
            listOf(
                ApiModifier.SEALED to "sealed",
                ApiModifier.NON_SEALED to "non-sealed",
                ApiModifier.CONST to "const",
                ApiModifier.INFIX to "infix",
                ApiModifier.OPERATOR to "operator",
                ApiModifier.INLINE to "inline",
                ApiModifier.SUSPEND to "suspend",
                ApiModifier.VALUE to "value",
                ApiModifier.DATA to "data",
                ApiModifier.FUN to "fun",
                ApiModifier.COMPANION to "companion",
                ApiModifier.EXHAUSTIVE to "exhaustive",
                ApiModifier.EXPECT to "expect",
                ApiModifier.ACTUAL to "actual",
            )
        for ((modifier, name) in expected) {
            assertThat(modifier.name).isEqualTo(name)
            assertThat(modifier.toString()).isEqualTo(name)
        }
    }

    @Test
    fun `ApiModifiers visibility, modifiers, and extensions`() {
        val anno = FakeApiAnnotation("test.Anno")
        val pubStatic =
            FakeApiModifiers(
                visibility = ApiVisibility.PUBLIC,
                modifiers = setOf(ApiModifier.STATIC, ApiModifier.FINAL),
                annotations = listOf(anno),
            )
        assertThat(pubStatic.isPublic).isTrue()
        assertThat(pubStatic.isProtected).isFalse()
        assertThat(pubStatic.isInternal).isFalse()
        assertThat(pubStatic.isStatic).isTrue()
        assertThat(pubStatic.isFinal).isTrue()
        assertThat(pubStatic.isAbstract).isFalse()
        assertThat(pubStatic.hasModifier(ApiModifier.STATIC)).isTrue()
        assertThat(pubStatic.hasModifier(ApiModifier.ABSTRACT)).isFalse()
        assertThat(pubStatic.findAnnotation("test.Anno")).isSameInstanceAs(anno)
        assertThat(pubStatic.findAnnotation("test.Other")).isNull()

        val protectedAbstract =
            FakeApiModifiers(
                visibility = ApiVisibility.PROTECTED,
                modifiers = setOf(ApiModifier.ABSTRACT),
            )
        assertThat(protectedAbstract.isProtected).isTrue()
        assertThat(protectedAbstract.isAbstract).isTrue()

        val internalMods = FakeApiModifiers(visibility = ApiVisibility.INTERNAL)
        assertThat(internalMods.isInternal).isTrue()
        assertThat(internalMods.isPackagePrivate).isFalse()
        assertThat(internalMods.isPrivate).isFalse()

        val packagePrivateMods = FakeApiModifiers(visibility = ApiVisibility.PACKAGE_PRIVATE)
        assertThat(packagePrivateMods.isPackagePrivate).isTrue()
        assertThat(packagePrivateMods.isPublic).isFalse()
        assertThat(packagePrivateMods.isPrivate).isFalse()

        val privateMods = FakeApiModifiers(visibility = ApiVisibility.PRIVATE)
        assertThat(privateMods.isPrivate).isTrue()
        assertThat(privateMods.isPackagePrivate).isFalse()

        assertThat(ApiVisibility.PUBLIC.toString()).isEqualTo("public")
        assertThat(ApiVisibility.PROTECTED.toString()).isEqualTo("protected")
        assertThat(ApiVisibility.INTERNAL.toString()).isEqualTo("internal")
        assertThat(ApiVisibility.PACKAGE_PRIVATE.toString()).isEqualTo("package-private")
        assertThat(ApiVisibility.PRIVATE.toString()).isEqualTo("private")

        assertThat(ApiModifier.STATIC.toString()).isEqualTo("static")
        assertThat(ApiModifier.ABSTRACT.toString()).isEqualTo("abstract")
        assertThat(ApiModifier.FINAL.toString()).isEqualTo("final")
    }

    @Test
    fun `ApiClass findField and ApiCallable isConstructor`() {
        val pkg = FakeApiPackage("test.pkg")
        val cls = FakeApiClass("test.pkg.Foo", pkg)
        val field = FakeApiField("COUNT", cls, FakeApiType("int"))
        cls.fieldList.add(field)

        assertThat(cls.findField("COUNT")).isSameInstanceAs(field)
        assertThat(cls.findField("MISSING")).isNull()

        val method: ApiCallable = FakeApiMethod("doWork", cls, FakeApiType("void"))
        val ctor: ApiCallable = FakeApiConstructor(cls, FakeApiClassType("test.pkg.Foo"))
        assertThat(method.isConstructor).isFalse()
        assertThat(ctor.isConstructor).isTrue()
    }

    @Test
    fun `ApiAnnotation explicit vs default attribute lookup`() {
        val explicitVal = FakeApiLiteralValue("explicit")
        val defaultVal = FakeApiLiteralValue(42)
        val anno =
            FakeApiAnnotation(
                qualifiedName = "test.MyAnno",
                explicitAttributes = mapOf("name" to explicitVal),
                defaultAttributes =
                    mapOf("name" to FakeApiLiteralValue("default"), "count" to defaultVal),
            )

        assertThat(anno.explicitAttributeValue("name")).isSameInstanceAs(explicitVal)
        assertThat(anno.explicitAttributeValue("count")).isNull()
        assertThat(anno.attributeValue("name")).isSameInstanceAs(explicitVal)
        assertThat(anno.attributeValue("count")).isSameInstanceAs(defaultVal)
        assertThat(anno.attributeValue("missing")).isNull()
    }

    @Test
    fun `ApiValue defaults and typed accessors`() {
        val strVal = FakeApiLiteralValue("hello")
        assertThat(strVal.asLiteralValue()).isSameInstanceAs(strVal)
        assertThat(strVal.asFlatList()).containsExactly(strVal)
        assertThat(strVal.asString()).isEqualTo("hello")
        assertThat(strVal.asInt()).isNull()
        assertThat(strVal.asLong()).isNull()
        assertThat(strVal.asBoolean()).isNull()

        val intVal = FakeApiLiteralValue(7)
        assertThat(intVal.asInt()).isEqualTo(7)
        assertThat(intVal.asLong()).isNull()
        assertThat(intVal.asString()).isNull()

        val longVal = FakeApiLiteralValue(9L)
        assertThat(longVal.asLong()).isEqualTo(9L)
        assertThat(longVal.asInt()).isNull()

        val boolVal = FakeApiLiteralValue(true)
        assertThat(boolVal.asBoolean()).isTrue()
        assertThat(boolVal.asString()).isNull()

        val arrayVal = FakeApiArrayValue(listOf(strVal, intVal))
        assertThat(arrayVal.asLiteralValue()).isNull()
        assertThat(arrayVal.asFlatList()).containsExactly(strVal, intVal).inOrder()
        assertThat(arrayVal.asString()).isNull()

        val fieldRef = FakeApiFieldReferenceValue("test.A", "CONST", null)
        assertThat(fieldRef.asLiteralValue()).isNull()
        assertThat(fieldRef.asFlatList()).containsExactly(fieldRef)
        assertThat(fieldRef.resolve()).isNull()
    }

    @Test
    fun `ApiType string methods and isString`() {
        val stringType = FakeApiClassType("java.lang.String")
        assertThat(stringType.toTypeString()).isEqualTo("java.lang.String")
        assertThat(stringType.toErasedTypeString()).isEqualTo("java.lang.String")
        assertThat(stringType.toSimpleTypeString()).isEqualTo("String")
        assertThat(stringType.isString()).isTrue()
        assertThat(FakeApiClassType("test.pkg.Mode").toSimpleTypeString())
            .isEqualTo("test.pkg.Mode")
        assertThat(FakeApiClassType("java.lang.Integer").isString()).isFalse()
        assertThat(FakeApiArrayType(stringType, isVarargs = false).isString()).isFalse()
        // Non-class types whose erased form is java.lang.String must not match isString.
        assertThat(FakeApiType("T", erasedTypeString = "java.lang.String").isString()).isFalse()
        assertThat(FakeApiWildcardType(extendsBound = stringType).isString()).isFalse()
    }

    @Test
    fun `ApiItem and ApiClassHeader expose fileLocation`() {
        val pkgLocation = FakeApiFileLocation("Sample.java", line = 1, characterPosition = 1)
        val classLocation = FakeApiFileLocation("Sample.java", line = 3, characterPosition = 1)
        val fieldLocation = FakeApiFileLocation("Sample.java", line = 4, characterPosition = 5)
        val pkg = FakeApiPackage("test.pkg", fileLocation = pkgLocation)
        val cls = FakeApiClass("test.pkg.Sample", pkg, fileLocation = classLocation)
        val field = FakeApiField("COUNT", cls, FakeApiType("int"), fileLocation = fieldLocation)

        val header: ApiClassHeader = cls
        val item: ApiItem = field
        assertThat(pkg.fileLocation).isSameInstanceAs(pkgLocation)
        assertThat(header.fileLocation).isSameInstanceAs(classLocation)
        assertThat(cls.fileLocation).isSameInstanceAs(classLocation)
        assertThat(item.fileLocation).isSameInstanceAs(fieldLocation)
        assertThat(item.fileLocation.filename).isEqualTo("Sample.java")
        assertThat(item.fileLocation.line).isEqualTo(4)
        assertThat(item.fileLocation.characterPosition).isEqualTo(5)
    }
}

internal class FakeApiFileLocation(
    override val filename: String? = null,
    override val line: Int = 0,
    override val characterPosition: Int = 0,
) : ApiFileLocation {
    companion object {
        val UNKNOWN = FakeApiFileLocation()
    }
}

internal class FakeApiModifiers(
    override val visibility: ApiVisibility = ApiVisibility.PUBLIC,
    override val modifiers: Set<ApiModifier> = emptySet(),
    override val annotations: List<ApiAnnotation> = emptyList(),
) : ApiModifiers {
    override fun findAnnotation(qualifiedName: String): ApiAnnotation? =
        annotations.firstOrNull { it.qualifiedName == qualifiedName }
}

internal class FakeApiAnnotation(
    override val qualifiedName: String,
    override val explicitAttributes: Map<String, ApiValue> = emptyMap(),
    private val defaultAttributes: Map<String, ApiValue> = emptyMap(),
) : ApiAnnotation {
    override fun attributeValue(name: String): ApiValue? =
        explicitAttributes[name] ?: defaultAttributes[name]
}

internal class FakeApiPackage
@JvmOverloads
constructor(
    override val qualifiedName: String,
    override val modifiers: ApiModifiers = FakeApiModifiers(),
    override val fileLocation: ApiFileLocation = FakeApiFileLocation.UNKNOWN,
) : ApiPackage {
    val classes = mutableListOf<ApiClass>()
    val typeAliases = mutableListOf<ApiTypeAlias>()
    override val allClasses: List<ApiClass>
        get() = classes

    override val allTypeAliases: List<ApiTypeAlias>
        get() = typeAliases

    override val parent: ApiItem? = null
    override val containingClass: ApiClass? = null
    override val containingPackage: ApiPackage? = null
    override val itemDescription: String = "package $qualifiedName"
}

internal class FakeApiTypeAlias
@JvmOverloads
constructor(
    override val qualifiedName: String,
    override val containingPackage: ApiPackage,
    override val aliasedType: ApiType,
    override val modifiers: ApiModifiers = FakeApiModifiers(),
    override val containingClass: ApiClass? = null,
    override val hasTypeParameters: Boolean = false,
    override val supportedTargetLanguages: Set<ApiTargetLanguage> = setOf(ApiTargetLanguage.KOTLIN),
    override val fileLocation: ApiFileLocation = FakeApiFileLocation.UNKNOWN,
    override val isForRemoval: Boolean = false,
) : ApiTypeAlias {
    override val simpleName: String = qualifiedName.substringAfterLast('.')
    override val fullName: String =
        qualifiedName.removePrefix("${containingPackage.qualifiedName}.")
    override val parent: ApiItem = containingClass ?: containingPackage
    override val itemDescription: String = "typealias $qualifiedName"
    override val typeParameters: List<ApiTypeParameter> = emptyList()
}

internal class FakeApiClass
@JvmOverloads
constructor(
    override val qualifiedName: String,
    override val containingPackage: ApiPackage,
    override val kind: ApiClassKind = ApiClassKind.CLASS,
    override val modifiers: ApiModifiers = FakeApiModifiers(),
    override val containingClass: ApiClass? = null,
    override val superClassType: ApiClassType? = null,
    override val superClass: ApiClass? = null,
    override val interfaceTypes: List<ApiClassType> = emptyList(),
    override val hasTypeParameters: Boolean = false,
    override val fileLocation: ApiFileLocation = FakeApiFileLocation.UNKNOWN,
    override val isForRemoval: Boolean = false,
    override val isFileFacade: Boolean = false,
) : ApiClass {
    override val supportedTargetLanguages: Set<ApiTargetLanguage> =
        setOf(ApiTargetLanguage.KOTLIN, ApiTargetLanguage.JAVA, ApiTargetLanguage.BYTECODE)
    val constructorList = mutableListOf<ApiConstructor>()
    val methodList = mutableListOf<ApiMethod>()
    val fieldList = mutableListOf<ApiField>()
    val propertyList = mutableListOf<ApiProperty>()

    override val simpleName: String = qualifiedName.substringAfterLast('.')
    override val fullName: String =
        if (containingPackage.qualifiedName.isEmpty()) qualifiedName
        else qualifiedName.removePrefix("${containingPackage.qualifiedName}.")
    override val constructors: List<ApiConstructor>
        get() = constructorList

    override val methods: List<ApiMethod>
        get() = methodList

    override val fields: List<ApiField>
        get() = fieldList

    override val properties: List<ApiProperty>
        get() = propertyList

    override val parent: ApiItem = containingClass ?: containingPackage
    override val itemDescription: String = "$kind $qualifiedName"
    override val typeParameters: List<ApiTypeParameter> = emptyList()
    override val permitTypes: List<ApiClassType> = emptyList()
}

internal class FakeApiProperty
@JvmOverloads
constructor(
    override val name: String,
    override val containingClass: ApiClass,
    override val type: ApiType,
    override val getter: ApiMethod? = null,
    override val setter: ApiMethod? = null,
    override val backingField: ApiField? = null,
    override val constructorParameter: ApiParameter? = null,
    override val receiver: ApiType? = null,
    override val contextParameters: List<ApiParameter> = emptyList(),
    override val propertySetterVisibility: ApiVisibility? = null,
    override val modifiers: ApiModifiers = FakeApiModifiers(),
    override val fileLocation: ApiFileLocation = FakeApiFileLocation.UNKNOWN,
    override val isForRemoval: Boolean = false,
) : ApiProperty {
    override val parent: ApiItem = containingClass
    override val containingPackage: ApiPackage = containingClass.containingPackage
    override val supportedTargetLanguages: Set<ApiTargetLanguage> = setOf(ApiTargetLanguage.KOTLIN)
    override val itemDescription: String = "property ${containingClass.qualifiedName}.$name"
    override val typeParameters: List<ApiTypeParameter> = emptyList()
}

internal class FakeApiField
@JvmOverloads
constructor(
    override val name: String,
    override val containingClass: ApiClass,
    override val type: ApiType,
    override val constantValue: ApiValue? = null,
    override val isEnumConstant: Boolean = false,
    override val modifiers: ApiModifiers = FakeApiModifiers(),
    override val fileLocation: ApiFileLocation = FakeApiFileLocation.UNKNOWN,
    override val isForRemoval: Boolean = false,
) : ApiField {
    override val parent: ApiItem = containingClass
    override val containingPackage: ApiPackage = containingClass.containingPackage
    override val supportedTargetLanguages: Set<ApiTargetLanguage> =
        setOf(ApiTargetLanguage.KOTLIN, ApiTargetLanguage.JAVA, ApiTargetLanguage.BYTECODE)
    override val itemDescription: String = "field ${containingClass.qualifiedName}.$name"
    override var owningProperty: ApiProperty? = null
}

internal class FakeApiMethod
@JvmOverloads
constructor(
    override val name: String,
    override val containingClass: ApiClass,
    override val returnType: ApiType,
    override val parameters: List<ApiParameter> = emptyList(),
    override val throwsTypes: List<ApiType> = emptyList(),
    override val hasTypeParameters: Boolean = false,
    override val modifiers: ApiModifiers = FakeApiModifiers(),
    override val fileLocation: ApiFileLocation = FakeApiFileLocation.UNKNOWN,
    override val isForRemoval: Boolean = false,
) : ApiMethod {
    override val parent: ApiItem = containingClass
    override val containingPackage: ApiPackage = containingClass.containingPackage
    override val supportedTargetLanguages: Set<ApiTargetLanguage> =
        setOf(ApiTargetLanguage.KOTLIN, ApiTargetLanguage.JAVA, ApiTargetLanguage.BYTECODE)
    override val itemDescription: String = "method ${containingClass.qualifiedName}.$name()"
    override val typeParameters: List<ApiTypeParameter> = emptyList()
    override val defaultValue: ApiValue? = null
    override var owningProperty: ApiProperty? = null
}

internal class FakeApiConstructor
@JvmOverloads
constructor(
    override val containingClass: ApiClass,
    override val returnType: ApiClassType,
    override val parameters: List<ApiParameter> = emptyList(),
    override val throwsTypes: List<ApiType> = emptyList(),
    override val modifiers: ApiModifiers = FakeApiModifiers(),
    override val fileLocation: ApiFileLocation = FakeApiFileLocation.UNKNOWN,
    override val isForRemoval: Boolean = false,
) : ApiConstructor {
    override val name: String = containingClass.simpleName
    override val parent: ApiItem = containingClass
    override val containingPackage: ApiPackage = containingClass.containingPackage
    override val supportedTargetLanguages: Set<ApiTargetLanguage> =
        setOf(ApiTargetLanguage.KOTLIN, ApiTargetLanguage.JAVA, ApiTargetLanguage.BYTECODE)
    override val itemDescription: String = "constructor ${containingClass.qualifiedName}()"
    override val typeParameters: List<ApiTypeParameter> = emptyList()
}

internal class FakeApiParameter
@JvmOverloads
constructor(
    override val name: String,
    override val type: ApiType,
    override val parent: ApiCallable,
    override val modifiers: ApiModifiers = FakeApiModifiers(),
    override val fileLocation: ApiFileLocation = FakeApiFileLocation.UNKNOWN,
    override val publicName: String? = null,
    override val hasDefaultValue: Boolean = false,
    override val parameterKind: ApiParameterKind = ApiParameterKind.VALUE,
) : ApiParameter {
    override val containingClass: ApiClass = parent.containingClass
    override val containingPackage: ApiPackage = parent.containingClass.containingPackage
    override val itemDescription: String = "parameter $name"
    override var owningProperty: ApiProperty? = null
}

internal open class FakeApiType(
    private val typeString: String,
    private val erasedTypeString: String = typeString,
    private val simpleTypeString: String = typeString.removePrefix("java.lang."),
    override val nullability: ApiNullability = ApiNullability.UNDEFINED,
    override val annotations: List<ApiAnnotation> = emptyList(),
    override val jvmDescriptor: String = "L${erasedTypeString.replace('.', '/')};",
) : ApiType {
    override fun toTypeString(): String = typeString

    override fun toTypeString(spaceBetweenTypeArguments: Boolean): String =
        if (spaceBetweenTypeArguments) typeString.replace(",", ", ") else typeString

    override fun toTypeString(
        spaceBetweenTypeArguments: Boolean,
        includeNullability: Boolean,
    ): String {
        val base = toTypeString(spaceBetweenTypeArguments)
        if (!includeNullability) return base
        return when (nullability) {
            ApiNullability.NULLABLE -> "$base?"
            ApiNullability.PLATFORM -> "$base!"
            else -> base
        }
    }

    override fun toErasedTypeString(): String = erasedTypeString

    override fun toSimpleTypeString(): String = simpleTypeString
}

internal class FakeApiClassType
@JvmOverloads
constructor(
    override val qualifiedName: String,
    override val arguments: List<ApiType> = emptyList(),
    override val outerClassType: ApiClassType? = null,
) :
    FakeApiType(
        typeString =
            if (arguments.isEmpty()) qualifiedName
            else "$qualifiedName<${arguments.joinToString(",") { it.toTypeString() }}>",
        erasedTypeString = qualifiedName,
        simpleTypeString =
            if (arguments.isEmpty()) qualifiedName.removePrefix("java.lang.")
            else
                "${qualifiedName.removePrefix("java.lang.")}<${arguments.joinToString(",") { it.toSimpleTypeString() }}>",
    ),
    ApiClassType {
    override val className: String = qualifiedName.substringAfterLast('.')
}

internal class FakeApiArrayType(
    override val componentType: ApiType,
    override val isVarargs: Boolean,
) :
    FakeApiType(
        typeString = componentType.toTypeString() + if (isVarargs) "..." else "[]",
        erasedTypeString = componentType.toErasedTypeString() + "[]",
        simpleTypeString = componentType.toSimpleTypeString() + if (isVarargs) "..." else "[]",
    ),
    ApiArrayType

internal class FakeApiWildcardType(
    override val extendsBound: ApiType? = null,
    override val superBound: ApiType? = null,
) :
    FakeApiType(
        typeString =
            when {
                extendsBound != null -> "? extends ${extendsBound.toTypeString()}"
                superBound != null -> "? super ${superBound.toTypeString()}"
                else -> "?"
            }
    ),
    ApiWildcardType

internal class FakeApiLiteralValue(
    override val underlyingValue: Any,
) : ApiLiteralValue {
    override fun toValueString(): String =
        when (underlyingValue) {
            is String -> "\"$underlyingValue\""
            is Char -> "'$underlyingValue'"
            else -> underlyingValue.toString()
        }
}

internal class FakeApiFieldReferenceValue(
    override val qualifiedClassName: String,
    override val fieldName: String,
    private val resolvedField: ApiField?,
) : ApiFieldReferenceValue {
    override fun toValueString(): String = "$qualifiedClassName.$fieldName"

    override fun resolve(): ApiField? = resolvedField
}

internal class FakeApiClassObjectValue(
    override val type: ApiType,
) : ApiClassObjectValue {
    override fun toValueString(): String = "${type.toTypeString()}.class"
}

internal class FakeApiAnnotationValue(
    override val annotation: ApiAnnotation,
) : ApiAnnotationValue {
    override fun toValueString(): String = "@${annotation.qualifiedName}"
}

internal class FakeApiArrayValue(
    override val elements: List<ApiValue>,
) : ApiArrayValue {
    override fun toValueString(): String =
        elements.joinToString(", ", prefix = "{", postfix = "}") { it.toValueString() }
}
