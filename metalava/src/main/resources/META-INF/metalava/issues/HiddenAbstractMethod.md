## Why This Happens

A non-sealed API class that has a visible (public or protected) constructor
declares an `abstract` method that is hidden (`@Hide` / `@hide`), soft-removed
(`@RemovedFromApi`), or otherwise unavailable in the current API surface.

External callers who subclass this class cannot see or implement the hidden
abstract method, causing compile-time failures or `AbstractMethodError` at
runtime.

## Example

```java
// Error: publicly subclassable class has a hidden abstract method.
public abstract class CustomView {
    public CustomView() {}

    @Hide
    public abstract void internalMeasure();
}
```

```java
// Fix: prevent external subclassing with a private/package-private constructor,
// or provide a default concrete implementation instead of an abstract method.
public abstract class CustomView {
    CustomView() {}

    @Hide
    public abstract void internalMeasure();
}
```

## How to Fix

- Give the hidden/removed method a concrete (non-abstract) implementation in
  the base class so external subclasses do not have to implement it.
- If the class is not intended to be subclassed by external callers, restrict
  its constructors (make them package-private or `private`) or make the class
  `sealed`.
- If callers must implement the method, expose it on the API surface.

## Relationship to API Guidelines and Limitations

The Android API guidelines (`#soft-removal-abstract-methods`) forbid
soft-removing abstract methods on classes that callers can extend. Although the
guidelines note that tooling does not validate soft-removal correctness,
Metalava already reports `HiddenAbstractMethod` (`error`) when an abstract
method on a publicly constructable class is soft-removed with `@RemovedFromApi`
(note that the diagnostic text says `"hidden"` even when `@RemovedFromApi` was
used). Hidden or removed abstract methods on interfaces are checked separately
by `HiddenAbstractMethodInInterface` (which defaults to `hidden`).
