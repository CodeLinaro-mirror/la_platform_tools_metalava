## Why This Happens

A documentation plugin configured via `--doc-plugin` emitted a warning
diagnostic while inspecting or generating documentation for an API element.

## How to Fix

- Review the plugin-specific diagnostic message and update the API element's
  annotations or documentation accordingly.
- If the warning is expected for a specific element, suppress it with an
  annotation, baseline entry, or CLI severity flag.

## Limitations

Documentation plugins run only during documentation-enhancement invocations
(when `--doc-stubs` or `--enhance-documentation` is enabled alongside
`--doc-plugin`); signature-only runs do not execute doc plugins.
