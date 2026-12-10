## Why This Happens

A Java `static final` non-`String` constant has a name starting with `MIN_` or
`MAX_`.

Primitive compile-time constants are inlined into callers by `javac`. If a
minimum or maximum bound ever needs to change in a future release or vary by
device capabilities (for example, maximum simultaneous cameras or buffer size),
already-compiled apps will continue using the stale inlined constant.

## Example

```java
// Primitive MAX_ constant is inlined into callers at compile time.
public static final int MAX_TRACKS = 8;
```

```java
// Expose bounds that may evolve via a method instead of a constant field.
public static int getMaxTracks() {
    return 8;
}
```

## How to Fix

- Replace `MIN_*` and `MAX_*` constants with a static or instance getter method
  (such as `getMaxTracks()`) if the bound can vary across devices or future
  releases.
- If the bound is a permanent mathematical or protocol invariant that can never
  change, suppress `MinMaxConstant` with an explanation.

## Limitations

- Metalava skips all Kotlin constants (`const val` and `@JvmField` fields), even
  though `const val` is also inlined at compile time.
- Only checks the prefixes `MIN_` and `MAX_` on non-`String` fields; suffix
  patterns such as `*_MIN` or `*_MAX` and `String` constants are not checked.
- In `checkConstantNames`, `MinMaxConstant` runs before `CompileTimeConstant` in
  an `else if` branch, so a `MIN_`/`MAX_` constant that is not a compile-time
  constant will not also report `CompileTimeConstant`.
