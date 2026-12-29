## Why This Happens

A new component was added to a previously released Java `record` class.

A Java `record`'s component header defines its canonical constructor, record
deconstruction patterns (`case Point(int x, int y)`), `equals`/`hashCode`,
serialization layout, and `Class.getRecordComponents()` metadata. Adding a
component changes the canonical constructor signature and breaks both binary and
source compatibility for callers instantiating, deconstructing, or reflecting on
the record.

## Example

```java
// Previously released API
public record Point(int x, int y) {}
```

```java
// Breaking: adding component `z` changes the canonical constructor and
// breaks record deconstruction patterns.
public record Point(int x, int y, int z) {}
```

## How to Fix

- Do not add components to an already-released Java `record`.
- If additional data must be carried, introduce a new record or class (and
  deprecate the old record if appropriate). For data classes expected to gain
  fields in future releases, prefer a `final` class with a `Builder` over a
  `record`.

## Limitations

- Android API Council guidelines do not yet have a dedicated section on Java
  `record` evolution beyond general binary and source compatibility.
- Source-level suppression (`@SuppressLint`, `@SuppressWarnings`, or
  `@Suppress`) works only in source-vs-signature compatibility mode (placed on
  the record component). In signature-vs-signature mode, suppression annotations
  are stripped from signature files; use baselines, CLI flags, or XML
  configuration instead.
