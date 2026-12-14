## Why This Happens

A public API class directly extends a superclass whose simple name ends with `Exception`,
but the subclass's own name does not end with `Exception`.

Following Java and Android naming conventions, exception types should clearly indicate
their role at call sites, in `catch` blocks, and in documentation by ending with the
`Exception` suffix.

## Example

```java
// Subclass of SecurityException omits the Exception suffix.
public class ExportedFlagRequired extends SecurityException {
    public ExportedFlagRequired(@NonNull String message) {
        super(message);
    }
}
```

```java
// Clear Exception suffix reflects what the class extends.
public class ExportedFlagRequiredException extends SecurityException {
    public ExportedFlagRequiredException(@NonNull String message) {
        super(message);
    }
}
```

## How to Fix

- Rename the class so that its simple name ends with `Exception` (for example,
  `FooException`).

## Limitations

- Metalava checks `superClass.simpleName.endsWith("Exception")` rather than inspecting
  the full `java.lang.Exception` hierarchy, so indirect subclasses whose immediate parent
  does not end with `Exception` are missed, and non-`Throwable` classes extending a
  `*Exception` parent would be flagged.
- Note that the published Android API guidelines' `#framework-app-compat-exception`
  section shows an example (`ExportedFlagRequired extends SecurityException`) that
  conflicts with this check; new exception classes should still end with `Exception`.
