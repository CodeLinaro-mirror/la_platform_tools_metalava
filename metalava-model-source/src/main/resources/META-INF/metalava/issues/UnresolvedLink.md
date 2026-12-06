## Why This Happens

A `{@link}`, `{@linkplain}`, `@see`, or `@throws` tag in a Java documentation
comment references a class, method, constructor, field, or constant that
Metalava cannot resolve in the analyzed codebase or compilation classpath.

Common causes include typos in symbol names, missing imports or package
qualification, mismatched parameter types on overloaded methods, or linking to
a symbol that was renamed or deleted.

## Example

```java
// Invalid: references a misspelled or nonexistent method.
/**
 * Configures the timeout. See {@link #setTimeotMillis(long)}.
 */
```

```java
// Valid: references the exact existing method signature.
/**
 * Configures the timeout. See {@link #setTimeoutMillis(long)}.
 */
```

## How to Fix

- Correct the class, member name, or parameter type list in the reference.
- Qualify classes outside the current package (or import them) when needed.
- Remove stale links to symbols that no longer exist.

## Limitations

Metalava skips link resolution for Kotlin KDoc comments (`[...]`); Kotlin
documentation links are validated separately by Dokka. Metalava also cannot
detect plain-text mentions of class or method names that were not wrapped in
`{@link ...}` (as recommended by `#docs-links`).
