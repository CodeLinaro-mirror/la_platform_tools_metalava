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

package com.android.tools.metalava.model.testsuite

import com.android.tools.metalava.api.model.ApiAnnotation
import com.android.tools.metalava.api.model.ApiArrayType
import com.android.tools.metalava.api.model.ApiClass
import com.android.tools.metalava.api.model.ApiClassKind
import com.android.tools.metalava.api.model.ApiClassType
import com.android.tools.metalava.api.model.ApiCodebase
import com.android.tools.metalava.api.model.ApiFieldReferenceValue
import com.android.tools.metalava.api.model.ApiItem
import com.android.tools.metalava.api.model.ApiModifier
import com.android.tools.metalava.api.model.ApiTargetLanguage
import com.android.tools.metalava.api.model.ApiTypeAlias
import com.android.tools.metalava.api.model.ApiVisibility
import com.android.tools.metalava.api.model.ApiWildcardType
import com.android.tools.metalava.api.model.isFinal
import com.android.tools.metalava.api.model.isPublic
import com.android.tools.metalava.api.model.isStatic
import com.android.tools.metalava.model.provider.InputFormat
import com.android.tools.metalava.model.testing.SupportedInputFormats
import com.android.tools.metalava.testing.java
import com.android.tools.metalava.testing.kotlin
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import org.junit.Test

/**
 * Cross-provider tests verifying that `:metalava-model` directly implements `:metalava-api-model`
 * across text, PSI, and Turbine codebases.
 */
class CommonApiModelTest : BaseModelTest() {

    @SupportedInputFormats(InputFormat.SIGNATURE, InputFormat.JAVA)
    @Test
    fun `Test direct zero-wrapper ApiModel implementation across providers`() {
        runCodebaseTest(
            inputSet(
                signature(
                    """
                        // Signature format: 2.0
                        package test.pkg {
                          public @interface MyPolicy {
                            method public abstract int level() default 7;
                            method public abstract Class<?> intDef() default Object.class;
                            method public abstract String value();
                          }
                          public enum Color {
                            enum_constant public static final test.pkg.Color RED;
                          }
                          public class Outer<T> extends java.lang.Exception implements java.io.Serializable {
                            ctor public Outer(String... args) throws java.io.IOException;
                            method public <U> java.util.List<? extends U> transform(U input);
                            field @test.pkg.MyPolicy(value="feature.flag", intDef=test.pkg.Color.class) public static final String FLAG_NAME = "flag_value";
                          }
                          public static class Outer.Inner {
                            ctor public Outer.Inner();
                          }
                        }
                    """
                ),
            ),
            inputSet(
                java(
                    """
                        package test.pkg;

                        public @interface MyPolicy {
                            int level() default 7;
                            Class<?> intDef() default Object.class;
                            String value();
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;

                        public enum Color {
                            RED
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;

                        import java.io.IOException;
                        import java.io.Serializable;
                        import java.util.List;

                        public class Outer<T> extends Exception implements Serializable {
                            @MyPolicy(value = "feature.flag", intDef = Color.class)
                            public static final String FLAG_NAME = "flag_value";

                            public Outer(String... args) throws IOException {}

                            public <U> List<? extends U> transform(U input) {
                                return null;
                            }

                            public static class Inner {
                                public Inner() {}
                            }
                        }
                    """
                ),
            ),
        ) {
            val apiCodebase: ApiCodebase = codebase
            assertSame(codebase, apiCodebase)

            val outerClassItem = codebase.assertClass("test.pkg.Outer")
            val apiOuter: ApiClass = assertNotNull(apiCodebase.findApiClass("test.pkg.Outer"))
            assertSame(outerClassItem, apiOuter)
            assertEquals(outerClassItem.fileLocation, apiOuter.fileLocation)
            assertNotNull(apiOuter.fileLocation.filename)
            if (inputFormat == InputFormat.SIGNATURE) {
                assertEquals(2, apiOuter.containingPackage?.fileLocation?.line)
                assertEquals(11, apiOuter.fileLocation.line)
            } else {
                assertEquals(7, apiOuter.fileLocation.line)
            }
            assertNull(apiCodebase.findApiClass("java.lang.Exception"))
            assertEquals("test.pkg.Outer", apiOuter.qualifiedName)
            assertEquals("Outer", apiOuter.simpleName)
            assertEquals("Outer", apiOuter.fullName)
            assertEquals(ApiClassKind.CLASS, apiOuter.kind)
            assertTrue(apiOuter.hasTypeParameters)
            assertEquals(listOf("T"), apiOuter.typeParameters.map { it.name })
            assertFalse(apiOuter.typeParameters.single().isReified)
            assertEquals(
                listOf("java.lang.Object"),
                apiOuter.typeParameters.single().typeBounds.map { it.toErasedTypeString() },
            )
            assertEquals("java.lang.Exception", apiOuter.superClassType?.toErasedTypeString())
            assertEquals(
                listOf("java.io.Serializable"),
                apiOuter.interfaceTypes.map { it.toErasedTypeString() },
            )
            assertNull(apiOuter.containingClass)
            assertEquals("test.pkg", apiOuter.containingPackage?.qualifiedName)

            val apiInner = assertNotNull(apiCodebase.findApiClass("test.pkg.Outer.Inner"))
            assertEquals("Outer.Inner", apiInner.fullName)
            assertEquals("Inner", apiInner.simpleName)
            assertSame(apiOuter, apiInner.containingClass)
            assertSame(apiOuter, apiInner.parent)
            assertFalse(apiInner.hasTypeParameters)
            assertEquals(
                if (inputFormat == InputFormat.SIGNATURE) 16 else 17,
                apiInner.fileLocation.line,
            )

            val apiColor = assertNotNull(apiCodebase.findApiClass("test.pkg.Color"))
            assertEquals(ApiClassKind.ENUM, apiColor.kind)
            val redField = assertNotNull(apiColor.findField("RED"))
            assertTrue(redField.isEnumConstant)

            val ctor = apiOuter.constructors.single()
            assertEquals("test.pkg.Outer", ctor.returnType.toErasedTypeString())
            assertEquals(
                if (inputFormat == InputFormat.SIGNATURE) 12 else 11,
                ctor.fileLocation.line,
            )
            val ctorParam = ctor.parameters.single()
            assertEquals("args", ctorParam.name)
            assertEquals(
                if (inputFormat == InputFormat.SIGNATURE) 12 else 11,
                ctorParam.fileLocation.line,
            )
            // Formal parameters carry no explicit visibility modifier and default to
            // PACKAGE_PRIVATE across providers; accessing visibility must not fail.
            assertEquals(ApiVisibility.PACKAGE_PRIVATE, ctorParam.modifiers.visibility)
            assertFalse(ctorParam.modifiers.isPublic)
            val varargsType = assertIs<ApiArrayType>(ctorParam.type)
            assertTrue(varargsType.isVarargs)
            assertEquals("java.lang.String", varargsType.componentType.toErasedTypeString())
            assertEquals(
                listOf("java.io.IOException"),
                ctor.throwsTypes.map { it.toErasedTypeString() },
            )

            val transformMethod = apiOuter.methods.single { it.name == "transform" }
            assertEquals(13, transformMethod.fileLocation.line)
            assertTrue(transformMethod.hasTypeParameters)
            assertEquals(listOf("U"), transformMethod.typeParameters.map { it.name })
            val returnClassType = assertIs<ApiClassType>(transformMethod.returnType)
            assertEquals("java.util.List", returnClassType.qualifiedName)
            val wildcard = assertIs<ApiWildcardType>(returnClassType.arguments.single())
            assertEquals("U", wildcard.extendsBound?.toTypeString())

            val flagField = assertNotNull(apiOuter.findField("FLAG_NAME"))
            assertFalse(flagField.isEnumConstant)
            assertEquals(
                if (inputFormat == InputFormat.SIGNATURE) 14 else 9,
                flagField.fileLocation.line,
            )
            assertEquals(
                setOf(ApiTargetLanguage.KOTLIN, ApiTargetLanguage.JAVA, ApiTargetLanguage.BYTECODE),
                flagField.supportedTargetLanguages,
            )
            assertEquals("flag_value", flagField.constantValue?.asString())
            assertTrue(flagField.modifiers.isPublic)
            assertTrue(flagField.modifiers.isStatic)
            assertTrue(flagField.modifiers.isFinal)
            assertEquals(ApiVisibility.PUBLIC, flagField.modifiers.visibility)
            assertTrue(flagField.modifiers.hasModifier(ApiModifier.STATIC))

            val policyAnno: ApiAnnotation =
                assertNotNull(flagField.modifiers.findAnnotation("test.pkg.MyPolicy"))
            assertEquals("feature.flag", policyAnno.explicitAttributeValue("value")?.asString())
            assertEquals("feature.flag", policyAnno.attributeValue("value")?.asString())
            // `level` was omitted on the usage, so explicitAttributeValue is null while
            // attributeValue resolves the declared default (7).
            assertNull(policyAnno.explicitAttributeValue("level"))
            assertEquals(7, policyAnno.attributeValue("level")?.asInt())
            assertNull(policyAnno.attributeValue("nonExistent"))

            val apiPolicy = assertNotNull(apiCodebase.findApiClass("test.pkg.MyPolicy"))
            assertEquals(7, apiPolicy.methods.single { it.name == "level" }.defaultValue?.asInt())
            assertEquals(
                "java.lang.Object.class",
                apiPolicy.methods.single { it.name == "intDef" }.defaultValue?.toValueString(),
            )
            assertNull(apiPolicy.methods.single { it.name == "value" }.defaultValue)
        }
    }

    @SupportedInputFormats(InputFormat.SIGNATURE)
    @Test
    fun `Test attributeValue on undeclared annotation does not crash or pollute packages`() {
        runCodebaseTest(
            signature(
                """
                    // Signature format: 2.0
                    package test.pkg {
                      @android.annotation.FlaggedApi("my.flag") public class Flagged {
                        field @test.pkg.RefAnno(test.pkg.Flagged.CONST) public static final int CONST = 1;
                      }
                    }
                """
            ),
        ) {
            val apiCodebase: ApiCodebase = codebase
            assertEquals(listOf("test.pkg"), apiCodebase.allPackages.map { it.qualifiedName })
            val flagged = assertNotNull(apiCodebase.findApiClass("test.pkg.Flagged"))
            val flaggedAnno =
                assertNotNull(flagged.modifiers.findAnnotation("android.annotation.FlaggedApi"))

            assertEquals("my.flag", flaggedAnno.attributeValue("value")?.asString())
            assertNull(flaggedAnno.attributeValue("missingAttr"))
            // Reading attributes on an undeclared annotation must not expose synthetic stub
            // packages in allPackages.
            assertEquals(listOf("test.pkg"), apiCodebase.allPackages.map { it.qualifiedName })

            val constField = assertNotNull(flagged.findField("CONST"))
            val refAnno = assertNotNull(constField.modifiers.findAnnotation("test.pkg.RefAnno"))
            val refVal = assertIs<ApiFieldReferenceValue>(refAnno.attributeValue("value"))
            assertEquals("test.pkg.Flagged", refVal.qualifiedClassName)
            assertEquals("CONST", refVal.fieldName)
            assertSame(constField, refVal.resolve())
            assertIs<ApiItem>(constField)
        }
    }

    @SupportedInputFormats(InputFormat.SIGNATURE)
    @Test
    fun `Test restricted member supportedTargetLanguages`() {
        runCodebaseTest(
            signature(
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Foo {
                        method @InaccessibleFromKotlin public void javaOnly();
                        method public void allTargets();
                      }
                    }
                """
            ),
        ) {
            val foo = assertNotNull((codebase as ApiCodebase).findApiClass("test.pkg.Foo"))
            val javaOnly = foo.methods.single { it.name == "javaOnly" }
            assertEquals(
                setOf(ApiTargetLanguage.JAVA, ApiTargetLanguage.BYTECODE),
                javaOnly.supportedTargetLanguages,
            )
            val allTargets = foo.methods.single { it.name == "allTargets" }
            assertEquals(
                setOf(ApiTargetLanguage.KOTLIN, ApiTargetLanguage.JAVA, ApiTargetLanguage.BYTECODE),
                allTargets.supportedTargetLanguages,
            )
        }
    }

    @SupportedInputFormats(InputFormat.SIGNATURE, InputFormat.KOTLIN)
    @Test
    fun `Test typealiases are exposed separately as ApiTypeAlias`() {
        runCodebaseTest(
            signature(
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public final class Sample {
                        ctor public Sample();
                      }
                      public typealias GenericAlias<T> = java.util.List<T>;
                      public typealias StringAlias = String;
                    }
                """
            ),
            kotlin(
                """
                    package test.pkg

                    class Sample

                    typealias StringAlias = String

                    typealias GenericAlias<T> = List<T>
                """
            ),
        ) {
            val apiCodebase: ApiCodebase = codebase
            val pkg = apiCodebase.allPackages.single { it.qualifiedName == "test.pkg" }

            val pkgClassNames = pkg.allClasses.map { it.qualifiedName }
            assertEquals(pkgClassNames, apiCodebase.allClasses.map { it.qualifiedName })

            // PSI also includes the synthetic Kotlin file facade class for top-level declarations.
            assertEquals(listOf("test.pkg.Sample"), pkgClassNames - "test.pkg.SampleKt")
            assertNull(apiCodebase.findApiClass("test.pkg.StringAlias"))
            assertNull(apiCodebase.findApiClass("test.pkg.GenericAlias"))
            assertNull(apiCodebase.findApiTypeAlias("test.pkg.Sample"))
            assertNull(apiCodebase.findApiTypeAlias("test.pkg.Missing"))

            val aliasesByName = pkg.allTypeAliases.associateBy { it.qualifiedName }
            assertEquals(
                setOf("test.pkg.StringAlias", "test.pkg.GenericAlias"),
                aliasesByName.keys,
            )
            assertEquals(pkg.allTypeAliases, apiCodebase.allTypeAliases)

            val stringAlias: ApiTypeAlias =
                assertNotNull(apiCodebase.findApiTypeAlias("test.pkg.StringAlias"))
            assertEquals(aliasesByName.getValue("test.pkg.StringAlias"), stringAlias)
            assertEquals(
                aliasesByName.getValue("test.pkg.StringAlias").hashCode(),
                stringAlias.hashCode(),
            )
            assertEquals("test.pkg.StringAlias", stringAlias.qualifiedName)
            assertEquals("StringAlias", stringAlias.simpleName)
            assertEquals("StringAlias", stringAlias.fullName)
            assertEquals("java.lang.String", stringAlias.aliasedType.toErasedTypeString())
            assertFalse(stringAlias.hasTypeParameters)
            assertTrue(stringAlias.modifiers.isPublic)
            assertEquals(setOf(ApiTargetLanguage.KOTLIN), stringAlias.supportedTargetLanguages)
            assertSame(pkg, stringAlias.containingPackage)
            assertNull(stringAlias.containingClass)
            assertSame(pkg, stringAlias.parent)
            assertEquals("typealias test.pkg.StringAlias", stringAlias.itemDescription)
            assertNotNull(stringAlias.fileLocation.filename)
            assertEquals(
                if (inputFormat == InputFormat.SIGNATURE) 7 else 5,
                stringAlias.fileLocation.line,
            )

            val genericAlias = assertNotNull(apiCodebase.findApiTypeAlias("test.pkg.GenericAlias"))
            assertTrue(genericAlias.hasTypeParameters)
            assertEquals(listOf("T"), genericAlias.typeParameters.map { it.name })
            assertTrue(stringAlias.typeParameters.isEmpty())
            assertEquals("java.util.List", genericAlias.aliasedType.toErasedTypeString())

            val rawTypeAliasClass = codebase.assertTypeAlias("test.pkg.StringAlias")
            assertFailsWith<IllegalStateException> { rawTypeAliasClass.kind }
            assertFalse(stringAlias.equals(rawTypeAliasClass))

            rawTypeAliasClass.emit = false
            assertNull(apiCodebase.findApiTypeAlias("test.pkg.StringAlias"))
            assertEquals(
                listOf("test.pkg.GenericAlias"),
                pkg.allTypeAliases.map { it.qualifiedName },
            )
            assertEquals(
                listOf("test.pkg.GenericAlias"),
                apiCodebase.allTypeAliases.map { it.qualifiedName },
            )
        }
    }

    @SupportedInputFormats(InputFormat.SIGNATURE, InputFormat.KOTLIN)
    @Test
    fun `Test Kotlin properties and owningProperty back-links`() {
        runCodebaseTest(
            signature(
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Holder {
                        ctor public Holder(String label);
                        method public int getCount();
                        method public String getLabel();
                        method public int getOpenCount();
                        method public <T> int getSize(java.util.List<T>);
                        method public void ping();
                        method protected void setCount(int);
                        method public void setOpenCount(int);
                        property public int contextual(context String ctx);
                        property public int count;
                        property public String label;
                        property public int openCount;
                        property public <T> int java.util.List<T>.size;
                        property public String tag;
                        field public String tag;
                      }
                    }
                """
            ),
            kotlin(
                """
                    package test.pkg

                    open class Holder(val label: String) {
                        var count: Int = 0
                            protected set
                        var openCount: Int = 0
                        @JvmField var tag: String = ""
                        val <T> List<T>.size: Int
                            get() = 0

                        fun ping() {}
                    }
                """
            ),
        ) {
            val holder = assertNotNull((codebase as ApiCodebase).findApiClass("test.pkg.Holder"))
            val byName = holder.properties.associateBy { it.name }
            val expectedNames =
                if (inputFormat == InputFormat.SIGNATURE) {
                    setOf("contextual", "count", "label", "openCount", "size", "tag")
                } else {
                    setOf("count", "label", "openCount", "size", "tag")
                }
            assertEquals(expectedNames, byName.keys)

            val label = byName.getValue("label")
            assertEquals("java.lang.String", label.type.toErasedTypeString())
            assertNotNull(label.fileLocation.filename)
            assertEquals(
                if (inputFormat == InputFormat.SIGNATURE) 14 else 3,
                label.fileLocation.line,
            )
            assertEquals(setOf(ApiTargetLanguage.KOTLIN), label.supportedTargetLanguages)
            assertNull(label.setter)
            assertNull(label.receiver)
            assertTrue(label.contextParameters.isEmpty())

            val count = byName.getValue("count")
            assertEquals("int", count.type.toTypeString())
            val openCount = byName.getValue("openCount")
            val tag = byName.getValue("tag")

            if (inputFormat == InputFormat.KOTLIN) {
                val labelGetter = holder.methods.single { it.name == "getLabel" }
                val labelCtorParam = holder.constructors.single().parameters.single()
                val countGetter = holder.methods.single { it.name == "getCount" }
                val countSetter = holder.methods.single { it.name == "setCount" }
                val tagField = holder.fields.single { it.name == "tag" }
                assertSame(labelGetter, label.getter)
                assertSame(label, labelGetter.owningProperty)
                assertSame(labelCtorParam, label.constructorParameter)
                assertSame(label, labelCtorParam.owningProperty)
                assertSame(countGetter, count.getter)
                assertSame(count, countGetter.owningProperty)
                assertSame(countSetter, count.setter)
                assertSame(count, countSetter.owningProperty)
                assertNull(countSetter.parameters.single().owningProperty)
                assertEquals(ApiVisibility.PROTECTED, count.propertySetterVisibility)
                assertEquals(ApiVisibility.PUBLIC, openCount.propertySetterVisibility)
                assertSame(tagField, tag.backingField)
                assertSame(tag, tagField.owningProperty)
            } else {
                // Text signature files do not link property declarations to accessor methods.
                assertNull(label.getter)
                assertNull(count.getter)
                assertNull(count.setter)
                assertNull(count.propertySetterVisibility)
                assertNull(tag.backingField)
                val ctxParam = byName.getValue("contextual").contextParameters.single()
                assertEquals("ctx", ctxParam.name)
                assertEquals("java.lang.String", ctxParam.type.toErasedTypeString())
                assertNull(ctxParam.owningProperty)
            }

            val size = byName.getValue("size")
            assertEquals("java.util.List", assertNotNull(size.receiver).toErasedTypeString())
            assertEquals(listOf("T"), size.typeParameters.map { it.name })

            assertNull(holder.methods.single { it.name == "ping" }.owningProperty)
        }
    }

    @SupportedInputFormats(InputFormat.KOTLIN)
    @Test
    fun `Test companion JvmField property backingField and owningProperty identity`() {
        runCodebaseTest(
            kotlin(
                """
                    package test.pkg

                    class Outer {
                        companion object {
                            @JvmField val COMP_TAG: String = "c"
                        }
                    }
                """
            ),
        ) {
            val apiCodebase = codebase as ApiCodebase
            val outer = assertNotNull(apiCodebase.findApiClass("test.pkg.Outer"))
            val companion = assertNotNull(apiCodebase.findApiClass("test.pkg.Outer.Companion"))
            val compField = outer.fields.single { it.name == "COMP_TAG" }
            val compProp = companion.properties.single { it.name == "COMP_TAG" }

            assertSame(compField, compProp.backingField)
            assertSame(compProp, compField.owningProperty)
        }
    }
}
