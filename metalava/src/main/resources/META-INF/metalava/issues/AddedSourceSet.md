## Why This Happens

A new Kotlin Multiplatform source set (for example, a newly supported platform
target such as `wasmJsMain` or `iosMain`) was added in the current multiplatform
codebase compared to the previously released multiplatform API.

Adding a source set is generally non-breaking, so Metalava reports it at `info`
severity by default to help library authors audit multiplatform target changes
and keep API tracking files synchronized.

## How to Fix

- No action is required when intentionally adding support for a new Kotlin
  Multiplatform target.
- If the new source set is unexpected (for example, caused by a renamed target
  or misconfigured Gradle hierarchy), fix the multiplatform build configuration.

## Limitations

- Because this issue is reported against the source-set file location rather
  than a source code declaration, source-level suppression annotations do not
  apply; use baselines, CLI flags, or XML configuration.
