## Why This Happens

A constructor on a `*Builder` class declares a parameter annotated `@Nullable`
(or a nullable Kotlin type such as `String?`).

Builder constructors should accept only mandatory, non-null arguments required
to construct a valid object. Optional arguments belong on `set*` / `add*`
builder methods so callers do not have to pass `null` placeholders to the
constructor.

## Example

```java
// Optional @Nullable label parameter passed to the Builder constructor.
public static final class Builder {
    public Builder(@NonNull String id, @Nullable String label) { ... }

    @NonNull
    public AccountConfig build() { ... }
}
```

```java
// Constructor takes only mandatory @NonNull arguments; optional values use setters.
public static final class Builder {
    public Builder(@NonNull String id) { ... }

    @NonNull
    public Builder setLabel(@Nullable String label) { ... }

    @NonNull
    public AccountConfig build() { ... }
}
```

## How to Fix

- Remove the `@Nullable` parameter from the `Builder` constructor and move it to
  an optional `set<Property>(...)` method on the builder (with a matching getter
  on the built class).
- If the argument is actually required, annotate it `@NonNull` (and validate it
  with `Objects.requireNonNull()`).

## Limitations

- Metalava checks only whether constructor parameters are nullable (`@Nullable`
  or Kotlin `T?`); it does not flag non-null Kotlin constructor parameters that
  have default values (`hasDefaultValue`), even though default-valued parameters
  are also optional.
- Builders that extend another class or implement an interface are skipped.
