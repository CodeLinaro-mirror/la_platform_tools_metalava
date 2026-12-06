## Why This Happens

A Kotlin Multiplatform (KMP) API element carries a hide annotation (such as
`@RestrictTo`) or a show annotation (configured via `--show-annotation`) in some source
sets but not in others.

When an element is hidden or explicitly shown on only a subset of KMP targets, the
published API surface differs inconsistently across platforms and can accidentally expose
internal members or drop public APIs on specific targets.

## Example

```kotlin
// commonMain: not annotated with @RestrictTo.
expect class InternalBridge {
    fun connect()
}

// jvmMain: hidden only on JVM.
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
actual class InternalBridge {
    actual fun connect() { ... }
}
```

```kotlin
// Hide/show annotations applied consistently across all KMP source sets.
@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
expect class InternalBridge {
    fun connect()
}

@RestrictTo(RestrictTo.Scope.LIBRARY_GROUP)
actual class InternalBridge {
    actual fun connect() { ... }
}
```

## How to Fix

- Apply the same hide annotation (for example, `@RestrictTo(...)`) or show annotation to
  the `expect` declaration and all matching `actual` declarations across every KMP source
  set, or remove it everywhere if it should not be hidden/shown.

## Limitations

- This KMP consistency check is enforced by Metalava and is not documented in the
  published Android API Council guidelines.
- Metalava checks only boolean presence of any hide annotation and boolean presence of
  any show annotation per source set; it does not compare annotation arguments or scopes
  (for example, `@RestrictTo(LIBRARY)` in one source set vs. `@RestrictTo(LIBRARY_GROUP)`
  in another is not flagged).
- Package items are skipped by this check.
