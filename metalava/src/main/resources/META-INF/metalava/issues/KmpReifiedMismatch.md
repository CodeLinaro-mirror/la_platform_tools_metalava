## Why This Happens

A type parameter on a Kotlin Multiplatform (KMP) method or property is declared `reified`
in some source sets but not in others.

Whether a type parameter is `reified` affects how callers can use the generic type at
runtime (such as `T::class`) and requires `inline` expansion, so targets must match on
the `reified` modifier for the multiplatform API to remain consistent.

## Example

```kotlin
// commonMain: non-reified type parameter.
expect inline fun <T> parseValue(raw: String): T

// jvmMain: reified only on JVM.
actual inline fun <reified T> parseValue(raw: String): T = ...
```

```kotlin
// Consistent reified modifier across commonMain and all actual source sets.
expect inline fun <reified T> parseValue(raw: String): T

actual inline fun <reified T> parseValue(raw: String): T = ...
```

## How to Fix

- Make the `reified` modifier on each method or property type parameter identical across
  the `expect` declaration and all matching `actual` declarations in every KMP source set.

## Limitations

- This KMP consistency check is enforced by Metalava and is not documented in the
  published Android API Council guidelines.
- Metalava checks `reified` consistency on method and property type parameters across
  multiplatform source sets only; it does not apply to single-target non-KMP codebases.
