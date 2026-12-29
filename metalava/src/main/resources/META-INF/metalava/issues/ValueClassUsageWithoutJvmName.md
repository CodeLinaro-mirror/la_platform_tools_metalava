## Why This Happens

A Kotlin method or property uses a `value class` (as its return type, parameter type,
property type, receiver type, or context parameter type) without providing an explicit
`@JvmName` (`@get:JvmName` / `@set:JvmName` for properties).

Because `kotlinc` mangles JVM method names that include `value class` types by appending
a hash suffix (such as `setColor-8_81llA`), those members cannot be called cleanly from
Java source unless given an unmangled `@JvmName`.

## Example

```kotlin
// JVM getter and method names are mangled because ColorValue is a value class.
class PaintStyle {
    var color: ColorValue = ColorValue.BLACK
    fun blend(other: ColorValue): ColorValue = ...
}
```

```kotlin
// Explicit @JvmName annotations make the underlying JVM signatures callable from Java.
class PaintStyle {
    @get:JvmName("getColor")
    @set:JvmName("setColor")
    var color: ColorValue = ColorValue.BLACK

    @JvmName("blend")
    fun blend(other: ColorValue): ColorValue = ...
}
```

## How to Fix

- Add `@JvmName("...")` to final/top-level/companion methods, or `@get:JvmName("...")`
  (and `@set:JvmName("...")` for mutable properties) on properties that use a `value class`.
- If the API is intended for Java callers, consider avoiding `value class` types in the
  public signature altogether (see `ValueClassDefinition`).

## Limitations

- This issue defaults to `hidden` and has no published Android API Council or Kotlin-Java
  interop guideline documentation.
- The Kotlin compiler forbids `@JvmName` on `interface`, `abstract`, `open`, and
  `override` members, yet Metalava does not exempt those declarations and emits
  unactionable advice suggesting `@JvmName` on them.
- Metalava does not exempt `suspend`, `inline`, or `@JvmSynthetic` functions where
  `@JvmName` for Java callers is either unsupported or unnecessary.
- For properties, a getter/setter is only skipped if marked deprecated or not
  `BYTECODE_ONLY`; for methods, Metalava reports at most one diagnostic per method (return
  type before parameters).
