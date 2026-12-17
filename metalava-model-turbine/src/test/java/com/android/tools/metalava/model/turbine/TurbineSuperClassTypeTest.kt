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

package com.android.tools.metalava.model.turbine

import com.android.tools.metalava.model.VariableTypeItem
import com.android.tools.metalava.model.provider.InputFormat
import com.android.tools.metalava.model.testing.SupportedInputFormats
import com.android.tools.metalava.model.testsuite.BaseModelTest
import com.android.tools.metalava.testing.java
import kotlin.test.assertEquals
import kotlin.test.assertSame
import org.junit.Test

/**
 * Tests for [TurbineClassBuilder.stripSynthesizedOuterArguments], ensuring synthesized outer class
 * type arguments are stripped only for omitted enclosing ancestors while explicit subclass
 * qualifiers (including same-simple-name cross-package, nested shadowing, and 3-level generic or
 * non-generic intermediate qualifiers) retain their canonicalized arguments.
 */
@SupportedInputFormats(InputFormat.JAVA)
class TurbineSuperClassTypeTest : BaseModelTest() {

    @Test
    fun `Test explicit cross-package same-name subclass outer qualifier`() {
        runCodebaseTest(
            inputSet(
                java(
                    """
                        package p1;
                        public class Outer<T> {
                            public Outer() {}
                            public class Inner {
                                public Inner() {}
                            }
                        }
                    """
                ),
                java(
                    """
                        package p2;
                        public class Outer extends p1.Outer<String> {
                            public Outer() {}
                        }
                    """
                ),
                java(
                    """
                        package p2;
                        public class Host {
                            public Host() {}
                            public class CrossPkgSub extends Outer.Inner {
                                public CrossPkgSub(Outer o) { o.super(); }
                            }
                        }
                    """
                ),
                java(
                    """
                        package p2;
                        public class EnclosingSub extends p1.Outer<Integer> {
                            public EnclosingSub() {}
                            public class SubViaSameName extends Outer.Inner {
                                public SubViaSameName(Outer o) { o.super(); }
                            }
                        }
                    """
                ),
            ),
        ) {
            val outer = codebase.assertClass("p1.Outer")
            val inner = codebase.assertClass("p1.Outer.Inner")
            val outerT = outer.typeParameterList.single()

            assertEquals(
                mapOf(outerT to "java.lang.String"),
                codebase.assertClass("p2.Host.CrossPkgSub").mapTypeVariables(inner).mapValues {
                    it.value.toTypeString()
                },
            )
            assertEquals(
                mapOf(outerT to "java.lang.String"),
                codebase
                    .assertClass("p2.EnclosingSub.SubViaSameName")
                    .mapTypeVariables(inner)
                    .mapValues { it.value.toTypeString() },
            )
        }
    }

    @Test
    fun `Test explicit differing host and package prefix outer qualifier`() {
        runCodebaseTest(
            inputSet(
                java(
                    """
                        package p1;
                        public class Host1 {
                            public Host1() {}
                            public static class Outer<T> {
                                public Outer() {}
                                public class Inner {
                                    public Inner() {}
                                }
                            }
                        }
                    """
                ),
                java(
                    """
                        package p2;
                        public class Host2 {
                            public Host2() {}
                            public static class Outer extends p1.Host1.Outer<String> {
                                public Outer() {}
                            }
                        }
                    """
                ),
                java(
                    """
                        package p3;
                        public class Outer extends p1.Host1.Outer<String> {
                            public Outer() {}
                        }
                    """
                ),
                java(
                    """
                        package p2;
                        public class EnclosingHostSub extends p1.Host1.Outer<Integer> {
                            public EnclosingHostSub() {}
                            public class SubViaHost2 extends Host2.Outer.Inner {
                                public SubViaHost2(Host2.Outer o) { o.super(); }
                            }
                            public class SubViaPkgPrefix extends p3.Outer.Inner {
                                public SubViaPkgPrefix(p3.Outer o) { o.super(); }
                            }
                        }
                    """
                ),
            ),
        ) {
            val host1Outer = codebase.assertClass("p1.Host1.Outer")
            val host1Inner = codebase.assertClass("p1.Host1.Outer.Inner")
            val host1T = host1Outer.typeParameterList.single()

            assertEquals(
                mapOf(host1T to "java.lang.String"),
                codebase
                    .assertClass("p2.EnclosingHostSub.SubViaHost2")
                    .mapTypeVariables(host1Inner)
                    .mapValues { it.value.toTypeString() },
            )
            assertEquals(
                mapOf(host1T to "java.lang.String"),
                codebase
                    .assertClass("p2.EnclosingHostSub.SubViaPkgPrefix")
                    .mapTypeVariables(host1Inner)
                    .mapValues { it.value.toTypeString() },
            )
        }
    }

    @Test
    fun `Test nested shadowing subclass outer qualifier`() {
        runCodebaseTest(
            inputSet(
                java(
                    """
                        package p1;
                        public class Outer<T> {
                            public Outer() {}
                            public class Inner {
                                public Inner() {}
                            }
                        }
                    """
                ),
                java(
                    """
                        package p1;
                        public class Grand<A> {
                            public Grand() {}
                            public class Mid<B> {
                                public Mid() {}
                                public class Leaf {
                                    public Leaf() {}
                                }
                            }
                        }
                    """
                ),
                java(
                    """
                        package p1;
                        public class ShadowHost {
                            public ShadowHost() {}
                            public static class Outer extends p1.Outer<String> {
                                public Outer() {}
                            }
                            public static class Mid extends p1.Grand<Float>.Mid<Double> {
                                public Mid(p1.Grand<Float> g) { g.super(); }
                            }
                            public class SubInner extends Outer.Inner {
                                public SubInner(Outer o) { o.super(); }
                            }
                            public class SubLeaf extends Mid.Leaf {
                                public SubLeaf(Mid m) { m.super(); }
                            }
                        }
                    """
                ),
                java(
                    """
                        package p1;
                        public class SubGrand<A> extends Grand<A> {
                            public SubGrand() {}
                            public class Mid extends Grand<A>.Mid<String> {
                                public Mid() {}
                            }
                            public class SubLeaf extends Mid.Leaf {
                                public SubLeaf(Mid m) { m.super(); }
                            }
                        }
                    """
                ),
                java(
                    """
                        package p2;
                        public class ShadowingEnclosingGrand extends p1.Grand<String> {
                            public ShadowingEnclosingGrand() {}
                            public class Mid<B> extends p1.Grand<Float>.Mid<B> {
                                public Mid(p1.Grand<Float> g) { g.super(); }
                            }
                            public class SubLeaf extends Mid<Double>.Leaf {
                                public SubLeaf(Mid<Double> m) { m.super(); }
                            }
                        }
                    """
                ),
            ),
        ) {
            val outer = codebase.assertClass("p1.Outer")
            val inner = codebase.assertClass("p1.Outer.Inner")
            val outerT = outer.typeParameterList.single()

            val grand = codebase.assertClass("p1.Grand")
            val mid = codebase.assertClass("p1.Grand.Mid")
            val leaf = codebase.assertClass("p1.Grand.Mid.Leaf")
            val grandA = grand.typeParameterList.single()
            val midB = mid.typeParameterList.single()

            assertEquals(
                mapOf(outerT to "java.lang.String"),
                codebase.assertClass("p1.ShadowHost.SubInner").mapTypeVariables(inner).mapValues {
                    it.value.toTypeString()
                },
            )
            assertEquals(
                mapOf(grandA to "java.lang.Float", midB to "java.lang.Double"),
                codebase.assertClass("p1.ShadowHost.SubLeaf").mapTypeVariables(leaf).mapValues {
                    it.value.toTypeString()
                },
            )

            val subGrand = codebase.assertClass("p1.SubGrand")
            val subGrandA = subGrand.typeParameterList.single()
            val subGrandLeafMap = codebase.assertClass("p1.SubGrand.SubLeaf").mapTypeVariables(leaf)
            assertSame(subGrandA, (subGrandLeafMap[grandA] as VariableTypeItem).asTypeParameter)
            assertEquals("java.lang.String", subGrandLeafMap[midB]?.toTypeString())

            // When an enclosing class extending `Grand<String>` declares its own shadowing
            // `Mid<B> extends Grand<Float>.Mid<B>`, `SubLeaf extends Mid<Double>.Leaf` must
            // preserve `Grand<Float>` rather than stripping it and inheriting `Grand<String>`.
            val shadowingGrandLeaf = codebase.assertClass("p2.ShadowingEnclosingGrand.SubLeaf")
            assertEquals(
                "p1.Grand<java.lang.Float>.Mid<java.lang.Double>.Leaf",
                shadowingGrandLeaf.superClassType?.toTypeString(),
            )
            assertEquals(
                mapOf(grandA to "java.lang.Float", midB to "java.lang.Double"),
                shadowingGrandLeaf.mapTypeVariables(leaf).mapValues { it.value.toTypeString() },
            )
        }
    }

    @Test
    fun `Test 3-level cross-package generic and non-generic intermediate subclass qualifiers`() {
        runCodebaseTest(
            inputSet(
                java(
                    """
                        package p1;
                        public class Grand<A> {
                            public Grand() {}
                            public class Mid<B> {
                                public Mid() {}
                                public class Leaf {
                                    public Leaf() {}
                                }
                            }
                            public class PlainMid {
                                public PlainMid() {}
                                public class PlainLeaf {
                                    public PlainLeaf() {}
                                }
                            }
                        }
                    """
                ),
                java(
                    """
                        package p2;
                        public class Mid<B> extends p1.Grand<Float>.Mid<B> {
                            public Mid(p1.Grand<Float> g) { g.super(); }
                        }
                    """
                ),
                java(
                    """
                        package p2;
                        public class Host {
                            public Host() {}
                            public static class PlainMid extends p1.Grand<Float>.PlainMid {
                                public PlainMid(p1.Grand<Float> g) { g.super(); }
                            }
                            public class GenericMidSub extends Mid<Double>.Leaf {
                                public GenericMidSub(Mid<Double> m) { m.super(); }
                            }
                            public class PlainMidSub extends PlainMid.PlainLeaf {
                                public PlainMidSub(PlainMid m) { m.super(); }
                            }
                        }
                    """
                ),
            ),
        ) {
            val grand = codebase.assertClass("p1.Grand")
            val mid = codebase.assertClass("p1.Grand.Mid")
            val leaf = codebase.assertClass("p1.Grand.Mid.Leaf")
            val plainLeaf = codebase.assertClass("p1.Grand.PlainMid.PlainLeaf")
            val grandA = grand.typeParameterList.single()
            val midB = mid.typeParameterList.single()

            assertEquals(
                mapOf(grandA to "java.lang.Float", midB to "java.lang.Double"),
                codebase.assertClass("p2.Host.GenericMidSub").mapTypeVariables(leaf).mapValues {
                    it.value.toTypeString()
                },
            )
            assertEquals(
                mapOf(grandA to "java.lang.Float"),
                codebase.assertClass("p2.Host.PlainMidSub").mapTypeVariables(plainLeaf).mapValues {
                    it.value.toTypeString()
                },
            )
        }
    }

    @Test
    fun `Test omitted enclosing ancestors are stripped while explicit intermediate qualifiers are preserved`() {
        runCodebaseTest(
            inputSet(
                java(
                    """
                        package p1;
                        public class Grand<A> {
                            public Grand() {}
                            public class Mid<B> {
                                public Mid() {}
                                public class Leaf {
                                    public Leaf() {}
                                }
                                public class DirectMidSubLeaf extends Mid<Double>.Leaf {
                                    public DirectMidSubLeaf(Mid<Double> m) { m.super(); }
                                }
                                public class DirectSubMid extends Mid<Double> {
                                    public DirectSubMid() {}
                                }
                            }
                        }
                    """
                ),
                java(
                    """
                        package p1;
                        public class DirectPartialSubGrand extends Grand<String> {
                            public DirectPartialSubGrand() {}
                            public class PartialSubLeaf extends Mid<Double>.Leaf {
                                public PartialSubLeaf(Mid<Double> m) { m.super(); }
                            }
                        }
                    """
                ),
                java(
                    """
                        package p1;
                        public class BaseWithPrivateMid {
                            public BaseWithPrivateMid() {}
                            private static class Mid<B> {}
                        }
                    """
                ),
                java(
                    """
                        package p1;
                        public class OuterWithPrivateSuperMid extends Grand<String> {
                            public OuterWithPrivateSuperMid() {}
                            public class Inner extends BaseWithPrivateMid {
                                public Inner() {}
                                public class SubLeaf extends Mid<Double>.Leaf {
                                    public SubLeaf(Mid<Double> m) { m.super(); }
                                }
                            }
                        }
                    """
                ),
            ),
        ) {
            val grand = codebase.assertClass("p1.Grand")
            val mid = codebase.assertClass("p1.Grand.Mid")
            val leaf = codebase.assertClass("p1.Grand.Mid.Leaf")
            val grandA = grand.typeParameterList.single()
            val midB = mid.typeParameterList.single()

            // Direct enclosing `Mid<Double>.Leaf` should strip synthesized `Grand<String>` on
            // `superClassType` so `effectiveMapTypeVariables` resolves `Grand.A` from the enclosing
            // class, while preserving explicit `Mid<Double>`.
            val partialSubLeaf = codebase.assertClass("p1.DirectPartialSubGrand.PartialSubLeaf")
            assertEquals(
                "p1.Grand.Mid<java.lang.Double>.Leaf",
                partialSubLeaf.superClassType?.toTypeString(),
            )
            assertEquals(
                mapOf(grandA to "java.lang.String", midB to "java.lang.Double"),
                partialSubLeaf.mapTypeVariables(leaf).mapValues { it.value.toTypeString() },
            )

            // Inside `Grand<A>.Mid<B>`, `extends Mid<Double>.Leaf` should strip synthesized
            // `Grand<A>` while preserving explicit `Mid<Double>`.
            val directMidSubLeaf = codebase.assertClass("p1.Grand.Mid.DirectMidSubLeaf")
            assertEquals(
                "p1.Grand.Mid<java.lang.Double>.Leaf",
                directMidSubLeaf.superClassType?.toTypeString(),
            )
            val directMidMap = directMidSubLeaf.mapTypeVariables(leaf)
            assertSame(grandA, (directMidMap[grandA] as VariableTypeItem).asTypeParameter)
            assertEquals("java.lang.Double", directMidMap[midB]?.toTypeString())

            // Inside `Grand<A>.Mid<B>`, unqualified `extends Mid<Double>` resolves to the enclosing
            // `Mid` itself and should still strip synthesized `Grand<A>`.
            val directSubMid = codebase.assertClass("p1.Grand.Mid.DirectSubMid")
            assertEquals(
                "p1.Grand.Mid<java.lang.Double>",
                directSubMid.superClassType?.toTypeString(),
            )
            val directSubMidMap = directSubMid.mapTypeVariables(mid)
            assertSame(grandA, (directSubMidMap[grandA] as VariableTypeItem).asTypeParameter)
            assertEquals("java.lang.Double", directSubMidMap[midB]?.toTypeString())

            // An inaccessible private `Mid` in an inner superclass must not block resolving
            // `Mid` to the enclosing `Grand.Mid` when stripping synthesized `Grand<String>`.
            val privateSuperMidLeaf =
                codebase.assertClass("p1.OuterWithPrivateSuperMid.Inner.SubLeaf")
            assertEquals(
                "p1.Grand.Mid<java.lang.Double>.Leaf",
                privateSuperMidLeaf.superClassType?.toTypeString(),
            )
            assertEquals(
                mapOf(grandA to "java.lang.String", midB to "java.lang.Double"),
                privateSuperMidLeaf.mapTypeVariables(leaf).mapValues { it.value.toTypeString() },
            )
        }
    }

    @Test
    fun `Test static nested subclass preserves canonicalized outer arguments`() {
        runCodebaseTest(
            inputSet(
                java(
                    """
                        package p1;
                        public class Outer<T> {
                            public Outer() {}
                            public class Inner {
                                public Inner() {}
                            }
                        }
                    """
                ),
                java(
                    """
                        package p2;
                        public class EnclosingWithStaticSub extends p1.Outer<String> {
                            public EnclosingWithStaticSub() {}
                            public static class StaticSub extends Inner {
                                public StaticSub(EnclosingWithStaticSub e) { e.super(); }
                            }
                        }
                    """
                ),
            ),
        ) {
            val outer = codebase.assertClass("p1.Outer")
            val inner = codebase.assertClass("p1.Outer.Inner")
            val outerT = outer.typeParameterList.single()

            // A static nested class cannot resolve stripped outer arguments through
            // `containingClass`, so Turbine's canonicalized `Outer<String>` must be preserved.
            val staticSub = codebase.assertClass("p2.EnclosingWithStaticSub.StaticSub")
            assertEquals(
                "p1.Outer<java.lang.String>.Inner",
                staticSub.superClassType?.toTypeString(),
            )
            assertEquals(
                mapOf(outerT to "java.lang.String"),
                staticSub.mapTypeVariables(inner).mapValues { it.value.toTypeString() },
            )
        }
    }

    @Test
    fun `Test non-static inner subclass inside intermediate static class enum or record preserves outer arguments`() {
        runCodebaseTest(
            inputSet(
                java(
                    """
                        package p1;
                        public class Outer<T> {
                            public Outer() {}
                            public class Inner {
                                public Inner() {}
                            }
                            public class GenInner<U> {
                                public GenInner() {}
                            }
                        }
                    """
                ),
                java(
                    """
                        package p1;
                        public class Grand<A> {
                            public Grand() {}
                            public class Mid<B> {
                                public Mid() {}
                                public class Leaf {
                                    public Leaf() {}
                                }
                            }
                        }
                    """
                ),
                java(
                    """
                        package p2;
                        public class Top extends p1.Outer<String> {
                            public Top() {}
                            public static class StaticHost {
                                public StaticHost() {}
                                public class SubInner extends Inner {
                                    public SubInner(Top t) { t.super(); }
                                }
                                public class SubGenInner extends GenInner<Integer> {
                                    public SubGenInner(Top t) { t.super(); }
                                }
                            }
                            public enum EnumHost {
                                A;
                                public class EnumSubInner extends Inner {
                                    public EnumSubInner(Top t) { t.super(); }
                                }
                            }
                            public record RecordHost() {
                                public class RecordSubInner extends Inner {
                                    public RecordSubInner(Top t) { t.super(); }
                                }
                            }
                        }
                    """
                ),
                java(
                    """
                        package p2;
                        public class Top3 extends p1.Grand<Float>.Mid<Double> {
                            public Top3(p1.Grand<Float> g) { g.super(); }
                            public static class StaticHost {
                                public StaticHost() {}
                                public class SubLeaf extends Leaf {
                                    public SubLeaf(Top3 t) { t.super(); }
                                }
                            }
                        }
                    """
                ),
            ),
        ) {
            val outer = codebase.assertClass("p1.Outer")
            val inner = codebase.assertClass("p1.Outer.Inner")
            val genInner = codebase.assertClass("p1.Outer.GenInner")
            val outerT = outer.typeParameterList.single()
            val genInnerU = genInner.typeParameterList.single()

            val grand = codebase.assertClass("p1.Grand")
            val mid = codebase.assertClass("p1.Grand.Mid")
            val leaf = codebase.assertClass("p1.Grand.Mid.Leaf")
            val grandA = grand.typeParameterList.single()
            val midB = mid.typeParameterList.single()

            val staticSubInner = codebase.assertClass("p2.Top.StaticHost.SubInner")
            assertEquals(
                "p1.Outer<java.lang.String>.Inner",
                staticSubInner.superClassType?.toTypeString(),
            )
            assertEquals(
                mapOf(outerT to "java.lang.String"),
                staticSubInner.mapTypeVariables(inner).mapValues { it.value.toTypeString() },
            )

            val staticSubGenInner = codebase.assertClass("p2.Top.StaticHost.SubGenInner")
            assertEquals(
                "p1.Outer<java.lang.String>.GenInner<java.lang.Integer>",
                staticSubGenInner.superClassType?.toTypeString(),
            )
            assertEquals(
                mapOf(outerT to "java.lang.String", genInnerU to "java.lang.Integer"),
                staticSubGenInner.mapTypeVariables(genInner).mapValues { it.value.toTypeString() },
            )

            val enumSubInner = codebase.assertClass("p2.Top.EnumHost.EnumSubInner")
            assertEquals(
                "p1.Outer<java.lang.String>.Inner",
                enumSubInner.superClassType?.toTypeString(),
            )
            assertEquals(
                mapOf(outerT to "java.lang.String"),
                enumSubInner.mapTypeVariables(inner).mapValues { it.value.toTypeString() },
            )

            val recordSubInner = codebase.assertClass("p2.Top.RecordHost.RecordSubInner")
            assertEquals(
                "p1.Outer<java.lang.String>.Inner",
                recordSubInner.superClassType?.toTypeString(),
            )
            assertEquals(
                mapOf(outerT to "java.lang.String"),
                recordSubInner.mapTypeVariables(inner).mapValues { it.value.toTypeString() },
            )

            val staticSubLeaf = codebase.assertClass("p2.Top3.StaticHost.SubLeaf")
            assertEquals(
                "p1.Grand<java.lang.Float>.Mid<java.lang.Double>.Leaf",
                staticSubLeaf.superClassType?.toTypeString(),
            )
            assertEquals(
                mapOf(grandA to "java.lang.Float", midB to "java.lang.Double"),
                staticSubLeaf.mapTypeVariables(leaf).mapValues { it.value.toTypeString() },
            )
        }
    }

    @Test
    fun `Test nested inner subclass inside static host extending intermediate generic inner class`() {
        runCodebaseTest(
            inputSet(
                java(
                    """
                        package p1;
                        public class Root<X> {
                            public Root() {}
                            public class Grand<A> {
                                public Grand() {}
                                public class Mid<B> {
                                    public Mid() {}
                                    public class Leaf {
                                        public Leaf() {}
                                    }
                                }
                            }
                        }
                    """
                ),
                java(
                    """
                        package p2;
                        public class Top4 extends p1.Root<String> {
                            public Top4() {}
                            public static class StaticHost {
                                public StaticHost() {}
                                public class Inner extends Grand<Float> {
                                    public Inner(Top4 t) { t.super(); }
                                    public class SubLeaf extends Mid<Double>.Leaf {
                                        public SubLeaf(Mid<Double> m) { m.super(); }
                                    }
                                }
                            }
                        }
                    """
                ),
            ),
        ) {
            val root = codebase.assertClass("p1.Root")
            val grand = codebase.assertClass("p1.Root.Grand")
            val mid = codebase.assertClass("p1.Root.Grand.Mid")
            val leaf = codebase.assertClass("p1.Root.Grand.Mid.Leaf")
            val rootX = root.typeParameterList.single()
            val grandA = grand.typeParameterList.single()
            val midB = mid.typeParameterList.single()

            // `Inner` is inside `StaticHost`, so its `extends Grand<Float>` cannot recover
            // `Root<String>` via `containingClass` and must preserve it.
            val inner = codebase.assertClass("p2.Top4.StaticHost.Inner")
            assertEquals(
                "p1.Root<java.lang.String>.Grand<java.lang.Float>",
                inner.superClassType?.toTypeString(),
            )
            assertEquals(
                mapOf(rootX to "java.lang.String", grandA to "java.lang.Float"),
                inner.mapTypeVariables(grand).mapValues { it.value.toTypeString() },
            )

            // `SubLeaf` resolves `Mid` from its direct non-static enclosing `Inner`, so stripping
            // synthesized `Root`/`Grand` lets `ClassItem` resolve them through `Inner`'s
            // preserved `Root<String>.Grand<Float>` supertype.
            val subLeaf = codebase.assertClass("p2.Top4.StaticHost.Inner.SubLeaf")
            assertEquals(
                "p1.Root.Grand.Mid<java.lang.Double>.Leaf",
                subLeaf.superClassType?.toTypeString(),
            )
            assertEquals(
                mapOf(
                    rootX to "java.lang.String",
                    grandA to "java.lang.Float",
                    midB to "java.lang.Double",
                ),
                subLeaf.mapTypeVariables(leaf).mapValues { it.value.toTypeString() },
            )
        }
    }
}
