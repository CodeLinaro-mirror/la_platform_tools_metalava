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

import com.android.tools.lint.checks.infrastructure.TestFiles.base64gzip
import com.android.tools.metalava.api.ApiAnalysisIssues
import com.android.tools.metalava.lint.ApiLintIssues
import com.android.tools.metalava.model.provider.Capability
import com.android.tools.metalava.model.testing.RequiresCapabilities
import com.android.tools.metalava.testing.TestFileCacheRule
import com.android.tools.metalava.testing.cacheIn
import com.android.tools.metalava.testing.jarFromSources
import com.android.tools.metalava.testing.java
import com.android.tools.metalava.testing.kotlin
import org.junit.ClassRule
import org.junit.Test

class KeepFileTest : DriverTest() {
    companion object {
        /** Create a [TestFileCache] whose lifespan encompasses all the tests in this class. */
        @ClassRule @JvmField val testFileCacheRule = TestFileCacheRule()

        private val proguardFormat2Arguments = arrayOf(ARG_PROGUARD_FORMAT, "2")

        private val classpathHiddenBaseJar =
            jarFromSources(
                    "classpath-hidden-base.jar",
                    java(
                        """
                            package test.pkg;

                            class ExternalHiddenBase {
                                public static final Object EXT_TOKEN = new Object();

                                public void fromClasspath() {}
                            }
                        """
                    ),
                )
                .cacheIn(testFileCacheRule)
    }

    @Test
    fun `Generate Keep file`() {
        check(
            sourceFiles =
                arrayOf(
                    java(
                        """
                    package test.pkg;
                    @SuppressWarnings("ALL")
                    public interface MyInterface<T extends Object>
                            extends MyBaseInterface {
                    }
                    """
                    ),
                    java(
                        """
                    package a.b.c;
                    @SuppressWarnings("ALL")
                    public interface MyStream<T, S extends MyStream<T, S>> extends java.lang.AutoCloseable {
                    }
                    """
                    ),
                    java(
                        """
                    package test.pkg;
                    @SuppressWarnings("ALL")
                    public interface MyInterface2<T extends Number>
                            extends MyBaseInterface {
                        public class TtsSpan<C extends MyInterface<?>> { }
                        public abstract class Range<T extends Comparable<? super T>> {
                            protected String myString;
                        }
                    }
                    """
                    ),
                    java(
                        """
                    package test.pkg;
                    public interface MyBaseInterface {
                        void fun(int a, String b);
                    }
                    """
                    )
                ),
            proguard =
                """
                -keep class a.b.c.MyStream {
                }
                -keep class test.pkg.MyBaseInterface {
                    public abstract void fun(int, java.lang.String);
                }
                -keep class test.pkg.MyInterface {
                }
                -keep class test.pkg.MyInterface2 {
                }
                -keep class test.pkg.MyInterface2${"$"}Range {
                    <init>();
                    protected java.lang.String myString;
                }
                -keep class test.pkg.MyInterface2${"$"}TtsSpan {
                    <init>();
                }
                """,
            extraArguments =
                hiddenIssues(
                    ApiLintIssues.KOTLIN_KEYWORD,
                ),
        )
    }

    @Test
    fun `Primitive types`() {
        check(
            sourceFiles =
                arrayOf(
                    java(
                        """
                    package test.pkg;
                    public class MyClass {
                        public int testMethodA(int a) {}
                        public boolean testMethodB(boolean a) {}
                        public float testMethodC(float a) {}
                        public double testMethodD(double a) {}
                        public byte testMethodE(byte a) {}
                    }
                    """
                    )
                ),
            proguard =
                """
                -keep class test.pkg.MyClass {
                    <init>();
                    public int testMethodA(int);
                    public boolean testMethodB(boolean);
                    public float testMethodC(float);
                    public double testMethodD(double);
                    public byte testMethodE(byte);
                }
                """,
            extraArguments =
                hiddenIssues(
                    ApiLintIssues.KOTLIN_KEYWORD,
                ),
        )
    }

    @Test
    fun `Primitive array types`() {
        check(
            sourceFiles =
                arrayOf(
                    java(
                        """
                    package test.pkg;
                    public class MyClass {
                        public int[] testMethodA(int[] a) {}
                        public float[][] testMethodB(float[][] a) {}
                        public double[][][] testMethodC(double[][][] a) {}
                        public byte testMethodD(byte... a) {}
                    }
                    """
                    )
                ),
            proguard =
                """
                -keep class test.pkg.MyClass {
                    <init>();
                    public int[] testMethodA(int[]);
                    public float[][] testMethodB(float[][]);
                    public double[][][] testMethodC(double[][][]);
                    public byte testMethodD(byte[]);
                }
                """,
            extraArguments =
                hiddenIssues(
                    ApiLintIssues.KOTLIN_KEYWORD,
                ),
        )
    }

    @Test
    fun `Object Array parameters`() {
        check(
            sourceFiles =
                arrayOf(
                    java(
                        """
                    package test.pkg;
                    public class MyClass {
                        public void testMethodA(String a) {}
                        public void testMethodB(Boolean[] a) {}
                        public void testMethodC(Integer... a) {}
                    }
                    """
                    )
                ),
            proguard =
                """
                -keep class test.pkg.MyClass {
                    <init>();
                    public void testMethodA(java.lang.String);
                    public void testMethodB(java.lang.Boolean[]);
                    public void testMethodC(java.lang.Integer[]);
                }
                """,
            extraArguments =
                hiddenIssues(
                    ApiLintIssues.KOTLIN_KEYWORD,
                ),
        )
    }

    @Test
    fun `Arrays with Inner class`() {
        check(
            sourceFiles =
                arrayOf(
                    java(
                        """
                    package test.pkg;
                    public class MyClass {
                        public void testMethodA(InnerClass a) {}
                        public void testMethodB(InnerClass[] a) {}
                        public void testMethodC(InnerClass... a) {}
                        public class InnerClass {}
                    }
                    """
                    )
                ),
            proguard =
                """
                -keep class test.pkg.MyClass {
                    <init>();
                    public void testMethodA(test.pkg.MyClass${"$"}InnerClass);
                    public void testMethodB(test.pkg.MyClass${"$"}InnerClass[]);
                    public void testMethodC(test.pkg.MyClass${"$"}InnerClass[]);
                }
                -keep class test.pkg.MyClass${"$"}InnerClass {
                    <init>();
                }
                """,
            extraArguments =
                hiddenIssues(
                    ApiLintIssues.KOTLIN_KEYWORD,
                ),
        )
    }

    @Test
    fun `Conflicting Class Names in parameters`() {
        check(
            sourceFiles =
                arrayOf(
                    java(
                        """
                    package test.pkg;
                    public class String {}
                    """
                    ),
                    java(
                        """
                    package test.pkg;
                    public class MyClass {
                        public void testMethodA(String a, String b) {}
                        public void testMethodB(String a, test.pkg.String b) {}
                        public void testMethodC(String a, java.lang.String b) {}
                        public void testMethodD(java.lang.String a, test.pkg.String b) {}
                    }
                    """
                    ),
                    java(
                        """
                    package test.pkg;
                    public class MyClassArrays {
                        public void testMethodA(String[] a, String[] b) {}
                        public void testMethodB(String[] a, test.pkg.String[] b) {}
                        public void testMethodC(String[] a, java.lang.String[] b) {}
                        public void testMethodD(java.lang.String... a, test.pkg.String... b) {}
                    }
                    """
                    )
                ),
            proguard =
                """
                -keep class test.pkg.MyClass {
                    <init>();
                    public void testMethodA(test.pkg.String, test.pkg.String);
                    public void testMethodB(test.pkg.String, test.pkg.String);
                    public void testMethodC(test.pkg.String, java.lang.String);
                    public void testMethodD(java.lang.String, test.pkg.String);
                }
                -keep class test.pkg.MyClassArrays {
                    <init>();
                    public void testMethodA(test.pkg.String[], test.pkg.String[]);
                    public void testMethodB(test.pkg.String[], test.pkg.String[]);
                    public void testMethodC(test.pkg.String[], java.lang.String[]);
                    public void testMethodD(java.lang.String[], test.pkg.String[]);
                }
                -keep class test.pkg.String {
                    <init>();
                }
                """,
            extraArguments =
                hiddenIssues(
                    ApiLintIssues.KOTLIN_KEYWORD,
                ),
        )
    }

    @Test
    fun `Multi dimensional arrays`() {
        check(
            sourceFiles =
                arrayOf(
                    java(
                        """
                    package test.pkg;
                    public class String {}
                    """
                    ),
                    java(
                        """
                    package test.pkg;
                    public class MyClassArrays {
                        public void testMethodA(String[][] a, String[][] b) {}
                        public void testMethodB(String[][][] a, test.pkg.String[][][] b) {}
                        public void testMethodC(String[][] a, java.lang.String[][] b) {}
                        public class InnerClass {}
                        public void testMethodD(InnerClass[][] a) {}
                    }
                    """
                    )
                ),
            proguard =
                """
                -keep class test.pkg.MyClassArrays {
                    <init>();
                    public void testMethodA(test.pkg.String[][], test.pkg.String[][]);
                    public void testMethodB(test.pkg.String[][][], test.pkg.String[][][]);
                    public void testMethodC(test.pkg.String[][], java.lang.String[][]);
                    public void testMethodD(test.pkg.MyClassArrays${"$"}InnerClass[][]);
                }
                -keep class test.pkg.MyClassArrays${"$"}InnerClass {
                    <init>();
                }
                -keep class test.pkg.String {
                    <init>();
                }
                """,
            extraArguments =
                hiddenIssues(
                    ApiLintIssues.KOTLIN_KEYWORD,
                ),
        )
    }

    @Test
    fun `Methods with arrays as the return type`() {
        check(
            sourceFiles =
                arrayOf(
                    java(
                        """
                    package test.pkg;
                    public class MyClass {
                        public String[] testMethodA() {}
                        public String[][] testMethodB() {}
                        public String[][][] testMethodC() {}
                    }
                    """
                    ),
                    java(
                        """
                    package test.pkg;
                    public class MyOtherClass {
                        public java.lang.String[] testMethodA() {}
                        public String[][] testMethodB() {}
                        public test.pkg.String[][][] testMethodC() {}
                    }
                    """
                    ),
                    java(
                        """
                    package test.pkg;
                    public class String {}
                    """
                    )
                ),
            proguard =
                """
                -keep class test.pkg.MyClass {
                    <init>();
                    public test.pkg.String[] testMethodA();
                    public test.pkg.String[][] testMethodB();
                    public test.pkg.String[][][] testMethodC();
                }
                -keep class test.pkg.MyOtherClass {
                    <init>();
                    public java.lang.String[] testMethodA();
                    public test.pkg.String[][] testMethodB();
                    public test.pkg.String[][][] testMethodC();
                }
                -keep class test.pkg.String {
                    <init>();
                }
                """,
            extraArguments =
                hiddenIssues(
                    ApiLintIssues.KOTLIN_KEYWORD,
                ),
        )
    }

    @Test
    fun `Proguard file contains public API items when generated for system API`() {
        check(
            apiSurface = KnownApiSurface.TEST_SYSTEM_API_SURFACE,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            public class PublicClass {
                                public void publicMethod() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import test.annotation.SystemApi;

                            @SystemApi
                            public class SystemClass {
                                public void systemMethod() {}
                            }
                        """
                    ),
                ),
            proguard =
                """
                -keep class test.pkg.PublicClass {
                    <init>();
                    public void publicMethod();
                }
                -keep class test.pkg.SystemClass {
                    <init>();
                    public void systemMethod();
                }
                """,
        )
    }

    @Test
    fun `Buffered rules preserve class and member ordering`() {
        check(
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            public class Ordered<T> {
                                public int zField;
                                public int aField;

                                public Ordered(T value) {}

                                public Ordered(int a, String b) {}

                                public Ordered(String value) {}

                                public Ordered(int a) {}

                                public Ordered() {}

                                public void alpha(T value) {}

                                public void alpha(String a, int b) {}

                                public void alpha(String value) {}

                                public void alpha() {}

                                public static class Inner {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public class Ordered${"$"}Z {}
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public enum OrderedEnum {
                                ZETA,
                                ALPHA;

                                public static final int zExtra = 2;
                                public static final int A_FIELD = 1;
                            }
                        """
                    ),
                ),
            proguard =
                """
                    -keep class test.pkg.Ordered {
                        <init>();
                        <init>(int);
                        <init>(int, java.lang.String);
                        <init>(java.lang.String);
                        <init>(java.lang.Object);
                        public void alpha();
                        public void alpha(java.lang.String);
                        public void alpha(java.lang.String, int);
                        public void alpha(java.lang.Object);
                        public int aField;
                        public int zField;
                    }
                    -keep class test.pkg.Ordered${"$"}Z {
                        <init>();
                    }
                    -keep class test.pkg.Ordered${"$"}Inner {
                        <init>();
                    }
                    -keep class test.pkg.OrderedEnum {
                        public static test.pkg.OrderedEnum ALPHA;
                        public static test.pkg.OrderedEnum ZETA;
                        public static int A_FIELD;
                        public static int zExtra;
                    }
                """,
        )
    }

    @RequiresCapabilities(Capability.KOTLIN)
    @Test
    fun `Buffered rules order typealiases after classes`() {
        check(
            sourceFiles =
                arrayOf(
                    kotlin(
                        """
                            package test.pkg

                            typealias ATypeAlias = String

                            class ZClass
                        """
                    ),
                ),
            proguard =
                """
                    -keep class test.pkg.ZClass {
                        <init>();
                    }
                    -keep class test.pkg.ATypeAlias {
                    }
                """,
        )
    }

    @Test
    fun `Buffered rules deduplicate identical emitted rules`() {
        check(
            signatureSources =
                arrayOf(
                    """
                        // Signature format: 5.0
                        package test.pkg {
                          public class Dup {
                            method public void accept(test.pkg.Ref[]);
                            method public void accept(test.pkg.Ref2);
                            method public void accept(test.pkg.Ref...);
                          }
                          public class Ref {
                          }
                          public class Ref2 {
                          }
                        }
                    """
                ),
            proguard =
                """
                    -keep class test.pkg.Dup {
                        public void accept(test.pkg.Ref[]);
                        public void accept(test.pkg.Ref2);
                    }
                    -keep class test.pkg.Ref {
                    }
                    -keep class test.pkg.Ref2 {
                    }
                """,
        )
    }

    @Test
    fun `Format 1 preserves legacy ProGuard behavior`() {
        check(
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            public enum LegacyEnum {
                                ONE
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            class HiddenBase<T> {
                                public T fluent() { return null; }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public class Box<T> {
                                public void set(T value) {}

                                public void set(String value) {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public class Box2 {}
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public class Box20 {}
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public class LegacyClass extends HiddenBase<LegacyClass> {
                                public transient int transientField;
                                public volatile String volatileField;

                                public void gen(Box<String> value) {}

                                public void gen(Box2 value) {}

                                public synchronized void syncMethod() {}

                                public void vararg(Box2... values) {}

                                public void vararg(Box20 value) {}

                                public class LegacyInner {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public class LegacyClass${"$"}Z {}
                        """
                    ),
                ),
            extraArguments =
                hiddenIssues(
                    ApiAnalysisIssues.INHERIT_CHANGES_SIGNATURE,
                ),
            proguard =
                """
                    -keep class test.pkg.Box {
                        <init>();
                        public void set(java.lang.String);
                        public void set(java.lang.Object);
                    }
                    -keep class test.pkg.Box2 {
                        <init>();
                    }
                    -keep class test.pkg.Box20 {
                        <init>();
                    }
                    -keep class test.pkg.LegacyClass {
                        <init>();
                        public test.pkg.LegacyClass fluent();
                        public void gen(test.pkg.Box2);
                        public void gen(test.pkg.Box);
                        public synchronized void syncMethod();
                        public void vararg(test.pkg.Box2[]);
                        public void vararg(test.pkg.Box20);
                        public transient int transientField;
                        public volatile java.lang.String volatileField;
                    }
                    -keep class test.pkg.LegacyClass${"$"}Z {
                        <init>();
                    }
                    -keep class test.pkg.LegacyClass${"$"}LegacyInner {
                        <init>();
                    }
                    -keep class test.pkg.LegacyEnum {
                        public static test.pkg.LegacyEnum ONE;
                    }
                """,
        )
    }

    @RequiresCapabilities(Capability.KOTLIN)
    @Test
    fun `Format 1 preserves legacy Kotlin ProGuard behavior`() {
        check(
            sourceFiles =
                arrayOf(
                    kotlin(
                        """
                            package test.pkg

                            typealias LegacyAlias = String

                            enum class LegacyKtEnum {
                                ALPHA
                            }

                            class LegacyKt {
                                @JvmName("jvmRenamed")
                                fun kotlinOriginal() {}

                                inner class Inner
                            }
                        """
                    ),
                ),
            proguard =
                """
                    -keep class test.pkg.LegacyKt {
                        <init>();
                        public void jvmRenamed();
                        public void kotlinOriginal();
                    }
                    -keep class test.pkg.LegacyKt${"$"}Inner {
                        <init>();
                    }
                    -keep class test.pkg.LegacyKtEnum {
                        public static test.pkg.LegacyKtEnum ALPHA;
                    }
                    -keep class test.pkg.LegacyAlias {
                    }
                """,
        )
    }

    @Test
    fun `Java enum synthetic methods`() {
        check(
            extraArguments = proguardFormat2Arguments,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            public enum Color {
                                RED,
                                GREEN;

                                public int code() { return 0; }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public enum Operation {
                                PLUS {
                                    @Override
                                    public int apply(int a, int b) { return a + b; }
                                };

                                public abstract int apply(int a, int b);
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public class Outer {
                                public enum Nested {
                                    ONE
                                }

                                /** @hide */
                                public enum HiddenNested {
                                    SECRET
                                }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            /** @hide */
                            public enum HiddenEnum {
                                HIDDEN
                            }
                        """
                    ),
                ),
            proguard =
                """
                    -keep class test.pkg.Color {
                        public int code();
                        public static test.pkg.Color valueOf(java.lang.String);
                        public static test.pkg.Color[] values();
                        public static test.pkg.Color GREEN;
                        public static test.pkg.Color RED;
                    }
                    -keep class test.pkg.Operation {
                        public abstract int apply(int, int);
                        public static test.pkg.Operation valueOf(java.lang.String);
                        public static test.pkg.Operation[] values();
                        public static test.pkg.Operation PLUS;
                    }
                    -keep class test.pkg.Outer {
                        <init>();
                    }
                    -keep class test.pkg.Outer${"$"}Nested {
                        public static test.pkg.Outer${"$"}Nested valueOf(java.lang.String);
                        public static test.pkg.Outer${"$"}Nested[] values();
                        public static test.pkg.Outer${"$"}Nested ONE;
                    }
                """,
        )
    }

    @RequiresCapabilities(Capability.KOTLIN)
    @Test
    fun `Kotlin enum synthetic methods`() {
        check(
            extraArguments = proguardFormat2Arguments,
            sourceFiles =
                arrayOf(
                    kotlin(
                        """
                            package test.pkg

                            enum class Direction {
                                NORTH,
                                SOUTH;

                                fun label(): String = name
                            }

                            class Outer {
                                enum class Nested {
                                    ALPHA
                                }
                            }

                            internal enum class InternalEnum {
                                SECRET
                            }
                        """
                    ),
                ),
            proguard =
                """
                    -keep class test.pkg.Direction {
                        public static kotlin.enums.EnumEntries getEntries();
                        public java.lang.String label();
                        public static test.pkg.Direction valueOf(java.lang.String);
                        public static test.pkg.Direction[] values();
                        public static test.pkg.Direction NORTH;
                        public static test.pkg.Direction SOUTH;
                    }
                    -keep class test.pkg.Outer {
                        <init>();
                    }
                    -keep class test.pkg.Outer${"$"}Nested {
                        public static kotlin.enums.EnumEntries getEntries();
                        public static test.pkg.Outer${"$"}Nested valueOf(java.lang.String);
                        public static test.pkg.Outer${"$"}Nested[] values();
                        public static test.pkg.Outer${"$"}Nested ALPHA;
                    }
                """,
        )
    }

    @Test
    fun `Inherited members from hidden generic superclass and interface`() {
        check(
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            public class BitmapDescriptor {}
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public class StampStyle {
                                abstract static class Builder<T extends Builder<T>> {
                                    public static final Object SHARED_TOKEN = new Object();

                                    public T stamp(BitmapDescriptor bitmap) { return null; }

                                    public T overloaded(T value) { return value; }

                                    public String overloaded(String value) { return value; }

                                    public void common() {}
                                }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            interface HiddenConstants {
                                Object INTERFACE_TOKEN = new Object();
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public final class SpriteStyle extends StampStyle {
                                public static final class Builder extends StampStyle.Builder<Builder>
                                        implements HiddenConstants {
                                    public SpriteStyle build() { return null; }
                                }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public final class TextureStyle extends StampStyle {
                                public static final class Builder extends StampStyle.Builder<Builder> {
                                    public TextureStyle build() { return null; }
                                }
                            }
                        """
                    ),
                ),
            extraArguments =
                proguardFormat2Arguments +
                    hiddenIssues(
                        ApiAnalysisIssues.INHERIT_CHANGES_SIGNATURE,
                    ),
            proguard =
                """
                    -keep class test.pkg.BitmapDescriptor {
                        <init>();
                    }
                    -keep class test.pkg.HiddenConstants {
                        public static java.lang.Object INTERFACE_TOKEN;
                    }
                    -keep class test.pkg.SpriteStyle {
                        <init>();
                    }
                    -keep class test.pkg.SpriteStyle${"$"}Builder {
                        <init>();
                        public test.pkg.SpriteStyle build();
                    }
                    -keep class test.pkg.StampStyle {
                        <init>();
                    }
                    -keep class test.pkg.StampStyle${"$"}Builder {
                        public void common();
                        public java.lang.String overloaded(java.lang.String);
                        public test.pkg.StampStyle${"$"}Builder overloaded(test.pkg.StampStyle${"$"}Builder);
                        public test.pkg.StampStyle${"$"}Builder stamp(test.pkg.BitmapDescriptor);
                        public static java.lang.Object SHARED_TOKEN;
                    }
                    -keep class test.pkg.TextureStyle {
                        <init>();
                    }
                    -keep class test.pkg.TextureStyle${"$"}Builder {
                        <init>();
                        public test.pkg.TextureStyle build();
                    }
                """,
        )
    }

    @Test
    fun `Inherited members from classpath hidden superclass are omitted`() {
        check(
            extraArguments = proguardFormat2Arguments,
            classpath = arrayOf(classpathHiddenBaseJar),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            public class PublicSub extends ExternalHiddenBase {
                                public void ownMethod() {}
                            }
                        """
                    ),
                ),
            // Confirm HiddenAspectsInheritor actually inlined the classpath members into the API
            // model while ProguardWriter intentionally omits them because they live on CLASS_PATH.
            expectedApiSignature =
                """
                    package test.pkg {
                      public class PublicSub {
                        ctor public PublicSub();
                        method public void fromClasspath();
                        method public void ownMethod();
                        field public static final Object! EXT_TOKEN;
                      }
                    }
                """,
            proguard =
                """
                    -keep class test.pkg.PublicSub {
                        <init>();
                        public void ownMethod();
                    }
                """,
        )
    }

    @Test
    fun `Public ancestor via hidden intermediate class keeps class regardless of visit order`() {
        check(
            extraArguments = proguardFormat2Arguments,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            /** @hide */
                            package hidden.pkg;
                        """
                    ),
                    java(
                        """
                            package a.pkg;

                            public class APublicBase {
                                public static final Object BASE_TOKEN = new Object();

                                public void fromPublicBase() {}
                            }
                        """
                    ),
                    java(
                        """
                            package z.pkg;

                            public class ZPublicBase {
                                public static final Object BASE_TOKEN = new Object();

                                public void fromPublicBase() {}
                            }
                        """
                    ),
                    java(
                        """
                            package hidden.pkg;

                            import z.pkg.ZPublicBase;

                            public class HiddenMidA extends ZPublicBase {
                                public void fromHiddenMid() {}
                            }
                        """
                    ),
                    java(
                        """
                            package hidden.pkg;

                            import a.pkg.APublicBase;

                            public class HiddenMidZ extends APublicBase {
                                public void fromHiddenMid() {}
                            }
                        """
                    ),
                    java(
                        """
                            package a.pkg;

                            import hidden.pkg.HiddenMidA;

                            public class APublicSub extends HiddenMidA {
                                public void ownMethod() {}
                            }
                        """
                    ),
                    java(
                        """
                            package z.pkg;

                            import hidden.pkg.HiddenMidZ;

                            public class ZPublicSub extends HiddenMidZ {
                                public void ownMethod() {}
                            }
                        """
                    ),
                ),
            expectedIssues =
                """
                    src/a/pkg/APublicSub.java:5: warning: Public class a.pkg.APublicSub stripped of unavailable superclass hidden.pkg.HiddenMidA [HiddenSuperclass]
                    src/z/pkg/ZPublicSub.java:5: warning: Public class z.pkg.ZPublicSub stripped of unavailable superclass hidden.pkg.HiddenMidZ [HiddenSuperclass]
                """,

            // TODO(b/582325190): HiddenMidA and HiddenMidZ should emit
            // -keepclassmembers,includedescriptorclasses class instead of -keep class.
            proguard =
                """
                    -keep class a.pkg.APublicBase {
                        <init>();
                        public void fromPublicBase();
                        public static java.lang.Object BASE_TOKEN;
                    }
                    -keep class a.pkg.APublicSub {
                        <init>();
                        public void ownMethod();
                    }
                    -keep class hidden.pkg.HiddenMidA {
                        public void fromHiddenMid();
                    }
                    -keep class hidden.pkg.HiddenMidZ {
                        public void fromHiddenMid();
                    }
                    -keep class z.pkg.ZPublicBase {
                        <init>();
                        public void fromPublicBase();
                        public static java.lang.Object BASE_TOKEN;
                    }
                    -keep class z.pkg.ZPublicSub {
                        <init>();
                        public void ownMethod();
                    }
                """,
        )
    }

    @Test
    fun `Multi-level hidden superclass chain and hidden base overriding classpath method`() {
        check(
            extraArguments = proguardFormat2Arguments,
            classpath = arrayOf(classpathHiddenBaseJar),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            /** @hide */
                            package hidden.pkg;
                        """
                    ),
                    java(
                        """
                            package hidden.pkg;

                            public interface HiddenRootInterface {
                                Object ROOT_TOKEN = new Object();
                            }
                        """
                    ),
                    java(
                        """
                            package hidden.pkg;

                            public class HiddenRoot implements HiddenRootInterface {
                                public void fromRoot() {}
                            }
                        """
                    ),
                    java(
                        """
                            package hidden.pkg;

                            public class HiddenMid extends HiddenRoot {
                                public static final Object MID_TOKEN = new Object();

                                public void fromMid() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import hidden.pkg.HiddenMid;

                            public class PublicLeaf extends HiddenMid {
                                public void ownMethod() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            /** @hide */
                            public abstract class DelegatingHiddenBase extends ExternalHiddenBase {
                                protected abstract Object getDelegate();

                                @Override
                                public void fromClasspath() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public final class PublicDelegatingChild extends DelegatingHiddenBase {
                                @Override
                                protected Object getDelegate() {
                                    return null;
                                }
                            }
                        """
                    ),
                ),
            expectedIssues =
                """
                    src/test/pkg/PublicDelegatingChild.java:3: warning: Public class test.pkg.PublicDelegatingChild stripped of unavailable superclass test.pkg.DelegatingHiddenBase [HiddenSuperclass]
                    src/test/pkg/PublicLeaf.java:5: warning: Public class test.pkg.PublicLeaf stripped of unavailable superclass hidden.pkg.HiddenMid [HiddenSuperclass]
                """,

            // TODO(b/582325190): HiddenMid, HiddenRoot, HiddenRootInterface, and
            // DelegatingHiddenBase should emit -keepclassmembers,includedescriptorclasses class
            // instead of -keep class.
            proguard =
                """
                    -keep class hidden.pkg.HiddenMid {
                        public void fromMid();
                        public static java.lang.Object MID_TOKEN;
                    }
                    -keep class hidden.pkg.HiddenRoot {
                        public void fromRoot();
                    }
                    -keep class hidden.pkg.HiddenRootInterface {
                        public static java.lang.Object ROOT_TOKEN;
                    }
                    -keep class test.pkg.DelegatingHiddenBase {
                        public void fromClasspath();
                    }
                    -keep class test.pkg.PublicDelegatingChild {
                        <init>();
                        protected java.lang.Object getDelegate();
                    }
                    -keep class test.pkg.PublicLeaf {
                        <init>();
                        public void ownMethod();
                    }
                """,
        )
    }

    @Test
    fun `System superclass uses keepclassmembers for public API and keep for system API`() {
        val sourceFiles =
            arrayOf(
                java(
                    """
                        package test.pkg;

                        import test.annotation.SystemApi;

                        @SystemApi
                        public class SystemBase {
                            public void inheritedByPublic() {}

                            @SystemApi
                            public void systemOnly() {}
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;

                        public class PublicSub extends SystemBase {
                            public void ownMethod() {}
                        }
                    """
                ),
            )

        check(
            apiSurface = KnownApiSurface.TEST_PUBLIC_API_SURFACE,
            extraArguments = proguardFormat2Arguments,
            sourceFiles = sourceFiles,
            expectedIssues =
                """
                    src/test/pkg/PublicSub.java:3: warning: Public class test.pkg.PublicSub stripped of unavailable superclass test.pkg.SystemBase [HiddenSuperclass]
                """,

            // TODO(b/582325190): SystemBase should emit
            // -keepclassmembers,includedescriptorclasses class for the public API surface.
            proguard =
                """
                    -keep class test.pkg.PublicSub {
                        <init>();
                        public void ownMethod();
                    }
                    -keep class test.pkg.SystemBase {
                        public void inheritedByPublic();
                    }
                """,
        )

        check(
            apiSurface = KnownApiSurface.TEST_SYSTEM_API_SURFACE,
            extraArguments = proguardFormat2Arguments,
            sourceFiles = sourceFiles,
            proguard =
                """
                    -keep class test.pkg.PublicSub {
                        <init>();
                        public void ownMethod();
                    }
                    -keep class test.pkg.SystemBase {
                        <init>();
                        public void inheritedByPublic();
                        public void systemOnly();
                    }
                """,
        )
    }

    @Test
    fun `Non-static inner class vs static nested class constructors`() {
        check(
            extraArguments = proguardFormat2Arguments,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            public class Outer<T> {
                                public class Inner<U> {
                                    public Inner() {}
                                    public Inner(T t, U u) {}

                                    public class DeepInner {
                                        public DeepInner(int x) {}
                                    }
                                }

                                public static class StaticNested {
                                    public StaticNested() {}

                                    public class InnerInStatic {
                                        public InnerInStatic(String s) {}
                                    }
                                }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public enum OuterEnum {
                                VALUE;

                                public class EnumInner {
                                    public EnumInner(int x) {}
                                }
                            }
                        """
                    ),
                ),
            proguard =
                """
                    -keep class test.pkg.Outer {
                        <init>();
                    }
                    -keep class test.pkg.Outer${"$"}Inner {
                        <init>(test.pkg.Outer);
                        <init>(test.pkg.Outer, java.lang.Object, java.lang.Object);
                    }
                    -keep class test.pkg.Outer${"$"}Inner${"$"}DeepInner {
                        <init>(test.pkg.Outer${"$"}Inner, int);
                    }
                    -keep class test.pkg.Outer${"$"}StaticNested {
                        <init>();
                    }
                    -keep class test.pkg.Outer${"$"}StaticNested${"$"}InnerInStatic {
                        <init>(test.pkg.Outer${"$"}StaticNested, java.lang.String);
                    }
                    -keep class test.pkg.OuterEnum {
                        public static test.pkg.OuterEnum valueOf(java.lang.String);
                        public static test.pkg.OuterEnum[] values();
                        public static test.pkg.OuterEnum VALUE;
                    }
                    -keep class test.pkg.OuterEnum${"$"}EnumInner {
                        <init>(test.pkg.OuterEnum, int);
                    }
                """,
        )
    }

    @RequiresCapabilities(Capability.KOTLIN)
    @Test
    fun `Kotlin inner class vs nested class constructors`() {
        check(
            extraArguments = proguardFormat2Arguments,
            sourceFiles =
                arrayOf(
                    kotlin(
                        """
                            package test.pkg

                            class Outer {
                                inner class Inner(val x: Int) {
                                    inner class DeepInner
                                }

                                class Nested(val y: String)
                            }
                        """
                    ),
                ),
            proguard =
                """
                    -keep class test.pkg.Outer {
                        <init>();
                    }
                    -keep class test.pkg.Outer${"$"}Inner {
                        <init>(test.pkg.Outer, int);
                        public int getX();
                    }
                    -keep class test.pkg.Outer${"$"}Inner${"$"}DeepInner {
                        <init>(test.pkg.Outer${"$"}Inner);
                    }
                    -keep class test.pkg.Outer${"$"}Nested {
                        <init>(java.lang.String);
                        public java.lang.String getY();
                    }
                """,
        )
    }

    @Test
    fun `Non-descriptor modifiers are omitted`() {
        check(
            extraArguments = proguardFormat2Arguments,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            public abstract class ModifiersClass {
                                public transient int transientField;
                                public volatile String volatileField;
                                public static volatile long staticVolatileField;
                                protected transient boolean protectedTransientField;

                                public synchronized void syncMethod() {}
                                public static synchronized int staticSyncMethod() { return 0; }
                                public abstract void abstractMethod();
                                protected synchronized void protectedSyncMethod() {}
                            }
                        """
                    ),
                ),
            proguard =
                """
                    -keep class test.pkg.ModifiersClass {
                        <init>();
                        public abstract void abstractMethod();
                        protected void protectedSyncMethod();
                        public static int staticSyncMethod();
                        public void syncMethod();
                        protected boolean protectedTransientField;
                        public static long staticVolatileField;
                        public int transientField;
                        public java.lang.String volatileField;
                    }
                """,
        )
    }

    @Test
    fun `Java record classes`() {
        check(
            extraArguments = proguardFormat2Arguments,
            javaLanguageLevel = "16", // required for records
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            public record Point(int x, String label) {
                                public String describe() { return label; }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public class Holder {
                                public record NestedRecord(long id) {}
                            }
                        """
                    ),
                ),
            proguard =
                """
                    -keep class test.pkg.Holder {
                        <init>();
                    }
                    -keep class test.pkg.Holder${"$"}NestedRecord {
                        <init>(long);
                        public long id();
                    }
                    -keep class test.pkg.Point {
                        <init>(int, java.lang.String);
                        public java.lang.String describe();
                        public java.lang.String label();
                        public int x();
                    }
                """,
        )
    }

    @RequiresCapabilities(Capability.KOTLIN)
    @Test
    fun `Kotlin constructs and target language filtering`() {
        check(
            extraArguments = proguardFormat2Arguments,
            sourceFiles =
                arrayOf(
                    kotlin(
                        """
                            package test.pkg

                            typealias StringAlias = String

                            object Singleton {
                                fun ping(): String = "pong"
                            }

                            class KotlinApi {
                                @JvmField
                                val directField: Int = 1

                                @JvmName("renamedForJava")
                                fun originalKotlinName(x: Int): String = x.toString()

                                @JvmOverloads
                                fun overloaded(a: Int, b: String = "default") {}

                                suspend fun loadAsync(id: Int): String = id.toString()

                                fun withLambda(cb: (Int) -> String): String = cb(0)

                                inline fun <reified T> reifiedOnly(): T = throw UnsupportedOperationException()

                                companion object {
                                    @JvmStatic
                                    fun create(): KotlinApi = KotlinApi()
                                }
                            }

                            data class PairData(val first: Int, val second: String)
                        """
                    ),
                ),
            proguard =
                """
                    -keep class test.pkg.KotlinApi {
                        <init>();
                        public static test.pkg.KotlinApi create();
                        public java.lang.Object loadAsync(int, kotlin.coroutines.Continuation);
                        public void overloaded(int);
                        public void overloaded(int, java.lang.String);
                        public java.lang.String renamedForJava(int);
                        public java.lang.String withLambda(kotlin.jvm.functions.Function1);
                        public static test.pkg.KotlinApi${"$"}Companion Companion;
                        public int directField;
                    }
                    -keep class test.pkg.KotlinApi${"$"}Companion {
                        public test.pkg.KotlinApi create();
                    }
                    -keep class test.pkg.PairData {
                        <init>(int, java.lang.String);
                        public int component1();
                        public java.lang.String component2();
                        public test.pkg.PairData copy(int, java.lang.String);
                        public boolean equals(java.lang.Object);
                        public int getFirst();
                        public java.lang.String getSecond();
                        public int hashCode();
                        public java.lang.String toString();
                    }
                    -keep class test.pkg.Singleton {
                        public java.lang.String ping();
                        public static test.pkg.Singleton INSTANCE;
                    }
                """,
        )
    }

    @RequiresCapabilities(Capability.KOTLIN)
    @Test
    fun `Kotlin bytecode-only APIs with compiled source jar`() {
        check(
            extraArguments = proguardFormat2Arguments,
            sourceFiles =
                arrayOf(
                    kotlin(
                        """
                            package test.pkg

                            @JvmInline
                            value class UserId(val raw: Int)

                            class BytecodeApi(val x: Int = 0) {
                                fun withDefaults(a: Int, b: String = "default") {}

                                fun acceptValueClass(id: UserId): UserId = id

                                @PublishedApi
                                internal fun publishedHelper(): Int = x
                            }

                            @PublishedApi
                            internal class PublishedInternalClass {
                                fun helper() {}
                            }
                        """
                    ),
                ),
            compiledSourceJar =
                base64gzip(
                    "test.jar",
                    // kotlinc version info: kotlinc-jvm 2.2.0 (JRE 21.0.4)
                    "" +
                        "H4sIAAAAAAAAA42WdzRc6xqHR/SjR53okiB6tNEZRBvDKOPEIIkyjN6JThDk" +
                        "kIheMnqihIjeIqJGGaMnepsIwuglSLhy7l33StY6Wffb6/1v7+fb6333fr4f" +
                        "DEJIxAAgIyMDAADcgIuLAUAEgN4yBgtr62mIQsF62hq3jIxFoBqnvQDALhTT" +
                        "pwsRFhmigggLYDEDVYZioxLzSx4iOlAhbeiQd0m14ZaOsLuADgYjaLKFFe3p" +
                        "weCWFpcuAWAQUrJy+hvlsucbgM4L9o/bM56XF9LTS9TN0U4U7on00LYRsXay" +
                        "9PQMMp4xYoUznM1klvfzRlA53zCFneQ6t2kmWpXBEZ/UHJnVDFAGj0QhlfRM" +
                        "O0if8P040HeKwK1bmpyBC7lYfjGfLnDgrqsH28CEEHmVGHZ9OmCjYRnnG7w8" +
                        "/f1kbu4M4EaaTbHXlIL7nDmV/M3ovQNwiSUitBa5kXZUYlr+KVW6tjSBVU2L" +
                        "C1ExjdyFhMGk7QYnrUxZtDtyOrjpmMmaMmuvxouQ5OmR7zXEMdYhPwrS+5SZ" +
                        "MtYnSXl03snCsk9YUH/5POlT41RjtcJHdohvxOsF0JokalmrRD6kuBSjlyVk" +
                        "6Z8zf9k0o/8FXJRC12bAVjZzXF88uQNJ6Y6JfdftR6bPSl21QMaKPWtZeOn0" +
                        "NSPUoy3sXee67BifO+PH8QM5A/tagchrx/GGMVOs6vMvVp2woN4U/Xtp8was" +
                        "w838GjM1AphR/udyFXpWbLKM1mlaPH0J6llfK9+iMuHvaaTSpB61pugvZZEX" +
                        "4Y81cA12yR2Z0ZWH7GFa7TPViEuEds3RR3qojS0/cGJ9nPbjXZfCCDij5UaO" +
                        "icMoe92YSENcCg1Etqffy0D0gVonoVu2Wv8w2wbZNX1GOFeSafs8j82utGii" +
                        "sZ1704IJ3j/YsTDl7ngx0FvutpHC69POvKUM5IiUNp+jPLf/9QRm2ANnphX3" +
                        "7mVpSJJKyo0tfc2mj8ay1+DF7PiSPW2owfPLuYrggKQDBryh7Km/7QrK15Cp" +
                        "w/xMxTixUSjicUjsw+TXTKaDUpHYbe1bRvtb8fzRmiFBUw1QVA8xdM3acZhc" +
                        "P5WHBrrGh/4w9rwmbMkLVKKqtff68pjV+zmyHlhxYAmP1GGyYzJKyDbzoMw5" +
                        "FfFOQrUljIduu95i6jVCHxNX0tnsnIT5UjJRebQueGJiXlXdjJL+XtU4jKrT" +
                        "+aCWSZO+5DNT4/ihBD/uJW9WDjIfqSkuG/XQtrAFEH6r44oJYAYnSb706pVo" +
                        "rdbUCIlsfF+KM0LkZ4nHDiiQDgDIE0JllCnnjpwrPzdhIChH0noZsXoai7n3" +
                        "gggXzj8Pto8pRD1FtUhc77MQKYOUu6k4w9rIqN0lVvK96Eeu7gS9ys75QOPu" +
                        "KDpPu8oL3EwBahmSHe8lDLJuB6UUyWWBgtb1uzdpyfFx7OANXBnpcfdhIKXv" +
                        "V0S+FAnwjLRYrxtsmJBJE/68SZ2RsD7K99v8NHPtI4mcCjXdfVrvaZwST4qC" +
                        "L3Qnf3emMMjXew9AoxEVEn7c19C81mHYVGHsSkbU+Wwjwa9zWeML2MTGzqaa" +
                        "crY91jUoUWah6SukW+o7wLM1uPPmpuzzozrG9Y89STGevILhh9vgnLcRSt8I" +
                        "rRay6aj3ux/TTkgUNujM5+p7X+L039dW2MVkW6EPoAkcQy7xa21yqiRKO295" +
                        "mKgUuhLCnmz3yEWEI0tLcQ/CC8L5qK1m5fBcy1yLXF/mswobIJu9rQXh7qSm" +
                        "pH8qIrPDR0N+GEjTtERXmQgAmCf9nYGuXDSQqp8X0trVBgl2s/+3hiLhM/qs" +
                        "mrRn+CMcNiqsinC0VTuDV/ImdQ/BKiiJQSuPTTxJ9S+e7eraOrevMmZ1jhlv" +
                        "jb+x4q2zTy4XC8M5BUbfnxrA7QaijiqNVxXk5XczJ+Yw6+izo8OBFkBgaCql" +
                        "tY7Wkg8iYKP3UEdyEloxvQ0VI1kO5XQHzS9knSC/q0gmxTCo+QzRBNV0xL+6" +
                        "PyJPWdy7p8cBTJMefs0yznrs5zfO0tuqkhXqMJdKSV8D5hMWUyi7f6dszCSM" +
                        "s5FUM+oVpwBdpIJb9l+ufiDYSzyspGgKhkehNYXphPf0MJNJLSpHhxH+7PTb" +
                        "LDtzRw7K5KNRJm8m/YBTAjvtzcTQk+AydnwDqerY1Y2o4SXLcRPzI6+UpiET" +
                        "1hkuLodSl9wONztaedHRiYK5eF5eYBfrSd6QjirIr4OGmADIYeLw50m9WLQh" +
                        "R53blAbQd+U2FvaGOs/SotSlZMKIJQtOcuijgp/1lm5kt03oazPmwKUNlgW9" +
                        "gy3GPVwpYufw6nR49zzwzWRQc0PNDtz126hru6t4rE/j/rvUk7wjHSJ2i/2v" +
                        "EyqgAYWMJ1kZ+UbKtvzPuD9ELkJfySTbsXE8X7lzBRE6OTj8x4w6Lq68xnQ4" +
                        "w5NSGc3xp1O+zfhDT3+nEWuZFOfbQESPrf2JltMHWkELOcUskO2ETi7KNCJN" +
                        "0tYo5OwZ1Myer8rEQ2hy+XPV4zL87pWb6ohg52ngC+8IhXz/uKtsha9tZW/F" +
                        "BXbW/vHdnAktnV5b+bgYiJWAzjZMyll4hOjMadH5QQX8PrW9yapGpazCJ2EQ" +
                        "x2B+6cYob7qg/rWwQea8mflW6ieBzfqx7VOPQIi1N4nrhbWNuTs0kcwcR8N8" +
                        "Rme8Itl33R7uwMevlzfPbGhQbQ9/BLryDqIdVTBD10a2Cx4de/P186Dv6CZA" +
                        "qs14WsAvLRTBrxCnVO2u+17bsQVdqCPinhiOP66yjIXzQe2sH2OXrjVMfyp9" +
                        "arbKGazOW3NbODtnvK9OV5zY1kLH/B1V7H64qVO/cUjnliih7KeA0Ag1cAth" +
                        "xHCrKGqsbuDZjdlvhJt3RLgpJKhbpsL3IGI94gyFkgZtAQwVqv7Y6KZ96vlP" +
                        "bjSH9P6eDM9yxxrQuZOVnYcfXy6lz21vGXo3UCRBeW63el0+pSuTqzB4i0Bs" +
                        "qAbEKYEIx9LMCJ4UqXWd+fIr56i9jPHlfRWtdEaeTip5Pa6qpFhSvjWxruJM" +
                        "YVZnkUrhydLy6N0cbaXUSswGz5KlSPDn7dH8liIaRYEtnIVYjP7WqoiLVqxO" +
                        "IK/le/GrT5MnZXhvcpht6CRZIcFWBnkCBk/TUu7vcf5QQ8FQ0M4IIQBwQPI7" +
                        "NVy/qAaYt5WTvScKaaPt4oX0cLF0Uvvhh/9YAgZxHVGhPbVFy7RSxRnxFwgP" +
                        "euC4F6oXu9QcBLmBkVGApYQRXlOpKZm17qaY+ZS5NuX5iA6CW2xHBtGm9BwP" +
                        "CAU3MaA5DCgLXT6nFETixkkaEVRYCrFNrPq0FBhvL2+SPyoDZ0lH2w5PXomm" +
                        "ze6L1BW3xyYwh3tKeUkRRWzlSk8q8hLVuRxeKeKJhYHjYO7WzuSgprPV76EB" +
                        "sXBpI2LLJvkeixf9m8O49M8PPuifpnt4XEPb6OkyEwyIviEI4+XYSlssOyhq" +
                        "R3lpaZn0yVx2pou5XxOrrniP68voHeEn6lF6Dndno5Ibo8MLLc0nGNElqexP" +
                        "N+v9drDFlkqGCu3NMThmtIcKyqfGYGB5JExgthvchTEBcfaW8lHgcVLAZuxy" +
                        "J0xxSGncTwqkpw/XN+ufsLb24ENjqVxRrmhI/2K2EDX3ffQpGUdMXZ9Pan6H" +
                        "cnrQPlZzVDlpVbHWUlvaPc4Zp0kgwmU119Yluj3jYR14xlR7SjuMYJn3N60J" +
                        "Z13nvBnyNNPlgK4AlXI31uSRsLmOO3AqKL6T0Rx/tTpaaJIJvrZNYr1eHjIG" +
                        "eEv4Y/72KyMcZQQAQOil382f9bz+m42dLe1dRBxdvZzsXe46u9p4OyGt7927" +
                        "Z3teD6zEYFaDVoC/Y+9w1yY53flzLH/HXoJLDID/sS9G4h+5++f1Tyn8V8rF" +
                        "Y43xJ0LIP4XpXxEXP/8rPyEIiH93Gv7KudjG6z9x2Mj/z1/nV+TF/rH+jKT4" +
                        "7TRgEGKSH7cRn1/O5+/kQ/Gjv/8CqVZ6XvkMAAA="
                ),
            proguard =
                """
                    -keep class test.pkg.BytecodeApi {
                        <init>();
                        <init>(int);
                        <init>(int, int, kotlin.jvm.internal.DefaultConstructorMarker);
                        public int acceptValueClass-CuXPRBQ(int);
                        public int getX();
                        public int publishedHelper();
                        public void withDefaults(int, java.lang.String);
                        public static void withDefaults${"$"}default(test.pkg.BytecodeApi, int, java.lang.String, int, java.lang.Object);
                    }
                    -keep class test.pkg.PublishedInternalClass {
                        <init>();
                        public void helper();
                    }
                    -keep class test.pkg.UserId {
                        public static test.pkg.UserId box-impl(int);
                        public static int constructor-impl(int);
                        public boolean equals(java.lang.Object);
                        public int getRaw();
                        public int hashCode();
                        public java.lang.String toString();
                        public int unbox-impl();
                    }
                """,
        )
    }

    @Test
    fun `Signature file filters kotlin-only items and emits enum synthetics`() {
        check(
            extraArguments = proguardFormat2Arguments,
            signatureSources =
                arrayOf(
                    """
                        // Signature format: 5.0
                        package test.pkg {
                          public typealias Alias = String;
                          public enum Mode {
                            enum_constant public static final test.pkg.Mode FAST;
                          }
                          public class Service {
                            ctor public Service();
                            method @BytecodeOnly public static void call${"$"}default(test.pkg.Service, int, int, Object);
                            method @InaccessibleFromJava public void kotlinAndBytecode();
                            method @KotlinOnly public void kotlinOnlyName();
                            method @InaccessibleFromKotlin public void renamedJvmName();
                          }
                        }
                    """
                ),
            proguard =
                """
                    -keep class test.pkg.Mode {
                        public static test.pkg.Mode valueOf(java.lang.String);
                        public static test.pkg.Mode[] values();
                        public static test.pkg.Mode FAST;
                    }
                    -keep class test.pkg.Service {
                        <init>();
                        public static void call${"$"}default(test.pkg.Service, int, int, java.lang.Object);
                        public void kotlinAndBytecode();
                        public void renamedJvmName();
                    }
                """,
        )
    }
}
