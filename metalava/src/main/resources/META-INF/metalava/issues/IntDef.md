## Why This Happens

Documentation on an `android.*` `int` return value, field, or parameter mentions
`UPPER_SNAKE_CASE` constant names, suggesting that the value is drawn from a
closed set of integer constants, but the declaration is not annotated with a
typedef meta-annotated with `@IntDef`.

The Android API guidelines recommend `@IntDef` typedef annotations so IDEs and
lint checks can verify that callers pass valid constants.

## Example

```java
/**
 * Sets the navigation mode.
 *
 * @param mode the navigation mode, such as {@link #MODE_STANDARD} or {@link #MODE_COMPACT}
 */
public void setMode(int mode) {}
```

```java
/**
 * Sets the navigation mode.
 *
 * @param mode the navigation mode
 */
public void setMode(@NavigationMode int mode) {}
```

## How to Fix

- Define a hidden `@Retention(RetentionPolicy.SOURCE)` `@IntDef` typedef
  annotation listing the allowed constants and apply it to the `int` return
  type, field, or parameter.
- When reported on a parameter, `@SuppressLint("IntDef")` must be placed on the
  parameter itself.

## Limitations

This heuristic check defaults to `hidden` and runs only on `android.*` packages
(excluding `android.icu.*`). It inspects only `int` declarations (not `long`
for `@LongDef` or `String` for `@StringDef`), relies on matching constant names
in Javadoc text, and does not verify whether every documented constant is
included in the `@IntDef` annotation or validated at runtime.
