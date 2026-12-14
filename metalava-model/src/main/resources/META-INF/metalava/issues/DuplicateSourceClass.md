## Why This Happens

Two source files passed to Metalava define classes with the exact same fully
qualified name in the same codebase (for example, duplicate files across
overlapping `--source-path` entries or multiple generated source roots).

Metalava ignores the duplicate class definition, which can cause unpredictable
API extraction if the two files differ.

## How to Fix

- Remove the duplicate class definition or fix the build configuration so the
  same source file or generated class is not passed twice to Metalava.

## Limitations

Depending on the source model provider (PSI vs. Turbine), this issue may be
reported without a source item (`reportable = null`), so source annotations
cannot reliably suppress it; fix the build inputs or use baselines/CLI flags.
