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

package com.android.tools.metalava.diff

import com.android.tools.metalava.api.diff.ApiDiffContext
import com.android.tools.metalava.api.diff.ApiDiffListener
import com.android.tools.metalava.api.diff.ApiDiffOptions
import com.android.tools.metalava.api.diff.ApiDiffSummary
import com.android.tools.metalava.api.diff.ApiDifferProvider
import com.android.tools.metalava.api.model.ApiCodebase
import com.android.tools.metalava.model.ClassItem
import com.android.tools.metalava.model.ClassKind
import com.android.tools.metalava.model.Codebase
import com.android.tools.metalava.model.PackageItem
import com.android.tools.metalava.model.comparison.CodebaseComparator
import com.android.tools.metalava.model.comparison.ComparisonVisitor

/**
 * [ApiDifferProvider] implementation backed by [CodebaseComparator].
 *
 * Registered via `META-INF/services/com.android.tools.metalava.api.diff.ApiDifferProvider`.
 */
class CodebaseApiDifferProvider : ApiDifferProvider {
    override fun diff(
        oldCodebase: ApiCodebase,
        newCodebase: ApiCodebase,
        options: ApiDiffOptions,
        listener: ApiDiffListener,
    ) {
        val old =
            oldCodebase as? Codebase
                ?: throw IllegalArgumentException(
                    "Unsupported oldCodebase implementation: ${oldCodebase.javaClass.name}"
                )
        val new =
            newCodebase as? Codebase
                ?: throw IllegalArgumentException(
                    "Unsupported newCodebase implementation: ${newCodebase.javaClass.name}"
                )

        val context = CodebaseApiDiffContext(options.oldApiName, options.newApiName)
        listener.onDiffStart(context)

        val engine = DiffEngine(listener)
        CodebaseComparator.compare(engine, old, new)

        listener.onDiffEnd(SimpleApiDiffSummary(options.oldApiName, options.newApiName))
    }
}

/** [ApiDiffContext] backed by the Metalava [Codebase] instances being diffed. */
private class CodebaseApiDiffContext(
    override val oldApiName: String,
    override val newApiName: String,
) : ApiDiffContext

/** [ComparisonVisitor] translating Metalava comparison events into [ApiDiffListener] callbacks. */
private class DiffEngine(
    private val listener: ApiDiffListener,
) : ComparisonVisitor() {
    override fun removedPackageItem(old: PackageItem, from: PackageItem?) {
        val classes = collectPackageClasses(old)
        if (classes.isEmpty()) return
        listener.onRemovedPackageStart(old)
        for (cls in classes) {
            listener.onRemovedClass(cls)
        }
        listener.onRemovedPackageEnd(old)
    }

    override fun addedPackageItem(new: PackageItem) {
        val classes = collectPackageClasses(new)
        if (classes.isEmpty()) return
        listener.onAddedPackageStart(new)
        for (cls in classes) {
            listener.onAddedClass(cls)
        }
        listener.onAddedPackageEnd(new)
    }

    /** Returns emitted non-typealias classes in [pkg] sorted flat in ascending `fullName` order. */
    private fun collectPackageClasses(pkg: PackageItem): List<ClassItem> =
        pkg.allClasses
            .filter { it.emit && it.classKind != ClassKind.TYPEALIAS }
            .sortedBy { it.fullName }
}

/** Concrete [ApiDiffSummary] implementation produced by [CodebaseApiDifferProvider]. */
private class SimpleApiDiffSummary(
    override val oldApiName: String,
    override val newApiName: String,
) : ApiDiffSummary
