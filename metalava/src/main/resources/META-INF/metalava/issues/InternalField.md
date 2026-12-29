## Why This Happens

A public API field name starts with `m` or `s` followed by an uppercase letter or digit
(matching `[ms][A-Z0-9].*`), which is the Android internal Hungarian notation convention
for private instance fields (`mFoo`) and private static fields (`sBar`).

Internal field prefixes are an implementation convention for private members and should
never leak into a public API surface.

## Example

```java
// Leaks internal "m" field prefix into the public API.
public final class PointData {
    public final int mWidth;
    public final int mHeight;
}
```

```java
// Encapsulates fields behind public accessors (or uses clean public names).
public final class PointData {
    private final int mWidth;
    private final int mHeight;

    public int getWidth() {
        return mWidth;
    }

    public int getHeight() {
        return mHeight;
    }
}
```

## How to Fix

- Make internal `m*`/`s*` fields `private` and expose values through public getter
  methods (or a Kotlin property without the `m`/`s` prefix).
- If a public `final` field is intentionally exposed (for example, in a legacy
  bare-field data class), rename it to remove the `m`/`s` prefix.

## Limitations

- Detection relies solely on the regex `[ms][A-Z0-9].*`, which can false-positive
  legitimate scientific or technical terms such as `sRGB`, `mA`, `mV`, or `m2`.
- Because Kotlin properties expose getter methods rather than public fields (unless
  annotated with `@JvmField`), a Kotlin property such as `val mFlags: Int` is not flagged
  by `InternalField`.
- Other internal naming prefixes or suffixes (such as `kFoo`, `_foo`, or `foo_`) are not
  checked.
