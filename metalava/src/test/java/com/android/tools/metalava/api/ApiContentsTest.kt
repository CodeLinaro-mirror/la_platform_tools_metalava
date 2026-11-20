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

import com.android.tools.lint.checks.infrastructure.TestFiles.base64gzip
import com.android.tools.lint.checks.infrastructure.TestFiles.source
import com.android.tools.metalava.ARG_HIDE_ANNOTATION
import com.android.tools.metalava.DriverTest
import com.android.tools.metalava.KnownApiSurface
import com.android.tools.metalava.cli.common.ARG_SOURCE_PATH
import com.android.tools.metalava.config.ApiFlagActionConfig.Mutability.IMMUTABLE
import com.android.tools.metalava.config.ApiFlagActionConfig.Mutability.MUTABLE
import com.android.tools.metalava.config.ApiFlagActionConfig.Status.DISABLED
import com.android.tools.metalava.config.ApiFlagActionConfig.Status.ENABLED
import com.android.tools.metalava.config.ApiFlagConfig
import com.android.tools.metalava.config.ApiFlagsConfig
import com.android.tools.metalava.config.Config
import com.android.tools.metalava.config.toTestFile
import com.android.tools.metalava.model.provider.Capability
import com.android.tools.metalava.model.testing.RequiresCapabilities
import com.android.tools.metalava.testing.KnownSourceFiles.flaggedApiSource
import com.android.tools.metalava.testing.KnownSourceFiles.restrictToSource
import com.android.tools.metalava.testing.createCommonModuleDescription
import com.android.tools.metalava.testing.createNativeModuleDescription
import com.android.tools.metalava.testing.createProjectDescription
import com.android.tools.metalava.testing.java
import com.android.tools.metalava.testing.kotlin
import java.io.File
import org.junit.Test

/** Integration tests for [ApiContents]. */
class ApiContentsTest : DriverTest() {
    @Test
    fun `Test hidden nested class`() {
        check(
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            public interface Outer {
                                /** @hide */
                                interface Nested {}
                            }
                        """
                    ),
                ),
            expectedIssues = "",
        )
    }

    @Test
    fun `Accessible nested class inside inaccessible class`() {
        check(
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            interface Outer {
                                interface Nested {}
                            }
                        """
                    ),
                ),
            expectedIssues = "",
        )
    }

    @RequiresCapabilities(Capability.KOTLIN)
    @Test
    fun `Don't flag indirect implementor of super-interface marked with RestrictTo(LIBRARY_GROUP_PREFIX)`() {
        check(
            apiLint = "", // enabled
            expectedIssues =
                """
                    src/test/pkg/RestrictedParentInterface.kt:7: warning: Public class test.pkg.PublicChildInterface stripped of unavailable superclass test.pkg.RestrictedParentInterface [HiddenSuperclass]
                """,
            sourceFiles =
                arrayOf(
                    kotlin(
                        """
                            package test.pkg
                            import androidx.annotation.RestrictTo
                            import androidx.annotation.RestrictTo.Scope.LIBRARY_GROUP_PREFIX

                            @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP_PREFIX)
                            public interface RestrictedParentInterface {}
                            public interface PublicChildInterface : RestrictedParentInterface {}
                            public class PublicGrandchildClass : PublicChildInterface {}
                        """
                    ),
                    restrictToSource,
                ),
            extraArguments =
                arrayOf(
                    ARG_HIDE_ANNOTATION,
                    "androidx.annotation.RestrictTo(androidx.annotation.RestrictTo.Scope.LIBRARY_GROUP_PREFIX)"
                ),
        )
    }

    @RequiresCapabilities(Capability.KOTLIN)
    @Test
    fun `Don't flag indirect descendant of superclass marked with RestrictTo(LIBRARY_GROUP_PREFIX)`() {
        check(
            apiLint = "", // enabled
            expectedIssues =
                """
                    src/test/pkg/RestrictedParentClass.kt:7: warning: Public class test.pkg.PublicChildClass stripped of unavailable superclass test.pkg.RestrictedParentClass [HiddenSuperclass]
                """,
            sourceFiles =
                arrayOf(
                    kotlin(
                        """
                            package test.pkg
                            import androidx.annotation.RestrictTo
                            import androidx.annotation.RestrictTo.Scope.LIBRARY_GROUP_PREFIX

                            @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP_PREFIX)
                            public open class RestrictedParentClass {}
                            public open class PublicChildClass : RestrictedParentClass() {}
                            public class PublicGrandchildClass : PublicChildClass() {}
                        """
                    ),
                    restrictToSource,
                ),
            extraArguments =
                arrayOf(
                    ARG_HIDE_ANNOTATION,
                    "androidx.annotation.RestrictTo(androidx.annotation.RestrictTo.Scope.LIBRARY_GROUP_PREFIX)"
                ),
        )
    }

    @RequiresCapabilities(Capability.KOTLIN)
    @Test
    fun `Flag superclasses that are marked with RestrictTo(LIBRARY_GROUP_PREFIX)`() {
        check(
            apiLint = "", // enabled
            expectedIssues =
                """
                    src/test/pkg/RestrictedParentClass.kt:7: warning: Public class test.pkg.PublicChildClass stripped of unavailable superclass test.pkg.RestrictedParentClass [HiddenSuperclass]
                """,
            sourceFiles =
                arrayOf(
                    kotlin(
                        """
                            package test.pkg
                            import androidx.annotation.RestrictTo
                            import androidx.annotation.RestrictTo.Scope.LIBRARY_GROUP_PREFIX

                            @RestrictTo(RestrictTo.Scope.LIBRARY_GROUP_PREFIX)
                            public open class RestrictedParentClass {}
                            public class PublicChildClass : RestrictedParentClass() {}
                        """
                    ),
                    restrictToSource,
                ),
            extraArguments =
                arrayOf(
                    ARG_HIDE_ANNOTATION,
                    "androidx.annotation.RestrictTo(androidx.annotation.RestrictTo.Scope.LIBRARY_GROUP_PREFIX)"
                ),
        )
    }

    @Test
    fun `Test that usage of a hidden class as type parameter of an outer class is flagged`() {
        check(
            expectedIssues =
                """
                    src/test/pkg/Foo.java:3: error: Class test.pkg.Hidden is hidden but was referenced (in field type) from public field test.pkg.Foo.fieldReferencesHidden1 [ReferencesHidden]
                    src/test/pkg/Foo.java:4: error: Class test.pkg.Hidden is hidden but was referenced (in field type) from public field test.pkg.Foo.fieldReferencesHidden2 [ReferencesHidden]
                    src/test/pkg/Foo.java:5: error: Class test.pkg.Hidden is hidden but was referenced (in field type) from public field test.pkg.Foo.fieldReferencesHidden3 [ReferencesHidden]
                    src/test/pkg/Foo.java:6: error: Class test.pkg.Hidden is hidden but was referenced (in field type) from public field test.pkg.Foo.fieldReferencesHidden4 [ReferencesHidden]
                """,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            /** @hide */
                            public class Hidden {}
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            public class Outer<P1> {
                                public class Inner<P2> {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            public class Foo {
                                public Hidden fieldReferencesHidden1;
                                public Outer<Hidden> fieldReferencesHidden2;
                                public Outer<Foo>.Inner<Hidden> fieldReferencesHidden3;
                                public Outer<Hidden>.Inner<Foo> fieldReferencesHidden4;
                            }
                        """
                    ),
                ),
        )
    }

    @RequiresCapabilities(Capability.KOTLIN)
    @Test
    fun `Test warnings for usage of hidden interface type`() {
        check(
            sourceFiles =
                arrayOf(
                    kotlin(
                        """
                            package test.pkg
                            /** @hide */
                            interface HiddenInterface
                            class PublicClass {
                                fun returnsHiddenInterface(): HiddenInterface = TODO()
                            }
                        """
                    ),
                ),
            expectedApiSignature =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public final class PublicClass {
                        ctor public PublicClass();
                        method public test.pkg.HiddenInterface returnsHiddenInterface();
                      }
                    }
                """,
            expectedIssues =
                """
                    src/test/pkg/HiddenInterface.kt:5: error: Class test.pkg.HiddenInterface is hidden but was referenced (in return type) from public method test.pkg.PublicClass.returnsHiddenInterface() [ReferencesHidden]
                """,
        )
    }

    @Test
    fun `Test PrivateSuperclass for inner class`() {
        check(
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            public class Container {
                                private class PrivateInnerClass {}
                                public class PublicInnerClass extends PrivateInnerClass {}
                            }
                        """
                    ),
                ),
            expectedApiSignature =
                """
                    package test.pkg {
                      public class Container {
                        ctor public Container();
                      }
                      public class Container.PublicInnerClass {
                        ctor public Container.PublicInnerClass();
                      }
                    }
                """,
            expectedIssues =
                "src/test/pkg/Container.java:4: warning: Public class test.pkg.Container.PublicInnerClass extends private class test.pkg.Container.PrivateInnerClass [PrivateSuperclass]",
        )
    }

    @RequiresCapabilities(Capability.KOTLIN, Capability.JAR_WITH_SOURCES)
    @Test
    fun `Checks do not run on bytecode-only items`() {
        check(
            expectedIssues =
                """
                    src/test/pkg/IntValue.kt:8: error: Class test.pkg.HiddenClass is hidden but was referenced (in return type) from public method test.pkg.Foo.usesHiddenTypeAndValueClass(test.pkg.IntValue) [ReferencesHidden]
                """,
            sourceFiles =
                arrayOf(
                    kotlin(
                        """
                            package test.pkg
                            @JvmInline value class IntValue(val v: Int)

                            /** @hide */
                            class HiddenClass

                            interface Foo {
                                fun usesHiddenTypeAndValueClass(iv: IntValue): HiddenClass
                            }
                        """
                    ),
                ),
            // Compiled from the source above with [generateBase64gzipFromKotlin]
            compiledSourceJar =
                base64gzip(
                    "test.jar",
                    // kotlinc version info: kotlinc-jvm 1.9.23 (JRE 17.0.6+10-b802.1)
                    "" +
                        "H4sIAAAAAAAA/31WeTgU3hoeM0ayZBvCVD8TIcuQLWRJ00wxYUwI2cZOxjbG" +
                        "zqSGMGookSxFKvs6lCU7WSZClDUSgxQSIurSvc+96rl1zvP9d773O8/3nu89" +
                        "LwYNYoYAWFlZAQAADLB7QQDMAH2ksY6srgFKTl/HQBeFPG8M10d97wAAlvXp" +
                        "nefQsvAeTrSsVBe9uwwr/0pxfMoHrqcvo6vfQ8ylYRf1ZL2l9Oh0adPFLrn2" +
                        "dvrk1LspIACD3sNaxHe0SG27wPHtwPyx/P7t8HUk+Mp5XXKW0/XwNcW5Ex3h" +
                        "9u44AiHUePQ81ATyYzSl6IVTeMpLbOn9VcQwmSreYpEHybpfTskwyTbq6OP1" +
                        "azxVGj2o/4haM2szflVOfWOcnUv9fHiJ4r53KaRbkwGfnG7JwybP+Wh3aTL8" +
                        "u9bTCKsLJNIPUL2V+zExzc4Vn5Utny6vmkxzV4tj8iwlzhV0yxbfjsrHw8Gm" +
                        "7RRYMzf8onU8LKFdmCMfSUIgOPQOHPAOWvXDJ+FoXkyEdFxbHj6Ac/ho91B/" +
                        "UMSET2ubQJD1kGeW/0ObihGa9AlT0UieyBnQcMkzpDY5M1IMK8WMEuI9aJg8" +
                        "cOVKZ5brwIfEsib5lMqZqczJ+vaaSGnBpDuuke06POkXUuNibmG9p37w2yTF" +
                        "eMpLHtwnCHdkcSiaEC5Ej0JPPxqUZChz4MyO+Hnyhlc/qq7GDpcAgU2QQ7dh" +
                        "gwjYvvxSB7cYSyJNmS6SZydcJqzwuTletDa/6K5TC+f9VgVURt348iCDw61v" +
                        "sPDZYrlSzfVsWm0nd05gtelVGLEn5o4nopONC9jvtYfAy9jyY0Py48x1jHLV" +
                        "Cl+7JNZYiLKiZ7+uitL3uUgPArnE3iBYPlrqBcYcsxdUAFvXiSapNUrOv66J" +
                        "+fh+1aJ/xC3PTdU3viB5XiPfPL3SPki8PaCcP1MI5xPdCX718ZsYCdcJVRs/" +
                        "wbzZN9tAvE0l3Kb0gW6HWUpKXThMk3Ch9mqdO3Ghq9ZaWFvzzmRghcbNGLbC" +
                        "5ZCZ+ecuZnspbblwSNVzBiRjbsI70Zn6Y6Ni6y73UC43ApviQE/ivBXBLSrG" +
                        "Z2WOzRq4ZWUccbinSc+4uasWZxmpNzs5kjAythYVOniIQxRsN6FbVoVXTk8e" +
                        "5kcnlpsqSCPLcJ3BIgeGFum93++ac32aQxUMSppT3QN1i44f7C60QA6Xz65k" +
                        "TL7S6CvLyTTGG4ATx85/Pq8jYU5jzRRbT/VQ05X5GJ+ThOGarTfKUp5jV6td" +
                        "5AwBi82c7o9T5BGsQwt/lt1is1sWTMLan3m5IlojXnrmaRD5OGlJc+1kb0An" +
                        "Nbxdl/2kBwuPpMIVvpG5J0ZVN1zDgCnQtOwVvhGtecUo3zS6b9884ebCk1m1" +
                        "jCVW93SsX+ngl1nthjqEmK9qKFsY2V/gS/vClPLI9Ae0hf34Ekl+JPKAKCwZ" +
                        "jGvr08zUY/H6ZwE8XgrHSsNBd7UaQuQyKwI1os6mhxAapmjgaUp4pToxNiIn" +
                        "+u397+rFfniZcsrDDf16VkIJerr/MrRwraxxWFa09ysAHb4q++50bYtNuOfc" +
                        "c7NPRRc05PU65ExJz9StWll8TYWlvxbL1ZG1lkB2E/d49q203eAeRDMq9cYf" +
                        "XJ5jPrS+7u2+Mde9mLpqpR567pu9gnIFt0Kx2zgfCJzfw2PIkbvy+KItXKtp" +
                        "QwBl5QJXsWzeJPYgB5DNyFctoTY+1OmOllSK0H6h/a9DJuIoEz9+ao7xLI+g" +
                        "HDMAMLznb5ojvFtzzro6ODh6IHYE59+ygzeqNgDqQDQV6w9LdyBOL5rkRbA3" +
                        "G9hnirXqY/iUlYxBJxrCHQfkQSXvL26CpPnYETJbkpNWWTQ1NWqwBMOplqSl" +
                        "xZRqS81weFgytly8YJUnElclxGbfa8uxHn6HTQ5StTBK3FPq3HdWXtVZTzq4" +
                        "K05V1d05/srk4WglRK/W0SaMx9ba+FFEhnKsezbNX7SAlcz/fqlHSQdpxpEs" +
                        "WF8f+b4u26w/CkyM3FqnEwMjqjUM3bXy6M6c1vZJOUUXrjECNfptlz7lFuEv" +
                        "kvkCNWivsoXAN2GvsRZjBigrtTDIaFyqnfRcdLFsq9QAui80SnwyvQZbkj1m" +
                        "SDMRHTRFGQVlEB0iTOJVsq/2NXQWLm2R+bFjp0A5D/zza3gmsnnVSeIVe8vQ" +
                        "6eHVbf4CTyNGW5wxoR2lB8VC8tfN1uIR6ZJsWjFvZi4LJRTrVoZfwqh4hTHt" +
                        "EJNDyz9hxAQAtDP9jRje3cSgPD3/8w9gGjz6TkJSn+i6v054V4HphTwVgale" +
                        "Ho2CShjn5BpJYnUq39NynvSId1V1FCKCKBsSi/xRoJjG69RTGtewcdxn844v" +
                        "+zm/hb54snCvDhBw4xuZ+Dif0n3m6tdiyRBumHBHTizBlWUp5TsmTf0f5cam" +
                        "XqngrLJzyf77GXMP26sU5Pp14AWhQ2nX30qU8eDWvDeyCJpLj0OOBDbwqbc4" +
                        "cHPd/mCYpaKS2AoxULeS14aPeCcz8ofmY9mSLvHVmRo49erW8k26Xt/Cmgzk" +
                        "AoFLKsf6TJLkO1f3SlACFSH6PDEux7jWjTfZTotcKZu2GxPY+8wNmXnkpsUw" +
                        "ZS72+oMzNto9drWbM/0guc9JSY1c0IbPTVfJue34RhSjO+END/TNN0MRchrp" +
                        "ociXhOKtb8rKHivUex6b77pRNxj3ElpnS/ReGF8c7Q5sIlqTF/FGBgb9GV38" +
                        "j8OOfPx+5EsAbM4MaSqhNF6yLODPvxELDM6rogTH7gmBFrsVXLOIkXdEmz3X" +
                        "f/TmrDe7EZdDSXTBISAFTxkW8Jfxk/lkoSQrLDDGtUMtFG86nbJNqxXwb9RC" +
                        "t+O/NgOPc/WAX/L0dXf1sMF7OhDdHe1tbW2dtoPZzoBFEmP30g7wc55XDtc8" +
                        "49vOFPzpIZiAEMD/0Hf7ix0T8+v6k6X5HWW3Yuz/BYH0Z2fyO8ju1y38C8gy" +
                        "89+k5nec3a3k/QUnluX/Tcbv+bvbBf0l35n1r+3HoMEsO8fA29ty+wJNO3iA" +
                        "fwFEnOJ9NQoAAA=="
                )
        )
    }

    @RequiresCapabilities(Capability.KOTLIN)
    @Test
    fun `Reference to hidden type in property context parameter`() {
        check(
            sourceFiles =
                arrayOf(
                    kotlin(
                        """
                            package test.pkg
                            /** @hide */
                            class HiddenType
                            class Foo {
                                context(hidden: HiddenType)
                                val propertyWithContext: Int get() = 0
                            }
                        """
                    ),
                ),
            expectedIssues =
                // The `ReferencesHidden` check looks specifically at methods so the error is for
                // the getter.
                """
                    src/test/pkg/HiddenType.kt:5: error: Class test.pkg.HiddenType is hidden but was referenced (in parameter type) from public parameter hidden in test.pkg.Foo.getPropertyWithContext(test.pkg.HiddenType hidden) [ReferencesHidden]
                """,
        )
    }

    @Test
    fun `Reference to hidden nested class from source path`() {
        check(
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            public interface Test<T extends Outer.Hidden> {
                            }
                        """
                    ),
                ),
            additionalSourcePathFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            /** @hide */
                            public interface Outer {
                                interface Hidden {}
                            }
                        """
                    ),
                ),
            expectedIssues =
                """
                    src/test/pkg/Test.java:2: error: Class test.pkg.Outer is hidden but was referenced (as type parameter) from public class test.pkg.Test [ReferencesHidden]
                    src/test/pkg/Test.java:2: error: Class test.pkg.Outer.Hidden is hidden but was referenced (as type parameter) from public class test.pkg.Test [ReferencesHidden]
                """,
        )
    }

    @RequiresCapabilities(Capability.KOTLIN)
    @Test
    fun `Reference to hidden class from public typealias`() {
        check(
            sourceFiles =
                arrayOf(
                    kotlin(
                        """
                        package test.pkg
                        /** @hide */
                        class Hidden
                        typealias Public = Hidden
                        """
                    )
                ),
            expectedIssues =
                """
                src/test/pkg/Hidden.kt:4: error: Class test.pkg.Hidden is hidden but was referenced (aliased type) from public typealias test.pkg.Public [ReferencesHidden]
                """
        )
    }

    @RequiresCapabilities(Capability.KOTLIN)
    @Test
    fun `Reference to hidden class from public typealias for multiplatform codebase`() {
        val commonSource =
            kotlin(
                "commonMain/src/test/pkg/Common.kt",
                """
                package test.pkg
                annotation class Hide
                @Hide class Hidden
                expect class Public
                """
            )
        val nativeSource =
            kotlin(
                "nativeMain/src/test/pkg/Native.kt",
                """
                package test.pkg
                actual typealias Public = Hidden
                """
            )
        check(
            enableMultiplatform = true,
            skipSourceArgs = true,
            sourceFiles = arrayOf(commonSource, nativeSource),
            projectDescription =
                createProjectDescription(
                    createCommonModuleDescription(arrayOf(commonSource)),
                    createNativeModuleDescription(arrayOf(nativeSource)),
                ),
            hideAnnotations = arrayOf("test.pkg.Hide"),
            expectedIssues =
                """
                nativeMain/src/test/pkg/Native.kt:2: error: Class test.pkg.Hidden is hidden but was referenced (aliased type) from public typealias test.pkg.Public [ReferencesHidden]
                """
        )
    }

    @RequiresCapabilities(Capability.KOTLIN)
    @Test
    fun `Reference to internal class from public API`() {
        check(
            sourceFiles =
                arrayOf(
                    kotlin(
                        """
                            package test.pkg

                            internal interface InternalInterface

                            class PublicClass {
                                @Suppress("EXPOSED_TYPE_PARAMETER_BOUND_DEPRECATION_WARNING")
                                fun <T : InternalInterface> method(t: T) {}
                            }
                        """
                    ),
                ),
            expectedIssues =
                """
                    src/test/pkg/InternalInterface.kt:7: error: Class test.pkg.InternalInterface is not public but was referenced (as type parameter) from public method test.pkg.PublicClass.method(T) [ReferencesHidden]
                """,
        )
    }

    @RequiresCapabilities(Capability.EMPTY_SOURCE_PATH)
    @Test
    fun `Test empty source-path does not scan source roots`() {
        check(
            projectSetup = { dir ->
                // Write an undeclared Java file with invalid syntax in the same source root.
                // With --source-path "", this file must not be scanned or parsed.
                File(dir, "src/test/pkg/Undeclared.java")
                    .apply { parentFile.mkdirs() }
                    .writeText("package test.pkg; public class Undeclared { INVALID SYNTAX")
            },
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            public class Foo {}
                        """
                    ),
                    source(
                            "src/test/pkg/package.html",
                            """
                                <html><body>Package docs</body></html>
                            """
                        )
                        .indented(),
                    source(
                            "src/test/pkg/sub/package.html",
                            """
                                <html><body>Subpackage docs</body></html>
                            """
                        )
                        .indented(),
                ),
            extraArguments = arrayOf(ARG_SOURCE_PATH, ""),
            checkCompilation = false,
            expectedApiSignature =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Foo {
                        ctor public Foo();
                      }
                    }
                """,
        )
    }

    @Test
    fun `Reference to @DocOnly class from public API`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            import android.annotation.DocOnly;
                            @DocOnly
                            public class DocOnlySuper {}
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            import android.annotation.DocOnly;
                            @DocOnly
                            public class DocOnlyType {}
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            public class PublicClass extends DocOnlySuper {
                                public DocOnlyType getDocOnly() { return null; }
                            }
                        """
                    ),
                ),
            // `@DocOnly` classes are excluded from normal stubs and signature files, so extending
            // a `@DocOnly` superclass reports `HiddenSuperclass` and returning a `@DocOnly` class
            // reports `ReferencesHidden` with reason `doconly`.
            expectedIssues =
                """
                    src/test/pkg/PublicClass.java:2: warning: Public class test.pkg.PublicClass stripped of unavailable superclass test.pkg.DocOnlySuper [HiddenSuperclass]
                    src/test/pkg/PublicClass.java:3: error: Class test.pkg.DocOnlyType is doconly but was referenced (in return type) from public method test.pkg.PublicClass.getDocOnly() [ReferencesHidden]
                """,
        )
    }

    /**
     * Verify how `ApiContents` reports a public API method whose return type is an unflagged
     * `@RemovedFromApi` class.
     */
    @Test
    fun `Reference to @RemovedFromApi class from public API`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            import android.annotation.RemovedFromApi;
                            @RemovedFromApi
                            public class RemovedType {}
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            public class PublicClass {
                                public RemovedType getRemoved() { return null; }
                            }
                        """
                    ),
                ),
            // `@RemovedFromApi` classes are in the `REMOVED` variant rather than `CORE`, so
            // referencing them from a `CORE` public method reports `ReferencesHidden` with reason
            // `removed`.
            expectedIssues =
                """
                    src/test/pkg/PublicClass.java:3: error: Class test.pkg.RemovedType is removed but was referenced (in return type) from public method test.pkg.PublicClass.getRemoved() [ReferencesHidden]
                """,
        )
    }

    /**
     * Verify how `ApiContents` checks public API references to an unfinalized `@FlaggedApi` class
     * from unguarded, same-flag, other-kept-flag, and finalized-flag methods.
     */
    @Test
    fun `Reference to @FlaggedApi class from public API`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles =
                arrayOf(
                    Config(
                            apiFlags =
                                ApiFlagsConfig(
                                    flags =
                                        listOf(
                                            // `MUTABLE` + `ENABLED` -> `ApiFlagAction.KEEP`
                                            // (unfinalized).
                                            ApiFlagConfig(
                                                pkg = "test.pkg",
                                                name = "my_flag",
                                                mutability = MUTABLE,
                                                status = ENABLED,
                                                isExported = true,
                                            ),
                                            ApiFlagConfig(
                                                pkg = "test.pkg",
                                                name = "other_kept_flag",
                                                mutability = MUTABLE,
                                                status = ENABLED,
                                                isExported = true,
                                            ),

                                            // `IMMUTABLE` + `ENABLED` -> `ApiFlagAction.FINALIZE`.
                                            ApiFlagConfig(
                                                pkg = "test.pkg",
                                                name = "finalized_flag",
                                                mutability = IMMUTABLE,
                                                status = ENABLED,
                                                isExported = true,
                                            ),
                                        )
                                )
                        )
                        .toTestFile("flags-config.xml")
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            import android.annotation.FlaggedApi;
                            @FlaggedApi("test.pkg.my_flag")
                            public class FlaggedType {}
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            import android.annotation.FlaggedApi;
                            public class PublicClass {
                                public FlaggedType getUnguarded() { return null; }
                                @FlaggedApi("test.pkg.my_flag")
                                public FlaggedType getGuarded() { return null; }
                                @FlaggedApi("test.pkg.other_kept_flag")
                                public FlaggedType getGuardedByOtherKeptFlag() { return null; }
                                @FlaggedApi("test.pkg.finalized_flag")
                                public FlaggedType getGuardedByFinalizedFlag() { return null; }
                            }
                        """
                    ),
                    flaggedApiSource,
                ),

            // Referencing an unfinalized `@FlaggedApi` class from an unflagged method or a method
            // whose `@FlaggedApi` flag is already finalized reports `ReferencesHidden` with reason
            // `guarded by @FlaggedApi(...)`, whereas referencing it from a method guarded by the
            // same or another unfinalized flag is valid.
            expectedIssues =
                """
                    src/test/pkg/PublicClass.java:4: error: Class test.pkg.FlaggedType is guarded by @FlaggedApi(test.pkg.my_flag) but was referenced (in return type) from public method test.pkg.PublicClass.getUnguarded() [ReferencesHidden]
                    src/test/pkg/PublicClass.java:10: error: Class test.pkg.FlaggedType is guarded by @FlaggedApi(test.pkg.my_flag) but was referenced (in return type) from public method test.pkg.PublicClass.getGuardedByFinalizedFlag() [ReferencesHidden]
                """,
        )
    }

    /**
     * Verify how `ApiContents` checks public API references to a `@RemovedFromApi @FlaggedApi`
     * class scheduled for removal from unguarded, same-flag, other-removal-flag, and
     * reverted-removal-flag methods.
     */
    @Test
    fun `Reference to @RemovedFromApi @FlaggedApi class from public API`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles =
                arrayOf(
                    Config(
                            apiFlags =
                                ApiFlagsConfig(
                                    flags =
                                        listOf(
                                            // `MUTABLE` + `ENABLED` -> `ApiFlagAction.KEEP`
                                            // (active removal flag).
                                            ApiFlagConfig(
                                                pkg = "test.pkg",
                                                name = "remove_flag",
                                                mutability = MUTABLE,
                                                status = ENABLED,
                                                isExported = true,
                                            ),
                                            ApiFlagConfig(
                                                pkg = "test.pkg",
                                                name = "other_remove_flag",
                                                mutability = MUTABLE,
                                                status = ENABLED,
                                                isExported = true,
                                            ),

                                            // `IMMUTABLE` + `DISABLED` -> `ApiFlagAction.REVERT`
                                            // (cancels removal).
                                            ApiFlagConfig(
                                                pkg = "test.pkg",
                                                name = "reverted_remove_flag",
                                                mutability = IMMUTABLE,
                                                status = DISABLED,
                                                isExported = true,
                                            ),
                                        )
                                )
                        )
                        .toTestFile("flags-config.xml")
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            import android.annotation.FlaggedApi;
                            import android.annotation.RemovedFromApi;
                            @RemovedFromApi
                            @FlaggedApi("test.pkg.remove_flag")
                            public class FlaggedRemovedType {}
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            import android.annotation.FlaggedApi;
                            import android.annotation.RemovedFromApi;
                            public class PublicClass {
                                public FlaggedRemovedType getUnguarded() { return null; }
                                @RemovedFromApi
                                @FlaggedApi("test.pkg.remove_flag")
                                public FlaggedRemovedType getGuardedRemoval() { return null; }
                                @RemovedFromApi
                                @FlaggedApi("test.pkg.other_remove_flag")
                                public FlaggedRemovedType getGuardedByOtherRemovalFlag() { return null; }
                                @RemovedFromApi
                                @FlaggedApi("test.pkg.reverted_remove_flag")
                                public FlaggedRemovedType getGuardedByRevertedRemovalFlag() { return null; }
                            }
                        """
                    ),
                    flaggedApiSource,
                ),

            // Referencing a class scheduled for removal by `@RemovedFromApi @FlaggedApi(...)` from
            // a method that is not scheduled for removal (unannotated or whose removal flag is
            // reverted) reports `ReferencesHidden` with reason
            // `scheduled for removal by @FlaggedApi(...)`, whereas referencing it from a method
            // scheduled for removal under the same or another unfinalized flag is valid.
            expectedIssues =
                """
                    src/test/pkg/PublicClass.java:5: error: Class test.pkg.FlaggedRemovedType is scheduled for removal by @FlaggedApi(test.pkg.remove_flag) but was referenced (in return type) from public method test.pkg.PublicClass.getUnguarded() [ReferencesHidden]
                    src/test/pkg/PublicClass.java:14: error: Class test.pkg.FlaggedRemovedType is scheduled for removal by @FlaggedApi(test.pkg.remove_flag) but was referenced (in return type) from public method test.pkg.PublicClass.getGuardedByRevertedRemovalFlag() [ReferencesHidden]
                """,
        )
    }

    /**
     * Verify that referencing a new `@FlaggedApi` class from a newly added unflagged member of a
     * previously released `@FlaggedApi` class is allowed because the new member inherits its
     * enclosing class's `@FlaggedApi`.
     */
    @Test
    fun `Reference to @FlaggedApi class from new member of previously released @FlaggedApi class`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles =
                arrayOf(
                    Config(
                            apiFlags =
                                ApiFlagsConfig(
                                    flags =
                                        listOf(
                                            ApiFlagConfig(
                                                pkg = "test.pkg",
                                                name = "my_flag",
                                                mutability = MUTABLE,
                                                status = ENABLED,
                                                isExported = true,
                                            ),
                                        ),
                                ),
                        )
                        .toTestFile("flags-config.xml"),
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class ReleasedClass {
                        method public void existing();
                      }
                    }
                """,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            import android.annotation.FlaggedApi;
                            @FlaggedApi("test.pkg.my_flag")
                            public class FlaggedType {}
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            import android.annotation.FlaggedApi;
                            @FlaggedApi("test.pkg.my_flag")
                            public class ReleasedClass {
                                private ReleasedClass() {}
                                public void existing() {}
                                public FlaggedType getNew() { return null; }
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            expectedIssues = "",
        )
    }

    /**
     * Verify that newly added unflagged `@SystemApi` members and nested classes inside a previously
     * released `public` `@FlaggedApi` class inherit its `@FlaggedApi` across extending API
     * surfaces: they may reference `@FlaggedApi` types guarded by the same flag, and unflagged
     * `@SystemApi` callers referencing the new nested class report `ReferencesHidden`.
     */
    @Test
    fun `Reference to and from new @SystemApi items in previously released public @FlaggedApi class`() {
        check(
            apiSurface = KnownApiSurface.SYSTEM,
            configFiles =
                arrayOf(
                    Config(
                            apiFlags =
                                ApiFlagsConfig(
                                    flags =
                                        listOf(
                                            ApiFlagConfig(
                                                pkg = "test.pkg",
                                                name = "my_flag",
                                                mutability = MUTABLE,
                                                status = ENABLED,
                                                isExported = true,
                                            ),
                                        ),
                                ),
                        )
                        .toTestFile("flags-config.xml"),
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class ReleasedClass {
                        method public void existing();
                      }
                    }
                """,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            import android.annotation.FlaggedApi;
                            import android.annotation.SystemApi;
                            @FlaggedApi("test.pkg.my_flag")
                            @SystemApi
                            public class FlaggedType {
                                private FlaggedType() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            import android.annotation.FlaggedApi;
                            import android.annotation.SystemApi;
                            @FlaggedApi("test.pkg.my_flag")
                            public class ReleasedClass {
                                private ReleasedClass() {}
                                public void existing() {}
                                @SystemApi
                                public FlaggedType getNewSystem() { return null; }
                                @SystemApi
                                public static class NewSystemNested {
                                    private NewSystemNested() {}
                                    public FlaggedType getFlagged() { return null; }
                                }
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            import android.annotation.SystemApi;
                            @SystemApi
                            public class UnflaggedSystemCaller {
                                private UnflaggedSystemCaller() {}
                                public ReleasedClass.NewSystemNested getUnguarded() { return null; }
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            expectedIssues =
                """
                    src/test/pkg/UnflaggedSystemCaller.java:6: error: Class test.pkg.ReleasedClass.NewSystemNested is guarded by @FlaggedApi(test.pkg.my_flag) but was referenced (in return type) from public method test.pkg.UnflaggedSystemCaller.getUnguarded() [ReferencesHidden]
                """,
        )
    }

    /**
     * Verify that referencing a `@FlaggedApi` class from an unflagged method override of a
     * `@FlaggedApi` super method is allowed because the override inherits the overridden method's
     * `@FlaggedApi`.
     */
    @Test
    fun `Reference to @FlaggedApi class from unflagged override of @FlaggedApi method`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles =
                arrayOf(
                    Config(
                            apiFlags =
                                ApiFlagsConfig(
                                    flags =
                                        listOf(
                                            ApiFlagConfig(
                                                pkg = "test.pkg",
                                                name = "my_flag",
                                                mutability = MUTABLE,
                                                status = ENABLED,
                                                isExported = true,
                                            ),
                                        ),
                                ),
                        )
                        .toTestFile("flags-config.xml"),
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 5.0
                    package test.pkg {
                      public class Base {
                        ctor public Base();
                      }
                      public class Sub extends test.pkg.Base {
                        ctor public Sub();
                      }
                    }
                """,
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            import android.annotation.FlaggedApi;
                            @FlaggedApi("test.pkg.my_flag")
                            public class FlaggedType {}
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            import android.annotation.FlaggedApi;
                            public class Base {
                                @FlaggedApi("test.pkg.my_flag")
                                public void onProvide(FlaggedType value) {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            public class Sub extends Base {
                                @Override
                                public void onProvide(FlaggedType value) {}
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            expectedIssues = "",
        )
    }

    /**
     * Verify that previously released `@FlaggedApi` classes and members referencing newly added
     * `@FlaggedApi` types or exceptions are accepted when the flag is kept and validated against
     * their effective reverted signatures when the flag is reverted.
     */
    @Test
    fun `Test previously released FlaggedApi members referencing flagged types`() {
        val sources =
            arrayOf(
                java(
                    """
                        package test.pkg;
                        import android.annotation.FlaggedApi;
                        @FlaggedApi("test.pkg.my_flag")
                        public class FlaggedType {}
                    """
                ),
                java(
                    """
                        package test.pkg;
                        import android.annotation.FlaggedApi;
                        @FlaggedApi("test.pkg.my_flag")
                        public class FlaggedException extends RuntimeException {
                            public FlaggedException() {}
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        import android.annotation.FlaggedApi;
                        import java.util.List;
                        @FlaggedApi("test.pkg.my_flag")
                        public class ReleasedHost {
                            public ReleasedHost() {}
                            public List<FlaggedType> field;
                            public List<FlaggedType> getItems() { return null; }
                        }
                    """
                ),
                java(
                    """
                        package test.pkg;
                        import android.annotation.FlaggedApi;
                        public class DirectMemberHost {
                            public DirectMemberHost() {}
                            @FlaggedApi("test.pkg.my_flag")
                            public void run() throws FlaggedException {}
                        }
                    """
                ),
                flaggedApiSource,
            )
        val releasedApi =
            """
                // Signature format: 2.0
                package test.pkg {
                  public class DirectMemberHost {
                    ctor public DirectMemberHost();
                    method public void run();
                  }
                  public class ReleasedHost {
                    ctor public ReleasedHost();
                    method public java.util.List getItems();
                    field public java.util.List field;
                  }
                }
            """

        // Kept flag: previously released members inheriting or declaring @FlaggedApi should be
        // allowed to reference FlaggedType and FlaggedException.
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles =
                arrayOf(
                    Config(
                            apiFlags =
                                ApiFlagsConfig(
                                    flags =
                                        listOf(
                                            ApiFlagConfig(
                                                pkg = "test.pkg",
                                                name = "my_flag",
                                                mutability = MUTABLE,
                                                status = ENABLED,
                                                isExported = true,
                                            )
                                        )
                                )
                        )
                        .toTestFile()
                ),
            extraArguments = arrayOf("--hide", "ChangedType", "--hide", "ChangedThrows"),
            sourceFiles = sources,
            checkCompatibilityApiReleased = releasedApi,

            // TODO(b/588340459): Should be empty once codeReferenceFlagState is used in
            //  ApiContents.
            expectedIssues =
                """
                    src/test/pkg/DirectMemberHost.java:6: error: Class test.pkg.FlaggedException is guarded by @FlaggedApi(test.pkg.my_flag) but was referenced (as exception) from public method test.pkg.DirectMemberHost.run() [ReferencesHidden]
                    src/test/pkg/ReleasedHost.java:7: error: Class test.pkg.FlaggedType is guarded by @FlaggedApi(test.pkg.my_flag) but was referenced (in field type) from public field test.pkg.ReleasedHost.field [ReferencesHidden]
                    src/test/pkg/ReleasedHost.java:8: error: Class test.pkg.FlaggedType is guarded by @FlaggedApi(test.pkg.my_flag) but was referenced (in return type) from public method test.pkg.ReleasedHost.getItems() [ReferencesHidden]
                """,
        )

        // Reverted flag: ApiContents should inspect the effective reverted member signatures.
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles =
                arrayOf(
                    Config(
                            apiFlags =
                                ApiFlagsConfig(
                                    flags =
                                        listOf(
                                            ApiFlagConfig(
                                                pkg = "test.pkg",
                                                name = "my_flag",
                                                mutability = IMMUTABLE,
                                                status = DISABLED,
                                                isExported = true,
                                            )
                                        )
                                )
                        )
                        .toTestFile()
                ),
            extraArguments = arrayOf("--hide", "ChangedType", "--hide", "ChangedThrows"),
            sourceFiles = sources,
            checkCompatibilityApiReleased = releasedApi,

            // TODO(b/588340459): Should be empty once ApiContents inspects effective reverted
            //  member signatures.
            expectedIssues =
                """
                    src/test/pkg/DirectMemberHost.java:6: error: Class test.pkg.FlaggedException is hidden but was referenced (as exception) from public method test.pkg.DirectMemberHost.run() [ReferencesHidden]
                    src/test/pkg/ReleasedHost.java:7: error: Class test.pkg.FlaggedType is hidden but was referenced (in field type) from public field test.pkg.ReleasedHost.field [ReferencesHidden]
                    src/test/pkg/ReleasedHost.java:8: error: Class test.pkg.FlaggedType is hidden but was referenced (in return type) from public method test.pkg.ReleasedHost.getItems() [ReferencesHidden]
                """,
        )
    }

    /**
     * Verify that when a previously released class `C` adds BOTH an unflagged finalized interface
     * `A` (`void foo()`) and a `KEEP`-flagged interface `B` (`void foo() throws FlaggedException`)
     * with the same erased JVM descriptor, and `C.foo()` was NOT present in the previously released
     * API (so it has no revert target), `ApiContents` still reports `ReferencesHidden` for
     * `C.foo()` throwing `FlaggedException` rather than treating `C` being previously released as
     * sufficient to skip finalized `A.foo()`.
     */
    @Test
    fun `Test previously released class adding finalized and flagged interfaces still reports ReferencesHidden`() {
        check(
            apiSurface = KnownApiSurface.PUBLIC,
            configFiles =
                arrayOf(
                    Config(
                            apiFlags =
                                ApiFlagsConfig(
                                    flags =
                                        listOf(
                                            ApiFlagConfig(
                                                pkg = "test.pkg",
                                                name = "flag_b",
                                                mutability = MUTABLE,
                                                status = ENABLED,
                                                isExported = true,
                                            )
                                        )
                                )
                        )
                        .toTestFile()
                ),
            sourceFiles =
                arrayOf(
                    java(
                        """
                            package test.pkg;
                            import android.annotation.FlaggedApi;
                            @FlaggedApi("test.pkg.flag_b")
                            public class FlaggedException extends RuntimeException {
                                public FlaggedException() {}
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            public interface A {
                                void foo();
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            import android.annotation.FlaggedApi;
                            @FlaggedApi("test.pkg.flag_b")
                            public interface B {
                                void foo() throws FlaggedException;
                            }
                        """
                    ),
                    java(
                        """
                            package test.pkg;
                            public class C implements A, B {
                                public C() {}
                                @Override
                                public void foo() throws FlaggedException {}
                            }
                        """
                    ),
                    flaggedApiSource,
                ),
            checkCompatibilityApiReleased =
                """
                    // Signature format: 2.0
                    package test.pkg {
                      public interface A {
                        method public void foo();
                      }
                      public class C {
                        ctor public C();
                      }
                    }
                """,
            expectedIssues =
                """
                    src/test/pkg/C.java:2: warning: Public class test.pkg.C stripped of unavailable superclass test.pkg.B [HiddenSuperclass]
                    src/test/pkg/C.java:5: error: Class test.pkg.FlaggedException is guarded by @FlaggedApi(test.pkg.flag_b) but was referenced (as exception) from public method test.pkg.C.foo() [ReferencesHidden]
                """,
        )
    }
}
