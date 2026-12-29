## Why This Happens

The visibility modifier of an existing API element changed incompatibly:

- On methods, constructors, and fields, visibility was narrowed (for example,
  from `public` to `protected`), preventing existing callers from accessing the
  member at runtime (`IllegalAccessError`) and at compile time.
- On classes and Kotlin properties, visibility changed in either direction
  compared to the previously released API.

## Example

```java
// Previously released API
public class Cache {
    public void clear() {}
}
```

```java
// Breaking: narrowing visibility breaks external callers.
public class Cache {
    protected void clear() {}
}
```

## How to Fix

- Restore the original visibility modifier on the class, callable, field, or
  property.
- If a previously `public` member should no longer be used by external callers,
  keep its visibility and annotate it with `@Deprecated` rather than narrowing
  its scope.

## Relationship to API Guidelines and Limitations

- Metalava's handling of visibility widening (`protected` to `public`) currently
  diverges from JLS §13.4.3 / §13.4.12 and JVMS §5.4.5 in two ways:
  - On classes and Kotlin properties, Metalava rejects *any* visibility change,
    including safe widening from `protected` to `public` on classes or
    non-overridable properties.
  - On non-final overridable methods, Metalava currently *allows* widening
    `protected` to `public`, even though doing so is binary- and source-breaking
    for existing subclasses that overrode the method with `protected` visibility
    (causing compile errors and `IllegalAccessError` at runtime). Avoid widening
    overridable `protected` methods to `public`.
- Source-level suppression (`@SuppressLint`, `@SuppressWarnings`, or
  `@Suppress`) works only in source-vs-signature compatibility mode. In
  signature-vs-signature mode, suppression annotations are stripped from
  signature files; use baselines, CLI flags, or XML configuration instead.
