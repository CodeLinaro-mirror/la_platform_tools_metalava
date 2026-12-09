## Why This Happens

A non-sealed API interface declares an `abstract` method that is hidden
(`@Hide` / `@hide`), soft-removed (`@RemovedFromApi`), or otherwise unavailable
on the current API surface.

External callers implementing this interface cannot see or override the hidden
abstract method, causing compilation failures or runtime `AbstractMethodError`.

## Example

```java
// Interface exposes an unimplementable hidden abstract method.
public interface CustomCallback {
    void onEvent();

    @Hide
    void onInternalEvent();
}
```

```java
// Provide a default implementation (or move internal methods to a hidden sub-interface).
public interface CustomCallback {
    void onEvent();

    @Hide
    default void onInternalEvent() {}
}
```

## How to Fix

- Give the hidden or soft-removed interface method a `default` implementation
  (or move it to a separate hidden interface).
- If the interface is not meant to be implemented externally, make it `sealed`
  or convert it to an abstract class with a non-public constructor.

## Relationship to API Guidelines and Limitations

This issue defaults to `hidden` even though hiding or soft-removing abstract
methods on externally implementable interfaces breaks callers just like
`HiddenAbstractMethod` on classes (`#soft-removal-abstract-methods`). Note that
the diagnostic message says `"hidden"` even when `@RemovedFromApi` was used.
