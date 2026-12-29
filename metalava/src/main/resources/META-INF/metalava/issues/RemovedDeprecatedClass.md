## Why This Happens

A previously released class that was already effectively deprecated was
hard-removed from the current API surface.

Deprecation warns developers to migrate away, but hard-removing a deprecated
class still breaks binary compatibility (existing compiled callers throw
`NoClassDefFoundError` at runtime) and source compatibility (callers that have
not migrated fail to compile). `RemovedDeprecatedClass` inherits its default
severity (`error`) from `RemovedClass`, allowing projects with a deprecation
removal policy (for example, across major releases) to configure it
independently from non-deprecated class removals.

## How to Fix

- Keep the deprecated class in the API surface (or use soft removal such as
  `@RemovedFromApi` where supported by your platform's API lifecycle policy)
  until the required deprecation/retention window has passed.
- When hard removal has been explicitly reviewed and approved under your
  project's removal policy, update the compatibility baseline or configure
  `RemovedDeprecatedClass` for that release.

## Limitations

- Metalava checks only whether the class was deprecated in the immediately
  preceding API snapshot; it cannot verify how many releases or years the class
  has been deprecated.
- Removing a previously deprecated *interface* or Kotlin *typealias* is reported
  as `RemovedInterface` or `RemovedTypeAlias`, not `RemovedDeprecatedClass`.
- Because the removed class no longer exists in source, source-level suppression
  annotations do not apply; use baselines, CLI flags, or XML configuration.
