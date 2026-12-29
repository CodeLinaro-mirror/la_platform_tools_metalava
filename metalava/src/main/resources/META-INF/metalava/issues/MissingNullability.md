## Why This Happens

A non-primitive parameter, return type, or field in a Java API is missing an
explicit `@NonNull` or `@Nullable` annotation.

Without explicit nullability annotations, Kotlin callers see platform types
(`T!`) that bypass compile-time null safety, and Java callers cannot rely on
static analysis or generated documentation to know whether `null` is allowed.

## Example

```java
// Missing nullability annotations on return type and parameter.
public String formatName(String firstName) {
    return firstName.trim();
}
```

```java
// Explicit nullability annotations clarify the API contract.
@NonNull
public String formatName(@NonNull String firstName) {
    return firstName.trim();
}
```

## How to Fix

- Annotate every non-primitive parameter, return type, and field in Java APIs
  with `@NonNull` or `@Nullable` (preferring `@NonNull` when `null` is not
  meaningful).
- For already-released APIs, be aware that tightening nullability is
  source-breaking for Kotlin callers; follow the platform or library migration
  guidance when annotating legacy APIs.

## Limitations

- Metalava checks declared API signatures only and cannot verify that Java
  method bodies enforce `@NonNull` parameters at runtime (for example, with
  `Objects.requireNonNull()`).
- This check applies only to top-level types on legacy type-use sites (return
  types, parameters, and fields) and skips type variables (`T`), inherited
  non-overridden members, and synthetic non-Kotlin methods; missing nullability
  on generic type arguments and array component types is reported separately by
  `MissingInnerNullability` (which is `hidden` by default).
- When an overriding method omits a nullability annotation on a type whose super
  method is explicitly annotated, Metalava reports `MissingNullability` rather
  than `InvalidNullabilityOverride`; suppressing `MissingNullability` on that
  override therefore also bypasses override nullability checking for that type.
