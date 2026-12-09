## Why This Happens

A public method on a `*Builder` class (other than `build`, `get*`, or `is*`)
does not start with `set`, `add`, or `clear`.

Android builders follow consistent `setFoo(...)`, `addFoo(...)`, and
`clearFoo()` naming instead of bare property names (`foo(...)`) or `withFoo(...)`
so callers can rely on predictable setter conventions across the entire SDK.

## Example

```java
// Uses with* and bare property names on a Builder.
public static final class Builder {
    @NonNull
    public Builder withTitle(@NonNull String title) { ... }

    @NonNull
    public Builder priority(int priority) { ... }

    @NonNull
    public AlertConfig build() { ... }
}
```

```java
// Uses set* / add* / clear* naming conventions.
public static final class Builder {
    @NonNull
    public Builder setTitle(@NonNull String title) { ... }

    @NonNull
    public Builder setPriority(int priority) { ... }

    @NonNull
    public AlertConfig build() { ... }
}
```

## How to Fix

- Rename builder mutator methods to use `set<Property>(...)` (for single values
  or replacing a collection), `add<Item>(...)` (for appending to a collection),
  or `clear<Property>()` (for resetting a collection or optional state).

## Limitations

- Metalava checks raw prefixes (`startsWith("set")`, `startsWith("add")`,
  `startsWith("clear")`) without a camelCase word-boundary check, so unrelated
  names like `settle()`, `address()`, or `clearing()` silently pass.
- Methods starting with `get` or `is` are flagged by `GetterOnBuilder` instead,
  while boolean getters starting with `has`, `can`, or `should` fall through and
  trigger `BuilderSetStyle`.
- Builders that extend another class or implement an interface are skipped.
