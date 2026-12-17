## Why This Happens

The effective deprecation status of an existing class, method, constructor,
field, or Kotlin property changed compared to the previously released API
(either newly deprecated or newly un-deprecated).

Deprecating an API with a migration path is a normal part of API evolution, so
this check is `hidden` by default. Teams enable it when auditing deprecation
changes or protecting callers that compile with deprecation warnings treated as
errors (`-Werror`).

## How to Fix

- If `ChangedDeprecated` is enabled to guard a stabilized or patch release
  against unintended deprecation changes, revert the `@Deprecated` annotation
  (and `@deprecated` Javadoc tag) change, or baseline approved deprecations.
- When deprecating an API intentionally, always document a clear migration
  strategy (`@deprecated` in Java or `@Deprecated(message, replaceWith)` in
  Kotlin).

## Limitations

- `ChangedDeprecated` tracks only boolean effective deprecation transitions on
  existing items; it does not verify that a migration message is meaningful or
  flag brand-new APIs introduced as `@Deprecated`.
- Source-level suppression (`@SuppressLint`, `@SuppressWarnings`, or
  `@Suppress`) works only in source-vs-signature compatibility mode. In
  signature-vs-signature mode, suppression annotations are stripped from
  signature files; use baselines, CLI flags, or XML configuration instead.
