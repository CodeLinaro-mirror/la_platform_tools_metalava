## Why This Happens

A class whose simple name ends with `Builder` (directly extending
`java.lang.Object` and implementing no interfaces) does not declare a public
method named `build`.

Callers expect every Android builder to finalize construction via a zero-arg
`build()` method returning a non-null instance of the constructed type, rather
than alternative names such as `create()` or `make()`.

## Example

```java
// Builder uses create() instead of build().
public static final class Builder {
    @NonNull
    public Builder setTitle(@NonNull String title) { ... }

    @NonNull
    public NotificationConfig create() { ... }
}
```

```java
// Builder declares a zero-arg @NonNull build() method.
public static final class Builder {
    @NonNull
    public Builder setTitle(@NonNull String title) { ... }

    @NonNull
    public NotificationConfig build() { ... }
}
```

## How to Fix

- Add (or rename the terminal construction method to) a zero-argument
  `@NonNull` `build()` method returning the constructed object.
- If the class is not actually a builder (despite ending in `Builder`), consider
  renaming it or suppressing `MissingBuildMethod`.

## Limitations

- Metalava matches any public method named `build` regardless of parameter count
  or return nullability; it does not check that `build()` takes zero parameters
  or returns `@NonNull` (even though the Android API Guidelines require
  `@NonNull` return values from `build()`).
- Builders that extend a superclass other than `java.lang.Object` or implement
  any interface are skipped by `checkBuilder`.
