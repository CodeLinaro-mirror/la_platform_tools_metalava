## Why This Happens

A Java `sealed` class or interface exposes all of its permitted subclasses in
the public API, allowing callers to write exhaustive `switch` expressions
without a `default` branch.

If a future API release adds another permitted subclass to an exhaustive sealed
hierarchy, existing caller code using exhaustive `switch` expressions will fail
to compile, breaking source compatibility.

## Example

```java
// All permitted subtypes are public, so callers can switch exhaustively.
public abstract sealed class NetworkEvent permits Connected, Disconnected {}
```

```java
// Include a non-public permitted subtype so callers must handle unknown cases.
public abstract sealed class NetworkEvent
        permits Connected, Disconnected, UnknownEvent {}

// Package-private or @hide subclass not exposed in the public API.
final class UnknownEvent extends NetworkEvent {}
```

## How to Fix

- Add a package-private or hidden permitted subclass that is not part of the
  public API so the hierarchy is non-exhaustive to external callers and can grow
  in future releases.
- If the set of subtypes is strictly closed and guaranteed never to expand,
  suppress `ExhaustiveSealedClass` with a justification.

## Relationship to API Guidelines and Limitations

- Metalava only checks Java `sealed` classes and interfaces and explicitly skips
  Kotlin `sealed` hierarchies, even though Kotlin `when` expressions carry the
  same source-compatibility risk when new subtypes are added.
- No live public section of the Android API Guidelines currently documents Java
  sealed class exhaustiveness.
