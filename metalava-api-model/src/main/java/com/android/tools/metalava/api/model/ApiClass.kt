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

/**
 * Read-only view of an API class, interface, enum, annotation, or record.
 *
 * Although this interface exposes no mutators, a single [ApiClass] instance (and its members,
 * types, and annotations) is **not** safe for concurrent multi-threaded reads due to internal lazy
 * initialization and caching. Confine each instance to a single thread at a time (or synchronize
 * externally), and use safe publication when transferring an instance between threads. Distinct
 * streamed [ApiClass] instances returned by
 * [com.android.tools.metalava.api.signature.SignatureReader] may be processed independently on
 * separate worker threads.
 */
interface ApiClass : ApiItem, ApiClassHeader, ApiTypeParameterOwner {
    override val packageName: String
        get() = containingPackage.qualifiedName

    /** Fully qualified name including package and enclosing classes (e.g. `"foo.Outer.Inner"`). */
    override val qualifiedName: String

    /** Unqualified simple name of this class (e.g. `"Inner"`). */
    val simpleName: String

    /** Package-relative name including any enclosing classes (e.g. `"Outer.Inner"`). */
    override val fullName: String

    /** Declaration kind of this type. */
    override val kind: ApiClassKind

    /** Declared or implicit superclass type, or `null` for `java.lang.Object` and interfaces. */
    val superClassType: ApiClassType?

    /** Resolved superclass declaration, or `null` if none exists or it cannot be resolved. */
    val superClass: ApiClass?

    /** Directly implemented or extended interface types. */
    val interfaceTypes: List<ApiClassType>

    /** Subclasses or subinterfaces permitted to extend or implement this sealed type. */
    val permitTypes: List<ApiClassType>

    /** Constructors declared on this class. */
    val constructors: List<ApiConstructor>

    /** Methods declared on this class. */
    val methods: List<ApiMethod>

    /** Fields and enum constants declared on this class. */
    val fields: List<ApiField>

    /** Kotlin properties declared on this class. */
    val properties: List<ApiProperty>

    /** Whether this class declares one or more generic type parameters. */
    // Kotlin forbids @get:JvmName on abstract interface properties.
    @get:Suppress("GetterSetterNames") val hasTypeParameters: Boolean

    /**
     * Whether this class is a Kotlin file facade (such as a `*Kt` class or synthetic
     * `$TopLevelDeclarations` container) holding top-level declarations rather than a regular
     * class. Note that text signature inputs only identify synthetic `$TopLevelDeclarations`
     * containers (not JVM `*Kt` facade classes).
     */
    val isFileFacade: Boolean

    override val containingPackage: ApiPackage

    /** Finds a field declared directly on this class by [fieldName], or returns `null`. */
    fun findField(fieldName: String): ApiField? = fields.firstOrNull { it.name == fieldName }
}
