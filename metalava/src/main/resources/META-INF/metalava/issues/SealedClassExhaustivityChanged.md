## Why This Happens

A previously released `sealed` class or interface could be exhaustively matched
by external callers, but is no longer exhaustively matchable in the current
API—for example, because a `private`, `internal`, or hidden subclass was added
to the sealed hierarchy.

Existing callers that match the sealed type exhaustively in Kotlin `when` or
Java `switch` without an `else` / `default` branch can no longer prove
exhaustiveness using only the public subclasses and fail to compile. Precompiled
callers can also fail at runtime (`NoWhenBranchMatchedException` or
`MatchException`) if an instance of the inaccessible subclass escapes to them.

## Example

```kotlin
// Previously released API: all subclasses are public, so `when` is exhaustive.
sealed class AuthResult {
    class Success(val token: String) : AuthResult()
    class Failure(val code: Int) : AuthResult()
}
```

```kotlin
// Breaking: adding an internal/hidden subclass makes AuthResult non-exhaustive.
sealed class AuthResult {
    class Success(val token: String) : AuthResult()
    class Failure(val code: Int) : AuthResult()
    internal class Pending : AuthResult()
}
```

## How to Fix

- Remove the inaccessible (`private`, `internal`, or hidden) subclass from the
  already-released exhaustive `sealed` hierarchy so the set of permitted
  subclasses remains unchanged and publicly exhaustive.
- For future APIs where you intend to add subclasses later without breaking
  callers, prevent exhaustive matching before the initial public release (or
  avoid `sealed` in favor of a class with restricted constructors).

## Relationship to API Guidelines and Limitations

- Metalava currently reports `SealedClassExhaustivityChanged` directly through
  the underlying reporter rather than through `CompatibilityCheck.report(...)`.
  As a result, it currently bypasses `@RequiresOptIn` / suppress-compatibility
  filtering (so it can fire even on experimental sealed hierarchies) and omits
  the `"Source breaking change: "` prefix.
- Source-level suppression (`@SuppressLint`, `@SuppressWarnings`, or
  `@Suppress`) works only in source-vs-signature compatibility mode (placed on
  the `sealed` class or interface). In signature-vs-signature mode, suppression
  annotations are stripped from signature files; use baselines, CLI flags, or
  XML configuration instead.
