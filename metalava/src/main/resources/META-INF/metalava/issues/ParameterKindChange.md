## Why This Happens

A Kotlin parameter changed its `ParameterKind` compared to the previously
released API—for example, changing between a regular `VALUE` parameter, an
extension `RECEIVER` parameter, and a `CONTEXT` parameter.

Even when the underlying JVM bytecode descriptor stays identical (for instance,
an extension receiver compiles to the first JVM parameter), changing parameter
kind completely alters Kotlin call-site syntax (`foo(x)` vs. `x.foo()` vs.
`with(x) { foo() }`), breaking Kotlin source compilation.

## Example

```kotlin
// Previously released API: extension receiver parameter.
fun String.normalizeWhitespace(): String = trim()
```

```kotlin
// Breaking: changing RECEIVER to VALUE breaks Kotlin call sites like `text.normalizeWhitespace()`.
fun normalizeWhitespace(value: String): String = value.trim()
```

## How to Fix

- Restore the parameter's original kind (`VALUE`, `RECEIVER`, or `CONTEXT`).
- If you want to support a different Kotlin calling convention, introduce a new
  overload or function with a distinct name and deprecate the original one.

## Limitations

- Skipped when the previous method was inherited from a classpath superclass
  whose `.class` metadata represents all parameters as `VALUE`.
- Android API Council guidelines cover general source compatibility but do not
  yet have a dedicated section on Kotlin parameter-kind evolution.
- In source-vs-signature mode, `@SuppressLint` / `@SuppressWarnings` /
  `@Suppress` must be placed directly on the parameter itself (not on the
  enclosing function). In signature-vs-signature mode, suppression annotations
  are stripped from signature files; use baselines, CLI flags, or XML
  configuration instead.
