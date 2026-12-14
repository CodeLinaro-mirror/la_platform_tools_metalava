## Why This Happens

A package that was present in a previously released API surface is completely
missing from the current API (because its classes were deleted, moved to another
package, or hidden).

Removing a published package breaks both binary compatibility (existing compiled
callers fail at runtime with `NoClassDefFoundError`) and source compatibility
(existing callers fail to compile).

## How to Fix

- Restore the package and its public API types.
- If the package's APIs are being replaced, keep them in the API, mark them
  `@Deprecated` with migration guidance, and introduce the replacement APIs in
  the new package.
- For intentional hard removals that have completed your project's deprecation
  and review process, update the compatibility baseline only when approved.

## Limitations

- Metalava checks snapshot differences only and cannot verify release-calendar
  or multi-year deprecation windows before hard removal.
- Because the removed package no longer exists in source, source-level
  suppression annotations do not apply; use baselines, CLI flags, or XML
  configuration.
