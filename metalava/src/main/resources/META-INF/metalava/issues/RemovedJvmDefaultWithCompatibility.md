## Why This Happens

The `@kotlin.jvm.JvmDefaultWithCompatibility` annotation was removed from a
previously released Kotlin interface.

When compiling with Kotlin JVM default interface methods (`-Xjvm-default=all` or
modern Kotlin defaults), `@JvmDefaultWithCompatibility` instructs the Kotlin
compiler to keep generating legacy `DefaultImpls` bridge classes and methods so
binaries compiled against older Kotlin interface conventions continue to link.
Removing `@JvmDefaultWithCompatibility` drops those `DefaultImpls` bridges,
breaking already-compiled callers with `NoClassDefFoundError` or
`NoSuchMethodError` at runtime.

## Example

```kotlin
// Previously released API
@JvmDefaultWithCompatibility
interface Formatter {
    fun format(value: Int): String = value.toString()
}
```

```kotlin
// Breaking: removing @JvmDefaultWithCompatibility drops DefaultImpls bridges.
interface Formatter {
    fun format(value: Int): String = value.toString()
}
```

## How to Fix

- Restore `@JvmDefaultWithCompatibility` on the Kotlin interface so the compiler
  continues emitting `DefaultImpls` binary-compatibility bridges.

## Limitations

- Android API Council guidelines cover general binary compatibility but do not
  yet have a dedicated section on `@JvmDefaultWithCompatibility`.
- Source-level suppression (`@SuppressLint`, `@SuppressWarnings`, or
  `@Suppress`) works only in source-vs-signature compatibility mode. In
  signature-vs-signature mode, suppression annotations are stripped from
  signature files; use baselines, CLI flags, or XML configuration instead.
