## Why This Happens

Either a new interface was added to the checked API surface, or an existing
class or interface newly implements an additional interface compared to the
previously released API.

This diagnostic is `hidden` by default and is intended for auditing API surface
expansion or enforcing API freezes on stabilized release branches.

## How to Fix

- If the API surface is frozen, hide or remove the new interface, or remove the
  newly added `implements` / `extends` clause from the existing type.
- If API additions are allowed for this release, keep `AddedInterface` hidden.

## Limitations

- Adding a new superinterface to an existing extensible class or interface can
  introduce source-level method or constant conflicts in external subclasses, or
  require external subclasses to implement newly inherited abstract methods
  (checked separately when applicable).
- Source-level suppression (`@SuppressLint`, `@SuppressWarnings`, or
  `@Suppress`) works only in source-vs-signature compatibility mode. In
  signature-vs-signature mode, suppression annotations are stripped from
  signature files; use baselines, CLI flags, or XML configuration instead.
