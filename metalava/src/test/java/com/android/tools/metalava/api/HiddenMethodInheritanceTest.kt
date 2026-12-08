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
}
