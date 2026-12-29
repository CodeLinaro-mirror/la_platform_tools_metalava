## Why This Happens

A Java `@throws` or `@exception` Javadoc tag names a class or type parameter
that does not extend `java.lang.Throwable`. Only `Throwable` subtypes (checked
and unchecked exceptions) can be thrown in Java.

## Example

```java
// Invalid: String is not a Throwable.
/**
 * Parses the input.
 *
 * @throws String if the input is empty
 */
```

```java
// Valid: references a Throwable subclass.
/**
 * Parses the input.
 *
 * @throws IllegalArgumentException if the input is empty
 */
```

## How to Fix

- Replace the type in `@throws` / `@exception` with the actual `Throwable`
  subclass thrown by the method.

## Limitations

Metalava skips `@throws` type validation for Kotlin KDoc comments. In addition,
while this check validates that every `@throws` tag names a `Throwable`,
Metalava does not verify that all declared checked `throws` exceptions or
runtime unchecked exceptions thrown inside method bodies are documented with
`@throws` tags (as required by `#docs-throws`).
