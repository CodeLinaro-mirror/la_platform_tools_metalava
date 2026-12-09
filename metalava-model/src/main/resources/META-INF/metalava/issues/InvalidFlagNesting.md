## Why This Happens

An API element is annotated with `@FlaggedApi` using a flag whose state is more
enabled than an enclosing class, enclosing `@FlaggedApi` annotation, or
referenced type parameter.

For example, a finalized or enabled `@FlaggedApi` method cannot be declared
inside a class guarded by a disabled `@FlaggedApi` flag: reverting the outer
flag removes the enclosing class, leaving the inner API inconsistent.

## Example

```java
// Invalid: outer flag is disabled while inner flag is enabled or finalized.
@FlaggedApi(Flags.FLAG_DISABLED_OUTER)
public class FeatureManager {
    @FlaggedApi(Flags.FLAG_ENABLED_INNER)
    public void performAction() {}
}
```

```java
// Valid: inner member uses the same flag as (or a less-enabled flag than) the
// enclosing class.
@FlaggedApi(Flags.FLAG_DISABLED_OUTER)
public class FeatureManager {
    @FlaggedApi(Flags.FLAG_DISABLED_OUTER)
    public void performAction() {}
}
```

## How to Fix

- Annotate the enclosed API with the same `@FlaggedApi` flag as its enclosing
  class, or with a flag whose state does not exceed the enclosing flag's state.
- If the enclosed API needs to launch independently, finalize or enable the
  enclosing API's flag first, or move the enclosed API to an already-finalized
  class.
