## Why This Happens

A resource field in `android.R.array`, `android.R.attr`, `android.R.bool`,
`android.R.fraction`, `android.R.id`, or `android.R.integer` does not match
`fooBarBaz` (`[a-z][a-zA-Z0-9]*`) or one of the permitted prefixed forms
(`config_[a-z][a-zA-Z0-9]*`, `layout_[a-z][a-zA-Z0-9]*`, or `state_[a-z_]+`).

Android XML attributes, IDs, and primitive value resources use lowerCamelCase
(with specific prefix conventions for configuration overlays, layout attributes,
and drawable states) to match XML attribute naming conventions.

## Example

```java
// Snake_case attribute or integer resource in android.R.attr / android.R.integer.
public static final int max_retry_count = 0x010e0001;
```

```java
// LowerCamelCase name (or valid config_/layout_/state_ prefix).
public static final int maxRetryCount = 0x010e0001;
```

## How to Fix

- Rename the resource in `lowerCamelCase` (for example, `maxRetryCount`), or
  use a valid `config_fooBar`, `layout_fooBar`, or `state_foo_bar` prefix when
  appropriate.

## Relationship to API Guidelines and Limitations

- Metalava only checks `android.R.*` classes and ignores non-platform library
  `R` classes.
- Metalava accepts `state_[a-z_]+` (for drawable state attributes) even though
  the linked guideline does not explicitly list the `state_` prefix.
- Invalid `config_*` names in these six classes report `ResourceValueFieldName`
  rather than `ConfigFieldName`.
- Meanwhile, `color`, `dimen`, `plurals`, and `string` are checked for
  `foo_bar_baz` style under `ResourceFieldName` instead of here (see
  `ResourceFieldName` for the guideline divergence).
