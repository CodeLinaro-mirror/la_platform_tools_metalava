## Why This Happens

A previously released field that was already effectively deprecated was
hard-removed from the API surface and is not inherited from a superclass (or
superinterface, for interfaces).

Even when deprecated, hard-removing a field breaks binary compatibility
(`NoSuchFieldError` for non-inlined fields and reflection failures) and breaks
source compatibility for callers still referencing it. `RemovedDeprecatedField`
inherits its default severity (`error`) from `RemovedField` so projects can
configure deprecated field removal independently when policy permits.

## How to Fix

- Keep the deprecated field in the API surface (or use soft removal such as
  `@RemovedFromApi` where supported by platform policy) until your project's
  required deprecation window has elapsed.
- When hard removal is explicitly approved under your project's removal policy,
  update the compatibility baseline or configure `RemovedDeprecatedField` for
  that release.

## Limitations

- Metalava checks only whether the field was deprecated in the previous API
  snapshot and cannot enforce multi-release or calendar-based deprecation
  windows.
- Because the removed field no longer exists in source, source-level suppression
  annotations do not apply; use baselines, CLI flags, or XML configuration.
