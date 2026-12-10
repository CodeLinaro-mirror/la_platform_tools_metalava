## Why This Happens

A member (method, constructor, field, property, or nested class) carries a show
annotation such as `@SystemApi` or `@TestApi`, while its enclosing class is
explicitly hidden and does not carry a show annotation for that API surface.

Callers on the target API surface cannot access a member whose enclosing class
is hidden from that surface.

## Example

```java
// Error: enclosing class is hidden while its method is marked @SystemApi.
@Hide
public class InternalController {
    @SystemApi
    public void restart() {}
}
```

```java
// Valid: expose the enclosing class on the same surface (or move the method).
@SystemApi
public class InternalController {
    @SystemApi
    public void restart() {}
}
```

## How to Fix

- Annotate the enclosing class with the appropriate show annotation (such as
  `@SystemApi` or `@TestApi`) if the class itself is meant to be exposed on
  that surface.
- Otherwise, remove the show annotation from the member or move the member to a
  visible API class.
