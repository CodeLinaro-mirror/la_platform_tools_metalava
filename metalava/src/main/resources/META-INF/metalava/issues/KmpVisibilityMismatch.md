## Why This Happens

A Kotlin Multiplatform (KMP) API element has different effective visibilities across
source sets (for example, `public` in `jvmMain` and `internal` or `protected` in
`commonMain` or another platform source set).

Divergent visibilities across KMP source sets cause shared code and platform-specific
consumers to see incompatible API surfaces and break consistent multiplatform API
tracking.

## Example

```kotlin
// commonMain: public expect constructor/member.
expect class PlatformStore {
    fun clear()
}

// jvmMain: mismatched visibility on actual declaration.
actual class PlatformStore {
    internal actual fun clear() { ... }
}
```

```kotlin
// Matching visibility across commonMain and platform actual source sets.
expect class PlatformStore {
    fun clear()
}

actual class PlatformStore {
    actual fun clear() { ... }
}
```

## How to Fix

- Align the effective visibility (`public`, `protected`, `internal`, `private`) of the
  `expect` declaration and all corresponding `actual` declarations across every KMP
  source set.

## Limitations

- This KMP consistency check is enforced by Metalava and is not documented in the
  published Android API Council guidelines.
- Metalava compares `effectiveVisibility` across source sets (so omitting an explicit
  `public` modifier in one source set when it defaults to `public` does not cause a false
  positive); package items are skipped.
