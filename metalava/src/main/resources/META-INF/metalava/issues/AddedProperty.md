## Why This Happens

A new Kotlin property was added to an existing class or interface and does not
require external subclasses or implementers to override it (for example, a
concrete property or an abstract property on a non-externally-extensible class).
Adding an abstract property that external subclasses must implement is reported
separately as `AddedAbstractProperty`.

This diagnostic is `hidden` by default and is used to audit API surface growth
or enforce API freezes.

## How to Fix

- If the API surface is frozen, reduce the property's visibility (for example,
  `internal` or `private`), hide it, or defer adding it to a feature release.
- If API additions are allowed for this release, leave `AddedProperty` hidden.

## Limitations

- Adding a concrete property can shadow existing extension properties or collide
  with member names in external subclasses, which Metalava does not statically
  check.
- Source-level suppression (`@SuppressLint`, `@SuppressWarnings`, or
  `@Suppress`) works only in source-vs-signature compatibility mode. In
  signature-vs-signature mode, suppression annotations are stripped from
  signature files; use baselines, CLI flags, or XML configuration instead.
