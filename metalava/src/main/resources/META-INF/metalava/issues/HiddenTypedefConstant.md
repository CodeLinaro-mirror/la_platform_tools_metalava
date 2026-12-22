## Why This Happens

A typedef annotation (`@IntDef`, `@LongDef`, or `@StringDef`) applied to an
exposed API element references a constant field that is hidden or removed from
the current API surface.

Because callers cannot reference hidden constants, Metalava strips the hidden
constant from extracted annotation metadata (`--extract-annotations`) and skips
linking to it when enhancing Javadoc (`--doc-stubs` / `--enhance-documentation`).

## Example

```java
/** @hide */
public static final int MODE_INTERNAL = 2;

@Retention(RetentionPolicy.SOURCE)
@IntDef({MODE_DEFAULT, MODE_INTERNAL})
@interface Mode {}
```

```java
// Only expose constants visible on the target API surface in public typedefs.
@Retention(RetentionPolicy.SOURCE)
@IntDef({MODE_DEFAULT})
@interface Mode {}
```

## How to Fix

- Remove hidden or internal constants from typedef annotations used by public
  APIs, or define a separate typedef for hidden/internal entry points.
- If the constant is meant to be part of the API surface, expose it through the
  appropriate API review process.

## Limitations

This check runs only during `--extract-annotations` or documentation enhancement
(`--doc-stubs` / `--enhance-documentation`), not during signature-only
`--api-lint` runs.
