## Why This Happens

A Kotlin file containing Java-callable top-level functions or properties (excluding
`suspend` functions) does not declare a `@file:JvmName("...")` annotation.

Without `@file:JvmName`, the Kotlin compiler synthesizes a facade class name from the
source file name with a `Kt` suffix (for example, `StringUtilsKt`), exposing an
implementation file-naming artifact in the Java API and breaking Java callers if the
file is renamed or reorganized.

## Example

```kotlin
// File: StringHelpers.kt — exposes StringHelpersKt to Java callers.
package com.example.text

fun trimAll(values: List<String>): List<String> = values.map { it.trim() }
```

```kotlin
// File: StringHelpers.kt — exposes a clean, stable Java class name.
@file:JvmName("Strings")

package com.example.text

fun trimAll(values: List<String>): List<String> = values.map { it.trim() }
```

## How to Fix

- Add `@file:JvmName("...")` at the top of the Kotlin source file (before the `package`
  declaration) with a clear, idiomatic Java class name without a `Kt` suffix.
- If the file is intended solely for Kotlin callers (for example, containing only
  `suspend` functions or Kotlin-only extensions), check whether Java visibility is
  actually needed.

## Limitations

- Although the Kotlin-Java interop guide recommends always adding `@file:JvmName` to
  files with top-level functions or properties, Metalava defaults `FacadeClassJvmName`
  to `hidden`; projects must explicitly enable it (for example, via
  `--error FacadeClassJvmName`).
- Files annotated with `@file:JvmMultifileClass` are skipped even if `@file:JvmName` is
  absent, and files whose only Java-visible members are `suspend` functions are skipped.
