## Why This Happens

A field or method annotated with `@android.provider.Column(value = ...)`
references a column type constant that cannot be resolved in the codebase or is
hidden/removed from the current API surface. Metalava cannot generate a valid
documentation link for the column type when the referenced constant is absent
from the documented API.

## How to Fix

- Ensure the constant referenced in `@Column(value = ...)` exists and is visible
  in the same (or wider) API surface as the annotated element.
- Update the annotation to reference a supported public column constant if the
  previous constant was renamed or hidden.

## Limitations

This check runs only when documentation enhancement is enabled (`--doc-stubs`
or `--enhance-documentation`), not during signature-only `update-api` runs.
Note that the current diagnostic message text refers to the missing constant as
a "feature field" even though it checks `@Column` constants.
