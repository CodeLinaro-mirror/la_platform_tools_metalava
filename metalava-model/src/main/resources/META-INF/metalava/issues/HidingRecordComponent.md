## Why This Happens

A Java `record` class is exposed on the API surface, yet one of its record
components, its accessor method, or its canonical constructor is hidden (for
example, via `@Hide` or `@hide`).

In Java, a `record`'s components, accessor methods, and canonical constructor
are structurally inseparable from the record declaration—stubs and API
consumers cannot compile or pattern-match against a record with missing
components.

## Example

```java
// Error: hiding a component of a public record.
public record Point(int x, @Hide int y) {}
```

```java
// Valid: expose all components, or use a regular final class instead of record.
public record Point(int x, int y) {}
```

## How to Fix

- Expose all record components, their getters, and the canonical constructor on
  the same API surface as the enclosing `record`.
- If some fields must remain hidden, replace the `record` with a regular `final`
  class (and a `Builder` if appropriate).

## Limitations

Public Android API guidelines do not yet include a dedicated Java `record`
section; see also `UsingJavaLangRecord` and `ArrayRecordComponent`.
