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

package com.android.tools.metalava.doc

import com.android.tools.metalava.api.docplugin.AnnotationDocPlugin
import com.android.tools.metalava.api.model.ApiItem
import com.android.tools.metalava.api.reporter.ApiFileLocation
import com.google.common.truth.Truth.assertWithMessage
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.util.jar.JarEntry
import java.util.jar.JarOutputStream
import javax.tools.DiagnosticCollector
import javax.tools.JavaFileObject
import javax.tools.ToolProvider

/**
 * Compiles Java [sources] with `javac` against only `:metalava-doc-plugin-api`,
 * `:metalava-api-model`, `:metalava-api-reporter`, and `kotlin-stdlib`, then packages the compiled
 * classes, optional [resources], and optional
 * `META-INF/services/com.android.tools.metalava.api.docplugin.AnnotationDocPlugin` file into a real
 * JAR inside [workDir].
 */
internal fun compileDocPluginJar(
    workDir: File,
    jarName: String,
    sources: Map<String, String>,
    serviceProviders: List<String>,
    resources: Map<String, String> = emptyMap(),
): File {
    val srcDir = File(workDir, "src").apply { mkdirs() }
    val classesDir = File(workDir, "classes").apply { mkdirs() }

    val sourceFiles =
        sources.map { (relativePath, content) ->
            File(srcDir, relativePath).apply {
                parentFile.mkdirs()
                writeText(content)
            }
        }

    val apiClasspath =
        listOf(
                AnnotationDocPlugin::class.java,
                ApiItem::class.java,
                ApiFileLocation::class.java,
                Unit::class.java,
            )
            .map { File(it.protectionDomain.codeSource.location.toURI()).absolutePath }
            .distinct()
            .joinToString(File.pathSeparator)

    val compiler =
        checkNotNull(ToolProvider.getSystemJavaCompiler()) {
            "JDK javac compiler is required to compile test plugin JARs"
        }
    val diagnostics = DiagnosticCollector<JavaFileObject>()
    val fileManager =
        checkNotNull(compiler.getStandardFileManager(diagnostics, null, StandardCharsets.UTF_8))
    fileManager.use { fm ->
        val units = fm.getJavaFileObjectsFromFiles(sourceFiles)
        val task =
            compiler.getTask(
                null,
                fm,
                diagnostics,
                listOf(
                    "-classpath",
                    apiClasspath,
                    "-d",
                    classesDir.absolutePath,
                    "-parameters",
                ),
                null,
                units,
            )
        val ok = task.call()
        assertWithMessage(
                "javac failed for $jarName:\n" +
                    diagnostics.diagnostics.joinToString("\n") { it.toString() }
            )
            .that(ok)
            .isTrue()
    }

    val jarFile = File(workDir, jarName)
    JarOutputStream(FileOutputStream(jarFile)).use { jos ->
        classesDir
            .walkTopDown()
            .filter { it.isFile }
            .forEach { file ->
                val entryName = file.relativeTo(classesDir).invariantSeparatorsPath
                jos.putNextEntry(JarEntry(entryName))
                jos.write(file.readBytes())
                jos.closeEntry()
            }

        for ((resourcePath, content) in resources) {
            jos.putNextEntry(JarEntry(resourcePath))
            jos.write(content.toByteArray(StandardCharsets.UTF_8))
            jos.closeEntry()
        }

        if (serviceProviders.isNotEmpty()) {
            val servicePath = "META-INF/services/${AnnotationDocPlugin::class.java.name}"
            jos.putNextEntry(JarEntry(servicePath))
            jos.write(serviceProviders.joinToString(separator = "\n", postfix = "\n").toByteArray())
            jos.closeEntry()
        }
    }
    return jarFile
}
