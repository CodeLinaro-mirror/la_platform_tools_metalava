## Why This Happens

A previously released Kotlin property was removed from the API surface.

Removing a Kotlin property breaks Kotlin source callers that read or write the
property by name or reference it via property references (`::propertyName`).
Binary compatibility of the property's generated JVM getter, setter, or backing
field is checked separately (`RemovedMethod` / `RemovedField`).

## Example

```kotlin
// Previously released API
class Connection {
    val timeoutMillis: Long = 5_000L
}
```

```kotlin
// Compatible: retain the property and delegate to the replacement.
class Connection {
    val timeout: Duration = 5.seconds

    @Deprecated(
        message = "Use timeout instead",
        replaceWith = ReplaceWith("timeout.inWholeMilliseconds"),
    )
    val timeoutMillis: Long
        get() = timeout.inWholeMilliseconds
}
```

## How to Fix

- Restore the Kotlin property with its original name, type, and mutability
  (`val` vs. `var`).
- If replacing the property with a new API, keep the original property
  delegating to the new one and mark it `@Deprecated` with a `ReplaceWith` hint.
- For explicitly approved removals, update the compatibility baseline.

## Limitations

- Unlike `RemovedMethod` and `RemovedField`, there is no separate
  `RemovedDeprecatedProperty` issue, and `RemovedProperty` checks property
  declarations directly while JVM accessor inheritance is checked separately.
- Android API Council guidelines cover general source compatibility but do not
  yet have a dedicated section on Kotlin property evolution.
