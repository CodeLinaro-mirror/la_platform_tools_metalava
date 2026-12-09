## Why This Happens

Metalava failed to parse an `AndroidManifest.xml` file passed via `--manifest`.
This occurs when the XML is malformed or unreadable, or when a `<uses-sdk>`
`android:minSdkVersion` attribute cannot be parsed as an integer (for example, a
codename or placeholder value that Metalava does not map to a numeric SDK
level).

Metalava reads the manifest(s) to inspect `<permission>` protection levels
(used by permission checks and documentation plugins) and `minSdkVersion` (used
to gate API lint checks such as `NotCloseable` and `UseIcu`). Conflicting
`android:protectionLevel` values for the same permission name within or across
manifests also trigger `ParseError`, except when guarded by complementary
`android:featureFlag` attributes (`flag` and `!flag`).

## How to Fix

- Fix XML syntax errors in the `AndroidManifest.xml` file passed to `--manifest`.
- Ensure `android:minSdkVersion` is a valid integer SDK version when using
  manifest-based checks.
- Verify that the path passed to `--manifest` points to the intended manifest
  file rather than an unmerged template containing unresolved placeholders.
- Reconcile duplicate `<permission>` declarations that specify different
  `android:protectionLevel` values for the same `android:name` (unless they are
  guarded by complementary `android:featureFlag` values such as `flag` and
  `!flag`).

## Limitations

Metalava only inspects `<permission>` elements and `<uses-sdk
android:minSdkVersion>` from `AndroidManifest.xml`; it does not perform full
Android manifest schema or `<meta-data>` validation.
