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

package com.android.tools.metalava.plugin

import java.io.File
import java.net.URLClassLoader

/**
 * Default [PluginLoader] backed by [URLClassLoader] for validated local JAR files.
 *
 * Kept as a standalone file registered via `META-INF/services` so builds that forbid dynamic
 * `URLClassLoader` creation can exclude this single source file and its service descriptor without
 * modifying callers.
 */
class UrlPluginLoader : ClassLoaderPluginLoader() {
    override fun openClassLoader(jarFile: File, parent: ClassLoader): IsolatedClassLoader {
        val loader = URLClassLoader(arrayOf(jarFile.toURI().toURL()), parent)
        return IsolatedClassLoader(loader, loader)
    }
}
