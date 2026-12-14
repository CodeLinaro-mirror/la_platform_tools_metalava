## Why This Happens

While generating SDK-extension API history metadata (`api-versions.xml` via the
`api-history` subcommand with `--sdk-extensions-info`), Metalava found an API
element that was present in an older Android SDK extension version, yet is
absent from both the latest SDK extension version and all platform SDK versions.

An API shipped in an SDK extension must remain present in subsequent extension
versions and be finalized into the platform SDK so callers targeting newer SDKs
or extensions continue to see a coherent API history.

## How to Fix

- Restore the missing API element to the latest SDK extension and/or current
  platform API surface, or verify that the historical SDK extension signature
  files and `--sdk-extensions-info` metadata passed to Metalava are complete and
  consistent.
- If the inconsistency comes from an already-shipped historical artifact that
  cannot be retroactively altered, downgrade or hide `InconsistentApiHistory`
  globally via CLI flags (`--warning` / `--hide`) or XML `<issue>`
  configuration. Note that even when suppressed or downgraded, Metalava still
  omits the inconsistent element from the generated output.

## Limitations

- This check runs only during API level history generation and validates
  presence across supplied historical snapshots; it cannot detect behavioral
  regressions or verify runtime SDK extension version checks in callers.
- `metalava api-history` does not support baseline files (`--baseline` /
  `--update-baseline`), and `InconsistentApiHistory` is reported without a
  baseline key, so per-entry baseline suppression is not supported. Hiding or
  downgrading the issue via CLI or XML configuration applies globally and still
  removes the inconsistent element from the generated `api-versions.xml`.
