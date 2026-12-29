## Why This Happens

A non-deprecated field (including a constant or `enum` constant) that was
present in a previously released API surface is missing from the current API and
is not inherited from a superclass (or superinterface, for interfaces).

Removing a published field breaks binary compatibility (existing compiled
callers throw `NoSuchFieldError` at runtime for non-inlined fields, and
reflective lookups fail) and breaks source compatibility (callers fail to
compile).

## Example

```java
// Previously released API
public final class Config {
    public static final int DEFAULT_TIMEOUT_MS = 5000;
}
```

```java
// Compatible: keep the existing constant and deprecate it if superseded.
public final class Config {
    /** @deprecated Use {@link #DEFAULT_TIMEOUT} instead. */
    @Deprecated
    public static final int DEFAULT_TIMEOUT_MS = 5000;

    public static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(5);
}
```

## How to Fix

- Restore the field with its original name, type, and (for constants) value, or
  ensure it remains inherited from a public superclass.
- If callers should migrate away from the field, annotate it with `@Deprecated`
  and document the replacement instead of removing it.
- For explicitly approved hard removals that satisfy your project's removal
  policy, update the compatibility baseline.

## Limitations

- Removing a previously deprecated field is reported separately as
  `RemovedDeprecatedField`.
- Even for `static final` primitive and `String` constants that compilers inline
  into caller bytecode, removing the field breaks source compilation and
  reflection.
- Metalava cannot enforce multi-release or calendar-based deprecation windows.
