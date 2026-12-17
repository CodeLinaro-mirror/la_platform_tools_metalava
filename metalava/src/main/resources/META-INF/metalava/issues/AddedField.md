## Why This Happens

A new field (including a constant or `enum` constant) was added to an existing
class or interface in the checked API surface.

This diagnostic is `hidden` by default and is mainly used to audit API surface
expansion or enforce API freezes on stabilized branches.

## How to Fix

- If the API surface is frozen (such as on a patch or finalized branch), hide or
  remove the new field until a feature release.
- If adding new APIs is expected for this release, keep `AddedField` hidden or
  configure it according to your release process.

## Limitations

- `AddedField` does not distinguish extensible types from `final` classes.
  Adding a field to an extensible class or interface can cause source-level name
  shadowing or ambiguity in subclasses, and adding a new `enum` or `@IntDef`
  constant can break exhaustive `switch`/`when` blocks or forward compatibility
  on older platform versions.
- Source-level suppression (`@SuppressLint`, `@SuppressWarnings`, or
  `@Suppress`) works only in source-vs-signature compatibility mode. In
  signature-vs-signature mode, suppression annotations are stripped from
  signature files; use baselines, CLI flags, or XML configuration instead.
