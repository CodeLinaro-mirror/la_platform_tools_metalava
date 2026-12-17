## Why This Happens

A public API class directly extends a superclass whose simple name ends with `Error`
(typically `java.lang.Error` or one of its subclasses).

In Java and Android APIs, `java.lang.Error` is reserved for serious JVM or virtual
machine failures that applications should not try to catch. Recoverable or
application-level failures should be modeled as subclasses of `Exception` or
`RuntimeException` instead.

## Example

```java
// Extends java.lang.Error for an application-level failure.
public class ConfigLoadError extends Error {
    public ConfigLoadError(@NonNull String message) {
        super(message);
    }
}
```

```java
// Extends Exception (or RuntimeException) so callers can handle it normally.
public class ConfigLoadException extends Exception {
    public ConfigLoadException(@NonNull String message) {
        super(message);
    }
}
```

## How to Fix

- Change the superclass to `Exception` (for checked failures) or `RuntimeException` (for
  unchecked failures), or reuse an existing standard exception class such as
  `IllegalStateException` or `IOException`.
- Rename the class to end with `Exception` (to also satisfy `ExceptionName`).

## Limitations

- This rule has no dedicated section in the published Android API guidelines.
- Metalava checks `superClass.simpleName.endsWith("Error")` rather than verifying
  inheritance from `java.lang.Error`. As a result, non-`Throwable` domain classes whose
  superclass happens to end with `Error` (such as `NetworkError extends ApiError`) are
  falsely flagged, while indirect subclasses of `java.lang.Error` whose immediate
  superclass does not end with `Error` are missed.
