## Why This Happens

A Kotlin value parameter's public name was renamed or removed compared to the
previously released API.

Kotlin allows callers to invoke functions and constructors using named arguments
(for example, `connect(timeoutMillis = 5000)`). Changing or removing a public
parameter name breaks Kotlin source compilation for any caller using named
arguments, even though JVM bytecode signatures do not include parameter names.

## Example

```kotlin
// Previously released API
fun connect(host: String, timeoutMillis: Long) {}
```

```kotlin
// Breaking: callers writing `connect(host = "example.com", timeoutMillis = 5000)`
// fail to compile.
fun connect(host: String, timeout: Long) {}
```

## How to Fix

- Restore the parameter's original name on the Kotlin function or constructor.
- If a clearer parameter name is strongly desired, add a new function with a
  distinct name (or migrate via a deprecated API) instead of renaming parameters
  in place.

## Limitations

- Applies to Kotlin `VALUE` parameters (receiver and context parameters are not
  named at call sites).
- Android API Council guidelines cover general source compatibility but do not
  yet have a dedicated section on Kotlin parameter naming compatibility.
- In source-vs-signature mode, `@SuppressLint` / `@SuppressWarnings` /
  `@Suppress` must be placed directly on the parameter itself (not on the
  enclosing function). In signature-vs-signature mode, suppression annotations
  are stripped from signature files; use baselines, CLI flags, or XML
  configuration instead.
