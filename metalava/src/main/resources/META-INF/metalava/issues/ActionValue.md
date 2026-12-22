## Why This Happens

A `static final String` constant starting with `ACTION_` or `EXTRA_` has a
compile-time string value that does not match the expected package-qualified
pattern:

- `ACTION_<NAME>` must equal `<prefix>.<NAME>`, where `<prefix>` is
  `android.intent.action` on `android.content.Intent`, `android.settings` on
  `android.provider.Settings`, or `<package>.action` on any other class.
- `EXTRA_<NAME>` must equal `<prefix>.<NAME>`, where `<prefix>` is
  `android.intent.extra` on `android.content.Intent`, or `<package>.extra` on
  any other class.

Namespace-qualified action and extra values prevent collisions between packages
and make it easy to trace an intent string back to the API constant that
defines it.

## Example

```java
package com.example.sync;

// Values omit the package name or mismatch the constant suffix.
public final class SyncManager {
    public static final String ACTION_SYNC_NOW = "com.example.SYNC";
    public static final String EXTRA_REASON = "reason";
}
```

```java
package com.example.sync;

// Values match <package>.action.<NAME> and <package>.extra.<NAME>.
public final class SyncManager {
    public static final String ACTION_SYNC_NOW =
            "com.example.sync.action.SYNC_NOW";
    public static final String EXTRA_REASON =
            "com.example.sync.extra.REASON";
}
```

## How to Fix

- Update the string value of `ACTION_<NAME>` to `"<package>.action.<NAME>"`
  (or the special `android.intent.action` / `android.settings` prefix when
  declared on `Intent` or `Settings`).
- Update the string value of `EXTRA_<NAME>` to `"<package>.extra.<NAME>"` (or
  `android.intent.extra.<NAME>` on `Intent`).
- Never change the string value of an already-released constant, as doing so
  breaks existing callers and manifest intent filters; suppress `ActionValue` on
  legacy constants instead.

## Limitations

- Despite the issue name `ActionValue`, Metalava reports this same issue for
  both `ACTION_*` and `EXTRA_*` constants.
- Metalava does not check general `Bundle` keys (`KEY_*` or other string keys)
  and does not enforce the guideline's rule against non-platform packages using
  the reserved `"android."` prefix.
- `android.app.Notification` and `android.appwidget.AppWidgetManager` are exempt
  from the `EXTRA_*` check, and `android.Manifest.permission` is exempt from the
  `ACTION_*` check.
