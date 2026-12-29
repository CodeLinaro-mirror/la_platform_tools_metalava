## Why This Happens

Metalava reports `RequiresPermission` in two complementary situations on
`android.*` callables:

1. Documentation mentions `android.Manifest.permission` or
   `android.permission.` but the method or constructor is not annotated with
   `@RequiresPermission`.
2. A callable has a non-conditional `@RequiresPermission` annotation, yet its
   documentation manually repeats the permission constant name—duplicating the
   permission sentence that Metalava generates automatically during doc builds
   (capped at `warning_error_when_new` severity).

## Example

```java
// Missing @RequiresPermission despite mentioning permission in Javadoc.
/**
 * Requires {@link android.Manifest.permission#ACCESS_FINE_LOCATION}.
 */
public void startTracking() {}
```

```java
// Annotate with @RequiresPermission and let doc generation emit the notice.
/**
 * Starts location tracking.
 */
@RequiresPermission(android.Manifest.permission.ACCESS_FINE_LOCATION)
public void startTracking() {}
```

## How to Fix

- Add `@RequiresPermission(...)` when the API enforces a permission.
- Remove redundant manual mentions of unconditional permission constants from
  Javadoc prose; if the permission is only required under certain conditions,
  use `@RequiresPermission(value = ..., conditional = true)` and explain the
  condition in documentation.

## Limitations

This check runs only on `android.*` packages (excluding `android.icu.*`) and
uses text matching on documentation comments; it cannot inspect method bodies
to verify that runtime permission checks actually occur. The Android API
Council guidelines do not currently have a dedicated section covering this
doc-duplication convention.
