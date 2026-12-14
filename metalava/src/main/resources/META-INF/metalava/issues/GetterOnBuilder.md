## Why This Happens

A `*Builder` class exposes a public method whose name starts with `get` or `is`.

Builders are write-only construction helpers meant to configure and produce an
immutable object; reading properties back should happen on the built object
returned by `build()`, not on the builder itself. Exposing getters on builders
duplicates the built class's API surface and invites mutable-data-holder misuse.

## Example

```java
// Builder exposes getter methods instead of placing them on the built object.
public static final class Builder {
    @NonNull
    public Builder setTitle(@NonNull String title) { ... }

    @Nullable
    public String getTitle() { ... }

    @NonNull
    public AlertConfig build() { ... }
}
```

```java
// Keep getters on the built class; keep the Builder write-only.
public final class AlertConfig {
    @Nullable
    public String getTitle() { ... }

    public static final class Builder {
        @NonNull
        public Builder setTitle(@NonNull String title) { ... }

        @NonNull
        public AlertConfig build() { ... }
    }
}
```

## How to Fix

- Remove getter methods from the `Builder` class and expose them on the built
  class instead (where they also satisfy `MissingGetterMatchingBuilder`).

## Limitations

- Metalava checks raw prefixes (`startsWith("get") || startsWith("is")`) without
  a camelCase word-boundary check, so non-getter methods like `isolate()` trigger
  false positives.
- Boolean getters starting with `has*`, `can*`, or `should*` are not matched by
  `GetterOnBuilder` (they fall through to `BuilderSetStyle` instead).
- Builders that extend another class or implement an interface are skipped.
