## Why This Happens

A previously released Kotlin `typealias` was removed from the API surface.

Because the Kotlin compiler expands `typealias` declarations at compile time
rather than emitting a separate JVM class, removing a `typealias` does not break
already-compiled bytecode, but it breaks Kotlin source compilation for every
caller that imports or references the alias name.

## Example

```kotlin
// Previously released API
typealias Callback = (Int) -> Unit
```

```kotlin
// Compatible: keep the typealias and deprecate it with ReplaceWith.
@Deprecated(
    message = "Use ResultListener instead",
    replaceWith = ReplaceWith("ResultListener"),
)
typealias Callback = (Int) -> Unit
```

## How to Fix

- Restore the `typealias` with the same name and target type.
- If callers should migrate to a replacement type, keep the `typealias` and
  annotate it with `@Deprecated(message = "...", replaceWith = ReplaceWith(...))`
  rather than removing it.
- For explicitly approved removals in a major release, update the compatibility
  baseline.

## Limitations

- Removing a previously deprecated `typealias` still reports `RemovedTypeAlias`
  (there is no separate `RemovedDeprecatedTypeAlias` issue).
- Android API Council guidelines cover general source compatibility but do not
  yet have a dedicated section on Kotlin `typealias` evolution.
