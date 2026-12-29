## Why This Happens

A `static final String` field declared on `android.content.Context` violates
Android's system service constant conventions:

- It is not initialized with a compile-time `String` literal.
- Its name ends with `_MANAGER_SERVICE` instead of `_SERVICE`.
- Its name does not end with `_SERVICE`.
- Its string value does not match the lowercase prefix before `_SERVICE` (for
  example, `AUDIO_SERVICE` must have value `"audio"`).

Consistent service constant names and values keep `Context.getSystemService`
lookups and `adb shell dumpsys <service>` names predictable across the platform.

## Example

```java
// Redundant _MANAGER_SERVICE suffix or mismatched string value on Context.
public static final String THERMAL_MANAGER_SERVICE = "thermal";
public static final String POWER_STATS_SERVICE = "powerstats";
```

```java
// Constant ends with _SERVICE and value matches the lowercase prefix.
public static final String THERMAL_SERVICE = "thermal";
public static final String POWER_STATS_SERVICE = "power_stats";
```

## How to Fix

- Name new system service constants on `android.content.Context` as
  `<NAME>_SERVICE` (without `_MANAGER_`), initialized to the compile-time
  lowercase string literal `"<name>"`.
- Never rename the service string value of an already-released system service,
  as doing so breaks `dumpsys` and existing clients; suppress `ServiceName` on
  legacy constants instead.

## Relationship to API Guidelines and Limitations

- Metalava applies this check to **every** `static final String` field on
  `android.content.Context`, so any non-service string constant added to
  `Context` will trigger a false positive and requires suppression.
- This check is not currently documented in the public Android API Guidelines.
