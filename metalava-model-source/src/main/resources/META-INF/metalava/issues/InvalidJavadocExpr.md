## Why This Happens

A conditional `@if (<expr>)` or `{@if (<expr>) ...}` documentation expression
could not be evaluated because it calls an unknown function (only `flag(...)`
and `surface(...)` are supported), references an unresolved, non-string, or
external flag constant, or specifies a surface name that does not match
`[a-z-]+`.

## Example

```java
// Invalid: unknown condition function.
/**
 * {@if (enabled(Flags.FLAG_MY_FEATURE)) {Available when enabled.}}
 */
```

```java
// Valid: uses supported flag(...) predicate with a resolvable Flags constant.
/**
 * {@if (flag(Flags.FLAG_MY_FEATURE)) {Available when enabled.}}
 */
```

## How to Fix

- Use only supported predicates (`flag(...)` and `surface(...)`) with keyword
  boolean operators (`and` and `not`; `&&`, `!`, and `||` are not supported).
- Verify that flag references resolve to compile-time `String` constant fields
  on the compilation classpath and that `surface("...")` arguments are quoted
  lowercase names matching `[a-z-]+`.
