## Why This Happens

A `*Builder` class declares a `set*` or `add*` method, but the class returned by
`build()` (including its superclasses) does not declare a corresponding getter
method:

- For boolean setters `setFoo(boolean)`, `setHasFoo(boolean)`,
  `setCanFoo(boolean)`, or `setShouldFoo(boolean)`, Metalava expects `isFoo()`,
  `hasFoo()`, `canFoo()`, or `shouldFoo()`.
- For non-boolean setters `setFoo(...)`, Metalava expects `getFoo()`.
- For collection adders `addFoo(...)` / `addFoos(...)`, Metalava expects a
  pluralized getter such as `getFoos()`, `getBoxes()`, or `getEntries()`.

Symmetry between builder setters and built-class getters allows callers (and
tests or copy builders) to inspect every property configured on the object.

## Example

```java
// Built class is missing getTimeoutMillis() matching Builder.setTimeoutMillis().
public final class Request {
    public static final class Builder {
        @NonNull
        public Builder setTimeoutMillis(long timeoutMillis) { ... }

        @NonNull
        public Request build() { ... }
    }
}
```

```java
// Built class exposes the matching getter for every Builder setter.
public final class Request {
    public long getTimeoutMillis() { ... }

    public static final class Builder {
        @NonNull
        public Builder setTimeoutMillis(long timeoutMillis) { ... }

        @NonNull
        public Request build() { ... }
    }
}
```

## How to Fix

- Add the matching getter method on the built class (for example,
  `getTimeoutMillis()` for `setTimeoutMillis()`, `isEnabled()` for
  `setEnabled()`, or `getItems()` for `addItem()`).
- If a setter intentionally sets write-only state (such as a secret or a
  multi-field shorthand like `setBounds(l, t, r, b)` covered by individual
  getters), suppress `MissingGetterMatchingBuilder` on the builder method.

## Limitations

- Metalava checks only getter method names (not return types or parameter
  counts) and uses English suffix rules for `add*` pluralization, which can
  produce false positives for irregular plurals (such as `addChild` /
  `getChildren`) or multi-argument setters.
- `clear*` methods and builder constructor parameters are not checked for
  matching getters.
- If a builder declares multiple `build` methods, Metalava resolves the built
  class from only the last one encountered; builders extending another class or
  implementing an interface are skipped completely.
- **Known crash bug:** A boolean setter starting with `set` without an
  uppercase letter or digit immediately following (such as `set(boolean)` or
  `setfoo(boolean)`) can trigger a `NullPointerException` in Metalava.
