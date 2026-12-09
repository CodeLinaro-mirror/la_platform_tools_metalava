## Why This Happens

A public API class declares a zero-argument `clone()` method.

Java's `Object.clone()` and `Cloneable` mechanism has subtle, error-prone semantics: it
bypasses constructors, interacts poorly with `final` fields and subclassing, and performs
shallow copies that are easy to get wrong. Explicit copy constructors or copy builders
are safer, clearer, and easier to evolve.

## Example

```java
// Uses Object.clone() to duplicate instances.
public final class RequestOptions implements Cloneable {
    @NonNull
    @Override
    public RequestOptions clone() { ... }
}
```

```java
// Uses an explicit copy constructor (or copy builder) instead.
public final class RequestOptions {
    public RequestOptions(@NonNull RequestOptions other) { ... }
}
```

## How to Fix

- Remove the `clone()` method (and do not implement `java.lang.Cloneable`).
- Provide an explicit copy constructor (`Foo(Foo other)`) or, for classes with a
  `Builder`, a builder copy constructor (`Builder(Foo other)`).

## Limitations

- Metalava only flags zero-argument `clone()` methods; a class that declares
  `implements Cloneable` without publicly overriding `clone()` is not flagged.
