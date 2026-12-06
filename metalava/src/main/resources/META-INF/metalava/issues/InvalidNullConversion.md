## Why This Happens

An API element's nullability changed incompatibly compared to the previously
released API:

- Explicit nullability (`@NonNull` or `@Nullable`) was removed, turning the type
  back into an unannotated platform type.
- Nullability flipped in a source-breaking direction:
  - Tightening a parameter from `@Nullable` to `@NonNull` breaks callers passing
    `null` or nullable expressions.
  - Loosening a return type from `@NonNull` to `@Nullable` breaks callers
    dereferencing the result without a null check.
  - Flipping a field, Kotlin property, or `typealias` target in *either*
    direction breaks callers that read or write it.
  - On an overridable method, loosening a parameter from `@NonNull` to
    `@Nullable` or tightening a return type from `@Nullable` to `@NonNull`
    breaks subclasses overriding the method with the old nullability contract.

Note that relaxing a parameter from `@NonNull` to `@Nullable` or tightening a
return type from `@Nullable` to `@NonNull` is permitted on methods that cannot
be externally overridden (such as `final` or `static` methods).

## Example

```java
// Previously released API
public final class Formatter {
    @NonNull
    public String format(@Nullable String input) {
        return input == null ? "" : input;
    }
}
```

```java
// Breaking: tightening parameter to @NonNull and loosening return to @Nullable
// both break existing Kotlin callers.
public final class Formatter {
    @Nullable
    public String format(@NonNull String input) {
        return input;
    }
}
```

## How to Fix

- Restore the original nullability annotation (`@NonNull` or `@Nullable`) and
  never strip existing nullability annotations back to platform types.
- Only relax parameters (`@NonNull` -> `@Nullable`) or tighten return types
  (`@Nullable` -> `@NonNull`) on top-level types of non-overridable methods.
- If a different nullability contract is required, introduce a new method (and
  deprecate the old one) rather than mutating the released signature.

## Relationship to API Guidelines and Limitations

- **Nested generic type arguments and arrays:** Metalava currently propagates
  top-level non-overridable method relaxation/tightening flags recursively into
  nested generic type arguments and array component types (for example,
  allowing `MutableList<String?>` -> `MutableList<String>` on a `final` method),
  even though mutating nullability of invariant or contravariant type arguments
  is source-breaking in Kotlin and Java. Do not change nested generic type
  argument nullability on released APIs even when Metalava does not flag it.
- **Constructors on extensible classes:** Metalava currently rejects relaxing a
  constructor parameter from `@NonNull` to `@Nullable` when the enclosing class
  is extensible, even though constructors cannot be overridden.
- **Gradual rollout cap:** Flipping nullability on overridable methods in the
  direction that used to be allowed (`@Nullable` -> `@NonNull` return, or
  `@NonNull` -> `@Nullable` parameter) is currently capped at
  `warning_error_when_new`.
- **Adding nullability to platform types:** Adding `@NonNull` or `@Nullable` to
  a previously unannotated Java type is not flagged by `InvalidNullConversion`,
  even though it can still cause Kotlin source breaks.
- **Suppression placement:** In source-vs-signature mode, when reported on a
  parameter, `@SuppressLint` / `@SuppressWarnings` / `@Suppress` must be placed
  directly on the parameter itself (not on the enclosing method). In
  signature-vs-signature mode, source suppression annotations do not work; use
  baselines, CLI flags, or XML configuration instead.
