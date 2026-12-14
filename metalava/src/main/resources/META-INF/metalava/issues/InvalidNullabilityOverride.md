## Why This Happens

An overriding method declares nullability that violates Liskov substitution relative to
its overridden super method:

- A parameter in an overriding method is `@NonNull` (or non-null in Kotlin) when the
  corresponding super method parameter is `@Nullable` or unannotated (platform nullness).
- A return type in an overriding method is `@Nullable` (or nullable in Kotlin) when the
  corresponding super method return type is `@NonNull` or unannotated (platform nullness).

Tightening a parameter to `@NonNull` rejects `null` inputs that callers of the supertype
are allowed to pass; relaxing a return type to `@Nullable` returns `null` to callers of
the supertype that expect a non-null result.

## Example

```java
public interface Formatter {
    @NonNull
    String format(@Nullable Object value);
}

// Violates nullability override rules on both return type and parameter.
public class CustomFormatter implements Formatter {
    @Nullable
    @Override
    public String format(@NonNull Object value) { ... }
}
```

```java
// Matches or safely narrows return type and safely widens parameter nullability.
public class CustomFormatter implements Formatter {
    @NonNull
    @Override
    public String format(@Nullable Object value) { ... }
}
```

## How to Fix

- For overriding method parameters, keep the parameter `@Nullable` whenever the super
  method parameter is `@Nullable` or unannotated (platform nullness). You may relax a
  `@NonNull` super parameter to `@Nullable`, but never tighten it.
- For overriding method return types, keep the return type `@NonNull` whenever the super
  method return type is `@NonNull` or unannotated (platform nullness). You may tighten a
  `@Nullable` super return type to `@NonNull`, but never relax it.

## Limitations

- Metalava skips inner-type override checks when the supertype inner type has platform
  nullness (`PLATFORM`), skips type variables (`T`), and does not check constructor or
  property context parameters.
- When an overriding method omits a nullability annotation completely (`PLATFORM`),
  Metalava runs the `MissingNullability` branch instead of `InvalidNullabilityOverride`;
  suppressing `MissingNullability` on such an override also suppresses the override
  check.
- Note that the published Android API guidelines under `#annotations-nullability` contain
  an example advising `@NonNull` on implemented interface parameters, which only works
  when the super interface parameter is itself annotated `@NonNull`.
