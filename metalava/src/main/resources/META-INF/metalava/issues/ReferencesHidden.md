## Why This Happens

An exposed API signature (return type, parameter type, field type, property
type, type-parameter bound, `throws` clause, `typealias` target, or enclosing
class) references a class that is not accessible on the same API surface—for
example, a class that is hidden (`@Hide` / `@hide`), non-public, soft-removed
(`@RemovedFromApi`), `@DocOnly`, exposed only on a more restricted surface
(such as `@SystemApi` referenced from the public API), or guarded by an
incompatible
`@FlaggedApi` flag.

Generated API stubs cannot compile if a visible API signature mentions an
inaccessible type.

## Example

```java
@Hide
public class InternalConfig {}

// Error: public API method exposes a hidden type.
public void apply(@NonNull InternalConfig config) {}
```

```java
// Expose a reviewed public API type, or hide the method itself.
public void apply(@NonNull PublicConfig config) {}
```

## How to Fix

- Replace the referenced type with a type that is accessible on the same (or a
  base/more broadly accessible) API surface.
- If the referencing API itself is internal or system-only, hide it or annotate
  it with the matching surface annotation (for example, `@SystemApi`) and/or
  `@FlaggedApi` flag.
- If the referenced type is intended to be part of the API surface, expose it
  through API review.

## Limitations

This check validates compile-time type references in API signatures; Javadoc
link references to hidden symbols are checked separately by
`HiddenDocReference`.
