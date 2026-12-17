## Why This Happens

A default value was removed from a Kotlin value parameter compared to the
previously released API, and no compatible Kotlin overload exists in the class
to handle call sites that omit the parameter.

Existing Kotlin callers that omit the defaulted argument fail to compile when
the default value is removed (and compiled callers invoking Kotlin's synthetic
`$default` bridge method can also break if no compatible `$default` overload
remains).

## Example

```kotlin
// Previously released API
class Client {
    fun fetch(url: String, retryCount: Int = 3) {}
}
```

```kotlin
// Breaking: callers writing `client.fetch("https://example.com")` fail to compile.
class Client {
    fun fetch(url: String, retryCount: Int) {}
}
```

```kotlin
// Compatible: retain the default value, or provide a compatible Kotlin overload
// covering calls that omit the argument.
class Client {
    fun fetch(url: String, retryCount: Int = 3) {}
}
```

## How to Fix

- Restore the default value on the Kotlin parameter.
- If removing the default value from the old function to avoid a signature clash
  with a new overload that adds more optional parameters, ensure the new Kotlin
  overload preserves the original function's name, visibility, return type,
  `suspend` modifier, existing parameter names and defaults, and provides
  defaults for every newly added trailing parameter.

## Relationship to API Guidelines and Limitations

- Metalava checks only whether a parameter *has* a default value; it cannot
  detect changes to the *computed value* of a default expression, which can
  silently alter runtime behavior for callers.
- Adding a default value to an existing parameter does not trigger
  `DefaultValueChange`, though adding a brand-new defaulted parameter to an
  existing function still changes its JVM signature unless handled via overloads
  (see `RemovedMethod` / `RemovedFromKotlin`).
- In source-vs-signature mode, `@SuppressLint` / `@SuppressWarnings` /
  `@Suppress` must be placed directly on the parameter itself (not on the
  enclosing function). In signature-vs-signature mode, suppression annotations
  are stripped from signature files; use baselines, CLI flags, or XML
  configuration instead.
