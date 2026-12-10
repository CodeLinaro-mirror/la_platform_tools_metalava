## Why This Happens

A non-`private` class that is not declared `expect`/`actual` is independently defined
with the same fully qualified name in multiple unrelated Kotlin Multiplatform (KMP)
source sets (for example, both `jvmMain` and `nativeMain`, or both `androidMain` and
`desktopMain`).

Defining separate, unrelated classes with the same signature across source sets creates
conflicting API definitions, breaks documentation generation and API tracking across
targets, and prevents consumers from relying on a unified common declaration.

## Example

```kotlin
// jvmMain/PlatformBuffer.kt
class PlatformBuffer {
    fun size(): Int = 0
}

// nativeMain/PlatformBuffer.kt — independent class with the same signature.
class PlatformBuffer {
    fun size(): Int = 0
}
```

```kotlin
// commonMain/PlatformBuffer.kt — unified expect/actual contract.
expect class PlatformBuffer {
    fun size(): Int
}

// jvmMain/PlatformBuffer.kt
actual class PlatformBuffer {
    actual fun size(): Int = 0
}

// nativeMain/PlatformBuffer.kt
actual class PlatformBuffer {
    actual fun size(): Int = 0
}
```

## How to Fix

- Unify the class using an `expect` declaration in a shared source set (such as
  `commonMain` or a shared intermediate source set) paired with `actual` implementations
  in each platform source set.
- If the class is platform-specific and intentionally distinct per target, give each
  platform class a distinct name or package, or mark it `private` if it is purely an
  implementation detail.

## Limitations

- This KMP consistency check is enforced by Metalava and is not documented in the
  published Android API Council guidelines.
- Metalava checks non-`private` classes only (`MultiplatformClassItem`); `private`
  classes are skipped as per-source-set implementation details, and top-level functions
  or properties declared with colliding signatures in unrelated source sets are not
  checked by `KmpSignatureClash`.
