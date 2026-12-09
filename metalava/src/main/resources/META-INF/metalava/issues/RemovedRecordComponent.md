## Why This Happens

A component was removed from a previously released Java `record` class.

Removing a record component removes its accessor method, changes the canonical
constructor signature, alters `Class.getRecordComponents()` metadata, and breaks
record deconstruction patterns—breaking both binary compatibility
(`NoSuchMethodError` at runtime) and source compatibility (compilation errors).

## Example

```java
// Previously released API
public record Point(int x, int y) {}
```

```java
// Breaking: removing component `y` removes y() and breaks Point(int, int).
public record Point(int x) {}
```

## How to Fix

- Restore the removed component in its original position with its original name
  and type.
- If the component's data is no longer needed, introduce a new record or class
  and deprecate the old record rather than removing components in place.

## Limitations

- Because this issue is reported on the removed component from the previous API,
  source-level suppression annotations do not apply; use baselines, CLI flags,
  or XML configuration.
- Android API Council guidelines do not yet have a dedicated section on Java
  `record` evolution beyond general binary and source compatibility.
