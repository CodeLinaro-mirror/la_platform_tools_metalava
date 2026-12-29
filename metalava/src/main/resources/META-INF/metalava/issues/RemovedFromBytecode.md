## Why This Happens

A previously released API element was emitted to JVM bytecode
(`TargetLanguage.BYTECODE`), but is no longer present in bytecode in the current
API—and, for methods, no other method on the class has a matching erased JVM
bytecode signature.

For example, adding `@JvmName` to an existing Kotlin function (renaming its JVM
bytecode entry point) or replacing a JVM-emitted API with a Kotlin-only
construct removes the original bytecode entry point. Existing compiled callers
fail at runtime with `NoSuchMethodError`, `NoSuchFieldError`, or
`NoClassDefFoundError`, even if Kotlin source callers still compile.

## Example

```kotlin
// Previously released API
class Client {
    fun reset() {}
}
```

```kotlin
// Breaking: @JvmName changes the JVM bytecode method name without keeping the
// original `reset()` bytecode entry point.
class Client {
    @JvmName("resetInternal")
    fun reset() {}
}
```

## How to Fix

- Keep the API element emitted to JVM bytecode under its previously released
  signature (for example, do not add or change `@JvmName` on an already-released
  API without preserving the old bytecode entry point).
- If replacing a method with a new signature in source, retain a compatible
  bytecode-visible method with the exact same erased JVM signature (for example,
  using `@Deprecated(level = DeprecationLevel.HIDDEN)` and `@JvmName` where
  appropriate).

## Limitations

- Because this issue is reported on the previous API element, source-level
  suppression annotations do not apply; use baselines, CLI flags, or XML
  configuration.
- Adding `@JvmSynthetic` keeps the method in bytecode (with `ACC_SYNTHETIC`) and
  is reported as `RemovedFromJava` rather than `RemovedFromBytecode`.
- Android API Council guidelines cover general binary compatibility but do not
  yet have a dedicated section on target-language removal (Kotlin-only APIs and
  `@JvmName` bytecode renames).
