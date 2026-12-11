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
import com.android.tools.metalava.model.AdditionalOverrides
import com.android.tools.metalava.model.text.CustomizableProperty.Companion.ADD_ADDITIONAL_OVERRIDES
import com.android.tools.metalava.model.text.FileFormat
import com.android.tools.metalava.testing.java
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
}
