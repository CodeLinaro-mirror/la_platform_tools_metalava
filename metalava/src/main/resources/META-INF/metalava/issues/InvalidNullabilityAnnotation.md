## Why This Happens

Metalava's opt-in nullability validator (`--validate-nullability-from-merged-stubs`
or `--validate-nullability-from-list`) detected a fatal nullability problem on a
method or constructor—such as multiple conflicting nullability annotations on
the same declaration, a nullability annotation applied to a primitive type,
`@NullFromTypeParam` applied to a non-type-parameter type, or missing
nullability on a checked signature.

## How to Fix

- Remove duplicate or conflicting nullability annotations, leaving a single
  `@NonNull` or `@Nullable` annotation.
- Remove nullability annotations from primitive types (`int`, `boolean`, etc.).
- Replace any `@NullFromTypeParam` placed on a non-type-parameter type with
  `@NonNull` or `@Nullable`.
- Add the missing `@NonNull` or `@Nullable` annotation when validating newly
  annotated APIs.

## Limitations

This validator runs only when explicitly invoked via
`--validate-nullability-from-*`. It inspects top-level callable return and
parameter annotations only and skips arrays, fields, and nested type-use generic
arguments (for comprehensive nullability linting, use `ApiLint`'s
`MissingNullability` and `InvalidNullabilityOverride`).
