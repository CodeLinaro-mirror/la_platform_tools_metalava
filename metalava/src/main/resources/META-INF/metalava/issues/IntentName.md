## Why This Happens

A `static final String` constant that looks like an `Intent` action (name
contains `_ACTION` or `ACTION_`, or value contains `.action.`) does not start
with `ACTION_`, or a `static final String` constant that looks like an `Intent`
extra (name contains `_EXTRA` or `EXTRA_`, or value contains `.extra`) does not
start with `EXTRA_`.

Using consistent `ACTION_` and `EXTRA_` prefixes groups related intent constants
alphabetically in autocomplete and documentation, making them immediately
recognizable to callers.

## Example

```java
// Action and extra constants put the category at the end instead of the start.
public static final String SYNC_COMPLETED_ACTION =
        "com.example.sync.action.SYNC_COMPLETED";
public static final String ACCOUNT_ID_EXTRA =
        "com.example.sync.extra.ACCOUNT_ID";
```

```java
// Action and extra constants start with ACTION_ and EXTRA_.
public static final String ACTION_SYNC_COMPLETED =
        "com.example.sync.action.SYNC_COMPLETED";
public static final String EXTRA_ACCOUNT_ID =
        "com.example.sync.extra.ACCOUNT_ID";
```

## How to Fix

- Rename intent action constants to `ACTION_<NAME>` and intent extra constants
  to `EXTRA_<NAME>`.
- Ensure the constant's string value also matches the package-qualified format
  checked by `ActionValue`.
- If a constant is not an intent action or extra (for example, a string value
  incidentally containing `.extra`), suppress `IntentName`.

## Limitations

- Metalava checks only `ACTION_` and `EXTRA_` prefixes via name and string-value
  heuristics; other constant prefixes listed in the Android API Guidelines
  (`BIND_`, `FLAG_`, `ERROR_`) are not checked by this issue.
- Only `static final String` fields with a compile-time constant string value
  are checked. Note also that the extra check matches `.extra` anywhere in the
  value string (without requiring a trailing dot).
- `android.Manifest.permission` is exempt from the action check, and
  `android.app.Notification` and `android.appwidget.AppWidgetManager` are exempt
  from the extra check.
