## Why This Happens

The `final` modifier was removed from a previously released `static` field that
had a compile-time constant value (a primitive or `String` constant).

Java and Kotlin compilers inline `static final` compile-time constants directly
into caller bytecode. If `final` is removed and the field becomes mutable at
runtime, already-compiled callers continue using the old inlined literal rather
than reading the field's new value. Removing `final` from a compile-time
constant also breaks source compilation wherever callers use the constant in
constant expressions (such as `switch`/`case` labels or annotation arguments).

## Example

```java
// Previously released API
public final class Limits {
    public static final int MAX_RETRIES = 3;
}
```

```java
// Breaking: compiled callers already inlined 3, and switch/annotation usages fail.
public final class Limits {
    public static int MAX_RETRIES = 3;
}
```

## How to Fix

- Keep the `static final` constant field `final` with its original value.
- If the value must become configurable at runtime, add a new getter method (or
  a separate non-constant field) and deprecate the original constant.

## Relationship to API Guidelines and Limitations

- Metalava currently categorizes `RemovedFinal` as `BinaryCompatibilityOnly`
  (so it is skipped for items that do not exist in bytecode), even though
  removing `final` from a compile-time constant also breaks source compatibility
  for `switch` labels and annotation values.
- Removing `final` from non-static fields or non-constant fields is allowed and
  does not trigger `RemovedFinal`.
- Source-level suppression (`@SuppressLint`, `@SuppressWarnings`, or
  `@Suppress`) works only in source-vs-signature compatibility mode. In
  signature-vs-signature mode, suppression annotations are stripped from
  signature files; use baselines, CLI flags, or XML configuration instead.
