## Why This Happens

The Kotlin `operator` modifier was removed from an existing callable compared to
the previously released API.

Although removing `operator` does not alter the compiled JVM method signature,
it breaks Kotlin source compilation for every caller that uses operator syntax
(such as `+`, `[]`, `()`, `in`, or destructuring declarations via
`componentN()`).

## Example

```kotlin
// Previously released API
class IntPair(val first: Int, val second: Int) {
    operator fun plus(other: IntPair): IntPair =
        IntPair(first + other.first, second + other.second)
}
```

```kotlin
// Breaking: callers writing `a + b` fail to compile once `operator` is removed.
class IntPair(val first: Int, val second: Int) {
    fun plus(other: IntPair): IntPair =
        IntPair(first + other.first, second + other.second)
}
```

## How to Fix

- Restore the `operator` modifier on the function.

## Limitations

- Android API Council guidelines cover general source compatibility but do not
  yet have a dedicated section on Kotlin `operator` evolution (see also Kotlin
  interop guidance at
  <https://developer.android.com/kotlin/interop#operator-overloading>).
- Source-level suppression (`@SuppressLint`, `@SuppressWarnings`, or
  `@Suppress`) works only in source-vs-signature compatibility mode. In
  signature-vs-signature mode, suppression annotations are stripped from
  signature files; use baselines, CLI flags, or XML configuration instead.
