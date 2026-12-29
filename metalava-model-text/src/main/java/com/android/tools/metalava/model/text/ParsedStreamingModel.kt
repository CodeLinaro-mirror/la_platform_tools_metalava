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

import com.android.tools.metalava.api.model.ApiAnnotation
import com.android.tools.metalava.api.model.ApiCallable
import com.android.tools.metalava.api.model.ApiClass
import com.android.tools.metalava.api.model.ApiClassHeader
import com.android.tools.metalava.api.model.ApiClassKind
import com.android.tools.metalava.api.model.ApiClassType
import com.android.tools.metalava.api.model.ApiConstructor
import com.android.tools.metalava.api.model.ApiField
import com.android.tools.metalava.api.model.ApiItem
import com.android.tools.metalava.api.model.ApiMethod
import com.android.tools.metalava.api.model.ApiModifiers
import com.android.tools.metalava.api.model.ApiNullability
import com.android.tools.metalava.api.model.ApiPackage
import com.android.tools.metalava.api.model.ApiParameter
import com.android.tools.metalava.api.model.ApiParameterKind
import com.android.tools.metalava.api.model.ApiProperty
import com.android.tools.metalava.api.model.ApiTargetLanguage
import com.android.tools.metalava.api.model.ApiType
import com.android.tools.metalava.api.model.ApiTypeAlias
import com.android.tools.metalava.api.model.ApiTypeParameter
import com.android.tools.metalava.api.model.ApiValue
import com.android.tools.metalava.api.reporter.ApiFileLocation
import com.android.tools.metalava.model.ClassItem
import com.android.tools.metalava.model.ClassKind
import com.android.tools.metalava.model.ClassTypeItem
import com.android.tools.metalava.model.JAVA_LANG_OBJECT
import com.android.tools.metalava.model.JAVA_LANG_STRING
import com.android.tools.metalava.model.MutableModifierList
import com.android.tools.metalava.model.PrimitiveTypeItem
import com.android.tools.metalava.model.TargetLanguage
import com.android.tools.metalava.model.TypeItem
import com.android.tools.metalava.model.TypeModifiers
import com.android.tools.metalava.model.VisibilityLevel
import com.android.tools.metalava.model.WellKnownTypes
import com.android.tools.metalava.model.createImmutableModifiers
import com.android.tools.metalava.model.toApiTargetLanguages
import com.android.tools.metalava.model.value.ValueParser
import com.android.tools.metalava.model.value.ValueUseSite
import com.android.tools.metalava.reporter.FileLocation

/**
 * Lightweight codebase-free [ApiPackage] reused across all classes emitted for the active package.
 *
 * [allClasses] and [allTypeAliases] are always empty because streaming does not retain parsed
 * declarations in memory.
 */
internal class ParsedPackageStub(
    override val qualifiedName: String,
    override val modifiers: ApiModifiers,
    override val fileLocation: FileLocation = FileLocation.UNKNOWN,
) : ApiPackage {
    override val allClasses: List<ApiClass> = emptyList()
    override val allTypeAliases: List<ApiTypeAlias> = emptyList()
    override val parent: ApiItem? = null
    override val containingClass: ApiClass? = null
    override val containingPackage: ApiPackage? = null
    override val itemDescription: String = "package ${qualifiedName.ifEmpty { "<root>" }}"
}

/**
 * Compact per-enclosing-class metadata retained only for the active package so nested classes can
 * inherit outer class type parameter scopes even when the outer class body was fast-skipped.
 */
internal class EnclosingClassInfo(
    /** Whether the enclosing class was declared `static`. */
    val isStatic: Boolean,

    /** Parsed type parameters declared on the enclosing class. */
    val typeParameters: List<ParsedTypeParameter>,

    /** Full [ErasedTypeScope] visible inside the enclosing class (including its own ancestors). */
    val typeScope: ErasedTypeScope,

    /**
     * Qualified source type string representing this enclosing class (including its own type
     * parameters and, when non-static, any enclosing class type parameters), used as the qualifier
     * prefix for non-static inner class constructor return types.
     */
    val selfTypeString: String,
)

/**
 * Parsed header metadata for a single class declaration, exposed as [ApiClassHeader] before its
 * body is parsed or skipped.
 */
internal class ParsedClassHeader(
    override val packageName: String,
    override val fullName: String,

    /** Internal Metalava [ClassKind] parsed from the declaration keyword. */
    val classKind: ClassKind,
    override val modifiers: MutableModifierList,

    /** Internal set of [TargetLanguage]s on which this class is visible. */
    val targetLanguages: Set<TargetLanguage>,

    /** Detached source location of the class keyword, used for merge and sort diagnostics. */
    override val fileLocation: FileLocation,

    /** Parsed type parameters declared directly on this class. */
    val typeParameters: List<ParsedTypeParameter>,

    /** Raw `extends` clause type string, or `null` if omitted. */
    val explicitSuperClassTypeString: String?,

    /** Raw `implements` (or interface `extends`) clause type strings. */
    val explicitInterfaceTypeStrings: List<String>,

    /** Raw `permits` clause type strings for sealed classes/interfaces. */
    val explicitPermitTypeStrings: List<String> = emptyList(),

    /** Whether this declaration carried the synthetic `@ForRemoval` marker. */
    override val isForRemoval: Boolean,

    /** Shared codebase-free [ApiPackage] stub for [packageName]. */
    val packageStub: ParsedPackageStub,

    /**
     * Optional qualified self type string including outer class type parameters for non-static
     * inner classes.
     */
    val selfTypeString: String? = null,
) : ApiClassHeader {
    override val qualifiedName: String =
        if (packageName.isEmpty()) fullName else "$packageName.$fullName"

    override val kind: ApiClassKind =
        requireNotNull(classKind.apiClassKind) {
            "ParsedClassHeader does not support $classKind ($qualifiedName)"
        }

    override val supportedTargetLanguages: Set<ApiTargetLanguage> =
        targetLanguages.toApiTargetLanguages()

    /** Returns a copy of this header with selectively updated metadata. */
    fun copy(
        modifiers: MutableModifierList = this.modifiers,
        explicitSuperClassTypeString: String? = this.explicitSuperClassTypeString,
        explicitInterfaceTypeStrings: List<String> = this.explicitInterfaceTypeStrings,
        explicitPermitTypeStrings: List<String> = this.explicitPermitTypeStrings,
        isForRemoval: Boolean = this.isForRemoval,
        packageStub: ParsedPackageStub = this.packageStub,
        selfTypeString: String? = this.selfTypeString,
    ): ParsedClassHeader =
        ParsedClassHeader(
            packageName = packageName,
            fullName = fullName,
            classKind = classKind,
            modifiers = modifiers,
            targetLanguages = targetLanguages,
            fileLocation = fileLocation,
            typeParameters = typeParameters,
            explicitSuperClassTypeString = explicitSuperClassTypeString,
            explicitInterfaceTypeStrings = explicitInterfaceTypeStrings,
            explicitPermitTypeStrings = explicitPermitTypeStrings,
            isForRemoval = isForRemoval,
            packageStub = packageStub,
            selfTypeString = selfTypeString,
        )
}

/**
 * Lightweight codebase-free [ApiClass] yielded directly by streaming signature parsing.
 *
 * Cross-class graph properties ([superClass] and [containingClass]) are always `null`; callers
 * inspect [superClassType], [packageName], and [fullName] instead.
 */
internal class ParsedClass(
    /** Parsed header metadata for this class. */
    val header: ParsedClassHeader,

    /**
     * Full [ErasedTypeScope] in effect inside this class body (enclosing + own type parameters).
     */
    val typeScope: ErasedTypeScope,
    constructors: List<ParsedConstructor>,
    methods: List<ParsedMethod>,
    fields: List<ParsedField>,
) : ApiClass {
    override val packageName: String
        get() = header.packageName

    override val fullName: String
        get() = header.fullName

    override val qualifiedName: String
        get() = header.qualifiedName

    override val simpleName: String = header.fullName.substringAfterLast('.')

    override val kind: ApiClassKind
        get() = header.kind

    override val modifiers: MutableModifierList
        get() = header.modifiers

    override val fileLocation: FileLocation
        get() = header.fileLocation

    override val supportedTargetLanguages: Set<ApiTargetLanguage>
        get() = header.supportedTargetLanguages

    override val isForRemoval: Boolean
        get() = header.isForRemoval

    override val hasTypeParameters: Boolean
        get() = header.typeParameters.isNotEmpty()

    override val isFileFacade: Boolean
        get() = header.fullName == ClassItem.TOP_LEVEL_DECLARATION_FACADE_NAME

    override val typeParameters: List<ApiTypeParameter> by
        lazy(LazyThreadSafetyMode.NONE) {
            header.typeParameters.map { ParsedStreamingTypeParameter(it, typeScope) }
        }

    override val containingPackage: ApiPackage
        get() = header.packageStub

    override val containingClass: ApiClass? = null

    override val parent: ApiItem
        get() = header.packageStub

    override val superClass: ApiClass? = null

    override val itemDescription: String = "class $qualifiedName"

    /** Shared [ApiClassType] representing this class, reused as [ParsedConstructor.returnType]. */
    internal val selfClassType: ApiClassType by
        lazy(LazyThreadSafetyMode.NONE) {
            val rawSelf =
                header.selfTypeString
                    ?: if (header.typeParameters.isEmpty()) {
                        qualifiedName
                    } else {
                        header.typeParameters.joinToString(
                            prefix = "$qualifiedName<",
                            postfix = ">",
                        ) {
                            it.name
                        }
                    }
            if (packageName.isEmpty()) {
                RootPackageClassType(rawSelf, qualifiedName, typeScope)
            } else {
                ParsedClassType(rawSelf, typeScope, explicitJvmDescriptor = "L$jvmInternalName;")
            }
        }

    override val superClassType: ApiClassType? by
        lazy(LazyThreadSafetyMode.NONE) {
            val explicit = header.explicitSuperClassTypeString
            when {
                explicit != null -> ParsedClassType(explicit, typeScope)
                header.classKind == ClassKind.CLASS && qualifiedName != JAVA_LANG_OBJECT ->
                    WellKnownTypes.JAVA_LANG_OBJECT_NON_NULL_TYPE
                header.classKind == ClassKind.ENUM -> {
                    var enumType: ClassTypeItem? = null
                    var prefix = packageName
                    for (segment in fullName.split('.')) {
                        val qName = if (prefix.isEmpty()) segment else "$prefix.$segment"
                        enumType =
                            TypeItem.createClassType(
                                modifiers = TypeModifiers.emptyPlatformModifiers,
                                qualifiedName = qName,
                                arguments = emptyList(),
                                outerClassType = enumType,
                            )
                        prefix = qName
                    }
                    WellKnownTypes.JAVA_LANG_ENUM_NON_NULL_TYPE.substitute(
                        arguments = listOf(enumType!!),
                    )
                }
                else ->
                    header.classKind.implicitSuperClassType(qualifiedName, containingClass = null)
            }
        }

    override val interfaceTypes: List<ApiClassType> by
        lazy(LazyThreadSafetyMode.NONE) {
            val implicit = header.classKind.implicitInterfaceType
            val explicit = header.explicitInterfaceTypeStrings
            if (implicit == null && explicit.isEmpty()) {
                emptyList()
            } else {
                buildList(explicit.size + if (implicit != null) 1 else 0) {
                    val seen = LinkedHashSet<String>()
                    if (implicit != null) {
                        add(implicit)
                        seen.add(implicit.qualifiedName)
                    }
                    for (raw in explicit) {
                        val parsed = ParsedClassType(raw, typeScope)
                        if (seen.add(parsed.qualifiedName)) {
                            add(parsed)
                        }
                    }
                }
            }
        }

    override val constructors: List<ParsedConstructor> = constructors
    override val methods: List<ParsedMethod> = methods
    override val fields: List<ParsedField> = fields
    override val properties: List<ApiProperty> = emptyList()
    override val permitTypes: List<ApiClassType> by
        lazy(LazyThreadSafetyMode.NONE) {
            header.explicitPermitTypeStrings
                .map { ParsedClassType(it, typeScope) }
                .sortedBy { it.qualifiedName }
        }

    init {
        for (ctor in constructors) {
            ctor.bindContainingClass(this)
        }
        for (method in methods) {
            method.bindContainingClass(this)
        }
        for (field in fields) {
            field.bindContainingClass(this)
        }
    }
}

/** Lightweight codebase-free [ApiParameter] owned by a [ParsedConstructor] or [ParsedMethod]. */
internal class ParsedStreamingParameter(
    override val name: String,
    override val type: ParsedSignatureType,
    override val modifiers: MutableModifierList,
    override val publicName: String? = null,
    override val hasDefaultValue: Boolean = false,
    override val parameterKind: ApiParameterKind = ApiParameterKind.VALUE,
) : ApiParameter {
    /** Callable that owns this parameter, populated once the callable is constructed. */
    private lateinit var owner: ApiCallable

    /** Binds this parameter's back-reference to its owning [callable]. */
    internal fun bindOwner(callable: ApiCallable) {
        check(!::owner.isInitialized) {
            "Already bound to $owner; call copyUnbound() before rebinding"
        }
        owner = callable
    }

    override val parent: ApiCallable
        get() = owner

    override val fileLocation: ApiFileLocation
        get() = owner.fileLocation

    override val containingClass: ApiClass
        get() = owner.containingClass

    override val containingPackage: ApiPackage
        get() = owner.containingClass.containingPackage

    override val owningProperty: ApiProperty? = null

    override val itemDescription: String
        get() = buildString {
            append("parameter ")
            append(name)
            append(" in ")
            append(owner.containingClass.qualifiedName)
            if (owner !is ApiConstructor) {
                append('.')
                append(owner.name)
            }
            append('(')
            owner.parameters.joinTo(this, separator = ", ") { param ->
                "${param.type.toSimpleTypeString()} ${param.name}"
            }
            append(')')
        }

    /** Creates an unbound copy safe to attach to a newly cloned merged callable. */
    fun copyUnbound(): ParsedStreamingParameter =
        ParsedStreamingParameter(
            name = name,
            type = type,
            modifiers = modifiers,
            publicName = publicName,
            hasDefaultValue = hasDefaultValue,
            parameterKind = parameterKind,
        )
}

/** Lightweight codebase-free [ApiTypeParameter] backed by a [ParsedTypeParameter]. */
internal class ParsedStreamingTypeParameter(
    private val parsed: ParsedTypeParameter,
    private val scope: ErasedTypeScope,
) : ApiTypeParameter {
    override val name: String
        get() = parsed.name

    override val modifiers: ApiModifiers = DEFAULT_MODIFIERS

    override val typeBounds: List<ApiType> by
        lazy(LazyThreadSafetyMode.NONE) {
            if (parsed.bounds.isEmpty()) {
                WellKnownTypes.defaultTypeParameterBounds(forKotlin = false)
            } else {
                parsed.bounds.map { ParsedSignatureType.create(it.type, scope) }
            }
        }

    override val isReified: Boolean
        get() = parsed.isReified

    private companion object {
        val DEFAULT_MODIFIERS: ApiModifiers = createImmutableModifiers(VisibilityLevel.PUBLIC)
    }
}

/** Lightweight codebase-free [ApiConstructor] owned by a [ParsedClass]. */
internal class ParsedConstructor(
    override val name: String,
    override val modifiers: MutableModifierList,

    /** Internal set of [TargetLanguage]s on which this constructor is visible. */
    val targetLanguages: Set<TargetLanguage>,

    /** Parsed type parameters declared directly on this constructor. */
    val parsedTypeParameters: List<ParsedTypeParameter>,

    /** Full [ErasedTypeScope] in effect inside this constructor signature. */
    val typeScope: ErasedTypeScope,
    override val parameters: List<ParsedStreamingParameter>,
    override val throwsTypes: List<ApiType>,

    /** Whether this constructor carried the synthetic `@ForRemoval` marker. */
    override val isForRemoval: Boolean,
    override val fileLocation: FileLocation = FileLocation.UNKNOWN,
) : ApiConstructor {
    /** Enclosing class that owns this constructor, bound when [ParsedClass] is constructed. */
    private lateinit var owner: ParsedClass

    init {
        for (parameter in parameters) {
            parameter.bindOwner(this)
        }
    }

    /** Binds this constructor's back-reference to its enclosing [cls]. */
    internal fun bindContainingClass(cls: ParsedClass) {
        check(!::owner.isInitialized) {
            "Already bound to $owner; call copyUnbound() before rebinding"
        }
        owner = cls
    }

    override val containingClass: ApiClass
        get() = owner

    override val supportedTargetLanguages: Set<ApiTargetLanguage> =
        targetLanguages.toApiTargetLanguages()

    override val containingPackage: ApiPackage
        get() = owner.containingPackage

    override val parent: ApiItem
        get() = owner

    override val returnType: ApiClassType
        get() = owner.selfClassType

    override val typeParameters: List<ApiTypeParameter> by
        lazy(LazyThreadSafetyMode.NONE) {
            parsedTypeParameters.map { ParsedStreamingTypeParameter(it, typeScope) }
        }

    override val itemDescription: String
        get() =
            "constructor ${owner.qualifiedName}(${parameters.joinToString(separator = ",") { it.type.toSimpleTypeString() }})"

    /** Creates an unbound copy so merging never mutates a previously yielded [ParsedClass]. */
    fun copyUnbound(): ParsedConstructor =
        ParsedConstructor(
            name = name,
            modifiers = modifiers,
            targetLanguages = targetLanguages,
            parsedTypeParameters = parsedTypeParameters,
            typeScope = typeScope,
            parameters = parameters.map { it.copyUnbound() },
            throwsTypes = throwsTypes,
            isForRemoval = isForRemoval,
            fileLocation = fileLocation,
        )
}

/** Lightweight codebase-free [ApiMethod] owned by a [ParsedClass]. */
internal class ParsedMethod(
    override val name: String,
    override val modifiers: MutableModifierList,

    /** Internal set of [TargetLanguage]s on which this method is visible. */
    val targetLanguages: Set<TargetLanguage>,

    /** Parsed type parameters declared directly on this method. */
    val parsedTypeParameters: List<ParsedTypeParameter>,

    /** Full [ErasedTypeScope] in effect inside this method signature. */
    val typeScope: ErasedTypeScope,
    override val returnType: ParsedSignatureType,
    override val parameters: List<ParsedStreamingParameter>,
    override val throwsTypes: List<ApiType>,

    /** Whether this method carried the synthetic `@ForRemoval` marker. */
    override val isForRemoval: Boolean,
    override val fileLocation: FileLocation = FileLocation.UNKNOWN,
) : ApiMethod {
    /** Enclosing class that owns this method, bound when [ParsedClass] is constructed. */
    private lateinit var owner: ParsedClass

    init {
        for (parameter in parameters) {
            parameter.bindOwner(this)
        }
    }

    /** Binds this method's back-reference to its enclosing [cls]. */
    internal fun bindContainingClass(cls: ParsedClass) {
        check(!::owner.isInitialized) {
            "Already bound to $owner; call copyUnbound() before rebinding"
        }
        owner = cls
    }

    override val containingClass: ApiClass
        get() = owner

    override val supportedTargetLanguages: Set<ApiTargetLanguage> =
        targetLanguages.toApiTargetLanguages()

    override val containingPackage: ApiPackage
        get() = owner.containingPackage

    override val parent: ApiItem
        get() = owner

    override val hasTypeParameters: Boolean
        get() = parsedTypeParameters.isNotEmpty()

    override val defaultValue: ApiValue? = null
    override val owningProperty: ApiProperty? = null

    override val typeParameters: List<ApiTypeParameter> by
        lazy(LazyThreadSafetyMode.NONE) {
            parsedTypeParameters.map { ParsedStreamingTypeParameter(it, typeScope) }
        }

    override val itemDescription: String
        get() =
            "method ${owner.qualifiedName}.$name(${parameters.joinToString(separator = ",") { it.type.toSimpleTypeString() }})"

    /** Creates an unbound copy so merging never mutates a previously yielded [ParsedClass]. */
    fun copyUnbound(): ParsedMethod =
        ParsedMethod(
            name = name,
            modifiers = modifiers,
            targetLanguages = targetLanguages,
            parsedTypeParameters = parsedTypeParameters,
            typeScope = typeScope,
            returnType = returnType,
            parameters = parameters.map { it.copyUnbound() },
            throwsTypes = throwsTypes,
            isForRemoval = isForRemoval,
            fileLocation = fileLocation,
        )
}

/** Lightweight codebase-free [ApiField] owned by a [ParsedClass], with lazy constant decoding. */
internal class ParsedField(
    override val name: String,
    override val modifiers: MutableModifierList,

    /** Internal set of [TargetLanguage]s on which this field is visible. */
    val targetLanguages: Set<TargetLanguage>,
    override val type: ParsedSignatureType,
    override val isEnumConstant: Boolean,

    /** Raw initializer expression text from the signature file, or `null` if absent. */
    val rawValueString: String?,

    /** Whether this field carried the synthetic `@ForRemoval` marker. */
    override val isForRemoval: Boolean,
    override val fileLocation: FileLocation = FileLocation.UNKNOWN,
) : ApiField {
    /** Enclosing class that owns this field, bound when [ParsedClass] is constructed. */
    private lateinit var owner: ParsedClass

    /** Binds this field's back-reference to its enclosing [cls]. */
    internal fun bindContainingClass(cls: ParsedClass) {
        check(!::owner.isInitialized) {
            "Already bound to $owner; call copyUnbound() before rebinding"
        }
        owner = cls
    }

    override val containingClass: ApiClass
        get() = owner

    override val supportedTargetLanguages: Set<ApiTargetLanguage> =
        targetLanguages.toApiTargetLanguages()

    override val containingPackage: ApiPackage
        get() = owner.containingPackage

    override val parent: ApiItem
        get() = owner

    override val itemDescription: String
        get() {
            val kind = if (isEnumConstant) "enum constant" else "field"
            return "$kind ${owner.qualifiedName}.$name"
        }

    override val owningProperty: ApiProperty? = null

    override val constantValue: ApiValue? by
        lazy(LazyThreadSafetyMode.NONE) {
            val valueText = rawValueString
            if (valueText == null || !modifiers.isStatic || !modifiers.isFinal) {
                null
            } else if (valueText == "null") {
                null
            } else {
                val typeHint = constantTypeHintFor(type.toErasedTypeString())
                if (typeHint != null) {
                    ValueParser.DEFAULT.providerFor(typeHint, valueText, ValueUseSite.FIELD)
                        .optionalValue
                } else {
                    null
                }
            }
        }

    /** Creates an unbound copy so merging never mutates a previously yielded [ParsedClass]. */
    fun copyUnbound(): ParsedField =
        ParsedField(
            name = name,
            modifiers = modifiers,
            targetLanguages = targetLanguages,
            type = type,
            isEnumConstant = isEnumConstant,
            rawValueString = rawValueString,
            isForRemoval = isForRemoval,
            fileLocation = fileLocation,
        )

    companion object {
        /** Non-null `java.lang.String` type hint used when parsing string field constants. */
        private val JAVA_LANG_STRING_TYPE: TypeItem =
            TypeItem.createClassType(
                modifiers = TypeModifiers.emptyNonNullModifiers,
                qualifiedName = JAVA_LANG_STRING,
                arguments = emptyList(),
                outerClassType = null,
            )

        /** Map from erased compile-time constant field type names to [ValueParser] type hints. */
        private val PRIMITIVE_TYPE_HINTS: Map<String, TypeItem> =
            mapOf(
                "boolean" to primitiveHint(PrimitiveTypeItem.Primitive.BOOLEAN),
                "byte" to primitiveHint(PrimitiveTypeItem.Primitive.BYTE),
                "char" to primitiveHint(PrimitiveTypeItem.Primitive.CHAR),
                "double" to primitiveHint(PrimitiveTypeItem.Primitive.DOUBLE),
                "float" to primitiveHint(PrimitiveTypeItem.Primitive.FLOAT),
                "int" to primitiveHint(PrimitiveTypeItem.Primitive.INT),
                "long" to primitiveHint(PrimitiveTypeItem.Primitive.LONG),
                "short" to primitiveHint(PrimitiveTypeItem.Primitive.SHORT),
                JAVA_LANG_STRING to JAVA_LANG_STRING_TYPE,
            )

        /** Creates a non-null primitive [TypeItem] hint for [kind]. */
        private fun primitiveHint(kind: PrimitiveTypeItem.Primitive): TypeItem =
            TypeItem.createPrimitiveType(TypeModifiers.emptyNonNullModifiers, kind)

        /**
         * Returns the [ValueParser] type hint for [erasedTypeName], or `null` for types that cannot
         * hold JLS 15.28 compile-time constant values.
         */
        private fun constantTypeHintFor(erasedTypeName: String): TypeItem? =
            PRIMITIVE_TYPE_HINTS[erasedTypeName]
    }
}

/**
 * [ApiClassType] for classes in the root (unnamed) package, avoiding [ParsedClassType]'s
 * `java.lang.` fallback for unqualified single-segment class names.
 */
private class RootPackageClassType(
    private val rawType: String,
    override val qualifiedName: String,
    private val typeScope: ErasedTypeScope,
) : ApiClassType {
    private val compact: String = rawType.replace(", ", ",")

    override val packageName: String = ""

    override val className: String = qualifiedName.substringAfterLast('.')

    override val outerClassType: ApiClassType? by
        lazy(LazyThreadSafetyMode.NONE) {
            val dotIndex = qualifiedName.lastIndexOf('.')
            if (dotIndex < 0) {
                null
            } else {
                val outerQualifiedName = qualifiedName.substring(0, dotIndex)
                val rawOuter = extractRawOuterPrefix(rawType) ?: outerQualifiedName
                RootPackageClassType(rawOuter, outerQualifiedName, typeScope)
            }
        }

    override val jvmDescriptor: String = "L${qualifiedName.replace('.', '$')};"

    override val nullability: ApiNullability = ApiNullability.UNDEFINED

    override val annotations: List<ApiAnnotation> = emptyList()

    override val arguments: List<ApiType> by
        lazy(LazyThreadSafetyMode.NONE) {
            ParsedSignatureType.parseInnermostTypeArguments(rawType, typeScope)
        }

    override fun toTypeString(): String = compact

    override fun toTypeString(spaceBetweenTypeArguments: Boolean): String =
        if (spaceBetweenTypeArguments) rawType else compact

    override fun toTypeString(
        spaceBetweenTypeArguments: Boolean,
        includeNullability: Boolean,
    ): String = toTypeString(spaceBetweenTypeArguments)

    override fun toErasedTypeString(): String = qualifiedName

    override fun toSimpleTypeString(): String = compact

    override fun toString(): String = compact
}

/**
 * Returns the substring of [rawType] before its last top-level `.` (outside `<...>`), or `null`
 * when [rawType] has no outer class qualifier.
 */
private fun extractRawOuterPrefix(rawType: String): String? {
    var depth = 0
    var lastDot = -1
    for (i in rawType.indices) {
        when (rawType[i]) {
            '<' -> depth++
            '>' -> if (depth > 0) depth--
            '.' -> if (depth == 0) lastDot = i
        }
    }
    return if (lastDot > 0) rawType.substring(0, lastDot).trimEnd() else null
}
