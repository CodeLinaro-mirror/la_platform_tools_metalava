## Why This Happens

The Kotlin `fun` modifier was removed from a previously released functional
(Single Abstract Method / SAM) interface.

Removing `fun` from a Kotlin `fun interface` does not change its compiled JVM
interface bytecode, but disables Kotlin SAM conversion at call sites (`Filter {
it.isNotEmpty() }`), breaking Kotlin source compilation for every caller passing
a lambda directly.

## Example

```kotlin
// Previously released API
fun interface StringFilter {
    fun accept(value: String): Boolean
}
```

```kotlin
// Breaking: Kotlin callers writing `StringFilter { it.isNotEmpty() }` fail to compile.
interface StringFilter {
    fun accept(value: String): Boolean
}
```

## How to Fix

- Restore the `fun` modifier on the Kotlin `fun interface` (ensuring it keeps
  exactly one abstract method).

## Limitations

- Android API Council guidelines cover general source compatibility but do not
  yet have a dedicated section on Kotlin `fun interface` evolution (see also
  Kotlin interop guidance on lambda arguments at
  <https://developer.android.com/kotlin/interop#lambda-arguments>).
- Source-level suppression (`@SuppressLint`, `@SuppressWarnings`, or
  `@Suppress`) works only in source-vs-signature compatibility mode. In
  signature-vs-signature mode, suppression annotations are stripped from
  signature files; use baselines, CLI flags, or XML configuration instead.
