## Why This Happens

Documentation on a documented API element contains a direct class reference (via
`{@link ...}`, `{@linkplain ...}`, or `@see ...`) to a typedef annotation
(`@IntDef`, `@LongDef`, or `@StringDef` from `android.annotation` or
`androidx.annotation`) that is hidden (`@Hide` / `@hide`), non-public,
soft-removed (`@RemovedFromApi` / `@removed`), guarded by an incompatible
`@FlaggedApi` flag, or exposed only on a wider API surface not accessible from
the documenting item.

Published SDK reference documentation cannot link to inaccessible typedef
annotations, leaving broken or misleading links for API consumers.

## Example

```java
@Hide
@IntDef({MODE_AUTO, MODE_MANUAL})
@Retention(RetentionPolicy.SOURCE)
public @interface Mode {}

public static final int MODE_AUTO = 0;
public static final int MODE_MANUAL = 1;

/**
 * Configures the mode. See {@link Mode}.
 */
public void setMode(@Mode int mode) {}
```

```java
/**
 * Configures the mode to either {@link #MODE_AUTO} or {@link #MODE_MANUAL}.
 */
public void setMode(@Mode int mode) {}
```

## How to Fix

- Link directly to the accessible constant values (for example,
  `{@link #MODE_AUTO}` and `{@link #MODE_MANUAL}`) instead of the hidden
  typedef annotation.
- Describe the accepted values in plain prose without linking to the hidden
  typedef annotation.
- Keep the typedef annotation applied to the parameter or return type so tooling
  and generated documentation can still describe the allowed constants.

## Limitations

Only direct class references (`{@link}`, `{@linkplain}`, and `@see`) to typedef
annotations report `HiddenTypedefDocReference`. Member-qualified references
(such as `Typedef#CONST` or `Typedef#method()`), callable parameter types, URI
fragment qualifiers (`Typedef##fragment`), and non-typedef annotations or
classes continue to report `HiddenDocReference`, while `@throws` tags naming a
non-`Throwable` typedef report `InvalidDocThrowsType`.

Metalava skips documentation link resolution for Kotlin KDoc comments (`[...]`);
Kotlin references to hidden or restricted symbols are validated separately by
Dokka.
