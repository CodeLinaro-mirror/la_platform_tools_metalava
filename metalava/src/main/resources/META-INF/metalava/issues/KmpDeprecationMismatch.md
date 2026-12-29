## Why This Happens

A Kotlin Multiplatform (KMP) API element (class, method, constructor, property, or field)
is marked `@Deprecated` in some source sets (for example, `jvmMain`) but not in other
source sets (for example, `commonMain` or `nativeMain`).

Inconsistent deprecation across KMP targets produces conflicting API surfaces and
surprising compiler warnings depending on which platform target a consumer compiles
against.

## Example

```kotlin
// commonMain: not deprecated.
expect class PlatformClock {
    fun currentTimeMillis(): Long
}

// jvmMain: deprecated only on JVM.
actual class PlatformClock {
    @Deprecated("Use Instant instead")
    actual fun currentTimeMillis(): Long = System.currentTimeMillis()
}
```

```kotlin
// commonMain and all actual source sets have matching deprecation status.
expect class PlatformClock {
    @Deprecated("Use Instant instead")
    fun currentTimeMillis(): Long
}

// jvmMain:
actual class PlatformClock {
    @Deprecated("Use Instant instead")
    actual fun currentTimeMillis(): Long = System.currentTimeMillis()
}
```

## How to Fix

- Apply `@Deprecated` consistently to both the `expect` declaration (in `commonMain` or
  shared intermediate source sets) and every matching `actual` declaration across all
  source sets, or remove the deprecation from all source sets if unintended.

## Limitations

- This KMP consistency check is enforced by Metalava and is not documented in the
  published Android API Council guidelines.
- Metalava checks only the boolean deprecation state (`modifiers.isDeprecated`) across
  source sets; it does not verify that deprecation levels (`WARNING`, `ERROR`, `HIDDEN`),
  messages, or `ReplaceWith` expressions match across targets.
- Package items are skipped by this check.
