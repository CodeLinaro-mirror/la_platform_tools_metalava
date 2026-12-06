## Why This Happens

A method or constructor lists a subclass of `java.lang.RuntimeException` or
`java.lang.Error` in its `throws` clause (or Kotlin `@Throws` annotation).

Unchecked exceptions are not enforced by the Java compiler, so declaring them in a
`throws` clause adds noise to the method signature and can mislead callers into treating
them like checked exceptions. Unchecked exceptions should instead be documented in
Javadoc `@throws` tags (or KDoc `@throws`).

## Example

```java
// Lists unchecked IllegalArgumentException in the throws clause.
public void setPort(int port) throws IllegalArgumentException {
    if (port <= 0) {
        throw new IllegalArgumentException("Port must be positive");
    }
}
```

```java
/**
 * Sets the port number.
 *
 * @throws IllegalArgumentException if {@code port} is not positive.
 */
public void setPort(int port) {
    if (port <= 0) {
        throw new IllegalArgumentException("Port must be positive");
    }
}
```

## How to Fix

- Remove unchecked exceptions (`RuntimeException` subclasses and `Error` subclasses) from
  the `throws` clause or `@Throws` annotation.
- Document the conditions under which the method throws those exceptions using Javadoc
  or KDoc `@throws` tags.

## Limitations

- This rule has no dedicated section in the published Android API guidelines (the
  documentation guidelines cover `@throws` Javadoc tags rather than `throws` clauses).
- Because Metalava's superclass check inspects strict superclasses rather than the type
  itself, declaring `throws RuntimeException` directly is currently missed by both
  `BannedThrow` and `GenericException` (whereas `throws Error` is reported as
  `GenericException`, and subclasses such as `IllegalArgumentException` or
  `AssertionError` are reported as `BannedThrow`).
- Metalava only inspects declared `throws` clauses, not `throw` statements in method
  bodies.
