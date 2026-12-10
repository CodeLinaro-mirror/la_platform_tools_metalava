## Why This Happens

A Kotlin Multiplatform source set (for example, `commonMain`, `jvmMain`,
`androidMain`, or `iosMain`) that was present in the previously released
multiplatform API codebase is missing from the current multiplatform codebase.

Dropping a published Kotlin Multiplatform source set removes API support for
consumers targeting that platform, causing source compilation failures when
those projects upgrade.

## How to Fix

- Restore the missing Kotlin Multiplatform target / source set and its API
  declarations.
- If a source set was unintentionally renamed or dropped in the build
  configuration (for example, Gradle Kotlin Multiplatform target settings),
  correct the build configuration so the expected source set is produced.
- For intentional platform-target removals approved for a major release, update
  the compatibility baseline or CLI/XML configuration.

## Limitations

- Because this issue is reported against the source-set file location rather
  than a source code declaration, source-level suppression annotations do not
  apply; use baselines, CLI flags, or XML configuration.
- Android API Council guidelines do not yet have a dedicated section on Kotlin
  Multiplatform source-set compatibility.
