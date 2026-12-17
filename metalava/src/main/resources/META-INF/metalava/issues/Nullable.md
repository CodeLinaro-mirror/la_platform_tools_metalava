## Why This Happens

Documentation on an `android.*` API method return value, field, or parameter
mentions the word `null`, yet the corresponding Java type has platform
(unannotated) nullability—neither `@NonNull` nor `@Nullable` is present.

Explicit nullability annotations are required so Kotlin callers and Java static
analyzers receive compile-time null-safety guarantees rather than relying only
on Javadoc prose.

## Example

```java
/**
 * Returns the cached label.
 *
 * @return the cached label, or {@code null} if unavailable
 */
public String getLabel() {
    return label;
}
```

```java
/**
 * Returns the cached label.
 *
 * @return the cached label, or {@code null} if unavailable
 */
@Nullable
public String getLabel() {
    return label;
}
```

## How to Fix

- Annotate the return type, field, or parameter with `@Nullable` (if `null` is
  allowed) or `@NonNull` (if `null` is disallowed).
- Note that when reported on a parameter, `@SuppressLint("Nullable")` must be
  applied directly to the parameter rather than the enclosing method.

## Limitations

This legacy heuristic check defaults to `hidden`, applies only to `android.*`
packages (excluding `android.icu.*`), and is largely superseded by
`MissingNullability` (which checks all Java reference types regardless of doc
wording). It does not inspect nested generic type arguments or method bodies.
