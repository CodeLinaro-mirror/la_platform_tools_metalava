## Why This Happens

An API element is annotated with a disabled `@FlaggedApi` flag that requires
Metalava to revert the element to its previously released state (for example,
reverting a modified or newly flagged declaration), but no previously released
API signature files were passed to Metalava (for example, via
`--check-compatibility:api:released` or
`filter-signature --previously-released-api`).

Without the previously released API snapshot, Metalava cannot safely compute
what the API surface should look like when the flag is disabled.

## How to Fix

- Pass the previously released API signature file(s) to Metalava in the build
  invocation so disabled `@FlaggedApi` changes can be reverted accurately.
- If the API is brand new and has never been released, verify that the build
  system configures Metalava's previously released API input for the target
  surface.

## Limitations

Although this diagnostic is reported on the flagged API element and can
technically be suppressed with source annotations, it reflects a
build-configuration or CLI-input problem rather than a source-code defect; fix
the Metalava invocation flags rather than suppressing individual source items.
