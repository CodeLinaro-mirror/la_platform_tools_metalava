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

/** `true` if [ApiModifiers.visibility] is [ApiVisibility.PUBLIC]. */
val ApiModifiers.isPublic: Boolean
    get() = visibility == ApiVisibility.PUBLIC

/** `true` if [ApiModifiers.visibility] is [ApiVisibility.PROTECTED]. */
val ApiModifiers.isProtected: Boolean
    get() = visibility == ApiVisibility.PROTECTED

/** `true` if [ApiModifiers.visibility] is [ApiVisibility.INTERNAL]. */
val ApiModifiers.isInternal: Boolean
    get() = visibility == ApiVisibility.INTERNAL

/** `true` if [ApiModifiers.visibility] is [ApiVisibility.PACKAGE_PRIVATE]. */
val ApiModifiers.isPackagePrivate: Boolean
    get() = visibility == ApiVisibility.PACKAGE_PRIVATE

/** `true` if [ApiModifiers.visibility] is [ApiVisibility.PRIVATE]. */
val ApiModifiers.isPrivate: Boolean
    get() = visibility == ApiVisibility.PRIVATE

/** `true` if [ApiModifier.STATIC] is present. */
val ApiModifiers.isStatic: Boolean
    get() = hasModifier(ApiModifier.STATIC)

/** `true` if [ApiModifier.ABSTRACT] is present. */
val ApiModifiers.isAbstract: Boolean
    get() = hasModifier(ApiModifier.ABSTRACT)

/** `true` if [ApiModifier.FINAL] is present. */
val ApiModifiers.isFinal: Boolean
    get() = hasModifier(ApiModifier.FINAL)

/** `true` if [ApiModifier.DEPRECATED] is present. */
val ApiModifiers.isDeprecated: Boolean
    get() = hasModifier(ApiModifier.DEPRECATED)

/** `true` if [ApiClass.kind] is [ApiClassKind.CLASS]. */
val ApiClass.isClass: Boolean
    get() = kind == ApiClassKind.CLASS

/** `true` if [ApiClass.kind] is [ApiClassKind.INTERFACE]. */
val ApiClass.isInterface: Boolean
    get() = kind == ApiClassKind.INTERFACE

/** `true` if [ApiClass.kind] is [ApiClassKind.ENUM]. */
val ApiClass.isEnum: Boolean
    get() = kind == ApiClassKind.ENUM

/** `true` if [ApiClass.kind] is [ApiClassKind.ANNOTATION_TYPE]. */
val ApiClass.isAnnotationType: Boolean
    get() = kind == ApiClassKind.ANNOTATION_TYPE

/** `true` if [ApiClass.kind] is [ApiClassKind.RECORD]. */
val ApiClass.isRecord: Boolean
    get() = kind == ApiClassKind.RECORD

/** `true` if [ApiClass.kind] is [ApiClassKind.TYPEALIAS]. */
val ApiClass.isTypeAlias: Boolean
    get() = kind == ApiClassKind.TYPEALIAS

/** `true` if this callable is an [ApiConstructor]. */
val ApiCallable.isConstructor: Boolean
    get() = this is ApiConstructor

/** Returns `true` if this type is the class type `java.lang.String`. */
fun ApiType.isString(): Boolean = this is ApiClassType && qualifiedName == "java.lang.String"
