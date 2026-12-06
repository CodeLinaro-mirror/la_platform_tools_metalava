## Why This Happens

Documentation on a visible API element references a class, method, field, or
constant (for example, via `{@link ...}` or `@see ...`) that is `@hide`,
`@removed`, or belongs to a narrower API surface not accessible from the
documenting item.

Published SDK reference documentation cannot link to inaccessible symbols,
leaving broken or misleading links for API consumers.

## Example

```java
/** @hide */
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

- Replace the reference with an accessible symbol from the same or wider API
  surface.
- Describe the behavior in plain prose without linking to the hidden symbol.
- If the referenced symbol is meant to be part of the API surface, expose it
  through the appropriate API review process.
