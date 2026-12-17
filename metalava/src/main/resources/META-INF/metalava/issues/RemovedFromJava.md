## Why This Happens

A previously released API element was accessible from Java source
(`TargetLanguage.JAVA`), but can no longer be resolved from Java source in the
current API—and, for methods, no other Java-accessible method on the class has
the same erased bytecode signature.

Common causes include adding `@JvmSynthetic`, renaming the JVM entry point via
`@JvmName` without leaving a Java-accessible overload, or introducing
Kotlin-only constructs (such as `value class` or unsigned integer types) into a
previously Java-callable signature. Existing Java callers fail to compile.

## Example

```kotlin
// Previously released API: callable from Java as `client.ping()`.
class Client {
    fun ping() {}
}
```

```kotlin
// Breaking for Java callers: @JvmSynthetic hides ping() from Java source.
class Client {
    @JvmSynthetic
    fun ping() {}
}
```

## How to Fix

- Keep the API element callable from Java source (for example, remove
  `@JvmSynthetic` or restore the original `@JvmName`).
- If evolving the Kotlin signature, preserve a Java-accessible overload with the
  original erased signature and name.

## Limitations

- Because this issue is reported on the previous API element, source-level
  suppression annotations do not apply; use baselines, CLI flags, or XML
  configuration.
- Android API Council guidelines cover general source compatibility but do not
  yet have a dedicated section on Kotlin-to-Java target-language removal.
