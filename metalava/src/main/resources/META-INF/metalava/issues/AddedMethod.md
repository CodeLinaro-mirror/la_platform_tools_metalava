## Why This Happens

A new concrete method, constructor, `static` interface method, or Java `default`
interface method was added to an existing API type. Adding an `abstract` method
that external subclasses must implement is breaking and is reported separately as
`AddedAbstractMethod`.

Adding a non-abstract method is usually compatible, so this issue is `hidden` by
default and used primarily to audit API additions or enforce an API freeze.
Overriding an existing classpath superclass method or adding a defaulted element
to an annotation type does not trigger this check.

## How to Fix

- If the API surface is frozen (for example, in a patch release), hide the
  method or constructor or defer it to the next feature release.
- If adding new APIs is permitted for this release, keep `AddedMethod` hidden or
  baseline/configure it according to your release policy.

## Limitations

- Adding a concrete overload or a Java `default` interface method can still
  cause source-level overload ambiguity, diamond-default conflicts, or
  return-type clashes with existing external subclasses; Metalava does not
  statically detect those conflicts.
- Kotlin interface methods with default implementations are currently reported
  under `AddedAbstractMethod` rather than `AddedMethod`.
- Source-level suppression (`@SuppressLint`, `@SuppressWarnings`, or
  `@Suppress`) works only in source-vs-signature compatibility mode. In
  signature-vs-signature mode, suppression annotations are stripped from
  signature files; use baselines, CLI flags, or XML configuration instead.
