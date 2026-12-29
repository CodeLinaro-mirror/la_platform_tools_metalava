## Why This Happens

An API element that was previously part of the compatibility-checked stable API
surface gained a compatibility-suppressing annotation (for example, an
experimental opt-in annotation meta-annotated with `@RequiresOptIn` or
configured via `--suppress-compatibility-meta-annotation`).

Moving a previously stable API onto an unchecked experimental surface is not
immediately binary-breaking by itself, but it removes Metalava's compatibility
guards so future releases could silently introduce binary- or source-breaking
changes—and newly forces Kotlin and Lint callers to opt in to an API they were
already using stably.

## Example

```kotlin
// Previously released stable API
class SessionManager {
    fun flush() {}
}
```

```kotlin
// Error: marking an already-released stable API as experimental removes it
// from compatibility checking.
class SessionManager {
    @ExperimentalSessionApi
    fun flush() {}
}
```

## How to Fix

- Remove the experimental / opt-in annotation from the previously released API
  element so it remains on the compatibility-checked surface.
- If you need an experimental alternative, add a new API element with the opt-in
  annotation instead of downgrading an already-released API.
- If moving an unreleased or explicitly approved API to an experimental surface
  is intentional, update the compatibility baseline.

## Limitations

- Because this issue is reported on the previous API element, source-level
  suppression annotations do not apply; use baselines, CLI flags, or XML
  configuration.
- Note that Metalava still checks selected breaking changes (such as adding or
  removing abstract methods) even on experimental members when they belong to a
  non-experimental abstract or extensible class or interface.
- Android API Council guidelines do not yet have a dedicated public section on
  opt-in stability transitions.
