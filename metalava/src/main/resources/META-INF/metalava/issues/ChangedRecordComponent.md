## Why This Happens

A component of a previously released Java `record` class changed its positional
index in the record header or changed its declared type.

- Reordering components changes the parameter order of the canonical constructor
  and record deconstruction patterns (even when swapped components share the
  same type, existing callers would silently pass arguments in the wrong
  positions).
- Changing a component's type breaks both the canonical constructor and the
  component's accessor method at runtime (`NoSuchMethodError`) and compile time.

## Example

```java
// Previously released API
public record Range(int start, int end) {}
```

```java
// Breaking: reordering components or changing their types breaks callers.
public record Range(long end, long start) {}
```

## How to Fix

- Restore the component's original position and declared type in the `record`
  header.
- If a different representation is required, introduce a new record or class and
  deprecate the existing record.

## Limitations

- Nullability-only changes on a record component type are checked separately by
  `InvalidNullConversion`.
- Android API Council guidelines do not yet have a dedicated section on Java
  `record` evolution beyond general binary and source compatibility.
- Source-level suppression (`@SuppressLint`, `@SuppressWarnings`, or
  `@Suppress`) works only in source-vs-signature compatibility mode (placed on
  the record component). In signature-vs-signature mode, suppression annotations
  are stripped from signature files; use baselines, CLI flags, or XML
  configuration instead.
