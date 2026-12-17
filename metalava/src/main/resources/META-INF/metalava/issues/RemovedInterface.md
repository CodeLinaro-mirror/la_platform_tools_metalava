## Why This Happens

This issue is reported in two situations:

- A previously released interface was removed completely from the API surface
  (breaking compiled callers with `NoClassDefFoundError` and breaking source
  compilation).
- An existing class or interface no longer implements a previously implemented
  interface (directly or transitively), breaking assignability, `instanceof` /
  `is` checks, and callers that pass instances where the interface is expected
  (`ClassCastException` or `IncompatibleClassChangeError` at runtime, plus
  compile errors).

## Example

```java
// Previously released API
public class StreamReader implements AutoCloseable {
    @Override
    public void close() {}
}
```

```java
// Breaking: dropping AutoCloseable breaks callers expecting AutoCloseable.
public class StreamReader {
    public void close() {}
}
```

## How to Fix

- If the interface itself was deleted, restore it and deprecate it with
  `@Deprecated` rather than removing it (see also hard-removal guidelines at
  <https://source.android.com/docs/setup/contribute/api-guidelines#hard-removal>).
- If an `implements` / `extends` superinterface was dropped from an existing
  type, restore the interface in the type's supertype hierarchy (directly or
  through a public superclass or superinterface).
- Only baseline an intentional removal when explicitly reviewed and approved
  under your project's compatibility policy.

## Limitations

- Removing a *deprecated* interface is still reported as `RemovedInterface`
  rather than `RemovedDeprecatedClass`.
- Because deleting an interface reports against the removed old declaration
  (which no longer exists in source), `RemovedInterface` is configured for
  baseline, CLI, and XML suppression uniformly, even though dropping a
  superinterface from a still-existing class reports on the new class in source
  mode.
