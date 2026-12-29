## Why This Happens

A non-`config_*` resource field in one of the snake_case `android.R.*` classes
(`anim`, `animator`, `color`, `dimen`, `drawable`, `font`, `interpolator`,
`layout`, `menu`, `mipmap`, `navigation`, `plurals`, `raw`, `string`,
`transition`, or `xml`) does not match `foo_bar_baz` (`[a-z0-9_]+`).

Android file-based resources live in filesystem paths where lowercase ASCII
letters, digits, and underscores are required by AAPT2, and the Android platform
historically applies the same `foo_bar_baz` style across these `android.R.*`
types.

## Example

```java
// CamelCase name in android.R.drawable or android.R.string.
public static final int icMediaPlay = 0x01080001;
```

```java
// Lowercase snake_case name.
public static final int ic_media_play = 0x01080001;
```

## How to Fix

- Rename the resource using lowercase letters, digits, and underscores
  (`foo_bar_baz` style).

## Relationship to API Guidelines and Limitations

- **Divergence from API Guidelines:** Metalava includes `color`, `dimen`,
  `plurals`, and `string` in the snake_case (`foo_bar_baz`) list for historical
  compatibility, whereas the linked Android API Guideline states that public
  resource *values* should use `camelCase` (`fooBarBaz`).
- Metalava only checks `android.R.*` classes and skips non-platform library `R`
  classes.
- Note that the Android API Guidelines also discourage exposing new public
  `layout` or `drawable` resources in `android.R`, which Metalava does not
  separately flag.
