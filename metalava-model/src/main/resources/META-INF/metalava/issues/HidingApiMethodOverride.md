## Why This Happens

A source method that is explicitly hidden (`@Hide` / `@hide`) or soft-removed
(`@RemovedFromApi`) overrides a visible API method declared in a source
supertype.

Because the overridden method is already part of the public API contract on the
supertype, callers can still invoke the subclass's override polymorphically—so
hiding the override does not actually hide the runtime entry point and can make
generated stubs or documentation inconsistent.

## Example

```java
public class BaseWidget {
    public void render() {}
}

public class CustomWidget extends BaseWidget {
    /** @hide */
    @Override
    public void render() {}
}
```

```java
public class CustomWidget extends BaseWidget {
    @Override
    public void render() {}
}
```

## How to Fix

- Remove `@Hide` / `@hide` from the overriding method so its visibility matches
  the API contract inherited from the supertype.
- If the method should not be part of the public API at all, hide it on the
  supertype as well (when permitted by compatibility rules).

## Limitations

This issue defaults to `hidden` and covers overrides of source supertypes (see
`HidingApiMethodOverrideClasspath` for overrides of classpath supertypes). It
exempts `final` classes hiding `protected` superclass methods.
