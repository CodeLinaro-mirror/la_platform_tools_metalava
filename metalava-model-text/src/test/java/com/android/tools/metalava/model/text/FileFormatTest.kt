/*
 * Copyright (C) 2019 The Android Open Source Project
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

package com.android.tools.metalava.model.text

import com.android.tools.metalava.model.AdditionalOverrides
import com.android.tools.metalava.model.StripJavaLangPrefix
import com.android.tools.metalava.model.text.CustomizableProperty.Companion.ADD_ADDITIONAL_OVERRIDES
import com.android.tools.metalava.model.text.CustomizableProperty.Companion.INCLUDE_DEFAULT_PARAMETER_VALUES
import com.android.tools.metalava.model.text.CustomizableProperty.Companion.INCLUDE_RECEIVER_KEYWORD
import com.android.tools.metalava.model.text.CustomizableProperty.Companion.INCLUDE_TYPE_USE_ANNOTATIONS
import com.android.tools.metalava.model.text.CustomizableProperty.Companion.KOTLIN_NAME_TYPE_ORDER
import com.android.tools.metalava.model.text.CustomizableProperty.Companion.KOTLIN_STYLE_NULLS
import com.android.tools.metalava.model.text.CustomizableProperty.Companion.MIGRATING
import com.android.tools.metalava.model.text.CustomizableProperty.Companion.NAME
import com.android.tools.metalava.model.text.CustomizableProperty.Companion.OVERLOADED_METHOD_ORDER
import com.android.tools.metalava.model.text.CustomizableProperty.Companion.STRIP_JAVA_LANG_PREFIX
import com.android.tools.metalava.model.text.CustomizableProperty.Companion.STYLE
import com.android.tools.metalava.model.text.CustomizableProperty.Companion.SURFACE
import java.io.FilterReader
import java.io.LineNumberReader
import java.io.StringReader
import java.net.URLClassLoader
import java.nio.file.Path
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

val DEFAULTABLE_PROPERTY_NAMES =
    listOf(
        "add-additional-overrides",
        "include-receiver-keyword",
        "java-record-classes",
        "java-sealed-classes",
        "normalize-abstract-modifier",
        "normalize-final-modifier",
        "overloaded-method-order",
        "sort-whole-extends-list",
        "strip-java-lang-prefix",
        "type-argument-spacing",
    )

val DEFAULTABLE_PROPERTIES = DEFAULTABLE_PROPERTY_NAMES.joinToString { "'$it'" }

class FileFormatTest {
    private fun checkParseHeader(
        apiText: String,
        formatForLegacyFiles: FileFormat? = null,
        expectedFormat: FileFormat? = null,
        expectedError: String? = null,
        expectedNextLine: String? = null
    ) {
        val reader = LineNumberReader(StringReader(apiText.trimIndent()))
        val parseHeader = {
            FileFormat.parseHeader(Path.of("api.txt"), reader, formatForLegacyFiles)
        }
        if (expectedError == null) {
            val format = parseHeader()
            assertEquals(expectedFormat, format)
            val nextLine = reader.readLine()
            assertEquals(expectedNextLine, nextLine, "next line mismatch")
        } else {
            assertNull("cannot specify both expectedFormat and expectedError", expectedFormat)
            val e = assertThrows(ApiParseException::class.java) { parseHeader() }
            assertEquals(expectedError, e.message)
        }
    }

    /**
     * Tests that the [header] and [specifier] can be parsed to produce the [format] and vice versa.
     */
    private fun headerAndSpecifierTest(
        header: String,
        specifier: String,
        format: FileFormat,
    ) {
        assertEquals(header.trimIndent(), format.header(), message = "header does not match format")
        assertEquals(specifier, format.specifier(), message = "specifier does not match format")

        val reader = LineNumberReader(StringReader(header.trimIndent()))
        assertEquals(
            format,
            FileFormat.parseHeader(Path.of("api.txt"), reader),
            message = "format parsed from header does not match"
        )
        val nextLine = reader.readLine()
        assertNull("next line mismatch", nextLine)

        assertEquals(
            format,
            FileFormat.parseSpecifier(
                specifier,
                migratingAllowed = true,
            ),
            message = "format parsed from specifier does not match"
        )
    }

    @Test
    fun `Check format parsing, blank line between header and package`() {
        checkParseHeader(
            """
                // Signature format: 2.0

                package test.pkg {
            """,
            expectedFormat = FileFormat.V2,
            expectedNextLine = "",
        )
    }

    @Test
    fun `Check format parsing handles short reads from chunked reader`() {
        fun chunkedReader(
            text: String,
            maxCharsPerRead: Int,
            onRead: () -> Unit = {},
        ): LineNumberReader =
            object :
                LineNumberReader(
                    object : FilterReader(StringReader(text)) {
                        override fun read(cbuf: CharArray, off: Int, len: Int): Int =
                            super.read(cbuf, off, minOf(len, maxCharsPerRead))

                        // Prevent BufferedReader.read(char[], int, int) from draining internally
                        // so FileFormat.parseHeader actually receives short reads.
                        override fun ready(): Boolean = false
                    }
                ) {
                override fun read(cbuf: CharArray, off: Int, len: Int): Int {
                    onRead()
                    return super.read(cbuf, off, len)
                }
            }

        var v2Reads = 0
        val v2Reader =
            chunkedReader("// Signature format: 2.0\npackage test.pkg {\n", 2) { v2Reads++ }
        assertEquals(FileFormat.V2, FileFormat.parseHeader(Path.of("api.txt"), v2Reader))
        assertEquals("package test.pkg {", v2Reader.readLine())
        assertEquals(true, v2Reads > 1)

        var legacyReads = 0
        val legacyReader = chunkedReader("package p {\n", 1) { legacyReads++ }
        assertEquals(
            FileFormat.V2,
            FileFormat.parseHeader(Path.of("api.txt"), legacyReader, FileFormat.V2),
        )
        assertEquals("package p {", legacyReader.readLine())
        assertEquals(true, legacyReads > 1)

        val emptyReader = chunkedReader("", 1)
        assertNull(FileFormat.parseHeader(Path.of("api.txt"), emptyReader))
    }

    @Test
    fun `Check format parsing, comment after header and package`() {
        checkParseHeader(
            """
                // Signature format: 2.0
                // Some manually added comment
            """,
            expectedFormat = FileFormat.V2,
            expectedNextLine = "// Some manually added comment",
        )
    }

    @Test
    fun `Check format parsing - v1`() {
        checkParseHeader(
            """
                package test.pkg {
                  public class MyTest {
                    ctor public MyTest();
                  }
                }
            """,
            expectedError =
                "api.txt:1: Signature format error - invalid prefix, found 'package test.pkg {', expected '// Signature format: '",
        )
    }

    @Test
    fun `Check format parsing - v1 + legacy format`() {
        checkParseHeader(
            """
                package test.pkg {
                  public class MyTest {
                    ctor public MyTest();
                  }
                }
            """,
            formatForLegacyFiles = FileFormat.V2,
            expectedFormat = FileFormat.V2,
            expectedNextLine = "package test.pkg {",
        )
    }

    @Test
    fun `Check format parsing - unknown version`() {
        checkParseHeader(
            """
                // Signature format: 3.14
                package test.pkg {
                  public class MyTest {
                    ctor public MyTest();
                  }
                }
                """,
            expectedError =
                "api.txt:1: Signature format error - invalid version, found '3.14', expected one of '2.0', '4.0', '5.0', '6.0'",
        )
    }

    @Test
    fun `Check format parsing - v2`() {
        checkParseHeader(
            """
                // Signature format: 2.0
                package libcore.util {
                  @java.lang.annotation.Documented @java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.SOURCE) public @interface NonNull {
                    method public abstract int from() default java.lang.Integer.MIN_VALUE;
                    method public abstract int to() default java.lang.Integer.MAX_VALUE;
                  }
                }
            """,
            expectedFormat = FileFormat.V2,
            expectedNextLine = "package libcore.util {",
        )
    }

    @Test
    fun `Check format parsing - v4`() {
        checkParseHeader(
            """
                // Signature format: 4.0
                package androidx.collection {
                  public final class LruCacheKt {
                    ctor public LruCacheKt();
                  }
                }
            """,
            expectedFormat = FileFormat.V4,
            expectedNextLine = "package androidx.collection {",
        )
    }

    @Test
    fun `Check format parsing - v2 non-unix newlines`() {
        checkParseHeader(
            "" +
                "// Signature format: 2.0\r\n" +
                "package libcore.util {\r\n" +
                "  @java.lang.annotation.Documented @java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.SOURCE) public @interface NonNull {\r\n" +
                "    method public abstract int from() default java.lang.Integer.MIN_VALUE;\r\n" +
                "    method public abstract int to() default java.lang.Integer.MAX_VALUE;\r\n" +
                "  }\r\n" +
                "}\r\n",
            expectedFormat = FileFormat.V2,
            expectedNextLine = "package libcore.util {",
        )
    }

    @Test
    fun `Check format parsing, shortened prefix - v2 non-unix newlines`() {
        checkParseHeader(
            "" +
                "// Signature for\r\n" +
                "package libcore.util {\r\n" +
                "  @java.lang.annotation.Documented @java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.SOURCE) public @interface NonNull {\r\n" +
                "    method public abstract int from() default java.lang.Integer.MIN_VALUE;\r\n" +
                "    method public abstract int to() default java.lang.Integer.MAX_VALUE;\r\n" +
                "  }\r\n" +
                "}\r\n",
            expectedError =
                "api.txt:1: Signature format error - invalid prefix, found '// Signature for', expected '// Signature format: '",
        )
    }

    @Test
    fun `Check format parsing - invalid`() {
        checkParseHeader(
            """
                blah blah
            """,
            expectedError =
                "api.txt:1: Signature format error - invalid prefix, found 'blah blah', expected '// Signature format: '",
        )
    }

    @Test
    fun `Check format parsing - blank`() {
        checkParseHeader("")
    }

    @Test
    fun `Check format parsing - blank - multiple lines`() {
        checkParseHeader(
            """



            """,
        )
    }

    @Test
    fun `Check format parsing - not blank, multiple lines of white space, then some text`() {
        checkParseHeader(
            """


                blah blah
            """,
            expectedError =
                "api.txt:1: Signature format error - invalid prefix, found '', expected '// Signature format: '",
        )
    }

    @Test
    fun `Check format parsing - v4 + kotlin-style-nulls=no but no migrating`() {
        checkParseHeader(
            """
                // Signature format: 4.0
                // - kotlin-style-nulls=no
            """,
            expectedError =
                "api.txt:2: Signature format error - must provide a 'migrating' property when customizing version 4.0",
        )
    }

    @Test
    fun `Check header and specifier - v4 + kotlin-style-nulls=no,migrating=test`() {
        headerAndSpecifierTest(
            header =
                """
                // Signature format: 4.0
                // - kotlin-style-nulls=no
                // - migrating=test

            """,
            specifier = "4.0:kotlin-style-nulls=no,migrating=test",
            format =
                FileFormat.V4.buildCopy {
                    this[KOTLIN_STYLE_NULLS] = false
                    this[MIGRATING] = "test"
                },
        )
    }

    @Test
    fun `Check header and specifier - v2 + kotlin-style-nulls=yes,migrating=test`() {
        headerAndSpecifierTest(
            header =
                """
                // Signature format: 2.0
                // - kotlin-style-nulls=yes
                // - migrating=test

            """,
            specifier = "2.0:kotlin-style-nulls=yes,migrating=test",
            format =
                FileFormat.V2.buildCopy {
                    this[KOTLIN_STYLE_NULLS] = true
                    this[MIGRATING] = "test"
                },
        )
    }

    @Test
    fun `Check header and specifier - v5`() {
        headerAndSpecifierTest(
            header =
                """
                    // Signature format: 5.0

                """,
            specifier = "5.0",
            format = FileFormat.V5,
        )
    }

    @Test
    fun `Check format parsing - v5 - no properties with package`() {
        checkParseHeader(
            """
                // Signature format: 5.0
                package fred {
            """,
            expectedFormat = FileFormat.V5,
            expectedNextLine = "package fred {",
        )
    }

    @Test
    fun `Check format parsing - v5 - invalid property`() {
        checkParseHeader(
            """
                // Signature format: 5.0
                // - foo=fred
                package fred {
            """,
            expectedError =
                "api.txt:2: Signature format error - unknown format property name `foo`, expected one of $FILE_FORMAT_PROPERTIES"
        )
    }

    @Test
    fun `Check format parsing - v5 - kotlin-style-nulls property`() {
        checkParseHeader(
            """
                // Signature format: 5.0
                // - kotlin-style-nulls=no
                package fred {
            """,
            expectedFormat = FileFormat.V5.buildCopy { this[KOTLIN_STYLE_NULLS] = false },
            expectedNextLine = "package fred {",
        )
    }

    @Test
    fun `Check format parsing - v6 - no properties`() {
        checkParseHeader(
            """
                // Signature format: 6.0
                package fred {
            """,
            expectedFormat = FileFormat.V6,
            expectedNextLine = "package fred {",
        )
    }

    @Test
    fun `Check header and specifier - v2`() {
        headerAndSpecifierTest(
            header =
                """
                    // Signature format: 2.0

                """,
            specifier = "2.0",
            format = FileFormat.V2,
        )
    }

    @Test
    fun `Check header and specifier - v2 + kotlin-style-nulls=yes + migrating=test`() {
        headerAndSpecifierTest(
            header =
                """
                // Signature format: 2.0
                // - kotlin-style-nulls=yes
                // - migrating=test

            """,
            specifier = "2.0:kotlin-style-nulls=yes,migrating=test",
            format =
                FileFormat.V2.buildCopy {
                    this[KOTLIN_STYLE_NULLS] = true
                    this[MIGRATING] = "test"
                }
        )
    }

    @Test
    fun `Check header and specifier - v4 + kotlin-style-nulls=no`() {
        headerAndSpecifierTest(
            header =
                """
                // Signature format: 4.0
                // - kotlin-style-nulls=no
                // - migrating=test

            """,
            specifier = "4.0:kotlin-style-nulls=no,migrating=test",
            format =
                FileFormat.V4.buildCopy {
                    this[KOTLIN_STYLE_NULLS] = false
                    this[MIGRATING] = "test"
                },
        )
    }

    @Test
    fun `Check header - v2 + overloaded-method-order=source but no migrating`() {
        assertEquals(
            // The full specifier is only output when migrating is specified.
            "// Signature format: 2.0\n",
            FileFormat.V2.buildCopy {
                    this[OVERLOADED_METHOD_ORDER] = FileFormat.OverloadedMethodOrder.SOURCE
                }
                .header()
        )
    }

    @Test
    fun `Check no ',' in migrating`() {
        val e =
            assertThrows(IllegalStateException::class.java) {
                FileFormat.V2.buildCopy { this[MIGRATING] = "a,b" }
            }
        assertEquals(
            """invalid value for property 'migrating': 'a,b' contains at least one invalid character from the set {',', '\n'}""",
            e.message
        )
    }

    @Test
    fun `Check header and specifier - v5 + overloaded-method-order=source`() {
        headerAndSpecifierTest(
            header =
                """
                // Signature format: 5.0
                // - overloaded-method-order=source

            """,
            specifier = "5.0:overloaded-method-order=source",
            format =
                FileFormat.V5.buildCopy {
                    this[OVERLOADED_METHOD_ORDER] = FileFormat.OverloadedMethodOrder.SOURCE
                },
        )
    }

    @Test
    fun `Check header and specifier - v5 + overloaded-method-order=source,migrating=test`() {
        headerAndSpecifierTest(
            header =
                """
                // Signature format: 5.0
                // - migrating=test
                // - overloaded-method-order=source

            """,
            specifier = "5.0:migrating=test,overloaded-method-order=source",
            format =
                FileFormat.V5.buildCopy {
                    this[OVERLOADED_METHOD_ORDER] = FileFormat.OverloadedMethodOrder.SOURCE
                    this[MIGRATING] = "test"
                },
        )
    }

    @Test
    fun `Check header and specifier - v5 + strip-java-lang-prefix=always`() {
        headerAndSpecifierTest(
            header =
                """
                    // Signature format: 5.0
                    // - migrating=test
                    // - strip-java-lang-prefix=always

                """,
            specifier = "5.0:migrating=test,strip-java-lang-prefix=always",
            format =
                FileFormat.V5.buildCopy {
                    this[STRIP_JAVA_LANG_PREFIX] = StripJavaLangPrefix.ALWAYS
                    this[MIGRATING] = "test"
                },
        )
    }

    @Test
    fun `Check header and specifier - v5 + style=java`() {
        headerAndSpecifierTest(
            header =
                """
                // Signature format: 5.0
                // - style=java

            """,
            specifier = "5.0:style=java",
            format =
                FileFormat.V5.buildCopy {
                    this[STYLE] = FileFormat.NamedStyle.JAVA
                    this[INCLUDE_DEFAULT_PARAMETER_VALUES] = false
                    this[KOTLIN_STYLE_NULLS] = false
                },
        )
    }

    @Test
    fun `Check header and specifier - v5 + kotlin-style-nulls=yes,style=java`() {
        headerAndSpecifierTest(
            header =
                """
                // Signature format: 5.0
                // - style=java
                // - kotlin-style-nulls=yes

            """,
            specifier = "5.0:style=java,kotlin-style-nulls=yes",
            format =
                FileFormat.V5.buildCopy {
                    this[STYLE] = FileFormat.NamedStyle.JAVA
                    this[INCLUDE_DEFAULT_PARAMETER_VALUES] = false
                    this[KOTLIN_STYLE_NULLS] = true
                },
        )
    }

    @Test
    fun `Check header and specifier - v5 + style=kotlin`() {
        headerAndSpecifierTest(
            header =
                """
                // Signature format: 5.0
                // - style=kotlin

            """,
            specifier = "5.0:style=kotlin",
            format = FileFormat.V5.buildCopy { this[STYLE] = FileFormat.NamedStyle.KOTLIN },
        )
    }

    @Test
    fun `Check header and specifier - v5 + include-default-parameter-values=no,style=kotlin`() {
        headerAndSpecifierTest(
            header =
                """
                // Signature format: 5.0
                // - style=kotlin
                // - include-default-parameter-values=no

            """,
            specifier = "5.0:style=kotlin,include-default-parameter-values=no",
            format =
                FileFormat.V5.buildCopy {
                    this[STYLE] = FileFormat.NamedStyle.KOTLIN
                    this[INCLUDE_DEFAULT_PARAMETER_VALUES] = false
                },
        )
    }

    @Test
    fun `Check header and specifier - v5 + kotlinNameTypeOrder=yes`() {
        headerAndSpecifierTest(
            header =
                """
                // Signature format: 5.0
                // - kotlin-name-type-order=yes

            """,
            specifier = "5.0:kotlin-name-type-order=yes",
            format = FileFormat.V5.buildCopy { this[KOTLIN_NAME_TYPE_ORDER] = true },
        )
    }

    @Test
    fun `Check header and specifier - v5 + include-type-use-annotations=yes,kotlin-name-type-order=yes`() {
        headerAndSpecifierTest(
            header =
                """
                // Signature format: 5.0
                // - include-type-use-annotations=yes
                // - kotlin-name-type-order=yes

            """,
            specifier = "5.0:include-type-use-annotations=yes,kotlin-name-type-order=yes",
            format =
                FileFormat.V5.buildCopy {
                    this[INCLUDE_TYPE_USE_ANNOTATIONS] = true
                    this[KOTLIN_NAME_TYPE_ORDER] = true
                },
        )
    }

    @Test
    fun `Check that include-type-use-annotations=yes cannot be set without kotlin-name-type-order=yes`() {
        val e =
            assertThrows(IllegalStateException::class.java) {
                checkParseHeader(
                    """
                    // Signature format: 5.0
                    // - kotlin-name-type-order=no
                    // - include-type-use-annotations=yes
                """
                        .trimIndent()
                )
            }
        assertEquals(
            "Type-use annotations can only be included in signatures when `kotlin-name-type-order=yes` is set",
            e.message
        )
    }

    @Test
    fun `Check name with valid and invalid values`() {
        fun checkValidName(name: String) {
            headerAndSpecifierTest(
                header =
                    """
                // Signature format: 5.0
                // - name=$name

            """,
                specifier = "5.0:name=$name",
                format = FileFormat.V5.buildCopy { this[NAME] = name },
            )
        }

        fun checkInvalidName(name: String) {
            val e =
                assertThrows(IllegalStateException::class.java) {
                    FileFormat.V5.buildCopy { this[NAME] = name }
                }

            assertEquals(
                """invalid value for property 'name': '$name' must start with a lower case letter, contain any number of lower case letters, numbers and hyphens, and end with either a lowercase letter or number""",
                e.message
            )
        }

        checkValidName("a")
        checkValidName("a1")
        checkValidName("a--1")
        checkValidName("large-name")

        checkInvalidName("")
        checkInvalidName("1")
        checkInvalidName("-")
        checkInvalidName("a-")
        checkInvalidName("aBa")
    }

    @Test
    fun `Check surface with valid and invalid values`() {
        fun checkValidSurface(surface: String) {
            headerAndSpecifierTest(
                header =
                    """
                // Signature format: 5.0
                // - surface=$surface

            """,
                specifier = "5.0:surface=$surface",
                format = FileFormat.V5.buildCopy { this[SURFACE] = surface },
            )
        }

        fun checkInvalidSurface(surface: String) {
            val e =
                assertThrows(IllegalStateException::class.java) {
                    FileFormat.V5.buildCopy { this[SURFACE] = surface }
                }

            assertEquals(
                """invalid value for property 'surface': '$surface' must start with a lower case letter, contain any number of lower case letters, numbers and hyphens, and end with either a lowercase letter or number""",
                e.message
            )
        }

        checkValidSurface("a")
        checkValidSurface("a1")
        checkValidSurface("a--1")
        checkValidSurface("large-surface")

        checkInvalidSurface("")
        checkInvalidSurface("1")
        checkInvalidSurface("-")
        checkInvalidSurface("a-")
        checkInvalidSurface("aBa")
    }

    @Test
    fun `Check defaultable properties`() {
        assertEquals(DEFAULTABLE_PROPERTY_NAMES, FileFormat.defaultableProperties())
    }

    @Test
    fun `Check parseDefaults overloaded-method-order=source`() {
        val defaults = FileFormat.parseDefaults("overloaded-method-order=source")
        assertEquals(FileFormat.OverloadedMethodOrder.SOURCE, defaults[OVERLOADED_METHOD_ORDER])
    }

    @Test
    fun `Check parseDefaults kotlin-style-nulls=yes`() {
        val e =
            assertThrows(ApiParseException::class.java) {
                FileFormat.parseDefaults("kotlin-style-nulls=yes")
            }
        assertEquals(
            "unknown format property name `kotlin-style-nulls`, expected one of $DEFAULTABLE_PROPERTIES",
            e.message
        )
    }

    @Test
    fun `Check parseDefaults foo=bar`() {
        val e = assertThrows(ApiParseException::class.java) { FileFormat.parseDefaults("foo=bar") }
        assertEquals(
            "unknown format property name `foo`, expected one of $DEFAULTABLE_PROPERTIES",
            e.message
        )
    }

    @Test
    fun `Check defaults are not written to header or specifier`() {
        val defaults = FileFormat.parseDefaults("add-additional-overrides=yes")
        val format = FileFormat.V5.copy(formatDefaults = defaults)
        // Defaults should not be written to the header or specifier.
        assertEquals(
            """
                // Signature format: 5.0

            """
                .trimIndent(),
            format.header()
        )
        assertEquals("5.0", format.specifier())
    }

    @Test
    fun `Check get does not apply defaults`() {
        val formatDefaults = FileFormat.parseDefaults("strip-java-lang-prefix=never")
        val format =
            FileFormat.V2.copy(formatDefaults = formatDefaults).buildCopy {
                this[INCLUDE_DEFAULT_PARAMETER_VALUES] = true
            }

        val properties = buildString {
            for (property in CustomizableProperty.entries) {
                val value = format.getAsString(property)
                if (value != null) {
                    append(property.propertyName)
                    append("=")
                    append(value)
                    append("\n")
                }
            }
        }

        assertEquals(
            """
                include-default-parameter-values=yes
            """
                .trimIndent(),
            properties.trim()
        )
    }

    @Test
    fun `Check getWithDefault applies defaults`() {
        val formatDefaults = FileFormat.parseDefaults("strip-java-lang-prefix=never")
        val format = FileFormat.V2.copy(formatDefaults = formatDefaults)

        val properties = buildString {
            for (property in CustomizableProperty.entries) {
                val value = format.getWithDefault(property)
                if (value != null) {
                    append(property.propertyName)
                    append("=")
                    append(value)
                    append("\n")
                }
            }
        }

        assertEquals(
            """
                add-additional-overrides=minimal
                include-default-parameter-values=no
                include-receiver-keyword=no
                include-type-use-annotations=no
                java-record-classes=no
                java-sealed-classes=no
                kotlin-name-type-order=no
                kotlin-style-nulls=no
                normalize-abstract-modifier=no
                normalize-final-modifier=no
                overloaded-method-order=signature
                sort-whole-extends-list=no
                strip-java-lang-prefix=never
                type-argument-spacing=legacy
            """
                .trimIndent(),
            properties.trim()
        )
    }

    @Test
    fun `Check Version defaults match companion constants and concurrent header parsing`() {
        assertSame(FileFormat.V2, FileFormat.Version.V2.defaults)
        assertSame(FileFormat.V4, FileFormat.Version.V4.defaults)
        assertSame(FileFormat.V5, FileFormat.Version.V5.defaults)
        assertSame(FileFormat.V6, FileFormat.Version.V6.defaults)

        val headers =
            listOf(
                "// Signature format: 2.0\n" to FileFormat.V2,
                "// Signature format: 4.0\n" to FileFormat.V4,
                "// Signature format: 5.0\n" to FileFormat.V5,
                "// Signature format: 6.0\n" to FileFormat.V6,
                "// Signature format: 5.0\n// - style=java\n" to
                    FileFormat.parseSpecifier("5.0:style=java"),
                "// Signature format: 5.0\n// - style=kotlin\n" to
                    FileFormat.parseSpecifier("5.0:style=kotlin"),
            )

        val threadCount = 16
        val executor = Executors.newFixedThreadPool(threadCount)
        try {
            val barrier = CyclicBarrier(threadCount)
            val futures =
                (0 until threadCount).map { threadIndex ->
                    executor.submit {
                        barrier.await(10, TimeUnit.SECONDS)
                        repeat(100) { iteration ->
                            val (headerText, expected) =
                                headers[(threadIndex + iteration) % headers.size]
                            val parsed =
                                FileFormat.parseHeader(
                                    Path.of("api.txt"),
                                    LineNumberReader(StringReader(headerText)),
                                )
                            assertEquals(expected, parsed)
                            for (version in FileFormat.Version.entries) {
                                assertEquals(version, version.defaults.version)
                            }
                            assertEquals(
                                false,
                                FileFormat.NamedStyle.JAVA.propertyMap[KOTLIN_STYLE_NULLS],
                            )
                            assertEquals(
                                true,
                                FileFormat.NamedStyle.KOTLIN.propertyMap[KOTLIN_STYLE_NULLS],
                            )
                        }
                    }
                }
            for (future in futures) {
                future.get(30, TimeUnit.SECONDS)
            }
        } finally {
            executor.shutdownNow()
        }
    }

    /**
     * Parallel-capable child-first [URLClassLoader] that reloads [FileFormat] and its property
     * types in isolation so each iteration starts with uninitialized `<clinit>` and cold lazy
     * [FileFormat.NamedStyle.propertyMap] delegates.
     */
    private class ChildFirstFileFormatClassLoader :
        URLClassLoader(
            arrayOf(FileFormat::class.java.protectionDomain.codeSource.location),
            FileFormat::class.java.classLoader,
        ) {
        override fun loadClass(name: String, resolve: Boolean): Class<*> {
            if (shouldLoadLocally(name)) {
                synchronized(getClassLoadingLock(name)) {
                    var loaded = findLoadedClass(name)
                    if (loaded == null) {
                        loaded = findClass(name)
                    }
                    if (resolve) {
                        resolveClass(loaded)
                    }
                    return loaded
                }
            }
            return super.loadClass(name, resolve)
        }

        companion object {
            init {
                registerAsParallelCapable()
            }

            /** Returns `true` for [FileFormat] and its property classes to load locally. */
            private fun shouldLoadLocally(name: String): Boolean =
                name.startsWith("com.android.tools.metalava.model.text.FileFormat") ||
                    name.startsWith("com.android.tools.metalava.model.text.CustomizableProperty") ||
                    name.startsWith("com.android.tools.metalava.model.text.BasePropertyMap") ||
                    name.startsWith("com.android.tools.metalava.model.text.PropertyMap") ||
                    name.startsWith("com.android.tools.metalava.model.text.MutablePropertyMap")
        }
    }

    @Test
    fun `Check concurrent cold class initialization of FileFormat, Version, and NamedStyle`() {
        val threadCount = 6
        val executor = Executors.newFixedThreadPool(threadCount)
        try {
            repeat(20) {
                ChildFirstFileFormatClassLoader().use { loader ->
                    val barrier = CyclicBarrier(threadCount)
                    val fileFormatFuture =
                        executor.submit<Any> {
                            barrier.await(10, TimeUnit.SECONDS)
                            val fileFormatClass =
                                Class.forName(
                                    "com.android.tools.metalava.model.text.FileFormat",
                                    true,
                                    loader,
                                )
                            val companion = fileFormatClass.getField("Companion").get(null)
                            companion.javaClass.getMethod("getV6").invoke(companion)
                        }
                    val versionFuture =
                        executor.submit<List<Any>> {
                            barrier.await(10, TimeUnit.SECONDS)
                            val versionClass =
                                Class.forName(
                                    "com.android.tools.metalava.model.text.FileFormat\$Version",
                                    true,
                                    loader,
                                )
                            val getDefaults = versionClass.getMethod("getDefaults")
                            versionClass.enumConstants.map { getDefaults.invoke(it) }
                        }
                    val overridableDefaultsFutures =
                        (0 until 2).map {
                            executor.submit<List<Any>> {
                                barrier.await(10, TimeUnit.SECONDS)
                                val versionClass =
                                    Class.forName(
                                        "com.android.tools.metalava.model.text.FileFormat\$Version",
                                        true,
                                        loader,
                                    )
                                val getOverridableDefaults =
                                    versionClass.getMethod("getOverridableDefaults")
                                versionClass.enumConstants.map { getOverridableDefaults.invoke(it) }
                            }
                        }
                    val styleFutures =
                        (0 until 2).map { index ->
                            executor.submit<Pair<Any, Any>> {
                                barrier.await(10, TimeUnit.SECONDS)
                                val namedStyleClass =
                                    Class.forName(
                                        "com.android.tools.metalava.model.text.FileFormat\$NamedStyle",
                                        true,
                                        loader,
                                    )
                                val getPropertyMap = namedStyleClass.getMethod("getPropertyMap")
                                val constants = namedStyleClass.enumConstants
                                val firstStyle = constants[index % constants.size]
                                val secondStyle = constants[(index + 1) % constants.size]
                                val firstMap = getPropertyMap.invoke(firstStyle)
                                val secondMap = getPropertyMap.invoke(secondStyle)
                                val isEmptyMethod = firstMap.javaClass.getMethod("isEmpty")
                                assertFalse(isEmptyMethod.invoke(firstMap) as Boolean)
                                assertFalse(isEmptyMethod.invoke(secondMap) as Boolean)
                                if (index == 0) {
                                    firstMap to secondMap
                                } else {
                                    secondMap to firstMap
                                }
                            }
                        }

                    val v6FromCompanion = fileFormatFuture.get(30, TimeUnit.SECONDS)
                    val versionDefaults = versionFuture.get(30, TimeUnit.SECONDS)
                    assertEquals(4, versionDefaults.size)
                    assertSame(v6FromCompanion, versionDefaults.last())

                    val overridable0 = overridableDefaultsFutures[0].get(30, TimeUnit.SECONDS)
                    val overridable1 = overridableDefaultsFutures[1].get(30, TimeUnit.SECONDS)
                    assertEquals(4, overridable0.size)
                    for (i in overridable0.indices) {
                        assertSame(overridable0[i], overridable1[i])
                    }
                    val isEmptyMethod = overridable0[0].javaClass.getMethod("isEmpty")
                    assertTrue(isEmptyMethod.invoke(overridable0[0]) as Boolean)
                    assertTrue(isEmptyMethod.invoke(overridable0[1]) as Boolean)
                    assertTrue(isEmptyMethod.invoke(overridable0[2]) as Boolean)
                    assertTrue(isEmptyMethod.invoke(overridable0[3]) as Boolean)

                    val (javaMap0, kotlinMap0) = styleFutures[0].get(30, TimeUnit.SECONDS)
                    val (javaMap1, kotlinMap1) = styleFutures[1].get(30, TimeUnit.SECONDS)
                    assertSame(javaMap0, javaMap1)
                    assertSame(kotlinMap0, kotlinMap1)
                }
            }
        } finally {
            executor.shutdownNow()
        }
    }

    @Test
    fun `Check header and specifier with add-additional-overrides values`() {
        headerAndSpecifierTest(
            header =
                """
                    // Signature format: 5.0
                    // - add-additional-overrides=minimal

                """,
            specifier = "5.0:add-additional-overrides=minimal",
            format =
                FileFormat.V5.buildCopy {
                    this[ADD_ADDITIONAL_OVERRIDES] = AdditionalOverrides.MINIMAL
                },
        )
        headerAndSpecifierTest(
            header =
                """
                    // Signature format: 6.0
                    // - add-additional-overrides=minimal

                """,
            specifier = "6.0:add-additional-overrides=minimal",
            format =
                FileFormat.V6.buildCopy {
                    this[ADD_ADDITIONAL_OVERRIDES] = AdditionalOverrides.MINIMAL
                },
        )
        headerAndSpecifierTest(
            header =
                """
                    // Signature format: 6.0
                    // - add-additional-overrides=no

                """,
            specifier = "6.0:add-additional-overrides=no",
            format =
                FileFormat.V6.buildCopy { this[ADD_ADDITIONAL_OVERRIDES] = AdditionalOverrides.NO },
        )
    }

    @Test
    fun `Check header and specifier with v6 add-additional-overrides=yes`() {
        headerAndSpecifierTest(
            header =
                """
                    // Signature format: 6.0
                    // - add-additional-overrides=yes

                """,
            specifier = "6.0:add-additional-overrides=yes",
            format =
                FileFormat.V6.buildCopy {
                    this[ADD_ADDITIONAL_OVERRIDES] = AdditionalOverrides.YES
                },
        )
        headerAndSpecifierTest(
            header =
                """
                    // Signature format: 6.0
                    // - style=java
                    // - add-additional-overrides=yes

                """,
            specifier = "6.0:style=java,add-additional-overrides=yes",
            format =
                FileFormat.V6.buildCopy {
                    this[STYLE] = FileFormat.NamedStyle.JAVA
                    this[ADD_ADDITIONAL_OVERRIDES] = AdditionalOverrides.YES
                },
        )
    }

    @Test
    fun `Check add-additional-overrides defaults to minimal across all versions`() {
        // Without --format-defaults, all versions default to minimal.
        assertEquals(AdditionalOverrides.MINIMAL, FileFormat.V2[ADD_ADDITIONAL_OVERRIDES])
        assertEquals(AdditionalOverrides.MINIMAL, FileFormat.V4[ADD_ADDITIONAL_OVERRIDES])
        assertEquals(AdditionalOverrides.MINIMAL, FileFormat.V5[ADD_ADDITIONAL_OVERRIDES])
        assertEquals(AdditionalOverrides.MINIMAL, FileFormat.V6[ADD_ADDITIONAL_OVERRIDES])
        assertNull(FileFormat.V6.getAsString(ADD_ADDITIONAL_OVERRIDES))
        assertEquals("minimal", FileFormat.V6.getWithDefault(ADD_ADDITIONAL_OVERRIDES))
        assertEquals("// Signature format: 6.0\n", FileFormat.V6.header())
        assertEquals("6.0", FileFormat.V6.specifier())

        // 6.0 with style=java also defaults to minimal and omits add-additional-overrides.
        val v6Java = FileFormat.parseSpecifier("6.0:style=java")
        assertEquals(AdditionalOverrides.MINIMAL, v6Java[ADD_ADDITIONAL_OVERRIDES])
        assertEquals("// Signature format: 6.0\n// - style=java\n", v6Java.header())

        // --format-defaults overrides the default without emitting it in the header.
        val yesDefaults = FileFormat.parseDefaults("add-additional-overrides=yes")
        val v6WithYesDefault = FileFormat.V6.copy(formatDefaults = yesDefaults)
        assertEquals(AdditionalOverrides.YES, v6WithYesDefault[ADD_ADDITIONAL_OVERRIDES])
        assertEquals("yes", v6WithYesDefault.getWithDefault(ADD_ADDITIONAL_OVERRIDES))
        assertEquals("// Signature format: 6.0\n", v6WithYesDefault.header())
        assertEquals("6.0", v6WithYesDefault.specifier())

        val v6JavaWithYesDefault = v6Java.copy(formatDefaults = yesDefaults)
        assertEquals(
            AdditionalOverrides.YES,
            v6JavaWithYesDefault[ADD_ADDITIONAL_OVERRIDES],
        )
        assertEquals(
            "// Signature format: 6.0\n// - style=java\n",
            v6JavaWithYesDefault.header(),
        )

        // Unrelated --format-defaults do not change the default or override fixed 6.0 properties.
        val orderDefaults = FileFormat.parseDefaults("overloaded-method-order=source")
        val v6WithOrderDefault = FileFormat.V6.copy(formatDefaults = orderDefaults)
        assertEquals(AdditionalOverrides.MINIMAL, v6WithOrderDefault[ADD_ADDITIONAL_OVERRIDES])
        assertEquals(
            FileFormat.OverloadedMethodOrder.SIGNATURE,
            v6WithOrderDefault[OVERLOADED_METHOD_ORDER],
        )

        // Explicit add-additional-overrides=yes in 6.0 beats --format-defaults and is preserved.
        val minimalDefaults = FileFormat.parseDefaults("add-additional-overrides=minimal")
        val v6ExplicitYes =
            FileFormat.parseSpecifier("6.0:style=java,add-additional-overrides=yes")
                .copy(formatDefaults = minimalDefaults)
        assertEquals(AdditionalOverrides.YES, v6ExplicitYes[ADD_ADDITIONAL_OVERRIDES])
        assertEquals("yes", v6ExplicitYes.getAsString(ADD_ADDITIONAL_OVERRIDES))
        assertEquals(
            """
                // Signature format: 6.0
                // - style=java
                // - add-additional-overrides=yes

            """
                .trimIndent(),
            v6ExplicitYes.header(),
        )
        assertEquals("6.0:style=java,add-additional-overrides=yes", v6ExplicitYes.specifier())
    }

    @Test
    fun `Check Builder remove clears explicit property`() {
        val minimalDefaults = FileFormat.parseDefaults("add-additional-overrides=minimal")
        val v6WithExplicitYes =
            FileFormat.V6.copy(formatDefaults = minimalDefaults).buildCopy {
                this[STYLE] = FileFormat.NamedStyle.JAVA
                this[ADD_ADDITIONAL_OVERRIDES] = AdditionalOverrides.YES
            }
        assertEquals(AdditionalOverrides.YES, v6WithExplicitYes[ADD_ADDITIONAL_OVERRIDES])

        val cleared = v6WithExplicitYes.buildCopy { remove(ADD_ADDITIONAL_OVERRIDES) }
        assertNull(cleared.getAsString(ADD_ADDITIONAL_OVERRIDES))
        assertEquals(AdditionalOverrides.MINIMAL, cleared[ADD_ADDITIONAL_OVERRIDES])
        assertEquals("// Signature format: 6.0\n// - style=java\n", cleared.header())

        // Setting a property after removing it in the same builder keeps the new value.
        val removedThenSet =
            v6WithExplicitYes.buildCopy {
                remove(ADD_ADDITIONAL_OVERRIDES)
                this[ADD_ADDITIONAL_OVERRIDES] = AdditionalOverrides.NO
            }
        assertEquals(AdditionalOverrides.NO, removedThenSet[ADD_ADDITIONAL_OVERRIDES])
        assertEquals("no", removedThenSet.getAsString(ADD_ADDITIONAL_OVERRIDES))

        // Removing a property after setting it in the same builder clears it.
        val setThenRemoved =
            FileFormat.V6.copy(formatDefaults = minimalDefaults).buildCopy {
                this[ADD_ADDITIONAL_OVERRIDES] = AdditionalOverrides.YES
                remove(ADD_ADDITIONAL_OVERRIDES)
            }
        assertNull(setThenRemoved.getAsString(ADD_ADDITIONAL_OVERRIDES))
        assertEquals(AdditionalOverrides.MINIMAL, setThenRemoved[ADD_ADDITIONAL_OVERRIDES])
    }

    @Test
    fun `Check parseDefaults with add-additional-overrides=minimal`() {
        val defaults = FileFormat.parseDefaults("add-additional-overrides=minimal")
        val format = FileFormat.V5.copy(formatDefaults = defaults)
        assertEquals(AdditionalOverrides.MINIMAL, format[ADD_ADDITIONAL_OVERRIDES])
        assertEquals("// Signature format: 5.0\n", format.header())
        assertEquals("5.0", format.specifier())
    }

    @Test
    fun `Check invalid add-additional-overrides value`() {
        val e =
            assertThrows(ApiParseException::class.java) {
                FileFormat.parseSpecifier("5.0:add-additional-overrides=invalid")
            }
        assertEquals(
            "unexpected value for add-additional-overrides, found 'invalid', expected one of 'no', 'yes' or 'minimal'",
            e.message,
        )
    }

    @Test
    fun `Check include-receiver-keyword defaults to false and supports --format-defaults`() {
        assertFalse(FileFormat.V2[INCLUDE_RECEIVER_KEYWORD])
        assertFalse(FileFormat.V4[INCLUDE_RECEIVER_KEYWORD])
        assertFalse(FileFormat.V5[INCLUDE_RECEIVER_KEYWORD])
        assertFalse(FileFormat.V6[INCLUDE_RECEIVER_KEYWORD])

        val defaults = FileFormat.parseDefaults("include-receiver-keyword=yes")
        val format = FileFormat.V5.copy(formatDefaults = defaults)
        assertTrue(format[INCLUDE_RECEIVER_KEYWORD])
        assertEquals("// Signature format: 5.0\n", format.header())
        assertEquals("5.0", format.specifier())
    }
}
