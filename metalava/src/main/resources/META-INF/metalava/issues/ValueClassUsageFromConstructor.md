## Why This Happens

A public Kotlin constructor accepts a parameter whose type is a Kotlin `value class`.

The Kotlin compiler generates a synthetic mangled constructor signature (with a trailing
`DefaultConstructorMarker`) when a constructor takes a `value class` parameter, and
unlike regular functions, Kotlin does not allow `@JvmName` on constructors. As a result,
Java callers cannot invoke the constructor at all.

## Example

```kotlin
// Constructor accepting a value class parameter cannot be called from Java.
class Border(val width: PixelSize)
```

```kotlin
// Expose a Java-callable factory method (with @JvmName) or use a non-value type.
class Border private constructor(val width: PixelSize) {
    companion object {
        @JvmStatic
        @JvmName("create")
        fun create(width: PixelSize): Border = Border(width)
    }
}
```

## How to Fix

- Replace the `value class` constructor parameter with a regular class or primitive type
  if Java callers must construct the class directly.
- Alternatively, hide the constructor and expose a `@JvmStatic` factory function (annotated
  with `@JvmName` if it still accepts the `value class`, or accepting the underlying type).

## Limitations

- This issue defaults to `hidden` and has no published Android API Council or Kotlin-Java
  interop guideline documentation.
- Only Kotlin-visible constructors are checked; constructors hidden from Kotlin or in
  non-main Kotlin Multiplatform source sets (where Java interop checks are disabled) are
  not flagged.
