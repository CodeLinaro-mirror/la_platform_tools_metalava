## Why This Happens

A public API exposes a Kotlin `value class` (inline class annotated with `@JvmInline`).

Kotlin compiles `value class` declarations into their underlying wrapped type in JVM
bytecode and mangles the JVM names of functions and properties that use them (for
example, `foo-HashCode`), making constructors and unannotated methods unusable from Java
source and complicating binary compatibility across Java and Kotlin consumers.

## Example

```kotlin
// Public value class causes JVM name mangling and Java interop issues.
@JvmInline
value class UserId(val rawValue: Long)
```

```kotlin
// Use a regular class or a primitive (with a hidden typedef/documentation) for Java-facing APIs.
class UserId(val rawValue: Long) {
    override fun equals(other: Any?): Boolean = other is UserId && rawValue == other.rawValue
    override fun hashCode(): Int = rawValue.hashCode()
}
```

## How to Fix

- For APIs targeting Java clients, replace the public `value class` with a regular
  (non-`data`, non-`value`) class, or use the underlying primitive type directly with
  appropriate documentation or hidden `@IntDef`/`@LongDef` annotations.
- For strictly Kotlin-only libraries where `@JvmInline value class` is intentionally part
  of the API (such as non-exhaustive typed constants in Kotlin-only AndroidX modules),
  suppress `ValueClassDefinition` or disable Java interop checks as appropriate for your
  project.

## Limitations

- This rule is enforced by Metalava at `error` severity without a dedicated section in
  the published Android API Council guidelines or Kotlin-Java interop guide.
- Even when targeting Kotlin-only JVM libraries (where AndroidX Kotlin guidelines may
  recommend `@JvmInline value class` as an alternative to `enum class`), Metalava reports
  this issue by default unless explicitly hidden or suppressed (it is only skipped
  automatically for non-main Kotlin Multiplatform source sets where Java interop checks
  are disabled).
