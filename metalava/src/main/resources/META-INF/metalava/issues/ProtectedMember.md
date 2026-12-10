## Why This Happens

A public API class exposes a `protected` method (other than zero-argument
`finalize()`) or a `protected` field.

In public APIs, `protected` members are still part of the binary and source
compatibility surface and must be maintained indefinitely, yet they restrict
callers from invoking or testing them cleanly outside subclasses. Prefer
`public` if the member belongs in the API, or package-private/`private` if it is
an internal implementation detail.

## Example

```java
// Protected field and method leak into the public API surface.
public abstract class BaseSession {
    protected int mState;
    protected void resetState() {}
}
```

```java
// Keep internal state private and make intentional API hooks public.
public abstract class BaseSession {
    private int mState;
    public void resetState() {}
}
```

## How to Fix

- Change `protected` methods that are intentionally part of the API contract to
  `public`.
- Change `protected` fields or internal helper methods to `private` or
  package-private (or hide them with `@hide` if only used internally within the
  platform).

## Limitations

- Metalava only checks `protected` methods (excluding zero-arg `finalize()`) and
  `protected` fields; `protected` constructors and `protected` nested classes
  are not checked.
