## Why This Happens

A Kotlin Multiplatform (KMP) API element is annotated with an experimental /
compatibility-suppressing opt-in annotation (such as a `@RequiresOptIn` marker configured
via `--suppress-compatibility-meta-annotation`) in some source sets but not in others.

Marking an API experimental on only some targets creates inconsistent opt-in requirements
and compatibility guarantees across platforms.

## Example

```kotlin
// commonMain: missing experimental opt-in marker.
expect fun createExperimentalClient(): Client

// jvmMain: marked experimental only on JVM.
@ExperimentalClientApi
actual fun createExperimentalClient(): Client = ...
```

```kotlin
// Experimental opt-in marker applied consistently across all source sets.
@ExperimentalClientApi
expect fun createExperimentalClient(): Client

@ExperimentalClientApi
actual fun createExperimentalClient(): Client = ...
```

## How to Fix

- Annotate the `expect` declaration and every corresponding `actual` declaration with the
  same experimental opt-in annotation across all KMP source sets, or remove the
  experimental annotation everywhere once the API is stabilized.

## Limitations

- This KMP consistency check is enforced by Metalava and is not documented in the
  published Android API Council guidelines.
- Metalava checks only whether any suppress-compatibility (`@RequiresOptIn`) annotation
  is present in each source set (boolean presence); it does not verify that every source
  set uses the same opt-in marker annotation class.
- Package items are skipped by this check.
