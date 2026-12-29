## Why This Happens

A parameter that was declared as varargs (`T...` in Java or `vararg` in Kotlin)
in the previously released API was changed to a non-vararg array parameter
(`T[]` in Java or `Array<T>` in Kotlin).

Removing `vararg` / `...` breaks Java and Kotlin source callers that pass zero
or multiple comma-separated arguments (for example, `join("a", "b")`), because
they must now wrap arguments explicitly in an array. (Changing in the opposite
direction—from a plain array parameter to `vararg` / `...`—is compatible and
permitted.)

## Example

```java
// Previously released API
public static String join(String... parts) {
    return String.join(",", parts);
}
```

```java
// Breaking for source callers: `join("a", "b")` no longer compiles.
public static String join(String[] parts) {
    return String.join(",", parts);
}
```

## How to Fix

- Keep the parameter declared with `...` (Java) or `vararg` (Kotlin) rather than
  changing it to a non-vararg array parameter.

## Relationship to API Guidelines and Limitations

- Metalava currently categorizes `VarargRemoval` as `BinaryAndSourceCompatibility`
  (prefixing diagnostics with `"Binary breaking change:"`), even though per JLS
  §13.4.19 changing `T...` to `T[]` preserves the exact JVM method descriptor
  and is **source-breaking only** (precompiled bytecode already wraps arguments
  in an array and continues to link and run cleanly).
- In source-vs-signature mode, `@SuppressLint` / `@SuppressWarnings` /
  `@Suppress` must be placed directly on the parameter itself (not on the
  enclosing callable). In signature-vs-signature mode, suppression annotations
  are stripped from signature files; use baselines, CLI flags, or XML
  configuration instead.
