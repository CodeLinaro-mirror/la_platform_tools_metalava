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

package com.android.tools.metalava.apilevels

import com.google.gson.GsonBuilder
import com.google.gson.JsonElement
import java.io.PrintWriter
import java.io.StringWriter
import kotlin.test.assertNotEquals
import org.junit.Test

/** Unit tests for [ApiJsonPrinter]. */
class ApiJsonPrinterTest {

    /**
     * Prints [api] with [ApiJsonPrinter] and formats the resulting JSON with pretty printing for
     * readable assertions.
     */
    private fun printPrettyJson(api: Api): String {
        val stringWriter = StringWriter()
        PrintWriter(stringWriter).use { writer -> ApiJsonPrinter().print(api, writer) }

        val gson = GsonBuilder().disableHtmlEscaping().setPrettyPrinting().create()
        val jsonElement = gson.fromJson(stringWriter.toString(), JsonElement::class.java)
        return gson.toJson(jsonElement)
    }

    @Test
    fun `Classes, methods, and fields are printed in sorted order`() {
        val v1 = ApiHistoryUpdater.forApiVersion(ApiVersion.fromString("1.0.0"))
        val v2 = ApiHistoryUpdater.forApiVersion(ApiVersion.fromString("1.1.0"))
        val api = Api(useInternalNames = false)

        // Add classes in non-sorted order across enough distinct names that HashMap bucket order
        // will not match alphabetical order under any hash seed.
        val classNames =
            listOf(
                "test.pkg.Zulu",
                "test.pkg.Foo.Bar",
                "test.pkg.Foo",
                "test.pkg.Alpha",
                "test.pkg.Delta",
                "test.pkg.Bravo",
                "test.pkg.Echo",
                "test.pkg.Charlie",
            )
        for (name in classNames) {
            api.updateClass(
                name = name,
                updater = v1,
                deprecated = name == "test.pkg.Foo.Bar",
                isEnum = false,
            )
        }

        // Add methods and fields in reverse alphabetical order.
        val foo = api.findClass("test.pkg.Foo")!!
        foo.updateMethod(signature = "zeta<T>(T)", updater = v2, deprecated = false)
        foo.updateMethod(signature = "alpha()", updater = v1, deprecated = true)
        foo.updateField(name = "FIELD_B", updater = v2, deprecated = false)
        foo.updateField(name = "FIELD_A", updater = v1, deprecated = true)

        val expectedJson =
            """
                [
                  {
                    "class": "test.pkg.Alpha",
                    "addedIn": "1.0.0",
                    "methods": [],
                    "fields": []
                  },
                  {
                    "class": "test.pkg.Bravo",
                    "addedIn": "1.0.0",
                    "methods": [],
                    "fields": []
                  },
                  {
                    "class": "test.pkg.Charlie",
                    "addedIn": "1.0.0",
                    "methods": [],
                    "fields": []
                  },
                  {
                    "class": "test.pkg.Delta",
                    "addedIn": "1.0.0",
                    "methods": [],
                    "fields": []
                  },
                  {
                    "class": "test.pkg.Echo",
                    "addedIn": "1.0.0",
                    "methods": [],
                    "fields": []
                  },
                  {
                    "class": "test.pkg.Foo",
                    "addedIn": "1.0.0",
                    "methods": [
                      {
                        "method": "alpha()",
                        "addedIn": "1.0.0",
                        "deprecatedIn": "1.0.0"
                      },
                      {
                        "method": "zeta<T>(T)",
                        "addedIn": "1.1.0"
                      }
                    ],
                    "fields": [
                      {
                        "field": "FIELD_A",
                        "addedIn": "1.0.0",
                        "deprecatedIn": "1.0.0"
                      },
                      {
                        "field": "FIELD_B",
                        "addedIn": "1.1.0"
                      }
                    ]
                  },
                  {
                    "class": "test.pkg.Foo.Bar",
                    "addedIn": "1.0.0",
                    "deprecatedIn": "1.0.0",
                    "methods": [],
                    "fields": []
                  },
                  {
                    "class": "test.pkg.Zulu",
                    "addedIn": "1.0.0",
                    "methods": [],
                    "fields": []
                  }
                ]
            """
                .trimIndent()

        // TODO(b/590777589): Classes should be printed in sorted order rather than HashMap
        //  iteration order.
        assertNotEquals(expectedJson, printPrettyJson(api))
    }
}
