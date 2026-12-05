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
import com.android.tools.metalava.api.diff.ApiPackageChange
import com.android.tools.metalava.api.diff.ApiPackageDiffStats
import com.android.tools.metalava.api.model.ApiCodebase
import com.android.tools.metalava.model.ClassItem
import com.android.tools.metalava.model.ClassKind
import com.android.tools.metalava.model.Codebase
import com.android.tools.metalava.model.PackageItem
import com.android.tools.metalava.model.SelectableItem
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

/** Buffered class-level event within a matched package, emitted flat in `fullName` order. */
private sealed class ClassEvent(val fullName: String) {
    class Removed(val oldClass: ClassItem) : ClassEvent(oldClass.fullName)

    class Added(val newClass: ClassItem) : ClassEvent(newClass.fullName)
}

/** Buffered state for the currently visited matched package. */
private class PackageFrame(
    val oldPackage: PackageItem,
    val newPackage: PackageItem,
    val change: ApiPackageChange,
) {
    val classEvents = mutableListOf<ClassEvent>()
}

/** [ComparisonVisitor] translating Metalava comparison events into [ApiDiffListener] callbacks. */
private class DiffEngine(
    private val listener: ApiDiffListener,
) : ComparisonVisitor() {
    private var activePackage: PackageFrame? = null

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

    override fun comparePackageItems(old: PackageItem, new: PackageItem) {
        val oldIncluded = hasIncludedClasses(old)
        val newIncluded = hasIncludedClasses(new)
        when {
            !oldIncluded && !newIncluded -> activePackage = null
            oldIncluded && !newIncluded -> {
                activePackage = null
                removedPackageItem(old, null)
            }
            !oldIncluded && newIncluded -> {
                activePackage = null
                addedPackageItem(new)
            }
            else -> activePackage = PackageFrame(old, new, SimpleApiPackageChange())
        }
    }

    override fun afterComparePackageItems(old: PackageItem, new: PackageItem) {
        val frame = activePackage ?: return
        activePackage = null
        if (!frame.change.hasDeclarationChanges() && frame.classEvents.isEmpty()) {
            return
        }

        frame.classEvents.sortBy { it.fullName }

        listener.onChangedPackageStart(frame.oldPackage, frame.newPackage, frame.change)
        for (event in frame.classEvents) {
            when (event) {
                is ClassEvent.Removed -> listener.onRemovedClass(event.oldClass)
                is ClassEvent.Added -> listener.onAddedClass(event.newClass)
            }
        }
        listener.onChangedPackageEnd(
            frame.oldPackage,
            frame.newPackage,
            SimpleApiPackageDiffStats(),
        )
    }

    override fun removedClassItem(old: ClassItem, from: SelectableItem) {
        val pkgFrame = activePackage ?: return
        for (cls in old.allClasses().filter { isIncludedClass(it) }) {
            pkgFrame.classEvents.add(ClassEvent.Removed(cls))
        }
    }

    override fun addedClassItem(new: ClassItem) {
        val pkgFrame = activePackage ?: return
        for (cls in new.allClasses().filter { isIncludedClass(it) }) {
            pkgFrame.classEvents.add(ClassEvent.Added(cls))
        }
    }

    override fun compareClassItems(old: ClassItem, new: ClassItem) {
        val pkgFrame = activePackage ?: return
        // Emit only the outer class itself when transitioning across excluded entries (fabricated
        // emit == false stubs or typealiases) so CodebaseComparator's recursion still diffs nested
        // classes once.
        val oldIncluded = isIncludedClass(old)
        val newIncluded = isIncludedClass(new)
        when {
            oldIncluded && !newIncluded -> pkgFrame.classEvents.add(ClassEvent.Removed(old))
            !oldIncluded && newIncluded -> pkgFrame.classEvents.add(ClassEvent.Added(new))
        }
    }

    /** Returns `true` when [cls] is an emitted non-typealias class included in diff output. */
    private fun isIncludedClass(cls: ClassItem): Boolean =
        cls.emit && cls.classKind != ClassKind.TYPEALIAS

    /** Returns `true` when [pkg] contains at least one included class. */
    private fun hasIncludedClasses(pkg: PackageItem): Boolean =
        pkg.allClasses().any { isIncludedClass(it) }

    /** Returns emitted non-typealias classes in [pkg] sorted flat in ascending `fullName` order. */
    private fun collectPackageClasses(pkg: PackageItem): List<ClassItem> =
        pkg.allClasses().filter { isIncludedClass(it) }.sortedBy { it.fullName }.toList()
}

/** Concrete [ApiPackageChange] implementation produced by [CodebaseApiDifferProvider]. */
private class SimpleApiPackageChange : ApiPackageChange {
    override fun hasDeclarationChanges(): Boolean = false
}

/** Concrete [ApiPackageDiffStats] implementation produced by [CodebaseApiDifferProvider]. */
private class SimpleApiPackageDiffStats : ApiPackageDiffStats

/** Concrete [ApiDiffSummary] implementation produced by [CodebaseApiDifferProvider]. */
private class SimpleApiDiffSummary(
    override val oldApiName: String,
    override val newApiName: String,
) : ApiDiffSummary
