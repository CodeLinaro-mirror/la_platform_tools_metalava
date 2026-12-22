## Why This Happens

A method or constructor declares `java.lang.Exception`, `java.lang.Throwable`, or
`java.lang.Error` in its `throws` clause (or Kotlin `@Throws` annotation).

Declaring overly broad exception types forces Java callers to catch wide base types
that obscure actual failure modes and accidentally swallow unrelated runtime errors.

## Example

```java
// Overly broad throws clause hides specific failure conditions.
public void loadConfig() throws Exception { ... }
```

```java
// Specific checked exception communicates recoverable I/O failures clearly.
public void loadConfig() throws IOException { ... }
```

## How to Fix

- Replace `Exception` or `Throwable` in the `throws` clause with the most specific
  checked exception type that callers can meaningfully handle (for example,
  `IOException` or a domain-specific exception subclass).
- Never declare `Error` in a `throws` clause; reserve `Error` for unrecoverable JVM or
  runtime failures.

## Limitations

- Metalava inspects declared `throws` clauses (and Kotlin `@Throws` annotations), not
  `throw` statements inside method bodies or Javadoc `@throws` tags.
- Due to how unchecked exception superclasses are checked, declaring
  `throws RuntimeException` directly is currently missed by both `GenericException` and
  `BannedThrow`.
- Note that in the Android API guidelines, this rule is currently nested under the
  `#kotlin-conversion-exceptions` anchor even though it applies to all Java and Kotlin
  APIs.
