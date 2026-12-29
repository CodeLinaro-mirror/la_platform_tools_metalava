/*
 * Copyright (C) 2017 The Android Open Source Project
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

package com.android.tools.metalava

import com.android.tools.metalava.model.ClassItem
import com.android.tools.metalava.model.ClassKind
import com.android.tools.metalava.model.ClassOrigin
import com.android.tools.metalava.model.Codebase
import com.android.tools.metalava.model.ConstructorItem
import com.android.tools.metalava.model.DelegatedVisitor
import com.android.tools.metalava.model.FieldItem
import com.android.tools.metalava.model.JAVA_ENUM_VALUES
import com.android.tools.metalava.model.JAVA_ENUM_VALUE_OF
import com.android.tools.metalava.model.JAVA_LANG_STRING
import com.android.tools.metalava.model.MethodItem
import com.android.tools.metalava.model.SourceLanguage
import com.android.tools.metalava.model.TypeItem
import com.android.tools.metalava.model.TypeStringConfiguration
import com.android.tools.metalava.model.VisibilityLevel
import java.io.PrintWriter
import java.util.TreeMap

/**
 * A [DelegatedVisitor] that generates ProGuard keep rules for the visited API.
 *
 * Keep rules are buffered per class and flushed in deterministic sorted order in
 * [afterVisitCodebase] so that synthetic enum methods and members inherited from hidden
 * superclasses are merged, deduplicated, and ordered consistently under their declaring classes.
 * Visited API classes emit `-keep class`, while hidden declaring classes that only hold routed
 * inherited members emit `-keepclassmembers,includedescriptorclasses class` so their class names
 * can still be obfuscated unless referenced in a kept member's erased JVM descriptor.
 */
class ProguardWriter(
    private val writer: PrintWriter,
    private val config: Config = Config.FORMAT_1,
) : DelegatedVisitor {
    /** Configuration controlling ProGuard keep-rule generation behavior. */
    data class Config(
        /**
         * Whether to emit synthetic `valueOf`, `values`, and (when [ClassItem.sourceLanguage] is
         * [SourceLanguage.KOTLIN]) `getEntries` methods on enums.
         */
        val emitSyntheticEnumMethods: Boolean = false,

        /**
         * Whether to route members inherited from hidden superclasses or interfaces to their
         * declaring class with unsubstituted erased signatures (and omit `CLASS_PATH` inherited
         * members), emitting `-keepclassmembers,includedescriptorclasses class` for hidden
         * declaring classes so their class names can still be obfuscated unless referenced in a
         * kept member's erased JVM descriptor.
         */
        val routeInheritedHiddenMembers: Boolean = false,

        /**
         * Whether to prepend the immediate enclosing class parameter on constructors of non-static
         * inner classes.
         */
        val includeInnerClassOuterConstructorParam: Boolean = false,

        /**
         * Whether to restrict emitted rules to JVM bytecode targets, skip `typealias`, and map
         * Kotlin `internal` visibility to `public`.
         *
         * Callers are expected to pair this flag with
         * `ApiFilters.forTargetLanguages(TargetLanguageSet.BYTECODE_ONLY)` (as [Driver] does) to
         * exclude `KOTLIN_ONLY` items.
         */
        val filterToBytecodeTargetLanguage: Boolean = false,

        /** Whether to omit non-descriptor modifiers (`synchronized`, `transient`, `volatile`). */
        val omitNonDescriptorModifiers: Boolean = false,
    ) {
        companion object {
            /** Legacy ProGuard keep-file behavior (format `1`). */
            val FORMAT_1 = Config()

            /** Bytecode-accurate ProGuard keep-file behavior (format `2`). */
            val FORMAT_2 =
                Config(
                    emitSyntheticEnumMethods = true,
                    routeInheritedHiddenMembers = true,
                    includeInnerClassOuterConstructorParam = true,
                    filterToBytecodeTargetLanguage = true,
                    omitNonDescriptorModifiers = true,
                )
        }
    }

    /**
     * [ProguardWriter] buffers and sorts classes itself in [afterVisitCodebase], so callers do not
     * need to pre-sort classes.
     */
    override val requiresSortedClasses: Boolean
        get() = false

    /**
     * [ProguardWriter] buffers and sorts members itself in [afterVisitCodebase], so callers do not
     * need to pre-sort members.
     */
    override val requiresSortedMembers: Boolean
        get() = false

    /**
     * Buffered keep rules keyed by package and qualified class name, storing whether the class
     * itself is kept (`-keep class`) or only its members and their descriptor classes
     * (`-keepclassmembers,includedescriptorclasses class`) along with deduplicated member rules for
     * deterministic, visit-order-independent output.
     */
    private val classKeepRules = TreeMap<ClassKey, ClassKeepRule>()

    override fun visitClass(cls: ClassItem) {
        // Typealiases do not produce `.class` files in JVM bytecode.
        if (config.filterToBytecodeTargetLanguage && cls.classKind == ClassKind.TYPEALIAS) return

        val classRule = getOrCreateClassRule(cls)
        classRule.keepClass = true
        if (config.emitSyntheticEnumMethods && cls.isEnum) {
            addEnumSyntheticMethods(cls, classRule.members)
        }
    }

    override fun visitConstructor(constructor: ConstructorItem) {
        val containingClass = constructor.containingClass
        val parameterTypes = buildList {
            if (config.includeInnerClassOuterConstructorParam) {
                // In JVM bytecode, constructors of non-static inner classes take the immediately
                // enclosing class instance (`this$0`) as an implicit leading parameter.
                val outerClass =
                    containingClass
                        .takeIf { it.classKind == ClassKind.CLASS && !it.modifiers.isStatic }
                        ?.containingClass
                        ?.takeIf { !it.isInterface && !it.isAnnotationType }
                if (outerClass != null) {
                    add(getCleanTypeName(outerClass.type))
                }
            }
            for (parameter in constructor.parameters) {
                add(getCleanTypeName(parameter.type))
            }
        }
        val rule = buildString {
            append("<init>")
            appendParametersKeepList(parameterTypes)
            append(";")
        }
        addMemberRule(
            getOrCreateClassRule(containingClass).members,
            MemberRule(
                kind = MemberKind.CONSTRUCTOR,
                name = "<init>",
                parameterSortKeys = constructor.parameters.map { it.type.toTypeString() },
                rule = rule,
            ),
        )
    }

    override fun visitMethod(method: MethodItem) {
        if (config.routeInheritedHiddenMembers) {
            // Members duplicated from a hidden superclass onto a public subclass do not exist on
            // the subclass in bytecode (and may have specialized generic types); emit the original
            // erased signature on the declaring class instead unless it comes from the external
            // classpath.
            val originalMethod = method.inheritedFromItem?.rootInheritedFromItem()
            if (originalMethod != null) {
                val declaringClass = originalMethod.containingClass
                if (declaringClass.origin != ClassOrigin.CLASS_PATH) {
                    addMethodRule(declaringClass, originalMethod)
                }
                return
            }
        }

        addMethodRule(method.containingClass, method)
    }

    override fun visitField(field: FieldItem) {
        if (config.routeInheritedHiddenMembers) {
            // Fields duplicated from a hidden superclass or interface onto a public subclass live
            // on the declaring class in bytecode; emit them there unless they come from the
            // external classpath.
            val originalField = field.inheritedFromItem?.rootInheritedFromItem()
            if (originalField != null) {
                val declaringClass = originalField.containingClass
                if (declaringClass.origin != ClassOrigin.CLASS_PATH) {
                    addFieldRule(declaringClass, originalField)
                }
                return
            }
        }

        addFieldRule(field.containingClass, field)
    }

    override fun afterVisitCodebase(codebase: Codebase) {
        for ((classKey, classRule) in classKeepRules) {
            // Visited API classes must remain unobfuscated (`-keep class`). Hidden declaring
            // classes that only hold routed inherited members use
            // `-keepclassmembers,includedescriptorclasses class` so the hidden class itself can
            // still be obfuscated unless it (or another hidden type) appears in a kept member's
            // erased JVM descriptor (such as a self-referential generic fluent builder).
            val directive =
                if (classRule.keepClass) {
                    "-keep class "
                } else {
                    "-keepclassmembers,includedescriptorclasses class "
                }
            writer.print(directive)
            writer.print(classKey.binaryName)
            writer.print(" {\n")
            for (member in classRule.members.values.sortedWith(MEMBER_RULE_COMPARATOR)) {
                writer.print("    ")
                writer.print(member.rule)
                writer.print("\n")
            }
            writer.print("}\n")
        }
    }

    /** Format and buffer a keep rule for [method] under [cls]. */
    private fun addMethodRule(cls: ClassItem, method: MethodItem) {
        val parameterTypes = method.parameters.map { getCleanTypeName(it.type) }
        val rule = buildString {
            val modifiers = method.modifiers
            appendVisibility(modifiers.visibilityLevel)

            if (modifiers.isStatic) {
                append("static ")
            }
            if (modifiers.isAbstract) {
                append("abstract ")
            }
            if (!config.omitNonDescriptorModifiers && modifiers.isSynchronized) {
                append("synchronized ")
            }

            append(getCleanTypeName(method.returnType))
            append(" ")
            append(method.name)
            appendParametersKeepList(parameterTypes)
            append(";")
        }

        addMemberRule(
            getOrCreateClassRule(cls).members,
            MemberRule(
                kind = MemberKind.METHOD,
                name = method.name,
                parameterSortKeys = method.parameters.map { it.type.toTypeString() },
                rule = rule,
            ),
        )
    }

    /** Format and buffer a keep rule for [field] under [cls]. */
    private fun addFieldRule(cls: ClassItem, field: FieldItem) {
        val rule = buildString {
            val modifiers = field.modifiers
            appendVisibility(modifiers.visibilityLevel)

            if (modifiers.isStatic) {
                append("static ")
            }
            if (!config.omitNonDescriptorModifiers) {
                if (modifiers.isTransient) {
                    append("transient ")
                }
                if (modifiers.isVolatile) {
                    append("volatile ")
                }
            }

            append(getCleanTypeName(field.type))
            append(" ")
            append(field.name)
            append(";")
        }

        val kind = if (field.isEnumConstant) MemberKind.ENUM_CONSTANT else MemberKind.FIELD
        addMemberRule(
            getOrCreateClassRule(cls).members,
            MemberRule(
                kind = kind,
                name = field.name,
                parameterSortKeys = emptyList(),
                rule = rule,
            ),
        )
    }

    /**
     * Append the visibility modifier for [visibilityLevel] followed by a trailing space, or nothing
     * for package-private.
     *
     * When [Config.filterToBytecodeTargetLanguage] is enabled, Kotlin `internal` declarations are
     * emitted as `public` to match JVM bytecode visibility (since `internal` is not a valid
     * ProGuard modifier).
     */
    private fun StringBuilder.appendVisibility(visibilityLevel: VisibilityLevel) {
        val modifier =
            when (visibilityLevel) {
                VisibilityLevel.PACKAGE_PRIVATE -> return
                VisibilityLevel.PRIVATE -> "private"
                VisibilityLevel.PROTECTED -> "protected"
                VisibilityLevel.PUBLIC -> "public"
                VisibilityLevel.INTERNAL ->
                    if (config.filterToBytecodeTargetLanguage) {
                        "public"
                    } else {
                        visibilityLevel.javaSourceCodeModifier
                    }
            }
        append(modifier)
        append(" ")
    }

    /** Follow any chain of [MethodItem.inheritedFromItem] links to the original declared method. */
    private tailrec fun MethodItem.rootInheritedFromItem(): MethodItem {
        val parent = inheritedFromItem ?: return this
        return parent.rootInheritedFromItem()
    }

    /** Follow any chain of [FieldItem.inheritedFromItem] links to the original declared field. */
    private tailrec fun FieldItem.rootInheritedFromItem(): FieldItem {
        val parent = inheritedFromItem ?: return this
        return parent.rootInheritedFromItem()
    }

    /** Return the buffered [ClassKeepRule] for [cls], creating it if necessary. */
    private fun getOrCreateClassRule(cls: ClassItem): ClassKeepRule {
        val key =
            ClassKey(
                packageName = cls.containingPackage.qualifiedName,
                isTypeAlias = cls.classKind == ClassKind.TYPEALIAS,
                qualifiedName = cls.qualifiedName,
                binaryName = getCleanTypeName(cls.type),
            )
        return classKeepRules.computeIfAbsent(key) { ClassKeepRule() }
    }

    /**
     * Buffer [memberRule] into [members], deduplicating by emitted rule string and retaining the
     * smallest sort key so output ordering is independent of visit order.
     */
    private fun addMemberRule(members: MutableMap<String, MemberRule>, memberRule: MemberRule) {
        members.merge(memberRule.rule, memberRule) { existing, candidate ->
            minOf(existing, candidate, MEMBER_RULE_COMPARATOR)
        }
    }

    /**
     * Add synthetic enum methods (`valueOf`, `values`, and Kotlin's `getEntries`) that are omitted
     * by Metalava's model builders so signature files stay concise but must be kept in JVM
     * bytecode.
     */
    private fun addEnumSyntheticMethods(cls: ClassItem, members: MutableMap<String, MemberRule>) {
        val binaryName = getCleanTypeName(cls.type)
        addMemberRule(
            members,
            MemberRule(
                kind = MemberKind.METHOD,
                name = JAVA_ENUM_VALUE_OF,
                parameterSortKeys = listOf(JAVA_LANG_STRING),
                rule = "public static $binaryName $JAVA_ENUM_VALUE_OF($JAVA_LANG_STRING);",
            ),
        )
        addMemberRule(
            members,
            MemberRule(
                kind = MemberKind.METHOD,
                name = JAVA_ENUM_VALUES,
                parameterSortKeys = emptyList(),
                rule = "public static $binaryName[] $JAVA_ENUM_VALUES();",
            ),
        )

        // Compare sourceLanguage directly instead of calling isKotlin(), which throws on
        // SourceLanguage.UNKNOWN (omitting getEntries() when the source language is unknown).
        if (cls.sourceLanguage == SourceLanguage.KOTLIN) {
            addMemberRule(
                members,
                MemberRule(
                    kind = MemberKind.METHOD,
                    name = KOTLIN_ENUM_GET_ENTRIES,
                    parameterSortKeys = emptyList(),
                    rule = "public static $KOTLIN_ENUM_ENTRIES $KOTLIN_ENUM_GET_ENTRIES();",
                ),
            )
        }
    }

    /** Append a parenthesized, comma-separated list of erased [parameterTypes]. */
    private fun StringBuilder.appendParametersKeepList(parameterTypes: List<String>) {
        append("(")
        parameterTypes.joinTo(this, separator = ", ")
        append(")")
    }

    /** Format [t] as an erased binary type name suitable for ProGuard keep rules. */
    private fun getCleanTypeName(t: TypeItem?): String {
        return t?.toTypeString(PROGUARD_TYPE_STRING_CONFIGURATION) ?: ""
    }

    /**
     * Key used to order buffered keep blocks (`-keep class` /
     * `-keepclassmembers,includedescriptorclasses class`) by package name, typealiases last, and
     * qualified class name, matching [ClassItem.classNameSorterTypeAliasesLast], while storing
     * [binaryName] for emitted rules.
     */
    private data class ClassKey(
        val packageName: String,
        val isTypeAlias: Boolean,
        val qualifiedName: String,
        val binaryName: String,
    ) : Comparable<ClassKey> {
        override fun compareTo(other: ClassKey): Int {
            val pkgCmp = packageName.compareTo(other.packageName)
            if (pkgCmp != 0) return pkgCmp
            val typeAliasCmp = isTypeAlias.compareTo(other.isTypeAlias)
            if (typeAliasCmp != 0) return typeAliasCmp
            val qualCmp = qualifiedName.compareTo(other.qualifiedName)
            if (qualCmp != 0) return qualCmp
            return binaryName.compareTo(other.binaryName)
        }
    }

    /** Buffered keep directive state and member rules for a single class. */
    private class ClassKeepRule {
        /**
         * Whether the class itself is part of the API (visited by [visitClass]) and should emit
         * `-keep class`, rather than `-keepclassmembers,includedescriptorclasses class` for a
         * hidden declaring class that only holds routed inherited members.
         */
        var keepClass: Boolean = false

        /**
         * Buffered member keep rules keyed by emitted rule string, retaining the minimum
         * [MemberRule] sort key for deterministic, visit-order-independent deduplication and
         * ordering.
         */
        val members: MutableMap<String, MemberRule> = mutableMapOf()
    }

    /** Member ordering categories matching Metalava's standard class member order. */
    private enum class MemberKind {
        CONSTRUCTOR,
        METHOD,
        ENUM_CONSTANT,
        FIELD,
    }

    /** A buffered member keep rule with its sort key (ordered by [MEMBER_RULE_COMPARATOR]). */
    private class MemberRule(
        val kind: MemberKind,
        val name: String,
        val parameterSortKeys: List<String>,
        val rule: String,
    )

    companion object {
        private val MEMBER_RULE_COMPARATOR: Comparator<MemberRule> = Comparator { first, second ->
            val kindCmp = first.kind.compareTo(second.kind)
            if (kindCmp != 0) return@Comparator kindCmp

            val nameCmp = first.name.compareTo(second.name)
            if (nameCmp != 0) return@Comparator nameCmp

            // Compare un-erased parameter type strings case-insensitively to match
            // CallableItem.comparator, falling back to the full rule string so distinct signatures
            // remain consistently ordered.
            val minSize = minOf(first.parameterSortKeys.size, second.parameterSortKeys.size)
            for (i in 0 until minSize) {
                val paramCmp =
                    first.parameterSortKeys[i].compareTo(
                        second.parameterSortKeys[i],
                        ignoreCase = true,
                    )
                if (paramCmp != 0) return@Comparator paramCmp
            }
            val sizeCmp = first.parameterSortKeys.size.compareTo(second.parameterSortKeys.size)
            if (sizeCmp != 0) return@Comparator sizeCmp

            first.rule.compareTo(second.rule)
        }

        private const val KOTLIN_ENUM_GET_ENTRIES = "getEntries"
        private const val KOTLIN_ENUM_ENTRIES = "kotlin.enums.EnumEntries"

        private val PROGUARD_TYPE_STRING_CONFIGURATION =
            TypeStringConfiguration(
                eraseGenerics = true,
                nestedClassSeparator = '$',
                treatVarargsAsArray = true,
            )
    }
}
