## Why This Happens

Documentation on a visible API element references a class, method, field, or
constant (for example, via `{@link ...}` or `@see ...`) that is hidden
(`@Hide` / `@hide`), non-public, soft-removed (`@RemovedFromApi` / `@removed`),
guarded by an incompatible `@FlaggedApi` flag, or exposed only on a wider API
surface not accessible from the documenting item (for example, public API
documentation linking to a `@SystemApi` symbol).

Published SDK reference documentation cannot link to inaccessible symbols,
leaving broken or misleading links for API consumers.

## Example

```java
@Hide
public static final int INTERNAL_MODE = 1;

/**
 * Configures the mode. See {@link #INTERNAL_MODE}.
 */
public void setMode(int mode) {}
```

```java
/**
 * Configures the mode using one of the supported public mode constants.
 */
public void setMode(int mode) {}
```

## How to Fix

- Replace the reference with a symbol accessible on the same (or narrower) API
  surface.
- Describe the behavior in plain prose without linking to the hidden symbol.
- If the referenced symbol is meant to be part of the API surface, expose it
  through the appropriate API review process.

## Limitations

Metalava skips documentation link resolution for Kotlin KDoc comments (`[...]`);
Kotlin references to hidden or restricted symbols are validated separately by
Dokka.
