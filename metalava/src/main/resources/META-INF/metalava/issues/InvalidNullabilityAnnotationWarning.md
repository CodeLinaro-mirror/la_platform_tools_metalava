## Why This Happens

Metalava's opt-in nullability validator (`--validate-nullability-from-merged-stubs`
or `--validate-nullability-from-list`) detected a nullability issue on a method or
constructor while running with `--nullability-errors-non-fatal` (and without
`--nullability-warnings-txt`, which writes non-fatal issues to a file instead of
reporting them through the diagnostic reporter).

## How to Fix

- Review the reported method or constructor and add or fix its `@NonNull` /
  `@Nullable` annotations so the API's nullability contract is explicit and
  consistent.

## Limitations

This validator runs only when explicitly invoked via
`--validate-nullability-from-*` and skips arrays, fields, and nested generic
type arguments. For standard API lint checks, see `MissingNullability` and
`InvalidNullabilityOverride`.
