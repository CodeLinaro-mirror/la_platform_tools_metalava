## Why This Happens

A method returning `int`, `long`, or `short` (and not annotated with a typedef annotation)
uses an abbreviated or non-standard unit suffix in its name.

Metalava flags the following suffixes and recommends full, unambiguous unit names:

- `Ns` -> `Nanos`
- `Ms` -> `Millis` or `Micros`
- `Sec` / `Secs` -> `Seconds`
- `Hr` / `Hrs` -> `Hours`
- `Mo` / `Mos` -> `Months`
- `Yr` / `Yrs` -> `Years`
- `Byte` / `Space` -> `Bytes`

Abbreviated suffixes like `Ms` are ambiguous (milliseconds vs. microseconds), and
consistent spelled-out units make APIs easier to read and discover.

## Example

```java
// Uses abbreviated time and size suffixes.
public long getTimeoutMs() { ... }
public long getCacheSpace() { ... }
```

```java
// Uses spelled-out, unambiguous unit suffixes.
public long getTimeoutMillis() { ... }
public long getCacheBytes() { ... }
```

## How to Fix

- Rename the method to use the full unit suffix (`Nanos`, `Millis`, `Micros`, `Seconds`,
  `Hours`, `Months`, `Years`, or `Bytes`).
- If the method returns a single byte or a non-unit concept that merely ends with `Byte`
  or `Space` (such as `readSingleByte()`), rename if clearer or suppress
  `MethodNameUnits`.

## Limitations

- Metalava only runs the unit-suffix check when the method's return type is `int`,
  `long`, or `short`; `void` setter methods (such as `setIntervalNs(long)` or
  `setTimeoutMs(long)`) and `float`/`double`-returning methods are skipped because the
  single-parameter type for `void` methods is only inspected afterward for `FractionFloat`
  and `PercentageInt`.
- The suffix map omits `"Us"` (microseconds), `"Min"`/`"Mins"`, `"Msec"`, `"Nsec"`, and
  `"Usec"`.
- `"Byte"` and `"Space"` are not documented in the Android API guidelines'
  `#time-abbreviations` section, and `"Byte"` can false-positive methods that genuinely
  return a single byte (such as `readSingleByte()`).
- Metalava does not check for missing unit suffixes on time/duration methods (such as
  `getTimeout()`) or enforce time-unit annotations or `java.time.*` usage.
