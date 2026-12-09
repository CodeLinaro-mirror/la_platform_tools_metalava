## Why This Happens

A new non-interface type (such as a class, `enum`, annotation, `record`, or
Kotlin `typealias`) was added to the checked API surface compared to the
previously released API. Adding a new interface is reported separately as
`AddedInterface`.

Adding a class is normally binary- and source-compatible, so this issue is
`hidden` by default. Teams enable it to audit new APIs or prevent accidental
additions on frozen release branches.

## How to Fix

- If the API surface is frozen (for example, during a patch or finalized
  release), hide the class (for example, with `@Hide`, `@RestrictTo`, or
  `internal` visibility) or defer adding it to a feature release.
- If adding new APIs is expected for this release, keep `AddedClass` hidden or
  configure it as informational.

## Limitations

- Adding a class can occasionally cause source-level name collisions in callers
  using wildcard imports, which Metalava does not statically detect.
- Source-level suppression (`@SuppressLint`, `@SuppressWarnings`, or
  `@Suppress`) works only in source-vs-signature compatibility mode. In
  signature-vs-signature mode, suppression annotations are stripped from
  signature files; use baselines, CLI flags, or XML configuration instead.
