## Why This Happens

A public API signature references `java.lang.Record` directly (for example as a
parameter, return type, field, type argument, or type bound).

Apps targeting older Android versions that lack native `record` support have
their `record` classes desugared by changing the superclass from
`java.lang.Record` to a synthetic tag class. Passing such a desugared record to
an API typed as `java.lang.Record` can fail at compile time or runtime.
Moreover, `java.lang.Record` adds no behavioral contract beyond
`java.lang.Object` because subclasses can override `equals`, `hashCode`, and
`toString`.

## Example

```java
// Directly referencing java.lang.Record breaks desugared app records.
public void logRecord(@NonNull Record value) { ... }
```

```java
// Use java.lang.Object (or a domain-specific interface) instead.
public void logValue(@NonNull Object value) { ... }
```

## How to Fix

- Replace references to `java.lang.Record` with `java.lang.Object` or a
  dedicated domain interface.
- Keep `record` declarations themselves if appropriate; a `record` class's
  implicit `extends java.lang.Record` superclass is allowed.

## Relationship to API Guidelines and Limitations

- Metalava checks all type-use sites (return types, parameters, fields, record
  components, type parameters, superclasses, interfaces, and `throws` clauses),
  exempting only a `record` class's own implicit `java.lang.Record` superclass.
- This check is not currently documented in the public Android API Guidelines.
