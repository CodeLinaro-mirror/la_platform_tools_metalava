## Why This Happens

A class that was present in a previously released API surface is missing from
the current API. Removing a published class breaks both binary compatibility
(existing compiled callers throw `NoClassDefFoundError` at runtime) and source
compatibility (callers fail to compile).

Removed interfaces are reported as `RemovedInterface`, removed Kotlin
`typealias` declarations are reported as `RemovedTypeAlias`, and removed
deprecated classes are reported as `RemovedDeprecatedClass`.

## How to Fix

- Restore the class to the API surface.
- If the class should no longer be used for new code, keep it in the API,
  annotate it with `@Deprecated`, and document its replacement in a
  `@deprecated` Javadoc tag (or Kotlin `@Deprecated(message, replaceWith)`)
  rather than removing it.
- For intentional removals that have been explicitly reviewed and approved,
  follow your project's removal policy (including soft removal such as
  `@RemovedFromApi` where applicable) and update the compatibility baseline only
  when approved.

## Limitations

- Soft-removing a class (for example, via `@RemovedFromApi` in Android platform
  APIs) retains it in the removed-API compatibility surface so binary
  compatibility continues to be checked instead of raising `RemovedClass`.
- Metalava compares two API snapshots and cannot enforce multi-release or
  calendar-based deprecation windows before hard removal.
