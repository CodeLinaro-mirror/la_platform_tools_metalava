## Why This Happens

A new package appeared in the checked API surface compared to the previously
released API.

Adding a package is generally binary- and source-compatible, so this diagnostic
is `hidden` by default. Projects enable it when auditing API surface expansion
or enforcing an API freeze (for example, on a finalized release branch or patch
release).

## How to Fix

- If new public APIs are not permitted in this release (such as a bugfix or
  frozen branch), hide the classes in the new package (for example, with `@Hide`
  or `@RestrictTo`) or remove the package from the public API surface.
- If API additions are expected for this release, keep `AddedPackage` hidden or
  adjust your CLI/XML severity configuration.

## Limitations

- This is an audit check rather than a binary- or source-breakage check.
- Because `AddedPackage` is reported on a `package` declaration and none of
  `@SuppressLint`, `@SuppressWarnings`, or Kotlin `@Suppress` support
  `ElementType.PACKAGE`, source-level suppression annotations cannot be used;
  use baselines, CLI flags, or XML configuration instead.
