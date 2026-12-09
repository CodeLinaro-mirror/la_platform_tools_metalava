## Why This Happens

The `native` modifier was added to or removed from an existing method compared to
the previously released API.

Whether a method is implemented in Java/Kotlin or via JNI (`native`) is an
implementation detail and does not affect binary or source compatibility (JLS
§13.4.18). Consequently, `ChangedNative` is `hidden` by default and exists only
for projects that specifically audit modifier transitions.

## How to Fix

- No code change is normally needed; keep `ChangedNative` hidden unless your
  project explicitly tracks `native` modifier changes.

## Limitations

- Source-level suppression (`@SuppressLint`, `@SuppressWarnings`, or
  `@Suppress`) works only in source-vs-signature compatibility mode. In
  signature-vs-signature mode, suppression annotations are stripped from
  signature files; use baselines, CLI flags, or XML configuration instead.
