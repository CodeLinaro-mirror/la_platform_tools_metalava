## Why This Happens

One or more new direct subclasses were added to a previously released `sealed`
class or interface that callers could exhaustively match.

Callers using Kotlin `when` expressions or Java `switch` pattern matching over
an exhaustive `sealed` hierarchy omit `else` / `default` branches because the
compiler guarantees all permitted subclasses are covered. Adding a new direct
subclass breaks source compilation of every exhaustive `when` / `switch`
expression—and precompiled callers can throw `NoWhenBranchMatchedException` or
`MatchException` at runtime if they receive an instance of the new subclass.

## Example

```kotlin
// Previously released API
sealed interface LoadState {
    data object Loading : LoadState
    data object Ready : LoadState
}
```

```kotlin
// Breaking: existing exhaustive `when (state)` expressions fail to compile.
sealed interface LoadState {
    data object Loading : LoadState
    data object Ready : LoadState
    data object Failed : LoadState
}
```

## How to Fix

- Do not add new direct subclasses to an already-released exhaustive `sealed`
  class or interface.
- If a type hierarchy is expected to grow in future releases, avoid making it an
  exhaustively matchable `sealed` type from the start (for example, use a
  non-sealed class with private/internal constructors so callers must include an
  `else` branch).

## Relationship to API Guidelines and Limitations

- Metalava currently reports `AddedSubclassToSealedClass` directly through the
  underlying reporter rather than through `CompatibilityCheck.report(...)`. As a
  result, it currently bypasses `@RequiresOptIn` / suppress-compatibility
  filtering (so it can fire even on experimental sealed hierarchies) and omits
  the `"Source breaking change: "` prefix.
- Although categorized as `SourceCompatibilityOnly`, precompiled callers with
  exhaustive `when`/`switch` blocks can also fail at runtime if handed an
  instance of the newly added subclass.
- Source-level suppression (`@SuppressLint`, `@SuppressWarnings`, or
  `@Suppress`) works only in source-vs-signature compatibility mode (placed on
  the `sealed` class or interface). In signature-vs-signature mode, suppression
  annotations are stripped from signature files; use baselines, CLI flags, or
  XML configuration instead.
