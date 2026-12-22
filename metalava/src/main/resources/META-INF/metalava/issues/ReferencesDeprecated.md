## Why This Happens

A non-deprecated API method's return type or parameter type references a class
that is effectively deprecated (`@Deprecated` on the class or an enclosing
type). Exposing deprecated types in new or active non-deprecated APIs forces
callers to depend on APIs that are already slated for replacement.

## Example

```java
@Deprecated
public class LegacyAccount {}

// Non-deprecated method accepts a deprecated type.
public void sync(@NonNull LegacyAccount account) {}
```

```java
// Use the non-deprecated replacement type instead.
public void sync(@NonNull Account account) {}
```

## How to Fix

- Replace the deprecated type in the method signature with its non-deprecated
  replacement.
- If the method exists solely to support the deprecated type, annotate the
  method itself with `@Deprecated` and document its replacement.

## Relationship to API Guidelines and Limitations

This issue defaults to `hidden` and is not yet codified as a standalone rule in
the Android API Council guidelines (though `#deprecation-changes` advises
against expanding deprecated API surfaces). Metalava currently checks only
method return and parameter types—constructors, fields, properties, type
bounds, and `throws` clauses are not checked.
