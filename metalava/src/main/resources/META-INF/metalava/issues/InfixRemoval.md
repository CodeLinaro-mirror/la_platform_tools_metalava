## Why This Happens

The Kotlin `infix` modifier was removed from an existing callable compared to
the previously released API.

Although removing `infix` does not change the compiled JVM method descriptor, it
breaks Kotlin source compilation for callers invoking the function with infix
notation (`a combine b` instead of `a.combine(b)`).

## Example

```kotlin
// Previously released API
class Flags(val bits: Int) {
    infix fun and(other: Flags): Flags = Flags(bits and other.bits)
}
```

```kotlin
// Breaking: callers writing `flagA and flagB` fail to compile.
class Flags(val bits: Int) {
    fun and(other: Flags): Flags = Flags(bits and other.bits)
}
```

## How to Fix

- Restore the `infix` modifier on the function.

## Limitations

- Android API Council guidelines cover general source compatibility but do not
  yet have a dedicated section on Kotlin `infix` modifier evolution.
- Source-level suppression (`@SuppressLint`, `@SuppressWarnings`, or
  `@Suppress`) works only in source-vs-signature compatibility mode. In
  signature-vs-signature mode, suppression annotations are stripped from
  signature files; use baselines, CLI flags, or XML configuration instead.
