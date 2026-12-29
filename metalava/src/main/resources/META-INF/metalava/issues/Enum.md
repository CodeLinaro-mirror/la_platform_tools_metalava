## Why This Happens

A public API exposes a Java or Kotlin `enum` class.

In Android platform APIs, enums are discouraged in favor of `@IntDef` or
`@StringDef` integer/string constants because enums increase DEX size and memory
overhead, cannot easily represent bitmask flags, and cause compatibility issues
in exhaustive `switch`/`when` statements if new values are added later.

## Example

```java
// Public enum class in a platform API.
public enum Priority {
    LOW,
    NORMAL,
    HIGH
}
```

```java
// Typedef-backed integer constants avoid enum overhead and extensibility issues.
public static final int PRIORITY_LOW = 0;
public static final int PRIORITY_NORMAL = 1;
public static final int PRIORITY_HIGH = 2;

/** @hide */
@IntDef({PRIORITY_LOW, PRIORITY_NORMAL, PRIORITY_HIGH})
@Retention(RetentionPolicy.SOURCE)
public @interface Priority {}
```

## How to Fix

- In platform APIs (or whenever new values may be added in the future), replace
  the `enum` with `public static final int` (or `String`) constants paired with
  a hidden `@IntDef` (or `@StringDef`) annotation.
- In unbundled libraries where the set of values is strictly closed and
  guaranteed never to expand, suppress `Enum` (or configure its severity in
  Metalava) if an `enum` is the preferred API design.

## Relationship to API Guidelines and Limitations

- Metalava reports `Enum` at `ERROR` severity unconditionally for every public
  `enum` class, regardless of whether the target is the Android platform or an
  unbundled library.
- The Android API Guidelines prohibit enums in platform APIs, but explicitly
  allow them in unbundled library APIs when the set of values will never grow.
