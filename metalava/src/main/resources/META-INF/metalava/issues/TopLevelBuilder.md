## Why This Happens

A top-level class whose simple name ends with `Builder` (directly extending
`java.lang.Object` and implementing no interfaces) is declared outside the class
it builds.

Declaring a builder as a `public static final class Builder` nested inside the
built class (`Foo.Builder`) keeps the package namespace clean, clearly
associates the builder with the type it constructs, and matches standard
Android API conventions.

## Example

```java
// Top-level builder class clutters the package namespace.
public final class RequestBuilder {
    @NonNull
    public Request build() { ... }
}
```

```java
// Nested static final Builder inside the built class.
public final class Request {
    public static final class Builder {
        @NonNull
        public Request build() { ... }
    }
}
```

## How to Fix

- Move the top-level `*Builder` class inside the built class as
  `public static final class Builder` (removing the redundant prefix from the
  builder's name).

## Limitations

- Metalava's builder checks apply only to classes whose simple name ends with
  `Builder`, whose direct superclass is `java.lang.Object`, and that implement
  no interfaces; builders extending another class or implementing an interface
  are skipped entirely.
- Metalava verifies only that the builder is nested inside *some* enclosing
  class, not that its enclosing class matches the return type of `build()`.
