## Why This Happens

A type parameter of an existing Kotlin `inline` function was changed to
`reified`.

A non-reified Kotlin `inline` function still emits a callable JVM bytecode
method that Java callers and existing compiled bytecode can invoke directly.
Adding `reified` makes the function callable only via Kotlin inlining (making
the JVM method inaccessible to direct invocation), breaking precompiled bytecode
with `NoSuchMethodError` or `IllegalAccessError` at runtime as well as breaking
Java source callers.

## Example

```kotlin
// Previously released API
inline fun <T> decode(bytes: ByteArray, parser: (ByteArray) -> T): T =
    parser(bytes)
```

```kotlin
// Breaking: making T reified removes direct JVM callability.
inline fun <reified T> decode(bytes: ByteArray, parser: (ByteArray) -> T): T =
    parser(bytes)
```

## How to Fix

- Keep the existing `inline` function's type parameter non-reified.
- Introduce a new `inline fun <reified T>` function with a distinct name or
  non-conflicting signature if callers need reified type access.

## Limitations

- Metalava categorizes `AddedReified` as `BinaryCompatibilityOnly`, though
  making a type parameter `reified` also breaks Java source callers (and Kotlin
  callers passing non-reifiable type parameters).
- Android API Council guidelines do not yet have a dedicated section on Kotlin
  `reified` evolution beyond general binary compatibility.
- Source-level suppression (`@SuppressLint`, `@SuppressWarnings`, or
  `@Suppress`) works only in source-vs-signature compatibility mode. In
  signature-vs-signature mode, suppression annotations are stripped from
  signature files; use baselines, CLI flags, or XML configuration instead.
