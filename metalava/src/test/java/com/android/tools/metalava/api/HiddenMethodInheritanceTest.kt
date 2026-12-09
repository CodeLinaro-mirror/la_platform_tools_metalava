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

package com.android.tools.metalava.api

import com.android.tools.metalava.DriverTest
import com.android.tools.metalava.KnownApiSurface
import com.android.tools.metalava.KnownConfigFiles
import com.android.tools.metalava.model.provider.Capability
import com.android.tools.metalava.model.testing.RequiresCapabilities
import com.android.tools.metalava.model.text.FileFormat
import com.android.tools.metalava.testing.KnownSourceFiles.flaggedApiSource
import com.android.tools.metalava.testing.java
import com.android.tools.metalava.testing.kotlin
import org.junit.Test

/** Tests for inheriting concrete methods from hidden superclasses in [HiddenAspectsInheritor]. */
class HiddenMethodInheritanceTest : DriverTest() {

    @RequiresCapabilities(Capability.KOTLIN)
    @Test
    fun `Inherit methods with Kotlin lambda types from hidden superclass`() {
        check(
            format = FileFormat.V5,
            extraArguments = hiddenIssues(ApiAnalysisIssues.HIDDEN_SUPERCLASS),
            sourceFiles =
                arrayOf(
                    kotlin(
                        """
                            package test.pkg

                            /** @hide */
                            class Hidden

                            /** @hide */
                            open class HiddenSuper {
                                fun publicLambda(action: (String) -> Int) {}
                                fun hiddenReceiver(action: Hidden.() -> Unit) {}
                                fun hiddenParam(action: (Hidden) -> Unit) {}
                                fun hiddenReturn(action: () -> Hidden) {}
                                fun <T : (Hidden) -> Unit> hiddenLambdaBound(action: T) {}
                            }

                            class PublicSub : HiddenSuper()
                        """
                    ),
                ),
            expectedApiSignature =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public final class PublicSub {
                        ctor public PublicSub();
                        method public final void publicLambda(kotlin.jvm.functions.Function1<? super java.lang.String,java.lang.Integer> action);
                      }
                    }
                """,
        )
    }

    @Test
    fun `Inherit methods from hidden generic superclass with hidden type argument`() {
        check(
            format = FileFormat.V2,
            extraArguments =
                hiddenIssues(
                    ApiAnalysisIssues.HIDDEN_SUPERCLASS,
                    ApiAnalysisIssues.INHERIT_CHANGES_SIGNATURE,
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import java.util.List;

                            class Hidden {}

                            class HiddenSuper<T, U> {
                                public void publicMethod(U u) {}
                                public void hiddenParam(T t) {}
                                public T hiddenReturn() { return null; }
                                public List<T> hiddenTypeArg() { return null; }
                                public void hiddenWildcard(List<? extends T> list) {}
                                public void hiddenArray(T[] array) {}
                                public <V extends T> void hiddenMethodTypeParamBound(V v) {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public class PublicSub extends HiddenSuper<Hidden, String> {
                            }
                        """
                    ),
                ),
            expectedIssues = "",
            expectedApiSignature =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class PublicSub {
                        ctor public PublicSub();
                        method public void publicMethod(String);
                      }
                    }
                """,
        )
    }

    @Test
    fun `Inherit methods from hidden superclass uses effective type arguments when reverting to visible type`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles = arrayOf(KnownConfigFiles.configEmptyApiFlags),
            format = FileFormat.V2,
            extraArguments =
                hiddenIssues(
                    ApiAnalysisIssues.HIDDEN_SUPERCLASS,
                    ApiAnalysisIssues.INHERIT_CHANGES_SIGNATURE,
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            public class PublicOuter<T> {
                                class HiddenSuper {
                                    public T get() { return null; }
                                }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            @FlaggedApi("test.pkg.flag")
                            public class NewFlaggedType {}
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            @FlaggedApi("test.pkg.flag")
                            public class PublicMidOuter extends PublicOuter<NewFlaggedType> {}
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public class PublicSubOuter extends PublicMidOuter {
                                public class PublicSub extends HiddenSuper {}
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class PublicMidOuter extends test.pkg.PublicOuter<java.lang.String> {
                        ctor public PublicMidOuter();
                      }
                      public class PublicOuter<T> {
                        ctor public PublicOuter();
                      }
                      public class PublicSubOuter extends test.pkg.PublicMidOuter {
                        ctor public PublicSubOuter();
                      }
                      public class PublicSubOuter.PublicSub {
                        ctor public PublicSubOuter.PublicSub();
                        method public String get();
                      }
                    }
                """,
            expectedIssues = "",
            expectedApiSignature =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class PublicMidOuter extends test.pkg.PublicOuter<java.lang.String> {
                        ctor public PublicMidOuter();
                      }
                      public class PublicOuter<T> {
                        ctor public PublicOuter();
                      }
                      public class PublicSubOuter extends test.pkg.PublicMidOuter {
                        ctor public PublicSubOuter();
                      }
                      public class PublicSubOuter.PublicSub {
                        ctor public PublicSubOuter.PublicSub();
                        method public String get();
                      }
                    }
                """,
        )
    }

    @Test
    fun `Inherit methods from hidden superclass uses effective type arguments when reverting to hidden bound`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles = arrayOf(KnownConfigFiles.configEmptyApiFlags),
            format = FileFormat.V2,
            extraArguments =
                hiddenIssues(
                    ApiAnalysisIssues.HIDDEN_SUPERCLASS,
                    ApiAnalysisIssues.INHERIT_CHANGES_SIGNATURE,
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            class Hidden {}
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public class PublicChild extends Hidden {}
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public class PublicOuter<T extends Hidden> {
                                class HiddenSuper {
                                    public void publicMethod(String s) {}
                                    public T get() { return null; }
                                }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import android.annotation.FlaggedApi;

                            @FlaggedApi("test.pkg.flag")
                            public class PublicMidOuter extends PublicOuter<PublicChild> {}
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public class PublicSubOuter extends PublicMidOuter {
                                public class PublicSub extends HiddenSuper {}
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class PublicChild {
                        ctor public PublicChild();
                      }
                      public class PublicMidOuter extends test.pkg.PublicOuter {
                        ctor public PublicMidOuter();
                      }
                      public class PublicOuter<T extends test.pkg.Hidden> {
                        ctor public PublicOuter();
                      }
                      public class PublicSubOuter extends test.pkg.PublicMidOuter {
                        ctor public PublicSubOuter();
                      }
                      public class PublicSubOuter.PublicSub {
                        ctor public PublicSubOuter.PublicSub();
                        method public void publicMethod(String);
                      }
                    }
                """,
            expectedIssues =
                """
                    src/test/pkg/PublicOuter.java:3: error: Class test.pkg.Hidden is not public but was referenced (as type parameter) from public class test.pkg.PublicOuter [ReferencesHidden]
                """,
            expectedApiSignature =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class PublicChild {
                        ctor public PublicChild();
                      }
                      public class PublicMidOuter extends test.pkg.PublicOuter {
                        ctor public PublicMidOuter();
                      }
                      public class PublicOuter<T extends test.pkg.Hidden> {
                        ctor public PublicOuter();
                      }
                      public class PublicSubOuter extends test.pkg.PublicMidOuter {
                        ctor public PublicSubOuter();
                      }
                      public class PublicSubOuter.PublicSub {
                        ctor public PublicSubOuter.PublicSub();
                        method public void publicMethod(String);
                      }
                    }
                """,
        )
    }

    @Test
    fun `Inherit methods when subclass type parameter has hidden bound`() {
        check(
            format = FileFormat.V2,
            extraArguments =
                hiddenIssues(
                    ApiAnalysisIssues.HIDDEN_SUPERCLASS,
                    ApiAnalysisIssues.INHERIT_CHANGES_SIGNATURE,
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import java.util.List;

                            class Hidden {}

                            interface HiddenInterface {}

                            class HiddenSuper<T, U, X> {
                                public void publicMethod(U u) {}
                                public void hiddenParam(T t) {}
                                public T hiddenReturn() { return null; }
                                public List<T> hiddenTypeArg() { return null; }
                                public void cyclicHiddenBound(X x) {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public class PublicSub<
                                    S extends Hidden,
                                    U extends CharSequence,
                                    A extends Comparable<B>,
                                    B extends Comparable<A> & HiddenInterface>
                                extends HiddenSuper<S, U, A> {
                            }
                        """
                    ),
                ),
            expectedIssues =
                """
                    src/test/pkg/PublicSub.java:3: error: Class test.pkg.Hidden is not public but was referenced (as type parameter) from public class test.pkg.PublicSub [ReferencesHidden]
                    src/test/pkg/PublicSub.java:3: error: Class test.pkg.HiddenInterface is not public but was referenced (as type parameter) from public class test.pkg.PublicSub [ReferencesHidden]
                """,
            expectedApiSignature =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class PublicSub<S extends test.pkg.Hidden, U extends java.lang.CharSequence, A extends java.lang.Comparable<B>, B extends java.lang.Comparable<A> & test.pkg.HiddenInterface> {
                        ctor public PublicSub();
                        method public void publicMethod(U);
                      }
                    }
                """,
        )
    }

    @Test
    fun `Inherit methods from raw hidden generic superclass with hidden bound`() {
        check(
            format = FileFormat.V2,
            extraArguments =
                hiddenIssues(
                    ApiAnalysisIssues.HIDDEN_SUPERCLASS,
                    ApiAnalysisIssues.INHERIT_CHANGES_SIGNATURE,
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import java.util.List;

                            class Hidden {}

                            class HiddenSuper<T extends Hidden> {
                                public void publicMethod(String s) {}
                                public void hiddenParam(T t) {}
                                public T hiddenReturn() { return null; }
                                public List<T> hiddenTypeArg() { return null; }
                                public <M extends T> void hiddenMethodBound(M m) {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            @SuppressWarnings("rawtypes")
                            public class PublicSub extends HiddenSuper {
                            }
                        """
                    ),
                ),
            expectedIssues = "",
            expectedApiSignature =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class PublicSub {
                        ctor public PublicSub();
                        method public void publicMethod(String);
                      }
                    }
                """,
        )
    }

    @Test
    fun `Inherit methods from inner hidden superclass using outer hidden bound`() {
        check(
            format = FileFormat.V2,
            extraArguments =
                hiddenIssues(
                    ApiAnalysisIssues.HIDDEN_SUPERCLASS,
                    ApiAnalysisIssues.INHERIT_CHANGES_SIGNATURE,
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            class Hidden {}

                            class HiddenOuter<T extends Hidden> {
                                class HiddenSuper {
                                    public void publicMethod(String s) {}
                                    public void hiddenParam(T t) {}
                                }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public class PublicOuter<S extends Hidden> extends HiddenOuter<S> {
                                public class PublicSub extends HiddenSuper {
                                }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public class DirectPublicOuter<T extends Hidden> {
                                class HiddenSuper {
                                    public void publicMethod(String s) {}
                                    public void hiddenParam(T t) {}
                                }

                                public class PublicSub extends HiddenSuper {
                                }
                            }
                        """
                    ),
                ),
            expectedIssues =
                """
                    src/test/pkg/DirectPublicOuter.java:3: error: Class test.pkg.Hidden is not public but was referenced (as type parameter) from public class test.pkg.DirectPublicOuter [ReferencesHidden]
                    src/test/pkg/PublicOuter.java:3: error: Class test.pkg.Hidden is not public but was referenced (as type parameter) from public class test.pkg.PublicOuter [ReferencesHidden]
                """,
            expectedApiSignature =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class DirectPublicOuter<T extends test.pkg.Hidden> {
                        ctor public DirectPublicOuter();
                      }
                      public class DirectPublicOuter.PublicSub {
                        ctor public DirectPublicOuter.PublicSub();
                        method public void publicMethod(String);
                      }
                      public class PublicOuter<S extends test.pkg.Hidden> {
                        ctor public PublicOuter();
                      }
                      public class PublicOuter.PublicSub {
                        ctor public PublicOuter.PublicSub();
                        method public void publicMethod(String);
                      }
                    }
                """,
        )
    }

    @Test
    fun `Inherit methods with F-bounded and cyclic type parameter bounds`() {
        check(
            format = FileFormat.V2,
            extraArguments =
                hiddenIssues(
                    ApiAnalysisIssues.HIDDEN_SUPERCLASS,
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import java.util.List;

                            interface HiddenComparable<T> {}

                            class HiddenSuper<T extends HiddenSuper<T>> {
                                public List<T> fBoundedList() { return null; }
                                public <A extends Comparable<A>> void selfBoundedPublic(A a) {}
                                public <A extends HiddenComparable<A>> void selfBoundedHidden(A a) {}
                                public <A extends Comparable<B>, B extends Comparable<A>> void mutuallyBoundedPublic(A a, B b) {}
                                public <A extends Comparable<B>, B extends HiddenComparable<A>> void mutuallyBoundedHidden(A a, B b) {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public class PublicSub extends HiddenSuper<PublicSub> {
                            }
                        """
                    ),
                ),
            expectedIssues = "",
            expectedApiSignature =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class PublicSub {
                        ctor public PublicSub();
                        method public java.util.List<test.pkg.PublicSub> fBoundedList();
                        method public <A extends java.lang.Comparable<B>, B extends java.lang.Comparable<A>> void mutuallyBoundedPublic(A, B);
                        method public <A extends java.lang.Comparable<A>> void selfBoundedPublic(A);
                      }
                    }
                """,
        )
    }

    @Test
    fun `Inherit methods throwing hidden exceptions from hidden superclass`() {
        // TODO(b/375636198): `hasHiddenType` does not inspect `throwsTypes`, so concrete methods on
        //  hidden superclasses that throw a hidden exception (directly, via a mapped class type
        //  parameter, via a subclass type parameter with a hidden bound, or via a raw hidden
        //  superclass) are wrongly inherited into public subclasses.
        check(
            format = FileFormat.V2,
            extraArguments =
                hiddenIssues(
                    ApiAnalysisIssues.HIDDEN_SUPERCLASS,
                    ApiAnalysisIssues.INHERIT_CHANGES_SIGNATURE,
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;

                            import java.io.IOException;

                            class HiddenException extends Exception {}

                            class HiddenSuper<E extends Exception> {
                                public void throwsPublic() throws IOException {}
                                public void throwsDirectHidden() throws HiddenException {}
                                public void throwsTypeVar() throws E {}
                            }

                            class HiddenSuperBounded<E extends HiddenException> {
                                public void throwsPublic() throws IOException {}
                                public void throwsBoundedTypeVar() throws E {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public class PublicSubMappedHidden extends HiddenSuper<HiddenException> {}
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            import java.io.IOException;

                            public class PublicSubMappedPublic extends HiddenSuper<IOException> {}
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            public class PublicSubBoundedHidden<S extends HiddenException>
                                extends HiddenSuper<S> {}
                        """
                    ),
                    java(
                        """
                            package test.pkg;

                            @SuppressWarnings("rawtypes")
                            public class PublicSubRawHidden extends HiddenSuperBounded {}
                        """
                    ),
                ),
            expectedIssues =
                """
                    src/test/pkg/HiddenException.java:9: error: Class test.pkg.HiddenException is not public but was referenced (as exception) from public method test.pkg.PublicSubBoundedHidden.throwsDirectHidden() [ReferencesHidden]
                    src/test/pkg/HiddenException.java:9: error: Class test.pkg.HiddenException is not public but was referenced (as exception) from public method test.pkg.PublicSubMappedHidden.throwsDirectHidden() [ReferencesHidden]
                    src/test/pkg/HiddenException.java:9: error: Class test.pkg.HiddenException is not public but was referenced (as exception) from public method test.pkg.PublicSubMappedPublic.throwsDirectHidden() [ReferencesHidden]
                    src/test/pkg/HiddenException.java:10: error: Class test.pkg.HiddenException is not public but was referenced (as exception) from public method test.pkg.PublicSubMappedHidden.throwsTypeVar() [ReferencesHidden]
                    src/test/pkg/HiddenException.java:15: error: Class test.pkg.HiddenException is not public but was referenced (as exception) from public method test.pkg.PublicSubRawHidden.throwsBoundedTypeVar() [ReferencesHidden]
                    src/test/pkg/PublicSubBoundedHidden.java:3: error: Class test.pkg.HiddenException is not public but was referenced (as type parameter) from public class test.pkg.PublicSubBoundedHidden [ReferencesHidden]
                """,
            expectedApiSignature =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public class PublicSubBoundedHidden<S extends test.pkg.HiddenException> {
                        ctor public PublicSubBoundedHidden();
                        method public void throwsDirectHidden() throws java.lang.Exception;
                        method public void throwsPublic() throws java.io.IOException;
                        method public void throwsTypeVar() throws S;
                      }
                      public class PublicSubMappedHidden {
                        ctor public PublicSubMappedHidden();
                        method public void throwsDirectHidden() throws java.lang.Exception;
                        method public void throwsPublic() throws java.io.IOException;
                        method public void throwsTypeVar() throws java.lang.Exception;
                      }
                      public class PublicSubMappedPublic {
                        ctor public PublicSubMappedPublic();
                        method public void throwsDirectHidden() throws java.lang.Exception;
                        method public void throwsPublic() throws java.io.IOException;
                        method public void throwsTypeVar() throws java.io.IOException;
                      }
                      public class PublicSubRawHidden {
                        ctor public PublicSubRawHidden();
                        method public void throwsBoundedTypeVar() throws java.lang.Exception;
                        method public void throwsPublic() throws java.io.IOException;
                      }
                    }
                """,
        )
    }
}
