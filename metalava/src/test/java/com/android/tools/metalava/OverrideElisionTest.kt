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

package com.android.tools.metalava

import com.android.tools.lint.checks.infrastructure.TestFile
import com.android.tools.metalava.cli.signature.ARG_USE_SAME_FORMAT_AS
import com.android.tools.metalava.model.AdditionalOverrides
import com.android.tools.metalava.model.provider.Capability
import com.android.tools.metalava.model.testing.RequiresCapabilities
import com.android.tools.metalava.model.text.CustomizableProperty.Companion.ADD_ADDITIONAL_OVERRIDES
import com.android.tools.metalava.model.text.FileFormat
import com.android.tools.metalava.testing.java
import com.android.tools.metalava.testing.kotlin
import org.junit.Test

/** End-to-end tests for minimal override elision and stub compilation from signature files. */
class OverrideElisionTest : DriverTest() {

    /** Return a copy of [base] with `add-additional-overrides=minimal`. */
    private fun minimalFormat(base: FileFormat = FileFormat.V5): FileFormat =
        base.buildCopy { this[ADD_ADDITIONAL_OVERRIDES] = AdditionalOverrides.MINIMAL }

    /**
     * Check that generating a signature from [sourceFiles] produces [expectedApiSignature], and
     * when [checkCompilation] is `true`, also generate and compile stubs directly from that
     * signature to prove the elided signature compiles.
     */
    private fun checkOverrideElision(
        sourceFiles: Array<TestFile>,
        expectedApiSignature: String,
        format: FileFormat = FileFormat.V2,
        checkCompilation: Boolean = false,
        javaLanguageLevel: String? = null,
    ) {
        val minimal = minimalFormat(format)
        check(
            format = minimal,
            sourceFiles = sourceFiles,
            expectedApiSignature = expectedApiSignature,
            javaLanguageLevel = javaLanguageLevel,
        )

        if (checkCompilation) {
            val trimmed = expectedApiSignature.trimIndent()
            val signatureWithHeader =
                if (trimmed.startsWith(FileFormat.SIGNATURE_FORMAT_PREFIX)) {
                    trimmed
                } else {
                    minimal.header() + trimmed
                }
            check(
                format = minimal,
                signatureSources = arrayOf(signatureWithHeader),
                checkCompilation = true,
                javaLanguageLevel = javaLanguageLevel,
            )
        }
    }

    @Test
    fun `Elides Object methods on classes implementing interfaces but keeps visible abstract superclass overrides`() {
        checkOverrideElision(
            checkCompilation = true,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            public interface ObjectLikeInterface {
                                @Override
                                boolean equals(Object other);

                                @Override
                                int hashCode();

                                @Override
                                String toString();
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public class InterfaceImpl implements ObjectLikeInterface {
                                public InterfaceImpl() {}

                                @Override
                                public boolean equals(Object other) { return false; }

                                @Override
                                public int hashCode() { return 0; }

                                @Override
                                public String toString() { return ""; }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            abstract class HiddenAbstractBase {
                                @Override
                                public abstract String toString();
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public class SubOfHiddenAbstract extends HiddenAbstractBase {
                                public SubOfHiddenAbstract() {}

                                @Override
                                public String toString() { return ""; }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public abstract class VisibleAbstractBase {
                                public VisibleAbstractBase() {}

                                @Override
                                public abstract String toString();
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public class SubOfVisibleAbstract extends VisibleAbstractBase {
                                public SubOfVisibleAbstract() {}

                                @Override
                                public String toString() { return ""; }
                            }
                        """
                    ),
                ),
            expectedApiSignature =
                """
                    package test.pkg {
                      public class InterfaceImpl implements test.pkg.ObjectLikeInterface {
                        ctor public InterfaceImpl();
                      }
                      public interface ObjectLikeInterface {
                        method public boolean equals(Object);
                        method public int hashCode();
                        method public String toString();
                      }
                      public class SubOfHiddenAbstract {
                        ctor public SubOfHiddenAbstract();
                      }
                      public class SubOfVisibleAbstract extends test.pkg.VisibleAbstractBase {
                        ctor public SubOfVisibleAbstract();
                        method public String toString();
                      }
                      public abstract class VisibleAbstractBase {
                        ctor public VisibleAbstractBase();
                        method public abstract String toString();
                      }
                    }
                """,
        )
    }

    @Test
    fun `Elides single interface default override on final, enum, and record classes but keeps on non-final classes and conflicts`() {
        checkOverrideElision(
            checkCompilation = true,
            format = FileFormat.V6,
            javaLanguageLevel = "16",
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            public interface DefaultA {
                                default void foo() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public interface DefaultB {
                                default void foo() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public interface AbstractC {
                                void foo();
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public final class FinalSingleDefault implements DefaultA {
                                public FinalSingleDefault() {}
                                @Override
                                public void foo() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public class OpenSingleDefault implements DefaultA {
                                public OpenSingleDefault() {}
                                @Override
                                public void foo() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public final class FinalConflictingDefaults implements DefaultA, DefaultB {
                                public FinalConflictingDefaults() {}
                                @Override
                                public void foo() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public final class FinalDefaultAndAbstract implements DefaultA, AbstractC {
                                public FinalDefaultAndAbstract() {}
                                @Override
                                public void foo() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public enum EnumSingleDefault implements DefaultA {
                                INSTANCE;
                                @Override
                                public void foo() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public enum EnumConflictingDefaults implements DefaultA, DefaultB {
                                INSTANCE;
                                @Override
                                public void foo() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public record RecordSingleDefault(int x) implements DefaultA {
                                @Override
                                public void foo() {}
                                @Override
                                public String toString() { return ""; }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public record RecordConflictingDefaults(int x) implements DefaultA, DefaultB {
                                @Override
                                public void foo() {}
                            }
                        """
                    ),
                ),
            expectedApiSignature =
                """
                    package test.pkg {
                      public interface AbstractC {
                        method public void foo();
                      }
                      public interface DefaultA {
                        method public default void foo();
                      }
                      public interface DefaultB {
                        method public default void foo();
                      }
                      public enum EnumConflictingDefaults implements test.pkg.DefaultA test.pkg.DefaultB {
                        method public void foo();
                        enum_constant public static final test.pkg.EnumConflictingDefaults INSTANCE;
                      }
                      public enum EnumSingleDefault implements test.pkg.DefaultA {
                        enum_constant public static final test.pkg.EnumSingleDefault INSTANCE;
                      }
                      public final class FinalConflictingDefaults implements test.pkg.DefaultA test.pkg.DefaultB {
                        ctor public FinalConflictingDefaults();
                        method public void foo();
                      }
                      public final class FinalDefaultAndAbstract implements test.pkg.AbstractC test.pkg.DefaultA {
                        ctor public FinalDefaultAndAbstract();
                        method public void foo();
                      }
                      public final class FinalSingleDefault implements test.pkg.DefaultA {
                        ctor public FinalSingleDefault();
                      }
                      public class OpenSingleDefault implements test.pkg.DefaultA {
                        ctor public OpenSingleDefault();
                        method public void foo();
                      }
                      public record RecordConflictingDefaults implements test.pkg.DefaultA test.pkg.DefaultB {
                        record_component #0 x: int;
                        ctor public RecordConflictingDefaults(int);
                        method public void foo();
                        method public int x();
                      }
                      public record RecordSingleDefault implements test.pkg.DefaultA {
                        record_component #0 x: int;
                        ctor public RecordSingleDefault(int);
                        method public int x();
                      }
                    }
                """,
        )
    }

    @Test
    fun `Keeps inherited hidden implementation on final class when subclass implements conflicting interface`() {
        checkOverrideElision(
            checkCompilation = true,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            public interface DefaultA {
                                default void foo() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public interface AbstractB {
                                void foo();
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            class HiddenImpl implements DefaultA {
                                @Override
                                public void foo() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public final class FinalChild extends HiddenImpl implements AbstractB {
                                public FinalChild() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public final class FinalSingleChild extends HiddenImpl {
                                public FinalSingleChild() {}
                            }
                        """
                    ),
                ),
            expectedApiSignature =
                """
                    package test.pkg {
                      public interface AbstractB {
                        method public void foo();
                      }
                      public interface DefaultA {
                        method public default void foo();
                      }
                      public final class FinalChild implements test.pkg.AbstractB test.pkg.DefaultA {
                        ctor public FinalChild();
                        method public void foo();
                      }
                      public final class FinalSingleChild implements test.pkg.DefaultA {
                        ctor public FinalSingleChild();
                      }
                    }
                """,
        )
    }

    @Test
    fun `Interface JLS 9_4_1_3 elides multiple abstract methods but keeps default conflicts and deduplicates hierarchies`() {
        checkOverrideElision(
            checkCompilation = true,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            public interface AbstractA {
                                void m();
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public interface AbstractB {
                                void m();
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public interface BothAbstract extends AbstractA, AbstractB {
                                @Override
                                void m();
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public interface DefaultA {
                                default void m() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public interface DefaultB {
                                default void m() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public interface ConflictDefaultAbstract extends DefaultA, AbstractB {
                                @Override
                                void m();
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public interface ConflictDefaultDefault extends DefaultA, DefaultB {
                                @Override
                                default void m() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public interface ChildOfDefault extends DefaultA {
                                @Override
                                void m();
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public interface DeduplicatedSub extends DefaultA, ChildOfDefault {
                                @Override
                                void m();
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            interface HiddenMid extends DefaultA {
                                @Override
                                void m();
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public interface HiddenIntermediateConflict extends HiddenMid, AbstractB {
                                @Override
                                void m();
                            }
                        """
                    ),
                ),
            expectedApiSignature =
                """
                    package test.pkg {
                      public interface AbstractA {
                        method public void m();
                      }
                      public interface AbstractB {
                        method public void m();
                      }
                      public interface BothAbstract extends test.pkg.AbstractA test.pkg.AbstractB {
                      }
                      public interface ChildOfDefault extends test.pkg.DefaultA {
                        method public void m();
                      }
                      public interface ConflictDefaultAbstract extends test.pkg.DefaultA test.pkg.AbstractB {
                        method public void m();
                      }
                      public interface ConflictDefaultDefault extends test.pkg.DefaultA test.pkg.DefaultB {
                        method public default void m();
                      }
                      public interface DeduplicatedSub extends test.pkg.DefaultA test.pkg.ChildOfDefault {
                      }
                      public interface DefaultA {
                        method public default void m();
                      }
                      public interface DefaultB {
                        method public default void m();
                      }
                      public interface HiddenIntermediateConflict extends test.pkg.AbstractB test.pkg.DefaultA {
                        method public void m();
                      }
                    }
                """,
        )
    }

    @Test
    fun `Respects per-surface visibility when abstract superclass is only in SystemApi`() {
        val sources =
            arrayOf(
                java(
                    """
                        package test.pkg;

                        import android.annotation.SystemApi;

                        @SystemApi
                        public abstract class SystemAbstractBase {
                            public SystemAbstractBase() {}
                            @Override
                            public abstract String toString();
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;

                        public class PublicChild extends SystemAbstractBase {
                            public PublicChild() {}
                            @Override
                            public String toString() { return ""; }
                        }
                    """
                ),
            )

        val format = minimalFormat()
        val expectedPublicApi =
            """
                // Signature format: 5.0
                // - add-additional-overrides=minimal
                package test.pkg {
                  public class PublicChild {
                    ctor public PublicChild();
                  }
                }
            """
        val expectedSystemApi =
            """
                // Signature format: 5.0
                // - add-additional-overrides=minimal
                package test.pkg {
                  public class PublicChild extends test.pkg.SystemAbstractBase {
                    method public String toString();
                  }
                  public abstract class SystemAbstractBase {
                    ctor public SystemAbstractBase();
                    method public abstract String toString();
                  }
                }
            """

        // In the public API, `SystemAbstractBase` is not visible, so `PublicChild.toString()`
        // should be elided.
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            format = format,
            sourceFiles = sources,
            expectedIssues =
                "src/test/pkg/PublicChild.java:3: warning: Public class test.pkg.PublicChild stripped of unavailable superclass test.pkg.SystemAbstractBase [HiddenSuperclass]",
            expectedApiSignature = expectedPublicApi,
        )

        // In the system API delta, `SystemAbstractBase` IS visible, so `PublicChild.toString()`
        // must be emitted in `system` (since it was elided from `public`).
        check(
            apiSurface = KnownApiSurface.SYSTEM,
            format = format,
            sourceFiles = sources,
            expectedApiSignature = expectedSystemApi,
        )

        // Verify that text stubs generated from `public` alone and from `public + system` both
        // compile cleanly with javac.
        check(
            format = format,
            signatureSources = arrayOf(expectedPublicApi.trimIndent()),
            checkCompilation = true,
        )
        check(
            format = format,
            signatureSources =
                arrayOf(expectedPublicApi.trimIndent(), expectedSystemApi.trimIndent()),
            checkCompilation = true,
        )

        // In the wider module-lib API delta (which extends `system`), `PublicChild.toString()` is
        // already present in `system`, so it must not be duplicated in `module-lib`.
        check(
            apiSurface = KnownApiSurface.MODULE_LIB,
            format = format,
            sourceFiles = sources,
            expectedApiSignature = "",
        )
    }

    @Test
    fun `Does not run ApiLint on base-surface method emitted into SystemApi delta via superClassApiVariants`() {
        check(
            apiSurface = KnownApiSurface.SYSTEM,
            apiLint = "",
            format = minimalFormat(),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import android.annotation.SystemApi;

                            @SystemApi
                            public abstract class SystemAbstractBase {
                                public SystemAbstractBase() {}
                                @Override
                                public abstract String toString();
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public class PublicChild extends SystemAbstractBase {
                                public PublicChild() {}
                                // `synchronized` triggers VisiblySynchronized if linted on this
                                // surface, so zero ApiLint errors proves `ApiLint` ignores
                                // base-surface methods emitted via `superClassApiVariants`.
                                @Override
                                public synchronized String toString() { return ""; }
                            }
                        """
                    ),
                ),
            expectedIssues = "",
            expectedApiSignature =
                """
                    package test.pkg {
                      public class PublicChild extends test.pkg.SystemAbstractBase {
                        method public String toString();
                      }
                      public abstract class SystemAbstractBase {
                        ctor public SystemAbstractBase();
                        method public abstract String toString();
                      }
                    }
                """,
        )
    }

    @Test
    fun `Treats @interface supermethods as superinterfaces for JLS conflict detection`() {
        checkOverrideElision(
            checkCompilation = true,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            public @interface MyAnno {
                                String value();
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public interface DefaultValue {
                                default String value() { return ""; }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public abstract class AbstractSub implements MyAnno, DefaultValue {
                                public AbstractSub() {}
                                @Override
                                public abstract String value();
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public interface SubItf extends MyAnno, DefaultValue {
                                @Override
                                default String value() { return ""; }
                            }
                        """
                    ),
                ),
            expectedApiSignature =
                """
                    package test.pkg {
                      public abstract class AbstractSub implements test.pkg.DefaultValue test.pkg.MyAnno {
                        ctor public AbstractSub();
                        method public abstract String value();
                      }
                      public interface DefaultValue {
                        method public default String value();
                      }
                      @java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.CLASS) public @interface MyAnno {
                        method public abstract String value();
                      }
                      public interface SubItf extends test.pkg.MyAnno test.pkg.DefaultValue {
                        method public default String value();
                      }
                    }
                """,
        )
    }

    @RequiresCapabilities(Capability.KOTLIN)
    @Test
    fun `Handles Kotlin final and open classes overriding interface default methods`() {
        checkOverrideElision(
            format = FileFormat.V4,
            sourceFiles =
                arrayOf(
                    kotlin(
                        """
                            package test.pkg

                            interface KotlinDefault {
                                fun greet(): String = "hi"
                            }

                            class FinalKotlinImpl : KotlinDefault {
                                override fun greet(): String = "hello"
                            }

                            open class OpenKotlinImpl : KotlinDefault {
                                override fun greet(): String = "hello"
                            }
                        """
                    ),
                ),
            expectedApiSignature =
                """
                    package test.pkg {
                      public final class FinalKotlinImpl implements test.pkg.KotlinDefault {
                        ctor public FinalKotlinImpl();
                      }
                      public interface KotlinDefault {
                        method public default String greet();
                      }
                      public class OpenKotlinImpl implements test.pkg.KotlinDefault {
                        ctor public OpenKotlinImpl();
                        method public String greet();
                      }
                    }
                """,
        )
    }

    @Test
    fun `Keeps abstract class re-abstracting interface default alongside abstract interface`() {
        checkOverrideElision(
            checkCompilation = true,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            public interface DefaultA {
                                default void foo() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public interface AbstractB {
                                void foo();
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public abstract class AbstractChild implements DefaultA, AbstractB {
                                public AbstractChild() {}
                                @Override
                                public abstract void foo();
                            }
                        """
                    ),
                ),
            expectedApiSignature =
                """
                    package test.pkg {
                      public interface AbstractB {
                        method public void foo();
                      }
                      public abstract class AbstractChild implements test.pkg.AbstractB test.pkg.DefaultA {
                        ctor public AbstractChild();
                        method public abstract void foo();
                      }
                      public interface DefaultA {
                        method public default void foo();
                      }
                    }
                """,
        )
    }

    @Test
    fun `Skips elided override in deprecated intermediate superclass`() {
        val format = minimalFormat()
        val sources =
            arrayOf(
                java(
                    """
                        package test.pkg;

                        public class Base {
                            public Base() {}
                            public void foo() {}
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;

                        /** @deprecated */
                        @Deprecated
                        public class DeprecatedMid extends Base {
                            public DeprecatedMid() {}
                            @Override
                            public void foo() {}
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;

                        public class Sub extends DeprecatedMid {
                            public Sub() {}
                            @Override
                            public void foo() {}
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;

                        import android.annotation.SystemApi;

                        /** @deprecated */
                        @Deprecated
                        @SystemApi
                        public abstract class DeprecatedSystemMid {
                            public DeprecatedSystemMid() {}
                            @Override
                            public int hashCode() { return 0; }
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;

                        public class PublicSub extends DeprecatedSystemMid {
                            public PublicSub() {}
                            @Override
                            public int hashCode() { return 1; }
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;

                        public class ExplicitlyDeprecatedMethodMid extends Base {
                            public ExplicitlyDeprecatedMethodMid() {}
                            /** @deprecated */
                            @Deprecated
                            @Override
                            public void foo() {}
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;

                        public class UndeprecatingSub extends ExplicitlyDeprecatedMethodMid {
                            public UndeprecatingSub() {}
                            @Override
                            public void foo() {}
                        }
                    """
                ),
            )

        val expectedPublicApi =
            """
                // Signature format: 5.0
                // - add-additional-overrides=minimal
                package test.pkg {
                  public class Base {
                    ctor public Base();
                    method public void foo();
                  }
                  @Deprecated public class DeprecatedMid extends test.pkg.Base {
                    ctor @Deprecated public DeprecatedMid();
                  }
                  public class ExplicitlyDeprecatedMethodMid extends test.pkg.Base {
                    ctor public ExplicitlyDeprecatedMethodMid();
                    method @Deprecated public void foo();
                  }
                  public class PublicSub {
                    ctor public PublicSub();
                  }
                  public class Sub extends test.pkg.DeprecatedMid {
                    ctor public Sub();
                  }
                  public class UndeprecatingSub extends test.pkg.ExplicitlyDeprecatedMethodMid {
                    ctor public UndeprecatingSub();
                    method public void foo();
                  }
                }
            """
        val expectedSystemApi =
            """
                // Signature format: 5.0
                // - add-additional-overrides=minimal
                package test.pkg {
                  @Deprecated public abstract class DeprecatedSystemMid {
                    ctor @Deprecated public DeprecatedSystemMid();
                  }
                  public class PublicSub extends test.pkg.DeprecatedSystemMid {
                  }
                }
            """

        check(
            apiSurface = KnownApiSurface.PUBLIC,
            format = format,
            sourceFiles = sources,
            expectedIssues =
                "src/test/pkg/PublicSub.java:3: warning: Public class test.pkg.PublicSub stripped of unavailable superclass test.pkg.DeprecatedSystemMid [HiddenSuperclass]",
            expectedApiSignature = expectedPublicApi,
        )

        // Neither `DeprecatedSystemMid.hashCode()` nor `PublicSub.hashCode()` should appear in the
        // system API delta because `DeprecatedSystemMid.hashCode()` is elided against
        // `Object.hashCode()`.
        check(
            apiSurface = KnownApiSurface.SYSTEM,
            format = format,
            sourceFiles = sources,
            expectedApiSignature = expectedSystemApi,
        )

        check(
            format = format,
            signatureSources =
                arrayOf(expectedPublicApi.trimIndent(), expectedSystemApi.trimIndent()),
            checkCompilation = true,
        )
    }

    @Test
    fun `Keeps SystemApi override when deprecated public superclass emits method in public`() {
        val format = minimalFormat()
        val sources =
            arrayOf(
                java(
                    """
                        package test.pkg;

                        import android.annotation.SystemApi;

                        @SystemApi
                        public class SystemGrandParent {
                            public SystemGrandParent() {}
                            public void foo() {}
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;

                        /** @deprecated */
                        @Deprecated
                        public class PublicMid extends SystemGrandParent {
                            public PublicMid() {}
                            @Override
                            public void foo() {}
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;

                        import android.annotation.SystemApi;

                        @SystemApi
                        public class SystemSub extends PublicMid {
                            public SystemSub() {}
                            @Override
                            public void foo() {}
                        }
                    """
                ),
            )

        val expectedPublicApi =
            """
                // Signature format: 5.0
                // - add-additional-overrides=minimal
                package test.pkg {
                  @Deprecated public class PublicMid {
                    ctor @Deprecated public PublicMid();
                    method @Deprecated public void foo();
                  }
                }
            """
        // `PublicMid.foo()` is emitted as `@Deprecated` in `public`, so `SystemSub.foo()` (not
        // deprecated) must be retained in `system` rather than elided against `SystemGrandParent`.
        val expectedSystemApi =
            """
                // Signature format: 5.0
                // - add-additional-overrides=minimal
                package test.pkg {
                  @Deprecated public class PublicMid extends test.pkg.SystemGrandParent {
                  }
                  public class SystemGrandParent {
                    ctor public SystemGrandParent();
                    method public void foo();
                  }
                  public class SystemSub extends test.pkg.PublicMid {
                    ctor public SystemSub();
                    method public void foo();
                  }
                }
            """

        check(
            apiSurface = KnownApiSurface.PUBLIC,
            format = format,
            sourceFiles = sources,
            expectedIssues =
                "src/test/pkg/PublicMid.java:5: warning: Public class test.pkg.PublicMid stripped of unavailable superclass test.pkg.SystemGrandParent [HiddenSuperclass]",
            expectedApiSignature = expectedPublicApi,
        )

        check(
            apiSurface = KnownApiSurface.SYSTEM,
            format = format,
            sourceFiles = sources,
            expectedApiSignature = expectedSystemApi,
        )

        check(
            format = format,
            signatureSources =
                arrayOf(expectedPublicApi.trimIndent(), expectedSystemApi.trimIndent()),
            checkCompilation = true,
        )
    }

    @Test
    fun `Format 6_0 add-additional-overrides defaults to minimal, honors --format-defaults, and preserves explicit yes`() {
        val sources =
            arrayOf(
                java(
                    """
                        package test.pkg;

                        public interface ObjectLikeInterface {
                            String toString();
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;

                        public class InterfaceImpl implements ObjectLikeInterface {
                            public InterfaceImpl() {}
                            @Override
                            public String toString() { return ""; }
                        }
                    """
                ),
            )

        // Format 6.0 without --format-defaults defaults to add-additional-overrides=minimal.
        check(
            format = FileFormat.V6,
            sourceFiles = sources,
            expectedApiSignature =
                """
                    // Signature format: 6.0
                    package test.pkg {
                      public class InterfaceImpl implements test.pkg.ObjectLikeInterface {
                        ctor public InterfaceImpl();
                      }
                      public interface ObjectLikeInterface {
                        method public String toString();
                      }
                    }
                """,
        )

        // Format 6.0 with --format-defaults add-additional-overrides=yes retains Object
        // overrides without emitting add-additional-overrides in the header.
        check(
            format = FileFormat.V6,
            extraArguments = arrayOf("--format-defaults", "add-additional-overrides=yes"),
            sourceFiles = sources,
            expectedApiSignature =
                """
                    // Signature format: 6.0
                    package test.pkg {
                      public class InterfaceImpl implements test.pkg.ObjectLikeInterface {
                        ctor public InterfaceImpl();
                        method public String toString();
                      }
                      public interface ObjectLikeInterface {
                        method public String toString();
                      }
                    }
                """,
        )

        // --use-same-format-as a 6.0:style=java file without explicit add-additional-overrides
        // defaults to minimal even when --format-defaults add-additional-overrides=minimal is
        // passed.
        val implicitV6File =
            temporaryFolder.newFile("implicit-v6.txt").apply {
                writeText("// Signature format: 6.0\n// - style=java\n")
            }
        check(
            extraArguments =
                arrayOf(
                    ARG_USE_SAME_FORMAT_AS,
                    implicitV6File.path,
                    "--format-defaults",
                    "add-additional-overrides=minimal",
                ),
            sourceFiles = sources,
            expectedApiSignature =
                """
                    // Signature format: 6.0
                    // - style=java
                    package test.pkg {
                      public class InterfaceImpl implements test.pkg.ObjectLikeInterface {
                        ctor public InterfaceImpl();
                      }
                      public interface ObjectLikeInterface {
                        method public String toString();
                      }
                    }
                """,
        )

        // --use-same-format-as a 6.0:style=java file with explicit add-additional-overrides=yes
        // preserves yes behavior and header property even with --format-defaults minimal.
        val explicitYesV6File =
            temporaryFolder.newFile("explicit-yes-v6.txt").apply {
                writeText(
                    """
                        // Signature format: 6.0
                        // - style=java
                        // - add-additional-overrides=yes
                    """
                        .trimIndent() + "\n"
                )
            }
        check(
            extraArguments =
                arrayOf(
                    ARG_USE_SAME_FORMAT_AS,
                    explicitYesV6File.path,
                    "--format-defaults",
                    "add-additional-overrides=minimal",
                ),
            sourceFiles = sources,
            expectedApiSignature =
                """
                    // Signature format: 6.0
                    // - style=java
                    // - add-additional-overrides=yes
                    package test.pkg {
                      public class InterfaceImpl implements test.pkg.ObjectLikeInterface {
                        ctor public InterfaceImpl();
                        method public String toString();
                      }
                      public interface ObjectLikeInterface {
                        method public String toString();
                      }
                    }
                """,
        )
    }

    @Test
    fun `Retains Javadoc-only deprecated overrides of non-deprecated methods and elides duplicate deprecated overrides`() {
        checkOverrideElision(
            checkCompilation = true,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            public class Parent {
                                public Parent() {}
                                public void active() {}

                                /** @deprecated Use something else. */
                                @Deprecated
                                public void annotationDeprecated() {}

                                /** @deprecated Use something else. */
                                public void javadocDeprecated() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public class Child extends Parent {
                                public Child() {}

                                /** @deprecated Use something else. */
                                @Override
                                public void active() {}

                                /** @deprecated Use something else. */
                                @Override
                                public void annotationDeprecated() {}

                                /** @deprecated Use something else. */
                                @Override
                                public void javadocDeprecated() {}

                                /** @deprecated Use something else. */
                                @Override
                                public String toString() { return ""; }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            /** @deprecated Use something else. */
                            public class DeprecatedChild extends Parent {
                                public DeprecatedChild() {}

                                /** @deprecated Use something else. */
                                @Override
                                public void active() {}
                            }
                        """
                    ),
                ),
            // TODO(b/319838410): Child should retain active() and toString() (newly deprecated via
            // Javadoc) and elide annotationDeprecated() and javadocDeprecated() (already deprecated
            // in Parent).
            expectedApiSignature =
                """
                    package test.pkg {
                      public class Child extends test.pkg.Parent {
                        ctor public Child();
                        method @Deprecated public void annotationDeprecated();
                        method @Deprecated public void javadocDeprecated();
                      }
                      @Deprecated public class DeprecatedChild extends test.pkg.Parent {
                        ctor @Deprecated public DeprecatedChild();
                      }
                      public class Parent {
                        ctor public Parent();
                        method public void active();
                        method @Deprecated public void annotationDeprecated();
                        method @Deprecated public void javadocDeprecated();
                      }
                    }
                """,
        )
    }
}
