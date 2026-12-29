## Why This Happens

A previously released method or constructor that was already effectively
deprecated was hard-removed from the API surface and is not inherited from an
accessible supertype (or replaced by a compatible Kotlin overload for
Kotlin-only callables).

Hard-removing a deprecated method or constructor still breaks binary
compatibility (`NoSuchMethodError` for existing compiled callers) and source
compatibility (compilation failures for callers still using it).
`RemovedDeprecatedMethod` inherits its default severity (`error`) from
`RemovedMethod` so projects can configure removal of deprecated methods
separately when policy permits.

## How to Fix

- Keep the deprecated method or constructor in the API surface (or use soft
  removal such as `@RemovedFromApi`, or `@Deprecated(level =
  DeprecationLevel.HIDDEN)` where binary-only retention is permitted) until your
  project's deprecation window has elapsed.
- When hard removal is explicitly approved under your project's removal policy,
  update the compatibility baseline or adjust `RemovedDeprecatedMethod`
  configuration for that release.

## Limitations

- Metalava checks only whether the callable was deprecated in the previous API
  snapshot and cannot enforce multi-release or calendar-based deprecation
  windows.
- Because the removed method no longer exists in source, source-level
  suppression annotations do not apply; use baselines, CLI flags, or XML
  configuration.
