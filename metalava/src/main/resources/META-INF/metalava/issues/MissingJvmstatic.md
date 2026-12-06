## Why This Happens

A Kotlin API omits a JVM interoperability annotation (or uses `@JvmStatic` instead of
`@JvmField`), making the declaration awkward or binary-incompatible to call from Java.
Metalava reports `MissingJvmstatic` for three distinct Kotlin-to-Java interop rules:

1. **Companion functions (`#companion-functions`):** A function (or non-field property
   accessor) in an unnamed `companion object` lacks `@JvmStatic`, forcing Java callers to
   write `Foo.Companion.create()` instead of `Foo.create()`.
2. **Companion constants (`#companion-constants`):** A non-`const` `val` property with a
   backing field in an unnamed class `companion object` lacks `@JvmField` (or uses
   `@JvmStatic` instead of `@JvmField`), forcing Java callers to go through `Companion`
   or a getter method instead of `Foo.BAR`.
3. **Default parameters (`#function-overloads`):** A non-interface Kotlin function with
   default parameter values lacks `@JvmOverloads`, forcing Java callers to pass every
   argument explicitly.

## Example

```kotlin
class Connection {
    companion object {
        // Missing @JvmField on constant and @JvmStatic on factory method.
        val DEFAULT_TIMEOUT = Duration.ofSeconds(30)
        fun create(): Connection = Connection()
    }

    // Missing @JvmOverloads on function with default parameter.
    fun connect(host: String, port: Int = 443) { ... }
}
```

```kotlin
class Connection {
    companion object {
        @JvmField
        val DEFAULT_TIMEOUT = Duration.ofSeconds(30)

        @JvmStatic
        fun create(): Connection = Connection()
    }

    @JvmOverloads
    fun connect(host: String, port: Int = 443) { ... }
}
```

## How to Fix

- Annotate functions in unnamed `companion object`s with `@JvmStatic` (see
  <https://developer.android.com/kotlin/interop#companion-functions> and
  <https://source.android.com/docs/setup/contribute/api-guidelines#kotlin-interop-companion>).
- Annotate non-`const` `val` constants with backing fields in unnamed class companions
  with `@JvmField` rather than `@JvmStatic` (or use `const val` for primitives/`String`;
  see <https://developer.android.com/kotlin/interop#companion-constants>).
- Annotate Kotlin functions with default parameters with `@JvmOverloads` when targeting
  Java callers (see <https://developer.android.com/kotlin/interop#function-overloads> and
  <https://source.android.com/docs/setup/contribute/api-guidelines#default-value-jvmoverloads>).

## Limitations

- Metalava overloads all three rules (`@JvmStatic`, `@JvmField`, and `@JvmOverloads`)
  under the single `MissingJvmstatic` issue ID, so they cannot be configured or
  suppressed independently via CLI flags or baselines (for example, Kotlin-only libraries
  cannot disable only the `@JvmOverloads` check).
- Metalava does not check Kotlin constructors for missing `@JvmOverloads`, even though
  the Android API guidelines (`#default-value-jvmoverloads`) require `@JvmOverloads` on
  both methods and constructors with default parameters.
- Named companion objects (`companion object Factory`), interface companion `@JvmField`
  properties, value-class properties, `inline`/`suspend`/extension/`@JvmSynthetic`
  functions, interface methods, and `data class` `copy()` are exempted.
