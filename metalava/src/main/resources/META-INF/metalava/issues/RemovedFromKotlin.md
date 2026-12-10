## Why This Happens

A previously released API element was accessible from Kotlin source
(`TargetLanguage.KOTLIN`), but can no longer be resolved from Kotlin source in
the current API—and, for callables, no compatible Kotlin overload exists that
can satisfy all existing Kotlin call sites.

This commonly happens when an existing Kotlin declaration is annotated with
`@Deprecated(level = DeprecationLevel.HIDDEN)` without providing a compatible
replacement overload. Even though `DeprecationLevel.HIDDEN` preserves the JVM
bytecode method for binary compatibility, Kotlin callers fail to compile when
recompiled against the new version.

## Example

```kotlin
// Previously released API
class Client {
    fun connect(host: String) {}
}
```

```kotlin
// Breaking for Kotlin source if no compatible overload replaces connect(host).
class Client {
    @Deprecated(message = "Removed", level = DeprecationLevel.HIDDEN)
    fun connect(host: String) {}
}
```

```kotlin
// Compatible: new overload preserves parameter names and defaults all new args.
class Client {
    @Deprecated(message = "Binary compat shim", level = DeprecationLevel.HIDDEN)
    fun connect(host: String) = connect(host = host, port = 443)

    fun connect(host: String, port: Int = 443) {}
}
```

## How to Fix

- Keep the element visible from Kotlin source (for example, use
  `DeprecationLevel.WARNING` instead of `DeprecationLevel.HIDDEN`).
- If hiding an old overload for binary compatibility while adding optional
  parameters, ensure the replacement Kotlin overload has the same name, at least
  the same visibility, compatible return and parameter types/nullability, the
  same `suspend` modifier, identical existing parameter names and defaults, and
  default values for all newly added trailing parameters.

## Limitations

- Because this issue is reported on the previous API element, source-level
  suppression annotations do not apply; use baselines, CLI flags, or XML
  configuration.
- Metalava's overload check verifies signature compatibility, but cannot
  guarantee that no caller expression hits Kotlin overload-resolution ambiguity.
- Android API Council guidelines cover general source compatibility but do not
  yet have a dedicated section on `DeprecationLevel.HIDDEN` overload migration.
