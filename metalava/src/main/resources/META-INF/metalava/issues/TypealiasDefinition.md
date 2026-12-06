## Why This Happens

A public API exposes a Kotlin `typealias` declaration.

Kotlin `typealias` declarations are erased during compilation and have no representation
in Java source or JVM bytecode. Java callers cannot reference a `typealias` name, and
evolving or replacing a `typealias` with a real class later is binary-incompatible
because compiled Kotlin callers already reference the underlying aliased type directly.

## Example

```kotlin
// Public typealias is invisible to Java callers and erased in bytecode.
typealias RequestHeaders = Map<String, String>
```

```kotlin
// Use the underlying type directly or define a proper class/interface.
class RequestHeaders(private val values: Map<String, String>) {
    operator fun get(name: String): String? = values[name]
}
```

## How to Fix

- Replace the public `typealias` with the underlying type directly (for example,
  `Map<String, String>`), or introduce a real class or interface if a dedicated API type
  is needed.
- Make helper aliases `internal` or `private` if they are only needed within your module.
- For Kotlin Multiplatform `actual typealias` declarations implementing an `expect class`,
  suppress `TypealiasDefinition` (or configure it accordingly) until Metalava exempts
  `actual typealias`.

## Limitations

- This rule is enforced by Metalava at `error` severity with no published Android API
  Council or Kotlin-Java interop guideline documentation.
- Metalava checks `cls.classKind == ClassKind.TYPEALIAS` unconditionally and does not
  exempt Kotlin Multiplatform `actual typealias` declarations that fulfill a common
  `expect class` (a standard KMP idiom).
