## Why This Happens

This issue is reported in two situations on Java fields:

1. A `static final` field's name does not use `UPPER_SNAKE_CASE` (`[A-Z0-9_]+`).
2. A field whose name uses `UPPER_SNAKE_CASE` is not declared both `static` and
   `final`.

Consistent `UPPER_SNAKE_CASE` naming communicates that a field is an immutable
class-level constant, while non-constant fields use `lowerCamelCase`.

## Example

```java
// Static final constant is not UPPER_SNAKE_CASE, and an UPPER_SNAKE_CASE field
// is missing static final.
public static final int defaultTimeout = 5000;
public final int RETRY_LIMIT = 3;
```

```java
// Constants are static final and named in UPPER_SNAKE_CASE.
public static final int DEFAULT_TIMEOUT = 5000;
public static final int RETRY_LIMIT = 3;
```

## How to Fix

- Rename Java `static final` constants to `UPPER_SNAKE_CASE` (for example,
  `DEFAULT_TIMEOUT`).
- If an `UPPER_SNAKE_CASE` field is meant to be a constant, mark it
  `static final`; if it is an instance or mutable field, rename it to
  `lowerCamelCase` (or hide it behind accessors).

## Limitations

- Metalava skips all Kotlin fields (`const val` and `@JvmField` properties), so
  Kotlin constant naming violations are not detected by this check.
- Legacy classes (`android.os.Build.*`, `android.system.OsConstants`,
  `android.media.MediaCodecInfo`, `android.opengl.*`, and `android.R.*`) are
  exempt from the `static final` naming check.
- When a `static final` field fails `AllUpper`, Metalava short-circuits and does
  not report `MinMaxConstant` or `CompileTimeConstant` on that field until the
  name is corrected.
