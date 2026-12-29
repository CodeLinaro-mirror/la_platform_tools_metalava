## Why This Happens

A resource field whose name starts with `config_` in a file-style `android.R.*`
class (such as `android.R.string`, `android.R.dimen`, or `android.R.color`)
does not match the `config_fooBarBaz` pattern (`config_[a-z][a-zA-Z0-9]*`).

Android platform configuration resources use the `config_` prefix followed by a
lowerCamelCase name so device-overlay configuration values are easy to recognize
and distinguish from regular UI resources.

## Example

```java
// Underscores after config_ violate config_fooBarBaz style.
public static final int config_default_timeout_ms = 0x01040001;
```

```java
// Prefix config_ followed by lowerCamelCase.
public static final int config_defaultTimeoutMs = 0x01040001;
```

## How to Fix

- Rename the resource so that everything after `config_` uses `lowerCamelCase`
  without additional underscores (for example, `config_defaultTimeoutMs`).

## Limitations

- Metalava runs resource naming checks only on `android.R.*` classes, skipping
  app and library `R` classes.
- In value-resource classes (`android.R.array`, `attr`, `bool`, `fraction`,
  `id`, and `integer`), an invalid `config_*` name is reported under
  `ResourceValueFieldName` instead of `ConfigFieldName`.
